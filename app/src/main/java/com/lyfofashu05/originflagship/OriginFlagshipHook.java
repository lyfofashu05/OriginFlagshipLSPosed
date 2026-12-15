package com.lyfofashu05.originflagship;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class OriginFlagshipHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginFlagshipEngine";

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || lpparam.packageName == null) return;

        // Baseline mode: keep Vivo flagship spoofs & native blur overrides disabled
        // so we build our custom LiquidGlassEngine + LiquidWiggleController cleanly.
        String pkg = lpparam.packageName;
        if ("com.bbk.launcher2".equals(pkg)
                || "com.android.launcher3".equals(pkg)
                || "com.android.systemui".equals(pkg)) {
            XposedBridge.log(TAG + ": custom-liquid-engine baseline active for " + pkg);
        }
    }
}
