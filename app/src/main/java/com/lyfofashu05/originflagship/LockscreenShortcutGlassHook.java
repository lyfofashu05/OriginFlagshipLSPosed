package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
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
    private static final float CIRCLE_DP = 48f;
    private static final float ICON_RATIO = 0.82f;
    private static final float INWARD_MARGIN_DP = 10f;
    private static final float BOTTOM_MARGIN_DP = 18f;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> CONFIGURED_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> BOUND_LISTENERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);

    private static int dpToPx(View v, float dp) {
        float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3.0f;
        return Math.round(dp * density);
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

    private static View getFieldView(Object obj, String fieldName) {
        try {
            Field f = findFieldUp(obj.getClass(), fieldName);
            if (f != null) {
                Object val = f.get(obj);
                if (val instanceof View) return (View) val;
            }
        } catch (Throwable ignored) {}
        return null;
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

    private static void applyRealtimeBlurToFrame(View frame) {
        if (frame == null) return;
        float radiusPx = dpToPx(frame, CIRCLE_DP) * 0.5f;

        frame.setVisibility(View.VISIBLE);
        frame.setOutlineProvider(FULL_OVAL_OUTLINE);
        frame.setClipToOutline(true);

        // Subtle translucent base drawable so SpaceSystem v2 layer compositor attaches cleanly
        if (!(frame.getBackground() instanceof GradientDrawable)) {
            GradientDrawable disc = new GradientDrawable();
            disc.setShape(GradientDrawable.OVAL);
            disc.setColor(0x18FFFFFF);
            frame.setBackground(disc);
        }

        try {
            Method m = View.class.getMethod("setWindowBlurAutoClipToOutline", boolean.class);
            m.invoke(frame, true);
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("enableMaterialClipWhenBlend", boolean.class);
            m.invoke(frame, true);
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("setMaterialCornerRadius", float.class);
            m.invoke(frame, radiusPx);
        } catch (Throwable ignored) {}

        // Native Vivo material preset + custom widget-grade realtime blur on the background frame View
        try {
            Method m = View.class.getMethod("setMaterial", int.class, int.class);
            m.invoke(frame, 1, 1);
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("setMaterialCustomized",
                    float.class, float.class, int.class, float.class, int.class,
                    int.class, float.class, int.class, float.class, int.class);
            m.invoke(frame, 0.42f, 45.0f, 0xFFFFFFFF, 0.08f, 0, 0xFF000000, 0.0f, 0, 1.0f, 0);
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("setMaterialForceUpdateBg", boolean.class);
            m.invoke(frame, true);
        } catch (Throwable ignored) {}

        frame.invalidateOutline();
        frame.invalidate();
    }

    private static void configureDiscLayout(View v, boolean isLeft) {
        if (v == null) return;
        int sizePx = dpToPx(v, CIRCLE_DP);
        int inwardPx = dpToPx(v, INWARD_MARGIN_DP);
        int bottomPx = dpToPx(v, BOTTOM_MARGIN_DP);

        if (CONFIGURED_VIEWS.add(v)) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = sizePx;
                lp.height = sizePx;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.bottomMargin += bottomPx;
                    if (isLeft) {
                        mlp.setMarginStart(mlp.getMarginStart() + inwardPx);
                    } else {
                        mlp.setMarginEnd(mlp.getMarginEnd() + inwardPx);
                    }
                }
                v.setLayoutParams(lp);
            }
            v.setPadding(0, 0, 0, 0);
        }
    }

    private static void syncFrameWithIcon(final View frame, final View icon) {
        if (frame == null || icon == null) return;
        frame.setTranslationX(icon.getTranslationX());
        frame.setTranslationY(icon.getTranslationY());
        frame.setScaleX(icon.getScaleX());
        frame.setScaleY(icon.getScaleY());
        frame.setAlpha(icon.getAlpha());

        if (BOUND_LISTENERS.add(icon)) {
            icon.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (frame.getVisibility() != View.VISIBLE) {
                        frame.setVisibility(View.VISIBLE);
                    }
                    frame.setTranslationX(icon.getTranslationX());
                    frame.setTranslationY(icon.getTranslationY());
                    frame.setScaleX(icon.getScaleX());
                    frame.setScaleY(icon.getScaleY());
                    frame.setAlpha(icon.getAlpha());
                    return true;
                }
            });
        }
    }

    private static void setupQuickToolView(Object qtvObj) {
        if (!(qtvObj instanceof ViewGroup)) return;
        ViewGroup qtv = (ViewGroup) qtvObj;
        qtv.setClipChildren(false);
        qtv.setClipToPadding(false);

        final View frameLeft = getFieldView(qtv, "frameLeft");
        final View frameRight = getFieldView(qtv, "frameRight");
        final View leftIcon = getFieldView(qtv, "leftShortcut");
        final View rightIcon = getFieldView(qtv, "rightShortcut");

        if (frameLeft != null) {
            configureDiscLayout(frameLeft, true);
            applyRealtimeBlurToFrame(frameLeft);
        }
        if (frameRight != null) {
            configureDiscLayout(frameRight, false);
            applyRealtimeBlurToFrame(frameRight);
        }

        if (leftIcon != null) {
            configureDiscLayout(leftIcon, true);
            leftIcon.setBackground(null);
            syncFrameWithIcon(frameLeft, leftIcon);
            leftIcon.invalidate();
        }
        if (rightIcon != null) {
            configureDiscLayout(rightIcon, false);
            rightIcon.setBackground(null);
            syncFrameWithIcon(frameRight, rightIcon);
            rightIcon.invalidate();
        }

        qtv.postDelayed(new Runnable() {
            @Override
            public void run() {
                applyRealtimeBlurToFrame(frameLeft);
                applyRealtimeBlurToFrame(frameRight);
            }
        }, 250L);
    }

    private static void drawShortcutIconOnly(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        int sizePx = Math.min(w, h);
        float left = (w - sizePx) * 0.5f;
        float top = (h - sizePx) * 0.5f;

        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            if (d != null) {
                int save = canvas.save();
                canvas.translate(left, top);
                int iconSize = Math.round(sizePx * ICON_RATIO);
                int il = (sizePx - iconSize) / 2;
                int it = (sizePx - iconSize) / 2;
                d.setBounds(il, it, il + iconSize, it + iconSize);
                d.setColorFilter(WHITE_FILTER);
                d.setAlpha(255);
                d.draw(canvas);
                canvas.restoreToCount(save);
            }
        }
    }

    private static void patchClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls != null) {
            XposedBridge.log(TAG + ": hooked QuickToolView in " + tag);
            String[] methods = {
                    "onFinishInflate",
                    "updateIconByInfo",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateShortcutBackground",
                    "updateEditState",
                    "initToThemeEdit",
                    "onVisibilityChanged",
                    "onWindowFocusChanged",
                    "tryUpdateQuickToolViewVisible",
                    "updateQuickToolViewAnim"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            setupQuickToolView(param.thisObject);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            XposedBridge.log(TAG + ": hooked ShortcutIcon in " + tag);
            try {
                XposedBridge.hookAllMethods(iconCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            if (v.getParent() instanceof ViewGroup) {
                                ViewGroup p = (ViewGroup) v.getParent();
                                p.setClipChildren(false);
                                p.setClipToPadding(false);
                            }
                            drawShortcutIconOnly(v, (Canvas) param.args[0]);
                            param.setResult(null);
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

        patchClassLoader(lpparam.classLoader, pkg);

        if ("com.android.systemui".equals(pkg)) {
            XC_MethodHook clHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ClassLoader) {
                        patchClassLoader((ClassLoader) param.thisObject, "dynamicCL");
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
