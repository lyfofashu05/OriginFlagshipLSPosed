package com.lyfofashu05.originflagship;

import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.widget.TextView;

import java.io.File;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * OriginOS 7 Variable Clock Font Injector.
 * Uses the native /system/fonts/vivoSans*VF.ttf fonts already present on OriginOS 6/7
 * with live OpenType variation axes:
 *   - 'ytde' (0..100) vertical stretch on vivoSansClockHAVF / vivoSansClockHASerifVF
 *   - 'wght' (100..850) & 'slnt' (0..10) on vivoSansClock*VF
 *   - 'wght' (100..850) on vivoSans{Cond,Comp,Exp,Camera}VF
 *
 * ZERO global View hooks, ZERO onDraw overhead, cached Typeface rebuilt only on pref change.
 */
public final class Os7ClockFontInjector {

    private static final ThreadLocal<Boolean> IN_APPLY = new ThreadLocal<>();

    private static volatile long sLastCacheMs = 0L;
    private static volatile boolean sEnabled = false;
    private static volatile String sFontId = FlagshipPrefs.DEF_OS7_CLOCK_FONT_ID;
    private static volatile int sWght = 400;
    private static volatile int sYtde = 50;
    private static volatile int sSlnt = 0;

    private static volatile String sCachedKey = "";
    private static volatile Typeface sCachedTypeface = null;
    private static volatile String sCachedVariation = "";

    private Os7ClockFontInjector() {}

    private static void refreshIfNeeded() {
        long now;
        try {
            now = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return;
        }
        if (sLastCacheMs != 0L && (now - sLastCacheMs) < 500L) return;
        sLastCacheMs = now;

        boolean master = FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true);
        sEnabled = master && FlagshipPrefs.isEnabled(
                FlagshipPrefs.OS7_CLOCK_FONT_ENABLED, FlagshipPrefs.DEF_OS7_CLOCK_FONT_ENABLED);
        sFontId = FlagshipPrefs.getString(
                FlagshipPrefs.OS7_CLOCK_FONT_ID, FlagshipPrefs.DEF_OS7_CLOCK_FONT_ID);
        sWght = Math.max(100, Math.min(850, Math.round(FlagshipPrefs.getFloat(
                FlagshipPrefs.OS7_CLOCK_FONT_WGHT, FlagshipPrefs.DEF_OS7_CLOCK_FONT_WGHT))));
        sYtde = Math.max(0, Math.min(100, Math.round(FlagshipPrefs.getFloat(
                FlagshipPrefs.OS7_CLOCK_FONT_YTDE, FlagshipPrefs.DEF_OS7_CLOCK_FONT_YTDE))));
        sSlnt = Math.max(0, Math.min(10, Math.round(FlagshipPrefs.getFloat(
                FlagshipPrefs.OS7_CLOCK_FONT_SLNT, FlagshipPrefs.DEF_OS7_CLOCK_FONT_SLNT))));
    }

    public static String resolveFontPath(String fontId) {
        if (fontId == null) return "/system/fonts/vivoSansClockHAVF.ttf";
        switch (fontId) {
            case "0":    return "/system/fonts/vivoSansClockVF.ttf";
            case "1":    return "/system/fonts/vivoSansClockRoundedVF.ttf";
            case "2":    return "/system/fonts/vivoSansClockStencilVF.ttf";
            case "3":    return "/system/fonts/vivoSansClockSerifVF.ttf";
            case "4":    return "/system/fonts/vivoSansClockSlabVF.ttf";
            case "5":    return "/system/fonts/vivoSansClockInlineVF.ttf";
            case "6":    return "/system/fonts/vivoSansClockHAVF.ttf";
            case "7":    return "/system/fonts/vivoSansClockHASerifVF.ttf";
            case "cond": return "/system/fonts/vivoSansCondVF.ttf";
            case "comp": return "/system/fonts/vivoSansCompVF.ttf";
            case "exp":  return "/system/fonts/vivoSansExpVF.ttf";
            case "cam":  return "/system/fonts/vivoSansCameraVF.ttf";
            default:     return "/system/fonts/vivoSansClockHAVF.ttf";
        }
    }

    public static boolean isStretchFont(String fontId) {
        return "6".equals(fontId) || "7".equals(fontId);
    }

    public static boolean hasSlantAxis(String fontId) {
        return "0".equals(fontId) || "1".equals(fontId) || "2".equals(fontId)
                || "3".equals(fontId) || "4".equals(fontId) || "5".equals(fontId);
    }

    private static String buildVariationSettings(String fontId, int wght, int ytde, int slnt) {
        if (isStretchFont(fontId)) {
            return "'ytde' " + ytde;
        }
        if (hasSlantAxis(fontId)) {
            return "'wght' " + wght + ", 'slnt' " + slnt;
        }
        return "'wght' " + wght;
    }

    private static void ensureTypefaceCached() {
        String id = sFontId;
        String var = buildVariationSettings(id, sWght, sYtde, sSlnt);
        String key = id + "|" + var;
        if (key.equals(sCachedKey) && sCachedTypeface != null) return;

        String path = resolveFontPath(id);
        File file = new File(path);
        if (!file.exists()) {
            file = new File("/system/fonts/vivoSansClockVF.ttf");
            if (!file.exists()) return;
        }
        try {
            Typeface tf;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                tf = new Typeface.Builder(file)
                        .setFontVariationSettings(var)
                        .build();
            } else {
                tf = Typeface.createFromFile(file);
            }
            if (tf != null) {
                sCachedTypeface = tf;
                sCachedVariation = var;
                sCachedKey = key;
            }
        } catch (Throwable ignored) {}
    }

    public static void applyIfEnabled(TextView tv) {
        if (tv == null || Boolean.TRUE.equals(IN_APPLY.get())) return;
        refreshIfNeeded();
        if (!sEnabled) return;
        ensureTypefaceCached();
        Typeface tf = sCachedTypeface;
        String var = sCachedVariation;
        if (tf == null) return;

        IN_APPLY.set(Boolean.TRUE);
        try {
            tv.setTypeface(tf);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && var != null && !var.isEmpty()) {
                tv.setFontVariationSettings(var);
            }
        } catch (Throwable ignored) {
        } finally {
            IN_APPLY.remove();
        }
    }

    public static int installHooks(ClassLoader cl) {
        int hooks = 0;
        Class<?> clockTvCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.VivoNotAdjustFontWeightTextView", cl);
        if (clockTvCls == null) return 0;

        try {
            XposedBridge.hookAllMethods(clockTvCls, "setTypeface", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(IN_APPLY.get())) return;
                    refreshIfNeeded();
                    if (!sEnabled) return;
                    ensureTypefaceCached();
                    if (sCachedTypeface != null && param.args != null && param.args.length > 0) {
                        param.args[0] = sCachedTypeface;
                    }
                }
            });
            hooks++;
        } catch (Throwable ignored) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                XposedBridge.hookAllMethods(clockTvCls, "setFontVariationSettings", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_APPLY.get())) return;
                        refreshIfNeeded();
                        if (!sEnabled) return;
                        ensureTypefaceCached();
                        if (sCachedVariation != null && !sCachedVariation.isEmpty()
                                && param.args != null && param.args.length > 0) {
                            param.args[0] = sCachedVariation;
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        try {
            XposedBridge.hookAllMethods(clockTvCls, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof TextView) {
                        applyIfEnabled((TextView) param.thisObject);
                    }
                }
            });
            hooks++;
        } catch (Throwable ignored) {}

        return hooks;
    }
}
