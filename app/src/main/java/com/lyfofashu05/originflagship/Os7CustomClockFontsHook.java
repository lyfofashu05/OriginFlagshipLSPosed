package com.lyfofashu05.originflagship;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.graphics.fonts.FontVariationAxis;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Injects December 2026 OriginOS 7 Custom-tab clock fonts directly into the
 * device's native SystemUIPlugin / Theme Editor Custom tab:
 *   - Upgraded font_id "6": vivoSansClockHAVF-OS7.ttf (wght 100..850 + ytde 1..100)
 *   - Upgraded font_id "7": vivoSansClockHASerifVF-OS7.ttf (wght 100..850 + ytde 1..100)
 *   - New      font_id "8": vivoSansClockHASquareVF.ttf (wght 100..850 + ytde 1..100)
 *
 * Classic tab fonts (origin, 0..5) are left completely untouched.
 * Zero module UI and zero hot-path overhead.
 */
public final class Os7CustomClockFontsHook {

    private static final String MODULE_PKG = "com.lyfofashu05.originflagship";
    private static final String ASSET_DIR = "os7_fonts/";
    private static final String FONT_HA_NAME = "vivoSansClockHAVF-OS7.ttf";
    private static final String FONT_HA_SERIF_NAME = "vivoSansClockHASerifVF-OS7.ttf";
    private static final String FONT_HA_SQUARE_NAME = "vivoSansClockHASquareVF.ttf";
    private static final String FONT_SILK_NAME = "vivoSansClockSilkVF.ttf";

    private static final String[] BUNDLED_FONTS = {
            FONT_HA_NAME,
            FONT_HA_SERIF_NAME,
            FONT_HA_SQUARE_NAME,
            FONT_SILK_NAME
    };

    private static volatile String sModulePath = null;
    private static volatile boolean sAssetHookInstalled = false;
    private static volatile File sFontDir = null;
    private static volatile boolean sFontsExtracted = false;
    private static volatile Object sCachedSquareStyle = null;
    private static volatile int sCurrentWeight = 550;
    private static volatile String sCurrentFontId = "6";
    private static final Map<Typeface, String> OS7_BASE_TYPEFACES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ConcurrentHashMap<String, Typeface> DUAL_AXIS_CACHE =
            new ConcurrentHashMap<>();
    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<String> LOGGED_KEYS =
            Collections.synchronizedSet(new HashSet<>());

    private Os7CustomClockFontsHook() {}

    public static void setModulePath(String path) {
        if (path != null && !path.isEmpty()) {
            sModulePath = path;
        }
    }

    public static void installAssetHook() {
        if (sAssetHookInstalled) return;
        synchronized (Os7CustomClockFontsHook.class) {
            if (sAssetHookInstalled) return;
            sAssetHookInstalled = true;
        }
        try {
            XposedHelpers.findAndHookMethod(
                    AssetManager.class,
                    "open",
                    String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args == null || param.args.length == 0) return;
                            if (!"clock_fonts.json".equals(param.args[0])) return;
                            Context ctx = safeCurrentContext();
                            if (ctx == null) return;
                            if (!ensureFontsExtracted(ctx)) return;
                            String json = buildUpgradedClockFontsJson(sFontDir);
                            if (json == null) return;
                            param.setResult(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
                            logOnce(ctx, "asset_json", "OS7_FONT_INJECT asset clock_fonts.json replaced dir=" + sFontDir.getAbsolutePath());
                        }
                    }
            );
        } catch (Throwable t) {
            XposedBridge.log("Os7CustomClockFontsHook: AssetManager.open hook failed: " + t);
        }
    }

    public static void installClassLoaderHooks(final ClassLoader cl, final String tag) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        // 1. Hook ClockFontManager constructor to verify/upgrade loaded list and cache font_id "8"
        final Class<?> mgrCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.ClockFontManager", cl);
        if (mgrCls != null) {
            try {
                XposedBridge.hookAllConstructors(mgrCls, new XC_MethodHook() {
                    @Override
                    @SuppressWarnings("unchecked")
                    protected void afterHookedMethod(MethodHookParam param) {
                        Context ctx = null;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Context) {
                            ctx = (Context) param.args[0];
                        }
                        if (ctx == null) ctx = safeCurrentContext();
                        if (ctx == null || !ensureFontsExtracted(ctx)) return;
                        try {
                            Field f = XposedHelpers.findFieldIfExists(mgrCls, "clockFonts");
                            if (f == null) return;
                            Object val = f.get(param.thisObject);
                            if (!(val instanceof List)) return;
                            List<Object> list = (List<Object>) val;
                            List<Object> updated = ensureOs7EntriesInList(list, cl, ctx, true);
                            if (updated != list) {
                                f.set(param.thisObject, updated);
                            }
                            logOnce(ctx, "mgr_" + tag, "OS7_FONT_INJECT ClockFontManager(" + tag + ") ids=" + describeIds(updated));
                        } catch (Throwable t) {
                            logOnce(ctx, "mgr_err_" + tag, "OS7_FONT_INJECT ClockFontManager err: " + t);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 2. Hook TimeEditableRepo.getClockFontListByType(int) & TimeEditableInteractor.getClockFontListByType(int)
        final String[] listOwners = {
                "com.vivo.systemuiplugin.keyguard.settings.preview.time.TimeEditableRepo",
                "com.vivo.systemuiplugin.keyguard.settings.preview.time.TimeEditableInteractor"
        };
        for (final String owner : listOwners) {
            final Class<?> cls = XposedHelpers.findClassIfExists(owner, cl);
            if (cls == null) continue;
            try {
                XposedBridge.hookAllMethods(cls, "getClockFontListByType", new XC_MethodHook() {
                    @Override
                    @SuppressWarnings("unchecked")
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (!(res instanceof List)) return;
                        Context ctx = safeCurrentContext();
                        if (ctx == null || !ensureFontsExtracted(ctx)) return;
                        int type = (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer)
                                ? (Integer) param.args[0] : -1;
                        List<Object> list = (List<Object>) res;
                        String beforeIds = describeIds(list);
                        boolean isCustom = isCustomTabList(list);
                        logOnce(ctx, "bytype_" + owner + "_" + type,
                                "OS7_FONT_INJECT " + cls.getSimpleName() + ".getClockFontListByType(" + type
                                        + ") custom=" + isCustom + " before=" + beforeIds);
                        if (!isCustom) return;
                        List<Object> updated = ensureOs7EntriesInList(list, cl, ctx, false);
                        if (updated != list) {
                            param.setResult(updated);
                        }
                        logOnce(ctx, "bytype_after_" + owner + "_" + type,
                                "OS7_FONT_INJECT " + cls.getSimpleName() + ".getClockFontListByType(" + type
                                        + ") after=" + describeIds(updated));
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 3. CRITICAL: Whitelist OS7 font paths in TimeComponent.getIndividuationFontPathList()
        //    Without this, S7/S8/S9TimeComponent.updateFont() falls back to the default typeface!
        final Class<?> timeCompCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.style.TimeComponent", cl);
        if (timeCompCls != null) {
            try {
                XposedBridge.hookAllMethods(timeCompCls, "getIndividuationFontPathList", new XC_MethodHook() {
                    @Override
                    @SuppressWarnings("unchecked")
                    protected void afterHookedMethod(MethodHookParam param) {
                        Context ctx = safeCurrentContext();
                        if (ctx == null || !ensureFontsExtracted(ctx)) return;
                        Object res = param.getResult();
                        List<String> out = new ArrayList<>();
                        if (res instanceof List) {
                            for (Object o : (List<?>) res) {
                                if (o instanceof String && !out.contains(o)) {
                                    out.add((String) o);
                                }
                            }
                        }
                        String haPath = new File(sFontDir, FONT_HA_NAME).getAbsolutePath();
                        String haSerifPath = new File(sFontDir, FONT_HA_SERIF_NAME).getAbsolutePath();
                        String haSquarePath = new File(sFontDir, FONT_HA_SQUARE_NAME).getAbsolutePath();
                        if (!out.contains(haPath)) out.add(haPath);
                        if (!out.contains(haSerifPath)) out.add(haSerifPath);
                        if (!out.contains(haSquarePath)) out.add(haSquarePath);
                        param.setResult(out);
                        logOnce(ctx, "whitelist_" + tag,
                                "OS7_FONT_INJECT TimeComponent.getIndividuationFontPathList(" + tag + ") count=" + out.size());
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. CRITICAL: Cross-process path remapping in ClockFont.getFontPath() & ClockFontStyle.getFontPath()
        //    com.bbk.theme saves its own cache path; SystemUI/plugin cannot read it (SELinux).
        //    Always remap font_id 6/7/8 (or OS7 filenames) to THIS process's own readable cache copy.
        final String[] fontModelClasses = {
                "com.vivo.systemuiplugin.keyguard.time.model.ClockFont",
                "com.vivo.systemuiplugin.keyguard.time.model.ClockFontStyle"
        };
        for (final String modelClsName : fontModelClasses) {
            final Class<?> modelCls = XposedHelpers.findClassIfExists(modelClsName, cl);
            if (modelCls == null) continue;
            try {
                XposedBridge.hookAllMethods(modelCls, "getFontPath", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object origObj = param.getResult();
                        String orig = origObj instanceof String ? (String) origObj : "";
                        String id = getFontId(param.thisObject);
                        String mappedName = resolveOs7FontName(id, orig);
                        if (mappedName == null) return;
                        Context ctx = safeCurrentContext();
                        if (ctx == null || !ensureFontsExtracted(ctx)) return;
                        String localPath = new File(sFontDir, mappedName).getAbsolutePath();
                        if (!localPath.equals(orig)) {
                            param.setResult(localPath);
                            logOnce(ctx, "remap_" + modelCls.getSimpleName() + "_" + id,
                                    "OS7_FONT_INJECT remap " + modelCls.getSimpleName() + " id=" + id + " -> " + localPath);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 5. Fix blank preview tile for font_id "8" in TimeConfigStyleHelper.getFontRes()
        final Class<?> styleHelperCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.settings.preview.time.TimeConfigStyleHelper", cl);
        if (styleHelperCls != null) {
            try {
                XposedBridge.hookAllMethods(styleHelperCls, "getFontRes", new XC_MethodHook() {
                    @Override
                    @SuppressWarnings("unchecked")
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (!(res instanceof java.util.Map)) return;
                        java.util.Map<Object, Object> map = (java.util.Map<Object, Object>) res;
                        if (!map.containsKey("8")) {
                            Object fallback = map.get("6");
                            if (fallback == null) fallback = map.get("7");
                            if (fallback != null) {
                                map.put("8", fallback);
                                Context ctx = safeCurrentContext();
                                if (ctx != null) {
                                    logOnce(ctx, "fontres_" + tag,
                                            "OS7_FONT_INJECT TimeConfigStyleHelper.getFontRes put 8->" + fallback);
                                }
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 6. Track OS7 base Typefaces from PluginTypefaceManager.getTypeface
        final Class<?> ptmCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.util.PluginTypefaceManager", cl);
        if (ptmCls != null) {
            try {
                XposedBridge.hookAllMethods(ptmCls, "getTypeface", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String p = String.valueOf(param.args[0]);
                        String id = resolveOs7FontIdFromPath(p);
                        if (id == null) return;
                        Object tfObj = param.getResult();
                        if (tfObj instanceof Typeface) {
                            OS7_BASE_TYPEFACES.put((Typeface) tfObj, id);
                        }
                        Context ctx = safeCurrentContext();
                        if (ctx == null) return;
                        String key = "ptm_" + id + "_" + (tfObj != null);
                        logOnce(ctx, key, "OS7_FONT_INJECT PluginTypefaceManager.getTypeface id=" + id + " ok=" + (tfObj != null));
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 7. Track active weight (wght) from TimeEditableRepo & S7/S8/S9TimeComponent.updateFont
        final Class<?> repoCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.settings.preview.time.TimeEditableRepo", cl);
        if (repoCls != null) {
            try {
                XposedBridge.hookAllMethods(repoCls, "updateTimeFontWeight", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof Integer)) return;
                        int w = clampWeight((Integer) param.args[0]);
                        sCurrentWeight = w;
                        Context ctx = safeCurrentContext();
                        if (ctx != null) {
                            logOnce(ctx, "wght_repo_" + (w / 100), "OS7_FONT_INJECT updateTimeFontWeight w=" + w);
                        }
                    }
                });
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(repoCls, "updateTimeFont", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String id = getFontId(param.args[0]);
                        if ("6".equals(id) || "7".equals(id) || "8".equals(id)) {
                            sCurrentFontId = id;
                            int wDef = getIntField(param.args[0], "weightDefault", "6".equals(id) ? 550 : 400);
                            sCurrentWeight = clampWeight(wDef);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        final String[] haComponents = {
                "com.vivo.systemuiplugin.keyguard.time.style.s7.S7TimeComponent",
                "com.vivo.systemuiplugin.keyguard.time.style.s8.S8TimeComponent",
                "com.vivo.systemuiplugin.keyguard.time.style.s9.S9TimeComponent"
        };
        for (final String compName : haComponents) {
            final Class<?> compCls = XposedHelpers.findClassIfExists(compName, cl);
            if (compCls == null) continue;
            try {
                XposedBridge.hookAllMethods(compCls, "updateFont", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        Object font = param.args[0];
                        String id = getFontId(font);
                        if ("6".equals(id) || "7".equals(id) || "8".equals(id)) {
                            sCurrentFontId = id;
                            int w = getIntField(font, "fontWeight", -1);
                            if (w >= 100) {
                                sCurrentWeight = clampWeight(w);
                            }
                            Context ctx = safeCurrentContext();
                            if (ctx != null) {
                                logOnce(ctx, "comp_" + compCls.getSimpleName() + "_" + id + "_" + (sCurrentWeight / 100),
                                        "OS7_FONT_INJECT " + compCls.getSimpleName() + ".updateFont id=" + id + " w=" + sCurrentWeight);
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 8. CRITICAL: Combine BOTH 'wght' AND 'ytde' axes in YtdeTypefaceManager!
        //    OS6 S7/S8/S9 styles only call getTypefaceByYTDE() and drop 'wght' completely.
        final Class<?> ytdeCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.typeface.YtdeTypefaceManager", cl);
        if (ytdeCls != null) {
            XC_MethodHook dualAxisHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length < 2) return;
                    if (!(param.args[0] instanceof Typeface) || !(param.args[1] instanceof Float)) return;
                    Typeface base = (Typeface) param.args[0];
                    String os7Id = OS7_BASE_TYPEFACES.get(base);
                    if (os7Id == null) return;
                    float ytde = (Float) param.args[1];
                    int roundedYtde = Math.max(1, Math.min(100, Math.round(ytde)));
                    int wght = clampWeight(sCurrentWeight);
                    Typeface combined = getOrCreateDualAxisTypeface(base, os7Id, wght, roundedYtde);
                    if (combined != null) {
                        param.setResult(combined);
                        Context ctx = safeCurrentContext();
                        if (ctx != null) {
                            logOnce(ctx, "dual_" + os7Id + "_" + (wght / 100),
                                    "OS7_FONT_INJECT dualAxis id=" + os7Id + " wght=" + wght + " ytde=" + roundedYtde);
                        }
                    }
                }
            };
            try { XposedBridge.hookAllMethods(ytdeCls, "getTypeface", dualAxisHook); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(ytdeCls, "createTypeface", dualAxisHook); } catch (Throwable ignored) {}
        }
    }

    private static int clampWeight(int w) {
        if (w < 100) return 100;
        if (w > 850) return 850;
        return w;
    }

    private static volatile Method sCreateVariationMethod = null;
    private static volatile boolean sCreateVariationLookedUp = false;

    private static Typeface getOrCreateDualAxisTypeface(Typeface base, String id, int wght, int ytde) {
        // Snap weight to nearest 5 so slider drags stay buttery smooth with minimal allocations
        int snappedW = Math.round(wght / 5f) * 5;
        String key = System.identityHashCode(base) + ":" + id + ":" + snappedW + ":" + ytde;
        Typeface cached = DUAL_AXIS_CACHE.get(key);
        if (cached != null) return cached;
        try {
            FontVariationAxis[] axes = FontVariationAxis.fromFontVariationSettings(
                    "'wght' " + snappedW + ", 'ytde' " + ytde);
            if (axes == null || axes.length == 0) return null;
            if (!sCreateVariationLookedUp) {
                sCreateVariationLookedUp = true;
                try {
                    sCreateVariationMethod = Typeface.class.getDeclaredMethod(
                            "createFromTypefaceWithVariation", Typeface.class, List.class);
                    sCreateVariationMethod.setAccessible(true);
                } catch (Throwable ignored) {}
            }
            Typeface tf = null;
            if (sCreateVariationMethod != null) {
                Object res = sCreateVariationMethod.invoke(null, base, Arrays.asList(axes));
                if (res instanceof Typeface) tf = (Typeface) res;
            }
            if (tf != null) {
                if (DUAL_AXIS_CACHE.size() > 256) {
                    DUAL_AXIS_CACHE.clear();
                }
                DUAL_AXIS_CACHE.put(key, tf);
            }
            return tf;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String resolveOs7FontIdFromPath(String path) {
        if (path == null) return null;
        if (path.endsWith(FONT_HA_NAME)) return "6";
        if (path.endsWith(FONT_HA_SERIF_NAME)) return "7";
        if (path.endsWith(FONT_HA_SQUARE_NAME)) return "8";
        return null;
    }

    private static String resolveOs7FontName(String fontId, String path) {
        if ("6".equals(fontId)) return FONT_HA_NAME;
        if ("7".equals(fontId)) return FONT_HA_SERIF_NAME;
        if ("8".equals(fontId)) return FONT_HA_SQUARE_NAME;
        if (path != null) {
            if (path.endsWith(FONT_HA_NAME)) return FONT_HA_NAME;
            if (path.endsWith(FONT_HA_SERIF_NAME)) return FONT_HA_SERIF_NAME;
            if (path.endsWith(FONT_HA_SQUARE_NAME)) return FONT_HA_SQUARE_NAME;
        }
        return null;
    }

    private static boolean isCustomTabList(List<?> list) {
        if (list == null || list.isEmpty()) return false;
        boolean hasHa = false;
        boolean hasClassic = false;
        for (Object item : list) {
            String id = getFontId(item);
            if ("6".equals(id) || "7".equals(id) || "8".equals(id)) {
                hasHa = true;
            } else if ("0".equals(id) || "1".equals(id) || "2".equals(id) || "origin".equals(id)) {
                hasClassic = true;
            }
        }
        return hasHa && !hasClassic;
    }

    private static List<Object> ensureOs7EntriesInList(List<Object> src, ClassLoader cl, Context ctx, boolean isFullList) {
        if (src == null || sFontDir == null) return src;
        File haFile = new File(sFontDir, FONT_HA_NAME);
        File haSerifFile = new File(sFontDir, FONT_HA_SERIF_NAME);
        File haSquareFile = new File(sFontDir, FONT_HA_SQUARE_NAME);
        if (!haFile.isFile() || !haSerifFile.isFile() || !haSquareFile.isFile()) return src;

        boolean modified = false;
        boolean hasSquare = false;
        List<Object> out = new ArrayList<>(src.size() + 1);
        Object sampleStyle = null;

        for (Object item : src) {
            if (item == null) {
                out.add(null);
                continue;
            }
            if (sampleStyle == null) sampleStyle = item;
            String id = getFontId(item);
            if ("6".equals(id)) {
                Object upgraded = cloneOrUpdateStyle(item, "6", haFile.getAbsolutePath(), 1, 100, 850, 550);
                if (upgraded != item) modified = true;
                out.add(upgraded);
            } else if ("7".equals(id)) {
                Object upgraded = cloneOrUpdateStyle(item, "7", haSerifFile.getAbsolutePath(), 1, 100, 850, 400);
                if (upgraded != item) modified = true;
                out.add(upgraded);
            } else if ("8".equals(id)) {
                hasSquare = true;
                Object upgraded = cloneOrUpdateStyle(item, "8", haSquareFile.getAbsolutePath(), 1, 100, 850, 400);
                sCachedSquareStyle = upgraded;
                if (upgraded != item) modified = true;
                out.add(upgraded);
            } else {
                out.add(item);
            }
        }

        if (!hasSquare) {
            Object square = sCachedSquareStyle;
            if (square == null) {
                square = createSquareStyle(cl, sampleStyle, haSquareFile.getAbsolutePath());
                sCachedSquareStyle = square;
            }
            if (square != null) {
                out.add(square);
                modified = true;
            } else {
                logOnce(ctx, "sq_create_fail", "OS7_FONT_INJECT failed to create ClockFontStyle for id=8");
            }
        }

        return modified ? out : src;
    }

    private static Object cloneOrUpdateStyle(Object orig, String id, String path,
                                             int supportWeight, int wMin, int wMax, int wDefault) {
        try {
            Class<?> cls = orig.getClass();
            Field pathField = XposedHelpers.findFieldIfExists(cls, "fontPath");
            if (pathField != null && path.equals(pathField.get(orig))) {
                Field swField = XposedHelpers.findFieldIfExists(cls, "supportWeight");
                if (swField != null && swField.getInt(orig) == supportWeight) {
                    return orig;
                }
            }
            Method copy = null;
            for (Method m : cls.getDeclaredMethods()) {
                if ("copy".equals(m.getName()) && m.getParameterTypes().length == 8) {
                    copy = m;
                    break;
                }
            }
            if (copy != null) {
                copy.setAccessible(true);
                int fontRes = getIntField(orig, "fontRes", 0);
                boolean isSel = getBoolField(orig, "isSelected", false);
                return copy.invoke(orig, id, path, fontRes, supportWeight, wMin, wMax, wDefault, isSel);
            }
            // Fallback: mutate fields directly
            setFieldQuiet(orig, "fontPath", path);
            setFieldQuiet(orig, "supportWeight", supportWeight);
            setFieldQuiet(orig, "weightMin", wMin);
            setFieldQuiet(orig, "weightMax", wMax);
            setFieldQuiet(orig, "weightDefault", wDefault);
            return orig;
        } catch (Throwable ignored) {
            return orig;
        }
    }

    private static Object createSquareStyle(ClassLoader cl, Object sampleStyle, String path) {
        if (sampleStyle != null) {
            try {
                Class<?> cls = sampleStyle.getClass();
                for (Method m : cls.getDeclaredMethods()) {
                    if ("copy".equals(m.getName()) && m.getParameterTypes().length == 8) {
                        m.setAccessible(true);
                        return m.invoke(sampleStyle, "8", path, 0, 1, 100, 850, 400, false);
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            Class<?> cls = XposedHelpers.findClassIfExists(
                    "com.vivo.systemuiplugin.keyguard.time.model.ClockFontStyle", cl);
            if (cls == null) return null;
            Constructor<?> c = cls.getDeclaredConstructor(
                    String.class, String.class, int.class, int.class, int.class, int.class, int.class, boolean.class);
            c.setAccessible(true);
            return c.newInstance("8", path, 0, 1, 100, 850, 400, false);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String buildUpgradedClockFontsJson(File dir) {
        if (dir == null) return null;
        String haPath = new File(dir, FONT_HA_NAME).getAbsolutePath();
        String haSerifPath = new File(dir, FONT_HA_SERIF_NAME).getAbsolutePath();
        String haSquarePath = new File(dir, FONT_HA_SQUARE_NAME).getAbsolutePath();
        return "[\n"
                + entry("origin", "/system/fonts/vivoSansCondVF.ttf", 1, 100, 850, 400) + ",\n"
                + entry("0", "/system/fonts/vivoSansClockVF.ttf", 1, 100, 850, 400) + ",\n"
                + entry("1", "/system/fonts/vivoSansClockRoundedVF.ttf", 1, 100, 850, 600) + ",\n"
                + entry("2", "/system/fonts/vivoSansClockStencilVF.ttf", 1, 100, 850, 600) + ",\n"
                + entry("3", "/system/fonts/vivoSansClockSerifVF.ttf", 1, 100, 850, 400) + ",\n"
                + entry("4", "/system/fonts/vivoSansClockSlabVF.ttf", 1, 100, 850, 400) + ",\n"
                + entry("5", "/system/fonts/vivoSansClockInlineVF.ttf", 1, 100, 850, 600) + ",\n"
                + entry("6", haPath, 1, 100, 850, 550) + ",\n"
                + entry("7", haSerifPath, 1, 100, 850, 400) + ",\n"
                + entry("8", haSquarePath, 1, 100, 850, 400) + "\n"
                + "]";
    }

    private static String entry(String id, String path, int sw, int wMin, int wMax, int wDef) {
        return "  {\n"
                + "    \"font_id\": \"" + id + "\",\n"
                + "    \"font_path\": \"" + path + "\",\n"
                + "    \"support_weight\": " + sw + ",\n"
                + "    \"weight_min\": " + wMin + ",\n"
                + "    \"weight_max\": " + wMax + ",\n"
                + "    \"weight_default\": " + wDef + "\n"
                + "  }";
    }

    private static synchronized boolean ensureFontsExtracted(Context ctx) {
        if (sFontsExtracted && sFontDir != null && new File(sFontDir, FONT_HA_SQUARE_NAME).isFile()) {
            return true;
        }
        try {
            File baseCache = ctx.getCacheDir();
            if (baseCache == null) return false;
            File outDir = new File(baseCache, "os7_fonts");
            if (!outDir.exists() && !outDir.mkdirs()) return false;
            outDir.setReadable(true, false);
            outDir.setExecutable(true, false);

            String apkPath = sModulePath;
            if (apkPath == null || !new File(apkPath).isFile()) {
                try {
                    apkPath = ctx.getPackageManager().getApplicationInfo(MODULE_PKG, 0).sourceDir;
                } catch (Throwable ignored) {}
            }

            boolean ok = false;
            if (apkPath != null && new File(apkPath).isFile()) {
                ok = extractFromZip(apkPath, outDir);
            }
            if (!ok) {
                ok = extractFromPackageContext(ctx, outDir);
            }
            if (ok) {
                sFontDir = outDir;
                sFontsExtracted = true;
                logOnce(ctx, "extract_ok", "OS7_FONT_INJECT extracted 4 OS7 fonts to " + outDir.getAbsolutePath());
                return true;
            }
            logOnce(ctx, "extract_fail", "OS7_FONT_INJECT extract failed apkPath=" + apkPath);
        } catch (Throwable t) {
            logOnce(ctx, "extract_err", "OS7_FONT_INJECT extract err: " + t);
        }
        return false;
    }

    private static boolean extractFromZip(String apkPath, File outDir) {
        try (ZipFile zf = new ZipFile(apkPath)) {
            for (String name : BUNDLED_FONTS) {
                ZipEntry ze = zf.getEntry("assets/" + ASSET_DIR + name);
                if (ze == null) return false;
                File dst = new File(outDir, name);
                if (dst.isFile() && dst.length() == ze.getSize()) {
                    dst.setReadable(true, false);
                    continue;
                }
                try (InputStream in = zf.getInputStream(ze);
                     FileOutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                dst.setReadable(true, false);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean extractFromPackageContext(Context ctx, File outDir) {
        try {
            Context modCtx = ctx.createPackageContext(MODULE_PKG, Context.CONTEXT_IGNORE_SECURITY);
            AssetManager am = modCtx.getAssets();
            for (String name : BUNDLED_FONTS) {
                File dst = new File(outDir, name);
                try (InputStream in = am.open(ASSET_DIR + name);
                     FileOutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                dst.setReadable(true, false);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Context safeCurrentContext() {
        try {
            return AndroidAppHelper.currentApplication();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String getFontId(Object obj) {
        if (obj == null) return "";
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), "fontId");
            if (f != null) {
                Object v = f.get(obj);
                if (v != null) return String.valueOf(v);
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static String describeIds(List<?> list) {
        if (list == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(",");
            Object o = list.get(i);
            sb.append(getFontId(o));
            if (o != null) {
                try {
                    Field f = XposedHelpers.findFieldIfExists(o.getClass(), "fontPath");
                    if (f != null) {
                        String p = String.valueOf(f.get(o));
                        int slash = p.lastIndexOf('/');
                        sb.append(":").append(slash >= 0 ? p.substring(slash + 1) : p);
                    }
                } catch (Throwable ignored) {}
            }
        }
        sb.append("]");
        return sb.toString();
    }

    private static int getIntField(Object obj, String name, int def) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            return f != null ? f.getInt(obj) : def;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static boolean getBoolField(Object obj, String name, boolean def) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            return f != null ? f.getBoolean(obj) : def;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static void setFieldQuiet(Object obj, String name, Object val) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            if (f != null) f.set(obj, val);
        } catch (Throwable ignored) {}
    }

    private static void logOnce(Context ctx, String key, String line) {
        if (!LOGGED_KEYS.add(key)) return;
        XposedBridge.log(line);
        try {
            if (ctx != null && ctx.getCacheDir() != null) {
                File log = new File(ctx.getCacheDir(), "os7_font.log");
                try (FileWriter fw = new FileWriter(log, true)) {
                    fw.write(line + "\n");
                }
            }
        } catch (Throwable ignored) {}
    }
}
