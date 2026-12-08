package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutCircle";

    private static final Set<View> sHookedViews =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> sTargetShortcuts =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final ThreadLocal<Paint> sFillPaint = new ThreadLocal<>();
    private static final ThreadLocal<Paint> sRimPaint = new ThreadLocal<>();

    private static Paint getFillPaint(float cx, float cy, float radius) {
        Paint p = sFillPaint.get();
        if (p == null) {
            p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            sFillPaint.set(p);
        }
        Shader grad = new RadialGradient(
                cx, cy, Math.max(radius, 1f),
                new int[]{
                        Color.argb(46, 255, 255, 255),
                        Color.argb(24, 240, 245, 255),
                        Color.argb(12, 200, 215, 235)
                },
                new float[]{0.0f, 0.72f, 1.0f},
                Shader.TileMode.CLAMP
        );
        p.setShader(grad);
        return p;
    }

    private static Paint getRimPaint(float strokeWidth) {
        Paint p = sRimPaint.get();
        if (p == null) {
            p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            sRimPaint.set(p);
        }
        p.setStrokeWidth(Math.max(strokeWidth, 1.5f));
        p.setColor(Color.argb(115, 255, 255, 255));
        return p;
    }

    private static boolean isLockscreenShortcutView(View v) {
        if (v == null || !(v instanceof ImageView)) return false;
        if (sTargetShortcuts.contains(v)) return true;

        int w = v.getWidth();
        int h = v.getHeight();
        float density = v.getResources().getDisplayMetrics().density;
        int minPx = Math.round(36f * density);
        int maxPx = Math.round(92f * density);
        if (w < minPx || h < minPx || w > maxPx || h > maxPx) return false;
        if (Math.abs(w - h) > Math.round(10f * density)) return false;

        String clsName = v.getClass().getName().toLowerCase();
        String idName = "";
        try {
            if (v.getId() != View.NO_ID && v.getId() > 0) {
                idName = v.getResources().getResourceEntryName(v.getId()).toLowerCase();
            }
        } catch (Throwable ignored) {}

        boolean nameMatch = clsName.contains("keyguard")
                || clsName.contains("shortcut")
                || clsName.contains("aff快捷".replace("快捷", ""))
                || idName.contains("shortcut")
                || idName.contains("aff")
                || idName.contains("lockscreen")
                || idName.contains("keyguard");

        boolean parentMatch = false;
        ViewParent parent = v.getParent();
        int depth = 0;
        while (parent != null && depth < 5) {
            String pName = parent.getClass().getName().toLowerCase();
            if (pName.contains("keyguard") || pName.contains("lockscreen") || pName.contains("shortcut")) {
                parentMatch = true;
                break;
            }
            parent = parent.getParent();
            depth++;
        }

        if (nameMatch || parentMatch) {
            sTargetShortcuts.add(v);
            return true;
        }
        return false;
    }

    private static void ensureDrawHookOnView(View v) {
        if (v == null || !sHookedViews.add(v)) return;
        try {
            XposedHelpers.findAndHookMethod(
                    v.getClass(), "onDraw", Canvas.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            View target = (View) param.thisObject;
                            if (!isLockscreenShortcutView(target)) return;
                            Canvas canvas = (Canvas) param.args[0];
                            if (canvas == null) return;

                            float w = target.getWidth();
                            float h = target.getHeight();
                            float cx = w * 0.5f;
                            float cy = h * 0.5f;
                            float radius = Math.min(cx, cy) - 1.5f;
                            if (radius <= 4f) return;

                            if (target.getBackground() != null) {
                                target.setBackground(null);
                            }

                            float density = target.getResources().getDisplayMetrics().density;
                            canvas.drawCircle(cx, cy, radius, getFillPaint(cx, cy, radius));
                            canvas.drawCircle(cx, cy, radius - 0.5f, getRimPaint(1.1f * density));
                        }
                    });
        } catch (Throwable ignored) {}
    }

    private static void scanTreeForShortcuts(View root) {
        if (root == null) return;
        if (isLockscreenShortcutView(root)) {
            ensureDrawHookOnView(root);
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                scanTreeForShortcuts(vg.getChildAt(i));
            }
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!"com.android.systemui".equals(pkg) && !"com.vivo.systemuiplugin".equals(pkg)) {
            return;
        }

        XposedBridge.log(TAG + ": hooking lockscreen shortcuts in " + pkg + " (" + lpparam.processName + ")");

        try {
            XposedHelpers.findAndHookMethod(
                    ViewGroup.class, "onLayout",
                    boolean.class, int.class, int.class, int.class, int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;
                            ViewGroup vg = (ViewGroup) param.thisObject;
                            if (vg == null || vg.getChildCount() == 0) return;
                            String name = vg.getClass().getName().toLowerCase();
                            if (name.contains("keyguard") || name.contains("lockscreen") || name.contains("shortcut") || name.contains("bottom")) {
                                scanTreeForShortcuts(vg);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": layout hook err: " + t);
        }
    }
}
