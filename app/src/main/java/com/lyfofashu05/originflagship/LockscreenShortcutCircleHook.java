package com.lyfofashu05.originflagship;

import android.graphics.Outline;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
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

public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutCircle";
    private static final float CIRCLE_DP = 42f;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> SHORTCUT_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final class CapturedCall {
        final Object receiver;
        final Method method;
        final Object[] args;
        final int viewArgIdx;

        CapturedCall(Object receiver, Method method, Object[] args, int viewArgIdx) {
            this.receiver = receiver;
            this.method = method;
            this.args = args;
            this.viewArgIdx = viewArgIdx;
        }
    }

    // Stores the latest native VivoMaterialBlurDelegator calls made by lockscreen widgets
    private static final Map<String, CapturedCall> LATEST_WIDGET_CALLS =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private static volatile Class<?> sDelegatorCls = null;
    private static volatile Object sDelegatorInstance = null;
    private static final ThreadLocal<Boolean> sReplaying = ThreadLocal.withInitial(() -> false);

    private static int dpToPx(View v, float dp) {
        return Math.round(dp * v.getResources().getDisplayMetrics().density);
    }

    private static final ViewOutlineProvider CIRCLE_42DP_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            int targetPx = dpToPx(view, CIRCLE_DP);
            int size = Math.min(Math.min(w, h), targetPx);
            int left = (w - size) / 2;
            int top = (h - size) / 2;
            outline.setOval(left, top, left + size, top + size);
        }
    };

    private static void applyNativeCornerRadius(View v) {
        if (v == null || sDelegatorCls == null) return;
        float radiusPx = dpToPx(v, CIRCLE_DP) * 0.5f;
        try {
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialCornerRadius".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, v, radiusPx);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void setupShortcutGeometry(View v) {
        if (v == null) return;
        int targetPx = dpToPx(v, CIRCLE_DP);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.width > 0 && lp.height > 0 && (lp.width != targetPx || lp.height != targetPx)) {
            lp.width = targetPx;
            lp.height = targetPx;
            v.setLayoutParams(lp);
        }
        v.setOutlineProvider(CIRCLE_42DP_OUTLINE);
        v.setClipToOutline(true);
        v.invalidateOutline();
    }

    private static void replayCallOnView(CapturedCall call, View v) {
        if (call == null || v == null) return;
        if (Boolean.TRUE.equals(sReplaying.get())) return;
        sReplaying.set(true);
        try {
            Object[] cloned = call.args.clone();
            cloned[call.viewArgIdx] = v;
            call.method.setAccessible(true);
            call.method.invoke(call.receiver, cloned);
            applyNativeCornerRadius(v);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": replay " + call.method.getName() + " err: " + t);
        } finally {
            sReplaying.set(false);
        }
    }

    private static void replayAllOnView(View v) {
        if (v == null) return;
        setupShortcutGeometry(v);
        List<CapturedCall> calls;
        synchronized (LATEST_WIDGET_CALLS) {
            calls = new ArrayList<>(LATEST_WIDGET_CALLS.values());
        }
        for (CapturedCall c : calls) {
            replayCallOnView(c, v);
        }
    }

    private static void registerShortcutView(View v, String source) {
        if (v == null) return;
        boolean added = SHORTCUT_VIEWS.add(v);
        if (added) {
            XposedBridge.log(TAG + ": registered shortcut view via " + source);
        }
        replayAllOnView(v);
    }

    private static Field findFieldUp(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static void registerFromQuickToolView(Object qtv, String source) {
        if (qtv == null) return;
        Class<?> cls = qtv.getClass();
        String[] fields = {"leftShortcut", "rightShortcut"};
        for (String fn : fields) {
            try {
                Field f = findFieldUp(cls, fn);
                if (f != null) {
                    Object obj = f.get(qtv);
                    if (obj instanceof View) {
                        registerShortcutView((View) obj, source + "." + fn);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void hookDelegator(ClassLoader cl, String tag) {
        Class<?> delCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl);
        if (delCls == null) return;

        sDelegatorCls = delCls;
        XposedBridge.log(TAG + ": hooking VivoMaterialBlurDelegator in " + tag);

        String[] methodsToMirror = {
                "setMaterialInLockscreenScenario",
                "updateWidgetBlurCustomized",
                "setLiquidGlassEffect",
                "setLiquidGlassRimLight",
                "setLiquidGlassRimLightIfNeeded"
        };

        for (final String mName : methodsToMirror) {
            try {
                XposedBridge.hookAllMethods(delCls, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sReplaying.get())) return;
                        if (param.args == null || param.args.length == 0) return;

                        int viewIdx = -1;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof View) {
                                viewIdx = i;
                                break;
                            }
                        }
                        if (viewIdx < 0) return;

                        View srcView = (View) param.args[viewIdx];
                        if (SHORTCUT_VIEWS.contains(srcView)) return;

                        if (param.thisObject != null) {
                            sDelegatorInstance = param.thisObject;
                        }

                        Member mem = param.method;
                        if (!(mem instanceof Method)) return;

                        CapturedCall call = new CapturedCall(
                                param.thisObject, (Method) mem, param.args.clone(), viewIdx);
                        LATEST_WIDGET_CALLS.put(mName, call);

                        List<View> targets;
                        synchronized (SHORTCUT_VIEWS) {
                            targets = new ArrayList<>(SHORTCUT_VIEWS);
                        }
                        for (View target : targets) {
                            setupShortcutGeometry(target);
                            replayCallOnView(call, target);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void patchPluginClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        hookDelegator(cl, tag);

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls != null) {
            XposedBridge.log(TAG + ": found QuickToolView in " + tag);
            String[] methods = {
                    "onFinishInflate",
                    "onLayout",
                    "updateShortcutBackground",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateIconByInfo",
                    "onVisibilityAggregated"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            registerFromQuickToolView(param.thisObject, m);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            try {
                XposedBridge.hookAllMethods(iconCls, "onLayout", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            registerShortcutView((View) param.thisObject, "ShortcutIcon.onLayout");
                        }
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
            try {
                XposedBridge.hookAllConstructors(PathClassLoader.class, clHook);
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllConstructors(DexClassLoader.class, clHook);
            } catch (Throwable ignored) {}
        }
    }
}
