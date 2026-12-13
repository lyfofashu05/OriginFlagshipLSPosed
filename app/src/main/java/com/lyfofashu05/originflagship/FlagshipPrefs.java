package com.lyfofashu05.originflagship;

import android.content.Context;
import android.content.SharedPreferences;
import de.robv.android.xposed.XSharedPreferences;

public final class FlagshipPrefs {
    public static final String PKG_NAME = "com.lyfofashu05.originflagship";
    public static final String PREFS_NAME = "origin_flagship_prefs";

    // Section 1: Flagship Base
    public static final String BASE_MASTER = "base_flagship_enabled";
    public static final String BASE_REALTIME_BLUR = "base_realtime_blur";
    public static final String BASE_QS_GLASS = "base_qs_glass";
    public static final String BASE_ORIGIN_ISLAND = "base_origin_island";
    public static final String BASE_HEADSUP_GLASS = "base_headsup_glass";
    public static final String BASE_FLAGSHIP_SPOOF = "base_flagship_spoof";

    // Section 2: Lockscreen Clock + Widgets Glass
    public static final String LS_CLOCK_WIDGETS_GLASS = "ls_clock_widgets_glass";
    public static final String LS_CLOCK_RIM_LIGHT = "ls_clock_rim_light";
    public static final String LS_CLOCK_FONT_WEIGHT = "ls_clock_font_weight";

    // Section 3: Shortcuts Glass
    public static final String LS_SHORTCUTS_GLASS = "ls_shortcuts_glass";
    public static final String LS_SHORTCUTS_RIM_HIGHLIGHT = "ls_shortcuts_rim_highlight";
    public static final String LS_SHORTCUTS_ENLARGED_ICON = "ls_shortcuts_enlarged_icon";

    // Section 4: Launcher Flagship
    public static final String LAUNCHER_FLAGSHIP = "launcher_flagship_enabled";
    public static final String LAUNCHER_FOLDER_BLUR = "launcher_folder_blur";
    public static final String LAUNCHER_DOCK_BLUR = "launcher_dock_blur";

    private FlagshipPrefs() {}

    @SuppressWarnings("deprecation")
    public static SharedPreferences getAppPrefs(Context context) {
        try {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException ignored) {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    public static boolean isEnabled(String key, boolean defaultValue) {
        try {
            XSharedPreferences xsp = new XSharedPreferences(PKG_NAME, PREFS_NAME);
            xsp.makeWorldReadable();
            xsp.reload();
            return xsp.getBoolean(key, defaultValue);
        } catch (Throwable ignored) {
            return defaultValue;
        }
    }
}
