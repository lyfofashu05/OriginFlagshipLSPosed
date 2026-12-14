package com.lyfofashu05.originflagship;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.app.WallpaperManager;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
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

public class LauncherRecentsFlagshipHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLauncherLiquidGlass";

    private static final Set<String> TARGET_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.launcher3",
            "com.bbk.launcher2",
            "com.vivo.upslide",
            "com.android.systemui",
            "com.vivo.systemuiplugin"
    ));

    private static final Set<String> LAUNCHER_ONLY_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.launcher3",
            "com.bbk.launcher2",
            "com.vivo.upslide"
    ));

    // Rounded-Rect / Capsule A16 Liquid Glass AGSL Shader (Dock, Folders):
    // - Live wallpaper sampling with MAX convex lens magnification + MAX curved meniscus edge refraction
    // - Zero uniform 360 white stroke; ONLY Top-Left & Bottom-Right sharp-outer + soft-inner rim
    // - Smooth crystal interior (zero white glint/shade)
    private static final String AGSL_ROUND_BOX_LIQUID_GLASS =
            "uniform shader uWallpaper;\n" +
            "uniform float2 uViewPos;\n" +
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDarkBg;\n" +
            "uniform float uAlphaScale;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "half4 sampleLight5(float2 uv, float rad) {\n" +
            "    half4 s = uWallpaper.eval(uv) * 0.40;\n" +
            "    s += uWallpaper.eval(uv + float2( rad,  rad)) * 0.15;\n" +
            "    s += uWallpaper.eval(uv + float2(-rad,  rad)) * 0.15;\n" +
            "    s += uWallpaper.eval(uv + float2( rad, -rad)) * 0.15;\n" +
            "    s += uWallpaper.eval(uv + float2(-rad, -rad)) * 0.15;\n" +
            "    return s;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float d = sdRoundBox(rel, halfSize, r);\n" +
            "\n" +
            "    float inside = smoothstep(0.6, -0.6, d);\n" +
            "    if (inside <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float eps = 1.0;\n" +
            "    float2 n2 = normalize(float2(\n" +
            "        sdRoundBox(rel + float2(eps, 0.0), halfSize, r) - sdRoundBox(rel - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(rel + float2(0.0, eps), halfSize, r) - sdRoundBox(rel - float2(0.0, eps), halfSize, r)\n" +
            "    ) + float2(0.0001));\n" +
            "\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float edgeDist = clamp(-d, 0.0, minHalf);\n" +
            "    float normEdge = 1.0 - (edgeDist / minHalf); // 0 at center, 1 at outer edge\n" +
            "\n" +
            "    // MAX convex lens magnification in interior + MAX meniscus edge refraction pull\n" +
            "    float lensZoom = mix(0.64, 1.0, pow(clamp(normEdge, 0.0, 1.0), 1.8));\n" +
            "    float meniscusCurve = pow(clamp(normEdge, 0.0, 1.0), 2.35);\n" +
            "    float edgePull = 0.56 * minHalf * meniscusCurve;\n" +
            "    float2 baseUv = uViewPos + center + rel * lensZoom - n2 * edgePull;\n" +
            "\n" +
            "    // Chromatic dispersion along curved meniscus edge\n" +
            "    float caShift = smoothstep(0.45, 0.99, normEdge) * 4.5;\n" +
            "    half rCh = sampleLight5(baseUv + n2 * caShift, 4.5).r;\n" +
            "    half gCh = sampleLight5(baseUv, 4.5).g;\n" +
            "    half bCh = sampleLight5(baseUv - n2 * caShift, 4.5).b;\n" +
            "    half3 glass = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(1.32)), half3(0.0), half3(1.0));\n" +
            "    half3 bodyTint = mix(half3(0.97, 0.99, 1.0), half3(0.08, 0.11, 0.17), darkMode);\n" +
            "    glass = mix(glass, bodyTint, half(0.07));\n" +
            "\n" +
            "    // ONLY Top-Left & Bottom-Right sharp-outer + soft-inner rim (ZERO 360 uniform stroke)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 3.2);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.8);\n" +
            "    float arcWeight = tlArc * 0.92 + brArc * 0.66;\n" +
            "\n" +
            "    float sharpOuter = smoothstep(-2.0, 0.0, d);\n" +
            "    float softInner  = smoothstep(-13.0, -1.6, d) * (1.0 - smoothstep(-1.6, 0.0, d));\n" +
            "    float rimIntensity = (sharpOuter * 0.92 + softInner * 0.34) * arcWeight;\n" +
            "\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismRim = clamp(prismRim / max(half(tlArc + brArc), half(0.001)), half3(0.86), half3(1.05));\n" +
            "    glass += prismRim * half(rimIntensity);\n" +
            "\n" +
            "    float alpha = inside * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(alpha), half(alpha));\n" +
            "}\n";

    // Circular A16 Liquid Glass AGSL Shader for Recents 'X' (Clear-All) Button:
    // - Identical to Lockscreen Shortcut Glass: max convex lens + max meniscus refraction + TL/BR rim only
    private static final String AGSL_CIRCLE_LIQUID_GLASS =
            "uniform shader uWallpaper;\n" +
            "uniform float2 uViewPos;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uIsDark;\n" +
            "\n" +
            "half4 sampleLight5(float2 uv, float rad) {\n" +
            "    half4 s = uWallpaper.eval(uv) * 0.40;\n" +
            "    s += uWallpaper.eval(uv + float2( rad,  rad)) * 0.15;\n" +
            "    s += uWallpaper.eval(uv + float2(-rad,  rad)) * 0.15;\n" +
            "    s += uWallpaper.eval(uv + float2( rad, -rad)) * 0.15;\n" +
            "    s += uWallpaper.eval(uv + float2(-rad, -rad)) * 0.15;\n" +
            "    return s;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 center = uSize * 0.5;\n" +
            "    float radius = max(min(uSize.x, uSize.y) * 0.5, 1.0);\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float2 p = rel / radius;\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.982, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float2 dir = dist > 0.0001 ? normalize(p) : float2(0.0, -1.0);\n" +
            "    float lensZoom = mix(0.64, 1.0, pow(clamp(dist, 0.0, 1.0), 1.75));\n" +
            "    float meniscusCurve = pow(clamp(dist, 0.0, 1.0), 2.30);\n" +
            "    float edgePull = 0.60 * radius * meniscusCurve;\n" +
            "    float2 baseUv = uViewPos + center + rel * lensZoom - dir * edgePull;\n" +
            "\n" +
            "    float caShift = smoothstep(0.40, 0.99, dist) * 5.0;\n" +
            "    half rCh = sampleLight5(baseUv + dir * caShift, 4.5).r;\n" +
            "    half gCh = sampleLight5(baseUv, 4.5).g;\n" +
            "    half bCh = sampleLight5(baseUv - dir * caShift, 4.5).b;\n" +
            "    half3 glass = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(1.34)), half3(0.0), half3(1.0));\n" +
            "    half3 bodyTint = uIsDark > 0.5 ? half3(0.09, 0.12, 0.18) : half3(0.97, 0.99, 1.0);\n" +
            "    glass = mix(glass, bodyTint, half(0.08));\n" +
            "\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(dir, tlDir)), 3.2);\n" +
            "    float brArc = pow(max(0.0, dot(dir, brDir)), 3.8);\n" +
            "    float arcWeight = tlArc * 0.90 + brArc * 0.64;\n" +
            "\n" +
            "    float pxFromEdge = (1.0 - dist) * radius;\n" +
            "    float sharpOuter = smoothstep(2.1, 0.0, pxFromEdge);\n" +
            "    float softInner  = smoothstep(13.5, 1.6, pxFromEdge) * (1.0 - smoothstep(1.6, 0.0, pxFromEdge));\n" +
            "    float rimIntensity = (sharpOuter * 0.92 + softInner * 0.34) * arcWeight;\n" +
            "\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismRim = clamp(prismRim / max(half(tlArc + brArc), half(0.001)), half3(0.86), half3(1.05));\n" +
            "    glass += prismRim * half(rimIntensity);\n" +
            "\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(aa), half(aa));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> CLEAR_ALL_HOOKED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile RuntimeShader sRoundBoxShader = null;
    private static volatile RuntimeShader sCircleShader = null;
    private static volatile boolean sShaderFailed = false;
    private static volatile boolean sIsDarkGlobal = true;

    private static volatile BitmapShader sWallpaperShader = null;
    private static volatile Bitmap sScaledWallpaper = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile long sLastWpAttemptMs = 0L;

    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint WP_SCALE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private static final ThreadLocal<Integer> sDockDrawDepth = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Float> sDockStockRadius = ThreadLocal.withInitial(() -> -1f);
    private static final ThreadLocal<Float> sDockAlpha = ThreadLocal.withInitial(() -> 1f);
    private static final ThreadLocal<Boolean> sDockDrewGlass = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<RectF> sTmpRect = ThreadLocal.withInitial(RectF::new);

    private static final Map<String, String[]> R8_TRUE_METHODS = new HashMap<>();
    private static final Map<String, String[]> R8_FALSE_METHODS = new HashMap<>();

    static {
        // Keep ALL flagship capability gates TRUE so flagship Launcher options & morph animations stay unlocked
        R8_TRUE_METHODS.put("c2.gdb", new String[]{
                "a", "b", "d", "e", "f", "g", "gdb", "gdc", "gdg",
                "gdi", "gdj", "gdk", "gdn", "gdo", "gdv", "gdw", "gdy", "gdz", "i", "j", "k"
        });
        R8_FALSE_METHODS.put("c2.gdb", new String[]{"c", "gdd", "gdx", "h"});

        R8_TRUE_METHODS.put("n1.gdc", new String[]{
                "a", "gdu", "gdy", "l0", "m0", "n0", "o0", "s0", "gdv", "gds", "gdt", "q0", "k0"
        });

        R8_TRUE_METHODS.put("com.bbk.launcher2.environment.LauncherEnvironmentManagerMain", new String[]{
                "T9", "V9", "Ka", "mb", "nb", "i3"
        });

        R8_TRUE_METHODS.put("com.originui.core.utils.VBlurUtils", new String[]{
                "gdd", "gde", "gdf", "gdg", "gdr", "gds", "gdt", "gdu", "gdv",
                "d", "e", "f", "q", "r", "s", "t", "u",
                "isOriginUiSupportBlur", "isSystemSupportBlur",
                "getGlobalBlurEnabled", "getGlobalViewBlurEnabled", "isSystemBlurSwitchOpened"
        });

        R8_TRUE_METHODS.put("com.android.quickstep.gesture.TransitionBlurType", new String[]{
                "isAllScreenDynamicBlur", "isOnlyRecentsDynamicBlur"
        });
        R8_FALSE_METHODS.put("com.android.quickstep.gesture.TransitionBlurType", new String[]{
                "isOnlyRecentsStaticBlur"
        });

        R8_FALSE_METHODS.put("com.android.quickstep.utils.FeatureUtils", new String[]{
                "isAnimationGrade2", "isAnimationGrade3", "isAnimationGrade3Or4", "isAnimationGrade4"
        });
        R8_TRUE_METHODS.put("com.android.quickstep.utils.FeatureUtils", new String[]{
                "isAnimationGrade1", "shouldSupportAnimationTrial"
        });
    }

    private static volatile boolean sGlobalInstalled = false;

    private static RuntimeShader getRoundBoxShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sRoundBoxShader == null) {
            try {
                sRoundBoxShader = new RuntimeShader(AGSL_ROUND_BOX_LIQUID_GLASS);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": RoundBox AGSL init failed: " + t);
            }
        }
        return sRoundBoxShader;
    }

    private static RuntimeShader getCircleShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sCircleShader == null) {
            try {
                sCircleShader = new RuntimeShader(AGSL_CIRCLE_LIQUID_GLASS);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": Circle AGSL init failed: " + t);
            }
        }
        return sCircleShader;
    }

    private static void syncTheme(View v) {
        if (v == null || v.getResources() == null) return;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        sIsDarkGlobal = (mode == Configuration.UI_MODE_NIGHT_YES);
    }

    private static synchronized BitmapShader ensureHomeWallpaperShader(View anchor) {
        if (anchor == null) return null;
        int sw = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().widthPixels : 1080;
        int sh = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().heightPixels : 2400;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        if (sWallpaperShader != null && sScaledWallpaper != null && !sScaledWallpaper.isRecycled()
                && sWpW == sw && sWpH == sh) {
            return sWallpaperShader;
        }

        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastWpAttemptMs < 2000L && sWallpaperShader != null) {
            return sWallpaperShader;
        }
        sLastWpAttemptMs = now;

        Context ctx = anchor.getContext();
        if (ctx == null) return sWallpaperShader;

        Bitmap raw = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx.getApplicationContext());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ParcelFileDescriptor pfd = null;
                try {
                    pfd = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM);
                    if (pfd != null) {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                        raw = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
                }
            }
            if (raw == null) {
                Drawable d = null;
                try { d = wm.peekDrawable(); } catch (Throwable ignored) {}
                if (d == null) try { d = wm.getDrawable(); } catch (Throwable ignored) {}
                if (d instanceof BitmapDrawable) {
                    Bitmap b = ((BitmapDrawable) d).getBitmap();
                    if (b != null && !b.isRecycled()) raw = b.copy(Bitmap.Config.ARGB_8888, false);
                } else if (d != null && d.getIntrinsicWidth() > 16 && d.getIntrinsicHeight() > 16) {
                    raw = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(raw);
                    d.setBounds(0, 0, sw, sh);
                    d.draw(c);
                }
            }
        } catch (Throwable ignored) {}

        if (raw == null || raw.isRecycled() || raw.getWidth() <= 16 || raw.getHeight() <= 16) {
            return sWallpaperShader;
        }

        try {
            Bitmap scaled = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(scaled);
            float scale = Math.max((float) sw / raw.getWidth(), (float) sh / raw.getHeight());
            float dx = (sw - raw.getWidth() * scale) * 0.5f;
            float dy = (sh - raw.getHeight() * scale) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            sc.drawBitmap(raw, m, WP_SCALE_PAINT);
            raw.recycle();

            sScaledWallpaper = scaled;
            sWpW = sw;
            sWpH = sh;
            sWallpaperShader = new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        } catch (Throwable ignored) {}

        return sWallpaperShader;
    }

    private static BitmapShader getFallbackSolidShader() {
        Bitmap b = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        b.eraseColor(sIsDarkGlobal ? 0xFF141B29 : 0xFFE8F0FA);
        return new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    private static void drawRoundBoxLiquidGlass(Canvas canvas, View v, float l, float t, float r, float b, float radius, float alpha) {
        if (canvas == null || v == null || r <= l || b <= t || alpha <= 0.01f) return;
        RuntimeShader shader = getRoundBoxShader();
        if (shader == null) return;
        syncTheme(v);
        BitmapShader wp = ensureHomeWallpaperShader(v);
        if (wp == null) wp = getFallbackSolidShader();

        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        float effRadius = (radius > 0f) ? radius : (b - t) * 0.5f;

        shader.setInputShader("uWallpaper", wp);
        shader.setFloatUniform("uViewPos", (float) loc[0], (float) loc[1]);
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", sIsDarkGlobal ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alpha)));
        GLASS_PAINT.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, GLASS_PAINT);
        GLASS_PAINT.setShader(null);
    }

    private static void drawCircleLiquidGlass(Canvas canvas, View v) {
        if (canvas == null || v == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        RuntimeShader shader = getCircleShader();
        if (shader == null) return;
        syncTheme(v);
        BitmapShader wp = ensureHomeWallpaperShader(v);
        if (wp == null) wp = getFallbackSolidShader();

        int sizePx = Math.min(w, h);
        float left = (w - sizePx) * 0.5f;
        float top = (h - sizePx) * 0.5f;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);

        int save = canvas.save();
        canvas.translate(left, top);
        shader.setInputShader("uWallpaper", wp);
        shader.setFloatUniform("uViewPos", loc[0] + left, loc[1] + top);
        shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
        shader.setFloatUniform("uIsDark", sIsDarkGlobal ? 1.0f : 0.0f);
        GLASS_PAINT.setShader(shader);
        canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, GLASS_PAINT);
        GLASS_PAINT.setShader(null);
        canvas.restoreToCount(save);
    }

    private static void injectDockShaderBefore(XC_MethodHook.MethodHookParam param, View host, Paint p, float l, float t, float r, float b, float drawRx) {
        if (p == null) return;
        // Suppress uniform white STROKE border on Dock (NinePatchInsideBlurView.gde)
        if (p.getStyle() == Paint.Style.STROKE) {
            param.setObjectExtra("agsl_paint", p);
            param.setObjectExtra("agsl_alpha", p.getAlpha());
            p.setAlpha(0);
            return;
        }
        if (r <= l || b <= t) return;
        RuntimeShader shader = getRoundBoxShader();
        if (shader == null) return;

        BitmapShader wp = ensureHomeWallpaperShader(host);
        if (wp == null) wp = getFallbackSolidShader();

        float stockR = sDockStockRadius.get();
        float effRadius = (drawRx > 0f) ? drawRx : (stockR > 0f ? stockR : (b - t) * 0.5f);
        int[] loc = new int[2];
        if (host != null) host.getLocationOnScreen(loc);

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setInputShader("uWallpaper", wp);
        shader.setFloatUniform("uViewPos", (float) loc[0], (float) loc[1]);
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", sIsDarkGlobal ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", sDockAlpha.get());
        p.setShader(shader);
        p.setColor(Color.WHITE);
        p.setAlpha(255);
        sDockDrewGlass.set(true);
    }

    private static void restoreDockShaderAfter(XC_MethodHook.MethodHookParam param) {
        Object pObj = param.getObjectExtra("agsl_paint");
        if (!(pObj instanceof Paint)) return;
        Paint p = (Paint) pObj;
        Object sObj = param.getObjectExtra("agsl_shader");
        if (sObj != null || param.getObjectExtra("agsl_color") != null) {
            p.setShader((Shader) sObj);
        }
        Object cObj = param.getObjectExtra("agsl_color");
        if (cObj instanceof Integer) p.setColor((Integer) cObj);
        Object aObj = param.getObjectExtra("agsl_alpha");
        if (aObj instanceof Integer) p.setAlpha((Integer) aObj);
    }

    private static final ThreadLocal<View> sCurrentDockView = new ThreadLocal<>();

    private static void hookDockCanvasClass(Class<?> canvasCls) {
        if (canvasCls == null) return;

        try {
            XposedHelpers.findAndHookMethod(canvasCls, "drawRoundRect",
                    RectF.class, float.class, float.class, Paint.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (sDockDrawDepth.get() <= 0) return;
                            RectF rf = (RectF) param.args[0];
                            float rx = (Float) param.args[1];
                            Paint p = (Paint) param.args[3];
                            if (rf != null) {
                                injectDockShaderBefore(param, sCurrentDockView.get(), p, rf.left, rf.top, rf.right, rf.bottom, rx);
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            restoreDockShaderAfter(param);
                        }
                    });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(canvasCls, "drawRoundRect",
                    float.class, float.class, float.class, float.class, float.class, float.class, Paint.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (sDockDrawDepth.get() <= 0) return;
                            Paint p = (Paint) param.args[6];
                            injectDockShaderBefore(param, sCurrentDockView.get(), p,
                                    (Float) param.args[0], (Float) param.args[1],
                                    (Float) param.args[2], (Float) param.args[3],
                                    (Float) param.args[4]);
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            restoreDockShaderAfter(param);
                        }
                    });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(canvasCls, "drawPath", Path.class, Paint.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sDockDrawDepth.get() <= 0) return;
                    Path path = (Path) param.args[0];
                    Paint p = (Paint) param.args[1];
                    if (path != null) {
                        RectF rf = sTmpRect.get();
                        path.computeBounds(rf, true);
                        injectDockShaderBefore(param, sCurrentDockView.get(), p, rf.left, rf.top, rf.right, rf.bottom, -1f);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    restoreDockShaderAfter(param);
                }
            });
        } catch (Throwable ignored) {}
    }

    /**
     * Aggressively lightens Vivo's VBlurParams (uf.gdf) so Recents & Drawer run at 120fps without heavy GPU blur.
     */
    private static void lightenVBlurParamsObject(Object paramsObj) {
        if (paramsObj == null) return;
        Class<?> c = paramsObj.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                try {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    if (f.getType() == float.class) {
                        float val = f.getFloat(paramsObj);
                        if (val > 4.5f) {
                            f.setFloat(paramsObj, 4.5f);
                        } else if (val > 0.25f && val <= 1.0f) {
                            f.setFloat(paramsObj, 0.25f);
                        }
                    } else if (f.getType() == int.class) {
                        int iv = f.getInt(paramsObj);
                        if (iv >= 12 && iv <= 500) {
                            f.setInt(paramsObj, 6);
                        }
                    }
                } catch (Throwable ignored) {}
            }
            c = c.getSuperclass();
        }
    }

    private static void installCleanCapabilityHooks(String pkg) {
        if (sGlobalInstalled) return;
        sGlobalInstalled = true;

        // 1. Vivo FtFeature capability registration (unlocks all flagship Launcher options)
        Class<?> ftCls = XposedHelpers.findClassIfExists("android.util.FtFeature", null);
        if (ftCls != null) {
            try {
                XposedBridge.hookAllMethods(ftCls, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args == null) return;
                        for (Object arg : param.args) {
                            if (arg instanceof String) {
                                String low = ((String) arg).toLowerCase();
                                if ((low.contains("realtimeblur") || low.contains("nativeblur")
                                        || low.contains("motionblur") || low.contains("windowdeformblur")
                                        || low.contains("spacesystem") || low.contains("originui.feature")
                                        || low.contains("vglasseffect") || low.contains("systemeffect")
                                        || low.contains("upslide.back.hiboard"))
                                        && !low.contains("disable") && !low.contains("forbid")) {
                                    param.setResult(true);
                                    return;
                                }
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(ftCls, "getFeatureAttribute", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length >= 2) {
                            String f = String.valueOf(param.args[0]);
                            String a = String.valueOf(param.args[1]);
                            if (a.equals("support_blur") || a.equals("is_support_realblur")) {
                                param.setResult("1");
                            } else if (a.equals("version") && (f.equals("vivo.software.spacesystem")
                                    || f.equals("vivo.software.realtimeblur")
                                    || f.equals("vivo.software.systemeffect"))) {
                                param.setResult("4");
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 2. WindowManager cross-window blur, SpaceSystemMode, and FtBuild tier 1
        Class<?> wmCls = XposedHelpers.findClassIfExists("android.view.WindowManager", null);
        if (wmCls != null) {
            try {
                XposedBridge.hookAllMethods(wmCls, "isCrossWindowBlurEnabled", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                            param.setResult(true);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        try {
            XposedBridge.hookAllMethods(Configuration.class, "getSpaceSystemMode", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                        param.setResult(2);
                    }
                }
            });
        } catch (Throwable ignored) {}

        Class<?> ftBuildCls = XposedHelpers.findClassIfExists("android.os.FtBuild", null);
        if (ftBuildCls != null) {
            try {
                XposedBridge.hookAllMethods(ftBuildCls, "getTierLevel", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                            param.setResult(1);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 3. Clamp native SurfaceControl, Window, RenderEffect, and hidden View blur methods inside Launcher/UpSlide
        if (LAUNCHER_ONLY_PACKAGES.contains(pkg)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    XposedBridge.hookAllMethods(RenderEffect.class, "createBlurEffect", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length >= 2) {
                                if (param.args[0] instanceof Float && (Float) param.args[0] > 4.5f) param.args[0] = 4.5f;
                                if (param.args[1] instanceof Float && (Float) param.args[1] > 4.5f) param.args[1] = 4.5f;
                            }
                        }
                    });
                } catch (Throwable ignored) {}

                try {
                    XposedBridge.hookAllMethods(SurfaceControl.Transaction.class, "setBackgroundBlurRadius", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length >= 2 && param.args[1] instanceof Integer) {
                                int r = (Integer) param.args[1];
                                if (r > 6) param.args[1] = 6;
                            }
                        }
                    });
                } catch (Throwable ignored) {}

                try {
                    XposedBridge.hookAllMethods(Window.class, "setBackgroundBlurRadius", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                                int r = (Integer) param.args[0];
                                if (r > 6) param.args[0] = 6;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            // Hook hidden Android/Vivo View blur methods (including setBlurEffect & setBlurEffectCustomized!)
            for (String viewBlurMethod : new String[]{
                    "setBlurRadius", "setBackgroundBlurRadius", "setWallpaperBlurRadius",
                    "setVivoBlurRadius", "setBlurEffect", "setBlurEffectCustomized"
            }) {
                try {
                    XposedBridge.hookAllMethods(View.class, viewBlurMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args == null) return;
                            for (int i = 0; i < param.args.length; i++) {
                                Object arg = param.args[i];
                                if (arg == null) continue;
                                String cn = arg.getClass().getName();
                                if (cn.equals("uf.gdf") || cn.endsWith("VBlurParams")) {
                                    lightenVBlurParamsObject(arg);
                                } else if (arg instanceof Float && (Float) arg > 4.5f) {
                                    param.args[i] = 4.5f;
                                } else if (arg instanceof Integer && (Integer) arg > 6 && (Integer) arg < 1000) {
                                    param.args[i] = 6;
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void installLightweightRenderingHooks(ClassLoader cl, String pkg) {
        if (!LAUNCHER_ONLY_PACKAGES.contains(pkg)) return;

        // 1. Intercept VBlurUtils methods and lighten VBlurParams (Luf/gdf;) + alpha/radius arguments
        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            for (Method m : vBlurUtils.getDeclaredMethods()) {
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args == null) return;
                            for (int i = 0; i < param.args.length; i++) {
                                Object arg = param.args[i];
                                if (arg == null) continue;
                                String cn = arg.getClass().getName();
                                if (cn.equals("uf.gdf") || cn.endsWith("VBlurParams")) {
                                    lightenVBlurParamsObject(arg);
                                } else if (arg instanceof Float) {
                                    float f = (Float) arg;
                                    if (f > 4.5f) {
                                        param.args[i] = 4.5f;
                                    } else if (f > 0.14f && f <= 1.0f) {
                                        param.args[i] = 0.05f;
                                    }
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        // 2. Clamp View.setMaterialCustomized to ultra-light 0.04f blur & 0.0f milky/dark frost mask
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                    if (param.args != null && param.args.length >= 4) {
                        if (param.args[0] instanceof Float && (Float) param.args[0] > 0.04f) {
                            param.args[0] = 0.04f;
                        }
                        if (param.args[3] instanceof Float) {
                            param.args[3] = 0.0f;
                        }
                    }
                    if (param.args != null && param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 3. Clamp Vivo blur views (Recents, Drawer, Popups, Folders) to ultra-light 4.5px radius & zero darken scrim
        String[] heavyBlurViewClasses = {
                "com.android.quickstep.views.VivoDynamicBlurView",
                "com.android.quickstep.views.VivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicBlurView",
                "com.bbk.launcher2.ui.blur.NewBlurView",
                "com.bbk.launcher2.ui.blur.TranslateBlurView",
                "com.bbk.launcher2.ui.allapps.DrawerBlurView",
                "com.bbk.launcher2.ui.originfolder.OriginFolderIconBlurView",
                "com.bbk.launcher2.launcherBasic.popup.PopupBgBlurView",
                "com.bbk.launcher2.launcherCommon.ui.BasePopupBgBlurView",
                "com.vivo.blur.VivoBlurView",
                "com.vivo.blur.VivoNativeBlurView",
                "com.vivo.blur.VivoBlurSurfaceView",
                "com.vivo.vivoblurview.RealtimeBlurView"
        };

        for (String clsName : heavyBlurViewClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            try {
                XposedBridge.hookAllMethods(cls, "enableOptimizedBlurAlgorithm", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                            param.args[0] = true;
                        }
                    }
                });
            } catch (Throwable ignored) {}

            for (String radMethod : new String[]{"setVivoBlurRadius", "setBlurRadius", "setRadius"}) {
                try {
                    XposedBridge.hookAllMethods(cls, radMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args == null) return;
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float && (Float) param.args[i] > 4.5f) {
                                    param.args[i] = 4.5f;
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            for (String zeroMethod : new String[]{"setDarkenPercent", "invokeDarkenEffect"}) {
                try {
                    XposedBridge.hookAllMethods(cls, zeroMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                                param.args[0] = 0.0f;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            for (String matMethod : new String[]{"setBlurMaterial", "setClarity", "setBlurAlpha", "setBlurAlphaAndMaterialAlpha"}) {
                try {
                    XposedBridge.hookAllMethods(cls, matMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                                float val = (Float) param.args[0];
                                if (val > 0.14f) param.args[0] = 0.08f;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            if (clsName.endsWith("VivoDynamicBlurView")) {
                try {
                    XposedBridge.hookAllMethods(cls, "updateDynamicBlurViewColor", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            try {
                                Object scrim = XposedHelpers.getObjectField(param.thisObject, "mScrim");
                                if (scrim instanceof ColorDrawable) {
                                    ((ColorDrawable) scrim).setAlpha(0);
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        // 4. Lighten Drawer & Open Folder background frost masks
        Class<?> drawerBgCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.allapps.DrawerBackgroundView", cl);
        if (drawerBgCls != null) {
            try {
                XposedBridge.hookAllMethods(drawerBgCls, "setAlpha", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            float a = (Float) param.args[0];
                            if (a > 0.12f) param.args[0] = 0.12f;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> folderMaskCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.FolderMaskFrameLayout", cl);
        if (folderMaskCls != null) {
            try {
                XposedBridge.hookAllMethods(folderMaskCls, "setAlpha", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            float a = (Float) param.args[0];
                            if (a > 0.10f) param.args[0] = 0.10f;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 5. Dock / Hotseat (NinePatchInsideBlurView):
        //    - Suppresses uniform white STROKE border (Paint gde)
        //    - Keeps stock corner radius; renders max convex lens + edge refraction + TL/BR rim ONLY
        Class<?> dockBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.hotseat.NinePatchInsideBlurView", cl);
        if (dockBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(dockBlurCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View)) return;
                        View v = (View) param.thisObject;
                        syncTheme(v);
                        float rad = -1f;
                        try {
                            Object rObj = XposedHelpers.callMethod(v, "getRadius");
                            if (rObj instanceof Number) rad = ((Number) rObj).floatValue();
                        } catch (Throwable ignored) {}
                        sDockStockRadius.set(rad);
                        sDockAlpha.set(v.getAlpha());
                        sDockDrewGlass.set(false);
                        sCurrentDockView.set(v);
                        sDockDrawDepth.set(sDockDrawDepth.get() + 1);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int d = sDockDrawDepth.get() - 1;
                        sDockDrawDepth.set(Math.max(0, d));
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)
                                && !sDockDrewGlass.get()
                                && param.thisObject instanceof View
                                && param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            Canvas c = (Canvas) param.args[0];
                            float rad = sDockStockRadius.get();
                            drawRoundBoxLiquidGlass(c, v, 0f, 0f, v.getWidth(), v.getHeight(), rad, v.getAlpha());
                        }
                        sCurrentDockView.remove();
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 6. Folders (OriginFolderIcon, OriginFolderIconBlurView, FolderIcon, and Open OriginFolderMain/FolderMain):
        //    - Max lens + max refraction + TL/BR rim ONLY (zero uniform 360 border)
        Class<?> originFolderCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.originfolder.OriginFolderIcon", cl);
        if (originFolderCls != null) {
            try {
                XposedBridge.hookAllMethods(originFolderCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View v = (View) param.thisObject;
                        Canvas c = (Canvas) param.args[0];
                        try {
                            Object container = XposedHelpers.callMethod(v, "getContainerForIconInFolder");
                            if (container instanceof View) {
                                View cv = (View) container;
                                if (cv.getWidth() > 12 && cv.getHeight() > 12) {
                                    float l = cv.getLeft();
                                    float t = cv.getTop();
                                    float r = cv.getRight();
                                    float b = cv.getBottom();
                                    float rad = Math.min(cv.getWidth(), cv.getHeight()) * 0.26f;
                                    drawRoundBoxLiquidGlass(c, v, l, t, r, b, rad, cv.getAlpha());
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> folderIconCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.folder.FolderIcon", cl);
        if (folderIconCls != null) {
            try {
                XposedBridge.hookAllMethods(folderIconCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View v = (View) param.thisObject;
                        Canvas c = (Canvas) param.args[0];
                        try {
                            Object rfObj = XposedHelpers.callMethod(v, "getBlurRectF");
                            if (rfObj instanceof RectF) {
                                RectF rf = (RectF) rfObj;
                                if (rf.width() > 8f && rf.height() > 8f) {
                                    drawRoundBoxLiquidGlass(c, v, rf.left, rf.top, rf.right, rf.bottom, rf.width() * 0.26f, 1.0f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Open Folder card rim (OriginFolderMain & FolderMain)
        for (String openFolderClsName : new String[]{
                "com.bbk.launcher2.ui.originfolder.OriginFolderMain",
                "com.bbk.launcher2.ui.folder.FolderMain"
        }) {
            Class<?> ofCls = XposedHelpers.findClassIfExists(openFolderClsName, cl);
            if (ofCls == null) continue;
            try {
                XposedBridge.hookAllMethods(ofCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof ViewGroup) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        ViewGroup vg = (ViewGroup) param.thisObject;
                        Canvas c = (Canvas) param.args[0];
                        for (int i = 0; i < vg.getChildCount(); i++) {
                            View ch = vg.getChildAt(i);
                            String cn = ch.getClass().getName();
                            if (cn.contains("PagedView") || cn.contains("FolderContent") || cn.contains("FolderContainer")) {
                                if (ch.getVisibility() == View.VISIBLE && ch.getWidth() > 40 && ch.getHeight() > 40) {
                                    float rad = 28f * (vg.getResources() != null ? vg.getResources().getDisplayMetrics().density : 3f);
                                    drawRoundBoxLiquidGlass(c, vg, ch.getLeft(), ch.getTop(), ch.getRight(), ch.getBottom(), rad, ch.getAlpha());
                                    break;
                                }
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 7. Recents 'X' (Clear-All) Button: strip uniform white stroke/bg and apply circular A16 Liquid Glass (TL/BR rim + max lens/refraction)
        try {
            XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    String cn = v.getClass().getName().toLowerCase();
                    String idName = "";
                    try {
                        if (v.getId() != View.NO_ID && v.getResources() != null) {
                            idName = v.getResources().getResourceEntryName(v.getId()).toLowerCase();
                        }
                    } catch (Throwable ignored) {}

                    boolean isClearBtn = (cn.contains("recents") || cn.contains("upslide") || cn.contains("quickstep"))
                            && (cn.contains("clear") || cn.contains("closeall") || idName.contains("clear") || idName.contains("close_all"));
                    if (!isClearBtn || !CLEAR_ALL_HOOKED.add(v)) return;

                    v.setWillNotDraw(false);
                    v.setBackground(null);
                    v.setOutlineProvider(new ViewOutlineProvider() {
                        @Override
                        public void getOutline(View view, Outline outline) {
                            if (view.getWidth() > 0 && view.getHeight() > 0) {
                                outline.setOval(0, 0, view.getWidth(), view.getHeight());
                            }
                        }
                    });
                    v.setClipToOutline(true);

                    try {
                        XposedHelpers.findAndHookMethod(v.getClass(), "onDraw", Canvas.class, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam p) {
                                if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                                if (!(p.thisObject instanceof View) || !(p.args[0] instanceof Canvas)) return;
                                View bv = (View) p.thisObject;
                                String bid = "";
                                try {
                                    if (bv.getId() != View.NO_ID && bv.getResources() != null) {
                                        bid = bv.getResources().getResourceEntryName(bv.getId()).toLowerCase();
                                    }
                                } catch (Throwable ignored) {}
                                String bcn = bv.getClass().getName().toLowerCase();
                                if (bcn.contains("clear") || bcn.contains("closeall") || bid.contains("clear") || bid.contains("close_all")) {
                                    bv.setBackground(null);
                                    drawCircleLiquidGlass(bv, (Canvas) p.args[0]);
                                    if (bv instanceof ImageView) {
                                        Drawable d = ((ImageView) bv).getDrawable();
                                        if (d != null) {
                                            int s = Math.round(Math.min(bv.getWidth(), bv.getHeight()) * 0.56f);
                                            int l = (bv.getWidth() - s) / 2;
                                            int t = (bv.getHeight() - s) / 2;
                                            d.setBounds(l, t, l + s, t + s);
                                            d.draw((Canvas) p.args[0]);
                                        }
                                    }
                                    p.setResult(null);
                                }
                            }
                        });
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        try {
            hookDockCanvasClass(Class.forName("android.graphics.BaseRecordingCanvas"));
        } catch (Throwable ignored) {}
        hookDockCanvasClass(Canvas.class);
    }

    private static void drawCircleLiquidGlass(View v, Canvas canvas) {
        drawCircleLiquidGlass(canvas, v);
    }

    private static int applyCapabilityGates(ClassLoader cl) {
        int count = 0;

        for (Map.Entry<String, String[]> entry : R8_TRUE_METHODS.entrySet()) {
            Class<?> cls = null;
            try { cls = Class.forName(entry.getKey(), false, cl); } catch (Throwable ignored) {}
            if (cls == null) continue;
            Set<String> names = new HashSet<>(Arrays.asList(entry.getValue()));
            for (Method m : cls.getDeclaredMethods()) {
                try {
                    if (m.getReturnType() == boolean.class && names.contains(m.getName())) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                                    param.setResult(true);
                                }
                            }
                        });
                        count++;
                    }
                } catch (Throwable ignored) {}
            }
        }

        for (Map.Entry<String, String[]> entry : R8_FALSE_METHODS.entrySet()) {
            Class<?> cls = null;
            try { cls = Class.forName(entry.getKey(), false, cl); } catch (Throwable ignored) {}
            if (cls == null) continue;
            Set<String> names = new HashSet<>(Arrays.asList(entry.getValue()));
            for (Method m : cls.getDeclaredMethods()) {
                try {
                    if (m.getReturnType() == boolean.class && names.contains(m.getName())) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                                    param.setResult(false);
                                }
                            }
                        });
                        count++;
                    }
                } catch (Throwable ignored) {}
            }
        }

        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            try {
                XposedHelpers.setStaticBooleanField(vBlurUtils, "a", true);
                XposedHelpers.setStaticIntField(vBlurUtils, "c", 4);
                XposedHelpers.setStaticIntField(vBlurUtils, "C", 4);
            } catch (Throwable ignored) {}
            for (String mName : new String[]{"gdk", "j"}) {
                try {
                    XposedBridge.hookAllMethods(vBlurUtils, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)
                                    && param.getResult() instanceof Integer) {
                                param.setResult(2);
                            }
                        }
                    });
                    count++;
                } catch (Throwable ignored) {}
            }
        }

        Class<?> constantsCls = XposedHelpers.findClassIfExists("com.bbk.launcher2.launcherCommon.config.Constants", cl);
        if (constantsCls != null) {
            try {
                XposedHelpers.setStaticBooleanField(constantsCls, "gdb", true);
                count++;
            } catch (Throwable ignored) {}
        }
        Class<?> featCls = XposedHelpers.findClassIfExists("com.android.quickstep.utils.FeatureUtils", cl);
        if (featCls != null) {
            try {
                Field noBlur = XposedHelpers.findFieldIfExists(featCls, "NO_BLUR");
                if (noBlur != null && Modifier.isStatic(noBlur.getModifiers())) {
                    noBlur.setAccessible(true);
                    noBlur.setBoolean(null, false);
                    count++;
                }
            } catch (Throwable ignored) {}
        }

        return count;
    }

    private static void patchClassLoader(final ClassLoader cl, final String label, final String pkg) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;
        int count = applyCapabilityGates(cl);
        installLightweightRenderingHooks(cl, pkg);
        XposedBridge.log(TAG + ": patched " + label + " (gates=" + count + ")");

        try {
            Class<?> ctxWrapper = XposedHelpers.findClassIfExists(
                    "com.android.systemui.shared.plugins.PluginActionManager$PluginContextWrapper", cl);
            if (ctxWrapper != null) {
                XposedBridge.hookAllMethods(ctxWrapper, "getClassLoader", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (res instanceof ClassLoader) {
                            patchClassLoader((ClassLoader) res, label + ":RecentsPluginCL", pkg);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> pluginFactory = XposedHelpers.findClassIfExists(
                    "com.android.systemui.shared.plugins.PluginInstance$Factory", cl);
            if (pluginFactory != null) {
                XposedBridge.hookAllMethods(pluginFactory, "createPluginContext", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (res instanceof Context) {
                            patchClassLoader(((Context) res).getClassLoader(), label + ":RecentsPluginFactory", pkg);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
        if (lpparam == null) return;
        final String pkg = lpparam.packageName;
        if (!TARGET_PACKAGES.contains(pkg)) return;

        installCleanCapabilityHooks(pkg);
        patchClassLoader(lpparam.classLoader, pkg, pkg);

        XC_MethodHook clHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject instanceof ClassLoader) {
                    patchClassLoader((ClassLoader) param.thisObject, pkg + ":dynamicCL", pkg);
                }
            }
        };
        try { XposedBridge.hookAllConstructors(PathClassLoader.class, clHook); } catch (Throwable ignored) {}
        try { XposedBridge.hookAllConstructors(DexClassLoader.class, clHook); } catch (Throwable ignored) {}
    }
}
