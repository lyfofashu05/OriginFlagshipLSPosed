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
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 1:1 Optical Liquid Glass Renderer (Android 13+ AGSL):
 * - Crystal-clear center with subtle dome magnification (1.8px micro-softening, zero heavy blur mud)
 * - Thick curved meniscus bevel pulling & wrapping outside background pixels around edges & corners
 * - Prismatic RGB chromatic dispersion + 3D Fresnel inner thickness shadow + subtle Light/Dark tint
 * - Auto-tracks wallpaper ID changes and live screen coordinates (getLocationOnScreen)
 */
public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";

    private static final String AGSL_LIQUID_GLASS_1TO1 =
            "uniform shader uBackdrop;\n" +
            "uniform float2 uViewPos;\n" +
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
            "float2 analyticBoxNormal(float2 rel, float2 halfSize, float r) {\n" +
            "    float2 inner = max(halfSize - float2(r), float2(0.001));\n" +
            "    float2 q = abs(rel) - inner;\n" +
            "    float2 s = float2(rel.x >= 0.0 ? 1.0 : -1.0, rel.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    float2 grad = (max(q.x, q.y) > 0.0)\n" +
            "        ? s * max(q, float2(0.0))\n" +
            "        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));\n" +
            "    float len = length(grad);\n" +
            "    return len > 0.0001 ? (grad / len) : float2(0.0, -1.0);\n" +
            "}\n" +
            "\n" +
            "half4 sampleMicroSoft(float2 uv, float rad) {\n" +
            "    half4 c = uBackdrop.eval(uv) * 0.44;\n" +
            "    c += uBackdrop.eval(uv + float2( rad,  rad)) * 0.14;\n" +
            "    c += uBackdrop.eval(uv + float2(-rad,  rad)) * 0.14;\n" +
            "    c += uBackdrop.eval(uv + float2( rad, -rad)) * 0.14;\n" +
            "    c += uBackdrop.eval(uv + float2(-rad, -rad)) * 0.14;\n" +
            "    return c;\n" +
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
            "    float2 nBox = analyticBoxNormal(rel, halfSize, r);\n" +
            "    float2 nRad = normalize(rel + float2(0.0001));\n" +
            "    float2 nRim = normalize(mix(nBox, nRad, 0.26));\n" +
            "\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float inward = max(-d, 0.0);\n" +
            "\n" +
            "    // Thick 3D liquid glass curved bevel width (scales naturally from pills to folders/menus)\n" +
            "    float bevelW = clamp(minHalf * 0.62, 26.0, 58.0);\n" +
            "    float edgeT = clamp(1.0 - inward / bevelW, 0.0, 1.0); // 0 in clear center, 1 at outer rim\n" +
            "\n" +
            "    // Snell-like curved meniscus refraction: pulls & wraps outside pixels into the rounded bevel\n" +
            "    float refractCurve = pow(edgeT, 2.10);\n" +
            "    float refractPull = bevelW * 1.42 * refractCurve;\n" +
            "    float centerZoom = mix(0.95, 1.0, edgeT);\n" +
            "    float2 baseUv = uViewPos + center + rel * centerZoom + nBox * refractPull;\n" +
            "\n" +
            "    // Ultra-light optical softening + RGB chromatic dispersion on steep meniscus edge\n" +
            "    float blurRad = mix(1.8, 3.2, edgeT);\n" +
            "    float caShift = pow(edgeT, 2.3) * 5.8;\n" +
            "    half rCh = sampleMicroSoft(baseUv + nBox * caShift, blurRad).r;\n" +
            "    half gCh = sampleMicroSoft(baseUv, blurRad).g;\n" +
            "    half bCh = sampleMicroSoft(baseUv - nBox * caShift, blurRad).b;\n" +
            "    half3 glass = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    // Crisp crystal color vibrancy\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(1.22)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    // 3D Fresnel inner thickness shadow band (creates real liquid droplet depth)\n" +
            "    float innerDepthShadow = smoothstep(0.50, 0.88, edgeT) * (1.0 - smoothstep(0.90, 1.0, edgeT));\n" +
            "    glass *= half(1.0 - innerDepthShadow * 0.16);\n" +
            "\n" +
            "    // Subtle Light Mode white tint / very light Dark Mode dark tint\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "    half3 tintRgb = mix(half3(1.0, 1.0, 1.0), half3(0.05, 0.07, 0.11), darkMode);\n" +
            "    float tintAmt = mix(0.11, 0.16, darkMode);\n" +
            "    glass = mix(glass, tintRgb, half(tintAmt));\n" +
            "\n" +
            "    // Glossy 3D specular rim (strongest on TL & BR corners + delicate Fresnel perimeter glint)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(smoothstep(0.22, 0.98, dot(nRim, tlDir)), 2.1);\n" +
            "    float brArc = pow(smoothstep(0.28, 0.98, dot(nRim, brDir)), 2.3);\n" +
            "    float arcWeight = 0.22 + tlArc * 0.88 + brArc * 0.68;\n" +
            "\n" +
            "    float outerSpec = exp(-pow(inward / 2.6, 1.75));\n" +
            "    float innerSheen = exp(-pow(inward / 11.0, 1.6)) * 0.30;\n" +
            "    float rimGain = (outerSpec * 0.72 + innerSheen) * arcWeight;\n" +
            "\n" +
            "    // Refracted-hue luminous edge highlight\n" +
            "    half3 rimColor = clamp(glass * half(1.45) + half3(0.22, 0.24, 0.26), half3(0.0), half3(1.0));\n" +
            "    glass = mix(glass, rimColor, half(clamp(rimGain, 0.0, 0.82)));\n" +
            "\n" +
            "    float alpha = aa * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * half(alpha), half(alpha));\n" +
            "}\n";

    // Transparent-center specular rim overlay (used on top of icons where background glass is already underneath)
    private static final String AGSL_RIM_OVERLAY =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uAlphaScale;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "float2 smoothGlassNormal(float2 rel, float2 halfSize, float r) {\n" +
            "    float2 inner = max(halfSize - float2(r), float2(0.001));\n" +
            "    float2 q = abs(rel) - inner;\n" +
            "    float2 s = float2(rel.x >= 0.0 ? 1.0 : -1.0, rel.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    float2 boxGrad = (max(q.x, q.y) > 0.0)\n" +
            "        ? s * max(q, float2(0.0))\n" +
            "        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));\n" +
            "    float bLen = length(boxGrad);\n" +
            "    float2 nBox = bLen > 0.0001 ? (boxGrad / bLen) : float2(0.0, -1.0);\n" +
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
            "    if (aa <= 0.001 || d < -18.0) return half4(0.0);\n" +
            "\n" +
            "    float2 n2 = smoothGlassNormal(rel, halfSize, r);\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(smoothstep(0.25, 0.98, dot(n2, tlDir)), 2.2);\n" +
            "    float brArc = pow(smoothstep(0.30, 0.98, dot(n2, brDir)), 2.4);\n" +
            "    float arcWeight = 0.18 + tlArc * 0.85 + brArc * 0.65;\n" +
            "\n" +
            "    float inward = max(-d, 0.0);\n" +
            "    float outerSpec = exp(-pow(inward / 2.6, 1.75));\n" +
            "    float innerSheen = exp(-pow(inward / 10.0, 1.6)) * 0.26;\n" +
            "    float alpha = clamp((outerSpec * 0.62 + innerSheen) * arcWeight, 0.0, 0.78) * aa * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    return half4(half3(0.95, 0.98, 1.0) * half(alpha), half(alpha));\n" +
            "}\n";

    private static volatile RuntimeShader sGlassShader = null;
    private static volatile RuntimeShader sRimShader = null;
    private static volatile boolean sFailed = false;
    private static final Paint sGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sScalePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private static volatile BitmapShader sWallpaperShader = null;
    private static volatile Bitmap sScaledWp = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile int sWpId = -1;
    private static volatile long sLastCheckMs = 0L;

    private AgslLiquidGlassRenderer() {}

    public static RuntimeShader getGlassShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sGlassShader == null) {
            try {
                sGlassShader = new RuntimeShader(AGSL_LIQUID_GLASS_1TO1);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Glass AGSL compile err: " + t);
            }
        }
        return sGlassShader;
    }

    public static RuntimeShader getRimShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sRimShader == null) {
            try {
                sRimShader = new RuntimeShader(AGSL_RIM_OVERLAY);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Rim AGSL compile err: " + t);
            }
        }
        return sRimShader;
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

    private static synchronized BitmapShader ensureLiveWallpaperShader(View anchor) {
        if (anchor == null || anchor.getContext() == null) return sWallpaperShader;
        int sw = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().widthPixels : 1080;
        int sh = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().heightPixels : 2400;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        Context appCtx = anchor.getContext().getApplicationContext();
        int curId = sWpId;
        long now = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (now - sLastCheckMs > 1500L || sWallpaperShader == null)) {
            sLastCheckMs = now;
            try {
                curId = WallpaperManager.getInstance(appCtx).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            } catch (Throwable ignored) {}
        }

        if (sWallpaperShader != null && sScaledWp != null && !sScaledWp.isRecycled()
                && sWpW == sw && sWpH == sh && curId == sWpId) {
            return sWallpaperShader;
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
                } else if (d != null && d.getIntrinsicWidth() > 16 && d.getIntrinsicHeight() > 16) {
                    raw = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(raw);
                    d.setBounds(0, 0, sw, sh);
                    d.draw(c);
                }
            }
        } catch (Throwable ignored) {}

        if (raw == null || raw.isRecycled() || raw.getWidth() <= 16 || raw.getHeight() <= 16) {
            if (sWallpaperShader == null) {
                Bitmap fb = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
                fb.eraseColor(isDarkTheme(anchor) ? 0xFF141C2B : 0xFFE6EFF8);
                sScaledWp = fb;
                sWallpaperShader = new BitmapShader(fb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            return sWallpaperShader;
        }

        try {
            Bitmap scaled = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(scaled);
            float scale = Math.max((float) sw / raw.getWidth(), (float) sh / raw.getHeight());
            float dx = (sw - raw.getWidth() * scale) * 0.5f;
            float dy = (sh - raw.getHeight() * scale) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            sc.drawBitmap(raw, m, sScalePaint);
            raw.recycle();

            sScaledWp = scaled;
            sWpW = sw;
            sWpH = sh;
            sWpId = curId;
            sWallpaperShader = new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        } catch (Throwable ignored) {}

        return sWallpaperShader;
    }

    /**
     * Draws the full 1:1 optical liquid glass lens (backdrop refraction + curved bevel + specular rim).
     */
    public static void drawLiquidGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        RuntimeShader shader = getGlassShader();
        BitmapShader wp = ensureLiveWallpaperShader(host);
        if (shader == null || wp == null) return;

        int[] loc = new int[2];
        host.getLocationOnScreen(loc);
        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(host, 28f));

        shader.setInputShader("uBackdrop", wp);
        shader.setFloatUniform("uViewPos", (float) loc[0], (float) loc[1]);
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));

        sGlassPaint.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sGlassPaint);
        sGlassPaint.setShader(null);
    }

    /**
     * Draws ONLY the transparent-center specular rim (for overlays drawn above folder icons).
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

    // Kept as no-op compatibility stub so existing callers compile cleanly
    public static void applyLiveRefractionEffect(View target, float radiusPx) {
        if (target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (target.getRenderEffect() != null) {
                target.setRenderEffect(null);
            }
        }
    }

    /**
     * Injects the 1:1 liquid glass shader into Dock's drawRoundRect/drawPath Paint call
     * while preserving exact stock corner radius and suppressing stock white strokes.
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
        RuntimeShader shader = getGlassShader();
        BitmapShader wp = ensureLiveWallpaperShader(host);
        if (shader == null || wp == null) return false;

        int[] loc = new int[2];
        if (host != null) host.getLocationOnScreen(loc);
        float effRadius = (drawRx > 0f) ? drawRx
                : (fallbackRadius > 0f ? fallbackRadius : Math.min((b - t) * 0.34f, dp(host, 28f)));

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setInputShader("uBackdrop", wp);
        shader.setFloatUniform("uViewPos", (float) loc[0], (float) loc[1]);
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

    /**
     * Attaches the 1:1 refractive liquid glass as the BACKGROUND of a Context Menu card
     * (so menu text & icons render crisp and undistorted on top) + subtle faded drop shadow.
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
        target.setClipToOutline(true);
        if (target.getParent() instanceof ViewGroup) {
            ((ViewGroup) target.getParent()).setClipChildren(false);
            ((ViewGroup) target.getParent()).setClipToPadding(false);
        }

        target.setBackground(new Drawable() {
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
        target.setForeground(null);
    }
}
