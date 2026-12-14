package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.widget.TextView;
import android.widget.ImageView;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.os.SystemClock;
import android.os.ParcelFileDescriptor;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.PorterDuff;
import android.graphics.Outline;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.content.Context;
import android.app.WallpaperManager;
import android.app.WallpaperColors;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

public final class AgslLiquidGlassRenderer {

    private static final String TAG = "AgslLiquidGlassRenderer";

    private static final String AGSL_LIVE_REFRACTION_EFFECT =
            "uniform shader uContent;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uRadius;\n" +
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
            "    return normalize(mix(nBox, nRad, 0.36));\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uSize, float2(1.0));\n" +
            "    float2 center = size * 0.5;\n" +
            "    float2 halfSize = center;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 rel = fragCoord - center;\n" +
            "    float d = sdRoundBox(rel, halfSize, r);\n" +
            "\n" +
            "    if (d > 0.5) return uContent.eval(fragCoord);\n" +
            "\n" +
            "    float2 n2 = smoothGlassNormal(rel, halfSize, r);\n" +
            "\n" +
            "    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);\n" +
            "    float normDepth = clamp(-d / minHalf, 0.0, 1.0);\n" +
            "    float radialT = 1.0 - normDepth;\n" +
            "\n" +
            "    // Max convex dome lens + max edge meniscus inward refraction\n" +
            "    float lensScale = mix(0.52, 1.0, pow(radialT, 1.55));\n" +
            "    float edgeMeniscus = pow(radialT, 1.95);\n" +
            "    float edgePull = 0.78 * minHalf * edgeMeniscus;\n" +
            "    float2 uv = clamp(center + rel * lensScale - n2 * edgePull, float2(0.5), size - float2(0.5));\n" +
            "\n" +
            "    // Chromatic dispersion across meniscus curvature\n" +
            "    float caShift = smoothstep(0.25, 0.99, radialT) * 7.2;\n" +
            "    float2 uvR = clamp(uv + n2 * caShift, float2(0.5), size - float2(0.5));\n" +
            "    float2 uvB = clamp(uv - n2 * caShift, float2(0.5), size - float2(0.5));\n" +
            "    half rCh = uContent.eval(uvR).r;\n" +
            "    half gCh = uContent.eval(uv).g;\n" +
            "    half bCh = uContent.eval(uvB).b;\n" +
            "    half aCh = uContent.eval(uv).a;\n" +
            "    half3 glass = half3(rCh, gCh, bCh);\n" +
            "\n" +
            "    half luma = dot(glass, half3(0.2126, 0.7152, 0.0722));\n" +
            "    glass = clamp(mix(half3(luma), glass, half(1.38)), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    // Compact, subtle TL & BR refracted rims (tight corner span, natural soft-subtle gain, not thin)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlDot = smoothstep(0.42, 0.98, dot(n2, tlDir));\n" +
            "    float brDot = smoothstep(0.46, 0.98, dot(n2, brDir));\n" +
            "    float tlArc = pow(tlDot, 2.3);\n" +
            "    float brArc = pow(brDot, 2.5);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    float inwardPx = max(-d, 0.0);\n" +
            "    float firmRimCore = exp(-pow(inwardPx / 4.8, 1.75));\n" +
            "    float innerFeather = exp(-pow(inwardPx / 12.0, 1.6)) * 0.34;\n" +
            "    float rimEnvelope = (firmRimCore + innerFeather) * arcWeight;\n" +
            "\n" +
            "    float2 rimUv = clamp(uv - n2 * (minHalf * 0.22), float2(0.5), size - float2(0.5));\n" +
            "    half3 rimSample = uContent.eval(rimUv).rgb;\n" +
            "    half rimLuma = dot(rimSample, half3(0.2126, 0.7152, 0.0722));\n" +
            "    half3 saturatedRefract = clamp(mix(half3(rimLuma), rimSample, half(1.75)), half3(0.10), half3(1.0));\n" +
            "    half3 refractedRimColor = clamp(saturatedRefract * half(1.30) + half3(0.12, 0.15, 0.18), half3(0.0), half3(1.0));\n" +
            "\n" +
            "    glass = mix(glass, refractedRimColor, half(clamp(rimEnvelope * 0.48, 0.0, 0.56)));\n" +
            "    glass += saturatedRefract * half(rimEnvelope * 0.16);\n" +
            "\n" +
            "    return half4(clamp(glass, 0.0, 1.0), aCh);\n" +
            "}\n";

    // Canvas refracted-tint rim overlay: compact & subtle TL & BR corner arcs (not thin, not harsh)
    private static final String AGSL_SOFT_REFRACTED_RIM =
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
            "    return normalize(mix(nBox, nRad, 0.36));\n" +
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
            "    if (aa <= 0.001 || d < -22.0) return half4(0.0);\n" +
            "\n" +
            "    float2 n2 = smoothGlassNormal(rel, halfSize, r);\n" +
            "\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlDot = smoothstep(0.42, 0.98, dot(n2, tlDir));\n" +
            "    float brDot = smoothstep(0.46, 0.98, dot(n2, brDir));\n" +
            "    float tlArc = pow(tlDot, 2.3);\n" +
            "    float brArc = pow(brDot, 2.5);\n" +
            "    float arcWeight = tlArc * 0.95 + brArc * 0.75;\n" +
            "\n" +
            "    // Same generous thickness, subtle natural opacity (not harsh)\n" +
            "    float inwardPx = max(-d, 0.0);\n" +
            "    float firmRimCore = exp(-pow(inwardPx / 4.8, 1.75));\n" +
            "    float innerFeather = exp(-pow(inwardPx / 12.0, 1.6)) * 0.34;\n" +
            "    float alpha = clamp((firmRimCore + innerFeather) * arcWeight * 0.44, 0.0, 0.54) * aa * clamp(uAlphaScale, 0.0, 1.0);\n" +
            "\n" +
            "    float disp = clamp(inwardPx / 14.0, 0.0, 1.0);\n" +
            "    half3 tlPrism = mix(half3(0.84, 0.96, 1.0), half3(0.98, 0.92, 1.0), half(disp));\n" +
            "    half3 brPrism = mix(half3(0.76, 0.93, 1.0), half3(0.84, 0.99, 0.95), half(disp));\n" +
            "    half3 rimColor = (tlPrism * half(tlArc) + brPrism * half(brArc)) / max(half(tlArc + brArc), half(0.001));\n" +
            "\n" +
            "    return half4(rimColor * half(alpha), half(alpha));\n" +
            "}\n";

    private static volatile RuntimeShader sRimShader = null;
    private static volatile boolean sFailed = false;
    private static final Paint sGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private AgslLiquidGlassRenderer() {}

    public static RuntimeShader getRimShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return null;
        if (sRimShader == null) {
            try {
                sRimShader = new RuntimeShader(AGSL_SOFT_REFRACTED_RIM);
            } catch (Throwable t) {
                sFailed = true;
                XposedBridge.log(TAG + ": Rim AGSL compile err: " + t);
            }
        }
        return sRimShader;
    }

    public static float dp(View v, float dpVal) {
        float d = (v != null && v.getResources() != null) ? v.getResources().getDisplayMetrics().density : 3.0f;
        return dpVal * d;
    }

    public static void applyLiveRefractionEffect(View target, float radiusPx) {
        if (target == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sFailed) return;
        int w = target.getWidth();
        int h = target.getHeight();
        if (w <= 4 || h <= 4) return;
        float r = (radiusPx > 0f) ? radiusPx : Math.min(h * 0.34f, dp(target, 28f));

        String key = w + "x" + h + ":" + Math.round(r);
        Object prevKey = target.getTag(0x7F0A1605);
        if (key.equals(prevKey)) return;

        try {
            RuntimeShader rs = new RuntimeShader(AGSL_LIVE_REFRACTION_EFFECT);
            rs.setFloatUniform("uSize", (float) w, (float) h);
            rs.setFloatUniform("uRadius", r);
            RenderEffect effect = RenderEffect.createRuntimeShaderEffect(rs, "uContent");
            target.setRenderEffect(effect);
            target.setTag(0x7F0A1605, key);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": setRenderEffect err: " + t);
        }
    }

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
     * Attaches a zero-overhead Foreground Drawable that draws the unified TL/BR refracted rim
     * and applies live optical refraction RenderEffect on every frame — works on ANY View/ViewGroup
     * even if it does not override onDraw() or dispatchDraw().
     */
    private static volatile Bitmap sTinyWp = null;
    private static volatile long sLastTinyWpMs = 0L;

    private static synchronized Bitmap getTinyWallpaper(View anchor) {
        if (anchor == null || anchor.getContext() == null) return sTinyWp;
        long now = SystemClock.uptimeMillis();
        if (sTinyWp != null && !sTinyWp.isRecycled() && (now - sLastTinyWpMs) < 10000L) {
            return sTinyWp;
        }
        sLastTinyWpMs = now;
        Bitmap raw = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(anchor.getContext().getApplicationContext());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ParcelFileDescriptor pfd = null;
                try {
                    pfd = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM);
                    if (pfd != null) {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inSampleSize = 8;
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
                    if (b != null && !b.isRecycled()) raw = b;
                }
            }
            if (raw != null && !raw.isRecycled() && raw.getWidth() > 4 && raw.getHeight() > 4) {
                Bitmap scaled = Bitmap.createScaledBitmap(raw, 72, 160, true);
                if (raw != scaled && !raw.isRecycled()) {
                    // Only recycle if we decoded it ourselves
                }
                sTinyWp = scaled;
            }
        } catch (Throwable ignored) {}
        return sTinyWp;
    }

    private static float sampleLumaAt(Bitmap wp, int sw, int sh, int x, int y) {
        int px = Math.max(0, Math.min(wp.getWidth() - 1, (int) ((x / (float) sw) * wp.getWidth())));
        int py = Math.max(0, Math.min(wp.getHeight() - 1, (int) ((y / (float) sh) * wp.getHeight())));
        int c = wp.getPixel(px, py);
        return (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f;
    }

    private static boolean isDarkBehindView(View v) {
        if (v == null || v.getResources() == null) return true;
        int sw = v.getResources().getDisplayMetrics().widthPixels;
        int sh = v.getResources().getDisplayMetrics().heightPixels;
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 2400;

        // Higher sensitivity threshold (0.68f): dark & mid-tone/blue backgrounds flip to white;
        // only genuinely bright/white areas stay dark.
        final float DARK_THRESHOLD = 0.68f;

        Bitmap wp = getTinyWallpaper(v);
        if (wp != null && !wp.isRecycled()) {
            int[] loc = new int[2];
            v.getLocationOnScreen(loc);
            int w = Math.max(v.getWidth(), 1);
            int h = Math.max(v.getHeight(), 1);
            int cx = loc[0] + w / 2;
            int cy = loc[1] + h / 2;
            int dx = Math.max(w / 4, 8);
            int dy = Math.max(h / 4, 8);

            float avgLuma = (
                    sampleLumaAt(wp, sw, sh, cx, cy) * 2f +
                    sampleLumaAt(wp, sw, sh, cx - dx, cy - dy) +
                    sampleLumaAt(wp, sw, sh, cx + dx, cy - dy) +
                    sampleLumaAt(wp, sw, sh, cx - dx, cy + dy) +
                    sampleLumaAt(wp, sw, sh, cx + dx, cy + dy)
            ) / 6f;
            return avgLuma < DARK_THRESHOLD;
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && v.getContext() != null) {
                WallpaperManager wm = WallpaperManager.getInstance(v.getContext().getApplicationContext());
                WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                if (wc != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        return (wc.getColorHints() & WallpaperColors.HINT_SUPPORTS_DARK_TEXT) == 0;
                    }
                    int pc = wc.getPrimaryColor().toArgb();
                    float luma = (0.2126f * Color.red(pc) + 0.7152f * Color.green(pc) + 0.0722f * Color.blue(pc)) / 255f;
                    return luma < DARK_THRESHOLD;
                }
            }
        } catch (Throwable ignored) {}

        int mode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static boolean isColorPickerDot(View v) {
        if (v == null) return false;
        String cn = v.getClass().getName().toLowerCase();
        if (cn.contains("color") || cn.contains("palette") || cn.contains("dot")) return true;
        try {
            if (v.getId() != View.NO_ID && v.getResources() != null) {
                String idName = v.getResources().getResourceEntryName(v.getId()).toLowerCase();
                if (idName.contains("color") || idName.contains("palette")) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void tintDrawables(Drawable[] drawables, int fg) {
        if (drawables == null) return;
        for (Drawable d : drawables) {
            if (d != null) {
                d.mutate().setColorFilter(fg, PorterDuff.Mode.SRC_IN);
            }
        }
    }

    private static void applyAdaptiveMenuColors(View root, boolean isFunctionBar) {
        if (root == null || root.getVisibility() != View.VISIBLE) return;

        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            boolean darkBg = isDarkBehindView(tv);
            int fg = darkBg ? 0xF5FFFFFF : 0xEA121212;
            tv.setTextColor(fg);
            if (darkBg) {
                tv.setShadowLayer(2.5f, 0f, 1f, 0x38000000);
            } else {
                tv.setShadowLayer(0f, 0f, 0f, 0);
            }
            tintDrawables(tv.getCompoundDrawables(), fg);
            tintDrawables(tv.getCompoundDrawablesRelative(), fg);
        } else if (root instanceof ImageView) {
            if (!isColorPickerDot(root)) {
                ImageView iv = (ImageView) root;
                boolean darkBg = isDarkBehindView(iv);
                int fg = darkBg ? 0xF5FFFFFF : 0xEA121212;
                iv.setImageTintList(ColorStateList.valueOf(fg));
                iv.setColorFilter(fg, PorterDuff.Mode.SRC_IN);
            }
        } else if (!(root instanceof ViewGroup)) {
            // Adapt thin separator / divider lines inside grouped context menu cards
            int w = root.getWidth();
            int h = root.getHeight();
            if ((h > 0 && h <= 6 && w > 40) || (w > 0 && w <= 6 && h > 24)) {
                boolean darkBg = isDarkBehindView(root);
                root.setBackgroundColor(darkBg ? 0x30FFFFFF : 0x20000000);
            }
        }

        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyAdaptiveMenuColors(vg.getChildAt(i), isFunctionBar);
            }
        }
    }

    public static void attachForegroundRim(final View target, final float radDp) {
        if (target == null) return;
        if (Boolean.TRUE.equals(target.getTag(0x7F0A1609))) return;
        target.setTag(0x7F0A1609, Boolean.TRUE);

        // 1. Subtle, very faded drop shadow behind context menu card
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

        final boolean isFunctionBar = target.getClass().getName().endsWith("PopupContainerFunctionView");

        // 2. Foreground TL/BR refracted rim + per-item adaptive text/icon color based on live background luminance
        target.setForeground(new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LAUNCHER_FLAGSHIP, true)) return;
                if (target.getVisibility() != View.VISIBLE || target.getAlpha() <= 0.05f) return;
                Rect b = getBounds();
                int w = b.width() > 0 ? b.width() : target.getWidth();
                int h = b.height() > 0 ? b.height() : target.getHeight();
                if (w > 20 && h > 16) {
                    applyAdaptiveMenuColors(target, isFunctionBar);
                    float rad = dp(target, radDp);
                    drawSoftRefractedRim(canvas, target, 0f, 0f, w, h, rad, target.getAlpha());
                }
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });
    }
}
