package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";

    // Real-time optical refraction shader operating directly on live view/backdrop pixels (uContent):
    // - Max convex dome magnification (0.52x) + max edge meniscus inward refraction (0.78 * minHalf)
    // - Strong chromatic dispersion (7.5px)
    // - Soft, natural TL & BR rim colored directly by intensified refracted background colors (ZERO white rim)
    private static final String AGSL_LIVE_REFRACTION_EFFECT =
            "uniform shader uContent;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uRadius;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uSize, float2(1.0));\n" +
            "    float2 center = size * 0.5;\n" +
            "    float2 halfSize = center;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float d = sdRoundBox(rel, halfSize, r);\n" +
            "\n" +
            "    if (d > 0.5) return uContent.eval(fragCoord);\n" +
            "\n" +
            "    float eps = 2.5;\n" +
            "    float2 grad = float2(\n" +
            "        sdRoundBox(rel + float2(eps, 0.0), halfSize, r) - sdRoundBox(rel - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(rel + float2(0.0, eps), halfSize, r) - sdRoundBox(rel - float2(0.0, eps), halfSize, r)\n" +
            "    );\n" +
            "    float gLen = length(grad);\n" +
            "    float2 n2 = gLen > 0.0001 ? (grad / gLen) : float2(0.0, -1.0);\n" +
            "\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float normDepth = clamp(-d / minHalf, 0.0, 1.0);\n" +
            "    float radialT = 1.0 - normDepth; // 0 in interior, 1 at outer edge\n" +
            "\n" +
            "    // MAX convex dome lens + MAX edge meniscus inward refraction\n" +
            "    float lensScale = mix(0.52, 1.0, pow(radialT, 1.55));\n" +
            "    float edgeMeniscus = pow(radialT, 1.95);\n" +
            "    float edgePull = 0.78 * minHalf * edgeMeniscus;\n" +
            "    float2 uv = clamp(center + rel * lensScale - n2 * edgePull, float2(0.5), size - float2(0.5));\n" +
            "\n" +
            "    // Strong RGB chromatic dispersion across meniscus curvature\n" +
            "    float caShift = smoothstep(0.25, 0.99, radialT) * 7.5;\n" +
            "    float2 uvR = clamp(uv + n2 * caShift, float2(0.5), size - float2(0.5));\n" +
            "    float2 uvB = clamp(uv - n2 * caShift, float2(0.5), size - float2(0.5));\n" +
            "    half rCh = uContent.eval(uvR).r;\n" +
            "    half gCh = uContent.eval(uv).g;\n" +
            "    half bCh = uContent.eval(uvB).b;\n" +
            "    half aCh = uContent.eval(uv).a;\n" +
            "    half3 glass = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    // Rich crystal color saturation (zero milky/white washout)\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(1.42)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    // Soft, natural TL & BR rim colored by ACTUAL REFRACTED LIGHT (not white!)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 2.4);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 2.8);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    // Smooth bell-shaped soft falloff from edge inward (no sharp 1-2px white line)\n" +
            "    float rimBand = smoothstep(-16.0, -2.2, d) * (1.0 - smoothstep(-1.2, 0.0, d));\n" +
            "    float softOuterFeather = smoothstep(-5.5, 0.0, d) * 0.45;\n" +
            "    float rimEnvelope = (rimBand + softOuterFeather) * arcWeight;\n" +
            "\n" +
            "    // Sample deeper refracted color at rim so rim glows with refracted background hue\n" +
            "    float2 rimUv = clamp(uv - n2 * (minHalf * 0.22), float2(0.5), size - float2(0.5));\n" +
            "    half3 rimSample = uContent.eval(rimUv).rgb;\n" +
            "    half rimLuma = dot(rimSample, half3(0.2126, 0.7152, 0.0722));\n" +
            "    half3 saturatedRefract = clamp(mix(half3(rimLuma), rimSample, half(1.85)), half3(0.05), half3(1.0));\n" +
            "    half3 refractedRimColor = clamp(saturatedRefract * half(1.38) + half3(0.08, 0.11, 0.14), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    glass = mix(glass, refractedRimColor, half(clamp(rimEnvelope * 0.78, 0.0, 0.85)));\n" +
            "    glass += saturatedRefract * half(rimEnvelope * 0.28);\n" +
            "\n" +
            "    return half4(clamp(glass, 0.0, 1.0), aCh);\n" +
            "}\n";

    // Soft natural refracted-tint rim overlay for views where canvas overlay is drawn (e.g., Folder container / Recents X)
    private static final String AGSL_SOFT_REFRACTED_RIM =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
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
            "    if (inside <= 0.001 || d < -18.0) return half4(0.0);\n" +
            "\n" +
            "    float eps = 2.5;\n" +
            "    float2 grad = float2(\n" +
            "        sdRoundBox(rel + float2(eps, 0.0), halfSize, r) - sdRoundBox(rel - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(rel + float2(0.0, eps), halfSize, r) - sdRoundBox(rel - float2(0.0, eps), halfSize, r)\n" +
            "    );\n" +
            "    float gLen = length(grad);\n" +
            "    float2 n2 = gLen > 0.0001 ? (grad / gLen) : float2(0.0, -1.0);\n" +
            "\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 2.4);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 2.8);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    // Soft natural feathered rim (no sharp white edge)\n" +
            "    float rimBand = smoothstep(-16.0, -2.2, d) * (1.0 - smoothstep(-1.2, 0.0, d)) * inside;\n" +
            "    float softOuter = smoothstep(-5.5, 0.0, d) * 0.42 * inside;\n" +
            "    float alpha = (rimBand + softOuter) * arcWeight * 0.62 * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "\n" +
            "    // Prismatic refracted dispersion hue (warm-amber/cyan dispersion instead of flat white)\n" +
            "    float disp = clamp(-d / 16.0, 0.0, 1.0);\n" +
            "    half3 tlPrism = mix(half3(0.72, 0.92, 1.0), half3(0.95, 0.86, 1.0), half(disp));\n" +
            "    half3 brPrism = mix(half3(0.65, 0.88, 1.0), half3(0.75, 0.98, 0.92), half(disp));\n" +
            "    half3 rimColor = (tlPrism * half(tlArc) + brPrism * half(brArc)) / max(half(tlArc + brArc), half(0.001));\n" +
            "\n" +
            "    return half4(rimColor * half(alpha), half(alpha));\n" +
            "}\n";

    private static volatile RuntimeShader sRimShader = null;
    private static volatile boolean sFailed = false;
    private static final Paint sGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private AgslLiquidGlassRenderer() {}

    public static RuntimeShader getRimShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sRimShader == null) {
            try {
                sRimShader = new RuntimeShader(AGSL_SOFT_REFRACTED_RIM);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Rim AGSL compile err: " + t);
            }
        }
        return sRimShader;
    }

    public static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    /**
     * Applies real-time optical refraction + max convex dome lens + refracted-color soft rim RenderEffect.
     */
    public static void applyLiveRefractionEffect(View target, float radiusPx) {
        if (target == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return;
        int w = target.getWidth();
        int h = target.getHeight();
        if (w <= 4 || h <= 4) return;
        float r = (radiusPx > 0f) ? radiusPx : Math.min(h * 0.34f, dp(target, 28f));

        String key = w + "x" + h + ":" + Math.round(r);
        Object prevKey = target.getTag(0x7F0A1602);
        if (key.equals(prevKey)) return;

        try {
            RuntimeShader rs = new RuntimeShader(AGSL_LIVE_REFRACTION_EFFECT);
            rs.setFloatUniform("uSize", (float) w, (float) h);
            rs.setFloatUniform("uRadius", r);
            RenderEffect effect = RenderEffect.createRuntimeShaderEffect(rs, "uContent");
            target.setRenderEffect(effect);
            target.setTag(0x7F0A1602, key);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": setRenderEffect err: " + t);
        }
    }

    /**
     * Draws soft, natural refracted-hue TL & BR rim on Canvas (used alongside live RenderEffect).
     */
    public static void drawSoftRefractedRim(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getRimShader();
        if (shader == null) return;

        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(host, 28f));
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));

        sGlassPaint.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sGlassPaint);
        sGlassPaint.setShader(null);
    }

    /**
     * Suppresses uniform STROKE borders and swaps fill paints to soft refracted rim shader.
     */
    public static boolean injectRimIntoPaintBefore(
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
        RuntimeShader shader = getRimShader();
        if (shader == null) return false;

        float effRadius = (drawRx > 0f) ? drawRx
                : (fallbackRadius > 0f ? fallbackRadius : Math.min((b - t) * 0.34f, dp(host, 28f)));

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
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
