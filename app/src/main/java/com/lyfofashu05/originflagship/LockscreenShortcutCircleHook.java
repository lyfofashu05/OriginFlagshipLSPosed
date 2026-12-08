package com.lyfofashu05.originflagship;

import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import java.lang.reflect.Field;
import java.util.Collections;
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
    private static final int BLUR_RADIUS_PX = 42;   // same as HeadsUpPopupHook
    private static final int TINT_COLOR = 0x22FFFFFF; // subtle white tint over blur, tune later

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>()));
    private static final Map<View, View> FRAME_TO_SHORTCUT =
            Collections.synchronizedMap(new WeakHashMap<View, View>());
    private static final Map<View, Boolean> FRAME_REGISTERED =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, Drawable> FRAME_BLUR =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());

    private static final ViewOutlineProvider OVAL_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w > 0 && h > 0) outline.setOval(0, 0, w, h);
        }
    };

    private static int dpToPx(View v, float dp) {
        return Math.round(dp * v.getResources().getDisplayMetrics().density);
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

    // Native SurfaceFlinger blur, same path HeadsUpPopupHook uses. Returns null if unavailable.
    private static Drawable createBlurDrawable(View frame) {
        try {
            Object vri = XposedHelpers.callMethod(frame, "getViewRootImpl");
            if (vri == null) return null;
            Object dr = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
            if (!(dr instanceof Drawable)) return null;
            Drawable d = (Drawable) dr;

            try { XposedHelpers.callMethod(d, "setBlurRadius", BLUR_RADIUS_PX); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(d, "setColor", TINT_COLOR); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(d, "enableDrawFallbackColor", false); } catch (Throwable ignored) {}

            float radius = dpToPx(frame, CIRCLE_DP) * 0.5f;
            try { XposedHelpers.callMethod(d, "setCornerRadius", radius); }
            catch (Throwable ignored) {
                try { XposedHelpers.callMethod(d, "setCornerRadius", Math.round(radius)); } catch (Throwable ignored2) {}
            }

            d.setVisible(true, false);
            return d;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": blur drawable err: " + t);
            return null;
        }
    }

    private static void ensureBlurBackground(View frame) {
        if (frame.getWidth() <= 0 || frame.getHeight() <= 0) return;
        Drawable current = frame.getBackground();
        Drawable ours = FRAME_BLUR.get(frame);
        if (ours != null && current == ours) return;

        Drawable blur = createBlurDrawable(frame);
        if (blur == null) return;
        frame.setBackground(blur);
        FRAME_BLUR.put(frame, blur);
        XposedBridge.log(TAG + ": blur background set on frame " + frame.getWidth() + "x" + frame.getHeight());
    }

    private static void alignFrame(View frame, View shortcut) {
        if (frame == null) return;

        int targetPx = dpToPx(frame, CIRCLE_DP);
        ViewGroup.LayoutParams lp = frame.getLayoutParams();
        if (lp != null && (lp.width != targetPx || lp.height != targetPx)) {
            lp.width = targetPx;
            lp.height = targetPx;
            frame.setLayoutParams(lp);
        }

        if (shortcut != null) {
            if (frame.getVisibility() != shortcut.getVisibility()) {
                frame.setVisibility(shortcut.getVisibility());
            }
            int fw = frame.getWidth();
            int fh = frame.getHeight();
            if (shortcut.getWidth() > 0 && shortcut.getHeight() > 0 && fw > 0 && fh > 0) {
                float scCx = shortcut.getLeft() + shortcut.getWidth() * 0.5f;
                float scCy = shortcut.getTop() + shortcut.getHeight() * 0.5f;
                float frCx = frame.getLeft() + fw * 0.5f;
                float frCy = frame.getTop() + fh * 0.5f;
                frame.setTranslationX(scCx - frCx);
                frame.setTranslationY(scCy - frCy);
            }
            frame.setAlpha(shortcut.getAlpha());
        }

        frame.setOutlineProvider(OVAL_OUTLINE);
        frame.setClipToOutline(true);
        frame.invalidateOutline();
    }

    private static void syncFrame(View frame) {
        alignFrame(frame, FRAME_TO_SHORTCUT.get(frame));
        ensureBlurBackground(frame);
    }

    private static void registerFrame(final View frame, View shortcut) {
        if (frame == null) return;
        if (shortcut != null) FRAME_TO_SHORTCUT.put(frame, shortcut);

        if (FRAME_REGISTERED.put(frame, Boolean.TRUE) == null) {
            View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    syncFrame(frame);
                }
            };
            frame.addOnLayoutChangeListener(listener);
            if (shortcut != null) shortcut.addOnLayoutChangeListener(listener);
            XposedBridge.log(TAG + ": hooked frame");
        }
        syncFrame(frame);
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

        registerFrame(frameLeft, leftShortcut);
        registerFrame(frameRight, rightShortcut);
    }

    private static void patchPluginClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls == null) return;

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
