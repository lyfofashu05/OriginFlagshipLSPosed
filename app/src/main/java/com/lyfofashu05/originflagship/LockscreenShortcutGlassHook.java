package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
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
    private static final float INWARD_MARGIN_DP = 10f;
    private static final float BOTTOM_MARGIN_DP = 18f;

    // Ultra-clear AGSL rim + smooth bevel overlay (almost zero milky tint so 100% real widget blur shows)
    private static final String AGSL_WIDGET_GLASS_RIM =
            "uniform vec2 uSize;\n" +
            "uniform vec4 uFrostBase;\n" +
            "uniform vec4 uRimColor;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.96, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    float smoothBevel = smoothstep(0.65, 0.98, dist);\n" +
            "    vec4 col = vec4(uFrostBase.rgb, clamp(uFrostBase.a + smoothBevel * 0.05, 0.0, 0.16));\n" +
            "    float rimBand = exp(-pow((dist - 0.945) / 0.045, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.70, -0.71));\n" +
            "    vec2 brDir = normalize(vec2(0.70, 0.71));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 2.2);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.2);\n" +
            "    float rimWeight = rimBand * (0.20 + tlMask * 0.52 + brMask * 0.42);\n" +
            "    col = mix(col, uRimColor, clamp(rimWeight, 0.0, 0.78));\n" +
            "    col.a *= aa;\n" +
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
    private static final Set<View> SIZED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<String, CapturedBlurCall> CAPTURED_VIEW_BLUR =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private static volatile boolean sViewMaterialHooked = false;
    private static final Map<String, CapturedBlurCall> CAPTURED_BLUR_CALLS =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private static volatile Class<?> sDelegatorCls = null;
    private static volatile Object sDelegatorInstance = null;
    private static final ThreadLocal<Boolean> sApplyingBlur = ThreadLocal.withInitial(() -> false);

    private static final Paint SHADER_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final PorterDuffColorFilter WHITE_FILTER =
            new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
    private static volatile RuntimeShader sShader;
    private static volatile boolean sShaderInitDone = false;

    private static RuntimeShader getShader() {
        if (!sShaderInitDone) {
            sShaderInitDone = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    sShader = new RuntimeShader(AGSL_WIDGET_GLASS_RIM);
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

    private static final ViewOutlineProvider FULL_OVAL_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            outline.setOval(0, 0, w, h);
        }
    };

    private static void ensureShortcutBoundsAndBg(View v, boolean isLeft) {
        if (v == null) return;
        int sizePx = dpToPx(v, CIRCLE_DP);
        int inwardPx = dpToPx(v, INWARD_MARGIN_DP);

        if (SIZED_SHORTCUTS.add(v)) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = sizePx;
                lp.height = sizePx;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    int bottomPx = dpToPx(v, BOTTOM_MARGIN_DP);
                    mlp.bottomMargin += bottomPx;
                    if (isLeft) {
                        mlp.setMarginStart(mlp.getMarginStart() + inwardPx);
                    } else {
                        mlp.setMarginEnd(mlp.getMarginEnd() + inwardPx);
                    }
                }
                v.setLayoutParams(lp);
            }
            v.setPadding(0, 0, 0, 0);

            // Non-null oval background is required for Vivo RenderNode backdrop blur to render
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0x01FFFFFF);
            v.setBackground(bg);

            v.setOutlineProvider(FULL_OVAL_OUTLINE);
            v.setClipToOutline(true);
        }
    }

    private static void enableLockscreenRecording(View v) {
        if (v == null || sDelegatorCls == null) return;
        try {
            Object vri = XposedHelpers.callMethod(v, "getViewRootImpl");
            if (vri == null) return;
            for (Method m : sDelegatorCls.getDeclaredMethods()) {
                String mn = m.getName();
                if (!"setMaterialForceRecording".equals(mn) && !"setMaterialInLockscreenScenario".equals(mn)) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 2 && pts[0].getName().endsWith("ViewRootImpl") && pts[1] == boolean.class) {
                    m.setAccessible(true);
                    m.invoke(sDelegatorInstance, vri, true);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyWidgetGradeBlur(View v) {
        if (v == null || Boolean.TRUE.equals(sApplyingBlur.get())) return;
        sApplyingBlur.set(true);
        try {
            int sizePx = dpToPx(v, CIRCLE_DP);
            float radiusPx = sizePx * 0.5f;

            v.setOutlineProvider(FULL_OVAL_OUTLINE);
            v.setClipToOutline(true);

            // Direct Vivo View native backdrop blur APIs (works even without widgets)
            try {
                Method m = View.class.getMethod("setWindowBlurAutoClipToOutline", boolean.class);
                m.invoke(v, true);
            } catch (Throwable ignored) {}
            try {
                Method m = View.class.getMethod("enableMaterialClipWhenBlend", boolean.class);
                m.invoke(v, true);
            } catch (Throwable ignored) {}
            List<CapturedBlurCall> vCalls;
            synchronized (CAPTURED_VIEW_BLUR) {
                vCalls = new ArrayList<>(CAPTURED_VIEW_BLUR.values());
            }
            enableLockscreenRecording(v);
            if (vCalls.isEmpty()) {
                // Direct fallback using captured Vivo lockscreen FrameLayout material params
                try {
                    Method m = View.class.getMethod("setMaterialCustomized",
                            float.class, float.class, int.class, float.class, int.class,
                            int.class, float.class, int.class, int.class, float.class,
                            int.class, float.class, int.class, int.class);
                    m.invoke(v, 0.12f, 0.0f, -1, 0.12f, 10, -2829100, 0.2f, 4, -16777216, 0.0f, 0, 1.0f, 0, 0);
                } catch (Throwable ignored) {}
            } else {
                for (CapturedBlurCall vc : vCalls) {
                    try {
                        vc.method.setAccessible(true);
                        vc.method.invoke(v, vc.args.clone());
                    } catch (Throwable ignored) {}
                }
            }
            // Boost blur radius after setMaterialCustomized so blur is strong & visible
            try {
                Method m = View.class.getMethod("setMaterialBlurRadius", float.class);
                m.invoke(v, 150f);
            } catch (Throwable ignored) {}
            try {
                Method m = View.class.getMethod("setMaterialForceUpdateBg", boolean.class);
                m.invoke(v, true);
            } catch (Throwable ignored) {}
            try {
                Method m = View.class.getMethod("setMaterialCornerRadius", float.class);
                m.invoke(v, radiusPx);
            } catch (Throwable ignored) {}
            try {
                Method m = View.class.getMethod("setMaterialAlpha", float.class);
                m.invoke(v, 1.0f);
            } catch (Throwable ignored) {}
            try {
                Method m = View.class.getMethod("setMaterialForceUpdateBg", boolean.class);
                m.invoke(v, true);
            } catch (Throwable ignored) {}

            if (sDelegatorCls != null) {
                enableLockscreenRecording(v);
                List<CapturedBlurCall> calls;
                synchronized (CAPTURED_BLUR_CALLS) {
                    calls = new ArrayList<>(CAPTURED_BLUR_CALLS.values());
                }
                for (CapturedBlurCall c : calls) {
                    try {
                        Object[] cloned = c.args.clone();
                        cloned[c.viewArgIdx] = v;
                        c.method.setAccessible(true);
                        c.method.invoke(c.receiver, cloned);
                    } catch (Throwable ignored) {}
                }
                for (Method m : sDelegatorCls.getDeclaredMethods()) {
                    if ("setMaterialCornerRadius".equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 2 && View.class.isAssignableFrom(pts[0]) && pts[1] == float.class) {
                            m.setAccessible(true);
                            m.invoke(sDelegatorInstance, v, radiusPx);
                        }
                    }
                }
                // keep lockscreen layer recording enabled
            }

            v.invalidateOutline();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": applyWidgetGradeBlur err: " + t);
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
        if (frameLeft != null && frameLeft.getVisibility() != View.VISIBLE) {
            frameLeft.setVisibility(View.VISIBLE);
        }
        if (frameRight != null && frameRight.getVisibility() != View.VISIBLE) {
            frameRight.setVisibility(View.VISIBLE);
        }

        View leftShortcut = getFieldView(qtv, "leftShortcut");
        View rightShortcut = getFieldView(qtv, "rightShortcut");
        if (leftShortcut != null) {
            LEFT_SHORTCUTS.add(leftShortcut);
            ALL_SHORTCUTS.add(leftShortcut);
            ensureShortcutBoundsAndBg(leftShortcut, true);
            applyWidgetGradeBlur(leftShortcut);
            leftShortcut.invalidate();
        }
        if (rightShortcut != null) {
            RIGHT_SHORTCUTS.add(rightShortcut);
            ALL_SHORTCUTS.add(rightShortcut);
            ensureShortcutBoundsAndBg(rightShortcut, false);
            applyWidgetGradeBlur(rightShortcut);
            rightShortcut.invalidate();
        }
    }

    private static void drawShortcutContent(View v, Canvas canvas) {
        if (v == null || canvas == null) return;
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 || h <= 0) return;

        int sizePx = Math.min(w, h);
        float left = (w - sizePx) * 0.5f;
        float top = (h - sizePx) * 0.5f;

        int save = canvas.save();
        canvas.translate(left, top);

        RuntimeShader shader = getShader();
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("uSize", (float) sizePx, (float) sizePx);
            shader.setFloatUniform("uFrostBase", 0.85f, 0.92f, 0.98f, 0.06f);
            shader.setFloatUniform("uRimColor", 0.96f, 0.98f, 1.0f, 0.82f);
            SHADER_PAINT.setShader(shader);
            canvas.drawRect(0f, 0f, (float) sizePx, (float) sizePx, SHADER_PAINT);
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
        try {
            StringBuilder sb = new StringBuilder();
            for (Method dm : delCls.getDeclaredMethods()) {
                sb.append(dm.getName()).append("(");
                Class<?>[] pts = dm.getParameterTypes();
                for (int i = 0; i < pts.length; i++) {
                    if (i > 0) sb.append(",");
                    sb.append(pts[i].getSimpleName());
                }
                sb.append(") | ");
            }
            XposedBridge.log(TAG + ": DelegatorMethods -> " + sb.toString());
        } catch (Throwable ignored) {}
        try {
            StringBuilder vsb = new StringBuilder();
            for (Method vm : View.class.getDeclaredMethods()) {
                String n = vm.getName().toLowerCase();
                if (n.contains("blur") || n.contains("material")) {
                    vsb.append(vm.getName()).append("(");
                    Class<?>[] pts = vm.getParameterTypes();
                    for (int i = 0; i < pts.length; i++) {
                        if (i > 0) vsb.append(",");
                        vsb.append(pts[i].getSimpleName());
                    }
                    vsb.append(") | ");
                }
            }
            XposedBridge.log(TAG + ": ViewBlurMethods -> " + vsb.toString());
        } catch (Throwable ignored) {}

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

                        boolean isNew = !CAPTURED_BLUR_CALLS.containsKey(mName);
                        CAPTURED_BLUR_CALLS.put(mName,
                                new CapturedBlurCall(param.thisObject, (Method) mem, param.args.clone(), viewIdx));

                        if (isNew) {
                            XposedBridge.log(TAG + ": captured widget " + mName + " args=" + Arrays.toString(param.args));
                        }

                        List<View> targets;
                        synchronized (ALL_SHORTCUTS) {
                            targets = new ArrayList<>(ALL_SHORTCUTS);
                        }
                        for (View sv : targets) {
                            applyWidgetGradeBlur(sv);
                            sv.invalidate();
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void ungateBlurMethods(ClassLoader cl, String tag) {
        String[][] gates = {
                {"com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade", "isSupportRTBlur"},
                {"com.vivo.fastrenderengine.utils.EngineDebugUtils", "isSupportDrawBlurNode"},
                {"com.vivo.systemuiplugin.keyguard.theme.ExportInfo", "isSupportBlur"},
                {"com.vivo.systemuiplugin.systemui.animation.OriginOSAnimationController", "isSupportRealtimeBlurSwitch"},
                {"com.vivo.island.animation.IslandAnimationConfigUtils", "isSupportRealtimeBlurSwitch"}
        };
        for (final String[] g : gates) {
            Class<?> cls = XposedHelpers.findClassIfExists(g[0], cl);
            if (cls == null) continue;
            try {
                XposedBridge.hookAllMethods(cls, g[1], new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.getResult() instanceof Boolean && !((Boolean) param.getResult())) {
                            param.setResult(true);
                        }
                    }
                });
                XposedBridge.log(TAG + ": ungated " + g[0] + "." + g[1] + " in " + tag);
            } catch (Throwable ignored) {}
        }
    }

    private static void patchClassLoader(ClassLoader cl, String tag) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        ungateBlurMethods(cl, tag);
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
                XposedBridge.hookAllMethods(iconCls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            final View sv = (View) param.thisObject;
                            sv.post(new Runnable() {
                                @Override
                                public void run() {
                                    applyWidgetGradeBlur(sv);
                                    sv.invalidate();
                                }
                            });
                        }
                    }
                });
            } catch (Throwable ignored) {}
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
                            drawShortcutContent(v, (Canvas) param.args[0]);
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void hookViewMaterialApi() {
        if (sViewMaterialHooked) return;
        sViewMaterialHooked = true;
        String[] viewMethods = {"setMaterial", "setMaterialCustomized", "setMaterialForce"};
        for (final String mName : viewMethods) {
            try {
                XposedBridge.hookAllMethods(View.class, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sApplyingBlur.get())) return;
                        if (!(param.thisObject instanceof View)) return;
                        View srcView = (View) param.thisObject;
                        if (ALL_SHORTCUTS.contains(srcView)) return;
                        if (param.args == null || param.args.length == 0) return;

                        // Skip clear/disable calls like setMaterial(0, ...)
                        if (param.args[0] instanceof Integer && ((Integer) param.args[0]) <= 0) return;
                        if (param.args[0] instanceof Float && ((Float) param.args[0]) <= 0f) return;

                        Member mem = param.method;
                        if (!(mem instanceof Method)) return;

                        String key = mName + "_" + param.args.length;
                        boolean isNew = !CAPTURED_VIEW_BLUR.containsKey(key);
                        CAPTURED_VIEW_BLUR.put(key,
                                new CapturedBlurCall(null, (Method) mem, param.args.clone(), -1));

                        if (isNew) {
                            XposedBridge.log(TAG + ": captured View." + mName
                                    + " from " + srcView.getClass().getSimpleName()
                                    + " args=" + Arrays.toString(param.args));
                        }

                        List<View> targets;
                        synchronized (ALL_SHORTCUTS) {
                            targets = new ArrayList<>(ALL_SHORTCUTS);
                        }
                        for (View sv : targets) {
                            applyWidgetGradeBlur(sv);
                            sv.invalidate();
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
        XposedBridge.log(TAG + ": hooked android.view.View material blur APIs");
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!"com.android.systemui".equals(pkg) && !"com.vivo.systemuiplugin".equals(pkg)) return;

        hookViewMaterialApi();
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
