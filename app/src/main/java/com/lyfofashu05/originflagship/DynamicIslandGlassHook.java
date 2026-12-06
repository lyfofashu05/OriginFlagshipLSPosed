package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.util.Log;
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

    // AGSL Liquid Glass shader (preserves stock outer stroke/rims)
    private static final String AGSL_LIQUID_GLASS =
            "uniform shader uContent;\n" +
            "uniform float2 uRes;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    half4 src = uContent.eval(fragCoord);\n" +
            "    float2 sz = max(uRes, float2(1.0));\n" +
            "    float2 uv = clamp(fragCoord / sz, 0.0, 1.0);\n" +
            "\n" +
            "    // Specular sheen + smoked glass tint\n" +
            "    float topHighlight = smoothstep(0.58, 0.0, uv.y) * 0.16;\n" +
            "    float diagSheen = smoothstep(0.68, 0.0, uv.x * 0.5 + uv.y * 0.8) * 0.08;\n" +
            "    float bottomLift = smoothstep(0.80, 1.0, uv.y) * 0.05;\n" +
            "\n" +
            "    half3 glassTint = half3(0.07, 0.09, 0.13);\n" +
            "    half sheen = half(topHighlight + diagSheen + bottomLift);\n" +
            "\n" +
            "    half3 outRgb = mix(src.rgb, glassTint, half(0.30)) + half3(sheen) * src.a;\n" +
            "    return half4(outRgb, src.a);\n" +
            "}\n";

    private static volatile boolean sBlurActive = false;

    private static Method sConfigGetInstance;
    private static Field sConfigSInstance;
    private static Method sConfigBlurSwitch;
    private static Method sConfigLowPower;
    private static Field sAnimatorContainerField;
    private static Field sAnimatorPaintField;
    private static Field sBlurVisibleField;
    private static RuntimeShader sAgslShader;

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

    private static Context currentPluginContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method m = at.getMethod("currentApplication");
            Object app = m.invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean systemBlurAvailable() {
        try {
            Object inst = null;
            if (sConfigSInstance != null) inst = sConfigSInstance.get(null);
            if (inst == null && sConfigGetInstance != null) {
                Context ctx = currentPluginContext();
                if (ctx != null) inst = sConfigGetInstance.invoke(null, ctx);
            }
            if (inst == null) return true;

            boolean switchOn = true;
            if (sConfigBlurSwitch != null) {
                Object r = sConfigBlurSwitch.invoke(inst);
                if (r instanceof Boolean) switchOn = (Boolean) r;
            }
            boolean lowPower = false;
            if (sConfigLowPower != null) {
                Object lp = sConfigLowPower.invoke(inst);
                if (lp instanceof Boolean) lowPower = (Boolean) lp;
            }
            return switchOn && !lowPower;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void applyAgslAndClearSolidFill(Object animator) {
        if (animator == null) return;
        try {
            if (sAnimatorPaintField != null) {
                Object pObj = sAnimatorPaintField.get(animator);
                if (pObj instanceof Paint) {
                    Paint p = (Paint) pObj;
                    if (p.getStyle() != Paint.Style.STROKE) {
                        p.setColor(Color.TRANSPARENT);
                        p.setAlpha(0);
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (sAnimatorContainerField == null) return;

        try {
            Object cObj = sAnimatorContainerField.get(animator);
            if (!(cObj instanceof View)) return;
            View container = (View) cObj;
            int w = container.getWidth();
            int h = container.getHeight();
            if (w <= 0 || h <= 0) return;

            if (sAgslShader == null) {
                sAgslShader = new RuntimeShader(AGSL_LIQUID_GLASS);
            }
            sAgslShader.setFloatUniform("uRes", (float) w, (float) h);
            container.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sAgslShader, "uContent"));
        } catch (Throwable t) {
            Log.d(TAG, "AGSL apply err: " + t);
        }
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
        XposedBridge.log(TAG + ": LiquidVivo AGSL install in " + lpparam.processName);

        forceEnableIslandBlurFlags(cl);

        Class<?> animCls;
        try {
            animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon missing: " + t);
            return;
        }

        sAnimatorContainerField = findFieldUp(animCls, "mContainer");
        sAnimatorPaintField = findFieldUp(animCls, "mPaint");
        sBlurVisibleField = findFieldUp(animCls, "mBlurVisible");

        try {
            Class<?> configUtils = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimationConfigUtils", cl);
            sConfigGetInstance = findMethodUp(configUtils, "getInstance", Context.class);
            sConfigSInstance = findFieldUp(configUtils, "sInstance");
            sConfigBlurSwitch = findMethodUp(configUtils, "isRealtimeBlurSwitchEnable");
            sConfigLowPower = findMethodUp(configUtils, "isLowPowerModeOn");
        } catch (Throwable ignored) {}

        // 1. Promote collapsed state (false) -> blur/material path (true) like LiquidVivo
        try {
            Method uba = findMethodUp(animCls, "updateBlurAppearance", boolean.class);
            if (uba != null) {
                XposedBridge.hookMethod(uba, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args.length == 0 || !(param.args[0] instanceof Boolean)) return;
                        boolean requested = (Boolean) param.args[0];
                        boolean effective = requested;
                        if (!requested && systemBlurAvailable()) {
                            effective = true;
                            if (sBlurVisibleField != null && param.thisObject != null) {
                                try { sBlurVisibleField.setBoolean(param.thisObject, false); } catch (Throwable ignored) {}
                            }
                        }
                        sBlurActive = effective;
                        if (effective != requested) {
                            param.args[0] = effective;
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (sBlurActive) {
                            applyAgslAndClearSolidFill(param.thisObject);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook updateBlurAppearance err: " + t);
        }

        // 2. Transparent fill color while active so solid black doesn't hide blur/AGSL
        try {
            Method getColor = findMethodUp(animCls, "getPaintColor");
            if (getColor != null) {
                XposedBridge.hookMethod(getColor, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (sBlurActive) {
                            param.setResult(Color.TRANSPARENT);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook getPaintColor err: " + t);
        }

        // 3. Keep AGSL shader & fill synced on bounds updates
        try {
            XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (sBlurActive) {
                        applyAgslAndClearSolidFill(param.thisObject);
                    }
                }
            });
        } catch (Throwable ignored) {}

        XposedBridge.log(TAG + ": installed with forced blur flags + AGSL");
    }
}
