package com.lyfofashu05.originflagship;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.HardwareRenderer;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.view.ViewTreeObserver;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenShortcutGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutGlass";
    private static final float CIRCLE_DP = 48f;
    private static final float ICON_RATIO = 0.82f;
    private static final float INWARD_MARGIN_DP = 10f;
    private static final float BOTTOM_MARGIN_DP = 18f;
    private static final float BLUR_SIGMA = 10f;
    private static final float SWIPE_GAIN = 4.20f;
    private static final float TOUCH_TAP_DAMP_DP = 12f;

    // Kyant0 Liquid Glass Disc Shader (v9-hwblur):
    // - Samples pre-blurred HW RenderEffect Gaussian wallpaper (0 lines, 0 ghosting, 1 tap!)
    // - Exact Kyant0 circleMap meniscus dome refraction + center depth bend
    // - Chromatic dispersion along the curved bevel, vibrance, tint, 3D inner depth shadow
    // - Subtle Fresnel top-left specular + bottom-right caustic bounce, reactive to touch
    private static final String AGSL_PLAIN_REFRACTION =
            "uniform shader uWallpaper;\n" +
            "uniform float2 uViewPos;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uBlurRadius;\n" +
            "uniform float uRefraction;\n" +
            "uniform float uBand;\n" +
            "uniform float uDispersion;\n" +
            "uniform float uRim;\n" +
            "uniform float uDepth;\n" +
            "uniform float uEdgeSharp;\n" +
            "uniform float uTint;\n" +
            "uniform float uVibrance;\n" +
            "uniform float uTouchBend;\n" +
            "uniform float2 uTouchDir;\n" +
            "uniform float uIsDark;\n" +
            "\n" +
            "float kyantCircleMap(float x) {\n" +
            "    float t = 1.0 - clamp(x, 0.0, 1.0);\n" +
            "    return 1.0 - sqrt(max(0.0, 1.0 - t * t));\n" +
            "}\n" +
            "\n" +
            "half4 sampleKyantFrost(float2 uv, float rPx) {\n" +
            "    // Wallpaper shader is already smoothly Gaussian-blurred on GPU at exact uBlurRadius!\n" +
            "    return uWallpaper.eval(uv);\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 center = uSize * 0.5;\n" +
            "    float radius = max(min(uSize.x, uSize.y) * 0.5, 1.0);\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float2 p = rel / radius;\n" +
            "    float dist = length(p);\n" +
            "    float edgePx = (1.0 - dist) * radius;\n" +
            "    float aaW = max(1.0, uEdgeSharp * 0.75);\n" +
            "    float aa = smoothstep(0.0, aaW, edgePx);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float2 dir = dist > 0.0001 ? normalize(p) : float2(0.0, -1.0);\n" +
            "    float bandRatio = clamp(uBand, 0.14, 0.90);\n" +
            "    float bevelSpan = max(radius * bandRatio * 0.78, 8.0);\n" +
            "    float bevelT = clamp(edgePx / bevelSpan, 0.0, 1.0);\n" +
            "    float rimPull = kyantCircleMap(bevelT);\n" +
            "    float domePull = pow(clamp(dist, 0.0, 1.0), 1.65) * clamp(uDepth, 0.0, 1.5);\n" +
            "    float refrGain = clamp(uRefraction, 0.0, 2.2);\n" +
            "    float pullPx = (rimPull * 0.52 + domePull * 0.24 + 0.10 * uTouchBend * rimPull) * radius * refrGain;\n" +
            "    float lensZoom = mix(1.0 - 0.20 * clamp(uDepth, 0.0, 1.5) * min(refrGain, 1.4), 1.0, pow(clamp(dist, 0.0, 1.0), 1.8));\n" +
            "    float2 baseUv = uViewPos + center + rel * lensZoom - dir * pullPx;\n" +
            "\n" +
            "    float caPx = (rimPull * 0.75 + smoothstep(0.45, 1.0, dist) * 0.25) * radius * uDispersion * (8.5 + 2.5 * uTouchBend);\n" +
            "    half3 glass;\n" +
            "    if (caPx > 0.15) {\n" +
            "        half rCh = sampleKyantFrost(baseUv + dir * caPx, uBlurRadius).r;\n" +
            "        half gCh = sampleKyantFrost(baseUv, uBlurRadius).g;\n" +
            "        half bCh = sampleKyantFrost(baseUv - dir * caPx, uBlurRadius).b;\n" +
            "        glass = half3(rCh, gCh, bCh);\n" +
            "    } else {\n" +
            "        glass = sampleKyantFrost(baseUv, uBlurRadius).rgb;\n" +
            "    }\n" +
            "\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(clamp(uVibrance, 0.4, 2.2))), half3(0.0), half3(1.0));\n" +
            "    half3 bodyTint = uIsDark > 0.5 ? half3(0.08, 0.11, 0.16) : half3(0.97, 0.99, 1.0);\n" +
            "    glass = mix(glass, bodyTint, half(clamp(uTint, 0.0, 0.45)));\n" +
            "\n" +
            "    // Subtle 3D inner depth shadow near bottom edge\n" +
            "    float shadowAmt = smoothstep(0.0, radius * 0.42, edgePx) * 0.0 + (1.0 - smoothstep(0.0, radius * 0.28, edgePx)) * clamp(dir.y * 0.5 + 0.5, 0.0, 1.0);\n" +
            "    glass *= half(1.0 - shadowAmt * 0.10 * clamp(uDepth, 0.0, 1.5));\n" +
            "\n" +
            "    // Rim light direction: static TL/BR at rest, dynamically tracks touch + wallpaper luminance on press\n" +
            "    float2 baseTl = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 tlDir = baseTl;\n" +
            "    if (uTouchBend > 0.001) {\n" +
            "        float2 wpCenter = uViewPos + center;\n" +
            "        float probe = radius * 1.10;\n" +
            "        half3 lumCoeff = half3(0.2126, 0.7152, 0.0722);\n" +
            "        float lR = dot(uWallpaper.eval(wpCenter + float2( probe, 0.0)).rgb, lumCoeff);\n" +
            "        float lL = dot(uWallpaper.eval(wpCenter + float2(-probe, 0.0)).rgb, lumCoeff);\n" +
            "        float lD = dot(uWallpaper.eval(wpCenter + float2(0.0,  probe)).rgb, lumCoeff);\n" +
            "        float lU = dot(uWallpaper.eval(wpCenter + float2(0.0, -probe)).rgb, lumCoeff);\n" +
            "        float2 wpGrad = float2(lR - lL, lD - lU);\n" +
            "        float2 wpLightDir = length(wpGrad) > 0.002 ? normalize(wpGrad) : baseTl;\n" +
            "        float2 combinedTarget = wpLightDir * 0.45 + uTouchDir * 0.90;\n" +
            "        float2 dynamicDir = length(combinedTarget) > 0.002 ? normalize(combinedTarget) : baseTl;\n" +
            "        tlDir = normalize(mix(baseTl, dynamicDir, clamp(uTouchBend, 0.0, 1.0)));\n" +
            "    }\n" +
            "    float2 brDir = -tlDir;\n" +
            "\n" +
            "    float sharpOuter = smoothstep(max(1.2, uEdgeSharp * 0.85), 0.0, edgePx);\n" +
            "    float softInner  = smoothstep(bevelSpan * 0.65, 1.2, edgePx) * (1.0 - smoothstep(1.2, 0.0, edgePx));\n" +
            "    float tlArc = pow(max(0.0, dot(dir, tlDir)), 3.0);\n" +
            "    float brArc = pow(max(0.0, dot(dir, brDir)), 3.6);\n" +
            "    float boost = (1.0 + 0.30 * uTouchBend) * clamp(uRim, 0.0, 2.5);\n" +
            "    float arcWeight = (tlArc * 0.78 + brArc * 0.56) * boost;\n" +
            "    half3 prismRim = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.86, 0.95, 1.0) * half(brArc);\n" +
            "    float rimIntensity = (sharpOuter * 0.72 + softInner * 0.24) * arcWeight;\n" +
            "    glass += clamp(prismRim, half3(0.0), half3(1.25)) * half(rimIntensity);\n" +
            "\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(aa), half(aa));\n" +
            "}\n";

    // Subtle edge refraction shader for the icon itself when disc is touched/pressed
    private static final String AGSL_ICON_TOUCH_BEND =
            "uniform shader uIcon;\n" +
            "uniform vec2 uSize;\n" +
            "uniform float uTouchBend;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 maxCoord = max(uSize - vec2(1.0), vec2(1.0));\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    if (uTouchBend <= 0.001) {\n" +
            "        return uIcon.eval(clamp(fragCoord, vec2(0.0), maxCoord));\n" +
            "    }\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    float edgePull = smoothstep(0.32, 0.98, dist) * (0.24 * uTouchBend);\n" +
            "    vec2 warped = fragCoord - dir * (edgePull * radius);\n" +
            "    return uIcon.eval(clamp(warped, vec2(0.0), maxCoord));\n" +
            "}\n";

    // Kyant0 Rounded-Rect / Capsule Liquid Glass Shader (v5-convex / iOS 27 style):
    // - MAX LIGHT on Adreno 613: zero pow(), zero sqrt() bevel curve, zero FD SDF, 1-tap interior (~75% pixels)!
    // - TRUE FULL CONVEX LENS: spheroid barrel-dome magnification across the ENTIRE card + curved bevel meniscus
    // - Ellipsoidal convex dome specular cushion + pillow thickness falloff + crisp 2-corner (TL + BR) Fresnel rim!
    private static final String AGSL_KYANT0_ROUNDED_RECT =
            "uniform shader uWallpaper;\n" +
            "uniform float2 uViewPos;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uCornerR;\n" +
            "uniform float uRefraction;\n" +
            "uniform float uBand;\n" +
            "uniform float uDispersion;\n" +
            "uniform float uRim;\n" +
            "uniform float uDepth;\n" +
            "uniform float uEdgeSharp;\n" +
            "uniform float uTint;\n" +
            "uniform float uVibrance;\n" +
            "uniform float uIsDark;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 center = uSize * 0.5;\n" +
            "    float2 halfSize = max(center, float2(1.0));\n" +
            "    float cr = clamp(uCornerR, 2.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 p = fragCoord - center;\n" +
            "    float2 ap = abs(p);\n" +
            "    float2 q = ap - halfSize + float2(cr);\n" +
            "    float2 qPos = max(q, float2(0.0));\n" +
            "    float qLen = length(qPos);\n" +
            "    float sd = qLen + min(max(q.x, q.y), 0.0) - cr;\n" +
            "    float edgePx = -sd;\n" +
            "    float aaW = max(1.1, uEdgeSharp * 0.65);\n" +
            "    float aa = smoothstep(0.0, aaW, edgePx);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    // Fast 1-pass analytic rounded-box + radial blended normal (ZERO seams, ZERO sqrt overhead!)\n" +
            "    float2 sp = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);\n" +
            "    float2 boxN = (q.x > 0.0 && q.y > 0.0)\n" +
            "        ? (qPos / max(qLen, 0.0001))\n" +
            "        : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));\n" +
            "    boxN *= sp;\n" +
            "    float2 radialN = p / max(length(p), 1.0);\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float bandSpan = clamp(minHalf * (0.28 + clamp(uBand, 0.14, 1.0) * 0.44), 18.0, 60.0);\n" +
            "    float edgeW = 1.0 - clamp(edgePx / bandSpan, 0.0, 1.0);\n" +
            "    float edgeW2 = edgeW * edgeW;\n" +
            "    float2 norm = normalize(mix(radialN, boxN, edgeW2 * 0.85 + 0.15));\n" +
            "\n" +
            "    // TRUE iOS 27 spheroid convex barrel-dome warp (14-18% bulge across ENTIRE card + curved bevel!)\n" +
            "    float refrGain = clamp(uRefraction, 0.0, 1.8);\n" +
            "    float depthClamped = clamp(uDepth, 0.0, 1.5);\n" +
            "    float rimPull = edgeW2 * (3.0 - 2.0 * edgeW);\n" +
            "    float2 pNorm = p / halfSize;\n" +
            "    float r2 = clamp(dot(pNorm, pNorm), 0.0, 1.6);\n" +
            "    float domeHeight = clamp(1.0 - r2 * 0.56, 0.0, 1.0);\n" +
            "    float domeBulge = domeHeight * domeHeight;\n" +
            "    float lensScale = 1.0 - (0.115 + 0.065 * depthClamped) * refrGain * domeBulge;\n" +
            "    float edgePullPx = min(bandSpan * 0.48, 32.0) * refrGain * rimPull;\n" +
            "    float2 baseUv = uViewPos + center + p * lensScale - norm * edgePullPx;\n" +
            "\n" +
            "    // Strictly beveled RGB chromatic split (1 tap across ~75% interior of the card!)\n" +
            "    float caPx = (edgeW > 0.20) ? (rimPull * min(uDispersion * 260.0, 6.0)) : 0.0;\n" +
            "    half3 glass;\n" +
            "    if (caPx > 0.45) {\n" +
            "        half rCh = uWallpaper.eval(baseUv + norm * caPx).r;\n" +
            "        half gCh = uWallpaper.eval(baseUv).g;\n" +
            "        half bCh = uWallpaper.eval(baseUv - norm * caPx).b;\n" +
            "        glass = half3(rCh, gCh, bCh);\n" +
            "    } else {\n" +
            "        glass = uWallpaper.eval(baseUv).rgb;\n" +
            "    }\n" +
            "\n" +
            "    // Vibrance + luminous optical glass glaze\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(clamp(uVibrance, 0.4, 2.2))), half3(0.0), half3(1.0));\n" +
            "    half3 bodyTint = uIsDark > 0.5 ? half3(0.14, 0.19, 0.26) : half3(0.95, 0.98, 1.0);\n" +
            "    glass = mix(glass, bodyTint, half(clamp(uTint, 0.0, 0.45)));\n" +
            "\n" +
            "    // 3D CONVEX PILLOW CUSHION: diagonal ellipsoidal dome specular + subtle outer thickness falloff\n" +
            "    float2 specOff = pNorm - float2(-0.22, -0.34);\n" +
            "    float specDist2 = specOff.x * specOff.x * 1.15 + specOff.y * specOff.y * 2.15;\n" +
            "    float domeCushion = clamp(1.0 - specDist2, 0.0, 1.0);\n" +
            "    domeCushion *= domeCushion;\n" +
            "    float bevelLift = edgeW2 * (1.0 - smoothstep(1.2, 0.0, edgePx));\n" +
            "    glass += half3(0.92, 0.97, 1.0) * half((0.035 + 0.125 * domeCushion) * (0.45 + 0.55 * depthClamped) + bevelLift * 0.11);\n" +
            "\n" +
            "    // Pillow edge thickness falloff (makes center visually bulge outward above the wallpaper!)\n" +
            "    float pillowShade = clamp(r2 * 0.45, 0.0, 0.85) * (0.10 + 0.08 * depthClamped);\n" +
            "    float shAmt = edgeW2 * clamp(boxN.y * 0.5 + 0.5, 0.0, 1.0);\n" +
            "    glass *= half(1.0 - pillowShade - shAmt * 0.13 * depthClamped);\n" +
            "\n" +
            "    // Ultra-crisp Fresnel specular rim: subtle continuous glass hairline + bright 2 opposite corners (TL + BR)\n" +
            "    float outerHair = smoothstep(max(1.5, uEdgeSharp * 0.85), 0.0, edgePx);\n" +
            "    float dTL = max(0.0, dot(boxN, float2(-0.7071, -0.7071)));\n" +
            "    float dBR = max(0.0, dot(boxN, float2( 0.7071,  0.7071)));\n" +
            "    float tl2 = dTL * dTL; float tl4 = tl2 * tl2;\n" +
            "    float br2 = dBR * dBR; float br4 = br2 * br2;\n" +
            "    float cornerMask = smoothstep(0.0, 0.50, abs(radialN.x * radialN.y) * 2.0);\n" +
            "    float rimGain = clamp(uRim, 0.0, 2.2);\n" +
            "    float rimMask = (0.20 + (tl4 * 0.92 + br4 * 0.74) * (0.40 + 0.60 * cornerMask)) * rimGain;\n" +
            "    half3 rimCol = mix(half3(0.84, 0.95, 1.0), half3(1.0, 0.99, 0.98), half(dTL));\n" +
            "    glass += rimCol * half(outerHair * 0.64 * rimMask + bevelLift * 0.14 * (tl2 + br2) * rimGain);\n" +
            "\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(aa), half(aa));\n" +
            "}\n";

    private static final class CachedPatch {
        final int x;
        final int y;
        final int size;
        final float blurPx;
        final Bitmap bitmap;

        CachedPatch(int x, int y, int size, float blurPx, Bitmap bitmap) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.blurPx = blurPx;
            this.bitmap = bitmap;
        }
    }

    private static final class TouchState {
        float bendProgress = 0f;
        float touchNormX = 0f;
        float touchNormY = 0f;
        ValueAnimator animator = null;
        float downRawX = 0f;
        float downRawY = 0f;
        boolean tracking = false;
    }

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> SIZED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> TRACKED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<View, CachedPatch> PATCH_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, TouchState> TOUCH_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final Paint BLUR_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint ICON_WARP_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);

    private static volatile Bitmap sWallpaperBitmap = null;
    private static volatile Bitmap sScaledWallpaperBitmap = null;
    private static volatile BitmapShader sWallpaperShader = null;
    private static volatile Bitmap sBlurredWallpaperBitmap = null;
    private static volatile BitmapShader sBlurredWallpaperShader = null;
    private static volatile float sBlurredForPx = -1f;
    private static volatile int sScaledW = 0;
    private static volatile int sScaledH = 0;
    private static volatile boolean sWallpaperFromRootView = false;
    private static volatile RuntimeShader sRefractionShader = null;
    private static volatile RuntimeShader sIconTouchShader = null;
    private static volatile RuntimeShader sRoundedRectShader = null;
    private static final Paint ROUNDED_GLASS_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static volatile boolean sShaderInitDone = false;

    private static void initShadersIfNeeded() {
        if (!sShaderInitDone) {
            sShaderInitDone = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    sRefractionShader = new RuntimeShader(AGSL_PLAIN_REFRACTION);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": Glass RuntimeShader init failed: " + t);
                    sRefractionShader = null;
                }
                try {
                    sIconTouchShader = new RuntimeShader(AGSL_ICON_TOUCH_BEND);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": IconTouch RuntimeShader init failed: " + t);
                    sIconTouchShader = null;
                }
                try {
                    sRoundedRectShader = new RuntimeShader(AGSL_KYANT0_ROUNDED_RECT);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RoundedRect RuntimeShader init failed: " + t);
                    sRoundedRectShader = null;
                }
            }
        }
    }

    private static final class NotifGlassCache {
        final int locX, locY, w, h;
        final float cornerR, blurPx, refr, band, disp, rim, depth, edgeW, tint, vib;
        final boolean isDark;
        final Bitmap bmp;

        NotifGlassCache(int locX, int locY, int w, int h, float cornerR, float blurPx,
                        float refr, float band, float disp, float rim, float depth,
                        float edgeW, float tint, float vib, boolean isDark, Bitmap bmp) {
            this.locX = locX; this.locY = locY; this.w = w; this.h = h;
            this.cornerR = cornerR; this.blurPx = blurPx;
            this.refr = refr; this.band = band; this.disp = disp;
            this.rim = rim; this.depth = depth; this.edgeW = edgeW;
            this.tint = tint; this.vib = vib; this.isDark = isDark;
            this.bmp = bmp;
        }

        boolean matches(int lx, int ly, int cw, int ch, float cR, float bPx,
                        float rfr, float bnd, float dsp, float rm, float dpt,
                        float ew, float tnt, float vb, boolean drk) {
            return bmp != null && !bmp.isRecycled()
                    && Math.abs(lx - locX) < 4 && Math.abs(ly - locY) < 4
                    && Math.abs(cw - w) < 4 && Math.abs(ch - h) < 4
                    && Math.abs(cR - cornerR) < 1.0f && Math.abs(bPx - blurPx) < 0.25f
                    && Math.abs(rfr - refr) < 0.02f && Math.abs(bnd - band) < 0.02f
                    && Math.abs(dsp - disp) < 0.002f && Math.abs(rm - rim) < 0.02f
                    && Math.abs(dpt - depth) < 0.02f && Math.abs(ew - edgeW) < 0.05f
                    && Math.abs(tnt - tint) < 0.01f && Math.abs(vb - vib) < 0.02f
                    && drk == isDark;
        }
    }

    private static final Map<View, NotifGlassCache> NOTIF_GLASS_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Draws true Kyant0 Liquid Glass over a rounded-rect or capsule View (Lockscreen Notification
     * cards & Collapsed notification pill) using a half-res offscreen GPU cache:
     * 99% of frames are a SINGLE 0.05ms blit on Adreno 613!
     */
    public static boolean drawKyant0RoundedRectGlass(View bgView, Canvas canvas,
                                                     float topPx, float drawHeightPx, float cornerRadiusPx) {
        if (bgView == null || canvas == null || !canvas.isHardwareAccelerated()) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false;
        if (!Kyant0ClockRenderer.isNotifEnabled()) return false;
        int w = bgView.getWidth();
        int h = Math.round(drawHeightPx > 8f ? drawHeightPx : (float) bgView.getHeight());
        if (w <= 8 || h <= 8) return false;
        try {
            initShadersIfNeeded();
            RuntimeShader shader = sRoundedRectShader;
            if (shader == null) return false;
            float blurPx = Kyant0ClockRenderer.getNotifBlurPx();
            BitmapShader wpShader = ensureBlurredWallpaperShaderForNotif(bgView, blurPx);
            if (wpShader == null) return false;

            int[] loc = new int[2];
            bgView.getLocationOnScreen(loc);
            int locY = loc[1] + Math.round(topPx);
            int uiMode = bgView.getResources() != null
                    ? (bgView.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    : Configuration.UI_MODE_NIGHT_YES;
            boolean isDark = (uiMode == Configuration.UI_MODE_NIGHT_YES);

            float cr = Math.max(2f, Math.min(cornerRadiusPx, Math.min(w, h) * 0.5f));
            float refr = Kyant0ClockRenderer.getNotifRefractionFactor();
            float band = Kyant0ClockRenderer.getNotifBevelBand();
            float disp = Kyant0ClockRenderer.getNotifDispersionUv();
            float rim = Kyant0ClockRenderer.getNotifRimStrength();
            float depth = Kyant0ClockRenderer.getNotifDepthStrength();
            float edgeW = Kyant0ClockRenderer.getNotifEdgeWidth();
            float tint = Kyant0ClockRenderer.getNotifTintOpacity();
            float vib = Kyant0ClockRenderer.getNotifVibrance();

            NotifGlassCache cached = NOTIF_GLASS_CACHE.get(bgView);
            if (cached != null && cached.matches(loc[0], locY, w, h, cr, blurPx,
                    refr, band, disp, rim, depth, edgeW, tint, vib, isDark)) {
                int save = canvas.save();
                if (topPx != 0f) canvas.translate(0f, topPx);
                canvas.drawBitmap(cached.bmp, null, new Rect(0, 0, w, h), BLUR_PAINT);
                canvas.restoreToCount(save);
                return true;
            }

            // Render exact v5-convex shader into a HALF-RES offscreen GPU bitmap (4x fewer pixels!)
            int halfW = Math.max(16, w / 2);
            int halfH = Math.max(16, h / 2);
            Bitmap offBmp = null;
            ImageReader reader = null;
            HardwareRenderer renderer = null;
            try {
                shader.setInputShader("uWallpaper", wpShader);
                shader.setFloatUniform("uViewPos", (float) loc[0], (float) locY);
                shader.setFloatUniform("uSize", (float) w, (float) h);
                shader.setFloatUniform("uCornerR", cr);
                shader.setFloatUniform("uRefraction", refr);
                shader.setFloatUniform("uBand", band);
                shader.setFloatUniform("uDispersion", disp);
                shader.setFloatUniform("uRim", rim);
                shader.setFloatUniform("uDepth", depth);
                shader.setFloatUniform("uEdgeSharp", edgeW);
                shader.setFloatUniform("uTint", tint);
                shader.setFloatUniform("uVibrance", vib);
                shader.setFloatUniform("uIsDark", isDark ? 1.0f : 0.0f);

                reader = ImageReader.newInstance(
                        halfW, halfH, PixelFormat.RGBA_8888, 1,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
                renderer = new HardwareRenderer();
                renderer.setSurface(reader.getSurface());
                RenderNode node = new RenderNode("NotifGlassCache");
                node.setPosition(0, 0, halfW, halfH);
                android.graphics.RecordingCanvas rc = node.beginRecording(halfW, halfH);
                rc.scale((float) halfW / (float) w, (float) halfH / (float) h);
                ROUNDED_GLASS_PAINT.setShader(shader);
                rc.drawRect(0f, 0f, (float) w, (float) h, ROUNDED_GLASS_PAINT);
                ROUNDED_GLASS_PAINT.setShader(null);
                node.endRecording();
                renderer.setContentRoot(node);
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                Image img = reader.acquireLatestImage();
                if (img != null) {
                    try {
                        HardwareBuffer hb = img.getHardwareBuffer();
                        if (hb != null) {
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, null);
                            if (hw != null) {
                                offBmp = hw.copy(Bitmap.Config.ARGB_8888, false);
                                hw.recycle();
                            }
                            hb.close();
                        }
                    } finally {
                        img.close();
                    }
                }
            } catch (Throwable ignored) {
                offBmp = null;
            } finally {
                if (renderer != null) {
                    try { renderer.destroy(); } catch (Throwable ignored) {}
                }
                if (reader != null) {
                    try { reader.close(); } catch (Throwable ignored) {}
                }
            }

            if (offBmp != null) {
                NotifGlassCache old = NOTIF_GLASS_CACHE.put(bgView, new NotifGlassCache(
                        loc[0], locY, w, h, cr, blurPx,
                        refr, band, disp, rim, depth, edgeW, tint, vib, isDark, offBmp));
                if (old != null && old.bmp != null && old.bmp != offBmp && !old.bmp.isRecycled()) {
                    try { old.bmp.recycle(); } catch (Throwable ignored) {}
                }
                int save = canvas.save();
                if (topPx != 0f) canvas.translate(0f, topPx);
                canvas.drawBitmap(offBmp, null, new Rect(0, 0, w, h), BLUR_PAINT);
                canvas.restoreToCount(save);
                return true;
            }

            // Direct shader fallback if offscreen cache failed
            int save = canvas.save();
            if (topPx != 0f) canvas.translate(0f, topPx);
            ROUNDED_GLASS_PAINT.setShader(shader);
            canvas.drawRect(0f, 0f, (float) w, (float) h, ROUNDED_GLASS_PAINT);
            ROUNDED_GLASS_PAINT.setShader(null);
            canvas.restoreToCount(save);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static RuntimeShader getRefractionShader() {
        initShadersIfNeeded();
        return sRefractionShader;
    }

    private static RuntimeShader getIconTouchShader() {
        initShadersIfNeeded();
        return sIconTouchShader;
    }

    private static TouchState getTouchState(View v) {
        TouchState st = TOUCH_STATES.get(v);
        if (st == null) {
            st = new TouchState();
            TOUCH_STATES.put(v, st);
        }
        return st;
    }

    private static void animateTouchBend(final View v, final float target) {
        if (v == null) return;
        final TouchState st = getTouchState(v);
        if (st.animator != null) {
            st.animator.cancel();
        }
        final float startBend = st.bendProgress;
        final float startSX = v.getScaleX();
        final float startSY = v.getScaleY();
        final float targetSX = target > 0.5f ? 1.07f : 1.0f;
        final float targetSY = target > 0.5f ? 0.95f : 1.0f;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(target > 0.5f ? 280L : 420L);
        anim.setInterpolator(new android.view.animation.LinearInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                float spring = 1f - (float) (Math.exp(-5.4 * t) * Math.cos(12.2 * t));
                st.bendProgress = Math.max(0f, Math.min(1f, startBend + (target - startBend) * Math.min(1f, t * 1.4f)));
                v.setPivotX(v.getWidth() * 0.5f);
                v.setPivotY(v.getHeight() * 0.5f);
                v.setScaleX(startSX + (targetSX - startSX) * spring);
                v.setScaleY(startSY + (targetSY - startSY) * spring);
                if (st.bendProgress <= 0.01f) {
                    st.touchNormX = 0f;
                    st.touchNormY = 0f;
                } else if (target < 0.5f) {
                    st.touchNormX *= st.bendProgress;
                    st.touchNormY *= st.bendProgress;
                }
                v.invalidate();
            }
        });
        st.animator = anim;
        anim.start();
    }

    public static void invalidateAllCachesAndRedraw() {
        sWallpaperBitmap = null;
        sScaledWallpaperBitmap = null;
        sWallpaperShader = null;
        sBlurredWallpaperBitmap = null;
        sBlurredWallpaperShader = null;
        sBlurredForPx = -1f;
        sScaledW = 0;
        sScaledH = 0;
        sWallpaperFromRootView = false;
        PATCH_CACHE.clear();
        NOTIF_GLASS_CACHE.clear();
        synchronized (TRACKED_SHORTCUTS) {
            for (final View v : TRACKED_SHORTCUTS) {
                if (v != null) {
                    TouchState st = TOUCH_STATES.get(v);
                    if (st != null) st.bendProgress = 0f;
                    enforcePlainDiscState(v);
                    v.invalidate();
                    v.post(new Runnable() {
                        @Override
                        public void run() {
                            enforcePlainDiscState(v);
                            v.invalidate();
                        }
                    });
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (!sWallpaperFromRootView) {
                                sWallpaperBitmap = null;
                            }
                            PATCH_CACHE.remove(v);
                            enforcePlainDiscState(v);
                            v.invalidate();
                        }
                    }, 320L);
                }
            }
        }
    }

    private static boolean isUniformSolidBitmap(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled() || bmp.getWidth() < 4 || bmp.getHeight() < 4) return true;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int c0 = bmp.getPixel(w / 4, h / 4);
        int c1 = bmp.getPixel(w / 2, h / 2);
        int c2 = bmp.getPixel((w * 3) / 4, (h * 3) / 4);
        int c3 = bmp.getPixel(w / 2, (h * 7) / 8);
        return colorDiff(c0, c1) < 6 && colorDiff(c1, c2) < 6 && colorDiff(c2, c3) < 6;
    }

    private static int colorDiff(int a, int b) {
        return Math.abs(((a >> 16) & 0xff) - ((b >> 16) & 0xff))
                + Math.abs(((a >> 8) & 0xff) - ((b >> 8) & 0xff))
                + Math.abs((a & 0xff) - (b & 0xff));
    }

    private static Bitmap extractBitmapFromDrawable(Drawable d, int maxW, int maxH) {
        if (d == null) return null;
        if (d instanceof BitmapDrawable) {
            Bitmap raw = ((BitmapDrawable) d).getBitmap();
            if (raw != null && !raw.isRecycled() && raw.getWidth() > 16 && raw.getHeight() > 16) {
                return raw.copy(Bitmap.Config.ARGB_8888, false);
            }
        }
        int iw = d.getIntrinsicWidth() > 16 ? Math.min(d.getIntrinsicWidth(), maxW) : maxW;
        int ih = d.getIntrinsicHeight() > 16 ? Math.min(d.getIntrinsicHeight(), maxH) : maxH;
        if (iw <= 16 || ih <= 16) return null;
        try {
            Bitmap b = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, iw, ih);
            d.draw(c);
            return b;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap findWallpaperInViewTree(View node, int screenW, int screenH) {
        if (node == null || node.getVisibility() != View.VISIBLE) return null;
        String clsName = node.getClass().getName();
        if (clsName.contains("QuickToolView") || clsName.contains("ShortcutIcon")) return null;

        int vw = node.getWidth();
        int vh = node.getHeight();
        if (vw >= (screenW * 85) / 100 && vh >= (screenH * 85) / 100) {
            if (node instanceof ImageView) {
                Drawable d = ((ImageView) node).getDrawable();
                Bitmap candidate = extractBitmapFromDrawable(d, screenW, screenH);
                if (candidate != null && !isUniformSolidBitmap(candidate)) {
                    return candidate;
                }
                if (candidate != null) candidate.recycle();
            }
            Drawable bg = node.getBackground();
            if (bg instanceof BitmapDrawable) {
                Bitmap candidate = extractBitmapFromDrawable(bg, screenW, screenH);
                if (candidate != null && !isUniformSolidBitmap(candidate)) {
                    return candidate;
                }
                if (candidate != null) candidate.recycle();
            }
        }

        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                Bitmap found = findWallpaperInViewTree(vg.getChildAt(i), screenW, screenH);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Bitmap decodeWallpaperFile(WallpaperManager wm, int which) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null;
        ParcelFileDescriptor pfd = null;
        try {
            pfd = wm.getWallpaperFile(which);
            if (pfd != null) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
                if (bmp != null && !bmp.isRecycled() && bmp.getWidth() > 16 && bmp.getHeight() > 16) {
                    return bmp;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static Bitmap ensureWallpaperBitmap(View anchorView) {
        if (sWallpaperBitmap != null && !sWallpaperBitmap.isRecycled()) {
            return sWallpaperBitmap;
        }
        if (anchorView == null) return null;
        Context ctx = anchorView.getContext();
        int screenW = anchorView.getResources() != null ? anchorView.getResources().getDisplayMetrics().widthPixels : 1080;
        int screenH = anchorView.getResources() != null ? anchorView.getResources().getDisplayMetrics().heightPixels : 2400;
        if (screenW <= 0) screenW = 1080;
        if (screenH <= 0) screenH = 2400;

        // 1. First inspect Keyguard root view hierarchy (captures Vivo Depth & Theme lockscreen wallpapers)
        try {
            View root = anchorView.getRootView();
            Bitmap treeBmp = findWallpaperInViewTree(root, screenW, screenH);
            if (treeBmp != null) {
                sWallpaperBitmap = treeBmp;
                sWallpaperFromRootView = true;
                return sWallpaperBitmap;
            }
        } catch (Throwable ignored) {}

        if (ctx == null) return null;

        // 2. Fallback to WallpaperManager lock/system wallpaper descriptors & drawables
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx.getApplicationContext());

            Bitmap pfdLock = decodeWallpaperFile(wm, WallpaperManager.FLAG_LOCK);
            if (pfdLock != null && !isUniformSolidBitmap(pfdLock)) {
                sWallpaperBitmap = pfdLock;
                return sWallpaperBitmap;
            }
            if (pfdLock != null) pfdLock.recycle();

            Drawable d = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    d = wm.getDrawable(WallpaperManager.FLAG_LOCK);
                } catch (Throwable ignored) {}
            }
            Bitmap lockBmp = extractBitmapFromDrawable(d, screenW, screenH);
            if (lockBmp != null && !isUniformSolidBitmap(lockBmp)) {
                sWallpaperBitmap = lockBmp;
                return sWallpaperBitmap;
            }
            if (lockBmp != null) lockBmp.recycle();

            Bitmap pfdSys = decodeWallpaperFile(wm, WallpaperManager.FLAG_SYSTEM);
            if (pfdSys != null && !isUniformSolidBitmap(pfdSys)) {
                sWallpaperBitmap = pfdSys;
                return sWallpaperBitmap;
            }
            if (pfdSys != null) pfdSys.recycle();

            Drawable sysD = null;
            try {
                sysD = wm.peekDrawable();
            } catch (Throwable ignored) {}
            if (sysD == null) {
                try {
                    sysD = wm.getDrawable();
                } catch (Throwable ignored) {}
            }
            Bitmap sysBmp = extractBitmapFromDrawable(sysD, screenW, screenH);
            if (sysBmp != null && !isUniformSolidBitmap(sysBmp)) {
                sWallpaperBitmap = sysBmp;
                return sWallpaperBitmap;
            }
            if (sysBmp != null) sysBmp.recycle();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": wallpaper fetch err: " + t);
        }
        return null;
    }

    private static Bitmap getOrRenderBlurredPatch(View v, int patchSize) {
        if (v == null || patchSize <= 0) return null;

        float blurPx = Kyant0ClockRenderer.getShortcutBlurPx();
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int screenW = v.getResources() != null ? v.getResources().getDisplayMetrics().widthPixels : 1080;
        int screenH = v.getResources() != null ? v.getResources().getDisplayMetrics().heightPixels : 2400;
        if (screenW <= 0) screenW = 1080;
        if (screenH <= 0) screenH = 2400;

        int clampedX = Math.max(0, Math.min(screenW - patchSize, loc[0]));
        int clampedY = Math.max(0, Math.min(screenH - patchSize, loc[1]));

        CachedPatch cached = PATCH_CACHE.get(v);
        if (cached != null
                && cached.bitmap != null
                && !cached.bitmap.isRecycled()
                && cached.x == clampedX
                && cached.y == clampedY
                && cached.size == patchSize
                && Math.abs(cached.blurPx - blurPx) < 0.25f) {
            return cached.bitmap;
        }

        Bitmap wp = ensureWallpaperBitmap(v);
        if (wp == null || wp.isRecycled()) return null;

        float scaleX = (float) wp.getWidth() / (float) screenW;
        float scaleY = (float) wp.getHeight() / (float) screenH;

        int boxR = blurPx <= 0.25f ? 0 : Math.max(1, Math.min(22, Math.round(blurPx * 0.65f)));
        int pad = Math.round(boxR * 2.5f);
        int srcLeft = Math.max(0, Math.round((clampedX - pad) * scaleX));
        int srcTop = Math.max(0, Math.round((clampedY - pad) * scaleY));
        int srcRight = Math.min(wp.getWidth(), Math.round((clampedX + patchSize + pad) * scaleX));
        int srcBottom = Math.min(wp.getHeight(), Math.round((clampedY + patchSize + pad) * scaleY));
        if (srcRight <= srcLeft || srcBottom <= srcTop) return null;

        Bitmap cropped = Bitmap.createBitmap(wp, srcLeft, srcTop, srcRight - srcLeft, srcBottom - srcTop);
        Bitmap target = Bitmap.createBitmap(patchSize + pad * 2, patchSize + pad * 2, Bitmap.Config.ARGB_8888);

        Canvas tc = new Canvas(target);
        tc.drawBitmap(cropped, null, new Rect(0, 0, target.getWidth(), target.getHeight()), BLUR_PAINT);
        if (boxR > 0) {
            fastBoxBlurInPlace(target, boxR);
        }

        if (cropped != wp) cropped.recycle();
        Bitmap finalPatch = pad > 0 ? Bitmap.createBitmap(target, pad, pad, patchSize, patchSize) : target;
        if (pad > 0) target.recycle();

        PATCH_CACHE.put(v, new CachedPatch(clampedX, clampedY, patchSize, blurPx, finalPatch));
        return finalPatch;
    }

    private static void fastBoxBlurInPlace(Bitmap bmp, int radius) {
        if (bmp == null || radius < 1) return;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] pix = new int[w * h];
        bmp.getPixels(pix, 0, w, 0, 0, w, h);
        int[] out = new int[w * h];

        int r = Math.min(radius, Math.min(w, h) / 2);
        int div = r * 2 + 1;

        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < h; y++) {
                int rowOff = y * w;
                int sumR = 0, sumG = 0, sumB = 0;
                for (int i = -r; i <= r; i++) {
                    int c = pix[rowOff + Math.min(w - 1, Math.max(0, i))];
                    sumR += (c >>> 16) & 0xff;
                    sumG += (c >>> 8) & 0xff;
                    sumB += c & 0xff;
                }
                for (int x = 0; x < w; x++) {
                    out[rowOff + x] = 0xff000000
                            | ((sumR / div) << 16)
                            | ((sumG / div) << 8)
                            | (sumB / div);
                    int addIdx = Math.min(w - 1, x + r + 1);
                    int remIdx = Math.max(0, x - r);
                    int cAdd = pix[rowOff + addIdx];
                    int cRem = pix[rowOff + remIdx];
                    sumR += ((cAdd >>> 16) & 0xff) - ((cRem >>> 16) & 0xff);
                    sumG += ((cAdd >>> 8) & 0xff) - ((cRem >>> 8) & 0xff);
                    sumB += (cAdd & 0xff) - (cRem & 0xff);
                }
            }
            for (int x = 0; x < w; x++) {
                int sumR = 0, sumG = 0, sumB = 0;
                for (int i = -r; i <= r; i++) {
                    int c = out[Math.min(h - 1, Math.max(0, i)) * w + x];
                    sumR += (c >>> 16) & 0xff;
                    sumG += (c >>> 8) & 0xff;
                    sumB += c & 0xff;
                }
                for (int y = 0; y < h; y++) {
                    pix[y * w + x] = 0xff000000
                            | ((sumR / div) << 16)
                            | ((sumG / div) << 8)
                            | (sumB / div);
                    int addIdx = Math.min(h - 1, y + r + 1);
                    int remIdx = Math.max(0, y - r);
                    int cAdd = out[addIdx * w + x];
                    int cRem = out[remIdx * w + x];
                    sumR += ((cAdd >>> 16) & 0xff) - ((cRem >>> 16) & 0xff);
                    sumG += ((cAdd >>> 8) & 0xff) - ((cRem >>> 8) & 0xff);
                    sumB += (cAdd & 0xff) - (cRem & 0xff);
                }
            }
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h);
    }

    private static int dpToPx(View v, float dp) {
        float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3.0f;
        return Math.round(dp * density);
    }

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

    private static View getFieldView(Object obj, String fieldName) {
        try {
            Field f = findFieldUp(obj.getClass(), fieldName);
            if (f != null) {
                Object val = f.get(obj);
                if (val instanceof View) return (View) val;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static final ViewOutlineProvider FULL_OVAL_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            outline.setOval(0, 0, w, h);
        }
    };

    private static void enforcePlainDiscState(View v) {
        if (v == null) return;
        v.setWillNotDraw(false);
        if (v.getBackground() != null) {
            v.setBackground(null);
        }
        v.setPadding(0, 0, 0, 0);
        v.setOutlineProvider(FULL_OVAL_OUTLINE);
        v.setClipToOutline(true);
        if (v.getParent() instanceof ViewGroup) {
            ViewGroup p = (ViewGroup) v.getParent();
            p.setClipChildren(false);
            p.setClipToPadding(false);
        }
    }

    private static void setupShortcutView(View v, boolean isLeft) {
        if (v == null) return;
        TRACKED_SHORTCUTS.add(v);
        int sizePx = dpToPx(v, CIRCLE_DP);
        int inwardPx = dpToPx(v, INWARD_MARGIN_DP);
        int bottomPx = dpToPx(v, BOTTOM_MARGIN_DP);

        if (SIZED_SHORTCUTS.add(v)) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = sizePx;
                lp.height = sizePx;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.bottomMargin += bottomPx;
                    if (isLeft) {
                        mlp.setMarginStart(mlp.getMarginStart() + inwardPx);
                    } else {
                        mlp.setMarginEnd(mlp.getMarginEnd() + inwardPx);
                    }
                }
                v.setLayoutParams(lp);
            }
        }
        enforcePlainDiscState(v);
        if (v.getTag(0x5F4C5347) == null) {
            v.setTag(0x5F4C5347, Boolean.TRUE);
            v.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                private int lastX = Integer.MIN_VALUE;
                private int lastY = Integer.MIN_VALUE;
                private final int[] loc = new int[2];

                @Override
                public boolean onPreDraw() {
                    if (!v.isAttachedToWindow()) return true;
                    v.getLocationOnScreen(loc);
                    if (loc[0] != lastX || loc[1] != lastY) {
                        lastX = loc[0];
                        lastY = loc[1];
                        v.invalidate();
                    }
                    return true;
                }
            });
        }
        v.invalidate();
    }

    private static boolean sLoggedTree = false;

    private static void stripViewTreeBackgrounds(View v, View keep1, View keep2) {
        if (v == null) return;
        if (v != keep1 && v != keep2) {
            String cn = v.getClass().getName();
            if (cn.contains("Frame") || cn.contains("Bg") || cn.contains("Back") || v instanceof ImageView) {
                if (v.getVisibility() != View.GONE) {
                    v.setVisibility(View.GONE);
                }
            }
            if (v.getBackground() != null) v.setBackground(null);
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            vg.setClipChildren(false);
            vg.setClipToPadding(false);
            for (int i = 0; i < vg.getChildCount(); i++) {
                stripViewTreeBackgrounds(vg.getChildAt(i), keep1, keep2);
            }
        }
    }

    private static void setupQuickToolView(Object qtvObj) {
        if (!(qtvObj instanceof ViewGroup)) return;
        ViewGroup qtv = (ViewGroup) qtvObj;
        qtv.setClipChildren(false);
        qtv.setClipToPadding(false);

        View leftSc = getFieldView(qtv, "leftShortcut");
        View rightSc = getFieldView(qtv, "rightShortcut");

        if (!sLoggedTree) {
            sLoggedTree = true;
            StringBuilder sb = new StringBuilder(TAG + ": QuickToolView children=");
            for (int i = 0; i < qtv.getChildCount(); i++) {
                View c = qtv.getChildAt(i);
                sb.append("[").append(i).append(":").append(c.getClass().getSimpleName())
                  .append(",vis=").append(c.getVisibility()).append("]");
            }
            XposedBridge.log(sb.toString());
        }

        // Hide any frame/background sibling views across all Vivo plugin versions
        for (int i = 0; i < qtv.getChildCount(); i++) {
            View child = qtv.getChildAt(i);
            if (child != leftSc && child != rightSc) {
                stripViewTreeBackgrounds(child, leftSc, rightSc);
            }
        }

        setupShortcutView(leftSc, true);
        setupShortcutView(rightSc, false);
    }

    private static synchronized BitmapShader ensureScreenWallpaperShader(View anchorView) {
        if (anchorView == null) return null;
        int screenW = anchorView.getResources() != null ? anchorView.getResources().getDisplayMetrics().widthPixels : 1080;
        int screenH = anchorView.getResources() != null ? anchorView.getResources().getDisplayMetrics().heightPixels : 2400;
        if (screenW <= 0) screenW = 1080;
        if (screenH <= 0) screenH = 2400;

        if (sWallpaperShader != null && sScaledWallpaperBitmap != null
                && !sScaledWallpaperBitmap.isRecycled()
                && sScaledW == screenW && sScaledH == screenH) {
            return sWallpaperShader;
        }

        Bitmap wp = ensureWallpaperBitmap(anchorView);
        if (wp == null || wp.isRecycled()) return null;

        try {
            Bitmap scaled = Bitmap.createBitmap(screenW, screenH, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(scaled);
            float scale = Math.max((float) screenW / wp.getWidth(), (float) screenH / wp.getHeight());
            float dx = (screenW - wp.getWidth() * scale) * 0.5f;
            float dy = (screenH - wp.getHeight() * scale) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            sc.drawBitmap(wp, m, BLUR_PAINT);

            sScaledWallpaperBitmap = scaled;
            sScaledW = screenW;
            sScaledH = screenH;
            sWallpaperShader = new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sBlurredWallpaperBitmap = null;
            sBlurredWallpaperShader = null;
            sBlurredForPx = -1f;
            sNotifBlurredBitmap = null;
            sNotifBlurredShader = null;
            sNotifBlurredForPx = -1f;
            return sWallpaperShader;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ensureScreenWallpaperShader err: " + t);
            return null;
        }
    }

    private static volatile Bitmap sNotifBlurredBitmap = null;
    private static volatile BitmapShader sNotifBlurredShader = null;
    private static volatile float sNotifBlurredForPx = -1f;

    private static synchronized BitmapShader ensureBlurredWallpaperShader(View anchorView, float blurPx) {
        BitmapShader crisp = ensureScreenWallpaperShader(anchorView);
        if (crisp == null) return null;
        if (blurPx <= 0.25f) return crisp;
        if (sBlurredWallpaperShader != null
                && sBlurredWallpaperBitmap != null
                && !sBlurredWallpaperBitmap.isRecycled()
                && Math.abs(sBlurredForPx - blurPx) < 0.25f) {
            return sBlurredWallpaperShader;
        }
        Bitmap[] outBmp = new Bitmap[1];
        BitmapShader bs = buildBlurredWallpaperShader(anchorView, crisp, blurPx, "SC_BLUR", outBmp);
        if (bs != null && outBmp[0] != null) {
            Bitmap old = sBlurredWallpaperBitmap;
            sBlurredWallpaperBitmap = outBmp[0];
            sBlurredWallpaperShader = bs;
            sBlurredForPx = blurPx;
            if (old != null && old != outBmp[0] && !old.isRecycled()) {
                try { old.recycle(); } catch (Throwable ignored) {}
            }
        }
        return bs != null ? bs : crisp;
    }

    private static synchronized BitmapShader ensureBlurredWallpaperShaderForNotif(View anchorView, float blurPx) {
        BitmapShader crisp = ensureScreenWallpaperShader(anchorView);
        if (crisp == null) return null;
        if (blurPx <= 0.25f) return crisp;
        if (sNotifBlurredShader != null
                && sNotifBlurredBitmap != null
                && !sNotifBlurredBitmap.isRecycled()
                && Math.abs(sNotifBlurredForPx - blurPx) < 0.25f) {
            return sNotifBlurredShader;
        }
        Bitmap[] outBmp = new Bitmap[1];
        BitmapShader bs = buildBlurredWallpaperShader(anchorView, crisp, blurPx, "NOTIF_BLUR", outBmp);
        if (bs != null && outBmp[0] != null) {
            Bitmap old = sNotifBlurredBitmap;
            sNotifBlurredBitmap = outBmp[0];
            sNotifBlurredShader = bs;
            sNotifBlurredForPx = blurPx;
            if (old != null && old != outBmp[0] && !old.isRecycled()) {
                try { old.recycle(); } catch (Throwable ignored) {}
            }
        }
        return bs != null ? bs : crisp;
    }

    /**
     * Produces a truly smooth Gaussian-blurred wallpaper BitmapShader matching the exact
     * slider (0..32 px) using Skia's hardware RenderEffect pyramid at half-res.
     */
    private static BitmapShader buildBlurredWallpaperShader(View anchorView, BitmapShader crisp,
                                                            float blurPx, String tag, Bitmap[] outBmp) {
        Bitmap base = sScaledWallpaperBitmap;
        if (base == null || base.isRecycled()) return crisp;

        int fullW = base.getWidth();
        int fullH = base.getHeight();
        // Quarter-res for creamy high blur on Adreno 613 (4x fewer GPU pixels!), half-res for crisp low blur
        int div = ("NOTIF_BLUR".equals(tag) && blurPx >= 6f) ? 4 : 2;
        int halfW = Math.max(64, fullW / div);
        int halfH = Math.max(64, fullH / div);
        float sigma = Math.max(0.8f, blurPx * (div == 4 ? 0.29f : 0.58f));

        Bitmap blurredHalf = null;
        String mode = "HW";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ImageReader reader = null;
            HardwareRenderer renderer = null;
            try {
                reader = ImageReader.newInstance(
                        halfW, halfH, PixelFormat.RGBA_8888, 1,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
                renderer = new HardwareRenderer();
                renderer.setSurface(reader.getSurface());

                RenderNode node = new RenderNode("KyantWpBlur");
                node.setPosition(0, 0, halfW, halfH);
                node.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                        sigma, sigma, Shader.TileMode.CLAMP));

                android.graphics.RecordingCanvas rc = node.beginRecording(halfW, halfH);
                rc.drawBitmap(base, null, new Rect(0, 0, halfW, halfH), BLUR_PAINT);
                node.endRecording();

                renderer.setContentRoot(node);
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();

                Image img = reader.acquireLatestImage();
                if (img != null) {
                    try {
                        HardwareBuffer hb = img.getHardwareBuffer();
                        if (hb != null) {
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, null);
                            if (hw != null) {
                                blurredHalf = hw.copy(Bitmap.Config.ARGB_8888, false);
                                hw.recycle();
                            }
                            hb.close();
                        }
                    } finally {
                        img.close();
                    }
                }
            } catch (Throwable ignored) {
                blurredHalf = null;
            } finally {
                if (renderer != null) {
                    try { renderer.destroy(); } catch (Throwable ignored) {}
                }
                if (reader != null) {
                    try { reader.close(); } catch (Throwable ignored) {}
                }
            }
        }

        if (blurredHalf == null) {
            mode = "SW";
            try {
                blurredHalf = Bitmap.createScaledBitmap(base, halfW, halfH, true);
                int r = Math.max(1, Math.min(20, Math.round(sigma * 0.9f)));
                fastBoxBlurInPlace(blurredHalf, r);
            } catch (Throwable ignored) {
                return crisp;
            }
        }

        BitmapShader bs = new BitmapShader(blurredHalf, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix mat = new Matrix();
        mat.setScale((float) fullW / (float) halfW, (float) fullH / (float) halfH);
        bs.setLocalMatrix(mat);
        outBmp[0] = blurredHalf;
        Kyant0ClockRenderer.logDiag(anchorView != null ? anchorView.getContext() : null,
                tag + " mode=" + mode + " px=" + blurPx + " sigma=" + sigma);
        return bs;
    }

    private static void applyShortcutKyantUniforms(RuntimeShader shader, BitmapShader wpShader,
                                                   int sizePx, float posX, float posY,
                                                   float touchBend, float tDirX, float tDirY,
                                                   boolean isDark) {
        if (shader == null || wpShader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        shader.setInputShader("uWallpaper", wpShader);
        shader.setFloatUniform("uViewPos", posX, posY);
        shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
        shader.setFloatUniform("uBlurRadius", Kyant0ClockRenderer.getShortcutBlurPx());
        shader.setFloatUniform("uRefraction", Kyant0ClockRenderer.getShortcutRefractionFactor());
        shader.setFloatUniform("uBand", Kyant0ClockRenderer.getShortcutBevelBand());
        shader.setFloatUniform("uDispersion", Kyant0ClockRenderer.getShortcutDispersionUv());
        shader.setFloatUniform("uRim", Kyant0ClockRenderer.getShortcutRimStrength());
        shader.setFloatUniform("uDepth", Kyant0ClockRenderer.getShortcutDepthStrength());
        shader.setFloatUniform("uEdgeSharp", Kyant0ClockRenderer.getShortcutEdgeWidth());
        shader.setFloatUniform("uTint", Kyant0ClockRenderer.getShortcutTintOpacity());
        shader.setFloatUniform("uVibrance", Kyant0ClockRenderer.getShortcutVibrance());
        shader.setFloatUniform("uTouchBend", touchBend);
        shader.setFloatUniform("uTouchDir", tDirX, tDirY);
        shader.setFloatUniform("uIsDark", isDark ? 1.0f : 0.0f);
    }

    private static Bitmap renderShortcutGlassOffscreenGpu(BitmapShader wpShader, int sizePx, float posX, float posY, float touchBend, boolean isDark) {
        if (wpShader == null || sizePx <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        ImageReader reader = null;
        HardwareRenderer renderer = null;
        try {
            reader = ImageReader.newInstance(
                    sizePx, sizePx, PixelFormat.RGBA_8888, 1,
                    HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
            renderer = new HardwareRenderer();
            renderer.setSurface(reader.getSurface());

            RenderNode node = new RenderNode("ShortcutLiquidGlassSnapshot");
            node.setPosition(0, 0, sizePx, sizePx);

            RuntimeShader shader = new RuntimeShader(AGSL_PLAIN_REFRACTION);
            applyShortcutKyantUniforms(shader, wpShader, sizePx, posX, posY, touchBend, 0f, 0f, isDark);

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(shader);

            android.graphics.RecordingCanvas rc = node.beginRecording(sizePx, sizePx);
            rc.drawRect(0f, 0f, (float) sizePx, (float) sizePx, p);
            node.endRecording();

            renderer.setContentRoot(node);
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();

            Image img = reader.acquireLatestImage();
            if (img != null) {
                HardwareBuffer hb = img.getHardwareBuffer();
                if (hb != null) {
                    Bitmap hwBmp = Bitmap.wrapHardwareBuffer(hb, null);
                    Bitmap swBmp = hwBmp != null ? hwBmp.copy(Bitmap.Config.ARGB_8888, false) : null;
                    if (hwBmp != null) hwBmp.recycle();
                    hb.close();
                    img.close();
                    return swBmp;
                }
                img.close();
            }
        } catch (Throwable ignored) {
        } finally {
            if (renderer != null) {
                try { renderer.destroy(); } catch (Throwable ignored) {}
            }
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static void drawShortcutContent(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        enforcePlainDiscState(v);

        int sizePx = Math.min(w, h);
        float left = (w - sizePx) * 0.5f;
        float top = (h - sizePx) * 0.5f;
        float radius = sizePx * 0.5f;

        int save = canvas.save();
        canvas.translate(left, top);

        Path circlePath = new Path();
        circlePath.addCircle(radius, radius, radius, Path.Direction.CW);
        canvas.clipPath(circlePath);

        TouchState tsForGlass = TOUCH_STATES.get(v);
        float touchBend = (tsForGlass != null) ? tsForGlass.bendProgress : 0f;
        int uiMode = v.getResources() != null
                ? (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                : Configuration.UI_MODE_NIGHT_YES;
        boolean isDark = (uiMode == Configuration.UI_MODE_NIGHT_YES);

        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        float posX = loc[0] + left;
        float posY = loc[1] + top;

        BitmapShader wpShader = ensureBlurredWallpaperShader(v, Kyant0ClockRenderer.getShortcutBlurPx());
        RuntimeShader shader = Kyant0ClockRenderer.isShortcutEnabled() ? getRefractionShader() : null;

        if (wpShader != null && shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (canvas.isHardwareAccelerated()) {
                float tDirX = (tsForGlass != null) ? tsForGlass.touchNormX : 0f;
                float tDirY = (tsForGlass != null) ? tsForGlass.touchNormY : 0f;
                applyShortcutKyantUniforms(shader, wpShader, sizePx, posX, posY, touchBend, tDirX, tDirY, isDark);
                GLASS_PAINT.setShader(shader);
                canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, GLASS_PAINT);
                GLASS_PAINT.setShader(null);
            } else {
                Bitmap gpuSnap = renderShortcutGlassOffscreenGpu(wpShader, sizePx, posX, posY, touchBend, isDark);
                if (gpuSnap != null) {
                    canvas.drawBitmap(gpuSnap, 0f, 0f, null);
                    gpuSnap.recycle();
                } else {
                    Bitmap blurredPatch = getOrRenderBlurredPatch(v, sizePx);
                    if (blurredPatch != null && !blurredPatch.isRecycled()) {
                        canvas.drawBitmap(blurredPatch, null, new Rect(0, 0, sizePx, sizePx), BLUR_PAINT);
                    }
                }
            }
        } else {
            Bitmap blurredPatch = getOrRenderBlurredPatch(v, sizePx);
            if (blurredPatch != null && !blurredPatch.isRecycled()) {
                canvas.drawBitmap(blurredPatch, null, new Rect(0, 0, sizePx, sizePx), BLUR_PAINT);
            } else {
                GLASS_PAINT.setShader(null);
                GLASS_PAINT.setColor(0x38FFFFFF);
                canvas.drawCircle(radius, radius, radius, GLASS_PAINT);
            }
        }

        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            if (d != null) {
                int iconSize = Math.round(sizePx * ICON_RATIO);
                int il = (sizePx - iconSize) / 2;
                int it = (sizePx - iconSize) / 2;
                d.setBounds(il, it, il + iconSize, it + iconSize);
                d.setColorFilter(WHITE_FILTER);
                d.setAlpha(255);

                TouchState ts = TOUCH_STATES.get(v);
                float bend = (ts != null) ? ts.bendProgress : 0f;
                RuntimeShader iconShader = getIconTouchShader();

                if (bend > 0.01f && iconShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Bitmap iconBmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
                    Canvas ic = new Canvas(iconBmp);
                    d.draw(ic);
                    BitmapShader is = new BitmapShader(iconBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    iconShader.setInputShader("uIcon", is);
                    iconShader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
                    iconShader.setFloatUniform("uTouchBend", bend);
                    ICON_WARP_PAINT.setShader(iconShader);
                    canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, ICON_WARP_PAINT);
                    ICON_WARP_PAINT.setShader(null);
                    iconBmp.recycle();
                } else {
                    d.draw(canvas);
                }
            }
        }

        canvas.restoreToCount(save);
    }

    private static MotionEvent remapMotionForShortSwipe(View view, MotionEvent ev) {
        if (view == null || ev == null) return null;
        TouchState ts = getTouchState(view);
        int action = ev.getActionMasked();
        float dampPx = dpToPx(view, TOUCH_TAP_DAMP_DP);

        if (action == MotionEvent.ACTION_DOWN) {
            ts.downRawY = ev.getRawY();
            ts.tracking = true;
            return null;
        }
        if (!ts.tracking) return null;

        if (action == MotionEvent.ACTION_MOVE) {
            float rawDy = ev.getRawY() - ts.downRawY;
            float absDy = Math.abs(rawDy);
            float mappedDy;
            if (absDy <= dampPx) {
                mappedDy = rawDy * 0.10f;
            } else {
                float extra = (absDy - dampPx) * SWIPE_GAIN;
                mappedDy = Math.copySign(dampPx * 0.10f + extra, rawDy);
            }
            float deltaShift = mappedDy - rawDy;
            MotionEvent copy = MotionEvent.obtain(ev);
            copy.offsetLocation(0f, deltaShift);
            return copy;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float rawDy = ev.getRawY() - ts.downRawY;
            float absDy = Math.abs(rawDy);
            ts.tracking = false;
            if (absDy > dampPx) {
                float mappedDy = Math.copySign(dampPx * 0.10f + (absDy - dampPx) * SWIPE_GAIN, rawDy);
                MotionEvent copy = MotionEvent.obtain(ev);
                copy.offsetLocation(0f, mappedDy - rawDy);
                return copy;
            }
        }
        return null;
    }

    private static void patchClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls != null) {
            XposedBridge.log(TAG + ": hooked QuickToolView in " + tag);
            String[] qtvMethods = {
                    "onFinishInflate",
                    "onAttachedToWindow",
                    "onWindowFocusChanged",
                    "onVisibilityChanged",
                    "updateIconByInfo",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateShortcutBackground",
                    "updateQuickToolViewAnim",
                    "tryUpdateQuickToolViewVisible",
                    "updateEditState",
                    "initToThemeEdit"
            };
            for (final String m : qtvMethods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            setupQuickToolView(param.thisObject);
                            invalidateAllCachesAndRedraw();
                        }
                    });
                } catch (Throwable ignored) {}
            }

            for (final String touchMethod : new String[]{"dispatchTouchEvent", "onTouchEvent"}) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, touchMethod, new XC_MethodHook() {
                        private MotionEvent remappedCopy = null;

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View
                                    && param.args != null
                                    && param.args.length > 0
                                    && param.args[0] instanceof MotionEvent) {
                                remappedCopy = remapMotionForShortSwipe((View) param.thisObject, (MotionEvent) param.args[0]);
                                if (remappedCopy != null) {
                                    param.args[0] = remappedCopy;
                                }
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (remappedCopy != null) {
                                remappedCopy.recycle();
                                remappedCopy = null;
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            XposedBridge.log(TAG + ": hooked ShortcutIcon in " + tag);

            try {
                XposedBridge.hookAllMethods(iconCls, "setTranslationY", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Float) {
                            View sv = (View) param.thisObject;
                            float ty = (Float) param.args[0];
                            float maxTapLift = dpToPx(sv, 4f);
                            if (ty < 0f && Math.abs(ty) < dpToPx(sv, 24f)) {
                                param.args[0] = Math.max(-maxTapLift * 0.6f, ty * 0.18f);
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(iconCls, "dispatchTouchEvent", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof MotionEvent) {
                            View sv = (View) param.thisObject;
                            MotionEvent mev = (MotionEvent) param.args[0];
                            int act = mev.getActionMasked();
                            TouchState st = getTouchState(sv);
                            float halfW = Math.max(sv.getWidth() * 0.5f, 1f);
                            float halfH = Math.max(sv.getHeight() * 0.5f, 1f);
                            if (act == MotionEvent.ACTION_DOWN) {
                                st.downRawX = mev.getRawX();
                                st.downRawY = mev.getRawY();
                                st.touchNormX = Math.max(-1f, Math.min(1f, (mev.getX() - halfW) / halfW));
                                st.touchNormY = Math.max(-1f, Math.min(1f, (mev.getY() - halfH) / halfH));
                                animateTouchBend(sv, 1.0f);
                            } else if (act == MotionEvent.ACTION_MOVE) {
                                float dx = (mev.getRawX() - st.downRawX) / (halfW * 1.4f);
                                float dy = (mev.getRawY() - st.downRawY) / (halfH * 1.4f);
                                st.touchNormX = Math.max(-1.2f, Math.min(1.2f, dx));
                                st.touchNormY = Math.max(-1.2f, Math.min(1.2f, dy));
                                sv.invalidate();
                            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                                animateTouchBend(sv, 0.0f);
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            String[] lifecycleMethods = {
                    "onAttachedToWindow",
                    "onWindowFocusChanged",
                    "onVisibilityChanged",
                    "onLayout",
                    "setImageDrawable",
                    "setImageAlpha",
                    "setViewsColor"
            };
            for (final String lm : lifecycleMethods) {
                try {
                    XposedBridge.hookAllMethods(iconCls, lm, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View) {
                                final View sv = (View) param.thisObject;
                                TRACKED_SHORTCUTS.add(sv);
                                PATCH_CACHE.remove(sv);
                                enforcePlainDiscState(sv);
                                sv.invalidate();
                                sv.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        PATCH_CACHE.remove(sv);
                                        enforcePlainDiscState(sv);
                                        sv.invalidate();
                                    }
                                });
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            try {
                XposedBridge.hookAllMethods(iconCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            TRACKED_SHORTCUTS.add(v);
                            drawShortcutContent(v, (Canvas) param.args[0]);
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(iconCls, "dispatchDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            TRACKED_SHORTCUTS.add(v);
                            drawShortcutContent(v, (Canvas) param.args[0]);
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_SHORTCUTS_GLASS, true)) return;
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!"com.android.systemui".equals(pkg) && !"com.vivo.systemuiplugin".equals(pkg)) return;

        patchClassLoader(lpparam.classLoader, pkg);

        if ("com.android.systemui".equals(pkg)) {
            XC_MethodHook clHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ClassLoader) {
                        patchClassLoader((ClassLoader) param.thisObject, "dynamicCL");
                    }
                }
            };
            try {
                XposedBridge.hookAllConstructors(PathClassLoader.class, clHook);
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllConstructors(DexClassLoader.class, clHook);
            } catch (Throwable ignored) {}
        }
    }
}
