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
            "com.vivo.upslide",
            "com.android.systemui",
            "com.vivo.systemuiplugin"
    ));

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<String> LOGGED_PROBES =
            Collections.synchronizedSet(new HashSet<>());

    private static final Map<String, String[]> EXACT_METHOD_MAP = new HashMap<>();
    private static final Map<String, String[]> EXACT_R8_TRUE_MAP = new HashMap<>();
    private static final Map<String, String[]> EXACT_R8_FALSE_MAP = new HashMap<>();

    private static final Map<String, String[]> EXACT_FIELD_MAP = new HashMap<>();

    private static final Set<String> TRUE_BOOL_METHODS = new HashSet<>(Arrays.asList(
            "enableAnimation", "enableBlur", "enableBlurScale", "enableContentAnimation", "enableContentAnimations", "enableCustomWidgetAlpha", "enableDragQSCenterFromTop", "enableDragQsCenterFromTop", "enableDragQsFromTop", "enableLauncherIconShapes", "enableNoStackLayoutViewHardwareLayer", "enableOptimizedBlurAlgorithm", "enableOptimizedKawaseBlur", "enableOrDisableWidgets", "enableShowCardStyle", "enableSpring", "enableStackScrollHwLayer", "enableStatusBarAnim", "enableTabAnim", "enableTaskbarNavbarUnification", "enableTaskbarOnPhones", "enableTriggerAmbientLightAnim", "enableWallpaperInvalidateDuringBlur", "getSupportInfoWidget", "getSupportLauncherAod", "getSupportOs5AodAnimation", "isEnableGlobalDrawer", "isEnableIconBlur", "isEnableOverDrag", "isEnableTabAnim", "isSupportAnim", "isSupportBlur", "isSupportBlurColor", "isSupportBlurForRow", "isSupportBlurMaterial", "isSupportBlurOrNativeBlur", "isSupportBlurSpecialWidget", "isSupportBlurWorkSpaceDrawer", "isSupportCard", "isSupportDrawBlurNode", "isSupportDrawerBlur", "isSupportDrawerManage", "isSupportDrawerManageByPlatform", "isSupportDrawerSuggestion", "isSupportDyBlur", "isSupportDynamicBlur", "isSupportDynamicBlur15", "isSupportFoldAnim", "isSupportFreeDrag", "isSupportFreeform", "isSupportGaussianBlur", "isSupportHalfDrawerBlur", "isSupportHiboardReverseAnim", "isSupportHiboardWidget", "isSupportHomeOverviewState", "isSupportIconRaduisChange", "isSupportInfoWidget", "isSupportMotionBlur", "isSupportMultitask", "isSupportNewBlurApi", "isSupportOriginWidget", "isSupportOs5AodAnimation", "isSupportPartBlur", "isSupportPreFolder", "isSupportQsIconSymbols", "isSupportQuickCard", "isSupportRTBlur", "isSupportRealtimeBlurSwitch", "isSupportRecentsBlur", "isSupportRegisterAnim", "isSupportReplaceWidgetForLoading", "isSupportSFAnim", "isSupportScreenSplit", "isSupportSmallAndSplitWindowGestureVersion", "isSupportSplitMode", "isSupportSplitMultiwindow", "isSupportSplitScreenGestureVersion", "isSupportSpring", "isSupportSpringAnim", "isSupportStack", "isSupportStackWidgets", "isSupportStartAnimWithScreenShot", "isSupportSubWindowDrawerBlur", "isSupportTaskBlur", "isSupportTextBgViewBlur", "isSupportTransitionAnim", "isSupportUpdateIconStyle", "isSupportViewBlur", "isSupportVivoAdvancedMultiTasks", "isSupportVivoMultiTask", "isSupportWidgetThemeStyle", "isSupportWindowBlur", "isTier1", "supportAnimationForTemplate", "supportBlur", "supportBlurBackground", "supportBlurIgnoreFlag", "supportDoFoldChangeAnim", "supportDrag", "supportDrawerStyle", "supportDynamicBlur", "supportFolder", "supportFreeFormMode", "supportGradientBlur", "supportIcon", "supportIconList", "supportIconListContainer", "supportInfoWidget", "supportLauncherAod", "supportLauncherScale", "supportMaterialBlur", "supportMultiWindowTask", "supportOs5AodAnimation", "supportQuickCard", "supportRTBlur", "supportRealtimeBlurSwitch", "supportRecentsBlur", "supportRippleAnimation", "supportSplitScreen", "supportTaskBlur", "supportWidgetLocalShortcut"
    ));
    private static final Set<String> FALSE_BOOL_METHODS = new HashSet<>(Arrays.asList(
            "enableWidgetForDefaultDisable", "enableWindowBlurDrawFallbackColor", "isLauncherNoUnlockAnim", "isLowPerformance", "isLowRamDevice"
    ));
    private static final Set<String> TRUE_STATIC_FIELDS = new HashSet<>(Arrays.asList(
            "ENABLE_BLUR", "ENABLE_CUSTOM_WIDGETS", "ENABLE_DRAG_QS_CENTER_FROM_TOP", "ENABLE_FOLD_TASK_ANIMATIONS", "ENABLE_HINTS_IN_OVERVIEW", "ENABLE_SPLIT_SCREEN_FOR_T", "ENABLE_UNFOLD_STATUS_BAR_ANIMATIONS", "FEATURE_RECENTS", "FEATURE_STATUSBAR_AND_GESTUREBAR_ANIM", "FEATURE_SUPPORT_MULTITASK", "FEATURE_SUPPORT_PAIR_TASK", "FEATURE_SUPPORT_SPLIT_SUSPEND", "FEATURE_SUPPORT_UPSLIDE_IN_HIBOARD_DYNAMIC_BLUR", "FEATURE_SUPPORT_VIVO_FREEFORM", "FEATURE_VIVO_FREEFORM", "IS_SUPPORTED_BOUNCER_BLUR", "IS_SUPPORTED_KEYBOARD_BLUR", "IS_SUPPORTED_NORMAL_BLUR", "IS_SUPPORTED_SPACE_BLUR_3", "IS_SUPPORT_FREE_DRAG", "IS_SUPPORT_LAUNCHER_KG_ANIM", "SHOW_BACKGROUND_AND_ICON", "SHOW_BLUR_WHEN_DOWN", "SHOW_ICON_BACKGROUND", "SHOW_ICON_CONTENT", "SHOW_ICON_SCALE", "SHOW_ICON_VIEW_SCALE", "SHOW_RECENTS", "SHOW_TASKBAR_TIPS", "SUPPORT_BLUR", "SUPPORT_CLEAR_LAUNCHER_SUB", "SUPPORT_DYNAMIC_BLUR", "SUPPORT_NATIVE_BLUR", "SUPPORT_QS_ICON_SYMBOLS", "SUPPORT_REAL_TIME_BLUR", "SUPPORT_SPLIT_SCREEN", "SUPPORT_SPLIT_SCREEN_GESTURE", "SUPPORT_SYSUI_STATE_HOME_OVERVIEW", "USE_WALLPAPER_REMOTE_ANIM_TARGET"
    ));
    private static final Set<String> FALSE_STATIC_FIELDS = new HashSet<>(Arrays.asList(
            "FEATURE_KEY_NO_ANIMATION_HORIZONTAL_SLIP", "FEATURE_NO_ANIMATION_HORIZONTAL_SWIPE", "FLAG_EXCLUDE_RECENTS_PANEL", "IS_DEFAULT_OFF_FOR_VIVO_FREEFORM", "IS_FORBID_ORIGIN_LOCK_SCREEN", "IS_SUPPORTED_ZERO_BLUR"
    ));

    private static final Map<String, String> PROP_STRING_OVERRIDES = new HashMap<>();
    private static final Map<String, Boolean> PROP_BOOL_OVERRIDES = new HashMap<>();
    private static final Map<String, Integer> PROP_INT_OVERRIDES = new HashMap<>();
    private static final Map<String, String> SETTINGS_STRING_OVERRIDES = new HashMap<>();
    private static final Map<String, Integer> SETTINGS_INT_OVERRIDES = new HashMap<>();
    private static final Map<String, Float> SETTINGS_FLOAT_OVERRIDES = new HashMap<>();
    private static final Map<String, String> FT_ATTR_OVERRIDES = new HashMap<>();

    static {
        EXACT_METHOD_MAP.put("com.android.launcher3.Utilities", new String[]{"isEnableGlobalDrawer"});
        EXACT_METHOD_MAP.put("com.android.quickstep.VivoLauncherHelper", new String[]{"isSupportHiboardReverseAnim"});
        EXACT_METHOD_MAP.put("com.android.quickstep.VivoLauncherHelper$4", new String[]{"enableWallpaperInvalidateDuringBlur", "supportLauncherScale"});
        EXACT_METHOD_MAP.put("com.android.quickstep.VivoUpdateMonitor", new String[]{"isSupportHomeOverviewState"});
        EXACT_METHOD_MAP.put("com.android.quickstep.gesture.ILauncherInterface", new String[]{"enableWallpaperInvalidateDuringBlur", "supportLauncherScale"});
        EXACT_METHOD_MAP.put("com.android.quickstep.gesture.otheractivity.MultiWindowGestureUiHelper", new String[]{"supportSplitScreen"});
        EXACT_METHOD_MAP.put("com.android.quickstep.gesture.otheractivity.MultiWindowGestureUtil", new String[]{"isSupportSplitScreenGestureVersion"});
        EXACT_METHOD_MAP.put("com.android.quickstep.gesture.otheractivity.VivoOtherActivityGestureProcessor", new String[]{"supportMultiWindowTask"});
        EXACT_METHOD_MAP.put("com.android.quickstep.multiwindow.ScreenSplitHelper$3", new String[]{"isSupportTransitionAnim"});
        EXACT_METHOD_MAP.put("com.android.quickstep.perf.QuickstepFeatureManager", new String[]{"isSupportSplitMultiwindow"});
        EXACT_METHOD_MAP.put("com.android.quickstep.recents.plugin.LauncherServer", new String[]{"isSupportDynamicBlur"});
        EXACT_METHOD_MAP.put("com.android.quickstep.utils.FeatureUtils", new String[]{"isSupportVivoAdvancedMultiTasks", "isSupportVivoMultiTask"});
        EXACT_METHOD_MAP.put("com.android.quickstep.views.TransitionBlurView", new String[]{"enableWallpaperInvalidateDuringBlur"});
        EXACT_METHOD_MAP.put("com.android.systemui.plugins.RecentsPlugin$Callback", new String[]{"isSupportDynamicBlur"});
        EXACT_METHOD_MAP.put("com.android.systemui.plugins.vivo.VivoQSCenterPlugin", new String[]{"enableDragQSCenterFromTop"});
        EXACT_METHOD_MAP.put("com.android.systemui.statusbar.StatusBarIconView", new String[]{"enableStatusBarAnim"});
        EXACT_METHOD_MAP.put("com.android.systemui.statusbar.StatusIconDisplayable", new String[]{"enableStatusBarAnim"});
        EXACT_METHOD_MAP.put("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", new String[]{"supportFreeFormMode"});
        EXACT_METHOD_MAP.put("com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView", new String[]{"enableStatusBarAnim"});
        EXACT_METHOD_MAP.put("com.android.systemui.statusbar.pipeline.wifi.ui.view.ModernStatusBarWifiView", new String[]{"enableStatusBarAnim"});
        EXACT_METHOD_MAP.put("com.bbk.launcher2.launcherCommon.mode.gdf", new String[]{"supportWidgetLocalShortcut"});
        EXACT_METHOD_MAP.put("com.bbk.launcher2.launcherIcon.data.info.gdh", new String[]{"supportWidgetLocalShortcut"});
        EXACT_METHOD_MAP.put("com.bbk.launcher2.launcherWidget.LauncherAppWidgetProviderInfo", new String[]{"supportWidgetLocalShortcut"});
        EXACT_METHOD_MAP.put("com.bbk.launcher2.ui.allapps.controller.CardStoreHostStateMain", new String[]{"isSupportBlurWorkSpaceDrawer", "isSupportDrawerBlur", "isSupportHalfDrawerBlur"});
        EXACT_METHOD_MAP.put("com.bbk.launcher2.ui.indicator.IndicatorSearchView$IndicatorSearchBg", new String[]{"isSupportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.common.utils.SystemPropertiesFacade", new String[]{"isSupportMultitask", "isSupportRTBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade", new String[]{"isSupportFreeform", "isSupportQsIconSymbols", "isSupportRTBlur", "supportGradientBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.aod.data.IntegrationAodInteractor", new String[]{"getSupportLauncherAod"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.aod.data.KeyguardAodRepo", new String[]{"getSupportLauncherAod"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.aod.data.KeyguardAodRepoImpl", new String[]{"getSupportLauncherAod"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.aod.interactor.IntegrationAodInteractorImpl", new String[]{"getSupportLauncherAod"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.legacy.keyguard.presenter.theme.KeyguardThemeManager", new String[]{"isSupportWidgetThemeStyle"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.settings.preview.appwidget.WidgetPreviewContainer", new String[]{"supportOs5AodAnimation"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.settings.quick.history.ui.VerticalRvNestedScrollLayout", new String[]{"isEnableOverDrag"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.settings.visualization.BaseVisualSettings", new String[]{"isSupportFreeDrag"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.theme.ExportInfo", new String[]{"isSupportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.theme.UnionTemplateInfo", new String[]{"isSupportOs5AodAnimation"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.time.model.ClockStyle", new String[]{"getSupportInfoWidget", "isSupportInfoWidget"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.time.style.animator.TimeAnimatorRepo", new String[]{"isSupportOs5AodAnimation"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.wallpaper.WallpaperTypeRepo", new String[]{"getSupportOs5AodAnimation", "isSupportOs5AodAnimation"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.wallpaper.entity.KeyguardWallpaper", new String[]{"isSupportOs5AodAnimation"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.keyguard.wallpaper.entity.KeyguardWallpaperInfo", new String[]{"isSupportOs5AodAnimation"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.animation.OriginOSAnimationController", new String[]{"isSupportRealtimeBlurSwitch", "supportRealtimeBlurSwitch"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.VivoQSCenterPluginImpl", new String[]{"enableDragQSCenterFromTop"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.VivoQSTileView", new String[]{"enableTriggerAmbientLightAnim"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.tileimpl.VivoSuperQSTileViewImpl", new String[]{"enableTriggerAmbientLightAnim"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectConstraintLayout", new String[]{"supportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectFrameLayout", new String[]{"supportBlur", "supportBlurIgnoreFlag"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectImageView", new String[]{"supportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectLinearLayout", new String[]{"supportBlur", "supportBlurIgnoreFlag", "supportGradientBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectListView", new String[]{"supportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectRelativeLayout", new String[]{"supportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectSimpleView", new String[]{"supportBlur", "supportGradientBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectTextView", new String[]{"supportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.utils.QuickSettingsUtils", new String[]{"isSupportScreenSplit", "isSupportSpring"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper", new String[]{"supportBlur", "supportBlurIgnoreFlag", "supportGradientBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.statusbar.panel.background.VivoBackground", new String[]{"enableBlurScale"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.vivoqscenter.settings.VivoQSCenterDBController", new String[]{"enableDragQSCenterFromTop"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.vivoqscenter.tileimpl.VivoSuperQSTileLabeledViewImpl", new String[]{"enableTriggerAmbientLightAnim"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.volume.VivoVolumeDialogImpl", new String[]{"isSupportBlur", "isSupportBlurOrNativeBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.volume.VivoVolumeDialogImpl$BaseDialog", new String[]{"isSupportBlurForRow"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.volume.VivoVolumeDialogImpl$BriefDialog", new String[]{"isSupportBlurForRow"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.volume.VivoVolumeSeekbar", new String[]{"isSupportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.volume.VivoVolumeSeekbarBackground", new String[]{"isSupportBlur"});
        EXACT_METHOD_MAP.put("com.vivo.systemuiplugin.systemui.volume.VivoVolumeSeekbarProgress", new String[]{"isSupportBlur"});

        EXACT_FIELD_MAP.put("com.android.launcher3.config.BaseFlags", new String[]{"ENABLE_CUSTOM_WIDGETS", "ENABLE_HINTS_IN_OVERVIEW"});
        EXACT_FIELD_MAP.put("com.android.quickstep.VivoUpdateMonitor", new String[]{"SUPPORT_SYSUI_STATE_HOME_OVERVIEW"});
        EXACT_FIELD_MAP.put("com.android.quickstep.gesture.GestureConfig", new String[]{"USE_WALLPAPER_REMOTE_ANIM_TARGET"});
        EXACT_FIELD_MAP.put("com.android.quickstep.gesture.otheractivity.MultiGestureCalculator", new String[]{"SUPPORT_SPLIT_SCREEN"});
        EXACT_FIELD_MAP.put("com.android.quickstep.gesture.otheractivity.MultiWindowGestureArea", new String[]{"SHOW_ICON_BACKGROUND", "SHOW_ICON_CONTENT"});
        EXACT_FIELD_MAP.put("com.android.quickstep.gesture.otheractivity.MultiWindowGestureUtil", new String[]{"SUPPORT_SPLIT_SCREEN_GESTURE"});
        EXACT_FIELD_MAP.put("com.android.quickstep.gesture.otheractivity.MultiWindowViewStatus", new String[]{"SHOW_BACKGROUND_AND_ICON"});
        EXACT_FIELD_MAP.put("com.android.quickstep.multiwindow.MultiWindowBtnViewConstants", new String[]{"SHOW_ICON_VIEW_SCALE"});
        EXACT_FIELD_MAP.put("com.android.quickstep.perf.QuickstepFeatureManager", new String[]{"FEATURE_RECENTS"});
        EXACT_FIELD_MAP.put("com.android.quickstep.taskbar.ShowTaskbarTipsController", new String[]{"SHOW_TASKBAR_TIPS"});
        EXACT_FIELD_MAP.put("com.android.quickstep.utils.FeatureUtils", new String[]{"ENABLE_SPLIT_SCREEN_FOR_T", "FEATURE_KEY_NO_ANIMATION_HORIZONTAL_SLIP", "FEATURE_NO_ANIMATION_HORIZONTAL_SWIPE", "FEATURE_SUPPORT_MULTITASK", "FEATURE_SUPPORT_PAIR_TASK", "FEATURE_SUPPORT_SPLIT_SUSPEND", "FEATURE_SUPPORT_UPSLIDE_IN_HIBOARD_DYNAMIC_BLUR", "FEATURE_SUPPORT_VIVO_FREEFORM", "IS_DEFAULT_OFF_FOR_VIVO_FREEFORM", "SHOW_BLUR_WHEN_DOWN"});
        EXACT_FIELD_MAP.put("com.android.systemui.flags.Flags", new String[]{"ENABLE_UNFOLD_STATUS_BAR_ANIMATIONS"});
        EXACT_FIELD_MAP.put("com.android.systemui.statusbar.CommandQueue", new String[]{"FLAG_EXCLUDE_RECENTS_PANEL"});
        EXACT_FIELD_MAP.put("com.android.systemui.unfold.UnfoldTransitionModuleKt", new String[]{"ENABLE_FOLD_TASK_ANIMATIONS"});
        EXACT_FIELD_MAP.put("com.vivo.common.utils.SystemPropertiesFacade", new String[]{"IS_SUPPORTED_BOUNCER_BLUR", "IS_SUPPORTED_KEYBOARD_BLUR", "IS_SUPPORTED_NORMAL_BLUR", "IS_SUPPORTED_ZERO_BLUR", "SUPPORT_NATIVE_BLUR", "SUPPORT_REAL_TIME_BLUR"});
        EXACT_FIELD_MAP.put("com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade", new String[]{"IS_SUPPORTED_NORMAL_BLUR", "IS_SUPPORTED_SPACE_BLUR_3", "IS_SUPPORTED_ZERO_BLUR", "IS_SUPPORT_FREE_DRAG", "SUPPORT_NATIVE_BLUR", "SUPPORT_QS_ICON_SYMBOLS"});
        EXACT_FIELD_MAP.put("com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", new String[]{"SUPPORT_REAL_TIME_BLUR"});
        EXACT_FIELD_MAP.put("com.vivo.systemuiplugin.keyguard.legacy.common.utils.SystemPropertiesFacade", new String[]{"IS_SUPPORT_LAUNCHER_KG_ANIM"});
        EXACT_FIELD_MAP.put("com.vivo.systemuiplugin.keyguard.util.PluginPropertiesFacade", new String[]{"IS_FORBID_ORIGIN_LOCK_SCREEN", "IS_SUPPORT_FREE_DRAG"});
        EXACT_FIELD_MAP.put("com.vivo.systemuiplugin.systemui.qs.utils.QsUtils", new String[]{"SUPPORT_CLEAR_LAUNCHER_SUB"});
        EXACT_FIELD_MAP.put("com.vivo.systemuiplugin.systemui.vivoqscenter.settings.VivoQSCenterDBController", new String[]{"ENABLE_DRAG_QS_CENTER_FROM_TOP"});

        // OriginOS 6 animations, frame blur, folder spring & recents blur properties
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

        // Vivo FtFeature & software capability flags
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
        PROP_BOOL_OVERRIDES.put("vivo.software.clodstart.capture.disable", false);
        PROP_BOOL_OVERRIDES.put("vivo.software.coldicon.disable", false);
        PROP_BOOL_OVERRIDES.put("vivo.software.disable_island", false);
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

        // Integer & Recents live-blur clarity / scrim overrides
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
        PROP_INT_OVERRIDES.put("persist.recents.blurclarity", 85);
        PROP_INT_OVERRIDES.put("persist.recents.blurfgcoloralpha", 28);
        PROP_INT_OVERRIDES.put("persist.vivo.recents.model", 1);
        PROP_INT_OVERRIDES.put("persist.vivo.recents.platform", 1);
        PROP_INT_OVERRIDES.put("ro.vivo.project.ramsize", 12);
        PROP_INT_OVERRIDES.put("sys.vivo.project.ramsize", 12);

        // Flagship device & blur pipeline strings
        PROP_STRING_OVERRIDES.put("persist.vendor.sf.blur.type", "gpu");
        PROP_STRING_OVERRIDES.put("ro.vivo.product.series", "X");
        PROP_STRING_OVERRIDES.put("ro.vivo.device.type", "flagship");
        PROP_STRING_OVERRIDES.put("ro.vivo.product.model", "V2405A");
        PROP_STRING_OVERRIDES.put("ro.vivo.product.release.name", "X200 Pro");
        PROP_STRING_OVERRIDES.put("persist.recents.blurclarity", "85");
        PROP_STRING_OVERRIDES.put("persist.recents.blurfgcoloralpha", "28");
        PROP_STRING_OVERRIDES.put("persist.vivo.recents.model", "1");
        PROP_STRING_OVERRIDES.put("persist.vivo.recents.platform", "1");
        PROP_STRING_OVERRIDES.put("ro.vivo.project.ramsize", "12");
        PROP_STRING_OVERRIDES.put("sys.vivo.project.ramsize", "12");

        // FtFeature attributes
        FT_ATTR_OVERRIDES.put("vivo.software.realtimeblur:version", "3");

        // Probe-discovered Vivo OriginOS 6 gatekeepers
        FT_ATTR_OVERRIDES.put("vivo.software.windowdeformblur:support_blur", "1");
        FT_ATTR_OVERRIDES.put("vivo.software.upslide.back.hiboard:is_support_realblur", "1");
        PROP_STRING_OVERRIDES.put("persist.vivo.recents.draglayer.hide", "0");
        PROP_INT_OVERRIDES.put("persist.vivo.recents.draglayer.hide", 0);
        PROP_STRING_OVERRIDES.put("persist.vivo.recents.hiboard.alpha.content", "1");
        PROP_INT_OVERRIDES.put("persist.vivo.recents.hiboard.alpha.content", 1);
        PROP_INT_OVERRIDES.put("persist.vivo.support.lra", 1);
        PROP_STRING_OVERRIDES.put("persist.vivo.support.lra", "1");
        PROP_BOOL_OVERRIDES.put("vivo.software.floatingwindowlist", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.spacesystem", true);
        PROP_BOOL_OVERRIDES.put("vivo.software.immersive.v2", true);
        PROP_BOOL_OVERRIDES.put("persist.wm.debug.vivofreeform_fluid_scale", true);

        // Decoded R8-obfuscated boolean gatekeepers
        EXACT_R8_TRUE_MAP.put("com.android.quickstep.gesture.TransitionBlurType", new String[]{"isAllScreenDynamicBlur", "isOnlyRecentsDynamicBlur", "isOnlyRecentsStaticBlur"});
        EXACT_R8_TRUE_MAP.put("com.android.quickstep.views.DynamicBlurHelper", new String[]{"isHeld"});
        EXACT_R8_TRUE_MAP.put("com.bbk.launcher2.environment.LauncherEnvironmentManagerMain", new String[]{"N5", "Q", "Qa", "Ra", "Va", "g9", "h9", "ma", "x0"});
        EXACT_R8_TRUE_MAP.put("com.bbk.launcher2.launcherBasic.blur.NewSlideAndLayoutBlurView", new String[]{"gdg"});
        EXACT_R8_TRUE_MAP.put("com.originui.core.blur.VBlurParams", new String[]{"isNeedCustomMaterial", "isUseMaterialGradient"});
        EXACT_R8_TRUE_MAP.put("com.originui.core.utils.VBlurUtils", new String[]{"gdq", "gdu", "getGlobalBlurEnabled", "getGlobalViewBlurEnabled", "isNightMode", "isOriginUiSupportBlur", "isSupportTransparentColor", "isSystemBlurSwitchOpened", "isSystemSupportBlur", "p", "t"});


        FT_ATTR_OVERRIDES.put("vivo.software.originui.feature:version", "6");
        FT_ATTR_OVERRIDES.put("vivo.software.systemeffect:version", "3");

        // Settings.System / Settings.Secure / Settings.Global overrides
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

    private static volatile boolean sGlobalHooksInstalled = false;

    private static boolean isMasterEnabled(ContentResolver cr) {
        if (cr == null) return true;
        try {
            return Settings.Global.getInt(cr, GLOBAL_ENABLE_KEY, 1) != 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void logProbeOnce(String pkg, String probe) {
        String key = pkg + "|" + probe;
        if (LOGGED_PROBES.size() < 80 && LOGGED_PROBES.add(key)) {
            XposedBridge.log(TAG + " [probe:" + pkg + "] " + probe);
        }
    }

    private static void installGlobalHooks(final String pkg) {
        if (sGlobalHooksInstalled) return;
        sGlobalHooksInstalled = true;

        Class<?> spCls = XposedHelpers.findClassIfExists("android.os.SystemProperties", null);
        if (spCls != null) {
            try {
                XposedBridge.hookAllMethods(spCls, "get", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if (PROP_STRING_OVERRIDES.containsKey(key)) {
                                param.setResult(PROP_STRING_OVERRIDES.get(key));
                            } else if (key.contains("vivo") || key.contains("blur") || key.contains("recent") || key.contains("launcher") || key.contains("anim")) {
                                logProbeOnce(pkg, "SP.get(" + key + ")=" + param.getResult());
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(spCls, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if (PROP_BOOL_OVERRIDES.containsKey(key)) {
                                param.setResult(PROP_BOOL_OVERRIDES.get(key));
                            } else if (key.contains("vivo") || key.contains("blur") || key.contains("recent") || key.contains("launcher") || key.contains("anim")) {
                                logProbeOnce(pkg, "SP.getBoolean(" + key + ")=" + param.getResult());
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(spCls, "getInt", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if (PROP_INT_OVERRIDES.containsKey(key)) {
                                param.setResult(PROP_INT_OVERRIDES.get(key));
                            } else if (key.contains("vivo") || key.contains("blur") || key.contains("recent") || key.contains("launcher") || key.contains("anim")) {
                                logProbeOnce(pkg, "SP.getInt(" + key + ")=" + param.getResult());
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?> ftCls = XposedHelpers.findClassIfExists("android.util.FtFeature", null);
        if (ftCls != null) {
            try {
                XposedBridge.hookAllMethods(ftCls, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args == null) return;
                        for (Object arg : param.args) {
                            if (arg instanceof String) {
                                String feat = (String) arg;
                                logProbeOnce(pkg, "FtFeature(" + feat + ")=" + param.getResult());
                                if (PROP_BOOL_OVERRIDES.containsKey(feat)) {
                                    param.setResult(PROP_BOOL_OVERRIDES.get(feat));
                                    return;
                                }
                                String low = feat.toLowerCase();
                                if ((low.contains("blur") || low.contains("originui")
                                        || low.contains("recents") || low.contains("multitask")
                                        || low.contains("freeform") || low.contains("spring")
                                        || low.contains("smarticon") || low.contains("effect"))
                                        && !low.contains("disable") && !low.contains("forbid")) {
                                    param.setResult(true);
                                    return;
                                }
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(ftCls, "getFeatureAttribute", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 2) {
                            String f = String.valueOf(param.args[0]);
                            String a = String.valueOf(param.args[1]);
                            String k = f + ":" + a;
                            logProbeOnce(pkg, "FtAttr(" + k + ")=" + param.getResult());
                            if (FT_ATTR_OVERRIDES.containsKey(k)) {
                                param.setResult(FT_ATTR_OVERRIDES.get(k));
                            } else if (a.equals("support_blur") || a.equals("is_support_realblur")) {
                                param.setResult("1");
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        Class<?>[] settingsClasses = new Class<?>[]{
                Settings.System.class,
                Settings.Secure.class,
                Settings.Global.class
        };
        for (final Class<?> sc : settingsClasses) {
            try {
                XposedBridge.hookAllMethods(sc, "getInt", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 2 && param.args[1] instanceof String) {
                            ContentResolver cr = param.args[0] instanceof ContentResolver ? (ContentResolver) param.args[0] : null;
                            String name = (String) param.args[1];
                            if (SETTINGS_INT_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                                param.setResult(SETTINGS_INT_OVERRIDES.get(name));
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(sc, "getFloat", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 2 && param.args[1] instanceof String) {
                            ContentResolver cr = param.args[0] instanceof ContentResolver ? (ContentResolver) param.args[0] : null;
                            String name = (String) param.args[1];
                            if (SETTINGS_FLOAT_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                                param.setResult(SETTINGS_FLOAT_OVERRIDES.get(name));
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(sc, "getString", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 2 && param.args[1] instanceof String) {
                            ContentResolver cr = param.args[0] instanceof ContentResolver ? (ContentResolver) param.args[0] : null;
                            String name = (String) param.args[1];
                            if (SETTINGS_STRING_OVERRIDES.containsKey(name) && isMasterEnabled(cr)) {
                                param.setResult(SETTINGS_STRING_OVERRIDES.get(name));
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        // 4. Hook SharedPreferencesImpl for cached launcher/recents preferences
        Class<?> spImplCls = XposedHelpers.findClassIfExists("android.app.SharedPreferencesImpl", null);
        if (spImplCls != null) {
            try {
                XposedBridge.hookAllMethods(spImplCls, "getInt", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String name = (String) param.args[0];
                            if (SETTINGS_INT_OVERRIDES.containsKey(name)) {
                                param.setResult(SETTINGS_INT_OVERRIDES.get(name));
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(spImplCls, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String name = (String) param.args[0];
                            if (SETTINGS_INT_OVERRIDES.containsKey(name)) {
                                param.setResult(SETTINGS_INT_OVERRIDES.get(name) != 0);
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }


        // 5. Unlock framework cross-window blur & Vivo FtBuild flagship tier
        Class<?> wmCls = XposedHelpers.findClassIfExists("android.view.WindowManager", null);
        if (wmCls != null) {
            try {
                XposedBridge.hookAllMethods(wmCls, "isCrossWindowBlurEnabled", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(true);
                    }
                });
            } catch (Throwable ignored) {}
        }
        Class<?> ftBuildCls = XposedHelpers.findClassIfExists("android.os.FtBuild", null);
        if (ftBuildCls != null) {
            try {
                XposedBridge.hookAllMethods(ftBuildCls, "getTierLevel", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(1);
                    }
                });
            } catch (Throwable ignored) {}
            try {
                XposedBridge.hookAllMethods(ftBuildCls, "isFlagship", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(true);
                    }
                });
            } catch (Throwable ignored) {}
        }

    private static int applyExactHooks(ClassLoader cl, String label) {
        int hookedCount = 0;

        for (Map.Entry<String, String[]> entry : EXACT_METHOD_MAP.entrySet()) {
            String cn = entry.getKey();
            Class<?> cls = null;
            try {
                cls = Class.forName(cn, false, cl);
            } catch (Throwable ignored) {}
            if (cls == null) continue;

            Set<String> targetNames = new HashSet<>(Arrays.asList(entry.getValue()));
            for (Method m : cls.getDeclaredMethods()) {
                try {
                    if (m.getReturnType() != boolean.class) continue;
                    String mn = m.getName();
                    if (!targetNames.contains(mn)) continue;
                    if (TRUE_BOOL_METHODS.contains(mn)) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                param.setResult(true);
                            }
                        });
                        hookedCount++;
                    } else if (FALSE_BOOL_METHODS.contains(mn)) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                param.setResult(false);
                            }
                        });
                        hookedCount++;
                    }
                } catch (Throwable ignored) {}
            }
        }

        for (Map.Entry<String, String[]> entry : EXACT_FIELD_MAP.entrySet()) {
            String cn = entry.getKey();
            Class<?> cls = null;
            try {
                cls = Class.forName(cn, false, cl);
            } catch (Throwable ignored) {}
            if (cls == null) continue;

            Set<String> targetFields = new HashSet<>(Arrays.asList(entry.getValue()));
            for (Field f : cls.getDeclaredFields()) {
                try {
                    if (!Modifier.isStatic(f.getModifiers()) || f.getType() != boolean.class) continue;
                    String fn = f.getName();
                    if (!targetFields.contains(fn)) continue;
                    f.setAccessible(true);
                    if (TRUE_STATIC_FIELDS.contains(fn)) {
                        f.setBoolean(null, true);
                        hookedCount++;
                    } else if (FALSE_STATIC_FIELDS.contains(fn)) {
                        f.setBoolean(null, false);
                        hookedCount++;
                    }
                } catch (Throwable ignored) {}
            }
        }


        for (Map.Entry<String, String[]> entry : EXACT_R8_TRUE_MAP.entrySet()) {
            Class<?> cls = null;
            try { cls = Class.forName(entry.getKey(), false, cl); } catch (Throwable ignored) {}
            if (cls == null) continue;
            Set<String> tNames = new HashSet<>(Arrays.asList(entry.getValue()));
            for (Method m : cls.getDeclaredMethods()) {
                try {
                    if (m.getReturnType() == boolean.class && tNames.contains(m.getName())) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                param.setResult(true);
                            }
                        });
                        hookedCount++;
                    }
                } catch (Throwable ignored) {}
            }
        }
        for (Map.Entry<String, String[]> entry : EXACT_R8_FALSE_MAP.entrySet()) {
            Class<?> cls = null;
            try { cls = Class.forName(entry.getKey(), false, cl); } catch (Throwable ignored) {}
            if (cls == null) continue;
            Set<String> fNames = new HashSet<>(Arrays.asList(entry.getValue()));
            for (Method m : cls.getDeclaredMethods()) {
                try {
                    if (m.getReturnType() == boolean.class && fNames.contains(m.getName())) {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                param.setResult(false);
                            }
                        });
                        hookedCount++;
                    }
                } catch (Throwable ignored) {}
            }
        }

        return hookedCount;
    }

    private static void patchClassLoader(ClassLoader cl, String label) {
        if (cl == null || !PATCHED_CLS.add(cl)) return;
        int count = applyExactHooks(cl, label);
        XposedBridge.log(TAG + ": patched " + label + " (exactHooks=" + count + ")");
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) return;
        final String pkg = lpparam.packageName;
        if (!TARGET_PACKAGES.contains(pkg)) return;

        installGlobalHooks(pkg);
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
