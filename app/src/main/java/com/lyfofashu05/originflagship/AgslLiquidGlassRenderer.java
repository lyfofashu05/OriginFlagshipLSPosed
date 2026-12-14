package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
import android.graphics.Bitmap;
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
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;

import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Kyant0/AndroidLiquidGlass AGSL Engine ported to native Android Views.
 * Uses a cycle-free offscreen Bitmap backdrop (no RenderNode DAG cycles) fed into Kyant0's AGSL RuntimeShader.
 */
public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";
    private static final float CAPTURE_SCALE = 0.5f;
    private static final long CAPTURE_INTERVAL_MS = 32L;

    // Exact Kyant0 AGSL Lens + 7-Path ROYGCBP Chromatic Dispersion + Vibrancy + SDF Rim Highlight
    private static final String KYANT0_LENS_AGSL =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float cornerRadius;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float depthEffect;\n" +
            "uniform float chromaticAberration;\n" +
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
            "    float2 inner = halfSize - float2(radius);\n" +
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
            "    return content.eval(clamp(uv, float2(0.5), size - float2(0.5)));\n" +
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
            "    if (depthEffect > 0.5) {\n" +
            "        float2 radial = normalize(centered + float2(1e-5));\n" +
            "        grad = normalize(mix(grad, radial, 0.35));\n" +
            "    }\n" +
            "\n" +
            "    float dispMag = circleMap(edgeRatio) * refractionAmount;\n" +
            "    float2 baseUv = coord + grad * dispMag;\n" +
            "\n" +
            "    float ca = chromaticAberration * circleMap(edgeRatio);\n" +
            "    half4 cR = sampleClamped(baseUv + grad * (ca *  1.00));\n" +
            "    half4 cO = sampleClamped(baseUv + grad * (ca *  0.66));\n" +
            "    half4 cY = sampleClamped(baseUv + grad * (ca *  0.33));\n" +
            "    half4 cG = sampleClamped(baseUv);\n" +
            "    half4 cC = sampleClamped(baseUv + grad * (ca * -0.33));\n" +
            "    half4 cB = sampleClamped(baseUv + grad * (ca * -0.66));\n" +
            "    half4 cP = sampleClamped(baseUv + grad * (ca * -1.00));\n" +
            "\n" +
            "    half3 rgb = half3(\n" +
            "        (cR.r * 0.45 + cO.r * 0.35 + cY.r * 0.20),\n" +
            "        (cY.g * 0.20 + cG.g * 0.55 + cC.g * 0.25),\n" +
            "        (cC.b * 0.20 + cB.b * 0.45 + cP.b * 0.35)\n" +
            "    );\n" +
            "    half alpha = max(cG.a, half(0.0));\n" +
            "\n" +
            "    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    rgb = clamp(mix(half3(luma), rgb, half(1.38)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    half3 tintRgb = mix(half3(1.0, 1.0, 1.0), half3(0.06, 0.08, 0.12), half(darkMode));\n" +
            "    float tintAmt = mix(0.12, 0.18, darkMode);\n" +
            "    rgb = mix(rgb, tintRgb, half(tintAmt));\n" +
            "    alpha = max(alpha, half(tintAmt));\n" +
            "\n" +
            "    float2 lightDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float tlSpec = pow(max(dot(grad, lightDir), 0.0), 2.2);\n" +
            "    float brSpec = pow(max(dot(grad, -lightDir), 0.0), 2.6) * 0.72;\n" +
            "    float rimBand = smoothstep(-3.2, -0.4, d);\n" +
            "    float innerGlow = exp(-max(-d, 0.0) / 10.0) * 0.22;\n" +
            "    float highlight = (rimBand * 0.72 + innerGlow) * (0.14 + tlSpec * 0.86 + brSpec);\n" +
            "\n" +
            "    rgb = clamp(rgb + half3(highlight), half3(0.0), half3(1.0));\n" +
            "    alpha = clamp(max(alpha, half(highlight)), half(0.0), half(1.0)) * half(edgeAlpha * clamp(alphaScale, 0.0, 1.0));\n" +
            "    return half4(rgb * alpha, alpha);\n" +
            "}\n";

    private static final String KYANT0_RIM_AGSL =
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
            "float2 gradSdRoundedRectangle(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 inner = halfSize - float2(radius);\n" +
            "    float2 q = abs(coord) - inner;\n" +
            "    float2 s = float2(coord.x >= 0.0 ? 1.0 : -1.0, coord.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    if (q.x >= 0.0 && q.y >= 0.0) return normalize(q + float2(1e-5)) * s;\n" +
            "    return (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 centered = fragCoord - center;\n" +
            "    float d = sdRoundedRectangle(centered, halfSize, r);\n" +
            "    float aa = smoothstep(0.5, -0.5, d);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float2 grad = gradSdRoundedRectangle(centered, halfSize, r);\n" +
            "    float2 lightDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float tlSpec = pow(max(dot(grad, lightDir), 0.0), 2.2);\n" +
            "    float brSpec = pow(max(dot(grad, -lightDir), 0.0), 2.6) * 0.72;\n" +
            "    float rimBand = smoothstep(-3.2, -0.4, d);\n" +
            "    float innerGlow = exp(-max(-d, 0.0) / 10.0) * 0.20;\n" +
            "    float highlight = (rimBand * 0.68 + innerGlow) * (0.12 + tlSpec * 0.88 + brSpec) * aa * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    return half4(half3(highlight), half(highlight));\n" +
            "}\n";

    private static final class BackdropHolder {
        Bitmap bitmap;
        Canvas canvas;
        BitmapShader shader;
        final Matrix shaderMatrix = new Matrix();
        int lastW = 0;
        int lastH = 0;
        long lastCaptureMs = 0L;
        boolean hookedPreDraw = false;
    }

    private static volatile RuntimeShader sLensShader = null;
    private static volatile RuntimeShader sRimShader = null;
    private static volatile boolean sFailed = false;
    private static final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final WeakHashMap<View, BackdropHolder> sHolders = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> sCapturingBackdrop = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };

    private AgslLiquidGlassRenderer() {}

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

    private static RuntimeShader getLensShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sLensShader == null) {
            try {
                sLensShader = new RuntimeShader(KYANT0_LENS_AGSL);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Lens AGSL err: " + t);
            }
        }
        return sLensShader;
    }

    private static RuntimeShader getRimShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sRimShader == null) {
            try {
                sRimShader = new RuntimeShader(KYANT0_RIM_AGSL);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Rim AGSL err: " + t);
            }
        }
        return sRimShader;
    }

    private static BackdropHolder ensurePreDrawCapture(final View host) {
        BackdropHolder holder;
        synchronized (sHolders) {
            holder = sHolders.get(host);
            if (holder == null) {
                holder = new BackdropHolder();
                sHolders.put(host, holder);
            }
        }

        if (!holder.hookedPreDraw && host.isAttachedToWindow()) {
            holder.hookedPreDraw = true;
            final BackdropHolder hRef = holder;
            host.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (isCapturingBackdrop() || !host.isAttachedToWindow() || host.getVisibility() != View.VISIBLE) {
                        return true;
                    }
                    long now = SystemClock.uptimeMillis();
                    if (now - hRef.lastCaptureMs < CAPTURE_INTERVAL_MS && hRef.shader != null) {
                        return true;
                    }
                    int w = host.getWidth();
                    int h = host.getHeight();
                    if (w <= 8 || h <= 8) return true;
                    View root = host.getRootView();
                    if (root == null || root == host) return true;

                    try {
                        int bw = Math.max(4, Math.round(w * CAPTURE_SCALE));
                        int bh = Math.max(4, Math.round(h * CAPTURE_SCALE));
                        if (hRef.bitmap == null || hRef.bitmap.isRecycled() || hRef.bitmap.getWidth() != bw || hRef.bitmap.getHeight() != bh) {
                            hRef.bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                            hRef.canvas = new Canvas(hRef.bitmap);
                            hRef.shader = new BitmapShader(hRef.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                            hRef.shaderMatrix.setScale(1f / CAPTURE_SCALE, 1f / CAPTURE_SCALE);
                            hRef.shader.setLocalMatrix(hRef.shaderMatrix);
                        }
                        hRef.lastW = w;
                        hRef.lastH = h;
                        hRef.lastCaptureMs = now;

                        int[] hostLoc = new int[2];
                        int[] rootLoc = new int[2];
                        host.getLocationInWindow(hostLoc);
                        root.getLocationInWindow(rootLoc);
                        float dx = hostLoc[0] - rootLoc[0];
                        float dy = hostLoc[1] - rootLoc[1];

                        hRef.bitmap.eraseColor(Color.TRANSPARENT);
                        int save = hRef.canvas.save();
                        hRef.canvas.scale(CAPTURE_SCALE, CAPTURE_SCALE);
                        hRef.canvas.translate(-dx, -dy);

                        sCapturingBackdrop.set(Boolean.TRUE);
                        try {
                            root.draw(hRef.canvas);
                        } finally {
                            sCapturingBackdrop.set(Boolean.FALSE);
                            hRef.canvas.restoreToCount(save);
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

    public static void drawLiquidGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;
        if (isCapturingBackdrop()) return;
        RuntimeShader lensShader = getLensShader();
        if (lensShader == null) {
            drawSoftRefractedRim(canvas, host, l, t, r, b, radius, alphaScale);
            return;
        }

        BackdropHolder holder = ensurePreDrawCapture(host);
        if (holder.shader != null && holder.lastW > 8 && holder.lastH > 8) {
            float w = r - l;
            float h = b - t;
            float effRadius = (radius > 0f) ? radius : Math.min(h * 0.34f, dp(host, 28f));

            lensShader.setInputShader("content", holder.shader);
            lensShader.setFloatUniform("size", w, h);
            lensShader.setFloatUniform("cornerRadius", effRadius);
            lensShader.setFloatUniform("refractionHeight", dp(host, 18f));
            lensShader.setFloatUniform("refractionAmount", -dp(host, 34f));
            lensShader.setFloatUniform("depthEffect", 1.0f);
            lensShader.setFloatUniform("chromaticAberration", dp(host, 2.2f));
            lensShader.setFloatUniform("darkMode", isDarkTheme(host) ? 1.0f : 0.0f);
            lensShader.setFloatUniform("alphaScale", Math.max(0f, Math.min(1f, alphaScale)));

            int save = canvas.save();
            canvas.translate(l, t);
            sPaint.setShader(lensShader);
            canvas.drawRoundRect(0f, 0f, w, h, effRadius, effRadius, sPaint);
            sPaint.setShader(null);
            canvas.restoreToCount(save);
        } else {
            drawSoftRefractedRim(canvas, host, l, t, r, b, radius, alphaScale);
        }
    }

    public static void drawSoftRefractedRim(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || r <= l || b <= t || alphaScale <= 0.01f || isCapturingBackdrop()) return;
        RuntimeShader shader = getRimShader();
        if (shader == null) return;

        float effRadius = (radius > 0f) ? radius : Math.min((b - t) * 0.34f, dp(host, 28f));
        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", isDarkTheme(host) ? 1.0f : 0.0f);
        shader.setFloatUniform("uAlphaScale", Math.max(0f, Math.min(1f, alphaScale)));

        sPaint.setShader(shader);
        canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sPaint);
        sPaint.setShader(null);
    }

    public static void applyLiveRefractionEffect(View target, float radiusPx) {
        // No-op: handled via cycle-free Bitmap backdrop + Kyant0 AGSL RuntimeShader
    }

    public static boolean injectRimIntoPaintBefore(
            XC_MethodHook.MethodHookParam param,
            View host,
            Paint p,
            float l, float t, float r, float b,
            float drawRx,
            float fallbackRadius) {
        if (p == null || isCapturingBackdrop()) return false;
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

        final Drawable origBg = target.getBackground();
        target.setBackground(new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                if (isCapturingBackdrop()) return;
                if (origBg != null) {
                    origBg.setBounds(getBounds());
                    origBg.draw(canvas);
                }
                if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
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
                if (isCapturingBackdrop()) return;
                if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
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
}
