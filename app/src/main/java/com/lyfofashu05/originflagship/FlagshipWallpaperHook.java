package com.lyfofashu05.originflagship;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class FlagshipWallpaperHook implements IXposedHookLoadPackage {

    private static final String SPOOF_MODEL = "V2324";
    private static final String SPOOF_PRODUCT = "PD2324F_EX";
    private static final String SPOOF_DISPLAY = "PD2324F_EX_A_16.2.16.0.W30";
    private static final String SPOOF_INTERNET_NAME = "vivo X100 Pro";
    private static final String SPOOF_SERIES = "X";
    private static final String SPOOF_TIER = "3";

    private static volatile int sUrlLogCount = 0;

    private static String rewriteThemeApiUrl(String u) {
        if (u == null || !u.contains("vivoglobal.com") || !u.contains("?")) return u;
        String out = u;
        // Use lookahead (?=&|$) so adjacent duplicate params (proModel & promodel) BOTH get rewritten
        out = out.replaceAll("(?i)(^|[?&])model=[^&]*(?=&|$)", "$1model=" + SPOOF_MODEL);
        out = out.replaceAll("(?i)(^|[?&])proModel=[^&]*(?=&|$)", "$1proModel=" + SPOOF_PRODUCT);
        out = out.replaceAll("(?i)(^|[?&])behaviortype=[^&]*(?=&|$)", "$1behaviortype=1,4");
        out = out.replaceAll("(?i)(^|[?&])supportAiPet=0(?=&|$)", "$1supportAiPet=1");
        out = out.replaceAll("(?i)(^|[?&])supportClock=false(?=&|$)", "$1supportClock=true");
        out = out.replaceAll("(?i)(^|[?&])isSupportWidget=0(?=&|$)", "$1isSupportWidget=1");
        out = out.replaceAll("(?i)(^|[?&])widgetEngineVersion=0(?=&|$)", "$1widgetEngineVersion=2");
        out = out.replaceAll("(?i)(^|[?&])systemCapabilities=\\d+(?=&|$)", "$1systemCapabilities=63");
        out = out.replaceAll("(?i)(^|[?&])memoryInfo=\\d+(?=&|$)", "$1memoryInfo=16");
        out = out.replaceAll("(?i)(^|[?&])codeApkVersion=0(?=&|$)", "$1codeApkVersion=100");
        out = out.replaceAll("(?i)(^|[?&])width=1080(?=&|$)", "$1width=1260");
        out = out.replaceAll("(?i)(^|[?&])height=2400(?=&|$)", "$1height=2800");
        out = out.replaceAll("(?i)(^|[?&])maxWidth=1080(?=&|$)", "$1maxWidth=1260");
        out = out.replaceAll("(?i)(^|[?&])maxHeight=2400(?=&|$)", "$1maxHeight=2800");
        return out;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.bbk.theme".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Spoof SystemProperties inside com.bbk.theme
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
                        case "ro.vivo.coop.model":
                            param.setResult(SPOOF_MODEL);
                            break;
                        case "ro.product.model.bbk":
                        case "ro.product.device":
                        case "ro.product.name":
                        case "ro.build.product":
                        case "ro.vivo.product.platform":
                            param.setResult(SPOOF_PRODUCT);
                            break;
                        case "ro.build.display.id":
                            param.setResult(SPOOF_DISPLAY);
                            break;
                        case "ro.vivo.internet.name":
                        case "ro.vivo.product.release.name":
                            param.setResult(SPOOF_INTERNET_NAME);
                            break;
                        case "ro.vivo.product.series":
                            param.setResult(SPOOF_SERIES);
                            break;
                        case "ro.system.vivo.tierlevel":
                        case "ro.system.vivo.dp.level":
                            param.setResult(SPOOF_TIER);
                            break;
                        case "ro.vivo.keyguard_full_aod.enable":
                        case "persist.vivo.phone.smart_aod":
                        case "persist.vivo.enable_liquid.animation":
                        case "persist.sys.originui.aiosenabled":
                            param.setResult("1");
                            break;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(sysProps, "get", propHook); hooks++; } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(sysProps, "getInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof String)) return;
                        String k = (String) param.args[0];
                        if ("ro.system.vivo.tierlevel".equals(k) || "ro.system.vivo.dp.level".equals(k)) {
                            param.setResult(3);
                        } else if ("ro.vivo.keyguard_full_aod.enable".equals(k)
                                || "persist.vivo.phone.smart_aod".equals(k)
                                || "persist.vivo.enable_liquid.animation".equals(k)) {
                            param.setResult(1);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(sysProps, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof String)) return;
                        String k = (String) param.args[0];
                        if ("persist.vivo.enable_liquid.animation".equals(k)
                                || "persist.sys.originui.aiosenabled".equals(k)) {
                            param.setResult(true);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. Spoof Build & FtBuild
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

        // 4. Bypass local behavior / kinetic / live wallpaper hiding gates
        Class<?> behaviorImpl = XposedHelpers.findClassIfExists("com.bbk.theme.behavior.BehaviorWallpaperServiceImpl", cl);
        if (behaviorImpl != null) {
            try { XposedBridge.hookAllMethods(behaviorImpl, "shouldFilterBehavior", XC_MethodReplacement.DO_NOTHING); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(behaviorImpl, "shouldFilterBehaviorOrLiveWallpaperOrCard", XC_MethodReplacement.DO_NOTHING); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(behaviorImpl, "isBehaviorWallPaperExists", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> behaviorApkCheck = XposedHelpers.findClassIfExists("x5.b", cl);
        if (behaviorApkCheck != null) {
            try { XposedBridge.hookAllMethods(behaviorApkCheck, "isBehaviorApkExist", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(behaviorApkCheck, "isBehaviorWallPaperExists", XC_MethodReplacement.returnConstant(true)); hooks++; } catch (Throwable ignored) {}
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

        // 6. Rewrite Theme Store API query params on the fly
        try {
            XposedHelpers.findAndHookConstructor(java.net.URL.class, String.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || !(param.args[0] instanceof String)) return;
                    String orig = (String) param.args[0];
                    String rewritten = rewriteThemeApiUrl(orig);
                    if (!rewritten.equals(orig)) {
                        param.args[0] = rewritten;
                        if (sUrlLogCount < 6) {
                            sUrlLogCount++;
                            XposedBridge.log("FlagshipWallpaperHook [REWRITTEN]: " + rewritten);
                        }
                    }
                }
            });
            hooks++;
        } catch (Throwable ignored) {}

        XposedBridge.log("FlagshipWallpaperHook -> ACTIVE in " + lpparam.processName
                + " (hooks=" + hooks + ", spoof=" + SPOOF_MODEL + "/" + SPOOF_PRODUCT + ")");
    }
}
