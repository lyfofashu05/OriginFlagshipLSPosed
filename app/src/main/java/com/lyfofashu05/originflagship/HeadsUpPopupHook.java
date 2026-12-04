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

    // Smooth lag-free glass blur radius (heavy 80-120px blur causes lag; 0px makes it transparent)
    private static final int GLASS_BLUR_RADIUS_PX = 22;
    private static final float GLASS_MATERIAL_ALPHA = 0.20f;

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
        for (String m : new String[]{"isPinned", "isHeadsUp", "isHeadsUpState", "isHeadsUpAnimatingAway"}) {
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

    private static boolean isDarkMode(View v) {
        try {
            int uiMode = v.getResources().getConfiguration().uiMode;
            return (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void applyLightGlassBlur(View target, ClassLoader cl) {
        if (target == null) return;
        float cornerPx = 48f;
        try {
            cornerPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 22f, target.getResources().getDisplayMetrics()
            );
        } catch (Throwable ignored) {}

        // 1. Native light OriginUI glass blur (same smooth path used on cards)
        try {
            Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
            if (vBlurUtils != null) {
                try { XposedHelpers.callStaticMethod(vBlurUtils, "setBlurEffect", target, 1); } catch (Throwable ignored) {}
                try { XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialAlpha", target, GLASS_MATERIAL_ALPHA); } catch (Throwable ignored) {}
                try { XposedHelpers.callStaticMethod(vBlurUtils, "setBlurCornerRadius", target, cornerPx); } catch (Throwable ignored) {}
                try { XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialG2Style", target, true); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        // 2. Cap VivoViewImpl blur radius directly to 22px (keeps glass visible without lag)
        try {
            Object vivoView = XposedHelpers.getObjectField(target, "mVivoView");
            if (vivoView != null) {
                try { XposedHelpers.callMethod(vivoView, "setBlurMode", 1); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurRadius", GLASS_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBackgroundBlurRadius", GLASS_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurCornerRadius", cornerPx); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        try { XposedHelpers.callMethod(target, "setBlurRadius", GLASS_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(target, "setBackgroundBlurRadius", GLASS_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
    }

    private static void styleBackgroundViewGlassy(Object bgObj, ClassLoader cl) {
        if (!(bgObj instanceof View)) return;
        View bgView = (View) bgObj;

        // 1. Strip color tint completely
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

        // 2. Semi-translucent frosted body (not solid opaque, not invisible transparent)
        try {
            int curAlpha = XposedHelpers.getIntField(bgView, "mDrawableAlpha");
            if (!SAVED_BG_ALPHAS.containsKey(bgView)) {
                SAVED_BG_ALPHAS.put(bgView, curAlpha);
            }
            int targetAlpha = isDarkMode(bgView) ? 160 : 145;
            XposedHelpers.callMethod(bgView, "setDrawableAlpha", targetAlpha);
        } catch (Throwable ignored) {}

        // 3. Apply light 22px glass blur
        applyLightGlassBlur(bgView, cl);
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

    private static void applyGlassyHeadsUpNow(View row, ClassLoader cl) {
        if (row == null || Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
        IN_POPUP_STYLE.set(Boolean.TRUE);
        try {
            try { XposedHelpers.setIntField(row, "mBgTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.setIntField(row, "mCurrentBackgroundTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(row, "setBackgroundTintColor", 0); } catch (Throwable ignored) {}

            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try {
                    Object bg = XposedHelpers.getObjectField(row, fName);
                    styleBackgroundViewGlassy(bg, cl);
                } catch (Throwable ignored) {}
            }

            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null && child.getClass().getName().contains("NotificationBackgroundView")) {
                        styleBackgroundViewGlassy(child, cl);
                    }
                }
            }

            if (sLogCount < 6) {
                sLogCount++;
                XposedBridge.log("HeadsUpPopupHook -> applied untinted 22px glass on " + row.getClass().getSimpleName());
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

    private static void scheduleGlassyHeadsUp(final View row, final ClassLoader cl) {
        if (row == null) return;
        applyGlassyHeadsUpNow(row, cl);
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (isHeadsUpRow(row)) {
                    applyGlassyHeadsUpNow(row, cl);
                }
            }
        };
        row.post(r);
        row.postDelayed(r, 60L);
        row.postDelayed(r, 180L);
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        // Strictly com.android.systemui ONLY — zero impact on Lockscreen Editor, Launcher, AOD, or QS
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Track Heads-Up rows on pin/unpin & apply untinted light glass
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
                        scheduleGlassyHeadsUp(row, cl);
                    } else {
                        ACTIVE_HEADSUP_ROWS.remove(row);
                        restoreRowOnUnpin(row);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(expRowCls, "setPinned", pinTracker); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "setHeadsUp", pinTracker); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "setHeadsUpAnimatingAway", pinTracker); hooks++; } catch (Throwable ignored) {}

            XC_MethodHook keepUntinted = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View && isHeadsUpRow(param.thisObject)) {
                        ACTIVE_HEADSUP_ROWS.put((View) param.thisObject, Boolean.TRUE);
                        applyGlassyHeadsUpNow((View) param.thisObject, cl);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(expRowCls, "updateBackgroundColors", keepUntinted); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "updateBackgroundTint", keepUntinted); hooks++; } catch (Throwable ignored) {}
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
                            styleBackgroundViewGlassy(param.thisObject, cl);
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

        // 4. Cap heavy laggy blur radius to smooth 22px on VivoNotificationBlurController (never 0!)
        Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
        if (notifBlurCtrl != null) {
            XC_MethodHook capRet = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (ACTIVE_HEADSUP_ROWS.isEmpty()) return;
                    Object res = param.getResult();
                    if (res instanceof Integer && (Integer) res > GLASS_BLUR_RADIUS_PX) {
                        param.setResult(GLASS_BLUR_RADIUS_PX);
                    } else if (res instanceof Float && (Float) res > (float) GLASS_BLUR_RADIUS_PX) {
                        param.setResult((float) GLASS_BLUR_RADIUS_PX);
                    }
                }
            };
            XC_MethodHook capArg = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (ACTIVE_HEADSUP_ROWS.isEmpty() || param.args == null) return;
                    for (int i = 0; i < param.args.length; i++) {
                        if (param.args[i] instanceof Integer && (Integer) param.args[i] > GLASS_BLUR_RADIUS_PX) {
                            param.args[i] = GLASS_BLUR_RADIUS_PX;
                        } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) GLASS_BLUR_RADIUS_PX) {
                            param.args[i] = (float) GLASS_BLUR_RADIUS_PX;
                        }
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotifBlurRadius", capRet); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotificationBlurRadius", capRet); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "setNotifBlurRadius", capArg); hooks++; } catch (Throwable ignored) {}
        }

        // 5. Cap VivoViewImpl blur radius to 22px & clear muddy darken/gray ONLY on active Heads-Up views
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            for (Method m : vivoViewImpl.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.contains("blurradius")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!isInsideHeadsUpRow(v) || param.args == null) return;
                                for (int i = 0; i < param.args.length; i++) {
                                    if (param.args[i] instanceof Integer && (Integer) param.args[i] > GLASS_BLUR_RADIUS_PX) {
                                        param.args[i] = GLASS_BLUR_RADIUS_PX;
                                    } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) GLASS_BLUR_RADIUS_PX) {
                                        param.args[i] = (float) GLASS_BLUR_RADIUS_PX;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                } else if (lower.contains("darkenpercent") || lower.contains("grayratio")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!isInsideHeadsUpRow(v) || param.args == null) return;
                                for (int i = 0; i < param.args.length; i++) {
                                    if (param.args[i] instanceof Float) param.args[i] = 0f;
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
            }
        }

        XposedBridge.log("HeadsUpPopupHook -> loaded in SystemUI (hooks=" + hooks + ")");
    }
}
