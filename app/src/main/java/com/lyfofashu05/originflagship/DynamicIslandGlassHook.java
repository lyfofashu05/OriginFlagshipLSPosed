package com.lyfofashu05.originflagship;

import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";

    // Inner-pill-only AGSL Liquid Glass shader (no outer rim — stock mStrokePaint rim stays intact)
    private static final String AGSL_INNER_GLASS =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    // Translucent smoked liquid glass body\n" +
            "    float3 baseCol = float3(0.06, 0.07, 0.10);\n" +
            "    float baseAlpha = 0.42;\n" +
            "\n" +
            "    // Top-left soft internal specular sheen\n" +
            "    float topSheen = smoothstep(0.65, 0.0, uv.y) * 0.16;\n" +
            "    float diagSheen = smoothstep(0.70, 0.0, uv.x * 0.6 + uv.y * 0.8) * 0.08;\n" +
            "\n" +
            "    // Subtle bottom internal bounce\n" +
            "    float bottomGlow = smoothstep(0.75, 1.0, uv.y) * 0.05;\n" +
            "\n" +
            "    float3 col = baseCol + float3(0.86, 0.92, 1.0) * (topSheen + diagSheen + bottomGlow);\n" +
            "    float alpha = clamp(baseAlpha + (topSheen + diagSheen) * 0.45, 0.0, 0.70);\n" +
            "\n" +
            "    return half4(half3(col * alpha), half(alpha));\n" +
            "}\n";

    private static RuntimeShader sGlassShader;
    private static volatile boolean sLoggedDrawSig = false;

    private static RuntimeShader getGlassShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sGlassShader == null) {
            try {
                sGlassShader = new RuntimeShader(AGSL_INNER_GLASS);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sGlassShader;
    }

    private static boolean extractRect(Object capsule, float[] outRect) {
        for (String method : new String[]{"getDisplayRect", "getDisplayBounds"}) {
            try {
                Object r = XposedHelpers.callMethod(capsule, method);
                if (r instanceof RectF) {
                    RectF rf = (RectF) r;
                    if (!rf.isEmpty()) {
                        outRect[0] = rf.left;
                        outRect[1] = rf.top;
                        outRect[2] = rf.right;
                        outRect[3] = rf.bottom;
                        return true;
                    }
                } else if (r instanceof Rect) {
                    Rect ri = (Rect) r;
                    if (!ri.isEmpty()) {
                        outRect[0] = ri.left;
                        outRect[1] = ri.top;
                        outRect[2] = ri.right;
                        outRect[3] = ri.bottom;
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": surgical AGSL hook loaded in " + lpparam.processName);

        // 1. Keep native island blur flags enabled so behind-blur works under translucent AGSL fill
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

        // 2. Surgical AGSL glass injection ONLY on DynamicCapsule.draw() & drawStickyPart() fill Paint
        XC_MethodHook drawHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!sLoggedDrawSig) {
                    sLoggedDrawSig = true;
                    StringBuilder sb = new StringBuilder(TAG + ": draw(");
                    for (int i = 0; i < param.args.length; i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(param.args[i] == null ? "null" : param.args[i].getClass().getSimpleName());
                    }
                    sb.append(")");
                    XposedBridge.log(sb.toString());
                }

                Paint fillPaint = null;
                for (Object arg : param.args) {
                    if (arg instanceof Paint) {
                        Paint p = (Paint) arg;
                        // Skip stroke/rim paints — only replace solid fill paint
                        if (p.getStyle() != Paint.Style.STROKE) {
                            fillPaint = p;
                            break;
                        }
                    }
                }
                if (fillPaint == null) return;

                RuntimeShader shader = getGlassShader();
                if (shader == null) return;

                float[] rect = new float[4];
                if (!extractRect(param.thisObject, rect)) return;

                float radius = 40f;
                try {
                    Object radObj = XposedHelpers.callMethod(param.thisObject, "getDisplayRadius");
                    if (radObj instanceof Number) radius = ((Number) radObj).floatValue();
                } catch (Throwable ignored) {}

                param.setObjectExtra("origPaint", fillPaint);
                param.setObjectExtra("origShader", fillPaint.getShader());
                param.setObjectExtra("origAlpha", fillPaint.getAlpha());

                shader.setFloatUniform("uRect", rect[0], rect[1], rect[2], rect[3]);
                shader.setFloatUniform("uRadius", radius);
                fillPaint.setShader(shader);
                fillPaint.setAlpha(255);
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Paint p = (Paint) param.getObjectExtra("origPaint");
                if (p != null) {
                    p.setShader((Shader) param.getObjectExtra("origShader"));
                    Integer a = (Integer) param.getObjectExtra("origAlpha");
                    if (a != null) p.setAlpha(a);
                }
            }
        };

        try {
            Class<?> capsuleCls = XposedHelpers.findClass("com.vivo.island.widget.DynamicCapsule", cl);
            XposedBridge.hookAllMethods(capsuleCls, "draw", drawHook);
            XposedBridge.hookAllMethods(capsuleCls, "drawStickyPart", drawHook);
            XposedBridge.log(TAG + ": hooked DynamicCapsule.draw + drawStickyPart");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook DynamicCapsule err: " + t);
        }
    }
}
