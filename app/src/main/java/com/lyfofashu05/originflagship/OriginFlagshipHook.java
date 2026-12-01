package com.lyfofashu05.originflagship;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class OriginFlagshipHook implements IXposedHookZygoteInit, IXposedHookLoadPackage {

    public static final String KEY_ENABLED = "origin_flagship_enabled";
    public static final String KEY_APPLIED_AT = "origin_flagship_applied_at";
    public static final String KEY_LAST_LOG = "origin_flagship_last_log";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final StringBuilder GLOBAL_LOG = new StringBuilder();
    private static volatile Context sSysUiContext = null;

    private static final String[] FACADE_CLASSES = {
            "com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade",
            "com.vivo.common.utils.SystemPropertiesFacade",
            "com.vivo.blur.VivoMaterialBlurDelegator",
            "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator",
            "com.vivo.island.animation.IslandAnimConfigsCommon",
            "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial"
    };

    private static final String[] TRUE_FIELDS = {
            "SUPPORT_NATIVE_BLUR",
            "SUPPORT_REAL_TIME_BLUR",
            "sIsRealtimeBlurEnhanced",
            "IS_SUPPORTED_NORMAL_BLUR",
            "IS_SUPPORTED_BOUNCER_BLUR",
            "IS_SUPPORTED_KEYBOARD_BLUR",
            "SUPPORT_ISLAND",
            "SUPPORT_G2",
            "SUPPORT_FULL_AOD",
            "sIsBlurSupported",
            "sIsGlassSupported"
    };

    private static final String[] FALSE_FIELDS = {
            "IS_SUPPORTED_ZERO_BLUR",
            "PRODUCT_VIVO_LOW_RAM",
            "DISABLE_UNLOCK_ANIM"
    };

    @Override
    public void initZygote(StartupParam startupParam) {
        try {
            Class<?> ftBuild = XposedHelpers.findClassIfExists("android.os.FtBuild", null);
            if (ftBuild != null) hookIntMethod(ftBuild, "getTierLevel", 1);
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(
                    ActivityManager.class,
                    "isHighEndGfx",
                    XC_MethodReplacement.returnConstant(true)
            );
        } catch (Throwable ignored) {}

        try {
            Class<?> sysProps = XposedHelpers.findClassIfExists("android.os.SystemProperties", null);
            if (sysProps != null) {
                XposedBridge.hookAllMethods(sysProps, "get", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.system.vivo.tierlevel".equals(k)) param.setResult("1");
                        else if ("ro.vivo.product.series".equals(k)) param.setResult("X");
                        else if ("ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "persist.sys.add_blurnoise_supported".equals(k)
                                || "persist.sys.enable_third_blur".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) param.setResult("1");
                        else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)) param.setResult("0");
                        else if ("persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.sys.static_blur_mode".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) param.setResult("false");
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.system.vivo.tierlevel".equals(k)
                                || "ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) param.setResult(1);
                        else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)) param.setResult(0);
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "persist.blur.GPU.enable".equals(k)
                                || "debug.blur.vibrancy.blender".equals(k)) param.setResult(true);
                        else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)
                                || "persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.sys.static_blur_mode".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) param.setResult(false);
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> ftFeature = XposedHelpers.findClassIfExists("android.util.FtFeature", null);
            if (ftFeature != null) {
                XposedBridge.hookAllMethods(ftFeature, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String key = String.valueOf(param.args[0]).toLowerCase();
                        if (key.contains("blur") || key.contains("island")
                                || key.contains("glass") || key.contains("full_aod")
                                || key.contains("vibrancy") || key.contains("wave")
                                || key.contains("flash")) {
                            param.setResult(true);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void flushLogToSettings() {
        Context ctx = sSysUiContext;
        if (ctx == null) return;
        try {
            Settings.Global.putString(ctx.getContentResolver(), KEY_APPLIED_AT, String.valueOf(System.currentTimeMillis()));
            Settings.Global.putString(ctx.getContentResolver(), KEY_LAST_LOG, GLOBAL_LOG.toString());
        } catch (Throwable ignored) {}
    }

    private static void patchClassLoader(final ClassLoader cl, final String source) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        int fieldCount = 0;
        int hookCount = 0;

        for (String clsName : FACADE_CLASSES) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            for (String f : TRUE_FIELDS) {
                try { XposedHelpers.setStaticBooleanField(cls, f, true); fieldCount++; } catch (Throwable ignored) {}
            }
            for (String f : FALSE_FIELDS) {
                try { XposedHelpers.setStaticBooleanField(cls, f, false); fieldCount++; } catch (Throwable ignored) {}
            }
            try { XposedHelpers.setStaticObjectField(cls, "PRODUCT_SERIES", "X"); fieldCount++; } catch (Throwable ignored) {}
        }

        // 1. SystemPropertiesFacade
        Class<?> pluginFacade = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade", cl
        );
        if (pluginFacade != null) {
            String[] enableMethods = {
                    "supportAtomIsland", "enableQSHwLayer", "enableQsHardwareOptimize",
                    "enableSuperQSEditOpt", "fullUsageForRightSpace", "isFeatureForOS3_1",
                    "canShowBoostMode", "isSupportQsIconSymbols", "isSupportNightPear",
                    "supportFlashChargeEffect", "isSupportWireless", "isSupport80wOrAbove",
                    "isSupport200wOrAbove"
            };
            for (String em : enableMethods) hookCount += hookBooleanMethod(pluginFacade, em, true);

            String[] disableMethods = {
                    "isLowPerformanceDevice", "isNotSupportTimeAnimation", "isNotRunCustomizerAnim",
                    "isQs2x2MusicDefaultClose", "disableDecimalChargeAnim", "shouldHideSilentTile",
                    "isOptimizeFor4G", "isOptimizeFor6G", "isIslandTextVibrancyEffectDisableDevices",
                    "shouldDisablePickupCodeAnim", "isNotSupportOutBatteryPercentage"
            };
            for (String dm : disableMethods) hookCount += hookBooleanMethod(pluginFacade, dm, false);
            hookCount += hookIntMethod(pluginFacade, "getPerformanceLevel", 1);
        }

        // 2. Control Center Material Gate
        Class<?> qsCenterWin = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.vivoqscenter.QSCenterWindowView", cl
        );
        if (qsCenterWin != null) hookCount += hookBooleanMethod(qsCenterWin, "isSupportQSMaterial", true);

        Class<?> superQsPanel = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.vivoqscenter.VivoSuperQSPanel", cl
        );
        if (superQsPanel != null) hookCount += hookBooleanMethod(superQsPanel, "isShowGradientBlur", true);

        // 3. NOTIFICATION SHADE MEDIA PLAYER -> IlluminationDrawable
        Class<?> illumDrawable = XposedHelpers.findClassIfExists(
                "com.android.systemui.media.controls.ui.drawable.IlluminationDrawable", cl
        );
        if (illumDrawable != null) {
            try {
                XposedBridge.hookAllMethods(illumDrawable, "draw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            int bg = XposedHelpers.getIntField(param.thisObject, "backgroundColor");
                            int glassBg = Color.argb(44, Color.red(bg), Color.green(bg), Color.blue(bg));
                            XposedHelpers.setIntField(param.thisObject, "backgroundColor", glassBg);
                            Object paintObj = XposedHelpers.getObjectField(param.thisObject, "paint");
                            if (paintObj instanceof Paint) ((Paint) paintObj).setColor(glassBg);
                        } catch (Throwable ignored) {}
                    }
                });
                XposedBridge.hookAllMethods(illumDrawable, "setBackgroundColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                            int orig = (Integer) param.args[0];
                            param.args[0] = Color.argb(44, Color.red(orig), Color.green(orig), Color.blue(orig));
                        }
                    }
                });
                hookCount += 2;
            } catch (Throwable ignored) {}
        }

        // 4. 2x2 QS MUSIC CARD (VivoQsMixMusicContainer + VivoMixMusicPluginManager)
        Class<?> mixMusicMgr = XposedHelpers.findClassIfExists(
                "com.vivo.systemui.plugin.VivoMixMusicPluginManager", cl
        );
        if (mixMusicMgr != null) {
            try {
                XposedBridge.hookAllMethods(mixMusicMgr, "onLoadPluginView", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null) {
                            for (Object arg : param.args) {
                                if (arg instanceof View) {
                                    makeMusicContainerGlassy((View) arg, cl);
                                }
                            }
                        }
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> mixMusicContainer = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoQsMixMusicContainer", cl
        );
        if (mixMusicContainer != null) {
            try {
                XposedBridge.hookAllMethods(mixMusicContainer, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            final View v = (View) param.thisObject;
                            v.post(() -> makeMusicContainerGlassy(v, cl));
                        }
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        // Also catch child views added dynamically to VivoQsMixMusicContainer
        try {
            XposedBridge.hookAllMethods(ViewGroup.class, "addView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null) return;
                    String name = param.thisObject.getClass().getName();
                    if (name.endsWith("VivoQsMixMusicContainer") || name.endsWith("VivoQs2x4MixMusicContainer")) {
                        final View container = (View) param.thisObject;
                        container.post(() -> makeMusicContainerGlassy(container, cl));
                    }
                }
            });
            hookCount++;
        } catch (Throwable ignored) {}

        Class<?> musicBlurCtrl = XposedHelpers.findClassIfExists(
                "com.vivo.blur.VivoMixMusicBlurController", cl
        );
        if (musicBlurCtrl != null) {
            hookCount += hookBooleanMethod(musicBlurCtrl, "supportMaterialBlur", true);
            hookCount += hookBooleanMethod(musicBlurCtrl, "isBlurNotifDownshift", false);
        }

        // 5. TOP-RIGHT 3 BUTTONS + QS CARDS (Clamp ONLY dark/grey masks — NEVER clamp white slider progress!)
        Class<?> materialParams = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoThreeLayerMaterialParams", cl
        );
        if (materialParams != null) {
            XposedBridge.hookAllConstructors(materialParams, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    clampDarkMasksOnly(param.thisObject);
                }
            });
            hookCount++;
        }

        Class<?> materialParamsKt = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoThreeLayerMaterialParamsKt", cl
        );
        if (materialParamsKt != null) {
            for (Method m : materialParamsKt.getDeclaredMethods()) {
                String name = m.getName();
                if (name.startsWith("getQs") && !name.contains("Progress") && m.getParameterCount() == 0) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            clampDarkMasksOnly(param.getResult());
                        }
                    });
                    hookCount++;
                }
            }
        }

        // 6. Core Blur & Vibrancy Gates (NO blind setMaskOpacity2 clamp so white slider fill stays 100% solid!)
        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            hookCount += hookBooleanMethod(vBlurUtils, "isOriginUiSupportBlur", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSystemSupportBlur", true);
            hookCount += hookBooleanMethod(vBlurUtils, "getGlobalBlurEnabled", true);
            hookCount += hookBooleanMethod(vBlurUtils, "getGlobalViewBlurEnabled", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSystemBlurSwitchOpened", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSupportTransparentColor", true);
        }

        String[] effectViewClasses = {
                "com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectConstraintLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectFrameLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectImageView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectSimpleView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectTextView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectListView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectRelativeLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectLinearLayout",
                "com.vivo.systemuiplugin.common_control.blur.CommonControlBlurHelper",
                "com.vivo.systemuiplugin.common.config.VivoCustomizedConfig",
                "com.vivo.systemuiplugin.systemui.animation.OriginOSAnimationController",
                "com.vivo.systemuiplugin.android.systemui.qs.paneltile.VivoPanelTileViewImpl",
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoDetailCoverView",
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoFocusDetailItemView"
        };
        for (String evName : effectViewClasses) {
            Class<?> evCls = XposedHelpers.findClassIfExists(evName, cl);
            if (evCls == null) continue;
            hookCount += hookBooleanMethod(evCls, "supportBlur", true);
            hookCount += hookBooleanMethod(evCls, "supportBlurIgnoreFlag", true);
            hookCount += hookBooleanMethod(evCls, "supportGradientBlur", true);
            hookCount += hookBooleanMethod(evCls, "isBlurEnable", true);
            hookCount += hookBooleanMethod(evCls, "shouldUseVivoBlur", true);
            hookCount += hookBooleanMethod(evCls, "shouldUseBlurEffect", true);
            hookCount += hookBooleanMethod(evCls, "colorSupportBlur", true);
            hookCount += hookBooleanMethod(evCls, "isRealtimeBlurSwitchEnable", true);
        }

        Class<?> clockCompanion = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial$Companion", cl
        );
        if (clockCompanion != null) {
            hookCount += hookBooleanMethod(clockCompanion, "isGlassSupported", true);
            hookCount += hookBooleanMethod(clockCompanion, "isBlurSupported", true);
            hookCount += hookBooleanMethod(clockCompanion, "initGlassSupported", true);
        }

        String[] blurUtilClasses = {
                "com.android.systemui.statusbar.BlurUtils",
                "com.android.systemui.shared.system.BlurUtils"
        };
        for (String buName : blurUtilClasses) {
            Class<?> buCls = XposedHelpers.findClassIfExists(buName, cl);
            if (buCls == null) continue;
            for (Method m : buCls.getDeclaredMethods()) {
                if (m.getReturnType() == boolean.class
                        && m.getParameterCount() == 0
                        && m.getName().toLowerCase().contains("supportsblursonwindows")) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true));
                    hookCount++;
                }
            }
        }

        if (fieldCount > 0 || hookCount > 0) {
            String msg = source + "(fields=" + fieldCount + ",hooks=" + hookCount + ")";
            XposedBridge.log("OriginFlagshipHook -> " + msg);
            synchronized (GLOBAL_LOG) {
                if (GLOBAL_LOG.length() > 0) GLOBAL_LOG.append(" | ");
                GLOBAL_LOG.append(msg);
            }
            flushLogToSettings();
        }
    }

    private static void makeMusicContainerGlassy(View root, ClassLoader cl) {
        if (root == null) return;
        float radiusPx = 62f;
        try {
            // Strip opaque dark backgrounds from child views inside the remote music widget
            stripDarkBackgrounds(root, 0);

            GradientDrawable glassBg = new GradientDrawable();
            glassBg.setColor(0x28FFFFFF);
            glassBg.setCornerRadius(radiusPx);
            glassBg.setStroke(2, 0x33FFFFFF);
            root.setBackground(glassBg);

            Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
            if (vBlurUtils != null) {
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurEffect", root, 1);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialAlpha", root, 0.22f);
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurCornerRadius", root, radiusPx);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialG2Style", root, true);
            }
        } catch (Throwable ignored) {}
    }

    private static void stripDarkBackgrounds(View v, int depth) {
        if (v == null || depth > 5) return;
        if (depth > 0) {
            Drawable bg = v.getBackground();
            if (bg != null) {
                // Make opaque card backgrounds translucent without hiding album art or buttons
                if (v instanceof ViewGroup || bg instanceof ColorDrawable || bg instanceof GradientDrawable) {
                    bg.mutate().setAlpha(0);
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                stripDarkBackgrounds(vg.getChildAt(i), depth + 1);
            }
        }
    }

    private static boolean isLightColor(int color) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        return r > 200 && g > 200 && b > 200;
    }

    private static void clampDarkMasksOnly(Object obj) {
        if (obj == null) return;
        try {
            Field c1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor1");
            Field f1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity1");
            if (f1 != null && (c1 == null || !isLightColor(c1.getInt(obj)))) {
                if (f1.getFloat(obj) > 0.22f) f1.setFloat(obj, 0.14f);
            }

            Field c2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor2");
            Field f2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity2");
            if (f2 != null && (c2 == null || !isLightColor(c2.getInt(obj)))) {
                if (f2.getFloat(obj) > 0.24f) f2.setFloat(obj, 0.16f);
            }

            Field c3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor3");
            Field f3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity3");
            if (f3 != null && (c3 == null || !isLightColor(c3.getInt(obj)))) {
                if (f3.getFloat(obj) > 0.20f) f3.setFloat(obj, 0.10f);
            }
        } catch (Throwable ignored) {}
    }

    private static int hookBooleanMethod(Class<?> cls, String name, boolean result) {
        int count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getReturnType() == boolean.class) {
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                count++;
            }
        }
        return count;
    }

    private static int hookIntMethod(Class<?> cls, String name, int result) {
        int count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getReturnType() == int.class) {
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                count++;
            }
        }
        return count;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        final String pkg = lpparam.packageName;
        final boolean isTarget = "android".equals(pkg)
                || "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.android.launcher3".equals(pkg)
                || "com.bbk.launcher2".equals(pkg);

        if (!isTarget) return;

        patchClassLoader(lpparam.classLoader, pkg + ":main");

        if ("com.android.systemui".equals(pkg)) {
            try {
                Class<?> ctxWrapper = XposedHelpers.findClassIfExists(
                        "com.android.systemui.shared.plugins.PluginActionManager$PluginContextWrapper",
                        lpparam.classLoader
                );
                if (ctxWrapper != null) {
                    XposedBridge.hookAllMethods(ctxWrapper, "getClassLoader", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof ClassLoader) {
                                patchClassLoader((ClassLoader) res, "SystemUIPlugin:ctx");
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            try {
                Class<?> pluginFactory = XposedHelpers.findClassIfExists(
                        "com.android.systemui.shared.plugins.PluginInstance$PluginFactory",
                        lpparam.classLoader
                );
                if (pluginFactory != null) {
                    XposedBridge.hookAllMethods(pluginFactory, "createPluginContext", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof Context) {
                                patchClassLoader(((Context) res).getClassLoader(), "SystemUIPlugin:factory");
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    sSysUiContext = (Context) param.thisObject;
                    flushLogToSettings();
                }
            });
        }
    }
}
