package com.lyfofashu05.originflagship;

import android.view.View;
import android.view.ViewParent;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

// TRACE-ONLY: changes no visuals. Logs which view the Vivo blur/glass calls target,
// the view ancestry, and the caller stack.
public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsTrace";
    private static final String DELEGATOR =
            "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator";
    private static final String[] VIEW_CANDIDATES = {
            "com.vivo.systemuiplugin.keyguard.blur.VivoViewImpl",
            "com.vivo.blur.VivoViewImpl",
            "com.vivo.systemuiplugin.common.blur.VivoViewImpl"
    };
    private static final String[] METHODS = {
            "setMaterial",
            "updateWidgetBlurCustomized",
            "setLiquidGlassEffect",
            "setLiquidGlassRimLight",
            "setLiquidGlassRimLightIfNeeded",
            "setMaterialAlpha",
            "setMaterialCornerRadius",
            "setMaterialCustomized",
            "setMaterialForceRecording"
    };

    private static final Set<String> SEEN = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>()));

    private static String resName(View v) {
        try {
            if (v.getId() != View.NO_ID) return v.getResources().getResourceEntryName(v.getId());
        } catch (Throwable ignored) {}
        return "-";
    }

    private static String ancestry(View v) {
        StringBuilder sb = new StringBuilder();
        View cur = v;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (i > 0) sb.append(" < ");
            sb.append(cur.getClass().getSimpleName()).append('(').append(resName(cur)).append(')');
            ViewParent p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
        }
        return sb.toString();
    }

    private static String callerStack() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String c = e.getClassName();
            if (c.startsWith("java.") || c.startsWith("dalvik.") || c.startsWith("android.")
                    || c.startsWith("de.robv.") || c.startsWith("com.android.internal.")
                    || c.startsWith("com.lyfofashu05.")) continue;
            if (n > 0) sb.append(" | ");
            sb.append(c).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
            if (++n >= 6) break;
        }
        return sb.toString();
    }

    private static String summarize(Object[] args) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (i > 0) sb.append(',');
            if (a == null) {
                sb.append("null");
            } else if (a instanceof View) {
                sb.append("View");
            } else {
                String s = String.valueOf(a);
                if (s.length() > 40) s = s.substring(0, 40);
                sb.append(a.getClass().getSimpleName()).append(':').append(s);
            }
        }
        return sb.append(']').toString();
    }

    private static void traceCall(String owner, String method, Object[] args) {
        try {
            if (args == null) return;
            View v = null;
            for (Object a : args) {
                if (a instanceof View) { v = (View) a; break; }
            }
            if (v == null) return;

            String stack = callerStack();
            String key = owner + "|" + method + "|" + v.getClass().getName() + "|" + resName(v) + "|" + stack;
            if (!SEEN.add(key)) return;

            XposedBridge.log(TAG + ": " + owner.substring(owner.lastIndexOf('.') + 1) + "." + method
                    + " view=" + v.getClass().getSimpleName()
                    + " res=" + resName(v)
                    + " size=" + v.getWidth() + "x" + v.getHeight()
                    + " vis=" + v.getVisibility()
                    + " anc=[" + ancestry(v) + "]"
                    + " args=" + summarize(args)
                    + " stack=" + stack);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": trace err " + t);
        }
    }

    private static void hookClass(ClassLoader cl, final String clsName) {
        Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
        if (cls == null) return;
        XposedBridge.log(TAG + ": hooking " + clsName);
        for (final String m : METHODS) {
            try {
                XposedBridge.hookAllMethods(cls, m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        traceCall(clsName, m, param.args);
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void patchPluginClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;
        XposedBridge.log(TAG + ": patch " + tag);
        hookClass(cl, DELEGATOR);
        for (String c : VIEW_CANDIDATES) hookClass(cl, c);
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
