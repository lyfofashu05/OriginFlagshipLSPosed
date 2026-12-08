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
    private static final Set<View> FRAME_VIEWS =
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

    private static void prepareFrameView(View frame, View shortcut) {
        if (frame == null) return;

        int targetVis = (shortcut != null) ? shortcut.getVisibility() : View.VISIBLE;
        if (frame.getVisibility() != targetVis) {
            frame.setVisibility(targetVis);
        }

        // Ensure frame is at least 42dp x 42dp if XML collapsed it to 0x0
        int minPx = dpToPx(frame, CIRCLE_DP);
        ViewGroup.LayoutParams lp = frame.getLayoutParams();
        if (lp != null && (lp.width == 0 || lp.height == 0 || (lp.width > 0 && lp.width < minPx) || (lp.height > 0 && lp.height < minPx))) {
            lp.width = minPx;
            lp.height = minPx;
            frame.setLayoutParams(lp);
        }

        // Clear any transparent/black stock drawable on frame so native material blur renders cleanly
        if (frame.getBackground() != null) {
            frame.setBackground(null);
        }

        frame.setOutlineProvider(CIRCLE_42DP_OUTLINE);
        frame.setClipToOutline(true);
        if (frame.getWidth() > 0 && frame.getHeight() > 0) {
            frame.invalidateOutline();
        }
    }

    private static void replayCallOnFrame(CapturedCall call, View frame) {
        if (call == null || frame == null) return;
        if (frame.getVisibility() != View.VISIBLE || frame.getWidth() <= 0 || frame.getHeight() <= 0) return;
        if (Boolean.TRUE.equals(sReplaying.get())) return;

        sReplaying.set(true);
        try {
            Object[] cloned = call.args.clone();
            cloned[call.viewArgIdx] = frame;
            call.method.setAccessible(true);
            call.method.invoke(call.receiver, cloned);
            applyNativeCornerRadius(frame);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": replay " + call.method.getName() + " err: " + t);
        } finally {
            sReplaying.set(false);
        }
    }

    private static void replayAllOnFrame(View frame, String trigger) {
        if (frame == null) return;
        List<CapturedCall> calls;
        synchronized (LATEST_WIDGET_CALLS) {
            calls = new ArrayList<>(LATEST_WIDGET_CALLS.values());
        }
        XposedBridge.log(TAG + ": replayAll(" + trigger + ") frame=" + frame.getWidth() + "x" + frame.getHeight()
                + " vis=" + frame.getVisibility() + " alpha=" + frame.getAlpha() + " calls=" + calls.size());
        if (frame.getVisibility() != View.VISIBLE || frame.getWidth() <= 0 || frame.getHeight() <= 0) return;
        for (CapturedCall c : calls) {
            replayCallOnFrame(c, frame);
        }
    }

    private static void registerAndSyncFrame(final View frame, View shortcut, final String label) {
        if (frame == null) return;
        boolean added = FRAME_VIEWS.add(frame);
        if (added) {
            frame.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    if ((r - l) > 0 && (b - t) > 0 && v.getVisibility() == View.VISIBLE) {
                        v.setOutlineProvider(CIRCLE_42DP_OUTLINE);
                        v.setClipToOutline(true);
                        v.invalidateOutline();
                        replayAllOnFrame(v, label + ".onLayoutChange");
                    }
                }
            });
        }
        prepareFrameView(frame, shortcut);
        if (added) {
            replayAllOnFrame(frame, label + ".init");
        }
    }

    private static void syncQuickToolFrames(Object qtv) {
        if (qtv == null) return;
        Class<?> cls = qtv.getClass();
        View frameLeft = null, frameRight = null, leftShortcut = null, rightShortcut = null;
        try {
            Field f = findFieldUp(cls, "frameLeft");
            if (f != null && f.get(qtv) instanceof View) frameLeft = (View) f.get(qtv);
        } catch (Throwable ignored) {}
        try {
            Field f = findFieldUp(cls, "frameRight");
            if (f != null && f.get(qtv) instanceof View) frameRight = (View) f.get(qtv);
        } catch (Throwable ignored) {}
        try {
            Field f = findFieldUp(cls, "leftShortcut");
            if (f != null && f.get(qtv) instanceof View) leftShortcut = (View) f.get(qtv);
        } catch (Throwable ignored) {}
        try {
            Field f = findFieldUp(cls, "rightShortcut");
            if (f != null && f.get(qtv) instanceof View) rightShortcut = (View) f.get(qtv);
        } catch (Throwable ignored) {}

        registerAndSyncFrame(frameLeft, leftShortcut, "frameLeft");
        registerAndSyncFrame(frameRight, rightShortcut, "frameRight");
    }

    private static void hookDelegator(ClassLoader cl, String tag) {
        Class<?> delCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl);
        if (delCls == null) return;

        sDelegatorCls = delCls;
        XposedBridge.log(TAG + ": hooking VivoMaterialBlurDelegator in " + tag);

        String[] methodsToMirror = {
                "setMaterial",
                "updateWidgetBlurCustomized",
                "setLiquidGlassEffect",
                "setLiquidGlassRimLight",
                "setLiquidGlassRimLightIfNeeded",
                "setMaterialAlpha"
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
                        if (FRAME_VIEWS.contains(srcView)) return;

                        if (param.thisObject != null) {
                            sDelegatorInstance = param.thisObject;
                        }

                        Member mem = param.method;
                        if (!(mem instanceof Method)) return;

                        String key = mName;
                        if ("setMaterial".equals(mName) && param.args.length >= 3) {
                            key = mName + "_" + param.args[1] + "_" + param.args[2];
                        }

                        boolean firstCapture = !LATEST_WIDGET_CALLS.containsKey(key);
                        CapturedCall call = new CapturedCall(
                                param.thisObject, (Method) mem, param.args.clone(), viewIdx);
                        LATEST_WIDGET_CALLS.put(key, call);
                        if (firstCapture) {
                            XposedBridge.log(TAG + ": captured widget delegator call " + key
                                    + " from " + srcView.getClass().getSimpleName());
                        }

                        List<View> targets;
                        synchronized (FRAME_VIEWS) {
                            targets = new ArrayList<>(FRAME_VIEWS);
                        }
                        for (View frame : targets) {
                            replayCallOnFrame(call, frame);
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
                    "updateShortcutBackground",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateLeftQuickToolVisible",
                    "updateQuickToolViewAnim",
                    "onVisibilityAggregated"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            syncQuickToolFrames(param.thisObject);
                        }
                    });
                } catch (Throwable ignored) {}
            }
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
