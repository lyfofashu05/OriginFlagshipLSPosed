package com.lyfofashu05.originflagship;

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
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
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
    private static final float BLUR_SIGMA = 16f;

    // Noticeably thick (~12px) adaptive blur-colored glass rim (high saturation + brightness of underlying blur, like widgets)
    private static final String AGSL_PLAIN_REFRACTION =
            "uniform shader uBg;\n" +
            "uniform vec2 uSize;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.985, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    // Max optical bevel & convex lens refraction (preserved)\n" +
            "    float domeCurve = pow(clamp(dist, 0.0, 1.0), 1.05);\n" +
            "    float edgeWall = smoothstep(0.54, 1.0, dist);\n" +
            "    float bendAmount = domeCurve * 0.82 + pow(edgeWall, 1.15) * 0.52;\n" +
            "    vec2 refractedCoord = fragCoord - dir * (bendAmount * radius);\n" +
            "    refractedCoord = clamp(refractedCoord, vec2(0.0), uSize - vec2(1.0));\n" +
            "    float caShift = smoothstep(0.28, 0.98, dist) * 5.8;\n" +
            "    half rCh = uBg.eval(clamp(refractedCoord + dir * caShift, vec2(0.0), uSize - vec2(1.0))).r;\n" +
            "    half gCh = uBg.eval(refractedCoord).g;\n" +
            "    half bCh = uBg.eval(clamp(refractedCoord - dir * caShift, vec2(0.0), uSize - vec2(1.0))).b;\n" +
            "    half3 baseRgb = half3(rCh, gCh, bCh);\n" +
            "    // Interior blur: exact 1.22 saturation with 100% stock brightness\n" +
            "    half luma = dot(baseRgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    half3 interiorRgb = clamp(mix(half3(luma), baseRgb, half(1.22)), half3(0.0), half3(1.0));\n" +
            "    // Adaptive widget-style rim color: boosted saturation (1.90x) + boosted brightness of underlying blur color\n" +
            "    half3 vividRimTint = clamp(mix(half3(luma), baseRgb, half(1.90)) * half(1.48) + half3(0.14), half3(0.0), half3(1.0));\n" +
            "    // Very thick, noticeable glass rim (~4.5px bright outer band + ~12.5px smooth inward thickness)\n" +
            "    float pixelDistFromEdge = (1.0 - dist) * radius;\n" +
            "    float thickOuterBand = smoothstep(4.8, 0.0, pixelDistFromEdge);\n" +
            "    float wideInnerThickness = smoothstep(13.0, 1.5, pixelDistFromEdge);\n" +
            "    vec2 tlDir = normalize(vec2(-0.707, -0.707));\n" +
            "    vec2 brDir = normalize(vec2(0.707, 0.707));\n" +
            "    float tlArc = pow(max(0.0, dot(dir, tlDir)), 0.95);\n" +
            "    float brArc = pow(max(0.0, dot(dir, brDir)), 1.05);\n" +
            "    float directionalWeight = 0.28 + tlArc * 0.56 + brArc * 0.44;\n" +
            "    float rimMask = clamp((thickOuterBand * 0.65 + wideInnerThickness * 0.45) * directionalWeight, 0.0, 0.92);\n" +
            "    half3 outRgb = mix(interiorRgb, vividRimTint, half(rimMask));\n" +
            "    return half4(outRgb * aa, half(aa));\n" +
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

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> SIZED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> TRACKED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<View, CachedPatch> PATCH_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final Paint BLUR_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);

    private static volatile Bitmap sWallpaperBitmap = null;
    private static volatile RuntimeShader sRefractionShader = null;
    private static volatile boolean sShaderInitDone = false;

    private static RuntimeShader getRefractionShader() {
        if (!sShaderInitDone) {
            sShaderInitDone = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    sRefractionShader = new RuntimeShader(AGSL_PLAIN_REFRACTION);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RuntimeShader init failed: " + t);
                    sRefractionShader = null;
                }
            }
        }
        return sRefractionShader;
    }

    public static void invalidateAllCachesAndRedraw() {
        sWallpaperBitmap = null;
        PATCH_CACHE.clear();
        synchronized (TRACKED_SHORTCUTS) {
            for (final View v : TRACKED_SHORTCUTS) {
                if (v != null) {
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

        // If view is currently off-screen during a swipe transition, clamp to resting screen bounds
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

        int pad = Math.round(BLUR_SIGMA * 2.5f);
        int srcLeft = Math.max(0, Math.round((clampedX - pad) * scaleX));
        int srcTop = Math.max(0, Math.round((clampedY - pad) * scaleY));
        int srcRight = Math.min(wp.getWidth(), Math.round((clampedX + patchSize + pad) * scaleX));
        int srcBottom = Math.min(wp.getHeight(), Math.round((clampedY + patchSize + pad) * scaleY));
        if (srcRight <= srcLeft || srcBottom <= srcTop) return null;

        Bitmap cropped = Bitmap.createBitmap(wp, srcLeft, srcTop, srcRight - srcLeft, srcBottom - srcTop);
        Bitmap target = Bitmap.createBitmap(patchSize + pad * 2, patchSize + pad * 2, Bitmap.Config.ARGB_8888);

        Canvas tc = new Canvas(target);
        tc.drawBitmap(cropped, null, new Rect(0, 0, target.getWidth(), target.getHeight()), BLUR_PAINT);
        fastBoxBlurInPlace(target, 11);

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
                d.draw(canvas);
            }
        }

        canvas.restoreToCount(save);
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
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            XposedBridge.log(TAG + ": hooked ShortcutIcon in " + tag);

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
