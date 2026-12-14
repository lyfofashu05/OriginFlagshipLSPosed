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

    // A16-17 Liquid Glass Shader for Dock & Closed Folders:
    // - Uses cached wallpaper BitmapShader (1-tap + 4-tap fast GPU sample -> 120fps zero lag)
    // - Edge-focused convex lens magnification + steep meniscus edge refraction + RGB chromatic dispersion
    // - ONLY Top-Left & Bottom-Right sharp-outer + soft-inner rim (ZERO 360 uniform stroke)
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
            "    float normEdge = 1.0 - (edgeDepth / minHalf); // 0 in interior, 1 at outer edge\n" +
            "\n" +
            "    // Edge-focused convex lens compression + steep meniscus refraction pull\n" +
            "    float edgeBand = smoothstep(0.32, 1.0, normEdge);\n" +
            "    float lensScale = mix(0.84, 1.0, pow(normEdge, 1.6));\n" +
            "    float meniscusPull = 0.54 * minHalf * pow(edgeBand, 2.1);\n" +
            "    float2 baseUv = uViewPos + center + rel * lensScale - n2 * meniscusPull;\n" +
            "\n" +
            "    // Prismatic RGB chromatic dispersion along curved edges\n" +
            "    float caShift = smoothstep(0.50, 0.99, normEdge) * 4.2;\n" +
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
            "    float arcWeight = tlArc * 0.94 + brArc * 0.68;\n" +
            "\n" +
            "    float sharpOuter = smoothstep(-2.0, 0.0, d);\n" +
            "    float softInner  = smoothstep(-12.5, -1.5, d) * (1.0 - smoothstep(-1.5, 0.0, d));\n" +
            "    float rimIntensity = (sharpOuter * 0.90 + softInner * 0.32) * arcWeight;\n" +
            "\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismRim = clamp(prismRim / max(half(tlArc + brArc), half(0.001)), half3(0.86), half3(1.05));\n" +
            "    glass += prismRim * half(rimIntensity);\n" +
            "\n" +
            "    float alpha = inside * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(alpha), half(alpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> CLEAR_ALL_HOOKED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile RuntimeShader sEdgeGlassShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint WP_SCALE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private static volatile BitmapShader sCachedWpShader = null;
    private static volatile Bitmap sCachedWpBitmap = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile long sLastWpLoadMs = 0L;

    private static final Map<String, String[]> R8_TRUE_METHODS = new HashMap<>();
    private static final Map<String, String[]> R8_FALSE_METHODS = new HashMap<>();

    static {
        // Keep flagship Launcher UI/folder/animation gates enabled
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

        // Force STATIC blur everywhere (Recents, Drawer, Open Folders) -> zero real-time per-frame GPU lag
        R8_FALSE_METHODS.put("com.android.quickstep.gesture.TransitionBlurType", new String[]{
                "isAllScreenDynamicBlur", "isOnlyRecentsDynamicBlur"
        });
        R8_TRUE_METHODS.put("com.android.quickstep.gesture.TransitionBlurType", new String[]{
                "isOnlyRecentsStaticBlur"
        });

        R8_FALSE_METHODS.put("com.bbk.launcher2.ui.allapps.controller.CardStoreHostStateMain", new String[]{
                "isSystemSupportDynamicBlur"
        });
        R8_TRUE_METHODS.put("com.bbk.launcher2.ui.allapps.controller.CardStoreHostStateMain", new String[]{
                "isSupportDrawerBlur", "isSupportBlurWorkSpaceDrawer", "isSupportHalfDrawerBlur"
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

    private static boolean isDark(View v) {
        if (v == null || v.getResources() == null) return true;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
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
        float effRadius = (radius > 0f) ? radius : (b - t) * 0.5f;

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
                        if (val > 5f) {
                            f.setFloat(paramsObj, 5f);
                        } else if (val > 0.20f && val <= 1.0f) {
                            f.setFloat(paramsObj, 0.20f);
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

        if (LAUNCHER_ONLY_PACKAGES.contains(pkg)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    XposedBridge.hookAllMethods(RenderEffect.class, "createBlurEffect", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length >= 2) {
                                if (param.args[0] instanceof Float && (Float) param.args[0] > 5f) param.args[0] = 5f;
                                if (param.args[1] instanceof Float && (Float) param.args[1] > 5f) param.args[1] = 5f;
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
                                } else if (arg instanceof Float && (Float) arg > 5f) {
                                    param.args[i] = 5f;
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

        // 1. Force STATIC blur everywhere (TransitionBlurView, VivoBlurViewFactory, LauncherServer)
        Class<?> blurTypeEnum = XposedHelpers.findClassIfExists(
                "com.android.quickstep.views.VivoBlurViewFactory$BlurType", cl);
        Object staticBlurTypeVal = null;
        if (blurTypeEnum != null && blurTypeEnum.isEnum()) {
            Object[] constants = blurTypeEnum.getEnumConstants();
            if (constants != null) {
                for (Object c : constants) {
                    if (String.valueOf(c).toUpperCase().contains("STATIC")) {
                        staticBlurTypeVal = c;
                        break;
                    }
                }
            }
        }
        final Object finalStaticType = staticBlurTypeVal;

        Class<?> transBlurCls = XposedHelpers.findClassIfExists(
                "com.android.quickstep.views.TransitionBlurView", cl);
        if (transBlurCls != null && finalStaticType != null) {
            try {
                XposedBridge.hookAllMethods(transBlurCls, "getBlurType", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                            param.setResult(finalStaticType);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> launcherServerCls = XposedHelpers.findClassIfExists(
                "com.android.quickstep.recents.plugin.LauncherServer", cl);
        if (launcherServerCls != null) {
            try {
                XposedBridge.hookAllMethods(launcherServerCls, "isSupportDynamicBlur", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                            param.setResult(false);
                        }
                    }
                });
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(launcherServerCls, "useWallpaperOnlyBlur", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                            param.setResult(true);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 2. Lighten VBlurUtils params & clamp View.setMaterialCustomized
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
                                    if (f > 5f) {
                                        param.args[i] = 5f;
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

        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                    if (param.args != null && param.args.length >= 4) {
                        if (param.args[0] instanceof Float && (Float) param.args[0] > 0.04f) param.args[0] = 0.04f;
                        if (param.args[3] instanceof Float) param.args[3] = 0.0f;
                    }
                    if (param.args != null && param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 3. Optimize any remaining blur views to static/low-radius mode
        String[] heavyBlurViewClasses = {
                "com.android.quickstep.views.VivoDynamicBlurView",
                "com.android.quickstep.views.VivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicBlurView",
                "com.bbk.launcher2.ui.blur.NewBlurView",
                "com.bbk.launcher2.ui.blur.TranslateBlurView",
                "com.bbk.launcher2.ui.allapps.DrawerBlurView",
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
                                if (param.args[i] instanceof Float && (Float) param.args[i] > 5f) {
                                    param.args[i] = 5f;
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

        // 4. Dock / Hotseat (NinePatchInsideBlurView):
        //    - Suppresses uniform white border stroke
        //    - Keeps exact stock corner radius (getRadius())
        //    - Renders edge refraction + edge convex lens + Top-Left & Bottom-Right rim ONLY
        Class<?> dockBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.hotseat.NinePatchInsideBlurView", cl);
        if (dockBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(dockBlurCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View v = (View) param.thisObject;
                        Canvas c = (Canvas) param.args[0];
                        float rad = -1f;
                        try {
                            Object rObj = XposedHelpers.callMethod(v, "getRadius");
                            if (rObj instanceof Number) rad = ((Number) rObj).floatValue();
                        } catch (Throwable ignored) {}
                        drawEdgeRefractionLiquidGlass(c, v, 0f, 0f, v.getWidth(), v.getHeight(), rad, v.getAlpha());
                        param.setResult(null);
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 5. Folders (Clean & Unbroken!):
        //    - Renders on OriginFolderIconBlurView (the background layer BEHIND the 4 mini icons, so icons never break!)
        //    - Also hooks FolderIcon.onDraw (BEFORE dispatchDraw draws child icons) for standard folders
        Class<?> originFolderBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.originfolder.OriginFolderIconBlurView", cl);
        if (originFolderBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(originFolderBlurCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View v = (View) param.thisObject;
                        Canvas c = (Canvas) param.args[0];
                        float rad = Math.min(v.getWidth(), v.getHeight()) * 0.26f;
                        drawEdgeRefractionLiquidGlass(c, v, 0f, 0f, v.getWidth(), v.getHeight(), rad, v.getAlpha());
                        param.setResult(null);
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> folderIconCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.folder.FolderIcon", cl);
        if (folderIconCls != null) {
            try {
                XposedBridge.hookAllMethods(folderIconCls, "onDraw", new XC_MethodHook() {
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
                                    drawEdgeRefractionLiquidGlass(c, v, rf.left, rf.top, rf.right, rf.bottom, rf.width() * 0.26f, 1.0f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 6. Recents 'X' (Clear-All) Button: strip uniform white stroke & apply edge refraction + lens + TL/BR rim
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
