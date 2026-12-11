package com.lyfofashu05.originflagship;

import android.content.ContentResolver;
import android.provider.Settings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LauncherRecentsFlagshipHook implements IXposedHookLoadPackage {

    private static final String TAG = "OriginLauncherRecentsHook";
    private static final String GLOBAL_ENABLE_KEY = "origin_flagship_enabled";

    private static final Set<String> TARGET_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.launcher3",
            "com.bbk.launcher2",
            "com.android.systemui",
            "com.vivo.systemuiplugin"
    ));

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final Map<String, String> PROP_STRING_OVERRIDES = new HashMap<>();
    private static final Map<String, Boolean> PROP_BOOL_OVERRIDES = new HashMap<>();
    private static final Map<String, Integer> PROP_INT_OVERRIDES = new HashMap<>();

    private static final Set<String> TRUE_BOOL_METHODS = new HashSet<>(Arrays.asList(
            // com.android.launcher3 capability methods
            "isTier1",
            "enableContentAnimations",
            "enableCustomWidgetAlpha",
            "enableOptimizedBlurAlgorithm",
            "enableOrDisableWidgets",
            "enableWallpaperInvalidateDuringBlur",
            "isEnableGlobalDrawer",
            "isEnableIconBlur",
            "isSupportAnim",
            "isSupportBlur",
            "isSupportBlurColor",
            "isSupportBlurSpecialWidget",
            "isSupportBlurWorkSpaceDrawer",
            "isSupportCard",
            "isSupportDrawerBlur",
            "isSupportDrawerManage",
            "isSupportDrawerManageByPlatform",
            "isSupportDrawerSuggestion",
            "isSupportDyBlur",
            "isSupportDynamicBlur",
            "isSupportDynamicBlur15",
            "isSupportFoldAnim",
            "isSupportHalfDrawerBlur",
            "isSupportHiboardReverseAnim",
            "isSupportHiboardWidget",
            "isSupportHomeOverviewState",
            "isSupportIconRaduisChange",
            "isSupportMotionBlur",
            "isSupportNewBlurApi",
            "isSupportOriginWidget",
            "isSupportPartBlur",
            "isSupportPreFolder",
            "isSupportQuickCard",
            "isSupportRealtimeBlurSwitch",
            "isSupportRegisterAnim",
            "isSupportReplaceWidgetForLoading",
            "isSupportSFAnim",
            "isSupportSmallAndSplitWindowGestureVersion",
            "isSupportSplitMultiwindow",
            "isSupportSplitScreenGestureVersion",
            "isSupportSpringAnim",
            "isSupportStack",
            "isSupportStackWidgets",
            "isSupportStartAnimWithScreenShot",
            "isSupportSubWindowDrawerBlur",
            "isSupportTextBgViewBlur",
            "isSupportTransitionAnim",
            "isSupportUpdateIconStyle",
            "isSupportViewBlur",
            "isSupportVivoAdvancedMultiTasks",
            "isSupportVivoMultiTask",
            "supportBlur",
            "supportDoFoldChangeAnim",
            "supportDrag",
            "supportDrawerStyle",
            "supportDynamicBlur",
            "supportFolder",
            "supportLauncherScale",
            "supportMultiWindowTask",
            "supportQuickCard",
            "supportRippleAnimation",
            "supportSplitScreen",
            "supportWidgetLocalShortcut",
            // com.android.systemui & com.vivo.systemuiplugin capability methods
            "enableAnimation",
            "enableContentAnimation",
            "enableDragQSCenterFromTop",
            "enableDragQsCenterFromTop",
            "enableDragQsFromTop",
            "enableLauncherIconShapes",
            "enableNoStackLayoutViewHardwareLayer",
            "enableOptimizedKawaseBlur",
            "enableStackScrollHwLayer",
            "enableStatusBarAnim",
            "enableTaskbarNavbarUnification",
            "enableTaskbarOnPhones",
            "isSupportDrawBlurNode",
            "isSupportMultitask",
            "isSupportRTBlur",
            "supportBlurBackground",
            "supportFreeFormMode",
            "supportLauncherAod",
            "supportMaterialBlur",
            "supportRTBlur",
            "enableBlur",
            "enableBlurScale",
            "enableShowCardStyle",
            "enableSpring",
            "enableTabAnim",
            "enableTriggerAmbientLightAnim",
            "getSupportInfoWidget",
            "getSupportLauncherAod",
            "getSupportOs5AodAnimation",
            "isEnableOverDrag",
            "isEnableTabAnim",
            "isSupportBlurForRow",
            "isSupportBlurMaterial",
            "isSupportBlurOrNativeBlur",
            "isSupportFreeDrag",
            "isSupportFreeform",
            "isSupportInfoWidget",
            "isSupportOs5AodAnimation",
            "isSupportQsIconSymbols",
            "isSupportScreenSplit",
            "isSupportSplitMode",
            "isSupportSpring",
            "isSupportWidgetThemeStyle",
            "supportAnimationForTemplate",
            "supportBlurIgnoreFlag",
            "supportGradientBlur",
            "supportIcon",
            "supportIconList",
            "supportIconListContainer",
            "supportInfoWidget",
            "supportOs5AodAnimation",
            "supportRealtimeBlurSwitch"
    ));

    private static final Set<String> FALSE_BOOL_METHODS = new HashSet<>(Arrays.asList(
            "enableWidgetForDefaultDisable",
            "enableWindowBlurDrawFallbackColor",
            "isLauncherNoUnlockAnim"
    ));

    private static final Set<String> TRUE_STATIC_FIELDS = new HashSet<>(Arrays.asList(
            "ENABLE_CUSTOM_WIDGETS",
            "ENABLE_HINTS_IN_OVERVIEW",
            "ENABLE_SPLIT_SCREEN_FOR_T",
            "FEATURE_RECENTS",
            "FEATURE_STATUSBAR_AND_GESTUREBAR_ANIM",
            "FEATURE_SUPPORT_MULTITASK",
            "FEATURE_SUPPORT_PAIR_TASK",
            "FEATURE_SUPPORT_SPLIT_SUSPEND",
            "FEATURE_SUPPORT_UPSLIDE_IN_HIBOARD_DYNAMIC_BLUR",
            "FEATURE_SUPPORT_VIVO_FREEFORM",
            "FEATURE_VIVO_FREEFORM",
            "SHOW_BACKGROUND_AND_ICON",
            "SHOW_BLUR_WHEN_DOWN",
            "SHOW_ICON_BACKGROUND",
            "SHOW_ICON_CONTENT",
            "SHOW_ICON_SCALE",
            "SHOW_ICON_VIEW_SCALE",
            "SHOW_RECENTS",
            "SHOW_TASKBAR_TIPS",
            "SUPPORT_DYNAMIC_BLUR",
            "SUPPORT_SPLIT_SCREEN",
            "SUPPORT_SPLIT_SCREEN_GESTURE",
            "SUPPORT_SYSUI_STATE_HOME_OVERVIEW",
            "USE_WALLPAPER_REMOTE_ANIM_TARGET",
            "ENABLE_FOLD_TASK_ANIMATIONS",
            "ENABLE_UNFOLD_STATUS_BAR_ANIMATIONS",
            "IS_SUPPORTED_BOUNCER_BLUR",
            "IS_SUPPORTED_KEYBOARD_BLUR",
            "IS_SUPPORTED_NORMAL_BLUR",
            "IS_SUPPORTED_SPACE_BLUR_3",
            "SUPPORT_BLUR",
            "SUPPORT_NATIVE_BLUR",
            "SUPPORT_REAL_TIME_BLUR",
            "ENABLE_BLUR",
            "ENABLE_DRAG_QS_CENTER_FROM_TOP",
            "IS_SUPPORT_FREE_DRAG",
            "IS_SUPPORT_LAUNCHER_KG_ANIM",
            "SUPPORT_CLEAR_LAUNCHER_SUB",
            "SUPPORT_QS_ICON_SYMBOLS"
    ));

    private static final Set<String> FALSE_STATIC_FIELDS = new HashSet<>(Arrays.asList(
            "FEATURE_KEY_NO_ANIMATION_HORIZONTAL_SLIP",
            "FEATURE_NO_ANIMATION_HORIZONTAL_SWIPE",
            "IS_DEFAULT_OFF_FOR_VIVO_FREEFORM",
            "IS_FORBID_ORIGIN_LOCK_SCREEN",
            "IS_SUPPORTED_ZERO_BLUR",
            "FLAG_EXCLUDE_RECENTS_PANEL"
    ));

    private static final Map<String, String> SETTINGS_STRING_OVERRIDES = new HashMap<>();
    private static final Map<String, Integer> SETTINGS_INT_OVERRIDES = new HashMap<>();
    private static final Map<String, Float> SETTINGS_FLOAT_OVERRIDES = new HashMap<>();

    static {
        // Core OriginOS 6 animations, frame blur, folder spring & recents blur properties
        PROP_BOOL_OVERRIDES.put("persist.anim.support.app_transition_os6", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.app_transition_os6_2", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.async_start", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.close_recent", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.floating_enable", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.frame_blur", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.one_shot", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.one_widget_shot", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.ura_launcher", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.ura_support", true);
        PROP_BOOL_OVERRIDES.put("persist.anim.support.widget_break_anim", true);
        PROP_BOOL_OVERRIDES.put("persist.folder.anim.support.layer.anim", true);
        PROP_BOOL_OVERRIDES.put("persist.island.support.dyblur", true);
        PROP_BOOL_OVERRIDES.put("persist.recents.gesture_state_tracker.enable", true);
        PROP_BOOL_OVERRIDES.put("persist.recents.save_advanced_multi_task", true);
        PROP_BOOL_OVERRIDES.put("persist.recents.save_pair_task", true);
        PROP_BOOL_OVERRIDES.put("persist.vivo.recents.blur.no", false);
        PROP_BOOL_OVERRIDES.put("persist.vivo.recents.platformAnim", true);
        PROP_BOOL_OVERRIDES.put("persist.vivo.recents.vboost.async", true);
        PROP_BOOL_OVERRIDES.put("persist.vivo.setalpha_async_support", true);
        PROP_BOOL_OVERRIDES.put("persist.vivo.support.widget", true);
        PROP_BOOL_OVERRIDES.put("sys.recent.reduced_animation", false);
        PROP_BOOL_OVERRIDES.put("persist.sys.background_blur_supported", true);
        PROP_BOOL_OVERRIDES.put("persist.sys.disable_blur_view", false);
        PROP_BOOL_OVERRIDES.put("persist.sysui.disableBlur", false);
        PROP_BOOL_OVERRIDES.put("persist.blur.GPU.enable", true);
        PROP_BOOL_OVERRIDES.put("debug.blur.enable", true);
        PROP_BOOL_OVERRIDES.put("debug.blur.vibrancy.blender", true);
        PROP_BOOL_OVERRIDES.put("debug.navblur.enable", true);
        PROP_BOOL_OVERRIDES.put("debug.keyguard.blur.drawable", true);
        PROP_BOOL_OVERRIDES.put("ro.surface_flinger.force_disable_blur", false);
        PROP_BOOL_OVERRIDES.put("ro.surface_flinger.supports_background_blur", true);
        PROP_BOOL_OVERRIDES.put("vendor.display.supports_background_blur", true);
        PROP_BOOL_OVERRIDES.put("vivo.debug.island.g2.blur", true);
        PROP_BOOL_OVERRIDES.put("vivo.debug.island_blur", true);
        PROP_BOOL_OVERRIDES.put("vivo.debug.island_content_blur", true);
        PROP_BOOL_OVERRIDES.put("ro.vivo.low_ram", false);
        PROP_BOOL_OVERRIDES.put("ro.vivo.oem.lowram4", false);
        PROP_BOOL_OVERRIDES.put("ro.vivo.oem.lowram6", false);
        PROP_BOOL_OVERRIDES.put("ro.vivo.oem.lowram8", false);
        PROP_BOOL_OVERRIDES.put("ro.vivo.launcher_keyguard_aod.anim", true);

        // Vivo software capability flags
        PROP_BOOL_OVERRIDES.put("vivo.software.realtimeblur", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.nativeblur", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.motionblur", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.windowdeformblur", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.originui.feature", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.originui.diffused.light", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.systemeffect", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.recents", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.splitrecents", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.multitask", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.multiwindow", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.multiwindow.newadvanced", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.multiwindow.suspendsplit", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.freeform", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.launchersurfacetain", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.launcher.multirender.disable", false);
        PROP_BOOL_OVERRIDES.put("vivo.software.no.animation.horizontal.swipe", false);
        PROP_BOOL_OVERRIDES.put("vivo.software.upslide.back.hiboard", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.upslidegesture", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.vglasseffect", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.waveeffect", true);
        PROP_BOOL_OVERRIDES.put("vivo.support.material.widget", true);
        PROP_BOOL_OVERRIDES.put("vivo.support.motionblur.widget", true);
        PROP_BOOL_OVERRIDES.put("vivo.launcher.suport.smarticon", true);
        PROP_BOOL_OVERRIDES.put("vivo.launcher.support.pulldown.controlcenter", true);
        PROP_BOOL_OVERRIDES.put("vivo.launcher.support.widget_slide_mode", true);
        PROP_BOOL_OVERRIDES.put("vivo.launcher.support.widget_update_icon", true);
        PROP_BOOL_OVERRIDES.put("vivo.launcher.widget.support_night_mode", true);
        PROP_BOOL_OVERRIDES.put("vivo.launcher.widget.support_vivo_night_mode", true);
        PROP_BOOL_OVERRIDES.put("vivo.hiboard.suport.switchoverlay", true);
        PROP_BOOL_OVERRIDES.put("vivo.hiboard.support.homeclick", true);
        PROP_BOOL_OVERRIDES.put("vivo.hiboard.support.wallpaper", true);
        PROP_BOOL_OVERRIDES.put("vivo.hiboard.support.widget.drag_to_launcher", true);

        // Integer & string property overrides
        PROP_INT_OVERRIDES.put("persist.sys.sf.disable_blurs", 0);
        PROP_INT_OVERRIDES.put("persist.sys.background_blur_supported", 1);
        PROP_INT_OVERRIDES.put("ro.surface_flinger.force_disable_blur", 0);
        PROP_INT_OVERRIDES.put("ro.surface_flinger.supports_background_blur", 1);
        PROP_INT_OVERRIDES.put("vendor.display.supports_background_blur", 1);
        PROP_INT_OVERRIDES.put("debug.blur.vibrancy.opt_level", 1);
        PROP_INT_OVERRIDES.put("persist.vivo.onlineIcon.launcherSwitch", 1);
        PROP_INT_OVERRIDES.put("vivo.debug.island.g2.blur", 1);
        PROP_INT_OVERRIDES.put("vivo.debug.island_blur", 1);
        PROP_INT_OVERRIDES.put("vivo.debug.island_content_blur", 1);

        PROP_STRING_OVERRIDES.put("persist.vendor.sf.blur.type", "gpu");
        PROP_STRING_OVERRIDES.put("ro.vivo.product.series", "X");
        PROP_STRING_OVERRIDES.put("ro.vivo.device.type", "flagship");

        // Settings.System / Settings.Secure / Settings.Global overrides for locked launcher/recents features
        SETTINGS_INT_OVERRIDES.put("launcher_widget_support_blur", 1);
        SETTINGS_INT_OVERRIDES.put("launcher_dynamic_enable", 1);
        SETTINGS_INT_OVERRIDES.put("launcher_drawer_suggestion_value", 1);
        SETTINGS_INT_OVERRIDES.put("vivo_support_launcher_aod", 1);
        SETTINGS_INT_OVERRIDES.put("launcher_folder_blur_style", 1);
        SETTINGS_INT_OVERRIDES.put("launcher_icon_corner_follow_system", 1);
        SETTINGS_INT_OVERRIDES.put("enter_exit_app_realtime_blur_state", 1);
        SETTINGS_INT_OVERRIDES.put("realtime_blur_state", 1);
        SETTINGS_INT_OVERRIDES.put("motion_blur_state", 1);
        SETTINGS_INT_OVERRIDES.put("support_app_animation_window", 1);
        SETTINGS_INT_OVERRIDES.put("sysui_qs_fancy_anim", 1);
        SETTINGS_INT_OVERRIDES.put("globalanimaiotn_is_light_effect", 1);
        SETTINGS_INT_OVERRIDES.put("enter_standard_recents_view_completely", 1);
        SETTINGS_INT_OVERRIDES.put("disable_window_blurs", 0);
        SETTINGS_INT_OVERRIDES.put("enable_back_animation", 1);
        SETTINGS_INT_OVERRIDES.put("betteroriginos_feature_camera_shutter", 1);
        SETTINGS_INT_OVERRIDES.put("betteroriginos_feature_desktop_motion", 1);
        SETTINGS_INT_OVERRIDES.put("betteroriginos_feature_notify_row", 1);
        SETTINGS_INT_OVERRIDES.put("vivo_register_animation", 1);
        SETTINGS_INT_OVERRIDES.put("is_register_animation", 1);

        SETTINGS_FLOAT_OVERRIDES.put("vivo.widget.material.launcher.alpha", 0.35f);

        for (Map.Entry<String, Boolean> e : PROP_BOOL_OVERRIDES.entrySet()) {
            PROP_STRING_OVERRIDES.put(e.getKey(), e.getValue() ? "true" : "false");
        }
        for (Map.Entry<String, Integer> e : PROP_INT_OVERRIDES.entrySet()) {
            PROP_STRING_OVERRIDES.put(e.getKey(), String.valueOf(e.getValue()));
        }
        for (Map.Entry<String, Integer> e : SETTINGS_INT_OVERRIDES.entrySet()) {
            SETTINGS_STRING_OVERRIDES.put(e.getKey(), String.valueOf(e.getValue()));
        }
        for (Map.Entry<String, Float> e : SETTINGS_FLOAT_OVERRIDES.entrySet()) {
            SETTINGS_STRING_OVERRIDES.put(e.getKey(), String.valueOf(e.getValue()));
        }
        SETTINGS_STRING_OVERRIDES.put("motion_blur_state", "1");
    }

    private static volatile boolean sHooksInstalled = false;

    private static boolean isMasterEnabled(ContentResolver cr) {
        if (cr == null) return true;
        try {
            return Settings.Global.getInt(cr, GLOBAL_ENABLE_KEY, 1) != 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void installGlobalSystemHooks() {
        if (sHooksInstalled) return;
        sHooksInstalled = true;

        // 1. SystemProperties overrides
        try {
            XposedHelpers.findAndHookMethod("android.os.SystemProperties", null, "get", String.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if (key != null && PROP_STRING_OVERRIDES.containsKey(key)) {
                        param.setResult(PROP_STRING_OVERRIDES.get(key));
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod("android.os.SystemProperties", null, "get", String.class, String.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if (key != null && PROP_STRING_OVERRIDES.containsKey(key)) {
                        param.setResult(PROP_STRING_OVERRIDES.get(key));
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod("android.os.SystemProperties", null, "getBoolean", String.class, boolean.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if (key != null && PROP_BOOL_OVERRIDES.containsKey(key)) {
                        param.setResult(PROP_BOOL_OVERRIDES.get(key));
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod("android.os.SystemProperties", null, "getInt", String.class, int.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if (key != null && PROP_INT_OVERRIDES.containsKey(key)) {
                        param.setResult(PROP_INT_OVERRIDES.get(key));
                    }
                }
            });
        } catch (Throwable ignored) {}

        // 2. Settings.System, Settings.Secure, Settings.Global overrides
        Class<?>[] settingsClasses = new Class<?>[]{
                Settings.System.class,
                Settings.Secure.class,
                Settings.Global.class
        };
        for (final Class<?> sc : settingsClasses) {
            try {
                XposedHelpers.findAndHookMethod(sc, "getInt", ContentResolver.class, String.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        ContentResolver cr = (ContentResolver) param.args[0];
                        String name = (String) param.args[1];
                        if (name != null && SETTINGS_INT_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                            param.setResult(SETTINGS_INT_OVERRIDES.get(name));
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedHelpers.findAndHookMethod(sc, "getInt", ContentResolver.class, String.class, int.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        ContentResolver cr = (ContentResolver) param.args[0];
                        String name = (String) param.args[1];
                        if (name != null && SETTINGS_INT_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                            param.setResult(SETTINGS_INT_OVERRIDES.get(name));
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedHelpers.findAndHookMethod(sc, "getFloat", ContentResolver.class, String.class, float.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        ContentResolver cr = (ContentResolver) param.args[0];
                        String name = (String) param.args[1];
                        if (name != null && SETTINGS_FLOAT_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                            param.setResult(SETTINGS_FLOAT_OVERRIDES.get(name));
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedHelpers.findAndHookMethod(sc, "getString", ContentResolver.class, String.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        ContentResolver cr = (ContentResolver) param.args[0];
                        String name = (String) param.args[1];
                        if (name != null && SETTINGS_STRING_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                            param.setResult(SETTINGS_STRING_OVERRIDES.get(name));
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void patchTargetClass(Class<?> cls) {
        if (cls == null) return;

        // Flip static boolean feature flags
        for (Field f : cls.getDeclaredFields()) {
            try {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == boolean.class) {
                    String fname = f.getName();
                    if (TRUE_STATIC_FIELDS.contains(fname)) {
                        f.setAccessible(true);
                        f.setBoolean(null, true);
                    } else if (FALSE_STATIC_FIELDS.contains(fname)) {
                        f.setAccessible(true);
                        f.setBoolean(null, false);
                    }
                }
            } catch (Throwable ignored) {}
        }

        // Hook capability gatekeeper methods
        for (Method m : cls.getDeclaredMethods()) {
            try {
                if (m.getReturnType() != boolean.class) continue;
                String mname = m.getName();
                if (TRUE_BOOL_METHODS.contains(mname)) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            param.setResult(true);
                        }
                    });
                } else if (FALSE_BOOL_METHODS.contains(mname)) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            param.setResult(false);
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void patchClassLoader(ClassLoader cl, String label) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;

        String[] candidateClasses = new String[]{
                "com.android.launcher3.LauncherEnvironmentManager",
                "com.bbk.launcher2.LauncherEnvironmentManager",
                "com.android.launcher3.Utilities",
                "com.android.launcher3.config.FeatureFlags",
                "com.android.quickstep.util.RecentsOrientedState",
                "com.vivo.upslide.recents.RecentsConfig",
                "com.vivo.systemuiplugin.util.FeatureUtils",
                "com.android.systemui.util.FeatureUtils"
        };
        for (String cn : candidateClasses) {
            Class<?> c = XposedHelpers.findClassIfExists(cn, cl);
            if (c != null) {
                patchTargetClass(c);
            }
        }

        // Intercept ClassLoader.loadClass for any Vivo/Launcher/SystemUI config/feature/environment classes loaded lazily
        try {
            XposedHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class, boolean.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Class<?> loaded = (Class<?>) param.getResult();
                    if (loaded == null) return;
                    String name = loaded.getName();
                    if ((name.startsWith("com.android.launcher3.")
                            || name.startsWith("com.bbk.launcher2.")
                            || name.startsWith("com.android.quickstep.")
                            || name.startsWith("com.vivo.upslide.")
                            || name.startsWith("com.vivo.systemuiplugin.")
                            || name.startsWith("com.android.systemui."))
                            && (name.contains("Feature")
                            || name.contains("Config")
                            || name.contains("Environment")
                            || name.contains("Blur")
                            || name.contains("Recents")
                            || name.contains("Support")
                            || name.contains("Anim")
                            || name.contains("Util"))) {
                        patchTargetClass(loaded);
                    }
                }
            });
        } catch (Throwable ignored) {}

        XposedBridge.log(TAG + ": initialized launcher/recents hooks in " + label);
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        String pkg = lpparam.packageName;
        if (!TARGET_PACKAGES.contains(pkg)) return;

        installGlobalSystemHooks();
        patchClassLoader(lpparam.classLoader, pkg);

        XC_MethodHook clHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject instanceof ClassLoader) {
                    patchClassLoader((ClassLoader) param.thisObject, pkg + ":dynamicCL");
                }
            }
        };
        try {
            XposedBridge.hookAllConstructors(PathClassLoader.class, clHook);
        } catch (Throwable ignored) {}
        try {
            XposedBridge.hookAllConstructors(DexClassLoader.class, clHook);
        } catch (Throwable ignored) {}
    }
}
