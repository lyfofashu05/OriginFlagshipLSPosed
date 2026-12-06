package com.lyfofashu05.originflagship;

import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.os.Build;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";

    // Translucent AGSL Liquid Glass shader for inner island fill (no extra rim; keeps stock stroke rim)
    private static final String AGSL_GLASS_SHADER =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    // Smoked liquid glass base\n" +
            "    float3 baseCol = float3(0.06, 0.07, 0.10);\n" +
            "    float baseAlpha = 0.44;\n" +
            "\n" +
            "    // Soft internal top-left glass sheen\n" +
            "    float topSheen = smoothstep(0.65, 0.0, uv.y) * 0.16;\n" +
            "    float diagSheen = smoothstep(0.70, 0.0, uv.x * 0.6 + uv.y * 0.8) * 0.08;\n" +
            "    float bottomGlow = smoothstep(0.75, 1.0, uv.y) * 0.05;\n" +
            "\n" +
            "    float3 col = baseCol + float3(0.86, 0.92, 1.0) * (topSheen + diagSheen + bottomGlow);\n" +
            "    float alpha = clamp(baseAlpha + (topSheen + diagSheen) * 0.45, 0.0, 0.72);\n" +
            "\n" +
            "    return half4(half3(col * alpha), half(alpha));\n" +
            "}\n";

    private static RuntimeShader sShader;
    private static final Set<Object> sShaderApplied =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(AGSL_GLASS_SHADER);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": RuntimeShader err: " + t);
            }
        }
        return sShader;
    }

    private static Paint findFillPaint(Object animator) {
        if (animator == null) return null;
        Class<?> c = animator.getClass();
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField("mPaint");
                f.setAccessible(true);
                Object val = f.get(animator);
                if (val instanceof Paint) {
                    Paint p = (Paint) val;
                    if (p.getStyle() != Paint.Style.STROKE) {
                        return p;
                    }
                }
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static void updateGlassOnAnimator(Object animator) {
        RuntimeShader shader = getShader();
        if (shader == null || animator == null) return;

        Paint fillPaint = findFillPaint(animator);
        if (fillPaint == null) return;

        float left = 0f, top = 0f, right = 1080f, bottom = 120f;
        try {
            Object bounds = XposedHelpers.callMethod(animator, "getSingleBounds");
            if (bounds instanceof RectF) {
                RectF rf = (RectF) bounds;
                if (!rf.isEmpty()) {
                    left = rf.left; top = rf.top; right = rf.right; bottom = rf.bottom;
                }
            } else if (bounds instanceof Rect) {
                Rect ri = (Rect) bounds;
                if (!ri.isEmpty()) {
                    left = ri.left; top = ri.top; right = ri.right; bottom = ri.bottom;
                }
            }
        } catch (Throwable ignored) {}

        float radius = 48f;
        try {
            Object rad = XposedHelpers.getObjectField(animator, "mExpandedRadius");
            if (rad instanceof Number && ((Number) rad).floatValue() > 0f) {
                radius = ((Number) rad).floatValue();
            }
        } catch (Throwable ignored) {}

        shader.setFloatUniform("uRect", left, top, right, bottom);
        shader.setFloatUniform("uRadius", radius);

        if (fillPaint.getShader() != shader) {
            fillPaint.setShader(shader);
            fillPaint.setAlpha(255);
        }

        if (sShaderApplied.add(animator)) {
            XposedBridge.log(TAG + ": AGSL applied to " + animator.getClass().getSimpleName()
                    + ".mPaint rect=[" + left + "," + top + "," + right + "," + bottom + "] r=" + radius);
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": hook loaded in " + lpparam.processName);

        // 1. Native blur flags
        try {
            Class<?> cfg = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimConfigsCommon", cl);
            try { XposedHelpers.setStaticBooleanField(cfg, "DEBUG_ENABLE_ISLAND_BLUR", true); } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticBooleanField(cfg, "SUPPORT_REAL_TIME_BLUR", true); } catch (Throwable ignored) {}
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

        // 2. Inject AGSL shader into ContainerAnimatorCommon.mPaint on bounds/blur updates
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            XC_MethodHook applyHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    updateGlassOnAnimator(param.thisObject);
                }
            };
            XposedBridge.hookAllConstructors(animCls, applyHook);
            XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", applyHook);
            XposedBridge.hookAllMethods(animCls, "updateBlurAppearance", applyHook);
            XposedBridge.hookAllMethods(animCls, "notifyUIChanged", applyHook);

            // Make fill color semi-transparent so glass shows through cleanly
            XposedBridge.hookAllMethods(animCls, "getPaintColor", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object res = param.getResult();
                    if (res instanceof Integer) {
                        int c = (Integer) res;
                        int a = Color.alpha(c);
                        if (a > 0x78) {
                            param.setResult(Color.argb(0x78, Color.red(c), Color.green(c), Color.blue(c)));
                        }
                    }
                }
            });

            XposedBridge.log(TAG + ": hooked ContainerAnimatorCommon.mPaint + getPaintColor");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook ContainerAnimatorCommon err: " + t);
        }
    }
}
