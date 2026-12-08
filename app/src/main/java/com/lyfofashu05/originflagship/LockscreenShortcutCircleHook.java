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
import android.view.ViewGroup;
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
    private static final float CIRCLE_DP = 42f;

    // 1:1 Lockscreen Widget Liquid Glass shader: luminous frosted glass + crisp 1dp adaptive specular rim
    private static final String AGSL_WIDGET_CIRCLE_GLASS =
            "uniform float2 uCenter;\n" +
            "uniform float uRadius;\n" +
            "uniform float uStrokePx;\n" +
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
            "    // 1:1 widget luminous frosted glass body (lets native wallpaper blur & color shine through)\n" +
            "    float fillAlpha = 0.14 * inside;\n" +
            "    half3 fillRgb = half3(1.0, 1.0, 1.0) * half(fillAlpha);\n" +
            "\n" +
            "    // Subtle inner top-left to bottom-right light catch like the lockscreen widget pills\n" +
            "    float edgeT = clamp(1.0 + d / max(uRadius * 0.42, 1.0), 0.0, 1.0);\n" +
            "    float bevel = pow(edgeT, 2.4) * inside;\n" +
            "    float2 diagDir = normalize(float2(-0.70, -0.71));\n" +
            "    float ndl = dot(n, diagDir);\n" +
            "    float dirLight = pow(max(clamp(ndl, 0.0, 1.0), clamp(-ndl, 0.0, 1.0) * 0.65), 1.8);\n" +
            "    float bevelAlpha = bevel * dirLight * 0.16;\n" +
            "\n" +
            "    // Crisp 1dp glass border matching the widget pill outline\n" +
            "    float rimMask = smoothstep(-(uStrokePx + 1.2), -0.3, d) * inside;\n" +
            "    float rimBoost = 0.28 + 0.24 * dirLight;\n" +
            "    float rimAlpha = rimMask * rimBoost;\n" +
            "\n" +
            "    float totalAlpha = clamp(fillAlpha + bevelAlpha + rimAlpha, 0.0, 0.60);\n" +
            "    half3 finalRgb = half3(1.0, 1.0, 1.0) * half(totalAlpha);\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> STYLED_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static int dpToPx(View v, float dp) {
        return Math.round(dp * v.getResources().getDisplayMetrics().density);
    }

    // Exact 42dp centered circular outline so native backdrop blur clips to 42dp circle
    private static final ViewOutlineProvider CIRCLE_42DP_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            int targetPx = dpToPx(view, CIRCLE_DP);
            int size = Math.min(Math.min(w, h), targetPx);
            int left = (w - size) / 2;
            int top = (h - size) / 2;
            outline.setOval(left, top, left + size, top + size);
        }
    };

    private static final class CircleGlassDrawable extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFallbackRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mTargetPx;
        private final float mStrokePx;
        private RuntimeShader mShader;

        CircleGlassDrawable(float density) {
            mTargetPx = CIRCLE_DP * density;
            mStrokePx = Math.max(1.0f * density, 1.5f);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    mShader = new RuntimeShader(AGSL_WIDGET_CIRCLE_GLASS);
                    mPaint.setShader(mShader);
                    mPaint.setColor(Color.WHITE);
                } catch (Throwable ignored) {}
            }
            if (mShader == null) {
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(Color.argb(38, 255, 255, 255));
                mFallbackRim.setStyle(Paint.Style.STROKE);
                mFallbackRim.setStrokeWidth(mStrokePx);
                mFallbackRim.setColor(Color.argb(110, 255, 255, 255));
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
            float diameter = Math.min(Math.min(w, h), mTargetPx);
            float r = diameter * 0.5f - 0.5f;
            if (r <= 2f) return;

            if (mShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mShader.setFloatUniform("uCenter", cx, cy);
                mShader.setFloatUniform("uRadius", r);
                mShader.setFloatUniform("uStrokePx", mStrokePx);
                canvas.drawCircle(cx, cy, r, mPaint);
            } else {
                canvas.drawCircle(cx, cy, r, mPaint);
                canvas.drawCircle(cx, cy, r - mStrokePx * 0.5f, mFallbackRim);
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

    private static void applyWidgetNativeBlur(View v) {
        // 1. Vivo OriginOS native material blur (matching lockscreen widgets)
        try {
            for (Method m : View.class.getMethods()) {
                if ("setMaterialCustomized".equals(m.getName())) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length >= 4 && pts[0] == float.class) {
                        Object[] args = new Object[pts.length];
                        for (int i = 0; i < pts.length; i++) {
                            if (pts[i] == float.class) args[i] = (i == 0) ? 0.28f : 0.0f;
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

        // 2. Fallback Vivo blur APIs if present
        try {
            Method m = View.class.getMethod("setBlurMode", int.class);
            m.invoke(v, 2);
        } catch (Throwable ignored) {}
        try {
            Method m = View.class.getMethod("setBlurRadius", float.class);
            m.invoke(v, 60f);
        } catch (Throwable ignored) {}
        try {
            Method m = View.class.getMethod("setBlurCornerRadius", float.class);
            m.invoke(v, dpToPx(v, CIRCLE_DP) * 0.5f);
        } catch (Throwable ignored) {}
    }

    private static void applyCircleBg(View v, String source) {
        if (v == null) return;
        float density = v.getResources().getDisplayMetrics().density;

        // Ensure view is at least 42dp so the 42dp circle isn't cropped
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        int targetPx = Math.round(CIRCLE_DP * density);
        if (lp != null && lp.width > 0 && lp.height > 0 && (lp.width < targetPx || lp.height < targetPx)) {
            lp.width = Math.max(lp.width, targetPx);
            lp.height = Math.max(lp.height, targetPx);
            v.setLayoutParams(lp);
        }

        Drawable cur = v.getBackground();
        if (!(cur instanceof CircleGlassDrawable)) {
            v.setBackground(new CircleGlassDrawable(density));
            v.setWillNotDraw(false);
        }
        if (STYLED_VIEWS.add(v)) {
            v.setOutlineProvider(CIRCLE_42DP_OUTLINE);
            v.setClipToOutline(true);
            applyWidgetNativeBlur(v);
            v.invalidateOutline();
            XposedBridge.log(TAG + ": applied 42dp widget-glass circle via " + source);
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

        patchPluginClassLoader(lpparam.classLoader, pkg);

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
