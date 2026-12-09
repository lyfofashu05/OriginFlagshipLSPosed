package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.util.Collections;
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

public class LockscreenShortcutGlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLsShortcutGlass";
    private static final float CIRCLE_DP = 48f;
    private static final float ICON_RATIO = 0.58f;

    // Full AGSL Liquid Glass: max bevel, convex lens dome refraction, no milky fog,
    // top-left faded shimmer rim + bottom-right island highlight, subtle bg-matched tint
    private static final String AGSL_LIQUID_GLASS =
            "uniform vec2 uSize;\n" +
            "uniform vec4 uBgTint;\n" +
            "uniform vec4 uTopLeftRim;\n" +
            "uniform vec4 uBotRightRim;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.965, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    float bevel = smoothstep(0.52, 0.99, dist);\n" +
            "    float lensDome = pow(max(0.0, 1.0 - dist * dist), 1.45);\n" +
            "    float refraction = clamp(pow(dist, 2.3) * 0.44 + bevel * 0.36, 0.0, 0.78);\n" +
            "    vec3 bodyRgb = uBgTint.rgb * (0.78 + 0.45 * lensDome) + vec3(refraction * 0.24);\n" +
            "    float bodyAlpha = clamp(uBgTint.a + bevel * 0.12, 0.0, 0.42);\n" +
            "    vec4 col = vec4(bodyRgb, bodyAlpha);\n" +
            "    float rimBand = exp(-pow((dist - 0.945) / 0.030, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.72, -0.69));\n" +
            "    vec2 brDir = normalize(vec2(0.72, 0.69));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 3.2);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.5);\n" +
            "    float shimmer = 0.68 + 0.32 * sin(atan(p.y, p.x) * 6.0 + dist * 8.0);\n" +
            "    float tlWeight = rimBand * tlMask * shimmer * 0.65;\n" +
            "    float brWeight = rimBand * brMask * 0.92;\n" +
            "    col = mix(col, uTopLeftRim, clamp(tlWeight, 0.0, 0.76));\n" +
            "    col = mix(col, uBotRightRim, clamp(brWeight, 0.0, 0.96));\n" +
            "    float innerCatch = exp(-pow((dist - 0.83) / 0.055, 2.0)) * (tlMask * 0.16 + brMask * 0.26);\n" +
            "    col.rgb += vec3(innerCatch);\n" +
            "    col.a = clamp(col.a + innerCatch * 0.55, 0.0, 1.0) * aa;\n" +
            "    return half4(col.rgb * col.a, col.a);\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<ViewGroup, OverlayHolder> OVERLAYS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<View> SUPPRESSED_OEM_ICONS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final class OverlayHolder {
        final FrameLayout container;
        final CustomAgslButton leftBtn;
        final CustomAgslButton rightBtn;
        View leftOem;
        View rightOem;
        boolean preDrawAttached = false;

        OverlayHolder(FrameLayout container, CustomAgslButton leftBtn, CustomAgslButton rightBtn) {
            this.container = container;
            this.leftBtn = leftBtn;
            this.rightBtn = rightBtn;
        }
    }

    private static final class CustomAgslButton extends View {
        private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RuntimeShader shader;
        private Drawable iconDrawable;

        CustomAgslButton(Context context) {
            super(context);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            fallbackPaint.setStyle(Paint.Style.FILL);
            fallbackPaint.setColor(0x33164E78);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    shader = new RuntimeShader(AGSL_LIQUID_GLASS);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RuntimeShader init failed: " + t);
                    shader = null;
                }
            }
        }

        void setIconFromOem(View oemShortcut) {
            if (oemShortcut instanceof ImageView) {
                Drawable d = ((ImageView) oemShortcut).getDrawable();
                if (d != null && d.getConstantState() != null) {
                    iconDrawable = d.getConstantState().newDrawable(getResources()).mutate();
                } else {
                    iconDrawable = d;
                }
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                shader.setFloatUniform("uSize", (float) w, (float) h);
                shader.setFloatUniform("uBgTint", 0.14f, 0.38f, 0.58f, 0.18f);
                shader.setFloatUniform("uTopLeftRim", 0.90f, 0.96f, 1.0f, 0.72f);
                shader.setFloatUniform("uBotRightRim", 0.94f, 0.98f, 1.0f, 0.94f);
                shaderPaint.setShader(shader);
                canvas.drawRect(0f, 0f, (float) w, (float) h, shaderPaint);
            } else {
                canvas.drawCircle(w * 0.5f, h * 0.5f, Math.min(w, h) * 0.5f, fallbackPaint);
            }

            if (iconDrawable != null) {
                int iconSize = Math.round(Math.min(w, h) * ICON_RATIO);
                int left = (w - iconSize) / 2;
                int top = (h - iconSize) / 2;
                iconDrawable.setBounds(left, top, left + iconSize, top + iconSize);
                iconDrawable.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
                iconDrawable.setAlpha(250);
                iconDrawable.draw(canvas);
            }
        }
    }

    private static int dpToPx(View v, float dp) {
        float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3.0f;
        return Math.round(dp * density);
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

    private static View getFieldView(Object obj, String fieldName) {
        try {
            Field f = findFieldUp(obj.getClass(), fieldName);
            if (f != null) {
                Object val = f.get(obj);
                if (val instanceof View) return (View) val;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    // Follow OEM shortcut's live position, swipe translation, scale, and alpha 1:1
    private static void followOemShortcut(ViewGroup root, View oem, CustomAgslButton btn) {
        if (root == null || oem == null || btn == null) return;

        int vis = oem.getVisibility();
        if (btn.getVisibility() != vis) {
            btn.setVisibility(vis);
        }
        if (vis != View.VISIBLE || oem.getWidth() <= 0 || oem.getHeight() <= 0) return;

        int padL = oem.getPaddingLeft();
        int padR = oem.getPaddingRight();
        int padT = oem.getPaddingTop();
        int padB = oem.getPaddingBottom();
        int contentW = oem.getWidth() - padL - padR;
        int contentH = oem.getHeight() - padT - padB;

        float cx = (contentW > 0) ? (padL + contentW * 0.5f) : (oem.getWidth() * 0.5f);
        float cy = (contentH > 0) ? (padT + contentH * 0.5f) : (oem.getHeight() * 0.5f);

        View cur = oem;
        while (cur != null && cur != root) {
            cx += cur.getLeft() + cur.getTranslationX();
            cy += cur.getTop() + cur.getTranslationY();
            ViewParent p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
        }

        int bw = btn.getWidth() > 0 ? btn.getWidth() : dpToPx(root, CIRCLE_DP);
        int bh = btn.getHeight() > 0 ? btn.getHeight() : dpToPx(root, CIRCLE_DP);

        btn.setX(cx - bw * 0.5f);
        btn.setY(cy - bh * 0.5f);
        btn.setScaleX(oem.getScaleX());
        btn.setScaleY(oem.getScaleY());
        btn.setRotation(oem.getRotation());
        btn.setAlpha(oem.getAlpha());
    }

    private static void syncQuickToolView(Object qtvObj) {
        if (!(qtvObj instanceof ViewGroup)) return;
        final ViewGroup qtv = (ViewGroup) qtvObj;

        View leftShortcut = getFieldView(qtv, "leftShortcut");
        View rightShortcut = getFieldView(qtv, "rightShortcut");
        View frameLeft = getFieldView(qtv, "frameLeft");
        View frameRight = getFieldView(qtv, "frameRight");

        if (frameLeft != null) frameLeft.setVisibility(View.GONE);
        if (frameRight != null) frameRight.setVisibility(View.GONE);

        // Suppress OEM drawing via onDraw hook (keeps native alpha/touch/swipe untouched)
        if (leftShortcut != null) SUPPRESSED_OEM_ICONS.add(leftShortcut);
        if (rightShortcut != null) SUPPRESSED_OEM_ICONS.add(rightShortcut);

        OverlayHolder holder = OVERLAYS.get(qtv);
        if (holder == null || holder.container.getParent() != qtv) {
            Context ctx = qtv.getContext();
            int sizePx = dpToPx(qtv, CIRCLE_DP);

            FrameLayout overlay = new FrameLayout(ctx);
            overlay.setClickable(false);
            overlay.setFocusable(false);
            overlay.setClipChildren(false);
            overlay.setClipToPadding(false);

            CustomAgslButton leftBtn = new CustomAgslButton(ctx);
            overlay.addView(leftBtn, new FrameLayout.LayoutParams(sizePx, sizePx));

            CustomAgslButton rightBtn = new CustomAgslButton(ctx);
            overlay.addView(rightBtn, new FrameLayout.LayoutParams(sizePx, sizePx));

            ViewGroup.LayoutParams ovLp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            qtv.setClipChildren(false);
            qtv.setClipToPadding(false);
            qtv.addView(overlay, ovLp);
            overlay.setTranslationZ(10f);

            holder = new OverlayHolder(overlay, leftBtn, rightBtn);
            OVERLAYS.put(qtv, holder);
            XposedBridge.log(TAG + ": attached finger-following 48dp AGSL overlay");
        }

        holder.leftOem = leftShortcut;
        holder.rightOem = rightShortcut;
        holder.leftBtn.setIconFromOem(leftShortcut);
        holder.rightBtn.setIconFromOem(rightShortcut);

        if (!holder.preDrawAttached) {
            holder.preDrawAttached = true;
            final OverlayHolder hRef = holder;
            qtv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    followOemShortcut(qtv, hRef.leftOem, hRef.leftBtn);
                    followOemShortcut(qtv, hRef.rightOem, hRef.rightBtn);
                    return true;
                }
            });
        }

        followOemShortcut(qtv, leftShortcut, holder.leftBtn);
        followOemShortcut(qtv, rightShortcut, holder.rightBtn);
        holder.container.bringToFront();
        holder.container.invalidate();
    }

    private static void patchClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        Class<?> qtvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.tools.QuickToolView", cl);
        if (qtvCls != null) {
            XposedBridge.log(TAG + ": hooked QuickToolView in " + tag);
            String[] methods = {
                    "onFinishInflate",
                    "updateIconByInfo",
                    "updateLeftToolView",
                    "updateRightToolView",
                    "updateLeftQuickToolVisible",
                    "updateShortcutBackground",
                    "updateEditState",
                    "initToThemeEdit",
                    "updateQuickToolViewAnim",
                    "onVisibilityAggregated"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            syncQuickToolView(param.thisObject);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            try {
                XposedBridge.hookAllMethods(iconCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View && SUPPRESSED_OEM_ICONS.contains(param.thisObject)) {
                            param.setResult(null);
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

        patchClassLoader(lpparam.classLoader, pkg);

        if ("com.android.systemui".equals(pkg)) {
            XC_MethodHook clHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ClassLoader) {
                        patchClassLoader((ClassLoader) param.thisObject, "dynamicCL");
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
