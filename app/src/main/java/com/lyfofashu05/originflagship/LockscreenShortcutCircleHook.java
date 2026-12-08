package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import java.lang.reflect.Field;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutCircle";

    // Circular liquid glass shader: subtle dark-glass body + soft 2-diagonal-corner (TL/BR) shimmer
    private static final String AGSL_CIRCLE_GLASS =
            "uniform float2 uCenter;\n" +
            "uniform float uRadius;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 p = fragCoord - uCenter;\n" +
            "    float dist = length(p);\n" +
            "    float d = dist - uRadius;\n" +
            "    float inside = smoothstep(0.6, -0.6, d);\n" +
            "    if (inside <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float2 n = p / max(dist, 0.001);\n" +
            "\n" +
            "    // Subtle translucent glass fill\n" +
            "    float fillAlpha = 0.22 * inside;\n" +
            "    half3 fillRgb = half3(0.08, 0.09, 0.12) * half(fillAlpha);\n" +
            "\n" +
            "    // Smooth directional bevel near outer edge\n" +
            "    float edgeT = clamp(1.0 + d / max(uRadius * 0.38, 1.0), 0.0, 1.0);\n" +
            "    float bevel = pow(edgeT, 2.6) * inside;\n" +
            "    float2 diagDir = normalize(float2(-0.72, -0.69));\n" +
            "    float ndl = dot(n, diagDir);\n" +
            "    float dirFade = pow(max(clamp(ndl, 0.0, 1.0), clamp(-ndl, 0.0, 1.0) * 0.72), 2.0);\n" +
            "    float bevelAlpha = bevel * dirFade * 0.28;\n" +
            "\n" +
            "    // Softly feathered 2-diagonal-corner rim (TL & BR)\n" +
            "    float diagCorner = pow(clamp(max(n.x * n.y, 0.0) * 2.0, 0.0, 1.0), 2.2);\n" +
            "    float softRim = pow(smoothstep(-3.8, -0.2, d), 1.8) * inside;\n" +
            "    float rimAlpha = softRim * (0.08 + diagCorner * 0.34);\n" +
            "\n" +
            "    float totalAlpha = clamp(fillAlpha + bevelAlpha + rimAlpha, 0.0, 0.62);\n" +
            "    half3 finalRgb = clamp(fillRgb + half3(1.0, 1.0, 1.0) * half(bevelAlpha + rimAlpha), half3(0.0), half3(1.0));\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final class CircleGlassDrawable extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFallbackRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RuntimeShader mShader;

        CircleGlassDrawable() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    mShader = new RuntimeShader(AGSL_CIRCLE_GLASS);
                    mPaint.setShader(mShader);
                } catch (Throwable ignored) {}
            }
            if (mShader == null) {
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(Color.argb(64, 20, 22, 28));
                mFallbackRim.setStyle(Paint.Style.STROKE);
                mFallbackRim.setStrokeWidth(2.2f);
                mFallbackRim.setColor(Color.argb(120, 255, 255, 255));
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            if (w <= 2f || h <= 2f) return;
            float cx = b.left + w * 0.5f;
            float cy = b.top + h * 0.5f;
            float r = Math.min(w, h) * 0.5f - 1.0f;

            if (mShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mShader.setFloatUniform("uCenter", cx, cy);
                mShader.setFloatUniform("uRadius", r);
                canvas.drawCircle(cx, cy, r, mPaint);
            } else {
                canvas.drawCircle(cx, cy, r, mPaint);
                canvas.drawCircle(cx, cy, r - 1f, mFallbackRim);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
            mFallbackRim.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            mPaint.setColorFilter(colorFilter);
            mFallbackRim.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static void applyCircleBg(View v) {
        if (v == null) return;
        Drawable cur = v.getBackground();
        if (!(cur instanceof CircleGlassDrawable)) {
            v.setBackground(new CircleGlassDrawable());
        }
    }

    private static void applyToQuickToolView(Object qtv) {
        if (qtv == null) return;
        try {
            Object left = XposedHelpers.getObjectField(qtv, "leftShortcut");
            if (left instanceof View) applyCircleBg((View) left);
        } catch (Throwable ignored) {}
        try {
            Object right = XposedHelpers.getObjectField(qtv, "rightShortcut");
            if (right instanceof View) applyCircleBg((View) right);
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": loaded in " + lpparam.processName);

        // 1. Hook QuickToolView background & icon updates
        try {
            Class<?> qtvCls = XposedHelpers.findClass(
                    "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);

            String[] methods = {
                    "updateShortcutBackground",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateIconByInfo",
                    "onVisibilityAggregated"
            };
            for (String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyToQuickToolView(param.thisObject);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": QuickToolView hook err: " + t);
        }

        // 2. Direct backup on ShortcutIcon.onLayout so circle bg is always attached
        try {
            Class<?> iconCls = XposedHelpers.findClass(
                    "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
            XposedBridge.hookAllMethods(iconCls, "onLayout", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View) {
                        applyCircleBg((View) param.thisObject);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ShortcutIcon hook err: " + t);
        }
    }
}
