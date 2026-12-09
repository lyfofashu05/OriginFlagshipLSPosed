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
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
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
    private static final float ICON_RATIO = 0.82f;
    private static final float INWARD_OFFSET_DP = 10f;
    private static final int BACKDROP_BLUR_RADIUS = 180;

    // Smooth Frosted Liquid Glass overlay (low alpha so real backdrop blur shines through)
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
            "    float grain = (hash(floor(fragCoord * 0.85)) - 0.5) * 0.028;\n" +
            "    float dome = pow(max(0.0, 1.0 - dist * dist), 1.35);\n" +
            "    float smoothBevel = smoothstep(0.58, 0.98, dist);\n" +
            "    vec3 bodyRgb = uFrostBase.rgb + vec3(dome * 0.07 + smoothBevel * 0.09 + grain);\n" +
            "    float bodyAlpha = clamp(uFrostBase.a + smoothBevel * 0.07, 0.0, 0.30);\n" +
            "    vec4 col = vec4(bodyRgb, bodyAlpha);\n" +
            "    float rimBand = exp(-pow((dist - 0.935) / 0.055, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.70, -0.71));\n" +
            "    vec2 brDir = normalize(vec2(0.70, 0.71));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 2.0);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.2);\n" +
            "    float rimWeight = rimBand * (0.18 + tlMask * 0.52 + brMask * 0.42);\n" +
            "    col = mix(col, uRimColor, clamp(rimWeight, 0.0, 0.75));\n" +
            "    float innerGlow = exp(-pow((dist - 0.80) / 0.09, 2.0)) * (tlMask * 0.09 + brMask * 0.07);\n" +
            "    col.rgb += vec3(innerGlow);\n" +
            "    col.a = clamp(col.a + innerGlow * 0.35, 0.0, 1.0) * aa;\n" +
            "    return half4(col.rgb * col.a, col.a);\n" +
            "}\n";

    private static final class CapturedBlurCall {
        final Object receiver;
        final Method method;
        final Object[] args;
        final int viewArgIdx;

        CapturedBlurCall(Object receiver, Method method, Object[] args, int viewArgIdx) {
            this.receiver = receiver;
            this.method = method;
            this.args = args;
            this.viewArgIdx = viewArgIdx;
        }
    }

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> LEFT_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> RIGHT_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> ALL_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> BLUR_LOGGED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<String, CapturedBlurCall> CAPTURED_BLUR_CALLS =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private static volatile Class<?> sDelegatorCls = null;
    private static volatile Object sDelegatorInstance = null;
    private static final ThreadLocal<Boolean> sApplyingBlur = ThreadLocal.withInitial(() -> false);

    private static final Paint SHADER_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint FALLBACK_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
    private static volatile RuntimeShader sShader;
    private static volatile boolean sShaderInitDone = false;

    static {
        FALLBACK_PAINT.setStyle(Paint.Style.FILL);
        FALLBACK_PAINT.setColor(0x30DCE8F5);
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

    private static boolean invokeViewMethod(View v, String name, Class<?> paramType, Object arg, StringBuilder hitLog) {
        try {
            Method m = View.class.getMethod(name, paramType);
            m.setAccessible(true);
            m.invoke(v, arg);
            if (hitLog != null) hitLog.append(name).append("(").append(arg).append(") ");
            return true;
        } catch (Throwable ignored) {
            try {
                Method m = View.class.getDeclaredMethod(name, paramType);
                m.setAccessible(true);
                m.invoke(v, arg);
                if (hitLog != null) hitLog.append(name).append("(").append(arg).append(") ");
                return true;
            } catch (Throwable ignored2) {
                return false;
            }
        }
    }

    private static void setForceRecording(View v, boolean force) {
        if (v == null || sDelegatorCls == null) return;
        try {
            Object vri = XposedHelpers.callMethod(v, "getViewRootImpl");
            if (vri == null) return;
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                if (!"setMaterialForceRecording".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && pts[0].getName().endsWith("ViewRootImpl") && pts[1] == boolean.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, vri, force);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void forceNativeBehindBlur(View v) {
        if (v == null || Boolean.TRUE.equals(sApplyingBlur.get())) return;
        sApplyingBlur.set(true);
        try {
            int sizePx = dpToPx(v, CIRCLE_DP);
            float radiusPx = sizePx * 0.5f;

            v.setOutlineProvider(OVAL_BLUR_OUTLINE);
            v.setClipToOutline(true);

            boolean shouldLog = BLUR_LOGGED.add(v);
            StringBuilder hits = shouldLog ? new StringBuilder() : null;

            // 1. Direct Vivo / Android hidden View backdrop blur APIs
            invokeViewMethod(v, "setWindowBlurAutoClipToOutline", boolean.class, true, hits);
            invokeViewMethod(v, "setBlurMode", int.class, 1, hits);
            invokeViewMethod(v, "setBlurRadius", float.class, (float) BACKDROP_BLUR_RADIUS, hits);
            invokeViewMethod(v, "setBlurRadius", int.class, BACKDROP_BLUR_RADIUS, hits);
            invokeViewMethod(v, "setBlurCornerRadius", float.class, radiusPx, hits);
            invokeViewMethod(v, "setBackgroundBlurRadius", int.class, BACKDROP_BLUR_RADIUS, hits);
            invokeViewMethod(v, "setBackdropBlur", boolean.class, true, hits);

            // 2. Replay VivoMaterialBlurDelegator backdrop blur ONLY (NO setLiquidGlassEffect so icon stays crisp)
            if (sDelegatorCls != null) {
                setForceRecording(v, true);
                List<CapturedBlurCall> calls;
                synchronized (CAPTURED_BLUR_CALLS) {
                    calls = new ArrayList<>(CAPTURED_BLUR_CALLS.values());
                }
                for (CapturedBlurCall c : calls) {
                    try {
                        Object[] cloned = c.args.clone();
                        cloned[c.viewArgIdx] = v;
                        if ("updateWidgetBlurCustomized".equals(c.method.getName())) {
                            Class<?>[] pts = c.method.getParameterTypes();
                            for (int i = 0; i < cloned.length; i++) {
                                if (i == c.viewArgIdx || cloned[i] == null) continue;
                                if (pts[i] == float.class || cloned[i] instanceof Float) {
                                    float fv = ((Float) cloned[i]).floatValue();
                                    if (fv > 1.0f && fv < (float) BACKDROP_BLUR_RADIUS) {
                                        cloned[i] = (float) BACKDROP_BLUR_RADIUS;
                                    }
                                } else if (pts[i] == int.class || cloned[i] instanceof Integer) {
                                    int iv = ((Integer) cloned[i]).intValue();
                                    if (iv > 1 && iv < BACKDROP_BLUR_RADIUS) {
                                        cloned[i] = BACKDROP_BLUR_RADIUS;
                                    }
                                }
                            }
                        }
                        c.method.setAccessible(true);
                        c.method.invoke(c.receiver, cloned);
                        if (hits != null) hits.append("delegator.").append(c.method.getName()).append(" ");
                    } catch (Throwable ignored) {}
                }
                for (Method m : sDelegatorCls.getDeclaredMethods()) {
                    String mn = m.getName();
                    if (mn.contains("BlurRadius") || mn.equals("setMaterialBlurRadius") || mn.equals("setBlurRadius")) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 2 && View.class.isAssignableFrom(pts[0])) {
                            try {
                                m.setAccessible(true);
                                if (pts[1] == float.class) {
                                    m.invoke(sDelegatorInstance, v, (float) BACKDROP_BLUR_RADIUS);
                                    if (hits != null) hits.append("delegator.").append(mn).append("(f) ");
                                } else if (pts[1] == int.class) {
                                    m.invoke(sDelegatorInstance, v, BACKDROP_BLUR_RADIUS);
                                    if (hits != null) hits.append("delegator.").append(mn).append("(i) ");
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                }
                for (Method m : sDelegatorCls.getDeclaredMethods()) {
                    if ("setMaterialCornerRadius".equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                            m.setAccessible(true);
                            m.invoke(sDelegatorInstance, v, radiusPx);
                            if (hits != null) hits.append("delegator.setMaterialCornerRadius ");
                        }
                    }
                }
                setForceRecording(v, false);
            }

            v.invalidateOutline();

            if (shouldLog) {
                XposedBridge.log(TAG + ": blur APIs applied -> [" + (hits.length() > 0 ? hits.toString().trim() : "NONE") + "]");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": forceNativeBehindBlur err: " + t);
        } finally {
            sApplyingBlur.set(false);
        }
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
            ALL_SHORTCUTS.add(leftShortcut);
            forceNativeBehindBlur(leftShortcut);
            leftShortcut.invalidate();
        }
        if (rightShortcut != null) {
            RIGHT_SHORTCUTS.add(rightShortcut);
            ALL_SHORTCUTS.add(rightShortcut);
            forceNativeBehindBlur(rightShortcut);
            rightShortcut.invalidate();
        }
    }

    private static void drawFrostedShortcut(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        if (ALL_SHORTCUTS.add(v)) {
            forceNativeBehindBlur(v);
        }

        int sizePx = dpToPx(v, CIRCLE_DP);
        float left = (w - sizePx) * 0.5f + getInwardOffsetPx(v);
        float top = (h - sizePx) * 0.5f;

        int save = canvas.save();
        canvas.translate(left, top);

        RuntimeShader shader = getShader();
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
            shader.setFloatUniform("uFrostBase", 0.78f, 0.87f, 0.96f, 0.14f);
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

    private static void hookDelegator(ClassLoader cl, String tag) {
        Class<?> delCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl);
        if (delCls == null) return;

        sDelegatorCls = delCls;
        XposedBridge.log(TAG + ": hooked VivoMaterialBlurDelegator in " + tag);

        // Capture ONLY backdrop blur material calls (skip setLiquidGlassEffect so icons stay sharp)
        String[] methodsToCapture = {
                "setMaterial",
                "updateWidgetBlurCustomized"
        };

        for (final String mName : methodsToCapture) {
            try {
                XposedBridge.hookAllMethods(delCls, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sApplyingBlur.get())) return;
                        if (param.args == null || param.args.length == 0) return;

                        int viewIdx = -1;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof View) {
                                viewIdx = i;
                                break;
                            }
                        }
                        if (viewIdx < 0) return;

                        View srcView = (View) param.args[viewIdx];
                        if (ALL_SHORTCUTS.contains(srcView)) return;

                        if (param.thisObject != null) {
                            sDelegatorInstance = param.thisObject;
                        }

                        Member mem = param.method;
                        if (!(mem instanceof Method)) return;

                        CAPTURED_BLUR_CALLS.put(mName,
                                new CapturedBlurCall(param.thisObject, (Method) mem, param.args.clone(), viewIdx));

                        List<View> targets;
                        synchronized (ALL_SHORTCUTS) {
                            targets = new ArrayList<>(ALL_SHORTCUTS);
                        }
                        for (View sv : targets) {
                            BLUR_LOGGED.remove(sv);
                            forceNativeBehindBlur(sv);
                            sv.invalidate();
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void patchClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        hookDelegator(cl, tag);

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
