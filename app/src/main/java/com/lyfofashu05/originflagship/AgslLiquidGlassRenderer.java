package com.lyfofashu05.originflagship;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Unified Android 16-17 Native Liquid Glass Renderer.
 *
 * Uses official Android graphics & windowing APIs instead of Vivo's unoptimized blur stack:
 *  - RenderEffect.createBlurEffect (Skia/Ganesh GPU blur)
 *  - RenderEffect.createRuntimeShaderEffect + createChainEffect (AGSL SDF refraction lens)
 *  - ViewRootImpl.createBackgroundBlurDrawable & Window.setBackgroundBlurRadius (live cross-window blur)
 *  - Downsampled, FPS-throttled backdrop capture for canvas-based glass surfaces
 */
public final class AgslLiquidGlassRenderer {

    private static final String TAG = "LiquidGlassEngine";
    private static final float WALLPAPER_SCALE = 0.5f;
    private static final int TAG_RIM_ATTACHED = 0x7F0A1609;
    private static final int TAG_SYS_BLUR_DRAWABLE = 0x7F0A1610;

    // 1:1 Liquid Glass AGSL refraction + chromatic dispersion + vibrance + frosted tint + specular rim
    private static final String LIQUID_LENS_AGSL =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float cornerRadius;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float depthEffect;\n" +
            "uniform float chromaticAberration;\n" +
            "uniform float vibrance;\n" +
            "uniform float tintOpacity;\n" +
            "uniform float rimIntensity;\n" +
            "uniform float darkMode;\n" +
            "uniform float alphaScale;\n" +
            "\n" +
            "float sdRoundedRectangle(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    float outside = length(max(cornerCoord, 0.0));\n" +
            "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n" +
            "    return outside + inside - radius;\n" +
            "}\n" +
            "\n" +
            "float2 gradSdRoundedRectangle(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 inner = max(halfSize - float2(radius), float2(0.001));\n" +
            "    float2 q = abs(coord) - inner;\n" +
            "    float2 s = float2(coord.x >= 0.0 ? 1.0 : -1.0, coord.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    if (q.x >= 0.0 && q.y >= 0.0) {\n" +
            "        return normalize(q + float2(1e-5)) * s;\n" +
            "    }\n" +
            "    return (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);\n" +
            "}\n" +
            "\n" +
            "float circleMap(float x) {\n" +
            "    return 1.0 - sqrt(max(1.0 - x * x, 0.0));\n" +
            "}\n" +
            "\n" +
            "half4 sampleClamped(float2 uv) {\n" +
            "    return content.eval(clamp(uv, float2(0.5), max(size - float2(0.5), float2(1.0))));\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(cornerRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 centered = coord - halfSize;\n" +
            "    float d = sdRoundedRectangle(centered, halfSize, r);\n" +
            "\n" +
            "    float edgeAlpha = smoothstep(0.6, -0.6, d);\n" +
            "    if (edgeAlpha <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float rh = max(refractionHeight, 1.0);\n" +
            "    float edgeRatio = clamp(1.0 + d / rh, 0.0, 1.0);\n" +
            "    float2 grad = gradSdRoundedRectangle(centered, halfSize, r);\n" +
            "    float2 nSmooth = normalize(mix(grad, normalize(centered + float2(1e-5)), 0.35));\n" +
            "    float2 refractDir = (depthEffect > 0.5) ? nSmooth : grad;\n" +
            "\n" +
            "    float dispMag = circleMap(edgeRatio) * refractionAmount;\n" +
            "    float2 baseUv = coord + refractDir * dispMag;\n" +
            "\n" +
            "    float ca = chromaticAberration * circleMap(edgeRatio);\n" +
            "    half4 cR = sampleClamped(baseUv + refractDir * ca);\n" +
            "    half4 cG = sampleClamped(baseUv);\n" +
            "    half4 cB = sampleClamped(baseUv - refractDir * ca);\n" +
            "\n" +
            "    half3 rgb = half3(cR.r, cG.g, cB.b);\n" +
            "    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    rgb = clamp(mix(half3(luma), rgb, half(vibrance)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    half3 tintRgb = mix(half3(1.0, 1.0, 1.0), half3(0.06, 0.09, 0.14), half(darkMode));\n" +
            "    rgb = mix(rgb, tintRgb, half(clamp(tintOpacity, 0.0, 0.85)));\n" +
            "\n" +
            "    if (rimIntensity > 0.01) {\n" +
            "        float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "        float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "        float tlArc = pow(smoothstep(0.38, 0.98, dot(nSmooth, tlDir)), 2.2);\n" +
            "        float brArc = pow(smoothstep(0.44, 0.98, dot(nSmooth, brDir)), 2.4);\n" +
            "        float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "        float inward = max(-d, 0.0);\n" +
            "        float rimGain = clamp((exp(-pow(inward / 4.2, 1.75)) + exp(-pow(inward / 11.0, 1.6)) * 0.30) * arcWeight * 0.48 * rimIntensity, 0.0, 0.65);\n" +
            "        half3 rimColor = clamp(rgb * half(1.28) + half3(0.16, 0.19, 0.24), half3(0.0), half3(1.0));\n" +
            "        rgb = mix(rgb, rimColor, half(rimGain));\n" +
            "    }\n" +
            "\n" +
            "    float outAlpha = edgeAlpha * clamp(alphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(rgb, half3(0.0), half3(1.0)) * half(outAlpha), half(outAlpha));\n" +
            "}\n";

    private static final String LIQUID_RIM_AGSL =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDarkBg;\n" +
            "uniform float uAlphaScale;\n" +
            "\n" +
            "float sdRoundedRectangle(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    return length(max(cornerCoord, 0.0)) + min(max(cornerCoord.x, cornerCoord.y), 0.0) - radius;\n" +
            "}\n" +
            "\n" +
            "float2 smoothGlassNormal(float2 rel, float2 halfSize, float r) {\n" +
            "    float2 inner = max(halfSize - float2(r), float2(0.001));\n" +
            "    float2 q = abs(rel) - inner;\n" +
            "    float2 s = float2(rel.x >= 0.0 ? 1.0 : -1.0, rel.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    float2 grad = (max(q.x, q.y) > 0.0)\n" +
            "        ? s * max(q, float2(0.0))\n" +
            "        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));\n" +
            "    float len = length(grad);\n" +
            "    float2 nBox = len > 0.0001 ? (grad / len) : float2(0.0, -1.0);\n" +
            "    return normalize(mix(nBox, normalize(rel + float2(0.0001)), 0.36));\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float d = sdRoundedRectangle(rel, halfSize, r);\n" +
            "    float aa = smoothstep(0.75, -0.75, d);\n" +
            "    if (aa <= 0.001 || d < -22.0) return half4(0.0);\n" +
            "\n" +
            "    float2 n2 = smoothGlassNormal(rel, halfSize, r);\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(smoothstep(0.38, 0.98, dot(n2, tlDir)), 2.2);\n" +
            "    float brArc = pow(smoothstep(0.44, 0.98, dot(n2, brDir)), 2.4);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    float inward = max(-d, 0.0);\n" +
            "    float rimCore = exp(-pow(inward / 4.2, 1.75));\n" +
            "    float rimFeather = exp(-pow(inward / 11.0, 1.6)) * 0.34;\n" +
            "    float alpha = clamp((rimCore + rimFeather) * arcWeight * 0.46, 0.0, 0.58) * aa * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    half3 rimColor = mix(half3(0.95, 0.98, 1.0), half3(0.86, 0.93, 1.0), half(uDarkBg));\n" +
            "    return half4(rimColor * half(alpha), half(alpha));\n" +
            "}\n";

    private static final class BackdropHolder {
        Bitmap bitmap;
        Canvas canvas;
        BitmapShader shader;
        final Matrix shaderMatrix = new Matrix();
        int lastW = 0;
        int lastH = 0;
        long lastCaptureMs = 0L;
        float lastScale = 0f;
        boolean hookedPreDraw = false;
        boolean includeWorkspace = false;
    }

    private static volatile RuntimeShader sLensShader = null;
    private static volatile RuntimeShader sRimShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sWpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final WeakHashMap<View, BackdropHolder> sHolders = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> sCapturingBackdrop = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };

    private static volatile Bitmap sScaledWp = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile int sWpId = -1;
    private static volatile long sLastWpCheckMs = 0L;

    private AgslLiquidGlassRenderer() {}

    // ---- Live Liquid Glass Engine Config Getters ----

    public static String getEngineMode() {
        String mode = FlagshipPrefs.getString(FlagshipPrefs.LG_ENGINE_MODE, FlagshipPrefs.DEF_LG_ENGINE_MODE);
        if (FlagshipPrefs.LG_MODE_SYSTEM_BLUR.equals(mode) || FlagshipPrefs.LG_MODE_STOCK.equals(mode)) {
            return mode;
        }
        return FlagshipPrefs.LG_MODE_LIQUID;
    }

    public static boolean isEngineActive() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.BASE_MASTER, true)
                && !FlagshipPrefs.LG_MODE_STOCK.equals(getEngineMode());
    }

    public static boolean shouldReplaceVivoBlur() {
        return isEngineActive()
                && FlagshipPrefs.isEnabled(FlagshipPrefs.LG_REPLACE_VIVO_BLUR, FlagshipPrefs.DEF_LG_REPLACE_VIVO_BLUR);
    }

    public static boolean useSystemBgBlur() {
        return isEngineActive()
                && FlagshipPrefs.isEnabled(FlagshipPrefs.LG_USE_SYSTEM_BG_BLUR, FlagshipPrefs.DEF_LG_USE_SYSTEM_BG_BLUR);
    }

    public static boolean useRefraction() {
        return isEngineActive()
                && FlagshipPrefs.LG_MODE_LIQUID.equals(getEngineMode())
                && FlagshipPrefs.isEnabled(FlagshipPrefs.LG_USE_REFRACTION, FlagshipPrefs.DEF_LG_USE_REFRACTION);
    }

    public static boolean useRim() {
        return isEngineActive()
                && FlagshipPrefs.isEnabled(FlagshipPrefs.LG_USE_RIM, FlagshipPrefs.DEF_LG_USE_RIM);
    }

    public static float getBlurRadiusPx() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LG_BLUR_RADIUS_PX, FlagshipPrefs.DEF_LG_BLUR_RADIUS_PX), 0f, 60f);
    }

    public static float getRenderScale() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LG_RENDER_SCALE, FlagshipPrefs.DEF_LG_RENDER_SCALE), 0.15f, 0.55f);
    }

    public static int getFpsLimit() {
        return Math.max(0, Math.min(120, FlagshipPrefs.getInt(FlagshipPrefs.LG_FPS_LIMIT, FlagshipPrefs.DEF_LG_FPS_LIMIT)));
    }

    public static long getCaptureIntervalMs() {
        int fps = getFpsLimit();
        if (fps <= 0) return 16L;
        return Math.max(8L, Math.min(100L, Math.round(1000.0 / fps)));
    }

    public static float getGlassOpacity() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LG_GLASS_OPACITY, FlagshipPrefs.DEF_LG_GLASS_OPACITY), 0f, 0.65f);
    }

    public static float getRefractionStrength() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LG_REFRACTION_STRENGTH, FlagshipPrefs.DEF_LG_REFRACTION_STRENGTH), 0f, 2.5f);
    }

    public static float getChromaticAberration() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LG_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_LG_CHROMATIC_ABERRATION), 0f, 10f);
    }

    public static float getVibrance() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LG_VIBRANCE, FlagshipPrefs.DEF_LG_VIBRANCE), 1.0f, 1.7f);
    }

    public static Map<String, Object> buildLiquidPresetMap(String preset) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(FlagshipPrefs.RENDERER_PRESET, preset);
        m.put(FlagshipPrefs.LG_REPLACE_VIVO_BLUR, true);
        m.put(FlagshipPrefs.LG_USE_SYSTEM_BG_BLUR, true);
        m.put(FlagshipPrefs.LG_USE_RIM, true);

        if (FlagshipPrefs.PRESET_ULTRA_SMOOTH.equals(preset)) {
            m.put(FlagshipPrefs.LG_ENGINE_MODE, FlagshipPrefs.LG_MODE_SYSTEM_BLUR);
            m.put(FlagshipPrefs.LG_USE_REFRACTION, false);
            m.put(FlagshipPrefs.LG_BLUR_RADIUS_PX, 12f);
            m.put(FlagshipPrefs.LG_RENDER_SCALE, 0.18f);
            m.put(FlagshipPrefs.LG_FPS_LIMIT, 30);
            m.put(FlagshipPrefs.LG_GLASS_OPACITY, 0.16f);
            m.put(FlagshipPrefs.LG_REFRACTION_STRENGTH, 0.0f);
            m.put(FlagshipPrefs.LG_CHROMATIC_ABERRATION, 0.0f);
            m.put(FlagshipPrefs.LG_VIBRANCE, 1.18f);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, 0.85f);
        } else if (FlagshipPrefs.PRESET_SMOOTH_GLASS.equals(preset)) {
            m.put(FlagshipPrefs.LG_ENGINE_MODE, FlagshipPrefs.LG_MODE_LIQUID);
            m.put(FlagshipPrefs.LG_USE_REFRACTION, true);
            m.put(FlagshipPrefs.LG_BLUR_RADIUS_PX, 28f);
            m.put(FlagshipPrefs.LG_RENDER_SCALE, 0.35f);
            m.put(FlagshipPrefs.LG_FPS_LIMIT, 60);
            m.put(FlagshipPrefs.LG_GLASS_OPACITY, 0.13f);
            m.put(FlagshipPrefs.LG_REFRACTION_STRENGTH, 1.25f);
            m.put(FlagshipPrefs.LG_CHROMATIC_ABERRATION, 3.0f);
            m.put(FlagshipPrefs.LG_VIBRANCE, 1.38f);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, 1.20f);
        } else if (FlagshipPrefs.PRESET_FLAGSHIP.equals(preset)) {
            m.put(FlagshipPrefs.LG_ENGINE_MODE, FlagshipPrefs.LG_MODE_LIQUID);
            m.put(FlagshipPrefs.LG_USE_REFRACTION, true);
            m.put(FlagshipPrefs.LG_BLUR_RADIUS_PX, 42f);
            m.put(FlagshipPrefs.LG_RENDER_SCALE, 0.50f);
            m.put(FlagshipPrefs.LG_FPS_LIMIT, 0);
            m.put(FlagshipPrefs.LG_GLASS_OPACITY, 0.11f);
            m.put(FlagshipPrefs.LG_REFRACTION_STRENGTH, 1.75f);
            m.put(FlagshipPrefs.LG_CHROMATIC_ABERRATION, 4.5f);
            m.put(FlagshipPrefs.LG_VIBRANCE, 1.48f);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, 1.45f);
        } else {
            m.put(FlagshipPrefs.RENDERER_PRESET, FlagshipPrefs.PRESET_BALANCED);
            m.put(FlagshipPrefs.LG_ENGINE_MODE, FlagshipPrefs.DEF_LG_ENGINE_MODE);
            m.put(FlagshipPrefs.LG_USE_REFRACTION, FlagshipPrefs.DEF_LG_USE_REFRACTION);
            m.put(FlagshipPrefs.LG_BLUR_RADIUS_PX, FlagshipPrefs.DEF_LG_BLUR_RADIUS_PX);
            m.put(FlagshipPrefs.LG_RENDER_SCALE, FlagshipPrefs.DEF_LG_RENDER_SCALE);
            m.put(FlagshipPrefs.LG_FPS_LIMIT, FlagshipPrefs.DEF_LG_FPS_LIMIT);
            m.put(FlagshipPrefs.LG_GLASS_OPACITY, FlagshipPrefs.DEF_LG_GLASS_OPACITY);
            m.put(FlagshipPrefs.LG_REFRACTION_STRENGTH, FlagshipPrefs.DEF_LG_REFRACTION_STRENGTH);
            m.put(FlagshipPrefs.LG_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_LG_CHROMATIC_ABERRATION);
            m.put(FlagshipPrefs.LG_VIBRANCE, FlagshipPrefs.DEF_LG_VIBRANCE);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, FlagshipPrefs.DEF_RIM_INTENSITY);
        }
        return m;
    }

    // ---- Core Utility Helpers ----

    public static boolean isCapturingBackdrop() {
        return Boolean.TRUE.equals(sCapturingBackdrop.get());
    }

    public static boolean isDarkTheme(View v) {
        if (v == null || v.getResources() == null) return false;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    private static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    private static RuntimeShader getLensShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sLensShader == null) {
            try {
                sLensShader = new RuntimeShader(LIQUID_LENS_AGSL);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": Lens AGSL compile failed: " + t);
            }
        }
        return sLensShader;
    }

    private static RuntimeShader getRimShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sRimShader == null) {
            try {
                sRimShader = new RuntimeShader(LIQUID_RIM_AGSL);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": Rim AGSL compile failed: " + t);
            }
        }
        return sRimShader;
    }

    // ---- Android 12-16+ Native RenderEffect & System Background Blur APIs ----

    /**
     * Builds a real Android GPU RenderEffect (Gaussian blur + optional AGSL refraction lens).
     */
    public static RenderEffect createGlassRenderEffect(float w, float h, float cornerRadius, boolean darkMode, float alphaScale) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isEngineActive()) return null;
        float blurPx = getBlurRadiusPx();
        RenderEffect blur = blurPx > 0.25f
                ? RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                : null;

        if (!useRefraction() || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || w <= 4f || h <= 4f) {
            return blur;
        }
        RuntimeShader lens = getLensShader();
        if (lens == null) return blur;

        float refStrength = getRefractionStrength();
        float r = Math.max(1f, Math.min(cornerRadius, Math.min(w, h) * 0.5f));
        lens.setFloatUniform("size", w, h);
        lens.setFloatUniform("cornerRadius", r);
        lens.setFloatUniform("refractionHeight", Math.max(12f, Math.min(r * 0.85f, 36f)));
        lens.setFloatUniform("refractionAmount", 14f * refStrength);
        lens.setFloatUniform("depthEffect", 1.0f);
        lens.setFloatUniform("chromaticAberration", getChromaticAberration());
        lens.setFloatUniform("vibrance", getVibrance());
        lens.setFloatUniform("tintOpacity", getGlassOpacity());
        lens.setFloatUniform("rimIntensity", useRim() ? RendererTuner.getRimIntensity() : 0f);
        lens.setFloatUniform("darkMode", darkMode ? 1.0f : 0.0f);
        lens.setFloatUniform("alphaScale", clamp(alphaScale, 0f, 1f));

        RenderEffect lensEffect = RenderEffect.createRuntimeShaderEffect(lens, "content");
        if (blur != null) {
            return RenderEffect.createChainEffect(lensEffect, blur);
        }
        return lensEffect;
    }

    /**
     * Applies live Android 16-17 Liquid Glass RenderEffect to a view whose own content is the backdrop.
     * Safe for cards/containers with pre-blurred or backdrop-layer children.
     */
    public static void applyLiveRefractionEffect(View target, float radiusPx) {
        if (target == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        if (!isEngineActive() || !useRefraction()) {
            target.setRenderEffect(null);
            return;
        }
        int w = target.getWidth();
        int h = target.getHeight();
        if (w <= 16 || h <= 16) return;
        try {
            // Only apply refraction lens without double-blurring foreground text on content views.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                RuntimeShader lens = getLensShader();
                if (lens != null) {
                    float refStrength = getRefractionStrength();
                    float r = Math.max(1f, Math.min(radiusPx > 0f ? radiusPx : dp(target, 24f), Math.min(w, h) * 0.5f));
                    lens.setFloatUniform("size", w, h);
                    lens.setFloatUniform("cornerRadius", r);
                    lens.setFloatUniform("refractionHeight", Math.max(10f, Math.min(r * 0.8f, 32f)));
                    lens.setFloatUniform("refractionAmount", 10f * refStrength);
                    lens.setFloatUniform("depthEffect", 1.0f);
                    lens.setFloatUniform("chromaticAberration", getChromaticAberration() * 0.65f);
                    lens.setFloatUniform("vibrance", getVibrance());
                    lens.setFloatUniform("tintOpacity", getGlassOpacity() * 0.5f);
                    lens.setFloatUniform("rimIntensity", useRim() ? RendererTuner.getRimIntensity() : 0f);
                    lens.setFloatUniform("darkMode", isDarkTheme(target) ? 1.0f : 0.0f);
                    lens.setFloatUniform("alphaScale", target.getAlpha());
                    target.setRenderEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"));
                    return;
                }
            }
            target.setRenderEffect(null);
        } catch (Throwable ignored) {}
    }

    /**
     * Uses Android's native system cross-window blur (ViewRootImpl.createBackgroundBlurDrawable)
     * with our configured radius & corner radius — zero Vivo blur stack calls.
     */
    public static boolean applySystemBackgroundBlur(View target, float cornerRadiusPx) {
        if (target == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
        if (!useSystemBgBlur()) {
            removeSystemBackgroundBlur(target);
            return false;
        }
        try {
            Object existing = target.getTag(TAG_SYS_BLUR_DRAWABLE);
            Drawable blurDrawable = (existing instanceof Drawable) ? (Drawable) existing : null;
            if (blurDrawable == null) {
                Method getViewRoot = View.class.getMethod("getViewRootImpl");
                Object viewRoot = getViewRoot.invoke(target);
                if (viewRoot == null) {
                    if (target.isAttachedToWindow()) return false;
                    target.post(() -> applySystemBackgroundBlur(target, cornerRadiusPx));
                    return false;
                }
                Method createBbd = viewRoot.getClass().getMethod("createBackgroundBlurDrawable");
                Object bbdObj = createBbd.invoke(viewRoot);
                if (!(bbdObj instanceof Drawable)) return false;
                blurDrawable = (Drawable) bbdObj;
                target.setTag(TAG_SYS_BLUR_DRAWABLE, blurDrawable);

                Drawable origBg = target.getBackground();
                if (origBg != null) {
                    target.setBackground(new LayerDrawable(new Drawable[]{blurDrawable, origBg}));
                } else {
                    target.setBackground(blurDrawable);
                }
            }

            int blurRadius = Math.max(0, Math.round(getBlurRadiusPx()));
            Class<?> bbdCls = blurDrawable.getClass();
            bbdCls.getMethod("setBlurRadius", int.class).invoke(blurDrawable, blurRadius);
            if (cornerRadiusPx > 0f) {
                bbdCls.getMethod("setCornerRadius", float.class).invoke(blurDrawable, cornerRadiusPx);
            }
            int tintColor = isDarkTheme(target)
                    ? Color.argb(Math.round(getGlassOpacity() * 255f), 16, 22, 34)
                    : Color.argb(Math.round(getGlassOpacity() * 255f), 255, 255, 255);
            bbdCls.getMethod("setColor", int.class).invoke(blurDrawable, tintColor);
            target.invalidate();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void removeSystemBackgroundBlur(View target) {
        if (target == null) return;
        Object existing = target.getTag(TAG_SYS_BLUR_DRAWABLE);
        if (existing instanceof Drawable) {
            try {
                existing.getClass().getMethod("setBlurRadius", int.class).invoke(existing, 0);
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Applies Android's official Window.setBackgroundBlurRadius API.
     */
    public static void applyWindowBackgroundBlur(Window window) {
        if (window == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            int radius = useSystemBgBlur() ? Math.max(0, Math.round(getBlurRadiusPx())) : 0;
            window.setBackgroundBlurRadius(radius);
            WindowManager.LayoutParams lp = window.getAttributes();
            if (lp != null) {
                lp.setBlurBehindRadius(Math.round(radius * 0.6f));
                window.setAttributes(lp);
            }
        } catch (Throwable ignored) {}
    }

    // ---- Wallpaper & Downsampled Backdrop Capture ----

    private static synchronized Bitmap ensureWallpaperBitmap(View anchor) {
        if (anchor == null || anchor.getContext() == null) return sScaledWp;
        int sw = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().widthPixels : 1080;
        int sh = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().heightPixels : 2400;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        Context appCtx = anchor.getContext().getApplicationContext();
        int curId = sWpId;
        long now = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (now - sLastWpCheckMs > 1500L || sScaledWp == null)) {
            sLastWpCheckMs = now;
            try {
                curId = WallpaperManager.getInstance(appCtx).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            } catch (Throwable ignored) {}
        }

        if (sScaledWp != null && !sScaledWp.isRecycled() && sWpW == sw && sWpH == sh && curId == sWpId) {
            return sScaledWp;
        }

        Bitmap raw = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(appCtx);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ParcelFileDescriptor pfd = null;
                try {
                    pfd = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM);
                    if (pfd != null) {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                        raw = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
                }
            }
            if (raw == null) {
                Drawable d = null;
                try { d = wm.peekDrawable(); } catch (Throwable ignored) {}
                if (d == null) try { d = wm.getDrawable(); } catch (Throwable ignored) {}
                if (d instanceof BitmapDrawable) {
                    Bitmap b = ((BitmapDrawable) d).getBitmap();
                    if (b != null && !b.isRecycled()) raw = b.copy(Bitmap.Config.ARGB_8888, false);
                }
            }
        } catch (Throwable ignored) {}

        if (raw == null || raw.isRecycled() || raw.getWidth() <= 16 || raw.getHeight() <= 16) {
            return sScaledWp;
        }

        try {
            int tw = Math.max(16, Math.round(sw * WALLPAPER_SCALE));
            int th = Math.max(16, Math.round(sh * WALLPAPER_SCALE));
            Bitmap scaled = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(scaled);
            float scale = Math.max((float) tw / raw.getWidth(), (float) th / raw.getHeight());
            float dx = (tw - raw.getWidth() * scale) * 0.5f;
            float dy = (th - raw.getHeight() * scale) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            sc.drawBitmap(raw, m, sWpPaint);
            raw.recycle();

            sScaledWp = scaled;
            sWpW = sw;
            sWpH = sh;
            sWpId = curId;
        } catch (Throwable ignored) {}

        return sScaledWp;
    }

    private static View findPopupRoot(View v) {
        View cur = v;
        while (cur != null) {
            String cn = cur.getClass().getName();
            if (cn.contains("PopupContainerWithArrow") || cn.contains("ArrowPopup")) {
                return cur;
            }
            if (cur.getParent() instanceof View) {
                cur = (View) cur.getParent();
            } else {
                break;
            }
        }
        return null;
    }

    private static boolean shouldCaptureWorkspace(View host) {
        if (host == null) return false;
        String cn = host.getClass().getName();
        return !cn.contains("NinePatchInsideBlurView") && !cn.contains("OriginFolderIconBlurView");
    }

    private static BackdropHolder ensurePreDrawCapture(final View host) {
        BackdropHolder holder;
        synchronized (sHolders) {
            holder = sHolders.get(host);
            if (holder == null) {
                holder = new BackdropHolder();
                holder.includeWorkspace = shouldCaptureWorkspace(host);
                sHolders.put(host, holder);
            }
        }

        if (!holder.hookedPreDraw && host.isAttachedToWindow()) {
            holder.hookedPreDraw = true;
            final BackdropHolder hRef = holder;
            host.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (!isEngineActive() || isCapturingBackdrop() || !host.isAttachedToWindow() || host.getVisibility() != View.VISIBLE) {
                        return true;
                    }
                    long now = SystemClock.uptimeMillis();
                    if (now - hRef.lastCaptureMs < getCaptureIntervalMs() && hRef.shader != null) {
                        return true;
                    }
                    int w = host.getWidth();
                    int h = host.getHeight();
                    if (w <= 8 || h <= 8) return true;

                    try {
                        float effScale = getRenderScale();
                        int bw = Math.max(4, Math.round(w * effScale));
                        int bh = Math.max(4, Math.round(h * effScale));
                        if (hRef.bitmap == null || hRef.bitmap.isRecycled()
                                || hRef.bitmap.getWidth() != bw || hRef.bitmap.getHeight() != bh
                                || Math.abs(hRef.lastScale - effScale) > 0.01f) {
                            hRef.bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                            hRef.canvas = new Canvas(hRef.bitmap);
                            hRef.shader = new BitmapShader(hRef.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                            hRef.shaderMatrix.setScale(1f / effScale, 1f / effScale);
                            hRef.shader.setLocalMatrix(hRef.shaderMatrix);
                            hRef.lastScale = effScale;
                        }
                        hRef.lastW = w;
                        hRef.lastH = h;
                        hRef.lastCaptureMs = now;

                        int[] screenLoc = new int[2];
                        host.getLocationOnScreen(screenLoc);

                        hRef.bitmap.eraseColor(isDarkTheme(host) ? 0xFF101824 : 0xFFE8F0F8);

                        Bitmap wp = ensureWallpaperBitmap(host);
                        if (wp != null && !wp.isRecycled()) {
                            int saveWp = hRef.canvas.save();
                            float sRatio = effScale / WALLPAPER_SCALE;
                            hRef.canvas.scale(sRatio, sRatio);
                            hRef.canvas.translate(-screenLoc[0] * WALLPAPER_SCALE, -screenLoc[1] * WALLPAPER_SCALE);
                            hRef.canvas.drawBitmap(wp, 0f, 0f, sWpPaint);
                            hRef.canvas.restoreToCount(saveWp);
                        }

                        if (hRef.includeWorkspace) {
                            View root = host.getRootView();
                            if (root != null && root != host) {
                                int[] hostWin = new int[2];
                                int[] rootWin = new int[2];
                                host.getLocationInWindow(hostWin);
                                root.getLocationInWindow(rootWin);
                                float dx = hostWin[0] - rootWin[0];
                                float dy = hostWin[1] - rootWin[1];

                                View popupRoot = findPopupRoot(host);
                                float prevAlpha = popupRoot != null ? popupRoot.getAlpha() : 1f;
                                int saveRoot = hRef.canvas.save();
                                hRef.canvas.scale(effScale, effScale);
                                hRef.canvas.translate(-dx, -dy);

                                sCapturingBackdrop.set(Boolean.TRUE);
                                try {
                                    if (popupRoot != null) popupRoot.setAlpha(0f);
                                    root.draw(hRef.canvas);
                                } finally {
                                    if (popupRoot != null) popupRoot.setAlpha(prevAlpha);
                                    sCapturingBackdrop.set(Boolean.FALSE);
                                    hRef.canvas.restoreToCount(saveRoot);
                                }
                            }
                        }
                    } catch (Throwable t) {
                        sCapturingBackdrop.set(Boolean.FALSE);
                    }
                    return true;
                }
            });
        }
        return holder;
    }

    // ---- Primary Liquid Glass Canvas Draw (1:1 AGSL Lens + Blurred Backdrop) ----

    public static void drawLiquidGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        if (!isEngineActive() || isCapturingBackdrop()) return;

        float w = r - l;
        float h = b - t;
        float effRadius = (radius > 0f) ? radius : Math.min(h * 0.34f, dp(host, 28f));
        boolean dark = isDarkTheme(host);

        // 1. Prefer ZERO-COPY live system HardwareBuffer backdrop from LayerRecorder!
        BitmapShader backdropShader = null;
        if (Kyant0SystemBackdrop.hasFreshBackdrop()) {
            backdropShader = Kyant0SystemBackdrop.getAlignedShaderForView(host, l, t, new Matrix());
        }
        // 2. Fallback to downsampled pre-draw capture if no LayerRecorder buffer is available
        if (backdropShader == null) {
            BackdropHolder holder = ensurePreDrawCapture(host);
            if (holder != null && holder.shader != null && holder.bitmap != null && !holder.bitmap.isRecycled()) {
                backdropShader = holder.shader;
            }
        }
        if (backdropShader == null) {
            // Fast translucent glass fallback before first backdrop frame
            int tint = dark
                    ? Color.argb(Math.round(Math.min(1f, getGlassOpacity() + 0.14f) * 255f * alphaScale), 18, 26, 40)
                    : Color.argb(Math.round(Math.min(1f, getGlassOpacity() + 0.16f) * 255f * alphaScale), 245, 250, 255);
            sPaint.setShader(null);
            sPaint.setColor(tint);
            canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sPaint);
            drawSoftRefractedRim(canvas, host, l, t, r, b, effRadius, alphaScale);
            return;
        }

        // Mode 1: Pure System Blur fallback (no refraction shader cost)
        if (!useRefraction() || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            int save = canvas.save();
            canvas.translate(l, t);
            sPaint.setShader(backdropShader);
            sPaint.setAlpha(Math.round(clamp(alphaScale, 0f, 1f) * 255f));
            canvas.drawRoundRect(0f, 0f, w, h, effRadius, effRadius, sPaint);
            sPaint.setShader(null);
            sPaint.setAlpha(Math.round(clamp(getGlassOpacity() * alphaScale, 0f, 0.85f) * 255f));
            sPaint.setColor(dark ? 0xFF0E1522 : 0xFFFFFFFF);
            canvas.drawRoundRect(0f, 0f, w, h, effRadius, effRadius, sPaint);
            sPaint.setAlpha(255);
            canvas.restoreToCount(save);
            drawSoftRefractedRim(canvas, host, l, t, r, b, effRadius, alphaScale);
            return;
        }

        // Mode 2: Full 1:1 Kyant0 AGSL Liquid Glass Lens + Chromatic Dispersion + Vibrance + Rim
        RuntimeShader lens = getLensShader();
        if (lens == null) {
            drawSoftRefractedRim(canvas, host, l, t, r, b, effRadius, alphaScale);
            return;
        }

        lens.setInputShader("content", backdropShader);
        lens.setFloatUniform("size", w, h);
        lens.setFloatUniform("cornerRadius", effRadius);
        lens.setFloatUniform("refractionHeight", Math.max(12f, Math.min(effRadius * 0.85f, 36f)));
        lens.setFloatUniform("refractionAmount", 14f * getRefractionStrength());
        lens.setFloatUniform("depthEffect", 1.0f);
        lens.setFloatUniform("chromaticAberration", getChromaticAberration());
        lens.setFloatUniform("vibrance", getVibrance());
        lens.setFloatUniform("tintOpacity", getGlassOpacity());
        lens.setFloatUniform("rimIntensity", useRim() ? RendererTuner.getRimIntensity() : 0f);
        lens.setFloatUniform("darkMode", dark ? 1.0f : 0.0f);
        lens.setFloatUniform("alphaScale", clamp(alphaScale, 0f, 1f));

        int save = canvas.save();
        canvas.translate(l, t);
        sPaint.setShader(lens);
        sPaint.setAlpha(255);
        canvas.drawRoundRect(0f, 0f, w, h, effRadius, effRadius, sPaint);
        sPaint.setShader(null);
        canvas.restoreToCount(save);
    }

    public static void drawSoftRefractedRim(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (!useRim()) return;
        float rimScale = RendererTuner.getRimIntensity();
        float finalAlpha = Math.max(0f, Math.min(1f, alphaScale * rimScale));
        if (canvas == null || r <= l || b <= t || finalAlpha <= 0.01f || isCapturingBackdrop()) return;
        RuntimeShader shader = getRimShader();
        if (shader == null) return;

        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(host, 28f));
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", finalAlpha);

        sPaint.setShader(shader);
        sPaint.setAlpha(255);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sPaint);
        sPaint.setShader(null);
    }

    public static boolean injectRimIntoPaintBefore(
            XC_MethodHook.MethodHookParam param,
            View host,
            Paint p,
            float l, float t, float r, float b,
            float drawRx,
            float fallbackRadius) {
        if (p == null || isCapturingBackdrop() || !useRim()) return false;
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

    public static void attachForegroundRim(final View target, final float radDp) {
        if (target == null) return;
        if (Boolean.TRUE.equals(target.getTag(TAG_RIM_ATTACHED))) return;
        target.setTag(TAG_RIM_ATTACHED, Boolean.TRUE);

        target.setElevation(dp(target, 10f));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            target.setOutlineAmbientShadowColor(0x24000000);
            target.setOutlineSpotShadowColor(0x34000000);
        }
        target.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                if (view.getWidth() > 0 && view.getHeight() > 0) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(view, radDp));
                }
            }
        });
        if (target.getParent() instanceof ViewGroup) {
            ((ViewGroup) target.getParent()).setClipChildren(false);
            ((ViewGroup) target.getParent()).setClipToPadding(false);
        }

        final Drawable origBg = target.getBackground();
        target.setBackground(new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                if (isCapturingBackdrop()) return;
                if (origBg != null) {
                    origBg.setBounds(getBounds());
                    origBg.draw(canvas);
                }
                if (!isEngineActive()) return;
                if (target.getVisibility() != View.VISIBLE || target.getAlpha() <= 0.05f) return;
                Rect b = getBounds();
                int w = b.width() > 0 ? b.width() : target.getWidth();
                int h = b.height() > 0 ? b.height() : target.getHeight();
                if (w > 20 && h > 16) {
                    drawLiquidGlass(canvas, target, 0f, 0f, w, h, dp(target, radDp), target.getAlpha());
                }
            }

            @Override public void setAlpha(int alpha) { if (origBg != null) origBg.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { if (origBg != null) origBg.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });

        target.setForeground(new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                if (isCapturingBackdrop() || !useRim()) return;
                if (target.getVisibility() != View.VISIBLE || target.getAlpha() <= 0.05f) return;
                Rect b = getBounds();
                int w = b.width() > 0 ? b.width() : target.getWidth();
                int h = b.height() > 0 ? b.height() : target.getHeight();
                if (w > 20 && h > 16) {
                    drawSoftRefractedRim(canvas, target, 0f, 0f, w, h, dp(target, radDp), target.getAlpha());
                }
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });
    }

    private static final java.util.Set<String> HOOKED_KEYS =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static final java.util.concurrent.atomic.AtomicInteger HIT_LOGS =
            new java.util.concurrent.atomic.AtomicInteger(0);

    private static void logHitOnce(String msg) {
        if (HIT_LOGS.getAndIncrement() < 24) {
            XposedBridge.log(TAG + ": " + msg);
        }
    }

    private static final int TAG_KYANT0_OVERLAY = 0x7F0A1611;

    private static boolean isQsGlassTarget(View v) {
        if (v == null) return false;
        // NEVER draw a rounded box rim on TextViews, Clock, Date, Lockscreen, Sliders, or Expandable internals!
        if (v instanceof android.widget.TextView) return false;
        String low = v.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        if (low.contains("keyguard")
                || low.contains("clock")
                || low.contains("date")
                || low.contains("time")
                || low.contains("battery")
                || low.contains("statusbar")
                || low.contains("notification")
                || low.contains("lockscreen")
                || low.contains("seekbar")
                || low.contains("slider")
                || low.contains("progress")
                || low.contains("thumb")
                || low.contains("expand")
                || low.contains("detail")
                || low.contains("cover")
                || low.contains("popup")
                || low.contains("dialog")
                || low.contains("menu")
                || low.contains("footer")
                || low.contains("header")
                || low.contains("edit")) {
            return false;
        }
        // Also skip direct children of SeekBar / Slider / Expandable detail containers
        if (v.getParent() instanceof View) {
            String pLow = v.getParent().getClass().getName().toLowerCase(java.util.Locale.ROOT);
            if (pLow.contains("seekbar") || pLow.contains("slider")
                    || pLow.contains("expand") || pLow.contains("detail")) {
                return false;
            }
        }
        return low.contains("vivoqs")
                || low.contains("mixmusic")
                || low.contains("paneltile")
                || low.contains("qstile")
                || low.contains("vblurlinearlayout")
                || low.contains("vblurframelayout")
                || low.contains("vblurconstraintlayout");
    }

    private static float resolveExactCornerRadius(View v, int w, int h, float fallbackRadDp) {
        int minDim = Math.min(w, h);
        int maxDim = Math.max(w, h);
        float density = (v.getResources() != null && v.getResources().getDisplayMetrics() != null)
                ? v.getResources().getDisplayMetrics().density : 3f;
        float minDp = minDim / Math.max(1f, density);
        float aspect = (minDim > 0) ? ((float) maxDim / (float) minDim) : 1f;
        // Perfect circle for square QS toggles (<= 96dp)
        if (aspect <= 1.15f && minDp <= 96f) {
            return minDim * 0.5f;
        }
        // Perfect capsule/pill for brightness/volume sliders & DND pills
        if (aspect >= 1.75f && minDp <= 84f) {
            return minDim * 0.5f;
        }
        return Math.min(dp(v, fallbackRadDp), minDim * 0.5f);
    }

    /**
     * Non-destructive Kyant0 Liquid Glass overlay via View.getOverlay() —
     * NEVER replaces stock background, foreground, ripples, or child layout.
     */
    public static void attachKyant0Overlay(final View v, final float fallbackRadDp) {
        if (v == null || !isEngineActive() || !isQsGlassTarget(v)) return;
        if (Boolean.TRUE.equals(v.getTag(TAG_KYANT0_OVERLAY))) return;
        v.setTag(TAG_KYANT0_OVERLAY, Boolean.TRUE);

        final Drawable overlay = new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                if (!isEngineActive() || isCapturingBackdrop()) return;
                if (v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0.05f) return;
                int w = v.getWidth();
                int h = v.getHeight();
                if (w <= 24 || h <= 24) return;
                float rad = resolveExactCornerRadius(v, w, h, fallbackRadDp);
                // Crisp Kyant0 specular rim in overlay so foreground icons/text stay 100% razor sharp
                drawSoftRefractedRim(canvas, v, 0f, 0f, w, h, rad, v.getAlpha());
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };

        v.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            overlay.setBounds(0, 0, Math.max(0, right - left), Math.max(0, bottom - top));
        });
        overlay.setBounds(0, 0, Math.max(0, v.getWidth()), Math.max(0, v.getHeight()));
        try {
            v.getOverlay().add(overlay);
        } catch (Throwable ignored) {}
    }

    /**
     * Non-destructive Kyant0 Liquid Glass interceptor for V2336 / OriginOS 6:
     *  1. Captures real live LayerRecorder HardwareBuffer via Kyant0SystemBackdrop
     *  2. Keeps Vivo's LayerRecorder & stock backgrounds intact (NO param.setResult(null))
     *  3. Attaches crisp Kyant0 overlay on QS/Control Center views
     *  4. Smoothly tunes RenderNode.setBlurRadius / BackgroundBlurDrawable / Window blur
     */
    public static void installSystemBlurInterceptor(ClassLoader cl, String label) {
        if (cl == null) return;
        int hooked = 0;

        // 0. Always install zero-copy live HardwareBuffer backdrop observer first
        Kyant0SystemBackdrop.install();

        // 1. com.originui.core.utils.VBlurUtils (non-destructive afterHook)
        String vBlurKey = label + ":VBlurUtils:" + System.identityHashCode(cl);
        if (HOOKED_KEYS.add(vBlurKey)) {
            try {
                Class<?> vBlur = Class.forName("com.originui.core.utils.VBlurUtils", false, cl);
                for (final String mName : new String[]{"setBlurEffect", "setBlurEffectCustomized"}) {
                    XposedBridge.hookAllMethods(vBlur, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!shouldReplaceVivoBlur()) return;
                            if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof View)) return;
                            View v = (View) param.args[0];
                            if (!isQsGlassTarget(v)) return;
                            attachKyant0Overlay(v, 22f);
                            logHitOnce("overlay VBlurUtils." + mName + " on " + v.getClass().getSimpleName());
                        }
                    });
                    hooked++;
                }
            } catch (Throwable ignored) {}
        }

        // 2. VivoMaterialBlurDelegator (framework + keyguard wrapper — non-destructive afterHook)
        for (final String delegatorName : new String[]{
                "com.vivo.blur.VivoMaterialBlurDelegator",
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator"
        }) {
            String dKey = label + ":" + delegatorName + ":" + System.identityHashCode(cl);
            if (!HOOKED_KEYS.add(dKey)) continue;
            try {
                Class<?> delegator = Class.forName(delegatorName, false, cl);
                for (final String mName : new String[]{"setMaterial", "setMaterialForce", "setMaterialCustomized"}) {
                    XposedBridge.hookAllMethods(delegator, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!shouldReplaceVivoBlur()) return;
                            if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof View)) return;
                            View v = (View) param.args[0];
                            if (!isQsGlassTarget(v)) return;
                            attachKyant0Overlay(v, 22f);
                            logHitOnce("overlay " + delegator.getSimpleName() + "." + mName + " on " + v.getClass().getSimpleName());
                        }
                    });
                    hooked++;
                }
            } catch (Throwable ignored) {}
        }

        // 3. RenderNode.setBlurRadius(float) & nSetBlurRadius(long, float) — verified active in vivo_blur_callsites!
        String rnKey = "RenderNode:blurRadius";
        if (HOOKED_KEYS.add(rnKey)) {
            try {
                Class<?> rn = RenderNode.class;
                for (final String mName : new String[]{"setBlurRadius", "nSetBlurRadius"}) {
                    XposedBridge.hookAllMethods(rn, mName, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isEngineActive() || param.args == null) return;
                            int idx = "nSetBlurRadius".equals(mName) ? 1 : 0;
                            if (param.args.length <= idx || !(param.args[idx] instanceof Float)) return;
                            float raw = (Float) param.args[idx];
                            if (raw <= 0f) return;
                            float targetPx = getBlurRadiusPx();
                            // Vivo passes normalized 0..1 ratio to RenderNode.setBlurRadius / nSetBlurRadius
                            float tuned = (raw <= 1.0f) ? clamp(targetPx / 60f, 0f, 1f) : targetPx;
                            if (Math.abs(raw - tuned) > 0.005f) {
                                param.args[idx] = tuned;
                                logHitOnce("RenderNode." + mName + " " + raw + " -> " + tuned);
                            }
                        }
                    });
                    hooked++;
                }
            } catch (Throwable ignored) {}
        }

        // 4. Cleanly cap Android's native BackgroundBlurDrawable.setBlurRadius to our slider
        String bbdKey = "BackgroundBlurDrawable:setBlurRadius";
        if (HOOKED_KEYS.add(bbdKey)) {
            try {
                Class<?> bbd = Class.forName("com.android.internal.graphics.drawable.BackgroundBlurDrawable", false, cl);
                XposedBridge.hookAllMethods(bbd, "setBlurRadius", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null || param.args.length < 1) return;
                        if (!(param.args[0] instanceof Integer)) return;
                        int raw = (Integer) param.args[0];
                        if (raw <= 0) return;
                        int target = Math.max(0, Math.round(getBlurRadiusPx()));
                        if (raw != target) {
                            param.args[0] = target;
                            logHitOnce("BackgroundBlurDrawable.setBlurRadius " + raw + " -> " + target);
                        }
                    }
                });
                hooked++;
            } catch (Throwable ignored) {}
        }

        // 5. Android official Window.setBackgroundBlurRadius API
        String winKey = "Window:setBackgroundBlurRadius";
        if (HOOKED_KEYS.add(winKey)) {
            try {
                Method mWin = Window.class.getDeclaredMethod("setBackgroundBlurRadius", int.class);
                XposedBridge.hookMethod(mWin, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null || param.args.length < 1) return;
                        if (!(param.args[0] instanceof Integer)) return;
                        int raw = (Integer) param.args[0];
                        if (raw <= 0) return;
                        int target = useSystemBgBlur() ? Math.max(0, Math.round(getBlurRadiusPx())) : 0;
                        if (raw != target) {
                            param.args[0] = target;
                            logHitOnce("Window.setBackgroundBlurRadius " + raw + " -> " + target);
                        }
                    }
                });
                hooked++;
            } catch (Throwable ignored) {}
        }

        // 6. STATIC & LIGHTWEIGHT QS BACKDROP + KILL ZOOM-OUT (verified in vivo_qs_backdrop_godmode dump!)
        installStaticLightweightQsBackdrop(cl, label);

        XposedBridge.log(TAG + ": Liquid Glass interceptor active for " + label + " (hooks=" + hooked + ")");
    }

    /**
     * Freezes dynamic realtime QS backdrop updates & kills zoom-out scale on V2336 / OriginOS 6:
     *  - NotificationShadeDepthController.computeBlurAndZoomOut() -> zoomOut = 0f
     *  - VivoBlurRender.setForceRecording(false)
     *  - VivoBlurRender.setPreserveTexture(true)
     *  - VivoBlurRender.setGlobalRecordingFrameRate(capped)
     *  - VBlurUtils / VivoMaterialBlurDelegator.setMaterialForceUpdateBg(false)
     *  - RenderNode.nSetBlurBackgroundScale / VivoBlurRender.setBlurBackgroundScale -> 1.0f (no zoom-out)
     */
    private static void installStaticLightweightQsBackdrop(ClassLoader cl, String label) {
        // A. Kill Shade/QS background zoom-out in NotificationShadeDepthController.computeBlurAndZoomOut()
        String depthKey = label + ":NotificationShadeDepthController:" + System.identityHashCode(cl);
        if (HOOKED_KEYS.add(depthKey)) {
            try {
                Class<?> depthCls = Class.forName(
                        "com.android.systemui.statusbar.NotificationShadeDepthController", false, cl);
                XposedBridge.hookAllMethods(depthCls, "computeBlurAndZoomOut", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!isEngineActive()) return;
                        Object res = param.getResult();
                        if (res == null) return;
                        // Returns kotlin.Pair<Float(blurRadius), Float(zoomOut)>
                        try {
                            Object first = res.getClass().getMethod("getFirst").invoke(res);
                            Object second = res.getClass().getMethod("getSecond").invoke(res);
                            if (first instanceof Float && second instanceof Float) {
                                float rawRadius = (Float) first;
                                float rawZoom = (Float) second;
                                float targetRadius = Math.min(rawRadius, getBlurRadiusPx());
                                if (Math.abs(rawZoom) > 0.001f || Math.abs(targetRadius - rawRadius) > 0.5f) {
                                    Object pair = res.getClass()
                                            .getConstructor(Object.class, Object.class)
                                            .newInstance(targetRadius, 0f);
                                    param.setResult(pair);
                                    logHitOnce("DepthCtrl blur=" + targetRadius + " zoomOut=0 (was " + rawZoom + ")");
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // B. VivoBlurRender static/preserve/throttle gates (stops continuous realtime re-capture!)
        String vbrKey = "VivoBlurRender:staticQs";
        if (HOOKED_KEYS.add(vbrKey)) {
            try {
                Class<?> vbr = Class.forName("android.view.blur.VivoBlurRender", false, cl);
                XposedBridge.hookAllMethods(vbr, "setForceRecording", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null || param.args.length < 1) return;
                        if (Boolean.TRUE.equals(param.args[0])) {
                            param.args[0] = Boolean.FALSE;
                        }
                    }
                });
                XposedBridge.hookAllMethods(vbr, "setPreserveTexture", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null || param.args.length < 1) return;
                        if (Boolean.FALSE.equals(param.args[0])) {
                            param.args[0] = Boolean.TRUE;
                        }
                    }
                });
                XposedBridge.hookAllMethods(vbr, "setGlobalRecordingFrameRate", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null || param.args.length < 1) return;
                        if (!(param.args[0] instanceof Integer)) return;
                        int limit = getFpsLimit();
                        int cap = limit > 0 ? limit : 60;
                        int cur = (Integer) param.args[0];
                        if (cur <= 0 || cur > cap) {
                            param.args[0] = cap;
                        }
                    }
                });
                XposedBridge.hookAllMethods(vbr, "setBlurBackgroundScale", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null) return;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof Float) {
                                float s = (Float) param.args[i];
                                if (s > 0.5f && Math.abs(s - 1.0f) > 0.005f) {
                                    param.args[i] = 1.0f;
                                }
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // C. Kill per-frame setMaterialForceUpdateBg in VBlurUtils & VivoMaterialBlurDelegator
        for (String clsName : new String[]{
                "com.originui.core.utils.VBlurUtils",
                "com.vivo.blur.VivoMaterialBlurDelegator",
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator"
        }) {
            String fKey = label + ":noForceBg:" + clsName + ":" + System.identityHashCode(cl);
            if (!HOOKED_KEYS.add(fKey)) continue;
            try {
                Class<?> cls = Class.forName(clsName, false, cl);
                XposedBridge.hookAllMethods(cls, "setMaterialForceUpdateBg", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive()) return;
                        // 1-arg form setMaterialForceUpdateBg(View) -> skip forced re-capture
                        if (param.args == null || param.args.length == 1) {
                            param.setResult(null);
                            return;
                        }
                        // 2-arg form setMaterialForceUpdateBg(View, boolean) -> force false
                        if (param.args.length >= 2 && Boolean.TRUE.equals(param.args[1])) {
                            param.args[1] = Boolean.FALSE;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // D. Clamp RenderNode.nSetBlurBackgroundScale(long, float) -> 1.0f (no zoom-out)
        String rnBgScaleKey = "RenderNode:bgScale";
        if (HOOKED_KEYS.add(rnBgScaleKey)) {
            try {
                XposedBridge.hookAllMethods(RenderNode.class, "nSetBlurBackgroundScale", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isEngineActive() || param.args == null || param.args.length < 2) return;
                        if (param.args[1] instanceof Float) {
                            float s = (Float) param.args[1];
                            if (s > 0.5f && Math.abs(s - 1.0f) > 0.005f) {
                                param.args[1] = 1.0f;
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }
}
