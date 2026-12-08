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
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private static final float ICON_PADDING_DP = 9f;

    // 42dp circular glass tinted with live widget/clock adaptive color + specular rim
    private static final String AGSL_WIDGET_CIRCLE_GLASS =
            "uniform float2 uCenter;\n" +
            "uniform float uRadius;\n" +
            "uniform float uStrokePx;\n" +
            "uniform float4 uTint;\n" +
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
            "    float fillAlpha = uTint.a * inside;\n" +
            "    half3 fillRgb = half3(uTint.rgb) * half(fillAlpha);\n" +
            "\n" +
            "    float edgeT = clamp(1.0 + d / max(uRadius * 0.42, 1.0), 0.0, 1.0);\n" +
            "    float bevel = pow(edgeT, 2.4) * inside;\n" +
            "    float2 diagDir = normalize(float2(-0.70, -0.71));\n" +
            "    float ndl = dot(n, diagDir);\n" +
            "    float dirLight = pow(max(clamp(ndl, 0.0, 1.0), clamp(-ndl, 0.0, 1.0) * 0.65), 1.8);\n" +
            "    float bevelAlpha = bevel * dirLight * 0.16;\n" +
            "\n" +
            "    float rimMask = smoothstep(-(uStrokePx + 1.2), -0.3, d) * inside;\n" +
            "    float rimAlpha = rimMask * (0.28 + 0.24 * dirLight);\n" +
            "\n" +
            "    float totalAlpha = clamp(fillAlpha + bevelAlpha + rimAlpha, 0.0, 0.68);\n" +
            "    half3 finalRgb = clamp(fillRgb + half3(1.0, 1.0, 1.0) * half(bevelAlpha + rimAlpha), half3(0.0), half3(1.0));\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> SHORTCUT_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final class CapturedCall {
        final Object receiver;
        final Method method;
        final Object[] args;
        final int viewArgIdx;

        CapturedCall(Object receiver, Method method, Object[] args, int viewArgIdx) {
            this.receiver = receiver;
            this.method = method;
            this.args = args;
            this.viewArgIdx = viewArgIdx;
        }
    }

    private static final Map<String, CapturedCall> LATEST_WIDGET_CALLS =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private static volatile Class<?> sDelegatorCls = null;
    private static volatile Object sDelegatorInstance = null;
    private static volatile int sCapturedWidgetColor = Color.argb(46, 255, 255, 255);
    private static final ThreadLocal<Boolean> sReplaying = ThreadLocal.withInitial(() -> false);

    private static int dpToPx(View v, float dp) {
        return Math.round(dp * v.getResources().getDisplayMetrics().density);
    }

    private static final ViewOutlineProvider CIRCLE_42DP_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            int size = Math.min(w, h);
            int left = (w - size) / 2;
            int top = (h - size) / 2;
            outline.setOval(left, top, left + size, top + size);
        }
    };

    private static final class CircleGlassDrawable extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFallbackRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mStrokePx;
        private RuntimeShader mShader;

        CircleGlassDrawable(float density) {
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
                mFallbackRim.setStyle(Paint.Style.STROKE);
                mFallbackRim.setStrokeWidth(mStrokePx);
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
            float r = Math.min(w, h) * 0.5f - 0.5f;
            if (r <= 2f) return;

            int c = sCapturedWidgetColor;
            float cr = Color.red(c) / 255f;
            float cg = Color.green(c) / 255f;
            float cb = Color.blue(c) / 255f;
            float ca = Math.max(0.16f, Math.min(0.32f, Color.alpha(c) / 255f));

            if (mShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mShader.setFloatUniform("uCenter", cx, cy);
                mShader.setFloatUniform("uRadius", r);
                mShader.setFloatUniform("uStrokePx", mStrokePx);
                mShader.setFloatUniform("uTint", cr, cg, cb, ca);
                canvas.drawCircle(cx, cy, r, mPaint);
            } else {
                mPaint.setColor(Color.argb(Math.round(ca * 255f), Color.red(c), Color.green(c), Color.blue(c)));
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

    private static void applyNativeCornerRadius(View v) {
        if (v == null || sDelegatorCls == null) return;
        float radiusPx = dpToPx(v, CIRCLE_DP) * 0.5f;
        try {
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialCornerRadius".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, v, radiusPx);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void setupShortcutGeometry(View v) {
        if (v == null) return;
        float density = v.getResources().getDisplayMetrics().density;
        int targetPx = Math.round(CIRCLE_DP * density);
        int padPx = Math.round(ICON_PADDING_DP * density);

        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && (lp.width != targetPx || lp.height != targetPx)) {
            lp.width = targetPx;
            lp.height = targetPx;
            v.setLayoutParams(lp);
        }

        if (v.getPaddingLeft() != padPx || v.getPaddingTop() != padPx
                || v.getPaddingRight() != padPx || v.getPaddingBottom() != padPx) {
            v.setPadding(padPx, padPx, padPx, padPx);
        }

        if (v instanceof ImageView) {
            ((ImageView) v).setScaleType(ImageView.ScaleType.FIT_CENTER);
        }

        if (!(v.getBackground() instanceof CircleGlassDrawable)) {
            v.setBackground(new CircleGlassDrawable(density));
            v.setWillNotDraw(false);
        }

        v.setOutlineProvider(CIRCLE_42DP_OUTLINE);
        v.setClipToOutline(true);
        v.invalidateOutline();
        v.invalidate();
    }

    private static void replayCallOnView(CapturedCall call, View v) {
        if (call == null || v == null) return;
        if (Boolean.TRUE.equals(sReplaying.get())) return;
        sReplaying.set(true);
        try {
            Object[] cloned = call.args.clone();
            cloned[call.viewArgIdx] = v;
            call.method.setAccessible(true);
            call.method.invoke(call.receiver, cloned);
            applyNativeCornerRadius(v);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": replay " + call.method.getName() + " err: " + t);
        } finally {
            sReplaying.set(false);
        }
    }

    private static void replayAllOnView(View v) {
        if (v == null) return;
        setupShortcutGeometry(v);
        List<CapturedCall> calls;
        synchronized (LATEST_WIDGET_CALLS) {
            calls = new ArrayList<>(LATEST_WIDGET_CALLS.values());
        }
        for (CapturedCall c : calls) {
            replayCallOnView(c, v);
        }
    }

    private static void registerShortcutView(View v, String source) {
        if (v == null) return;
        boolean added = SHORTCUT_VIEWS.add(v);
        if (added) {
            XposedBridge.log(TAG + ": registered shortcut view via " + source);
        }
        replayAllOnView(v);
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

    private static void registerFromQuickToolView(Object qtv, String source) {
        if (qtv == null) return;
        Class<?> cls = qtv.getClass();
        String[] fields = {"leftShortcut", "rightShortcut"};
        for (String fn : fields) {
            try {
                Field f = findFieldUp(cls, fn);
                if (f != null) {
                    Object obj = f.get(qtv);
                    if (obj instanceof View) {
                        registerShortcutView((View) obj, source + "." + fn);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void extractColorFromArgs(Object[] args) {
        if (args == null) return;
        for (Object arg : args) {
            if (arg == null) continue;
            try {
                Method m = arg.getClass().getMethod("getTargetColor");
                Object res = m.invoke(arg);
                if (res instanceof Integer && ((Integer) res) != 0) {
                    sCapturedWidgetColor = (Integer) res;
                    return;
                }
            } catch (Throwable ignored) {}
            try {
                Method m = arg.getClass().getMethod("getBgColor");
                Object res = m.invoke(arg);
                if (res instanceof Integer && ((Integer) res) != 0) {
                    sCapturedWidgetColor = (Integer) res;
                    return;
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void hookDelegator(ClassLoader cl, String tag) {
        Class<?> delCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl);
        if (delCls == null) return;

        sDelegatorCls = delCls;
        XposedBridge.log(TAG + ": hooking VivoMaterialBlurDelegator in " + tag);

        String[] methodsToMirror = {
                "setMaterialInLockscreenScenario",
                "updateWidgetBlurCustomized",
                "setLiquidGlassEffect",
                "setLiquidGlassRimLight",
                "setLiquidGlassRimLightIfNeeded"
        };

        for (final String mName : methodsToMirror) {
            try {
                XposedBridge.hookAllMethods(delCls, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sReplaying.get())) return;
                        if (param.args == null || param.args.length == 0) return;

                        extractColorFromArgs(param.args);

                        int viewIdx = -1;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof View) {
                                viewIdx = i;
                                break;
                            }
                        }
                        if (viewIdx < 0) return;

                        View srcView = (View) param.args[viewIdx];
                        if (SHORTCUT_VIEWS.contains(srcView)) return;

                        if (param.thisObject != null) {
                            sDelegatorInstance = param.thisObject;
                        }

                        Member mem = param.method;
                        if (!(mem instanceof Method)) return;

                        CapturedCall call = new CapturedCall(
                                param.thisObject, (Method) mem, param.args.clone(), viewIdx);
                        LATEST_WIDGET_CALLS.put(mName, call);

                        List<View> targets;
                        synchronized (SHORTCUT_VIEWS) {
                            targets = new ArrayList<>(SHORTCUT_VIEWS);
                        }
                        for (View target : targets) {
                            setupShortcutGeometry(target);
                            replayCallOnView(call, target);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void patchPluginClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        hookDelegator(cl, tag);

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
                            registerFromQuickToolView(param.thisObject, m);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            try {
                XposedBridge.hookAllMethods(iconCls, "onLayout", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            registerShortcutView((View) param.thisObject, "ShortcutIcon.onLayout");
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
