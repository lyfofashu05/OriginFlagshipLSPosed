package com.lyfofashu05.originflagship;

import android.content.res.Configuration;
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
import java.util.Map;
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

    // Soft feathered 2-diagonal-corner shimmer + chromatic refraction + subtle smoke ONLY on light bg
    private static final String AGSL_LIQUID_GLASS =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDarkBg;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - (b - float2(r));\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 center = (uRect.xy + uRect.zw) * 0.5;\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));\n" +
            "    float2 p = fragCoord - center;\n" +
            "    float d = sdRoundBox(p, halfSize, r);\n" +
            "\n" +
            "    float inside = smoothstep(0.5, -0.5, d);\n" +
            "    if (inside <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    float eps = 1.0;\n" +
            "    float2 n2 = normalize(float2(\n" +
            "        sdRoundBox(p + float2(eps, 0.0), halfSize, r) - sdRoundBox(p - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(p + float2(0.0, eps), halfSize, r) - sdRoundBox(p - float2(0.0, eps), halfSize, r)\n" +
            "    ) + float2(0.0001));\n" +
            "\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "    float lightMode = 1.0 - darkMode;\n" +
            "\n" +
            "    // Subtle neutral smoke ONLY on light bg so the pill stands out cleanly\n" +
            "    float smokeAlpha = lightMode * 0.16 * inside;\n" +
            "    half3 smokeRgb = half3(0.08, 0.09, 0.11) * half(smokeAlpha);\n" +
            "\n" +
            "    // Smooth diagonal-only mask (TL & BR corners -> smoothly fades to 0.0 along straight edges)\n" +
            "    float diagCorner = pow(clamp(max(n2.x * n2.y, 0.0) * 2.0, 0.0, 1.0), 2.4);\n" +
            "\n" +
            "    // 1. Directional curved bevel refraction (ZERO uniform white floor on straight edges)\n" +
            "    float bevelW = min(26.0, r * 0.78);\n" +
            "    float edgeT = clamp(1.0 + d / bevelW, 0.0, 1.0);\n" +
            "    float smoothBevel = pow(edgeT, 2.6) * inside;\n" +
            "\n" +
            "    float2 diagDir = normalize(float2(-0.72, -0.69));\n" +
            "    float ndl = dot(n2, diagDir);\n" +
            "    float dirFade = pow(max(clamp(ndl, 0.0, 1.0), clamp(-ndl, 0.0, 1.0) * 0.72), 2.2);\n" +
            "    float bevelAlpha = smoothBevel * dirFade * mix(0.18, 0.24, darkMode);\n" +
            "\n" +
            "    // Subtle chromatic dispersion along the directional bevel\n" +
            "    float prism = smoothBevel * dirFade * mix(0.45, 0.55, darkMode);\n" +
            "    float shift = clamp(n2.x * 0.75 + n2.y * 0.45, -1.0, 1.0);\n" +
            "    half3 refractRgb = half3(\n" +
            "        1.0 + prism * max(-shift, 0.0),\n" +
            "        1.0 + prism * (1.0 - abs(shift)) * 0.25,\n" +
            "        1.0 + prism * max(shift, 0.0) * 1.15\n" +
            "    );\n" +
            "\n" +
            "    // 2. Softly feathered 2-corner shimmer (no hard line, smooth gradual fade-out)\n" +
            "    float softRim = pow(smoothstep(-4.5, -0.2, d), 1.8) * inside;\n" +
            "    float rimAlpha = softRim * diagCorner * mix(0.24, 0.30, darkMode);\n" +
            "\n" +
            "    float totalAlpha = clamp(smokeAlpha + bevelAlpha + rimAlpha, 0.0, 0.52);\n" +
            "    half3 finalRgb = clamp(smokeRgb + refractRgb * half(bevelAlpha) + half3(1.0, 1.0, 1.0) * half(rimAlpha), half3(0.0), half3(1.0));\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
            "}\n";

    // Smart onSurface shader for Light BG: darkens white/monochrome text & icons to #1A1C1E while keeping colored icons intact
    private static final String AGSL_LIGHT_BG_ON_SURFACE =
            "uniform shader uContent;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    half4 c = uContent.eval(fragCoord);\n" +
            "    if (c.a <= half(0.01)) return c;\n" +
            "    half3 rgb = c.rgb / max(c.a, half(0.001));\n" +
            "    half maxC = max(rgb.r, max(rgb.g, rgb.b));\n" +
            "    half minC = min(rgb.r, min(rgb.g, rgb.b));\n" +
            "    half sat = maxC - minC;\n" +
            "\n" +
            "    half isAchromatic = half(1.0) - smoothstep(half(0.08), half(0.24), sat);\n" +
            "    half isBright = smoothstep(half(0.42), half(0.72), maxC);\n" +
            "    half darkenMask = isAchromatic * isBright;\n" +
            "\n" +
            "    half3 onSurfaceDark = half3(0.10, 0.11, 0.13);\n" +
            "    half3 outRgb = mix(rgb, onSurfaceDark, darkenMask);\n" +
            "    return half4(outRgb * c.a, c.a);\n" +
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
    private static RenderEffect sOnSurfaceDarkEffect;
    private static Field sShadowPaintField;
    private static Field sStrokePaintField;
    private static Field sExpandedContentField;
    private static Field sCollapsedContentField;
    private static Field sSmallEffectLightField;
    private static Field sExpandedRadiusField;
    private static Field sContainerField;

    private static volatile float sDarkBgFactor = 1.0f;
    private static volatile boolean sHasDarkCallback = false;
    private static volatile float sCurrentCapsuleRadius = -1f;

    private static final Set<View> sUnmultApplied =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<View, Boolean> sOnSurfaceState =
            Collections.synchronizedMap(new WeakHashMap<>());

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

    private static RenderEffect getOnSurfaceDarkEffect() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sOnSurfaceDarkEffect == null) {
            try {
                RuntimeShader os = new RuntimeShader(AGSL_LIGHT_BG_ON_SURFACE);
                sOnSurfaceDarkEffect = RenderEffect.createRuntimeShaderEffect(os, "uContent");
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": OnSurface AGSL err: " + t);
            }
        }
        return sOnSurfaceDarkEffect;
    }

    private static void syncFallbackThemeFromView(View v) {
        if (sHasDarkCallback || v == null) return;
        try {
            int uiMode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            sDarkBgFactor = (uiMode == Configuration.UI_MODE_NIGHT_YES) ? 1.0f : 0.0f;
        } catch (Throwable ignored) {}
    }

    private static void applyOnSurfaceToView(View v, boolean needDarkText) {
        if (v == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        Boolean prev = sOnSurfaceState.get(v);
        if (prev != null && prev == needDarkText) return;
        sOnSurfaceState.put(v, needDarkText);
        v.setRenderEffect(needDarkText ? getOnSurfaceDarkEffect() : null);
    }

    private static void updateContentOnSurface(Object animator) {
        if (animator == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (!sHasDarkCallback && sContainerField != null) {
            try {
                Object c = sContainerField.get(animator);
                if (c instanceof View) syncFallbackThemeFromView((View) c);
            } catch (Throwable ignored) {}
        }
        boolean needDarkText = (sDarkBgFactor < 0.5f);
        try {
            if (sExpandedContentField != null) {
                Object obj = sExpandedContentField.get(animator);
                if (obj instanceof View) applyOnSurfaceToView((View) obj, needDarkText);
            }
            if (sCollapsedContentField != null) {
                Object obj = sCollapsedContentField.get(animator);
                if (obj instanceof View) applyOnSurfaceToView((View) obj, needDarkText);
            }
        } catch (Throwable ignored) {}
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

    private static void updateCurrentRadius(Object animator) {
        if (animator == null) return;
        try {
            Object mainCap = XposedHelpers.callMethod(animator, "getMainCapsule");
            if (mainCap != null) {
                Object rad = XposedHelpers.callMethod(mainCap, "getDisplayRadius");
                if (rad instanceof Number && ((Number) rad).floatValue() > 0f) {
                    sCurrentCapsuleRadius = ((Number) rad).floatValue();
                    return;
                }
            }
        } catch (Throwable ignored) {}
        try {
            if (sExpandedRadiusField != null) {
                Object er = sExpandedRadiusField.get(animator);
                if (er instanceof Number && ((Number) er).floatValue() > 0f) {
                    sCurrentCapsuleRadius = ((Number) er).floatValue();
                }
            }
        } catch (Throwable ignored) {}
    }

    private static boolean shouldInjectPaint(Paint p) {
        if (p == null) return false;
        if (p.getStyle() == Paint.Style.STROKE) return false;
        if (p == sCurrentShadowPaint.get()) return false;
        return true;
    }

    private static void injectBefore(XC_MethodHook.MethodHookParam param, Paint p, float l, float t, float r, float b, float radius) {
        if (!shouldInjectPaint(p)) return;
        RuntimeShader shader = getShader();
        if (shader == null) return;
        if (r <= l || b <= t) return;

        float h = b - t;
        float effRadius = radius;
        if (effRadius <= 0f) {
            if (sCurrentCapsuleRadius > 0f) {
                effRadius = Math.min(sCurrentCapsuleRadius, h * 0.5f);
            } else {
                effRadius = (h > 160f) ? Math.min(h * 0.32f, 96f) : (h * 0.5f);
            }
        }

        param.setObjectExtra("agsl_paint", p);
        param.setObjectExtra("agsl_shader", p.getShader());
        param.setObjectExtra("agsl_color", p.getColor());
        param.setObjectExtra("agsl_alpha", p.getAlpha());

        shader.setFloatUniform("uRect", l, t, r, b);
        shader.setFloatUniform("uRadius", effRadius);
        shader.setFloatUniform("uDarkBg", sDarkBgFactor);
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

    private static void hookDarkChangedOn(Class<?> cls) {
        if (cls == null) return;
        try {
            XposedBridge.hookAllMethods(cls, "onDarkChanged", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    for (Object arg : param.args) {
                        if (arg instanceof Float) {
                            // darkIntensity > 0.5f => dark icons on LIGHT background
                            float intensity = (Float) arg;
                            sHasDarkCallback = true;
                            sDarkBgFactor = (intensity > 0.5f) ? 0.0f : 1.0f;
                            break;
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}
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
                    injectBefore(param, paint, rf.left, rf.top, rf.right, rf.bottom, -1f);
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
                            float rx = (Float) param.args[1];
                            Paint paint = (Paint) param.args[3];
                            if (rf == null || !shouldInjectPaint(paint)) return;
                            injectBefore(param, paint, rf.left, rf.top, rf.right, rf.bottom, rx);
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
                                    (Float) param.args[2], (Float) param.args[3],
                                    (Float) param.args[4]);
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
            hookDarkChangedOn(container);
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": light-bg dark text + subtle smoke + soft 2-corner liquid glass in " + lpparam.processName);

        forceEnableIslandBlurFlags(cl);

        // 1. Ultra-clear backdrop blur (0.06f) with ZERO milky white/black mask
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null) return;
                    if (!param.thisObject.getClass().getName().contains("DynamicCapsuleContainer")) return;
                    if (param.args.length >= 4) {
                        if (param.args[0] instanceof Float) param.args[0] = 0.06f;
                        if (param.args[3] instanceof Float) param.args[3] = 0.0f;
                    }
                    if (param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = 0.0f;
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 2. ContainerAnimatorCommon: dark text + subtle smoke on light bg
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            sShadowPaintField = findFieldUp(animCls, "mShadowPaint");
            sStrokePaintField = findFieldUp(animCls, "mStrokePaint");
            sExpandedContentField = findFieldUp(animCls, "mCapContentExpanded");
            sCollapsedContentField = findFieldUp(animCls, "mCapContentCollapsed");
            sSmallEffectLightField = findFieldUp(animCls, "smallEffectLightView");
            sExpandedRadiusField = findFieldUp(animCls, "mExpandedRadius");
            sContainerField = findFieldUp(animCls, "mContainer");

            hookDarkChangedOn(animCls);

            XposedBridge.hookAllMethods(animCls, "onRegionDarknessChanged", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length > 0 && param.args[0] instanceof Boolean) {
                        boolean isDarkRegion = (Boolean) param.args[0];
                        sHasDarkCallback = true;
                        sDarkBgFactor = isDarkRegion ? 1.0f : 0.0f;
                        updateContentOnSurface(param.thisObject);
                    }
                }
            });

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
                    updateCurrentRadius(param.thisObject);
                    applyUnmultOnce(param.thisObject);
                    maybeStripExpandedBg(param.thisObject);
                    updateContentOnSurface(param.thisObject);

                    if (sShadowPaintField != null && param.thisObject != null) {
                        try {
                            Object sp = sShadowPaintField.get(param.thisObject);
                            if (sp instanceof Paint) sCurrentShadowPaint.set((Paint) sp);
                        } catch (Throwable ignored) {}
                    }
                    if (sStrokePaintField != null && param.thisObject != null) {
                        try {
                            Object st = sStrokePaintField.get(param.thisObject);
                            if (st instanceof Paint) ((Paint) st).setAlpha(0);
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

        // 3. Scope guard + direct onSurface dark text on SuperX capsule views & CapsuleContentView
        String[] capsuleViews = {
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleBaseView",
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleLinearLayout",
                "com.vivo.systemuiplugin.superx.statusbar.ProgressCapsule",
                "com.vivo.island.view.CapsuleContentView"
        };
        for (String clsName : capsuleViews) {
            try {
                Class<?> vCls = XposedHelpers.findClass(clsName, cl);
                hookDarkChangedOn(vCls);
                XposedBridge.hookAllMethods(vCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        sDrawDepth.set(sDrawDepth.get() + 1);
                        if (param.thisObject instanceof View) {
                            View v = (View) param.thisObject;
                            syncFallbackThemeFromView(v);
                            applyOnSurfaceToView(v, sDarkBgFactor < 0.5f);
                        }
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
