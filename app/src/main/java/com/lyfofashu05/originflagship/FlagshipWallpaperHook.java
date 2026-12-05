package com.lyfofashu05.originflagship;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class FlagshipWallpaperHook implements IXposedHookLoadPackage {

    // Vivo X200 Pro Global identity — scoped strictly to com.bbk.theme
    private static final String SPOOF_MODEL = "V2413";
    private static final String SPOOF_PRODUCT = "PD2405F_EX";
    private static final String SPOOF_DISPLAY = "PD2405F_EX_A_16.2.16.0.W30";
    private static final String SPOOF_SERIES = "X";
    private static final String SPOOF_TIER = "3";

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.bbk.theme".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Spoof model/product/display/tier SystemProperties ONLY inside com.bbk.theme
        Class<?> sysProps = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
        if (sysProps != null) {
            XC_MethodHook propHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof String)) return;
                    String key = (String) param.args[0];
                    switch (key) {
                        case "ro.product.model":
                        case "ro.vivo.product.model":
                        case "ro.vivo.product.release.model":
                            param.setResult(SPOOF_MODEL);
                            break;
                        case "ro.product.device":
                        case "ro.build.product":
                        case "ro.vivo.product.platform":
                            param.setResult(SPOOF_PRODUCT);
                            break;
                        case "ro.build.display.id":
                            param.setResult(SPOOF_DISPLAY);
                            break;
                        case "ro.vivo.product.series":
                            param.setResult(SPOOF_SERIES);
                            break;
                        case "ro.system.vivo.tierlevel":
                            param.setResult(SPOOF_TIER);
                            break;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(sysProps, "get", propHook); hooks++; } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(sysProps, "getInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && "ro.system.vivo.tierlevel".equals(param.args[0])) {
                            param.setResult(3);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. Spoof Build & FtBuild inside com.bbk.theme
        try { XposedHelpers.setStaticObjectField(android.os.Build.class, "MODEL", SPOOF_MODEL); } catch (Throwable ignored) {}
        try { XposedHelpers.setStaticObjectField(android.os.Build.class, "DEVICE", SPOOF_PRODUCT); } catch (Throwable ignored) {}
        try { XposedHelpers.setStaticObjectField(android.os.Build.class, "PRODUCT", SPOOF_PRODUCT); } catch (Throwable ignored) {}
        try { XposedHelpers.setStaticObjectField(android.os.Build.class, "DISPLAY", SPOOF_DISPLAY); } catch (Throwable ignored) {}

        Class<?> ftBuild = XposedHelpers.findClassIfExists("android.os.FtBuild", cl);
        if (ftBuild != null) {
            try { XposedBridge.hookAllMethods(ftBuild, "getProductName", XC_MethodReplacement.returnConstant(SPOOF_PRODUCT)); hooks++; } catch (Throwable ignored) {}
        }

        // 3. Spoof Theme Store model, series & Vivo internal utils
        Class<?> themeUtils = XposedHelpers.findClassIfExists("com.bbk.theme.utils.ThemeUtils", cl);
        if (themeUtils != null) {
            try { XposedBridge.hookAllMethods(themeUtils, "getModel", XC_MethodReplacement.returnConstant(SPOOF_MODEL)); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(themeUtils, "isBehaviorSupportHeightSensor", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> seriesUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.o1", cl);
        if (seriesUtil != null) {
            try { XposedBridge.hookAllMethods(seriesUtil, "getProductSeries", XC_MethodReplacement.returnConstant(SPOOF_SERIES)); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> sysUtils = XposedHelpers.findClassIfExists("com.vivo.ic.SystemUtils", cl);
        if (sysUtils != null) {
            try { XposedBridge.hookAllMethods(sysUtils, "getProductName", XC_MethodReplacement.returnConstant(SPOOF_PRODUCT)); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> reqParams = XposedHelpers.findClassIfExists("com.vivo.effectengine.aisdk.network.params.CommonRequestParams", cl);
        if (reqParams != null) {
            try { XposedBridge.hookAllMethods(reqParams, "getModel", XC_MethodReplacement.returnConstant(SPOOF_MODEL)); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(reqParams, "getProduct", XC_MethodReplacement.returnConstant(SPOOF_PRODUCT)); hooks++; } catch (Throwable ignored) {}
        }

        // 4. Bypass local behavior / live wallpaper filtering
        Class<?> behaviorImpl = XposedHelpers.findClassIfExists("com.bbk.theme.behavior.BehaviorWallpaperServiceImpl", cl);
        if (behaviorImpl != null) {
            try { XposedBridge.hookAllMethods(behaviorImpl, "shouldFilterBehavior", XC_MethodReplacement.DO_NOTHING); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(behaviorImpl, "shouldFilterBehaviorOrLiveWallpaperOrCard", XC_MethodReplacement.DO_NOTHING); hooks++; } catch (Throwable ignored) {}
        }

        // 5. Unlock lockscreen & editor live wallpaper capability checks
        Class<?> applyHelper = XposedHelpers.findClassIfExists("com.bbk.theme.apply.ApplyThemeHelper", cl);
        if (applyHelper != null) {
            try { XposedBridge.hookAllMethods(applyHelper, "currentLockStyleSupportLive", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> cropCommon = XposedHelpers.findClassIfExists("com.bbk.theme.crop.common.d", cl);
        if (cropCommon != null) {
            try { XposedBridge.hookAllMethods(cropCommon, "lockSupportLiveWallpaper", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> editDesc = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.bean.EditThemeDescriptionInfo", cl);
        if (editDesc != null) {
            try { XposedBridge.hookAllMethods(editDesc, "isSupportLiveResDir", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
        }

        XposedBridge.log("FlagshipWallpaperHook -> ACTIVE in " + lpparam.processName + " (hooks=" + hooks + ", spoof=" + SPOOF_MODEL + "/" + SPOOF_PRODUCT + ")");
    }
}
