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
import android.view.ViewTreeObserver;

import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Kyant0/AndroidLiquidGlass AGSL Engine for native Android Views:
 * - Composites live Wallpaper + underlying Workspace (widgets/icons) into a cycle-free backdrop
 * - Never captures Dock's or Folder's own icons
 * - Subtle, compact TL & BR corner-only specular arcs (no harsh 360-degree white border)
 */
public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";
    private static final float CAPTURE_SCALE = 0.5f;
    private static final long CAPTURE_INTERVAL_MS = 32L;

    // Kyant0 AGSL Lens + 7-Path ROYGCBP Chromatic Dispersion + Subtle Compact TL/BR Corner Rim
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
            "    float2 nSmooth = normalize(mix(grad, normalize(centered + float2(1e-5)), 0.35));\n" +
            "    float2 refractDir = (depthEffect > 0.5) ? nSmooth : grad;\n" +
            "\n" +
            "    float dispMag = circleMap(edgeRatio) * refractionAmount;\n" +
            "    float2 baseUv = coord + refractDir * dispMag;\n" +
            "\n" +
            "    float ca = chromaticAberration * circleMap(edgeRatio);\n" +
            "    half4 cR = sampleClamped(baseUv + refractDir * (ca *  1.00));\n" +
            "    half4 cO = sampleClamped(baseUv + refractDir * (ca *  0.66));\n" +
            "    half4 cY = sampleClamped(baseUv + refractDir * (ca *  0.33));\n" +
            "    half4 cG = sampleClamped(baseUv);\n" +
            "    half4 cC = sampleClamped(baseUv + refractDir * (ca * -0.33));\n" +
            "    half4 cB = sampleClamped(baseUv + refractDir * (ca * -0.66));\n" +
            "    half4 cP = sampleClamped(baseUv + refractDir * (ca * -1.00));\n" +
            "\n" +
            "    half3 rgb = half3(\n" +
            "        (cR.r * 0.45 + cO.r * 0.35 + cY.r * 0.20),\n" +
            "        (cY.g * 0.20 + cG.g * 0.55 + cC.g * 0.25),\n" +
            "        (cC.b * 0.20 + cB.b * 0.45 + cP.b * 0.35)\n" +
            "    );\n" +
            "\n" +
            "    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    rgb = clamp(mix(half3(luma), rgb, half(1.32)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    // Subtle Light/Dark glass tint\n" +
            "    half3 tintRgb = mix(half3(1.0, 1.0, 1.0), half3(0.05, 0.07, 0.11), half(darkMode));\n" +
            "    float tintAmt = mix(0.11, 0.16, darkMode);\n" +
            "    rgb = mix(rgb, tintRgb, half(tintAmt));\n" +
            "\n" +
            "    // Compact, subtle TL & BR corner-only refracted rim (zero 360-degree harsh white outline)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(smoothstep(0.42, 0.98, dot(nSmooth, tlDir)), 2.3);\n" +
            "    float brArc = pow(smoothstep(0.46, 0.98, dot(nSmooth, brDir)), 2.5);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    float inward = max(-d, 0.0);\n" +
            "    float rimCore = exp(-pow(inward / 4.6, 1.75));\n" +
            "    float rimFeather = exp(-pow(inward / 11.5, 1.6)) * 0.32;\n" +
            "    float rimGain = clamp((rimCore + rimFeather) * arcWeight * 0.46, 0.0, 0.56);\n" +
            "\n" +
            "    half3 rimColor = clamp(rgb * half(1.32) + half3(0.14, 0.17, 0.20), half3(0.0), half3(1.0));\n" +
            "    rgb = mix(rgb, rimColor, half(rimGain));\n" +
            "\n" +
            "    float outAlpha = edgeAlpha * clamp(alphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(rgb, half3(0.0), half3(1.0)) * half(outAlpha), half(outAlpha));\n" +
            "}\n";

    // Subtle, compact TL & BR corner-only rim overlay (for Paint-injection & folder top rim)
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
            "float2 smoothGlassNormal(float2 rel, float2 halfSize, float r) {\n" +
            "    float2 inner = max(halfSize - float2(r), float2(0.001));\n" +
            "    float2 q = abs(rel) - inner;\n" +
            "    float2 s = float2(rel.x >= 0.0 ? 1.0 : -1.0, rel.y >= 0.0 ? 1.0 : -1.0);\n" +
            "    float2 grad = (max(q.x, q.y) > 0.0)\n" +
            "        ? s * max(q, float2(0.0))\n" +
            "        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));\n" +
            "    float len = length(grad);\n" +
            "    float2 nBox = len > 0.0001 ? (grad / len) : float2(0.0, -1.0);\n" +
            "    float2 nRad = normalize(rel + float2(0.0001));\n" +
            "    return normalize(mix(nBox, nRad, 0.36));\n" +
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
            "    float tlArc = pow(smoothstep(0.42, 0.98, dot(n2, tlDir)), 2.3);\n" +
            "    float brArc = pow(smoothstep(0.46, 0.98, dot(n2, brDir)), 2.5);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    float inward = max(-d, 0.0);\n" +
            "    float rimCore = exp(-pow(inward / 4.6, 1.75));\n" +
            "    float rimFeather = exp(-pow(inward / 11.5, 1.6)) * 0.32;\n" +
            "    float alpha = clamp((rimCore + rimFeather) * arcWeight * 0.44, 0.0, 0.54) * aa * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "    half3 rimColor = half3(0.90, 0.96, 1.0);\n" +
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
        boolean hookedPreDraw = false;
        boolean includeWorkspace = false;
    }

    private static volatile RuntimeShader sLensShader = null;
    private static volatile RuntimeShader sRimShader = null;
    private static volatile boolean sFailed = false;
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
            int tw = Math.max(16, Math.round(sw * CAPTURE_SCALE));
            int th = Math.max(16, Math.round(sh * CAPTURE_SCALE));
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
        // Dock & Folder blur views sit directly over the wallpaper (capturing root.draw() would capture their own icons!)
        if (cn.contains("NinePatchInsideBlurView") || cn.contains("OriginFolderIconBlurView")) {
            return false;
        }
        return true;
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

                        int[] screenLoc = new int[2];
                        host.getLocationOnScreen(screenLoc);

                        hRef.bitmap.eraseColor(isDarkTheme(host) ? 0xFF101824 : 0xFFE8F0F8);

                        // 1. Base layer: exact screen-aligned Wallpaper (SurfaceFlinger layer)
                        Bitmap wp = ensureWallpaperBitmap(host);
                        if (wp != null && !wp.isRecycled()) {
                            int saveWp = hRef.canvas.save();
                            hRef.canvas.translate(-screenLoc[0] * CAPTURE_SCALE, -screenLoc[1] * CAPTURE_SCALE);
                            hRef.canvas.drawBitmap(wp, 0f, 0f, sWpPaint);
                            hRef.canvas.restoreToCount(saveWp);
                        }

                        // 2. Live Workspace layer (ONLY for floating overlays like Context Menu, never Dock/Folder!)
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
                                int prevVis = popupRoot != null ? popupRoot.getVisibility() : View.VISIBLE;
                                int saveRoot = hRef.canvas.save();
                                hRef.canvas.scale(CAPTURE_SCALE, CAPTURE_SCALE);
                                hRef.canvas.translate(-dx, -dy);

                                sCapturingBackdrop.set(Boolean.TRUE);
                                try {
                                    if (popupRoot != null) popupRoot.setVisibility(View.INVISIBLE);
                                    root.draw(hRef.canvas);
                                } finally {
                                    if (popupRoot != null) popupRoot.setVisibility(prevVis);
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
        // Handled via composite backdrop + Kyant0 AGSL RuntimeShader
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
