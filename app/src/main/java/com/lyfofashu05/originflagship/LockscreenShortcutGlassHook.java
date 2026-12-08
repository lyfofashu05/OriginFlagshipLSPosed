package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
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
    private static final float BLUR_RADIUS_PX = 42f;

    // Max bevel + lens refraction + magnification illusion, zero milky wash,
    // rim concentrated on top-left (faded shimmer) and bottom-right, subtle bg-matched tint
    private static final String AGSL_LIQUID_GLASS_MAX =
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
            "    // Convex lens & bevel curvature profile\n" +
            "    float bevel = smoothstep(0.55, 0.99, dist);\n" +
            "    float lensDome = pow(max(0.0, 1.0 - dist * dist), 1.6);\n" +
            "    float refraction = clamp(pow(dist, 2.4) * 0.35 + bevel * 0.28, 0.0, 0.65);\n" +
            "    // Subtle background-matched tint (no milky white fog)\n" +
            "    vec3 refractedTint = uBgTint.rgb * (0.85 + 0.35 * lensDome) + vec3(refraction * 0.22);\n" +
            "    float baseAlpha = clamp(uBgTint.a + bevel * 0.08, 0.0, 0.32);\n" +
            "    vec4 col = vec4(refractedTint, baseAlpha);\n" +
            "    // Rim only at top-left (soft faded shimmer) and bottom-right (island-like highlight)\n" +
            "    float rimBand = exp(-pow((dist - 0.945) / 0.030, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.72, -0.69));\n" +
            "    vec2 brDir = normalize(vec2(0.72, 0.69));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 3.2);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.6);\n" +
            "    float shimmerWave = 0.72 + 0.28 * sin(atan(p.y, p.x) * 6.0 + dist * 9.0);\n" +
            "    float tlWeight = rimBand * tlMask * shimmerWave * 0.58;\n" +
            "    float brWeight = rimBand * brMask * 0.88;\n" +
            "    col = mix(col, uTopLeftRim, clamp(tlWeight, 0.0, 0.72));\n" +
            "    col = mix(col, uBotRightRim, clamp(brWeight, 0.0, 0.95));\n" +
            "    // Inner bevel catchlight along top-left & bottom-right\n" +
            "    float innerCatch = exp(-pow((dist - 0.84) / 0.055, 2.0)) * (tlMask * 0.14 + brMask * 0.22);\n" +
            "    col.rgb += vec3(innerCatch);\n" +
            "    col.a = clamp(col.a + innerCatch * 0.5, 0.0, 1.0) * aa;\n" +
            "    return half4(col.rgb * col.a, col.a);\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<View, View> SHORTCUT_BACKDROPS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final ViewOutlineProvider CIRCLE_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            int d = Math.min(w, h);
            int l = (w - d) / 2;
            int t = (h - d) / 2;
            outline.setOval(l, t, l + d, t + d);
        }
    };

    private static final class LiquidGlassDrawable extends Drawable {
        private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RuntimeShader shader;

        LiquidGlassDrawable() {
            fallbackPaint.setStyle(Paint.Style.FILL);
            fallbackPaint.setColor(0x22164E78);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    shader = new RuntimeShader(AGSL_LIQUID_GLASS_MAX);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RuntimeShader init failed: " + t);
                    shader = null;
                }
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float w = b.width();
            float h = b.height();

            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                shader.setFloatUniform("uSize", w, h);
                // Subtle cool-cyan/azure wallpaper-matched tint (low alpha, non-milky)
                shader.setFloatUniform("uBgTint", 0.12f, 0.36f, 0.56f, 0.14f);
                // Soft faded shimmer rim on top-left
                shader.setFloatUniform("uTopLeftRim", 0.88f, 0.95f, 1.0f, 0.65f);
                // Stronger island-like rim on bottom-right
                shader.setFloatUniform("uBotRightRim", 0.92f, 0.97f, 1.0f, 0.92f);
                shaderPaint.setShader(shader);
                canvas.drawRect(0f, 0f, w, h, shaderPaint);
            } else {
                canvas.drawOval(0f, 0f, w, h, fallbackPaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            fallbackPaint.setAlpha(Math.max(0, Math.min(255, alpha)));
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            shaderPaint.setColorFilter(colorFilter);
            fallbackPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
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

    private static void centerIconInsideCircle(View shortcut, int diameter, float circleCenterX, float circleCenterY) {
        if (!(shortcut instanceof ImageView)) return;
        ImageView iv = (ImageView) shortcut;
        Drawable d = iv.getDrawable();
        if (d == null) return;

        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) {
            dw = diameter / 2;
            dh = diameter / 2;
        }

        // Fit icon cleanly inside the 48dp circle and center on (circleCenterX, circleCenterY)
        float maxGlyph = diameter * 0.46f;
        float scale = Math.min(maxGlyph / dw, maxGlyph / dh);
        float scaledW = dw * scale;
        float scaledH = dh * scale;

        float localCenterX = circleCenterX - shortcut.getLeft();
        float localCenterY = circleCenterY - shortcut.getTop();

        iv.setScaleType(ImageView.ScaleType.MATRIX);
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(localCenterX - scaledW * 0.5f, localCenterY - scaledH * 0.5f);
        iv.setImageMatrix(m);
        iv.setPadding(0, 0, 0, 0);
        iv.setCropToPadding(false);
    }

    private static void applyStrongBlur(View backdrop) {
        if (backdrop == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                RenderEffect blur = RenderEffect.createBlurEffect(
                        BLUR_RADIUS_PX, BLUR_RADIUS_PX, Shader.TileMode.CLAMP);
                backdrop.setRenderEffect(blur);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": setRenderEffect failed: " + t);
            }
        }
    }

    private static void syncBackdropToShortcut(View shortcut) {
        if (shortcut == null) return;
        if (!(shortcut.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) shortcut.getParent();

        View backdrop = SHORTCUT_BACKDROPS.get(shortcut);
        Context ctx = shortcut.getContext();
        int diameter = dpToPx(shortcut, CIRCLE_DP);

        if (backdrop == null || backdrop.getParent() != parent) {
            backdrop = new View(ctx) {
                private final LiquidGlassDrawable glassDrawable = new LiquidGlassDrawable();

                @Override
                protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                    super.onSizeChanged(w, h, oldw, oldh);
                    glassDrawable.setBounds(0, 0, w, h);
                }

                @Override
                protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    glassDrawable.setBounds(0, 0, getWidth(), getHeight());
                    glassDrawable.draw(canvas);
                }
            };
            backdrop.setWillNotDraw(false);
            backdrop.setOutlineProvider(CIRCLE_OUTLINE);
            backdrop.setClipToOutline(true);
            ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(diameter, diameter);
            parent.addView(backdrop, lp);
            SHORTCUT_BACKDROPS.put(shortcut, backdrop);
        }

        // Keep stock frameLeft/frameRight hidden
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            if (c != null && c != shortcut && c != backdrop && c.getId() != View.NO_ID && c.getResources() != null) {
                try {
                    String entry = c.getResources().getResourceEntryName(c.getId());
                    if ("frame_left".equals(entry) || "frame_right".equals(entry)) {
                        c.setVisibility(View.GONE);
                    }
                } catch (Throwable ignored) {}
            }
        }

        ViewGroup.LayoutParams blp = backdrop.getLayoutParams();
        if (blp != null && (blp.width != diameter || blp.height != diameter)) {
            blp.width = diameter;
            blp.height = diameter;
            backdrop.setLayoutParams(blp);
        }

        if (shortcut.getWidth() > 0 && shortcut.getHeight() > 0) {
            float scCenterX = shortcut.getLeft() + shortcut.getWidth() * 0.5f;
            float scCenterY = shortcut.getTop() + shortcut.getHeight() * 0.5f;
            float left = scCenterX - diameter * 0.5f;
            float top = scCenterY - diameter * 0.5f;
            backdrop.layout(
                    Math.round(left),
                    Math.round(top),
                    Math.round(left + diameter),
                    Math.round(top + diameter)
            );
            backdrop.setTranslationX(0f);
            backdrop.setTranslationY(0f);

            centerIconInsideCircle(shortcut, diameter, scCenterX, scCenterY);
        }

        backdrop.setVisibility(shortcut.getVisibility());
        backdrop.setAlpha(shortcut.getAlpha());

        float baseZ = shortcut.getElevation();
        backdrop.setTranslationZ(Math.max(0f, baseZ - 1f));
        shortcut.setTranslationZ(Math.max(2f, baseZ + 2f));
        shortcut.setClipToOutline(false);
        shortcut.setOutlineProvider(null);

        applyStrongBlur(backdrop);
        backdrop.invalidateOutline();
        backdrop.invalidate();
        shortcut.invalidate();
    }

    private static void registerShortcut(final View shortcut, String label) {
        if (shortcut == null) return;
        if (!SHORTCUT_BACKDROPS.containsKey(shortcut)) {
            View.OnLayoutChangeListener l = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    syncBackdropToShortcut(v);
                }
            };
            shortcut.addOnLayoutChangeListener(l);
            XposedBridge.log(TAG + ": registered 48dp liquid glass on " + label);
        }
        syncBackdropToShortcut(shortcut);
    }

    private static void syncQuickToolView(Object qtv) {
        if (qtv == null) return;
        for (String fn : new String[]{"leftShortcut", "rightShortcut"}) {
            try {
                Field f = findFieldUp(qtv.getClass(), fn);
                if (f != null) {
                    Object obj = f.get(qtv);
                    if (obj instanceof View) {
                        registerShortcut((View) obj, fn);
                    }
                }
            } catch (Throwable ignored) {}
        }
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
                XposedBridge.hookAllMethods(iconCls, "onLayout", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            registerShortcut((View) param.thisObject, "ShortcutIcon.onLayout");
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
