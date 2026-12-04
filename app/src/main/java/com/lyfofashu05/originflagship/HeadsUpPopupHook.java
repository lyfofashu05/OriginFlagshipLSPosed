package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;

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

    // Pure clear hardware backdrop blur on popup BG ONLY (zero tint, zero custom rim/stroke)
    private static final int POPUP_BLUR_RADIUS_PX = 120;
    private static final int POPUP_BLUR_COLOR = 0x00000000;

    private static final Map<View, Drawable> CUSTOM_BLUR_DRAWABLES =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());
    private static final Map<View, Integer> SAVED_TINT_COLORS =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final ThreadLocal<Boolean> IN_INTERNAL_OP = new ThreadLocal<>();

    private static volatile int sLogCount = 0;

    /**
     * STRICT floating popup check: ONLY returns true when ExpandableNotificationRow.isPinned() is true.
     * Immediately returns false when viewing notifications in Notification Shade or QS panel.
     */
    private static boolean isStrictlyPinnedRow(Object rowObj) {
        if (!(rowObj instanceof View)) return false;
        View v = (View) rowObj;
        if (!v.isAttachedToWindow() || v.getVisibility() != View.VISIBLE) return false;
        try {
            if (Boolean.TRUE.equals(XposedHelpers.callMethod(rowObj, "isPinned"))) {
                return true;
            }
        } catch (Throwable ignored) {
            try {
                if (XposedHelpers.getBooleanField(rowObj, "mIsPinned")) {
                    return true;
                }
            } catch (Throwable ignored2) {}
        }
        return false;
    }

    private static View findStrictlyPinnedRow(Object viewObj) {
        if (!(viewObj instanceof View)) return null;
        Object cur = viewObj;
        for (int depth = 0; depth < 8 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName();
            if (cn.contains("ExpandableNotificationRow")) {
                return isStrictlyPinnedRow(cur) ? (View) cur : null;
            }
            cur = ((View) cur).getParent();
        }
        return null;
    }

    private static boolean isAnyArgStrictlyPinned(Object[] args) {
        if (args == null) return false;
        for (Object a : args) {
            if (a instanceof View && findStrictlyPinnedRow(a) != null) {
                return true;
            }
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

    /**
     * Clears ONLY Vivo's heavy tinted background blur on the target BG view.
     * NEVER touches borderlight / rimlight so Vivo's native rim style stays 100% stock.
     */
    private static void clearVivoBgBlurOnly(View v) {
        if (v == null) return;
        for (String m : new String[]{"clearBlurBg", "clearBlur", "clearMaterial"}) {
            try { XposedHelpers.callMethod(v, m); } catch (Throwable ignored) {}
        }
        for (String m : new String[]{"setBlurMode", "setBackgroundBlurRadius", "setBlurRadius", "setMaterial"}) {
            try { XposedHelpers.callMethod(v, m, 0); } catch (Throwable ignored) {}
        }
        try {
            Object vivoView = XposedHelpers.getObjectField(v, "mVivoView");
            if (vivoView != null) {
                for (String m : new String[]{"clearBlurBg", "clearBlur", "clearMaterial"}) {
                    try { XposedHelpers.callMethod(vivoView, m); } catch (Throwable ignored) {}
                }
                for (String m : new String[]{"setBlurMode", "setBackgroundBlurRadius", "setBlurRadius", "setMaterial"}) {
                    try { XposedHelpers.callMethod(vivoView, m, 0); } catch (Throwable ignored) {}
                }
                try { XposedHelpers.callMethod(vivoView, "setBlurAlpha", 0f); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static Drawable getOrCreateBlurDrawable(View bgView) {
        if (bgView == null || !bgView.isAttachedToWindow()) return null;
        Drawable existing = CUSTOM_BLUR_DRAWABLES.get(bgView);
        if (existing != null) return existing;

        try {
            Object vri = XposedHelpers.callMethod(bgView, "getViewRootImpl");
            if (vri == null) return null;

            Object drObj = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
            if (drObj instanceof Drawable) {
                Drawable blurDr = (Drawable) drObj;
                try { XposedHelpers.callMethod(blurDr, "setBlurRadius", POPUP_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(blurDr, "setColor", POPUP_BLUR_COLOR); } catch (Throwable ignored) {}
                blurDr.setAlpha(255);
                blurDr.setVisible(true, false);
                CUSTOM_BLUR_DRAWABLES.put(bgView, blurDr);

                if (sLogCount < 4) {
                    sLogCount++;
                    XposedBridge.log("HeadsUpPopupHook -> pinned popup BG blur active (" + POPUP_BLUR_RADIUS_PX + "px, tint=0, rim=stock)");
                }
                return blurDr;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void releaseBlurDrawable(View bgView) {
        if (bgView == null) return;
        Drawable blurDr = CUSTOM_BLUR_DRAWABLES.remove(bgView);
        if (blurDr != null) {
            try { XposedHelpers.callMethod(blurDr, "setBlurRadius", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(blurDr, "setColor", 0); } catch (Throwable ignored) {}
            try { blurDr.setAlpha(0); } catch (Throwable ignored) {}
            try { blurDr.setVisible(false, false); } catch (Throwable ignored) {}
        }
    }

    private static void drawCustomPopupBgBlurOnly(View bgView, Canvas canvas) {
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
            releaseBlurDrawable(bgView);
            return;
        }

        Drawable blurDr = getOrCreateBlurDrawable(bgView);
        if (blurDr == null) return;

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

        try { XposedHelpers.callMethod(blurDr, "setBlurRadius", POPUP_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setColor", POPUP_BLUR_COLOR); } catch (Throwable ignored) {}
        if (radii != null) {
            try {
                XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0], radii[2], radii[6], radii[4]);
            } catch (Throwable ignored) {
                try { XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0]); } catch (Throwable ignored2) {}
            }
        } else {
            try { XposedHelpers.callMethod(blurDr, "setCornerRadius", dpToPx(bgView, 24f)); } catch (Throwable ignored) {}
        }

        blurDr.setAlpha(255);
        blurDr.setVisible(true, false);
        blurDr.setBounds(0, top, w, bottom);
        blurDr.draw(canvas);
    }

    private static void stripBgTintForPinnedPopup(View bgView) {
        if (bgView == null) return;
        clearVivoBgBlurOnly(bgView);
        try {
            int curTint = XposedHelpers.getIntField(bgView, "mTintColor");
            if (!SAVED_TINT_COLORS.containsKey(bgView) && curTint != 0) {
                SAVED_TINT_COLORS.put(bgView, curTint);
            }
            XposedHelpers.setIntField(bgView, "mTintColor", 0);
        } catch (Throwable ignored) {}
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
        bgView.invalidate();
    }

    private static void restoreBgOnUnpin(View bgView) {
        if (bgView == null) return;
        releaseBlurDrawable(bgView);
        Integer savedTint = SAVED_TINT_COLORS.remove(bgView);
        if (savedTint != null && savedTint != 0) {
            try { XposedHelpers.callMethod(bgView, "setTint", savedTint); } catch (Throwable ignored) {}
        }
        bgView.invalidate();
    }

    private static void onRowPinnedChanged(final View row, boolean pinned) {
        if (row == null || Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
        IN_INTERNAL_OP.set(Boolean.TRUE);
        try {
            if (pinned) {
                clearVivoBgBlurOnly(row);
                for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                    try {
                        Object bg = XposedHelpers.getObjectField(row, fName);
                        if (bg instanceof View) stripBgTintForPinnedPopup((View) bg);
                    } catch (Throwable ignored) {}
                }
            } else {
                for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                    try {
                        Object bg = XposedHelpers.getObjectField(row, fName);
                        if (bg instanceof View) restoreBgOnUnpin((View) bg);
                    } catch (Throwable ignored) {}
                }
                // Let SystemUI re-apply 100% stock shade/QS notification colors & blur immediately
                try { XposedHelpers.callMethod(row, "updateBackgroundColors"); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(row, "updateBackgroundTint"); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            IN_INTERNAL_OP.set(Boolean.FALSE);
        }

        if (pinned) {
            row.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (isStrictlyPinnedRow(row)) {
                        onRowPinnedChanged(row, true);
                    }
                }
            }, 80L);
        }
    }

    private static int skipHeavyBgBlurForPinnedOnly(Class<?> cls) {
        if (cls == null) return 0;
        int count = 0;
        for (final Method m : cls.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge()) continue;
            String lower = m.getName().toLowerCase(Locale.ROOT);
            if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
            // Never block rim/border light methods
            if (lower.contains("rim") || lower.contains("border")) continue;
            if (lower.contains("blur") || lower.contains("material") || lower.contains("mask")
                    || lower.contains("darken") || lower.contains("gray")) {
                final Class<?> ret = m.getReturnType();
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
                            if (!isAnyArgStrictlyPinned(param.args)) return;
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
        // Strictly com.android.systemui ONLY
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Hook ONLY setPinned (NEVER setHeadsUp) so QS/Shade notifications are 100% untouched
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
                        onRowPinnedChanged((View) param.thisObject, pinned);
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. NotificationBackgroundView: draw ONLY clear BG blur behind stock rim when strictly pinned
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
                        if (findStrictlyPinnedRow(bgView) != null) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                                drawCustomPopupBgBlurOnly(bgView, (Canvas) param.args[0]);
                            }
                            // Do NOT cancel onDraw — let Vivo's stock rim & pill handle render untouched!
                        } else if (CUSTOM_BLUR_DRAWABLES.containsKey(bgView)) {
                            restoreBgOnUnpin(bgView);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            XC_MethodHook zeroTintIfPinned = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
                    if (findStrictlyPinnedRow(param.thisObject) != null
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof Integer) {
                        int incoming = (Integer) param.args[0];
                        if (incoming != 0 && param.thisObject instanceof View) {
                            SAVED_TINT_COLORS.put((View) param.thisObject, incoming);
                        }
                        param.args[0] = 0;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBgView, "setTint", zeroTintIfPinned); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBgView, "setTintColor", zeroTintIfPinned); hooks++; } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(notifBgView, "onDetachedFromWindow", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            releaseBlurDrawable((View) param.thisObject);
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
                            releaseBlurDrawable((View) param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Skip Vivo heavy BG blur ONLY while strictly pinned (never blocks rim/border, never affects Shade/QS)
        for (String blurClsName : new String[]{
                "com.vivo.blur.VivoNotificationBlurController",
                "com.vivo.blur.VivoMaterialBlurDelegator",
                "com.originui.core.utils.VBlurUtils"
        }) {
            Class<?> bCls = XposedHelpers.findClassIfExists(blurClsName, cl);
            if (bCls != null) {
                hooks += skipHeavyBgBlurForPinnedOnly(bCls);
            }
        }

        // 4. VivoViewImpl: skip ONLY heavy BG blur/material while strictly pinned (rim/borderlight untouched!)
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            for (final Method m : vivoViewImpl.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
                // Strictly preserve Vivo rim / border light
                if (lower.contains("rim") || lower.contains("border") || lower.contains("space")) continue;
                if (lower.startsWith("set") || lower.startsWith("enable") || lower.startsWith("update") || lower.startsWith("apply")) {
                    if (lower.contains("blur") || lower.contains("material") || lower.contains("mask")
                            || lower.contains("darken") || lower.contains("gray")) {
                        final Class<?> ret = m.getReturnType();
                        try {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    if (Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
                                    Object v = null;
                                    try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                    if (findStrictlyPinnedRow(v) == null) return;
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

        XposedBridge.log("HeadsUpPopupHook -> loaded strictly pinned BG-only hook (hooks=" + hooks + ")");
    }
}
