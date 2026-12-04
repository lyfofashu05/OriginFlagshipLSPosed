package com.lyfofashu05.originflagship;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class HeadsUpPopupHook implements IXposedHookLoadPackage {

    // Smooth real backdrop blur radius (strong visible glass blur, avoids 100px+ GPU lag)
    private static final int MAX_HEADSUP_BLUR_RADIUS = 42;

    private static final Map<View, Boolean> ACTIVE_HEADSUP_ROWS =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, Integer> SAVED_BG_ALPHAS =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final Set<Object> HEADSUP_GEOMETRIES =
            Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<Object, Boolean>()));

    private static final ThreadLocal<Boolean> IN_INTERNAL_UPDATE = new ThreadLocal<>();

    private static volatile int sGeoLogCount = 0;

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

    private static View findHeadsUpViewInArgs(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof View && isInsideHeadsUpRow(a)) {
                return (View) a;
            }
        }
        return null;
    }

    /**
     * Strips ALL grey/color tint masks and caps heavy blur radius to 42px
     * on Vivo's BlurGeometry / BlurRuntimeField / material config objects
     * WITHOUT turning off real backdrop blur.
     */
    private static boolean sanitizeBlurObject(Object obj, int depth) {
        if (obj == null || depth > 1) return false;
        if (obj instanceof View || obj instanceof Number || obj instanceof String || obj instanceof Boolean) {
            return false;
        }
        boolean changed = false;
        StringBuilder debugInfo = (sGeoLogCount < 4 && depth == 0) ? new StringBuilder() : null;
        Class<?> cls = obj.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                int mod = f.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isFinal(mod)) continue;
                String fn = f.getName().toLowerCase(Locale.ROOT);
                Class<?> ft = f.getType();
                try {
                    f.setAccessible(true);
                    if (ft == float.class) {
                        if (fn.contains("blurradius") && !fn.contains("corner")) {
                            float cur = f.getFloat(obj);
                            if (cur > MAX_HEADSUP_BLUR_RADIUS) {
                                f.setFloat(obj, (float) MAX_HEADSUP_BLUR_RADIUS);
                                changed = true;
                            }
                            if (debugInfo != null) debugInfo.append(f.getName()).append("=").append(cur).append(" ");
                        } else if (fn.contains("maskopacity") || fn.contains("maskalpha")
                                || fn.contains("darken") || fn.contains("gray")
                                || fn.contains("mixpercent") || fn.contains("mixratio")
                                || fn.contains("tintalpha")) {
                            float cur = f.getFloat(obj);
                            if (cur != 0f) {
                                f.setFloat(obj, 0f);
                                changed = true;
                            }
                            if (debugInfo != null) debugInfo.append(f.getName()).append("=").append(cur).append("->0 ");
                        }
                    } else if (ft == int.class) {
                        if (fn.contains("blurradius") && !fn.contains("corner")) {
                            int cur = f.getInt(obj);
                            if (cur > MAX_HEADSUP_BLUR_RADIUS) {
                                f.setInt(obj, MAX_HEADSUP_BLUR_RADIUS);
                                changed = true;
                            }
                            if (debugInfo != null) debugInfo.append(f.getName()).append("=").append(cur).append(" ");
                        } else if (fn.contains("maskcolor") || fn.contains("tintcolor")
                                || fn.contains("fallbackcolor") || fn.contains("mixcolor")) {
                            int cur = f.getInt(obj);
                            if (cur != 0) {
                                f.setInt(obj, 0);
                                changed = true;
                            }
                        }
                    } else if (!ft.isPrimitive() && depth < 1) {
                        Object nested = f.get(obj);
                        if (nested != null) {
                            String ncn = nested.getClass().getName();
                            if (ncn.contains("BlurGeometry") || ncn.contains("BlurRuntimeField")
                                    || ncn.contains("BlurParams") || ncn.contains("Material")) {
                                if (sanitizeBlurObject(nested, depth + 1)) {
                                    changed = true;
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
            cls = cls.getSuperclass();
        }

        if (changed && debugInfo != null && sGeoLogCount < 4) {
            sGeoLogCount++;
            XposedBridge.log("HeadsUpPopupHook -> sanitized " + obj.getClass().getSimpleName() + ": " + debugInfo);
        }
        return changed;
    }

    private static void trackAndSanitizeBlurGeometriesForView(Object blurRender, View targetView) {
        if (blurRender == null || targetView == null) return;
        try {
            Class<?> c = blurRender.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        Object val = f.get(blurRender);
                        if (val == null) continue;
                        if (val instanceof Map) {
                            Object geo = ((Map<?, ?>) val).get(targetView);
                            if (geo != null) {
                                HEADSUP_GEOMETRIES.add(geo);
                                sanitizeBlurObject(geo, 0);
                            }
                        } else if (val.getClass().getName().contains("BlurViewGeometries")) {
                            Class<?> gc = val.getClass();
                            while (gc != null && gc != Object.class) {
                                for (Field gf : gc.getDeclaredFields()) {
                                    if (Modifier.isStatic(gf.getModifiers())) continue;
                                    try {
                                        gf.setAccessible(true);
                                        Object gval = gf.get(val);
                                        if (gval instanceof Map) {
                                            Object geo = ((Map<?, ?>) gval).get(targetView);
                                            if (geo != null) {
                                                HEADSUP_GEOMETRIES.add(geo);
                                                sanitizeBlurObject(geo, 0);
                                            }
                                        }
                                    } catch (Throwable ignored) {}
                                }
                                gc = gc.getSuperclass();
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
    }

    private static void stripBackgroundTintOnly(Object bgObj) {
        if (!(bgObj instanceof View)) return;
        View bgView = (View) bgObj;

        // Strip tint and make card body clear so pure real backdrop blur shows through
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

        try {
            int curAlpha = XposedHelpers.getIntField(bgView, "mDrawableAlpha");
            if (!SAVED_BG_ALPHAS.containsKey(bgView)) {
                SAVED_BG_ALPHAS.put(bgView, curAlpha);
            }
            if (curAlpha != 0) {
                XposedHelpers.callMethod(bgView, "setDrawableAlpha", 0);
            }
        } catch (Throwable ignored) {}

        // Zero darken/gray mask on mVivoView without clearing real blur!
        try {
            Object vivoView = XposedHelpers.getObjectField(bgView, "mVivoView");
            if (vivoView != null) {
                try { XposedHelpers.callMethod(vivoView, "setMaterialDarkenPercent", 0f); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setMaterialGrayRatio", 0f); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(vivoView, "setBlurMaskColor", 0); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        bgView.invalidate();
    }

    private static void restoreBackgroundAlpha(Object bgObj) {
        if (!(bgObj instanceof View)) return;
        View bgView = (View) bgObj;
        Integer saved = SAVED_BG_ALPHAS.remove(bgView);
        if (saved != null) {
            try { XposedHelpers.callMethod(bgView, "setDrawableAlpha", saved); } catch (Throwable ignored) {}
            bgView.invalidate();
        }
    }

    private static void cleanTintOnHeadsUpRow(View row) {
        if (row == null || Boolean.TRUE.equals(IN_INTERNAL_UPDATE.get())) return;
        IN_INTERNAL_UPDATE.set(Boolean.TRUE);
        try {
            try { XposedHelpers.setIntField(row, "mBgTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.setIntField(row, "mCurrentBackgroundTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(row, "setBackgroundTintColor", 0); } catch (Throwable ignored) {}

            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try {
                    stripBackgroundTintOnly(XposedHelpers.getObjectField(row, fName));
                } catch (Throwable ignored) {}
            }

            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null && child.getClass().getName().contains("NotificationBackgroundView")) {
                        stripBackgroundTintOnly(child);
                    }
                }
            }

            // Re-sanitize all tracked BlurGeometry objects for active Heads-Up
            synchronized (HEADSUP_GEOMETRIES) {
                for (Object geo : HEADSUP_GEOMETRIES) {
                    sanitizeBlurObject(geo, 0);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            IN_INTERNAL_UPDATE.set(Boolean.FALSE);
        }
    }

    private static void restoreRowOnUnpin(View row) {
        if (row == null || Boolean.TRUE.equals(IN_INTERNAL_UPDATE.get())) return;
        IN_INTERNAL_UPDATE.set(Boolean.TRUE);
        try {
            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try { restoreBackgroundAlpha(XposedHelpers.getObjectField(row, fName)); } catch (Throwable ignored) {}
            }
            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null && child.getClass().getName().contains("NotificationBackgroundView")) {
                        restoreBackgroundAlpha(child);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            IN_INTERNAL_UPDATE.set(Boolean.FALSE);
        }
    }

    private static void scheduleCleanTint(final View row) {
        if (row == null) return;
        cleanTintOnHeadsUpRow(row);
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (isHeadsUpRow(row)) {
                    cleanTintOnHeadsUpRow(row);
                }
            }
        };
        row.post(r);
        row.postDelayed(r, 60L);
        row.postDelayed(r, 180L);
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        // Strictly com.android.systemui ONLY — zero impact on Lockscreen, QS, Launcher, or AOD
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Track Heads-Up rows on pin/unpin (keep real blur ON, strip only tint)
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
                        scheduleCleanTint(row);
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
                        cleanTintOnHeadsUpRow((View) param.thisObject);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(expRowCls, "updateBackgroundColors", keepUntinted); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "updateBackgroundTint", keepUntinted); hooks++; } catch (Throwable ignored) {}
        }

        // 2. NotificationBackgroundView: strip tint & keep clear drawable (ZERO fake onDraw fill!)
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
                XposedBridge.hookAllMethods(notifBgView, "setDrawableAlpha", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_INTERNAL_UPDATE.get())) return;
                        if (isInsideHeadsUpRow(param.thisObject)
                                && param.args != null && param.args.length > 0
                                && param.args[0] instanceof Integer) {
                            param.args[0] = 0;
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(notifBgView, "setCustomBackground", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!Boolean.TRUE.equals(IN_INTERNAL_UPDATE.get()) && isInsideHeadsUpRow(param.thisObject)) {
                            stripBackgroundTintOnly(param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Strip row-level background tint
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

        // 4. VivoNotificationBlurController: KEEP real blur ON, ONLY cap laggy radius to 42px
        Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
        if (notifBlurCtrl != null) {
            XC_MethodHook capRet = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (ACTIVE_HEADSUP_ROWS.isEmpty()) return;
                    Object res = param.getResult();
                    if (res instanceof Integer && (Integer) res > MAX_HEADSUP_BLUR_RADIUS) {
                        param.setResult(MAX_HEADSUP_BLUR_RADIUS);
                    } else if (res instanceof Float && (Float) res > (float) MAX_HEADSUP_BLUR_RADIUS) {
                        param.setResult((float) MAX_HEADSUP_BLUR_RADIUS);
                    }
                }
            };
            XC_MethodHook capArg = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (ACTIVE_HEADSUP_ROWS.isEmpty() || param.args == null) return;
                    for (int i = 0; i < param.args.length; i++) {
                        if (param.args[i] instanceof Integer && (Integer) param.args[i] > MAX_HEADSUP_BLUR_RADIUS) {
                            param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                        } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) MAX_HEADSUP_BLUR_RADIUS) {
                            param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                        }
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotifBlurRadius", capRet); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotificationBlurRadius", capRet); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "setNotifBlurRadius", capArg); hooks++; } catch (Throwable ignored) {}
        }

        // 5. VivoMaterialBlurDelegator: KEEP real blur ON, zero grey/darken/maskOpacity & cap blurRadius on Heads-Up
        Class<?> blurDelegator = XposedHelpers.findClassIfExists("com.vivo.blur.VivoMaterialBlurDelegator", cl);
        if (blurDelegator != null) {
            for (final Method m : blurDelegator.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                final String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.contains("darken") || lower.contains("gray") || lower.contains("mask")
                        || lower.contains("customized") || lower.contains("blurradius")
                        || lower.contains("material")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (Boolean.TRUE.equals(IN_INTERNAL_UPDATE.get())) return;
                                View v = findHeadsUpViewInArgs(param.args);
                                if (v == null || param.args == null) return;

                                for (int i = 0; i < param.args.length; i++) {
                                    Object a = param.args[i];
                                    if (a == null) continue;
                                    if (lower.contains("darken") || lower.contains("gray") || lower.contains("maskopacity")) {
                                        if (a instanceof Float) param.args[i] = 0f;
                                    } else if (lower.contains("maskcolor") || lower.contains("fallbackcolor")) {
                                        if (a instanceof Integer) param.args[i] = 0;
                                    } else if (lower.contains("blurradius") && !lower.contains("corner")) {
                                        if (a instanceof Integer && (Integer) a > MAX_HEADSUP_BLUR_RADIUS) {
                                            param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                        } else if (a instanceof Float && (Float) a > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                            param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                                        }
                                    } else if (lower.contains("customized")) {
                                        if (a instanceof Float && (Float) a > 0f && (Float) a <= 1.0f) {
                                            param.args[i] = 0f;
                                        } else if (a instanceof Integer && (Integer) a > MAX_HEADSUP_BLUR_RADIUS && (Integer) a <= 300) {
                                            param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                        }
                                    }
                                    sanitizeBlurObject(a, 0);
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
            }
        }

        // 6. Concrete VivoBlurRender: strip grey mask & cap radius to 42px ONLY on Heads-Up BlurGeometry!
        Class<?> vivoBlurRender = XposedHelpers.findClassIfExists("android.view.blur.VivoBlurRender", cl);
        if (vivoBlurRender != null) {
            for (final Method m : vivoBlurRender.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                final String lower = m.getName().toLowerCase(Locale.ROOT);
                Class<?>[] pTypes = m.getParameterTypes();
                boolean hasViewParam = false;
                boolean hasGeoParam = false;
                for (Class<?> pt : pTypes) {
                    if (View.class.isAssignableFrom(pt)) hasViewParam = true;
                    if (pt.getName().contains("BlurGeometry")) hasGeoParam = true;
                }
                if (hasViewParam || hasGeoParam) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (ACTIVE_HEADSUP_ROWS.isEmpty() || param.args == null) return;
                                View hv = findHeadsUpViewInArgs(param.args);
                                boolean matchedGeo = false;
                                for (int i = 0; i < param.args.length; i++) {
                                    Object a = param.args[i];
                                    if (a == null) continue;
                                    if (a.getClass().getName().contains("BlurGeometry")) {
                                        if (hv != null || HEADSUP_GEOMETRIES.contains(a)) {
                                            HEADSUP_GEOMETRIES.add(a);
                                            sanitizeBlurObject(a, 0);
                                            matchedGeo = true;
                                        }
                                    }
                                }
                                if (hv != null) {
                                    for (int i = 0; i < param.args.length; i++) {
                                        Object a = param.args[i];
                                        if (lower.contains("blurradius") && !lower.contains("corner")) {
                                            if (a instanceof Integer && (Integer) a > MAX_HEADSUP_BLUR_RADIUS) {
                                                param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                            } else if (a instanceof Float && (Float) a > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                                param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                                            }
                                        } else if (lower.contains("darken") || lower.contains("gray") || lower.contains("maskopacity")) {
                                            if (a instanceof Float) param.args[i] = 0f;
                                        } else if (lower.contains("maskcolor") || lower.contains("fallbackcolor")) {
                                            if (a instanceof Integer) param.args[i] = 0;
                                        }
                                    }
                                }
                                if (hv != null || matchedGeo) {
                                    param.setObjectExtra("hu_view", hv);
                                }
                            }

                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object hvObj = param.getObjectExtra("hu_view");
                                if (hvObj instanceof View) {
                                    trackAndSanitizeBlurGeometriesForView(param.thisObject, (View) hvObj);
                                    Object res = param.getResult();
                                    if (res != null && res.getClass().getName().contains("BlurGeometry")) {
                                        HEADSUP_GEOMETRIES.add(res);
                                        sanitizeBlurObject(res, 0);
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
            }

            // Re-sanitize tracked Heads-Up BlurGeometry right before frame commit (never touches QS/Lockscreen)
            XC_MethodHook frameSanitizer = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (ACTIVE_HEADSUP_ROWS.isEmpty() || HEADSUP_GEOMETRIES.isEmpty()) return;
                    synchronized (HEADSUP_GEOMETRIES) {
                        for (Object geo : HEADSUP_GEOMETRIES) {
                            sanitizeBlurObject(geo, 0);
                        }
                    }
                }
            };
            for (String mName : new String[]{"onPreDraw", "draw", "updateBlur", "updateBlurGeometry", "doFrame"}) {
                try { XposedBridge.hookAllMethods(vivoBlurRender, mName, frameSanitizer); hooks++; } catch (Throwable ignored) {}
            }
        }

        // 7. VivoViewImpl: KEEP setMaterial & real blur ON, ONLY zero mask/darken/gray & cap blurRadius on Heads-Up
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            for (final Method m : vivoViewImpl.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                final String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.startsWith("clear") || lower.startsWith("remove")) continue;

                if (lower.contains("blurradius") && !lower.contains("corner")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!isInsideHeadsUpRow(v) || param.args == null) return;
                                for (int i = 0; i < param.args.length; i++) {
                                    if (param.args[i] instanceof Integer && (Integer) param.args[i] > MAX_HEADSUP_BLUR_RADIUS) {
                                        param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                    } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                        param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                } else if (lower.contains("darken") || lower.contains("gray") || lower.contains("maskopacity")
                        || lower.contains("maskcolor") || lower.contains("fallbackcolor")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!isInsideHeadsUpRow(v) || param.args == null) return;
                                for (int i = 0; i < param.args.length; i++) {
                                    if (lower.contains("color") && param.args[i] instanceof Integer) {
                                        param.args[i] = 0;
                                    } else if (param.args[i] instanceof Float) {
                                        param.args[i] = 0f;
                                    } else if (lower.contains("fallback") && param.args[i] instanceof Boolean) {
                                        param.args[i] = false;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                } else if (lower.contains("blurcustomized")) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!isInsideHeadsUpRow(v) || param.args == null) return;
                                for (int i = 0; i < param.args.length; i++) {
                                    Object a = param.args[i];
                                    if (a instanceof Integer && (Integer) a > MAX_HEADSUP_BLUR_RADIUS && (Integer) a <= 300) {
                                        param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                    } else if (a instanceof Float && (Float) a > 0f && (Float) a <= 1.0f) {
                                        param.args[i] = 0f;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
            }
        }

        XposedBridge.log("HeadsUpPopupHook -> loaded in SystemUI (hooks=" + hooks + ", realBlur=ON, cap=" + MAX_HEADSUP_BLUR_RADIUS + "px)");
    }
}
