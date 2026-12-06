package com.lyfofashu05.originflagship;

import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;

import java.lang.reflect.Field;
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

    // AGSL Liquid Glass shader (preserves stock outer stroke rim)
    private static final String AGSL_LIQUID_GLASS =
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 size = max(uRect.zw - uRect.xy, float2(1.0));\n" +
            "    float2 uv = clamp((fragCoord - uRect.xy) / size, 0.0, 1.0);\n" +
            "\n" +
            "    // Translucent smoked glass base\n" +
            "    float3 baseCol = float3(0.06, 0.07, 0.10);\n" +
            "    float baseAlpha = 0.44;\n" +
            "\n" +
            "    // Top-left & diagonal soft glass highlight\n" +
            "    float topSheen = smoothstep(0.65, 0.0, uv.y) * 0.17;\n" +
            "    float diagSheen = smoothstep(0.70, 0.0, uv.x * 0.6 + uv.y * 0.8) * 0.09;\n" +
            "    float bottomBounce = smoothstep(0.75, 1.0, uv.y) * 0.05;\n" +
            "\n" +
            "    float3 col = baseCol + float3(0.86, 0.92, 1.0) * (topSheen + diagSheen + bottomBounce);\n" +
            "    float alpha = clamp(baseAlpha + (topSheen + diagSheen) * 0.45, 0.0, 0.72);\n" +
            "\n" +
            "    return half4(half3(col * alpha), half(alpha));\n" +
            "}\n";

    private static RuntimeShader sGlassShader;
    private static final Set<Object> sLogged =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static RuntimeShader getGlassShader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (sGlassShader == null) {
            try {
                sGlassShader = new RuntimeShader(AGSL_LIQUID_GLASS);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": AGSL compile err: " + t);
            }
        }
        return sGlassShader;
    }

    private static int makeGlassColor(int color) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        if (r < 32 && g < 32 && b < 32) {
            r = 16; g = 18; b = 24;
        }
        return Color.argb(0x68, r, g, b);
    }

    private static Paint getDeclaredNonStrokePaint(Object obj, String fieldName) {
        if (obj == null) return null;
        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                Object v = f.get(obj);
                if (v instanceof Paint) {
                    Paint p = (Paint) v;
                    if (p.getStyle() != Paint.Style.STROKE) return p;
                }
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    private static void applyShaderToPaint(Paint p, float left, float top, float right, float bottom, float radius) {
        if (p == null || p.getStyle() == Paint.Style.STROKE) return;
        RuntimeShader shader = getGlassShader();
        if (shader == null) return;
        if (right <= left) { left = 0f; right = 1080f; }
        if (bottom <= top) { top = 0f; bottom = 100f; }
        shader.setFloatUniform("uRect", left, top, right, bottom);
        shader.setFloatUniform("uRadius", Math.max(12f, radius));
        p.setShader(shader);
        p.setAlpha(235);
    }

    private static void applyToAnimator(Object animator) {
        if (animator == null) return;
        Paint p = getDeclaredNonStrokePaint(animator, "mPaint");
        if (p == null) return;

        float l = 0f, t = 0f, r = 1080f, b = 120f;
        for (String m : new String[]{"getSingleBounds", "getDualBound"}) {
            try {
                Object bounds = XposedHelpers.callMethod(animator, m);
                if (bounds instanceof RectF && !((RectF) bounds).isEmpty()) {
                    RectF rf = (RectF) bounds;
                    l = rf.left; t = rf.top; r = rf.right; b = rf.bottom;
                    break;
                } else if (bounds instanceof Rect && !((Rect) bounds).isEmpty()) {
                    Rect ri = (Rect) bounds;
                    l = ri.left; t = ri.top; r = ri.right; b = ri.bottom;
                    break;
                }
            } catch (Throwable ignored) {}
        }

        float rad = 48f;
        try {
            Object er = XposedHelpers.getObjectField(animator, "mExpandedRadius");
            if (er instanceof Number && ((Number) er).floatValue() > 0f) {
                rad = ((Number) er).floatValue();
            }
        } catch (Throwable ignored) {}

        applyShaderToPaint(p, l, t, r, b, rad);
        if (sLogged.add(animator)) {
            XposedBridge.log(TAG + ": AGSL -> " + animator.getClass().getSimpleName() + ".mPaint");
        }
    }

    private static void applyToView(View v) {
        if (v == null) return;
        float l = 0f, t = 0f, r = v.getWidth(), b = v.getHeight();
        try {
            Object rectObj = XposedHelpers.getObjectField(v, "mBgRect");
            if (rectObj instanceof RectF && !((RectF) rectObj).isEmpty()) {
                RectF rf = (RectF) rectObj;
                l = rf.left; t = rf.top; r = rf.right; b = rf.bottom;
            }
        } catch (Throwable ignored) {}

        float rad = b > 0 ? b * 0.5f : 36f;
        try {
            Object radObj = XposedHelpers.getObjectField(v, "mRadius");
            if (radObj instanceof Number && ((Number) radObj).floatValue() > 0f) {
                rad = ((Number) radObj).floatValue();
            }
        } catch (Throwable ignored) {}

        for (String fname : new String[]{"mBgPaint", "mPaint"}) {
            Paint p = getDeclaredNonStrokePaint(v, fname);
            if (p != null) {
                applyShaderToPaint(p, l, t, r, b, rad);
            }
        }

        Drawable bg = v.getBackground();
        if (bg instanceof ColorDrawable) {
            ((ColorDrawable) bg).setColor(makeGlassColor(((ColorDrawable) bg).getColor()));
        } else if (bg instanceof GradientDrawable) {
            try { ((GradientDrawable) bg).setColor(makeGlassColor(0xFF101218)); } catch (Throwable ignored) {}
        }

        if (sLogged.add(v)) {
            XposedBridge.log(TAG + ": AGSL view -> " + v.getClass().getSimpleName() + " (" + r + "x" + b + ")");
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"com.vivo.systemuiplugin".equals(lpparam.packageName)) return;

        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + ": collapsed+music AGSL hook loaded in " + lpparam.processName);

        // 1. Native blur switches
        try {
            Class<?> cfg = XposedHelpers.findClass("com.vivo.island.animation.IslandAnimConfigsCommon", cl);
            try { XposedHelpers.setStaticBooleanField(cfg, "DEBUG_ENABLE_ISLAND_BLUR", true); } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticBooleanField(cfg, "SUPPORT_REAL_TIME_BLUR", true); } catch (Throwable ignored) {}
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

        // 2. ContainerAnimatorCommon (covers both single & dual / expanded states)
        try {
            Class<?> animCls = XposedHelpers.findClass("com.vivo.island.animation.ContainerAnimatorCommon", cl);
            XC_MethodHook animHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    applyToAnimator(param.thisObject);
                }
            };
            XposedBridge.hookAllConstructors(animCls, animHook);
            XposedBridge.hookAllMethods(animCls, "updateCapsuleBounds", animHook);
            XposedBridge.hookAllMethods(animCls, "updateVisibleAmountWithDualCap", animHook);
            XposedBridge.hookAllMethods(animCls, "updateBlurAppearance", animHook);
            XposedBridge.hookAllMethods(animCls, "notifyUIChanged", animHook);
            XposedBridge.hookAllMethods(animCls, "drawBounds", animHook);

            XposedBridge.hookAllMethods(animCls, "getPaintColor", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.getResult() instanceof Integer) {
                        param.setResult(makeGlassColor((Integer) param.getResult()));
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ContainerAnimatorCommon err: " + t);
        }

        // 3. Collapsed & music views (SuperX capsules, CapsuleContentView, templates)
        String[] viewClasses = {
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleBaseView",
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleLinearLayout",
                "com.vivo.systemuiplugin.superx.statusbar.ProgressCapsule",
                "com.vivo.island.view.CapsuleContentView",
                "com.vivo.island.template.AtomIslandBaseLinearLayout",
                "com.vivo.island.template.AtomMainIslandLeftTemplate",
                "com.vivo.island.template.AtomMainIslandRightTemplate",
                "com.vivo.island.template.AtomSideIslandTemplate",
                "com.vivo.notification.template.legacy.base.SuperXContentView"
        };
        for (String clsName : viewClasses) {
            try {
                Class<?> c = XposedHelpers.findClass(clsName, cl);
                XC_MethodHook drawHook = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            applyToView((View) param.thisObject);
                        }
                    }
                };
                XposedBridge.hookAllMethods(c, "onDraw", drawHook);
                XposedBridge.hookAllMethods(c, "dispatchDraw", drawHook);
            } catch (Throwable ignored) {}
        }

        // 4. RightIslandBean / AtomIslandsBean rightBgCapColor (used by music & island capsules)
        try {
            Class<?> rightBean = XposedHelpers.findClass("com.vivo.island.bean.RightIslandBean", cl);
            XposedBridge.hookAllMethods(rightBean, "setRightBgCapColor", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length > 0 && param.args[0] instanceof Integer) {
                        param.args[0] = makeGlassColor((Integer) param.args[0]);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }
}
