package com.lyfofashu05.originflagship;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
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
    private static final java.util.concurrent.atomic.AtomicBoolean sUltraLightVivoBlurInstalled = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> CLEAR_ALL_HOOKED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final ThreadLocal<Integer> sDockDrawDepth = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<View> sCurrentDockView = new ThreadLocal<>();
    private static final ThreadLocal<Float> sDockStockRadius = ThreadLocal.withInitial(() -> -1f);
    private static final ThreadLocal<Boolean> sDockInjected = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<RectF> sTmpRect = ThreadLocal.withInitial(RectF::new);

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

        R8_TRUE_METHODS.put("com.vivo.originui.core.utils.VBlurUtils", new String[]{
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
                            if (rf != null && AgslLiquidGlassRenderer.injectRimIntoPaintBefore(
                                    param, sCurrentDockView.get(), p,
                                    rf.left, rf.top, rf.right, rf.bottom,
                                    rx, sDockStockRadius.get())) {
                                sDockInjected.set(true);
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            AgslLiquidGlassRenderer.restorePaintAfter(param);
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
                            if (AgslLiquidGlassRenderer.injectRimIntoPaintBefore(
                                    param, sCurrentDockView.get(), p,
                                    (Float) param.args[0], (Float) param.args[1],
                                    (Float) param.args[2], (Float) param.args[3],
                                    (Float) param.args[4], sDockStockRadius.get())) {
                                sDockInjected.set(true);
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            AgslLiquidGlassRenderer.restorePaintAfter(param);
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
                        if (AgslLiquidGlassRenderer.injectRimIntoPaintBefore(
                                param, sCurrentDockView.get(), p,
                                rf.left, rf.top, rf.right, rf.bottom,
                                -1f, sDockStockRadius.get())) {
                            sDockInjected.set(true);
                        }
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    AgslLiquidGlassRenderer.restorePaintAfter(param);
                }
            });
        } catch (Throwable ignored) {}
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
                        if (val > 2.5f) {
                            f.setFloat(paramsObj, 2.5f);
                        } else if (val > 0.08f && val <= 1.0f) {
                            f.setFloat(paramsObj, 0.06f);
                        }
                    } else if (f.getType() == int.class) {
                        int iv = f.getInt(paramsObj);
                        if (iv >= 4 && iv <= 500) {
                            f.setInt(paramsObj, 3);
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

        // Ultra-low blur radius (4.5px / 6px) so optical lens & bending refraction dominate over blur
        if (LAUNCHER_ONLY_PACKAGES.contains(pkg)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    XposedBridge.hookAllMethods(RenderEffect.class, "createBlurEffect", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args != null && param.args.length >= 2) {
                                if (param.args[0] instanceof Float && (Float) param.args[0] > 2.5f) param.args[0] = 2.5f;
                                if (param.args[1] instanceof Float && (Float) param.args[1] > 2.5f) param.args[1] = 2.5f;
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
                                if (r > 3) param.args[1] = 3;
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
                                if (r > 3) param.args[0] = 3;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            // TARGETED_POPUP_BLUR_ZERO: disable Vivo native blur ONLY on context menu popup views (leaves Recents & Editing untouched)
        for (String popupBlurMethod : new String[]{"setBlurRadius", "setBackgroundBlurRadius", "setVivoBlurRadius"}) {
            try {
                XposedBridge.hookAllMethods(View.class, popupBlurMethod, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || param.args.length == 0) return;
                        View cur = (View) param.thisObject;
                        boolean inPopup = false;
                        int depth = 0;
                        while (cur != null && depth < 6) {
                            String cn = cur.getClass().getName();
                            if (cn.contains("PopupContainer") || cn.contains("ArrowPopup")) {
                                inPopup = true;
                                break;
                            }
                            cur = (cur.getParent() instanceof View) ? (View) cur.getParent() : null;
                            depth++;
                        }
                        if (!inPopup) return;
                        if (param.args[0] instanceof Float) param.args[0] = 0f;
                        else if (param.args[0] instanceof Integer) param.args[0] = 0;
                    }
                });
            } catch (Throwable ignored) {}
        }

        for (String viewBlurMethod : new String[]{
                    "setBlurRadius", "setBackgroundBlurRadius", "setWallpaperBlurRadius",
                    "setVivoBlurRadius", "setBlurBehindRadius", "setBlurEffectCustomized"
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
                                if (cn.equals("uf.gdf") || (cn.endsWith("VBlurParams") || cn.contains("BlurGeometry") || cn.contains("BlurParams"))) {
                                    lightenVBlurParamsObject(arg);
                                } else if (arg instanceof Float && (Float) arg > 2.5f) {
                                    param.args[i] = 2.5f;
                                } else if (arg instanceof Integer && (Integer) arg > 3 && (Integer) arg < 1000) {
                                    param.args[i] = 3;
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void installUnifiedLiquidGlassHooks(ClassLoader cl, String pkg) {
        if (!LAUNCHER_ONLY_PACKAGES.contains(pkg)) return;

        // 1. Lighten VBlurUtils params & Vivo blur views (4.5px ultra-light blur so refraction & lens stand out)
        // LAUNCHER_DELEGATOR_LIGHT_BLUR: remove heavy darken/gray tint on launcher blur surfaces
        Class<?> blurDelegator = XposedHelpers.findClassIfExists("com.vivo.blur.VivoMaterialBlurDelegator", cl);
        if (blurDelegator != null) {
            for (String mName : new String[]{"setMaterialDarkenPercent", "setMaterialGrayRatio"}) {
                try {
                    XposedBridge.hookAllMethods(blurDelegator, mName, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args != null) {
                                for (int i = 0; i < param.args.length; i++) {
                                    if (param.args[i] instanceof Float) param.args[i] = 0.0f;
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
        // BBK_NEW_BLUR_UTILS_HOOKED: clamp BBKLauncher2 NewBlurEffectUtils / BasicNewBlurEffectUtils / IconNewBlurEffectUtils
        String[] bbkBlurUtilClasses = {
                "com.bbk.launcher2.blur.NewBlurEffectUtils",
                "com.bbk.launcher2.blur.BasicNewBlurEffectUtils",
                "com.bbk.launcher2.blur.IconNewBlurEffectUtils",
                "com.bbk.launcher2.ui.blur.NewBlurEffectUtils",
                "com.bbk.launcher2.ui.blur.BasicNewBlurEffectUtils",
                "com.bbk.launcher2.ui.blur.IconNewBlurEffectUtils"
        };
        for (String utilClsName : bbkBlurUtilClasses) {
            Class<?> utilCls = XposedHelpers.findClassIfExists(utilClsName, cl);
            if (utilCls == null) continue;
            for (Method m : utilCls.getDeclaredMethods()) {
                String mn = m.getName();
                try {
                    if (mn.equals("getDrawerBlurRadius") || mn.equals("getMaxBlurRadius")
                            || mn.equals("getBlurRadius") || mn.equals("getVivoBlurRadius")) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object res = param.getResult();
                                if (res instanceof Float && (Float) res > 2.5f) param.setResult(2.5f);
                                else if (res instanceof Integer && (Integer) res > 3) param.setResult(3);
                            }
                        });
                    } else if (mn.contains("Blur") || mn.contains("Darken") || mn.contains("Material")) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                clampArgsArray(param.args, true);
                            }
                        });
                    }
                } catch (Throwable ignored) {}
            }
        }
        // QUICKSTEP_BLUR_CONTROLLERS_HOOKED: clamp BBKLauncher2 Quickstep blur managers & controllers
        String[] qsBlurControllers = new String[]{
                "com.android.quickstep.recents.utils.BlurManager",
                "com.android.quickstep.views.DynamicBlurHelper",
                "com.android.quickstep.views.StaticBlurManager",
                "com.android.quickstep.globalsearch.GlobalSearchBlurControllerImpl",
                "com.android.quickstep.hiboard.HiBoardBlurControllerImpl",
                "com.android.quickstep.perf.QuickstepDynamicBlurHelper"
        };
        for (String ctrlName : qsBlurControllers) {
            Class<?> ctrlCls = XposedHelpers.findClassIfExists(ctrlName, cl);
            if (ctrlCls == null) continue;
            for (Method m : ctrlCls.getDeclaredMethods()) {
                String mn = m.getName().toLowerCase();
                if (mn.contains("blur") || mn.contains("alpha") || mn.contains("radius") || mn.contains("darken")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                clampArgsArray(param.args, true);
                            }
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object res = param.getResult();
                                if (res instanceof Float && (Float) res > 2.5f) {
                                    param.setResult(lightenBlurFloat((Float) res));
                                } else if (res instanceof Integer && (Integer) res > 3 && (Integer) res < 800) {
                                    param.setResult(lightenBlurRadius((Integer) res));
                                }
                            }
                        });
                    } catch (Throwable ignored) {}
                }
            }
        }
        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.vivo.originui.core.utils.VBlurUtils", cl);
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
                                if (cn.equals("uf.gdf") || (cn.endsWith("VBlurParams") || cn.contains("BlurGeometry") || cn.contains("BlurParams"))) {
                                    lightenVBlurParamsObject(arg);
                                } else if (arg instanceof Float) {
                                    float f = (Float) arg;
                                    if (f > 2.5f) {
                                        param.args[i] = 2.5f;
                                    } else if (f > 0.12f && f <= 1.0f) {
                                        param.args[i] = 0.04f;
                                    }
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        String[] blurViewClasses = {
                "com.android.quickstep.views.VivoDynamicBlurView",
                "com.android.quickstep.views.VivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicNativeBlurView",
                "com.bbk.launcher2.ui.blur.NewVivoDynamicBlurView",
                "com.bbk.launcher2.ui.allapps.DrawerBlurView",
                "com.bbk.launcher2.ui.originfolder.OriginFolderIconBlurView",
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

            for (String radMethod : new String[]{"setBlurRadius", "setBackgroundBlurRadius", "setRadius"}) {
                try {
                    XposedBridge.hookAllMethods(cls, radMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.args == null) return;
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float && (Float) param.args[i] > 2.5f) {
                                    param.args[i] = 2.5f;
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

        // 2. Dock / Hotseat (NinePatchInsideBlurView):
        //    - Unified AgslLiquidGlassRenderer (max lens + bending refraction + refracted-color soft TL/BR rim)
        Class<?> dockBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.hotseat.NinePatchInsideBlurView", cl);
        if (dockBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(dockBlurCls, "setColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                            param.args[0] = 0;
                        }
                    }
                });
            } catch (Throwable ignored) {}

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
                        try {
                            Object strokeP = XposedHelpers.getObjectField(v, "gde");
                            if (strokeP instanceof Paint) {
                                ((Paint) strokeP).setAlpha(0);
                            }
                        } catch (Throwable ignored) {}

                        AgslLiquidGlassRenderer.applyLiveRefractionEffect(v, rad);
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
                            AgslLiquidGlassRenderer.drawLiquidGlass(c, v, 0f, 0f, v.getWidth(), v.getHeight(), sDockStockRadius.get(), v.getAlpha());
                        }
                        sCurrentDockView.remove();
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 3. Folders (OriginFolderIcon — including Tap & Hold! — and FolderIcon):
        //    - Uses the EXACT SAME AgslLiquidGlassRenderer on both idle and tap-and-hold states!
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

                        // Resolve active folder box even during Tap & Hold when gdm (blur view) may hide/animate
                        View blurBox = null;
                        View iconBox = null;
                        try {
                            Object bObj = XposedHelpers.getObjectField(v, "gdm");
                            if (bObj instanceof View && ((View) bObj).getWidth() > 16 && ((View) bObj).getHeight() > 16) {
                                blurBox = (View) bObj;
                            }
                        } catch (Throwable ignored) {}
                        try {
                            Object cObj = XposedHelpers.getObjectField(v, "gdk");
                            if (cObj instanceof View && ((View) cObj).getWidth() > 16 && ((View) cObj).getHeight() > 16) {
                                iconBox = (View) cObj;
                            }
                        } catch (Throwable ignored) {}

                        View targetBox = (blurBox != null && blurBox.getVisibility() == View.VISIBLE && blurBox.getAlpha() > 0.05f)
                                ? blurBox : iconBox;
                        if (targetBox == null) {
                            try {
                                int iw = (Integer) XposedHelpers.callMethod(v, "getIconDrawableWidth");
                                int ih = (Integer) XposedHelpers.callMethod(v, "getIconDrawableHeight");
                                int pl = (Integer) XposedHelpers.callMethod(v, "getIconToDrawablePaddingLeft");
                                int pt = (Integer) XposedHelpers.callMethod(v, "getIconToDrawablePaddingTop");
                                if (iw > 16 && ih > 16) {
                                    float rad = AgslLiquidGlassRenderer.dp(v, 26f);
                                    AgslLiquidGlassRenderer.drawSoftRefractedRim(c, v, pl, pt, pl + iw, pt + ih, rad, 1.0f);
                                }
                            } catch (Throwable ignored) {}
                        }
                        if (targetBox != null) {
                            float rad = AgslLiquidGlassRenderer.dp(v, 26f);
                            if (blurBox != null && blurBox.getVisibility() == View.VISIBLE) {
                                AgslLiquidGlassRenderer.applyLiveRefractionEffect(blurBox, rad);
                            } else if (iconBox != null) {
                                AgslLiquidGlassRenderer.applyLiveRefractionEffect(iconBox, rad);
                            }
                            float alpha = Math.max(targetBox.getAlpha(), 0.85f);
                            AgslLiquidGlassRenderer.drawSoftRefractedRim(
                                    c, v,
                                    targetBox.getLeft(), targetBox.getTop(),
                                    targetBox.getRight(), targetBox.getBottom(),
                                    rad, alpha);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Tap & Hold / Long-Press Folder Drag Proxy (BaseDragView) + OriginFolderIconBlurView:
        // Vivo hides OriginFolderIcon on long-press and renders a floating BaseDragView (field k1) + morph blur view.
        final Set<View> folderDragViews =
                Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

        if (originFolderCls != null) {
            try {
                XposedBridge.hookAllMethods(originFolderCls, "setDragView", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            View dv = (View) param.args[0];
                            folderDragViews.add(dv);
                            dv.setWillNotDraw(false);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> baseDragViewCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.launcherCommon.ui.dragndrop.BaseDragView", cl);
        if (baseDragViewCls != null) {
            try {
                XposedBridge.hookAllMethods(baseDragViewCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View dv = (View) param.thisObject;
                        if (!folderDragViews.contains(dv)) return;
                        int w = dv.getWidth();
                        int h = dv.getHeight();
                        if (w > 24 && h > 24) {
                            float rad = AgslLiquidGlassRenderer.dp(dv, 26f);
                            AgslLiquidGlassRenderer.applyLiveRefractionEffect(dv, rad);
                            AgslLiquidGlassRenderer.drawSoftRefractedRim(
                                    (Canvas) param.args[0], dv, 0f, 0f, w, h, rad, dv.getAlpha());
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> originFolderBlurCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.ui.originfolder.OriginFolderIconBlurView", cl);
        if (originFolderBlurCls != null) {
            try {
                XposedBridge.hookAllMethods(originFolderBlurCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View bv = (View) param.thisObject;
                        int w = bv.getWidth();
                        int h = bv.getHeight();
                        if (w > 16 && h > 16) {
                            float rad = AgslLiquidGlassRenderer.dp(bv, 26f);
                            AgslLiquidGlassRenderer.drawLiquidGlass(
                                    (Canvas) param.args[0], bv, 0f, 0f, w, h, rad, bv.getAlpha());
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Long-Press Context Menu Folder Fake View (ContainerForIconInFolderFakeView) & PopupBgBlurView:
        // In Vivo's long-press folder menu ("Folder color / Remove / Dissolve folder"), Vivo draws the folder
        // using ContainerForIconInFolderFakeView where gdm (OriginFolderIconBlurView) is not attached.
        // 1) Completely remove full-screen background blur behind long-press Context Menu
        for (String popupBgClsName : new String[]{
                "com.bbk.launcher2.launcherBasic.popup.PopupBgBlurView",
                "com.bbk.launcher2.launcherCommon.ui.BasePopupBgBlurView"
        }) {
            Class<?> pCls = XposedHelpers.findClassIfExists(popupBgClsName, cl);
            if (pCls == null) continue;
            for (String showMethod : new String[]{"show", "setIsShow", "setVisibility"}) {
                try {
                    XposedBridge.hookAllMethods(pCls, showMethod, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (param.thisObject instanceof View) {
                                View pv = (View) param.thisObject;
                                pv.setAlpha(0f);
                                if (showMethod.equals("setVisibility") && param.args != null && param.args.length > 0) {
                                    param.args[0] = View.GONE;
                                } else if (showMethod.equals("setIsShow") && param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                                    param.args[0] = false;
                                } else if (showMethod.equals("show")) {
                                    pv.setVisibility(View.GONE);
                                    param.setResult(null);
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
            for (String zeroMethod : new String[]{"setBlurRadius", "setBlurScale", "setDarkenPercent"}) {
                try {
                    XposedBridge.hookAllMethods(pCls, zeroMethod, new XC_MethodHook() {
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
        }

        // 2) Render Liquid Glass rim & live refraction on Long-Press Context Menu Folder Preview
        //    (OriginFolderPreview, ContainerForIconInFolderFakeView, and cloned OriginFolderIcon inside popup)
        for (String folderCloneClsName : new String[]{
                "com.bbk.launcher2.ui.originfolder.OriginFolderPreview",
                "com.bbk.launcher2.ui.originfolder.ContainerForIconInFolderFakeView"
        }) {
            Class<?> fcCls = XposedHelpers.findClassIfExists(folderCloneClsName, cl);
            if (fcCls == null) continue;
            try {
                XposedBridge.hookAllConstructors(fcCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            ((View) param.thisObject).setWillNotDraw(false);
                        }
                    }
                });
            } catch (Throwable ignored) {}
            for (String drawMethod : new String[]{"draw", "dispatchDraw", "onDraw"}) {
                try {
                    XposedBridge.hookAllMethods(fcCls, drawMethod, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                            if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                            View cv = (View) param.thisObject;
                            int w = cv.getWidth();
                            int h = cv.getHeight();
                            if (w > 24 && h > 24) {
                                float rad = AgslLiquidGlassRenderer.dp(cv, 26f);
                                AgslLiquidGlassRenderer.applyLiveRefractionEffect(cv, rad);
                                AgslLiquidGlassRenderer.drawSoftRefractedRim(
                                        (Canvas) param.args[0], cv, 0f, 0f, w, h, rad, 1.0f);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        // 3) Context Menu Cards (Standalone cards like "Folder color" & Grouped cards like "Remove/Dissolve/Open/Rename"):
        //    - Applies ONE unified rim per card container (never per-row inside a grouped card!)
        //    - Skips full-screen PopupBgBlurView & ignores child item rows when parent card already has glass
        final Set<View> contextMenuCardViews =
                Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

        for (String cardContainerClsName : new String[]{
                "com.vivo.originui.core.blur.VBlurLinearLayout",
                "com.vivo.originui.core.blur.VBlurRelativeLayout"
        }) {
            Class<?> cardCls = XposedHelpers.findClassIfExists(cardContainerClsName, cl);
            if (cardCls == null) continue;
            try {
                XposedBridge.hookAllConstructors(cardCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            ((View) param.thisObject).setWillNotDraw(false);
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(cardCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (!(param.thisObject instanceof View) || param.args == null || !(param.args[0] instanceof Canvas)) return;
                        View card = (View) param.thisObject;
                        if (card.getVisibility() != View.VISIBLE || card.getAlpha() <= 0.05f) return;

                        int w = card.getWidth();
                        int h = card.getHeight();
                        if (w < 60 || h < 36) return;

                        int sw = card.getResources() != null ? card.getResources().getDisplayMetrics().widthPixels : 1080;
                        int sh = card.getResources() != null ? card.getResources().getDisplayMetrics().heightPixels : 2400;
                        // Ignore full-screen backdrop blur views
                        if (w >= sw * 0.88f || h >= sh * 0.78f) return;

                        // Ensure this card is part of a popup/context menu and NOT a child row inside another hooked card
                        boolean isPopupCard = false;
                        android.view.ViewParent p = card.getParent();
                        int depth = 0;
                        while (p instanceof View && depth < 6) {
                            View pv = (View) p;
                            if (contextMenuCardViews.contains(pv)) {
                                return; // Parent container already renders the grouped rim!
                            }
                            String pName = pv.getClass().getName().toLowerCase();
                            if (pName.contains("popup") || pName.contains("menu") || pName.contains("arrow") || pName.contains("draglayer")) {
                                isPopupCard = true;
                            }
                            p = pv.getParent();
                            depth++;
                        }
                        if (!isPopupCard) return;

                        contextMenuCardViews.add(card);
                        float rad = AgslLiquidGlassRenderer.dp(card, 22f);
                        AgslLiquidGlassRenderer.applyLiveRefractionEffect(card, rad);
                        AgslLiquidGlassRenderer.drawSoftRefractedRim(
                                (Canvas) param.args[0], card, 0f, 0f, w, h, rad, card.getAlpha());
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 3b) Exact Vivo Long-Press Context Menu Cards via Foreground Drawable (works without overriding dispatchDraw!):
        //     - PopupContainerWithArrow.setPopBackgroundCorner(View): catches EVERY standalone & grouped popup card
        //     - PopupContainerFunctionView & PopupContainerBubbleView constructors: guarantees foreground rim on creation
        Class<?> popupArrowCls = XposedHelpers.findClassIfExists(
                "com.bbk.launcher2.launcherBasic.popup.PopupContainerWithArrow", cl);
        if (popupArrowCls != null) {
            try {
                XposedBridge.hookAllMethods(popupArrowCls, "setPopBackgroundCorner", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            View card = (View) param.args[0];
                            float radDp = card.getClass().getName().endsWith("PopupContainerFunctionView") ? 18f : 20f;
                            AgslLiquidGlassRenderer.attachForegroundRim(card, radDp);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        for (String exactPopupCardClsName : new String[]{
                "com.bbk.launcher2.launcherBasic.shortcut.PopupContainerFunctionView",
                "com.bbk.launcher2.launcherBasic.shortcut.PopupContainerBubbleView"
        }) {
            Class<?> pcCls = XposedHelpers.findClassIfExists(exactPopupCardClsName, cl);
            if (pcCls == null) continue;
            final float radDp = exactPopupCardClsName.endsWith("PopupContainerFunctionView") ? 18f : 20f;
            try {
                XposedBridge.hookAllConstructors(pcCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            AgslLiquidGlassRenderer.attachForegroundRim((View) param.thisObject, radDp);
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
                                if (rf.width() > 12f && rf.height() > 12f) {
                                    AgslLiquidGlassRenderer.drawSoftRefractedRim(c, v, rf.left, rf.top, rf.right, rf.bottom, rf.width() * 0.26f, 1.0f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. Recents 'X' (Clear-All) Button: same unified AgslLiquidGlassRenderer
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
                                    AgslLiquidGlassRenderer.applyLiveRefractionEffect(bv, size * 0.5f);
                                    AgslLiquidGlassRenderer.drawLiquidGlass(c, bv, l, t, l + size, t + size, size * 0.5f, bv.getAlpha());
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

        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.vivo.originui.core.utils.VBlurUtils", cl);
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
        installUnifiedLiquidGlassHooks(cl, pkg);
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
        if (lpparam != null && LAUNCHER_ONLY_PACKAGES.contains(lpparam.packageName)
                && sUltraLightVivoBlurInstalled.compareAndSet(false, true)) {
            installUltraLightVivoStockBlur();
        }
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


    private static final java.util.concurrent.atomic.AtomicInteger sJniHitLogCount = new java.util.concurrent.atomic.AtomicInteger(0);

    private static int lightenBlurRadius(int rawRadius) {
        if (rawRadius <= 0) return 0;
        return Math.min(3, Math.max(2, Math.round(rawRadius * 0.06f)));
    }

    private static float lightenBlurFloat(float rawRadius) {
        if (rawRadius <= 0f) return 0f;
        return Math.min(2.5f, Math.max(1.5f, rawRadius * 0.06f));
    }

    private static void clampArgsArray(Object[] args, boolean zeroDarken) {
        if (args == null) return;
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a == null || a instanceof Long) continue; // Skip native C++ RenderNode/SurfaceControl pointers
            String cn = a.getClass().getName();
            if (cn.equals("uf.gdf") || cn.endsWith("VBlurParams") || cn.contains("BlurGeometry") || cn.contains("BlurParams")) {
                lightenVBlurParamsObject(a);
            } else if (a instanceof Float) {
                float v = (Float) a;
                if (v > 2.5f) {
                    args[i] = lightenBlurFloat(v);
                } else if (zeroDarken && v > 0.12f && v <= 1.0f) {
                    args[i] = 0.04f;
                }
            } else if (a instanceof Integer) {
                int iv = (Integer) a;
                if (iv > 3 && iv < 800) {
                    args[i] = lightenBlurRadius(iv);
                }
            }
        }
    }

    private static void hookNativeBlurMethod(Class<?> cls, String methodName, final String mode) {
        if (cls == null) return;
        try {
            XposedBridge.hookAllMethods(cls, methodName, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null) return;
                    boolean changed = false;
                    for (int i = 0; i < param.args.length; i++) {
                        Object a = param.args[i];
                        if (a == null || a instanceof Long) continue; // Never touch native pointer args
                        if ("radius".equals(mode)) {
                            if (a instanceof Float) {
                                float v = (Float) a;
                                if (v > 2.5f) {
                                    param.args[i] = lightenBlurFloat(v);
                                    changed = true;
                                }
                            } else if (a instanceof Integer) {
                                int iv = (Integer) a;
                                if (iv > 3 && iv < 1000) {
                                    param.args[i] = lightenBlurRadius(iv);
                                    changed = true;
                                }
                            } else {
                                lightenVBlurParamsObject(a);
                            }
                        } else if ("zero".equals(mode)) {
                            if (a instanceof Float && (Float) a > 0.0f) {
                                param.args[i] = 0.0f;
                                changed = true;
                            } else if (a instanceof Integer && (Integer) a > 0 && (Integer) a <= 100) {
                                param.args[i] = 0;
                                changed = true;
                            }
                        } else if ("alpha".equals(mode)) {
                            if (a instanceof Float) {
                                float v = (Float) a;
                                if (v > 0.25f && v <= 1.0f) {
                                    param.args[i] = 0.25f;
                                    changed = true;
                                }
                            }
                        }
                    }
                    if (changed && sJniHitLogCount.getAndIncrement() < 12) {
                        XposedBridge.log(TAG + ": Clamped JNI " + cls.getSimpleName() + "." + methodName);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void installUltraLightVivoStockBlur() {
        try {
            // 1. JNI Funnel on View, RenderNode, SurfaceControl.Transaction, IVivoBlurRender, BlurRenderSettings
            String[] jniTargetClasses = new String[]{
                    "android.view.View",
                    "android.graphics.RenderNode",
                    "android.view.SurfaceControl$Transaction",
                    "android.view.blur.IVivoBlurRender",
                    "android.view.blur.BlurRenderSettings"
            };
            String[] radiusMethods = new String[]{
                    "nSetBlurRadius",
                    "nativeSetBackgroundBlurRadius",
                    "nativeSetBackgroundBlurParams",
                    "setBackgroundBlurRadius",
                    "setBackgroundBlurParams",
                    "setBlurRadius",
                    "setVivoBlurRadius",
                    "setBlurBehindRadius",
                    "setWallpaperBlurRadius",
                    "setBgBlur",
                    "setBlurEffect",
                    "setBlurEffectCustomized",
                    "setBlurEffectWithAlpha"
            };
            String[] zeroDarkenMethods = new String[]{
                    "nSetBlurDarkenPercent",
                    "nSetBlurGrayRatio",
                    "nSetBlurFallbackMaskOpacity",
                    "setBlurDarkenPercent"
            };
            String[] alphaScaleMethods = new String[]{
                    "nSetBlurAlpha",
                    "nSetBlurCrossFadeAlpha",
                    "nSetBlurScale",
                    "nSetBlurBackgroundScale",
                    "setBlurAlpha",
                    "setBlurScale",
                    "setBlurBgAlpha",
                    "setBlurAlphaAndMaterialAlpha"
            };

            for (String clsName : jniTargetClasses) {
                Class<?> c = XposedHelpers.findClassIfExists(clsName, null);
                if (c == null) continue;
                for (String m : radiusMethods) hookNativeBlurMethod(c, m, "radius");
                for (String m : zeroDarkenMethods) hookNativeBlurMethod(c, m, "zero");
                for (String m : alphaScaleMethods) hookNativeBlurMethod(c, m, "alpha");
            }

            // 2. Window blur
            hookNativeBlurMethod(Window.class, "setBackgroundBlurRadius", "radius");

            XposedBridge.log(TAG + ": JNI native blur funnel hooks installed (View/RenderNode/SurfaceControl/IVivoBlurRender)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": installUltraLightVivoStockBlur err: " + t);
        }
    }

}
