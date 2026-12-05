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
    private static final String CUSTOM_FONT_ID_STR = "99";
    private static final int CUSTOM_FONT_ID_INT = 99;
    private static final String TARGET_MANAGER = "com.vivo.systemuiplugin.keyguard.time.ClockFontManager";

    private static volatile String sModuleApkPath = null;
    private static volatile String sExtractedFontPath = null;
    private static volatile Object sCachedThirdFont = null;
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

        XposedBridge.log(TAG + ": hooking " + TARGET_MANAGER + " on " + cl);
        for (Method m : mgrCls.getDeclaredMethods()) {
            String name = m.getName();
            if ("getClockFonts".equals(name)
                    || "getClockFontListByType".equals(name)
                    || "getClockFontConfigs".equals(name)) {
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
            } else if ("getClockFont".equals(name)) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.getResult() != null || sCachedThirdFont == null) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                            String req = param.args[0].toString();
                            if (CUSTOM_FONT_ID_STR.equals(req)) {
                                param.setResult(sCachedThirdFont);
                            }
                        }
                    }
                });
            }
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

    private List<?> maybeAppendThirdFont(List<?> original) {
        if (original == null || original.isEmpty()) return null;
        String customPath = ensureExtractedFont();
        if (customPath == null) return null;

        Object havfTemplate = null;
        for (Object item : original) {
            if (item == null) continue;
            if (hasCustomId(item)) return null;
            if (isHavfItem(item)) {
                havfTemplate = item;
            }
        }
        if (havfTemplate == null) return null;

        Object cloned = cloneClockFont(havfTemplate, customPath);
        if (cloned == null) return null;

        sCachedThirdFont = cloned;
        List<Object> copy = new ArrayList<>(original);
        copy.add(cloned);
        XposedBridge.log(TAG + ": injected 3rd font (total=" + copy.size() + ") -> " + customPath);
        return copy;
    }

    private boolean hasCustomId(Object item) {
        try {
            for (Field f : getAllFields(item.getClass())) {
                String n = f.getName().toLowerCase();
                if (n.contains("fontid") || n.equals("id")) {
                    f.setAccessible(true);
                    Object v = f.get(item);
                    if (v != null && CUSTOM_FONT_ID_STR.equals(v.toString())) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean isHavfItem(Object item) {
        try {
            if (item.toString().contains("vivoSansClockHAVF")) return true;
            for (Field f : getAllFields(item.getClass())) {
                if (f.getType() == String.class) {
                    f.setAccessible(true);
                    String s = (String) f.get(item);
                    if (s != null && s.contains("vivoSansClockHAVF")) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private Object cloneClockFont(Object template, String newPath) {
        try {
            Class<?> cls = template.getClass();
            Object instance = null;
            try {
                Constructor<?> noArg = cls.getDeclaredConstructor();
                noArg.setAccessible(true);
                instance = noArg.newInstance();
            } catch (Throwable ignored) {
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

            for (Field f : getAllFields(cls)) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Object val = f.get(template);
                String n = f.getName().toLowerCase();

                if (n.contains("fontid") || n.equals("id")) {
                    if (f.getType() == int.class || f.getType() == Integer.class) {
                        f.set(instance, CUSTOM_FONT_ID_INT);
                    } else if (f.getType() == String.class) {
                        f.set(instance, CUSTOM_FONT_ID_STR);
                    } else {
                        f.set(instance, val);
                    }
                } else if (f.getType() == String.class && val instanceof String) {
                    String s = (String) val;
                    if (s.contains("vivoSansClockHAVF.ttf") || n.contains("path")) {
                        f.set(instance, newPath);
                    } else if (s.contains("vivoSansClockHAVF") || n.contains("name") || n.contains("title")) {
                        f.set(instance, "vivoSansClockLightHAVF");
                    } else {
                        f.set(instance, val);
                    }
                } else {
                    f.set(instance, val);
                }
            }
            return instance;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": cloneClockFont error: " + t);
            return null;
        }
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
