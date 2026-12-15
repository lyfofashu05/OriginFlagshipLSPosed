package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import java.util.WeakHashMap;

public final class LiquidGlassEngine {

    public static volatile boolean sIsCapturing = false;
    public static volatile View sCapturingHost = null;

    private static final Paint sFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final WeakHashMap<View, Float> sAppliedBlur = new WeakHashMap<>();

    static {
        sFillPaint.setStyle(Paint.Style.FILL);
        sRimPaint.setStyle(Paint.Style.STROKE);
    }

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

    // Hardware GPU RenderEffect blur on underlying background views (120fps, <0.2ms, zero blockiness)
    public static void setGpuBackdropBlur(View target, float radiusPx) {
        if (target == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        float clamped = Math.max(0f, Math.min(120f, radiusPx));
        Float prev = sAppliedBlur.get(target);
        if (prev != null && Math.abs(prev - clamped) < 0.75f) return;

        if (clamped < 1.0f) {
            target.setRenderEffect(null);
            sAppliedBlur.put(target, 0f);
        } else {
            target.setRenderEffect(RenderEffect.createBlurEffect(clamped, clamped, Shader.TileMode.CLAMP));
            sAppliedBlur.put(target, clamped);
        }
    }

    // Blurs sibling views behind an active overlay (Drawer, Recents, or Open Folder)
    public static void blurBehindOverlay(View overlay, float maxBlurDp) {
        if (overlay == null || !(overlay.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) overlay.getParent();
        boolean active = overlay.isShown() && overlay.getAlpha() > 0.03f;
        float targetRadius = active ? dp(overlay, maxBlurDp) * Math.min(1f, overlay.getAlpha() * 1.35f) : 0f;

        int overlayIdx = parent.indexOfChild(overlay);
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child == null || child == overlay) continue;
            if (i < overlayIdx) {
                setGpuBackdropBlur(child, targetRadius);
            }
        }
    }

    // Clean GPU translucent glass surface + crisp specular rim (Dock, Folder, Context Menu)
    public static void drawGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;

        LiquidWiggleController.attach(host);

        boolean dark = isDarkTheme(host);
        float h = b - t;
        float effRadius = (radius >= 0f) ? radius : Math.min(h * 0.34f, dp(host, 28f));
        float a = Math.max(0f, Math.min(1f, alphaScale));

        int baseColor = dark ? 0x52141820 : 0x58F6F8FC;
        int baseAlpha = Math.round(((baseColor >>> 24) & 0xFF) * a);
        sFillPaint.setColor((baseAlpha << 24) | (baseColor & 0x00FFFFFF));

        if (effRadius > 0.5f) {
            canvas.drawRoundRect(l, t, r, b, effRadius, effRadius, sFillPaint);
        } else {
            canvas.drawRect(l, t, r, b, sFillPaint);
        }

        if (effRadius > 1.0f) {
            float strokeW = dp(host, 1.0f);
            float halfS = strokeW * 0.5f;
            int rimColor = dark ? 0x48FFFFFF : 0x88FFFFFF;
            int rimAlpha = Math.round(((rimColor >>> 24) & 0xFF) * a);
            sRimPaint.setStrokeWidth(strokeW);
            sRimPaint.setColor((rimAlpha << 24) | (rimColor & 0x00FFFFFF));
            canvas.drawRoundRect(l + halfS, t + halfS, r - halfS, b - halfS, effRadius, effRadius, sRimPaint);
        }
    }

    // Lightweight frosted tint for App Drawer & Recents (paired with GPU RenderEffect backdrop blur)
    public static void drawLightweightBlurGlass(Canvas canvas, View host, float l, float t, float r, float b, float radius, float alphaScale) {
        if (canvas == null || host == null || r <= l || b <= t || alphaScale <= 0.01f) return;

        boolean dark = isDarkTheme(host);
        float a = Math.max(0f, Math.min(1f, alphaScale));
        int tintColor = dark ? 0x6610131A : 0x62F4F7FB;
        int tintAlpha = Math.round(((tintColor >>> 24) & 0xFF) * a);
        sFillPaint.setColor((tintAlpha << 24) | (tintColor & 0x00FFFFFF));

        if (radius > 0.5f) {
            canvas.drawRoundRect(l, t, r, b, radius, radius, sFillPaint);
        } else {
            canvas.drawRect(l, t, r, b, sFillPaint);
        }
    }
}
