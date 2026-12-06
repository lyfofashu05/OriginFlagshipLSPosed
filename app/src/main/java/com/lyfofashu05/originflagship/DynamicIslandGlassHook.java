package com.lyfofashu05.originflagship;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";

    // Glass appearance tuning
    private static final int GLASS_FILL_COLOR   = 0x5812141A; // translucent smoked glass
    private static final int GLASS_STROKE_COLOR = 0x3DFFFFFF; // subtle specular edge
    private static final int BLUR_RADIUS_PX     = 52;

    private static final String[] ISLAND_KEYWORDS = {
            "island", "capsule", "atomic", "dynamicisland", "livecapsule", "superisland"
    };

    private static final Set<View> sGlassApplied =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final ThreadLocal<Boolean> sInApply =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static boolean isTargetPkg(String pkg) {
        return "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.vivo.island".equals(pkg)
                || "com.vivo.atomicisland".equals(pkg);
    }

    private static boolean matchesIsland(String s) {
        if (s == null || s.isEmpty()) return false;
        String low = s.toLowerCase();
        for (String kw : ISLAND_KEYWORDS) {
            if (low.contains(kw)) return true;
        }
        return false;
    }

    private static boolean isIslandContainer(View v) {
        if (v == null) return false;
        // Check class name
        if (matchesIsland(v.getClass().getName())) return true;
        // Check resource entry name
        try {
            int id = v.getId();
            if (id != View.NO_ID && v.getResources() != null) {
                String name = v.getResources().getResourceEntryName(id);
                if (matchesIsland(name)) return true;
            }
        } catch (Throwable ignored) {}
        // Check direct parent class/id (only if this view actually has a solid background)
        if (v.getParent() instanceof View) {
            View p = (View) v.getParent();
            if (matchesIsland(p.getClass().getName())) {
                Drawable bg = v.getBackground();
                if (bg instanceof ColorDrawable || bg instanceof GradientDrawable) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void applyGlass(View v) {
        if (v == null || Boolean.TRUE.equals(sInApply.get())) return;
        Drawable cur = v.getBackground();
        if (cur == null) return;

        sInApply.set(Boolean.TRUE);
        try {
            float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3f;
            float radius = 28f * density;

            // Preserve original corner radius if it's already a GradientDrawable
            if (cur instanceof GradientDrawable) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        float r = ((GradientDrawable) cur).getCornerRadius();
                        if (r > 0f) radius = r;
                    }
                } catch (Throwable ignored) {}
            } else if (v.getHeight() > 0) {
                radius = Math.min(v.getHeight() / 2f, 36f * density);
            }

            GradientDrawable glass = new GradientDrawable();
            glass.setShape(GradientDrawable.RECTANGLE);
            glass.setCornerRadius(radius);
            glass.setColor(GLASS_FILL_COLOR);
            glass.setStroke(Math.max(1, Math.round(0.8f * density)), GLASS_STROKE_COLOR);

            v.setBackground(glass);
            v.setClipToOutline(true);

            // Enable native/Vivo background blur on the view if supported
            try {
                Method m = View.class.getMethod("setBackgroundBlurRadius", int.class);
                m.invoke(v, BLUR_RADIUS_PX);
            } catch (Throwable ignored) {}

            if (sGlassApplied.add(v)) {
                String resName = "no_id";
                try {
                    if (v.getId() != View.NO_ID) resName = v.getResources().getResourceEntryName(v.getId());
                } catch (Throwable ignored) {}
                Log.i(TAG, "Applied glass to " + v.getClass().getSimpleName() + " (" + resName + ")");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": applyGlass err: " + t);
        } finally {
            sInApply.set(Boolean.FALSE);
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !isTargetPkg(lpparam.packageName)) return;

        XposedBridge.log(TAG + ": loaded in " + lpparam.packageName);

        // 1. Hook View.setBackground / setBackgroundColor to glassify island backgrounds only
        XC_MethodHook bgHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(sInApply.get())) return;
                if (!(param.thisObject instanceof View)) return;
                View v = (View) param.thisObject;
                if (isIslandContainer(v)) {
                    applyGlass(v);
                }
            }
        };

        try { XposedHelpers.findAndHookMethod(View.class, "setBackground", Drawable.class, bgHook); } catch (Throwable ignored) {}
        try { XposedHelpers.findAndHookMethod(View.class, "setBackgroundColor", int.class, bgHook); } catch (Throwable ignored) {}
        try { XposedHelpers.findAndHookMethod(View.class, "setBackgroundResource", int.class, bgHook); } catch (Throwable ignored) {}

        // 2. Catch already-inflated island views when attached to window
        try {
            XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    if (isIslandContainer(v)) {
                        applyGlass(v);
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 3. Enable behind-blur on overlay island windows (Android 12+)
        try {
            XposedHelpers.findAndHookMethod(
                    "android.view.WindowManagerImpl",
                    lpparam.classLoader,
                    "addView",
                    View.class,
                    ViewGroup.LayoutParams.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!(param.args[0] instanceof View)) return;
                            if (!(param.args[1] instanceof WindowManager.LayoutParams)) return;
                            View root = (View) param.args[0];
                            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) param.args[1];
                            String title = lp.getTitle() != null ? lp.getTitle().toString() : "";
                            if (matchesIsland(title) || matchesIsland(root.getClass().getName())) {
                                lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    lp.setBlurBehindRadius(BLUR_RADIUS_PX);
                                }
                                XposedBridge.log(TAG + ": enabled window blur on " + title);
                            }
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }
}
