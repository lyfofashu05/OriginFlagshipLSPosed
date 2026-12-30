package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XposedBridge;

/**
 * Kyant0 Liquid Glass Renderer v4 — Pure AGSL SDF Engine.
 *
 * Vivo's native pre-blur (chooseMaterialBlurIteration / updateTimeBlurCustomized /
 * setMaterialCustomized) is forced to 0 on lockscreen clock views so uBackground
 * is ALWAYS razor-sharp and ultra-lightweight on Adreno 613.
 *
 * ALL optics — spherical circleMap refraction, bevel band depth, RGB prism dispersion,
 * continuous 0->32px smooth frost blur (0 extra taps at 0px!), 3D inner depth shadow,
 * meniscus edge sharpness, independent tint, vibrance, and live gyroscope caustics —
 * run cleanly in a single fast AGSL pass.
 */
public final class Kyant0ClockRenderer {

    private static final String TAG = "Kyant0Clock";
    public static final String SHADER_MARKER = "KYANT0_LIQUID_GLASS";

    /**
     * Drop-in AGSL replacement for vivo-res.apk res/raw/shader_liquid_glass_effect.agsl.
     * Matches Vivo's exact uniform contract so VivoViewImpl.initLiquidGlassShader() works unchanged.
     */
    public static final String KYANT0_VIVO_SDF_AGSL =
            "// " + SHADER_MARKER + " v4-crystal\n" +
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
            "// Live-tunable Kyant0 optics uniforms (100% independent, zero milky jump)\n" +
            "uniform float uKyantRefraction;\n" +
            "uniform float uKyantBand;\n" +
            "uniform float uKyantDispersion;\n" +
            "uniform float uKyantBlur;\n" +
            "uniform float uKyantRim;\n" +
            "uniform float uKyantDepth;\n" +
            "uniform float uKyantEdgeSharp;\n" +
            "uniform float uKyantTint;\n" +
            "uniform float uKyantVibrance;\n" +
            "uniform float uKyantGyro;\n" +
            "\n" +
            "const float PI = 3.1415926;\n" +
            "const float3 TINT_RGB = float3(0.95, 0.98, 1.0);\n" +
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
            "float4 sampleBg(float2 uv, float2 bgSz) {\n" +
            "    float2 px = clamp(uv * bgSz, float2(0.5), max(bgSz - float2(0.5), float2(1.0)));\n" +
            "    return uBackground.eval(px);\n" +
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
            "        float4 sdf = sdfTex.eval(texCoord);\n" +
            "        float d = sdf.x / (16.0 * sqrt(2.0));\n" +
            "        float nLen = length(sdf.yz);\n" +
            "        float2 norm = nLen > 1e-5 ? (sdf.yz / nLen) : float2(0.0, -1.0);\n" +
            "\n" +
            "        float interior = smoothstep(EPS, 0.0, d);\n" +
            "        float refr = max(uKyantRefraction, 0.0);\n" +
            "\n" +
            "        // 1. Spherical Kyant0 lens bevel displacement (controlled by Refraction + Bevel Band)\n" +
            "        float band = clamp(uKyantBand, 0.12, 1.0);\n" +
            "        float bVal = lerpClamped(-band, EPS, d);\n" +
            "        bVal = mix(bVal, 0.0, smoothstep(0.0, EPS, d));\n" +
            "        float cosB = 1.0 - cos(bVal * PI * 0.5);\n" +
            "        float lens = circleMap(cosB);\n" +
            "        float mag = refr * 0.28;\n" +
            "        float2 baseUv = uv - norm * (mag * interior * (0.35 * cosB + 0.65 * lens));\n" +
            "\n" +
            "        // 2. Crisp RGB chromatic dispersion (only 2 extra taps when active)\n" +
            "        float4 center = sampleBg(baseUv, safeBgSize);\n" +
            "        if (center.a < 0.5) {\n" +
            "            baseUv = uv;\n" +
            "            center = baseTex;\n" +
            "        }\n" +
            "        float3 col = center.rgb;\n" +
            "        float ca = uKyantDispersion * interior * (0.35 + 1.35 * cosB);\n" +
            "        if (ca > 0.0004) {\n" +
            "            float rCh = sampleBg(baseUv + norm * ca, safeBgSize).r;\n" +
            "            float bCh = sampleBg(baseUv - norm * ca, safeBgSize).b;\n" +
            "            col = float3(rCh, col.g, bCh);\n" +
            "        }\n" +
            "\n" +
            "        // 3. Exact 1:1 pixel-scaled frost blur (0px = 0 extra taps! Smooth 1px -> 32px!)\n" +
            "        float rPx = max(uKyantBlur, 0.0);\n" +
            "        if (rPx > 0.05) {\n" +
            "            float2 d1 = float2( rPx * 0.9239,  rPx * 0.3827) / safeBgSize;\n" +
            "            float2 d2 = float2(-rPx * 0.3827,  rPx * 0.9239) / safeBgSize;\n" +
            "            float3 bSum = col * 0.20;\n" +
            "            bSum += sampleBg(baseUv + d1, safeBgSize).rgb * 0.20;\n" +
            "            bSum += sampleBg(baseUv - d1, safeBgSize).rgb * 0.20;\n" +
            "            bSum += sampleBg(baseUv + d2, safeBgSize).rgb * 0.20;\n" +
            "            bSum += sampleBg(baseUv - d2, safeBgSize).rgb * 0.20;\n" +
            "            if (rPx > 5.0) {\n" +
            "                // Inner ring eliminates double-vision ghosting at medium/high px radii\n" +
            "                float rIn = rPx * 0.48;\n" +
            "                float2 e1 = float2( rIn * 0.7071,  rIn * 0.7071) / safeBgSize;\n" +
            "                float2 e2 = float2(-rIn * 0.7071,  rIn * 0.7071) / safeBgSize;\n" +
            "                float3 inner = (sampleBg(baseUv + e1, safeBgSize).rgb\n" +
            "                              + sampleBg(baseUv - e1, safeBgSize).rgb\n" +
            "                              + sampleBg(baseUv + e2, safeBgSize).rgb\n" +
            "                              + sampleBg(baseUv - e2, safeBgSize).rgb) * 0.25;\n" +
            "                float ringMix = smoothstep(5.0, 11.0, rPx);\n" +
            "                bSum = mix(bSum, bSum * 0.56 + inner * 0.44, ringMix);\n" +
            "            }\n" +
            "            col = mix(col, bSum, clamp(rPx, 0.0, 1.0));\n" +
            "        }\n" +
            "\n" +
            "        // 4. Crystal vibrance inside refracted glass lens\n" +
            "        float luma = dot(col, float3(0.2126, 0.7152, 0.0722));\n" +
            "        col = saturate(mix(float3(luma), col, uKyantVibrance));\n" +
            "\n" +
            "        // 5. Independent translucent glass tint (stays 100% clear even when blur > 0!)\n" +
            "        col = mix(col, TINT_RGB, saturate(uKyantTint) * interior);\n" +
            "\n" +
            "        // 6. Razor-sharp Kyant0 meniscus rim + 3D inner depth + optional gyroscope caustics\n" +
            "        float rimStrength = max(uKyantRim, 0.0);\n" +
            "        float depthAmt = clamp(uKyantDepth, 0.0, 1.0);\n" +
            "        if (rimStrength > 0.02 || depthAmt > 0.02 || uEdgeLightType > 0) {\n" +
            "            float edgeBand = lerpClamped(-0.26, 0.0, d);\n" +
            "            float outerRim = pow(max(1.0 - cos(edgeBand * PI * 0.5), 1e-4), 1.65);\n" +
            "            float edgeW = clamp(uKyantEdgeSharp, 0.025, 0.16);\n" +
            "            float hairline = smoothstep(-edgeW, -0.004, d) * smoothstep(EPS, -0.007, d);\n" +
            "\n" +
            "            // 3D opposite inner bevel depth\n" +
            "            float shadowDot = max(dot(norm, float2(0.7071, 0.7071)), 0.0);\n" +
            "            col *= (1.0 - outerRim * shadowDot * 0.28 * depthAmt);\n" +
            "\n" +
            "            if (rimStrength > 0.02) {\n" +
            "                float gyro = 0.35;\n" +
            "                if (uKyantGyro > 0.5) {\n" +
            "                    float3 grad = float3(norm.x, -norm.y, 0.0);\n" +
            "                    float l1Len = length(uGeneratorLight1);\n" +
            "                    float l2Len = length(uGeneratorLight2);\n" +
            "                    float3 l1Dir = l1Len > 1e-5 ? (uGeneratorLight1 / l1Len) : float3(-0.7071, 0.7071, 0.0);\n" +
            "                    float3 l2Dir = l2Len > 1e-5 ? (uGeneratorLight2 / l2Len) : float3(0.7071, -0.7071, 0.0);\n" +
            "                    gyro = smoothstep(0.0, 1.0, (max(0.0, dot(grad, l1Dir)) + max(0.0, dot(grad, l2Dir)) + 0.35) / 1.7);\n" +
            "                }\n" +
            "                float tlSpec = pow(max(dot(norm, float2(-0.7071, -0.7071)), 1e-4), 2.2);\n" +
            "                float brSpec = pow(max(dot(norm, float2( 0.7071,  0.7071)), 1e-4), 2.8);\n" +
            "                float caustic = tlSpec * 1.25 + brSpec * 0.90;\n" +
            "                float specGain = saturate((gyro * 0.45 + caustic * 0.95) * rimStrength);\n" +
            "                float3 specCol = blendScreen(col, float3(0.96, 0.98, 1.0) * (0.46 + 0.40 * hairline));\n" +
            "                col = mix(col, specCol, saturate((outerRim * 0.72 + hairline * 0.95) * specGain));\n" +
            "            }\n" +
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
    private static volatile long sLastLiveSyncMs = 0L;

    private Kyant0ClockRenderer() {}

    // ---- Live Preference Getters ----

    public static boolean isEnabled() {
        return FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true)
                && FlagshipPrefs.isEnabled(FlagshipPrefs.KYANT_CLOCK_ENABLED, FlagshipPrefs.DEF_KYANT_CLOCK_ENABLED);
    }

    /** Refraction lens bend magnitude (0.0 .. 1.5). */
    public static float getRefractionFactor() {
        float raw = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT,
                FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_AMOUNT
        );
        return clamp(raw / 28f, 0f, 1.5f);
    }

    /** Inward SDF bevel band width (0.14 .. 1.0). */
    public static float getBevelBand() {
        float rawH = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT,
                FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_HEIGHT
        );
        return clamp(0.14f + (rawH / 40f) * 0.86f, 0.14f, 1.0f);
    }

    /** RGB chromatic dispersion UV offset (0.0 .. 0.036). */
    public static float getDispersionUv() {
        float rawCa = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION,
                FlagshipPrefs.DEF_KYANT_CLOCK_CHROMATIC_ABERRATION
        );
        return clamp(rawCa * 0.0032f, 0f, 0.036f);
    }

    /** Raw Backdrop Blur slider value (0 .. 32 px). */
    public static float getRawBlurRadius() {
        return clamp(FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS,
                FlagshipPrefs.DEF_KYANT_CLOCK_BLUR_RADIUS
        ), 0f, 32f);
    }

    /** Exact AGSL frost blur radius in pixels (0 .. 32 px; 0 = 0 extra texture fetches). */
    public static float getBlurPx() {
        return getRawBlurRadius();
    }

    /** Specular rim & caustic intensity (0 .. 2.4). */
    public static float getRimStrength() {
        float rawRim = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY,
                FlagshipPrefs.DEF_KYANT_CLOCK_RIM_INTENSITY
        );
        return clamp(rawRim, 0f, 2.4f);
    }

    /** 3D inner bevel depth shadow strength (0 .. 1.0). */
    public static float getDepthStrength() {
        if (!FlagshipPrefs.isEnabled(FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT, FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_EFFECT)) {
            return 0f;
        }
        return clamp(FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_DEPTH_STRENGTH,
                FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_STRENGTH
        ), 0f, 1.0f);
    }

    /** Meniscus hairline edge width (0.025 .. 0.16). Higher slider softness = wider glow edge. */
    public static float getEdgeWidth() {
        float rawSoft = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS,
                FlagshipPrefs.DEF_KYANT_CLOCK_EDGE_SOFTNESS
        );
        return clamp(0.025f + (rawSoft / 6f) * 0.135f, 0.025f, 0.16f);
    }

    /** Independent translucent glass tint opacity (0 .. 0.45). */
    public static float getTintOpacity() {
        float rawTint = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY,
                FlagshipPrefs.DEF_KYANT_CLOCK_TINT_OPACITY
        );
        return clamp(rawTint, 0f, 0.45f);
    }

    /** Color vibrance inside refracted digits (0.8 .. 2.0). */
    public static float getVibrance() {
        float rawVib = FlagshipPrefs.getFloat(
                FlagshipPrefs.KYANT_CLOCK_VIBRANCE,
                FlagshipPrefs.DEF_KYANT_CLOCK_VIBRANCE
        );
        return clamp(rawVib, 0.8f, 2.0f);
    }

    /** Live gyroscope sensor caustics toggle (1.0 = on, 0.0 = static diagonal). */
    public static float getGyroFlag() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.KYANT_CLOCK_GYRO_LIGHT, FlagshipPrefs.DEF_KYANT_CLOCK_GYRO_LIGHT)
                ? 1.0f : 0.0f;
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
        logDiag(null, "RT_OK(" + tag + ") v4 refr=" + getRefractionFactor()
                + " band=" + getBevelBand()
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
        if (origSetFloatUniform == null) {
            long now = SystemClock.uptimeMillis();
            if (now - sLastLiveSyncMs < 250L) return;
            sLastLiveSyncMs = now;
        }
        applyUniformsInternal(rtShader, origSetFloatUniform);
    }

    private static void setUniform(Object rtShader, Method orig, String name, float val) throws Throwable {
        if (orig != null) {
            XposedBridge.invokeOriginalMethod(orig, rtShader, new Object[]{name, val});
        } else if (rtShader instanceof RuntimeShader) {
            ((RuntimeShader) rtShader).setFloatUniform(name, val);
        }
    }

    private static void applyUniformsInternal(Object rtShader, Method origSetFloatUniform) {
        if (rtShader == null || Boolean.TRUE.equals(IN_UNIFORM_APPLY.get())) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        IN_UNIFORM_APPLY.set(Boolean.TRUE);
        try {
            setUniform(rtShader, origSetFloatUniform, "uKyantRefraction", getRefractionFactor());
            setUniform(rtShader, origSetFloatUniform, "uKyantBand", getBevelBand());
            setUniform(rtShader, origSetFloatUniform, "uKyantDispersion", getDispersionUv());
            setUniform(rtShader, origSetFloatUniform, "uKyantBlur", getBlurPx());
            setUniform(rtShader, origSetFloatUniform, "uKyantRim", getRimStrength());
            setUniform(rtShader, origSetFloatUniform, "uKyantDepth", getDepthStrength());
            setUniform(rtShader, origSetFloatUniform, "uKyantEdgeSharp", getEdgeWidth());
            setUniform(rtShader, origSetFloatUniform, "uKyantTint", getTintOpacity());
            setUniform(rtShader, origSetFloatUniform, "uKyantVibrance", getVibrance());
            setUniform(rtShader, origSetFloatUniform, "uKyantGyro", getGyroFlag());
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
