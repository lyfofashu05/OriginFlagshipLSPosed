package com.lyfofashu05.originflagship;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": stock native blur hook loaded in " + lpparam.processName);

        // 1. Native island blur static flags
        try {
            Class<?> cfg = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimConfigsCommon", cl);
            try { XposedHelpers.setStaticBooleanField(cfg, "DEBUG_ENABLE_ISLAND_BLUR", true); } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticBooleanField(cfg, "SUPPORT_REAL_TIME_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        try {
            Class<?> anim = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            try { XposedHelpers.setStaticBooleanField(anim, "DEBUG_USE_G2_CORNER_FOR_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        try {
            Class<?> content = XposedHelpers.findClass("com.vivo.island.view.CapsuleContentView", cl);
            try { XposedHelpers.setStaticBooleanField(content, "ENABLE_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        // 2. Unlock realtime blur switch checks
        try {
            Class<?> utils = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimationConfigUtils", cl);
            XposedBridge.hookAllMethods(utils, "isRealtimeBlurSwitchEnable", XC_MethodReplacement.returnConstant(true));
            XposedBridge.hookAllMethods(utils, "isSupportRealtimeBlurSwitch", XC_MethodReplacement.returnConstant(true));
            XposedBridge.hookAllMethods(utils, "supportRealtimeBlurSwitch", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}

        try {
            Class<?> receiver = XposedHelpers.findClass("com.vivo.island.data.AtomIslandsDataReceiver$1", cl);
            XposedBridge.hookAllMethods(receiver, "isRealtimeBlurSwitchEnable", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}

        // 3. Force blur scene active on DynamicCapsuleContainer
        try {
            Class<?> container = XposedHelpers.findClass("com.vivo.island.view.DynamicCapsuleContainer", cl);
            XposedBridge.hookAllMethods(container, "needUseBlurScene", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}

        // 4. Verify updateBlurAppearance runs
        try {
            Class<?> anim = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            XposedBridge.hookAllMethods(anim, "updateBlurAppearance", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        boolean vis = XposedHelpers.getBooleanField(param.thisObject, "mBlurVisible");
                        XposedBridge.log(TAG + ": updateBlurAppearance -> mBlurVisible=" + vis);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }
}
