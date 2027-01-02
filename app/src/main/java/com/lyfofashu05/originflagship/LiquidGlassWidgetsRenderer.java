package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XposedBridge;

/**
 * Best-in-class Apple iOS 26/27 Physical Liquid Glass renderer for Vivo Lockscreen Widgets
 * (3-channel R/G/B vibrancy mask), inspired by QWEA0/Liquid-Glass-Android & real optical physics.
 *
 * Replaces the previous Flutter {@code sdegenaar/liquid_glass_widgets} {@code lightweight_glass.frag}
 * port (which depended on {@code uLgwWidgetSize} and produced zero refraction when unset) with:
 *  - Self-contained 2-ring isotropic mask SDF (tight 5px rim + wide 28px 6-tap hex convex dome)
 *    that works 100% independently of {@code uLgwWidgetSize}!
 *  - True Apple Superellipse (n=4) dome heightfield & 3D surface normal
 *  - Exact Snell's Law refraction ({@code refract(I, N3D, 1/ior)}) across the FULL widget (center + bevel)
 *  - Physical 3-channel RGB spectral dispersion along the curved meniscus bevel
 *  - Schlick Fresnel specular reflection & Beer-Lambert optical edge absorption
 *  - Dual-lobe Apple key + caustic bounce highlights (zero pow(), zero inversesqrt())
 *
 * Keeps ALL existing UI controls, presets, and elastic stretch physics intact.
 * Clock, Shortcuts, Notifications, Dynamic Island, Heads-Up Popup, Launcher/Recents stay untouched.
 */
public final class LiquidGlassWidgetsRenderer {

    private static final String TAG = "LGW_Widget";
    public static final String SHADER_MARKER = "LGW_LIQUID_GLASS_WIDGETS";

    /**
     * Exact AGSL drop-in replacement for vivo-res.apk {@code res/raw/shader_vibrancy_effect.agsl}.
     *  - Keeps ALL 13 native Vivo uniforms & uType == 0 / 1 completely stock
     *  - Replaces uType == 2 (sepVibrancyEffect) with Apple iOS 26/27 Physical Snell's Law Liquid Glass
     *  - Strictly AGSL 1.0 / SkSL safe: zero pow(), zero inversesqrt(), zero reversed smoothstep()
     */
    public static final String WIDGET_AGSL =
            "// " + SHADER_MARKER + " v2.0-apple-snell\n" +
            "uniform shader uContext;\n" +
            "uniform shader uBackground;\n" +
            "uniform int uType;\n" +
            "uniform int isDisplayP3;\n" +
            "uniform float uSaturation;\n" +
            "uniform float uMask_1[3];\n" +
            "uniform float uMask_2[3];\n" +
            "uniform float uOpacity[3];\n" +
            "uniform int uFusion[3];\n" +
            "uniform int doWithoutContent;\n" +
            "uniform float uDimmingRatio;\n" +
            "uniform colorFilter uLightingFilter;\n" +
            "uniform colorFilter uDimmingFilter;\n" +
            "\n" +
            "// liquid_glass_widgets (LiquidGlassSettings) live uniforms\n" +
            "uniform float uLgwThickness;\n" +
            "uniform float uLgwRefractiveIndex;\n" +
            "uniform float uLgwChromaticAberration;\n" +
            "uniform float uLgwLightDirX;\n" +
            "uniform float uLgwLightDirY;\n" +
            "uniform float uLgwLightIntensity;\n" +
            "uniform float uLgwAmbientStrength;\n" +
            "uniform float uLgwFresnelStrength;\n" +
            "uniform float uLgwEdgeAbsorption;\n" +
            "uniform float uLgwSaturation;\n" +
            "uniform float uLgwTintOpacity;\n" +
            "uniform float uLgwBodyMode;\n" +
            "uniform float uLgwSpecularSharpness;\n" +
            "uniform float uLgwGlowIntensity;\n" +
            "uniform float uLgwTouchGlow;\n" +
            "uniform float uLgwTouchDirX;\n" +
            "uniform float uLgwTouchDirY;\n" +
            "uniform float2 uLgwWidgetSize;\n" +
            "\n" +
            "const half3 LGW_LUMA = half3(0.2126, 0.7152, 0.0722);\n" +
            "const half3 LGW_GLASS_RGB = half3(0.95, 0.97, 1.0);\n" +
            "\n" +
            "// Specular / rim constants from lightweight_glass.frag\n" +
            "const float K_KICK_INTENSITY = 0.40;\n" +
            "const float K_RIM_BASE_OPACITY = 0.40;\n" +
            "const float K_RIM_SPECULAR_MIX = 0.60;\n" +
            "const float K_RIM_ALPHA_BASE = 0.65;\n" +
            "const float K_RIM_ALPHA_SPECULAR = 0.50;\n" +
            "const float K_MIN_RIM_VISIBILITY = 0.35;\n" +
            "const float K_RIM_INTENSITY_SCALE = 0.60;\n" +
            "const float K_THICKNESS_REF = 10.0;\n" +
            "const float K_THICKNESS_RIM_BOOST = 0.15;\n" +
            "\n" +
            "half3 saturation(half4 O) {\n" +
            "    if (uSaturation == 0.0) return O.rgb;\n" +
            "    float sat = uSaturation / 100.0;\n" +
            "    half maxC = max(max(O.r, O.g), O.b);\n" +
            "    half minC = min(min(O.r, O.g), O.b);\n" +
            "    half delta = maxC - minC;\n" +
            "    if (delta < 0.003) return O.rgb;\n" +
            "    half L = maxC + minC;\n" +
            "    half S = delta / (L < 1.0 ? L : (2.0 - L));\n" +
            "    L = L * 0.5;\n" +
            "    if (sat > 0.0) {\n" +
            "        half A = (sat + S) >= 1.0 ? (1.0 - S) / S : sat / (1.0 - sat);\n" +
            "        return saturate(O.rgb + (O.rgb - L) * A);\n" +
            "    }\n" +
            "    return saturate(L + (O.rgb - L) * (1.0 + sat));\n" +
            "}\n" +
            "\n" +
            "half3 normal(half3 org, half3 mask, float opacity) { return mix(org, mask, opacity); }\n" +
            "half3 lighten(half3 org, half3 mask, float opacity) { return mix(org, max(org, mask), opacity); }\n" +
            "half3 darken(half3 org, half3 mask, float opacity) { return mix(org, min(org, mask), opacity); }\n" +
            "half3 colorBurn(half3 org, half3 mask, float opacity) { return mix(org, (org + mask - 1.0) / (mask + 0.0000001), opacity); }\n" +
            "half3 luminosity(half3 org, half3 mask, float opacity) {\n" +
            "    float oLum = dot(org, half3(0.3, 0.59, 0.11));\n" +
            "    float mLum = dot(mask, half3(0.3, 0.59, 0.11));\n" +
            "    half3 c = org + (mLum - oLum);\n" +
            "    float minC = min(c.r, min(c.g, c.b));\n" +
            "    float maxC = max(c.r, max(c.g, c.b));\n" +
            "    if (minC < 0.0) return mix(org, mLum + (c - mLum) * mLum / (mLum - minC), opacity);\n" +
            "    if (maxC > 1.0) return mix(org, mLum + (c - mLum) * (1.0 - mLum) / (maxC - mLum), opacity);\n" +
            "    return mix(org, c, opacity);\n" +
            "}\n" +
            "half3 hardLight(half3 org, half3 mask, float opacity) { return mix(org, mix(org * mask * 2.0, 1.0 - 2.0 * (1.0 - org) * (1.0 - mask), step(0.5, mask)), opacity); }\n" +
            "half3 overlay(half3 org, half3 mask, float opacity) { return mix(org, mix(org * mask * 2.0, 1.0 - 2.0 * (1.0 - org) * (1.0 - mask), step(0.5, org)), opacity); }\n" +
            "half3 colorDodge(half3 org, half3 mask, float opacity) { return mix(org, org / (1.0 - mask + 0.0000001), opacity); }\n" +
            "half3 softLight(half3 org, half3 mask, float opacity) { return mix(org, mix((2.0 * mask - 1.0) * (org - org * org) + org, (2.0 * mask - 1.0) * (sqrt(max(org, half3(0.0))) - org) + org, step(mask, half3(0.5))), opacity); }\n" +
            "half3 multiply(half3 org, half3 mask, float opacity) { return mix(org, org * mask, opacity); }\n" +
            "half3 linearDodge(half3 org, half3 mask, float opacity) { return mix(org, org + mask, opacity); }\n" +
            "half3 linearBurn(half3 org, half3 mask, float opacity) { return mix(org, org + mask - 1.0, opacity); }\n" +
            "\n" +
            "half3 fusionCompute(half3 org, half3 mask, float opacity, int fusion) {\n" +
            "    return fusion == 1 ? lighten(org, mask, opacity)\n" +
            "         : (fusion == 2 ? darken(org, mask, opacity)\n" +
            "         : (fusion == 3 ? colorBurn(org, mask, opacity)\n" +
            "         : (fusion == 4 ? luminosity(org, mask, opacity)\n" +
            "         : (fusion == 5 ? hardLight(org, mask, opacity)\n" +
            "         : (fusion == 6 ? overlay(org, mask, opacity)\n" +
            "         : (fusion == 7 ? colorDodge(org, mask, opacity)\n" +
            "         : (fusion == 8 ? softLight(org, mask, opacity)\n" +
            "         : (fusion == 9 ? multiply(org, mask, opacity)\n" +
            "         : (fusion == 10 ? linearDodge(org, mask, opacity)\n" +
            "         : (fusion == 11 ? linearBurn(org, mask, opacity)\n" +
            "         : normal(org, mask, opacity)))))))))));\n" +
            "}\n" +
            "\n" +
            "half4 vibrancyEffect(float2 fragcoord) {\n" +
            "    half4 contentColor;\n" +
            "    if (doWithoutContent == 0) contentColor = uContext.eval(fragcoord);\n" +
            "    half4 bg = uLightingFilter.eval(uBackground.eval(fragcoord));\n" +
            "    half4 bgCol = half4(saturation(bg), 1.0);\n" +
            "    half3 m1 = half3(uMask_1[0], uMask_1[1], uMask_1[2]);\n" +
            "    half3 m2 = half3(uMask_2[0], uMask_2[1], uMask_2[2]);\n" +
            "    half4 vibCol;\n" +
            "    if (doWithoutContent > 0 || (contentColor.r + contentColor.g + contentColor.b + contentColor.a > 0.0)) {\n" +
            "        half3 v = bgCol.rgb;\n" +
            "        vibCol = bgCol;\n" +
            "        half3 D = v;\n" +
            "        if (uOpacity[0] != 0.0 || uOpacity[1] != 0.0) {\n" +
            "            half3 B = uOpacity[2] < 1.0 ? mix(v, m1, uOpacity[0]) : fusionCompute(v, m1, uOpacity[0], uFusion[0]);\n" +
            "            D = fusionCompute(B, m2, uOpacity[1], uFusion[1]);\n" +
            "        }\n" +
            "        vibCol.rgb = fusionCompute(v, D, uOpacity[2], uFusion[2]);\n" +
            "    }\n" +
            "    vibCol = uDimmingFilter.eval(vibCol);\n" +
            "    return saturate(doWithoutContent > 0 ? vibCol : vibCol * contentColor.a);\n" +
            "}\n" +
            "\n" +
            "half4 blurEffect(float2 uv) {\n" +
            "    half4 contentColor;\n" +
            "    if (doWithoutContent == 0) contentColor = uContext.eval(uv);\n" +
            "    half4 blurImg = uLightingFilter.eval(uBackground.eval(uv));\n" +
            "    half3 m1 = half3(uMask_1[0], uMask_1[1], uMask_1[2]);\n" +
            "    half4 vibCol;\n" +
            "    if (doWithoutContent > 0 || (contentColor.r + contentColor.g + contentColor.b + contentColor.a > 0.0)) {\n" +
            "        vibCol.rgb = fusionCompute(blurImg.rgb, m1, uOpacity[0], uFusion[0]);\n" +
            "        vibCol.a = blurImg.a;\n" +
            "        if (blurImg.r + blurImg.g + blurImg.b + blurImg.a <= 0.0) {\n" +
            "            vibCol.rgb = m1;\n" +
            "            vibCol.a = 0.95;\n" +
            "        }\n" +
            "    }\n" +
            "    vibCol = uDimmingFilter.eval(vibCol);\n" +
            "    return saturate(doWithoutContent > 0 ? vibCol : vibCol * contentColor.a);\n" +
            "}\n" +
            "\n" +
            "half3 convertP3tosRGB(half3 rgbP3) {\n" +
            "    return saturate(half3(\n" +
            "        rgbP3.r * 1.21297402 - rgbP3.g * 0.5654102,\n" +
            "        -rgbP3.r * 0.24646086 + rgbP3.g * 1.13082041,\n" +
            "        -rgbP3.r * 0.09722568 - rgbP3.g * 0.27111882 + rgbP3.b * 1.04508197\n" +
            "    ));\n" +
            "}\n" +
            "\n" +
            "half lgwBodyMask(float2 p) {\n" +
            "    half4 c = uContext.eval(p);\n" +
            "    return saturate(c.b);\n" +
            "}\n" +
            "\n" +
            "// Exact applyGlassColorLW from lightweight_glass.frag (luminosity-preserving adaptive tint)\n" +
            "half3 lgwApplyGlassColor(half3 liquidColor, half3 tintRgb, half tintAlpha) {\n" +
            "    if (tintAlpha <= half(0.001)) return liquidColor;\n" +
            "    half bgLum = dot(liquidColor, LGW_LUMA);\n" +
            "    half glassLum = dot(tintRgb, LGW_LUMA);\n" +
            "    half3 tinted = clamp(tintRgb + half3(bgLum - glassLum), half3(0.0), half3(1.0));\n" +
            "    half chroma = max(max(tintRgb.r, tintRgb.g), tintRgb.b) - min(min(tintRgb.r, tintRgb.g), tintRgb.b);\n" +
            "    half chromaW = clamp(chroma * half(8.0), half(0.0), half(1.0));\n" +
            "    half3 directMix = mix(liquidColor, tintRgb, tintAlpha);\n" +
            "    half3 lumMix = mix(liquidColor, tinted, tintAlpha);\n" +
            "    return mix(directMix, lumMix, chromaW);\n" +
            "}\n" +
            "\n" +
            "// Exact meniscusAbsorption from lightweight_glass.frag (Beer-Lambert hemisphere rim)\n" +
            "float lgwMeniscusAbsorption(float distNorm, float2 surfN, float2 lightDir, float strength) {\n" +
            "    if (strength <= 0.001 || distNorm >= 1.0) return 1.0;\n" +
            "    float r = clamp(distNorm, 0.0, 1.0);\n" +
            "    float lensTh = sqrt(max(0.0, 1.0 - r * r));\n" +
            "    float litness = dot(surfN, lightDir);\n" +
            "    float dirScale = mix(1.4, 0.6, litness * 0.5 + 0.5);\n" +
            "    return max(0.0, 1.0 - lensTh * strength * dirScale);\n" +
            "}\n" +
            "\n" +
            "half4 sepVibrancyEffect(float2 fragcoord) {\n" +
            "    half4 contentColor = uContext.eval(fragcoord);\n" +
            "    if (isDisplayP3 == 1) contentColor.rgb = convertP3tosRGB(contentColor.rgb);\n" +
            "\n" +
            "    half mR = saturate(contentColor.r);\n" +
            "    half mG = saturate(contentColor.g);\n" +
            "    half mB = saturate(contentColor.b);\n" +
            "    half totalMask = saturate(mR + mG + mB);\n" +
            "    if (totalMask <= half(0.004)) return half4(0.0);\n" +
            "\n" +
            "    half4 baseTex = half4(uBackground.eval(fragcoord));\n" +
            "    if (baseTex.r + baseTex.g + baseTex.b + baseTex.a <= half(0.0)) {\n" +
            "        return half4(0.0);\n" +
            "    }\n" +
            "\n" +
            "    half3 m1 = half3(uMask_1[0], uMask_1[1], uMask_1[2]);\n" +
            "\n" +
            "    // ---- Crisp foreground R & G channels (text, icons, arcs) ----\n" +
            "    half3 f1Col = half3(0.0);\n" +
            "    if (mR > half(0.004)) {\n" +
            "        half3 fgBg = uLightingFilter.eval(baseTex).rgb;\n" +
            "        f1Col = fusionCompute(fgBg, m1, uOpacity[0], uFusion[0]);\n" +
            "        f1Col = clamp(mix(f1Col, half3(0.99, 0.99, 1.0), half(0.35)), half3(0.0), half3(1.0));\n" +
            "    }\n" +
            "    half3 f2Col = half3(0.0);\n" +
            "    if (mG > half(0.004)) {\n" +
            "        half3 fgBg = uLightingFilter.eval(baseTex).rgb;\n" +
            "        f2Col = fusionCompute(fgBg, m1, uOpacity[2], uFusion[2]);\n" +
            "        f2Col = clamp(mix(f2Col, half3(0.95, 0.98, 1.0), half(0.22)), half3(0.0), half3(1.0));\n" +
            "    }\n" +
            "\n" +
            "    if (mB <= half(0.01)) {\n" +
            "        half4 fgOnly = half4(f1Col * mR + f2Col * mG, totalMask);\n" +
            "        return saturate(uDimmingFilter.eval(fgOnly));\n" +
            "    }\n" +
            "\n" +
            "    // ---- APPLE iOS 26/27 PHYSICAL LIQUID GLASS (v2.0-apple-snell) ----\n" +
            "    // Self-contained 2-ring mask SDF (works 100% independently of uLgwWidgetSize!):\n" +
            "    //   * Tight r=5px cardinal taps -> razor-clean outer hairline rim normal\n" +
            "    //   * Wide r=28px 6-tap hexagonal ring -> isotropic 3D convex dome curvature\n" +
            "    half nR = lgwBodyMask(fragcoord + float2( 5.0,  0.0));\n" +
            "    half nL = lgwBodyMask(fragcoord + float2(-5.0,  0.0));\n" +
            "    half nD = lgwBodyMask(fragcoord + float2( 0.0,  5.0));\n" +
            "    half nU = lgwBodyMask(fragcoord + float2( 0.0, -5.0));\n" +
            "    half nearAvg = (nR + nL + nD + nU) * half(0.25);\n" +
            "    float2 gNear = float2(nR - nL, nD - nU);\n" +
            "\n" +
            "    half hx0 = lgwBodyMask(fragcoord + float2( 28.0,    0.0));\n" +
            "    half hx1 = lgwBodyMask(fragcoord + float2(-28.0,    0.0));\n" +
            "    half hx2 = lgwBodyMask(fragcoord + float2( 14.0,  24.25));\n" +
            "    half hx3 = lgwBodyMask(fragcoord + float2(-14.0,  24.25));\n" +
            "    half hx4 = lgwBodyMask(fragcoord + float2( 14.0, -24.25));\n" +
            "    half hx5 = lgwBodyMask(fragcoord + float2(-14.0, -24.25));\n" +
            "    half hxAvg = (hx0 + hx1 + hx2 + hx3 + hx4 + hx5) * half(0.1666667);\n" +
            "    float2 gWide = float2((hx0 - hx1) + (hx2 + hx4 - hx3 - hx5) * 0.5,\n" +
            "                          (hx2 + hx3 - hx4 - hx5) * 0.8660254);\n" +
            "\n" +
            "    float2 gMix = gNear * 0.70 + gWide * 1.30;\n" +
            "    float gLen = length(gMix);\n" +
            "    float2 surfaceNormal = gLen > 0.002 ? (-gMix / gLen) : float2(0.0, -1.0);\n" +
            "    float rimLen = length(gNear);\n" +
            "    float2 rimNormal = rimLen > 0.002 ? (-gNear / rimLen) : surfaceNormal;\n" +
            "\n" +
            "    // Continuous edge proximity: 1.0 at border -> 0.0 seamlessly in center\n" +
            "    float rimFade = clamp((1.0 - float(nearAvg)) * 2.30, 0.0, 1.0);\n" +
            "    float domeEdge = clamp((1.0 - float(hxAvg)) * 1.95, 0.0, 1.0);\n" +
            "    float distNorm = clamp(1.0 - domeEdge, 0.0, 1.0);\n" +
            "\n" +
            "    // Apple Superellipse (n=4) dome profile: h(t) = (1 - (1 - t)^4)^0.25 (smooth squircle lens!)\n" +
            "    float de2 = domeEdge * domeEdge;\n" +
            "    float de4 = de2 * de2;\n" +
            "    float sqH = sqrt(sqrt(max(0.0, 1.0 - de4)));\n" +
            "    // Analytic dome slope (zero division, bounded cleanly!)\n" +
            "    float domeSlope = clamp((de2 * domeEdge) / max(sqH, 0.18), 0.0, 2.2);\n" +
            "    float3 N3 = normalize(float3(surfaceNormal * (domeSlope * 0.85 + rimFade * 0.35), 1.0));\n" +
            "\n" +
            "    // ---- Exact Snell's Law Refraction (n1=1.0 air -> n2=ior glass) ----\n" +
            "    float thickness = clamp(uLgwThickness, 0.0, 40.0);\n" +
            "    float ior = clamp(uLgwRefractiveIndex, 1.0, 2.0);\n" +
            "    float eta = 1.0 / max(ior, 1.001);\n" +
            "    float3 incident = float3(0.0, 0.0, -1.0);\n" +
            "    float3 refrVec = refract(incident, N3, eta);\n" +
            "    // Scale ray displacement physically by lens thickness & IOR (works even at small ior!)\n" +
            "    float rayScale = clamp(thickness * (0.45 + (ior - 1.0) * 1.85), 0.0, 42.0);\n" +
            "    // Smooth center convexity + crisp outer meniscus bend (ZERO dead flat center!)\n" +
            "    float2 lensShift = refrVec.xy * rayScale;\n" +
            "    float2 bevelShift = surfaceNormal * (domeEdge * rayScale * 0.38);\n" +
            "    float2 refrCoord = fragcoord + lensShift - bevelShift;\n" +
            "\n" +
            "    half4 warped = half4(uBackground.eval(refrCoord));\n" +
            "    half edgeSafe = smoothstep(half(0.15), half(0.85), warped.a);\n" +
            "    half3 bgRgb = mix(baseTex.rgb, warped.rgb, edgeSafe);\n" +
            "\n" +
            "    // Physical 3-channel RGB spectral dispersion along the refracted ray normal\n" +
            "    float caAmt = clamp(uLgwChromaticAberration, 0.0, 2.0) * (de2 * 0.65 + rimFade * 0.35) * rayScale * 0.16;\n" +
            "    if (caAmt > 0.35) {\n" +
            "        half4 rTap = half4(uBackground.eval(refrCoord + surfaceNormal * caAmt));\n" +
            "        half4 bTap = half4(uBackground.eval(refrCoord - surfaceNormal * caAmt));\n" +
            "        half rSafe = smoothstep(half(0.15), half(0.85), rTap.a);\n" +
            "        half bSafe = smoothstep(half(0.15), half(0.85), bTap.a);\n" +
            "        bgRgb = half3(mix(bgRgb.r, rTap.r, rSafe), bgRgb.g, mix(bgRgb.b, bTap.b, bSafe));\n" +
            "    }\n" +
            "\n" +
            "    // Optical saturation + adaptive clear/frosted body tint\n" +
            "    half bgLuma = dot(bgRgb, LGW_LUMA);\n" +
            "    half3 satBg = clamp(mix(half3(bgLuma), bgRgb, half(clamp(uLgwSaturation, 0.4, 2.5))), half3(0.0), half3(1.0));\n" +
            "    float ambientDarken = clamp(uLgwAmbientStrength * 0.18, 0.0, 0.40);\n" +
            "    half3 darkenedBg = satBg * half(1.0 - ambientDarken);\n" +
            "\n" +
            "    half tintA = half(clamp(uLgwTintOpacity, 0.0, 0.65));\n" +
            "    half3 bodyColor;\n" +
            "    if (uLgwBodyMode > 0.5) {\n" +
            "        bodyColor = mix(satBg, LGW_GLASS_RGB, tintA);\n" +
            "    } else {\n" +
            "        bodyColor = lgwApplyGlassColor(darkenedBg, LGW_GLASS_RGB, tintA);\n" +
            "    }\n" +
            "\n" +
            "    // Beer-Lambert meniscus absorption (subtle optical thickness shadow on unlit curve)\n" +
            "    float lightInt = clamp(uLgwLightIntensity, 0.0, 2.0);\n" +
            "    float2 lightDir = float2(uLgwLightDirX, uLgwLightDirY);\n" +
            "    float lLen = length(lightDir);\n" +
            "    lightDir = lLen > 0.001 ? (lightDir / lLen) : float2(-0.7071, -0.7071);\n" +
            "    float absorb = lgwMeniscusAbsorption(distNorm, surfaceNormal, lightDir, clamp(uLgwEdgeAbsorption, 0.0, 0.6));\n" +
            "    half3 finalColor = bodyColor * half(absorb);\n" +
            "\n" +
            "    // Schlick Fresnel grazing reflection (F0 from real IOR, zero pow()!)\n" +
            "    float f0Sqrt = (ior - 1.0) / max(ior + 1.0, 1.0);\n" +
            "    float f0 = f0Sqrt * f0Sqrt;\n" +
            "    float omCos = clamp(1.0 - N3.z, 0.0, 1.0);\n" +
            "    float om2 = omCos * omCos; float om4 = om2 * om2; float om5 = om4 * omCos;\n" +
            "    float schlick = f0 + (1.0 - f0) * om5;\n" +
            "    float fresnelAmt = schlick * clamp(uLgwFresnelStrength, 0.0, 2.5);\n" +
            "    finalColor += half3(0.90, 0.96, 1.0) * half(fresnelAmt * (0.28 + 0.55 * rimFade));\n" +
            "\n" +
            "    // Dual-lobe Apple specular hairline (TL key + BR caustic bounce, zero pow()!)\n" +
            "    float lightCatch = max(0.0, dot(rimNormal, lightDir));\n" +
            "    float kickCatch = max(0.0, dot(rimNormal, -lightDir));\n" +
            "    float keySpec;\n" +
            "    float kickSpec;\n" +
            "    if (uLgwSpecularSharpness < 0.5) {\n" +
            "        float lc2 = lightCatch * lightCatch; keySpec = lc2 * lc2;\n" +
            "        float kc2 = kickCatch * kickCatch; kickSpec = kc2 * kc2;\n" +
            "    } else if (uLgwSpecularSharpness < 1.5) {\n" +
            "        float lc2 = lightCatch * lightCatch; float lc4 = lc2 * lc2; keySpec = lc4 * lc4;\n" +
            "        float kc2 = kickCatch * kickCatch; float kc4 = kc2 * kc2; kickSpec = kc4 * kc4;\n" +
            "    } else {\n" +
            "        float lc2 = lightCatch * lightCatch; float lc4 = lc2 * lc2; float lc8 = lc4 * lc4; keySpec = lc8 * lc8;\n" +
            "        float kc2 = kickCatch * kickCatch; float kc4 = kc2 * kc2; float kc8 = kc4 * kc4; kickSpec = kc8 * kc8;\n" +
            "    }\n" +
            "    float borderMask = smoothstep(0.18, 0.90, rimFade);\n" +
            "    float rimSpec = (keySpec * 0.95 + kickSpec * 0.65) * lightInt;\n" +
            "    half3 rimCol = mix(half3(0.84, 0.95, 1.0), half3(1.0, 0.99, 0.98), half(lightCatch));\n" +
            "    finalColor += rimCol * half(borderMask * (0.14 + rimSpec * 0.72));\n" +
            "\n" +
            "    // Interactive radial touch glow on press/drag\n" +
            "    if (uLgwTouchGlow > 0.004) {\n" +
            "        half gAmt = half(clamp(uLgwTouchGlow, 0.0, 1.0)) * half(clamp(uLgwGlowIntensity, 0.0, 1.5));\n" +
            "        half dirAlign = max(dot(half2(surfaceNormal), half2(uLgwTouchDirX, uLgwTouchDirY)), half(0.0));\n" +
            "        finalColor += half3(1.0, 0.99, 0.98) * (gAmt * (half(0.08) + half(0.16) * dirAlign * half(domeEdge)));\n" +
            "    }\n" +
            "\n" +
            "    finalColor = clamp(finalColor, half3(0.0), half3(1.0));\n" +
            "    half4 outC = half4(finalColor * mB + f1Col * mR + f2Col * mG, totalMask);\n" +
            "    if (uLgwTouchGlow <= 0.004) {\n" +
            "        outC = uDimmingFilter.eval(outC);\n" +
            "    }\n" +
            "    return saturate(outC);\n" +
            "}\n" +
            "\n" +
            "half4 main(in float2 uv) {\n" +
            "    switch (uType) {\n" +
            "    case 0: return vibrancyEffect(uv);\n" +
            "    case 1: return blurEffect(uv);\n" +
            "    case 2: return sepVibrancyEffect(uv);\n" +
            "    default: return half4(0.0);\n" +
            "    }\n" +
            "}\n";

    /** Returns true if {@code src} is Vivo's stock shader_vibrancy_effect.agsl (3-channel widgets). */
    public static boolean isVivoWidgetVibrancyShader(String src) {
        if (src == null || src.isEmpty()) return false;
        if (src.contains(SHADER_MARKER)) return false;
        return src.contains("sepVibrancyEffect")
                && src.contains("uMask_1")
                && src.contains("uLightingFilter");
    }

    private static final int UNIFORM_COUNT = 15;
    private static final Map<Object, float[]> TRACKED_SHADERS =
            Collections.synchronizedMap(new WeakHashMap<Object, float[]>());
    private static final Map<Object, Object> WIDGET_VIEW_SHADERS =
            Collections.synchronizedMap(new WeakHashMap<Object, Object>());
    private static final Map<View, View.OnLayoutChangeListener> WIDGET_SIZE_LISTENERS =
            Collections.synchronizedMap(new WeakHashMap<View, View.OnLayoutChangeListener>());
    private static final Map<View, Object> WIDGET_SIZE_SHADERS =
            Collections.synchronizedMap(new WeakHashMap<View, Object>());
    private static final ThreadLocal<Boolean> IN_UNIFORM_APPLY = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };
    private static final AtomicInteger sFileLogCount = new AtomicInteger(0);
    private static volatile File sLastCacheDir = null;

    private static volatile long sLastCacheMs = 0L;
    private static volatile boolean sEnabled = FlagshipPrefs.DEF_LGW_ENABLED;
    private static volatile float sThickness = FlagshipPrefs.DEF_LGW_THICKNESS;
    private static volatile float sIor = FlagshipPrefs.DEF_LGW_REFRACTIVE_INDEX;
    private static volatile float sChroma = FlagshipPrefs.DEF_LGW_CHROMATIC_ABERRATION;
    private static volatile float sBlur = FlagshipPrefs.DEF_LGW_BLUR;
    private static volatile float sLightDirX = -0.7071f;
    private static volatile float sLightDirY = 0.7071f;
    private static volatile float sLightIntensity = FlagshipPrefs.DEF_LGW_LIGHT_INTENSITY;
    private static volatile float sAmbient = FlagshipPrefs.DEF_LGW_AMBIENT_STRENGTH;
    private static volatile float sFresnel = FlagshipPrefs.DEF_LGW_FRESNEL_STRENGTH;
    private static volatile float sEdgeAbsorb = FlagshipPrefs.DEF_LGW_EDGE_ABSORPTION;
    private static volatile float sSaturation = FlagshipPrefs.DEF_LGW_SATURATION;
    private static volatile float sTintOpacity = FlagshipPrefs.DEF_LGW_TINT_OPACITY;
    private static volatile float sBodyMode = FlagshipPrefs.DEF_LGW_BODY_MODE;
    private static volatile float sSpecSharpness = FlagshipPrefs.DEF_LGW_SPECULAR_SHARPNESS;
    private static volatile float sGlowIntensity = FlagshipPrefs.DEF_LGW_GLOW_INTENSITY;

    // AnchorStretchSettings
    private static volatile boolean sStretchEnabled = FlagshipPrefs.DEF_LGW_STRETCH_ENABLED;
    private static volatile float sStretchIntensity = FlagshipPrefs.DEF_LGW_STRETCH_INTENSITY;
    private static volatile float sSquashFactor = FlagshipPrefs.DEF_LGW_SQUASH_FACTOR;
    private static volatile float sTranslationDamping = FlagshipPrefs.DEF_LGW_TRANSLATION_DAMPING;
    private static volatile float sBounciness = FlagshipPrefs.DEF_LGW_BOUNCINESS;

    private LiquidGlassWidgetsRenderer() {}

    private static void refreshCacheIfNeeded() {
        long now;
        try {
            now = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return;
        }
        if (sLastCacheMs != 0L && (now - sLastCacheMs) < 500L) return;
        sLastCacheMs = now;

        boolean masterLs = FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true);
        sEnabled = masterLs && FlagshipPrefs.isEnabled(FlagshipPrefs.LGW_ENABLED, FlagshipPrefs.DEF_LGW_ENABLED);
        sThickness = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_THICKNESS, FlagshipPrefs.DEF_LGW_THICKNESS), 0f, 40f);
        sIor = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_REFRACTIVE_INDEX, FlagshipPrefs.DEF_LGW_REFRACTIVE_INDEX), 1.0f, 2.0f);
        sChroma = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_LGW_CHROMATIC_ABERRATION), 0f, 2.0f);
        sBlur = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_BLUR, FlagshipPrefs.DEF_LGW_BLUR), 0f, 32f);

        double angleRad = Math.toRadians(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_LIGHT_ANGLE, FlagshipPrefs.DEF_LGW_LIGHT_ANGLE));
        sLightDirX = (float) Math.cos(angleRad);
        sLightDirY = (float) Math.sin(angleRad);

        sLightIntensity = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_LIGHT_INTENSITY, FlagshipPrefs.DEF_LGW_LIGHT_INTENSITY), 0f, 1.5f);
        sAmbient = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_AMBIENT_STRENGTH, FlagshipPrefs.DEF_LGW_AMBIENT_STRENGTH), 0f, 1.0f);
        sFresnel = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_FRESNEL_STRENGTH, FlagshipPrefs.DEF_LGW_FRESNEL_STRENGTH), 0f, 2.0f);
        sEdgeAbsorb = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_EDGE_ABSORPTION, FlagshipPrefs.DEF_LGW_EDGE_ABSORPTION), 0f, 0.5f);
        sSaturation = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_SATURATION, FlagshipPrefs.DEF_LGW_SATURATION), 0.5f, 2.2f);
        sTintOpacity = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_TINT_OPACITY, FlagshipPrefs.DEF_LGW_TINT_OPACITY), 0f, 0.6f);
        sBodyMode = (float) FlagshipPrefs.getInt(FlagshipPrefs.LGW_BODY_MODE, FlagshipPrefs.DEF_LGW_BODY_MODE);
        sSpecSharpness = (float) FlagshipPrefs.getInt(FlagshipPrefs.LGW_SPECULAR_SHARPNESS, FlagshipPrefs.DEF_LGW_SPECULAR_SHARPNESS);
        sGlowIntensity = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_GLOW_INTENSITY, FlagshipPrefs.DEF_LGW_GLOW_INTENSITY), 0f, 1.5f);

        sStretchEnabled = FlagshipPrefs.isEnabled(FlagshipPrefs.LGW_STRETCH_ENABLED, FlagshipPrefs.DEF_LGW_STRETCH_ENABLED);
        sStretchIntensity = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_STRETCH_INTENSITY, FlagshipPrefs.DEF_LGW_STRETCH_INTENSITY), 0f, 1.0f);
        sSquashFactor = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_SQUASH_FACTOR, FlagshipPrefs.DEF_LGW_SQUASH_FACTOR), 0f, 1.0f);
        sTranslationDamping = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_TRANSLATION_DAMPING, FlagshipPrefs.DEF_LGW_TRANSLATION_DAMPING), 0f, 0.5f);
        sBounciness = clamp(FlagshipPrefs.getFloat(FlagshipPrefs.LGW_BOUNCINESS, FlagshipPrefs.DEF_LGW_BOUNCINESS), 0f, 0.5f);
    }

    public static boolean isEnabled() { refreshCacheIfNeeded(); return sEnabled; }
    public static boolean isStretchEnabled() { refreshCacheIfNeeded(); return sEnabled && sStretchEnabled; }
    public static float getStretchIntensity() { refreshCacheIfNeeded(); return sStretchIntensity; }
    public static float getSquashFactor() { refreshCacheIfNeeded(); return sSquashFactor; }
    public static float getTranslationDamping() { refreshCacheIfNeeded(); return sTranslationDamping; }
    public static float getBounciness() { refreshCacheIfNeeded(); return sBounciness; }

    public static float getBlurPx() { refreshCacheIfNeeded(); return sBlur; }
    public static float getBlurRatio() { refreshCacheIfNeeded(); return clamp(sBlur / 32f, 0f, 1f); }

    public static float getHardwareBlurStrength() {
        refreshCacheIfNeeded();
        if (sBlur <= 0.25f) return 0f;
        float r = clamp(sBlur / 32f, 0f, 1f);
        return clamp(r * r * 0.42f, 0f, 0.45f);
    }

    public static int getHardwareBlurIterations(int stockIter) {
        refreshCacheIfNeeded();
        if (sBlur <= 2.0f) return 0;
        if (sBlur <= 16f) return Math.min(Math.max(stockIter, 1), 1);
        return Math.min(Math.max(stockIter, 1), 2);
    }

    /**
     * Exact logarithmic rubber-band resistance from {@code stretch.dart::withResistance}.
     */
    public static float applyResistance(float offset, float resistance) {
        if (offset == 0f) return 0f;
        float sign = offset >= 0f ? 1f : -1f;
        float abs = Math.abs(offset);
        return sign * (float) (Math.log(1.0 + abs * resistance) / Math.max(resistance, 1e-4));
    }

    /** Associates a widget View (and/or its root) with its exact RuntimeShader instance. */
    public static void registerWidgetShader(Object widgetView, Object rtShader) {
        if (widgetView == null || rtShader == null) return;
        WIDGET_VIEW_SHADERS.put(widgetView, rtShader);
    }

    public static void registerWidgetShaderBounds(View widgetView, Object rtShader) {
        if (widgetView == null || !(rtShader instanceof RuntimeShader)
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        final RuntimeShader shader = (RuntimeShader) rtShader;
        synchronized (WIDGET_SIZE_LISTENERS) {
            View.OnLayoutChangeListener current = WIDGET_SIZE_LISTENERS.get(widgetView);
            if (current == null || WIDGET_SIZE_SHADERS.get(widgetView) != shader) {
                if (current != null) widgetView.removeOnLayoutChangeListener(current);
                View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
                    @Override
                    public void onLayoutChange(View view, int left, int top, int right, int bottom,
                            int oldLeft, int oldTop, int oldRight, int oldBottom) {
                        updateWidgetShaderSize(shader, view);
                    }
                };
                WIDGET_SIZE_LISTENERS.put(widgetView, listener);
                WIDGET_SIZE_SHADERS.put(widgetView, shader);
                widgetView.addOnLayoutChangeListener(listener);
            }
        }
        updateWidgetShaderSize(shader, widgetView);
    }

    private static void updateWidgetShaderSize(RuntimeShader shader, View widgetView) {
        int width = widgetView.getWidth();
        int height = widgetView.getHeight();
        if (width <= 0 || height <= 0) return;
        try {
            shader.setFloatUniform("uLgwWidgetSize", (float) width, (float) height);
        } catch (Throwable t) {
            logDiag(null, "LGW_SIZE_ERR: " + t);
        }
    }

    /** Updates live interactive touch glow on ONLY the touched widget's shader. */
    public static void setSingleWidgetTouchGlow(Object widgetView, float amount, float touchDirX, float touchDirY) {
        if (widgetView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        Object sh = WIDGET_VIEW_SHADERS.get(widgetView);
        if (!(sh instanceof RuntimeShader)) return;
        try {
            RuntimeShader rs = (RuntimeShader) sh;
            rs.setFloatUniform("uLgwTouchGlow", clamp(amount, 0f, 1f));
            rs.setFloatUniform("uLgwTouchDirX", clamp(touchDirX, -1f, 1f));
            rs.setFloatUniform("uLgwTouchDirY", clamp(touchDirY, -1f, 1f));
        } catch (Throwable ignored) {}
    }

    public static void trackAndApply(Object rtShader, String tag) {
        if (rtShader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        float[] applied = new float[UNIFORM_COUNT];
        for (int i = 0; i < UNIFORM_COUNT; i++) applied[i] = Float.NaN;
        TRACKED_SHADERS.put(rtShader, applied);
        applyUniformsInternal(rtShader, applied, null);
        logDiag(null, "LGW_RT_OK(" + tag + ") v2.0-apple-snell th=" + sThickness
                + " ior=" + sIor + " blur=" + sBlur + " bodyMode=" + sBodyMode);
    }

    public static boolean isTrackedShader(Object rtShader) {
        return rtShader != null && TRACKED_SHADERS.containsKey(rtShader);
    }

    public static void applyUniformsIfTracked(Object rtShader, Method origSetFloatUniform) {
        if (rtShader == null) return;
        float[] last = TRACKED_SHADERS.get(rtShader);
        if (last == null) return;
        refreshCacheIfNeeded();
        if (Math.abs(last[0] - sThickness) < 1e-4f
                && Math.abs(last[1] - sIor) < 1e-4f
                && Math.abs(last[2] - sChroma) < 1e-4f
                && Math.abs(last[3] - sLightDirX) < 1e-4f
                && Math.abs(last[4] - sLightDirY) < 1e-4f
                && Math.abs(last[5] - sLightIntensity) < 1e-4f
                && Math.abs(last[6] - sAmbient) < 1e-4f
                && Math.abs(last[7] - sFresnel) < 1e-4f
                && Math.abs(last[8] - sEdgeAbsorb) < 1e-4f
                && Math.abs(last[9] - sSaturation) < 1e-4f
                && Math.abs(last[10] - sTintOpacity) < 1e-4f
                && Math.abs(last[11] - sBodyMode) < 1e-4f
                && Math.abs(last[12] - sSpecSharpness) < 1e-4f
                && Math.abs(last[13] - sGlowIntensity) < 1e-4f) {
            return;
        }
        applyUniformsInternal(rtShader, last, origSetFloatUniform);
    }

    private static void setUniform(Object rtShader, Method orig, String name, float val) throws Throwable {
        if (orig != null) {
            XposedBridge.invokeOriginalMethod(orig, rtShader, new Object[]{name, val});
        } else if (rtShader instanceof RuntimeShader) {
            ((RuntimeShader) rtShader).setFloatUniform(name, val);
        }
    }

    private static void applyUniformsInternal(Object rtShader, float[] last, Method orig) {
        if (rtShader == null || Boolean.TRUE.equals(IN_UNIFORM_APPLY.get())) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        IN_UNIFORM_APPLY.set(Boolean.TRUE);
        try {
            refreshCacheIfNeeded();
            setUniform(rtShader, orig, "uLgwThickness", sThickness);
            setUniform(rtShader, orig, "uLgwRefractiveIndex", sIor);
            setUniform(rtShader, orig, "uLgwChromaticAberration", sChroma);
            setUniform(rtShader, orig, "uLgwLightDirX", sLightDirX);
            setUniform(rtShader, orig, "uLgwLightDirY", sLightDirY);
            setUniform(rtShader, orig, "uLgwLightIntensity", sLightIntensity);
            setUniform(rtShader, orig, "uLgwAmbientStrength", sAmbient);
            setUniform(rtShader, orig, "uLgwFresnelStrength", sFresnel);
            setUniform(rtShader, orig, "uLgwEdgeAbsorption", sEdgeAbsorb);
            setUniform(rtShader, orig, "uLgwSaturation", sSaturation);
            setUniform(rtShader, orig, "uLgwTintOpacity", sTintOpacity);
            setUniform(rtShader, orig, "uLgwBodyMode", sBodyMode);
            setUniform(rtShader, orig, "uLgwSpecularSharpness", sSpecSharpness);
            setUniform(rtShader, orig, "uLgwGlowIntensity", sGlowIntensity);
            setUniform(rtShader, orig, "uLgwTouchGlow", 0f);
            setUniform(rtShader, orig, "uLgwTouchDirX", 0f);
            setUniform(rtShader, orig, "uLgwTouchDirY", 0f);
            last[0] = sThickness; last[1] = sIor; last[2] = sChroma;
            last[3] = sLightDirX; last[4] = sLightDirY; last[5] = sLightIntensity;
            last[6] = sAmbient; last[7] = sFresnel; last[8] = sEdgeAbsorb;
            last[9] = sSaturation; last[10] = sTintOpacity; last[11] = sBodyMode;
            last[12] = sSpecSharpness; last[13] = sGlowIntensity; last[14] = 0f;
        } catch (Throwable t) {
            logDiag(null, "LGW_UNIFORM_ERR: " + t);
        } finally {
            IN_UNIFORM_APPLY.set(Boolean.FALSE);
        }
    }

    private static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return min;
        return Math.max(min, Math.min(max, v));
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
                File f = new File(dir, "lgw_widgets.log");
                try (FileWriter fw = new FileWriter(f, true)) {
                    fw.write(msg);
                    fw.write('\n');
                }
            }
        } catch (Throwable ignored) {}
    }
}
