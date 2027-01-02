package com.lyfofashu05.originflagship;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.XSharedPreferences;

public final class FlagshipPrefs {
    public static final String PKG_NAME = "com.lyfofashu05.originflagship";
    public static final String PREFS_NAME = "origin_flagship_prefs";
    private static final String FALLBACK_PROPS_PATH = "/data/local/tmp/origin_flagship_prefs.properties";

    // Primary Master Module Toggles (6 core modules -> 2-column square grid)
    public static final String BASE_MASTER = "base_flagship_enabled";
    public static final String BASE_ORIGIN_ISLAND = "base_origin_island";
    public static final String BASE_HEADSUP_GLASS = "base_headsup_glass";
    public static final String LS_CLOCK_WIDGETS_GLASS = "ls_clock_widgets_glass";
    public static final String LS_SHORTCUTS_GLASS = "ls_shortcuts_glass";
    public static final String LAUNCHER_FLAGSHIP = "launcher_flagship_enabled";

    // Legacy sub-keys kept as constants so existing hook references compile cleanly and follow their parent master toggle
    public static final String BASE_REALTIME_BLUR = BASE_MASTER;
    public static final String BASE_QS_GLASS = BASE_MASTER;
    public static final String BASE_FLAGSHIP_SPOOF = BASE_MASTER;
    public static final String LS_CLOCK_RIM_LIGHT = LS_CLOCK_WIDGETS_GLASS;
    public static final String LS_CLOCK_FONT_WEIGHT = LS_CLOCK_WIDGETS_GLASS;
    public static final String LS_SHORTCUTS_RIM_HIGHLIGHT = LS_SHORTCUTS_GLASS;
    public static final String LS_SHORTCUTS_ENLARGED_ICON = LS_SHORTCUTS_GLASS;
    public static final String LAUNCHER_FOLDER_BLUR = LAUNCHER_FLAGSHIP;
    public static final String LAUNCHER_DOCK_BLUR = LAUNCHER_FLAGSHIP;

    // Kyant0 Lockscreen Clock Renderer (ONLY affects Lockscreen + Editor clock digits)
    public static final String KYANT_CLOCK_ENABLED = "kyant_clock_enabled";
    public static final String KYANT_CLOCK_DEPTH_EFFECT = "kyant_clock_depth_effect";
    public static final String KYANT_CLOCK_DEPTH_STRENGTH = "kyant_clock_depth_strength";
    public static final String KYANT_CLOCK_GYRO_LIGHT = "kyant_clock_gyro_light";
    public static final String KYANT_CLOCK_REFRACTION_HEIGHT = "kyant_clock_refraction_height";
    public static final String KYANT_CLOCK_REFRACTION_AMOUNT = "kyant_clock_refraction_amount";
    public static final String KYANT_CLOCK_CHROMATIC_ABERRATION = "kyant_clock_chromatic_aberration";
    public static final String KYANT_CLOCK_BLUR_RADIUS = "kyant_clock_blur_radius";
    public static final String KYANT_CLOCK_TINT_OPACITY = "kyant_clock_tint_opacity";
    public static final String KYANT_CLOCK_VIBRANCE = "kyant_clock_vibrance";
    public static final String KYANT_CLOCK_RIM_INTENSITY = "kyant_clock_rim_intensity";
    public static final String KYANT_CLOCK_EDGE_SOFTNESS = "kyant_clock_edge_softness";

    public static final boolean DEF_KYANT_CLOCK_ENABLED = true;
    public static final boolean DEF_KYANT_CLOCK_DEPTH_EFFECT = true;
    public static final float DEF_KYANT_CLOCK_DEPTH_STRENGTH = 0.65f;
    public static final boolean DEF_KYANT_CLOCK_GYRO_LIGHT = true;
    public static final float DEF_KYANT_CLOCK_REFRACTION_HEIGHT = 24f;
    public static final float DEF_KYANT_CLOCK_REFRACTION_AMOUNT = 28f;
    public static final float DEF_KYANT_CLOCK_CHROMATIC_ABERRATION = 4.8f;
    public static final float DEF_KYANT_CLOCK_BLUR_RADIUS = 0f;
    public static final float DEF_KYANT_CLOCK_TINT_OPACITY = 0.04f;
    public static final float DEF_KYANT_CLOCK_VIBRANCE = 1.28f;
    public static final float DEF_KYANT_CLOCK_RIM_INTENSITY = 1.20f;
    public static final float DEF_KYANT_CLOCK_EDGE_SOFTNESS = 2.0f;

    // Kyant0 Lockscreen Widget Renderer (independent sliders, defaults match v7-dome150)
    public static final String KYANT_WIDGET_ENABLED = "kyant_widget_enabled";
    public static final String KYANT_WIDGET_DEPTH_EFFECT = "kyant_widget_depth_effect";
    public static final String KYANT_WIDGET_DEPTH_STRENGTH = "kyant_widget_depth_strength";
    public static final String KYANT_WIDGET_REFRACTION_HEIGHT = "kyant_widget_refraction_height";
    public static final String KYANT_WIDGET_REFRACTION_AMOUNT = "kyant_widget_refraction_amount";
    public static final String KYANT_WIDGET_CHROMATIC_ABERRATION = "kyant_widget_chromatic_aberration";
    public static final String KYANT_WIDGET_BLUR_RADIUS = "kyant_widget_blur_radius";
    public static final String KYANT_WIDGET_TINT_OPACITY = "kyant_widget_tint_opacity";
    public static final String KYANT_WIDGET_VIBRANCE = "kyant_widget_vibrance";
    public static final String KYANT_WIDGET_RIM_INTENSITY = "kyant_widget_rim_intensity";
    public static final String KYANT_WIDGET_EDGE_SOFTNESS = "kyant_widget_edge_softness";
    public static final String KYANT_WIDGET_ELASTIC_HOLD = "kyant_widget_elastic_hold";

    public static final boolean DEF_KYANT_WIDGET_ENABLED = true;
    public static final boolean DEF_KYANT_WIDGET_DEPTH_EFFECT = true;
    public static final float DEF_KYANT_WIDGET_DEPTH_STRENGTH = 0.65f;
    public static final float DEF_KYANT_WIDGET_REFRACTION_HEIGHT = 32f;
    public static final float DEF_KYANT_WIDGET_REFRACTION_AMOUNT = 42f; // 150% of 28f
    public static final float DEF_KYANT_WIDGET_CHROMATIC_ABERRATION = 4.8f;
    public static final float DEF_KYANT_WIDGET_BLUR_RADIUS = 0f;
    public static final float DEF_KYANT_WIDGET_TINT_OPACITY = 0.04f;
    public static final float DEF_KYANT_WIDGET_VIBRANCE = 1.28f;
    public static final float DEF_KYANT_WIDGET_RIM_INTENSITY = 0.85f;
    public static final float DEF_KYANT_WIDGET_EDGE_SOFTNESS = 1.6f;
    public static final boolean DEF_KYANT_WIDGET_ELASTIC_HOLD = true;

    // Kyant0 Lockscreen Shortcuts Renderer (flashlight / camera / phone discs)
    public static final String KYANT_SHORTCUT_ENABLED = "kyant_shortcut_enabled";
    public static final String KYANT_SHORTCUT_DEPTH_STRENGTH = "kyant_shortcut_depth_strength";
    public static final String KYANT_SHORTCUT_REFRACTION_HEIGHT = "kyant_shortcut_refraction_height";
    public static final String KYANT_SHORTCUT_REFRACTION_AMOUNT = "kyant_shortcut_refraction_amount";
    public static final String KYANT_SHORTCUT_CHROMATIC_ABERRATION = "kyant_shortcut_chromatic_aberration";
    public static final String KYANT_SHORTCUT_BLUR_RADIUS = "kyant_shortcut_blur_radius";
    public static final String KYANT_SHORTCUT_TINT_OPACITY = "kyant_shortcut_tint_opacity";
    public static final String KYANT_SHORTCUT_VIBRANCE = "kyant_shortcut_vibrance";
    public static final String KYANT_SHORTCUT_RIM_INTENSITY = "kyant_shortcut_rim_intensity";
    public static final String KYANT_SHORTCUT_EDGE_SOFTNESS = "kyant_shortcut_edge_softness";

    public static final boolean DEF_KYANT_SHORTCUT_ENABLED = true;
    public static final float DEF_KYANT_SHORTCUT_DEPTH_STRENGTH = 0.55f;
    public static final float DEF_KYANT_SHORTCUT_REFRACTION_HEIGHT = 24f;
    public static final float DEF_KYANT_SHORTCUT_REFRACTION_AMOUNT = 32f;
    public static final float DEF_KYANT_SHORTCUT_CHROMATIC_ABERRATION = 4.8f;
    public static final float DEF_KYANT_SHORTCUT_BLUR_RADIUS = 2f;
    public static final float DEF_KYANT_SHORTCUT_TINT_OPACITY = 0.04f;
    public static final float DEF_KYANT_SHORTCUT_VIBRANCE = 1.25f;
    public static final float DEF_KYANT_SHORTCUT_RIM_INTENSITY = 1.10f;
    public static final float DEF_KYANT_SHORTCUT_EDGE_SOFTNESS = 2.0f;

    // Kyant0 Lockscreen Notifications & Collapsed Pill Renderer (independent sliders!)
    public static final String KYANT_NOTIF_ENABLED = "kyant_notif_enabled";
    public static final String KYANT_NOTIF_DEPTH_STRENGTH = "kyant_notif_depth_strength";
    public static final String KYANT_NOTIF_REFRACTION_HEIGHT = "kyant_notif_refraction_height";
    public static final String KYANT_NOTIF_REFRACTION_AMOUNT = "kyant_notif_refraction_amount";
    public static final String KYANT_NOTIF_CHROMATIC_ABERRATION = "kyant_notif_chromatic_aberration";
    public static final String KYANT_NOTIF_BLUR_RADIUS = "kyant_notif_blur_radius";
    public static final String KYANT_NOTIF_TINT_OPACITY = "kyant_notif_tint_opacity";
    public static final String KYANT_NOTIF_VIBRANCE = "kyant_notif_vibrance";
    public static final String KYANT_NOTIF_RIM_INTENSITY = "kyant_notif_rim_intensity";
    public static final String KYANT_NOTIF_EDGE_SOFTNESS = "kyant_notif_edge_softness";

    public static final boolean DEF_KYANT_NOTIF_ENABLED = true;
    public static final float DEF_KYANT_NOTIF_DEPTH_STRENGTH = 0.45f;
    public static final float DEF_KYANT_NOTIF_REFRACTION_HEIGHT = 20f;
    public static final float DEF_KYANT_NOTIF_REFRACTION_AMOUNT = 28f;
    public static final float DEF_KYANT_NOTIF_CHROMATIC_ABERRATION = 3.2f;
    public static final float DEF_KYANT_NOTIF_BLUR_RADIUS = 14f;
    public static final float DEF_KYANT_NOTIF_TINT_OPACITY = 0.14f;
    public static final float DEF_KYANT_NOTIF_VIBRANCE = 1.22f;
    public static final float DEF_KYANT_NOTIF_RIM_INTENSITY = 1.00f;
    public static final float DEF_KYANT_NOTIF_EDGE_SOFTNESS = 1.8f;

    // Kyant0 Lockscreen Keypad & PIN Input Field Renderer (independent sliders + stretch!)
    public static final String KYANT_KEYPAD_ENABLED = "kyant_keypad_enabled";
    public static final String KYANT_KEYPAD_ELASTIC = "kyant_keypad_elastic";
    public static final String KYANT_KEYPAD_DEPTH_STRENGTH = "kyant_keypad_depth_strength";
    public static final String KYANT_KEYPAD_REFRACTION_HEIGHT = "kyant_keypad_refraction_height";
    public static final String KYANT_KEYPAD_REFRACTION_AMOUNT = "kyant_keypad_refraction_amount";
    public static final String KYANT_KEYPAD_CHROMATIC_ABERRATION = "kyant_keypad_chromatic_aberration";
    public static final String KYANT_KEYPAD_BLUR_RADIUS = "kyant_keypad_blur_radius";
    public static final String KYANT_KEYPAD_TINT_OPACITY = "kyant_keypad_tint_opacity";
    public static final String KYANT_KEYPAD_VIBRANCE = "kyant_keypad_vibrance";
    public static final String KYANT_KEYPAD_RIM_INTENSITY = "kyant_keypad_rim_intensity";
    public static final String KYANT_KEYPAD_EDGE_SOFTNESS = "kyant_keypad_edge_softness";

    public static final boolean DEF_KYANT_KEYPAD_ENABLED = true;
    public static final boolean DEF_KYANT_KEYPAD_ELASTIC = true;
    public static final float DEF_KYANT_KEYPAD_DEPTH_STRENGTH = 0.60f;
    public static final float DEF_KYANT_KEYPAD_REFRACTION_HEIGHT = 26f;
    public static final float DEF_KYANT_KEYPAD_REFRACTION_AMOUNT = 34f;
    public static final float DEF_KYANT_KEYPAD_CHROMATIC_ABERRATION = 4.0f;
    public static final float DEF_KYANT_KEYPAD_BLUR_RADIUS = 6f;
    public static final float DEF_KYANT_KEYPAD_TINT_OPACITY = 0.08f;
    public static final float DEF_KYANT_KEYPAD_VIBRANCE = 1.25f;
    public static final float DEF_KYANT_KEYPAD_RIM_INTENSITY = 1.15f;
    public static final float DEF_KYANT_KEYPAD_EDGE_SOFTNESS = 1.8f;

    private static final Map<String, String> RAW_CACHE = new ConcurrentHashMap<>();
    private static volatile long sLastSyncMs = 0L;
    private static volatile boolean sSyncing = false;

    private FlagshipPrefs() {}

    @SuppressWarnings("deprecation")
    @SuppressLint("WorldReadableFiles")
    public static SharedPreferences getAppPrefs(Context context) {
        try {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException ignored) {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    public static void setEnabled(Context context, String key, boolean enabled) {
        SharedPreferences prefs = getAppPrefs(context);
        prefs.edit().putBoolean(key, enabled).commit();
        RAW_CACHE.put(key, String.valueOf(enabled));
        ensureReadableBySystem(context, prefs.getAll());
    }

    public static void commitAndMirror(Context context, Map<String, Object> batch) {
        SharedPreferences prefs = getAppPrefs(context);
        SharedPreferences.Editor editor = prefs.edit();
        if (batch != null) {
            for (Map.Entry<String, Object> entry : batch.entrySet()) {
                String k = entry.getKey();
                Object v = entry.getValue();
                if (v instanceof Boolean) {
                    editor.putBoolean(k, (Boolean) v);
                    RAW_CACHE.put(k, String.valueOf(v));
                } else if (v instanceof Integer) {
                    editor.putInt(k, (Integer) v);
                    RAW_CACHE.put(k, String.valueOf(v));
                } else if (v instanceof Float) {
                    editor.putFloat(k, (Float) v);
                    RAW_CACHE.put(k, String.valueOf(v));
                } else if (v instanceof String) {
                    editor.putString(k, (String) v);
                    RAW_CACHE.put(k, (String) v);
                }
            }
        }
        editor.commit();
        ensureReadableBySystem(context, prefs.getAll());
    }

    private static void ensureReadableBySystem(Context context, Map<String, ?> all) {
        try {
            File dataDir = new File(context.getApplicationInfo().dataDir);
            File prefsDir = new File(dataDir, "shared_prefs");
            File prefsFile = new File(prefsDir, PREFS_NAME + ".xml");
            if (dataDir.exists()) dataDir.setExecutable(true, false);
            if (prefsDir.exists()) {
                prefsDir.setReadable(true, false);
                prefsDir.setExecutable(true, false);
            }
            if (prefsFile.exists()) {
                prefsFile.setReadable(true, false);
            }
        } catch (Throwable ignored) {}

        // Mirror to /data/local/tmp/origin_flagship_prefs.properties via su so SystemUI & Theme Editor always see latest values
        try {
            Properties props = new Properties();
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                Object val = entry.getValue();
                if (val instanceof Boolean || val instanceof Integer || val instanceof Float
                        || val instanceof Long || val instanceof String) {
                    props.setProperty(entry.getKey(), String.valueOf(val));
                }
            }
            File localCache = new File(context.getCacheDir(), "prefs_mirror.properties");
            try (FileOutputStream fos = new FileOutputStream(localCache)) {
                props.store(fos, "OriginFlagship Prefs");
            }
            Runtime.getRuntime().exec(new String[]{
                    "su", "-c",
                    "cp -f '" + localCache.getAbsolutePath() + "' " + FALLBACK_PROPS_PATH + " && chmod 644 " + FALLBACK_PROPS_PATH
            });
        } catch (Throwable ignored) {}
    }

    public static boolean isModuleEnabled(String moduleKey, boolean defaultValue) {
        if (!isEnabled(BASE_MASTER, true)) {
            return false;
        }
        if (BASE_MASTER.equals(moduleKey)) {
            return true;
        }
        return isEnabled(moduleKey, defaultValue);
    }

    public static boolean isEnabled(String key, boolean defaultValue) {
        maybeSync();
        String raw = RAW_CACHE.get(key);
        if (raw == null) return defaultValue;
        if ("true".equalsIgnoreCase(raw)) return true;
        if ("false".equalsIgnoreCase(raw)) return false;
        return defaultValue;
    }

    public static float getFloat(String key, float defaultValue) {
        maybeSync();
        String raw = RAW_CACHE.get(key);
        if (raw == null) return defaultValue;
        try {
            float v = Float.parseFloat(raw.trim());
            return Float.isNaN(v) || Float.isInfinite(v) ? defaultValue : v;
        } catch (Throwable ignored) {
            return defaultValue;
        }
    }

    private static void maybeSync() {
        long now;
        try {
            now = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return;
        }
        if (sSyncing || (sLastSyncMs != 0L && now - sLastSyncMs <= 650L)) return;
        sSyncing = true;
        sLastSyncMs = now;
        try {
            syncFromDisk();
        } finally {
            sSyncing = false;
        }
    }

    private static void syncFromDisk() {
        boolean loaded = false;
        try {
            XSharedPreferences xsp = new XSharedPreferences(PKG_NAME, PREFS_NAME);
            xsp.makeWorldReadable();
            xsp.reload();
            Map<String, ?> all = xsp.getAll();
            if (all != null && !all.isEmpty()) {
                for (Map.Entry<String, ?> e : all.entrySet()) {
                    Object val = e.getValue();
                    if (val instanceof Boolean || val instanceof Integer || val instanceof Float
                            || val instanceof Long || val instanceof String) {
                        RAW_CACHE.put(e.getKey(), String.valueOf(val));
                    }
                }
                loaded = true;
            }
        } catch (Throwable ignored) {}

        if (!loaded) {
            File f = new File(FALLBACK_PROPS_PATH);
            if (f.exists() && f.canRead()) {
                try (FileInputStream fis = new FileInputStream(f)) {
                    Properties p = new Properties();
                    p.load(fis);
                    for (String name : p.stringPropertyNames()) {
                        String val = p.getProperty(name);
                        if (val != null) RAW_CACHE.put(name, val);
                    }
                } catch (Throwable ignored) {}
            }
        }
    }
}
