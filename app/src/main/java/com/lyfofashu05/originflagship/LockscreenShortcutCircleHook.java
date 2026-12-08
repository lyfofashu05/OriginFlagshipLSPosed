package com.lyfofashu05.originflagship;

import android.graphics.Outline;
import android.view.View;
import android.view.ViewOutlineProvider;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

// Applies the same Vivo delegator calls the widget and clock use to the shortcut views,
// and clips the shortcut to a centered 42dp circle via outline.
public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcut";
    private static final String DELEGATOR =
            "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator";
    private static final float CIRCLE_DP = 42f;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>()));
    private static final Map<View, Boolean> LISTENED =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, Long> APPLIED =
            Collections.synchronizedMap(new WeakHashMap<View, Long>());

    private static volatile Object sDelegator = null;
    private static volatile Class<?> sDelegatorCls = null;
    private static volatile boolean sDumped = false;

    private static int dp(View v, float value) {
        return Math.round(value * v.getResources().getDisplayMetrics().density);
    }

    private static String resName(View v) {
        try {
            return v.getResources().getResourceEntryName(v.getId());
        } catch (Throwable t) {
            return "?";
        }
    }

    private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
        for (Method m : cls.getDeclaredMethods()) {
            if (!m.getName().equals(name)) continue;
            Class<?>[] pt = m.getParameterTypes();
            if (pt.length != params.length) continue;
            boolean ok = true;
            for (int i = 0; i < pt.length; i++) {
                boolean same = pt[i] == params[i];
                boolean viewOk = params[i] == View.class && View.class.isAssignableFrom(pt[i]);
                if (!same && !viewOk) { ok = false; break; }
            }
            if (ok) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static void dumpDelegatorMethods(Class<?> cls) {
        if (sDumped) return;
        sDumped = true;
        for (Method m : cls.getDeclaredMethods()) {
            String n = m.getName().toLowerCase();
            if (n.contains("region") || n.contains("rect") || n.contains("corner")
                    || n.contains("clip") || n.contains("outline") || n.contains("material")
                    || n.contains("liquid") || n.contains("rim")) {
                StringBuilder sb = new StringBuilder();
                for (Class<?> p : m.getParameterTypes()) sb.append(p.getSimpleName()).append(',');
                XposedBridge.log(TAG + ": DELEGATOR METHOD " + m.getName() + "(" + sb + ")");
            }
        }
    }

    private static void applyCircleOutline(final View v) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w <= 0 || h <= 0) return;
                int d = dp(view, CIRCLE_DP);
                int l = (w - d) / 2;
                int t = (h - d) / 2;
                outline.setOval(l, t, l + d, t + d);
            }
        });
        v.setClipToOutline(true);
    }

    // Same calls the widget (updateWidgetBlurCustomized) and clock (GlassApplier) make.
    // Returns true only if both calls ran.
    private static boolean applyBlur(View sc) {
        Object d = sDelegator;
        Class<?> dc = sDelegatorCls;
        if (d == null || dc == null) return false;
        try {
            Method m1 = findMethod(dc, "setMaterial", View.class, int.class, int.class);
            Method m2 = findMethod(dc, "setMaterialCustomized", View.class,
                    float.class, float.class, int.class, float.class, int.class, int.class,
                    float.class, int.class, float.class, int.class, boolean.class);
            if (m1 == null || m2 == null) {
                XposedBridge.log(TAG + ": missing setMaterial=" + (m1 != null)
                        + " setMaterialCustomized=" + (m2 != null));
                return false;
            }
            m1.invoke(d, sc, 0, 2);
            m2.invoke(d, sc, 0.37f, 40f, 0xFF000000, 0f, 0, 0xFF000000, 0f, 0, 1f, 0, false);
            XposedBridge.log(TAG + ": blur applied to " + resName(sc)
                    + " " + sc.getWidth() + "x" + sc.getHeight());
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": blur err " + t);
            return false;
        }
    }

    private static void maybeApply(View sc) {
        if (sc.getWidth() <= 0 || sc.getHeight() <= 0) return;
        if (sc.getVisibility() != View.VISIBLE) return;
        long key = ((long) sc.getWidth() << 32) | (sc.getHeight() & 0xffffffffL);
        Long prev = APPLIED.get(sc);
        if (prev != null && prev.longValue() == key) return;
        if (applyBlur(sc)) {
            APPLIED.put(sc, key);
            sc.invalidateOutline();
        }
    }

    private static void registerShortcut(final View sc) {
        if (sc == null) return;
        if (LISTENED.put(sc, Boolean.TRUE) == null) {
            applyCircleOutline(sc);
            sc.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    maybeApply(v);
                }
            });
            XposedBridge.log(TAG + ": registered " + resName(sc));
        }
        maybeApply(sc);
    }

    private static void reapplyAll() {
        List<View> views = new ArrayList<View>();
        synchronized (LISTENED) {
            views.addAll(LISTENED.keySet());
        }
        for (View v : views) maybeApply(v);
    }

    private static void syncQuickToolShortcuts(Object qtv) {
        if (qtv == null) return;
        Class<?> cls = qtv.getClass();
        View left = null, right = null;
        try {
            java.lang.reflect.Field f = findFieldUp(cls, "leftShortcut");
            if (f != null && f.get(qtv) instanceof View) left = (View) f.get(qtv);
        } catch (Throwable ignored) {}
        try {
            java.lang.reflect.Field f = findFieldUp(cls, "rightShortcut");
            if (f != null && f.get(qtv) instanceof View) right = (View) f.get(qtv);
        } catch (Throwable ignored) {}
        registerShortcut(left);
        registerShortcut(right);
    }

    private static java.lang.reflect.Field findFieldUp(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static void hookDelegator(ClassLoader cl) {
        Class<?> dc = XposedHelpers.findClassIfExists(DELEGATOR, cl);
        if (dc == null) return;
        sDelegatorCls = dc;
        dumpDelegatorMethods(dc);
        try {
            XposedBridge.hookAllMethods(dc, "setMaterial", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (sDelegator == null && param.thisObject != null) {
                        sDelegator = param.thisObject;
                        XposedBridge.log(TAG + ": delegator captured");
                        reapplyAll();
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void patchPluginClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        hookDelegator(cl);

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls == null) return;

        XposedBridge.log(TAG + ": QuickToolView found in " + tag);
        String[] methods = {
                "updateShortcutBackground",
                "updateLeftToolView",
                "updateRightToolView",
                "updateLeftQuickToolVisible",
                "updateEditState",
                "initToThemeEdit",
                "updateQuickToolViewAnim",
                "onVisibilityAggregated"
        };
        for (final String m : methods) {
            try {
                XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        syncQuickToolShortcuts(param.thisObject);
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!"com.android.systemui".equals(pkg) && !"com.vivo.systemuiplugin".equals(pkg)) return;

        patchPluginClassLoader(lpparam.classLoader, pkg);

        if ("com.android.systemui".equals(pkg)) {
            XC_MethodHook clHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ClassLoader) {
                        patchPluginClassLoader((ClassLoader) param.thisObject, "dynamicCL");
                    }
                }
            };
            try { XposedBridge.hookAllConstructors(PathClassLoader.class, clHook); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllConstructors(DexClassLoader.class, clHook); } catch (Throwable ignored) {}
        }
    }
}
