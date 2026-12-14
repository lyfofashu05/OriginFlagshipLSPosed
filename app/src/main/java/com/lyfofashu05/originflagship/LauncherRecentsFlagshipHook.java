package com.lyfofashu05.originflagship;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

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
import de.robv.android.xposed.XC_MethodReplacement;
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

    // Android 16-17 Crystal Liquid Glass AGSL Shader for Launcher Surfaces (Dock, Folders, Drawer, Popups, Recents):
    // - Zero milky frost / zero heavy smoke (keeps 120fps animations crisp & lightweight)
    // - Steep curved meniscus edge caustic on rounded corners
    // - Sharp-outer + soft-inner Top-Left & Bottom-Right specular rim (zero 360 uniform border)
    private static final String AGSL_LAUNCHER_LIQUID_GLASS =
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
            "    float2 p = fragCoord - center;\n" +
            "    float d = sdRoundBox(p, halfSize, r);\n" +
            "\n" +
            "    float inside = smoothstep(0.6, -0.6, d);\n" +
            "    if (inside <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float eps = 1.0;\n" +
            "    float2 n2 = normalize(float2(\n" +
            "        sdRoundBox(p + float2(eps, 0.0), halfSize, r) - sdRoundBox(p - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(p + float2(0.0, eps), halfSize, r) - sdRoundBox(p - float2(0.0, eps), halfSize, r)\n" +
            "    ) + float2(0.0001));\n" +
            "\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "\n" +
            "    // Ultra-clean crystal glass body (zero milky white/black frost)\n" +
            "    float baseGlassAlpha = mix(0.04, 0.06, darkMode) * inside;\n" +
            "    half3 baseGlassRgb = mix(half3(0.96, 0.985, 1.0), half3(0.09, 0.12, 0.18), darkMode) * half(baseGlassAlpha);\n" +
            "\n" +
            "    // Top-Left & Bottom-Right ONLY directional weights\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 3.2);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.8);\n" +
            "    float arcWeight = tlArc * 0.92 + brArc * 0.66;\n" +
            "\n" +
            "    // Curved meniscus edge caustic\n" +
            "    float bevelW = min(22.0, r * 0.78);\n" +
            "    float edgeT = clamp(1.0 + d / bevelW, 0.0, 1.0);\n" +
            "    float meniscusCaustic = pow(edgeT, 3.6) * inside;\n" +
            "    float causticAlpha = meniscusCaustic * arcWeight * mix(0.28, 0.36, darkMode);\n" +
            "\n" +
            "    half3 prismTint = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismTint = clamp(prismTint / max(half(tlArc + brArc), half(0.001)), half3(0.86), half3(1.05));\n" +
            "\n" +
            "    // Sharp-outer + soft-inner specular rim strictly on TL & BR arcs\n" +
            "    float sharpOuter = smoothstep(-1.9, 0.0, d) * inside;\n" +
            "    float softInner  = smoothstep(-11.5, -1.5, d) * (1.0 - smoothstep(-1.5, 0.0, d)) * inside;\n" +
            "    float rimAlpha   = (sharpOuter * 0.80 + softInner * 0.28) * arcWeight * mix(0.84, 0.98, darkMode);\n" +
            "\n" +
            "    float totalAlpha = clamp((baseGlassAlpha + causticAlpha + rimAlpha) * uAlphaScale, 0.0, 0.90);\n" +
            "    half3 finalRgb = clamp(\n" +
            "        baseGlassRgb + prismTint * half((causticAlpha + rimAlpha) * uAlphaScale),\n" +
            "        half3(0.0),\n" +
            "        half3(1.0)\n" +
            "    );\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> GLASS_ATTACHED_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile RuntimeShader sLauncherShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final Map<String, String[]> R8_TRUE_METHODS = new HashMap<>();
    private static final Map<String, String[]> R8_FALSE_METHODS = new HashMap<>();

    static {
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

    private static RuntimeShader getLauncherShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sLauncherShader == null) {
            try {
                sLauncherShader = new RuntimeShader(AGSL_LAUNCHER_LIQUID_GLASS);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": AGSL init failed: " + t);
            }
        }
        return sLauncherShader;
    }

    private static boolean isDarkTheme(View v) {
        if (v == null || v.getResources() == null) return true;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    private static void drawLiquidGlassRect(Canvas canvas, View v, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getLauncherShader();
        if (shader == null) return;
        float effR = radius > 0f ? radius : Math.min((b - t) * 0.5f, dp(v, 24f));
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effR);
        shader.setFloatUniform("uDarkBg", isDarkTheme(v) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));
        GLASS_PAINT.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effR, effR, GLASS_PAINT);
        GLASS_PAINT.setShader(null);
    }

    private static final class A16LiquidGlassDrawable extends Drawable {
        private final View hostView;
        private final float fixedRadiusPx;
        private final boolean bottomSheetTopRounded;

        A16LiquidGlassDrawable(View hostView, float fixedRadiusPx, boolean bottomSheetTopRounded) {
            this.hostView = hostView;
            this.fixedRadiusPx = fixedRadiusPx;
            this.bottomSheetTopRounded = bottomSheetTopRounded;
        }

        @Override
        public void draw(Canvas canvas) {
            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
            Rect bounds = getBounds();
            if (bounds.width() <= 0 || bounds.height() <= 0) return;
            float r = fixedRadiusPx > 0f ? fixedRadiusPx : Math.min(bounds.height() * 0.5f, dp(hostView, 24f));
            float bottom = bottomSheetTopRounded ? (bounds.bottom + r) : bounds.bottom;
            drawLiquidGlassRect(canvas, hostView, bounds.left, bounds.top, bounds.right, bottom, r, 1.0f);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static void attachGlassForegroundOnce(View v, float fixedRadiusPx, boolean bottomSheetTopRounded) {
        if (v == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        if (!GLASS_ATTACHED_VIEWS.add(v)) return;
        try {
            v.setWillNotDraw(false);
            v.setForeground(new A16LiquidGlassDrawable(v, fixedRadiusPx, bottomSheetTopRounded));
        } catch (Throwable ignored) {}
    }

    private static void installCleanCapabilityHooks() {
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
    }

    /**
     * Strips Vivo's heavy multi-pass frosted blur & milky/dark scrim overlays across Launcher,
     * replacing them with lightweight single-pass blur (0.07f / <= 14px) + A16 Liquid Glass AGSL shader.
     */
    private static void installLightweightLiquidGlassHooks(ClassLoader cl, String pkg) {
        if (!LAUNCHER_ONLY_PACKAGES.contains(pkg)) return;

        // 1. Clamp heavy View.setMaterialCustomized blur & zero milky/black scrim masks in Launcher/UpSlide
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                    if (param.args != null && param.args.length >= 4) {
                        if (param.args[0] instanceof Float) {
                            float s = (Float) param.args[0];
                            if (s > 0.08f) param.args[0] = 0.07f; // ultra-light GPU pass -> 120fps
                        }
                        if (param.args[3] instanceof Float) {
                            param.args[3] = 0.0f; // strip milky white/dark mask
                        }
                    }
                    if (param.args != null && param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 2. Clamp heavy blur radius & eliminate darken scrims on all Vivo blur views (Drawer, Recents, Popups, Hidden Apps)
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
                "com.vivo.blur.VivoNativeBlurView"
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

            for (String radMethod : new String[]{"setVivoBlurRadius", "setBlurRadius"}) {
                try {
                    XposedBridge.hookAllMethods(cls, radMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                                float r = (Float) param.args[0];
                                if (r > 14f) param.args[0] = 14f; // lightweight fast blur instead of 80-120px laggy frost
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

            try {
                XposedBridge.hookAllMethods(cls, "setBlurMaterial", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            param.args[0] = 0.07f;
                        }
                    }
                });
            } catch (Throwable ignored) {}

            // Strip opaque mScrim ColorDrawable on VivoDynamicBlurView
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

        // 3. Dock / Hotseat Pill (NinePatchInsideBlurView) -> Replace heavy frosted fill with A16 Liquid Glass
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
                        float rad = 0f;
                        try {
                            Object rObj = XposedHelpers.callMethod(v, "getRadius");
                            if (rObj instanceof Number) rad = ((Number) rObj).floatValue();
                        } catch (Throwable ignored) {}
                        if (rad <= 0f) rad = v.getHeight() * 0.5f;
                        drawLiquidGlassRect(c, v, 0f, 0f, v.getWidth(), v.getHeight(), rad, v.getAlpha());
                        param.setResult(null); // skip heavy stock frosted draw
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. Origin Folders & Standard Folders -> A16 Liquid Glass on Closed Folder Tiles & Open Folder Containers
        Class<?> originFolderBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.originfolder.OriginFolderIconBlurView", cl);
        if (originFolderBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(originFolderBlurCls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.thisObject instanceof View) {
                            View v = (View) param.thisObject;
                            attachGlassForegroundOnce(v, dp(v, 22f), false);
                        }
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
                                    drawLiquidGlassRect(c, v, rf.left, rf.top, rf.right, rf.bottom, rf.width() * 0.28f, 1.0f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 5. App Drawer & Hidden Apps / Sub-Window -> Strip opaque frost & apply A16 Liquid Glass sheet
        Class<?> drawerBgCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.allapps.DrawerBackgroundView", cl);
        if (drawerBgCls != null) {
            try {
                XposedBridge.hookAllMethods(drawerBgCls, "setVisibility", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.thisObject instanceof View) {
                            View v = (View) param.thisObject;
                            v.setAlpha(0.18f); // prevent heavy opaque drawer mask
                            attachGlassForegroundOnce(v, dp(v, 28f), true);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> popupBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.launcherBasic.popup.PopupBgBlurView", cl);
        if (popupBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(popupBlurCls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.thisObject instanceof View) {
                            View v = (View) param.thisObject;
                            attachGlassForegroundOnce(v, dp(v, 22f), false);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 6. Recents Overview & Gesture Transition Layer (TransitionBlurView) -> Lightweight clarity + Liquid Glass rim
        Class<?> transBlurCls = XposedHelpers.findClassIfExists(
                "com.android.quickstep.views.TransitionBlurView", cl);
        if (transBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(transBlurCls, "updateClarityForShow", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            float c = (Float) param.args[0];
                            if (c > 0.25f) param.args[0] = 0.22f; // keep background light & crystal-clear during swipe
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 7. VBlurUtils.setBlurEffect / setBlurEffectCustomized in Launcher/UpSlide -> strip heavy darken & reduce radius
        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            for (String mName : new String[]{"a", "b", "c", "d", "e", "f", "gdy", "gdz", "setBlurEffect", "setBlurEffectCustomized"}) {
                try {
                    XposedBridge.hookAllMethods(vBlurUtils, mName, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                                View target = (View) param.args[0];
                                attachGlassForegroundOnce(target, dp(target, 22f), false);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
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
        installLightweightLiquidGlassHooks(cl, pkg);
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

        installCleanCapabilityHooks();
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
