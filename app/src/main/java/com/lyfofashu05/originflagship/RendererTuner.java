package com.lyfofashu05.originflagship;

import android.content.Context;
import android.graphics.RenderEffect;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Window;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Central, thread-safe, hot-reloading controller for every Vivo / Android native blur
 * renderer gate. Discovers, hooks, tunes, throttles, and reports active gates without
 * breaking capability spoofing or corrupting native pointers/geometry/colors.
 */
public final class RendererTuner {

    private static final String TAG = "RendererTuner";
    public static final String KEY_GATE_REPORT = "origin_flagship_gate_report";
    public static final String KEY_GATE_SUMMARY = "origin_flagship_gate_summary";

    public static final String TARGET_VIEW = "view";
    public static final String TARGET_RENDERNODE = "rendernode";
    public static final String TARGET_SURFACECONTROL = "surfacecontrol";
    public static final String TARGET_WINDOW = "window";
    public static final String TARGET_RENDEREFFECT = "rendereffect";
    public static final String TARGET_IVIVOBLUR = "ivivoblur";

    public static final String SCOPE_LAUNCHER = "launcher";
    public static final String SCOPE_SYSTEMUI = "systemui";
    public static final String SCOPE_HEADSUP = "headsup";
    public static final String SCOPE_GLOBAL = "global";

    private static final int MODE_RADIUS = 1;
    private static final int MODE_SCALE = 2;
    private static final int MODE_DARKEN = 3;
    private static final int MODE_ALPHA = 4;
    private static final int MODE_ITERATIONS = 5;
    private static final int MODE_NOISE = 6;
    private static final int MODE_FPS = 7;
    private static final int MODE_FALLBACK = 8;
    private static final int MODE_PARAMS = 9;
    private static final int MODE_BLUR_LEVEL = 10;
    private static final int MODE_SKIP = 0;

    private static final Set<Member> HOOKED_MEMBERS =
            Collections.synchronizedSet(new HashSet<Member>());
    private static final Map<Class<?>, FieldInfo[]> PARAM_FIELD_CACHE =
            new ConcurrentHashMap<>();
    private static final Map<String, GateStats> GATE_STATS =
            new ConcurrentHashMap<>();
    private static final AtomicInteger LOGGED_HIT_COUNT = new AtomicInteger(0);
    private static volatile long sLastFlushMs = 0L;
    private static volatile Context sReporterContext = null;

    // Bounded LRU to suppress redundant micro-updates without leaking RenderNode pointers or Views.
    private static final Map<Long, Float> LAST_RADIUS_BY_KEY =
            Collections.synchronizedMap(new LinkedHashMap<Long, Float>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, Float> eldest) {
                    return size() > 192;
                }
            });

    private static final class FieldInfo {
        final Field field;
        final int mode;
        final boolean isFloat;
        final boolean isInt;
        final boolean isBool;

        FieldInfo(Field field, int mode, Class<?> type) {
            this.field = field;
            this.mode = mode;
            this.isFloat = (type == float.class);
            this.isInt = (type == int.class);
            this.isBool = (type == boolean.class);
        }
    }

    private static final class GateStats {
        final String layer;
        final String name;
        final String mode;
        final AtomicLong hits = new AtomicLong(0L);
        final AtomicLong skipped = new AtomicLong(0L);
        volatile String lastRaw = "-";
        volatile String lastTuned = "-";

        GateStats(String layer, String name, String mode) {
            this.layer = layer;
            this.name = name;
            this.mode = mode;
        }
    }

    private RendererTuner() {}

    public static void setReporterContext(Context ctx) {
        if (ctx != null) {
            sReporterContext = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
            flushGateReport(true);
        }
    }

    // ---- Typed Live Preference Getters ----

    public static float getBlurRadiusScale() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, FlagshipPrefs.DEF_BLUR_RADIUS_SCALE), 0f, 1f);
    }

    public static int getMaxRadiusPx() {
        return clampInt(FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, FlagshipPrefs.DEF_MAX_RADIUS_PX), 0, 120);
    }

    public static float getRenderScale() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_RENDER_SCALE, FlagshipPrefs.DEF_RENDER_SCALE), 0.05f, 1f);
    }

    public static int getFpsLimit() {
        return clampInt(FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_FPS_LIMIT, FlagshipPrefs.DEF_FPS_LIMIT), 0, 120);
    }

    public static long getCaptureIntervalMs() {
        int fps = getFpsLimit();
        if (fps <= 0) return 16L;
        return Math.max(8L, Math.min(100L, Math.round(1000.0 / fps)));
    }

    public static int getQualityLevel() {
        return clampInt(FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_QUALITY_LEVEL, FlagshipPrefs.DEF_QUALITY_LEVEL), 0, 4);
    }

    public static int getSpaceSystemLevel() {
        // On Vivo OriginOS: 1 = flagship/highest, 2 = mid, 3 = light
        int q = getQualityLevel();
        if (q >= 3) return 1;
        if (q == 2) return 2;
        return 3;
    }

    public static float getMaterialAlphaCap() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, FlagshipPrefs.DEF_MATERIAL_ALPHA_CAP), 0f, 1f);
    }

    public static float getDarkenCap() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_DARKEN_CAP, FlagshipPrefs.DEF_DARKEN_CAP), 0f, 1f);
    }

    public static float getGlassIntensity() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_GLASS_INTENSITY, FlagshipPrefs.DEF_GLASS_INTENSITY), 0f, 2f);
    }

    public static float getRimIntensity() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_RIM_INTENSITY, FlagshipPrefs.DEF_RIM_INTENSITY), 0f, 2f);
    }

    public static int getLauncherCapPx() {
        return clampInt(FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, FlagshipPrefs.DEF_LAUNCHER_CAP_PX), 0, 80);
    }

    public static int getSystemUiCapPx() {
        return clampInt(FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, FlagshipPrefs.DEF_SYSTEMUI_CAP_PX), 0, 100);
    }

    public static int getHeadsUpBlurRadiusPx() {
        int raw = clampInt(FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, FlagshipPrefs.DEF_HEADSUP_RADIUS_PX), 0, 80);
        if (raw <= 0) return 0;
        int globalMax = getMaxRadiusPx();
        return Math.min(raw, globalMax);
    }

    public static float getShortcutBlurSigma() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, FlagshipPrefs.DEF_SHORTCUT_BLUR_SIGMA), 0f, 16f);
    }

    public static float getDeltaEpsilon() {
        return clamp(FlagshipPrefs.getFloat(FlagshipPrefs.RENDERER_DELTA_EPSILON, FlagshipPrefs.DEF_DELTA_EPSILON), 0f, 6f);
    }

    public static boolean isStaticBlurEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_STATIC_BLUR, FlagshipPrefs.DEF_STATIC_BLUR);
    }

    public static boolean isBlurNoiseEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_BLUR_NOISE, FlagshipPrefs.DEF_BLUR_NOISE);
    }

    public static boolean isGpuBlurEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_GPU_BLUR, FlagshipPrefs.DEF_GPU_BLUR);
    }

    public static boolean isExpensiveGuardEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_EXPENSIVE_GUARD, FlagshipPrefs.DEF_EXPENSIVE_GUARD);
    }

    public static boolean isFallbackColorEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_FALLBACK_COLOR, FlagshipPrefs.DEF_FALLBACK_COLOR);
    }

    public static boolean isShaderBoostEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_SHADER_BOOST, FlagshipPrefs.DEF_SHADER_BOOST);
    }

    public static boolean shouldTuneSystemUi() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, FlagshipPrefs.DEF_TUNE_SYSTEMUI);
    }

    public static boolean isOptAlgorithmEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_OPT_ALGORITHM, FlagshipPrefs.DEF_OPT_ALGORITHM);
    }

    public static boolean isDeltaSkipEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_DELTA_SKIP, FlagshipPrefs.DEF_DELTA_SKIP);
    }

    // Verified V2336 / OriginOS 6 Framework & HWUI/SF Gate Getters
    public static int getBlurLevelMode() {
        return FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, FlagshipPrefs.DEF_BLUR_LEVEL_MODE);
    }

    public static boolean isOptKawaseEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_OPT_KAWASE, FlagshipPrefs.DEF_OPT_KAWASE);
    }

    public static boolean isDualKawaseEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_DUAL_KAWASE, FlagshipPrefs.DEF_DUAL_KAWASE);
    }

    public static boolean isHwuiBlurOptEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_HWUI_BLUR_OPT, FlagshipPrefs.DEF_HWUI_BLUR_OPT);
    }

    public static boolean isDrawOnUnderlayEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_DRAW_ON_UNDERLAY, FlagshipPrefs.DEF_DRAW_ON_UNDERLAY);
    }

    public static boolean isSfBlurCacheEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_SF_BLUR_CACHE, FlagshipPrefs.DEF_SF_BLUR_CACHE);
    }

    public static boolean isWinBlurExtEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_WIN_BLUR_EXT, FlagshipPrefs.DEF_WIN_BLUR_EXT);
    }

    public static boolean isGpuFreqBoostEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_GPU_FREQ_BOOST, FlagshipPrefs.DEF_GPU_FREQ_BOOST);
    }

    public static int getLrFrameRateLevel() {
        return FlagshipPrefs.getInt(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, FlagshipPrefs.DEF_LR_FRAME_RATE_LEVEL);
    }

    public static boolean isForceRecordingEnabled() {
        return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_FORCE_RECORDING, FlagshipPrefs.DEF_FORCE_RECORDING);
    }

    public static boolean isTargetEnabled(String target) {
        if (target == null) return true;
        if (TARGET_VIEW.equals(target)) return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TARGET_VIEW, true);
        if (TARGET_RENDERNODE.equals(target)) return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TARGET_RENDERNODE, true);
        if (TARGET_SURFACECONTROL.equals(target)) return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TARGET_SURFACECONTROL, true);
        if (TARGET_WINDOW.equals(target)) return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TARGET_WINDOW, true);
        if (TARGET_RENDEREFFECT.equals(target)) return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TARGET_RENDEREFFECT, true);
        if (TARGET_IVIVOBLUR.equals(target)) return FlagshipPrefs.isEnabled(FlagshipPrefs.RENDERER_TARGET_IVIVOBLUR, true);
        return true;
    }

    // ---- Preset Definitions ----

    public static Map<String, Object> buildPresetMap(String preset) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(FlagshipPrefs.RENDERER_PRESET, preset);
        if (FlagshipPrefs.PRESET_ULTRA_SMOOTH.equals(preset)) {
            m.put(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, 0.14f);
            m.put(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, 10);
            m.put(FlagshipPrefs.RENDERER_RENDER_SCALE, 0.12f);
            m.put(FlagshipPrefs.RENDERER_FPS_LIMIT, 30);
            m.put(FlagshipPrefs.RENDERER_QUALITY_LEVEL, 0);
            m.put(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, 0.14f);
            m.put(FlagshipPrefs.RENDERER_DARKEN_CAP, 0.0f);
            m.put(FlagshipPrefs.RENDERER_GLASS_INTENSITY, 0.75f);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, 0.80f);
            m.put(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, 4);
            m.put(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, 10);
            m.put(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, 10);
            m.put(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, 3.0f);
            m.put(FlagshipPrefs.RENDERER_DELTA_EPSILON, 2.0f);
            m.put(FlagshipPrefs.RENDERER_STATIC_BLUR, true);
            m.put(FlagshipPrefs.RENDERER_BLUR_NOISE, false);
            m.put(FlagshipPrefs.RENDERER_GPU_BLUR, true);
            m.put(FlagshipPrefs.RENDERER_EXPENSIVE_GUARD, true);
            m.put(FlagshipPrefs.RENDERER_FALLBACK_COLOR, false);
            m.put(FlagshipPrefs.RENDERER_SHADER_BOOST, false);
            m.put(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, true);
            m.put(FlagshipPrefs.RENDERER_OPT_ALGORITHM, true);
            m.put(FlagshipPrefs.RENDERER_DELTA_SKIP, true);
            m.put(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, 8); // 0.10x mosaic (fastest)
            m.put(FlagshipPrefs.RENDERER_OPT_KAWASE, true);
            m.put(FlagshipPrefs.RENDERER_DUAL_KAWASE, false);
            m.put(FlagshipPrefs.RENDERER_HWUI_BLUR_OPT, true);
            m.put(FlagshipPrefs.RENDERER_DRAW_ON_UNDERLAY, true);
            m.put(FlagshipPrefs.RENDERER_SF_BLUR_CACHE, true);
            m.put(FlagshipPrefs.RENDERER_WIN_BLUR_EXT, false);
            m.put(FlagshipPrefs.RENDERER_GPU_FREQ_BOOST, false);
            m.put(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, 3);
            m.put(FlagshipPrefs.RENDERER_FORCE_RECORDING, false);
        } else if (FlagshipPrefs.PRESET_SMOOTH_GLASS.equals(preset)) {
            m.put(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, 0.55f);
            m.put(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, 48);
            m.put(FlagshipPrefs.RENDERER_RENDER_SCALE, 0.35f);
            m.put(FlagshipPrefs.RENDERER_FPS_LIMIT, 60);
            m.put(FlagshipPrefs.RENDERER_QUALITY_LEVEL, 2);
            m.put(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, 0.30f);
            m.put(FlagshipPrefs.RENDERER_DARKEN_CAP, 0.08f);
            m.put(FlagshipPrefs.RENDERER_GLASS_INTENSITY, 1.15f);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, 1.15f);
            m.put(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, 24);
            m.put(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, 48);
            m.put(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, 32);
            m.put(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, 6.5f);
            m.put(FlagshipPrefs.RENDERER_DELTA_EPSILON, 0.8f);
            m.put(FlagshipPrefs.RENDERER_STATIC_BLUR, false);
            m.put(FlagshipPrefs.RENDERER_BLUR_NOISE, false);
            m.put(FlagshipPrefs.RENDERER_GPU_BLUR, true);
            m.put(FlagshipPrefs.RENDERER_EXPENSIVE_GUARD, false);
            m.put(FlagshipPrefs.RENDERER_FALLBACK_COLOR, false);
            m.put(FlagshipPrefs.RENDERER_SHADER_BOOST, true);
            m.put(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, true);
            m.put(FlagshipPrefs.RENDERER_OPT_ALGORITHM, true);
            m.put(FlagshipPrefs.RENDERER_DELTA_SKIP, true);
            m.put(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, 0); // 0.125x 1-pass Kawase
            m.put(FlagshipPrefs.RENDERER_OPT_KAWASE, true);
            m.put(FlagshipPrefs.RENDERER_DUAL_KAWASE, true);
            m.put(FlagshipPrefs.RENDERER_HWUI_BLUR_OPT, true);
            m.put(FlagshipPrefs.RENDERER_DRAW_ON_UNDERLAY, true);
            m.put(FlagshipPrefs.RENDERER_SF_BLUR_CACHE, true);
            m.put(FlagshipPrefs.RENDERER_WIN_BLUR_EXT, false);
            m.put(FlagshipPrefs.RENDERER_GPU_FREQ_BOOST, false);
            m.put(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, 1);
            m.put(FlagshipPrefs.RENDERER_FORCE_RECORDING, false);
        } else if (FlagshipPrefs.PRESET_FLAGSHIP.equals(preset)) {
            m.put(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, 1.0f);
            m.put(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, 120);
            m.put(FlagshipPrefs.RENDERER_RENDER_SCALE, 0.50f);
            m.put(FlagshipPrefs.RENDERER_FPS_LIMIT, 0);
            m.put(FlagshipPrefs.RENDERER_QUALITY_LEVEL, 4);
            m.put(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, 1.0f);
            m.put(FlagshipPrefs.RENDERER_DARKEN_CAP, 1.0f);
            m.put(FlagshipPrefs.RENDERER_GLASS_INTENSITY, 1.35f);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, 1.35f);
            m.put(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, 80);
            m.put(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, 100);
            m.put(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, 42);
            m.put(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, 8.0f);
            m.put(FlagshipPrefs.RENDERER_DELTA_EPSILON, 0.0f);
            m.put(FlagshipPrefs.RENDERER_STATIC_BLUR, false);
            m.put(FlagshipPrefs.RENDERER_BLUR_NOISE, true);
            m.put(FlagshipPrefs.RENDERER_GPU_BLUR, true);
            m.put(FlagshipPrefs.RENDERER_EXPENSIVE_GUARD, false);
            m.put(FlagshipPrefs.RENDERER_FALLBACK_COLOR, false);
            m.put(FlagshipPrefs.RENDERER_SHADER_BOOST, true);
            m.put(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, true);
            m.put(FlagshipPrefs.RENDERER_OPT_ALGORITHM, true);
            m.put(FlagshipPrefs.RENDERER_DELTA_SKIP, false);
            m.put(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, 12); // 0.50x/0.25x High-Res Gaussian
            m.put(FlagshipPrefs.RENDERER_OPT_KAWASE, true);
            m.put(FlagshipPrefs.RENDERER_DUAL_KAWASE, true);
            m.put(FlagshipPrefs.RENDERER_HWUI_BLUR_OPT, true);
            m.put(FlagshipPrefs.RENDERER_DRAW_ON_UNDERLAY, true);
            m.put(FlagshipPrefs.RENDERER_SF_BLUR_CACHE, true);
            m.put(FlagshipPrefs.RENDERER_WIN_BLUR_EXT, true);
            m.put(FlagshipPrefs.RENDERER_GPU_FREQ_BOOST, true);
            m.put(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, 0);
            m.put(FlagshipPrefs.RENDERER_FORCE_RECORDING, false);
        } else {
            // Balanced (default)
            m.put(FlagshipPrefs.RENDERER_PRESET, FlagshipPrefs.PRESET_BALANCED);
            m.put(FlagshipPrefs.RENDERER_BLUR_RADIUS_SCALE, FlagshipPrefs.DEF_BLUR_RADIUS_SCALE);
            m.put(FlagshipPrefs.RENDERER_MAX_RADIUS_PX, FlagshipPrefs.DEF_MAX_RADIUS_PX);
            m.put(FlagshipPrefs.RENDERER_RENDER_SCALE, FlagshipPrefs.DEF_RENDER_SCALE);
            m.put(FlagshipPrefs.RENDERER_FPS_LIMIT, FlagshipPrefs.DEF_FPS_LIMIT);
            m.put(FlagshipPrefs.RENDERER_QUALITY_LEVEL, FlagshipPrefs.DEF_QUALITY_LEVEL);
            m.put(FlagshipPrefs.RENDERER_MATERIAL_ALPHA_CAP, FlagshipPrefs.DEF_MATERIAL_ALPHA_CAP);
            m.put(FlagshipPrefs.RENDERER_DARKEN_CAP, FlagshipPrefs.DEF_DARKEN_CAP);
            m.put(FlagshipPrefs.RENDERER_GLASS_INTENSITY, FlagshipPrefs.DEF_GLASS_INTENSITY);
            m.put(FlagshipPrefs.RENDERER_RIM_INTENSITY, FlagshipPrefs.DEF_RIM_INTENSITY);
            m.put(FlagshipPrefs.RENDERER_LAUNCHER_CAP_PX, FlagshipPrefs.DEF_LAUNCHER_CAP_PX);
            m.put(FlagshipPrefs.RENDERER_SYSTEMUI_CAP_PX, FlagshipPrefs.DEF_SYSTEMUI_CAP_PX);
            m.put(FlagshipPrefs.RENDERER_HEADSUP_RADIUS_PX, FlagshipPrefs.DEF_HEADSUP_RADIUS_PX);
            m.put(FlagshipPrefs.RENDERER_SHORTCUT_BLUR_SIGMA, FlagshipPrefs.DEF_SHORTCUT_BLUR_SIGMA);
            m.put(FlagshipPrefs.RENDERER_DELTA_EPSILON, FlagshipPrefs.DEF_DELTA_EPSILON);
            m.put(FlagshipPrefs.RENDERER_STATIC_BLUR, FlagshipPrefs.DEF_STATIC_BLUR);
            m.put(FlagshipPrefs.RENDERER_BLUR_NOISE, FlagshipPrefs.DEF_BLUR_NOISE);
            m.put(FlagshipPrefs.RENDERER_GPU_BLUR, FlagshipPrefs.DEF_GPU_BLUR);
            m.put(FlagshipPrefs.RENDERER_EXPENSIVE_GUARD, FlagshipPrefs.DEF_EXPENSIVE_GUARD);
            m.put(FlagshipPrefs.RENDERER_FALLBACK_COLOR, FlagshipPrefs.DEF_FALLBACK_COLOR);
            m.put(FlagshipPrefs.RENDERER_SHADER_BOOST, FlagshipPrefs.DEF_SHADER_BOOST);
            m.put(FlagshipPrefs.RENDERER_TUNE_SYSTEMUI, FlagshipPrefs.DEF_TUNE_SYSTEMUI);
            m.put(FlagshipPrefs.RENDERER_OPT_ALGORITHM, FlagshipPrefs.DEF_OPT_ALGORITHM);
            m.put(FlagshipPrefs.RENDERER_DELTA_SKIP, FlagshipPrefs.DEF_DELTA_SKIP);
            m.put(FlagshipPrefs.RENDERER_BLUR_LEVEL_MODE, FlagshipPrefs.DEF_BLUR_LEVEL_MODE);
            m.put(FlagshipPrefs.RENDERER_OPT_KAWASE, FlagshipPrefs.DEF_OPT_KAWASE);
            m.put(FlagshipPrefs.RENDERER_DUAL_KAWASE, FlagshipPrefs.DEF_DUAL_KAWASE);
            m.put(FlagshipPrefs.RENDERER_HWUI_BLUR_OPT, FlagshipPrefs.DEF_HWUI_BLUR_OPT);
            m.put(FlagshipPrefs.RENDERER_DRAW_ON_UNDERLAY, FlagshipPrefs.DEF_DRAW_ON_UNDERLAY);
            m.put(FlagshipPrefs.RENDERER_SF_BLUR_CACHE, FlagshipPrefs.DEF_SF_BLUR_CACHE);
            m.put(FlagshipPrefs.RENDERER_WIN_BLUR_EXT, FlagshipPrefs.DEF_WIN_BLUR_EXT);
            m.put(FlagshipPrefs.RENDERER_GPU_FREQ_BOOST, FlagshipPrefs.DEF_GPU_FREQ_BOOST);
            m.put(FlagshipPrefs.RENDERER_LR_FRAME_RATE_LEVEL, FlagshipPrefs.DEF_LR_FRAME_RATE_LEVEL);
            m.put(FlagshipPrefs.RENDERER_FORCE_RECORDING, FlagshipPrefs.DEF_FORCE_RECORDING);
        }
        m.put(FlagshipPrefs.RENDERER_TARGET_VIEW, true);
        m.put(FlagshipPrefs.RENDERER_TARGET_RENDERNODE, true);
        m.put(FlagshipPrefs.RENDERER_TARGET_SURFACECONTROL, true);
        m.put(FlagshipPrefs.RENDERER_TARGET_WINDOW, true);
        m.put(FlagshipPrefs.RENDERER_TARGET_RENDEREFFECT, true);
        m.put(FlagshipPrefs.RENDERER_TARGET_IVIVOBLUR, true);
        return m;
    }

    // ---- Value Tuning Math ----

    private static int getScopeCapPx(String scope) {
        int globalMax = getMaxRadiusPx();
        if (SCOPE_LAUNCHER.equals(scope)) return Math.min(globalMax, getLauncherCapPx());
        if (SCOPE_SYSTEMUI.equals(scope)) return Math.min(globalMax, getSystemUiCapPx());
        if (SCOPE_HEADSUP.equals(scope)) return Math.min(globalMax, getHeadsUpBlurRadiusPx());
        return globalMax;
    }

    public static float tuneRadiusFloat(float rawRadius, String scope) {
        if (Float.isNaN(rawRadius) || Float.isInfinite(rawRadius) || rawRadius <= 0f) return rawRadius;
        int cap = getScopeCapPx(scope);
        float scale = getBlurRadiusScale();
        if (cap <= 0 || scale <= 0.005f) return 0f;
        float out = Math.min((float) cap, rawRadius * scale);
        return out < 0.1f ? 0f : out;
    }

    public static int tuneRadiusInt(int rawRadius, String scope) {
        // Guard against packed colors, IDs, flags, or invalid negative values
        if (rawRadius <= 0 || rawRadius >= 1000) return rawRadius;
        int cap = getScopeCapPx(scope);
        float scale = getBlurRadiusScale();
        if (cap <= 0 || scale <= 0.005f) return 0;
        int out = Math.min(cap, Math.round(rawRadius * scale));
        return Math.max(0, out);
    }

    public static float tuneRenderScale(float rawScale) {
        if (Float.isNaN(rawScale) || rawScale <= 0f || rawScale > 1.0f) return rawScale;
        return Math.min(rawScale, getRenderScale());
    }

    public static float tuneMaterialAlpha(float rawAlpha) {
        if (Float.isNaN(rawAlpha) || rawAlpha <= 0f || rawAlpha > 1.0f) return rawAlpha;
        return Math.min(rawAlpha, getMaterialAlphaCap());
    }

    public static float tuneDarkenPercent(float rawDarken) {
        if (Float.isNaN(rawDarken) || rawDarken <= 0f || rawDarken > 1.0f) return rawDarken;
        return Math.min(rawDarken, getDarkenCap());
    }

    public static int tuneIterations(int rawIter) {
        if (rawIter <= 0 || rawIter > 32) return rawIter;
        int q = getQualityLevel();
        int maxIter = q == 0 ? 1 : (q == 1 ? 2 : (q == 2 ? 3 : (q == 3 ? 4 : rawIter)));
        return Math.min(rawIter, maxIter);
    }

    public static int tuneRefreshRate(int rawHz) {
        int limit = getFpsLimit();
        if (limit <= 0 || rawHz <= 0 || rawHz > 240) return rawHz;
        return Math.min(rawHz, limit);
    }

    public static int tuneIntervalMs(int rawMs) {
        int limit = getFpsLimit();
        if (limit <= 0 || rawMs < 0 || rawMs > 2000) return rawMs;
        int minMs = Math.max(8, Math.round(1000f / limit));
        return Math.max(rawMs, minMs);
    }

    // ---- Smart Param Object Tuning (Never clobbers pointers, colors, corners, or dimensions) ----

    private static int classifyFieldName(String name) {
        if (name == null) return MODE_SKIP;
        String low = name.toLowerCase(Locale.ROOT);
        if (low.contains("ptr") || low.contains("native") || low.contains("handle")
                || low.contains("color") || low.contains("argb") || low.contains("flag")
                || low.contains("type") || low.contains("mode") || low.contains("corner")
                || low.contains("version") || low.contains("width") || low.contains("height")
                || low.contains("left") || low.contains("top") || low.contains("right")
                || low.contains("bottom") || low.contains("padding") || low.contains("margin")
                || low.contains("hash") || low.contains("index") || low.contains("offset")
                || low.contains("gravity") || low.contains("order") || low.contains("code")
                || low.contains("enum") || low.equals("id") || low.endsWith("id") || low.contains("_id")
                || low.contains("bounds") || low.contains("rect") || low.contains("matrix")) {
            return MODE_SKIP;
        }
        if (low.contains("noise") || low.contains("dither")) return MODE_NOISE;
        if (low.contains("darken") || low.contains("gray") || low.contains("maskopacity") || low.contains("dim")) return MODE_DARKEN;
        if (low.contains("scale") || low.contains("downsample") || low.contains("subsample") || low.contains("blurratio") || low.contains("samplesize")) return MODE_SCALE;
        if (low.contains("radius") || low.contains("sigma") || low.contains("blursize")) return MODE_RADIUS;
        if (low.contains("iter") || low.contains("pass") || low.contains("step")) return MODE_ITERATIONS;
        if (low.contains("fps") || low.contains("freq") || low.contains("refreshrate") || low.contains("interval")) return MODE_FPS;
        if (low.contains("alpha") || low.contains("opacity") || low.contains("strength") || low.contains("intensity")) return MODE_ALPHA;
        return MODE_SKIP;
    }

    private static FieldInfo[] getClassifiedFields(Class<?> cls) {
        FieldInfo[] cached = PARAM_FIELD_CACHE.get(cls);
        if (cached != null) return cached;

        List<FieldInfo> list = new ArrayList<>();
        String clsName = cls.getName();
        boolean isObfuscatedVBlurParam = clsName.equals("uf.gdf");

        Class<?> c = cls;
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                try {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> t = f.getType();
                    if (t != float.class && t != int.class && t != boolean.class) continue;
                    int mode = classifyFieldName(f.getName());
                    if (mode == MODE_SKIP && isObfuscatedVBlurParam && t == float.class) {
                        // Safe float-only inspection for R8-obfuscated uf.gdf blur params (never touches ints/booleans/longs)
                        mode = MODE_RADIUS;
                    }
                    if (mode != MODE_SKIP) {
                        f.setAccessible(true);
                        list.add(new FieldInfo(f, mode, t));
                    }
                } catch (Throwable ignored) {}
            }
            c = c.getSuperclass();
        }
        FieldInfo[] arr = list.toArray(new FieldInfo[0]);
        PARAM_FIELD_CACHE.put(cls, arr);
        if (arr.length > 0) {
            recordGate("Params", cls.getSimpleName() + ".fields(" + arr.length + ")", "smart");
        }
        return arr;
    }

    public static boolean tuneParamsObject(Object paramsObj, String scope) {
        if (paramsObj == null || paramsObj instanceof Number || paramsObj instanceof String
                || paramsObj instanceof Boolean || paramsObj instanceof Character) {
            return false;
        }
        Class<?> cls = paramsObj.getClass();
        String cn = cls.getName();
        if (cn.startsWith("java.") || cn.startsWith("android.graphics.Rect")
                || cn.startsWith("android.graphics.Matrix") || cn.startsWith("android.graphics.Paint")) {
            return false;
        }
        boolean isBlurParam = cn.equals("uf.gdf") || cn.contains("BlurParam")
                || cn.contains("VBlurParam") || cn.contains("BlurGeometry")
                || cn.contains("BlurSetting") || cn.contains("MaterialParam");
        if (!isBlurParam) return false;

        boolean changed = false;
        boolean targetOn = isTargetEnabled(TARGET_IVIVOBLUR);
        FieldInfo[] fields = getClassifiedFields(cls);
        for (FieldInfo fi : fields) {
            try {
                if (fi.isBool && fi.mode == MODE_NOISE) {
                    boolean raw = fi.field.getBoolean(paramsObj);
                    boolean next = targetOn && isBlurNoiseEnabled() && raw;
                    if (next != raw) {
                        fi.field.setBoolean(paramsObj, next);
                        changed = true;
                    }
                } else if (fi.isFloat) {
                    float raw = fi.field.getFloat(paramsObj);
                    float next = raw;
                    if (!targetOn && (fi.mode == MODE_RADIUS || fi.mode == MODE_ALPHA)) {
                        next = 0f;
                    } else if (fi.mode == MODE_RADIUS) {
                        // In obfuscated uf.gdf, values <= 1.0 are alpha/scale, > 1.0 are radius px
                        if (cn.equals("uf.gdf") && raw > 0f && raw <= 1.0f) {
                            next = tuneMaterialAlpha(raw);
                        } else if (raw > 0f && raw <= 400f) {
                            next = tuneRadiusFloat(raw, scope);
                        }
                    } else if (fi.mode == MODE_SCALE) {
                        next = tuneRenderScale(raw);
                    } else if (fi.mode == MODE_DARKEN) {
                        next = tuneDarkenPercent(raw);
                    } else if (fi.mode == MODE_ALPHA) {
                        next = tuneMaterialAlpha(raw);
                    }
                    if (Math.abs(next - raw) > 0.0001f) {
                        fi.field.setFloat(paramsObj, next);
                        changed = true;
                    }
                } else if (fi.isInt) {
                    int raw = fi.field.getInt(paramsObj);
                    int next = raw;
                    if (!targetOn && fi.mode == MODE_RADIUS) {
                        next = 0;
                    } else if (fi.mode == MODE_RADIUS) {
                        next = tuneRadiusInt(raw, scope);
                    } else if (fi.mode == MODE_ITERATIONS) {
                        next = tuneIterations(raw);
                    } else if (fi.mode == MODE_FPS) {
                        next = fi.field.getName().toLowerCase(Locale.ROOT).contains("interval")
                                ? tuneIntervalMs(raw) : tuneRefreshRate(raw);
                    }
                    if (next != raw) {
                        fi.field.setInt(paramsObj, next);
                        changed = true;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (changed) {
            recordHit("Params", cls.getSimpleName() + ".fields(" + fields.length + ")", "tuned", "ok");
        }
        return changed;
    }

    // ---- Native Blur Funnel & Dynamic Gate Discovery ----

    private static int classifyMethodMode(String methodName) {
        if (methodName == null) return MODE_SKIP;
        String low = methodName.toLowerCase(Locale.ROOT);
        // Check fallback color BEFORE generic color skip
        if (low.contains("fallbackcolor") || low.contains("drawfallback")) return MODE_FALLBACK;
        if (low.contains("noise") || low.contains("dither")) return MODE_NOISE;
        if (low.contains("corner") || low.contains("color") || low.contains("outline")
                || low.contains("region") || low.contains("bound") || low.contains("visible")
                || low.contains("listener") || low.contains("callback") || low.contains("matrix")
                || low.contains("clip") || low.contains("shadow") || low.startsWith("is")
                || low.startsWith("has") || low.startsWith("check")) {
            return MODE_SKIP;
        }
        if (low.contains("darken") || low.contains("grayratio") || low.contains("fallbackmaskopacity")) return MODE_DARKEN;
        // NOTE: Do NOT classify plain setBlurScale/nSetBlurScale here — on Vivo OriginOS BlurGeometry.mScale is visual zoom!
        if (low.contains("backgroundscale") || low.contains("downsample")
                || low.contains("subsample") || low.contains("blurratio") || low.contains("samplesize")) return MODE_SCALE;
        // MUST check iterationlevel BEFORE generic iteration so nSetBlurIterationLevel uses mBlurLevel bitmask (0/8/12)
        if (low.contains("iterationlevel")) return MODE_BLUR_LEVEL;
        if (low.contains("iteration") || low.contains("passcount") || low.contains("blurpass")) return MODE_ITERATIONS;
        if (low.contains("refreshrate") || low.contains("updatefreq") || low.contains("blurfps")
                || low.contains("maxfps") || low.contains("blurmaxfps") || low.contains("recordingframerate")
                || low.contains("blurinterval")) return MODE_FPS;
        if (low.contains("bluralpha") || low.contains("crossfadealpha") || low.contains("blurbgalpha")
                || low.contains("materialalpha") || low.contains("alphaandmaterialalpha")) return MODE_ALPHA;
        if (low.contains("blurparam") || low.contains("blurgeometry")) return MODE_PARAMS;
        if (low.contains("blurradius") || low.contains("blurbehind") || low.contains("wallpaperblur")
                || low.contains("blureffectcustomized")) return MODE_RADIUS;
        return MODE_SKIP;
    }

    private static boolean isScopeActive(String scope) {
        if (!FlagshipPrefs.isEnabled(FlagshipPrefs.BASE_MASTER, true)) return false;
        if (SCOPE_SYSTEMUI.equals(scope) && !shouldTuneSystemUi()) return false;
        return true;
    }

    private static String modeLabel(int mode) {
        switch (mode) {
            case MODE_RADIUS: return "radius";
            case MODE_SCALE: return "scale";
            case MODE_DARKEN: return "darken";
            case MODE_ALPHA: return "alpha";
            case MODE_ITERATIONS: return "iterations";
            case MODE_BLUR_LEVEL: return "blurLevel";
            case MODE_NOISE: return "noise";
            case MODE_FPS: return "fps";
            case MODE_FALLBACK: return "fallback";
            case MODE_PARAMS: return "params";
            default: return "skip";
        }
    }

    private static boolean shouldSuppressDelta(Object thisObj, Object[] args, Method method, float tunedVal) {
        if (!isDeltaSkipEnabled()) return false;
        float eps = getDeltaEpsilon();
        if (eps <= 0.01f) return false;
        if (tunedVal <= 0.05f) {
            // Never suppress disabling blur — update cache and allow through
            long key = makeDeltaKey(thisObj, args, method);
            LAST_RADIUS_BY_KEY.put(key, 0f);
            return false;
        }
        long key = makeDeltaKey(thisObj, args, method);
        Float prev = LAST_RADIUS_BY_KEY.get(key);
        if (prev != null && prev > 0.05f && Math.abs(prev - tunedVal) < eps) {
            return true;
        }
        LAST_RADIUS_BY_KEY.put(key, tunedVal);
        return false;
    }

    private static long makeDeltaKey(Object thisObj, Object[] args, Method method) {
        long objPart;
        if (thisObj != null) {
            objPart = System.identityHashCode(thisObj);
        } else if (args != null && args.length > 0 && args[0] instanceof Long) {
            objPart = (Long) args[0];
        } else {
            objPart = 0L;
        }
        return (objPart * 31L) ^ System.identityHashCode(method);
    }

    private static void hookMethodWithMode(
            final String layer,
            final Class<?> cls,
            final Method m,
            final int mode,
            final String targetKey,
            final String scope
    ) {
        if (m == null || mode == MODE_SKIP || m.isSynthetic() || m.isBridge()) return;
        if (!HOOKED_MEMBERS.add(m)) return;

        final String gateName = cls.getSimpleName() + "." + m.getName();
        final String modeStr = modeLabel(mode);
        recordGate(layer, gateName, modeStr);

        final boolean isVoid = (m.getReturnType() == void.class);
        final boolean isBoolGetter = (m.getReturnType() == boolean.class && m.getParameterCount() == 0);
        final boolean isIntGetter = (m.getReturnType() == int.class && m.getParameterCount() == 0);
        final boolean isFloatGetter = (m.getReturnType() == float.class && m.getParameterCount() == 0);
        final boolean isInterval = m.getName().toLowerCase(Locale.ROOT).contains("interval");

        try {
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!isScopeActive(scope)) return;
                    if (isBoolGetter && mode == MODE_NOISE) {
                        if (!isBlurNoiseEnabled() || !isTargetEnabled(targetKey)) {
                            param.setResult(false);
                            recordHit(layer, gateName, "raw", "false");
                        }
                        return;
                    }
                    if (param.args == null || param.args.length == 0) return;

                    // Special case: RenderNode.nSetBlurNoiseBitmapHandle(long renderNodePtr, long noiseHandle)
                    if (mode == MODE_NOISE && "nSetBlurNoiseBitmapHandle".equals(m.getName())
                            && param.args.length == 2 && param.args[1] instanceof Long) {
                        long handle = (Long) param.args[1];
                        if (!isBlurNoiseEnabled() && handle != 0L) {
                            param.args[1] = 0L;
                            recordHit(layer, gateName, "handle", "0");
                        }
                        return;
                    }

                    boolean targetOn = isTargetEnabled(targetKey);
                    boolean changed = false;
                    String rawStr = null;
                    String tunedStr = null;
                    float singleTunedRadius = -1f;
                    int radiusArgCount = 0;

                    for (int i = 0; i < param.args.length; i++) {
                        Object a = param.args[i];
                        if (a == null || a instanceof Long) continue; // NEVER touch native C++ pointers

                        if (a instanceof Boolean) {
                            if (mode == MODE_NOISE) {
                                boolean rv = (Boolean) a;
                                boolean nv = targetOn && isBlurNoiseEnabled() && rv;
                                if (nv != rv) {
                                    param.args[i] = nv;
                                    changed = true;
                                    rawStr = String.valueOf(rv);
                                    tunedStr = String.valueOf(nv);
                                }
                            } else if (mode == MODE_FALLBACK) {
                                boolean rv = (Boolean) a;
                                boolean nv = isFallbackColorEnabled();
                                if (nv != rv) {
                                    param.args[i] = nv;
                                    changed = true;
                                    rawStr = String.valueOf(rv);
                                    tunedStr = String.valueOf(nv);
                                }
                            }
                        } else if (a instanceof Float) {
                            float rv = (Float) a;
                            float nv = rv;
                            if (mode == MODE_RADIUS) {
                                nv = targetOn ? tuneRadiusFloat(rv, scope) : 0f;
                                singleTunedRadius = nv;
                                radiusArgCount++;
                            } else if (mode == MODE_SCALE) {
                                nv = tuneRenderScale(rv);
                            } else if (mode == MODE_DARKEN) {
                                nv = tuneDarkenPercent(rv);
                            } else if (mode == MODE_ALPHA) {
                                nv = targetOn ? tuneMaterialAlpha(rv) : 0f;
                            }
                            if (Math.abs(nv - rv) > 0.001f) {
                                param.args[i] = nv;
                                changed = true;
                                rawStr = formatFloat(rv);
                                tunedStr = formatFloat(nv);
                            }
                        } else if (a instanceof Integer) {
                            int rv = (Integer) a;
                            int nv = rv;
                            if (mode == MODE_RADIUS) {
                                if (rv >= 0 && rv < 1000) {
                                    nv = targetOn ? tuneRadiusInt(rv, scope) : 0;
                                    singleTunedRadius = nv;
                                    radiusArgCount++;
                                }
                            } else if (mode == MODE_BLUR_LEVEL) {
                                int levelMode = getBlurLevelMode();
                                if (levelMode >= 0) {
                                    nv = mapBlurLevelBitmask(rv, levelMode);
                                }
                            } else if (mode == MODE_ITERATIONS) {
                                nv = tuneIterations(rv);
                            } else if (mode == MODE_FPS) {
                                nv = isInterval ? tuneIntervalMs(rv) : tuneRefreshRate(rv);
                            } else if (mode == MODE_DARKEN) {
                                if (rv > 0 && rv <= 100) {
                                    nv = Math.round(rv * getDarkenCap());
                                }
                            }
                            if (nv != rv) {
                                param.args[i] = nv;
                                changed = true;
                                rawStr = String.valueOf(rv);
                                tunedStr = String.valueOf(nv);
                            }
                        } else if (mode == MODE_PARAMS || mode == MODE_RADIUS) {
                            if (tuneParamsObject(a, scope)) {
                                changed = true;
                                rawStr = "obj";
                                tunedStr = "tuned";
                            }
                        }
                    }

                    // Delta suppression only for pure single-radius void setters
                    if (isVoid && mode == MODE_RADIUS && radiusArgCount == 1 && singleTunedRadius >= 0f) {
                        if (shouldSuppressDelta(param.thisObject, param.args, m, singleTunedRadius)) {
                            recordSkipped(layer, gateName);
                            param.setResult(null);
                            return;
                        }
                    }

                    if (changed) {
                        recordHit(layer, gateName, rawStr != null ? rawStr : "-", tunedStr != null ? tunedStr : "-");
                        if (LOGGED_HIT_COUNT.getAndIncrement() < 24) {
                            XposedBridge.log(TAG + ": tuned " + gateName + " [" + modeStr + "] "
                                    + rawStr + " -> " + tunedStr);
                        }
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!isScopeActive(scope)) return;
                    Object res = param.getResult();
                    if (res == null) return;
                    boolean targetOn = isTargetEnabled(targetKey);

                    if (isFloatGetter && res instanceof Float) {
                        float rv = (Float) res;
                        float nv = rv;
                        if (mode == MODE_RADIUS) nv = targetOn ? tuneRadiusFloat(rv, scope) : 0f;
                        else if (mode == MODE_SCALE) nv = tuneRenderScale(rv);
                        else if (mode == MODE_DARKEN) nv = tuneDarkenPercent(rv);
                        else if (mode == MODE_ALPHA) nv = targetOn ? tuneMaterialAlpha(rv) : 0f;
                        if (Math.abs(nv - rv) > 0.001f) {
                            param.setResult(nv);
                            recordHit(layer, gateName, formatFloat(rv), formatFloat(nv));
                        }
                    } else if (isIntGetter && res instanceof Integer) {
                        int rv = (Integer) res;
                        int nv = rv;
                        if (mode == MODE_RADIUS && rv > 0 && rv < 1000) nv = targetOn ? tuneRadiusInt(rv, scope) : 0;
                        else if (mode == MODE_BLUR_LEVEL) {
                            int levelMode = getBlurLevelMode();
                            if (levelMode >= 0) nv = mapBlurLevelBitmask(rv, levelMode);
                        } else if (mode == MODE_ITERATIONS) nv = tuneIterations(rv);
                        else if (mode == MODE_FPS) nv = isInterval ? tuneIntervalMs(rv) : tuneRefreshRate(rv);
                        if (nv != rv) {
                            param.setResult(nv);
                            recordHit(layer, gateName, String.valueOf(rv), String.valueOf(nv));
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    public static void installRenderEffectHook(final String layer, final String scope) {
        try {
            Class<?> reCls = XposedHelpers.findClassIfExists("android.graphics.RenderEffect", null);
            if (reCls == null) return;
            for (Method m : reCls.getDeclaredMethods()) {
                if (!"createBlurEffect".equals(m.getName())) continue;
                if (!HOOKED_MEMBERS.add(m)) continue;
                final String gateName = "RenderEffect.createBlurEffect";
                recordGate(layer, gateName, "radius");
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isScopeActive(scope)) return;
                        if (param.args == null || param.args.length < 2) return;
                        if (!(param.args[0] instanceof Float) || !(param.args[1] instanceof Float)) return;
                        float rx = (Float) param.args[0];
                        float ry = (Float) param.args[1];
                        if (!isTargetEnabled(TARGET_RENDEREFFECT)) {
                            // Returning null avoids creating a blur RenderEffect GPU pass completely.
                            recordHit(layer, gateName, formatFloat(rx), "OFF(null)");
                            param.setResult(null);
                            return;
                        }
                        float tx = tuneRadiusFloat(rx, scope);
                        float ty = tuneRadiusFloat(ry, scope);
                        if (tx <= 0.05f && ty <= 0.05f) {
                            recordHit(layer, gateName, formatFloat(rx), "0(null)");
                            param.setResult(null);
                            return;
                        }
                        if (Math.abs(tx - rx) > 0.01f || Math.abs(ty - ry) > 0.01f) {
                            param.args[0] = Math.max(0.5f, tx);
                            param.args[1] = Math.max(0.5f, ty);
                            recordHit(layer, gateName, formatFloat(rx), formatFloat((Float) param.args[0]));
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    public static void installNativeBlurFunnel(ClassLoader cl, String label, String scope) {
        String layer = SCOPE_LAUNCHER.equals(scope) ? "LauncherJNI" : "SysUiJNI";

        // 1. Core Android & Vivo native blur classes
        String[][] classTargets = new String[][]{
                {"android.view.View", TARGET_VIEW},
                {"android.graphics.RenderNode", TARGET_RENDERNODE},
                {"android.view.SurfaceControl$Transaction", TARGET_SURFACECONTROL},
                {"android.view.Window", TARGET_WINDOW},
                {"android.view.VivoViewImpl", TARGET_VIEW},
                {"android.view.blur.IVivoBlurRender", TARGET_IVIVOBLUR},
                {"android.view.blur.VivoBlurRender", TARGET_IVIVOBLUR},
                {"android.view.blur.BlurRenderSettings", TARGET_IVIVOBLUR},
                {"android.view.blur.BlurRenderParam", TARGET_IVIVOBLUR},
                {"android.view.blur.BlurParams", TARGET_IVIVOBLUR},
                {"android.view.blur.VivoBlurParams", TARGET_IVIVOBLUR},
                {"com.vivo.blur.VivoBlurView", TARGET_IVIVOBLUR},
                {"com.vivo.blur.VivoNativeBlurView", TARGET_IVIVOBLUR},
                {"com.vivo.blur.VivoMaterialBlurDelegator", TARGET_IVIVOBLUR},
                {"com.vivo.blur.VivoBackgroundBlurDrawable", TARGET_IVIVOBLUR},
                {"com.android.internal.graphics.drawable.BackgroundBlurDrawable", TARGET_IVIVOBLUR}
        };

        for (String[] pair : classTargets) {
            Class<?> cls = XposedHelpers.findClassIfExists(pair[0], cl);
            if (cls == null && cl != null) {
                cls = XposedHelpers.findClassIfExists(pair[0], null);
            }
            if (cls == null) continue;
            scanAndHookClass(layer, cls, pair[1], scope);
        }

        // 2. Exact V2336 / OriginOS 6 framework gates (LayerRecorder FPS, mBlurLevel, Kawase, GPU boost, BBD)
        installVivoFrameworkGates(cl, layer, scope);

        // 3. RenderEffect.createBlurEffect
        installRenderEffectHook(layer, scope);

        // 4. Explicit Window safeguard
        scanAndHookClass(layer, Window.class, TARGET_WINDOW, scope);

        // 5. Keep RenderEffect class loaded cleanly reference
        if (RenderEffect.class != null) {
            flushGateReport(false);
        }

        XposedBridge.log(TAG + ": native blur funnel active for " + label + " (scope=" + scope
                + ", gates=" + GATE_STATS.size() + ")");
    }

    private static int mapBlurLevelBitmask(int cur, int mode) {
        if (mode < 0) return cur; // -1 = Stock
        // Keep bit 1 untouched if already set (special mode flag)
        if ((cur & 2) != 0) return cur;
        if (mode == 8) return (cur & ~5) | 8;    // 0.10x mosaic (fastest)
        if (mode == 0) return (cur & ~13);       // 0.125x 1-pass Kawase
        if (mode == 12) return (cur & ~1) | 12;  // 0.50x/0.25x High-Res Gaussian
        return mode;
    }

    private static void tuneBlurGeometryFields(Object geo, String scope) {
        if (geo == null) return;
        // NOTE: NEVER touch mScale on BlurGeometry — on Vivo OriginOS it is a visual zoom transform!
        try {
            Field fOpt = XposedHelpers.findFieldIfExists(geo.getClass(), "mOptimizedKawaseBlurEnabled");
            if (fOpt != null) {
                fOpt.setAccessible(true);
                fOpt.setBoolean(geo, isOptKawaseEnabled());
            }
        } catch (Throwable ignored) {}
        try {
            int levelMode = getBlurLevelMode();
            if (levelMode >= 0) {
                Field fLvl = XposedHelpers.findFieldIfExists(geo.getClass(), "mBlurLevel");
                if (fLvl != null) {
                    fLvl.setAccessible(true);
                    int cur = fLvl.getInt(geo);
                    int next = mapBlurLevelBitmask(cur, levelMode);
                    if (next != cur) {
                        fLvl.setInt(geo, next);
                    }
                }
            }
        } catch (Throwable ignored) {}
        try {
            Field fUnderlay = XposedHelpers.findFieldIfExists(geo.getClass(), "mDrawEffectOnUnderLay");
            if (fUnderlay != null) {
                fUnderlay.setAccessible(true);
                boolean target = isDrawOnUnderlayEnabled();
                if (fUnderlay.getBoolean(geo) != target) {
                    fUnderlay.setBoolean(geo, target);
                }
            }
        } catch (Throwable ignored) {}
        try {
            Field fRad = XposedHelpers.findFieldIfExists(geo.getClass(), "mBlurRadius");
            if (fRad != null && fRad.getType() == float.class) {
                fRad.setAccessible(true);
                float raw = fRad.getFloat(geo);
                float tuned;
                if (!isTargetEnabled(TARGET_IVIVOBLUR) || getMaxRadiusPx() <= 0) {
                    tuned = 0f;
                } else if (raw > 0f && raw <= 1.0f) {
                    // BlurMaterial.resolveBlurGeometryByStyle sets mBlurRadius as a normalized 0..1 ratio (e.g. 0.4, 0.9)
                    float scale = getBlurRadiusScale();
                    tuned = scale <= 0.005f ? 0f : clamp(raw * scale, 0f, 1f);
                } else {
                    tuned = tuneRadiusFloat(raw, scope);
                }
                if (Math.abs(tuned - raw) > 0.005f) {
                    fRad.setFloat(geo, tuned);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static Class<?> findAnyClass(String name, ClassLoader cl) {
        Class<?> c = XposedHelpers.findClassIfExists(name, cl);
        if (c == null && cl != null) {
            c = XposedHelpers.findClassIfExists(name, null);
        }
        return c;
    }

    public static void installVivoFrameworkGates(final ClassLoader cl, final String layer, final String scope) {
        // A. android.view.blur.VivoBlurRender (verified in vivo-framework.jar)
        Class<?> vbr = findAnyClass("android.view.blur.VivoBlurRender", cl);
        if (vbr != null) {
            // 1. chooseBlurIteration(View, int) -> mBlurLevel selector
            try {
                Method mChoose = vbr.getDeclaredMethod("chooseBlurIteration", android.view.View.class, int.class);
                if (HOOKED_MEMBERS.add(mChoose)) {
                    recordGate(layer, "VivoBlurRender.chooseBlurIteration", "level");
                    XposedBridge.hookMethod(mChoose, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            int mode = getBlurLevelMode();
                            if (mode >= 0 && param.args != null && param.args.length >= 2 && param.args[1] instanceof Integer) {
                                int cur = (Integer) param.args[1];
                                int next = mapBlurLevelBitmask(cur, mode);
                                if (next != cur) {
                                    param.args[1] = next;
                                    recordHit(layer, "VivoBlurRender.chooseBlurIteration", String.valueOf(cur), String.valueOf(next));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 2. setGlobalRecordingFrameRate(int) -> hard LayerRecorder FPS cap
            try {
                Method mFps = vbr.getDeclaredMethod("setGlobalRecordingFrameRate", int.class);
                if (HOOKED_MEMBERS.add(mFps)) {
                    recordGate(layer, "VivoBlurRender.setGlobalRecordingFrameRate", "fps");
                    XposedBridge.hookMethod(mFps, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            int limit = getFpsLimit();
                            if (limit > 0 && param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                                int cur = (Integer) param.args[0];
                                if (cur <= 0 || cur > limit) {
                                    param.args[0] = limit;
                                    recordHit(layer, "VivoBlurRender.setGlobalRecordingFrameRate", String.valueOf(cur), String.valueOf(limit));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 3. setGlobalRecordingFrameRateLevel(int) -> 0=unlimited, 1..3=throttled
            try {
                Method mLvl = vbr.getDeclaredMethod("setGlobalRecordingFrameRateLevel", int.class);
                if (HOOKED_MEMBERS.add(mLvl)) {
                    recordGate(layer, "VivoBlurRender.setGlobalRecordingFrameRateLevel", "fpsLvl");
                    XposedBridge.hookMethod(mLvl, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            int pref = getLrFrameRateLevel();
                            if (pref >= 0 && param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                                int cur = (Integer) param.args[0];
                                if (cur != pref) {
                                    param.args[0] = pref;
                                    recordHit(layer, "VivoBlurRender.setGlobalRecordingFrameRateLevel", String.valueOf(cur), String.valueOf(pref));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 4. setMaxBlurFps(View, int)
            try {
                Method mMax = vbr.getDeclaredMethod("setMaxBlurFps", android.view.View.class, int.class);
                if (HOOKED_MEMBERS.add(mMax)) {
                    recordGate(layer, "VivoBlurRender.setMaxBlurFps", "fps");
                    XposedBridge.hookMethod(mMax, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            int limit = getFpsLimit();
                            if (limit > 0 && param.args != null && param.args.length >= 2 && param.args[1] instanceof Integer) {
                                int cur = (Integer) param.args[1];
                                if (cur <= 0 || cur > limit) {
                                    param.args[1] = limit;
                                    recordHit(layer, "VivoBlurRender.setMaxBlurFps", String.valueOf(cur), String.valueOf(limit));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 5. setForceRecording(boolean)
            try {
                Method mForce = vbr.getDeclaredMethod("setForceRecording", boolean.class);
                if (HOOKED_MEMBERS.add(mForce)) {
                    recordGate(layer, "VivoBlurRender.setForceRecording", "bool");
                    XposedBridge.hookMethod(mForce, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (!isForceRecordingEnabled() && param.args != null && param.args.length >= 1
                                    && Boolean.TRUE.equals(param.args[0])) {
                                param.args[0] = Boolean.FALSE;
                                recordHit(layer, "VivoBlurRender.setForceRecording", "true", "false");
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 6. setBlurDrawOnHwUnderlay(View, boolean)
            try {
                Method mUl = vbr.getDeclaredMethod("setBlurDrawOnHwUnderlay", android.view.View.class, boolean.class);
                if (HOOKED_MEMBERS.add(mUl)) {
                    recordGate(layer, "VivoBlurRender.setBlurDrawOnHwUnderlay", "bool");
                    XposedBridge.hookMethod(mUl, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (param.args != null && param.args.length >= 2 && param.args[1] instanceof Boolean) {
                                boolean cur = (Boolean) param.args[1];
                                boolean next = isDrawOnUnderlayEnabled();
                                if (cur != next) {
                                    param.args[1] = next;
                                    recordHit(layer, "VivoBlurRender.setBlurDrawOnHwUnderlay", String.valueOf(cur), String.valueOf(next));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 7. setSuppressedBlurGpuFreq(boolean, int) -> respect GPU freq boost toggle
            try {
                Method mSup = vbr.getDeclaredMethod("setSuppressedBlurGpuFreq", boolean.class, int.class);
                if (HOOKED_MEMBERS.add(mSup)) {
                    recordGate(layer, "VivoBlurRender.setSuppressedBlurGpuFreq", "gpu");
                    XposedBridge.hookMethod(mSup, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (!isGpuFreqBoostEnabled() && param.args != null && param.args.length >= 1
                                    && Boolean.FALSE.equals(param.args[0])) {
                                param.args[0] = Boolean.TRUE;
                                recordHit(layer, "VivoBlurRender.setSuppressedBlurGpuFreq", "false", "true");
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            // 8. setBlurGeometryToRenderNode(..., BlurGeometry, ...)
            for (Method m : vbr.getDeclaredMethods()) {
                if ("setBlurGeometryToRenderNode".equals(m.getName()) && HOOKED_MEMBERS.add(m)) {
                    recordGate(layer, "VivoBlurRender.setBlurGeometryToRenderNode", "geometry");
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (param.args == null) return;
                            for (Object a : param.args) {
                                if (a != null && a.getClass().getName().contains("BlurGeometry")) {
                                    tuneBlurGeometryFields(a, scope);
                                }
                            }
                        }
                    });
                }
            }
        }

        // B. android.view.blur.VivoBlurRender$FrameRateTracker.calculateTargetFrameRate()
        Class<?> frt = findAnyClass("android.view.blur.VivoBlurRender$FrameRateTracker", cl);
        if (frt != null) {
            try {
                Method mCalc = frt.getDeclaredMethod("calculateTargetFrameRate");
                if (HOOKED_MEMBERS.add(mCalc)) {
                    recordGate(layer, "FrameRateTracker.calculateTargetFrameRate", "fps");
                    XposedBridge.hookMethod(mCalc, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            int limit = getFpsLimit();
                            if (limit > 0 && param.getResult() instanceof Integer) {
                                int cur = (Integer) param.getResult();
                                if (cur > limit) {
                                    param.setResult(limit);
                                    recordHit(layer, "FrameRateTracker.calculateTargetFrameRate", String.valueOf(cur), String.valueOf(limit));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }

        // C. android.view.blur.BlurMaterial.resolveBlurGeometryByStyle(BlurGeometry, int)
        Class<?> bm = findAnyClass("android.view.blur.BlurMaterial", cl);
        if (bm != null) {
            for (Method m : bm.getDeclaredMethods()) {
                if ("resolveBlurGeometryByStyle".equals(m.getName()) && HOOKED_MEMBERS.add(m)) {
                    recordGate(layer, "BlurMaterial.resolveBlurGeometryByStyle", "geometry");
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (param.args != null && param.args.length >= 1 && param.args[0] != null) {
                                tuneBlurGeometryFields(param.args[0], scope);
                            }
                        }
                    });
                }
            }
        }

        // D. android.view.blur.BlurRenderSettings (GPU boost + fallback alpha)
        Class<?> brs = findAnyClass("android.view.blur.BlurRenderSettings", cl);
        if (brs != null) {
            for (String mName : new String[]{"isNeedCPUGPUBoost", "isNeedGPUBoostInGameMode"}) {
                for (Method m : brs.getDeclaredMethods()) {
                    if (mName.equals(m.getName()) && m.getReturnType() == boolean.class && HOOKED_MEMBERS.add(m)) {
                        recordGate(layer, "BlurRenderSettings." + mName, "gpu");
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (!isScopeActive(scope)) return;
                                if (!isGpuFreqBoostEnabled()) {
                                    param.setResult(Boolean.FALSE);
                                }
                            }
                        });
                    }
                }
            }
            try {
                Method mFb = brs.getDeclaredMethod("getDefaultFallbackAlpha");
                if (HOOKED_MEMBERS.add(mFb)) {
                    recordGate(layer, "BlurRenderSettings.getDefaultFallbackAlpha", "alpha");
                    XposedBridge.hookMethod(mFb, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (param.getResult() instanceof Float) {
                                float cur = (Float) param.getResult();
                                float tuned = tuneMaterialAlpha(cur);
                                if (Math.abs(tuned - cur) > 0.001f) {
                                    param.setResult(tuned);
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }

        // E. BackgroundBlurDrawable & VivoBackgroundBlurDrawable (chooseWindowBlurIteration)
        for (String bbdName : new String[]{
                "com.android.internal.graphics.drawable.BackgroundBlurDrawable",
                "com.vivo.blur.VivoBackgroundBlurDrawable"
        }) {
            Class<?> bbd = findAnyClass(bbdName, cl);
            if (bbd == null) continue;
            for (Method m : bbd.getDeclaredMethods()) {
                if ("chooseWindowBlurIteration".equals(m.getName()) && HOOKED_MEMBERS.add(m)) {
                    final String gName = bbd.getSimpleName() + ".chooseWindowBlurIteration";
                    recordGate(layer, gName, "level");
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            int mode = getBlurLevelMode();
                            if (mode >= 0 && param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                                int cur = (Integer) param.args[0];
                                int next = mapBlurLevelBitmask(cur, mode);
                                if (next != cur) {
                                    param.args[0] = next;
                                    recordHit(layer, gName, String.valueOf(cur), String.valueOf(next));
                                }
                            }
                        }
                    });
                }
            }
        }

        // F. Direct RenderNode JNI gates verified on V2336 / OriginOS 6 (vivo_blur_diag2)
        Class<?> rn = findAnyClass("android.graphics.RenderNode", cl);
        if (rn != null) {
            try {
                Method mEff = rn.getDeclaredMethod("nSetBlurEffect", long.class, int.class, boolean.class, boolean.class, boolean.class);
                if (HOOKED_MEMBERS.add(mEff)) {
                    recordGate(layer, "RenderNode.nSetBlurEffect", "optKawase");
                    XposedBridge.hookMethod(mEff, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (param.args != null && param.args.length >= 3 && param.args[2] instanceof Boolean) {
                                boolean cur = (Boolean) param.args[2];
                                boolean next = isOptKawaseEnabled();
                                if (cur != next) {
                                    param.args[2] = next;
                                    recordHit(layer, "RenderNode.nSetBlurEffect", String.valueOf(cur), String.valueOf(next));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            try {
                Method mRnUl = rn.getDeclaredMethod("nSetBlurDrawOnHwUnderlay", long.class, boolean.class);
                if (HOOKED_MEMBERS.add(mRnUl)) {
                    recordGate(layer, "RenderNode.nSetBlurDrawOnHwUnderlay", "bool");
                    XposedBridge.hookMethod(mRnUl, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isScopeActive(scope)) return;
                            if (param.args != null && param.args.length >= 2 && param.args[1] instanceof Boolean) {
                                boolean cur = (Boolean) param.args[1];
                                boolean next = isDrawOnUnderlayEnabled();
                                if (cur != next) {
                                    param.args[1] = next;
                                    recordHit(layer, "RenderNode.nSetBlurDrawOnHwUnderlay", String.valueOf(cur), String.valueOf(next));
                                }
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }

    public static int scanAndHookClass(String layer, Class<?> cls, String targetKey, String scope) {
        if (cls == null) return 0;
        int hooked = 0;
        try {
            for (Method m : cls.getDeclaredMethods()) {
                int mode = classifyMethodMode(m.getName());
                if (mode != MODE_SKIP) {
                    hookMethodWithMode(layer, cls, m, mode, targetKey, scope);
                    hooked++;
                }
            }
        } catch (Throwable ignored) {}
        return hooked;
    }

    // ---- Gate Registry & Live Diagnostics ----

    public static void recordGate(String layer, String name, String mode) {
        String key = layer + "|" + name;
        GATE_STATS.computeIfAbsent(key, k -> new GateStats(layer, name, mode));
    }

    public static void recordHit(String layer, String name, String rawVal, String tunedVal) {
        String key = layer + "|" + name;
        GateStats st = GATE_STATS.computeIfAbsent(key, k -> new GateStats(layer, name, "tuned"));
        st.hits.incrementAndGet();
        st.lastRaw = rawVal;
        st.lastTuned = tunedVal;
        flushGateReport(false);
    }

    private static void recordSkipped(String layer, String name) {
        String key = layer + "|" + name;
        GateStats st = GATE_STATS.computeIfAbsent(key, k -> new GateStats(layer, name, "radius"));
        st.skipped.incrementAndGet();
        flushGateReport(false);
    }

    public static void flushGateReport(boolean force) {
        Context ctx = sReporterContext;
        if (ctx == null) return;
        long now;
        try {
            now = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return;
        }
        if (!force && (now - sLastFlushMs < 5000L)) return;
        sLastFlushMs = now;

        try {
            int totalGates = GATE_STATS.size();
            long totalHits = 0L;
            long totalSkipped = 0L;
            StringBuilder sb = new StringBuilder();
            for (GateStats st : GATE_STATS.values()) {
                long h = st.hits.get();
                long sk = st.skipped.get();
                totalHits += h;
                totalSkipped += sk;
                if (sb.length() < 10000) {
                    sb.append(st.layer).append(" | ")
                      .append(st.name).append(" [").append(st.mode).append("]")
                      .append(" hits=").append(h);
                    if (sk > 0) sb.append(" skip=").append(sk);
                    if (!"-".equals(st.lastRaw) || !"-".equals(st.lastTuned)) {
                        sb.append(" (").append(st.lastRaw).append("->").append(st.lastTuned).append(")");
                    }
                    sb.append('\n');
                }
            }
            String summary = "gates=" + totalGates + " | hits=" + totalHits + " | skipped=" + totalSkipped
                    + " | radius=" + Math.round(getBlurRadiusScale() * 100f) + "% cap=" + getMaxRadiusPx() + "px"
                    + " | scale=" + Math.round(getRenderScale() * 100f) + "%"
                    + " | static=" + isStaticBlurEnabled()
                    + " | noise=" + isBlurNoiseEnabled();
            Settings.Global.putString(ctx.getContentResolver(), KEY_GATE_SUMMARY, summary);
            Settings.Global.putString(ctx.getContentResolver(), KEY_GATE_REPORT, sb.toString());
        } catch (Throwable ignored) {}
    }

    private static String formatFloat(float v) {
        return String.format(Locale.US, "%.2f", v);
    }

    private static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
