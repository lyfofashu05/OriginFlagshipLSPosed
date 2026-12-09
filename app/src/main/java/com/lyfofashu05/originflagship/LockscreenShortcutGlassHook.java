package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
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
    private static final float ICON_RATIO = 0.82f;
    private static final float INWARD_OFFSET_DP = 10f;
    private static final int BACKDROP_BLUR_RADIUS = 120;

    // Smooth Frosted Liquid Glass: translucent enough for heavy behind-view blur to shine through
    private static final String AGSL_FROSTED_GLASS =
            "uniform vec2 uSize;\n" +
            "uniform vec4 uFrostBase;\n" +
            "uniform vec4 uRimColor;\n" +
            "float hash(vec2 p) {\n" +
            "    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);\n" +
            "}\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.955, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    float grain = (hash(floor(fragCoord * 0.85)) - 0.5) * 0.03;\n" +
            "    float dome = pow(max(0.0, 1.0 - dist * dist), 1.35);\n" +
            "    float smoothBevel = smoothstep(0.58, 0.98, dist);\n" +
            "    vec3 bodyRgb = uFrostBase.rgb + vec3(dome * 0.08 + smoothBevel * 0.10 + grain);\n" +
            "    float bodyAlpha = clamp(uFrostBase.a + smoothBevel * 0.08, 0.0, 0.36);\n" +
            "    vec4 col = vec4(bodyRgb, bodyAlpha);\n" +
            "    float rimBand = exp(-pow((dist - 0.935) / 0.055, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.70, -0.71));\n" +
            "    vec2 brDir = normalize(vec2(0.70, 0.71));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 2.0);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.2);\n" +
            "    float rimWeight = rimBand * (0.20 + tlMask * 0.50 + brMask * 0.40);\n" +
            "    col = mix(col, uRimColor, clamp(rimWeight, 0.0, 0.75));\n" +
            "    float innerGlow = exp(-pow((dist - 0.80) / 0.09, 2.0)) * (tlMask * 0.10 + brMask * 0.08);\n" +
            "    col.rgb += vec3(innerGlow);\n" +
            "    col.a = clamp(col.a + innerGlow * 0.35, 0.0, 1.0) * aa;\n" +
            "    return half4(col.rgb * col.a, col.a);\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> LEFT_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> RIGHT_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> BLUR_CONFIGURED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final Paint SHADER_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint FALLBACK_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
    private static volatile RuntimeShader sShader;
    private static volatile boolean sShaderInitDone = false;

    static {
        FALLBACK_PAINT.setStyle(Paint.Style.FILL);
        FALLBACK_PAINT.setColor(0x36DCE8F5);
    }

    private static RuntimeShader getShader() {
        if (!sShaderInitDone) {
            sShaderInitDone = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    sShader = new RuntimeShader(AGSL_FROSTED_GLASS);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": RuntimeShader init failed: " + t);
                    sShader = null;
                }
            }
        }
        return sShader;
    }

    private static int dpToPx(View v, float dp) {
        float density = v.getResources() != null ? v.getResources().getDisplayMetrics().density : 3.0f;
        return Math.round(dp * density);
    }

    private static float getInwardOffsetPx(View v) {
        int off = dpToPx(v, INWARD_OFFSET_DP);
        if (LEFT_SHORTCUTS.contains(v)) return off;
        if (RIGHT_SHORTCUTS.contains(v)) return -off;
        return 0f;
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

    private static final ViewOutlineProvider OVAL_BLUR_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            int sizePx = dpToPx(view, CIRCLE_DP);
            int left = Math.round((w - sizePx) * 0.5f + getInwardOffsetPx(view));
            int top = Math.round((h - sizePx) * 0.5f);
            outline.setOval(left, top, left + sizePx, top + sizePx);
        }
    };

    private static void applyNativeBehindBlur(View v) {
        if (v == null || !BLUR_CONFIGURED.add(v)) return;
        try {
            v.setOutlineProvider(OVAL_BLUR_OUTLINE);
            v.setClipToOutline(true);
        } catch (Throwable ignored) {}

        // Enable Vivo/Android native behind-view blur without distorting foreground icon
        String[] boolMethods = {"setWindowBlurAutoClipToOutline", "setBlurEnabled"};
        for (String mn : boolMethods) {
            try {
                Method m = View.class.getMethod(mn, boolean.class);
                m.invoke(v, true);
            } catch (Throwable ignored) {}
        }

        String[] intMethods = {
                "setBackgroundBlurRadius",
                "setWindowBlurRadius",
                "setBlurRadius",
                "setVivoBlurRadius"
        };
        for (String mn : intMethods) {
            try {
                Method m = View.class.getMethod(mn, int.class);
                m.invoke(v, BACKDROP_BLUR_RADIUS);
            } catch (Throwable ignored) {}
        }

        try {
            Method m = View.class.getMethod("setBlurRadius", float.class);
            m.invoke(v, (float) BACKDROP_BLUR_RADIUS);
        } catch (Throwable ignored) {}

        v.invalidateOutline();
    }

    private static void setupQuickToolView(Object qtvObj) {
        if (!(qtvObj instanceof ViewGroup)) return;
        ViewGroup qtv = (ViewGroup) qtvObj;
        qtv.setClipChildren(false);
        qtv.setClipToPadding(false);

        View frameLeft = getFieldView(qtv, "frameLeft");
        View frameRight = getFieldView(qtv, "frameRight");
        if (frameLeft != null && frameLeft.getVisibility() != View.GONE) {
            frameLeft.setVisibility(View.GONE);
        }
        if (frameRight != null && frameRight.getVisibility() != View.GONE) {
            frameRight.setVisibility(View.GONE);
        }

        View leftShortcut = getFieldView(qtv, "leftShortcut");
        View rightShortcut = getFieldView(qtv, "rightShortcut");
        if (leftShortcut != null) {
            LEFT_SHORTCUTS.add(leftShortcut);
            applyNativeBehindBlur(leftShortcut);
            leftShortcut.invalidateOutline();
            leftShortcut.invalidate();
        }
        if (rightShortcut != null) {
            RIGHT_SHORTCUTS.add(rightShortcut);
            applyNativeBehindBlur(rightShortcut);
            rightShortcut.invalidateOutline();
            rightShortcut.invalidate();
        }
    }

    private static void drawFrostedShortcut(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        applyNativeBehindBlur(v);

        int sizePx = dpToPx(v, CIRCLE_DP);
        float left = (w - sizePx) * 0.5f + getInwardOffsetPx(v);
        float top = (h - sizePx) * 0.5f;

        int save = canvas.save();
        canvas.translate(left, top);

        RuntimeShader shader = getShader();
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
            shader.setFloatUniform("uFrostBase", 0.78f, 0.87f, 0.96f, 0.18f);
            shader.setFloatUniform("uRimColor", 0.96f, 0.98f, 1.0f, 0.82f);
            SHADER_PAINT.setShader(shader);
            canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, SHADER_PAINT);
        } else {
            canvas.drawCircle(sizePx * 0.5f, sizePx * 0.5f, sizePx * 0.5f, FALLBACK_PAINT);
        }

        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            if (d != null) {
                int iconSize = Math.round(sizePx * ICON_RATIO);
                int il = (sizePx - iconSize) / 2;
                int it = (sizePx - iconSize) / 2;
                d.setBounds(il, it, il + iconSize, it + iconSize);
                d.setColorFilter(WHITE_FILTER);
                d.setAlpha(255);
                d.draw(canvas);
            }
        }

        canvas.restoreToCount(save);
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
                    "updateShortcutBackground",
                    "updateEditState",
                    "initToThemeEdit"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            setupQuickToolView(param.thisObject);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }

        Class<?> iconCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.ShortcutIcon", cl);
        if (iconCls != null) {
            XposedBridge.log(TAG + ": hooked ShortcutIcon.onDraw in " + tag);
            try {
                XposedBridge.hookAllMethods(iconCls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View
                                && param.args != null
                                && param.args.length > 0
                                && param.args[0] instanceof Canvas) {
                            View v = (View) param.thisObject;
                            if (v.getParent() instanceof ViewGroup) {
                                ViewGroup p = (ViewGroup) v.getParent();
                                p.setClipChildren(false);
                                p.setClipToPadding(false);
                            }
                            drawFrostedShortcut(v, (Canvas) param.args[0]);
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
