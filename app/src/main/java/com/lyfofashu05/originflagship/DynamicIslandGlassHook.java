package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";
    private static final int BLUR_RADIUS_PX = 48;

    // Light, tint-free AGSL glass shader (neutral white specular sheen + soft glass translucency)
    private static final String AGSL_LIGHT_GLASS_NO_TINT =
            "uniform float4 uRect;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    float topSheen = smoothstep(0.55, 0.0, uv.y) * 0.16;\n" +
            "    float diagSheen = smoothstep(0.68, 0.0, uv.x * 0.5 + uv.y * 0.8) * 0.08;\n" +
            "    float bottomLift = smoothstep(0.80, 1.0, uv.y) * 0.05;\n" +
            "\n" +
            "    float sheen = clamp(topSheen + diagSheen + bottomLift, 0.0, 0.28);\n" +
            "    float alpha = clamp(0.22 + sheen * 0.65, 0.0, 0.42);\n" +
            "\n" +
            "    // Pure neutral light glass (zero color tint)\n" +
            "    half3 rgb = half3(1.0, 1.0, 1.0) * half(alpha);\n" +
            "    return half4(rgb, half(alpha));\n" +
            "}\n";

    private static RuntimeShader sShader;
    private static Field sAnimatorPaintField;
    private static Field sAnimatorContainerField;
    private static Field sCapsulePaintField;

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(AGSL_LIGHT_GLASS_NO_TINT);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sShader;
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

    private static Field findFirstFillPaintField(Class<?> cls) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == Paint.class) {
                    String n = f.getName().toLowerCase();
                    if (!n.contains("stroke") && !n.contains("shadow") && !n.contains("text")) {
                        f.setAccessible(true);
                        return f;
                    }
                }
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static void injectLightGlassPaint(Paint p, float l, float t, float r, float b) {
        if (p == null || p.getStyle() == Paint.Style.STROKE) return;
        RuntimeShader shader = getShader();
        if (shader == null) return;
        if (r <= l) { l = 0f; r = 1080f; }
        if (b <= t) { t = 0f; b = 120f; }
        shader.setFloatUniform("uRect", l, t, r, b);
        if (p.getShader() != shader) {
            p.setShader(shader);
        }
        p.setColor(Color.WHITE);
        p.setAlpha(255);
    }

    private static void ensureContainerBackdropBlur(Object animator) {
        if (animator == null || sAnimatorContainerField == null) return;
        try {
            Object cObj = sAnimatorContainerField.get(animator);
            if (cObj instanceof View) {
                View container = (View) cObj;
                Method m = View.class.getMethod("setBackgroundBlurRadius", int.class);
                m.invoke(container, BLUR_RADIUS_PX);
            }
        } catch (Throwable ignored) {}
    }

    private static void processAnimatorFill(Object animator) {
        if (animator == null) return;
        try {
            // Ensure stock rims remain enabled
            try { XposedHelpers.setBooleanField(animator, "DRAW_BOUND_STROKE", true); } catch (Throwable ignored) {}

            Paint p = null;
            if (sAnimatorPaintField != null) {
                Object pObj = sAnimatorPaintField.get(animator);
                if (pObj instanceof Paint) p = (Paint) pObj;
            }
            if (p == null) return;

            float l = 0f, t = 0f, r = 1080f, b = 120f;
            for (String mName : new String[]{"getSingleBounds", "getDualBound"}) {
                try {
                    Object bounds = XposedHelpers.callMethod(animator, mName);
                    if (bounds instanceof RectF && !((RectF) bounds).isEmpty()) {
                        RectF rf = (RectF) bounds;
                        l = rf.left; t = rf.top; r = rf.right; b = rf.bottom;
                        break;
                    } else if (bounds instanceof Rect && !((Rect) bounds).isEmpty()) {
                        Rect ri = (Rect) bounds;
                        l = ri.left; t = ri.top; r = ri.right; b = ri.bottom;
                        break;
                    }
                } catch (Throwable ignored) {}
            }

            injectLightGlassPaint(p, l, t, r, b);
            ensureContainerBackdropBlur(animator);
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": aggressive bg-only AGSL hook in " + lpparam.processName);

        // 1. ContainerAnimatorCommon: bypass solid bg fill across ALL states, keep stock mStrokePaint rims
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            sAnimatorPaintField = findFieldUp(animCls, "mPaint");
            sAnimatorContainerField = findFieldUp(animCls, "mContainer");

            // Return translucent white base instead of solid opaque black
            XposedBridge.hookAllMethods(animCls, "getPaintColor", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    param.setResult(0x38FFFFFF);
                }
            });

            XC_MethodHook beforeDrawHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    processAnimatorFill(param.thisObject);
                }
            };
            XposedBridge.hookAllMethods(animCls, "drawBounds", beforeDrawHook);
            XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", beforeDrawHook);
            XposedBridge.hookAllMethods(animCls, "updateVisibleAmountWithDualCap", beforeDrawHook);
            XposedBridge.hookAllMethods(animCls, "updateBlurAppearance", beforeDrawHook);
            XposedBridge.hookAllMethods(animCls, "notifyUIChanged", beforeDrawHook);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon hook err: " + t);
        }

        // 2. DynamicCapsule: also ensure its internal fill paint (if any) uses the exact same AGSL glass
        try {
            Class<?> capCls = XposedHelpers.findClass("com.vivo.island.widget.DynamicCapsule", cl);
            sCapsulePaintField = findFirstFillPaintField(capCls);

            XC_MethodHook capDrawHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sCapsulePaintField == null || param.thisObject == null) return;
                    try {
                        Object pObj = sCapsulePaintField.get(param.thisObject);
                        if (!(pObj instanceof Paint)) return;
                        Paint p = (Paint) pObj;

                        float l = 0f, t = 0f, r = 1080f, b = 120f;
                        Object rectObj = XposedHelpers.callMethod(param.thisObject, "getDisplayRect");
                        if (rectObj instanceof RectF && !((RectF) rectObj).isEmpty()) {
                            RectF rf = (RectF) rectObj;
                            l = rf.left; t = rf.top; r = rf.right; b = rf.bottom;
                        }
                        injectLightGlassPaint(p, l, t, r, b);
                    } catch (Throwable ignored) {}
                }
            };
            XposedBridge.hookAllMethods(capCls, "draw", capDrawHook);
            XposedBridge.hookAllMethods(capCls, "drawStickyPart", capDrawHook);
        } catch (Throwable ignored) {}

        // 3. SuperX capsule views (collapsed music/timer/live pills in statusbar)
        String[] pillViews = {
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleBaseView",
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleLinearLayout",
                "com.vivo.systemuiplugin.superx.statusbar.ProgressCapsule"
        };
        for (String clsName : pillViews) {
            try {
                Class<?> vCls = XposedHelpers.findClass(clsName, cl);
                final Field fBgPaint = findFieldUp(vCls, "mBgPaint");
                final Field fPaint = findFieldUp(vCls, "mPaint");
                XposedBridge.hookAllMethods(vCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        View v = (View) param.thisObject;
                        float r = v.getWidth();
                        float b = v.getHeight();
                        try {
                            if (fBgPaint != null) {
                                Object p = fBgPaint.get(v);
                                if (p instanceof Paint) injectLightGlassPaint((Paint) p, 0f, 0f, r, b);
                            }
                            if (fPaint != null) {
                                Object p = fPaint.get(v);
                                if (p instanceof Paint) injectLightGlassPaint((Paint) p, 0f, 0f, r, b);
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. RightIslandBean sub-capsule background color -> translucent light glass
        try {
            Class<?> rightBean = XposedHelpers.findClass("com.vivo.island.bean.RightIslandBean", cl);
            XposedBridge.hookAllMethods(rightBean, "setRightBgCapColor", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length > 0 && param.args[0] instanceof Integer) {
                        param.args[0] = 0x38FFFFFF;
                    }
                }
            });
        } catch (Throwable ignored) {}
    }
}
