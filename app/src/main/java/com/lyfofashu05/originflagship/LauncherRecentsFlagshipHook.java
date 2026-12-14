package com.lyfofashu05.originflagship;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;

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

    // Android 16-17 Crystal Liquid Glass AGSL Shader:
    // - Zero 360 hard edge stroke
    // - Pronounced curved meniscus bevel + crystal caustic on Top-Left & Bottom-Right arcs
    // - Ultra-lightweight single-pass GPU shader (120fps smooth, zero milky frost)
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
            "    // Crystal-clear translucent glass body (zero heavy frost)\n" +
            "    float baseGlassAlpha = mix(0.08, 0.12, darkMode) * inside;\n" +
            "    half3 baseGlassRgb = mix(half3(0.95, 0.98, 1.0), half3(0.08, 0.11, 0.17), darkMode) * half(baseGlassAlpha);\n" +
            "\n" +
            "    // Top-Left & Bottom-Right curved bevel & rim lobes (fades smoothly to 0 along straight edges)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 2.5);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.0);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.72;\n" +
            "\n" +
            "    // Wide curved glass bevel + internal meniscus refraction band (no hard 1px stroke)\n" +
            "    float bevelW = min(28.0, max(14.0, r * 0.85));\n" +
            "    float edgeT = clamp(1.0 + d / bevelW, 0.0, 1.0);\n" +
            "    float curvedBevel = pow(edgeT, 2.3) * inside;\n" +
            "    float innerCaustic = pow(edgeT, 4.6) * inside;\n" +
            "    float bevelAlpha = (curvedBevel * 0.42 + innerCaustic * 0.34) * arcWeight * mix(0.85, 1.05, darkMode);\n" +
            "\n" +
            "    // Soft-feathered outer-to-inner rim glow (no harsh stroke)\n" +
            "    float softRimBand = smoothstep(-9.0, -0.8, d) * (1.0 - smoothstep(-0.8, 0.0, d)) * inside;\n" +
            "    float rimAlpha = softRimBand * arcWeight * mix(0.55, 0.72, darkMode);\n" +
            "\n" +
            "    half3 prismTint = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismTint = clamp(prismTint / max(half(tlArc + brArc), half(0.001)), half3(0.88), half3(1.04));\n" +
            "\n" +
            "    float totalAlpha = clamp((baseGlassAlpha + bevelAlpha + rimAlpha) * uAlphaScale, 0.0, 0.88);\n" +
            "    half3 finalRgb = clamp(\n" +
            "        baseGlassRgb + prismTint * half((bevelAlpha + rimAlpha) * uAlphaScale),\n" +
            "        half3(0.0),\n" +
            "        half3(1.0)\n" +
            "    );\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile RuntimeShader sLauncherShader = null;
    private static volatile boolean sShaderFailed = false;
    private static volatile boolean sIsDarkGlobal = true;

    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final ThreadLocal<Integer> sDockDrawDepth = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Float> sDockStockRadius = ThreadLocal.withInitial(() -> -1f);
    private static final ThreadLocal<Float> sDockAlpha = ThreadLocal.withInitial(() -> 1f);
    private static final ThreadLocal<RectF> sTmpRect = ThreadLocal.withInitial(RectF::new);

    private static final Map<String, String[]> R8_TRUE_METHODS = new HashMap<>();
    private static final Map<String, String[]> R8_FALSE_METHODS = new HashMap<>();

    static {
        // Keep lightweight animation grade 1 so spring curves stay smooth
        R8_FALSE_METHODS.put("com.android.quickstep.utils.FeatureUtils", new String[]{
                "isAnimationGrade2", "isAnimationGrade3", "isAnimationGrade3Or4", "isAnimationGrade4"
        });
        R8_TRUE_METHODS.put("com.android.quickstep.utils.FeatureUtils", new String[]{
                "isAnimationGrade1", "shouldSupportAnimationTrial"
        });

        // Disable heavy VBlurUtils multi-pass backdrop blur across Launcher & UpSlide
        R8_FALSE_METHODS.put("com.originui.core.utils.VBlurUtils", new String[]{
                "gdd", "gde", "gdf", "gdg", "gdr", "gds", "gdt", "gdu", "gdv",
                "d", "e", "f", "q", "r", "s", "t", "u",
                "isOriginUiSupportBlur", "isSystemSupportBlur",
                "getGlobalBlurEnabled", "getGlobalViewBlurEnabled", "isSystemBlurSwitchOpened"
        });

        // Disable heavy TransitionBlurType full-screen dynamic blur
        R8_FALSE_METHODS.put("com.android.quickstep.gesture.TransitionBlurType", new String[]{
                "isAllScreenDynamicBlur", "isOnlyRecentsDynamicBlur"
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

    private static void syncTheme(View v) {
        if (v == null || v.getResources() == null) return;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        sIsDarkGlobal = (mode == Configuration.UI_MODE_NIGHT_YES);
    }

    private static void drawBevelGlass(Canvas canvas, View v, float l, float t, float r, float b, float radius, float alpha) {
        if (canvas == null || r <= l || b <= t || alpha <= 0.01f) return;
        RuntimeShader shader = getLauncherShader();
        if (shader == null) return;
        syncTheme(v);
        float effRadius = (radius > 0f) ? radius : (b - t) * 0.5f;
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", sIsDarkGlobal ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alpha)));
        GLASS_PAINT.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, GLASS_PAINT);
        GLASS_PAINT.setShader(null);
    }

    private static void injectDockShaderBefore(XC_MethodHook.MethodHookParam param, Paint p, float l, float t, float r, float b, float drawRx) {
        if (p == null || p.getStyle() == Paint.Style.STROKE) return;
        if (r <= l || b <= t) return;
        RuntimeShader shader = getLauncherShader();
        if (shader == null) return;

        float stockR = sDockStockRadius.get();
        float effRadius = (drawRx > 0f) ? drawRx : (stockR > 0f ? stockR : (b - t) * 0.5f);

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", sIsDarkGlobal ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", sDockAlpha.get());
        p.setShader(shader);
        p.setColor(Color.WHITE);
        p.setAlpha(255);
    }

    private static void restoreDockShaderAfter(XC_MethodHook.MethodHookParam param) {
        Object pObj = param.getObjectExtra("agsl_paint");
        if (!(pObj instanceof Paint)) return;
        Paint p = (Paint) pObj;
        p.setShader((Shader) param.getObjectExtra("agsl_shader"));
        Object cObj = param.getObjectExtra("agsl_color");
        if (cObj instanceof Integer) p.setColor((Integer) cObj);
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
                                injectDockShaderBefore(param, p, rf.left, rf.top, rf.right, rf.bottom, rx);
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
                            injectDockShaderBefore(param, p,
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
                        injectDockShaderBefore(param, p, rf.left, rf.top, rf.right, rf.bottom, -1f);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    restoreDockShaderAfter(param);
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void installGlobalZeroVBlurHooks() {
        if (sGlobalInstalled) return;
        sGlobalInstalled = true;

        // Disable cross-window blur in Launcher/UpSlide so SurfaceFlinger doesn't run heavy multi-pass blur
        Class<?> wmCls = XposedHelpers.findClassIfExists("android.view.WindowManager", null);
        if (wmCls != null) {
            try {
                XposedBridge.hookAllMethods(wmCls, "isCrossWindowBlurEnabled", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) {
                            param.setResult(false);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Clamp RenderEffect.createBlurEffect to ultra-light 6px single pass so animations run at locked 120fps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                XposedBridge.hookAllMethods(RenderEffect.class, "createBlurEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length >= 2) {
                            if (param.args[0] instanceof Float && (Float) param.args[0] > 6f) {
                                param.args[0] = 6f;
                            }
                            if (param.args[1] instanceof Float && (Float) param.args[1] > 6f) {
                                param.args[1] = 6f;
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void installLightweightRenderingHooks(ClassLoader cl, String pkg) {
        if (!LAUNCHER_ONLY_PACKAGES.contains(pkg)) return;

        // 1. Completely bypass heavy VBlurUtils material/effect calls in Launcher & UpSlide
        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            try {
                XposedHelpers.setStaticBooleanField(vBlurUtils, "a", false);
                XposedHelpers.setStaticBooleanField(vBlurUtils, "gdb", false);
                XposedHelpers.setStaticBooleanField(vBlurUtils, "gdg", false);
                XposedHelpers.setStaticBooleanField(vBlurUtils, "gdh", false);
                XposedHelpers.setStaticBooleanField(vBlurUtils, "gdi", false);
                XposedHelpers.setStaticBooleanField(vBlurUtils, "gdj", false);
            } catch (Throwable ignored) {}

            for (String mName : new String[]{
                    "a", "b", "c", "d", "e", "f", "gdy", "gdz",
                    "J", "setMaterial", "setBlurEffect", "setBlurEffectCustomized"
            }) {
                try {
                    XposedBridge.hookAllMethods(vBlurUtils, mName, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            // Cancel heavy VBlurUtils setup completely
                            if (mName.equals("J") || mName.equals("setMaterial")) {
                                param.setResult(false);
                            } else {
                                param.setResult(null);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        // 2. Neutralize View.setMaterialCustomized heavy blur in Launcher/UpSlide
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                    if (param.args != null && param.args.length >= 4) {
                        if (param.args[0] instanceof Float) param.args[0] = 0.0f;
                        if (param.args[3] instanceof Float) param.args[3] = 0.0f;
                    }
                    if (param.args != null && param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 3. Clamp all Vivo blur view subclasses to ultra-light 6px radius & zero darken scrim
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
                "com.vivo.vivoblurview.RealtimeBlurView"
        };

        for (String clsName : heavyBlurViewClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            for (String radMethod : new String[]{"setVivoBlurRadius", "setBlurRadius", "setRadius"}) {
                try {
                    XposedBridge.hookAllMethods(cls, radMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args == null) return;
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float && (Float) param.args[i] > 6f) {
                                    param.args[i] = 6f;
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

        // 4. Keep Drawer & Folder background masks translucent & lightweight (zero lag, zero search/tab bars)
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
                            if (a > 0.22f) param.args[0] = 0.22f;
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
                            if (a > 0.16f) param.args[0] = 0.16f;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 5. Dock / Hotseat (NinePatchInsideBlurView): keep exact stock corners; render curved bevel + TL/BR rim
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
                        sDockDrawDepth.set(sDockDrawDepth.get() + 1);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int d = sDockDrawDepth.get() - 1;
                        sDockDrawDepth.set(Math.max(0, d));
                        // Guarantee bevel + TL/BR rim draws even if NinePatchInsideBlurView uses a 9-patch instead of drawRoundRect
                        if (FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)
                                && param.thisObject instanceof View
                                && param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            Canvas c = (Canvas) param.args[0];
                            float rad = sDockStockRadius.get();
                            drawBevelGlass(c, v, 0f, 0f, v.getWidth(), v.getHeight(), rad, v.getAlpha());
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 6. Closed Folder Icons (FolderIcon & OriginFolderIcon): render curved bevel + TL/BR rim on folder tile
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
                                    drawBevelGlass(c, v, rf.left, rf.top, rf.right, rf.bottom, rf.width() * 0.28f, 1.0f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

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

        Class<?> featCls = XposedHelpers.findClassIfExists("com.android.quickstep.utils.FeatureUtils", cl);
        if (featCls != null) {
            try {
                Field noBlur = XposedHelpers.findFieldIfExists(featCls, "NO_BLUR");
                if (noBlur != null && Modifier.isStatic(noBlur.getModifiers())) {
                    noBlur.setAccessible(true);
                    noBlur.setBoolean(null, true);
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

        installGlobalZeroVBlurHooks();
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
