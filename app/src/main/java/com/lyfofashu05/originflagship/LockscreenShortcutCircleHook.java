package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutCircle";

    // Crystal circular liquid glass rim on top of native backdrop blur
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
            "    // Minimal clear tint so native backdrop blur shines through\n" +
            "    float fillAlpha = 0.06 * inside;\n" +
            "    half3 fillRgb = half3(0.08, 0.09, 0.12) * half(fillAlpha);\n" +
            "\n" +
            "    // Smooth directional bevel near outer edge\n" +
            "    float edgeT = clamp(1.0 + d / max(uRadius * 0.38, 1.0), 0.0, 1.0);\n" +
            "    float bevel = pow(edgeT, 2.6) * inside;\n" +
            "    float2 diagDir = normalize(float2(-0.72, -0.69));\n" +
            "    float ndl = dot(n, diagDir);\n" +
            "    float dirFade = pow(max(clamp(ndl, 0.0, 1.0), clamp(-ndl, 0.0, 1.0) * 0.72), 2.0);\n" +
            "    float bevelAlpha = bevel * dirFade * 0.26;\n" +
            "\n" +
            "    // Softly feathered 2-diagonal-corner rim (TL & BR)\n" +
            "    float diagCorner = pow(clamp(max(n.x * n.y, 0.0) * 2.0, 0.0, 1.0), 2.2);\n" +
            "    float softRim = pow(smoothstep(-3.8, -0.2, d), 1.8) * inside;\n" +
            "    float rimAlpha = softRim * (0.06 + diagCorner * 0.34);\n" +
            "\n" +
            "    float totalAlpha = clamp(fillAlpha + bevelAlpha + rimAlpha, 0.0, 0.56);\n" +
            "    half3 finalRgb = clamp(fillRgb + half3(1.0, 1.0, 1.0) * half(bevelAlpha + rimAlpha), half3(0.0), half3(1.0));\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final Set<View> sBlurApplied =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final ViewOutlineProvider CIRCLE_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            int size = Math.min(w, h);
            if (size <= 0) return;
            int left = (w - size) / 2;
            int top = (h - size) / 2;
            outline.setOval(left, top, left + size, top + size);
        }
    };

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
                mPaint.setColor(Color.argb(32, 20, 22, 28));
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

    private static void applyNativeBackdropBlur(View v) {
        if (v == null || !sBlurApplied.add(v)) return;

        // Clip view to exact circle so Vivo native blur is circular
        v.setOutlineProvider(CIRCLE_OUTLINE);
        v.setClipToOutline(true);

        // Try Vivo native setBackdropBlur / setBlurRadius / setMaterialCustomized
        try {
            Method m = View.class.getMethod("setBackdropBlurRadius", int.class);
            m.invoke(v, 45);
            return;
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("setBlurMode", int.class);
            m.invoke(v, 2); // Vivo background blur mode
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("setBlurRadius", float.class);
            m.invoke(v, 45f);
        } catch (Throwable ignored) {}

        try {
            Method m = View.class.getMethod("setBlurCornerRadius", float.class);
            m.invoke(v, 999f);
        } catch (Throwable ignored) {}

        // Also try setMaterialCustomized if available on this OriginOS build
        try {
            for (Method m : View.class.getMethods()) {
                if ("setMaterialCustomized".equals(m.getName())) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length >= 4 && pts[0] == float.class) {
                        Object[] args = new Object[pts.length];
                        for (int i = 0; i < pts.length; i++) {
                            if (pts[i] == float.class) args[i] = (i == 0) ? 0.14f : 0.0f;
                            else if (pts[i] == int.class) args[i] = 0;
                            else if (pts[i] == boolean.class) args[i] = false;
                            else args[i] = null;
                        }
                        m.invoke(v, args);
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyCircleBg(View v) {
        if (v == null) return;
        Drawable cur = v.getBackground();
        if (!(cur instanceof CircleGlassDrawable)) {
            v.setBackground(new CircleGlassDrawable());
        }
        applyNativeBackdropBlur(v);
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
        XposedBridge.log(TAG + ": circular native blur + glass rim loaded in " + lpparam.processName);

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
