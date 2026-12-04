package com.lyfofashu05.originflagship;

import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class HeadsUpPopupHook implements IXposedHookLoadPackage {

    private static final Map<View, Integer> SAVED_TINT =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final Map<View, Integer> SAVED_ALPHA =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final ThreadLocal<Boolean> IN_INTERNAL = new ThreadLocal<>();

    private static boolean isStrictlyPinnedRow(Object rowObj) {
        if (!(rowObj instanceof View)) return false;
        View v = (View) rowObj;
        if (!v.isAttachedToWindow() || v.getVisibility() != View.VISIBLE) return false;
        try {
            if (Boolean.TRUE.equals(XposedHelpers.callMethod(rowObj, "isPinned"))) return true;
        } catch (Throwable ignored) {
            try {
                if (XposedHelpers.getBooleanField(rowObj, "mIsPinned")) return true;
            } catch (Throwable ignored2) {}
        }
        return false;
    }

    private static View findStrictlyPinnedRow(Object viewObj) {
        if (!(viewObj instanceof View)) return null;
        Object cur = viewObj;
        for (int depth = 0; depth < 8 && cur instanceof View; depth++) {
            if (cur.getClass().getName().contains("ExpandableNotificationRow")) {
                return isStrictlyPinnedRow(cur) ? (View) cur : null;
            }
            cur = ((View) cur).getParent();
        }
        return null;
    }

    private static void zeroBlurDrawableTintMask(Object dr) {
        if (dr == null) return;
        try { XposedHelpers.callMethod(dr, "setColor", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(dr, "enableDrawFallbackColor", false); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(dr, "setGrayRatio", 0f, 0f, 0f); } catch (Throwable ignored) {}
        for (String f : new String[]{
                "mMaskOpacity_1", "mMaskOpacity_2", "mMaskOpacity_3",
                "mBlackAlpha", "mGrayCoefficient", "mBlackCoefficient", "mFinalOpacity"
        }) {
            try { XposedHelpers.setFloatField(dr, f, 0f); } catch (Throwable ignored) {}
        }
        for (String f : new String[]{"mMaskColor_1", "mMaskColor_2", "mMaskColor_3"}) {
            try { XposedHelpers.setIntField(dr, f, 0); } catch (Throwable ignored) {}
        }
    }

    private static void zeroBlurGeometryTintMask(Object geo) {
        if (geo == null) return;
        for (String f : new String[]{
                "mMaskOpacity_1", "mMaskOpacity_2", "mMaskOpacity_3",
                "mBlackAlpha", "mFallbackMaskOpacity"
        }) {
            try { XposedHelpers.setFloatField(geo, f, 0f); } catch (Throwable ignored) {}
        }
        for (String f : new String[]{
                "mMaskColor_1", "mMaskColor_2", "mMaskColor_3",
                "mDarkMask", "mLightMask"
        }) {
            try { XposedHelpers.setIntField(geo, f, 0); } catch (Throwable ignored) {}
        }
    }

    private static void zeroVivoViewTintMasks(View v) {
        if (v == null) return;
        try {
            Object vivoView = XposedHelpers.getObjectField(v, "mVivoView");
            if (vivoView == null) return;
            try { XposedHelpers.callMethod(vivoView, "setBlurDarkenPercent", 0f); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(vivoView, "setBlurGrayRatio", 0f, 0f, 0f); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(vivoView, "enableWindowBlurDrawFallbackColor", false); } catch (Throwable ignored) {}
            for (String f : new String[]{
                    "mBlurGeometry", "mBackgroundBlurGeometry", "mAfterBackgroundBlurGeometry",
                    "mForegroundBlurGeometry", "mAfterForegroundBlurGeometry", "mSFBlurGeometryCache"
            }) {
                try {
                    zeroBlurGeometryTintMask(XposedHelpers.getObjectField(vivoView, f));
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static void stripBgTintOnly(View bgView) {
        if (bgView == null) return;
        try {
            int curTint = XposedHelpers.getIntField(bgView, "mTintColor");
            if (!SAVED_TINT.containsKey(bgView) && curTint != 0) SAVED_TINT.put(bgView, curTint);
            XposedHelpers.setIntField(bgView, "mTintColor", 0);
        } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(bgView, "setTint", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(bgView, "setTintColor", 0); } catch (Throwable ignored) {}

        try {
            int curAlpha = XposedHelpers.getIntField(bgView, "mDrawableAlpha");
            if (!SAVED_ALPHA.containsKey(bgView) && curAlpha > 0) SAVED_ALPHA.put(bgView, curAlpha);
            XposedHelpers.callMethod(bgView, "setDrawableAlpha", 0);
        } catch (Throwable ignored) {}

        try {
            Object drObj = XposedHelpers.getObjectField(bgView, "mBackground");
            if (drObj instanceof Drawable) {
                ((Drawable) drObj).clearColorFilter();
                try { ((Drawable) drObj).setTintList(null); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        zeroVivoViewTintMasks(bgView);
        bgView.invalidate();
    }

    private static void restoreBgOnUnpin(View bgView) {
        if (bgView == null) return;
        Integer oldTint = SAVED_TINT.remove(bgView);
        if (oldTint != null && oldTint != 0) {
            try { XposedHelpers.callMethod(bgView, "setTint", oldTint); } catch (Throwable ignored) {}
        }
        Integer oldAlpha = SAVED_ALPHA.remove(bgView);
        if (oldAlpha != null && oldAlpha > 0) {
            try { XposedHelpers.callMethod(bgView, "setDrawableAlpha", oldAlpha); } catch (Throwable ignored) {}
        }
        bgView.invalidate();
    }

    private static void handlePinnedState(final View row, boolean pinned) {
        if (row == null || Boolean.TRUE.equals(IN_INTERNAL.get())) return;
        IN_INTERNAL.set(Boolean.TRUE);
        try {
            if (pinned) {
                zeroVivoViewTintMasks(row);
                for (String f : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                    try {
                        Object bg = XposedHelpers.getObjectField(row, f);
                        if (bg instanceof View) stripBgTintOnly((View) bg);
                    } catch (Throwable ignored) {}
                }
            } else {
                for (String f : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                    try {
                        Object bg = XposedHelpers.getObjectField(row, f);
                        if (bg instanceof View) restoreBgOnUnpin((View) bg);
                    } catch (Throwable ignored) {}
                }
                try { XposedHelpers.callMethod(row, "updateBackgroundColors"); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(row, "updateBackgroundTint"); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            IN_INTERNAL.set(Boolean.FALSE);
        }

        if (pinned) {
            row.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (isStrictlyPinnedRow(row)) handlePinnedState(row, true);
                }
            }, 80L);
        }
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Track strictly pinned popup rows
        Class<?> expRowCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", cl
        );
        if (expRowCls != null) {
            try {
                XposedBridge.hookAllMethods(expRowCls, "setPinned", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        boolean pinned = (param.args != null && param.args.length > 0 && Boolean.TRUE.equals(param.args[0]));
                        handlePinnedState((View) param.thisObject, pinned);
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. NotificationBackgroundView: strip tint & solid fill alpha ONLY when strictly pinned
        Class<?> notifBgView = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
        );
        if (notifBgView != null) {
            XC_MethodHook zeroTint = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(IN_INTERNAL.get())) return;
                    if (findStrictlyPinnedRow(param.thisObject) != null
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof Integer) {
                        int val = (Integer) param.args[0];
                        if (val != 0 && param.thisObject instanceof View) {
                            SAVED_TINT.put((View) param.thisObject, val);
                        }
                        param.args[0] = 0;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBgView, "setTint", zeroTint); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBgView, "setTintColor", zeroTint); hooks++; } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(notifBgView, "setDrawableAlpha", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_INTERNAL.get())) return;
                        if (findStrictlyPinnedRow(param.thisObject) != null
                                && param.args != null && param.args.length > 0
                                && param.args[0] instanceof Integer) {
                            int val = (Integer) param.args[0];
                            if (val > 0 && param.thisObject instanceof View) {
                                SAVED_ALPHA.put((View) param.thisObject, val);
                            }
                            param.args[0] = 0;
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. VivoViewImpl: keep native blur 100% intact, zero ONLY tint/mask/darken/gray on pinned popups
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            try {
                XposedBridge.hookAllMethods(vivoViewImpl, "setBackgroundBlurDrawableParams", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object v = null;
                        try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                        if (findStrictlyPinnedRow(v) == null) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                            zeroBlurDrawableTintMask(param.args[0]);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(vivoViewImpl, "setBlurGeometryToRenderNode", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object v = null;
                        try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                        if (findStrictlyPinnedRow(v) == null) return;
                        if (param.args != null && param.args.length >= 2 && param.args[1] != null) {
                            zeroBlurGeometryTintMask(param.args[1]);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(vivoViewImpl, "setBlurDarkenPercent", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object v = null;
                        try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                        if (findStrictlyPinnedRow(v) != null && param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            param.args[0] = 0f;
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(vivoViewImpl, "setBlurGrayRatio", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object v = null;
                        try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                        if (findStrictlyPinnedRow(v) != null && param.args != null) {
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float) param.args[i] = 0f;
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(vivoViewImpl, "setBlurMaskColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object v = null;
                        try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                        if (findStrictlyPinnedRow(v) != null && param.args != null) {
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float) param.args[i] = 0f;
                                else if (param.args[i] instanceof Integer) param.args[i] = 0;
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        XposedBridge.log("HeadsUpPopupHook -> native blur + zero tint mask loaded (hooks=" + hooks + ")");
    }
}
