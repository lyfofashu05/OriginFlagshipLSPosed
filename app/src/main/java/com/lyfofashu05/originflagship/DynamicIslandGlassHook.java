package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.Log;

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

    // Pure light AGSL glass (no tint) — only light specular sheen & soft glass translucency
    private static final String AGSL_LIGHT_GLASS_NO_TINT =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    // Neutral light glass sheen without any color tint\n" +
            "    float topHighlight = smoothstep(0.55, 0.0, uv.y) * 0.16;\n" +
            "    float diagSheen = smoothstep(0.65, 0.0, uv.x * 0.5 + uv.y * 0.8) * 0.08;\n" +
            "    float bottomLift = smoothstep(0.80, 1.0, uv.y) * 0.04;\n" +
            "\n" +
            "    float sheen = clamp(topHighlight + diagSheen + bottomLift, 0.0, 0.28);\n" +
            "    float alpha = clamp(0.22 + sheen * 0.65, 0.0, 0.42);\n" +
            "\n" +
            "    // Neutral white-ish light reflection (no color tint)\n" +
            "    half3 lightGlass = half3(1.0, 1.0, 1.0) * half(alpha);\n" +
            "    return half4(lightGlass, half(alpha));\n" +
            "}\n";

    private static volatile boolean sBlurActive = false;

    private static Method sConfigGetInstance;
    private static Field sConfigSInstance;
    private static Method sConfigBlurSwitch;
    private static Method sConfigLowPower;
    private static Field sAnimatorPaintField;
    private static Field sBlurVisibleField;
    private static RuntimeShader sLightShader;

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

    private static RuntimeShader getLightShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sLightShader == null) {
            try {
                sLightShader = new RuntimeShader(AGSL_LIGHT_GLASS_NO_TINT);
            } catch (Throwable t) {
                Log.d(TAG, "RuntimeShader err: " + t);
            }
        }
        return sLightShader;
    }

    private static void applyLightAgslToAnimatorPaint(Object animator) {
        if (animator == null || sAnimatorPaintField == null) return;
        RuntimeShader shader = getLightShader();
        if (shader == null) return;

        try {
            Object pObj = sAnimatorPaintField.get(animator);
            if (!(pObj instanceof Paint)) return;
            Paint p = (Paint) pObj;
            // Never touch stroke/rim paints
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

            float radius = 48f;
            try {
                Object radObj = XposedHelpers.getObjectField(animator, "mExpandedRadius");
                if (radObj instanceof Number && ((Number) radObj).floatValue() > 0f) {
                    radius = ((Number) radObj).floatValue();
                }
            } catch (Throwable ignored) {}

            shader.setFloatUniform("uRect", l, t, r, b);
            shader.setFloatUniform("uRadius", Math.max(12f, radius));

            Shader prev = p.getShader();
            if (prev != shader) {
                p.setShader(shader);
            }
            p.setColor(Color.WHITE);
            p.setAlpha(255);
        } catch (Throwable t) {
            Log.d(TAG, "applyLightAgslToAnimatorPaint err: " + t);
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
        XposedBridge.log(TAG + ": install clean light AGSL in " + lpparam.processName);

        forceEnableIslandBlurFlags(cl);

        Class<?> animCls;
        try {
            animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon missing: " + t);
            return;
        }

        sAnimatorPaintField = findFieldUp(animCls, "mPaint");
        sBlurVisibleField = findFieldUp(animCls, "mBlurVisible");

        try {
            Class<?> configUtils = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimationConfigUtils", cl);
            sConfigGetInstance = findMethodUp(configUtils, "getInstance", Context.class);
            sConfigSInstance = findFieldUp(configUtils, "sInstance");
            sConfigBlurSwitch = findMethodUp(configUtils, "isRealtimeBlurSwitchEnable");
            sConfigLowPower = findMethodUp(configUtils, "isLowPowerModeOn");
        } catch (Throwable ignored) {}

        // 1. LiquidVivo style: promote collapsed state (false) -> blur/material path (true)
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
                            applyLightAgslToAnimatorPaint(param.thisObject);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook updateBlurAppearance err: " + t);
        }

        // 2. Transparent base color while active so solid black fill doesn't block blur/AGSL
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

        // 3. Keep light AGSL shader updated on bounds/draw updates without touching rims or children
        XC_MethodHook syncPaintHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (sBlurActive) {
                    applyLightAgslToAnimatorPaint(param.thisObject);
                }
            }
        };
        try { XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", syncPaintHook); } catch (Throwable ignored) {}
        try { XposedBridge.hookAllMethods(animCls, "drawBounds", syncPaintHook); } catch (Throwable ignored) {}

        XposedBridge.log(TAG + ": installed clean light AGSL (no tint, no statusbar alpha)");
    }
}
