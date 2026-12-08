package com.lyfofashu05.originflagship;

import android.graphics.Outline;
import android.view.View;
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

public class LockscreenShortcutGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutGlass";
    private static final float GLASS_INTENSITY = 1.35f;
    private static final float RIM_INTENSITY = 1.65f;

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

    private static final Map<String, CapturedCall> CAPTURED_GLASS_CALLS =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private static volatile Class<?> sDelegatorCls = null;
    private static volatile Object sDelegatorInstance = null;
    private static final ThreadLocal<Boolean> sApplying = ThreadLocal.withInitial(() -> false);

    private static final ViewOutlineProvider SHORTCUT_OVAL_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            int size = Math.min(w, h);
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

    private static void setForceRecording(View v, boolean force) {
        if (v == null || sDelegatorCls == null) return;
        try {
            Object vri = XposedHelpers.callMethod(v, "getViewRootImpl");
            if (vri == null) return;
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialForceRecording".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && pts[0].getName().endsWith("ViewRootImpl") && pts[1] == boolean.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, vri, force);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void attachNativeGlassToShortcut(View v) {
        if (v == null || Boolean.TRUE.equals(sApplying.get())) return;
        if (v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) return;

        sApplying.set(true);
        try {
            int size = Math.min(v.getWidth(), v.getHeight());
            float radiusPx = size * 0.5f;

            v.setOutlineProvider(SHORTCUT_OVAL_OUTLINE);
            v.setClipToOutline(true);
            v.invalidateOutline();

            try {
                Method m = View.class.getMethod("setWindowBlurAutoClipToOutline", boolean.class);
                m.invoke(v, true);
            } catch (Throwable ignored) {}

            if (sDelegatorCls != null) {
                setForceRecording(v, true);

                List<CapturedCall> calls;
                synchronized (CAPTURED_GLASS_CALLS) {
                    calls = new ArrayList<>(CAPTURED_GLASS_CALLS.values());
                }
                for (CapturedCall c : calls) {
                    try {
                        Object[] cloned = c.args.clone();
                        cloned[c.viewArgIdx] = v;
                        c.method.setAccessible(true);
                        c.method.invoke(c.receiver, cloned);
                    } catch (Throwable ignored) {}
                }

                for (Method m : sDelegatorCls.getDeclaredMethods()) {
                    String mn = m.getName();
                    Class<?>[] pts = m.getParameterTypes();
                    if ("setMaterialCornerRadius".equals(mn)
                            && pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                        m.setAccessible(true);
                        m.invoke(sDelegatorInstance, v, radiusPx);
                    } else if ("setLiquidGlassEffect".equals(mn)
                            && pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                        m.setAccessible(true);
                        m.invoke(sDelegatorInstance, v, GLASS_INTENSITY);
                    } else if ("setLiquidGlassRimLight".equals(mn)
                            && pts.length == 3 && View.class.isAssignableFrom(pts[0]) && pts[1] == int.class) {
                        m.setAccessible(true);
                        m.invoke(sDelegatorInstance, v, 1, RIM_INTENSITY);
                    }
                }

                setForceRecording(v, false);
            }

            v.invalidate();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": attach error on shortcut: " + t);
        } finally {
            sApplying.set(false);
        }
    }

    private static void registerShortcutView(final View v, final String label) {
        if (v == null) return;
        boolean added = SHORTCUT_VIEWS.add(v);
        if (added) {
            v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View view, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    if ((r - l) > 0 && (b - t) > 0 && view.getVisibility() == View.VISIBLE) {
                        attachNativeGlassToShortcut(view);
                    }
                }
            });
            XposedBridge.log(TAG + ": hooked shortcut view " + label);
        }
        attachNativeGlassToShortcut(v);
    }

    private static void syncFromQuickToolView(Object qtv) {
        if (qtv == null) return;
        String[] fields = {"leftShortcut", "rightShortcut"};
        for (String fn : fields) {
            try {
                Field f = findFieldUp(qtv.getClass(), fn);
                if (f != null) {
                    Object obj = f.get(qtv);
                    if (obj instanceof View) {
                        registerShortcutView((View) obj, fn);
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
        XposedBridge.log(TAG + ": hooked VivoMaterialBlurDelegator in " + tag);

        String[] methodsToCapture = {
                "setMaterial",
                "updateWidgetBlurCustomized",
                "setLiquidGlassEffect",
                "setLiquidGlassRimLight",
                "setLiquidGlassRimLightIfNeeded",
                "setMaterialAlpha"
        };

        for (final String mName : methodsToCapture) {
            try {
                XposedBridge.hookAllMethods(delCls, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sApplying.get())) return;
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

                        String key = mName;
                        if ("setMaterial".equals(mName) && param.args.length >= 3) {
                            key = mName + "_" + param.args[1] + "_" + param.args[2];
                        }

                        CAPTURED_GLASS_CALLS.put(key,
                                new CapturedCall(param.thisObject, (Method) mem, param.args.clone(), viewIdx));

                        List<View> targets;
                        synchronized (SHORTCUT_VIEWS) {
                            targets = new ArrayList<>(SHORTCUT_VIEWS);
                        }
                        for (View sv : targets) {
                            attachNativeGlassToShortcut(sv);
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
            XposedBridge.log(TAG + ": hooked QuickToolView in " + tag);
            String[] methods = {
                    "onFinishInflate",
                    "updateIconByInfo",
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
                            syncFromQuickToolView(param.thisObject);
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
