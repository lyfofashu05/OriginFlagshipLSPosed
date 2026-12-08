package com.lyfofashu05.originflagship;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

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
    private static final float RIM_DP = 1.2f;
    private static final int BLUR_RADIUS_PX = 42;     // same as HeadsUpPopupHook
    private static final int TINT_COLOR = 0x26FFFFFF; // subtle white over blur, tune later
    private static final int RIM_COLOR = 0x66FFFFFF;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>()));
    private static final Map<View, Drawable> APPLIED =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());
    private static final Map<View, Boolean> LISTENED =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());

    private static int dp(View v, float dp) {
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

    // Real SurfaceFlinger blur, same API HeadsUpPopupHook uses. Null if unavailable.
    private static Drawable createBlurDrawable(View v, float cornerPx) {
        try {
            Object vri = XposedHelpers.callMethod(v, "getViewRootImpl");
            if (vri == null) return null;
            Object dr = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
            if (!(dr instanceof Drawable)) return null;
            Drawable d = (Drawable) dr;

            try { XposedHelpers.callMethod(d, "setBlurRadius", BLUR_RADIUS_PX); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(d, "setColor", TINT_COLOR); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(d, "enableDrawFallbackColor", false); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(d, "setCornerRadius", cornerPx); }
            catch (Throwable ignored) {
                try { XposedHelpers.callMethod(d, "setCornerRadius", Math.round(cornerPx)); } catch (Throwable ignored2) {}
            }

            d.setVisible(true, false);
            return d;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": blur drawable err: " + t);
            return null;
        }
    }

    // Puts a 42dp circle as the shortcut's OWN background, centered in its existing bounds.
    // View size, padding, icon and touch area are not touched.
    private static void applyShortcutGlass(View sc) {
        if (sc == null) return;
        int w = sc.getWidth();
        int h = sc.getHeight();
        if (w <= 0 || h <= 0) return;

        Drawable current = sc.getBackground();
        if (current != null && current == APPLIED.get(sc)) return;

        int circle = dp(sc, CIRCLE_DP);
        float radius = circle * 0.5f;

        Drawable blur = createBlurDrawable(sc, radius);
        if (blur == null) return;

        GradientDrawable rim = new GradientDrawable();
        rim.setShape(GradientDrawable.OVAL);
        rim.setColor(0x00000000);
        rim.setStroke(Math.max(1, dp(sc, RIM_DP)), RIM_COLOR);

        LayerDrawable layer = new LayerDrawable(new Drawable[]{blur, rim});

        int insetX = Math.max(0, (w - circle) / 2);
        int insetY = Math.max(0, (h - circle) / 2);
        InsetDrawable inset = new InsetDrawable(layer, insetX, insetY, insetX, insetY);

        sc.setBackground(inset);
        APPLIED.put(sc, inset);
        XposedBridge.log(TAG + ": glass bg on shortcut " + w + "x" + h + " circle=" + circle);
    }

    private static void listenShortcut(final View sc) {
        if (sc == null) return;
        if (LISTENED.put(sc, Boolean.TRUE) != null) return;
        sc.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                applyShortcutGlass(v);
            }
        });
    }

    private static void syncShortcuts(Object qtv) {
        if (qtv == null) return;
        Class<?> cls = qtv.getClass();
        View left = null, right = null;
        try {
            Field f = findFieldUp(cls, "leftShortcut");
            if (f != null && f.get(qtv) instanceof View) left = (View) f.get(qtv);
        } catch (Throwable ignored) {}
        try {
            Field f = findFieldUp(cls, "rightShortcut");
            if (f != null && f.get(qtv) instanceof View) right = (View) f.get(qtv);
        } catch (Throwable ignored) {}

        listenShortcut(left);
        listenShortcut(right);
        applyShortcutGlass(left);
        applyShortcutGlass(right);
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
                        syncShortcuts(param.thisObject);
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
