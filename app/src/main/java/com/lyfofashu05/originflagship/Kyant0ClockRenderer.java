package com.lyfofashu05.originflagship;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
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
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/**
 * Pure Kyant0 Liquid Glass Refraction Lens Renderer ported specifically for
 * Lockscreen Clock digits on BOTH actual lockscreen (SystemUI) and lockscreen
 * editor (com.bbk.theme).
 *
 * Uses the clock's REAL glyph alpha silhouette as the SDF/edge field —
 * zero rectangular boxes, zero date/QS side effects.
 */
public final class Kyant0ClockRenderer {

    private static final String TAG = "Kyant0Clock";
    private static final float WALLPAPER_SCALE = 0.5f;
    private static final Pattern CLOCK_DIGITS_PATTERN = Pattern.compile("^[0-9:\\.\\s\\u2236]{1,8}$");

    // 1:1 Kyant0 Liquid Glass optics adapted to real glyph alpha silhouettes
    private static final String KYANT0_CLOCK_AGSL =
            "uniform shader glyphMask;\n" +
            "uniform shader backdrop;\n" +
            "uniform float2 size;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float chromaticAberration;\n" +
            "uniform float blurRadius;\n" +
            "uniform float tintOpacity;\n" +
            "uniform float vibrance;\n" +
            "uniform float rimIntensity;\n" +
            "uniform float depthEffect;\n" +
            "uniform float edgeSoftness;\n" +
            "uniform float darkMode;\n" +
            "uniform float alphaScale;\n" +
            "\n" +
            "float maskA(float2 uv) {\n" +
            "    return glyphMask.eval(clamp(uv, float2(0.5), max(size - float2(0.5), float2(1.0)))).a;\n" +
            "}\n" +
            "\n" +
            "half3 sampleBlurredBg(float2 uv, float r) {\n" +
            "    float2 c = clamp(uv, float2(0.5), max(size - float2(0.5), float2(1.0)));\n" +
            "    if (r < 0.5) return backdrop.eval(c).rgb;\n" +
            "    float2 o1 = float2(r * 0.65, 0.0);\n" +
            "    float2 o2 = float2(0.0, r * 0.65);\n" +
            "    float2 o3 = float2(r * 0.48, r * 0.48);\n" +
            "    float2 o4 = float2(r * 0.48, -r * 0.48);\n" +
            "    half3 sum = backdrop.eval(c).rgb * 0.24;\n" +
            "    sum += backdrop.eval(c + o1).rgb * 0.11;\n" +
            "    sum += backdrop.eval(c - o1).rgb * 0.11;\n" +
            "    sum += backdrop.eval(c + o2).rgb * 0.11;\n" +
            "    sum += backdrop.eval(c - o2).rgb * 0.11;\n" +
            "    sum += backdrop.eval(c + o3).rgb * 0.08;\n" +
            "    sum += backdrop.eval(c - o3).rgb * 0.08;\n" +
            "    sum += backdrop.eval(c + o4).rgb * 0.08;\n" +
            "    sum += backdrop.eval(c - o4).rgb * 0.08;\n" +
            "    return sum;\n" +
            "}\n" +
            "\n" +
            "float circleMap(float x) {\n" +
            "    return 1.0 - sqrt(max(1.0 - x * x, 0.0));\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float a = maskA(coord);\n" +
            "    if (a < 0.01) return half4(0.0);\n" +
            "\n" +
            "    // Multi-tap alpha gradient -> real 2D surface normal hugging every digit curve\n" +
            "    float stepNear = max(1.0, edgeSoftness);\n" +
            "    float stepFar = max(2.5, refractionHeight * 0.42);\n" +
            "    float gxN = maskA(coord + float2(stepNear, 0.0)) - maskA(coord - float2(stepNear, 0.0));\n" +
            "    float gyN = maskA(coord + float2(0.0, stepNear)) - maskA(coord - float2(0.0, stepNear));\n" +
            "    float gxF = maskA(coord + float2(stepFar, 0.0))  - maskA(coord - float2(stepFar, 0.0));\n" +
            "    float gyF = maskA(coord + float2(0.0, stepFar))  - maskA(coord - float2(0.0, stepFar));\n" +
            "\n" +
            "    float2 inwardGrad = mix(float2(gxN, gyN), float2(gxF, gyF), depthEffect * 0.65);\n" +
            "    float gLen = length(inwardGrad);\n" +
            "    float2 n = (gLen > 0.001) ? (-inwardGrad / gLen) : float2(0.0, -1.0);\n" +
            "\n" +
            "    // Estimate interior depth ratio for smooth Kyant0 bevel curvature\n" +
            "    float ring = (\n" +
            "        maskA(coord + float2( stepFar, 0.0)) +\n" +
            "        maskA(coord + float2(-stepFar, 0.0)) +\n" +
            "        maskA(coord + float2(0.0,  stepFar)) +\n" +
            "        maskA(coord + float2(0.0, -stepFar))\n" +
            "    ) * 0.25;\n" +
            "    float edgeFactor = clamp(1.0 - ring, 0.0, 1.0);\n" +
            "    float lensCurve = circleMap(clamp(edgeFactor * 1.15, 0.0, 1.0));\n" +
            "\n" +
            "    // Kyant0 refractive displacement + RGB chromatic dispersion\n" +
            "    float disp = lensCurve * refractionAmount;\n" +
            "    float2 baseUv = coord + n * disp;\n" +
            "    float ca = chromaticAberration * lensCurve;\n" +
            "\n" +
            "    half rCh = sampleBlurredBg(baseUv + n * ca, blurRadius).r;\n" +
            "    half gCh = sampleBlurredBg(baseUv, blurRadius).g;\n" +
            "    half bCh = sampleBlurredBg(baseUv - n * ca, blurRadius).b;\n" +
            "    half3 rgb = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    // Vibrance boost inside refracted glass\n" +
            "    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));\n" +
            "    rgb = clamp(mix(half3(luma), rgb, half(vibrance)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    // Frosted glass tint (adaptive light/dark)\n" +
            "    half3 tintRgb = mix(half3(1.0, 1.0, 1.0), half3(0.10, 0.14, 0.22), half(darkMode));\n" +
            "    rgb = mix(rgb, tintRgb, half(clamp(tintOpacity, 0.0, 0.85)));\n" +
            "\n" +
            "    // Dual diagonal Kyant0 specular caustics following the exact glyph contours\n" +
            "    if (rimIntensity > 0.01) {\n" +
            "        float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "        float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "        float tlSpec = pow(max(dot(n, tlDir), 0.0), 2.1);\n" +
            "        float brSpec = pow(max(dot(n, brDir), 0.0), 2.4);\n" +
            "        float bevelBand = clamp(edgeFactor * 1.45, 0.0, 1.0);\n" +
            "        float edgeOutline = smoothstep(0.08, 0.55, edgeFactor);\n" +
            "        float rimGain = clamp((tlSpec * 0.95 + brSpec * 0.72) * (bevelBand * 0.55 + edgeOutline * 0.45) * 0.58 * rimIntensity, 0.0, 0.82);\n" +
            "        half3 rimColor = clamp(rgb * half(1.25) + half3(0.28, 0.31, 0.36), half3(0.0), half3(1.0));\n" +
            "        rgb = mix(rgb, rimColor, half(rimGain));\n" +
            "    }\n" +
            "\n" +
            "    float outA = clamp(a * alphaScale, 0.0, 1.0);\n" +
            "    return half4(clamp(rgb, half3(0.0), half3(1.0)) * half(outA), half(outA));\n" +
            "}\n";

    private static final class GlyphCache {
        Bitmap bitmap;
        Canvas canvas;
        BitmapShader shader;
        int w;
        int h;
        String text = "";
        float textSize;
        int typefaceHash;
    }

    private static volatile RuntimeShader sShader = null;
    private static volatile boolean sShaderFailed = false;
    private static final Paint sDrawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sWpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final WeakHashMap<View, GlyphCache> sGlyphCaches = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> sDrawingMask = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };

    private static volatile Bitmap sScaledWp = null;
    private static volatile BitmapShader sWpShader = null;
    private static volatile int sWpW = 0;
    private static volatile int sWpH = 0;
    private static volatile int sWpId = -1;
    private static volatile long sLastWpCheckMs = 0L;
    private static final int[] sLoc = new int[2];

    private Kyant0ClockRenderer() {}

    // ---- Live Preference Getters ----

    public static boolean isEnabled() {
        return FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true)
                && FlagshipPrefs.isEnabled(FlagshipPrefs.KYANT_CLOCK_ENABLED, FlagshipPrefs.DEF_KYANT_CLOCK_ENABLED);
    }

    public static boolean isDepthEffectEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.KYANT_CLOCK_DEPTH_EFFECT, FlagshipPrefs.DEF_KYANT_CLOCK_DEPTH_EFFECT);
    }

    public static float getRefractionHeight() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_HEIGHT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_HEIGHT), 2f, 40f);
    }

    public static float getRefractionAmount() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_REFRACTION_AMOUNT, FlagshipPrefs.DEF_KYANT_CLOCK_REFRACTION_AMOUNT), 0f, 48f);
    }

    public static float getChromaticAberration() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_CHROMATIC_ABERRATION, FlagshipPrefs.DEF_KYANT_CLOCK_CHROMATIC_ABERRATION), 0f, 12f);
    }

    public static float getBlurRadius() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_BLUR_RADIUS, FlagshipPrefs.DEF_KYANT_CLOCK_BLUR_RADIUS), 0f, 40f);
    }

    public static float getTintOpacity() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_TINT_OPACITY, FlagshipPrefs.DEF_KYANT_CLOCK_TINT_OPACITY), 0f, 0.75f);
    }

    public static float getVibrance() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_VIBRANCE, FlagshipPrefs.DEF_KYANT_CLOCK_VIBRANCE), 0.8f, 2.0f);
    }

    public static float getRimIntensity() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_RIM_INTENSITY, FlagshipPrefs.DEF_KYANT_CLOCK_RIM_INTENSITY), 0f, 2.5f);
    }

    public static float getEdgeSoftness() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.KYANT_CLOCK_EDGE_SOFTNESS, FlagshipPrefs.DEF_KYANT_CLOCK_EDGE_SOFTNESS), 0.5f, 6.0f);
    }

    private static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    public static boolean isDrawingMask() {
        return Boolean.TRUE.equals(sDrawingMask.get());
    }

    /**
     * Strictly identifies lockscreen clock digit TextViews (both actual lockscreen & theme editor).
     * Never matches dates, battery, status bar, notifications, or QS views.
     */
    public static boolean isClockDigitView(View v) {
        if (!(v instanceof TextView)) return false;
        TextView tv = (TextView) v;
        CharSequence cs = tv.getText();
        if (cs == null) return false;
        String text = cs.toString().trim();
        if (text.isEmpty() || !CLOCK_DIGITS_PATTERN.matcher(text).matches()) return false;

        // Require substantial glyph size so tiny status bar/notification numbers are never touched
        float density = (v.getResources() != null && v.getResources().getDisplayMetrics() != null)
                ? v.getResources().getDisplayMetrics().density : 3f;
        if (tv.getTextSize() < 24f * density) return false;

        Object cur = v;
        for (int depth = 0; depth < 7 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName().toLowerCase(java.util.Locale.ROOT);
            if (cn.contains("keyguard.time")
                    || cn.contains("timecomponent")
                    || cn.contains("s9time")
                    || cn.contains("keyguardclock")
                    || cn.contains("timefont")
                    || cn.contains("timeview")
                    || (cn.contains("preview") && cn.contains("time"))
                    || cn.contains("vivonotadjustfontweighttextview")) {
                return true;
            }
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static final java.util.concurrent.atomic.AtomicInteger sFileLogCount =
            new java.util.concurrent.atomic.AtomicInteger(0);

    private static void logDiag(Context ctx, String msg) {
        XposedBridge.log(TAG + ": " + msg);
        if (ctx == null || sFileLogCount.getAndIncrement() >= 12) return;
        try {
            java.io.File dir = ctx.getCacheDir();
            if (dir == null) return;
            java.io.File f = new java.io.File(dir, "kyant_clock.log");
            try (java.io.FileWriter fw = new java.io.FileWriter(f, true)) {
                fw.write(msg);
                fw.write('\n');
            }
        } catch (Throwable ignored) {}
    }

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sShaderFailed) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(KYANT0_CLOCK_AGSL);
            } catch (Throwable t) {
                sShaderFailed = true;
                XposedBridge.log(TAG + ": AGSL compile error: " + t);
            }
        }
        return sShader;
    }

    private static boolean isDarkTheme(View v) {
        if (v == null || v.getResources() == null) return false;
        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (now - sLastWpCheckMs > 1800L || sWpShader == null)) {
            sLastWpCheckMs = now;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(appCtx);
                int lockId = wm.getWallpaperId(WallpaperManager.FLAG_LOCK);
                curId = (lockId > 0) ? lockId : wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            } catch (Throwable ignored) {}
        }

        if (sWpShader != null && sScaledWp != null && !sScaledWp.isRecycled()
                && sWpW == sw && sWpH == sh && curId == sWpId) {
            return sWpShader;
        }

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

        if (raw == null || raw.isRecycled() || raw.getWidth() <= 16 || raw.getHeight() <= 16) {
            if (sWpShader != null) return sWpShader;
            // Guaranteed luminous glass gradient fallback (never silently fall back to stock when live/theme wallpaper hides FD!)
            try {
                int tw = Math.max(64, Math.round(sw * WALLPAPER_SCALE));
                int th = Math.max(64, Math.round(sh * WALLPAPER_SCALE));
                Bitmap fb = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
                Canvas fc = new Canvas(fb);
                Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
                gp.setShader(new android.graphics.LinearGradient(
                        0f, 0f, tw, th,
                        new int[]{0xFFB8D8F8, 0xFFEAF3FF, 0xFF9EC5E8, 0xFF6B8F71},
                        new float[]{0f, 0.38f, 0.68f, 1f},
                        Shader.TileMode.CLAMP
                ));
                fc.drawRect(0f, 0f, tw, th, gp);
                sScaledWp = fb;
                sWpShader = new BitmapShader(fb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                sWpW = sw;
                sWpH = sh;
                sWpId = curId;
                logDiag(appCtx, "wallpaper=fallback_gradient");
            } catch (Throwable ignored) {}
            return sWpShader;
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
            sWpShader = new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sWpW = sw;
            sWpH = sh;
            sWpId = curId;
            logDiag(appCtx, "wallpaper=loaded " + tw + "x" + th + " id=" + curId);
        } catch (Throwable ignored) {}

        return sWpShader;
    }

    private static GlyphCache ensureGlyphMask(TextView tv, Method originalOnDraw) {
        int w = tv.getWidth();
        int h = tv.getHeight();
        if (w <= 8 || h <= 8) return null;

        String txt = tv.getText() != null ? tv.getText().toString() : "";
        float ts = tv.getTextSize();
        int tfHash = tv.getTypeface() != null ? tv.getTypeface().hashCode() : 0;

        GlyphCache cache;
        synchronized (sGlyphCaches) {
            cache = sGlyphCaches.get(tv);
            if (cache == null) {
                cache = new GlyphCache();
                sGlyphCaches.put(tv, cache);
            }
        }

        boolean needRedraw = cache.bitmap == null || cache.bitmap.isRecycled()
                || cache.w != w || cache.h != h
                || !txt.equals(cache.text)
                || Math.abs(cache.textSize - ts) > 0.5f
                || cache.typefaceHash != tfHash;

        if (needRedraw) {
            if (cache.bitmap == null || cache.bitmap.isRecycled() || cache.w != w || cache.h != h) {
                cache.bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                cache.canvas = new Canvas(cache.bitmap);
                cache.shader = new BitmapShader(cache.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                cache.w = w;
                cache.h = h;
            }
            cache.text = txt;
            cache.textSize = ts;
            cache.typefaceHash = tfHash;

            cache.bitmap.eraseColor(Color.TRANSPARENT);
            Paint paint = tv.getPaint();
            int origColor = paint.getColor();
            Shader origShader = paint.getShader();
            sDrawingMask.set(Boolean.TRUE);
            try {
                // Mutate Paint directly inside onDraw — NEVER call tv.setTextColor() which triggers invalidate() loops!
                paint.setShader(null);
                paint.setColor(Color.WHITE);
                if (originalOnDraw != null) {
                    XposedBridge.invokeOriginalMethod(originalOnDraw, tv, new Object[]{cache.canvas});
                } else {
                    tv.draw(cache.canvas);
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": mask draw error: " + t);
            } finally {
                try {
                    paint.setColor(origColor);
                    paint.setShader(origShader);
                } catch (Throwable ignored) {}
                sDrawingMask.set(Boolean.FALSE);
            }
        }
        return cache;
    }

    private static final java.util.concurrent.atomic.AtomicInteger sRenderLogs =
            new java.util.concurrent.atomic.AtomicInteger(0);

    /**
     * Renders the lockscreen clock TextView with 1:1 Kyant0 Liquid Glass optics.
     * Returns true if rendered via Kyant0, false if caller should fall back to stock draw.
     */
    public static boolean drawClockDigits(Canvas canvas, TextView tv, Method originalOnDraw) {
        if (canvas == null || tv == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false;
        }
        RuntimeShader shader = getShader();
        if (shader == null) return false;

        BitmapShader wpShader = ensureWallpaperShader(tv);
        if (wpShader == null) {
            if (sRenderLogs.getAndIncrement() < 4) {
                XposedBridge.log(TAG + ": wallpaper shader null for " + tv.getClass().getSimpleName());
            }
            return false;
        }

        GlyphCache mask = ensureGlyphMask(tv, originalOnDraw);
        if (mask == null || mask.shader == null) return false;

        int w = tv.getWidth();
        int h = tv.getHeight();
        tv.getLocationOnScreen(sLoc);

        Matrix bgMat = new Matrix();
        bgMat.setScale(1f / WALLPAPER_SCALE, 1f / WALLPAPER_SCALE);
        bgMat.postTranslate(-sLoc[0], -sLoc[1]);
        wpShader.setLocalMatrix(bgMat);

        shader.setInputShader("glyphMask", mask.shader);
        shader.setInputShader("backdrop", wpShader);
        shader.setFloatUniform("size", (float) w, (float) h);
        shader.setFloatUniform("refractionHeight", getRefractionHeight());
        shader.setFloatUniform("refractionAmount", getRefractionAmount());
        shader.setFloatUniform("chromaticAberration", getChromaticAberration());
        shader.setFloatUniform("blurRadius", getBlurRadius());
        shader.setFloatUniform("tintOpacity", getTintOpacity());
        shader.setFloatUniform("vibrance", getVibrance());
        shader.setFloatUniform("rimIntensity", getRimIntensity());
        shader.setFloatUniform("depthEffect", isDepthEffectEnabled() ? 1.0f : 0.0f);
        shader.setFloatUniform("edgeSoftness", getEdgeSoftness());
        shader.setFloatUniform("darkMode", isDarkTheme(tv) ? 1.0f : 0.0f);
        shader.setFloatUniform("alphaScale", Math.max(0f, Math.min(1f, tv.getAlpha())));

        sDrawPaint.setShader(shader);
        sDrawPaint.setAlpha(255);
        canvas.drawRect(0f, 0f, w, h, sDrawPaint);
        sDrawPaint.setShader(null);

        if (sRenderLogs.getAndIncrement() < 6) {
            logDiag(tv.getContext(), "rendered '" + mask.text + "' " + w + "x" + h
                    + " view=" + tv.getClass().getSimpleName());
        }
        return true;
    }
}
