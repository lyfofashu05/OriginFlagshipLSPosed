package com.lyfofashu05.originflagship;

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

    private static final Map<View, Boolean> APPLIED_ROWS =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final ThreadLocal<Boolean> IN_MIRROR = new ThreadLocal<>();

    // Captured live from real QS / SystemUI blur calls (1:1 QS logic, zero custom shaders/drawables)
    private static volatile Object sLastQsBlurDelegator = null;
    private static volatile Object[] sLastQsSetMaterialArgs = null;
    private static volatile Method sLastQsSetMaterialMethod = null;
    private static volatile Float sLastQsBlurAlpha = null;
    private static volatile Integer sLastQsBlurRadius = null;
    private static volatile Float sLastQsBlurRadiusFloat = null;
    private static volatile Boolean sLastQsG2Style = null;
    private static volatile int sLogCount = 0;

    private static boolean isQsContext(Object obj) {
        if (obj == null) return false;
        String cn = obj.getClass().getName().toLowerCase(Locale.ROOT);
        if (cn.contains(".qs.") || cn.contains("qscenter") || cn.contains("superqs")
                || cn.contains("quicksetting") || cn.contains("qspanel") || cn.contains("qstile")
                || cn.contains("vivoeffect") || cn.contains("common_control") || cn.contains("paneltile")) {
            return true;
        }
        if (obj instanceof View) {
            Object cur = obj;
            for (int depth = 0; depth < 10 && cur instanceof View; depth++) {
                String pcn = cur.getClass().getName().toLowerCase(Locale.ROOT);
                if (pcn.contains(".qs.") || pcn.contains("qscenter") || pcn.contains("superqs")
                        || pcn.contains("quicksetting") || pcn.contains("qspanel") || pcn.contains("qstile")
                        || pcn.contains("vivoeffect") || pcn.contains("common_control") || pcn.contains("paneltile")) {
                    return true;
                }
                cur = ((View) cur).getParent();
            }
        }
        return false;
    }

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
            if (cur.getClass().getName().contains("ExpandableNotificationRow")) {
                return isStrictlyPinnedRow(cur) ? (View) cur : null;
            }
            cur = ((View) cur).getParent();
        }
        return null;
    }

    private static void captureQsCall(Object delegator, Method m, Object[] args) {
        if (delegator == null || m == null || args == null || args.length == 0) return;
        if (args[0] instanceof View && !isQsContext(args[0])) return;
        sLastQsBlurDelegator = delegator;
        String name = m.getName();
        if ("setMaterial".equals(name)) {
            sLastQsSetMaterialMethod = m;
            sLastQsSetMaterialArgs = args.clone();
        } else if ("setBlurAlpha".equals(name) && args[0] instanceof Float) {
            sLastQsBlurAlpha = (Float) args[0];
        } else if ("setBlurRadius".equals(name)) {
            if (args[0] instanceof Integer) sLastQsBlurRadius = (Integer) args[0];
            else if (args[0] instanceof Float) sLastQsBlurRadiusFloat = (Float) args[0];
        } else if ("enableMaterialG2Style".equals(name) && args[0] instanceof Boolean) {
            sLastQsG2Style = (Boolean) args[0];
        }
    }

    private static void applyQsBlurToTargetView(View target, ClassLoader cl) {
        if (target == null) return;

        // 1. Replay captured QS VivoMaterialBlurDelegator call on target View if available
        Object delegator = sLastQsBlurDelegator;
        Method setMatMethod = sLastQsSetMaterialMethod;
        Object[] setMatArgs = sLastQsSetMaterialArgs;
        if (delegator != null && setMatMethod != null && setMatArgs != null && setMatArgs.length > 0) {
            try {
                Object[] copy = setMatArgs.clone();
                copy[0] = target;
                XposedBridge.invokeOriginalMethod(setMatMethod, delegator, copy);
            } catch (Throwable ignored) {
                try {
                    Object[] copy = setMatArgs.clone();
                    copy[0] = target;
                    setMatMethod.invoke(delegator, copy);
                } catch (Throwable ignored2) {}
            }
            if (sLastQsG2Style != null) {
                try { XposedHelpers.callMethod(delegator, "enableMaterialG2Style", target, sLastQsG2Style); } catch (Throwable ignored) {}
            }
            if (sLastQsBlurAlpha != null) {
                try { XposedHelpers.callMethod(delegator, "setBlurAlpha", target, sLastQsBlurAlpha); } catch (Throwable ignored) {}
            }
            if (sLastQsBlurRadius != null) {
                try { XposedHelpers.callMethod(delegator, "setBlurRadius", target, sLastQsBlurRadius); } catch (Throwable ignored) {}
            } else if (sLastQsBlurRadiusFloat != null) {
                try { XposedHelpers.callMethod(delegator, "setBlurRadius", target, sLastQsBlurRadiusFloat); } catch (Throwable ignored) {}
            }
        }

        // 2. Also invoke VivoNotificationBlurController's QS material helper if present
        try {
            Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
            if (notifBlurCtrl != null) {
                Object inst = null;
                try { inst = XposedHelpers.callStaticMethod(notifBlurCtrl, "getInstance"); } catch (Throwable ignored) {}
                if (inst != null) {
                    try { XposedHelpers.callMethod(inst, "updateBackgroundAlpha", target); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}

        target.invalidate();
    }

    private static void mirrorQsToPinnedRow(final View row, final ClassLoader cl) {
        if (row == null || Boolean.TRUE.equals(IN_MIRROR.get())) return;
        IN_MIRROR.set(Boolean.TRUE);
        try {
            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try {
                    Object bg = XposedHelpers.getObjectField(row, fName);
                    if (bg instanceof View) {
                        applyQsBlurToTargetView((View) bg, cl);
                    }
                } catch (Throwable ignored) {}
            }
            if (row instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) row;
                int n = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null && child.getClass().getName().contains("NotificationBackgroundView")) {
                        applyQsBlurToTargetView(child, cl);
                    }
                }
            }
            if (sLogCount < 4) {
                sLogCount++;
                XposedBridge.log("HeadsUpPopupHook -> mirrored 1:1 QS blur to pinned row (hasQsDelegator="
                        + (sLastQsBlurDelegator != null) + ", hasSetMat=" + (sLastQsSetMaterialMethod != null) + ")");
            }
        } catch (Throwable ignored) {
        } finally {
            IN_MIRROR.set(Boolean.FALSE);
        }
    }

    private static void clearPopupMirrorOnUnpin(final View row) {
        if (row == null || Boolean.TRUE.equals(IN_MIRROR.get())) return;
        APPLIED_ROWS.remove(row);
        IN_MIRROR.set(Boolean.TRUE);
        try {
            for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                try {
                    Object bg = XposedHelpers.getObjectField(row, fName);
                    if (bg instanceof View) {
                        try { XposedHelpers.callMethod(bg, "clearBlurBg"); } catch (Throwable ignored) {}
                        try { XposedHelpers.callMethod(bg, "clearMaterial"); } catch (Throwable ignored) {}
                        ((View) bg).invalidate();
                    }
                } catch (Throwable ignored) {}
            }
            try { XposedHelpers.callMethod(row, "updateBackgroundColors"); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(row, "updateBackgroundTint"); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        } finally {
            IN_MIRROR.set(Boolean.FALSE);
        }
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        // Strictly com.android.systemui ONLY — zero impact on Lockscreen, QS tiles, or stock rims
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Capture live 1:1 QS blur calls from VivoMaterialBlurDelegator (never interferes with QS itself)
        Class<?> delegatorCls = XposedHelpers.findClassIfExists("com.vivo.blur.VivoMaterialBlurDelegator", cl);
        if (delegatorCls != null) {
            for (final Method m : delegatorCls.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String name = m.getName();
                if ("setMaterial".equals(name) || "setBlurAlpha".equals(name)
                        || "setBlurRadius".equals(name) || "enableMaterialG2Style".equals(name)) {
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                if (!Boolean.TRUE.equals(IN_MIRROR.get())) {
                                    captureQsCall(param.thisObject, m, param.args);
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
            }
        }

        // 2. Hook ONLY setPinned on ExpandableNotificationRow (Shade/QS notifications stay 100% stock)
        Class<?> expRowCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", cl
        );
        if (expRowCls != null) {
            try {
                XposedBridge.hookAllMethods(expRowCls, "setPinned", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(final MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        final View row = (View) param.thisObject;
                        boolean pinned = (param.args != null && param.args.length > 0 && Boolean.TRUE.equals(param.args[0]));
                        if (pinned) {
                            APPLIED_ROWS.put(row, Boolean.TRUE);
                            mirrorQsToPinnedRow(row, cl);
                            row.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (isStrictlyPinnedRow(row)) {
                                        mirrorQsToPinnedRow(row, cl);
                                    }
                                }
                            }, 90L);
                        } else {
                            clearPopupMirrorOnUnpin(row);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Re-apply captured QS blur whenever NotificationBackgroundView updates on a strictly pinned row
        Class<?> notifBgView = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
        );
        if (notifBgView != null) {
            try {
                XposedBridge.hookAllMethods(notifBgView, "setCustomBackground", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_MIRROR.get())) return;
                        if (!(param.thisObject instanceof View)) return;
                        View bg = (View) param.thisObject;
                        View pinnedRow = findStrictlyPinnedRow(bg);
                        if (pinnedRow != null) {
                            applyQsBlurToTargetView(bg, cl);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        XposedBridge.log("HeadsUpPopupHook -> 1:1 QS blur mirror loaded (hooks=" + hooks + ")");
    }
}
