package com.lyfofashu05.originflagship;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.provider.Settings;

import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class OriginFlagshipHook implements IXposedHookLoadPackage {

    public static final String KEY_ENABLED = "origin_flagship_enabled";
    public static final String KEY_APPLIED_AT = "origin_flagship_applied_at";
    public static final String KEY_LAST_LOG = "origin_flagship_last_log";

    private static final String[] ENABLE_FLAGS = {
            "SUPPORT_NATIVE_BLUR",
            "SUPPORT_REAL_TIME_BLUR",
            "sIsRealtimeBlurEnhanced",
            "IS_SUPPORTED_NORMAL_BLUR",
            "IS_SUPPORTED_BOUNCER_BLUR",
            "IS_SUPPORTED_KEYBOARD_BLUR",
            "SUPPORT_G2"
    };

    private static final String[] DISABLE_FLAGS = {
            "IS_SUPPORTED_ZERO_BLUR",
            "PRODUCT_VIVO_LOW_RAM",
            "DISABLE_UNLOCK_ANIM"
    };

    private static boolean isModuleEnabled(Context ctx) {
        if (ctx == null) return true;
        try {
            String val = Settings.Global.getString(ctx.getContentResolver(), KEY_ENABLED);
            return val == null || !"0".equals(val.trim());
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static String patchFacade(ClassLoader cl, String tag) {
        if (cl == null) return tag + ":cl=null";
        Class<?> facade = XposedHelpers.findClassIfExists(
                "com.vivo.common.utils.SystemPropertiesFacade", cl
        );
        if (facade == null) return tag + ":facade_not_found";

        int ok = 0;
        for (String field : ENABLE_FLAGS) {
            try {
                XposedHelpers.setStaticBooleanField(facade, field, true);
                ok++;
            } catch (Throwable ignored) {}
        }
        for (String field : DISABLE_FLAGS) {
            try {
                XposedHelpers.setStaticBooleanField(facade, field, false);
                ok++;
            } catch (Throwable ignored) {}
        }
        try {
            XposedHelpers.setStaticObjectField(facade, "PRODUCT_SERIES", "X");
            ok++;
        } catch (Throwable ignored) {}

        String status = tag + ":patched_fields=" + ok;
        XposedBridge.log("OriginFlagshipHook -> " + status);
        return status;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        final String pkg = lpparam.packageName;
        final boolean isSysUi = "com.android.systemui".equals(pkg);
        final boolean isLauncher = "com.android.launcher3".equals(pkg)
                || "com.bbk.launcher2".equals(pkg);

        if (!isSysUi && !isLauncher) return;

        final StringBuilder summary = new StringBuilder();
        summary.append(patchFacade(lpparam.classLoader, pkg));

        try {
            XposedHelpers.findAndHookMethod(
                    ActivityManager.class,
                    "isHighEndGfx",
                    XC_MethodReplacement.returnConstant(true)
            );
            summary.append(" | isHighEndGfx=true");
        } catch (Throwable t) {
            summary.append(" | highEndErr=").append(t.getMessage());
        }

        if (isSysUi) {
            try {
                Class<?> blurUtils = XposedHelpers.findClassIfExists(
                        "com.android.systemui.statusbar.BlurUtils", lpparam.classLoader
                );
                if (blurUtils != null) {
                    for (Method m : blurUtils.getDeclaredMethods()) {
                        if (m.getReturnType() == boolean.class
                                && m.getParameterCount() == 0
                                && m.getName().toLowerCase().contains("supportsblursonwindows")) {
                            XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true));
                        }
                    }
                }
            } catch (Throwable ignored) {}

            try {
                Class<?> blurRepo = XposedHelpers.findClassIfExists(
                        "com.android.systemui.window.data.repository.WindowRootViewBlurRepositoryImpl",
                        lpparam.classLoader
                );
                if (blurRepo != null) {
                    XposedHelpers.findAndHookMethod(
                            blurRepo, "setIsBlurSupported", boolean.class, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    param.args[0] = true;
                                }
                            }
                    );
                }
            } catch (Throwable ignored) {}

            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Context ctx = (Context) param.thisObject;
                    if (!isModuleEnabled(ctx)) {
                        try {
                            Settings.Global.putString(ctx.getContentResolver(), KEY_LAST_LOG,
                                    "Disabled by toggle at " + System.currentTimeMillis());
                        } catch (Throwable ignored) {}
                        return;
                    }

                    String postPatch = patchFacade(lpparam.classLoader, pkg + ":onCreate");
                    try {
                        Settings.Global.putString(
                                ctx.getContentResolver(),
                                KEY_APPLIED_AT,
                                String.valueOf(System.currentTimeMillis())
                        );
                        Settings.Global.putString(
                                ctx.getContentResolver(),
                                KEY_LAST_LOG,
                                summary + " | " + postPatch
                        );
                    } catch (Throwable t) {
                        XposedBridge.log("OriginFlagshipHook settings write err: " + t);
                    }
                }
            });
        }
    }
}
