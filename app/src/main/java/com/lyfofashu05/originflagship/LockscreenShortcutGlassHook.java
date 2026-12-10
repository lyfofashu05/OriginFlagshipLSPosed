package com.lyfofashu05.originflagship;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenShortcutGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutGlass";
    private static final float CIRCLE_DP = 48f;
    private static final float ICON_RATIO = 0.82f;
    private static final float INWARD_MARGIN_DP = 10f;
    private static final float BOTTOM_MARGIN_DP = 18f;
    // Reduced base blur; optical diffusion blur happens inside AGSL shader
    private static final float BLUR_SIGMA = 4f;
    // Shorter swipe-up threshold multiplier (1.85x sensitivity = ~46% less drag needed)
    private static final float SWIPE_GAIN = 4.20f;
    private static final float TOUCH_TAP_DAMP_DP = 12f;

    // Glass dome shader with 8-tap optical diffusion blur, thick TL/BR rim (0.6 sat), and max bevel refraction
    private static final String AGSL_PLAIN_REFRACTION =
            "uniform shader uBg;\n" +
            "uniform vec2 uSize;\n" +
            "half4 sampleDiffused(vec2 coord, vec2 maxCoord, float diffRadius) {\n" +
            "    vec2 o1 = vec2( 0.9238,  0.3826) * diffRadius;\n" +
            "    vec2 o2 = vec2( 0.3826,  0.9238) * diffRadius;\n" +
            "    vec2 o3 = vec2(-0.3826,  0.9238) * diffRadius;\n" +
            "    vec2 o4 = vec2(-0.9238,  0.3826) * diffRadius;\n" +
            "    half4 c = uBg.eval(clamp(coord, vec2(0.0), maxCoord)) * 0.24;\n" +
            "    c += uBg.eval(clamp(coord + o1, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord - o1, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord + o2, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord - o2, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord + o3, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord - o3, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord + o4, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    c += uBg.eval(clamp(coord - o4, vec2(0.0), maxCoord)) * 0.095;\n" +
            "    return c;\n" +
            "}\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 maxCoord = max(uSize - vec2(1.0), vec2(1.0));\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.985, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    // Max optical bevel & convex lens refraction\n" +
            "    float domeCurve = pow(clamp(dist, 0.0, 1.0), 1.05);\n" +
            "    float edgeWall = smoothstep(0.54, 1.0, dist);\n" +
            "    float bendAmount = domeCurve * 0.82 + pow(edgeWall, 1.15) * 0.52;\n" +
            "    vec2 refractedCoord = clamp(fragCoord - dir * (bendAmount * radius), vec2(0.0), maxCoord);\n" +
            "    float diffRadius = 10.0;\n" +
            "    float caShift = smoothstep(0.28, 0.98, dist) * 5.8;\n" +
            "    half rCh = sampleDiffused(refractedCoord + dir * caShift, maxCoord, diffRadius).r;\n" +
            "    half gCh = sampleDiffused(refractedCoord, maxCoord, diffRadius).g;\n" +
            "    half bCh = sampleDiffused(refractedCoord - dir * caShift, maxCoord, diffRadius).b;\n" +
            "    half3 baseRgb = half3(rCh, gCh, bCh);\n" +
            "    // Interior blur: exact 1.22 saturation with 100% stock brightness\n" +
            "    half luma = dot(baseRgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    half3 interiorRgb = clamp(mix(half3(luma), baseRgb, half(1.22)), half3(0.0), half3(1.0));\n" +
            "    // Adaptive blur-colored rim tint at 0.6 saturation + boosted brightness\n" +
            "    half3 vividRimTint = clamp(mix(half3(luma), baseRgb, half(0.6)) * half(1.48) + half3(0.14), half3(0.0), half3(1.0));\n" +
            "    // Thick (~4.8px outer + ~13px inward) rim strictly on top-left & bottom-right\n" +
            "    float pixelDistFromEdge = (1.0 - dist) * radius;\n" +
            "    float thickOuterBand = smoothstep(4.8, 0.0, pixelDistFromEdge);\n" +
            "    float wideInnerThickness = smoothstep(13.0, 1.5, pixelDistFromEdge);\n" +
            "    vec2 tlDir = normalize(vec2(-0.707, -0.707));\n" +
            "    vec2 brDir = normalize(vec2(0.707, 0.707));\n" +
            "    float tlArc = pow(max(0.0, dot(dir, tlDir)), 1.65);\n" +
            "    float brArc = pow(max(0.0, dot(dir, brDir)), 1.80);\n" +
            "    float directionalWeight = tlArc * 0.85 + brArc * 0.68;\n" +
            "    float rimMask = clamp((thickOuterBand * 0.65 + wideInnerThickness * 0.45) * directionalWeight, 0.0, 0.92);\n" +
            "    half3 outRgb = mix(interiorRgb, vividRimTint, half(rimMask));\n" +
            "    return half4(outRgb * aa, half(aa));\n" +
            "}\n";

    // Subtle edge refraction shader for the icon itself when disc is touched/pressed
    private static final String AGSL_ICON_TOUCH_BEND =
            "uniform shader uIcon;\n" +
            "uniform vec2 uSize;\n" +
            "uniform float uTouchBend;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 maxCoord = max(uSize - vec2(1.0), vec2(1.0));\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    if (uTouchBend <= 0.001) {\n" +
            "        return uIcon.eval(clamp(fragCoord, vec2(0.0), maxCoord));\n" +
            "    }\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    // Gentle convex warp near the disc edge on touch\n" +
            "    float edgePull = smoothstep(0.32, 0.98, dist) * (0.24 * uTouchBend);\n" +
            "    vec2 warped = fragCoord - dir * (edgePull * radius);\n" +
            "    return uIcon.eval(clamp(warped, vec2(0.0), maxCoord));\n" +
            "}\n";

    private static final class CachedPatch {
        final int x;
        final int y;
        final int size;
        final Bitmap bitmap;

        CachedPatch(int x, int y, int size, Bitmap bitmap) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.bitmap = bitmap;
        }
    }

    private static final class TouchState {
        float bendProgress = 0f;
        ValueAnimator animator = null;
        float downRawY = 0f;
        boolean tracking = false;
    }

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> SIZED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> TRACKED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<View, CachedPatch> PATCH_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, TouchState> TOUCH_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final Paint BLUR_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint ICON_WARP_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);

    private static volatile Bitmap sWallpaperBitmap = null;
    private static volatile RuntimeShader sRefractionShader = null;
    private static volatile RuntimeShader sIconTouchShader = null;
    private static volatile boolean sShaderInitDone = false;

    private static void initShadersIfNeeded() {
        if (!sShaderInitDone) {
            sShaderInitDone = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    sRefractionShader = new RuntimeShader(AGSL_PLAIN_REFRACTION);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": Glass RuntimeShader init failed: " + t);
                    sRefractionShader = null;
                }
                try {
                    sIconTouchShader = new RuntimeShader(AGSL_ICON_TOUCH_BEND);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": IconTouch RuntimeShader init failed: " + t);
                    sIconTouchShader = null;
                }
            }
        }
    }

    private static RuntimeShader getRefractionShader() {
        initShadersIfNeeded();
        return sRefractionShader;
    }

    private static RuntimeShader getIconTouchShader() {
        initShadersIfNeeded();
        return sIconTouchShader;
    }

    private static TouchState getTouchState(View v) {
        TouchState st = TOUCH_STATES.get(v);
        if (st == null) {
            st = new TouchState();
            TOUCH_STATES.put(v, st);
        }
        return st;
    }

    private static void animateTouchBend(final View v, float target) {
        if (v == null) return;
        final TouchState st = getTouchState(v);
        if (st.animator != null) {
            st.animator.cancel();
        }
        if (Math.abs(st.bendProgress - target) < 0.01f) {
            st.bendProgress = target;
            v.invalidate();
            return;
        }
        ValueAnimator anim = ValueAnimator.ofFloat(st.bendProgress, target);
        anim.setDuration(target > 0.5f ? 120L : 170L);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                st.bendProgress = (Float) animation.getAnimatedValue();
                v.invalidate();
            }
        });
        st.animator = anim;
        anim.start();
    }

    public static void invalidateAllCachesAndRedraw() {
        sWallpaperBitmap = null;
        PATCH_CACHE.clear();
        synchronized (TRACKED_SHORTCUTS) {
            for (final View v : TRACKED_SHORTCUTS) {
                if (v != null) {
                    TouchState st = TOUCH_STATES.get(v);
                    if (st != null) st.bendProgress = 0f;
                    enforcePlainDiscState(v);
                    v.invalidate();
                    v.post(new Runnable() {
                        @Override
                        public void run() {
                            enforcePlainDiscState(v);
                            v.invalidate();
                        }
                    });
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            PATCH_CACHE.remove(v);
                            enforcePlainDiscState(v);
                            v.invalidate();
                        }
                    }, 180L);
                }
            }
        }
    }

    private static Bitmap ensureWallpaperBitmap(Context ctx) {
        if (sWallpaperBitmap != null && !sWallpaperBitmap.isRecycled()) {
            return sWallpaperBitmap;
        }
        if (ctx == null) return null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx.getApplicationContext());
            Drawable d = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    d = wm.getDrawable(WallpaperManager.FLAG_LOCK);
                } catch (Throwable ignored) {}
            }
            if (d == null) {
                d = wm.getDrawable();
            }
            if (d instanceof BitmapDrawable) {
                Bitmap raw = ((BitmapDrawable) d).getBitmap();
                if (raw != null && !raw.isRecycled()) {
                    sWallpaperBitmap = raw.copy(Bitmap.Config.ARGB_8888, false);
                    return sWallpaperBitmap;
                }
            }
            if (d != null && d.getIntrinsicWidth() > 0 && d.getIntrinsicHeight() > 0) {
                Bitmap b = Bitmap.createBitmap(
                        Math.min(d.getIntrinsicWidth(), 1080),
                        Math.min(d.getIntrinsicHeight(), 2400),
                        Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, c.getWidth(), c.getHeight());
                d.draw(c);
                sWallpaperBitmap = b;
                return sWallpaperBitmap;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": wallpaper fetch err: " + t);
        }
        return null;
    }

    private static Bitmap getOrRenderBlurredPatch(View v, int patchSize) {
        if (v == null || patchSize <= 0) return null;

        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int screenW = v.getResources() != null ? v.getResources().getDisplayMetrics().widthPixels : 1080;
        int screenH = v.getResources() != null ? v.getResources().getDisplayMetrics().heightPixels : 2400;
        if (screenW <= 0) screenW = 1080;
        if (screenH <= 0) screenH = 2400;

        int clampedX = Math.max(0, Math.min(screenW - patchSize, loc[0]));
        int clampedY = Math.max(0, Math.min(screenH - patchSize, loc[1]));

        CachedPatch cached = PATCH_CACHE.get(v);
        if (cached != null
                && cached.bitmap != null
                && !cached.bitmap.isRecycled()
                && cached.x == clampedX
                && cached.y == clampedY
                && cached.size == patchSize) {
            return cached.bitmap;
        }

        Bitmap wp = ensureWallpaperBitmap(v.getContext());
        if (wp == null || wp.isRecycled()) return null;

        float scaleX = (float) wp.getWidth() / (float) screenW;
        float scaleY = (float) wp.getHeight() / (float) screenH;

        int pad = 18;
        int srcLeft = Math.max(0, Math.round((clampedX - pad) * scaleX));
        int srcTop = Math.max(0, Math.round((clampedY - pad) * scaleY));
        int srcRight = Math.min(wp.getWidth(), Math.round((clampedX + patchSize + pad) * scaleX));
        int srcBottom = Math.min(wp.getHeight(), Math.round((clampedY + patchSize + pad) * scaleY));
        if (srcRight <= srcLeft || srcBottom <= srcTop) return null;

        Bitmap cropped = Bitmap.createBitmap(wp, srcLeft, srcTop, srcRight - srcLeft, srcBottom - srcTop);
        Bitmap target = Bitmap.createBitmap(patchSize + pad * 2, patchSize + pad * 2, Bitmap.Config.ARGB_8888);

        Canvas tc = new Canvas(target);
        tc.drawBitmap(cropped, null, new Rect(0, 0, target.getWidth(), target.getHeight()), BLUR_PAINT);
        fastBoxBlurInPlace(target, 2);

        if (cropped != wp) cropped.recycle();
        Bitmap finalPatch = Bitmap.createBitmap(target, pad, pad, patchSize, patchSize);
        target.recycle();

        PATCH_CACHE.put(v, new CachedPatch(clampedX, clampedY, patchSize, finalPatch));
        return finalPatch;
    }

    private static void fastBoxBlurInPlace(Bitmap bmp, int radius) {
        if (bmp == null || radius < 1) return;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] pix = new int[w * h];
        bmp.getPixels(pix, 0, w, 0, 0, w, h);
        int[] out = new int[w * h];

        int r = Math.min(radius, Math.min(w, h) / 2);
        int div = r * 2 + 1;

        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < h; y++) {
                int rowOff = y * w;
                int sumR = 0, sumG = 0, sumB = 0;
                for (int i = -r; i <= r; i++) {
                    int c = pix[rowOff + Math.min(w - 1, Math.max(0, i))];
                    sumR += (c >>> 16) & 0xff;
                    sumG += (c >>> 8) & 0xff;
                    sumB += c & 0xff;
                }
                for (int x = 0; x < w; x++) {
                    out[rowOff + x] = 0xff000000
                            | ((sumR / div) << 16)
                            | ((sumG / div) << 8)
                            | (sumB / div);
                    int addIdx = Math.min(w - 1, x + r + 1);
                    int remIdx = Math.max(0, x - r);
                    int cAdd = pix[rowOff + addIdx];
                    int cRem = pix[rowOff + remIdx];
                    sumR += ((cAdd >>> 16) & 0xff) - ((cRem >>> 16) & 0xff);
                    sumG += ((cAdd >>> 8) & 0xff) - ((cRem >>> 8) & 0xff);
                    sumB += (cAdd & 0xff) - (cRem & 0xff);
                }
            }
            for (int x = 0; x < w; x++) {
                int sumR = 0, sumG = 0, sumB = 0;
                for (int i = -r; i <= r; i++) {
                    int c = out[Math.min(h - 1, Math.max(0, i)) * w + x];
                    sumR += (c >>> 16) & 0xff;
                    sumG += (c >>> 8) & 0xff;
                    sumB += c & 0xff;
                }
                for (int y = 0; y < h; y++) {
                    pix[y * w + x] = 0xff000000
                            | ((sumR / div) << 16)
                            | ((sumG / div) << 8)
                            | (sumB / div);
                    int addIdx = Math.min(h - 1, y + r + 1);
                    int remIdx = Math.max(0, y - r);
                    int cAdd = out[addIdx * w + x];
                    int cRem = out[remIdx * w + x];
                    sumR += ((cAdd >>> 16) & 0xff) - ((cRem >>> 16) & 0xff);
                    sumG += ((cAdd >>> 8) & 0xff) - ((cRem >>> 8) & 0xff);
                    sumB += (cAdd & 0xff) - (cRem & 0xff);
                }
            }
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h);
    }

    private static int dpToPx(View v, float dp) {
        float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3.0f;
        return Math.round(dp * density);
    }

    private static Field findFieldUp(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static View getFieldView(Object obj, String fieldName) {
        try {
            Field f = findFieldUp(obj.getClass(), fieldName);
            if (f != null) {
                Object val = f.get(obj);
                if (val instanceof View) return (View) val;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static final ViewOutlineProvider FULL_OVAL_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            outline.setOval(0, 0, w, h);
        }
    };

    private static void enforcePlainDiscState(View v) {
        if (v == null) return;
        v.setWillNotDraw(false);
        if (v.getBackground() != null) {
            v.setBackground(null);
        }
        v.setPadding(0, 0, 0, 0);
        v.setOutlineProvider(FULL_OVAL_OUTLINE);
        v.setClipToOutline(true);
        if (v.getParent() instanceof ViewGroup) {
            ViewGroup p = (ViewGroup) v.getParent();
            p.setClipChildren(false);
            p.setClipToPadding(false);
        }
    }

    private static void setupShortcutView(View v, boolean isLeft) {
        if (v == null) return;
        TRACKED_SHORTCUTS.add(v);
        int sizePx = dpToPx(v, CIRCLE_DP);
        int inwardPx = dpToPx(v, INWARD_MARGIN_DP);
        int bottomPx = dpToPx(v, BOTTOM_MARGIN_DP);

        if (SIZED_SHORTCUTS.add(v)) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = sizePx;
                lp.height = sizePx;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.bottomMargin += bottomPx;
                    if (isLeft) {
                        mlp.setMarginStart(mlp.getMarginStart() + inwardPx);
                    } else {
                        mlp.setMarginEnd(mlp.getMarginEnd() + inwardPx);
                    }
                }
                v.setLayoutParams(lp);
            }
        }
        enforcePlainDiscState(v);
        v.invalidate();
    }

    private static void setupQuickToolView(Object qtvObj) {
        if (!(qtvObj instanceof ViewGroup)) return;
        ViewGroup qtv = (ViewGroup) qtvObj;
        qtv.setClipChildren(false);
        qtv.setClipToPadding(false);

        View frameLeft = getFieldView(qtv, "frameLeft");
        View frameRight = getFieldView(qtv, "frameRight");
        if (frameLeft != null && frameLeft.getVisibility() != View.GONE) {
            frameLeft.setVisibility(View.GONE);
        }
        if (frameRight != null && frameRight.getVisibility() != View.GONE) {
            frameRight.setVisibility(View.GONE);
        }

        setupShortcutView(getFieldView(qtv, "leftShortcut"), true);
        setupShortcutView(getFieldView(qtv, "rightShortcut"), false);
    }

    private static void drawShortcutContent(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        enforcePlainDiscState(v);

        int sizePx = Math.min(w, h);
        float left = (w - sizePx) * 0.5f;
        float top = (h - sizePx) * 0.5f;
        float radius = sizePx * 0.5f;

        int save = canvas.save();
        canvas.translate(left, top);

        Path circlePath = new Path();
        circlePath.addCircle(radius, radius, radius, Path.Direction.CW);
        canvas.clipPath(circlePath);

        Bitmap blurredPatch = getOrRenderBlurredPatch(v, sizePx);
        RuntimeShader shader = getRefractionShader();

        if (blurredPatch != null && !blurredPatch.isRecycled()) {
            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                BitmapShader bgShader = new BitmapShader(blurredPatch, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shader.setInputShader("uBg", bgShader);
                shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
                GLASS_PAINT.setShader(shader);
                canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, GLASS_PAINT);
                GLASS_PAINT.setShader(null);
            } else {
                canvas.drawBitmap(blurredPatch, null, new Rect(0, 0, sizePx, sizePx), BLUR_PAINT);
            }
        } else {
            GLASS_PAINT.setShader(null);
            GLASS_PAINT.setColor(0x44FFFFFF);
            canvas.drawCircle(radius, radius, radius, GLASS_PAINT);
        }

        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            if (d != null) {
                int iconSize = Math.round(sizePx * ICON_RATIO);
                int il = (sizePx - iconSize) / 2;
                int it = (sizePx - iconSize) / 2;
                d.setBounds(il, it, il + iconSize, it + iconSize);
                d.setColorFilter(WHITE_FILTER);
                d.setAlpha(255);

                TouchState ts = TOUCH_STATES.get(v);
                float bend = (ts != null) ? ts.bendProgress : 0f;
                RuntimeShader iconShader = getIconTouchShader();

                if (bend > 0.01f && iconShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Bitmap iconBmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
                    Canvas ic = new Canvas(iconBmp);
                    d.draw(ic);
                    BitmapShader is = new BitmapShader(iconBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    iconShader.setInputShader("uIcon", is);
                    iconShader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
                    iconShader.setFloatUniform("uTouchBend", bend);
                    ICON_WARP_PAINT.setShader(iconShader);
                    canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, ICON_WARP_PAINT);
                    ICON_WARP_PAINT.setShader(null);
                    iconBmp.recycle();
                } else {
                    d.draw(canvas);
                }
            }
        }

        canvas.restoreToCount(save);
    }

    private static MotionEvent remapMotionForShortSwipe(View view, MotionEvent ev) {
        if (view == null || ev == null) return null;
        TouchState ts = getTouchState(view);
        int action = ev.getActionMasked();
        float dampPx = dpToPx(view, TOUCH_TAP_DAMP_DP);

        if (action == MotionEvent.ACTION_DOWN) {
            ts.downRawY = ev.getRawY();
            ts.tracking = true;
            return null;
        }
        if (!ts.tracking) return null;

        if (action == MotionEvent.ACTION_MOVE) {
            float rawDy = ev.getRawY() - ts.downRawY; // negative when swiping up
            float absDy = Math.abs(rawDy);
            float mappedDy;
            if (absDy <= dampPx) {
                // Dampen initial tap/micro-jitter so a simple tap barely slides up
                mappedDy = rawDy * 0.10f;
            } else {
                // Amplify upward swipe past tap zone so much shorter drag triggers shortcut
                float extra = (absDy - dampPx) * SWIPE_GAIN;
                mappedDy = Math.copySign(dampPx * 0.10f + extra, rawDy);
            }
            float deltaShift = mappedDy - rawDy;
            MotionEvent copy = MotionEvent.obtain(ev);
            copy.offsetLocation(0f, deltaShift);
            return copy;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float rawDy = ev.getRawY() - ts.downRawY;
            float absDy = Math.abs(rawDy);
            ts.tracking = false;
            if (absDy > dampPx) {
                float mappedDy = Math.copySign(dampPx * 0.10f + (absDy - dampPx) * SWIPE_GAIN, rawDy);
                MotionEvent copy = MotionEvent.obtain(ev);
                copy.offsetLocation(0f, mappedDy - rawDy);
                return copy;
            }
        }
        return null;
    }

    private static void patchClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls != null) {
            XposedBridge.log(TAG + ": hooked QuickToolView in " + tag);
            String[] qtvMethods = {
                    "onFinishInflate",
                    "onAttachedToWindow",
                    "onWindowFocusChanged",
                    "onVisibilityChanged",
                    "updateIconByInfo",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateShortcutBackground",
                    "updateQuickToolViewAnim",
                    "tryUpdateQuickToolViewVisible",
                    "updateEditState",
                    "initToThemeEdit"
            };
            for (final String m : qtvMethods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            setupQuickToolView(param.thisObject);
                            invalidateAllCachesAndRedraw();
                        }
                    });
                } catch (Throwable ignored) {}
            }

            // Shorter swipe-up threshold & reduced initial tap slide-up on QuickToolView
            for (final String touchMethod : new String[]{"dispatchTouchEvent", "onTouchEvent"}) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, touchMethod, new XC_MethodHook() {
                        private MotionEvent remappedCopy = null;

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View
                                    && param.args != null
                                    && param.args.length > 0
                                    && param.args[0] instanceof MotionEvent) {
                                remappedCopy = remapMotionForShortSwipe((View) param.thisObject, (MotionEvent) param.args[0]);
                                if (remappedCopy != null) {
                                    param.args[0] = remappedCopy;
                                }
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (remappedCopy != null) {
                                remappedCopy.recycle();
                                remappedCopy = null;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            XposedBridge.log(TAG + ": hooked ShortcutIcon in " + tag);

            // Damp native touch-down upward bounce on ShortcutIcon so touch lift stays minimal
            try {
                XposedBridge.hookAllMethods(iconCls, "setTranslationY", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Float) {
                            View sv = (View) param.thisObject;
                            float ty = (Float) param.args[0];
                            float maxTapLift = dpToPx(sv, 4f);
                            // Native tap-down bounce lifts icon ~12-20dp upward; clamp that to 2.5dp while keeping full swipe translation
                            if (ty < 0f && Math.abs(ty) < dpToPx(sv, 24f)) {
                                param.args[0] = Math.max(-maxTapLift * 0.6f, ty * 0.18f);
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            // Trigger subtle edge-bend animation on icon when disc is touched/released
            try {
                XposedBridge.hookAllMethods(iconCls, "dispatchTouchEvent", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof MotionEvent) {
                            View sv = (View) param.thisObject;
                            int act = ((MotionEvent) param.args[0]).getActionMasked();
                            if (act == MotionEvent.ACTION_DOWN) {
                                animateTouchBend(sv, 1.0f);
                            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                                animateTouchBend(sv, 0.0f);
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            String[] lifecycleMethods = {
                    "onAttachedToWindow",
                    "onWindowFocusChanged",
                    "onVisibilityChanged",
                    "onLayout",
                    "setImageDrawable",
                    "setImageAlpha",
                    "setViewsColor"
            };
            for (final String lm : lifecycleMethods) {
                try {
                    XposedBridge.hookAllMethods(iconCls, lm, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View) {
                                final View sv = (View) param.thisObject;
                                TRACKED_SHORTCUTS.add(sv);
                                PATCH_CACHE.remove(sv);
                                enforcePlainDiscState(sv);
                                sv.invalidate();
                                sv.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        PATCH_CACHE.remove(sv);
                                        enforcePlainDiscState(sv);
                                        sv.invalidate();
                                    }
                                });
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            try {
                XposedBridge.hookAllMethods(iconCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            TRACKED_SHORTCUTS.add(v);
                            drawShortcutContent(v, (Canvas) param.args[0]);
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!"com.android.systemui".equals(pkg) && !"com.vivo.systemuiplugin".equals(pkg)) return;

        patchClassLoader(lpparam.classLoader, pkg);

        if ("com.android.systemui".equals(pkg)) {
            XC_MethodHook clHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ClassLoader) {
                        patchClassLoader((ClassLoader) param.thisObject, "dynamicCL");
                    }
                }
            };
            try {
                XposedBridge.hookAllConstructors(PathClassLoader.class, clHook);
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllConstructors(DexClassLoader.class, clHook);
            } catch (Throwable ignored) {}
        }
    }
}
