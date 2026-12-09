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
import java.lang.reflect.Method;
import java.util.Arrays;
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
    private static final float INWARD_MARGIN_DP = 10f;
    private static final float BOTTOM_MARGIN_DP = 18f;
    private static final float REAL_BLUR_RADIUS = 0.37f;

    private static final String AGSL_SMOOTH_RIM =
            "uniform vec2 uSize;\n" +
            "uniform vec4 uRimColor;\n" +
            "half4 main(vec2 fragCoord) {\n" +
            "    vec2 center = uSize * 0.5;\n" +
            "    float radius = min(uSize.x, uSize.y) * 0.5;\n" +
            "    vec2 p = (fragCoord - center) / max(radius, 1.0);\n" +
            "    float dist = length(p);\n" +
            "    float aa = 1.0 - smoothstep(0.96, 1.0, dist);\n" +
            "    if (aa <= 0.001) return half4(0.0);\n" +
            "    vec2 dir = dist > 0.0001 ? normalize(p) : vec2(0.0, -1.0);\n" +
            "    float smoothBevel = smoothstep(0.62, 0.98, dist) * 0.10;\n" +
            "    float rimBand = exp(-pow((dist - 0.945) / 0.048, 2.0));\n" +
            "    vec2 tlDir = normalize(vec2(-0.70, -0.71));\n" +
            "    vec2 brDir = normalize(vec2(0.70, 0.71));\n" +
            "    float tlMask = pow(max(0.0, dot(dir, tlDir)), 2.0);\n" +
            "    float brMask = pow(max(0.0, dot(dir, brDir)), 2.2);\n" +
            "    float rimWeight = rimBand * (0.22 + tlMask * 0.52 + brMask * 0.42);\n" +
            "    float a = clamp(smoothBevel + rimWeight * uRimColor.a, 0.0, 0.85) * aa;\n" +
            "    return half4(uRimColor.rgb * a, a);\n" +
            "}\n";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> SIZED_SHORTCUTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<View> LOGGED_BLUR_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile Class<?> sDelegatorCls = null;
    private static volatile Object sDelegatorInstance = null;
    private static volatile boolean sViewMaterialHooked = false;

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
                    sShader = new RuntimeShader(AGSL_SMOOTH_RIM);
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

    private static void applyNativeMaterialBlur(View v) {
        if (v == null) return;
        float radiusPx = dpToPx(v, CIRCLE_DP) * 0.5f;
        boolean shouldLog = LOGGED_BLUR_VIEWS.add(v);
        StringBuilder status = shouldLog ? new StringBuilder() : null;

        v.setOutlineProvider(FULL_OVAL_OUTLINE);
        v.setClipToOutline(true);

        try {
            Method m = View.class.getMethod("setWindowBlurAutoClipToOutline", boolean.class);
            m.invoke(v, true);
            if (status != null) status.append("autoClip=ok ");
        } catch (Throwable t) {
            if (status != null) status.append("autoClip=err(").append(t.getClass().getSimpleName()).append(") ");
        }

        try {
            Method m = View.class.getMethod("enableMaterialClipWhenBlend", boolean.class);
            m.invoke(v, true);
            if (status != null) status.append("clipBlend=ok ");
        } catch (Throwable t) {
            if (status != null) status.append("clipBlend=err(").append(t.getClass().getSimpleName()).append(") ");
        }

        try {
            Method m = View.class.getMethod("setMaterialCornerRadius", float.class);
            m.invoke(v, radiusPx);
            if (status != null) status.append("cornerR=").append(radiusPx).append(" ");
        } catch (Throwable t) {
            if (status != null) status.append("cornerR=err(").append(t.getClass().getSimpleName()).append(") ");
        }

        try {
            Method m = View.class.getMethod("setMaterialCustomized",
                    float.class, float.class, int.class, float.class, int.class,
                    int.class, float.class, int.class, float.class, int.class);
            m.invoke(v, REAL_BLUR_RADIUS, 45.0f, 0xFF000000, 0.0f, 0, 0xFF000000, 0.0f, 0, 1.0f, 0);
            if (status != null) status.append("viewCust10=ok ");
        } catch (Throwable t) {
            if (status != null) status.append("viewCust10=err(").append(t.getClass().getSimpleName()).append(":").append(t.getMessage()).append(") ");
        }

        try {
            Method m = View.class.getMethod("setMaterialForceUpdateBg", boolean.class);
            m.invoke(v, true);
            if (status != null) status.append("forceBg=ok ");
        } catch (Throwable t) {
            if (status != null) status.append("forceBg=err(").append(t.getClass().getSimpleName()).append(") ");
        }

        if (sDelegatorCls != null) {
            try {
                Object vri = XposedHelpers.callMethod(v, "getViewRootImpl");
                if (vri != null) {
                    for (Method dm : sDelegatorCls.getDeclaredMethods()) {
                        String mn = dm.getName();
                        Class<?>[] pts = dm.getParameterTypes();
                        if (("setMaterialForceRecording".equals(mn) || "setMaterialInLockscreenScenario".equals(mn))
                                && pts.length == 2 && pts[0].getName().endsWith("ViewRootImpl") && pts[1] == boolean.class) {
                            dm.setAccessible(true);
                            dm.invoke(sDelegatorInstance, vri, true);
                        }
                    }
                    if (status != null) status.append("vriRec=ok ");
                } else if (status != null) {
                    status.append("vri=null ");
                }
            } catch (Throwable t) {
                if (status != null) status.append("vri=err(").append(t.getClass().getSimpleName()).append(") ");
            }
        }

        v.invalidateOutline();
        if (shouldLog) {
            XposedBridge.log(TAG + ": applyBlur(" + v.getClass().getSimpleName() + ") -> " + status.toString().trim());
        }
    }

    private static void setupShortcutView(View v, boolean isLeft) {
        if (v == null) return;
        int sizePx = dpToPx(v, CIRCLE_DP);
        int inwardPx = dpToPx(v, INWARD_MARGIN_DP);
        int bottomPx = dpToPx(v, BOTTOM_MARGIN_DP);

        if (SIZED_SHORTCUTS.add(v)) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = sizePx;
                lp.height = sizePx;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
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

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0x01FFFFFF);
            v.setBackground(bg);
        }

        applyNativeMaterialBlur(v);
        v.invalidate();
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

        setupShortcutView(getFieldView(qtv, "leftShortcut"), true);
        setupShortcutView(getFieldView(qtv, "rightShortcut"), false);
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
            shader.setFloatUniform("uRimColor", 0.96f, 0.98f, 1.0f, 0.80f);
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
                        if (!(param.thisObject instanceof View)) return;
                        View srcView = (View) param.thisObject;
                        if (!SIZED_SHORTCUTS.contains(srcView) && param.args != null && param.args.length > 0) {
                            if (param.args[0] instanceof Float && ((Float) param.args[0]) > 0.25f) {
                                XposedBridge.log(TAG + ": non-trivial View." + mName
                                        + " on " + srcView.getClass().getSimpleName()
                                        + " args=" + Arrays.toString(param.args));
                            }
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
            XposedBridge.log(TAG + ": hooked ShortcutIcon in " + tag);
            try {
                XposedBridge.hookAllMethods(iconCls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            final View sv = (View) param.thisObject;
                            sv.post(new Runnable() {
                                @Override
                                public void run() {
                                    applyNativeMaterialBlur(sv);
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
