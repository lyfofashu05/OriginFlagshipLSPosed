package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Real Physics-Based 3D Optical Liquid Glass Engine (AGSL):
 * - Zero static wallpaper bitmap; 100% transparent to live underlying widgets, icons, and backdrop blur
 * - Analytic 3D convex meniscus heightfield z(x,y) -> true 3D surface normal N(x,y,z)
 * - Physical Schlick Fresnel (IOR = 1.52, F0 = 0.042) + Snell's Law RGB chromatic dispersion (nR=1.50, nG=1.52, nB=1.55)
 * - Dual-bounce Blinn-Phong specular caustic (TL primary + BR internal total reflection)
 */
public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";

    private static final String AGSL_PHYSICS_GLASS_ENGINE =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDarkBg;\n" +
            "uniform float uAlphaScale;\n" +
            "uniform float uBodyTint;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "float2 smooth2DNormal(float2 rel, float2 halfSize, float r) {\n" +
            "    float2 inner = max(halfSize - float2(r), float2(0.001));\n" +
            "    float2 q = abs(rel) - inner;\n" +
            "    float2 s = float2(rel.x >= 0.0 ? 1.0 : -1.0, rel.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    float2 grad = (max(q.x, q.y) > 0.0)\n" +
            "        ? s * max(q, float2(0.0))\n" +
            "        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));\n" +
            "    float len = length(grad);\n" +
            "    float2 nBox = len > 0.0001 ? (grad / len) : float2(0.0, -1.0);\n" +
            "    float2 nRad = normalize(rel + float2(0.0001));\n" +
            "    return normalize(mix(nBox, nRad, 0.28));\n" +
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
            "    float aa = smoothstep(0.75, -0.75, d);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float scale = clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float inward = max(-d, 0.0);\n" +
            "\n" +
            "    // 1. Physical 3D curved meniscus profile: circular arc bevel transitioning into flat/dome center\n" +
            "    float bevelW = clamp(minHalf * 0.48, 18.0, 38.0);\n" +
            "    float u = clamp(1.0 - inward / bevelW, 0.0, 1.0); // 0 in interior, 1 at outer rim\n" +
            "    float slope = u / max(sqrt(max(1.0 - u * u * 0.92, 0.04)), 0.15);\n" +
            "\n" +
            "    float2 n2 = smooth2DNormal(rel, halfSize, r);\n" +
            "    float3 N = normalize(float3(n2 * slope * 0.85, 1.0));\n" +
            "    float3 V = float3(0.0, 0.0, 1.0);\n" +
            "\n" +
            "    // 2. Physical Schlick Fresnel (crown glass IOR = 1.52 -> F0 = 0.042)\n" +
            "    float NdotV = clamp(dot(N, V), 0.0, 1.0);\n" +
            "    float fresnel = 0.042 + (1.0 - 0.042) * pow(1.0 - NdotV, 4.2);\n" +
            "\n" +
            "    // 3. Physical Snell's Law RGB Chromatic Dispersion (nR=1.50, nG=1.52, nB=1.55)\n" +
            "    float sinThetaI = sqrt(max(1.0 - NdotV * NdotV, 0.0));\n" +
            "    float dispR = clamp(sinThetaI / 1.50, 0.0, 1.0);\n" +
            "    float dispG = clamp(sinThetaI / 1.52, 0.0, 1.0);\n" +
            "    float dispB = clamp(sinThetaI / 1.55, 0.0, 1.0);\n" +
            "\n" +
            "    // 4. Dual-bounce physical specular lighting (Top-Left key light + Bottom-Right internal bounce)\n" +
            "    float3 L1 = normalize(float3(-0.62, -0.62, 0.48));\n" +
            "    float3 L2 = normalize(float3( 0.62,  0.62, 0.42));\n" +
            "    float3 H1 = normalize(L1 + V);\n" +
            "    float3 H2 = normalize(L2 + V);\n" +
            "    float spec1 = pow(max(dot(N, H1), 0.0), 18.0);\n" +
            "    float spec2 = pow(max(dot(N, H2), 0.0), 22.0);\n" +
            "\n" +
            "    // Directional TL/BR caustic envelope so flat straight edges stay ultra-clean\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(smoothstep(0.28, 0.98, dot(n2, tlDir)), 2.2);\n" +
            "    float brArc = pow(smoothstep(0.32, 0.98, dot(n2, brDir)), 2.4);\n" +
            "    float causticMask = 0.14 + tlArc * 0.92 + brArc * 0.70;\n" +
            "\n" +
            "    // 5. Internal thickness absorption shadow band (Beer-Lambert optical depth at meniscus inflection)\n" +
            "    float depthBand = smoothstep(0.35, 0.80, u) * (1.0 - smoothstep(0.84, 1.0, u));\n" +
            "    float shadowAlpha = depthBand * 0.14 * aa * scale;\n" +
            "\n" +
            "    // 6. Subtle Light Mode white tint / very light Dark Mode dark tint\n" +
            "    float tintBase = uBodyTint * mix(0.11, 0.15, darkMode) * aa * scale;\n" +
            "    half3 tintRgb = mix(half3(1.0, 1.0, 1.0), half3(0.05, 0.07, 0.11), darkMode);\n" +
            "\n" +
            "    // 7. Prismatic Fresnel rim + specular caustic energy\n" +
            "    float rimEnergy = (fresnel * 0.62 + (spec1 * 0.65 + spec2 * 0.48) * u) * causticMask * aa * scale;\n" +
            "    half3 prismColor = half3(\n" +
            "        clamp(0.86 + (dispR - dispB) * 3.8 + tlArc * 0.12, 0.0, 1.0),\n" +
            "        clamp(0.94 + (dispG - dispB) * 1.4,                0.0, 1.0),\n" +
            "        clamp(0.98 + brArc * 0.06,                         0.0, 1.0)\n" +
            "    );\n" +
            "\n" +
            "    // Premultiplied alpha compositing over live backdrop\n" +
            "    half3 outRgb = tintRgb * half(tintBase) + prismColor * half(rimEnergy);\n" +
            "    float outAlpha = clamp(tintBase + shadowAlpha + rimEnergy, 0.0, 0.88);\n" +
            "    return half4(clamp(outRgb, half3(0.0), half3(1.0)), half(outAlpha));\n" +
            "}\n";

    private static volatile RuntimeShader sPhysicsShader = null;
    private static volatile boolean sFailed = false;
    private static final Paint sGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private AgslLiquidGlassRenderer() {}

    public static RuntimeShader getPhysicsShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sPhysicsShader == null) {
            try {
                sPhysicsShader = new RuntimeShader(AGSL_PHYSICS_GLASS_ENGINE);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Physics AGSL compile err: " + t);
            }
        }
        return sPhysicsShader;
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

    private static void drawPhysicsInternal(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale, float bodyTint) {
        if (canvas == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getPhysicsShader();
        if (shader == null) return;

        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(host, 28f));
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));
        shader.setFloatUniform("uBodyTint", bodyTint);

        sGlassPaint.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sGlassPaint);
        sGlassPaint.setShader(null);
    }

    public static void drawLiquidGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        drawPhysicsInternal(canvas, host, l, t, r, b, radius, alphaScale, 1.0f);
    }

    public static void drawSoftRefractedRim(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        drawPhysicsInternal(canvas, host, l, t, r, b, radius, alphaScale, 0.0f);
    }

    public static void applyLiveRefractionEffect(View target, float radiusPx) {
        // No-op: never distort child text/icons with View.setRenderEffect
    }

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
        RuntimeShader shader = getPhysicsShader();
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
        shader.setFloatUniform("uBodyTint", 1.0f);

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

    /**
     * Preserves Vivo's live SurfaceFlinger backdrop blur in Background (never overwrites it with wallpaper!)
     * and draws the 3D Physics Optical Glass Engine in Foreground + faded subtle drop shadow.
     */
    public static void attachForegroundRim(final View target, final float radDp) {
        if (target == null) return;
        if (Boolean.TRUE.equals(target.getTag(0x7F0A1609))) return;
        target.setTag(0x7F0A1609, Boolean.TRUE);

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

        target.setForeground(new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                if (target.getVisibility() != View.VISIBLE || target.getAlpha() <= 0.05f) return;
                Rect b = getBounds();
                int w = b.width() > 0 ? b.width() : target.getWidth();
                int h = b.height() > 0 ? b.height() : target.getHeight();
                if (w > 20 && h > 16) {
                    float rad = dp(target, radDp);
                    drawLiquidGlass(canvas, target, 0f, 0f, w, h, rad, target.getAlpha());
                }
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });
    }
}
