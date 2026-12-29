package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class HeadsUpPopupHook implements IXposedHookLoadPackage {

    // Default fallback radius; live value comes from RendererTuner.getHeadsUpBlurRadiusPx()
    private static final int SMOOTH_BLUR_RADIUS_PX = 24;

    // Lightweight dynamic AGSL glass surface shader (zero thick rim, zero grey tint)
    private static final String AGSL_DYNAMIC_GLASS =
            "uniform float4 uRect;\n"
          + "uniform float4 uRadii;\n"
          + "uniform float uShift;\n"
          + "half4 main(float2 fragCoord) {\n"
          + "    float2 center = 0.5 * (uRect.xy + uRect.zw);\n"
          + "    float2 halfSize = max(0.5 * (uRect.zw - uRect.xy), float2(1.0));\n"
          + "    float2 p = fragCoord - center;\n"
          + "    float cornerR = (p.x > 0.0)\n"
          + "        ? ((p.y > 0.0) ? uRadii.z : uRadii.y)\n"
          + "        : ((p.y > 0.0) ? uRadii.w : uRadii.x);\n"
          + "    cornerR = min(cornerR, min(halfSize.x, halfSize.y));\n"
          + "    float2 q = abs(p) - halfSize + cornerR;\n"
          + "    float d = min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - cornerR;\n"
          + "    if (d >= 0.0) { return half4(0.0); }\n"
          + "    float distIn = -d;\n"
          + "    float edgeFade = smoothstep(1.0, 4.0, distIn);\n"
          + "    float2 uv = clamp((fragCoord - uRect.xy) / max(uRect.zw - uRect.xy, float2(1.0)), 0.0, 1.0);\n"
          + "    float diag = uv.x * 0.55 + uv.y * 0.85 + uShift;\n"
          + "    float sheen = exp(-pow((diag - 0.52) / 0.32, 2.0)) * 0.11;\n"
          + "    float topDome = pow(1.0 - uv.y, 2.4) * 0.065;\n"
          + "    float body = 0.04;\n"
          + "    float a = clamp((body + sheen + topDome) * edgeFade, 0.0, 0.22);\n"
          + "    float3 col = float3(0.96, 0.98, 1.0) * a;\n"
          + "    return half4(half3(col), half(a));\n"
          + "}\n";

    private static final class PopupGlassState {
        Drawable blurDr;
        int lastW = -1;
        int lastTop = -1;
        int lastBottom = -1;
        int lastAlpha = -1;
        int lastBlurRadius = -1;
        float lastR0 = -1f;
        float lastShift = Float.NaN;
        Object agslShader;
        Paint agslPaint;
        final RectF rect = new RectF();
        final Path path = new Path();
        boolean initScheduled = false;
    }

    private static final Map<View, PopupGlassState> STATES =
            Collections.synchronizedMap(new WeakHashMap<View, PopupGlassState>());
    private static final Map<View, Integer> SAVED_TINT =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final ThreadLocal<Boolean> IN_INTERNAL = new ThreadLocal<>();

    private static volatile Constructor<?> sRtCtor = null;
    private static volatile Method sSetFloat4 = null;
    private static volatile Method sSetFloat1 = null;
    private static volatile boolean sShaderReflectionDone = false;

    private static void initShaderReflection() {
        if (sShaderReflectionDone) return;
        sShaderReflectionDone = true;
        try {
            Class<?> rtCls = Class.forName("android.graphics.RuntimeShader");
            sRtCtor = rtCls.getConstructor(String.class);
            sSetFloat4 = rtCls.getMethod("setFloatUniform", String.class, float.class, float.class, float.class, float.class);
            sSetFloat1 = rtCls.getMethod("setFloatUniform", String.class, float.class);
        } catch (Throwable t) {
            XposedBridge.log("HeadsUpPopupHook -> RuntimeShader reflection failed: " + t);
        }
    }

    private static boolean isStrictlyPinnedRow(Object rowObj) {
        if (!(rowObj instanceof View)) return false;
        View v = (View) rowObj;
        if (!v.isAttachedToWindow() || v.getVisibility() != View.VISIBLE) return false;
        try {
            if (Boolean.TRUE.equals(XposedHelpers.callMethod(rowObj, "isPinned"))) return true;
        } catch (Throwable ignored) {
            try {
                if (XposedHelpers.getBooleanField(rowObj, "mIsPinned")) return true;
            } catch (Throwable ignored2) {}
        }
        return false;
    }

    private static View findStrictlyPinnedRow(Object viewObj) {
        if (!(viewObj instanceof View)) return null;
        Object cur = viewObj;
        for (int depth = 0; depth < 8 && cur instanceof View; depth++) {
            if (cur.getClass().getName().contains("ExpandableNotificationRow")) {
                return isStrictlyPinnedRow(cur) ? (View) cur : null;
            }
            cur = ((View) cur).getParent();
        }
        return null;
    }

    private static float dpToPx(View v, float dp) {
        try {
            return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, v.getResources().getDisplayMetrics());
        } catch (Throwable ignored) {
            return dp * 3f;
        }
    }

    /**
     * Safely initializes BackgroundBlurDrawable & per-view RuntimeShader OUTSIDE of onDraw().
     */
    private static void initGlassStateOnMainLooper(final View bgView) {
        if (bgView == null || !bgView.isAttachedToWindow()) return;
        if (findStrictlyPinnedRow(bgView) == null) return;

        PopupGlassState st = STATES.get(bgView);
        if (st == null) {
            st = new PopupGlassState();
            STATES.put(bgView, st);
        }
        st.initScheduled = false;

        if (st.blurDr == null) {
            try {
                Object vri = XposedHelpers.callMethod(bgView, "getViewRootImpl");
                if (vri != null) {
                    Object drObj = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
                    if (drObj instanceof Drawable) {
                        Drawable dr = (Drawable) drObj;
                        int targetRad = RendererTuner.isTargetEnabled(RendererTuner.TARGET_IVIVOBLUR)
                                ? RendererTuner.getHeadsUpBlurRadiusPx() : 0;
                        try { XposedHelpers.callMethod(dr, "setBlurRadius", targetRad); } catch (Throwable ignored) {}
                        try { XposedHelpers.callMethod(dr, "setColor", 0); } catch (Throwable ignored) {}
                        try { XposedHelpers.callMethod(dr, "enableDrawFallbackColor", RendererTuner.isFallbackColorEnabled()); } catch (Throwable ignored) {}
                        dr.setAlpha(255);
                        dr.setVisible(targetRad > 0, false);
                        st.blurDr = dr;
                        st.lastAlpha = 255;
                        st.lastBlurRadius = targetRad;
                        RendererTuner.recordGate("HeadsUp", "BackgroundBlurDrawable.setBlurRadius", "radius");
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (st.agslShader == null) {
            initShaderReflection();
            if (sRtCtor != null) {
                try {
                    Object shader = sRtCtor.newInstance(AGSL_DYNAMIC_GLASS);
                    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                    p.setShader((Shader) shader);
                    st.agslShader = shader;
                    st.agslPaint = p;
                } catch (Throwable ignored) {}
            }
        }

        bgView.invalidate();
    }

    private static void releaseState(View bgView) {
        if (bgView == null) return;
        PopupGlassState st = STATES.remove(bgView);
        if (st != null && st.blurDr != null) {
            try { XposedHelpers.callMethod(st.blurDr, "setBlurRadius", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(st.blurDr, "setColor", 0); } catch (Throwable ignored) {}
            try { st.blurDr.setAlpha(0); } catch (Throwable ignored) {}
            try { st.blurDr.setVisible(false, false); } catch (Throwable ignored) {}
            st.blurDr = null;
        }
    }

    private static void restoreBgOnUnpin(View bgView) {
        if (bgView == null) return;
        releaseState(bgView);
        Integer oldTint = SAVED_TINT.remove(bgView);
        if (oldTint != null && oldTint != 0) {
            IN_INTERNAL.set(Boolean.TRUE);
            try { XposedHelpers.callMethod(bgView, "setTint", oldTint); } catch (Throwable ignored) {
            } finally { IN_INTERNAL.set(Boolean.FALSE); }
        }
        bgView.invalidate();
    }

    private static void drawRealtimeGlassBg(final View bgView, View row, Canvas canvas) {
        if (bgView == null || row == null || canvas == null) return;
        if (!bgView.isShown() || !row.isShown()) return;

        float effAlpha = bgView.getAlpha() * row.getAlpha();
        if (effAlpha <= 0.02f) return;

        PopupGlassState st = STATES.get(bgView);
        if (st == null || (st.blurDr == null && st.agslShader == null)) {
            if (st == null) {
                st = new PopupGlassState();
                STATES.put(bgView, st);
            }
            if (!st.initScheduled) {
                st.initScheduled = true;
                bgView.post(new Runnable() {
                    @Override
                    public void run() {
                        initGlassStateOnMainLooper(bgView);
                    }
                });
            }
            return;
        }

        int w = bgView.getWidth();
        int h = bgView.getHeight();
        if (w <= 0 || h <= 0) return;

        int top = 0;
        int bottom = h;
        try {
            int clipTop = XposedHelpers.getIntField(bgView, "mClipTopAmount");
            if (clipTop > 0 && clipTop < h) top = clipTop;
        } catch (Throwable ignored) {}
        try {
            int actualH = XposedHelpers.getIntField(bgView, "mActualHeight");
            if (actualH > 0) bottom = actualH;
        } catch (Throwable ignored) {}
        try {
            int clipBottom = XposedHelpers.getIntField(bgView, "mClipBottomAmount");
            if (clipBottom > 0) bottom -= clipBottom;
        } catch (Throwable ignored) {}

        if (bottom <= top + 2) return;

        float[] radii = null;
        try {
            Object rObj = XposedHelpers.getObjectField(bgView, "mCornerRadii");
            if (rObj instanceof float[] && ((float[]) rObj).length == 8) {
                float[] arr = (float[]) rObj;
                for (float r : arr) {
                    if (r > 1f) {
                        radii = arr;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        float fallbackR = dpToPx(bgView, 24f);
        float r0 = (radii != null) ? radii[0] : fallbackR;

        boolean geomChanged = (st.lastW != w || st.lastTop != top || st.lastBottom != bottom || Math.abs(st.lastR0 - r0) > 0.5f);
        int alphaInt = Math.max(0, Math.min(255, Math.round(effAlpha * 255f)));

        // 1. Draw cached BackgroundBlurDrawable (mutate bounds/radius/alpha ONLY when changed!)
        if (st.blurDr != null) {
            int targetRad = RendererTuner.isTargetEnabled(RendererTuner.TARGET_IVIVOBLUR)
                    ? RendererTuner.getHeadsUpBlurRadiusPx() : 0;
            if (st.lastBlurRadius != targetRad) {
                try { XposedHelpers.callMethod(st.blurDr, "setBlurRadius", targetRad); } catch (Throwable ignored) {}
                st.blurDr.setVisible(targetRad > 0, false);
                st.lastBlurRadius = targetRad;
            }
            if (targetRad > 0) {
                if (geomChanged) {
                    if (radii != null) {
                        try { XposedHelpers.callMethod(st.blurDr, "setCornerRadius", radii[0], radii[2], radii[6], radii[4]); }
                        catch (Throwable ignored) {
                            try { XposedHelpers.callMethod(st.blurDr, "setCornerRadius", r0); } catch (Throwable ignored2) {}
                        }
                    } else {
                        try { XposedHelpers.callMethod(st.blurDr, "setCornerRadius", fallbackR); } catch (Throwable ignored) {}
                    }
                    st.blurDr.setBounds(0, top, w, bottom);
                }
                if (Math.abs(st.lastAlpha - alphaInt) >= 4) {
                    st.blurDr.setAlpha(alphaInt);
                    st.lastAlpha = alphaInt;
                }
                st.blurDr.draw(canvas);
            }
        }

        // 2. Draw per-view dynamic AGSL glass sheen (update uniforms ONLY when geometry or motion changes)
        if (st.agslShader != null && st.agslPaint != null && sSetFloat4 != null && sSetFloat1 != null) {
            try {
                float shift = (row.getTranslationY() + row.getTranslationX() * 0.5f) / Math.max(h, 200f) * 0.25f;
                if (geomChanged) {
                    float tl = (radii != null) ? radii[0] : fallbackR;
                    float tr = (radii != null) ? radii[2] : fallbackR;
                    float br = (radii != null) ? radii[4] : fallbackR;
                    float bl = (radii != null) ? radii[6] : fallbackR;

                    sSetFloat4.invoke(st.agslShader, "uRect", 0f, (float) top, (float) w, (float) bottom);
                    sSetFloat4.invoke(st.agslShader, "uRadii", tl, tr, br, bl);

                    st.rect.set(0f, top, w, bottom);
                    st.path.reset();
                    if (radii != null) {
                        st.path.addRoundRect(st.rect, radii, Path.Direction.CW);
                    } else {
                        st.path.addRoundRect(st.rect, fallbackR, fallbackR, Path.Direction.CW);
                    }
                }
                if (geomChanged || Float.isNaN(st.lastShift) || Math.abs(st.lastShift - shift) > 0.004f) {
                    sSetFloat1.invoke(st.agslShader, "uShift", shift);
                    st.lastShift = shift;
                }
                st.agslPaint.setAlpha(alphaInt);
                canvas.drawPath(st.path, st.agslPaint);
            } catch (Throwable ignored) {}
        }

        if (geomChanged) {
            st.lastW = w;
            st.lastTop = top;
            st.lastBottom = bottom;
            st.lastR0 = r0;
        }
    }

    private static void clearTintOnPinnedBg(final View bgView) {
        if (bgView == null) return;
        try {
            int curTint = XposedHelpers.getIntField(bgView, "mTintColor");
            if (!SAVED_TINT.containsKey(bgView) && curTint != 0) SAVED_TINT.put(bgView, curTint);
            XposedHelpers.setIntField(bgView, "mTintColor", 0);
        } catch (Throwable ignored) {}
        try {
            Object drObj = XposedHelpers.getObjectField(bgView, "mBackground");
            if (drObj instanceof Drawable) {
                ((Drawable) drObj).clearColorFilter();
                try { ((Drawable) drObj).setTintList(null); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        bgView.post(new Runnable() {
            @Override
            public void run() {
                initGlassStateOnMainLooper(bgView);
            }
        });
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!FlagshipPrefs.isEnabled(FlagshipPrefs.BASE_MASTER, true) || !FlagshipPrefs.isModuleEnabled(FlagshipPrefs.BASE_HEADSUP_GLASS, true)) return;
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Track ONLY setPinned (never touches QS/Shade/Lockscreen)
        Class<?> expRowCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", cl
        );
        if (expRowCls != null) {
            try {
                XposedBridge.hookAllMethods(expRowCls, "setPinned", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        View row = (View) param.thisObject;
                        boolean pinned = (param.args != null && param.args.length > 0 && Boolean.TRUE.equals(param.args[0]));
                        for (String f : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                            try {
                                Object bg = XposedHelpers.getObjectField(row, f);
                                if (bg instanceof View) {
                                    if (pinned) clearTintOnPinnedBg((View) bg);
                                    else restoreBgOnUnpin((View) bg);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. Skip VivoNotificationBlurController's stock popup blur ONLY when strictly pinned
        Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
        if (notifBlurCtrl != null) {
            try {
                XposedBridge.hookAllMethods(notifBlurCtrl, "updateBlurVisible", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && findStrictlyPinnedRow(param.args[0]) != null) {
                            param.setResult(0);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            XC_MethodHook skipVoidIfPinned = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && findStrictlyPinnedRow(param.args[0]) != null) {
                        param.setResult(null);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "setMaterialRegion", skipVoidIfPinned); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBlurCtrl, "animateBlurFromLightToDark", skipVoidIfPinned); hooks++; } catch (Throwable ignored) {}
        }

        // 3. NotificationBackgroundView: zero-mutation onDraw render behind stock rims
        Class<?> notifBgView = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
        );
        if (notifBgView != null) {
            try {
                XposedBridge.hookAllMethods(notifBgView, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        View bgView = (View) param.thisObject;
                        View pinnedRow = findStrictlyPinnedRow(bgView);
                        if (pinnedRow != null) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                                drawRealtimeGlassBg(bgView, pinnedRow, (Canvas) param.args[0]);
                            }
                        } else if (STATES.containsKey(bgView)) {
                            bgView.post(new Runnable() {
                                @Override
                                public void run() {
                                    restoreBgOnUnpin(bgView);
                                }
                            });
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            XC_MethodHook zeroTintIfPinned = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(IN_INTERNAL.get())) return;
                    if (findStrictlyPinnedRow(param.thisObject) != null
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof Integer) {
                        int incoming = (Integer) param.args[0];
                        if (incoming != 0 && param.thisObject instanceof View) {
                            SAVED_TINT.put((View) param.thisObject, incoming);
                        }
                        param.args[0] = 0;
                    }
                }
            };
            try { XposedBridge.hookAllMethods(notifBgView, "setTint", zeroTintIfPinned); hooks++; } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(notifBgView, "setTintColor", zeroTintIfPinned); hooks++; } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(notifBgView, "onDetachedFromWindow", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) releaseState((View) param.thisObject);
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(notifBgView, "onVisibilityChanged", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View && param.args != null && param.args.length >= 2
                                && param.args[1] instanceof Integer && ((Integer) param.args[1]) != View.VISIBLE) {
                            releaseState((View) param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        XposedBridge.log("HeadsUpPopupHook -> deadlock-free AGSL glass + 42px blur loaded (hooks=" + hooks + ")");
    }
}
