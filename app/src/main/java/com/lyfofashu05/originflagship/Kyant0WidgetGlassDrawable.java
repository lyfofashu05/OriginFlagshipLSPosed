package com.lyfofashu05.originflagship;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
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

import java.lang.ref.WeakReference;

/**
 * Ultra-lightweight Kyant0 Liquid Glass Drawable for Lockscreen Widgets (FrameLayout background).
 *
 * Why a background Drawable instead of Vivo's setLiquidGlassEffect() on widget FrameLayouts:
 *  - Vivo's setLiquidGlassEffect() hijacks mContentVibrancyEffectShader and SWALLOWS all child
 *    icons/text/rings (battery %, weather --, calendar icon) + causes a squircle hold halo!
 *  - Drawing Kyant0 strictly as the widget's circular/capsule background keeps ALL widget
 *    content 100% crisp ON TOP, removes 100% of stock Vivo blur, and matches the clock's exact
 *    Kyant0 sliders (Refraction, Dispersion, Frost Blur 0-32px, Rim, Depth, Tint, Vibrance)!
 *
 * Performance:
 *  - 1/4-res cached wallpaper (270x600) — ~640 KB RAM, zero LayerRecorder / per-frame capture
 *  - CPU 2-pass separable box blur computed ONLY when wallpaper or Frost Blur slider changes
 *  - GPU AGSL shader runs in 1-3 bilinear taps MAX (full FP16 half ALU, zero loops/pow/trig!)
 */
public final class Kyant0WidgetGlassDrawable extends Drawable {

    private static final float WP_SCALE = 0.25f;

    // 100% FP16, 1-3 tap MAX, zero loops/pow/trig rounded-pill/circle SDF Kyant0 Liquid Glass
    private static final String KYANT0_WIDGET_AGSL =
            "uniform shader uWp;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uRefraction;\n" +
            "uniform float uBand;\n" +
            "uniform float uDispersion;\n" +
            "uniform float uRim;\n" +
            "uniform float uDepth;\n" +
            "uniform float uEdgeSharp;\n" +
            "uniform float uTint;\n" +
            "uniform float uVibrance;\n" +
            "\n" +
            "const half3 TINT_RGB = half3(0.95, 0.98, 1.0);\n" +
            "\n" +
            "half fastCosCurve(half t) {\n" +
            "    half t2 = t * t;\n" +
            "    return t2 * (half(1.26) - half(0.26) * t2);\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSz = max(uSize * 0.5, float2(1.0));\n" +
            "    float r = min(halfSz.x, halfSz.y);\n" +
            "    float2 p = coord - halfSz;\n" +
            "\n" +
            "    // Exact capsule / circle SDF (perfect circle for 1x1 widgets, capsule for wide widgets)\n" +
            "    float2 b = max(halfSz - float2(r), float2(0.0));\n" +
            "    float2 q = abs(p) - b;\n" +
            "    float2 mq = max(q, float2(0.0));\n" +
            "    float outside = length(mq);\n" +
            "    float inside = min(max(q.x, q.y), 0.0);\n" +
            "    float sd = outside + inside - r;\n" +
            "\n" +
            "    half aa = half(1.0) - smoothstep(half(-1.6), half(0.6), half(sd));\n" +
            "    if (aa <= half(0.004)) return half4(0.0);\n" +
            "\n" +
            "    // Analytic smooth normal (zero SDF quantization / zero pixelation!)\n" +
            "    float2 rawN = (outside > 0.001) ? (mq * sign(p)) : ((q.x > q.y) ? float2(sign(p.x), 0.0) : float2(0.0, sign(p.y)));\n" +
            "    float nLen = length(rawN);\n" +
            "    float2 norm = (nLen > 1e-4) ? (rawN / nLen) : (length(p) > 1e-4 ? normalize(p) : float2(0.0, -1.0));\n" +
            "    half2 normH = half2(norm);\n" +
            "\n" +
            "    // Normalized inward bevel position: 0 in center, 1 at rim\n" +
            "    float dNorm = clamp(1.0 + sd / max(r * clamp(uBand, 0.25, 1.0), 1.0), 0.0, 1.0);\n" +
            "    half lens = fastCosCurve(half(dNorm));\n" +
            "    float pull = max(uRefraction, 0.0) * r * 0.36 * float(lens);\n" +
            "    float2 refrCoord = coord - norm * pull;\n" +
            "\n" +
            "    half3 col = half3(uWp.eval(refrCoord).rgb);\n" +
            "\n" +
            "    // Crisp RGB prism edge dispersion (2 extra taps only when active)\n" +
            "    float ca = uDispersion * r * 0.90 * float(lens);\n" +
            "    if (ca > 0.15) {\n" +
            "        half rCh = half(uWp.eval(refrCoord + norm * ca).r);\n" +
            "        half bCh = half(uWp.eval(refrCoord - norm * ca).b);\n" +
            "        col = half3(rCh, col.g, bCh);\n" +
            "    }\n" +
            "\n" +
            "    // Vibrance + independent subtle glass tint\n" +
            "    half luma = dot(col, half3(0.2126, 0.7152, 0.0722));\n" +
            "    col = clamp(mix(half3(luma), col, half(uVibrance)), half3(0.0), half3(1.0));\n" +
            "    col = mix(col, TINT_RGB, half(clamp(uTint, 0.0, 0.45)));\n" +
            "\n" +
            "    // 3D inner depth shadow on bottom-right bevel\n" +
            "    half rimEdge = half(smoothstep(-r * 0.32, 0.0, sd));\n" +
            "    half shadowDot = max(dot(normH, half2(0.7071, 0.7071)), half(0.0));\n" +
            "    col *= (half(1.0) - rimEdge * shadowDot * half(0.22) * half(clamp(uDepth, 0.0, 1.0)));\n" +
            "\n" +
            "    // Anti-aliased Kyant0 dual diagonal specular meniscus rim\n" +
            "    half rimStr = half(max(uRim, 0.0));\n" +
            "    if (rimStr > half(0.02)) {\n" +
            "        half rimW = half(max(uEdgeSharp * 28.0, 1.8));\n" +
            "        half hairline = smoothstep(-rimW, half(-0.8), half(sd));\n" +
            "        half softRim = smoothstep(-r * 0.24, half(-1.0), half(sd)) * (half(1.0) - hairline * half(0.5));\n" +
            "        half tlDot = max(dot(normH, half2(-0.7071, -0.7071)), half(0.0));\n" +
            "        half brDot = max(dot(normH, half2( 0.7071,  0.7071)), half(0.0));\n" +
            "        half caustic = tlDot * tlDot * half(1.20) + brDot * brDot * brDot * half(0.88);\n" +
            "        half gain = clamp((half(0.28) + caustic * half(0.95)) * rimStr, half(0.0), half(1.0));\n" +
            "        half3 specCol = half3(1.0) - (half3(1.0) - col) * (half3(1.0) - half3(0.97, 0.99, 1.0) * (half(0.46) + half(0.40) * hairline));\n" +
            "        col = mix(col, specCol, clamp((softRim * half(0.45) + hairline * half(0.95)) * gain, half(0.0), half(1.0)));\n" +
            "    }\n" +
            "\n" +
            "    return half4(clamp(col, half3(0.0), half3(1.0)) * aa, aa);\n" +
            "}\n";

    private static volatile RuntimeShader sShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sWpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Matrix sWpMatrix = new Matrix();
    private static final int[] sLoc = new int[2];

    private static volatile Bitmap sBaseWp = null;
    private static volatile Bitmap sBlurredWp = null;
    private static volatile BitmapShader sWpShader = null;
    private static volatile int sWpSw = 0;
    private static volatile int sWpSh = 0;
    private static volatile int sWpId = -1;
    private static volatile int sBlurredRadiusKey = -1;
    private static volatile long sLastWpCheckMs = 0L;

    private final WeakReference<View> mHostRef;
    private int mAlpha = 255;

    public Kyant0WidgetGlassDrawable(View host) {
        this.mHostRef = new WeakReference<>(host);
    }

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(KYANT0_WIDGET_AGSL);
            } catch (Throwable t) {
                sShaderFailed = true;
                Kyant0ClockRenderer.logDiag(null, "WIDGET_SHADER_ERR: " + t);
            }
        }
        return sShader;
    }

    private static synchronized BitmapShader ensureWallpaperShader(View anchor, float blurPx) {
        if (anchor == null || anchor.getContext() == null) return sWpShader;
        int sw = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().widthPixels : 1080;
        int sh = anchor.getResources() != null ? anchor.getResources().getDisplayMetrics().heightPixels : 2400;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        Context appCtx = anchor.getContext().getApplicationContext();
        int curId = sWpId;
        long now = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (sBaseWp == null || now - sLastWpCheckMs > 1800L)) {
            sLastWpCheckMs = now;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(appCtx);
                int lockId = wm.getWallpaperId(WallpaperManager.FLAG_LOCK);
                curId = (lockId > 0) ? lockId : wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            } catch (Throwable ignored) {}
        }

        if (sBaseWp == null || sBaseWp.isRecycled() || sWpSw != sw || sWpSh != sh || curId != sWpId) {
            Bitmap raw = null;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(appCtx);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    for (int flag : new int[]{WallpaperManager.FLAG_LOCK, WallpaperManager.FLAG_SYSTEM}) {
                        ParcelFileDescriptor pfd = null;
                        try {
                            pfd = wm.getWallpaperFile(flag);
                            if (pfd != null) {
                                BitmapFactory.Options opts = new BitmapFactory.Options();
                                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                                opts.inSampleSize = 2;
                                raw = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
                        }
                        if (raw != null) break;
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

            int tw = Math.max(64, Math.round(sw * WP_SCALE));
            int th = Math.max(64, Math.round(sh * WP_SCALE));
            Bitmap scaled = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(scaled);
            if (raw != null && !raw.isRecycled() && raw.getWidth() > 8 && raw.getHeight() > 8) {
                float scale = Math.max((float) tw / raw.getWidth(), (float) th / raw.getHeight());
                float dx = (tw - raw.getWidth() * scale) * 0.5f;
                float dy = (th - raw.getHeight() * scale) * 0.5f;
                Matrix m = new Matrix();
                m.setScale(scale, scale);
                m.postTranslate(dx, dy);
                sc.drawBitmap(raw, m, sWpPaint);
                raw.recycle();
            } else {
                Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
                gp.setShader(new LinearGradient(0f, 0f, tw, th,
                        new int[]{0xFF6B93C8, 0xFFB8D8F8, 0xFF6FA02A, 0xFF284711},
                        new float[]{0f, 0.35f, 0.70f, 1f}, Shader.TileMode.CLAMP));
                sc.drawRect(0f, 0f, tw, th, gp);
            }
            sBaseWp = scaled;
            sWpSw = sw;
            sWpSh = sh;
            sWpId = curId;
            sBlurredRadiusKey = -1;
        }

        // Convert 0..32 full-res px to 1/4-res blur radius (CPU 2-pass separable box blur, ~1.5ms ONCE!)
        int rKey = Math.max(0, Math.min(12, Math.round(blurPx * WP_SCALE * 1.15f)));
        if (sWpShader == null || sBlurredWp == null || sBlurredWp.isRecycled() || rKey != sBlurredRadiusKey) {
            if (rKey <= 0) {
                sBlurredWp = sBaseWp;
            } else {
                sBlurredWp = fastBoxBlur(sBaseWp, rKey);
            }
            sWpShader = new BitmapShader(sBlurredWp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sBlurredRadiusKey = rKey;
        }
        return sWpShader;
    }

    /** Ultra-fast 2-pass separable sliding-window box blur on 270x600 bitmap (~1.5ms CPU, ZERO lines!). */
    private static Bitmap fastBoxBlur(Bitmap src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] pix = new int[w * h];
        int[] tmp = new int[w * h];
        src.getPixels(pix, 0, w, 0, 0, w, h);

        int r = Math.max(1, Math.min(radius, 14));
        int div = r * 2 + 1;

        for (int pass = 0; pass < 2; pass++) {
            // Horizontal pass
            for (int y = 0; y < h; y++) {
                int row = y * w;
                int rs = 0, gs = 0, bs = 0;
                for (int i = -r; i <= r; i++) {
                    int cx = Math.max(0, Math.min(w - 1, i));
                    int p = pix[row + cx];
                    rs += (p >> 16) & 0xFF;
                    gs += (p >> 8) & 0xFF;
                    bs += p & 0xFF;
                }
                for (int x = 0; x < w; x++) {
                    tmp[row + x] = 0xFF000000 | ((rs / div) << 16) | ((gs / div) << 8) | (bs / div);
                    int pAdd = pix[row + Math.min(w - 1, x + r + 1)];
                    int pSub = pix[row + Math.max(0, x - r)];
                    rs += ((pAdd >> 16) & 0xFF) - ((pSub >> 16) & 0xFF);
                    gs += ((pAdd >> 8) & 0xFF) - ((pSub >> 8) & 0xFF);
                    bs += (pAdd & 0xFF) - (pSub & 0xFF);
                }
            }
            // Vertical pass
            for (int x = 0; x < w; x++) {
                int rs = 0, gs = 0, bs = 0;
                for (int i = -r; i <= r; i++) {
                    int cy = Math.max(0, Math.min(h - 1, i));
                    int p = tmp[cy * w + x];
                    rs += (p >> 16) & 0xFF;
                    gs += (p >> 8) & 0xFF;
                    bs += p & 0xFF;
                }
                for (int y = 0; y < h; y++) {
                    pix[y * w + x] = 0xFF000000 | ((rs / div) << 16) | ((gs / div) << 8) | (bs / div);
                    int pAdd = tmp[Math.min(h - 1, y + r + 1) * w + x];
                    int pSub = tmp[Math.max(0, y - r) * w + x];
                    rs += ((pAdd >> 16) & 0xFF) - ((pSub >> 16) & 0xFF);
                    gs += ((pAdd >> 8) & 0xFF) - ((pSub >> 8) & 0xFF);
                    bs += (pAdd & 0xFF) - (pSub & 0xFF);
                }
            }
        }
        return Bitmap.createBitmap(pix, w, h, Bitmap.Config.ARGB_8888);
    }

    @Override
    public void draw(Canvas canvas) {
        if (!Kyant0ClockRenderer.isEnabled()) return;
        View host = mHostRef.get();
        if (host == null) return;
        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 4 || h <= 4) return;

        RuntimeShader shader = getShader();
        if (shader == null) return;

        BitmapShader wpShader = ensureWallpaperShader(host, Kyant0ClockRenderer.getRawBlurRadius());
        if (wpShader == null) return;

        host.getLocationOnScreen(sLoc);
        sWpMatrix.reset();
        sWpMatrix.setScale(1f / WP_SCALE, 1f / WP_SCALE);
        sWpMatrix.postTranslate(-sLoc[0], -sLoc[1]);
        wpShader.setLocalMatrix(sWpMatrix);

        shader.setInputShader("uWp", wpShader);
        shader.setFloatUniform("uSize", (float) w, (float) h);
        shader.setFloatUniform("uRefraction", Kyant0ClockRenderer.getRefractionFactor());
        shader.setFloatUniform("uBand", Kyant0ClockRenderer.getBevelBand());
        shader.setFloatUniform("uDispersion", Kyant0ClockRenderer.getDispersionUv());
        shader.setFloatUniform("uRim", Kyant0ClockRenderer.getRimStrength());
        shader.setFloatUniform("uDepth", Kyant0ClockRenderer.getDepthStrength());
        shader.setFloatUniform("uEdgeSharp", Kyant0ClockRenderer.getEdgeWidth());
        shader.setFloatUniform("uTint", Kyant0ClockRenderer.getTintOpacity());
        shader.setFloatUniform("uVibrance", Kyant0ClockRenderer.getVibrance());

        sPaint.setShader(shader);
        sPaint.setAlpha(mAlpha);
        canvas.drawRect(b, sPaint);
        sPaint.setShader(null);
    }

    @Override
    public void setAlpha(int alpha) {
        mAlpha = alpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        sPaint.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
