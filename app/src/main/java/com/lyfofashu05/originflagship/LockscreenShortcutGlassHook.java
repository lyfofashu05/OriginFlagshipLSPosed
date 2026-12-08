package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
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
    private static final float CIRCLE_DP = 42f;
    private static final float BLUR_RADIUS_PX = 28f;

    // AGSL refraction + frosted glass + soft rim (non-thick)
    private static final String AGSL_GLASS_SHADER =
            "uniform vec2 uSize;\n" +
            "uniform vec4 uGlassTint;\n" +
            "uniform vec4 uRimColor;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.96, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    float rimBand = exp(-pow((dist - 0.94) / 0.032, 2.0));\n" +
            "    float topLight = clamp(dot(dir, normalize(vec2(-0.4, -0.91))), 0.0, 1.0);\n" +
            "    float lensLift = (1.0 - smoothstep(0.0, 0.95, dist)) * 0.08;\n" +
            "    vec4 col = uGlassTint + vec4(vec3(lensLift), lensLift * 0.5);\n" +
            "    float rim = rimBand * (0.20 + 0.55 * pow(topLight, 2.0));\n" +
            "    vec4 outCol = mix(col, uRimColor, clamp(rim, 0.0, 0.75));\n" +
            "    outCol.a *= aa;\n" +
            "    return half4(outCol.rgb * outCol.a, outCol.a);\n" +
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

    private static final class GlassSurfaceDrawable extends Drawable {
        private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint frostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RuntimeShader shader;

        GlassSurfaceDrawable() {
            frostPaint.setStyle(Paint.Style.FILL);
            frostPaint.setColor(0x38DCE8F8);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    shader = new RuntimeShader(AGSL_GLASS_SHADER);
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

            canvas.drawOval(0f, 0f, w, h, frostPaint);

            if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                shader.setFloatUniform("uSize", w, h);
                shader.setFloatUniform("uGlassTint", 0.75f, 0.85f, 0.96f, 0.16f);
                shader.setFloatUniform("uRimColor", 1.0f, 1.0f, 1.0f, 0.65f);
                shaderPaint.setShader(shader);
                canvas.drawRect(0f, 0f, w, h, shaderPaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            frostPaint.setAlpha(Math.max(0, Math.min(255, alpha)));
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            frostPaint.setColorFilter(colorFilter);
            shaderPaint.setColorFilter(colorFilter);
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

    private static void applyBlurAndGlassEffect(View backdrop) {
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

    private static void alignIconToBackdropCenter(View shortcut, View backdrop) {
        if (shortcut == null || backdrop == null) return;
        if (shortcut.getWidth() <= 0 || shortcut.getHeight() <= 0) return;
        if (backdrop.getWidth() <= 0 || backdrop.getHeight() <= 0) return;

        float scCenterX = shortcut.getLeft() + shortcut.getWidth() * 0.5f;
        float scCenterY = shortcut.getTop() + shortcut.getHeight() * 0.5f;
        float bdCenterX = backdrop.getLeft() + backdrop.getTranslationX() + backdrop.getWidth() * 0.5f;
        float bdCenterY = backdrop.getTop() + backdrop.getTranslationY() + backdrop.getHeight() * 0.5f;

        shortcut.setTranslationX(bdCenterX - scCenterX);
        shortcut.setTranslationY(bdCenterY - scCenterY);
    }

    private static void syncBackdropToShortcut(final View shortcut) {
        if (shortcut == null) return;
        if (!(shortcut.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) shortcut.getParent();

        View backdrop = SHORTCUT_BACKDROPS.get(shortcut);
        Context ctx = shortcut.getContext();
        int diameter = dpToPx(shortcut, CIRCLE_DP);

        if (backdrop == null || backdrop.getParent() != parent) {
            backdrop = new View(ctx) {
                private final GlassSurfaceDrawable glassDrawable = new GlassSurfaceDrawable();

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

        final View bdRef = backdrop;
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

            shortcut.post(new Runnable() {
                @Override
                public void run() {
                    alignIconToBackdropCenter(shortcut, bdRef);
                }
            });
        }

        backdrop.setVisibility(shortcut.getVisibility());
        backdrop.setAlpha(shortcut.getAlpha());

        float baseZ = shortcut.getElevation();
        backdrop.setTranslationZ(Math.max(0f, baseZ - 1f));
        shortcut.setTranslationZ(Math.max(2f, baseZ + 2f));
        shortcut.setClipToOutline(false);
        shortcut.setOutlineProvider(null);
        if (shortcut instanceof ImageView) {
            ((ImageView) shortcut).setCropToPadding(false);
        }

        applyBlurAndGlassEffect(backdrop);
        backdrop.invalidateOutline();
        backdrop.invalidate();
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
            XposedBridge.log(TAG + ": registered real blur + AGSL glass on " + label);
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
