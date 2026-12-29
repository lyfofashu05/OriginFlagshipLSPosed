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
    public static final String FALLBACK_PROPS_PATH = "/data/local/tmp/origin_flagship_prefs.properties";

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

    // Renderer Tuner Preset
    public static final String RENDERER_PRESET = "renderer_preset";
    public static final String PRESET_ULTRA_SMOOTH = "ultra_smooth";
    public static final String PRESET_BALANCED = "balanced";
    public static final String PRESET_SMOOTH_GLASS = "smooth_glass";
    public static final String PRESET_FLAGSHIP = "flagship";
    public static final String PRESET_CUSTOM = "custom";

    // Renderer Tuner Numeric Sliders
    public static final String RENDERER_BLUR_RADIUS_SCALE = "renderer_blur_radius_scale";     // float 0.0..1.0
    public static final String RENDERER_MAX_RADIUS_PX = "renderer_max_radius_px";             // int 0..120
    public static final String RENDERER_RENDER_SCALE = "renderer_render_scale";               // float 0.05..1.0
    public static final String RENDERER_FPS_LIMIT = "renderer_fps_limit";                     // int 0..120 (0=unlimited)
    public static final String RENDERER_QUALITY_LEVEL = "renderer_quality_level";             // int 0..4
    public static final String RENDERER_MATERIAL_ALPHA_CAP = "renderer_material_alpha_cap";   // float 0.0..1.0
    public static final String RENDERER_DARKEN_CAP = "renderer_darken_cap";                   // float 0.0..1.0
    public static final String RENDERER_GLASS_INTENSITY = "renderer_glass_intensity";         // float 0.0..2.0
    public static final String RENDERER_RIM_INTENSITY = "renderer_rim_intensity";             // float 0.0..2.0
    public static final String RENDERER_LAUNCHER_CAP_PX = "renderer_launcher_cap_px";         // int 0..80
    public static final String RENDERER_SYSTEMUI_CAP_PX = "renderer_systemui_cap_px";         // int 0..100
    public static final String RENDERER_HEADSUP_RADIUS_PX = "renderer_headsup_radius_px";     // int 0..80
    public static final String RENDERER_SHORTCUT_BLUR_SIGMA = "renderer_shortcut_blur_sigma"; // float 0.0..16.0
    public static final String RENDERER_DELTA_EPSILON = "renderer_delta_epsilon";             // float 0.0..6.0

    // Renderer Feature Gate Booleans
    public static final String RENDERER_STATIC_BLUR = "renderer_static_blur";
    public static final String RENDERER_BLUR_NOISE = "renderer_blur_noise";
    public static final String RENDERER_GPU_BLUR = "renderer_gpu_blur";
    public static final String RENDERER_EXPENSIVE_GUARD = "renderer_expensive_guard";
    public static final String RENDERER_FALLBACK_COLOR = "renderer_fallback_color";
    public static final String RENDERER_SHADER_BOOST = "renderer_shader_boost";
    public static final String RENDERER_TUNE_SYSTEMUI = "renderer_tune_systemui";
    public static final String RENDERER_OPT_ALGORITHM = "renderer_opt_algorithm";
    public static final String RENDERER_DELTA_SKIP = "renderer_delta_skip";

    // Per-Target Native Blur Killswitches (true = enabled, false = force 0/null)
    public static final String RENDERER_TARGET_VIEW = "renderer_target_view";
    public static final String RENDERER_TARGET_RENDERNODE = "renderer_target_rendernode";
    public static final String RENDERER_TARGET_SURFACECONTROL = "renderer_target_surfacecontrol";
    public static final String RENDERER_TARGET_WINDOW = "renderer_target_window";
    public static final String RENDERER_TARGET_RENDEREFFECT = "renderer_target_rendereffect";
    public static final String RENDERER_TARGET_IVIVOBLUR = "renderer_target_ivivoblur";

    // Verified Vivo OriginOS 6 (V2336 / SDK 36) Framework, HWUI & SurfaceFlinger Gates
    // mBlurLevel / chooseBlurIteration: -1 = Stock, 8 = 0.10x Mosaic (fastest), 0 = 0.125x 1-Pass Kawase, 12 = 0.50x/0.25x High-Res Gaussian
    public static final String RENDERER_BLUR_LEVEL_MODE = "renderer_blur_level_mode";
    public static final String RENDERER_OPT_KAWASE = "renderer_opt_kawase";
    public static final String RENDERER_DUAL_KAWASE = "renderer_dual_kawase";
    public static final String RENDERER_HWUI_BLUR_OPT = "renderer_hwui_blur_opt";
    public static final String RENDERER_DRAW_ON_UNDERLAY = "renderer_draw_on_underlay";
    public static final String RENDERER_SF_BLUR_CACHE = "renderer_sf_blur_cache";
    public static final String RENDERER_WIN_BLUR_EXT = "renderer_win_blur_ext";
    public static final String RENDERER_GPU_FREQ_BOOST = "renderer_gpu_freq_boost";
    public static final String RENDERER_LR_FRAME_RATE_LEVEL = "renderer_lr_frame_rate_level"; // -1=stock, 0..3
    public static final String RENDERER_FORCE_RECORDING = "renderer_force_recording";

    // Defaults (Balanced preset — smooth on Adreno 613 / SM4450 while keeping flagship glass look)
    public static final float DEF_BLUR_RADIUS_SCALE = 0.35f;
    public static final int DEF_MAX_RADIUS_PX = 28;
    public static final float DEF_RENDER_SCALE = 0.25f;
    public static final int DEF_FPS_LIMIT = 60;
    public static final int DEF_QUALITY_LEVEL = 1;
    public static final float DEF_MATERIAL_ALPHA_CAP = 0.22f;
    public static final float DEF_DARKEN_CAP = 0.0f;
    public static final float DEF_GLASS_INTENSITY = 1.0f;
    public static final float DEF_RIM_INTENSITY = 1.0f;
    public static final int DEF_LAUNCHER_CAP_PX = 12;
    public static final int DEF_SYSTEMUI_CAP_PX = 36;
    public static final int DEF_HEADSUP_RADIUS_PX = 24;
    public static final float DEF_SHORTCUT_BLUR_SIGMA = 6.5f;
    public static final float DEF_DELTA_EPSILON = 1.0f;

    public static final int DEF_BLUR_LEVEL_MODE = 0;         // 0.125x 1-pass Kawase (fast & smooth)
    public static final boolean DEF_OPT_KAWASE = true;       // mOptimizedKawaseBlurEnabled
    public static final boolean DEF_DUAL_KAWASE = false;     // debug.hwui.vivo_blur_dualKawase (off = faster single pass)
    public static final boolean DEF_HWUI_BLUR_OPT = true;    // debug.hwui.vivo_blur_opt
    public static final boolean DEF_DRAW_ON_UNDERLAY = true; // debug.hwui.vivo_blur_draw_on_underlay
    public static final boolean DEF_SF_BLUR_CACHE = true;    // persist.debug.sfblurcache_supported
    public static final boolean DEF_WIN_BLUR_EXT = false;    // debug.renderengine.window_blur_extension
    public static final boolean DEF_GPU_FREQ_BOOST = false;  // disable extra GPU clock pinning to stop heat/lag
    public static final int DEF_LR_FRAME_RATE_LEVEL = 2;     // capped recording level (0=unlimited, 1..3=throttled)
    public static final boolean DEF_FORCE_RECORDING = false; // IVivoBlurRender.setForceRecording(false)

    public static final boolean DEF_STATIC_BLUR = true;
    public static final boolean DEF_BLUR_NOISE = false;
    public static final boolean DEF_GPU_BLUR = true;
    public static final boolean DEF_EXPENSIVE_GUARD = false;
    public static final boolean DEF_FALLBACK_COLOR = false;
    public static final boolean DEF_SHADER_BOOST = false;
    public static final boolean DEF_TUNE_SYSTEMUI = true;
    public static final boolean DEF_OPT_ALGORITHM = true;
    public static final boolean DEF_DELTA_SKIP = true;

    // Android 16-17 Native Liquid Glass Engine (AGSL + RenderEffect + System Background Blur)
    public static final String LG_ENGINE_MODE = "lg_engine_mode";
    public static final String LG_MODE_LIQUID = "liquid";         // AGSL Refraction + RenderEffect Blur + Rim
    public static final String LG_MODE_SYSTEM_BLUR = "system_blur"; // Pure Android RenderEffect/System Blur + Rim
    public static final String LG_MODE_STOCK = "stock";           // Pass-through (disable custom renderer)

    public static final String LG_REPLACE_VIVO_BLUR = "lg_replace_vivo_blur";
    public static final String LG_USE_SYSTEM_BG_BLUR = "lg_use_system_bg_blur";
    public static final String LG_USE_REFRACTION = "lg_use_refraction";
    public static final String LG_USE_RIM = "lg_use_rim";

    public static final String LG_BLUR_RADIUS_PX = "lg_blur_radius_px";             // float 0..60
    public static final String LG_RENDER_SCALE = "lg_render_scale";                 // float 0.15..0.55
    public static final String LG_FPS_LIMIT = "lg_fps_limit";                       // int 0..120 (0=unlimited)
    public static final String LG_GLASS_OPACITY = "lg_glass_opacity";               // float 0.0..0.65
    public static final String LG_REFRACTION_STRENGTH = "lg_refraction_strength";   // float 0.0..2.5
    public static final String LG_CHROMATIC_ABERRATION = "lg_chromatic_aberration"; // float 0.0..10.0
    public static final String LG_VIBRANCE = "lg_vibrance";                         // float 1.0..1.7

    public static final String DEF_LG_ENGINE_MODE = LG_MODE_LIQUID;
    public static final boolean DEF_LG_REPLACE_VIVO_BLUR = true;
    public static final boolean DEF_LG_USE_SYSTEM_BG_BLUR = true;
    public static final boolean DEF_LG_USE_REFRACTION = true;
    public static final boolean DEF_LG_USE_RIM = true;

    public static final float DEF_LG_BLUR_RADIUS_PX = 22f;
    public static final float DEF_LG_RENDER_SCALE = 0.30f;
    public static final int DEF_LG_FPS_LIMIT = 60;
    public static final float DEF_LG_GLASS_OPACITY = 0.14f;
    public static final float DEF_LG_REFRACTION_STRENGTH = 1.0f;
    public static final float DEF_LG_CHROMATIC_ABERRATION = 2.5f;
    public static final float DEF_LG_VIBRANCE = 1.32f;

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

    public static void setInt(Context context, String key, int value, boolean syncSystem) {
        SharedPreferences prefs = getAppPrefs(context);
        prefs.edit().putInt(key, value).apply();
        RAW_CACHE.put(key, String.valueOf(value));
        if (syncSystem) {
            prefs.edit().putInt(key, value).commit();
            ensureReadableBySystem(context, prefs.getAll());
        }
    }

    public static void setFloat(Context context, String key, float value, boolean syncSystem) {
        SharedPreferences prefs = getAppPrefs(context);
        prefs.edit().putFloat(key, value).apply();
        RAW_CACHE.put(key, String.valueOf(value));
        if (syncSystem) {
            prefs.edit().putFloat(key, value).commit();
            ensureReadableBySystem(context, prefs.getAll());
        }
    }

    public static void setString(Context context, String key, String value, boolean syncSystem) {
        SharedPreferences prefs = getAppPrefs(context);
        prefs.edit().putString(key, value).apply();
        if (value != null) RAW_CACHE.put(key, value);
        if (syncSystem) {
            prefs.edit().putString(key, value).commit();
            ensureReadableBySystem(context, prefs.getAll());
        }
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

    public static void mirrorNow(Context context) {
        SharedPreferences prefs = getAppPrefs(context);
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

        // Mirror all typed values (Boolean/Integer/Float/Long/String) to /data/local/tmp/origin_flagship_prefs.properties
        // so SystemUI, Launcher, and Zygote SystemProperties hooks always see latest tuner values.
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
                props.store(fos, "OriginFlagship Renderer & Module Prefs");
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

    public static int getInt(String key, int defaultValue) {
        maybeSync();
        String raw = RAW_CACHE.get(key);
        if (raw == null) return defaultValue;
        try {
            return Integer.parseInt(raw.trim());
        } catch (Throwable ignored) {
            try {
                return Math.round(Float.parseFloat(raw.trim()));
            } catch (Throwable ignored2) {
                return defaultValue;
            }
        }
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

    public static String getString(String key, String defaultValue) {
        maybeSync();
        String raw = RAW_CACHE.get(key);
        return raw != null ? raw : defaultValue;
    }

    private static void maybeSync() {
        long now;
        try {
            now = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return;
        }
        if (sSyncing || (sLastSyncMs != 0L && now - sLastSyncMs <= 750L)) return;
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
                        if (val != null) {
                            RAW_CACHE.put(name, val);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }
    }
}
