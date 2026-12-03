package com.lyfofashu05.originflagship;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenGlassHook implements IXposedHookLoadPackage {

    private static final String EXTRA_SCOPED = "ls_glass_scoped";
    private static final long SCREEN_OFF_DEFER_MS = 450L;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>());
    private static final Map<Object, Boolean> TRACKED_VIVO_VIEW_IMPLS =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static final Map<Object, Boolean> TRACKED_GLASS_SHADERS =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static final Map<View, Runnable> PENDING_GLASS_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());
    private static final Map<View, Runnable> PENDING_RIM_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());

    private static final ThreadLocal<Integer> GLASS_SCOPE_DEPTH = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return 0;
        }
    };
    private static final ThreadLocal<Boolean> IN_DEFERRED_CLEAR = new ThreadLocal<>();

    private static final Pattern DATE_TEXT_PATTERN = Pattern.compile(
            ".*\\b(mon|tue|wed|thu|fri|sat|sun|monday|tuesday|wednesday|thursday|friday|saturday|sunday|"
                    + "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|"
                    + "january|february|march|april|june|july|august|september|october|november|december)\\b.*"
    );

    private static volatile String sCachedLiquidGlassShader = null;
    private static volatile boolean sFrameworkHooked = false;
    private static volatile boolean sIsThemeEditorProcess = false;

    private static volatile boolean sOrigCaptured = false;
    private static volatile Object sOrigSupportSpace = Boolean.FALSE;
    private static volatile Object sOrigVersionSpace = Integer.valueOf(0);
    private static volatile Object sOrigSupportLiquidGlass = Boolean.FALSE;

    private static boolean isInGlassScope() {
        if (sIsThemeEditorProcess) return true;
        Integer d = GLASS_SCOPE_DEPTH.get();
        return d != null && d > 0;
    }

    private static void captureOriginalBlurSettings(Class<?> blurSettings) {
        if (sOrigCaptured || blurSettings == null) return;
        synchronized (LockscreenGlassHook.class) {
            if (sOrigCaptured) return;
            try { sOrigSupportSpace = XposedHelpers.getStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM"); } catch (Throwable ignored) {}
            try { sOrigVersionSpace = XposedHelpers.getStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM"); } catch (Throwable ignored) {}
            try { sOrigSupportLiquidGlass = XposedHelpers.getStaticObjectField(blurSettings, "s_SUPPORT_LIQUID_GLASS"); } catch (Throwable ignored) {}
            sOrigCaptured = true;
        }
    }

    private static void enterGlassScope(ClassLoader cl) {
        Integer cur = GLASS_SCOPE_DEPTH.get();
        int next = (cur == null ? 0 : cur) + 1;
        GLASS_SCOPE_DEPTH.set(next);
        if (next == 1 || sIsThemeEditorProcess) {
            applyTransientGlassFlags(cl);
        }
    }

    private static void exitGlassScope(ClassLoader cl) {
        Integer cur = GLASS_SCOPE_DEPTH.get();
        int next = Math.max(0, (cur == null ? 0 : cur) - 1);
        GLASS_SCOPE_DEPTH.set(next);
        if (next == 0 && !sIsThemeEditorProcess) {
            restoreStockBlurSettings(cl);
        }
    }

    private static void applyTransientGlassFlags(ClassLoader cl) {
        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                captureOriginalBlurSettings(blurSettings);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_LIQUID_GLASS", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", Integer.valueOf(2));
                String shader = loadLiquidGlassShaderFromVivoRes();
                if (shader != null) {
                    XposedHelpers.setStaticObjectField(blurSettings, "s_LIQUID_GLASS_SHADER_STRING", shader);
                }
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> lightConfig = XposedHelpers.findClassIfExists("android.view.sdf.utils.LightConfig", cl);
            if (lightConfig != null) {
                XposedHelpers.setStaticBooleanField(lightConfig, "enableLight", true);
                XposedHelpers.setStaticFloatField(lightConfig, "ampFactor", 1.65f);
            }
        } catch (Throwable ignored) {}
    }

    private static void restoreStockBlurSettings(ClassLoader cl) {
        if (!sOrigCaptured) return;
        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", sOrigSupportSpace);
                XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", sOrigVersionSpace);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_LIQUID_GLASS", sOrigSupportLiquidGlass);
            }
        } catch (Throwable ignored) {}
    }

    private static void cancelPending(Map<View, Runnable> map, View v) {
        if (v == null) return;
        Runnable old = map.remove(v);
        if (old != null) v.removeCallbacks(old);
    }

    private static void scheduleDeferred(
            final Map<View, Runnable> map,
            final View v,
            final XC_MethodHook.MethodHookParam param,
            final ClassLoader cl
    ) {
        cancelPending(map, v);
        final Object target = param.thisObject;
        final Object[] argsCopy = (param.args != null) ? param.args.clone() : new Object[0];
        Runnable task = new Runnable() {
            @Override
            public void run() {
                map.remove(v);
                IN_DEFERRED_CLEAR.set(Boolean.TRUE);
                enterGlassScope(cl);
                try {
                    XposedBridge.invokeOriginalMethod(param.method, target, argsCopy);
                } catch (Throwable ignored) {
                } finally {
                    exitGlassScope(cl);
                    IN_DEFERRED_CLEAR.set(Boolean.FALSE);
                }
            }
        };
        map.put(v, task);
        v.postDelayed(task, SCREEN_OFF_DEFER_MS);
    }

    private static boolean isBlockedNonLockscreenView(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 10 && cur instanceof View; depth++) {
            View v = (View) cur;
            String cn = v.getClass().getName().toLowerCase(Locale.ROOT);
            if (cn.contains(".qs.") || cn.contains("qscenter") || cn.contains("superqs")
                    || cn.contains("quicksetting") || cn.contains("qstile") || cn.contains("qspanel")
                    || cn.contains("qsseekbar") || cn.contains("notification") || cn.contains("shade")
                    || cn.contains("statusbar") || cn.contains("island")
                    || cn.contains("numpad") || cn.contains("keypad") || cn.contains("pinpad")
                    || cn.contains("bouncer") || cn.contains("passwordkey") || cn.contains("keybutton")
                    || cn.contains("split") || cn.contains("freeform") || cn.contains("multiwindow")) {
                return true;
            }
            try {
                int id = v.getId();
                if (id != View.NO_ID && v.getResources() != null) {
                    String entry = v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                    if (entry.contains("qs_") || entry.contains("qscenter") || entry.contains("super_qs")
                            || entry.contains("quick_settings") || entry.contains("notification")
                            || entry.contains("bouncer") || entry.contains("keypad") || entry.contains("pin")) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
            cur = v.getParent();
        }
        return false;
    }

    private static boolean isKeyguardClockOrWidgetView(Object viewObj) {
        if (isInGlassScope()) return true;
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 10 && cur instanceof View; depth++) {
            View v = (View) cur;
            String cn = v.getClass().getName().toLowerCase(Locale.ROOT);
            if (cn.contains("keyguard") || cn.contains("lockscreen")
                    || cn.contains("timefont") || cn.contains("timecomponent")
                    || cn.contains("s9time") || cn.contains("clock")
                    || cn.contains("infowidget") || cn.contains("kgwidget")
                    || cn.contains("lockwidget") || cn.contains("capsule")) {
                return true;
            }
            try {
                int id = v.getId();
                if (id != View.NO_ID && v.getResources() != null) {
                    String entry = v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                    if (entry.contains("keyguard") || entry.contains("clock")
                            || entry.contains("time_") || entry.contains("widget")) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
            cur = v.getParent();
        }
        return false;
    }

    private static boolean isInsideWidgetContainer(View v) {
        try {
            Object cur = v;
            for (int depth = 0; depth < 4 && cur instanceof View; depth++) {
                View cv = (View) cur;
                String cn = cv.getClass().getName().toLowerCase(Locale.ROOT);
                if (cn.contains("widget") || cn.contains("infocard") || cn.contains("capsule")) {
                    return true;
                }
                int id = cv.getId();
                if (id != View.NO_ID && cv.getResources() != null) {
                    try {
                        String entry = cv.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                        if (entry.contains("widget") || entry.contains("capsule")) {
                            return true;
                        }
                    } catch (Throwable ignored) {}
                }
                cur = cv.getParent();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isDateOnlyView(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        View v = (View) viewObj;

        // Keep glass enabled on Lockscreen Widgets
        if (isInsideWidgetContainer(v)) return false;

        String clsName = v.getClass().getName().toLowerCase(Locale.ROOT);
        if (clsName.contains("date") || clsName.contains("week") || clsName.contains("lunar")) {
            return true;
        }
        try {
            int id = v.getId();
            if (id != View.NO_ID && v.getResources() != null) {
                String entry = v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                if (entry.contains("date") || entry.contains("week") || entry.contains("lunar")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) {
                String txt = cs.toString().trim().toLowerCase(Locale.ROOT);
                if (!txt.isEmpty() && txt.length() <= 36) {
                    if (DATE_TEXT_PATTERN.matcher(txt).matches()
                            || txt.contains("\u6708") || txt.contains("\u65e5")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isDateElementConfig(Object cfg) {
        if (cfg == null) return false;
        try {
            if (XposedHelpers.getBooleanField(cfg, "useDateShadow")) return true;
        } catch (Throwable ignored) {}
        try {
            Object res = XposedHelpers.callMethod(cfg, "getUseDateShadow");
            if (Boolean.TRUE.equals(res)) return true;
        } catch (Throwable ignored) {}
        try {
            String s = String.valueOf(cfg).toLowerCase(Locale.ROOT);
            if (s.contains("usedateshadow=true")) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static String loadLiquidGlassShaderFromVivoRes() {
        if (sCachedLiquidGlassShader != null && !sCachedLiquidGlassShader.isEmpty()) {
            return sCachedLiquidGlassShader;
        }
        String[] apkPaths = {
                "/system/framework/vivo-res.apk",
                "/system_ext/framework/vivo-res.apk",
                "/product/framework/vivo-res.apk"
        };
        for (String path : apkPaths) {
            try (ZipFile zf = new ZipFile(path)) {
                ZipEntry entry = zf.getEntry("res/raw/shader_liquid_glass_effect.agsl");
                if (entry != null) {
                    try (InputStream is = zf.getInputStream(entry);
                         ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
                        String agsl = bos.toString(StandardCharsets.UTF_8.name());
                        if (!agsl.isEmpty()) {
                            sCachedLiquidGlassShader = agsl;
                            return agsl;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void wrapAllClassMethodsInScope(Class<?> cls, final ClassLoader cl) {
        if (cls == null) return;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge()) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        enterGlassScope(cl);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        exitGlassScope(cl);
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void installScopedFrameworkHooks(final ClassLoader cl, final boolean isSystemUi) {
        if (sFrameworkHooked) return;
        sFrameworkHooked = true;

        // Capture stock BlurRenderSettings values without mutating them globally in SystemUI
        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                captureOriginalBlurSettings(blurSettings);
                if (sIsThemeEditorProcess) {
                    applyTransientGlassFlags(cl);
                }
                XposedBridge.hookAllMethods(blurSettings, "getLiquidGlassString", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!isInGlassScope()) return;
                        Object res = param.getResult();
                        if (res == null || String.valueOf(res).trim().isEmpty()) {
                            String shader = loadLiquidGlassShaderFromVivoRes();
                            if (shader != null) param.setResult(shader);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Scoped IVivoBlurRender: returns glass/SpaceSystem v2 ONLY inside lockscreen glass scope
        try {
            Class<?> iVivoBlurRender = XposedHelpers.findClassIfExists("android.view.blur.IVivoBlurRender", cl);
            if (iVivoBlurRender != null) {
                XC_MethodHook scopedTrue = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isInGlassScope()) param.setResult(true);
                    }
                };
                XC_MethodHook scopedV2 = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isInGlassScope()) param.setResult(2);
                    }
                };
                for (String mName : new String[]{"isSupportGlassEffect", "isSupportViewBlur", "isSupportSystemBlur"}) {
                    try { XposedBridge.hookAllMethods(iVivoBlurRender, mName, scopedTrue); } catch (Throwable ignored) {}
                }
                try { XposedBridge.hookAllMethods(iVivoBlurRender, "getSpaceSystemVersion", scopedV2); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        // Scoped FtFeature: ONLY answers glass keys while inside lockscreen glass scope
        try {
            Class<?> ftFeature = XposedHelpers.findClassIfExists("android.util.FtFeature", cl);
            if (ftFeature != null) {
                XposedBridge.hookAllMethods(ftFeature, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isInGlassScope()) return;
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String key = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if ("vivo.software.vglasseffect".equals(key)
                                || key.contains("liquid_glass")
                                || key.contains("glass_effect")
                                || key.contains("wallpaper_depth")
                                || key.contains("lockscreen_depth")) {
                            param.setResult(true);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Track ONLY RuntimeShader instances built from shader_liquid_glass_effect.agsl (never QS shaders)
        try {
            Class<?> rtShader = XposedHelpers.findClassIfExists("android.graphics.RuntimeShader", cl);
            if (rtShader != null) {
                XposedBridge.hookAllConstructors(rtShader, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof String) {
                            String src = (String) param.args[0];
                            if (src.contains("uLightIndensity") || src.contains("sdfTex")) {
                                TRACKED_GLASS_SHADERS.put(param.thisObject, Boolean.TRUE);
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(rtShader, "setFloatUniform", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!TRACKED_GLASS_SHADERS.containsKey(param.thisObject)) return;
                        if (param.args == null || param.args.length < 2 || !(param.args[0] instanceof String)) return;
                        String uName = (String) param.args[0];
                        if ("uLightIndensity".equals(uName) && param.args.length == 2 && param.args[1] instanceof Float) {
                            if ((Float) param.args[1] < 1.25f) param.args[1] = 1.25f;
                        } else if ("uGlobalIntensity".equals(uName) && param.args.length == 2 && param.args[1] instanceof Float) {
                            float v = (Float) param.args[1];
                            if (v > 0f && v < 1.35f) param.args[1] = 1.35f;
                        } else if ("uMaskColor".equals(uName) && param.args.length == 5 && param.args[4] instanceof Float) {
                            float a = (Float) param.args[4];
                            if (a > 0f && a < 0.34f) param.args[4] = 0.34f;
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // VivoViewImpl: strict lockscreen clock/widget isolation + smooth screen-off
        try {
            Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
            if (vivoViewImpl != null) {
                XposedBridge.hookAllMethods(vivoViewImpl, "setLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        View v = null;
                        try {
                            Object obj = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (obj instanceof View) v = (View) obj;
                        } catch (Throwable ignored) {}

                        if (isBlockedNonLockscreenView(v)) return;
                        if (isDateOnlyView(v)) {
                            param.setResult(null);
                            return;
                        }
                        if (!isKeyguardClockOrWidgetView(v)) return;

                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            float val = (Float) param.args[0];
                            if (val <= 0f) {
                                if (isSystemUi && v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                    scheduleDeferred(PENDING_GLASS_CLEARS, v, param, cl);
                                    param.setResult(null);
                                    return;
                                }
                            } else {
                                cancelPending(PENDING_GLASS_CLEARS, v);
                                if (val < 1.35f) param.args[0] = 1.35f;
                            }
                        }

                        TRACKED_VIVO_VIEW_IMPLS.put(param.thisObject, Boolean.TRUE);
                        enterGlassScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitGlassScope(cl);
                        }
                    }
                });

                XposedBridge.hookAllMethods(vivoViewImpl, "setLiquidGlassRimLight", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        View v = null;
                        try {
                            Object obj = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (obj instanceof View) v = (View) obj;
                        } catch (Throwable ignored) {}

                        if (isBlockedNonLockscreenView(v)) return;
                        if (isDateOnlyView(v)) {
                            param.setResult(null);
                            return;
                        }
                        if (!isKeyguardClockOrWidgetView(v)) return;

                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                            int state = (Integer) param.args[0];
                            if (state == 0) {
                                if (isSystemUi && v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                    scheduleDeferred(PENDING_RIM_CLEARS, v, param, cl);
                                    param.setResult(null);
                                    return;
                                }
                            } else {
                                cancelPending(PENDING_RIM_CLEARS, v);
                                if (param.args.length >= 2) param.args[1] = 1.65f;
                            }
                        }

                        TRACKED_VIVO_VIEW_IMPLS.put(param.thisObject, Boolean.TRUE);
                        enterGlassScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitGlassScope(cl);
                        }
                    }
                });

                // Keep glass state queries scoped ONLY for already-tracked lockscreen clock/widget views
                XC_MethodHook trackedOnlyScope = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (TRACKED_VIVO_VIEW_IMPLS.containsKey(param.thisObject)) {
                            enterGlassScope(cl);
                            param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitGlassScope(cl);
                        }
                    }
                };
                for (String mName : new String[]{
                        "hasLiquidGlassEffect",
                        "getLiquidGlassRimLightState",
                        "clearLiquidGlassEffect",
                        "updateBlur",
                        "updateBlurGeometry"
                }) {
                    try { XposedBridge.hookAllMethods(vivoViewImpl, mName, trackedOnlyScope); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void patchLockscreenClassLoader(final ClassLoader cl, final boolean isSystemUi) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        // 1. THEME EDITOR (com.bbk.theme only — zero QS exists in this process)
        if (sIsThemeEditorProcess) {
            try {
                Class<?> tierEnum = XposedHelpers.findClassIfExists("com.bbk.theme.utils.glass.MaterialEffectTier", cl);
                Class<?> xdC = XposedHelpers.findClassIfExists("xd.c", cl);
                if (tierEnum != null && xdC != null) {
                    Object strongTier = XposedHelpers.getStaticObjectField(tierEnum, "STRONG");
                    if (strongTier != null) {
                        XposedBridge.hookAllMethods(xdC, "getEffectTier", XC_MethodReplacement.returnConstant(strongTier));
                    }
                }
            } catch (Throwable ignored) {}

            Class<?> themeUcI = XposedHelpers.findClassIfExists("uc.i", cl);
            if (themeUcI != null) {
                hookBooleanMethod(themeUcI, "isClockBlurSupported", true);
                hookBooleanMethod(themeUcI, "isSimplifiedMode", false);
                hookBooleanMethod(themeUcI, "getHasWidgetGlass", true);
            }

            Class<?> themeUcB = XposedHelpers.findClassIfExists("uc.b", cl);
            if (themeUcB != null) hookBooleanMethod(themeUcB, "isSupportBlur", true);

            Class<?> themeGlassUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.u3", cl);
            if (themeGlassUtil != null) {
                hookBooleanMethod(themeGlassUtil, "isGlassSupported", true);
                hookBooleanMethod(themeGlassUtil, "isSupportGlassEffect", true);
                hookBooleanMethod(themeGlassUtil, "isSupportL2Glass", true);
                hookBooleanMethod(themeGlassUtil, "isL2GlassActive", true);
            }

            Class<?> themeBlurUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.p0", cl);
            if (themeBlurUtil != null) {
                hookBooleanMethod(themeBlurUtil, "isFeatureSupportBlur", true);
                hookBooleanMethod(themeBlurUtil, "isSupportBlur", true);
            }

            Class<?> themeEditerDeep = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.utils.w1", cl);
            if (themeEditerDeep != null) {
                hookBooleanMethod(themeEditerDeep, "isMachineSupportDeep", true);
                hookBooleanMethod(themeEditerDeep, "isWallPaperNotSupportDeep", false);
            }

            Class<?> themeEditerLight = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.utils.f1", cl);
            if (themeEditerLight != null) {
                hookBooleanMethod(themeEditerLight, "isSupportReflectLight", true);
                hookBooleanMethod(themeEditerLight, "isSupportTouchLight", true);
            }

            Class<?> editThemeInfo = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.bean.EditThemeInfo", cl);
            if (editThemeInfo != null) hookBooleanMethod(editThemeInfo, "is3DSupport", true);

            Class<?> vFeatureUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VFeatureUtils", cl);
            if (vFeatureUtils != null) hookBooleanMethod(vFeatureUtils, "isLiquidFusionEnabled", true);
        }

        // 2. KEYGUARD CLOCK + LOCKSCREEN WIDGET MATERIAL PIPELINE (strictly keyguard.* package)
        Class<?> clockMaterialCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial", cl
        );
        if (clockMaterialCls != null) {
            try { XposedHelpers.setStaticObjectField(clockMaterialCls, "sIsGlassSupported", Boolean.TRUE); } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticObjectField(clockMaterialCls, "sIsBlurSupported", Boolean.TRUE); } catch (Throwable ignored) {}
        }

        Class<?> clockCompanion = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial$Companion", cl
        );
        if (clockCompanion != null) {
            for (String mName : new String[]{"initGlassSupported", "access$initGlassSupported"}) {
                try { XposedBridge.hookAllMethods(clockCompanion, mName, XC_MethodReplacement.returnConstant(Boolean.TRUE)); } catch (Throwable ignored) {}
            }
            hookBooleanMethod(clockCompanion, "isGlassSupported", true);
            hookBooleanMethod(clockCompanion, "isBlurSupported", true);
            hookBooleanMethod(clockCompanion, "isNormalFusionForGlass", true);
        }

        Class<?> elemConfig = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterialElementConfig", cl
        );
        if (elemConfig != null) {
            XC_MethodHook clockAndWidgetOnly = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(!isDateElementConfig(param.thisObject));
                }
            };
            try { XposedBridge.hookAllMethods(elemConfig, "isVitrifiable", clockAndWidgetOnly); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(elemConfig, "isGlassAnchor", clockAndWidgetOnly); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(elemConfig, "isBlurAnchor", clockAndWidgetOnly); } catch (Throwable ignored) {}
        }

        Class<?> timeStyleData = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.model.TimeStyleData", cl
        );
        if (timeStyleData != null) {
            try {
                XposedBridge.hookAllMethods(timeStyleData, "fixTimeBlurSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 2) {
                            param.args[0] = true;
                            param.args[1] = true;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Wrap GlassApplier in transient lockscreen glass scope
        Class<?> glassApplier = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.applier.GlassApplier", cl
        );
        wrapAllClassMethodsInScope(glassApplier, cl);

        // Keyguard-only blur delegator (never touches QS blur delegator)
        Class<?> kgBlurDelegator = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl
        );
        if (kgBlurDelegator != null) {
            try {
                XposedBridge.hookAllMethods(kgBlurDelegator, "setLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0) {
                            if (isDateOnlyView(param.args[0]) || isBlockedNonLockscreenView(param.args[0])) {
                                param.setResult(null);
                                return;
                            }
                            if (param.args[0] instanceof View) {
                                cancelPending(PENDING_GLASS_CLEARS, (View) param.args[0]);
                            }
                        }
                        enterGlassScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitGlassScope(cl);
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "clearLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        if (isSystemUi && param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            View v = (View) param.args[0];
                            if (!isDateOnlyView(v) && !isBlockedNonLockscreenView(v)
                                    && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                scheduleDeferred(PENDING_GLASS_CLEARS, v, param, cl);
                                param.setResult(null);
                            }
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "setLiquidGlassRimLightIfNeeded", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && (isDateOnlyView(param.args[0]) || isBlockedNonLockscreenView(param.args[0]))) {
                            param.setResult(null);
                            return;
                        }
                        enterGlassScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitGlassScope(cl);
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "setEnableWindowBlurDrawFallbackColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                            param.args[0] = false;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void hookBooleanMethod(Class<?> cls, String name, boolean result) {
        try {
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getReturnType() == boolean.class) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                }
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        final String pkg = lpparam.packageName;
        // Strictly lockscreen packages ONLY
        final boolean isTarget = "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.bbk.theme".equals(pkg);
        if (!isTarget) return;

        final boolean isSystemUi = "com.android.systemui".equals(pkg);
        if ("com.bbk.theme".equals(pkg)) {
            sIsThemeEditorProcess = true;
        }

        installScopedFrameworkHooks(lpparam.classLoader, isSystemUi);
        patchLockscreenClassLoader(lpparam.classLoader, isSystemUi);

        if ("com.bbk.theme".equals(pkg)) {
            XC_MethodHook clCatcher = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                        String dexPath = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if (dexPath.contains("systemuiplugin") || dexPath.contains("keyguard")) {
                            patchLockscreenClassLoader((ClassLoader) param.thisObject, false);
                        }
                    }
                }
            };
            try { XposedBridge.hookAllConstructors(PathClassLoader.class, clCatcher); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllConstructors(DexClassLoader.class, clCatcher); } catch (Throwable ignored) {}
        }

        if (isSystemUi) {
            try {
                Class<?> ctxWrapper = XposedHelpers.findClassIfExists(
                        "com.android.systemui.shared.plugins.PluginActionManager$PluginContextWrapper",
                        lpparam.classLoader
                );
                if (ctxWrapper != null) {
                    XposedBridge.hookAllMethods(ctxWrapper, "getClassLoader", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof ClassLoader) {
                                patchLockscreenClassLoader((ClassLoader) res, true);
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            try {
                Class<?> pluginFactory = XposedHelpers.findClassIfExists(
                        "com.android.systemui.shared.plugins.PluginInstance$PluginFactory",
                        lpparam.classLoader
                );
                if (pluginFactory != null) {
                    XposedBridge.hookAllMethods(pluginFactory, "createPluginContext", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof Context) {
                                patchLockscreenClassLoader(((Context) res).getClassLoader(), true);
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }
}
