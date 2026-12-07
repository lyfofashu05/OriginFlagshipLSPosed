package com.lyfofashu05.originflagship;

import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";

    // Pure light, tint-free AGSL glass sheen (runs on top of Vivo's real-time backdrop blur)
    private static final String AGSL_LIGHT_GLASS =
            "uniform float4 uRect;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    // Neutral light glass reflection (no color tint)\n" +
            "    float topSheen = smoothstep(0.55, 0.0, uv.y) * 0.14;\n" +
            "    float diagSheen = smoothstep(0.68, 0.0, uv.x * 0.5 + uv.y * 0.8) * 0.07;\n" +
            "    float bottomLift = smoothstep(0.82, 1.0, uv.y) * 0.04;\n" +
            "\n" +
            "    float alpha = clamp(0.10 + topSheen + diagSheen + bottomLift, 0.0, 0.32);\n" +
            "    half3 rgb = half3(1.0, 1.0, 1.0) * half(alpha);\n" +
            "    return half4(rgb, half(alpha));\n" +
            "}\n";

    private static RuntimeShader sShader;
    private static Field sAnimatorPaintField;
    private static Field sBlurVisibleField;

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(AGSL_LIGHT_GLASS);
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

    private static Method findMethodUp(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static void applyAgslToAnimatorPaint(Object animator) {
        if (animator == null || sAnimatorPaintField == null) return;
        RuntimeShader shader = getShader();
        if (shader == null) return;

        try {
            Object pObj = sAnimatorPaintField.get(animator);
            if (!(pObj instanceof Paint)) return;
            Paint p = (Paint) pObj;
            if (p.getStyle() == Paint.Style.STROKE) return;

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

            shader.setFloatUniform("uRect", l, t, r, b);
            if (p.getShader() != shader) {
                p.setShader(shader);
            }
            p.setColor(Color.WHITE);
            p.setAlpha(255);
        } catch (Throwable ignored) {}
    }

    private static void forceEnableIslandBlurFlags(ClassLoader cl) {
        try {
            Class<?> configs = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimConfigsCommon", cl);
            try { XposedHelpers.setStaticBooleanField(configs, "SUPPORT_REAL_TIME_BLUR", true); } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticBooleanField(configs, "DEBUG_ENABLE_ISLAND_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            try { XposedHelpers.setStaticBooleanField(animCls, "DEBUG_USE_G2_CORNER_FOR_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        try {
            Class<?> utils = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimationConfigUtils", cl);
            XposedBridge.hookAllMethods(utils, "isRealtimeBlurSwitchEnable", XC_MethodReplacement.returnConstant(true));
            XposedBridge.hookAllMethods(utils, "isSupportRealtimeBlurSwitch", XC_MethodReplacement.returnConstant(true));
            XposedBridge.hookAllMethods(utils, "supportRealtimeBlurSwitch", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}

        try {
            Class<?> container = XposedHelpers.findClass("com.vivo.island.view.DynamicCapsuleContainer", cl);
            XposedBridge.hookAllMethods(container, "needUseBlurScene", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": true AGSL + clear material blur install in " + lpparam.processName);

        forceEnableIslandBlurFlags(cl);

        // 1. Strip Vivo's 0.9f black mask ONLY on DynamicCapsuleContainer.setMaterialCustomized(...)
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null) return;
                    String cn = param.thisObject.getClass().getName();
                    if (!cn.contains("DynamicCapsuleContainer")) return;

                    // Signature: (float radius, float f2, int color1, float alpha1, int i2, int color2, float alpha2, int i3, float f4, int i4)
                    if (param.args.length >= 4) {
                        if (param.args[0] instanceof Float) {
                            param.args[0] = 0.35f; // clean backdrop blur radius
                        }
                        if (param.args[3] instanceof Float) {
                            param.args[3] = 0.0f;  // remove 0.9f solid black mask
                        }
                    }
                    if (param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;      // remove secondary mask
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook setMaterialCustomized err: " + t);
        }

        // 2. ContainerAnimatorCommon: promote collapsed -> blur active, inject AGSL on mPaint, keep stock rims
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            sAnimatorPaintField = findFieldUp(animCls, "mPaint");
            sBlurVisibleField = findFieldUp(animCls, "mBlurVisible");

            Method uba = findMethodUp(animCls, "updateBlurAppearance", boolean.class);
            if (uba != null) {
                XposedBridge.hookMethod(uba, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args.length > 0 && param.args[0] instanceof Boolean) {
                            boolean req = (Boolean) param.args[0];
                            if (!req) {
                                // Promote collapsed state to real-time blur material
                                if (sBlurVisibleField != null && param.thisObject != null) {
                                    try { sBlurVisibleField.setBoolean(param.thisObject, false); } catch (Throwable ignored) {}
                                }
                                param.args[0] = true;
                            }
                        }
                    }
                });
            }

            // Return full-alpha white so mPaint.setColor(...) doesn't zero out our AGSL RuntimeShader
            XposedBridge.hookAllMethods(animCls, "getPaintColor", XC_MethodReplacement.returnConstant(Color.WHITE));

            XC_MethodHook paintHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    applyAgslToAnimatorPaint(param.thisObject);
                }
            };
            XposedBridge.hookAllMethods(animCls, "drawBounds", paintHook);
            XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", paintHook);

            XposedBridge.log(TAG + ": hooked setMaterialCustomized + updateBlurAppearance + AGSL mPaint");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon err: " + t);
        }
    }
}
