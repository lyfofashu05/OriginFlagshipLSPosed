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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenShortcutCircleHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutCircle";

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
            "    // Subtle dark-glass fill so icon pops cleanly\n" +
            "    float fillAlpha = 0.24 * inside;\n" +
            "    half3 fillRgb = half3(0.06, 0.07, 0.10) * half(fillAlpha);\n" +
            "\n" +
            "    // Smooth directional bevel near outer edge\n" +
            "    float edgeT = clamp(1.0 + d / max(uRadius * 0.38, 1.0), 0.0, 1.0);\n" +
            "    float bevel = pow(edgeT, 2.5) * inside;\n" +
            "    float2 diagDir = normalize(float2(-0.72, -0.69));\n" +
            "    float ndl = dot(n, diagDir);\n" +
            "    float dirFade = pow(max(clamp(ndl, 0.0, 1.0), clamp(-ndl, 0.0, 1.0) * 0.72), 2.0);\n" +
            "    float bevelAlpha = bevel * dirFade * 0.26;\n" +
            "\n" +
            "    // Softly feathered 2-diagonal-corner rim (TL & BR)\n" +
            "    float diagCorner = pow(clamp(max(n.x * n.y, 0.0) * 2.0, 0.0, 1.0), 2.2);\n" +
            "    float softRim = pow(smoothstep(-3.8, -0.2, d), 1.8) * inside;\n" +
            "    float rimAlpha = softRim * (0.08 + diagCorner * 0.36);\n" +
            "\n" +
            "    float totalAlpha = clamp(fillAlpha + bevelAlpha + rimAlpha, 0.0, 0.64);\n" +
            "    half3 finalRgb = clamp(fillRgb + half3(1.0, 1.0, 1.0) * half(bevelAlpha + rimAlpha), half3(0.0), half3(1.0));\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> STYLED_VIEWS =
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
                    mPaint.setColor(Color.WHITE);
                } catch (Throwable ignored) {}
            }
            if (mShader == null) {
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(Color.argb(72, 16, 18, 24));
                mFallbackRim.setStyle(Paint.Style.STROKE);
                mFallbackRim.setStrokeWidth(2.4f);
                mFallbackRim.setColor(Color.argb(135, 255, 255, 255));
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

    private static void applyNativeBlurSafe(View v) {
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
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyCircleBg(View v, String source) {
        if (v == null) return;
        Drawable cur = v.getBackground();
        if (!(cur instanceof CircleGlassDrawable)) {
            v.setBackground(new CircleGlassDrawable());
            v.setWillNotDraw(false);
        }
        if (STYLED_VIEWS.add(v)) {
            v.setOutlineProvider(CIRCLE_OUTLINE);
            v.setClipToOutline(true);
            applyNativeBlurSafe(v);
            XposedBridge.log(TAG + ": applied circle bg via " + source + " to " + v.getClass().getSimpleName()
                    + " (" + v.getWidth() + "x" + v.getHeight() + ")");
        }
    }

    private static Field findFieldUp(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static void applyToQuickToolView(Object qtv, String source) {
        if (qtv == null) return;
        Class<?> cls = qtv.getClass();
        String[] fields = {"leftShortcut", "rightShortcut"};
        for (String fn : fields) {
            try {
                Field f = findFieldUp(cls, fn);
                if (f != null) {
                    Object obj = f.get(qtv);
                    if (obj instanceof View) {
                        applyCircleBg((View) obj, source + "." + fn);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void patchPluginClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls != null) {
            XposedBridge.log(TAG + ": found QuickToolView in " + tag);
            String[] methods = {
                    "onFinishInflate",
                    "onLayout",
                    "updateShortcutBackground",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateIconByInfo",
                    "onVisibilityAggregated"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyToQuickToolView(param.thisObject, m);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            XposedBridge.log(TAG + ": found ShortcutIcon in " + tag);
            try {
                XposedBridge.hookAllMethods(iconCls, "onLayout", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            applyCircleBg((View) param.thisObject, "ShortcutIcon.onLayout");
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!"com.android.systemui".equals(pkg) && !"com.vivo.systemuiplugin".equals(pkg)) return;

        XposedBridge.log(TAG + ": init in " + pkg + " (" + lpparam.processName + ")");

        // Try current ClassLoader immediately
        patchPluginClassLoader(lpparam.classLoader, pkg);

        // In com.android.systemui, SystemUIPlugin.apk is loaded dynamically via PathClassLoader/DexClassLoader
        if ("com.android.systemui".equals(pkg)) {
            XC_MethodHook clHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ClassLoader) {
                        patchPluginClassLoader((ClassLoader) param.thisObject, "dynamicCL");
                    }
                }
            };
            try {
                XposedBridge.hookAllConstructors(PathClassLoader.class, clHook);
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllConstructors(DexClassLoader.class, clHook);
            } catch (Throwable ignored) {}
        }
    }
}
