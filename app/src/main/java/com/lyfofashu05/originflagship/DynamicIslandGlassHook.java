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

    // Android 16-17 Liquid Glass Capsule & Expanded Island Shader:
    // Crystal-clear interior + steep TL/BR meniscus caustic + sharp-outer / soft-inner directional rim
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
            "    float inside = smoothstep(0.6, -0.6, d);\n" +
            "    if (inside <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    // Analytic SDF normal for curved meniscus & directional specular rim\n" +
            "    float eps = 1.0;\n" +
            "    float2 n2 = normalize(float2(\n" +
            "        sdRoundBox(p + float2(eps, 0.0), halfSize, r) - sdRoundBox(p - float2(eps, 0.0), halfSize, r),\n" +
            "        sdRoundBox(p + float2(0.0, eps), halfSize, r) - sdRoundBox(p - float2(0.0, eps), halfSize, r)\n" +
            "    ) + float2(0.0001));\n" +
            "\n" +
            "    float darkMode = clamp(uDarkBg, 0.0, 1.0);\n" +
            "    float lightMode = 1.0 - darkMode;\n" +
            "\n" +
            "    // Pure crystal interior (zero milky smoke / zero interior white shade)\n" +
            "    float baseGlassAlpha = mix(0.03, 0.05, darkMode) * inside;\n" +
            "    half3 baseGlassRgb = mix(half3(0.96, 0.98, 1.0), half3(0.08, 0.11, 0.17), darkMode) * half(baseGlassAlpha);\n" +
            "\n" +
            "    // Top-Left & Bottom-Right ONLY directional weights (fades to 0 along flat top/bottom edges)\n" +
            "    float2 tlDir = normalize(float2(-0.7071, -0.7071));\n" +
            "    float2 brDir = normalize(float2( 0.7071,  0.7071));\n" +
            "    float tlArc = pow(max(0.0, dot(n2, tlDir)), 3.2);\n" +
            "    float brArc = pow(max(0.0, dot(n2, brDir)), 3.8);\n" +
            "    float arcWeight = tlArc * 0.90 + brArc * 0.64;\n" +
            "\n" +
            "    // 1) Steep curved meniscus caustic along TL & BR bevels\n" +
            "    float bevelW = min(22.0, r * 0.75);\n" +
            "    float edgeT = clamp(1.0 + d / bevelW, 0.0, 1.0);\n" +
            "    float meniscusCaustic = pow(edgeT, 3.6) * inside;\n" +
            "    float causticAlpha = meniscusCaustic * arcWeight * mix(0.28, 0.36, darkMode);\n" +
            "\n" +
            "    // Subtle prismatic tint on TL (warm-white) vs BR (cool-ice)\n" +
            "    half3 prismTint = half3(1.0, 0.99, 0.98) * half(tlArc) + half3(0.88, 0.96, 1.0) * half(brArc);\n" +
            "    prismTint = clamp(prismTint / max(half(tlArc + brArc), half(0.001)), half3(0.86), half3(1.05));\n" +
            "\n" +
            "    // 2) Sharp-outer + soft-inner rim strictly on Top-Left & Bottom-Right arcs\n" +
            "    float sharpOuter = smoothstep(-1.9, 0.0, d) * inside;\n" +
            "    float softInner  = smoothstep(-11.5, -1.5, d) * (1.0 - smoothstep(-1.5, 0.0, d)) * inside;\n" +
            "    float rimAlpha   = (sharpOuter * 0.78 + softInner * 0.28) * arcWeight * mix(0.82, 0.96, darkMode);\n" +
            "\n" +
            "    float totalAlpha = clamp(baseGlassAlpha + causticAlpha + rimAlpha, 0.0, 0.88);\n" +
            "    half3 finalRgb = clamp(\n" +
            "        baseGlassRgb + prismTint * half(causticAlpha + rimAlpha),\n" +
            "        half3(0.0),\n" +
            "        half3(1.0)\n" +
            "    );\n" +
            "    return half4(finalRgb, half(totalAlpha));\n" +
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
    private static Field sStrokePaintField;
    private static Field sExpandedContentField;
    private static Field sSmallEffectLightField;
    private static Field sExpandedRadiusField;
    private static Field sContainerField;

    private static volatile float sDarkBgFactor = 1.0f;
    private static volatile boolean sHasDarkCallback = false;
    private static volatile float sCurrentCapsuleRadius = -1f;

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

    private static void syncFallbackThemeFromView(View v) {
        if (sHasDarkCallback || v == null) return;
        try {
            int uiMode = v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            sDarkBgFactor = (uiMode == Configuration.UI_MODE_NIGHT_YES) ? 1.0f : 0.0f;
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
            XC_MethodHook rtHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(RendererTuner.getMaxRadiusPx() > 0 && !RendererTuner.isStaticBlurEnabled());
                }
            };
            XposedBridge.hookAllMethods(utils, "isRealtimeBlurSwitchEnable", rtHook);
            XposedBridge.hookAllMethods(utils, "isSupportRealtimeBlurSwitch", rtHook);
            XposedBridge.hookAllMethods(utils, "supportRealtimeBlurSwitch", rtHook);
            RendererTuner.recordGate("Island", "IslandAnimationConfigUtils.realtimeBlur", "bool");
        } catch (Throwable ignored) {}

        try {
            Class<?> container = XposedHelpers.findClass("com.vivo.island.view.DynamicCapsuleContainer", cl);
            XposedBridge.hookAllMethods(container, "needUseBlurScene", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(RendererTuner.getMaxRadiusPx() > 0);
                }
            });
            hookDarkChangedOn(container);
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!FlagshipPrefs.isEnabled(FlagshipPrefs.BASE_MASTER, true) || !FlagshipPrefs.isModuleEnabled(FlagshipPrefs.BASE_ORIGIN_ISLAND, true)) return;
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": pure crystal lens caustic (zero pink tint) in " + lpparam.processName);

        forceEnableIslandBlurFlags(cl);

        // 1. Backdrop blur tuned by RendererTuner material alpha / darken sliders
        try {
            XposedBridge.hookAllMethods(View.class, "setMaterialCustomized", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject == null) return;
                    if (!param.thisObject.getClass().getName().contains("DynamicCapsuleContainer")) return;
                    if (param.args.length >= 4) {
                        if (param.args[0] instanceof Float) {
                            float raw = (Float) param.args[0];
                            param.args[0] = RendererTuner.tuneMaterialAlpha(Math.min(raw, 0.06f));
                        }
                        if (param.args[3] instanceof Float) {
                            param.args[3] = RendererTuner.tuneDarkenPercent((Float) param.args[3]);
                        }
                    }
                    if (param.args.length >= 7 && param.args[6] instanceof Float) {
                        param.args[6] = RendererTuner.tuneDarkenPercent((Float) param.args[6]);
                    }
                }
            });
            RendererTuner.recordGate("Island", "DynamicCapsuleContainer.setMaterialCustomized", "alpha/darken");
        } catch (Throwable ignored) {}

        // 2. ContainerAnimatorCommon
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            sShadowPaintField = findFieldUp(animCls, "mShadowPaint");
            sStrokePaintField = findFieldUp(animCls, "mStrokePaint");
            sExpandedContentField = findFieldUp(animCls, "mCapContentExpanded");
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
                    if (!sHasDarkCallback && sContainerField != null && param.thisObject != null) {
                        try {
                            Object c = sContainerField.get(param.thisObject);
                            if (c instanceof View) syncFallbackThemeFromView((View) c);
                        } catch (Throwable ignored) {}
                    }
                    updateCurrentRadius(param.thisObject);
                    applyUnmultOnce(param.thisObject);
                    maybeStripExpandedBg(param.thisObject);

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
                hookDarkChangedOn(vCls);
                XposedBridge.hookAllMethods(vCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        sDrawDepth.set(sDrawDepth.get() + 1);
                        if (param.thisObject instanceof View) {
                            syncFallbackThemeFromView((View) param.thisObject);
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
