package com.lyfofashu05.originflagship;

import android.app.KeyguardManager;
import android.content.Context;
import android.view.View;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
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
    private static final Map<Object, Boolean> TRACKED_GLASS_BLUR_RENDERS =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static final Map<Object, Boolean> TRACKED_GLASS_SHADERS =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static final Map<View, Runnable> PENDING_GLASS_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());
    private static final Map<View, Runnable> PENDING_RIM_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());

    private static final ThreadLocal<Integer> KEYGUARD_SPACE_DEPTH = new ThreadLocal<Integer>() {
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
    private static volatile boolean sLoggedFirstGlassCall = false;
    private static volatile Context sAppContext = null;

    private static volatile boolean sOrigSpaceCaptured = false;
    private static volatile Object sOrigSupportSpace = Boolean.FALSE;
    private static volatile Object sOrigVersionSpace = Integer.valueOf(0);

    private static boolean isInKeyguardSpaceScope() {
        if (sIsThemeEditorProcess) return true;
        Integer d = KEYGUARD_SPACE_DEPTH.get();
        return d != null && d > 0;
    }

    private static boolean isKeyguardLockedNow() {
        if (sIsThemeEditorProcess) return true;
        Context ctx = sAppContext;
        if (ctx == null) return true;
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            return km == null || km.isKeyguardLocked();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void captureOriginalSpaceSettings(Class<?> blurSettings) {
        if (sOrigSpaceCaptured || blurSettings == null) return;
        synchronized (LockscreenGlassHook.class) {
            if (sOrigSpaceCaptured) return;
            try { sOrigSupportSpace = XposedHelpers.getStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM"); } catch (Throwable ignored) {}
            try { sOrigVersionSpace = XposedHelpers.getStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM"); } catch (Throwable ignored) {}
            sOrigSpaceCaptured = true;
        }
    }

    private static void enableLiquidGlassShaderOnly(ClassLoader cl) {
        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                captureOriginalSpaceSettings(blurSettings);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_LIQUID_GLASS", Boolean.TRUE);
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

    private static void enterKeyguardSpaceScope(ClassLoader cl) {
        Integer cur = KEYGUARD_SPACE_DEPTH.get();
        int next = (cur == null ? 0 : cur) + 1;
        KEYGUARD_SPACE_DEPTH.set(next);
        if (next == 1 || sIsThemeEditorProcess) {
            enableLiquidGlassShaderOnly(cl);
            try {
                Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
                if (blurSettings != null) {
                    XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", Boolean.TRUE);
                    XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", Integer.valueOf(2));
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void exitKeyguardSpaceScope(ClassLoader cl) {
        Integer cur = KEYGUARD_SPACE_DEPTH.get();
        int next = Math.max(0, (cur == null ? 0 : cur) - 1);
        KEYGUARD_SPACE_DEPTH.set(next);
        if (next == 0 && !sIsThemeEditorProcess && sOrigSpaceCaptured) {
            try {
                Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
                if (blurSettings != null) {
                    XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", sOrigSupportSpace);
                    XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", sOrigVersionSpace);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static boolean isCallerFromBlockedNonLockscreenCode() {
        StackTraceElement[] trace = Thread.currentThread().getStackTrace();
        int limit = Math.min(trace.length, 24);
        for (int i = 3; i < limit; i++) {
            String cn = trace[i].getClassName().toLowerCase(Locale.ROOT);
            if (cn.contains(".qs.") || cn.contains("qscenter") || cn.contains("superqs")
                    || cn.contains("quicksetting") || cn.contains("statusbar")
                    || cn.contains("notification") || cn.contains("shade")
                    || cn.contains("island") || cn.contains("wm.shell")
                    || cn.contains("split") || cn.contains("freeform")
                    || cn.contains("multiwindow") || cn.contains(".aod.")) {
                return true;
            }
            if (cn.contains("keyguard") || cn.contains("com.bbk.theme")) {
                return false;
            }
        }
        return false;
    }

    private static boolean isBlockedNonLockscreenView(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 12 && cur instanceof View; depth++) {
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

    private static boolean isInsideWidgetContainer(View v) {
        try {
            Object cur = v;
            for (int depth = 0; depth < 5 && cur instanceof View; depth++) {
                View cv = (View) cur;
                String cn = cv.getClass().getName().toLowerCase(Locale.ROOT);
                if (cn.contains("widget") || cn.contains("infocard") || cn.contains("capsule")
                        || cn.contains("appwidget")) {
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

    private static Object findBlurRenderField(Object obj, int depth) {
        if (obj == null || depth > 2) return null;
        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val == null) continue;
                    String vcn = val.getClass().getName();
                    if ("android.view.blur.VivoBlurRender".equals(vcn)) {
                        return val;
                    }
                    if (depth < 2) {
                        String fn = f.getName().toLowerCase(Locale.ROOT);
                        if (fn.contains("blur") || fn.contains("vivo") || fn.contains("rootimpl")) {
                            Object nested = findBlurRenderField(val, depth + 1);
                            if (nested != null) return nested;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            c = c.getSuperclass();
        }
        return null;
    }

    private static void markLockscreenBlurRender(Object blurRender) {
        if (blurRender == null) return;
        if (TRACKED_GLASS_BLUR_RENDERS.put(blurRender, Boolean.TRUE) == null) {
            XposedBridge.log("LockscreenGlassHook -> tracked lockscreen VivoBlurRender");
        }
        try { XposedHelpers.setIntField(blurRender, "mSpaceSystemVersion", 2); } catch (Throwable ignored) {}
        try { XposedHelpers.setIntField(blurRender, "mSpaceSystemLevel", 1); } catch (Throwable ignored) {}
    }

    private static void trackBlurRenderFromView(View v) {
        if (v == null || isBlockedNonLockscreenView(v)) return;
        if (sAppContext == null) {
            try { sAppContext = v.getContext().getApplicationContext(); } catch (Throwable ignored) {}
        }
        try {
            Object vri = XposedHelpers.callMethod(v, "getViewRootImpl");
            if (vri == null) return;
            try {
                Object title = XposedHelpers.callMethod(vri, "getTitle");
                if (title != null) {
                    String t = String.valueOf(title).toLowerCase(Locale.ROOT);
                    if (t.contains("qscenter") || t.contains("superqs") || t.contains("controlcenter")
                            || t.contains("split") || t.contains("freeform")) {
                        return;
                    }
                }
            } catch (Throwable ignored) {}

            Object blurRender = findBlurRenderField(vri, 0);
            if (blurRender != null) {
                markLockscreenBlurRender(blurRender);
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
                enterKeyguardSpaceScope(cl);
                try {
                    XposedBridge.invokeOriginalMethod(param.method, target, argsCopy);
                } catch (Throwable ignored) {
                } finally {
                    exitKeyguardSpaceScope(cl);
                    IN_DEFERRED_CLEAR.set(Boolean.FALSE);
                }
            }
        };
        map.put(v, task);
        v.postDelayed(task, SCREEN_OFF_DEFER_MS);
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

    private static void installLockscreenFrameworkHooks(final ClassLoader cl, final boolean isSystemUi) {
        if (sFrameworkHooked) return;
        sFrameworkHooked = true;

        enableLiquidGlassShaderOnly(cl);

        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                XposedBridge.hookAllMethods(blurSettings, "getLiquidGlassString", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (res == null || String.valueOf(res).trim().isEmpty()) {
                            String shader = loadLiquidGlassShaderFromVivoRes();
                            if (shader != null) param.setResult(shader);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Concrete VivoBlurRender: isolate SpaceSystem v2 strictly to tracked lockscreen VivoBlurRender
        try {
            Class<?> vivoBlurRender = XposedHelpers.findClassIfExists("android.view.blur.VivoBlurRender", cl);
            if (vivoBlurRender != null) {
                XposedBridge.hookAllMethods(vivoBlurRender, "isSupportGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (sIsThemeEditorProcess
                                || TRACKED_GLASS_BLUR_RENDERS.containsKey(param.thisObject)
                                || !isCallerFromBlockedNonLockscreenCode()) {
                            param.setResult(true);
                        }
                    }
                });

                // Whenever initLiquidGlassShader runs, keep SpaceSystem v2 active and track this VivoBlurRender
                XposedBridge.hookAllMethods(vivoBlurRender, "initLiquidGlassShader", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        markLockscreenBlurRender(param.thisObject);
                        enterKeyguardSpaceScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
                        }
                    }
                });

                XC_MethodHook trackedTrue = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isInKeyguardSpaceScope()
                                || (TRACKED_GLASS_BLUR_RENDERS.containsKey(param.thisObject) && isKeyguardLockedNow())) {
                            param.setResult(true);
                        }
                    }
                };
                XC_MethodHook trackedV2 = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isInKeyguardSpaceScope()
                                || (TRACKED_GLASS_BLUR_RENDERS.containsKey(param.thisObject) && isKeyguardLockedNow())) {
                            param.setResult(2);
                        }
                    }
                };
                XC_MethodHook trackedLevel1 = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isInKeyguardSpaceScope()
                                || (TRACKED_GLASS_BLUR_RENDERS.containsKey(param.thisObject) && isKeyguardLockedNow())) {
                            param.setResult(1);
                        }
                    }
                };

                try { XposedBridge.hookAllMethods(vivoBlurRender, "isSupportViewBlur", trackedTrue); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "isSpaceSystemEnabled", trackedTrue); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "getSpaceSystemVersion", trackedV2); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "getSpaceSystemLevel", trackedLevel1); } catch (Throwable ignored) {}

                // Keep SpaceSystem v2 active during lockscreen frame render pass ONLY when locked (never for QS!)
                XC_MethodHook trackedFrameScope = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (TRACKED_GLASS_BLUR_RENDERS.containsKey(param.thisObject) && isKeyguardLockedNow()) {
                            enterKeyguardSpaceScope(cl);
                            param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
                        }
                    }
                };
                for (String mName : new String[]{"onPreDraw", "draw", "updateBlur", "updateBlurGeometry", "doFrame"}) {
                    try { XposedBridge.hookAllMethods(vivoBlurRender, mName, trackedFrameScope); } catch (Throwable ignored) {}
                }
            }

            // Also wrap VivoBlurRender$VivoBlurFrameCallback.doFrame strictly for tracked lockscreen VivoBlurRender
            Class<?> frameCb = XposedHelpers.findClassIfExists("android.view.blur.VivoBlurRender$VivoBlurFrameCallback", cl);
            if (frameCb != null) {
                XposedBridge.hookAllMethods(frameCb, "doFrame", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Object outer = XposedHelpers.getObjectField(param.thisObject, "this$0");
                            if (TRACKED_GLASS_BLUR_RENDERS.containsKey(outer) && isKeyguardLockedNow()) {
                                enterKeyguardSpaceScope(cl);
                                param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                            }
                        } catch (Throwable ignored) {}
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // FtFeature: ONLY answer glass keys when NOT called from QS/Shade/Split/AOD
        try {
            Class<?> ftFeature = XposedHelpers.findClassIfExists("android.util.FtFeature", cl);
            if (ftFeature != null) {
                XposedBridge.hookAllMethods(ftFeature, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String key = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if ("vivo.software.vglasseffect".equals(key)
                                || key.contains("liquid_glass")
                                || key.contains("glass_effect")) {
                            if (!isCallerFromBlockedNonLockscreenCode()) {
                                param.setResult(true);
                            }
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Boost ONLY RuntimeShader instances built from shader_liquid_glass_effect.agsl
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

        // VivoViewImpl: strict Clock + Lockscreen Widget isolation, exclude QS & Date, smooth screen-off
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

                        if (!sLoggedFirstGlassCall) {
                            sLoggedFirstGlassCall = true;
                            XposedBridge.log("LockscreenGlassHook -> setLiquidGlassEffect active on "
                                    + (v != null ? v.getClass().getName() : "null"));
                        }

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
                                trackBlurRenderFromView(v);
                                if (val < 1.35f) param.args[0] = 1.35f;
                            }
                        } else {
                            trackBlurRenderFromView(v);
                        }

                        enterKeyguardSpaceScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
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
                                trackBlurRenderFromView(v);
                                if (param.args.length >= 2) param.args[1] = 1.65f;
                            }
                        }

                        enterKeyguardSpaceScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void patchLockscreenClassLoader(final ClassLoader cl, final String tag, final boolean isSystemUi) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        enableLiquidGlassShaderOnly(cl);
        int hooks = 0;

        // 1. THEME EDITOR (com.bbk.theme only — zero QS in this process)
        if (sIsThemeEditorProcess) {
            try {
                Class<?> tierEnum = XposedHelpers.findClassIfExists("com.bbk.theme.utils.glass.MaterialEffectTier", cl);
                Class<?> xdC = XposedHelpers.findClassIfExists("xd.c", cl);
                if (tierEnum != null && xdC != null) {
                    Object strongTier = XposedHelpers.getStaticObjectField(tierEnum, "STRONG");
                    if (strongTier != null) {
                        XposedBridge.hookAllMethods(xdC, "getEffectTier", XC_MethodReplacement.returnConstant(strongTier));
                        hooks++;
                    }
                }
            } catch (Throwable ignored) {}

            Class<?> themeUcI = XposedHelpers.findClassIfExists("uc.i", cl);
            if (themeUcI != null) {
                hooks += hookBooleanMethod(themeUcI, "isClockBlurSupported", true);
                hooks += hookBooleanMethod(themeUcI, "isSimplifiedMode", false);
                hooks += hookBooleanMethod(themeUcI, "getHasWidgetGlass", true);
            }

            Class<?> themeUcB = XposedHelpers.findClassIfExists("uc.b", cl);
            if (themeUcB != null) hooks += hookBooleanMethod(themeUcB, "isSupportBlur", true);

            Class<?> themeGlassUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.u3", cl);
            if (themeGlassUtil != null) {
                hooks += hookBooleanMethod(themeGlassUtil, "isGlassSupported", true);
                hooks += hookBooleanMethod(themeGlassUtil, "isSupportGlassEffect", true);
                hooks += hookBooleanMethod(themeGlassUtil, "isSupportL2Glass", true);
                hooks += hookBooleanMethod(themeGlassUtil, "isL2GlassActive", true);
            }

            Class<?> themeBlurUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.p0", cl);
            if (themeBlurUtil != null) {
                hooks += hookBooleanMethod(themeBlurUtil, "isFeatureSupportBlur", true);
                hooks += hookBooleanMethod(themeBlurUtil, "isSupportBlur", true);
            }

            Class<?> themeEditerDeep = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.utils.w1", cl);
            if (themeEditerDeep != null) {
                hooks += hookBooleanMethod(themeEditerDeep, "isMachineSupportDeep", true);
                hooks += hookBooleanMethod(themeEditerDeep, "isWallPaperNotSupportDeep", false);
            }

            Class<?> themeEditerLight = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.utils.f1", cl);
            if (themeEditerLight != null) {
                hooks += hookBooleanMethod(themeEditerLight, "isSupportReflectLight", true);
                hooks += hookBooleanMethod(themeEditerLight, "isSupportTouchLight", true);
            }

            Class<?> editThemeInfo = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.bean.EditThemeInfo", cl);
            if (editThemeInfo != null) hooks += hookBooleanMethod(editThemeInfo, "is3DSupport", true);

            Class<?> vFeatureUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VFeatureUtils", cl);
            if (vFeatureUtils != null) hooks += hookBooleanMethod(vFeatureUtils, "isLiquidFusionEnabled", true);
        }

        // 2. NATIVE STOCK CLOCK GLASS GATES (No ClockMaterialElementConfig override -> no gray box!)
        Class<?> clockMaterialCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial", cl
        );
        if (clockMaterialCls != null) {
            try { XposedHelpers.setStaticObjectField(clockMaterialCls, "sIsGlassSupported", Boolean.TRUE); hooks++; } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticObjectField(clockMaterialCls, "sIsBlurSupported", Boolean.TRUE); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> clockCompanion = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial$Companion", cl
        );
        if (clockCompanion != null) {
            for (String mName : new String[]{"initGlassSupported", "access$initGlassSupported"}) {
                try {
                    XposedBridge.hookAllMethods(clockCompanion, mName, XC_MethodReplacement.returnConstant(Boolean.TRUE));
                    hooks++;
                } catch (Throwable ignored) {}
            }
            hooks += hookBooleanMethod(clockCompanion, "isGlassSupported", true);
            hooks += hookBooleanMethod(clockCompanion, "isBlurSupported", true);
            hooks += hookBooleanMethod(clockCompanion, "isNormalFusionForGlass", true);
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
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. EXACT LOCKSCREEN WIDGET GLASS GATES (no wildcards)
        String[] widgetExactClasses = {
                "com.vivo.systemuiplugin.keyguard.appwidget.entity.WidgetMaterial",
                "com.vivo.systemuiplugin.keyguard.appwidget.entity.WidgetMaterial$Companion",
                "com.vivo.systemuiplugin.keyguard.appwidget.util.WidgetBlurHelper"
        };
        for (String clsName : widgetExactClasses) {
            Class<?> c = XposedHelpers.findClassIfExists(clsName, cl);
            if (c == null) continue;
            hooks += hookBooleanMethod(c, "isGlassSupported", true);
            hooks += hookBooleanMethod(c, "isSupportGlass", true);
            hooks += hookBooleanMethod(c, "isSupportGlassEffect", true);
            hooks += hookBooleanMethod(c, "isBlurSupported", true);
            hooks += hookBooleanMethod(c, "isSupportBlur", true);
        }

        // 4. KEYGUARD-ONLY BLUR DELEGATOR (never touches QS blur delegator)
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
                                View v = (View) param.args[0];
                                cancelPending(PENDING_GLASS_CLEARS, v);
                                trackBlurRenderFromView(v);
                            }
                        }
                        enterKeyguardSpaceScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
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
                        if (param.args != null && param.args.length > 0) {
                            if (isDateOnlyView(param.args[0]) || isBlockedNonLockscreenView(param.args[0])) {
                                param.setResult(null);
                                return;
                            }
                            if (param.args[0] instanceof View) {
                                trackBlurRenderFromView((View) param.args[0]);
                            }
                        }
                        enterKeyguardSpaceScope(cl);
                        param.setObjectExtra(EXTRA_SCOPED, Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_SCOPED))) {
                            exitKeyguardSpaceScope(cl);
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
                hooks += 4;
            } catch (Throwable ignored) {}
        }

        if (hooks > 0) {
            XposedBridge.log("LockscreenGlassHook -> patched " + tag + " (hooks=" + hooks
                    + ", shaderLoaded=" + (sCachedLiquidGlassShader != null) + ")");
        }
    }

    private static int hookBooleanMethod(Class<?> cls, String name, boolean result) {
        int count = 0;
        try {
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getReturnType() == boolean.class) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                    count++;
                }
            }
        } catch (Throwable ignored) {}
        return count;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        final String pkg = lpparam.packageName;
        final boolean isTarget = "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.bbk.theme".equals(pkg);
        if (!isTarget) return;

        final boolean isSystemUi = "com.android.systemui".equals(pkg);
        if ("com.bbk.theme".equals(pkg)) {
            sIsThemeEditorProcess = true;
        }

        installLockscreenFrameworkHooks(lpparam.classLoader, isSystemUi);
        patchLockscreenClassLoader(lpparam.classLoader, pkg + ":main", isSystemUi);

        if ("com.bbk.theme".equals(pkg)) {
            XC_MethodHook clCatcher = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                        String dexPath = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if (dexPath.contains("systemuiplugin") || dexPath.contains("keyguard")) {
                            patchLockscreenClassLoader((ClassLoader) param.thisObject, "Theme:Plugin", false);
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
                                patchLockscreenClassLoader((ClassLoader) res, "SysUI:PluginCtx", true);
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
                                sAppContext = ((Context) res).getApplicationContext();
                                patchLockscreenClassLoader(((Context) res).getClassLoader(), "SysUI:PluginFactory", true);
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }
}
