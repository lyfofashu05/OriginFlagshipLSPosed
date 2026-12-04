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

    // Smooth creamy multi-pass glass blur strictly on pinned popup BG (zero tint, zero custom rim)
    private static final int POPUP_BLUR_RADIUS_PX = 82;
    private static final int POPUP_BLUR_COLOR = 0x00000000;

    private static final Map<View, Drawable> CUSTOM_BLUR_DRAWABLES =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());
    private static final Map<View, Integer> SAVED_TINT_COLORS =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final ThreadLocal<Boolean> IN_INTERNAL_OP = new ThreadLocal<>();

    // Learned live from Vivo's own smooth SystemUI BackgroundBlurDrawable instances
    private static volatile int sLearnedBlurLevel = -1;
    private static volatile int sLearnedStyle = -1;
    private static volatile int sLearnedPerfLevel = -1;
    private static volatile int sLogCount = 0;

    /**
     * STRICT floating popup check: ONLY true when ExpandableNotificationRow.isPinned() is true.
     * QS, Notification Shade, and Lockscreen notifications remain 100% untouched.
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
     * Clears ONLY Vivo's heavy tinted background blur on the pinned popup BG view.
     * NEVER touches rim/borderlight so stock system rims stay 100% untouched.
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

    /**
     * Configures Vivo's silky multi-pass GPU blur (zero Kawase dot-grid, zero grey mask).
     */
    private static void configureSmoothVivoBlurDrawable(Drawable blurDr) {
        if (blurDr == null) return;
        try { XposedHelpers.callMethod(blurDr, "setBlurRadius", POPUP_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setColor", POPUP_BLUR_COLOR); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "enableWindowBlurG2Style", 1); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "enableDrawFallbackColor", false); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "enableClearFrameRtUpdateWhenPositionLost", true); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setColorGain", 1.18f, 1.04f, 1.02f); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setGrayRatio", 0f, 0f, 0f); } catch (Throwable ignored) {}

        int targetLevel = (sLearnedBlurLevel > 0) ? sLearnedBlurLevel : -1;
        if (targetLevel > 0) {
            try { XposedHelpers.setIntField(blurDr, "mBlurLevel", targetLevel); } catch (Throwable ignored) {}
        } else {
            try {
                XposedHelpers.callMethod(blurDr, "chooseWindowBlurIteration", POPUP_BLUR_RADIUS_PX);
                int lvl = XposedHelpers.getIntField(blurDr, "mBlurLevel");
                if (lvl > 10 || lvl <= 0) {
                    XposedHelpers.callMethod(blurDr, "chooseWindowBlurIteration", 5);
                    lvl = XposedHelpers.getIntField(blurDr, "mBlurLevel");
                    if (lvl <= 0 || lvl > 10) {
                        XposedHelpers.setIntField(blurDr, "mBlurLevel", 5);
                    }
                }
            } catch (Throwable ignored) {
                try { XposedHelpers.setIntField(blurDr, "mBlurLevel", 5); } catch (Throwable ignored2) {}
            }
        }

        if (sLearnedStyle > 0) {
            try { XposedHelpers.callMethod(blurDr, "setStyle", sLearnedStyle); } catch (Throwable ignored) {}
        }
        if (sLearnedPerfLevel >= 0) {
            try { XposedHelpers.callMethod(blurDr, "setWindowBlurPerfLevel", sLearnedPerfLevel); } catch (Throwable ignored) {}
        }

        // Guarantee zero grey/dark mask overlays
        try { XposedHelpers.setFloatField(blurDr, "mMaskOpacity_1", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mMaskOpacity_2", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mMaskOpacity_3", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurDr, "mMaskColor_1", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurDr, "mMaskColor_2", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurDr, "mMaskColor_3", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mBlackAlpha", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mGrayCoefficient", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mBlackCoefficient", 0f); } catch (Throwable ignored) {}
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
                configureSmoothVivoBlurDrawable(blurDr);
                blurDr.setAlpha(255);
                blurDr.setVisible(true, false);
                CUSTOM_BLUR_DRAWABLES.put(bgView, blurDr);

                if (sLogCount < 5) {
                    sLogCount++;
                    int lvl = -1, style = -1, perf = -1;
                    try { lvl = XposedHelpers.getIntField(blurDr, "mBlurLevel"); } catch (Throwable ignored) {}
                    try { style = XposedHelpers.getIntField(blurDr, "mStyle"); } catch (Throwable ignored) {}
                    try { perf = XposedHelpers.getIntField(blurDr, "mPerfLevel"); } catch (Throwable ignored) {}
                    XposedBridge.log("HeadsUpPopupHook -> pinned popup smooth blur active: radius=" + POPUP_BLUR_RADIUS_PX
                            + " mBlurLevel=" + lvl + " mStyle=" + style + " mPerfLevel=" + perf
                            + " (stock system rims only)");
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

    private static void drawCustomPopupBgBlurOnly(View bgView, View row, Canvas canvas) {
        if (bgView == null || row == null || canvas == null) return;
        if (!bgView.isShown() || !row.isShown()) {
            releaseBlurDrawable(bgView);
            return;
        }

        float effAlpha = bgView.getAlpha() * row.getAlpha();
        if (effAlpha <= 0.02f) {
            releaseBlurDrawable(bgView);
            return;
        }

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

        if (bottom <= top + 2) {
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

        configureSmoothVivoBlurDrawable(blurDr);
        if (radii != null) {
            try {
                XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0], radii[2], radii[6], radii[4]);
            } catch (Throwable ignored) {
                try { XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0]); } catch (Throwable ignored2) {}
            }
        } else {
            try { XposedHelpers.callMethod(blurDr, "setCornerRadius", dpToPx(bgView, 24f)); } catch (Throwable ignored) {}
        }

        int alphaInt = Math.max(0, Math.min(255, Math.round(effAlpha * 255f)));
        blurDr.setAlpha(alphaInt);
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
                // Let SystemUI immediately restore 100% stock Shade/QS/Lockscreen notification state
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
            // Strictly preserve stock system rim & border light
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

        // 0. Read-only listener on Vivo's own smooth SystemUI BackgroundBlurDrawables to mirror blurLevel/style
        Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImpl != null) {
            try {
                XposedBridge.hookAllMethods(vivoViewImpl, "setBackgroundBlurDrawableParams", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        Object dr = param.args[0];
                        if (CUSTOM_BLUR_DRAWABLES.containsValue(dr)) return;
                        try {
                            int r = XposedHelpers.getIntField(dr, "mBlurRadius");
                            int lvl = XposedHelpers.getIntField(dr, "mBlurLevel");
                            int st = XposedHelpers.getIntField(dr, "mStyle");
                            int perf = XposedHelpers.getIntField(dr, "mPerfLevel");
                            if (r >= 40 && lvl > 0 && lvl <= 10) {
                                boolean changed = (sLearnedBlurLevel != lvl || sLearnedStyle != st);
                                sLearnedBlurLevel = lvl;
                                if (st > 0) sLearnedStyle = st;
                                if (perf >= 0) sLearnedPerfLevel = perf;
                                if (changed) {
                                    XposedBridge.log("HeadsUpPopupHook -> learned smooth Vivo blur params: r=" + r
                                            + " level=" + lvl + " style=" + st + " perf=" + perf);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 1. Hook ONLY setPinned (QS, Shade, and Lockscreen notifications 100% untouched)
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

        // 2. NotificationBackgroundView: smooth multi-pass blur behind untouched stock system rims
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
                        View pinnedRow = findStrictlyPinnedRow(bgView);
                        if (pinnedRow != null) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                                drawCustomPopupBgBlurOnly(bgView, pinnedRow, (Canvas) param.args[0]);
                            }
                            // Do NOT cancel onDraw or draw synthetic rims — stock system rims draw untouched!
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

        // 3. Skip Vivo heavy tinted BG blur ONLY while strictly pinned (rim/border preserved)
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

        // 4. VivoViewImpl: skip ONLY heavy BG blur/material while strictly pinned (stock rims untouched)
        if (vivoViewImpl != null) {
            for (final Method m : vivoViewImpl.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
                if (lower.contains("rim") || lower.contains("border") || lower.contains("space")) continue;
                if (lower.contains("backgroundblurdrawableparams")) continue;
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

        XposedBridge.log("HeadsUpPopupHook -> loaded pinned popup smooth blur only (hooks=" + hooks + ", stock rims only)");
    }
}
