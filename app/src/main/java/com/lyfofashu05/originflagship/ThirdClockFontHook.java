package com.lyfofashu05.originflagship;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class ThirdClockFontHook implements IXposedHookZygoteInit, IXposedHookLoadPackage {

    private static final String TAG = "OriginFlagship3rdFont";
    private static final String ASSET_FONT_NAME = "vivoSansClockLightHAVF.ttf";
    private static final String CUSTOM_FONT_ID = "99";
    private static volatile String sModuleApkPath = null;
    private static volatile String sExtractedFontPath = null;

    @Override
    public void initZygote(StartupParam startupParam) {
        sModuleApkPath = startupParam.modulePath;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;
        String pkg = lpparam.packageName;
        if (!"com.vivo.systemuiplugin".equals(pkg) && !"com.android.systemui".equals(pkg)) {
            return;
        }

        XposedBridge.log(TAG + ": hooking " + pkg);
        hookClockFontLists(lpparam.classLoader);
        hookTypefaceResolution();
    }

    private static synchronized String ensureExtractedFont() {
        if (sExtractedFontPath != null && new File(sExtractedFontPath).isFile()) {
            return sExtractedFontPath;
        }
        try {
            Context ctx = AndroidAppHelper.currentApplication();
            File baseDir = (ctx != null && ctx.getCacheDir() != null)
                    ? ctx.getCacheDir()
                    : new File("/data/local/tmp");
            File outFile = new File(baseDir, ASSET_FONT_NAME);

            if (sModuleApkPath != null) {
                try (ZipFile zf = new ZipFile(sModuleApkPath)) {
                    ZipEntry entry = zf.getEntry("assets/" + ASSET_FONT_NAME);
                    if (entry != null) {
                        if (!outFile.exists() || outFile.length() != entry.getSize()) {
                            try (InputStream in = zf.getInputStream(entry);
                                 FileOutputStream out = new FileOutputStream(outFile)) {
                                byte[] buf = new byte[8192];
                                int n;
                                while ((n = in.read(buf)) > 0) {
                                    out.write(buf, 0, n);
                                }
                            }
                            outFile.setReadable(true, false);
                        }
                        sExtractedFontPath = outFile.getAbsolutePath();
                        return sExtractedFontPath;
                    }
                }
            }
            File fallback = new File("/data/local/tmp/" + ASSET_FONT_NAME);
            if (fallback.isFile()) {
                sExtractedFontPath = fallback.getAbsolutePath();
                return sExtractedFontPath;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": extract error: " + t);
        }
        return null;
    }

    private void hookClockFontLists(ClassLoader cl) {
        String[] candidateClasses = new String[] {
                "com.vivo.systemuiplugin.clock.TimeFontViewBinder",
                "com.vivo.systemuiplugin.lockscreen.clock.TimeFontViewBinder",
                "com.vivo.systemuiplugin.clock.ClockFontManager",
                "com.vivo.systemuiplugin.clock.ClockFontHelper",
                "com.vivo.keyguard.clock.TimeFontViewBinder"
        };

        for (String clsName : candidateClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            for (Method m : cls.getDeclaredMethods()) {
                Class<?>[] params = m.getParameterTypes();
                boolean takesList = params.length == 1 && List.class.isAssignableFrom(params[0]);
                boolean returnsList = List.class.isAssignableFrom(m.getReturnType());

                if (takesList) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args[0] instanceof List) {
                                List<?> updated = maybeAppendThirdFont((List<?>) param.args[0]);
                                if (updated != null) {
                                    param.args[0] = updated;
                                }
                            }
                        }
                    });
                } else if (returnsList) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof List) {
                                List<?> updated = maybeAppendThirdFont((List<?>) res);
                                if (updated != null) {
                                    param.setResult(updated);
                                }
                            }
                        }
                    });
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private List<?> maybeAppendThirdFont(List<?> original) {
        if (original == null || original.isEmpty()) return null;
        String customPath = ensureExtractedFont();
        if (customPath == null) return null;

        Object havfTemplate = null;
        for (Object item : original) {
            if (item == null) continue;
            String id = readStringField(item, "fontId", "font_id", "id", "mFontId");
            if (CUSTOM_FONT_ID.equals(id)) {
                return null; // already injected
            }
            String path = readStringField(item, "fontPath", "font_path", "path", "mFontPath");
            if (path != null && path.contains("HAVF")) {
                havfTemplate = item;
            }
        }
        if (havfTemplate == null) return null;

        Object cloned = cloneClockFont(havfTemplate, CUSTOM_FONT_ID, customPath);
        if (cloned == null) return null;

        List<Object> copy = new ArrayList<>(original);
        copy.add(cloned);
        return copy;
    }

    private Object cloneClockFont(Object template, String newId, String newPath) {
        try {
            Class<?> cls = template.getClass();
            Object instance = null;
            try {
                Constructor<?> noArg = cls.getDeclaredConstructor();
                noArg.setAccessible(true);
                instance = noArg.newInstance();
            } catch (Throwable ignored) {
                // Fallback: pick first constructor with default values
                for (Constructor<?> c : cls.getDeclaredConstructors()) {
                    c.setAccessible(true);
                    Class<?>[] pts = c.getParameterTypes();
                    Object[] args = new Object[pts.length];
                    for (int i = 0; i < pts.length; i++) {
                        if (pts[i] == boolean.class) args[i] = false;
                        else if (pts[i] == int.class) args[i] = 0;
                        else if (pts[i] == long.class) args[i] = 0L;
                        else if (pts[i] == float.class) args[i] = 0f;
                        else if (pts[i] == double.class) args[i] = 0d;
                        else args[i] = null;
                    }
                    try {
                        instance = c.newInstance(args);
                        break;
                    } catch (Throwable ignored2) {}
                }
            }
            if (instance == null) return null;

            // Shallow-copy all fields from stock HAVF ClockFont so stretch/depth/glass flags stay 100% intact
            Class<?> cur = cls;
            while (cur != null && cur != Object.class) {
                for (Field f : cur.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    f.set(instance, f.get(template));
                }
                cur = cur.getSuperclass();
            }

            writeStringField(instance, newId, "fontId", "font_id", "id", "mFontId");
            writeStringField(instance, newPath, "fontPath", "font_path", "path", "mFontPath");
            return instance;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": cloneClockFont error: " + t);
            return null;
        }
    }

    private void hookTypefaceResolution() {
        try {
            XposedHelpers.findAndHookMethod(
                    Typeface.class,
                    "createFromFile",
                    String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            String path = (String) param.args[0];
                            if (path != null && path.endsWith(ASSET_FONT_NAME)) {
                                String extracted = ensureExtractedFont();
                                if (extracted != null) {
                                    param.args[0] = extracted;
                                }
                            }
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }

    private static String readStringField(Object obj, String... names) {
        for (String name : names) {
            try {
                Object v = XposedHelpers.getObjectField(obj, name);
                if (v != null) return v.toString();
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void writeStringField(Object obj, String value, String... names) {
        for (String name : names) {
            try {
                Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
                if (f != null && f.getType() == String.class) {
                    f.setAccessible(true);
                    f.set(obj, value);
                    return;
                }
            } catch (Throwable ignored) {}
        }
    }
}
