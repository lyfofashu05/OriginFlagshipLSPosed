package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class HeadsUpPopupHook implements IXposedHookLoadPackage {

    // Low 16px raw blur: visibly glassy without GPU frame drops; zero material preset = zero grey tint
    private static final int LIGHT_BLUR_RADIUS_PX = 16;

    private static final Map<View, Boolean> ACTIVE_HEADSUP_ROWS =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, Integer> SAVED_BG_ALPHAS =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final ThreadLocal<Boolean> IN_POPUP_STYLE = new ThreadLocal<>();

    private static volatile int sLogCount = 0;

    private static boolean isHeadsUpRow(Object rowObj) {
        if (rowObj == null) return false;
        if (rowObj instanceof View && Boolean.TRUE.equals(ACTIVE_HEADSUP_ROWS.get(rowObj))) {
            return true;
        }
        for (String m : new String[]{"isPinned", "isHeadsUp", "isHeadsUpState", "isHeadsUpAnimatingAway", "mustStayOnScreen"}) {
            try {
                if (Boolean.TRUE.equals(XposedHelpers.callMethod(rowObj, m))) return true;
            } catch (Throwable ignored) {}
        }
        for (String f : new String[]{"mIsPinned", "mIsHeadsUp", "mHeadsUpAnimatingAway"}) {
            try {
                if (XposedHelpers.getBooleanField(rowObj, f)) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static boolean isInsideHeadsUpRow(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 10 && cur instanceof View; depth++) {
            View cv = (View) cur;
            if (Boolean.TRUE.equals(ACTIVE_HEADSUP_ROWS.get(cv))) {
                return true;
            }
            String cn = cv.getClass().getName();
            if (cn.contains("ExpandableNotificationRow") || cn.contains("ActivatableNotificationView")) {
                if (isHeadsUpRow(cv)) return true;
            }
            if (cn.contains("HeadsUp")) {
                return true;
            }
            cur = cv.getParent();
        }
        return false;
    }

    private static boolean isAnyArgHeadsUp(Object[] args) {
        if (args == null) return false;
        for (Object a : args) {
            if (a instanceof View && isInsideHeadsUpRow(a)) return true;
        }
        return false;
    }

    private static boolean isDarkMode(View v) {
        try {
            int uiMode = v.getResources().getConfiguration().uiMode;
            return (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Strips Vivo's grey-tinted material preset and applies ONLY raw lightweight 16px blur.
     * Never calls VBlurUtils.setBlurEffect or setMaterial (those inject grey tint + heavy GPU lag).
     */
    private static void applyRawLightBlurNoMaterial(View target) {
        if (target == null) return;
        float cornerPx = 48f;
        try {
            cornerPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 22f, target.getResources().getDisplayMetrics()
            );
        } catch (Throwable ignored) {}

        // 1. Clear heavy tinted material preset first
        for (String m : new String[]{"clearMaterial", "clearBlurBg"}) {
            try { XposedHelpers.callMethod(target, m); } catch (Throwable ignored) {}
        }
        try { XposedHelpers.callMethod(target, "setMaterial", 0); } catch (Throwable ignored) {}

        // 2. Apply raw lightweight 16px blur directly on mVivoView with zero darken/gray/mask
        try {
            Object vivoView = XposedHelpers.getObjectField(target, "mVivoView");
            if (vivoView != null) {
                try { XposedHelpers.callMethod(vivoView, "clearMaterial"); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setMaterial", 0); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setMaterialDarkenPercent", 0f); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setMaterialGrayRatio", 0f); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurMaskColor", 0); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurMode", 1); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurRadius", LIGHT_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBackgroundBlurRadius", LIGHT_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurCornerRadius", cornerPx); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurAlpha", 1.0f); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        try { XposedHelpers.callMethod(target, "setBlurRadius", LIGHT_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(target, "setBackgroundBlurRadius", LIGHT_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
    }

    private static void clearHeavyBlurOnChild(View v) {
        if (v == null) return;
        try { XposedHelpers.callMethod(v, "clearMaterial"); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(v, "setMaterial", 0); } catch (Throwable ignored) {}
        try {
            Object vivoView = XposedHelpers.getObjectField(v, "mVivoView");
            if (vivoView != null) {
                try { XposedHelpers.callMethod(vivoView, "clearMaterial"); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setMaterial", 0); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurMode", 0); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurRadius", 0); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static void styleBackgroundViewCleanGlass(Object bgObj) {
        if (!(bgObj instanceof View)) return;
        View bgView = (View) bgObj;

        // 1. Remove grey/color tint completely
        try { XposedHelpers.setIntField(bgView, "mTintColor", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(bgView, "setTint", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(bgView, "setTintColor", 0); } catch (Throwable ignored) {}

        try {
            Object drObj = XposedHelpers.getObjectField(bgView, "mBackground");
            if (drObj instanceof Drawable) {
                Drawable d = (Drawable) drObj;
                d.clearColorFilter();
                try { d.setTintList(null); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        Drawable viewBg = bgView.getBackground();
        if (viewBg != null) {
            viewBg.clearColorFilter();
            try { viewBg.setTintList(null); } catch (Throwable ignored) {}
        }

        // 2. Keep clean frosted translucent body (readable, not transparent)
        try {
            int curAlpha = XposedHelpers.getIntField(bgView, "mDrawableAlpha");
            if (!SAVED_BG_ALPHAS.containsKey(bgView)) {
                SAVED_BG_ALPHAS.put(bgView, curAlpha);
            }
            int frostedAlpha = isDarkMode(bgView) ? 205 : 215;
            XposedHelpers.callMethod(bgView, "setDrawableAlpha", frostedAlpha);
        } catch (Throwable ignored) {}

        // 3. Apply lightweight raw 16px blur without grey material preset
        applyRawLightBlurNoMaterial(bgView);
        bgView.invalidate();
    }

    private static void restoreBackgroundView(Object bgObj) {
        if (!(bgObj instanceof View)) return;
        View bgView = (View) bgObj;
        Integer saved = SAVED_BG_ALPHAS.remove(bgView);
        if (saved != null) {
            try { XposedHelpers.callMethod(bgView, "setDrawableAlpha", saved); } catch (Throwable ignored) {}
            bgView.invalidate();
        }
    }

    private static void applyCleanGlassHeadsUpNow(View row) {
        if (row == null || Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
        IN_POPUP_STYLE.set(Boolean.TRUE);
        try {
            // Clear any heavy material blur attached to the outer row container
            clearHeavyBlurOnChild(row);
            try { XposedHelpers.setIntField(row, "mBgTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.setIntField(row, "mCurrentBackgroundTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(row, "setBackgroundTintColor", 0); } catch (Throwable ignored) {}

            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try {
                    Object bg = XposedHelpers.getObjectField(row, fName);
                    styleBackgroundViewCleanGlass(bg);
                } catch (Throwable ignored) {}
            }

            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child == null) continue;
                    if (child.getClass().getName().contains("NotificationBackgroundView")) {
                        styleBackgroundViewCleanGlass(child);
                    } else {
                        clearHeavyBlurOnChild(child);
                    }
                }
            }

            if (sLogCount < 6) {
                sLogCount++;
                XposedBridge.log("HeadsUpPopupHook -> applied untinted raw 16px glass on " + row.getClass().getSimpleName());
            }
        } catch (Throwable ignored) {
        } finally {
            IN_POPUP_STYLE.set(Boolean.FALSE);
        }
    }

    private static void restoreRowOnUnpin(View row) {
        if (row == null || Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
        IN_POPUP_STYLE.set(Boolean.TRUE);
        try {
            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try { restoreBackgroundView(XposedHelpers.getObjectField(row, fName)); } catch (Throwable ignored) {}
            }
            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null && child.getClass().getName().contains("NotificationBackgroundView")) {
                        restoreBackgroundView(child);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            IN_POPUP_STYLE.set(Boolean.FALSE);
        }
    }

    private static void scheduleCleanGlassHeadsUp(final View row) {
        if (row == null) return;
        applyCleanGlassHeadsUpNow(row);
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (isHeadsUpRow(row)) {
                    applyCleanGlassHeadsUpNow(row);
                }
            }
        };
        row.post(r);
        row.postDelayed(r, 60L);
        row.postDelayed(r, 180L);
    }

    private static int blockHeavyMaterialOnHeadsUpClass(Class<?> cls) {
        if (cls == null) return 0;
        int count = 0;
        for (final Method m : cls.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge()) continue;
            String lower = m.getName().toLowerCase(Locale.ROOT);
            if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
            if (lower.contains("blur") || lower.contains("material") || lower.contains("mask")
                    || lower.contains("tint") || lower.contains("apply") || lower.contains("update")) {
                final Class<?> ret = m.getReturnType();
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
                            if (!isAnyArgHeadsUp(param.args)) return;
                            if (ret == void.class) {
                                param.setResult(null);
                            } else if (ret == boolean.class) {
                                param.setResult(false);
                            } else if (ret == int.class) {
                                param.setResult(0);
                            } else if (ret == float.class) {
                                param.setResult(0f);
                            }
                        }
                    });
                    count++;
                } catch (Throwable ignored) {}
            }
        }
        return count;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        // Strictly com.android.systemui ONLY — zero impact on Lockscreen, QS, Launcher, or AOD
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Track Heads-Up rows on pin/unpin & enforce untinted raw 16px glass
        Class<?> expRowCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", cl
        );
        if (expRowCls != null) {
            XC_MethodHook pinTracker = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View row = (View) param.thisObject;
                    boolean active = (param.args != null && param.args.length > 0 && Boolean.TRUE.equals(param.args[0]))
                            || isHeadsUpRow(row);
                    if (active) {
                        ACTIVE_HEADSUP_ROWS.put(row, Boolean.TRUE);
                        scheduleCleanGlassHeadsUp(row);
                    } else {
                        ACTIVE_HEADSUP_ROWS.remove(row);
                        restoreRowOnUnpin(row);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(expRowCls, "setPinned", pinTracker); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "setHeadsUp", pinTracker); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "setHeadsUpAnimatingAway", pinTracker); hooks++; } catch (Throwable ignored) {}

            XC_MethodHook keepClean = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View && isHeadsUpRow(param.thisObject)) {
                        ACTIVE_HEADSUP_ROWS.put((View) param.thisObject, Boolean.TRUE);
                        applyCleanGlassHeadsUpNow((View) param.thisObject);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(expRowCls, "updateBackgroundColors", keepClean); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "updateBackgroundTint", keepClean); hooks++; } catch (Throwable ignored) {}
        }

        // 2. Strip color tint on NotificationBackgroundView for Heads-Up popups
        Class<?> notifBgView = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
        );
        if (notifBgView != null) {
            XC_MethodHook zeroTint = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (isInsideHeadsUpRow(param.thisObject)
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof Integer) {
                        param.args[0] = 0;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBgView, "setTint", zeroTint); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBgView, "setTintColor", zeroTint); hooks++; } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(notifBgView, "setCustomBackground", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!Boolean.TRUE.equals(IN_POPUP_STYLE.get()) && isInsideHeadsUpRow(param.thisObject)) {
                            styleBackgroundViewCleanGlass(param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Strip row-level background tint on Heads-Up rows
        for (String clsName : new String[]{
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
                "com.android.systemui.statusbar.notification.row.ActivatableNotificationView"
        }) {
            Class<?> rCls = XposedHelpers.findClassIfExists(clsName, cl);
            if (rCls == null) continue;
            XC_MethodHook clearRowTint = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (isHeadsUpRow(param.thisObject)
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof Integer) {
                        param.args[0] = 0;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(rCls, "setBackgroundTintColor", clearRowTint); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(rCls, "setTintColor", clearRowTint); hooks++; } catch (Throwable ignored) {}
        }

        // 4. Block Vivo's heavy grey-tinted material blur controllers on active Heads-Up rows
        for (String blurClsName : new String[]{
                "com.vivo.blur.VivoNotificationBlurController",
                "com.vivo.blur.VivoMaterialBlurDelegator",
                "com.originui.core.utils.VBlurUtils"
        }) {
            Class<?> bCls = XposedHelpers.findClassIfExists(blurClsName, cl);
            if (bCls != null) {
                hooks += blockHeavyMaterialOnHeadsUpClass(bCls);
            }
        }

        Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
        if (notifBlurCtrl != null) {
            XC_MethodHook capRet = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (ACTIVE_HEADSUP_ROWS.isEmpty()) return;
                    Object res = param.getResult();
                    if (res instanceof Integer && (Integer) res > LIGHT_BLUR_RADIUS_PX) {
                        param.setResult(LIGHT_BLUR_RADIUS_PX);
                    } else if (res instanceof Float && (Float) res > (float) LIGHT_BLUR_RADIUS_PX) {
                        param.setResult((float) LIGHT_BLUR_RADIUS_PX);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotifBlurRadius", capRet); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotificationBlurRadius", capRet); hooks++; } catch (Throwable ignored) {}
        }

        // 5. Block heavy grey material/mask/darken/space on VivoViewImpl for Heads-Up; cap blur radius to 16px
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            for (final Method m : vivoViewImpl.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.startsWith("clear") || lower.startsWith("remove")) continue;

                if (lower.contains("blurradius")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!isInsideHeadsUpRow(v) || param.args == null) return;
                                for (int i = 0; i < param.args.length; i++) {
                                    if (param.args[i] instanceof Integer && (Integer) param.args[i] > LIGHT_BLUR_RADIUS_PX) {
                                        param.args[i] = LIGHT_BLUR_RADIUS_PX;
                                    } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) LIGHT_BLUR_RADIUS_PX) {
                                        param.args[i] = (float) LIGHT_BLUR_RADIUS_PX;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                } else if (lower.startsWith("set") || lower.startsWith("enable") || lower.startsWith("update") || lower.startsWith("apply")) {
                    if (lower.contains("material") || lower.contains("mask") || lower.contains("tint")
                            || lower.contains("darken") || lower.contains("gray")
                            || lower.contains("space") || lower.contains("borderlight") || lower.contains("rimlight")) {
                        final Class<?> ret = m.getReturnType();
                        try {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    if (Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
                                    Object v = null;
                                    try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                    if (!isInsideHeadsUpRow(v)) return;
                                    if (ret == void.class) param.setResult(null);
                                    else if (ret == boolean.class) param.setResult(false);
                                }
                            });
                            hooks++;
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }

        XposedBridge.log("HeadsUpPopupHook -> loaded in SystemUI (hooks=" + hooks + ")");
    }
}
