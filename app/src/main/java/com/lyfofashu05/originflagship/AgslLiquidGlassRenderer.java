package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Unified Android 16-17 Dynamic Liquid Glass Renderer:
 * - Zero static wallpaper bitmap (works dynamically over live wallpapers, widgets, & home screen pages)
 * - Smooth C2-continuous SDF inside bending + edge meniscus lens caustic (no corner kinks)
 * - Sharp-outer + soft-inner Top-Left & Bottom-Right specular rim (zero 360 uniform stroke)
 */
public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";

    private static final String AGSL_UNIFIED_LIQUID_GLASS =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDarkBg;\n" +
            "uniform float uAlphaScale;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float d = sdRoundBox(rel, halfSize, r);\n" +
            "\n" +
            "    float inside = smoothstep(0.6, -0.6, d);\n" +
            "    if (inside <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    // Smooth analytic SDF normal (smoothstep eps prevents corner kinks on wide pills)\n" +
            "    float eps = 2.0;\n" +
            "    float2 grad = float2(\n" +
            "        sdRoundBox(rel + float2(eps, 0.0), halfSize, r) - sdRoundBox(rel - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(rel + float2(0.0, eps), halfSize, r) - sdRoundBox(rel - float2(0.0, eps), halfSize, r)\n" +
            "    );\n" +
            "    float gLen = length(grad);\n" +
            "    float2 n2 = gLen > 0.0001 ? (grad / gLen) : float2(0.0, -1.0);\n" +
            "\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "\n" +
            "    // 1. Crystal-clear dynamic glass body (lets live backdrop blur shine cleanly)\n" +
            "    float bodyAlpha = mix(0.05, 0.08, darkMode) * inside;\n" +
            "    half3 bodyRgb = mix(half3(0.96, 0.985, 1.0), half3(0.08, 0.11, 0.17), darkMode) * half(bodyAlpha);\n" +
            "\n" +
            "    // 2. Smooth inside optical dome bending + edge meniscus lens refraction\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float normDepth = clamp(-d / minHalf, 0.0, 1.0); // 0 at edge, 1 at center\n" +
            "    float radialT = 1.0 - normDepth;                 // 0 at center, 1 at edge\n" +
            "\n" +
            "    // Gentle convex interior bending across the whole dome\n" +
            "    float insideBend = sin(radialT * 3.14159) * 0.075 * inside;\n" +
            "\n" +
            "    // Steep edge meniscus lens band along outer rim\n" +
            "    float bevelW = min(26.0, max(14.0, r * 0.78));\n" +
            "    float edgeT = clamp(1.0 + d / bevelW, 0.0, 1.0);\n" +
            "    float edgeLens = pow(edgeT, 2.8) * inside;\n" +
            "    float edgeCaustic = pow(edgeT, 5.2) * inside;\n" +
            "\n" +
            "    // Directional light response (Top-Left primary + Bottom-Right secondary caustic bounce)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 2.8);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.4);\n" +
            "    float arcWeight = tlArc * 0.94 + brArc * 0.68;\n" +
            "\n" +
            "    float lensAlpha = (insideBend * 0.45 + edgeLens * 0.36 + edgeCaustic * 0.34) * arcWeight * mix(0.86, 1.04, darkMode);\n" +
            "\n" +
            "    // 3. Sharp-outer + soft-inner rim strictly on Top-Left & Bottom-Right arcs (ZERO 360 uniform stroke)\n" +
            "    float sharpOuter = smoothstep(-1.9, 0.0, d) * inside;\n" +
            "    float softInner  = smoothstep(-12.5, -1.5, d) * (1.0 - smoothstep(-1.5, 0.0, d)) * inside;\n" +
            "    float rimAlpha   = (sharpOuter * 0.88 + softInner * 0.32) * arcWeight * mix(0.86, 0.98, darkMode);\n" +
            "\n" +
            "    // Subtle prismatic dispersion tint (warm-crystal TL, cool-aqua BR)\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismRim = clamp(prismRim / max(half(tlArc + brArc), half(0.001)), half3(0.88), half3(1.04));\n" +
            "\n" +
            "    float scale = clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    float totalAlpha = clamp((bodyAlpha + lensAlpha + rimAlpha) * scale, 0.0, 0.90);\n" +
            "    half3 finalRgb = clamp(\n" +
            "        bodyRgb * half(scale) + prismRim * half((lensAlpha + rimAlpha) * scale),\n" +
            "        half3(0.0),\n" +
            "        half3(1.0)\n" +
            "    );\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static volatile RuntimeShader sShader = null;
    private static volatile boolean sFailed = false;
    private static final Paint sGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private AgslLiquidGlassRenderer() {}

    public static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(AGSL_UNIFIED_LIQUID_GLASS);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sShader;
    }

    public static boolean isDarkTheme(View v) {
        if (v == null || v.getResources() == null) return true;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    /**
     * Draws the unified dynamic Liquid Glass surface onto any Canvas rect with exact corner radius.
     */
    public static void draw(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getShader();
        if (shader == null) return;

        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(host, 28f));
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));

        sGlassPaint.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sGlassPaint);
        sGlassPaint.setShader(null);
    }

    /**
     * Injects the unified shader directly into an existing drawRoundRect/drawPath Paint call
     * while suppressing any uniform STROKE border and preserving exact stock corner radius.
     */
    public static boolean injectIntoPaintBefore(
            XC_MethodHook.MethodHookParam param,
            View host,
            Paint p,
            float l, float t, float r, float b,
            float drawRx,
            float fallbackRadius) {
        if (p == null) return false;
        if (p.getStyle() == Paint.Style.STROKE) {
            param.setObjectExtra("agsl_paint", p);
            param.setObjectExtra("agsl_alpha", p.getAlpha());
            p.setAlpha(0);
            return false;
        }
        if (r <= l || b <= t) return false;
        RuntimeShader shader = getShader();
        if (shader == null) return false;

        float effRadius = (drawRx > 0f) ? drawRx
                : (fallbackRadius > 0f ? fallbackRadius : Math.min((b - t) * 0.34f, dp(host, 28f)));

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", host != null ? host.getAlpha() : 1.0f);

        p.setShader(shader);
        p.setColor(Color.WHITE);
        p.setAlpha(255);
        return true;
    }

    public static void restorePaintAfter(XC_MethodHook.MethodHookParam param) {
        Object pObj = param.getObjectExtra("agsl_paint");
        if (!(pObj instanceof Paint)) return;
        Paint p = (Paint) pObj;
        if (param.getObjectExtra("agsl_color") != null) {
            p.setShader((Shader) param.getObjectExtra("agsl_shader"));
            Object cObj = param.getObjectExtra("agsl_color");
            if (cObj instanceof Integer) p.setColor((Integer) cObj);
        }
        Object aObj = param.getObjectExtra("agsl_alpha");
        if (aObj instanceof Integer) p.setAlpha((Integer) aObj);
    }
}
