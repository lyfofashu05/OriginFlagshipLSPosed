package com.lyfofashu05.originflagship;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.ImageView;
import android.widget.TextView;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.graphics.Outline;
import android.os.Build;
import android.view.ViewOutlineProvider;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class OriginFlagshipHook implements IXposedHookZygoteInit, IXposedHookLoadPackage {

    public static final String KEY_ENABLED = "origin_flagship_enabled";
    public static final String KEY_APPLIED_AT = "origin_flagship_applied_at";
    public static final String KEY_LAST_LOG = "origin_flagship_last_log";

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final StringBuilder GLOBAL_LOG = new StringBuilder();
    private static volatile Context sSysUiContext = null;

    private static final String[] FACADE_CLASSES = {
            "com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade",
            "com.vivo.common.utils.SystemPropertiesFacade",
            "com.vivo.blur.VivoMaterialBlurDelegator",
            "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator",
            "com.vivo.island.animation.IslandAnimConfigsCommon",
            "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial"
    };

    private static final String[] TRUE_FIELDS = {
            "SUPPORT_NATIVE_BLUR",
            "SUPPORT_REAL_TIME_BLUR",
            "sIsRealtimeBlurEnhanced",
            "IS_SUPPORTED_NORMAL_BLUR",
            "IS_SUPPORTED_BOUNCER_BLUR",
            "IS_SUPPORTED_KEYBOARD_BLUR",
            "SUPPORT_ISLAND",
            "SUPPORT_G2",
            "SUPPORT_FULL_AOD",
            "sIsBlurSupported",
            "sIsGlassSupported"
    };

    private static final String[] FALSE_FIELDS = {
            "IS_SUPPORTED_ZERO_BLUR",
            "PRODUCT_VIVO_LOW_RAM",
            "DISABLE_UNLOCK_ANIM"
    };

    @Override
    public void initZygote(StartupParam startupParam) {
        try {
            Class<?> ftBuild = XposedHelpers.findClassIfExists("android.os.FtBuild", null);
            if (ftBuild != null) hookIntMethod(ftBuild, "getTierLevel", 1);
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(
                    ActivityManager.class,
                    "isHighEndGfx",
                    XC_MethodReplacement.returnConstant(true)
            );
        } catch (Throwable ignored) {}

        try {
            Class<?> sysProps = XposedHelpers.findClassIfExists("android.os.SystemProperties", null);
            if (sysProps != null) {
                XposedBridge.hookAllMethods(sysProps, "get", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.system.vivo.tierlevel".equals(k)) param.setResult("1");
                        else if ("ro.vivo.product.series".equals(k)) param.setResult("X");
                        else if ("ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "persist.sys.add_blurnoise_supported".equals(k)
                                || "persist.sys.enable_third_blur".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) param.setResult("1");
                        else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)) param.setResult("0");
                        else if ("persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.sys.static_blur_mode".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) param.setResult("false");
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.system.vivo.tierlevel".equals(k)
                                || "ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) param.setResult(1);
                        else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)) param.setResult(0);
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "persist.blur.GPU.enable".equals(k)) param.setResult(true);
                        else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)
                                || "persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.sys.static_blur_mode".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) param.setResult(false);
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> ftFeature = XposedHelpers.findClassIfExists("android.util.FtFeature", null);
            if (ftFeature != null) {
                XposedBridge.hookAllMethods(ftFeature, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String key = String.valueOf(param.args[0]).toLowerCase();
                        if (key.contains("blur") || key.contains("island")
                                || key.contains("glass") || key.contains("full_aod")
                                || key.contains("wave") || key.contains("flash")) {
                            param.setResult(true);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void flushLogToSettings() {
        Context ctx = sSysUiContext;
        if (ctx == null) return;
        try {
            Settings.Global.putString(ctx.getContentResolver(), KEY_APPLIED_AT, String.valueOf(System.currentTimeMillis()));
            Settings.Global.putString(ctx.getContentResolver(), KEY_LAST_LOG, GLOBAL_LOG.toString());
        } catch (Throwable ignored) {}
    }

    private static void styleSliderViews(Object seekBar, ClassLoader cl) {
        if (seekBar == null) return;
        float radius = 48f;
        try {
            int r = XposedHelpers.getIntField(seekBar, "mRealRadius");
            if (r > 0) radius = r;
        } catch (Throwable ignored) {}

        // 1. Keep active fill CRISP SOLID WHITE
        try {
            Object progObj = XposedHelpers.getObjectField(seekBar, "mProgressView");
            if (progObj instanceof View) {
                View progView = (View) progObj;
                try { XposedHelpers.callMethod(progView, "clearBlurBg"); } catch (Throwable ignored) {}
                GradientDrawable fill = new GradientDrawable();
                fill.setColor(0xEBFFFFFF);
                fill.setCornerRadius(radius);
                progView.setBackground(fill);
                progView.setAlpha(1.0f);
                progView.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {}

        // 2. Make slider track background clean frosted glass (no muddy grey tint in light mode)
        try {
            Object bgObj = XposedHelpers.getObjectField(seekBar, "mBackgroundView");
            if (bgObj instanceof View) {
                View bgView = (View) bgObj;
                GradientDrawable track = new GradientDrawable();
                track.setColor(0x22FFFFFF);
                track.setCornerRadius(radius);
                track.setStroke(1, 0x2AFFFFFF);
                bgView.setBackground(track);
                applyNativeBlur(bgView, cl, radius, 0.16f);
            }
        } catch (Throwable ignored) {}
    }

    private static void applyNativeBlur(View target, ClassLoader cl, float radiusPx, float alpha) {
        if (target == null || cl == null) return;
        try {
            Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
            if (vBlurUtils != null) {
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurEffect", target, 1);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialAlpha", target, alpha);
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurCornerRadius", target, radiusPx);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialG2Style", target, true);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isInsideMixMusicCard(View v) {
        if (v == null) return false;
        String cls = v.getClass().getName();
        if (cls.equals("s1.k") || cls.equals("s1.p")) return true;
        try {
            if (v.getId() != View.NO_ID && v.getResources() != null) {
                String resName = v.getResources().getResourceEntryName(v.getId());
                if ("media_parent".equals(resName) || "panel_card".equals(resName)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void makeMixMusicContainerGlassy(View container, ClassLoader cl) {
        if (container == null) return;
        float radiusPx = 62f;
        try {
            stripMusicChildBackgrounds(container, 0);

            GradientDrawable glassBg = new GradientDrawable();
            glassBg.setColor(0x24FFFFFF);
            glassBg.setCornerRadius(radiusPx);
            glassBg.setStroke(2, 0x30FFFFFF);
            container.setBackground(glassBg);
            applyNativeBlur(container, cl, radiusPx, 0.18f);
        } catch (Throwable ignored) {}
    }

    private static void stripMusicChildBackgrounds(View v, int depth) {
        if (v == null || depth > 5) return;
        if (depth > 0) {
            String cls = v.getClass().getName();
            if (cls.equals("s1.k") || cls.equals("s1.p") || v instanceof ViewGroup) {
                if (v.getBackground() != null) {
                    v.setBackground(null);
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                stripMusicChildBackgrounds(vg.getChildAt(i), depth + 1);
            }
        }
    }

    private static void scheduleMusicGlass(final View container, final ClassLoader cl) {
        if (container == null) return;
        Runnable r = () -> makeMixMusicContainerGlassy(container, cl);
        container.post(r);
        container.postDelayed(r, 150);
        container.postDelayed(r, 500);
        container.postDelayed(r, 1200);
    }

    private static boolean isLightColor(int color) {
        return Color.red(color) > 200 && Color.green(color) > 200 && Color.blue(color) > 200;
    }

    private static void clampDarkMasksOnly(Object obj) {
        if (obj == null) return;
        try {
            Field c1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor1");
            Field f1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity1");
            if (f1 != null && (c1 == null || !isLightColor(c1.getInt(obj)))) {
                if (f1.getFloat(obj) > 0.20f) f1.setFloat(obj, 0.12f);
            }
            Field c2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor2");
            Field f2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity2");
            if (f2 != null && (c2 == null || !isLightColor(c2.getInt(obj)))) {
                if (f2.getFloat(obj) > 0.22f) f2.setFloat(obj, 0.14f);
            }
            Field c3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor3");
            Field f3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity3");
            if (f3 != null && (c3 == null || !isLightColor(c3.getInt(obj)))) {
                if (f3.getFloat(obj) > 0.18f) f3.setFloat(obj, 0.08f);
            }
        } catch (Throwable ignored) {}
    }

    private static void patchClassLoader(final ClassLoader cl, final String source) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        int fieldCount = 0;
        int hookCount = 0;

        for (String clsName : FACADE_CLASSES) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            for (String f : TRUE_FIELDS) {
                try { XposedHelpers.setStaticBooleanField(cls, f, true); fieldCount++; } catch (Throwable ignored) {}
            }
            for (String f : FALSE_FIELDS) {
                try { XposedHelpers.setStaticBooleanField(cls, f, false); fieldCount++; } catch (Throwable ignored) {}
            }
            try { XposedHelpers.setStaticObjectField(cls, "PRODUCT_SERIES", "X"); fieldCount++; } catch (Throwable ignored) {}
        }

        // 1. SLIDERS: Solid white fill + clean frosted glass track
        Class<?> qsSeekBar = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoQsSeekBar", cl
        );
        if (qsSeekBar != null) {
            for (String mName : new String[]{"addChildrenView", "updateColor", "updateBg", "updateProgress", "onAttachedToWindow"}) {
                try {
                    XposedBridge.hookAllMethods(qsSeekBar, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            styleSliderViews(param.thisObject, cl);
                        }
                    });
                    hookCount++;
                } catch (Throwable ignored) {}
            }
        }

        // 2. 2x2 QS MUSIC & 2x4 NOTIF MUSIC (com.vivo.musicwidgetmix views: s1.k, s1.p, media_parent)
        String[] musicContainers = {
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoQsMixMusicContainer",
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoQs2x4MixMusicContainer"
        };
        for (String mcName : musicContainers) {
            Class<?> mcCls = XposedHelpers.findClassIfExists(mcName, cl);
            if (mcCls == null) continue;
            for (String mName : new String[]{"onAttachedToWindow", "setMixWidgetView", "addMixWidgetView"}) {
                try {
                    XposedBridge.hookAllMethods(mcCls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View) {
                                scheduleMusicGlass((View) param.thisObject, cl);
                            }
                        }
                    });
                    hookCount++;
                } catch (Throwable ignored) {}
            }
        }

        // Prevent s1.k, s1.p, media_parent, panel_card from repainting opaque dark grey on track/state updates
        if (source.endsWith(":main") || source.startsWith("com.vivo.musicwidgetmix")) {
            try {
                XposedBridge.hookAllMethods(View.class, "setBackground", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View && isInsideMixMusicCard((View) param.thisObject)) {
                            if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                                param.args[0] = null;
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(View.class, "setBackgroundColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View && isInsideMixMusicCard((View) param.thisObject)) {
                            if (param.args != null && param.args.length > 0) {
                                param.args[0] = Color.TRANSPARENT;
                            }
                        }
                    }
                });
                hookCount += 2;
            } catch (Throwable ignored) {}
        }

        Class<?> musicBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoMixMusicBlurController", cl);
        if (musicBlurCtrl != null) {
            hookCount += hookBooleanMethod(musicBlurCtrl, "supportMaterialBlur", true);
            hookCount += hookBooleanMethod(musicBlurCtrl, "isBlurNotifDownshift", false);
        }

        // 3. TOP 3 HEADER BUTTONS (mGroupId=32) & DARK MASK CLAMPING
        Class<?> blurDelegator = XposedHelpers.findClassIfExists("com.vivo.blur.VivoMaterialBlurDelegator", cl);
        if (blurDelegator != null) {
            try {
                XposedBridge.hookAllMethods(blurDelegator, "setMaterialDarkenPercent", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null) {
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float) param.args[i] = 0.0f;
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(blurDelegator, "setMaterialGrayRatio", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null) {
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float) param.args[i] = 0.0f;
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(blurDelegator, "setMaterialCustomized", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null) return;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof Float) {
                                float v = (Float) param.args[i];
                                if (v >= 0.25f && v <= 0.65f) param.args[i] = 0.12f;
                            }
                        }
                    }
                });
                hookCount += 3;
            } catch (Throwable ignored) {}
        }

        Class<?> materialParams = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoThreeLayerMaterialParams", cl
        );
        if (materialParams != null) {
            XposedBridge.hookAllConstructors(materialParams, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    clampDarkMasksOnly(param.thisObject);
                }
            });
            hookCount++;
        }

        // 4. SystemPropertiesFacade & Core Blur Gates
        Class<?> pluginFacade = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade", cl
        );
        if (pluginFacade != null) {
            String[] enableMethods = {
                    "supportAtomIsland", "enableQSHwLayer", "enableQsHardwareOptimize",
                    "enableSuperQSEditOpt", "fullUsageForRightSpace", "isFeatureForOS3_1",
                    "canShowBoostMode", "isSupportQsIconSymbols", "isSupportNightPear",
                    "supportFlashChargeEffect", "isSupportWireless", "isSupport80wOrAbove",
                    "isSupport200wOrAbove"
            };
            for (String em : enableMethods) hookCount += hookBooleanMethod(pluginFacade, em, true);

            String[] disableMethods = {
                    "isLowPerformanceDevice", "isNotSupportTimeAnimation", "isNotRunCustomizerAnim",
                    "isQs2x2MusicDefaultClose", "disableDecimalChargeAnim", "shouldHideSilentTile",
                    "isOptimizeFor4G", "isOptimizeFor6G", "isIslandTextVibrancyEffectDisableDevices",
                    "shouldDisablePickupCodeAnim", "isNotSupportOutBatteryPercentage"
            };
            for (String dm : disableMethods) hookCount += hookBooleanMethod(pluginFacade, dm, false);
            hookCount += hookIntMethod(pluginFacade, "getPerformanceLevel", 1);
        }

        Class<?> qsCenterWin = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.vivoqscenter.QSCenterWindowView", cl
        );
        if (qsCenterWin != null) hookCount += hookBooleanMethod(qsCenterWin, "isSupportQSMaterial", true);

        Class<?> superQsPanel = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.vivoqscenter.VivoSuperQSPanel", cl
        );
        if (superQsPanel != null) hookCount += hookBooleanMethod(superQsPanel, "isShowGradientBlur", true);

        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            hookCount += hookBooleanMethod(vBlurUtils, "isOriginUiSupportBlur", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSystemSupportBlur", true);
            hookCount += hookBooleanMethod(vBlurUtils, "getGlobalBlurEnabled", true);
            hookCount += hookBooleanMethod(vBlurUtils, "getGlobalViewBlurEnabled", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSystemBlurSwitchOpened", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSupportTransparentColor", true);
        }

        String[] effectViewClasses = {
                "com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectConstraintLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectFrameLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectImageView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectSimpleView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectTextView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectListView",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectRelativeLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectLinearLayout",
                "com.vivo.systemuiplugin.common_control.blur.CommonControlBlurHelper",
                "com.vivo.systemuiplugin.common.config.VivoCustomizedConfig",
                "com.vivo.systemuiplugin.systemui.animation.OriginOSAnimationController",
                "com.vivo.systemuiplugin.android.systemui.qs.paneltile.VivoPanelTileViewImpl",
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoDetailCoverView",
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoFocusDetailItemView"
        };
        for (String evName : effectViewClasses) {
            Class<?> evCls = XposedHelpers.findClassIfExists(evName, cl);
            if (evCls == null) continue;
            hookCount += hookBooleanMethod(evCls, "supportBlur", true);
            hookCount += hookBooleanMethod(evCls, "supportBlurIgnoreFlag", true);
            hookCount += hookBooleanMethod(evCls, "supportGradientBlur", true);
            hookCount += hookBooleanMethod(evCls, "isBlurEnable", true);
            hookCount += hookBooleanMethod(evCls, "shouldUseVivoBlur", true);
            hookCount += hookBooleanMethod(evCls, "shouldUseBlurEffect", true);
            hookCount += hookBooleanMethod(evCls, "colorSupportBlur", true);
            hookCount += hookBooleanMethod(evCls, "isRealtimeBlurSwitchEnable", true);
        }

        Class<?> clockCompanion = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial$Companion", cl
        );
        if (clockCompanion != null) {
            hookCount += hookBooleanMethod(clockCompanion, "isGlassSupported", true);
            hookCount += hookBooleanMethod(clockCompanion, "isBlurSupported", true);
            hookCount += hookBooleanMethod(clockCompanion, "initGlassSupported", true);
        }

        String[] blurUtilClasses = {
                "com.android.systemui.statusbar.BlurUtils",
                "com.android.systemui.shared.system.BlurUtils"
        };
        for (String buName : blurUtilClasses) {
            Class<?> buCls = XposedHelpers.findClassIfExists(buName, cl);
            if (buCls == null) continue;
            for (Method m : buCls.getDeclaredMethods()) {
                if (m.getReturnType() == boolean.class
                        && m.getParameterCount() == 0
                        && m.getName().toLowerCase().contains("supportsblursonwindows")) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true));
                    hookCount++;
                }
            }
        }

        if (fieldCount > 0 || hookCount > 0) {
            String msg = source + "(fields=" + fieldCount + ",hooks=" + hookCount + ")";
            XposedBridge.log("OriginFlagshipHook -> " + msg);
            synchronized (GLOBAL_LOG) {
                if (GLOBAL_LOG.length() > 0) GLOBAL_LOG.append(" | ");
                GLOBAL_LOG.append(msg);
            }
            flushLogToSettings();
        }
    }

    private static int hookBooleanMethod(Class<?> cls, String name, boolean result) {
        int count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getReturnType() == boolean.class) {
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                count++;
            }
        }
        return count;
    }

    private static int hookIntMethod(Class<?> cls, String name, int result) {
        int count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getReturnType() == int.class) {
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                count++;
            }
        }
        return count;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam != null && lpparam.packageName != null
                && !"com.vivo.musicwidgetmix".equals(lpparam.packageName)
                && ("com.android.launcher3".equals(lpparam.packageName)
                        || "com.bbk.launcher2".equals(lpparam.packageName)
                        || "com.me.originclock".equals(lpparam.packageName)
                        || lpparam.packageName.startsWith("com.vivo.")
                        || lpparam.packageName.startsWith("com.bbk."))) {
            hookStockVivoWidgetBlurGates(lpparam.packageName, lpparam.classLoader);
        }
        if (lpparam != null && lpparam.packageName != null) {
            if ("com.vivo.musicwidgetmix".equals(lpparam.packageName)) {
                return;
            }
            if (isVivoWidgetPackage(lpparam.packageName)) {
                handleWidgetPackageBlur(lpparam);
                return;
            }
        }
        final String pkg = lpparam.packageName;
        final boolean isTarget = "android".equals(pkg)
                || "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.vivo.musicwidgetmix".equals(pkg)
                || "com.android.launcher3".equals(pkg)
                || "com.bbk.launcher2".equals(pkg);

        if (!isTarget) return;

        patchClassLoader(lpparam.classLoader, pkg + ":main");

        if ("com.android.systemui".equals(pkg)) {
            try {
                Class<?> ctxWrapper = XposedHelpers.findClassIfExists(
                        "com.android.systemui.shared.plugins.PluginActionManager$PluginContextWrapper",
                        lpparam.classLoader
                );
                if (ctxWrapper != null) {
                    XposedBridge.hookAllMethods(ctxWrapper, "getClassLoader", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof ClassLoader) {
                                patchClassLoader((ClassLoader) res, "SystemUIPlugin:ctx");
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            try {
                Class<?> pluginFactory = XposedHelpers.findClassIfExists(
                        "com.android.systemui.shared.plugins.PluginInstance$PluginFactory",
                        lpparam.classLoader
                );
                if (pluginFactory != null) {
                    XposedBridge.hookAllMethods(pluginFactory, "createPluginContext", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (res instanceof Context) {
                                patchClassLoader(((Context) res).getClassLoader(), "SystemUIPlugin:factory");
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}

            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    sSysUiContext = (Context) param.thisObject;
                    flushLogToSettings();
                }
            });
        }
    }

    private static boolean isVivoWidgetPackage(String pkg) {
        return "com.vivo.musicmixcard".equals(pkg)
                || "com.vivo.card".equals(pkg)
                || "com.vivo.cardstore".equals(pkg)
                || "com.vivo.hiboard".equals(pkg)
                || "com.vivo.widgetweather".equals(pkg)
                || "com.vivo.healthwidget".equals(pkg)
                || "com.vivo.timerwidget".equals(pkg)
                || "com.vivo.countdownwidget".equals(pkg)
                || "com.vivo.widget.cleanspeed".equals(pkg)
                || "com.vivo.widget.gallery".equals(pkg);
    }

    private static void handleWidgetPackageBlur(XC_LoadPackage.LoadPackageParam lpparam) {
        ClassLoader cl = lpparam.classLoader;
        int hooks = 0;

        // 1. Spoof flagship platform/series/non-lowram inside widget processes ONLY
        //    (SuperCard checks ro.vivo.product.platform, HiBoard checks ro.vivo.product.series,
        //     VivoMusicMixCard checks ro.vivo.oem.lowram4)
        Class<?> spCls = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
        if (spCls != null) {
            try {
                XposedBridge.hookAllMethods(spCls, "get", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if ("ro.vivo.product.platform".equals(key)) {
                                param.setResult("SM8650");
                            } else if ("ro.vivo.product.series".equals(key)) {
                                param.setResult("X");
                            } else if ("ro.vivo.oem.lowram4".equals(key)
                                    || "persist.vivo.opsz.lowram".equals(key)
                                    || "persist.sys.disable_glass_blur".equals(key)
                                    || "persist.sys.disable_blur_view".equals(key)
                                    || "persist.sys.static_blur_mode".equals(key)) {
                                param.setResult("false");
                            } else if ("ro.surface_flinger.supports_background_blur".equals(key)
                                    || "persist.sys.background_blur_supported".equals(key)
                                    || "persist.sys.dynamic_blur_enabled".equals(key)
                                    || "persist.sys.enable_third_blur".equals(key)) {
                                param.setResult("1");
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(spCls, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if ("ro.vivo.oem.lowram4".equals(key)
                                    || "persist.vivo.opsz.lowram".equals(key)
                                    || "persist.sys.disable_glass_blur".equals(key)
                                    || "persist.sys.disable_blur_view".equals(key)
                                    || "persist.sys.static_blur_mode".equals(key)) {
                                param.setResult(false);
                            } else if ("ro.surface_flinger.supports_background_blur".equals(key)
                                    || "persist.sys.background_blur_supported".equals(key)
                                    || "persist.sys.dynamic_blur_enabled".equals(key)
                                    || "persist.sys.enable_third_blur".equals(key)) {
                                param.setResult(true);
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. Spoof FtFeature blur/glass feature checks inside widget processes
        Class<?> ftCls = XposedHelpers.findClassIfExists("android.util.FtFeature", cl);
        if (ftCls != null) {
            try {
                XposedBridge.hookAllMethods(ftCls, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String feat = ((String) param.args[0]).toLowerCase();
                            if (feat.contains("blur") || feat.contains("glass") || feat.contains("material") || feat.contains("card")) {
                                param.setResult(true);
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Enable VBlurUtils & VivoBlurView inside widget processes
        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            hooks += hookBooleanMethod(vBlurUtils, "isOriginUiSupportBlur", true);
            hooks += hookBooleanMethod(vBlurUtils, "isSystemSupportBlur", true);
            hooks += hookBooleanMethod(vBlurUtils, "getGlobalBlurEnabled", true);
            hooks += hookBooleanMethod(vBlurUtils, "getGlobalViewBlurEnabled", true);
            hooks += hookBooleanMethod(vBlurUtils, "isSystemBlurSwitchOpened", true);
            hooks += hookBooleanMethod(vBlurUtils, "isSupportTransparentColor", true);
        }

        String[] widgetBlurViews = {
                "com.vivo.blur.VivoBlurView",
                "com.vivo.blur.VivoNativeBlurView",
                "com.vivo.vivoblurview.RealtimeBlurView",
                "com.vivo.common.widget.BlurRenderView"
        };
        for (String clsName : widgetBlurViews) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            hooks += hookBooleanMethod(cls, "isBlurEnable", true);
            hooks += hookBooleanMethod(cls, "isSupportBlur", true);
            hooks += hookBooleanMethod(cls, "supportBlur", true);
        }

        if (hooks > 0) {
            XposedBridge.log("OriginFlagshipHook -> widget:" + lpparam.packageName + "(hooks=" + hooks + ")");
        }
    }




    private static final java.util.Set<View> BLURRED_WIDGET_CARDS =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private static volatile boolean sWidgetBgGuardInstalled = false;

    private static View findWidgetCardContainer(AppWidgetHostView host) {
        if (host.getChildCount() == 0) return null;
        View root = host.getChildAt(0);
        if (root == null) return null;

        int hostW = host.getWidth();
        int hostH = host.getHeight();

        // BFS up to depth 3 to find the full-bleed card view that actually owns the widget's background drawable
        java.util.ArrayDeque<View> q = new java.util.ArrayDeque<>();
        q.add(root);
        int visited = 0;
        while (!q.isEmpty() && visited < 20) {
            View v = q.poll();
            visited++;
            Drawable bg = v.getBackground();
            if (bg != null) {
                int vw = v.getWidth();
                int vh = v.getHeight();
                if (hostW <= 0 || hostH <= 0 || (vw >= hostW * 0.80f && vh >= hostH * 0.80f)) {
                    return v;
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    q.add(vg.getChildAt(i));
                }
            }
        }
        return root;
    }

    private static void applyNativeVBlurToWidget(Class<?> vBlur, AppWidgetHostView host) {
        try {
            if (host.getChildCount() == 0) return;

            // Install a one-time guard so TimeWidgetBlurBgRootView.onAttachedToWindow() cannot overwrite native blur
            if (!sWidgetBgGuardInstalled) {
                sWidgetBgGuardInstalled = true;
                try {
                    XposedHelpers.findAndHookMethod(View.class, "setBackgroundResource", int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View && BLURRED_WIDGET_CARDS.contains(param.thisObject)) {
                                param.setResult(null);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
                try {
                    XposedHelpers.findAndHookMethod(View.class, "setBackground", Drawable.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof View && BLURRED_WIDGET_CARDS.contains(param.thisObject)) {
                                if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                                    param.setResult(null);
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }

            View target = findWidgetCardContainer(host);
            if (target == null) return;

            float radius = 70f;
            try {
                radius = android.provider.Settings.System.getFloat(
                        host.getContext().getContentResolver(), "launcher_widget_radius", 70f);
            } catch (Throwable ignored) {}

            // Apply Vivo's native VBlurUtils.setMaterial BEFORE touching background; only clear opaque bg if blur succeeded
            boolean applied = false;
            int[] materialTypes = {2, 1, 3, 4}; // TYPE_M2, TYPE_M1, TYPE_M3, TYPE_M4
            for (int mType : materialTypes) {
                try {
                    Object res = XposedHelpers.callStaticMethod(vBlur, "setMaterial", target, mType, 0);
                    if (res instanceof Boolean && (Boolean) res) {
                        applied = true;
                        break;
                    }
                } catch (Throwable ignored) {}
            }

            if (applied) {
                BLURRED_WIDGET_CARDS.add(target);
                if (target.getBackground() != null) {
                    target.setBackground(null);
                }
                try {
                    XposedHelpers.callStaticMethod(vBlur, "setMaterialG2Style", target, true);
                } catch (Throwable ignored) {}
                try {
                    XposedHelpers.callStaticMethod(vBlur, "setMaterialCornerRadius", target, radius);
                } catch (Throwable ignored) {}
                try {
                    XposedHelpers.callStaticMethod(vBlur, "setMaterialForceUpdateBg", target, true);
                } catch (Throwable ignored) {}
                target.setClipToOutline(true);
                target.invalidate();
            }
        } catch (Throwable t) {
            XposedBridge.log("OriginFlagshipHook -> applyNativeVBlurToWidget err: " + t);
        }
    }

    private static void hookStockVivoWidgetBlurGates(String pkgName, ClassLoader cl) {
        int hooks = 0;

        // 1. Hook FtFeature.isFeatureSupport for Vivo's exact stock widget material & blur features
        Class<?> ftCls = XposedHelpers.findClassIfExists("android.util.FtFeature", cl);
        if (ftCls != null) {
            try {
                XposedBridge.hookAllMethods(ftCls, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String feat = (String) param.args[0];
                            if ("vivo.support.material.widget".equals(feat)
                                    || "vivo.support.motionblur.widget".equals(feat)
                                    || "vivo.software.realtimeblur".equals(feat)
                                    || "vivo.software.motionblur".equals(feat)
                                    || "vivo.software.windowdeformblur".equals(feat)
                                    || "vivo.software.g2support".equals(feat)
                                    || "vivo.systemblur.server".equals(feat)
                                    || "vivo.support.widget".equals(feat)
                                    || "vivo.widget.material.launcher.alpha".equals(feat)) {
                                param.setResult(true);
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 2. Spoof ro.vivo.product.platform=SM8650 & persist.vivo.support.widget=1 in Launcher & widget processes
        Class<?> spCls = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
        if (spCls != null) {
            try {
                XposedBridge.hookAllMethods(spCls, "get", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if ("ro.vivo.product.platform".equals(key)) {
                                param.setResult("SM8650");
                            } else if ("ro.vivo.product.series".equals(key)) {
                                param.setResult("X");
                            } else if ("persist.vivo.support.widget".equals(key)
                                    || "persist.anim.support.frame_blur".equals(key)
                                    || "persist.island.support.dyblur".equals(key)) {
                                param.setResult("1");
                            } else if ("persist.vivo.recents.blur.no".equals(key)
                                    || "ro.vivo.oem.lowram4".equals(key)) {
                                param.setResult("false");
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            try {
                XposedBridge.hookAllMethods(spCls, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof String) {
                            String key = (String) param.args[0];
                            if ("persist.vivo.support.widget".equals(key)
                                    || "persist.anim.support.frame_blur".equals(key)
                                    || "persist.island.support.dyblur".equals(key)) {
                                param.setResult(true);
                            } else if ("persist.vivo.recents.blur.no".equals(key)
                                    || "ro.vivo.oem.lowram4".equals(key)) {
                                param.setResult(false);
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 3. Enable R8-obfuscated boolean support methods & cached static booleans on VBlurUtils
        Class<?> vBlur = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlur != null) {
            String[] r8BoolMethods = {
                    "gdd", "gde", "gdf", "gdg", "gdq", "gdr", "gds", "gdt", "gdu", "gdv",
                    "isOriginUiSupportBlur", "isSystemSupportBlur",
                    "getGlobalBlurEnabled", "getGlobalViewBlurEnabled",
                    "isSystemBlurSwitchOpened", "isSupportTransparentColor"
            };
            for (String mName : r8BoolMethods) {
                hooks += hookBooleanMethod(vBlur, mName, true);
            }

            String[] boolFields = {"a", "b", "gdb", "gdg", "gdh", "gdi", "gdj", "gdz"};
            for (String fName : boolFields) {
                try {
                    Field f = XposedHelpers.findFieldIfExists(vBlur, fName);
                    if (f != null && f.getType() == boolean.class && java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        f.setBoolean(null, true);
                        hooks++;
                    }
                } catch (Throwable ignored) {}
            }
        }

        // 4. Disable Material You opaque color override & enable native BlurMaterial in Vivo widget SDK
        Class<?> cls_android_app_ActivityManager = XposedHelpers.findClassIfExists("android.app.ActivityManager", cl);
        if (cls_android_app_ActivityManager != null) {
            hooks += hookBooleanMethod(cls_android_app_ActivityManager, "isLowRamDevice", false);
        }
        Class<?> cls_androidx_core_app_ActivityManagerCompat = XposedHelpers.findClassIfExists("androidx.core.app.ActivityManagerCompat", cl);
        if (cls_androidx_core_app_ActivityManagerCompat != null) {
            hooks += hookBooleanMethod(cls_androidx_core_app_ActivityManagerCompat, "isLowRamDevice", false);
        }
        Class<?> cls_androidx_room_RoomDatabase_JournalMode = XposedHelpers.findClassIfExists("androidx.room.RoomDatabase$JournalMode", cl);
        if (cls_androidx_room_RoomDatabase_JournalMode != null) {
            hooks += hookBooleanMethod(cls_androidx_room_RoomDatabase_JournalMode, "isLowRamDevice", false);
        }
        Class<?> cls_androidx_sqlite_db_SupportSQLiteCompat_Api19Impl = XposedHelpers.findClassIfExists("androidx.sqlite.db.SupportSQLiteCompat$Api19Impl", cl);
        if (cls_androidx_sqlite_db_SupportSQLiteCompat_Api19Impl != null) {
            hooks += hookBooleanMethod(cls_androidx_sqlite_db_SupportSQLiteCompat_Api19Impl, "isLowRamDevice", false);
        }
        Class<?> cls_com_google_android_material_checkbox_MaterialCheckBox = XposedHelpers.findClassIfExists("com.google.android.material.checkbox.MaterialCheckBox", cl);
        if (cls_com_google_android_material_checkbox_MaterialCheckBox != null) {
            hooks += hookBooleanMethod(cls_com_google_android_material_checkbox_MaterialCheckBox, "isUseMaterialThemeColors", false);
        }
        Class<?> cls_com_google_android_material_radiobutton_MaterialRadioButton = XposedHelpers.findClassIfExists("com.google.android.material.radiobutton.MaterialRadioButton", cl);
        if (cls_com_google_android_material_radiobutton_MaterialRadioButton != null) {
            hooks += hookBooleanMethod(cls_com_google_android_material_radiobutton_MaterialRadioButton, "isUseMaterialThemeColors", false);
        }
        Class<?> cls_com_google_android_material_switchmaterial_SwitchMaterial = XposedHelpers.findClassIfExists("com.google.android.material.switchmaterial.SwitchMaterial", cl);
        if (cls_com_google_android_material_switchmaterial_SwitchMaterial != null) {
            hooks += hookBooleanMethod(cls_com_google_android_material_switchmaterial_SwitchMaterial, "isUseMaterialThemeColors", false);
        }
        Class<?> cls_com_originui_core_blur_VBlurLinearLayout = XposedHelpers.findClassIfExists("com.originui.core.blur.VBlurLinearLayout", cl);
        if (cls_com_originui_core_blur_VBlurLinearLayout != null) {
            for (String fn : new String[]{"mNeedCustomMaterial"}) {
                try {
                    Field f = XposedHelpers.findFieldIfExists(cls_com_originui_core_blur_VBlurLinearLayout, fn);
                    if (f != null && f.getType() == boolean.class && java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        f.setBoolean(null, true);
                        hooks++;
                    }
                } catch (Throwable ignored) {}
            }
        }
        Class<?> cls_com_originui_core_blur_VBlurParams = XposedHelpers.findClassIfExists("com.originui.core.blur.VBlurParams", cl);
        if (cls_com_originui_core_blur_VBlurParams != null) {
            hooks += hookBooleanMethod(cls_com_originui_core_blur_VBlurParams, "isNeedCustomMaterial", true);
            for (String fn : new String[]{"needCustomMaterial"}) {
                try {
                    Field f = XposedHelpers.findFieldIfExists(cls_com_originui_core_blur_VBlurParams, fn);
                    if (f != null && f.getType() == boolean.class && java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        f.setBoolean(null, true);
                        hooks++;
                    }
                } catch (Throwable ignored) {}
            }
        }
        Class<?> cls_com_originui_core_utils_VDeviceUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VDeviceUtils", cl);
        if (cls_com_originui_core_utils_VDeviceUtils != null) {
            hooks += hookBooleanMethod(cls_com_originui_core_utils_VDeviceUtils, "isLowRamDevice", false);
        }
        Class<?> cls_com_originui_widget_button_fab_AbsFabButtonHelper = XposedHelpers.findClassIfExists("com.originui.widget.button.fab.AbsFabButtonHelper", cl);
        if (cls_com_originui_widget_button_fab_AbsFabButtonHelper != null) {
            hooks += hookBooleanMethod(cls_com_originui_widget_button_fab_AbsFabButtonHelper, "isLoadBlurMaterial", true);
        }
        Class<?> cls_com_originui_widget_components_switches_VMoveBoolButton = XposedHelpers.findClassIfExists("com.originui.widget.components.switches.VMoveBoolButton", cl);
        if (cls_com_originui_widget_components_switches_VMoveBoolButton != null) {
            for (String fn : new String[]{"mIsOpenBlurMaterial"}) {
                try {
                    Field f = XposedHelpers.findFieldIfExists(cls_com_originui_widget_components_switches_VMoveBoolButton, fn);
                    if (f != null && f.getType() == boolean.class && java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        f.setBoolean(null, true);
                        hooks++;
                    }
                } catch (Throwable ignored) {}
            }
        }
        Class<?> cls_com_vivo_sidedockplugin_settings_QuickAppConfiguration = XposedHelpers.findClassIfExists("com.vivo.sidedockplugin.settings.QuickAppConfiguration", cl);
        if (cls_com_vivo_sidedockplugin_settings_QuickAppConfiguration != null) {
            hooks += hookBooleanMethod(cls_com_vivo_sidedockplugin_settings_QuickAppConfiguration, "isMaterialYouOverlayEnable", false);
        }
        Class<?> cls_com_vivo_sidedockplugin_utils_SystemServiceUtils = XposedHelpers.findClassIfExists("com.vivo.sidedockplugin.utils.SystemServiceUtils", cl);
        if (cls_com_vivo_sidedockplugin_utils_SystemServiceUtils != null) {
            hooks += hookBooleanMethod(cls_com_vivo_sidedockplugin_utils_SystemServiceUtils, "checkMaterialYouOverlayEnable", false);
        }

        // 5. Hook EVERY widget APK's isolated PathClassLoader inflated inside Launcher
        if ("com.android.launcher3".equals(pkgName) || "com.bbk.launcher2".equals(pkgName)) {
            AgslLiquidGlassWidgetRenderer.install(cl);
            final Set<ClassLoader> patchedWidgetCls = Collections.newSetFromMap(new WeakHashMap<>());
            try {
                XposedBridge.hookAllMethods(android.app.Application.class, "createPackageContext", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Context pkgCtx = (Context) param.getResult();
                        if (pkgCtx == null) return;
                        String targetPkg = pkgCtx.getPackageName();
                        if (targetPkg == null || (!targetPkg.startsWith("com.vivo.") && !targetPkg.startsWith("com.bbk.") && !targetPkg.equals("com.me.originclock"))) {
                            return;
                        }
                        ClassLoader wcl = pkgCtx.getClassLoader();
                        if (wcl == null || !patchedWidgetCls.add(wcl)) return;

                        // Unlock bundled VBlurUtils inside this widget's isolated ClassLoader
                        Class<?> wVBlur = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", wcl);
                        if (wVBlur != null) {
                            String[] bools = {
                                    "isOriginUiSupportBlur", "isSystemSupportBlur",
                                    "getGlobalBlurEnabled", "getGlobalViewBlurEnabled",
                                    "getGlobalWindowBlurEnabled", "isSystemBlurSwitchOpened",
                                    "isSupportTransparentColor"
                            };
                            for (String bm : bools) {
                                hookBooleanMethod(wVBlur, bm, true);
                            }
                            try {
                                XposedBridge.hookAllMethods(wVBlur, "getSystemBlurSwitchByConfig", XC_MethodReplacement.returnConstant(1));
                            } catch (Throwable ignored) {}
                            for (String fn : new String[]{"sGlobalBlurEnabled", "sGlobalViewBlurEnabled", "sGlobalWindowBlurEnabled", "mSystemSupportBlur", "mHasInitSystemSupportBlur"}) {
                                try {
                                    Field f = XposedHelpers.findFieldIfExists(wVBlur, fn);
                                    if (f != null && f.getType() == boolean.class) {
                                        f.setAccessible(true);
                                        f.setBoolean(null, true);
                                    }
                                } catch (Throwable ignored) {}
                            }
                        }

                        // Hook TimerWidget's p1.d blur manager inside TimerWidget's isolated ClassLoader
                        if ("com.vivo.timerwidget".equals(targetPkg)) {
                            Class<?> p1d = XposedHelpers.findClassIfExists("p1.d", wcl);
                            if (p1d != null) {
                                XposedBridge.hookAllMethods(p1d, "b", new XC_MethodHook() {
                                    @Override
                                    protected void beforeHookedMethod(MethodHookParam p) {
                                        if (p.args != null && p.args.length >= 1 && p.args[0] instanceof Boolean) {
                                            p.args[0] = true;
                                        }
                                    }
                                });
                            }
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 7. Invoke Vivo's native VBlurUtils.setMaterial on every inflated AppWidgetHostView child in Launcher
        if (("com.android.launcher3".equals(pkgName) || "com.bbk.launcher2".equals(pkgName)) && vBlur != null) {
            final Class<?> finalVBlur = vBlur;
            try {
                XposedBridge.hookAllMethods(AppWidgetHostView.class, "updateAppWidget", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof AppWidgetHostView)) return;
                        final AppWidgetHostView host = (AppWidgetHostView) param.thisObject;
                        AppWidgetProviderInfo info = host.getAppWidgetInfo();
                        if (info != null && info.provider != null) {
                            String provPkg = info.provider.getPackageName();
                            // Skip DevicePower since it already applies native material blur cleanly
                            if ("com.vivo.devicepower".equals(provPkg)) return;
                        }
                        host.post(() -> applyNativeVBlurToWidget(finalVBlur, host));
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        if (hooks > 0) {
            XposedBridge.log("OriginFlagshipHook -> stockVivoWidgetBlur:" + pkgName + "(hooks=" + hooks + ")");
        }
    }
}
