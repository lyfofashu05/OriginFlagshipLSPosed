package com.lyfofashu05.originflagship;

import android.graphics.Outline;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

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
    private static final String BG_LAYER_TAG = "origin_ls_shortcut_blur_layer";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> BLUR_BG_VIEWS =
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

    private static final ViewOutlineProvider CIRCLE_OUTLINE = new ViewOutlineProvider() {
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

    private static void applyNativeCornerRadius(View bgView) {
        if (bgView == null || sDelegatorCls == null) return;
        float radiusPx = dpToPx(bgView, CIRCLE_DP) * 0.5f;
        try {
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialCornerRadius".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, bgView, radiusPx);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void replayCallOnBg(CapturedCall call, View bgView) {
        if (call == null || bgView == null) return;
        if (Boolean.TRUE.equals(sReplaying.get())) return;
        sReplaying.set(true);
        try {
            Object[] cloned = call.args.clone();
            cloned[call.viewArgIdx] = bgView;
            call.method.setAccessible(true);
            call.method.invoke(call.receiver, cloned);
            applyNativeCornerRadius(bgView);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": replay " + call.method.getName() + " err: " + t);
        } finally {
            sReplaying.set(false);
        }
    }

    private static void replayAllOnBg(View bgView) {
        if (bgView == null) return;
        List<CapturedCall> calls;
        synchronized (LATEST_WIDGET_CALLS) {
            calls = new ArrayList<>(LATEST_WIDGET_CALLS.values());
        }
        for (CapturedCall c : calls) {
            replayCallOnBg(c, bgView);
        }
    }

    private static View createCircleBlurView(ViewGroup parent) {
        int sizePx = dpToPx(parent, CIRCLE_DP);
        View bg = new View(parent.getContext());
        bg.setLayoutParams(new FrameLayout.LayoutParams(sizePx, sizePx));
        bg.setClickable(false);
        bg.setFocusable(false);
        bg.setOutlineProvider(CIRCLE_OUTLINE);
        bg.setClipToOutline(true);
        BLUR_BG_VIEWS.add(bg);
        return bg;
    }

    private static void syncBgToShortcut(ViewGroup root, View shortcut, View bg) {
        if (root == null || shortcut == null || bg == null) return;
        if (shortcut.getVisibility() != View.VISIBLE || shortcut.getWidth() <= 0 || shortcut.getHeight() <= 0) {
            bg.setVisibility(View.INVISIBLE);
            return;
        }

        // Compute shortcut center relative to QuickToolView
        float cx = shortcut.getWidth() * 0.5f;
        float cy = shortcut.getHeight() * 0.5f;
        View cur = shortcut;
        while (cur != null && cur != root) {
            cx += cur.getX();
            cy += cur.getY();
            if (cur.getParent() instanceof View) {
                cur = (View) cur.getParent();
            } else {
                break;
            }
        }

        int sizePx = dpToPx(root, CIRCLE_DP);
        if (bg.getLayoutParams() == null || bg.getLayoutParams().width != sizePx || bg.getLayoutParams().height != sizePx) {
            bg.setLayoutParams(new FrameLayout.LayoutParams(sizePx, sizePx));
        }

        bg.setX(cx - sizePx * 0.5f);
        bg.setY(cy - sizePx * 0.5f);
        bg.setAlpha(shortcut.getAlpha());
        bg.setScaleX(shortcut.getScaleX());
        bg.setScaleY(shortcut.getScaleY());
        bg.setVisibility(View.VISIBLE);
        bg.invalidateOutline();
    }

    private static void ensureAndSyncQuickToolBg(Object qtvObj) {
        if (!(qtvObj instanceof ViewGroup)) return;
        ViewGroup qtv = (ViewGroup) qtvObj;

        View leftShortcut = null;
        View rightShortcut = null;
        try {
            Field fl = findFieldUp(qtv.getClass(), "leftShortcut");
            if (fl != null && fl.get(qtv) instanceof View) leftShortcut = (View) fl.get(qtv);
        } catch (Throwable ignored) {}
        try {
            Field fr = findFieldUp(qtv.getClass(), "rightShortcut");
            if (fr != null && fr.get(qtv) instanceof View) rightShortcut = (View) fr.get(qtv);
        } catch (Throwable ignored) {}

        if (leftShortcut == null && rightShortcut == null) return;

        FrameLayout bgLayer = qtv.findViewWithTag(BG_LAYER_TAG);
        boolean createdNow = false;
        if (bgLayer == null) {
            bgLayer = new FrameLayout(qtv.getContext());
            bgLayer.setTag(BG_LAYER_TAG);
            bgLayer.setClickable(false);
            bgLayer.setFocusable(false);
            bgLayer.setClipChildren(false);
            bgLayer.setClipToPadding(false);

            View leftBg = createCircleBlurView(qtv);
            leftBg.setTag("left_bg");
            View rightBg = createCircleBlurView(qtv);
            rightBg.setTag("right_bg");

            bgLayer.addView(leftBg);
            bgLayer.addView(rightBg);

            ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            qtv.addView(bgLayer, 0, lp);
            createdNow = true;
            XposedBridge.log(TAG + ": attached 42dp native blur container behind QuickToolView shortcuts");
        }

        View leftBg = bgLayer.findViewWithTag("left_bg");
        View rightBg = bgLayer.findViewWithTag("right_bg");

        syncBgToShortcut(qtv, leftShortcut, leftBg);
        syncBgToShortcut(qtv, rightShortcut, rightBg);

        if (createdNow) {
            replayAllOnBg(leftBg);
            replayAllOnBg(rightBg);
        }
    }

    private static void hookDelegator(ClassLoader cl, String tag) {
        Class<?> delCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl);
        if (delCls == null) return;

        sDelegatorCls = delCls;
        XposedBridge.log(TAG + ": hooking VivoMaterialBlurDelegator in " + tag);

        String[] methodsToMirror = {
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
                        if (BLUR_BG_VIEWS.contains(srcView)) return;

                        if (param.thisObject != null) {
                            sDelegatorInstance = param.thisObject;
                        }

                        Member mem = param.method;
                        if (!(mem instanceof Method)) return;

                        CapturedCall call = new CapturedCall(
                                param.thisObject, (Method) mem, param.args.clone(), viewIdx);
                        LATEST_WIDGET_CALLS.put(mName, call);

                        List<View> targets;
                        synchronized (BLUR_BG_VIEWS) {
                            targets = new ArrayList<>(BLUR_BG_VIEWS);
                        }
                        for (View bg : targets) {
                            replayCallOnBg(call, bg);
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
                    "onLayout",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateShortcutBackground",
                    "onVisibilityAggregated"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            ensureAndSyncQuickToolBg(param.thisObject);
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
