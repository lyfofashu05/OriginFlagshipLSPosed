package com.lyfofashu05.originflagship;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final String CUSTOM_FONT_ID = "8";
    private static final String TARGET_MANAGER = "com.vivo.systemuiplugin.keyguard.time.ClockFontManager";

    private static volatile String sModuleApkPath = null;
    private static volatile String sExtractedFontPath = null;
    private static final Set<ClassLoader> sHookedLoaders =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static void log(String msg) {
        Log.i(TAG, msg);
        XposedBridge.log(TAG + ": " + msg);
    }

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

        log("loaded in " + pkg);
        hookAssetManagerJson();
        tryHookManager(lpparam.classLoader);
        hookDynamicPluginLoad();
        hookTypefaceResolution();
    }

    private void hookAssetManagerJson() {
        XC_MethodHook jsonHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.args == null || param.args.length == 0) return;
                String name = (String) param.args[0];
                if (!"clock_fonts.json".equals(name)) return;
                Object res = param.getResult();
                if (!(res instanceof InputStream)) return;

                String customPath = ensureExtractedFont();
                if (customPath == null) {
                    log("clock_fonts.json opened but customPath is null");
                    return;
                }

                try {
                    InputStream in = (InputStream) res;
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        baos.write(buf, 0, n);
                    }
                    in.close();

                    String json = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                    if (!json.contains(ASSET_FONT_NAME)) {
                        int idx = json.lastIndexOf(']');
                        if (idx > 0) {
                            String entry = ",\n  {\n"
                                    + "    \"font_id\": \"" + CUSTOM_FONT_ID + "\",\n"
                                    + "    \"font_path\": \"" + customPath + "\",\n"
                                    + "    \"support_weight\": 0,\n"
                                    + "    \"weight_min\": 400,\n"
                                    + "    \"weight_max\": 900,\n"
                                    + "    \"weight_default\": 550\n"
                                    + "  }\n";
                            json = json.substring(0, idx) + entry + json.substring(idx);
                            log("injected font_id=" + CUSTOM_FONT_ID + " into clock_fonts.json -> " + customPath);
                        }
                    }
                    param.setResult(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
                } catch (Throwable t) {
                    log("clock_fonts.json hook err: " + t);
                }
            }
        };

        try {
            XposedHelpers.findAndHookMethod(AssetManager.class, "open", String.class, jsonHook);
        } catch (Throwable ignored) {}
        try {
            XposedHelpers.findAndHookMethod(AssetManager.class, "open", String.class, int.class, jsonHook);
        } catch (Throwable ignored) {}
    }

    private void hookDynamicPluginLoad() {
        try {
            XposedHelpers.findAndHookMethod(
                    ClassLoader.class,
                    "loadClass",
                    String.class,
                    boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof Class<?>) {
                                Class<?> cls = (Class<?>) res;
                                if (TARGET_MANAGER.equals(cls.getName())) {
                                    tryHookManager(cls.getClassLoader());
                                }
                            }
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }

    private void tryHookManager(ClassLoader cl) {
        if (cl == null || !sHookedLoaders.add(cl)) return;
        Class<?> mgrCls = XposedHelpers.findClassIfExists(TARGET_MANAGER, cl);
        if (mgrCls == null) return;

        log("hooking ClockFontManager.getArtFonts");
        try {
            XposedHelpers.findAndHookMethod(mgrCls, "getArtFonts", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object res = param.getResult();
                    if (res instanceof List) {
                        List<?> list = (List<?>) res;
                        log("getArtFonts() returned size=" + list.size());
                        List<?> updated = ensureThirdFontInList(list);
                        if (updated != null) {
                            param.setResult(updated);
                        }
                    }
                }
            });
        } catch (Throwable t) {
            log("hook getArtFonts err: " + t);
        }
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
            log("extract error: " + t);
        }
        return null;
    }

    private List<?> ensureThirdFontInList(List<?> original) {
        if (original == null || original.isEmpty()) return null;
        String customPath = ensureExtractedFont();
        if (customPath == null) return null;

        Object havfTemplate = null;
        for (Object item : original) {
            if (item == null) continue;
            String id = getStringField(item, "fontId");
            if (CUSTOM_FONT_ID.equals(id)) return null; // already present from JSON!
            String path = getStringField(item, "fontPath");
            if ("6".equals(id) || (path != null && path.contains("vivoSansClockHAVF"))) {
                havfTemplate = item;
            }
        }
        if (havfTemplate == null) havfTemplate = original.get(0);

        try {
            Class<?> cls = havfTemplate.getClass();
            Constructor<?> noArg = cls.getDeclaredConstructor();
            noArg.setAccessible(true);
            Object instance = noArg.newInstance();
            for (Field f : getAllFields(cls)) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                String n = f.getName();
                if ("fontId".equals(n)) f.set(instance, CUSTOM_FONT_ID);
                else if ("fontPath".equals(n)) f.set(instance, customPath);
                else if ("isSelected".equals(n)) f.set(instance, false);
                else f.set(instance, f.get(havfTemplate));
            }
            List<Object> copy = new ArrayList<>(original);
            copy.add(instance);
            log("getArtFonts fallback appended font_id=" + CUSTOM_FONT_ID + " (total=" + copy.size() + ")");
            return copy;
        } catch (Throwable t) {
            log("fallback clone err: " + t);
            return null;
        }
    }

    private static String getStringField(Object obj, String fieldName) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), fieldName);
            if (f != null) {
                f.setAccessible(true);
                Object v = f.get(obj);
                return v != null ? v.toString() : null;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static List<Field> getAllFields(Class<?> cls) {
        List<Field> out = new ArrayList<>();
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            Collections.addAll(out, cur.getDeclaredFields());
            cur = cur.getSuperclass();
        }
        return out;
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
                                if (extracted != null) param.args[0] = extracted;
                            }
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }
}
