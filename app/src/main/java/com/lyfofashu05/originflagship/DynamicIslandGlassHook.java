package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";

    // kyant0-inspired Liquid Glass AGSL shader (analytical SDF: Fresnel rim + optical dome sheen, zero tint)
    private static final String AGSL_LIQUID_GLASS =
            "uniform float4 uRect;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = min(halfSize.x, halfSize.y);\n" +
            "    float2 q = abs(fragCoord - center) - (halfSize - float2(r));\n" +
            "    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    // 1. Optical lens Fresnel rim (brighter near glass curvature edge)\n" +
            "    float edgeDist = clamp(-d / max(r * 0.42, 1.0), 0.0, 1.0);\n" +
            "    float fresnel = pow(1.0 - edgeDist, 2.4);\n" +
            "\n" +
            "    // 2. Directional specular highlight (top-left key light + subtle bottom bounce)\n" +
            "    float topLeft = smoothstep(0.75, 0.0, uv.x * 0.45 + uv.y * 0.85);\n" +
            "    float bottomBounce = smoothstep(0.72, 1.0, uv.y) * smoothstep(0.25, 0.85, uv.x);\n" +
            "\n" +
            "    // 3. Crisp inner specular bezel (1.5px optical catchlight)\n" +
            "    float catchlight = smoothstep(-2.8, -0.4, d) * smoothstep(0.4, -0.4, d) * (0.35 + 0.65 * topLeft);\n" +
            "\n" +
            "    // 4. Combine into ultra-clean neutral liquid glass (no heavy milky fog)\n" +
            "    float bodyAlpha = 0.08 + topLeft * 0.09 + bottomBounce * 0.04;\n" +
            "    float rimAlpha = fresnel * (0.14 + topLeft * 0.14) + catchlight * 0.24;\n" +
            "    float alpha = clamp(bodyAlpha + rimAlpha, 0.0, 0.44);\n" +
            "\n" +
            "    half3 rgb = half3(1.0, 1.0, 1.0) * half(alpha);\n" +
            "    return half4(rgb, half(alpha));\n" +
            "}\n";

    // Unmult shader: strips black background cleanly (alpha = max RGB), keeping 100% stock orange/yellow rim
    private static final String AGSL_UNMULT_BLACK =
            "uniform shader uContent;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    half4 c = uContent.eval(fragCoord);\n" +
            "    half lum = max(c.r, max(c.g, c.b));\n" +
            "    half clean = smoothstep(half(0.02), half(0.08), lum);\n" +
            "    half3 rgb = c.rgb * clean;\n" +
            "    half a = max(rgb.r, max(rgb.g, rgb.b));\n" +
            "    return half4(rgb, a);\n" +
            "}\n";

    private static RuntimeShader sShader;
    private static RenderEffect sUnmultEffect;
    private static Field sShadowPaintField;
    private static Field sExpandedContentField;
    private static Field sSmallEffectLightField;

    // Caches to eliminate per-frame allocations, RenderEffect churn, and view-tree walks
    private static final Set<View> sUnmultApplied =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static int sLastStrippedChildHash = 0;
    private static long sLastStripTimeMs = 0L;

    private static final ThreadLocal<Integer> sDrawDepth = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Paint> sCurrentShadowPaint = new ThreadLocal<>();
    private static final ThreadLocal<RectF> sTmpRect = ThreadLocal.withInitial(RectF::new);

    private static RuntimeShader getShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sShader == null) {
            try {
                sShader = new RuntimeShader(AGSL_LIQUID_GLASS);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sShader;
    }

    private static RenderEffect getUnmultEffect() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sUnmultEffect == null) {
            try {
                RuntimeShader us = new RuntimeShader(AGSL_UNMULT_BLACK);
                sUnmultEffect = RenderEffect.createRuntimeShaderEffect(us, "uContent");
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": Unmult AGSL err: " + t);
            }
        }
        return sUnmultEffect;
    }

    private static void applyUnmultOnce(Object animator) {
        if (animator == null || sSmallEffectLightField == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        try {
            Object obj = sSmallEffectLightField.get(animator);
            if (obj instanceof View) {
                View v = (View) obj;
                if (sUnmultApplied.add(v)) {
                    RenderEffect eff = getUnmultEffect();
                    if (eff != null) {
                        v.setRenderEffect(eff);
                    }
                }
            }
        } catch (Throwable ignored) {}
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

    private static Method findMethodUp(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static boolean shouldInjectPaint(Paint p) {
        if (p == null) return false;
        if (p.getStyle() == Paint.Style.STROKE) return false; // Preserve stock rims
        if (p == sCurrentShadowPaint.get()) return false;     // Preserve stock shadow
        return true;
    }

    private static void injectBefore(XC_MethodHook.MethodHookParam param, Paint p, float l, float t, float r, float b) {
        if (!shouldInjectPaint(p)) return;
        RuntimeShader shader = getShader();
        if (shader == null) return;
        if (r <= l || b <= t) return;

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setFloatUniform("uRect", l, t, r, b);
        p.setShader(shader);
        p.setColor(Color.WHITE);
        p.setAlpha(255);
    }

    private static void restoreAfter(XC_MethodHook.MethodHookParam param) {
        Object pObj = param.getObjectExtra("agsl_paint");
        if (!(pObj instanceof Paint)) return;
        Paint p = (Paint) pObj;
        p.setShader((Shader) param.getObjectExtra("agsl_shader"));
        Object cObj = param.getObjectExtra("agsl_color");
        if (cObj instanceof Integer) p.setColor((Integer) cObj);
        Object aObj = param.getObjectExtra("agsl_alpha");
        if (aObj instanceof Integer) p.setAlpha((Integer) aObj);
    }

    // Throttled deep-strip of full-bleed opaque backgrounds inside expanded cards (fixes Music Widget with zero frame lag)
    private static void maybeStripExpandedBg(Object animator) {
        if (sExpandedContentField == null || animator == null) return;
        try {
            Object exp = sExpandedContentField.get(animator);
            if (!(exp instanceof ViewGroup)) return;
            ViewGroup vg = (ViewGroup) exp;
            if (vg.getVisibility() != View.VISIBLE || vg.getChildCount() == 0) return;

            View firstChild = vg.getChildAt(0);
            int hash = System.identityHashCode(firstChild) ^ (vg.getWidth() << 16) ^ vg.getHeight();
            long now = android.os.SystemClock.uptimeMillis();
            if (hash == sLastStrippedChildHash && (now - sLastStripTimeMs) < 400L) {
                return;
            }
            sLastStrippedChildHash = hash;
            sLastStripTimeMs = now;
            stripFullBleedCardBg(vg, vg.getWidth(), vg.getHeight(), 0);
        } catch (Throwable ignored) {}
    }

    private static void stripFullBleedCardBg(View v, int rootW, int rootH, int depth) {
        if (v == null || depth > 6) return;
        int w = v.getWidth();
        int h = v.getHeight();
        boolean isFullBleed = (rootW > 0 && rootH > 0 && w >= rootW * 0.80f && h >= rootH * 0.80f);

        if (isFullBleed || depth <= 2) {
            if (v.getBackground() != null) {
                v.setBackground(null);
            }
            if (isFullBleed && v instanceof ImageView) {
                if (v.getAlpha() > 0f) {
                    v.setAlpha(0f);
                }
            }
        }

        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                stripFullBleedCardBg(vg.getChildAt(i), rootW, rootH, depth + 1);
            }
        }
    }

    private static void hookCanvasClass(Class<?> canvasCls) {
        if (canvasCls == null) return;

        try {
            XposedHelpers.findAndHookMethod(canvasCls, "drawPath", Path.class, Paint.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sDrawDepth.get() <= 0) return;
                    Path path = (Path) param.args[0];
                    Paint paint = (Paint) param.args[1];
                    if (path == null || !shouldInjectPaint(paint)) return;
                    RectF rf = sTmpRect.get();
                    path.computeBounds(rf, true);
                    injectBefore(param, paint, rf.left, rf.top, rf.right, rf.bottom);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    restoreAfter(param);
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(
                    canvasCls, "drawRoundRect",
                    RectF.class, float.class, float.class, Paint.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (sDrawDepth.get() <= 0) return;
                            RectF rf = (RectF) param.args[0];
                            Paint paint = (Paint) param.args[3];
                            if (rf == null || !shouldInjectPaint(paint)) return;
                            injectBefore(param, paint, rf.left, rf.top, rf.right, rf.bottom);
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            restoreAfter(param);
                        }
                    });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(
                    canvasCls, "drawRoundRect",
                    float.class, float.class, float.class, float.class, float.class, float.class, Paint.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (sDrawDepth.get() <= 0) return;
                            Paint paint = (Paint) param.args[6];
                            if (!shouldInjectPaint(paint)) return;
                            injectBefore(param, paint,
                                    (Float) param.args[0], (Float) param.args[1],
                                    (Float) param.args[2], (Float) param.args[3]);
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            restoreAfter(param);
                        }
                    });
        } catch (Throwable ignored) {}
    }

    private static void forceEnableIslandBlurFlags(ClassLoader cl) {
        try {
            Class<?> configs = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimConfigsCommon", cl);
            try { XposedHelpers.setStaticBooleanField(configs, "SUPPORT_REAL_TIME_BLUR", true); } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticBooleanField(configs, "DEBUG_ENABLE_ISLAND_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            try { XposedHelpers.setStaticBooleanField(animCls, "DEBUG_USE_G2_CORNER_FOR_BLUR", true); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}

        try {
            Class<?> utils = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimationConfigUtils", cl);
            XposedBridge.hookAllMethods(utils, "isRealtimeBlurSwitchEnable", XC_MethodReplacement.returnConstant(true));
            XposedBridge.hookAllMethods(utils, "isSupportRealtimeBlurSwitch", XC_MethodReplacement.returnConstant(true));
            XposedBridge.hookAllMethods(utils, "supportRealtimeBlurSwitch", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}

        try {
            Class<?> container = XposedHelpers.findClass("com.vivo.island.view.DynamicCapsuleContainer", cl);
            XposedBridge.hookAllMethods(container, "needUseBlurScene", XC_MethodReplacement.returnConstant(true));
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": kyant0-style fast Liquid Glass loaded in " + lpparam.processName);

        forceEnableIslandBlurFlags(cl);

        // 1. Crisp, fast backdrop blur (0.22f instead of heavy 0.45f) with ZERO black mask
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null) return;
                    if (!param.thisObject.getClass().getName().contains("DynamicCapsuleContainer")) return;
                    if (param.args.length >= 4) {
                        if (param.args[0] instanceof Float) param.args[0] = 0.22f; // crisp liquid glass blur, low GPU cost
                        if (param.args[3] instanceof Float) param.args[3] = 0.0f;  // remove 0.9f black mask
                    }
                    if (param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 2. ContainerAnimatorCommon: promote blur WITHOUT resetting mBlurVisible (avoids per-frame rebake lag)
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            sShadowPaintField = findFieldUp(animCls, "mShadowPaint");
            sExpandedContentField = findFieldUp(animCls, "mCapContentExpanded");
            sSmallEffectLightField = findFieldUp(animCls, "smallEffectLightView");

            Method uba = findMethodUp(animCls, "updateBlurAppearance", boolean.class);
            if (uba != null) {
                XposedBridge.hookMethod(uba, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args.length > 0 && param.args[0] instanceof Boolean && !((Boolean) param.args[0])) {
                            param.args[0] = true;
                        }
                    }
                });
            }

            XposedBridge.hookAllMethods(animCls, "updateEffectLight", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    applyUnmultOnce(param.thisObject);
                }
            });

            XposedBridge.hookAllMethods(animCls, "drawBounds", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    sDrawDepth.set(sDrawDepth.get() + 1);
                    applyUnmultOnce(param.thisObject);
                    maybeStripExpandedBg(param.thisObject);

                    if (sShadowPaintField != null && param.thisObject != null) {
                        try {
                            Object sp = sShadowPaintField.get(param.thisObject);
                            if (sp instanceof Paint) sCurrentShadowPaint.set((Paint) sp);
                        } catch (Throwable ignored) {}
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    int d = sDrawDepth.get() - 1;
                    sDrawDepth.set(Math.max(0, d));
                    if (d <= 0) sCurrentShadowPaint.remove();
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon err: " + t);
        }

        // 3. Scope guard on SuperX capsule views & CapsuleContentView
        String[] capsuleViews = {
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleBaseView",
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleLinearLayout",
                "com.vivo.systemuiplugin.superx.statusbar.ProgressCapsule",
                "com.vivo.island.view.CapsuleContentView"
        };
        for (String clsName : capsuleViews) {
            try {
                Class<?> vCls = XposedHelpers.findClass(clsName, cl);
                XposedBridge.hookAllMethods(vCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        sDrawDepth.set(sDrawDepth.get() + 1);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        sDrawDepth.set(Math.max(0, sDrawDepth.get() - 1));
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. Hook BaseRecordingCanvas (HW-accelerated) + Canvas
        try {
            hookCanvasClass(Class.forName("android.graphics.BaseRecordingCanvas"));
        } catch (Throwable ignored) {}
        hookCanvasClass(Canvas.class);
    }
}
