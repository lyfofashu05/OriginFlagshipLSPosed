package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.util.Log;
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
            "    // Liquid glass specular highlight & subtle smoked refraction tint\n" +
            "    float topHighlight = smoothstep(0.55, 0.0, uv.y) * 0.14;\n" +
            "    float diagSheen = smoothstep(0.65, 0.0, uv.x * 0.5 + uv.y * 0.8) * 0.07;\n" +
            "    float bottomLift = smoothstep(0.80, 1.0, uv.y) * 0.04;\n" +
            "\n" +
            "    half3 glassTint = half3(0.08, 0.10, 0.14);\n" +
            "    half sheen = half(topHighlight + diagSheen + bottomLift);\n" +
            "\n" +
            "    half3 outRgb = mix(src.rgb, glassTint, half(0.28)) + half3(sheen) * src.a;\n" +
            "    return half4(outRgb, src.a);\n" +
            "}\n";

    private static volatile boolean sBlurActive = false;
    private static boolean sFlagsOk = false;

    private static Method sConfigGetInstance;
    private static Field sConfigSInstance;
    private static Method sConfigBlurSwitch;
    private static Method sConfigLowPower;
    private static Field sAnimatorContainerField;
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
            if (sConfigSInstance != null) {
                inst = sConfigSInstance.get(null);
            }
            if (inst == null && sConfigGetInstance != null) {
                Context ctx = currentPluginContext();
                if (ctx != null) {
                    inst = sConfigGetInstance.invoke(null, ctx);
                }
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

    private static void applyAgslEffectToContainer(View container) {
        if (container == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        try {
            int w = container.getWidth();
            int h = container.getHeight();
            if (w <= 0 || h <= 0) return;

            if (sAgslShader == null) {
                sAgslShader = new RuntimeShader(AGSL_LIQUID_GLASS);
            }
            sAgslShader.setFloatUniform("uRes", (float) w, (float) h);
            RenderEffect agslEffect = RenderEffect.createRuntimeShaderEffect(sAgslShader, "uContent");
            container.setRenderEffect(agslEffect);
        } catch (Throwable t) {
            Log.d(TAG, "AGSL container effect err: " + t);
        }
    }

    private static void clearAgslEffectFromContainer(View container) {
        if (container == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                container.setRenderEffect(null);
            } catch (Throwable ignored) {}
        }
    }

    private static void resolveRefs(ClassLoader cl) {
        Class<?> configs = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimConfigsCommon", cl);
        boolean support = false;
        boolean debugOn = false;
        try { support = configs.getField("SUPPORT_REAL_TIME_BLUR").getBoolean(null); } catch (Throwable ignored) {}
        try { debugOn = configs.getField("DEBUG_ENABLE_ISLAND_BLUR").getBoolean(null); } catch (Throwable ignored) {}
        sFlagsOk = support && debugOn;

        Class<?> configUtils = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimationConfigUtils", cl);
        sConfigGetInstance = findMethodUp(configUtils, "getInstance", Context.class);
        sConfigSInstance = findFieldUp(configUtils, "sInstance");
        sConfigBlurSwitch = findMethodUp(configUtils, "isRealtimeBlurSwitchEnable");
        sConfigLowPower = findMethodUp(configUtils, "isLowPowerModeOn");

        Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
        sAnimatorContainerField = findFieldUp(animCls, "mContainer");
        sBlurVisibleField = findFieldUp(animCls, "mBlurVisible");
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": LiquidVivo AGSL controller install in " + lpparam.processName);

        try {
            resolveRefs(cl);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": refs resolve failed: " + t);
            return;
        }

        if (!sFlagsOk) {
            XposedBridge.log(TAG + ": ROM island blur flags off, skipping");
            return;
        }

        Class<?> animCls;
        try {
            animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon missing: " + t);
            return;
        }

        // 1. Promote collapsed capsule (false) -> expanded blur material path (true) when blur is available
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
                        }
                        sBlurActive = effective;
                        if (effective != requested) {
                            param.args[0] = effective;
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        View container = null;
                        if (sAnimatorContainerField != null && param.thisObject != null) {
                            try {
                                Object c = sAnimatorContainerField.get(param.thisObject);
                                if (c instanceof View) container = (View) c;
                            } catch (Throwable ignored) {}
                        }
                        if (sBlurActive && container != null) {
                            final View target = container;
                            target.post(() -> applyAgslEffectToContainer(target));
                        } else if (container != null) {
                            final View target = container;
                            target.post(() -> clearAgslEffectFromContainer(target));
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook updateBlurAppearance err: " + t);
        }

        // 2. Transparent fill while glass/blur is active so solid black mPaint doesn't cover it
        try {
            Method getColor = findMethodUp(animCls, "getPaintColor");
            if (getColor != null) {
                XposedBridge.hookMethod(getColor, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (sBlurActive) {
                            param.setResult(0);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook getPaintColor err: " + t);
        }

        // Keep mBlurVisible / AGSL uniform synced when bounds update
        try {
            XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (sBlurActive && sAnimatorContainerField != null && param.thisObject != null) {
                        try {
                            Object c = sAnimatorContainerField.get(param.thisObject);
                            if (c instanceof View) {
                                View v = (View) c;
                                if (v.getWidth() > 0 && v.getHeight() > 0) {
                                    applyAgslEffectToContainer(v);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            });
        } catch (Throwable ignored) {}

        XposedBridge.log(TAG + ": installed LiquidVivo AGSL controller (flagsOk=" + sFlagsOk + ")");
    }
}
