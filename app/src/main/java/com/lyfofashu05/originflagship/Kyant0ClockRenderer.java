package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.RuntimeShader;
import android.os.Build;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XposedBridge;

/**
 * Kyant0 Liquid Glass Renderer — Native Vivo SDF Shader Hijack.
 *
 * Replaces /system/framework/vivo-res.apk's res/raw/shader_liquid_glass_effect.agsl
 * directly inside BlurRenderSettings & RuntimeShader so BOTH the actual Lockscreen
 * (com.android.systemui) and Lockscreen Editor (com.bbk.theme) use:
 *   - Vivo's REAL GPU-computed clock glyph SDF & surface normals (sdfTex)
 *   - Vivo's REAL live backdrop (uBackground)
 *   - Vivo's REAL glyph mask (uContext)
 *   - Vivo's REAL gyroscope lights (uGeneratorLight1 / uGeneratorLight2)
 *   - Kyant0's spherical circleMap lens refraction, RGB chromatic dispersion,
 *     9-tap backdrop blur, vibrance, frosted tint & dual diagonal specular caustics.
 *
 * Zero TextView.onDraw hacks, zero WallpaperManager fallbacks, zero QS/date side effects.
 */
public final class Kyant0ClockRenderer {

    private static final String TAG = "Kyant0Clock";
    public static final String SHADER_MARKER = "KYANT0_LIQUID_GLASS";

    /**
     * Drop-in AGSL replacement for vivo-res.apk res/raw/shader_liquid_glass_effect.agsl.
     * Matches Vivo's exact uniform contract so VivoViewImpl.initLiquidGlassShader() works unchanged.
     */
    public static final String KYANT0_VIVO_SDF_AGSL =
            "// " + SHADER_MARKER + " v2\n" +
            "uniform float2 texSize;\n" +
            "uniform float2 sdfTexSize;\n" +
            "uniform float2 uBackgroundSize;\n" +
            "uniform float2 uContextSize;\n" +
            "\n" +
            "uniform shader sdfTex;\n" +
            "uniform shader uBackground;\n" +
            "uniform shader uContext;\n" +
            "\n" +
            "uniform int uEdgeLightType;\n" +
            "uniform float3 uGeneratorLight1;\n" +
            "uniform float3 uGeneratorLight2;\n" +
            "uniform float uLightIndensity;\n" +
            "uniform float uGlobalIntensity;\n" +
            "uniform float4 uMaskColor;\n" +
            "\n" +
            "// Live-tunable Kyant0 optics uniforms\n" +
            "uniform float uKyantRefraction;\n" +
            "uniform float uKyantDispersion;\n" +
            "uniform float uKyantBlur;\n" +
            "uniform float uKyantRim;\n" +
            "uniform float uKyantTint;\n" +
            "uniform float uKyantVibrance;\n" +
            "\n" +
            "const float PI = 3.1415926;\n" +
            "const float3 TINT_RGB = float3(0.94, 0.97, 1.0);\n" +
            "\n" +
            "struct Shared {\n" +
            "    float EPS;\n" +
            "    float2 UV;\n" +
            "    float d;\n" +
            "    float2 norm;\n" +
            "};\n" +
            "\n" +
            "float4 getSDF(float2 pos) {\n" +
            "    float4 sdf = sdfTex.eval(pos);\n" +
            "    sdf.x = sdf.x / (16.0 * sqrt(2.0));\n" +
            "    float nLen = length(sdf.yz);\n" +
            "    sdf.yz = nLen > 1e-5 ? (sdf.yz / nLen) : float2(0.0, -1.0);\n" +
            "    return sdf;\n" +
            "}\n" +
            "\n" +
            "float lerpClamped(float minV, float maxV, float v) {\n" +
            "    float denom = max(abs(maxV - minV), 1e-5);\n" +
            "    return saturate((v - minV) / denom);\n" +
            "}\n" +
            "\n" +
            "float circleMap(float x) {\n" +
            "    float cx = clamp(x, 0.0, 1.0);\n" +
            "    return 1.0 - sqrt(max(1.0 - cx * cx, 0.0));\n" +
            "}\n" +
            "\n" +
            "float3 blendScreen(float3 a, float3 b) {\n" +
            "    return 1.0 - (1.0 - a) * (1.0 - b);\n" +
            "}\n" +
            "\n" +
            "float3 blendLighten(float3 a, float3 b) {\n" +
            "    return max(a, b);\n" +
            "}\n" +
            "\n" +
            "float4 sampleBgSafe(float2 uv, float2 bgSz) {\n" +
            "    float2 px = clamp(uv * bgSz, float2(0.5), max(bgSz - float2(0.5), float2(1.0)));\n" +
            "    return uBackground.eval(px);\n" +
            "}\n" +
            "\n" +
            "float4 sampleBgBlurred(float2 uv, float2 bgSz, float radiusPx) {\n" +
            "    float4 center = sampleBgSafe(uv, bgSz);\n" +
            "    if (radiusPx < 0.5) return center;\n" +
            "    float2 px = clamp(uv * bgSz, float2(0.5), max(bgSz - float2(0.5), float2(1.0)));\n" +
            "    float2 maxPx = max(bgSz - float2(0.5), float2(1.0));\n" +
            "    float r = radiusPx;\n" +
            "    float d = r * 0.7071;\n" +
            "    float3 sum = center.rgb * 0.24;\n" +
            "    sum += uBackground.eval(clamp(px + float2( r,  0.0), float2(0.5), maxPx)).rgb * 0.11;\n" +
            "    sum += uBackground.eval(clamp(px + float2(-r,  0.0), float2(0.5), maxPx)).rgb * 0.11;\n" +
            "    sum += uBackground.eval(clamp(px + float2( 0.0,  r), float2(0.5), maxPx)).rgb * 0.11;\n" +
            "    sum += uBackground.eval(clamp(px + float2( 0.0, -r), float2(0.5), maxPx)).rgb * 0.11;\n" +
            "    sum += uBackground.eval(clamp(px + float2( d,  d),   float2(0.5), maxPx)).rgb * 0.08;\n" +
            "    sum += uBackground.eval(clamp(px + float2(-d,  d),   float2(0.5), maxPx)).rgb * 0.08;\n" +
            "    sum += uBackground.eval(clamp(px + float2( d, -d),   float2(0.5), maxPx)).rgb * 0.08;\n" +
            "    sum += uBackground.eval(clamp(px + float2(-d, -d),   float2(0.5), maxPx)).rgb * 0.08;\n" +
            "    return float4(sum, center.a);\n" +
            "}\n" +
            "\n" +
            "float3 kyantRefraction(Shared s, float2 bgSz, float refr, float disp, float blurPx) {\n" +
            "    float band = mix(0.32, 0.88, saturate(refr));\n" +
            "    float boundary = lerpClamped(-band, s.EPS, s.d);\n" +
            "    boundary = mix(boundary, 0.0, smoothstep(0.0, s.EPS, s.d));\n" +
            "    float cosB = 1.0 - cos(boundary * PI * 0.5);\n" +
            "    float lens = circleMap(cosB);\n" +
            "    float interior = smoothstep(s.EPS, 0.0, s.d);\n" +
            "\n" +
            "    float mag = 0.04 + 0.16 * refr;\n" +
            "    float2 baseUv = s.UV - s.norm * (mag * interior * (0.45 * cosB + 0.55 * lens));\n" +
            "\n" +
            "    float4 gSample = sampleBgBlurred(baseUv, bgSz, blurPx);\n" +
            "    if (gSample.a < 0.5) {\n" +
            "        baseUv = s.UV;\n" +
            "        gSample = sampleBgBlurred(baseUv, bgSz, blurPx);\n" +
            "    }\n" +
            "\n" +
            "    float ca = disp * interior * cosB;\n" +
            "    if (ca > 0.0005) {\n" +
            "        float rCh = sampleBgBlurred(baseUv + s.norm * ca, bgSz, blurPx).r;\n" +
            "        float bCh = sampleBgBlurred(baseUv - s.norm * ca, bgSz, blurPx).b;\n" +
            "        return float3(rCh, gSample.g, bCh);\n" +
            "    }\n" +
            "    return gSample.rgb;\n" +
            "}\n" +
            "\n" +
            "float3 kyantSpecularRim(float3 col, Shared s, float2 bgSz, float rimStrength) {\n" +
            "    float edgeDim = 0.22 + 0.12 * min(rimStrength, 1.5);\n" +
            "    float edge = lerpClamped(-edgeDim, 0.0, s.d);\n" +
            "    float cosEdge = 1.0 - cos(edge * PI * 0.5);\n" +
            "\n" +
            "    float3 grad = float3(s.norm.x, -s.norm.y, 0.0);\n" +
            "    float l1Len = length(uGeneratorLight1);\n" +
            "    float l2Len = length(uGeneratorLight2);\n" +
            "    float3 l1Dir = l1Len > 1e-5 ? (uGeneratorLight1 / l1Len) : float3(-0.7071, 0.7071, 0.0);\n" +
            "    float3 l2Dir = l2Len > 1e-5 ? (uGeneratorLight2 / l2Len) : float3(0.7071, -0.7071, 0.0);\n" +
            "\n" +
            "    float gyro1 = max(0.0, dot(grad, l1Dir));\n" +
            "    float gyro2 = max(0.0, dot(grad, l2Dir));\n" +
            "    float gyroLight = smoothstep(0.0, 1.0, (gyro1 + gyro2 + 0.42) / 1.8);\n" +
            "\n" +
            "    // Signature Kyant0 dual diagonal caustics hugging the real glyph SDF contour\n" +
            "    float tl = pow(max(dot(s.norm, float2(-0.7071, -0.7071)), 1e-4), 2.1);\n" +
            "    float br = pow(max(dot(s.norm, float2( 0.7071,  0.7071)), 1e-4), 2.5);\n" +
            "    float caustic = tl * 1.10 + br * 0.85;\n" +
            "\n" +
            "    float lightMix = gyroLight * 0.60 + caustic * 0.80;\n" +
            "    float rimGain = saturate(lightMix * max(uLightIndensity, 0.85) * rimStrength);\n" +
            "\n" +
            "    float2 reflOffset = (0.065 + 0.018 * cosEdge) * s.norm;\n" +
            "    float3 reflCol = saturate(sampleBgSafe(s.UV + reflOffset, bgSz).rgb);\n" +
            "    float3 mergedEdge = blendScreen(float3(0.58), reflCol) * rimGain;\n" +
            "    float3 edgeCol = blendLighten(col, mergedEdge);\n" +
            "    return mix(col, edgeCol, cosEdge);\n" +
            "}\n" +
            "\n" +
            "float4 main(float2 texCoord) {\n" +
            "    float2 safeTexSize = max(texSize, float2(1.0));\n" +
            "    float2 safeBgSize = max(uBackgroundSize, float2(1.0));\n" +
            "    float2 uv = texCoord / safeTexSize;\n" +
            "\n" +
            "    float boxMask = uContext.eval(texCoord).a;\n" +
            "    float4 baseTex = uBackground.eval(texCoord);\n" +
            "\n" +
            "    if (boxMask > 0.0 && baseTex.a > 0.0) {\n" +
            "        float EPS = 2.0 / max(sdfTexSize.y, 1.0);\n" +
            "        float4 sdf = getSDF(texCoord);\n" +
            "        Shared s = Shared(EPS, uv, sdf.x, sdf.yz);\n" +
            "\n" +
            "        // 1. Spherical lens refraction + RGB chromatic dispersion + 9-tap blur\n" +
            "        float3 col = kyantRefraction(s, safeBgSize, uKyantRefraction, uKyantDispersion, uKyantBlur);\n" +
            "\n" +
            "        // 2. Vibrance boost inside refracted glass body\n" +
            "        float luma = dot(col, float3(0.2126, 0.7152, 0.0722));\n" +
            "        col = saturate(mix(float3(luma), col, uKyantVibrance));\n" +
            "\n" +
            "        // 3. Crisp liquid glass body tint\n" +
            "        float interior = smoothstep(s.EPS, 0.0, s.d);\n" +
            "        col = mix(col, TINT_RGB, saturate(uKyantTint) * interior);\n" +
            "\n" +
            "        // 4. Dual diagonal specular caustics + live gyroscope rim light\n" +
            "        if (uEdgeLightType > 0 || uKyantRim > 0.02) {\n" +
            "            col = kyantSpecularRim(col, s, safeBgSize, uKyantRim);\n" +
            "        }\n" +
            "\n" +
            "        col = saturate(col);\n" +
            "        float3 finalCol = mix(baseTex.rgb, col, clamp(uGlobalIntensity, 0.0, 1.0));\n" +
            "        finalCol *= boxMask;\n" +
            "        return float4(finalCol.r, finalCol.g, finalCol.b, boxMask);\n" +
            "    } else {\n" +
            "        if (baseTex.a < 0.1) {\n" +
            "            float alpha = boxMask * uMaskColor.a;\n" +
            "            float3 col = uMaskColor.rgb * alpha;\n" +
            "            return float4(col, alpha);\n" +
            "        }\n" +
            "        return float4(0.0);\n" +
            "    }\n" +
            "}\n";

    private static final Map<Object, Boolean> TRACKED_SHADERS =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static final ThreadLocal<Boolean> IN_UNIFORM_APPLY = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };
    private static final AtomicInteger sFileLogCount = new AtomicInteger(0);
    private static volatile File sLastCacheDir = null;

    private Kyant0ClockRenderer() {}

    // ---- Live Preference Getters ----

    public static boolean isEnabled() {
        return FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true)
                && FlagshipPrefs.isEnabled(FlagshipPrefs.KYANT_CLOCK_ENABLED, FlagshipPrefs.DEF_KYANT_CLOCK_ENABLED);
    }

    /** Normalized refraction factor 0.0 .. 1.35 driven by "Refraction Lens" slider. */
    public static float getRefractionFactor() {
        float rawHeight = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT,
                FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_HEIGHT
        );
        return clamp(rawHeight / 22f, 0f, 1.35f);
    }

    /** RGB chromatic dispersion UV offset 0.0 .. 0.026. */
    public static float getDispersionUv() {
        float rawCa = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION,
                FlagshipPrefs.DEF_KYANT_CLOCK_CHROMATIC_ABERRATION
        );
        return clamp(rawCa * 0.0036f, 0f, 0.026f);
    }

    /** Fast 9-tap backdrop blur radius in background pixels (0 .. 18). */
    public static float getBlurPx() {
        float rawBlur = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS,
                FlagshipPrefs.DEF_KYANT_CLOCK_BLUR_RADIUS
        );
        return clamp(rawBlur * 0.55f, 0f, 18f);
    }

    /** Specular rim & caustic intensity (0 .. 2.4) driven by "Glass & Rim" slider. */
    public static float getRimStrength() {
        float rawRim = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY,
                FlagshipPrefs.DEF_KYANT_CLOCK_RIM_INTENSITY
        );
        return clamp(rawRim, 0f, 2.4f);
    }

    /** Frosted glass body tint opacity (0 .. 0.45). */
    public static float getTintOpacity() {
        float rawTint = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY,
                FlagshipPrefs.DEF_KYANT_CLOCK_TINT_OPACITY
        );
        return clamp(rawTint, 0f, 0.45f);
    }

    /** Color vibrance inside refracted digits (0.9 .. 1.9). */
    public static float getVibrance() {
        float rawVib = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_VIBRANCE,
                FlagshipPrefs.DEF_KYANT_CLOCK_VIBRANCE
        );
        return clamp(rawVib, 0.9f, 1.9f);
    }

    private static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    /** Returns true if {@code src} is Vivo's stock liquid glass AGSL shader. */
    public static boolean isVivoLiquidGlassShader(String src) {
        if (src == null || src.isEmpty()) return false;
        if (src.contains(SHADER_MARKER)) return false;
        return src.contains("sdfTex")
                && src.contains("uBackground")
                && src.contains("uGeneratorLight1");
    }

    /** Returns our Kyant0 AGSL shader when enabled, otherwise the stock shader. */
    public static String getEffectiveShader(String stockFallback) {
        return isEnabled() ? KYANT0_VIVO_SDF_AGSL : stockFallback;
    }

    /** Registers a RuntimeShader built from {@link #KYANT0_VIVO_SDF_AGSL} and pushes live uniforms. */
    public static void trackAndApply(Object rtShader, String tag) {
        if (rtShader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        TRACKED_SHADERS.put(rtShader, Boolean.TRUE);
        applyUniformsInternal(rtShader, null);
        logDiag(null, "RT_OK(" + tag + ") refr=" + getRefractionFactor()
                + " disp=" + getDispersionUv()
                + " blur=" + getBlurPx()
                + " rim=" + getRimStrength()
                + " tint=" + getTintOpacity());
    }

    public static boolean isTrackedShader(Object rtShader) {
        return rtShader != null && Boolean.TRUE.equals(TRACKED_SHADERS.get(rtShader));
    }

    /** Updates Kyant0 uniforms on an already-tracked RuntimeShader without recursion. */
    public static void applyUniformsIfTracked(Object rtShader, Method origSetFloatUniform) {
        if (!isTrackedShader(rtShader)) return;
        applyUniformsInternal(rtShader, origSetFloatUniform);
    }

    private static void applyUniformsInternal(Object rtShader, Method origSetFloatUniform) {
        if (rtShader == null || Boolean.TRUE.equals(IN_UNIFORM_APPLY.get())) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        IN_UNIFORM_APPLY.set(Boolean.TRUE);
        try {
            float refr = getRefractionFactor();
            float disp = getDispersionUv();
            float blur = getBlurPx();
            float rim = getRimStrength();
            float tint = getTintOpacity();
            float vib = getVibrance();
            if (origSetFloatUniform != null) {
                XposedBridge.invokeOriginalMethod(origSetFloatUniform, rtShader, new Object[]{"uKyantRefraction", refr});
                XposedBridge.invokeOriginalMethod(origSetFloatUniform, rtShader, new Object[]{"uKyantDispersion", disp});
                XposedBridge.invokeOriginalMethod(origSetFloatUniform, rtShader, new Object[]{"uKyantBlur", blur});
                XposedBridge.invokeOriginalMethod(origSetFloatUniform, rtShader, new Object[]{"uKyantRim", rim});
                XposedBridge.invokeOriginalMethod(origSetFloatUniform, rtShader, new Object[]{"uKyantTint", tint});
                XposedBridge.invokeOriginalMethod(origSetFloatUniform, rtShader, new Object[]{"uKyantVibrance", vib});
            } else if (rtShader instanceof RuntimeShader) {
                RuntimeShader rs = (RuntimeShader) rtShader;
                rs.setFloatUniform("uKyantRefraction", refr);
                rs.setFloatUniform("uKyantDispersion", disp);
                rs.setFloatUniform("uKyantBlur", blur);
                rs.setFloatUniform("uKyantRim", rim);
                rs.setFloatUniform("uKyantTint", tint);
                rs.setFloatUniform("uKyantVibrance", vib);
            }
        } catch (Throwable t) {
            logDiag(null, "UNIFORM_ERR: " + t);
        } finally {
            IN_UNIFORM_APPLY.set(Boolean.FALSE);
        }
    }

    public static void logDiag(Context ctx, String msg) {
        XposedBridge.log(TAG + ": " + msg);
        if (ctx != null) {
            try {
                File cd = ctx.getCacheDir();
                if (cd != null) sLastCacheDir = cd;
            } catch (Throwable ignored) {}
        }
        if (sFileLogCount.getAndIncrement() >= 40) return;
        try {
            File dir = (ctx != null) ? ctx.getCacheDir() : sLastCacheDir;
            if (dir != null) {
                File f = new File(dir, "kyant_clock.log");
                try (FileWriter fw = new FileWriter(f, true)) {
                    fw.write(msg);
                    fw.write('\n');
                }
            }
        } catch (Throwable ignored) {}
    }
}
