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
import android.graphics.PorterDuff;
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
    private static final float LIVE_SCALE = 0.25f;
    private static final float WP_SCALE = 0.25f;

    public static volatile boolean sIsCapturing = false;
    public static volatile View sCapturingHost = null;

    private static final String KYANT0_REALTIME_AGSL =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float cornerRadius;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float chromaticAberration;\n" +
            "uniform float blurSpread;\n" +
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
            "half3 sampleTentBlur(float2 uv, float r) {\n" +
            "    if (r <= 0.05) return sampleClamped(uv).rgb;\n" +
            "    half3 c = sampleClamped(uv).rgb * 4.0;\n" +
            "    c += sampleClamped(uv + float2( r, 0.0)).rgb * 2.0;\n" +
            "    c += sampleClamped(uv + float2(-r, 0.0)).rgb * 2.0;\n" +
            "    c += sampleClamped(uv + float2(0.0,  r)).rgb * 2.0;\n" +
            "    c += sampleClamped(uv + float2(0.0, -r)).rgb * 2.0;\n" +
            "    c += sampleClamped(uv + float2( r,  r)).rgb;\n" +
            "    c += sampleClamped(uv + float2(-r,  r)).rgb;\n" +
            "    c += sampleClamped(uv + float2( r, -r)).rgb;\n" +
            "    c += sampleClamped(uv + float2(-r, -r)).rgb;\n" +
            "    return c * 0.0625;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(cornerRadius, 0.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 centered = coord - halfSize;\n" +
            "    float d = (r > 0.5) ? sdRoundedRectangle(centered, halfSize, r) : (max(abs(centered.x) - halfSize.x, abs(centered.y) - halfSize.y));\n" +
            "\n" +
            "    float edgeAlpha = smoothstep(0.5, -0.5, d);\n" +
            "    if (edgeAlpha <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float2 baseUv = coord;\n" +
            "    float2 nSmooth = float2(0.0, -1.0);\n" +
            "    float edgeRatio = 0.0;\n" +
            "\n" +
            "    if (refractionHeight > 0.5 && abs(refractionAmount) > 0.05) {\n" +
            "        edgeRatio = clamp(1.0 + d / refractionHeight, 0.0, 1.0);\n" +
            "        float2 grad = gradSdRoundedRectangle(centered, halfSize, max(r, 1.0));\n" +
            "        nSmooth = normalize(mix(grad, normalize(centered + float2(1e-5)), 0.35));\n" +
            "        float dynamicRefract = refractionAmount * (1.0 + wiggle * 0.28);\n" +
            "        baseUv = coord + nSmooth * (circleMap(edgeRatio) * dynamicRefract);\n" +
            "    }\n" +
            "\n" +
            "    half3 sharpRgb;\n" +
            "    if (chromaticAberration > 0.05 && edgeRatio > 0.001) {\n" +
            "        float ca = chromaticAberration * (1.0 + wiggle * 0.45) * circleMap(edgeRatio);\n" +
            "        half rCh = sampleClamped(baseUv + nSmooth * ca).r;\n" +
            "        half gCh = sampleClamped(baseUv).g;\n" +
            "        half bCh = sampleClamped(baseUv - nSmooth * ca).b;\n" +
            "        sharpRgb = half3(rCh, gCh, bCh);\n" +
            "    } else {\n" +
            "        sharpRgb = sampleClamped(baseUv).rgb;\n" +
            "    }\n" +
            "\n" +
            "    half3 blurredRgb = (blurMix > 0.01) ? sampleTentBlur(baseUv, blurSpread) : sharpRgb;\n" +
            "    half3 rgb = mix(sharpRgb, blurredRgb, half(clamp(blurMix, 0.0, 1.0)));\n" +
            "\n" +
            "    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    rgb = clamp(mix(half3(luma), rgb, half(1.22)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    half3 tintRgb = mix(half3(0.96, 0.98, 1.0), half3(0.06, 0.08, 0.12), half(darkMode));\n" +
            "    float tintAmt = (refractionHeight > 0.5) ? mix(0.11, 0.18, darkMode) : mix(0.22, 0.36, darkMode);\n" +
            "    rgb = mix(rgb, tintRgb, half(tintAmt));\n" +
            "\n" +
            "    if (refractionHeight > 0.5 && r > 1.0) {\n" +
            "        float2 lightShift = (touchNorm - float2(0.5)) * wiggle * 0.5;\n" +
            "        float2 tlDir = normalize(float2(-0.7071, -0.7071) + lightShift);\n" +
            "        float2 brDir = normalize(float2( 0.7071,  0.7071) - lightShift);\n" +
            "        float tlArc = pow(smoothstep(0.42, 0.98, dot(nSmooth, tlDir)), 2.2);\n" +
            "        float brArc = pow(smoothstep(0.46, 0.98, dot(nSmooth, brDir)), 2.4);\n" +
            "        float arcWeight = tlArc * (0.95 + wiggle * 0.25) + brArc * 0.75;\n" +
            "        float inward = max(-d, 0.0);\n" +
            "        float rimGain = clamp((exp(-pow(inward / 4.4, 1.75)) + exp(-pow(inward / 11.0, 1.6)) * 0.30) * arcWeight * 0.46, 0.0, 0.58);\n" +
            "        half3 rimColor = clamp(rgb * half(1.28) + half3(0.14, 0.17, 0.20), half3(0.0), half3(1.0));\n" +
            "        rgb = mix(rgb, rimColor, half(rimGain));\n" +
            "    }\n" +
            "\n" +
            "    float outAlpha = edgeAlpha * clamp(alphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(rgb, half3(0.0), half3(1.0)) * half(outAlpha), half(outAlpha));\n" +
            "}\n";

    private static volatile RuntimeShader sLiquidShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sWpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Matrix sLocalMatrix = new Matrix();
    private static final int[] sLoc = new int[2];

    private static volatile Bitmap sWpBitmap = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile int sWpId = -1;
    private static volatile long sLastWpCheckMs = 0L;

    private static volatile Bitmap sLiveBitmap = null;
    private static volatile Canvas sLiveCanvas = null;
    private static volatile BitmapShader sLiveShader = null;
    private static volatile int sLiveW = 0;
    private static volatile int sLiveH = 0;
    private static volatile long sLastCaptureMs = 0L;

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
                sLiquidShader = new RuntimeShader(KYANT0_REALTIME_AGSL);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sLiquidShader;
    }

    private static Bitmap ensureWallpaperBase(View anchor, int sw, int sh) {
        Context appCtx = anchor.getContext().getApplicationContext();
        int curId = sWpId;
        long now = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (now - sLastWpCheckMs > 2500L || sWpBitmap == null)) {
            sLastWpCheckMs = now;
            try {
                curId = WallpaperManager.getInstance(appCtx).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            } catch (Throwable ignored) {}
        }

        if (sWpBitmap != null && !sWpBitmap.isRecycled() && sWpW == sw && sWpH == sh && curId == sWpId) {
            return sWpBitmap;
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
            return sWpBitmap;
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
            sWpW = sw;
            sWpH = sh;
            sWpId = curId;
        } catch (Throwable ignored) {}

        return sWpBitmap;
    }

    private static BitmapShader captureRealtimeBackdrop(View host) {
        if (host == null || host.getContext() == null) return sLiveShader;
        if (sIsCapturing) return sLiveShader;

        View root = host.getRootView();
        if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) return sLiveShader;

        int sw = root.getWidth();
        int sh = root.getHeight();
        int lw = Math.max(32, Math.round(sw * LIVE_SCALE));
        int lh = Math.max(32, Math.round(sh * LIVE_SCALE));

        long now = SystemClock.uptimeMillis();
        if (sLiveShader != null && sLiveBitmap != null && !sLiveBitmap.isRecycled()
                && sLiveW == lw && sLiveH == lh && (now - sLastCaptureMs) < 8L) {
            return sLiveShader;
        }

        try {
            if (sLiveBitmap == null || sLiveBitmap.isRecycled() || sLiveW != lw || sLiveH != lh) {
                sLiveBitmap = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888);
                sLiveCanvas = new Canvas(sLiveBitmap);
                sLiveShader = new BitmapShader(sLiveBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                sLiveW = lw;
                sLiveH = lh;
            }

            sIsCapturing = true;
            sCapturingHost = host;
            sLastCaptureMs = now;

            int save = sLiveCanvas.save();
            sLiveCanvas.drawColor(0xFF000000, PorterDuff.Mode.SRC);

            Bitmap wp = ensureWallpaperBase(host, sw, sh);
            if (wp != null && !wp.isRecycled()) {
                sLiveCanvas.drawBitmap(wp, 0f, 0f, sWpPaint);
            }

            sLiveCanvas.scale(LIVE_SCALE, LIVE_SCALE);
            root.draw(sLiveCanvas);
            sLiveCanvas.restoreToCount(save);
        } catch (Throwable ignored) {
        } finally {
            sIsCapturing = false;
            sCapturingHost = null;
        }

        return sLiveShader;
    }

    public static void drawGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        drawSurface(
                canvas, host, l, t, r, b,
                radius,
                alphaScale,
                dp(host, 18f),
                -dp(host, 30f),
                dp(host, 2.0f),
                dp(host, 2.2f),
                0.28f,
                true
        );
    }

    public static void drawLightweightBlurGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        drawSurface(
                canvas, host, l, t, r, b,
                radius,
                alphaScale,
                0f,
                0f,
                0f,
                dp(host, 4.2f),
                1.0f,
                false
        );
    }

    private static void drawSurface(
            Canvas canvas,
            View host,
            float l, float t, float r, float b,
            float radius,
            float alphaScale,
            float refractHeight,
            float refractAmount,
            float chromaticAberration,
            float blurSpread,
            float blurMix,
            boolean enableWiggle) {
        if (sIsCapturing || canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;

        LiquidWiggleController.WiggleState ws = enableWiggle ? LiquidWiggleController.attach(host) : null;

        RuntimeShader shader = getShader();
        BitmapShader liveShader = captureRealtimeBackdrop(host);
        if (shader == null || liveShader == null) return;

        float w = r - l;
        float h = b - t;
        float effRadius = (radius >= 0f) ? radius : Math.min(h * 0.34f, dp(host, 28f));

        host.getLocationOnScreen(sLoc);
        sLocalMatrix.reset();
        sLocalMatrix.setScale(1f / LIVE_SCALE, 1f / LIVE_SCALE);
        sLocalMatrix.postTranslate(-(sLoc[0] + l), -(sLoc[1] + t));
        liveShader.setLocalMatrix(sLocalMatrix);

        shader.setInputShader("content", liveShader);
        shader.setFloatUniform("size", w, h);
        shader.setFloatUniform("cornerRadius", effRadius);
        shader.setFloatUniform("refractionHeight", refractHeight);
        shader.setFloatUniform("refractionAmount", refractAmount);
        shader.setFloatUniform("chromaticAberration", chromaticAberration);
        shader.setFloatUniform("blurSpread", blurSpread);
        shader.setFloatUniform("blurMix", blurMix);
        shader.setFloatUniform("darkMode", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("alphaScale", Math.max(0f, Math.min(1f, alphaScale)));
        shader.setFloatUniform("wiggle", ws != null ? ws.wiggleIntensity : 0f);
        shader.setFloatUniform("touchNorm", ws != null ? ws.touchNormX : 0.5f, ws != null ? ws.touchNormY : 0.5f);

        int save = canvas.save();
        canvas.translate(l, t);
        sPaint.setShader(shader);
        if (effRadius > 0.5f) {
            canvas.drawRoundRect(0f, 0f, w, h, effRadius, effRadius, sPaint);
        } else {
            canvas.drawRect(0f, 0f, w, h, sPaint);
        }
        sPaint.setShader(null);
        canvas.restoreToCount(save);
    }
}
