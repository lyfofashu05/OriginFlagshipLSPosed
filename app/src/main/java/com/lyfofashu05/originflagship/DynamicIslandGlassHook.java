package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class DynamicIslandGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginIslandGlass";
    private static final int BLUR_RADIUS_PX = 56;

    // AGSL Liquid Glass Pill Shader (API 33+)
    private static final String AGSL_LIQUID_GLASS =
            "uniform float2 uRes;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDensity;\n" +
            "\n" +
            "float sdRoundBox(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - b + r;\n" +
            "    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 halfSize = uRes * 0.5;\n" +
            "    float2 p = fragCoord - halfSize;\n" +
            "    float r = min(uRadius, min(halfSize.x, halfSize.y));\n" +
            "    float d = sdRoundBox(p, halfSize, r);\n" +
            "\n" +
            "    // Anti-aliased pill mask\n" +
            "    float aa = max(1.0, uDensity * 0.5);\n" +
            "    float mask = 1.0 - smoothstep(-aa, aa, d);\n" +
            "    if (mask <= 0.001) return half4(0.0);\n" +
            "\n" +
            "    // Normalized coords (-1..1)\n" +
            "    float2 uv = p / max(halfSize, float2(1.0));\n" +
            "\n" +
            "    // Smoked liquid glass base tint\n" +
            "    float3 baseCol = float3(0.07, 0.08, 0.11);\n" +
            "    float baseAlpha = 0.42;\n" +
            "\n" +
            "    // Top-left soft internal specular sheen\n" +
            "    float sheen = smoothstep(0.65, -0.95, uv.y) * 0.14;\n" +
            "    sheen += smoothstep(0.5, -0.9, uv.x + uv.y) * 0.08;\n" +
            "\n" +
            "    // Crisp Fresnel glass rim (outer 1.4dp)\n" +
            "    float borderW = 1.35 * uDensity;\n" +
            "    float rim = smoothstep(-borderW * 1.6, -borderW * 0.3, d) * mask;\n" +
            "    // Brighter rim at top & bottom edges like curved liquid glass\n" +
            "    float rimHighlight = mix(0.28, 0.68, smoothstep(0.3, -0.9, uv.y));\n" +
            "\n" +
            "    // Inner subtle dark depth shadow just inside the rim\n" +
            "    float innerGlow = smoothstep(-borderW * 4.5, -borderW, d) * (1.0 - rim) * 0.10;\n" +
            "\n" +
            "    float3 col = baseCol + float3(sheen) + float3(0.88, 0.93, 1.0) * (rim * rimHighlight) - float3(innerGlow);\n" +
            "    float alpha = clamp(baseAlpha + sheen * 0.5 + rim * rimHighlight * 0.75, 0.0, 0.92) * mask;\n" +
            "\n" +
            "    // Premultiplied output\n" +
            "    return half4(half3(col * alpha), half(alpha));\n" +
            "}\n";

    private static final Set<View> sGlassApplied =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final ThreadLocal<Boolean> sInApply =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static final class AgslGlassDrawable extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mDensity;
        private RuntimeShader mShader;

        AgslGlassDrawable(float density) {
            this.mDensity = density;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    mShader = new RuntimeShader(AGSL_LIQUID_GLASS);
                    mPaint.setShader(mShader);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RuntimeShader compile err: " + t);
                    mShader = null;
                }
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float w = b.width();
            float h = b.height();
            float radius = Math.min(h * 0.5f, 34f * mDensity);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mShader != null) {
                mShader.setFloatUniform("uRes", w, h);
                mShader.setFloatUniform("uRadius", radius);
                mShader.setFloatUniform("uDensity", mDensity);
                canvas.drawRect(b, mPaint);
            } else {
                mPaint.setShader(null);
                mPaint.setColor(0x6B12141A);
                canvas.drawRoundRect(b.left, b.top, b.right, b.bottom, radius, radius, mPaint);
            }
        }

        @Override public void setAlpha(int alpha) { mPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { mPaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static boolean isTargetPkg(String pkg) {
        return "com.vivo.systemuiplugin".equals(pkg)
                || "com.android.systemui".equals(pkg);
    }

    private static boolean isDynamicCapsule(View v) {
        if (v == null) return false;
        String cn = v.getClass().getName();
        if (cn.contains("DynamicCapsuleContainer") || cn.contains("SmartIsland")) return true;
        try {
            int id = v.getId();
            if (id != View.NO_ID && v.getResources() != null) {
                String name = v.getResources().getResourceEntryName(id);
                if ("new_dynamic_caps".equals(name) || name.contains("dynamic_caps")) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean hasDynamicCapsuleAncestor(View v) {
        Object p = v.getParent();
        int depth = 0;
        while (p instanceof View && depth < 4) {
            if (isDynamicCapsule((View) p)) return true;
            p = ((View) p).getParent();
            depth++;
        }
        return false;
    }

    private static boolean isSolidDarkBg(Drawable d) {
        if (d == null || d instanceof AgslGlassDrawable) return false;
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            return Color.alpha(c) > 180 && Color.red(c) < 40 && Color.green(c) < 40 && Color.blue(c) < 40;
        }
        if (d instanceof GradientDrawable) {
            // Strip opaque capsule pill backgrounds inside DynamicCapsuleContainer
            return true;
        }
        return false;
    }

    private static void stripSolidChildBgs(ViewGroup vg, int depth) {
        if (vg == null || depth > 3) return;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child == null) continue;
            Drawable bg = child.getBackground();
            if (isSolidDarkBg(bg)) {
                child.setBackground(null);
            }
            if (child instanceof ViewGroup) {
                stripSolidChildBgs((ViewGroup) child, depth + 1);
            }
        }
    }

    private static void applyAgslGlass(View v) {
        if (v == null || Boolean.TRUE.equals(sInApply.get())) return;
        sInApply.set(Boolean.TRUE);
        try {
            float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3f;
            if (!(v.getBackground() instanceof AgslGlassDrawable)) {
                v.setBackground(new AgslGlassDrawable(density));
            }
            v.setClipToOutline(true);

            // Real-time GPU background blur on the capsule container
            try {
                Method m = View.class.getMethod("setBackgroundBlurRadius", int.class);
                m.invoke(v, BLUR_RADIUS_PX);
            } catch (Throwable ignored) {}

            // Clear solid black pill backgrounds on inner child containers
            if (v instanceof ViewGroup) {
                stripSolidChildBgs((ViewGroup) v, 0);
            }

            if (sGlassApplied.add(v)) {
                Log.i(TAG, "AGSL Liquid Glass applied to " + v.getClass().getSimpleName());
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": applyAgslGlass err: " + t);
        } finally {
            sInApply.set(Boolean.FALSE);
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !isTargetPkg(lpparam.packageName)) return;
        XposedBridge.log(TAG + ": AGSL hook loaded in " + lpparam.packageName);

        // 1. Intercept background changes on DynamicCapsuleContainer & its immediate children
        XC_MethodHook bgHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(sInApply.get())) return;
                if (!(param.thisObject instanceof View)) return;
                View v = (View) param.thisObject;
                if (isDynamicCapsule(v)) {
                    applyAgslGlass(v);
                } else if (hasDynamicCapsuleAncestor(v) && isSolidDarkBg(v.getBackground())) {
                    sInApply.set(Boolean.TRUE);
                    try { v.setBackground(null); } finally { sInApply.set(Boolean.FALSE); }
                }
            }
        };

        try { XposedHelpers.findAndHookMethod(View.class, "setBackground", Drawable.class, bgHook); } catch (Throwable ignored) {}
        try { XposedHelpers.findAndHookMethod(View.class, "setBackgroundColor", int.class, bgHook); } catch (Throwable ignored) {}
        try { XposedHelpers.findAndHookMethod(View.class, "setBackgroundResource", int.class, bgHook); } catch (Throwable ignored) {}

        // 2. Apply when attached to window
        try {
            XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    if (isDynamicCapsule(v)) {
                        applyAgslGlass(v);
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 3. Enable behind-blur on SmartIsland overlay window
        try {
            XposedHelpers.findAndHookMethod(
                    "android.view.WindowManagerImpl",
                    lpparam.classLoader,
                    "addView",
                    View.class,
                    ViewGroup.LayoutParams.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!(param.args[1] instanceof WindowManager.LayoutParams)) return;
                            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) param.args[1];
                            String title = lp.getTitle() != null ? lp.getTitle().toString() : "";
                            if (title.contains("SmartIsland")) {
                                lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    lp.setBlurBehindRadius(BLUR_RADIUS_PX);
                                }
                                XposedBridge.log(TAG + ": enabled SmartIsland window blur");
                            }
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }
}
