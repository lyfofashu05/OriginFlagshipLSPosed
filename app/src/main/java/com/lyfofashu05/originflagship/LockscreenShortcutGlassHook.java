package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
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

    // Smooth AGSL liquid glass shader: frosted/translucent glass fill + top-left specular rim + subtle refraction sheen
    private static final String AGSL_LIQUID_GLASS =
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
            "    float rimBand = exp(-pow((dist - 0.91) / 0.065, 2.0));\n" +
            "    float topHighlight = clamp(dot(dir, normalize(vec2(-0.45, -0.89))), 0.0, 1.0);\n" +
            "    float bottomBounce = clamp(dot(dir, normalize(vec2(0.35, 0.93))), 0.0, 1.0) * 0.35;\n" +
            "    float sheen = smoothstep(0.85, -0.85, p.y * 0.75 + p.x * 0.35) * 0.14;\n" +
            "    vec4 baseCol = uGlassTint + vec4(vec3(sheen), sheen * 0.65);\n" +
            "    float rimStrength = rimBand * (0.35 + 0.85 * pow(topHighlight, 1.8) + bottomBounce);\n" +
            "    vec4 outCol = mix(baseCol, uRimColor, clamp(rimStrength, 0.0, 0.95));\n" +
            "    outCol.a *= aa;\n" +
            "    return half4(outCol.rgb * outCol.a, outCol.a);\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> HOOKED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<View, AgslGlassDrawable> SHORTCUT_GLASS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final class AgslGlassDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RuntimeShader shader;

        AgslGlassDrawable() {
            fallbackPaint.setStyle(Paint.Style.FILL);
            fallbackPaint.setColor(0x52FFFFFF);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    shader = new RuntimeShader(AGSL_LIQUID_GLASS);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RuntimeShader compile err: " + t);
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
                shader.setFloatUniform("uGlassTint", 0.78f, 0.86f, 0.96f, 0.30f);
                shader.setFloatUniform("uRimColor", 1.0f, 1.0f, 1.0f, 0.85f);
                paint.setShader(shader);
                canvas.save();
                canvas.translate(b.left, b.top);
                canvas.drawRect(0f, 0f, w, h, paint);
                canvas.restore();
            } else {
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                float r = Math.min(w, h) * 0.5f;
                canvas.drawCircle(cx, cy, r, fallbackPaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            if (shader == null) {
                fallbackPaint.setAlpha(Math.max(0, Math.min(255, alpha)));
            }
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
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

    private static void updateGlassBounds(View shortcut) {
        if (shortcut == null) return;
        AgslGlassDrawable glass = SHORTCUT_GLASS.get(shortcut);
        if (glass == null) return;

        int w = shortcut.getWidth();
        int h = shortcut.getHeight();
        if (w <= 0 || h <= 0) return;

        int diameter = Math.min(dpToPx(shortcut, CIRCLE_DP), Math.min(w, h));
        int left = Math.round((w - diameter) * 0.5f);
        int top = Math.round((h - diameter) * 0.5f);
        glass.setBounds(left, top, left + diameter, top + diameter);

        // Keep icon drawable crisp and unclipped by outline distortion
        shortcut.setClipToOutline(false);
        shortcut.setOutlineProvider(View.ViewOutlineProvider.BACKGROUND);
        if (shortcut instanceof ImageView) {
            ((ImageView) shortcut).setCropToPadding(false);
        }
        shortcut.invalidate();
    }

    private static void attachAgslBackdropToShortcut(final View shortcut, String label) {
        if (shortcut == null) return;

        AgslGlassDrawable glass = SHORTCUT_GLASS.get(shortcut);
        if (glass == null) {
            glass = new AgslGlassDrawable();
            SHORTCUT_GLASS.put(shortcut, glass);
        }

        boolean added = HOOKED_SHORTCUTS.add(shortcut);
        if (added) {
            shortcut.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    updateGlassBounds(v);
                }
            });
            XposedBridge.log(TAG + ": attached AGSL liquid glass backdrop to " + label);
        }

        // Draw AGSL backdrop strictly behind the icon content without adding extra child views
        Drawable fg = shortcut.getForeground();
        if (fg != glass) {
            if (fg != null && !(fg instanceof AgslGlassDrawable)) {
                shortcut.setBackground(fg);
            }
            shortcut.setForeground(glass);
        }

        // Ensure QuickToolView's frameLeft/frameRight don't draw stray outlines over the shortcut
        ViewGroup parent = (shortcut.getParent() instanceof ViewGroup) ? (ViewGroup) shortcut.getParent() : null;
        if (parent != null) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child != null && child != shortcut) {
                    int id = child.getId();
                    if (id != View.NO_ID && child.getResources() != null) {
                        try {
                            String name = child.getResources().getResourceEntryName(id);
                            if ("frame_left".equals(name) || "frame_right".equals(name)) {
                                child.setVisibility(View.GONE);
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }

        updateGlassBounds(shortcut);
    }

    private static void syncQuickToolView(Object qtv) {
        if (qtv == null) return;
        String[] fields = {"leftShortcut", "rightShortcut"};
        for (String fn : fields) {
            try {
                Field f = findFieldUp(qtv.getClass(), fn);
                if (f != null) {
                    Object obj = f.get(qtv);
                    if (obj instanceof View) {
                        attachAgslBackdropToShortcut((View) obj, fn);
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
                            attachAgslBackdropToShortcut((View) param.thisObject, "ShortcutIcon.onLayout");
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
