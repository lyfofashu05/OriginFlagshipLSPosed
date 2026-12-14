package com.lyfofashu05.originflagship;

import android.app.WallpaperManager;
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
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.SurfaceControl;
import android.view.View;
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

    // A16-17 Liquid Glass Shader for Dock (with stock corners) & Recents X button:
    // - Cached wallpaper BitmapShader with edge-focused convex lens + meniscus refraction
    // - ONLY Top-Left & Bottom-Right sharp-outer + soft-inner rim (ZERO 360 uniform border)
    private static final String AGSL_EDGE_REFRACTION_GLASS =
            "uniform shader uWallpaper;\n" +
            "uniform float2 uViewPos;\n" +
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDarkBg;\n" +
            "uniform float uAlphaScale;\n" +
            "\n" +
            "half4 sampleFast5(float2 uv, float rad) {\n" +
            "    half4 s = uWallpaper.eval(uv) * 0.44;\n" +
            "    s += uWallpaper.eval(uv + float2( rad,  rad)) * 0.14;\n" +
            "    s += uWallpaper.eval(uv + float2(-rad,  rad)) * 0.14;\n" +
            "    s += uWallpaper.eval(uv + float2( rad, -rad)) * 0.14;\n" +
            "    s += uWallpaper.eval(uv + float2(-rad, -rad)) * 0.14;\n" +
            "    return s;\n" +
            "}\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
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
            "    float edgeDepth = clamp(-d, 0.0, minHalf);\n" +
            "    float normEdge = 1.0 - (edgeDepth / minHalf);\n" +
            "\n" +
            "    // Edge-focused convex lens + meniscus refraction pull\n" +
            "    float edgeBand = smoothstep(0.32, 1.0, normEdge);\n" +
            "    float lensScale = mix(0.82, 1.0, pow(normEdge, 1.6));\n" +
            "    float meniscusPull = 0.56 * minHalf * pow(edgeBand, 2.1);\n" +
            "    float2 baseUv = uViewPos + center + rel * lensScale - n2 * meniscusPull;\n" +
            "\n" +
            "    float caShift = smoothstep(0.48, 0.99, normEdge) * 4.4;\n" +
            "    half rCh = sampleFast5(baseUv + n2 * caShift, 4.0).r;\n" +
            "    half gCh = sampleFast5(baseUv, 4.0).g;\n" +
            "    half bCh = sampleFast5(baseUv - n2 * caShift, 4.0).b;\n" +
            "    half3 glass = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(1.30)), half3(0.0), half3(1.0));\n" +
            "    half3 bodyTint = mix(half3(0.97, 0.99, 1.0), half3(0.08, 0.11, 0.17), darkMode);\n" +
            "    glass = mix(glass, bodyTint, half(0.08));\n" +
            "\n" +
            "    // ONLY Top-Left & Bottom-Right sharp-outer + soft-inner rim (ZERO 360 uniform border)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 3.2);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.8);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.70;\n" +
            "\n" +
            "    float sharpOuter = smoothstep(-2.0, 0.0, d);\n" +
            "    float softInner  = smoothstep(-13.0, -1.5, d) * (1.0 - smoothstep(-1.5, 0.0, d));\n" +
            "    float rimIntensity = (sharpOuter * 0.92 + softInner * 0.34) * arcWeight;\n" +
            "\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismRim = clamp(prismRim / max(half(tlArc + brArc), half(0.001)), half3(0.86), half3(1.05));\n" +
            "    glass += prismRim * half(rimIntensity);\n" +
            "\n" +
            "    float alpha = inside * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(alpha), half(alpha));\n" +
            "}\n";

    // Transparent-Center Edge Bevel + TL/BR Rim Overlay for Folders (never covers folder icons or stock blur!):
    private static final String AGSL_TRANSPARENT_RIM_OVERLAY =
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
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float d = sdRoundBox(rel, halfSize, r);\n" +
            "\n" +
            "    float inside = smoothstep(0.6, -0.6, d);\n" +
            "    if (inside <= 0.001 || d < -24.0) return half4(0.0);\n" +
            "\n" +
            "    float eps = 1.0;\n" +
            "    float2 n2 = normalize(float2(\n" +
            "        sdRoundBox(rel + float2(eps, 0.0), halfSize, r) - sdRoundBox(rel - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(rel + float2(0.0, eps), halfSize, r) - sdRoundBox(rel - float2(0.0, eps), halfSize, r)\n" +
            "    ) + float2(0.0001));\n" +
            "\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 3.0);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.6);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.72;\n" +
            "\n" +
            "    float bevelBand  = smoothstep(-20.0, -0.5, d) * inside;\n" +
            "    float sharpOuter = smoothstep(-2.1, 0.0, d) * inside;\n" +
            "    float softInner  = smoothstep(-13.5, -1.6, d) * (1.0 - smoothstep(-1.6, 0.0, d)) * inside;\n" +
            "\n" +
            "    float alpha = (pow(bevelBand, 2.8) * 0.34 + sharpOuter * 0.90 + softInner * 0.34) * arcWeight * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismRim = clamp(prismRim / max(half(tlArc + brArc), half(0.001)), half3(0.88), half3(1.05));\n" +
            "    return half4(prismRim * half(alpha), half(alpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> CLEAR_ALL_HOOKED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile RuntimeShader sEdgeGlassShader = null;
    private static volatile RuntimeShader sRimOnlyShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint WP_SCALE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private static volatile BitmapShader sCachedWpShader = null;
    private static volatile Bitmap sCachedWpBitmap = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile long sLastWpLoadMs = 0L;

    // Scoped Canvas shader injection for Dock (NinePatchInsideBlurView) -> preserves exact stock corner radius!
    private static final ThreadLocal<Integer> sDockDrawDepth = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<View> sCurrentDockView = new ThreadLocal<>();
    private static final ThreadLocal<Float> sDockStockRadius = ThreadLocal.withInitial(() -> -1f);
    private static final ThreadLocal<Boolean> sDockInjected = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<RectF> sTmpRect = ThreadLocal.withInitial(RectF::new);

    private static final Map<String, String[]> R8_TRUE_METHODS = new HashMap<>();
    private static final Map<String, String[]> R8_FALSE_METHODS = new HashMap<>();

    static {
        // Restore ALL flagship Launcher & Recents blur gates so Recents blur works!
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

        // Re-enable Recents dynamic blur so Recents blur comes back!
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

    private static RuntimeShader getEdgeGlassShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sEdgeGlassShader == null) {
            try {
                sEdgeGlassShader = new RuntimeShader(AGSL_EDGE_REFRACTION_GLASS);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": AGSL init failed: " + t);
            }
        }
        return sEdgeGlassShader;
    }

    private static RuntimeShader getRimOnlyShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sRimOnlyShader == null) {
            try {
                sRimOnlyShader = new RuntimeShader(AGSL_TRANSPARENT_RIM_OVERLAY);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": Rim AGSL init failed: " + t);
            }
        }
        return sRimOnlyShader;
    }

    private static boolean isDark(View v) {
        if (v == null || v.getResources() == null) return true;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    private static synchronized BitmapShader getCachedHomeWallpaperShader(View anchor) {
        if (anchor == null) return null;
        int sw = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().widthPixels : 1080;
        int sh = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().heightPixels : 2400;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        if (sCachedWpShader != null && sCachedWpBitmap != null && !sCachedWpBitmap.isRecycled()
                && sWpW == sw && sWpH == sh) {
            return sCachedWpShader;
        }

        long now = SystemClock.uptimeMillis();
        if (now - sLastWpLoadMs < 3000L && sCachedWpShader != null) {
            return sCachedWpShader;
        }
        sLastWpLoadMs = now;

        Context ctx = anchor.getContext();
        if (ctx == null) return sCachedWpShader;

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
            if (sCachedWpShader == null) {
                Bitmap fallback = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
                fallback.eraseColor(isDark(anchor) ? 0xFF161E2E : 0xFFE6EEF8);
                sCachedWpBitmap = fallback;
                sCachedWpShader = new BitmapShader(fallback, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            return sCachedWpShader;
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

            sCachedWpBitmap = scaled;
            sWpW = sw;
            sWpH = sh;
            sCachedWpShader = new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        } catch (Throwable ignored) {}

        return sCachedWpShader;
    }

    private static void drawEdgeRefractionLiquidGlass(Canvas canvas, View v, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || v == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getEdgeGlassShader();
        if (shader == null) return;
        BitmapShader wp = getCachedHomeWallpaperShader(v);
        if (wp == null) return;

        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        // Use stock squircle radius (26dp) if radius <= 0 rather than forcing full half-height capsule
        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(v, 28f));

        shader.setInputShader("uWallpaper", wp);
        shader.setFloatUniform("uViewPos", (float) loc[0], (float) loc[1]);
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDark(v) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));
        GLASS_PAINT.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, GLASS_PAINT);
        GLASS_PAINT.setShader(null);
    }

    private static void drawTransparentFolderRim(Canvas canvas, View v, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || v == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getRimOnlyShader();
        if (shader == null) return;
        float effRadius = (radius > 0f) ? radius : dp(v, 26f);
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDark(v) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));
        GLASS_PAINT.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, GLASS_PAINT);
        GLASS_PAINT.setShader(null);
    }

    private static void injectDockShaderBefore(XC_MethodHook.MethodHookParam param, View host, Paint p, float l, float t, float r, float b, float drawRx) {
        if (p == null) return;
        // Suppress stock uniform white STROKE border on Dock (NinePatchInsideBlurView.gde)
        if (p.getStyle() == Paint.Style.STROKE) {
            param.setObjectExtra("agsl_paint", p);
            param.setObjectExtra("agsl_alpha", p.getAlpha());
            p.setAlpha(0);
            return;
        }
        if (r <= l || b <= t) return;
        RuntimeShader shader = getEdgeGlassShader();
        if (shader == null) return;
        BitmapShader wp = getCachedHomeWallpaperShader(host);
        if (wp == null) return;

        // Preserve exact stock corner radius passed by NinePatchInsideBlurView!
        float stockR = sDockStockRadius.get();
        float effRadius = (drawRx > 0f) ? drawRx : (stockR > 0f ? stockR : Math.min((b - t) * 0.34f, dp(host, 28f)));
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
        shader.setFloatUniform("uDarkBg", isDark(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", host != null ? host.getAlpha() : 1.0f);
        p.setShader(shader);
        p.setColor(Color.WHITE);
        p.setAlpha(255);
        sDockInjected.set(true);
    }

    private static void restoreDockShaderAfter(XC_MethodHook.MethodHookParam param) {
        Object pObj = param.getObjectExtra("agsl_paint");
        if (!(pObj instanceof Paint)) return;
        Paint p = (Paint) pObj;
        if (param.getObjectExtra("agsl_color") != null) {
            p.setShader((Shader) param.getObjectExtra("agsl_shader"));
            Object cObj = param.getObjectExtra("agsl_color");
            if (cObj instanceof Integer) p.setColor((Integer) cObj);
        }
        Object aObj = param.getObjectExtra("agsl_alpha");
        if (aObj instanceof Integer) p.setAlpha((Integer) aObj);
    }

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

    private static void installCleanCapabilityHooks(String pkg) {
        if (sGlobalInstalled) return;
        sGlobalInstalled = true;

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

        // Keep Recents & Drawer blur visible, capped at a smooth 16px-22px radius so it's neither missing nor heavy
        if (LAUNCHER_ONLY_PACKAGES.contains(pkg)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    XposedBridge.hookAllMethods(RenderEffect.class, "createBlurEffect", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length >= 2) {
                                if (param.args[0] instanceof Float && (Float) param.args[0] > 18f) param.args[0] = 18f;
                                if (param.args[1] instanceof Float && (Float) param.args[1] > 18f) param.args[1] = 18f;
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
                                if (r > 24) param.args[1] = 24;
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
                                if (r > 24) param.args[0] = 24;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void installLightweightRenderingHooks(ClassLoader cl, String pkg) {
        if (!LAUNCHER_ONLY_PACKAGES.contains(pkg)) return;

        // 1. Optimize Vivo blur views for Recents & Drawer (keep blur visible at 18px with optimized algorithm)
        String[] blurViewClasses = {
                "com.android.quickstep.views.VivoDynamicBlurView",
                "com.android.quickstep.views.VivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicBlurView",
                "com.bbk.launcher2.ui.allapps.DrawerBlurView",
                "com.vivo.blur.VivoBlurView",
                "com.vivo.blur.VivoNativeBlurView"
        };

        for (String clsName : blurViewClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            for (String optMethod : new String[]{"enableOptimizedBlurAlgorithm", "setDrawerSkipBelowViewInvalidate"}) {
                try {
                    XposedBridge.hookAllMethods(cls, optMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                                param.args[0] = true;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            for (String radMethod : new String[]{"setVivoBlurRadius", "setBlurRadius", "setRadius"}) {
                try {
                    XposedBridge.hookAllMethods(cls, radMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args == null) return;
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float && (Float) param.args[i] > 18f) {
                                    param.args[i] = 18f;
                                }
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

        // 2. Dock / Hotseat (NinePatchInsideBlurView):
        //    - Rendering-only hook! Preserves exact stock corners & geometry
        //    - Suppresses uniform white STROKE border, renders edge refraction + lens + TL/BR rim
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
                        float rad = -1f;
                        try {
                            Object rObj = XposedHelpers.callMethod(v, "getRadius");
                            if (rObj instanceof Number) rad = ((Number) rObj).floatValue();
                        } catch (Throwable ignored) {}
                        sDockStockRadius.set(rad);
                        sDockInjected.set(false);
                        sCurrentDockView.set(v);
                        sDockDrawDepth.set(sDockDrawDepth.get() + 1);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int d = sDockDrawDepth.get() - 1;
                        sDockDrawDepth.set(Math.max(0, d));
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)
                                && !sDockInjected.get()
                                && param.thisObject instanceof View
                                && param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            Canvas c = (Canvas) param.args[0];
                            float rad = sDockStockRadius.get();
                            drawEdgeRefractionLiquidGlass(c, v, 0f, 0f, v.getWidth(), v.getHeight(), rad, v.getAlpha());
                        }
                        sCurrentDockView.remove();
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 3. Folders (OriginFolderIcon 3x3 & standard FolderIcon):
        //    - Keeps Vivo's native folder blur intact and overlays ONLY the transparent-center TL/BR rim + edge bevel
        //    - Never covers folder mini icons!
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
                            Object blurViewObj = XposedHelpers.getObjectField(v, "gdm");
                            if (blurViewObj instanceof View) {
                                View bv = (View) blurViewObj;
                                if (bv.getWidth() > 16 && bv.getHeight() > 16) {
                                    float rad = dp(v, 26f);
                                    drawTransparentFolderRim(c, v, bv.getLeft(), bv.getTop(), bv.getRight(), bv.getBottom(), rad, bv.getAlpha());
                                    return;
                                }
                            }
                        } catch (Throwable ignored) {}
                        try {
                            Object containerObj = XposedHelpers.getObjectField(v, "gdk");
                            if (containerObj instanceof View) {
                                View cv = (View) containerObj;
                                if (cv.getWidth() > 16 && cv.getHeight() > 16) {
                                    float rad = dp(v, 26f);
                                    drawTransparentFolderRim(c, v, cv.getLeft(), cv.getTop(), cv.getRight(), cv.getBottom(), rad, cv.getAlpha());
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
                                if (rf.width() > 12f && rf.height() > 12f) {
                                    drawTransparentFolderRim(c, v, rf.left, rf.top, rf.right, rf.bottom, rf.width() * 0.26f, 1.0f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. Recents 'X' (Clear-All) Button: strip uniform white stroke & apply circular A16 Liquid Glass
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
                                    Canvas c = (Canvas) p.args[0];
                                    int size = Math.min(bv.getWidth(), bv.getHeight());
                                    float l = (bv.getWidth() - size) * 0.5f;
                                    float t = (bv.getHeight() - size) * 0.5f;
                                    drawEdgeRefractionLiquidGlass(c, bv, l, t, l + size, t + size, size * 0.5f, bv.getAlpha());
                                    if (bv instanceof ImageView) {
                                        Drawable d = ((ImageView) bv).getDrawable();
                                        if (d != null) {
                                            int s = Math.round(size * 0.54f);
                                            int il = (bv.getWidth() - s) / 2;
                                            int it = (bv.getHeight() - s) / 2;
                                            d.setBounds(il, it, il + s, it + s);
                                            d.draw(c);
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
