package com.lyfofashu05.originflagship;

import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewRootImpl;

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
    private static final Map<View, View> FRAME_TO_SHORTCUT =
            Collections.synchronizedMap(new WeakHashMap<>());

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

    private static final ViewOutlineProvider FULL_OVAL_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            outline.setOval(0, 0, w, h);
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

    private static void setForceRecording(View v, boolean force) {
        if (v == null || sDelegatorCls == null) return;
        try {
            Object vri = v.getViewRootImpl();
            if (vri == null) return;
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialForceRecording".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && ViewRootImpl.class.isAssignableFrom(pts[0]) && pts[1] == boolean.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, vri, force);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyLiquidGlassAndRadius(View v) {
        if (v == null || sDelegatorCls == null) return;
        float radiusPx = Math.min(v.getWidth(), v.getHeight()) * 0.5f;
        if (radiusPx <= 0f) radiusPx = dpToPx(v, CIRCLE_DP) * 0.5f;

        try {
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialCornerRadius".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, v, radiusPx);
                    break;
                }
            }
        } catch (Throwable ignored) {}

        try {
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setLiquidGlassEffect".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, v, 1.35f);
                    break;
                }
            }
        } catch (Throwable ignored) {}

        try {
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setLiquidGlassRimLight".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 3 && View.class.isAssignableFrom(pts[0]) && pts[1] == int.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, v, 1, 1.65f);
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void alignAndPrepareFrame(View frame, View shortcut) {
        if (frame == null) return;

        int targetVis = (shortcut != null) ? shortcut.getVisibility() : View.VISIBLE;
        if (frame.getVisibility() != targetVis) {
            frame.setVisibility(targetVis);
        }

        frame.setWillNotDraw(false);
        GradientDrawable gd;
        if (frame.getBackground() instanceof GradientDrawable) {
            gd = (GradientDrawable) frame.getBackground();
        } else {
            gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(0x0DFFFFFF);
            frame.setBackground(gd);
        }
        // QuickToolView.updateEditState / initToThemeEdit calls background.setAlpha(0) — force it back!
        gd.setAlpha(255);

        int targetPx = dpToPx(frame, CIRCLE_DP);
        ViewGroup.LayoutParams lp = frame.getLayoutParams();
        if (lp != null && (lp.width != targetPx || lp.height != targetPx)) {
            lp.width = targetPx;
            lp.height = targetPx;
            frame.setLayoutParams(lp);
        }

        if (shortcut != null && shortcut.getWidth() > 0 && shortcut.getHeight() > 0) {
            int fw = frame.getWidth() > 0 ? frame.getWidth() : targetPx;
            int fh = frame.getHeight() > 0 ? frame.getHeight() : targetPx;
            float scCenterX = shortcut.getLeft() + shortcut.getWidth() * 0.5f;
            float scCenterY = shortcut.getTop() + shortcut.getHeight() * 0.5f;
            float frCenterX = frame.getLeft() + fw * 0.5f;
            float frCenterY = frame.getTop() + fh * 0.5f;

            frame.setTranslationX(scCenterX - frCenterX);
            frame.setTranslationY(scCenterY - frCenterY);

            if (shortcut.getZ() <= frame.getZ()) {
                shortcut.setZ(frame.getZ() + 2f);
            }
            frame.setAlpha(shortcut.getAlpha());
        }

        frame.setOutlineProvider(FULL_OVAL_OUTLINE);
        frame.setClipToOutline(true);
        if (frame.getWidth() > 0 && frame.getHeight() > 0) {
            frame.invalidateOutline();
        }
    }

    private static void replayAllOnFrame(View frame) {
        if (frame == null) return;
        if (frame.getVisibility() != View.VISIBLE || frame.getWidth() <= 0 || frame.getHeight() <= 0) return;
        if (Boolean.TRUE.equals(sReplaying.get())) return;

        List<CapturedCall> calls;
        synchronized (LATEST_WIDGET_CALLS) {
            calls = new ArrayList<>(LATEST_WIDGET_CALLS.values());
        }

        sReplaying.set(true);
        try {
            // Exact WidgetContainer.updateWidgetBlurCustomized sequence: forceRecording(true) -> calls -> forceRecording(false)
            setForceRecording(frame, true);
            for (CapturedCall c : calls) {
                try {
                    Object[] cloned = c.args.clone();
                    cloned[c.viewArgIdx] = frame;
                    c.method.setAccessible(true);
                    c.method.invoke(c.receiver, cloned);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": replay " + c.method.getName() + " err: " + t);
                }
            }
            applyLiquidGlassAndRadius(frame);
            setForceRecording(frame, false);
            frame.invalidate();
        } finally {
            sReplaying.set(false);
        }
    }

    private static void registerAndSyncFrame(final View frame, final View shortcut, final String label) {
        if (frame == null) return;
        if (shortcut != null) {
            FRAME_TO_SHORTCUT.put(frame, shortcut);
        }
        boolean added = FRAME_VIEWS.add(frame);
        if (added) {
            View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    View sc = FRAME_TO_SHORTCUT.get(frame);
                    alignAndPrepareFrame(frame, sc);
                    if (frame.getWidth() > 0 && frame.getHeight() > 0 && frame.getVisibility() == View.VISIBLE) {
                        replayAllOnFrame(frame);
                    }
                }
            };
            frame.addOnLayoutChangeListener(listener);
            if (shortcut != null) {
                shortcut.addOnLayoutChangeListener(listener);
            }
            XposedBridge.log(TAG + ": hooked " + label);
        }
        alignAndPrepareFrame(frame, shortcut);
        replayAllOnFrame(frame);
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

                        CapturedCall call = new CapturedCall(
                                param.thisObject, (Method) mem, param.args.clone(), viewIdx);
                        LATEST_WIDGET_CALLS.put(key, call);

                        List<View> targets;
                        synchronized (FRAME_VIEWS) {
                            targets = new ArrayList<>(FRAME_VIEWS);
                        }
                        for (View frame : targets) {
                            alignAndPrepareFrame(frame, FRAME_TO_SHORTCUT.get(frame));
                            replayAllOnFrame(frame);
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
