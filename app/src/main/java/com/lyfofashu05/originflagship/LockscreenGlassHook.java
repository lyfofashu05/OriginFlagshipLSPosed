package com.lyfofashu05.originflagship;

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

    private static final String EXTRA_BYPASS = "ls_qs_bypass";
    private static final long SCREEN_OFF_DEFER_MS = 450L;
    private static final int MAX_HEADSUP_BLUR_RADIUS = 24;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>());
    private static final Map<Object, Boolean> NON_LOCKSCREEN_BLUR_RENDERS =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static final Map<View, Runnable> PENDING_GLASS_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());
    private static final Map<View, Runnable> PENDING_RIM_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());

    private static final ThreadLocal<Integer> QS_BYPASS_DEPTH = new ThreadLocal<Integer>() {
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
    private static volatile int sDebugLogCount = 0;

    private static volatile boolean sOrigSpaceCaptured = false;
    private static volatile Object sOrigSupportSpace = Boolean.FALSE;
    private static volatile Object sOrigVersionSpace = Integer.valueOf(0);

    private static boolean isQsBypassActive() {
        if (sIsThemeEditorProcess) return false;
        Integer d = QS_BYPASS_DEPTH.get();
        return d != null && d > 0;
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

    private static void patchFrameworkLiquidGlass(ClassLoader cl) {
        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                captureOriginalSpaceSettings(blurSettings);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_LIQUID_GLASS", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_REALTIME_BLUR", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_NATIVE_BLUR", Boolean.TRUE);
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

    private static void enterQsBypass(ClassLoader cl) {
        if (sIsThemeEditorProcess) return;
        Integer cur = QS_BYPASS_DEPTH.get();
        int next = (cur == null ? 0 : cur) + 1;
        QS_BYPASS_DEPTH.set(next);
        if (next == 1 && sOrigSpaceCaptured) {
            try {
                Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
                if (blurSettings != null) {
                    XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", sOrigSupportSpace);
                    XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", sOrigVersionSpace);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void exitQsBypass(ClassLoader cl) {
        if (sIsThemeEditorProcess) return;
        Integer cur = QS_BYPASS_DEPTH.get();
        int next = Math.max(0, (cur == null ? 0 : cur) - 1);
        QS_BYPASS_DEPTH.set(next);
        if (next == 0) {
            try {
                Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
                if (blurSettings != null) {
                    XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", Boolean.TRUE);
                    XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", Integer.valueOf(2));
                }
            } catch (Throwable ignored) {}
        }
    }

    private static boolean isHeadsUpRowObject(Object rowObj) {
        if (rowObj == null) return false;
        try {
            Object pinned = XposedHelpers.callMethod(rowObj, "isPinned");
            if (Boolean.TRUE.equals(pinned)) return true;
        } catch (Throwable ignored) {}
        try {
            Object headsUp = XposedHelpers.callMethod(rowObj, "isHeadsUp");
            if (Boolean.TRUE.equals(headsUp)) return true;
        } catch (Throwable ignored) {}
        try {
            Object headsUpState = XposedHelpers.callMethod(rowObj, "isHeadsUpState");
            if (Boolean.TRUE.equals(headsUpState)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isInsideHeadsUpRow(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 8 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName();
            if (cn.contains("ExpandableNotificationRow")) {
                return isHeadsUpRowObject(cur);
            }
            if (cn.contains("HeadsUp")) {
                return true;
            }
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static boolean isCallerQsOrNotif() {
        if (isQsBypassActive()) return true;
        if (sIsThemeEditorProcess) return false;
        StackTraceElement[] trace = Thread.currentThread().getStackTrace();
        int limit = Math.min(trace.length, 24);
        for (int i = 3; i < limit; i++) {
            String cn = trace[i].getClassName().toLowerCase(Locale.ROOT);
            if (cn.contains("keyguard.time") || cn.contains("keyguard.appwidget")
                    || cn.contains("keyguard.blur") || cn.contains("com.bbk.theme")) {
                return false;
            }
            if (cn.contains(".qs.") || cn.contains("qscenter") || cn.contains("superqs")
                    || cn.contains("quicksetting") || cn.contains("qspanel") || cn.contains("qstile")
                    || cn.contains("qsseekbar") || cn.contains("controlcenter")
                    || cn.contains("vivonotificationblur") || cn.contains("headsup")
                    || cn.contains("expandablenotification") || cn.contains("notificationbackground")
                    || cn.contains("notificationstack") || cn.contains("notificationrow")
                    || cn.contains("activatablenotification")
                    || cn.contains("island") || cn.contains("common_control")
                    || cn.contains("bouncer") || cn.contains("wm.shell")
                    || cn.contains("split") || cn.contains("freeform")
                    || cn.contains("multiwindow") || cn.contains(".aod.")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isQsOrNotifView(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 12 && cur instanceof View; depth++) {
            View v = (View) cur;
            String cn = v.getClass().getName().toLowerCase(Locale.ROOT);

            if (cn.contains("keyguard.time") || cn.contains("keyguard.appwidget")
                    || cn.contains("timefont") || cn.contains("timecomponent")
                    || cn.contains("s9time") || cn.contains("keyguardclock")
                    || cn.contains("keyguardwidget") || cn.contains("lockwidget")
                    || cn.contains("infowidget")) {
                return false;
            }

            if (cn.contains(".qs.") || cn.contains("qscenter") || cn.contains("superqs")
                    || cn.contains("quicksetting") || cn.contains("qstile") || cn.contains("qspanel")
                    || cn.contains("qsseekbar") || cn.contains("controlcenter")
                    || cn.contains("vivoeffect") || cn.contains("common_control")
                    || cn.contains("vivopaneltile") || cn.contains("headsup")
                    || cn.contains("expandablenotificationrow") || cn.contains("activatablenotificationview")
                    || cn.contains("notificationbackgroundview") || cn.contains("notificationcontentview")
                    || cn.contains("notificationstackscrolllayout") || cn.contains("notificationchildrencontainer")
                    || cn.contains("island")
                    || cn.contains("numpad") || cn.contains("keypad") || cn.contains("pinpad")
                    || cn.contains("bouncer") || cn.contains("passwordkey") || cn.contains("keybutton")
                    || cn.contains("split") || cn.contains("freeform") || cn.contains("multiwindow")
                    || cn.contains("volume")) {
                return true;
            }

            try {
                int id = v.getId();
                if (id != View.NO_ID && v.getResources() != null) {
                    String entry = v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                    if (entry.contains("keyguard_clock") || entry.contains("keyguard_widget")) {
                        return false;
                    }
                    if (entry.contains("qs_") || entry.contains("qscenter") || entry.contains("super_qs")
                            || entry.contains("quick_settings")
                            || entry.contains("notification_stack") || entry.contains("notif_row")
                            || entry.contains("bouncer") || entry.contains("keypad") || entry.contains("pin_")) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
            cur = v.getParent();
        }
        return false;
    }

    private static boolean isNonLockscreenBlurRender(Object blurRender) {
        if (blurRender == null || sIsThemeEditorProcess) return false;
        Boolean cached = NON_LOCKSCREEN_BLUR_RENDERS.get(blurRender);
        if (cached != null) return cached;

        boolean nonLockscreen = false;
        try {
            Class<?> c = blurRender.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    try {
                        f.setAccessible(true);
                        Object val = f.get(blurRender);
                        if (val == null) continue;
                        String vcn = val.getClass().getName();
                        if (vcn.contains("ViewRootImpl")) {
                            Object titleObj = XposedHelpers.callMethod(val, "getTitle");
                            if (titleObj != null) {
                                String t = String.valueOf(titleObj).toLowerCase(Locale.ROOT);
                                if (t.contains("qscenter") || t.contains("superqs")
                                        || t.contains("controlcenter") || t.contains("qs_")
                                        || t.contains("island") || t.contains("volume")
                                        || t.contains("split") || t.contains("freeform")
                                        || t.contains("multiwindow") || t.contains("aod")
                                        || t.contains("bouncer")) {
                                    nonLockscreen = true;
                                }
                            }
                            break;
                        }
                    } catch (Throwable ignored) {}
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}

        NON_LOCKSCREEN_BLUR_RENDERS.put(blurRender, nonLockscreen);
        if (nonLockscreen) {
            try { XposedHelpers.setIntField(blurRender, "mSpaceSystemVersion", 0); } catch (Throwable ignored) {}
            try { XposedHelpers.setIntField(blurRender, "mSpaceSystemLevel", 0); } catch (Throwable ignored) {}
        }
        return nonLockscreen;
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
        if (clsName.contains("date") || clsName.contains("week")
                || clsName.contains("lunar") || clsName.contains("owner")) {
            return true;
        }
        try {
            int id = v.getId();
            if (id != View.NO_ID && v.getResources() != null) {
                String entry = v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                if (entry.contains("date") || entry.contains("week")
                        || entry.contains("lunar") || entry.contains("owner")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            CharSequence cs = tv.getText();
            if (cs != null) {
                String txt = cs.toString().trim().toLowerCase(Locale.ROOT);
                if (!txt.isEmpty() && txt.length() <= 36) {
                    if (DATE_TEXT_PATTERN.matcher(txt).matches()
                            || txt.contains("\u6708") || txt.contains("\u65e5")) {
                        return true;
                    }
                }
            }
            if (tv.getTextSize() < 90f
                    && !clsName.contains("timefont")
                    && !clsName.contains("clock")) {
                return true;
            }
        }
        return false;
    }

    private static void cancelPending(Map<View, Runnable> map, View v) {
        if (v == null) return;
        Runnable old = map.remove(v);
        if (old != null) v.removeCallbacks(old);
    }

    private static void scheduleDeferred(
            final Map<View, Runnable> map,
            final View v,
            final XC_MethodHook.MethodHookParam param
    ) {
        cancelPending(map, v);
        final Object target = param.thisObject;
        final Object[] argsCopy = (param.args != null) ? param.args.clone() : new Object[0];
        Runnable task = new Runnable() {
            @Override
            public void run() {
                map.remove(v);
                IN_DEFERRED_CLEAR.set(Boolean.TRUE);
                try {
                    XposedBridge.invokeOriginalMethod(param.method, target, argsCopy);
                } catch (Throwable ignored) {
                } finally {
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

    private static void wrapQsNotifBlurMethods(Class<?> cls, final ClassLoader cl) {
        if (cls == null) return;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge()) continue;
            String lower = m.getName().toLowerCase(Locale.ROOT);
            if (lower.contains("blur") || lower.contains("material") || lower.contains("effect")
                    || lower.contains("space") || lower.contains("glass") || lower.contains("bg")
                    || lower.contains("background") || lower.contains("color")
                    || lower.contains("theme") || lower.contains("style")
                    || lower.contains("attached") || lower.contains("init")
                    || lower.contains("update")) {
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            enterQsBypass(cl);
                            param.setObjectExtra(EXTRA_BYPASS, Boolean.TRUE);
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_BYPASS))) {
                                exitQsBypass(cl);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void installLockscreenFrameworkHooks(final ClassLoader cl, final boolean isSystemUi) {
        if (sFrameworkHooked) return;
        sFrameworkHooked = true;

        patchFrameworkLiquidGlass(cl);

        // Only ensure glass blur isn't hard-disabled by prop (never touch tierlevel/series/lowram/multiwindow)
        try {
            Class<?> sysProps = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
            if (sysProps != null) {
                XposedBridge.hookAllMethods(sysProps, "get", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && "persist.sys.disable_glass_blur".equals(param.args[0])) {
                            param.setResult("false");
                        }
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && "persist.sys.disable_glass_blur".equals(param.args[0])) {
                            param.setResult(false);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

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

        // Concrete VivoBlurRender: ON for lockscreen, BYPASSED for QS & Notifications
        try {
            Class<?> vivoBlurRender = XposedHelpers.findClassIfExists("android.view.blur.VivoBlurRender", cl);
            if (vivoBlurRender != null) {
                XC_MethodHook boolWithQsBypass = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isQsBypassActive() || isNonLockscreenBlurRender(param.thisObject) || isCallerQsOrNotif()) {
                            param.setResult(false);
                        } else {
                            param.setResult(true);
                        }
                    }
                };
                XC_MethodHook spaceVerWithQsBypass = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isQsBypassActive() || isNonLockscreenBlurRender(param.thisObject) || isCallerQsOrNotif()) {
                            param.setResult(0);
                        } else {
                            param.setResult(2);
                        }
                    }
                };
                XC_MethodHook spaceLvlWithQsBypass = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isQsBypassActive() || isNonLockscreenBlurRender(param.thisObject) || isCallerQsOrNotif()) {
                            param.setResult(0);
                        } else {
                            param.setResult(1);
                        }
                    }
                };

                try { XposedBridge.hookAllMethods(vivoBlurRender, "isSupportGlassEffect", boolWithQsBypass); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "isSpaceSystemEnabled", boolWithQsBypass); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "getSpaceSystemVersion", spaceVerWithQsBypass); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "getSpaceSystemLevel", spaceLvlWithQsBypass); } catch (Throwable ignored) {}

                XC_MethodHook qsWindowFrameBypass = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isNonLockscreenBlurRender(param.thisObject)) {
                            enterQsBypass(cl);
                            param.setObjectExtra(EXTRA_BYPASS, Boolean.TRUE);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_BYPASS))) {
                            exitQsBypass(cl);
                        }
                    }
                };
                for (String mName : new String[]{"onPreDraw", "draw", "updateBlur", "updateBlurGeometry", "doFrame"}) {
                    try { XposedBridge.hookAllMethods(vivoBlurRender, mName, qsWindowFrameBypass); } catch (Throwable ignored) {}
                }
            }

            Class<?> frameCb = XposedHelpers.findClassIfExists("android.view.blur.VivoBlurRender$VivoBlurFrameCallback", cl);
            if (frameCb != null) {
                XposedBridge.hookAllMethods(frameCb, "doFrame", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Object outer = XposedHelpers.getObjectField(param.thisObject, "this$0");
                            if (isNonLockscreenBlurRender(outer)) {
                                enterQsBypass(cl);
                                param.setObjectExtra(EXTRA_BYPASS, Boolean.TRUE);
                            }
                        } catch (Throwable ignored) {}
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_BYPASS))) {
                            exitQsBypass(cl);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // FtFeature: answer any glass key for lockscreen (never QS/Notifications/AOD/Split)
        try {
            Class<?> ftFeature = XposedHelpers.findClassIfExists("android.util.FtFeature", cl);
            if (ftFeature != null) {
                XposedBridge.hookAllMethods(ftFeature, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String key = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if (key.contains("glass")) {
                            if (!isCallerQsOrNotif()) {
                                param.setResult(true);
                            }
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Direct AGSL uniform boost (1:1 parity with editor preview)
        try {
            Class<?> rtShader = XposedHelpers.findClassIfExists("android.graphics.RuntimeShader", cl);
            if (rtShader != null) {
                XposedBridge.hookAllMethods(rtShader, "setFloatUniform", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isQsBypassActive()) return;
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

        // VivoViewImpl: Lockscreen Clock + Widgets get glass; Heads-Up gets light 24px untinted blur; QS bypassed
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

                        boolean blockedQs = isQsOrNotifView(v);
                        boolean blockedDate = !blockedQs && isDateOnlyView(v);
                        if (sDebugLogCount < 8) {
                            sDebugLogCount++;
                            XposedBridge.log("LockscreenGlassHook -> setLiquidGlassEffect view="
                                    + (v != null ? v.getClass().getName() : "null")
                                    + " blockedQs=" + blockedQs + " blockedDate=" + blockedDate);
                        }

                        if (blockedQs || blockedDate) {
                            param.setResult(null);
                            return;
                        }

                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            float val = (Float) param.args[0];
                            if (val <= 0f) {
                                if (isSystemUi && v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                    scheduleDeferred(PENDING_GLASS_CLEARS, v, param);
                                    param.setResult(null);
                                    return;
                                }
                            } else {
                                cancelPending(PENDING_GLASS_CLEARS, v);
                                patchFrameworkLiquidGlass(cl);
                                if (val < 1.35f) param.args[0] = 1.35f;
                            }
                        } else {
                            patchFrameworkLiquidGlass(cl);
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

                        if (isQsOrNotifView(v) || isDateOnlyView(v)) {
                            param.setResult(null);
                            return;
                        }

                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                            int state = (Integer) param.args[0];
                            if (state == 0) {
                                if (isSystemUi && v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                    scheduleDeferred(PENDING_RIM_CLEARS, v, param);
                                    param.setResult(null);
                                    return;
                                }
                            } else {
                                cancelPending(PENDING_RIM_CLEARS, v);
                                patchFrameworkLiquidGlass(cl);
                                if (param.args.length >= 2) param.args[1] = 1.65f;
                            }
                        }
                    }
                });

                // Bypass SpaceSystem v2 on QS/Notif views AND cap heavy blur radius on Heads-Up popups
                for (Method m : vivoViewImpl.getDeclaredMethods()) {
                    if (m.isSynthetic() || m.isBridge()) continue;
                    String mName = m.getName();
                    if ("setLiquidGlassEffect".equals(mName) || "setLiquidGlassRimLight".equals(mName)) continue;
                    String lower = mName.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("set") || lower.startsWith("enable") || lower.startsWith("update")) {
                        if (lower.contains("material") || lower.contains("blur")
                                || lower.contains("space") || lower.contains("borderlight")
                                || lower.contains("rimlight") || lower.contains("light")) {
                            final boolean blockSpaceLight = lower.contains("space")
                                    || lower.contains("borderlight") || lower.contains("rimlight");
                            final boolean isRadiusSetter = lower.contains("blurradius");
                            try {
                                XposedBridge.hookMethod(m, new XC_MethodHook() {
                                    @Override
                                    protected void beforeHookedMethod(MethodHookParam param) {
                                        Object v = null;
                                        try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                        if (isQsOrNotifView(v)) {
                                            if (blockSpaceLight) {
                                                param.setResult(null);
                                                return;
                                            }
                                            if (isRadiusSetter && isInsideHeadsUpRow(v) && param.args != null) {
                                                for (int i = 0; i < param.args.length; i++) {
                                                    if (param.args[i] instanceof Integer && (Integer) param.args[i] > MAX_HEADSUP_BLUR_RADIUS) {
                                                        param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                                    } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                                        param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                                                    }
                                                }
                                            }
                                            enterQsBypass(cl);
                                            param.setObjectExtra(EXTRA_BYPASS, Boolean.TRUE);
                                        }
                                    }

                                    @Override
                                    protected void afterHookedMethod(MethodHookParam param) {
                                        if (Boolean.TRUE.equals(param.getObjectExtra(EXTRA_BYPASS))) {
                                            exitQsBypass(cl);
                                        }
                                    }
                                });
                            } catch (Throwable ignored) {}
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void patchLockscreenClassLoader(final ClassLoader cl, final String tag, final boolean isSystemUi) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        patchFrameworkLiquidGlass(cl);
        int hooks = 0;

        // Enable Liquid Fusion in both Editor and SystemUIPlugin
        Class<?> vFeatureUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VFeatureUtils", cl);
        if (vFeatureUtils != null) hooks += hookBooleanMethod(vFeatureUtils, "isLiquidFusionEnabled", true);

        // 1. THEME EDITOR (com.bbk.theme — zero QS/Notifications here)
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
        }

        // 2. ACTIVE QS & HEADS-UP / NOTIFICATION BYPASS + TINT REMOVAL + SMOOTH BLUR CAP
        if (isSystemUi) {
            // 2a. Heads-Up tint removal on NotificationBackgroundView
            Class<?> notifBgView = XposedHelpers.findClassIfExists(
                    "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
            );
            if (notifBgView != null) {
                XC_MethodHook stripHeadsUpTint = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isInsideHeadsUpRow(param.thisObject)
                                && param.args != null && param.args.length > 0
                                && param.args[0] instanceof Integer) {
                            param.args[0] = 0;
                        }
                    }
                };
                try { XposedBridge.hookAllMethods(notifBgView, "setTint", stripHeadsUpTint); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(notifBgView, "setTintColor", stripHeadsUpTint); hooks++; } catch (Throwable ignored) {}
            }

            // 2b. Heads-Up tint removal on ExpandableNotificationRow / ActivatableNotificationView
            for (String rowClsName : new String[]{
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
                    "com.android.systemui.statusbar.notification.row.ActivatableNotificationView"
            }) {
                Class<?> rCls = XposedHelpers.findClassIfExists(rowClsName, cl);
                if (rCls == null) continue;
                XC_MethodHook clearRowTint = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isHeadsUpRowObject(param.thisObject)
                                && param.args != null && param.args.length > 0
                                && param.args[0] instanceof Integer) {
                            param.args[0] = 0;
                        }
                    }
                };
                try { XposedBridge.hookAllMethods(rCls, "setBackgroundTintColor", clearRowTint); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(rCls, "setTintColor", clearRowTint); hooks++; } catch (Throwable ignored) {}
            }

            // 2c. VivoNotificationBlurController: bypass SpaceSystem v2 + cap heavy laggy blur radius to 24px
            Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
            if (notifBlurCtrl != null) {
                wrapQsNotifBlurMethods(notifBlurCtrl, cl);
                XC_MethodHook capReturnRadius = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (res instanceof Integer && (Integer) res > MAX_HEADSUP_BLUR_RADIUS) {
                            param.setResult(MAX_HEADSUP_BLUR_RADIUS);
                        } else if (res instanceof Float && (Float) res > (float) MAX_HEADSUP_BLUR_RADIUS) {
                            param.setResult((float) MAX_HEADSUP_BLUR_RADIUS);
                        }
                    }
                };
                XC_MethodHook capArgRadius = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null) return;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof Integer && (Integer) param.args[i] > MAX_HEADSUP_BLUR_RADIUS) {
                                param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                            } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                            }
                        }
                    }
                };
                try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotifBlurRadius", capReturnRadius); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotificationBlurRadius", capReturnRadius); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(notifBlurCtrl, "setNotifBlurRadius", capArgRadius); hooks++; } catch (Throwable ignored) {}
                hooks++;
            }

            String[] qsAndNotifClasses = {
                    "com.vivo.systemuiplugin.systemui.vivoqscenter.QSCenterWindowView",
                    "com.vivo.systemuiplugin.systemui.vivoqscenter.VivoSuperQSPanel",
                    "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoDetailCoverView",
                    "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoFocusDetailItemView",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoQsSeekBar",
                    "com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectConstraintLayout",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectFrameLayout",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectImageView",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectSimpleView",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectTextView",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectListView",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectRelativeLayout",
                    "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectLinearLayout",
                    "com.vivo.systemuiplugin.common_control.blur.CommonControlBlurHelper",
                    "com.vivo.systemuiplugin.android.systemui.qs.paneltile.VivoPanelTileViewImpl",
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
                    "com.android.systemui.statusbar.notification.row.ActivatableNotificationView",
                    "com.android.systemui.statusbar.notification.row.NotificationBackgroundView",
                    "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout",
                    "com.android.systemui.qs.QSPanel",
                    "com.android.systemui.qs.QuickQSPanel"
            };
            for (String qn : qsAndNotifClasses) {
                Class<?> qCls = XposedHelpers.findClassIfExists(qn, cl);
                if (qCls != null) {
                    wrapQsNotifBlurMethods(qCls, cl);
                    hooks++;
                }
            }
        }

        // 3. NATIVE STOCK CLOCK LIQUID GLASS GATES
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

        // 4. LOCKSCREEN WIDGET GLASS GATES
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

        // 5. KEYGUARD-ONLY BLUR DELEGATOR
        Class<?> kgBlurDelegator = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl
        );
        if (kgBlurDelegator != null) {
            try {
                XposedBridge.hookAllMethods(kgBlurDelegator, "setLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0) {
                            if (isDateOnlyView(param.args[0]) || isQsOrNotifView(param.args[0])) {
                                param.setResult(null);
                                return;
                            }
                            if (param.args[0] instanceof View) {
                                cancelPending(PENDING_GLASS_CLEARS, (View) param.args[0]);
                            }
                        }
                        patchFrameworkLiquidGlass(cl);
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "clearLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        if (isSystemUi && param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            View v = (View) param.args[0];
                            if (!isDateOnlyView(v) && !isQsOrNotifView(v)
                                    && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                scheduleDeferred(PENDING_GLASS_CLEARS, v, param);
                                param.setResult(null);
                            }
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "setLiquidGlassRimLightIfNeeded", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && (isDateOnlyView(param.args[0]) || isQsOrNotifView(param.args[0]))) {
                            param.setResult(null);
                            return;
                        }
                        patchFrameworkLiquidGlass(cl);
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
        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true)) return;
        final String pkg = lpparam.packageName;
        final boolean isTarget = "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.bbk.theme".equals(pkg);
        if (!isTarget) return;

        final boolean isSystemUi = "com.android.systemui".equals(pkg);
        if ("com.bbk.theme".equals(pkg)) {
            sIsThemeEditorProcess = true;
        }

        XposedBridge.log("LockscreenGlassHook -> handleLoadPackage: " + pkg);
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
                                patchLockscreenClassLoader(((Context) res).getClassLoader(), "SysUI:PluginFactory", true);
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }
}
