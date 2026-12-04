package com.lyfofashu05.originflagship;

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

    // Custom SurfaceFlinger hardware backdrop blur: strong & crisp, zero tint, zero Vivo shader lag
    private static final int CUSTOM_BLUR_RADIUS_PX = 56;
    private static final int CUSTOM_BLUR_TINT_COLOR = 0x00000000; // Pure clear glass (zero tint)
    private static final int GLASS_EDGE_STROKE = 0x38FFFFFF;

    private static final Map<View, Boolean> ACTIVE_HEADSUP_ROWS =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, Drawable> CUSTOM_BLUR_DRAWABLES =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());
    private static final ThreadLocal<Boolean> IN_INTERNAL_CLEAN = new ThreadLocal<>();

    private static final Paint EDGE_STROKE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF CARD_RECT = new RectF();
    private static final Path CARD_PATH = new Path();

    private static volatile int sRenderLogCount = 0;

    static {
        EDGE_STROKE_PAINT.setStyle(Paint.Style.STROKE);
        EDGE_STROKE_PAINT.setColor(GLASS_EDGE_STROKE);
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

    private static float dpToPx(View v, float dp) {
        try {
            return TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, dp, v.getResources().getDisplayMetrics()
            );
        } catch (Throwable ignored) {
            return dp * 3f;
        }
    }

    private static void clearVivoBlurOnView(View v) {
        if (v == null) return;
        for (String m : new String[]{"clearBlurBg", "clearBlur", "clearMaterial", "clearWindowBlur"}) {
            try { XposedHelpers.callMethod(v, m); } catch (Throwable ignored) {}
        }
        for (String m : new String[]{"setBlurMode", "setBackgroundBlurRadius", "setBlurRadius", "setMaterial"}) {
            try { XposedHelpers.callMethod(v, m, 0); } catch (Throwable ignored) {}
        }
        try {
            Object vivoView = XposedHelpers.getObjectField(v, "mVivoView");
            if (vivoView != null) {
                for (String m : new String[]{"clearBlurBg", "clearBlur", "clearMaterial", "clearWindowBlur"}) {
                    try { XposedHelpers.callMethod(vivoView, m); } catch (Throwable ignored) {}
                }
                for (String m : new String[]{"setBlurMode", "setBackgroundBlurRadius", "setBlurRadius", "setMaterial"}) {
                    try { XposedHelpers.callMethod(vivoView, m, 0); } catch (Throwable ignored) {}
                }
                try { XposedHelpers.callMethod(vivoView, "setBlurAlpha", 0f); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static Drawable getOrCreateCustomBlurDrawable(View bgView) {
        if (bgView == null || !bgView.isAttachedToWindow()) return null;
        Drawable existing = CUSTOM_BLUR_DRAWABLES.get(bgView);
        if (existing != null) return existing;

        try {
            Object vri = XposedHelpers.callMethod(bgView, "getViewRootImpl");
            if (vri == null) return null;

            Object drObj = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
            if (drObj instanceof Drawable) {
                Drawable blurDr = (Drawable) drObj;
                try { XposedHelpers.callMethod(blurDr, "setBlurRadius", CUSTOM_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(blurDr, "setColor", CUSTOM_BLUR_TINT_COLOR); } catch (Throwable ignored) {}
                blurDr.setAlpha(255);
                blurDr.setVisible(true, false);
                CUSTOM_BLUR_DRAWABLES.put(bgView, blurDr);

                if (sRenderLogCount < 6) {
                    sRenderLogCount++;
                    Object cwEnabled = "unknown";
                    try {
                        Object wm = bgView.getContext().getSystemService("window");
                        if (wm != null) cwEnabled = XposedHelpers.callMethod(wm, "isCrossWindowBlurEnabled");
                    } catch (Throwable ignored) {}
                    XposedBridge.log("HeadsUpPopupHook -> custom BackgroundBlurDrawable active (radius="
                            + CUSTOM_BLUR_RADIUS_PX + "px, tint=0, crossWindowBlur=" + cwEnabled + ")");
                }
                return blurDr;
            }
        } catch (Throwable t) {
            if (sRenderLogCount < 6) {
                sRenderLogCount++;
                XposedBridge.log("HeadsUpPopupHook -> createBackgroundBlurDrawable failed: " + t);
            }
        }
        return null;
    }

    private static void releaseCustomBlurDrawable(View bgView) {
        if (bgView == null) return;
        Drawable blurDr = CUSTOM_BLUR_DRAWABLES.remove(bgView);
        if (blurDr != null) {
            try { XposedHelpers.callMethod(blurDr, "setBlurRadius", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(blurDr, "setColor", 0); } catch (Throwable ignored) {}
            try { blurDr.setAlpha(0); } catch (Throwable ignored) {}
            try { blurDr.setVisible(false, false); } catch (Throwable ignored) {}
        }
    }

    private static void drawCustomBlurBackdrop(View bgView, Canvas canvas) {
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

        if (bottom <= top) {
            releaseCustomBlurDrawable(bgView);
            return;
        }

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
        float fallbackRadius = dpToPx(bgView, 24f);

        // 1. Hardware SurfaceFlinger backdrop blur (zero tint, pure glass refraction)
        Drawable blurDr = getOrCreateCustomBlurDrawable(bgView);
        if (blurDr != null) {
            try { XposedHelpers.callMethod(blurDr, "setBlurRadius", CUSTOM_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(blurDr, "setColor", CUSTOM_BLUR_TINT_COLOR); } catch (Throwable ignored) {}
            if (radii != null) {
                try {
                    XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0], radii[2], radii[6], radii[4]);
                } catch (Throwable ignored) {
                    try { XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0]); } catch (Throwable ignored2) {}
                }
            } else {
                try { XposedHelpers.callMethod(blurDr, "setCornerRadius", fallbackRadius); } catch (Throwable ignored) {}
            }
            blurDr.setAlpha(255);
            blurDr.setVisible(true, false);
            blurDr.setBounds(0, top, w, bottom);
            blurDr.draw(canvas);
        }

        // 2. Crisp 0.8dp glass specular rim (no fill / no tint)
        float strokeW = dpToPx(bgView, 0.8f);
        EDGE_STROKE_PAINT.setStrokeWidth(strokeW);
        float inset = strokeW * 0.5f;
        CARD_RECT.set(inset, top + inset, w - inset, bottom - inset);
        CARD_PATH.reset();
        if (radii != null) {
            CARD_PATH.addRoundRect(CARD_RECT, radii, Path.Direction.CW);
        } else {
            CARD_PATH.addRoundRect(CARD_RECT, fallbackRadius, fallbackRadius, Path.Direction.CW);
        }
        canvas.drawPath(CARD_PATH, EDGE_STROKE_PAINT);
    }

    private static void prepareHeadsUpRow(View row) {
        if (row == null || Boolean.TRUE.equals(IN_INTERNAL_CLEAN.get())) return;
        IN_INTERNAL_CLEAN.set(Boolean.TRUE);
        try {
            clearVivoBlurOnView(row);
            try { XposedHelpers.setIntField(row, "mBgTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.setIntField(row, "mCurrentBackgroundTint", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(row, "setBackgroundTintColor", 0); } catch (Throwable ignored) {}

            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try {
                    Object bg = XposedHelpers.getObjectField(row, fName);
                    if (bg instanceof View) {
                        clearVivoBlurOnView((View) bg);
                        ((View) bg).invalidate();
                    }
                } catch (Throwable ignored) {}
            }

            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null) {
                        clearVivoBlurOnView(child);
                        if (child.getClass().getName().contains("NotificationBackgroundView")) {
                            child.invalidate();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            IN_INTERNAL_CLEAN.set(Boolean.FALSE);
        }
    }

    private static void cleanupRowOnUnpin(View row) {
        if (row == null) return;
        for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
            try {
                Object bg = XposedHelpers.getObjectField(row, fName);
                if (bg instanceof View) {
                    releaseCustomBlurDrawable((View) bg);
                    ((View) bg).invalidate();
                }
            } catch (Throwable ignored) {}
        }
        if (row instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) row;
            int n = Math.min(vg.getChildCount(), 16);
            for (int i = 0; i < n; i++) {
                View child = vg.getChildAt(i);
                if (child != null && child.getClass().getName().contains("NotificationBackgroundView")) {
                    releaseCustomBlurDrawable(child);
                    child.invalidate();
                }
            }
        }
    }

    private static void schedulePrepareHeadsUp(final View row) {
        if (row == null) return;
        prepareHeadsUpRow(row);
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (isHeadsUpRow(row)) {
                    prepareHeadsUpRow(row);
                }
            }
        };
        row.post(r);
        row.postDelayed(r, 60L);
        row.postDelayed(r, 180L);
    }

    private static int blockVivoHeavyBlurOnHeadsUpClass(Class<?> cls) {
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
                            if (Boolean.TRUE.equals(IN_INTERNAL_CLEAN.get())) return;
                            if (!isAnyArgHeadsUp(param.args)) return;
                            if (ret == void.class) param.setResult(null);
                            else if (ret == boolean.class) param.setResult(false);
                            else if (ret == int.class) param.setResult(0);
                            else if (ret == float.class) param.setResult(0f);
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
                        schedulePrepareHeadsUp(row);
                    } else {
                        ACTIVE_HEADSUP_ROWS.remove(row);
                        cleanupRowOnUnpin(row);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(expRowCls, "setPinned", pinTracker); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "setHeadsUp", pinTracker); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(expRowCls, "setHeadsUpAnimatingAway", pinTracker); hooks++; } catch (Throwable ignored) {}
        }

        // 2. Custom BackgroundBlurDrawable renderer inside NotificationBackgroundView.onDraw
        Class<?> notifBgView = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
        );
        if (notifBgView != null) {
            try {
                XposedBridge.hookAllMethods(notifBgView, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        View bgView = (View) param.thisObject;
                        if (isInsideHeadsUpRow(bgView)) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                                drawCustomBlurBackdrop(bgView, (Canvas) param.args[0]);
                            }
                            // Skip Vivo's tinted mBackground completely while Heads-Up is active
                            param.setResult(null);
                        } else if (CUSTOM_BLUR_DRAWABLES.containsKey(bgView)) {
                            releaseCustomBlurDrawable(bgView);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(notifBgView, "onDetachedFromWindow", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            releaseCustomBlurDrawable((View) param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(notifBgView, "onVisibilityChanged", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View && param.args != null && param.args.length >= 2
                                && param.args[1] instanceof Integer && ((Integer) param.args[1]) != View.VISIBLE) {
                            releaseCustomBlurDrawable((View) param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Block Vivo's heavy grey-tinted blur controllers ONLY on active Heads-Up rows (zero lag, zero tint)
        for (String blurClsName : new String[]{
                "com.vivo.blur.VivoNotificationBlurController",
                "com.vivo.blur.VivoMaterialBlurDelegator",
                "com.originui.core.utils.VBlurUtils"
        }) {
            Class<?> bCls = XposedHelpers.findClassIfExists(blurClsName, cl);
            if (bCls != null) {
                hooks += blockVivoHeavyBlurOnHeadsUpClass(bCls);
            }
        }

        // 4. Block VivoViewImpl's heavy blur/material/tint setters ONLY on active Heads-Up views
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            for (final Method m : vivoViewImpl.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
                if (lower.startsWith("set") || lower.startsWith("enable") || lower.startsWith("update") || lower.startsWith("apply")) {
                    if (lower.contains("blur") || lower.contains("material") || lower.contains("mask")
                            || lower.contains("tint") || lower.contains("darken") || lower.contains("gray")
                            || lower.contains("space") || lower.contains("borderlight") || lower.contains("rimlight")) {
                        final Class<?> ret = m.getReturnType();
                        try {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    if (Boolean.TRUE.equals(IN_INTERNAL_CLEAN.get())) return;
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

        XposedBridge.log("HeadsUpPopupHook -> custom SurfaceFlinger renderer loaded (hooks=" + hooks + ", radius=" + CUSTOM_BLUR_RADIUS_PX + "px)");
    }
}
