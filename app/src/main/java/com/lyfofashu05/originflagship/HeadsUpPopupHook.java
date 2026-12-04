package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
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

    private static final int LIGHT_BLUR_RADIUS_PX = 24;

    // Clean neutral frosted glass fills (zero muddy grey/app color tint)
    private static final int DARK_GLASS_FILL = 0xB8181A20;   // ~72% smoky dark frosted glass
    private static final int LIGHT_GLASS_FILL = 0xD4F5F7FA;  // ~83% crisp light frosted glass
    private static final int DARK_GLASS_STROKE = 0x33FFFFFF;
    private static final int LIGHT_GLASS_STROKE = 0x55FFFFFF;

    private static final Map<View, Boolean> ACTIVE_HEADSUP_ROWS =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, Object> VIEW_TO_VIVO_IMPL =
            Collections.synchronizedMap(new WeakHashMap<View, Object>());
    private static final ThreadLocal<Boolean> IN_POPUP_STYLE = new ThreadLocal<>();

    private static final Paint GLASS_FILL_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint GLASS_STROKE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF GLASS_RECT = new RectF();
    private static final Path GLASS_PATH = new Path();

    private static volatile int sLogCount = 0;

    static {
        GLASS_FILL_PAINT.setStyle(Paint.Style.FILL);
        GLASS_STROKE_PAINT.setStyle(Paint.Style.STROKE);
    }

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
            return true;
        }
    }

    private static float dpToPx(View v, float dp) {
        try {
            return TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, dp, v.getResources().getDisplayMetrics()
            );
        } catch (Throwable ignored) {
            return dp * 3f;
        }
    }

    private static Object getVivoViewImpl(View target) {
        if (target == null) return null;
        Object tracked = VIEW_TO_VIVO_IMPL.get(target);
        if (tracked != null) return tracked;
        for (String fName : new String[]{"mVivoView", "mVivoViewImpl"}) {
            try {
                Object vv = XposedHelpers.getObjectField(target, fName);
                if (vv != null) {
                    VIEW_TO_VIVO_IMPL.put(target, vv);
                    return vv;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static boolean tryLightweightNativeBlur(View target) {
        if (target == null) return false;
        float cornerPx = dpToPx(target, 24f);
        boolean anyHit = false;

        // Clear heavy grey-tinted material presets first
        for (String m : new String[]{"clearMaterial", "clearBlurBg"}) {
            try { XposedHelpers.callMethod(target, m); } catch (Throwable ignored) {}
        }
        try { XposedHelpers.callMethod(target, "setMaterial", 0); } catch (Throwable ignored) {}

        Object vivoView = getVivoViewImpl(target);
        Object[] targets = (vivoView != null) ? new Object[]{vivoView, target} : new Object[]{target};

        for (Object t : targets) {
            try { XposedHelpers.callMethod(t, "clearMaterial"); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setMaterial", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setMaterialDarkenPercent", 0f); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setMaterialGrayRatio", 0f); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setBlurMaskColor", 0); } catch (Throwable ignored) {}

            try { XposedHelpers.callMethod(t, "setBlurMode", 1); anyHit = true; } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setBlurRadius", (float) LIGHT_BLUR_RADIUS_PX); anyHit = true; } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setBlurRadius", LIGHT_BLUR_RADIUS_PX); anyHit = true; } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setBackgroundBlurRadius", LIGHT_BLUR_RADIUS_PX); anyHit = true; } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setBlurCornerRadius", cornerPx); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(t, "setBlurAlpha", 1.0f); } catch (Throwable ignored) {}
        }
        return anyHit;
    }

    private static void clearHeavyBlurOnChild(View v) {
        if (v == null) return;
        try { XposedHelpers.callMethod(v, "clearMaterial"); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(v, "setMaterial", 0); } catch (Throwable ignored) {}
        Object vivoView = getVivoViewImpl(v);
        if (vivoView != null) {
            try { XposedHelpers.callMethod(vivoView, "clearMaterial"); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(vivoView, "setMaterial", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(vivoView, "setBlurMode", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(vivoView, "setBlurRadius", 0f); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(vivoView, "setBlurRadius", 0); } catch (Throwable ignored) {}
        }
    }

    private static void drawFrostedGlassCard(View bgView, Canvas canvas) {
        if (bgView == null || canvas == null) return;
        int w = bgView.getWidth();
        int h = bgView.getHeight();
        if (w <= 0 || h <= 0) return;

        int top = 0;
        int bottom = h;
        try {
            int clipTop = XposedHelpers.getIntField(bgView, "mClipTopAmount");
            if (clipTop > 0 && clipTop < h) top = clipTop;
        } catch (Throwable ignored) {}
        try {
            int actualH = XposedHelpers.getIntField(bgView, "mActualHeight");
            if (actualH > 0) bottom = actualH;
        } catch (Throwable ignored) {}
        try {
            int clipBottom = XposedHelpers.getIntField(bgView, "mClipBottomAmount");
            if (clipBottom > 0) bottom -= clipBottom;
        } catch (Throwable ignored) {}

        if (bottom <= top) return;

        boolean dark = isDarkMode(bgView);
        GLASS_FILL_PAINT.setColor(dark ? DARK_GLASS_FILL : LIGHT_GLASS_FILL);
        GLASS_STROKE_PAINT.setColor(dark ? DARK_GLASS_STROKE : LIGHT_GLASS_STROKE);
        float strokeW = dpToPx(bgView, 0.8f);
        GLASS_STROKE_PAINT.setStrokeWidth(strokeW);

        float inset = strokeW * 0.5f;
        GLASS_RECT.set(inset, top + inset, w - inset, bottom - inset);

        float[] radii = null;
        try {
            Object rObj = XposedHelpers.getObjectField(bgView, "mCornerRadii");
            if (rObj instanceof float[] && ((float[]) rObj).length == 8) {
                float[] arr = (float[]) rObj;
                for (float r : arr) {
                    if (r > 1f) {
                        radii = arr;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}

        GLASS_PATH.reset();
        if (radii != null) {
            GLASS_PATH.addRoundRect(GLASS_RECT, radii, Path.Direction.CW);
        } else {
            float r = dpToPx(bgView, 24f);
            GLASS_PATH.addRoundRect(GLASS_RECT, r, r, Path.Direction.CW);
        }

        canvas.drawPath(GLASS_PATH, GLASS_FILL_PAINT);
        canvas.drawPath(GLASS_PATH, GLASS_STROKE_PAINT);
    }

    private static void styleBackgroundViewCleanGlass(Object bgObj) {
        if (!(bgObj instanceof View)) return;
        View bgView = (View) bgObj;

        // Strip muddy color tint so our clean frosted glass layer shows cleanly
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

        boolean nativeBlurHit = tryLightweightNativeBlur(bgView);
        bgView.invalidate();

        if (sLogCount < 6) {
            sLogCount++;
            XposedBridge.log("HeadsUpPopupHook -> frosted glass active (nativeBlurHit=" + nativeBlurHit
                    + ", hasVivoImpl=" + (getVivoViewImpl(bgView) != null) + ")");
        }
    }

    private static void applyCleanGlassHeadsUpNow(View row) {
        if (row == null || Boolean.TRUE.equals(IN_POPUP_STYLE.get())) return;
        IN_POPUP_STYLE.set(Boolean.TRUE);
        try {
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
        } catch (Throwable ignored) {
        } finally {
            IN_POPUP_STYLE.set(Boolean.FALSE);
        }
    }

    private static void invalidateRowBackgrounds(View row) {
        if (row == null) return;
        for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
            try {
                Object bg = XposedHelpers.getObjectField(row, fName);
                if (bg instanceof View) ((View) bg).invalidate();
            } catch (Throwable ignored) {}
        }
        row.invalidate();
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

        // 1. Track Heads-Up rows on pin/unpin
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
                        invalidateRowBackgrounds(row);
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

        // 2. NotificationBackgroundView: draw clean frosted glass card in exact bounds + strip muddy tint
        Class<?> notifBgView = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
        );
        if (notifBgView != null) {
            try {
                XposedBridge.hookAllMethods(notifBgView, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof Canvas)) return;
                        View bgView = (View) param.thisObject;
                        if (isInsideHeadsUpRow(bgView)) {
                            drawFrostedGlassCard(bgView, (Canvas) param.args[0]);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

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

        // 5. Track VivoViewImpl <-> View mapping, cap blur radius to 24px, block muddy grey material/mask
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            try {
                XposedBridge.hookAllConstructors(vivoViewImpl, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object v = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (v instanceof View) {
                                VIEW_TO_VIVO_IMPL.put((View) v, param.thisObject);
                            }
                        } catch (Throwable ignored) {}
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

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
                                if (v instanceof View) VIEW_TO_VIVO_IMPL.put((View) v, param.thisObject);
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
                                    if (v instanceof View) VIEW_TO_VIVO_IMPL.put((View) v, param.thisObject);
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
