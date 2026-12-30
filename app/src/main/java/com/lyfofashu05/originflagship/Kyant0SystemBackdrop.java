package com.lyfofashu05.originflagship;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Intercepts Vivo's real live LayerRecorder backdrop HardwareBuffer from
 * RenderNode.nSetBlurBackgroundTexture(...) and wraps it zero-copy via
 * Bitmap.wrapHardwareBuffer(...) into a reusable screen-space BitmapShader.
 *
 * Strictly read-only / non-destructive:
 *  - NEVER modifies native RenderNode pointers or HardwareBuffer lifecycle.
 *  - NEVER suppresses Vivo's LayerRecorder or crashes SystemUI if wrap fails.
 */
public final class Kyant0SystemBackdrop {

    private static final String TAG = "Kyant0Backdrop";
    private static final AtomicBoolean sInstalled = new AtomicBoolean(false);
    private static final AtomicInteger sLogCount = new AtomicInteger(0);

    private static final Object LOCK = new Object();
    private static volatile Bitmap sBackdropBitmap = null;
    private static volatile BitmapShader sBackdropShader = null;
    private static volatile int sBufW = 0;
    private static volatile int sBufH = 0;
    private static volatile float sScale = 1f;
    private static volatile int sRotation = 0;
    private static volatile long sLastUpdateMs = 0L;
    private static final int[] sTempLoc = new int[2];

    private Kyant0SystemBackdrop() {}

    public static void install() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        if (!sInstalled.compareAndSet(false, true)) return;

        try {
            int count = 0;
            for (Method m : RenderNode.class.getDeclaredMethods()) {
                if (!"nSetBlurBackgroundTexture".equals(m.getName())) continue;
                Class<?>[] p = m.getParameterTypes();
                // Verified signature on V2336 / OriginOS 6:
                // (JJLandroid/hardware/HardwareBuffer;IFZJJZ)Z
                if (p.length >= 5 && p[2] == HardwareBuffer.class) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            captureFromArgs(param.args);
                        }
                    });
                    count++;
                }
            }
            XposedBridge.log(TAG + ": installed nSetBlurBackgroundTexture observer (hooks=" + count + ")");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": install error: " + t);
        }
    }

    private static void captureFromArgs(Object[] args) {
        if (args == null || args.length < 5) return;
        if (!(args[2] instanceof HardwareBuffer)) return;
        HardwareBuffer hb = (HardwareBuffer) args[2];
        if (hb.isClosed()) return;

        int bw = hb.getWidth();
        int bh = hb.getHeight();
        if (bw < 16 || bh < 16) return;

        long now = SystemClock.uptimeMillis();
        long minInterval = AgslLiquidGlassRenderer.getCaptureIntervalMs();
        if (now - sLastUpdateMs < minInterval && sBackdropShader != null) {
            return;
        }

        int rotation = (args[3] instanceof Integer) ? (Integer) args[3] : 0;
        float scale = (args[4] instanceof Float) ? (Float) args[4] : 1f;
        if (Float.isNaN(scale) || Float.isInfinite(scale) || scale <= 0.01f) {
            scale = 1f;
        }

        try {
            ColorSpace cs = ColorSpace.get(ColorSpace.Named.SRGB);
            Bitmap wrapped = Bitmap.wrapHardwareBuffer(hb, cs);
            if (wrapped == null) return;

            BitmapShader shader = new BitmapShader(wrapped, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            synchronized (LOCK) {
                sBackdropBitmap = wrapped;
                sBackdropShader = shader;
                sBufW = bw;
                sBufH = bh;
                sRotation = rotation;
                sScale = scale;
                sLastUpdateMs = now;
            }

            if (sLogCount.getAndIncrement() < 6) {
                XposedBridge.log(TAG + ": live backdrop " + bw + "x" + bh
                        + " rot=" + rotation + " scale=" + scale);
            }
        } catch (Throwable ignored) {
            // Safely ignore if buffer format/usage flags aren't wrappable on this frame
        }
    }

    /**
     * Returns true if a live HardwareBuffer backdrop was received recently.
     */
    public static boolean hasFreshBackdrop() {
        if (sBackdropShader == null || sBackdropBitmap == null) return false;
        long age = SystemClock.uptimeMillis() - sLastUpdateMs;
        return age >= 0 && age < 2500L;
    }

    /**
     * Returns the live system backdrop BitmapShader aligned in local view coordinates
     * so AGSL refraction samples the EXACT pixels behind the view.
     */
    public static BitmapShader getAlignedShaderForView(View host, float offsetX, float offsetY, Matrix outMatrix) {
        BitmapShader shader;
        int bw, bh;
        synchronized (LOCK) {
            shader = sBackdropShader;
            bw = sBufW;
            bh = sBufH;
        }
        if (shader == null || host == null || bw <= 0 || bh <= 0 || outMatrix == null) {
            return null;
        }

        int screenW = 1080;
        int screenH = 2400;
        if (host.getResources() != null && host.getResources().getDisplayMetrics() != null) {
            screenW = Math.max(1, host.getResources().getDisplayMetrics().widthPixels);
            screenH = Math.max(1, host.getResources().getDisplayMetrics().heightPixels);
        }

        host.getLocationOnScreen(sTempLoc);
        float sx = (float) screenW / (float) bw;
        float sy = (float) screenH / (float) bh;

        outMatrix.reset();
        outMatrix.setScale(sx, sy);
        outMatrix.postTranslate(-(sTempLoc[0] + offsetX), -(sTempLoc[1] + offsetY));
        shader.setLocalMatrix(outMatrix);
        return shader;
    }

    public static int getBufferWidth() { return sBufW; }
    public static int getBufferHeight() { return sBufH; }
    public static float getBufferScale() { return sScale; }
    public static int getRotation() { return sRotation; }
}
