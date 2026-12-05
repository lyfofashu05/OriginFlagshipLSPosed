package com.lyfofashu05.originflagship;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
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
    private static final String CUSTOM_FONT_ID = "99";
    private static final String TARGET_MANAGER = "com.vivo.systemuiplugin.keyguard.time.ClockFontManager";

    private static volatile String sModuleApkPath = null;
    private static volatile String sExtractedFontPath = null;
    private static final Set<ClassLoader> sHookedLoaders =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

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

        XposedBridge.log(TAG + ": loaded in " + pkg);
        tryHookManager(lpparam.classLoader);
        hookDynamicPluginLoad();
        hookTypefaceResolution();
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

        XposedBridge.log(TAG + ": hooking ClockFontManager.getArtFonts & initClockFonts");

        // 1. Hook getArtFonts() -> Custom tab stretchable fonts list
        try {
            XposedHelpers.findAndHookMethod(mgrCls, "getArtFonts", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object res = param.getResult();
                    if (res instanceof List) {
                        List<?> updated = appendThirdFont((List<?>) res, "getArtFonts");
                        if (updated != null) {
                            param.setResult(updated);
                        }
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook getArtFonts err: " + t);
        }

        // 2. Hook initClockFonts(Context) -> populates clockFonts field used by lockscreen
        try {
            XposedHelpers.findAndHookMethod(mgrCls, "initClockFonts", Context.class, new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Field f = XposedHelpers.findFieldIfExists(mgrCls, "clockFonts");
                        if (f == null) return;
                        f.setAccessible(true);
                        Object target = Modifier.isStatic(f.getModifiers()) ? null : param.thisObject;
                        Object val = f.get(target);
                        if (val instanceof List) {
                            List<?> updated = appendThirdFont((List<?>) val, "initClockFonts");
                            if (updated != null) {
                                try {
                                    ((List<Object>) val).add(updated.get(updated.size() - 1));
                                } catch (Throwable ignored) {
                                    f.set(target, updated);
                                }
                            }
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": initClockFonts field err: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook initClockFonts err: " + t);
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
            XposedBridge.log(TAG + ": extract error: " + t);
        }
        return null;
    }

    private List<?> appendThirdFont(List<?> original, String source) {
        if (original == null || original.isEmpty()) return null;
        String customPath = ensureExtractedFont();
        if (customPath == null) return null;

        Object havfTemplate = null;
        for (Object item : original) {
            if (item == null) continue;
            String id = getStringField(item, "fontId");
            if (CUSTOM_FONT_ID.equals(id)) return null; // already added
            String path = getStringField(item, "fontPath");
            if (path != null && path.contains("vivoSansClockHAVF")) {
                havfTemplate = item;
            }
        }
        if (havfTemplate == null) {
            // Fallback: clone first item in getArtFonts if path wasn't named vivoSansClockHAVF
            if ("getArtFonts".equals(source)) {
                havfTemplate = original.get(0);
            } else {
                return null;
            }
        }

        Object cloned = cloneItem(havfTemplate, customPath);
        if (cloned == null) return null;

        List<Object> copy = new ArrayList<>(original);
        copy.add(cloned);
        XposedBridge.log(TAG + ": [" + source + "] injected 3rd font (total=" + copy.size() + ") -> " + cloned);
        return copy;
    }

    private Object cloneItem(Object template, String newPath) {
        try {
            Class<?> cls = template.getClass();
            Constructor<?> noArg = cls.getDeclaredConstructor();
            noArg.setAccessible(true);
            Object instance = noArg.newInstance();

            for (Field f : getAllFields(cls)) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                String name = f.getName();
                if ("fontId".equals(name)) {
                    f.set(instance, CUSTOM_FONT_ID);
                } else if ("fontPath".equals(name)) {
                    f.set(instance, newPath);
                } else if ("isSelected".equals(name)) {
                    f.set(instance, false);
                } else {
                    f.set(instance, f.get(template));
                }
            }
            return instance;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": cloneItem err: " + t);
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
