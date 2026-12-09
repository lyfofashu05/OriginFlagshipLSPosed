package com.lyfofashu05.originflagship;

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
import android.widget.ImageView;

import java.lang.reflect.Field;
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
    private static final float ICON_RATIO = 0.72f;

    // Smooth Frosted Liquid Glass: soft frosted body + smooth bevel + smooth rim highlight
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
            "    float grain = (hash(floor(fragCoord * 0.85)) - 0.5) * 0.035;\n" +
            "    float dome = pow(max(0.0, 1.0 - dist * dist), 1.35);\n" +
            "    float smoothBevel = smoothstep(0.58, 0.98, dist);\n" +
            "    vec3 bodyRgb = uFrostBase.rgb + vec3(dome * 0.09 + smoothBevel * 0.10 + grain);\n" +
            "    float bodyAlpha = clamp(uFrostBase.a + smoothBevel * 0.08, 0.0, 0.48);\n" +
            "    vec4 col = vec4(bodyRgb, bodyAlpha);\n" +
            "    float rimBand = exp(-pow((dist - 0.935) / 0.055, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.70, -0.71));\n" +
            "    vec2 brDir = normalize(vec2(0.70, 0.71));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 2.0);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.2);\n" +
            "    float rimWeight = rimBand * (0.22 + tlMask * 0.48 + brMask * 0.38);\n" +
            "    col = mix(col, uRimColor, clamp(rimWeight, 0.0, 0.72));\n" +
            "    float innerGlow = exp(-pow((dist - 0.80) / 0.09, 2.0)) * (tlMask * 0.10 + brMask * 0.08);\n" +
            "    col.rgb += vec3(innerGlow);\n" +
            "    col.a = clamp(col.a + innerGlow * 0.35, 0.0, 1.0) * aa;\n" +
            "    return half4(col.rgb * col.a, col.a);\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final Paint SHADER_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint FALLBACK_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
    private static volatile RuntimeShader sShader;
    private static volatile boolean sShaderInitDone = false;

    static {
        FALLBACK_PAINT.setStyle(Paint.Style.FILL);
        FALLBACK_PAINT.setColor(0x45DCE8F5);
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

    private static void hideStockFrames(Object qtvObj) {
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
    }

    private static void drawFrostedShortcut(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        int sizePx = dpToPx(v, CIRCLE_DP);
        float left = (w - sizePx) * 0.5f;
        float top = (h - sizePx) * 0.5f;

        int save = canvas.save();
        canvas.translate(left, top);

        RuntimeShader shader = getShader();
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
            shader.setFloatUniform("uFrostBase", 0.78f, 0.87f, 0.96f, 0.28f);
            shader.setFloatUniform("uRimColor", 0.96f, 0.98f, 1.0f, 0.80f);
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
                    "updateShortcutBackground",
                    "updateEditState",
                    "initToThemeEdit"
            };
            for (final String m : methods) {
                try {
                    XposedBridge.hookAllMethods(qtvCls, m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            hideStockFrames(param.thisObject);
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
