package com.lyfofashu05.originflagship;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;

import de.robv.android.xposed.XposedBridge;

public final class LiquidGlassEngine {

    private static final String TAG = "LiquidGlassEngine";
    private static final float WP_SCALE = 0.5f;

    private static final String KYANT0_LIQUID_AGSL =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float cornerRadius;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float chromaticAberration;\n" +
            "uniform float blurMix;\n" +
            "uniform float darkMode;\n" +
            "uniform float alphaScale;\n" +
            "uniform float wiggle;\n" +
            "uniform float2 touchNorm;\n" +
            "\n" +
            "float sdRoundedRectangle(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    float outside = length(max(cornerCoord, 0.0));\n" +
            "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n" +
            "    return outside + inside - radius;\n" +
            "}\n" +
            "\n" +
            "float2 gradSdRoundedRectangle(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 inner = halfSize - float2(radius);\n" +
            "    float2 q = abs(coord) - inner;\n" +
            "    float2 s = float2(coord.x >= 0.0 ? 1.0 : -1.0, coord.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    if (q.x >= 0.0 && q.y >= 0.0) return normalize(q + float2(1e-5)) * s;\n" +
            "    return (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);\n" +
            "}\n" +
            "\n" +
            "float circleMap(float x) {\n" +
            "    return 1.0 - sqrt(max(1.0 - x * x, 0.0));\n" +
            "}\n" +
            "\n" +
            "half4 sampleClamped(float2 uv) {\n" +
            "    return content.eval(clamp(uv, float2(0.5), size - float2(0.5)));\n" +
            "}\n" +
            "\n" +
            "half3 sampleSoftBlur(float2 uv, float spread) {\n" +
            "    half3 c = sampleClamped(uv).rgb;\n" +
            "    if (spread <= 0.01) return c;\n" +
            "    c += sampleClamped(uv + float2( spread,  0.0)).rgb;\n" +
            "    c += sampleClamped(uv + float2(-spread,  0.0)).rgb;\n" +
            "    c += sampleClamped(uv + float2( 0.0,  spread)).rgb;\n" +
            "    c += sampleClamped(uv + float2( 0.0, -spread)).rgb;\n" +
            "    return c * 0.2;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(cornerRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 centered = coord - halfSize;\n" +
            "    float d = sdRoundedRectangle(centered, halfSize, r);\n" +
            "\n" +
            "    float edgeAlpha = smoothstep(0.5, -0.5, d);\n" +
            "    if (edgeAlpha <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float rh = max(refractionHeight, 1.0);\n" +
            "    float edgeRatio = clamp(1.0 + d / rh, 0.0, 1.0);\n" +
            "    float2 grad = gradSdRoundedRectangle(centered, halfSize, r);\n" +
            "    float2 nSmooth = normalize(mix(grad, normalize(centered + float2(1e-5)), 0.35));\n" +
            "\n" +
            "    float dynamicRefract = refractionAmount * (1.0 + wiggle * 0.25);\n" +
            "    float dispMag = circleMap(edgeRatio) * dynamicRefract;\n" +
            "    float2 baseUv = coord + nSmooth * dispMag;\n" +
            "\n" +
            "    float ca = chromaticAberration * (1.0 + wiggle * 0.4) * circleMap(edgeRatio);\n" +
            "    half4 cR = sampleClamped(baseUv + nSmooth *  ca);\n" +
            "    half4 cG = sampleClamped(baseUv);\n" +
            "    half4 cB = sampleClamped(baseUv - nSmooth *  ca);\n" +
            "\n" +
            "    half3 sharpRgb = half3(cR.r, cG.g, cB.b);\n" +
            "    half3 softRgb = sampleSoftBlur(baseUv, 2.2);\n" +
            "    half3 rgb = mix(sharpRgb, softRgb, half(clamp(blurMix, 0.0, 0.65)));\n" +
            "\n" +
            "    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    rgb = clamp(mix(half3(luma), rgb, half(1.24)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    half3 tintRgb = mix(half3(0.96, 0.98, 1.0), half3(0.05, 0.07, 0.11), half(darkMode));\n" +
            "    rgb = mix(rgb, tintRgb, half(mix(0.12, 0.20, darkMode)));\n" +
            "\n" +
            "    float2 lightShift = (touchNorm - float2(0.5)) * wiggle * 0.5;\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071) + lightShift);\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071) - lightShift);\n" +
            "    float tlArc = pow(smoothstep(0.42, 0.98, dot(nSmooth, tlDir)), 2.2);\n" +
            "    float brArc = pow(smoothstep(0.46, 0.98, dot(nSmooth, brDir)), 2.4);\n" +
            "    float arcWeight = tlArc * (0.95 + wiggle * 0.25) + brArc * 0.75;\n" +
            "\n" +
            "    float inward = max(-d, 0.0);\n" +
            "    float rimGain = clamp((exp(-pow(inward / 4.4, 1.75)) + exp(-pow(inward / 11.0, 1.6)) * 0.30) * arcWeight * 0.44, 0.0, 0.56);\n" +
            "    half3 rimColor = clamp(rgb * half(1.28) + half3(0.14, 0.17, 0.20), half3(0.0), half3(1.0));\n" +
            "    rgb = mix(rgb, rimColor, half(rimGain));\n" +
            "\n" +
            "    float outAlpha = edgeAlpha * clamp(alphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(rgb, half3(0.0), half3(1.0)) * half(outAlpha), half(outAlpha));\n" +
            "}\n";

    private static volatile RuntimeShader sLiquidShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sWpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Matrix sWpMatrix = new Matrix();
    private static final int[] sLoc = new int[2];

    private static volatile Bitmap sWpBitmap = null;
    private static volatile BitmapShader sWpShader = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile int sWpId = -1;
    private static volatile long sLastWpCheckMs = 0L;

    private LiquidGlassEngine() {}

    public static boolean isDarkTheme(View v) {
        if (v == null || v.getResources() == null) return false;
        return (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    public static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sLiquidShader == null) {
            try {
                sLiquidShader = new RuntimeShader(KYANT0_LIQUID_AGSL);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sLiquidShader;
    }

    private static synchronized BitmapShader ensureWallpaperShader(View anchor) {
        if (anchor == null || anchor.getContext() == null) return sWpShader;
        int sw = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().widthPixels : 1080;
        int sh = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().heightPixels : 2400;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        Context appCtx = anchor.getContext().getApplicationContext();
        int curId = sWpId;
        long now = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (now - sLastWpCheckMs > 2000L || sWpShader == null)) {
            sLastWpCheckMs = now;
            try {
                curId = WallpaperManager.getInstance(appCtx).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            } catch (Throwable ignored) {}
        }

        if (sWpShader != null && sWpBitmap != null && !sWpBitmap.isRecycled()
                && sWpW == sw && sWpH == sh && curId == sWpId) {
            return sWpShader;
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
            return sWpShader;
        }

        try {
            int tw = Math.max(16, Math.round(sw * WP_SCALE));
            int th = Math.max(16, Math.round(sh * WP_SCALE));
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

            sWpBitmap = scaled;
            sWpShader = new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sWpW = sw;
            sWpH = sh;
            sWpId = curId;
        } catch (Throwable ignored) {}

        return sWpShader;
    }

    public static void drawGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        drawSurface(canvas, host, l, t, r, b, radius, alphaScale, 0.16f, true);
    }

    // Lightweight blur + subtle glass edge for Recents, App Drawer, and other launcher blur surfaces
    public static void drawLightweightBlurGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        drawSurface(canvas, host, l, t, r, b, radius, alphaScale, 0.42f, false);
    }

    private static void drawSurface(
            Canvas canvas,
            View host,
            float l, float t, float r, float b,
            float radius,
            float alphaScale,
            float blurMix,
            boolean enableWiggle) {
        if (canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;

        LiquidWiggleController.WiggleState ws = enableWiggle ? LiquidWiggleController.attach(host) : null;

        RuntimeShader shader = getShader();
        BitmapShader wpShader = ensureWallpaperShader(host);
        if (shader == null || wpShader == null) return;

        float w = r - l;
        float h = b - t;
        float effRadius = (radius > 0f) ? radius : Math.min(h * 0.34f, dp(host, 28f));

        host.getLocationOnScreen(sLoc);
        sWpMatrix.reset();
        sWpMatrix.setScale(1f / WP_SCALE, 1f / WP_SCALE);
        sWpMatrix.postTranslate(-(sLoc[0] + l), -(sLoc[1] + t));
        wpShader.setLocalMatrix(sWpMatrix);

        shader.setInputShader("content", wpShader);
        shader.setFloatUniform("size", w, h);
        shader.setFloatUniform("cornerRadius", effRadius);
        shader.setFloatUniform("refractionHeight", dp(host, 18f));
        shader.setFloatUniform("refractionAmount", -dp(host, 28f));
        shader.setFloatUniform("chromaticAberration", dp(host, 1.8f));
        shader.setFloatUniform("blurMix", blurMix);
        shader.setFloatUniform("darkMode", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("alphaScale", Math.max(0f, Math.min(1f, alphaScale)));
        shader.setFloatUniform("wiggle", ws != null ? ws.wiggleIntensity : 0f);
        shader.setFloatUniform("touchNorm", ws != null ? ws.touchNormX : 0.5f, ws != null ? ws.touchNormY : 0.5f);

        int save = canvas.save();
        canvas.translate(l, t);
        sPaint.setShader(shader);
        canvas.drawRoundRect(0f, 0f, w, h, effRadius, effRadius, sPaint);
        sPaint.setShader(null);
        canvas.restoreToCount(save);
    }
}
