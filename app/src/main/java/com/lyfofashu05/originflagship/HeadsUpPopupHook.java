package com.lyfofashu05.originflagship;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class HeadsUpPopupHook implements IXposedHookLoadPackage {

    // Smooth creamy glass blur radius backed by Vivo multi-pass blurLevel (zero 4-tap Kawase dot-grid)
    private static final int POPUP_BLUR_RADIUS_PX = 82;
    private static final int POPUP_BLUR_COLOR = 0x00000000;

    // Curved-glass AGSL optical refraction & chromatic dispersion inside the card (preserves stock outer rim)
    private static final String AGSL_REFRACTION_SHADER =
            "uniform float4 uRect;\n"
          + "uniform float4 uRadii;\n"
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
          + "    float innerMask = smoothstep(2.5, 6.0, distIn);\n"
          + "    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);\n"
          + "    float2 grad = (max(q.x, q.y) > 0.0)\n"
          + "        ? normalize(max(q, 0.0) + float2(0.0001)) * s\n"
          + "        : ((q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y));\n"
          + "    float curvature = (max(q.x, q.y) > 0.0) ? 1.35 : 0.90;\n"
          + "    float2 lightTop = normalize(float2(-0.52, -0.85));\n"
          + "    float2 lightBot = normalize(float2(0.46, 0.89));\n"
          + "    float primary = pow(max(dot(grad, lightTop), 0.0), 1.35);\n"
          + "    float bounce  = pow(max(dot(grad, lightBot), 0.0), 1.75) * 0.68;\n"
          + "    float dirLight = (0.34 + 0.78 * primary + bounce) * curvature;\n"
          + "    float causticEdge = exp(-pow((distIn - 7.5) / 5.2, 2.0)) * innerMask;\n"
          + "    float rBand = pow(clamp(1.0 - max(distIn - 2.0, 0.0) / 24.0, 0.0, 1.0), 2.4) * innerMask;\n"
          + "    float gBand = pow(clamp(1.0 - max(distIn - 3.8, 0.0) / 26.0, 0.0, 1.0), 2.3) * innerMask;\n"
          + "    float bBand = pow(clamp(1.0 - max(distIn - 5.6, 0.0) / 28.0, 0.0, 1.0), 2.2) * innerMask;\n"
          + "    float3 prism = float3(rBand * 1.14, gBand * 1.02, bBand * 1.22) * dirLight * 0.22;\n"
          + "    float3 caustic = float3(1.04, 1.02, 1.08) * causticEdge * (0.10 + 0.16 * primary + 0.09 * bounce);\n"
          + "    float ny = clamp((fragCoord.y - uRect.y) / max(uRect.w - uRect.y, 1.0), 0.0, 1.0);\n"
          + "    float meniscus = pow(1.0 - ny, 3.0) * 0.06 * innerMask;\n"
          + "    float3 rgb = min(prism + caustic + float3(meniscus), float3(0.36));\n"
          + "    float a = clamp(max(max(rgb.r, rgb.g), rgb.b) * 1.08, 0.0, 0.40);\n"
          + "    return half4(half3(rgb), half(a));\n"
          + "}\n";

    private static final Map<View, Drawable> CUSTOM_BLUR_DRAWABLES =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());
    private static final Map<View, Integer> SAVED_TINT_COLORS =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());
    private static final ThreadLocal<Boolean> IN_INTERNAL_OP = new ThreadLocal<>();

    private static final Paint REFRACTION_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF CARD_RECT = new RectF();
    private static final Path CARD_PATH = new Path();

    // Learned live from Vivo's own smooth SystemUI BackgroundBlurDrawable instances
    private static volatile int sLearnedBlurLevel = -1;
    private static volatile int sLearnedStyle = -1;
    private static volatile int sLearnedPerfLevel = -1;

    private static volatile Object sRefractionShader = null;
    private static volatile Method sSetFloat4Uniform = null;
    private static volatile boolean sShaderInitAttempted = false;
    private static volatile int sLogCount = 0;

    private static void ensureRefractionShader() {
        if (sShaderInitAttempted) return;
        sShaderInitAttempted = true;
        try {
            Class<?> rtCls = Class.forName("android.graphics.RuntimeShader");
            Object shader = rtCls.getConstructor(String.class).newInstance(AGSL_REFRACTION_SHADER);
            Method set4 = rtCls.getMethod(
                    "setFloatUniform", String.class, float.class, float.class, float.class, float.class
            );
            sRefractionShader = shader;
            sSetFloat4Uniform = set4;
            REFRACTION_PAINT.setShader((Shader) shader);
            XposedBridge.log("HeadsUpPopupHook -> AGSL chromatic refraction shader compiled");
        } catch (Throwable t) {
            XposedBridge.log("HeadsUpPopupHook -> AGSL refraction init failed: " + t);
        }
    }

    private static boolean isStrictlyPinnedRow(Object rowObj) {
        if (!(rowObj instanceof View)) return false;
        View v = (View) rowObj;
        if (!v.isAttachedToWindow() || v.getVisibility() != View.VISIBLE) return false;
        try {
            if (Boolean.TRUE.equals(XposedHelpers.callMethod(rowObj, "isPinned"))) {
                return true;
            }
        } catch (Throwable ignored) {
            try {
                if (XposedHelpers.getBooleanField(rowObj, "mIsPinned")) {
                    return true;
                }
            } catch (Throwable ignored2) {}
        }
        return false;
    }

    private static View findStrictlyPinnedRow(Object viewObj) {
        if (!(viewObj instanceof View)) return null;
        Object cur = viewObj;
        for (int depth = 0; depth < 8 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName();
            if (cn.contains("ExpandableNotificationRow")) {
                return isStrictlyPinnedRow(cur) ? (View) cur : null;
            }
            cur = ((View) cur).getParent();
        }
        return null;
    }

    private static boolean isAnyArgStrictlyPinned(Object[] args) {
        if (args == null) return false;
        for (Object a : args) {
            if (a instanceof View && findStrictlyPinnedRow(a) != null) {
                return true;
            }
        }
        return false;
    }

    private static float dpToPx(View v, float dp) {
        try {
            return TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, dp, v.getResources().getDisplayMetrics()
            );
        } catch (Throwable ignored) {
            return dp * 3f;
        }
    }

    private static void clearVivoBgBlurOnly(View v) {
        if (v == null) return;
        for (String m : new String[]{"clearBlurBg", "clearBlur", "clearMaterial"}) {
            try { XposedHelpers.callMethod(v, m); } catch (Throwable ignored) {}
        }
        for (String m : new String[]{"setBlurMode", "setBackgroundBlurRadius", "setBlurRadius", "setMaterial"}) {
            try { XposedHelpers.callMethod(v, m, 0); } catch (Throwable ignored) {}
        }
        try {
            Object vivoView = XposedHelpers.getObjectField(v, "mVivoView");
            if (vivoView != null) {
                for (String m : new String[]{"clearBlurBg", "clearBlur", "clearMaterial"}) {
                    try { XposedHelpers.callMethod(vivoView, m); } catch (Throwable ignored) {}
                }
                for (String m : new String[]{"setBlurMode", "setBackgroundBlurRadius", "setBlurRadius", "setMaterial"}) {
                    try { XposedHelpers.callMethod(vivoView, m, 0); } catch (Throwable ignored) {}
                }
                try { XposedHelpers.callMethod(vivoView, "setBlurAlpha", 0f); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Configures Vivo's multi-pass smooth GPU blur on BackgroundBlurDrawable
     * (fixes 4-tap Kawase 45-degree dot-grid) while keeping ALL mask/tint opacities strictly 0.
     */
    private static void configureSmoothVivoBlurDrawable(Drawable blurDr) {
        if (blurDr == null) return;
        try { XposedHelpers.callMethod(blurDr, "setBlurRadius", POPUP_BLUR_RADIUS_PX); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setColor", POPUP_BLUR_COLOR); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "enableWindowBlurG2Style", 1); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "enableDrawFallbackColor", false); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setColorGain", 1.18f, 1.04f, 1.02f); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(blurDr, "setGrayRatio", 0f, 0f, 0f); } catch (Throwable ignored) {}

        // Apply learned smooth Vivo blurLevel / style / perfLevel, or safely probe chooseWindowBlurIteration
        int targetLevel = (sLearnedBlurLevel > 0) ? sLearnedBlurLevel : -1;
        if (targetLevel > 0) {
            try { XposedHelpers.setIntField(blurDr, "mBlurLevel", targetLevel); } catch (Throwable ignored) {}
        } else {
            try {
                XposedHelpers.callMethod(blurDr, "chooseWindowBlurIteration", POPUP_BLUR_RADIUS_PX);
                int lvl = XposedHelpers.getIntField(blurDr, "mBlurLevel");
                if (lvl > 10 || lvl <= 0) {
                    // chooseWindowBlurIteration takes a level (1..7), not radius px
                    XposedHelpers.callMethod(blurDr, "chooseWindowBlurIteration", 5);
                    lvl = XposedHelpers.getIntField(blurDr, "mBlurLevel");
                    if (lvl <= 0 || lvl > 10) {
                        XposedHelpers.setIntField(blurDr, "mBlurLevel", 5);
                    }
                }
            } catch (Throwable ignored) {
                try { XposedHelpers.setIntField(blurDr, "mBlurLevel", 5); } catch (Throwable ignored2) {}
            }
        }

        if (sLearnedStyle > 0) {
            try { XposedHelpers.callMethod(blurDr, "setStyle", sLearnedStyle); } catch (Throwable ignored) {}
        }
        if (sLearnedPerfLevel >= 0) {
            try { XposedHelpers.callMethod(blurDr, "setWindowBlurPerfLevel", sLearnedPerfLevel); } catch (Throwable ignored) {}
        }

        // Guarantee zero grey/dark mask overlays
        try { XposedHelpers.setFloatField(blurDr, "mMaskOpacity_1", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mMaskOpacity_2", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mMaskOpacity_3", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurDr, "mMaskColor_1", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurDr, "mMaskColor_2", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurDr, "mMaskColor_3", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mBlackAlpha", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mGrayCoefficient", 0f); } catch (Throwable ignored) {}
        try { XposedHelpers.setFloatField(blurDr, "mBlackCoefficient", 0f); } catch (Throwable ignored) {}
    }

    private static Drawable getOrCreateBlurDrawable(View bgView) {
        if (bgView == null || !bgView.isAttachedToWindow()) return null;
        Drawable existing = CUSTOM_BLUR_DRAWABLES.get(bgView);
        if (existing != null) return existing;

        try {
            Object vri = XposedHelpers.callMethod(bgView, "getViewRootImpl");
            if (vri == null) return null;

            Object drObj = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
            if (drObj instanceof Drawable) {
                Drawable blurDr = (Drawable) drObj;
                configureSmoothVivoBlurDrawable(blurDr);
                blurDr.setAlpha(255);
                blurDr.setVisible(true, false);
                CUSTOM_BLUR_DRAWABLES.put(bgView, blurDr);

                if (sLogCount < 5) {
                    sLogCount++;
                    int lvl = -1, style = -1, perf = -1;
                    try { lvl = XposedHelpers.getIntField(blurDr, "mBlurLevel"); } catch (Throwable ignored) {}
                    try { style = XposedHelpers.getIntField(blurDr, "mStyle"); } catch (Throwable ignored) {}
                    try { perf = XposedHelpers.getIntField(blurDr, "mPerfLevel"); } catch (Throwable ignored) {}
                    XposedBridge.log("HeadsUpPopupHook -> smooth blurDr active: radius=" + POPUP_BLUR_RADIUS_PX
                            + " mBlurLevel=" + lvl + " mStyle=" + style + " mPerfLevel=" + perf
                            + " (learned=" + sLearnedBlurLevel + "/" + sLearnedStyle + "/" + sLearnedPerfLevel + ")");
                }
                return blurDr;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void releaseBlurDrawable(View bgView) {
        if (bgView == null) return;
        Drawable blurDr = CUSTOM_BLUR_DRAWABLES.remove(bgView);
        if (blurDr != null) {
            try { XposedHelpers.callMethod(blurDr, "setBlurRadius", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.callMethod(blurDr, "setColor", 0); } catch (Throwable ignored) {}
            try { blurDr.setAlpha(0); } catch (Throwable ignored) {}
            try { blurDr.setVisible(false, false); } catch (Throwable ignored) {}
        }
    }

    private static void drawCustomPopupBgBlurAndRefraction(View bgView, Canvas canvas) {
        if (bgView == null || canvas == null) return;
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

        if (bottom <= top) {
            releaseBlurDrawable(bgView);
            return;
        }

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

        // 1. Silky multi-pass Vivo GPU backdrop blur (zero tint, zero Kawase dot-grid)
        Drawable blurDr = getOrCreateBlurDrawable(bgView);
        if (blurDr != null) {
            configureSmoothVivoBlurDrawable(blurDr);
            if (radii != null) {
                try {
                    XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0], radii[2], radii[6], radii[4]);
                } catch (Throwable ignored) {
                    try { XposedHelpers.callMethod(blurDr, "setCornerRadius", radii[0]); } catch (Throwable ignored2) {}
                }
            } else {
                try { XposedHelpers.callMethod(blurDr, "setCornerRadius", fallbackR); } catch (Throwable ignored) {}
            }
            blurDr.setAlpha(255);
            blurDr.setVisible(true, false);
            blurDr.setBounds(0, top, w, bottom);
            blurDr.draw(canvas);
        }

        // 2. Curved-glass chromatic caustic refraction inside stock outer rim
        ensureRefractionShader();
        if (sRefractionShader != null && sSetFloat4Uniform != null) {
            try {
                float tl = (radii != null) ? radii[0] : fallbackR;
                float tr = (radii != null) ? radii[2] : fallbackR;
                float br = (radii != null) ? radii[4] : fallbackR;
                float bl = (radii != null) ? radii[6] : fallbackR;

                sSetFloat4Uniform.invoke(sRefractionShader, "uRect", 0f, (float) top, (float) w, (float) bottom);
                sSetFloat4Uniform.invoke(sRefractionShader, "uRadii", tl, tr, br, bl);

                CARD_RECT.set(0f, top, w, bottom);
                CARD_PATH.reset();
                if (radii != null) {
                    CARD_PATH.addRoundRect(CARD_RECT, radii, Path.Direction.CW);
                } else {
                    CARD_PATH.addRoundRect(CARD_RECT, fallbackR, fallbackR, Path.Direction.CW);
                }
                canvas.drawPath(CARD_PATH, REFRACTION_PAINT);
            } catch (Throwable ignored) {}
        }
    }

    private static void stripBgTintForPinnedPopup(View bgView) {
        if (bgView == null) return;
        clearVivoBgBlurOnly(bgView);
        try {
            int curTint = XposedHelpers.getIntField(bgView, "mTintColor");
            if (!SAVED_TINT_COLORS.containsKey(bgView) && curTint != 0) {
                SAVED_TINT_COLORS.put(bgView, curTint);
            }
            XposedHelpers.setIntField(bgView, "mTintColor", 0);
        } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(bgView, "setTint", 0); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(bgView, "setTintColor", 0); } catch (Throwable ignored) {}
        try {
            Object drObj = XposedHelpers.getObjectField(bgView, "mBackground");
            if (drObj instanceof Drawable) {
                Drawable d = (Drawable) drObj;
                d.clearColorFilter();
                try { d.setTintList(null); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        bgView.invalidate();
    }

    private static void restoreBgOnUnpin(View bgView) {
        if (bgView == null) return;
        releaseBlurDrawable(bgView);
        Integer savedTint = SAVED_TINT_COLORS.remove(bgView);
        if (savedTint != null && savedTint != 0) {
            try { XposedHelpers.callMethod(bgView, "setTint", savedTint); } catch (Throwable ignored) {}
        }
        bgView.invalidate();
    }

    private static void onRowPinnedChanged(final View row, boolean pinned) {
        if (row == null || Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
        IN_INTERNAL_OP.set(Boolean.TRUE);
        try {
            if (pinned) {
                clearVivoBgBlurOnly(row);
                for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                    try {
                        Object bg = XposedHelpers.getObjectField(row, fName);
                        if (bg instanceof View) stripBgTintForPinnedPopup((View) bg);
                    } catch (Throwable ignored) {}
                }
            } else {
                for (String fName : new String[]{"mBackgroundNormal", "mBackgroundDimmed"}) {
                    try {
                        Object bg = XposedHelpers.getObjectField(row, fName);
                        if (bg instanceof View) restoreBgOnUnpin((View) bg);
                    } catch (Throwable ignored) {}
                }
                try { XposedHelpers.callMethod(row, "updateBackgroundColors"); } catch (Throwable ignored) {}
                try { XposedHelpers.callMethod(row, "updateBackgroundTint"); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            IN_INTERNAL_OP.set(Boolean.FALSE);
        }

        if (pinned) {
            row.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (isStrictlyPinnedRow(row)) {
                        onRowPinnedChanged(row, true);
                    }
                }
            }, 80L);
        }
    }

    private static int skipHeavyBgBlurForPinnedOnly(Class<?> cls) {
        if (cls == null) return 0;
        int count = 0;
        for (final Method m : cls.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge()) continue;
            String lower = m.getName().toLowerCase(Locale.ROOT);
            if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
            if (lower.contains("rim") || lower.contains("border")) continue;
            if (lower.contains("blur") || lower.contains("material") || lower.contains("mask")
                    || lower.contains("darken") || lower.contains("gray")) {
                final Class<?> ret = m.getReturnType();
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
                            if (!isAnyArgStrictlyPinned(param.args)) return;
                            if (ret == void.class) param.setResult(null);
                            else if (ret == boolean.class) param.setResult(false);
                            else if (ret == int.class) param.setResult(0);
                            else if (ret == float.class) param.setResult(0f);
                        }
                    });
                    count++;
                } catch (Throwable ignored) {}
            }
        }
        return count;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        final ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 0. Read-only listener on Vivo's own smooth BackgroundBlurDrawables in SystemUI to mirror smooth blurLevel/style
        Class<?> vivoViewImplForLearn = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
        if (vivoViewImplForLearn != null) {
            try {
                XposedBridge.hookAllMethods(vivoViewImplForLearn, "setBackgroundBlurDrawableParams", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        Object dr = param.args[0];
                        if (CUSTOM_BLUR_DRAWABLES.containsValue(dr)) return;
                        try {
                            int r = XposedHelpers.getIntField(dr, "mBlurRadius");
                            int lvl = XposedHelpers.getIntField(dr, "mBlurLevel");
                            int st = XposedHelpers.getIntField(dr, "mStyle");
                            int perf = XposedHelpers.getIntField(dr, "mPerfLevel");
                            if (r >= 40 && lvl > 0 && lvl <= 10) {
                                boolean changed = (sLearnedBlurLevel != lvl || sLearnedStyle != st);
                                sLearnedBlurLevel = lvl;
                                if (st > 0) sLearnedStyle = st;
                                if (perf >= 0) sLearnedPerfLevel = perf;
                                if (changed) {
                                    XposedBridge.log("HeadsUpPopupHook -> learned smooth Vivo blur params: r=" + r
                                            + " level=" + lvl + " style=" + st + " perf=" + perf);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 1. Hook ONLY setPinned (QS/Shade notifications 100% untouched)
        Class<?> expRowCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", cl
        );
        if (expRowCls != null) {
            try {
                XposedBridge.hookAllMethods(expRowCls, "setPinned", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) return;
                        boolean pinned = (param.args != null && param.args.length > 0 && Boolean.TRUE.equals(param.args[0]));
                        onRowPinnedChanged((View) param.thisObject, pinned);
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. NotificationBackgroundView: smooth Vivo blurLevel + chromatic optical refraction behind stock rim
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
                        if (findStrictlyPinnedRow(bgView) != null) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                                drawCustomPopupBgBlurAndRefraction(bgView, (Canvas) param.args[0]);
                            }
                        } else if (CUSTOM_BLUR_DRAWABLES.containsKey(bgView)) {
                            restoreBgOnUnpin(bgView);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            XC_MethodHook zeroTintIfPinned = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
                    if (findStrictlyPinnedRow(param.thisObject) != null
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof Integer) {
                        int incoming = (Integer) param.args[0];
                        if (incoming != 0 && param.thisObject instanceof View) {
                            SAVED_TINT_COLORS.put((View) param.thisObject, incoming);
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
                        if (param.thisObject instanceof View) {
                            releaseBlurDrawable((View) param.thisObject);
                        }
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
                            releaseBlurDrawable((View) param.thisObject);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Skip Vivo heavy tinted BG blur ONLY while strictly pinned (rim/border preserved)
        for (String blurClsName : new String[]{
                "com.vivo.blur.VivoNotificationBlurController",
                "com.vivo.blur.VivoMaterialBlurDelegator",
                "com.originui.core.utils.VBlurUtils"
        }) {
            Class<?> bCls = XposedHelpers.findClassIfExists(blurClsName, cl);
            if (bCls != null) {
                hooks += skipHeavyBgBlurForPinnedOnly(bCls);
            }
        }

        // 4. VivoViewImpl: skip ONLY heavy BG blur/material while strictly pinned (rim/borderlight untouched)
        if (vivoViewImplForLearn != null) {
            for (final Method m : vivoViewImplForLearn.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String lower = m.getName().toLowerCase(Locale.ROOT);
                if (lower.startsWith("clear") || lower.startsWith("remove")) continue;
                if (lower.contains("rim") || lower.contains("border") || lower.contains("space")) continue;
                if (lower.contains("backgroundblurdrawableparams")) continue;
                if (lower.startsWith("set") || lower.startsWith("enable") || lower.startsWith("update") || lower.startsWith("apply")) {
                    if (lower.contains("blur") || lower.contains("material") || lower.contains("mask")
                            || lower.contains("darken") || lower.contains("gray")) {
                        final Class<?> ret = m.getReturnType();
                        try {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    if (Boolean.TRUE.equals(IN_INTERNAL_OP.get())) return;
                                    Object v = null;
                                    try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                    if (findStrictlyPinnedRow(v) == null) return;
                                    if (ret == void.class) param.setResult(null);
                                    else if (ret == boolean.class) param.setResult(false);
                                }
                            });
                            hooks++;
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }

        XposedBridge.log("HeadsUpPopupHook -> loaded smooth multi-pass blur + refraction hook (hooks=" + hooks + ")");
    }
}
