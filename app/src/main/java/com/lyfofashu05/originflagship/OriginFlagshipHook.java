package com.lyfofashu05.originflagship;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import dalvik.system.BaseDexClassLoader;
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
            if (ftBuild != null) {
                hookIntMethod(ftBuild, "getTierLevel", 1);
            }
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
                        if ("ro.system.vivo.tierlevel".equals(k)) {
                            param.setResult("1");
                        } else if ("ro.vivo.product.series".equals(k)) {
                            param.setResult("X");
                        } else if ("ro.surface_flinger.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.dynamic_blur_enabled".equals(k)
                                || "persist.sys.add_blurnoise_supported".equals(k)
                                || "persist.sys.enable_third_blur".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) {
                            param.setResult("1");
                        } else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)) {
                            param.setResult("0");
                        } else if ("persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.sys.static_blur_mode".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) {
                            param.setResult("false");
                        }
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
                                || "ro.launcher.blur.appLaunch".equals(k)) {
                            param.setResult(1);
                        } else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)) {
                            param.setResult(0);
                        }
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
                                || "persist.blur.GPU.enable".equals(k)
                                || "debug.blur.vibrancy.blender".equals(k)) {
                            param.setResult(true);
                        } else if ("ro.sf.blurs_are_expensive".equals(k)
                                || "persist.sys.sf.disable_blurs".equals(k)
                                || "persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.sys.static_blur_mode".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) {
                            param.setResult(false);
                        }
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
                                || key.contains("vibrancy") || key.contains("wave")
                                || key.contains("flash")) {
                            param.setResult(true);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isModuleEnabled(Context ctx) {
        if (ctx == null) return true;
        try {
            String val = Settings.Global.getString(ctx.getContentResolver(), KEY_ENABLED);
            return val == null || !"0".equals(val.trim());
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static String patchClassLoader(ClassLoader cl, String source) {
        if (cl == null) return "";
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return "";
            PATCHED_CLS.add(cl);
        }

        int fieldCount = 0;
        int hookCount = 0;

        for (String clsName : FACADE_CLASSES) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            for (String f : TRUE_FIELDS) {
                try {
                    XposedHelpers.setStaticBooleanField(cls, f, true);
                    fieldCount++;
                } catch (Throwable ignored) {}
            }
            for (String f : FALSE_FIELDS) {
                try {
                    XposedHelpers.setStaticBooleanField(cls, f, false);
                    fieldCount++;
                } catch (Throwable ignored) {}
            }
            try {
                XposedHelpers.setStaticObjectField(cls, "PRODUCT_SERIES", "X");
                fieldCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> pluginFacade = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.common.utils.SystemPropertiesFacade", cl
        );
        if (pluginFacade != null) {
            String[] enableMethods = {
                    "supportAtomIsland",
                    "enableQSHwLayer",
                    "enableQsHardwareOptimize",
                    "enableSuperQSEditOpt",
                    "fullUsageForRightSpace",
                    "isFeatureForOS3_1",
                    "canShowBoostMode",
                    "isSupportQsIconSymbols",
                    "isSupportNightPear",
                    "supportFlashChargeEffect",
                    "isSupportWireless",
                    "isSupport80wOrAbove",
                    "isSupport200wOrAbove"
            };
            for (String em : enableMethods) {
                hookCount += hookBooleanMethod(pluginFacade, em, true);
            }

            String[] disableMethods = {
                    "isLowPerformanceDevice",
                    "isNotSupportTimeAnimation",
                    "isNotRunCustomizerAnim",
                    "isQs2x2MusicDefaultClose",
                    "disableDecimalChargeAnim",
                    "shouldHideSilentTile",
                    "isOptimizeFor4G",
                    "isOptimizeFor6G",
                    "isIslandTextVibrancyEffectDisableDevices",
                    "shouldDisablePickupCodeAnim",
                    "isNotSupportOutBatteryPercentage"
            };
            for (String dm : disableMethods) {
                hookCount += hookBooleanMethod(pluginFacade, dm, false);
            }
            hookCount += hookIntMethod(pluginFacade, "getPerformanceLevel", 1);
        }

        Class<?> illumDrawable = XposedHelpers.findClassIfExists(
                "com.android.systemui.media.controls.ui.drawable.IlluminationDrawable", cl
        );
        if (illumDrawable != null) {
            try {
                XposedBridge.hookAllMethods(illumDrawable, "setBackgroundColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                            int orig = (Integer) param.args[0];
                            param.args[0] = Color.argb(46, Color.red(orig), Color.green(orig), Color.blue(orig));
                        }
                    }
                });
                XposedBridge.hookAllMethods(illumDrawable, "animateBackground", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                            int orig = (Integer) param.args[0];
                            param.args[0] = Color.argb(46, Color.red(orig), Color.green(orig), Color.blue(orig));
                        }
                    }
                });
                XposedBridge.hookAllMethods(illumDrawable, "setTintList", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof ColorStateList) {
                            int def = ((ColorStateList) param.args[0]).getDefaultColor();
                            param.args[0] = ColorStateList.valueOf(
                                    Color.argb(46, Color.red(def), Color.green(def), Color.blue(def))
                            );
                        }
                    }
                });
                hookCount += 3;
            } catch (Throwable ignored) {}
        }

        Class<?> colorTransition = XposedHelpers.findClassIfExists(
                "com.android.systemui.media.controls.ui.animation.ColorSchemeTransition", cl
        );
        if (colorTransition != null) {
            try {
                XposedBridge.hookAllMethods(colorTransition, "loadDefaultColor", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.getResult() instanceof Integer) {
                            int c = (Integer) param.getResult();
                            param.setResult(Color.argb(46, Color.red(c), Color.green(c), Color.blue(c)));
                        }
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> mediaCtrlPanel = XposedHelpers.findClassIfExists(
                "com.android.systemui.media.controls.ui.controller.MediaControlPanel", cl
        );
        if (mediaCtrlPanel != null) {
            try {
                XposedBridge.hookAllMethods(mediaCtrlPanel, "bindPlayer", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object holder = XposedHelpers.getObjectField(param.thisObject, "mMediaViewHolder");
                            if (holder != null) {
                                Object player = XposedHelpers.getObjectField(holder, "player");
                                if (player instanceof View) {
                                    attachNativeBlurToView((View) player, cl, 62f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> qsPkgUtils = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.utils.QsPackageUtils", cl
        );
        if (qsPkgUtils != null) {
            hookCount += hookBooleanMethod(qsPkgUtils, "isSupportQsMixMusic", true);
            hookCount += hookBooleanMethod(qsPkgUtils, "isSupportQs2x2Music", true);
            hookCount += hookBooleanMethod(qsPkgUtils, "isMusicMixExists", true);
        }

        Class<?> musicBlurCtrl = XposedHelpers.findClassIfExists(
                "com.vivo.blur.VivoMixMusicBlurController", cl
        );
        if (musicBlurCtrl != null) {
            hookCount += hookBooleanMethod(musicBlurCtrl, "supportMaterialBlur", true);
            hookCount += hookBooleanMethod(musicBlurCtrl, "isBlurNotifDownshift", true);
        }

        Class<?> mixMusicContainer = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoQsMixMusicContainer", cl
        );
        if (mixMusicContainer != null) {
            XposedBridge.hookAllConstructors(mixMusicContainer, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View) {
                        attachNativeBlurToView((View) param.thisObject, cl, 62f);
                    }
                }
            });
            hookCount++;
        }

        Class<?> musicCoverView = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.music.MusicCoverBgImageView", cl
        );
        if (musicCoverView != null) {
            hookCount += hookBooleanMethod(musicCoverView, "isCardDynamicBlurEffect", true);
            try {
                XposedBridge.hookAllMethods(musicCoverView, "setCoverBgBitmap", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof View) {
                            ((View) param.thisObject).setAlpha(0.28f);
                        }
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> coverShadow = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.music.CoverShadowView", cl
        );
        if (coverShadow != null) {
            try {
                XposedBridge.hookAllMethods(coverShadow, "setDarkShadow", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                            param.args[0] = false;
                        }
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> ccMediaView = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.music.ControlCenterMediaPlayerView", cl
        );
        if (ccMediaView != null) {
            String[] mediaHooks = {
                    "initView", "onFinishInflate", "updateThemeColor", "updateBgShape",
                    "primaryColorChange", "notPlayStyle", "onMusicStateChange", "updateResource"
            };
            for (String mh : mediaHooks) {
                try {
                    XposedBridge.hookAllMethods(ccMediaView, mh, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyGlassyQsMusicCard(param.thisObject, cl);
                        }
                    });
                    hookCount++;
                } catch (Throwable ignored) {}
            }
            try {
                XposedBridge.hookAllMethods(ccMediaView, "setBgColorTo", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                            param.args[0] = 0x28FFFFFF;
                        }
                    }
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        applyGlassyQsMusicCard(param.thisObject, cl);
                    }
                });
                XposedBridge.hookAllMethods(ccMediaView, "getBackgroundColor",
                        XC_MethodReplacement.returnConstant(0x28FFFFFF));
                hookCount += 2;
            } catch (Throwable ignored) {}
        }

        Class<?> ccMediaCtrl = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.music.ControlCenterMediaPlayerController", cl
        );
        if (ccMediaCtrl != null) {
            String[] ctrlHooks = {"init", "bgColorAnim", "playColorChange", "updateNotPlayState", "updatePlayingState"};
            for (String ch : ctrlHooks) {
                try {
                    XposedBridge.hookAllMethods(ccMediaCtrl, ch, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                XposedHelpers.setIntField(param.thisObject, "bgColorTo", 0x28FFFFFF);
                                Object cd = XposedHelpers.getObjectField(param.thisObject, "colorDrawable");
                                if (cd instanceof ColorDrawable) {
                                    ((ColorDrawable) cd).setColor(0x28FFFFFF);
                                }
                                Object mView = XposedHelpers.getObjectField(param.thisObject, "mView");
                                if (mView != null) {
                                    applyGlassyQsMusicCard(mView, cl);
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                    hookCount++;
                } catch (Throwable ignored) {}
            }
        }

        Class<?> musicStyleData = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.music.SteepMusicStyleData$StyleData", cl
        );
        if (musicStyleData != null) {
            hookCount += hookBooleanMethod(musicStyleData, "getIsCoverCard", false);
        }

        Class<?> superTileView = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.tileimpl.VivoSuperQSTileViewImpl", cl
        );
        if (superTileView != null) {
            try {
                XposedBridge.hookAllMethods(superTileView, "updateBgColor", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object bg = XposedHelpers.callMethod(param.thisObject, "getBg");
                            if (bg instanceof View) {
                                View bgView = (View) bg;
                                if (bgView.getBackground() != null) {
                                    bgView.getBackground().mutate().setAlpha(85);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> materialParamsKt = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoThreeLayerMaterialParamsKt", cl
        );
        if (materialParamsKt != null) {
            for (Method m : materialParamsKt.getDeclaredMethods()) {
                if (m.getName().startsWith("getQs") && m.getParameterCount() == 0) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            clampMasks(param.getResult());
                        }
                    });
                    hookCount++;
                }
            }
        }

        Class<?> qsUtils = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.systemui.qs.utils.QsUtils", cl
        );
        if (qsUtils != null) {
            hookCount += hookBooleanMethod(qsUtils, "shouldUseBlurEffect", true);
            hookCount += hookBooleanMethod(qsUtils, "colorSupportBlur", true);
            try {
                XposedBridge.hookAllMethods(qsUtils, "getActiveTileParams", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        clampMasks(param.getResult());
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
        if (vBlurUtils != null) {
            hookCount += hookBooleanMethod(vBlurUtils, "isOriginUiSupportBlur", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSystemSupportBlur", true);
            hookCount += hookBooleanMethod(vBlurUtils, "getGlobalBlurEnabled", true);
            hookCount += hookBooleanMethod(vBlurUtils, "getGlobalViewBlurEnabled", true);
            hookCount += hookBooleanMethod(vBlurUtils, "isSystemBlurSwitchOpened", true);
        }

        String[] effectViewClasses = {
                "com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectConstraintLayout",
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoEffectFrameLayout",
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
            hookCount += hookBooleanMethod(evCls, "isBlurEnable", true);
            hookCount += hookBooleanMethod(evCls, "shouldUseVivoBlur", true);
            hookCount += hookBooleanMethod(evCls, "shouldUseBlurEffect", true);
            hookCount += hookBooleanMethod(evCls, "colorSupportBlur", true);
            hookCount += hookBooleanMethod(evCls, "isRealtimeBlurSwitchEnable", true);
        }

        Class<?> keyguardDelegator = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl
        );
        if (keyguardDelegator != null) {
            try {
                XposedBridge.hookAllMethods(keyguardDelegator, "setEnableWindowBlurDrawFallbackColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                            param.args[0] = false;
                        }
                    }
                });
                hookCount++;
            } catch (Throwable ignored) {}
        }

        String[] maskClasses = {
                "com.vivo.systemuiplugin.systemui.qs.ui.VivoThreeLayerMaterialParams",
                "com.originui.core.blur.VBlurParams"
        };
        for (String mClsName : maskClasses) {
            Class<?> mCls = XposedHelpers.findClassIfExists(mClsName, cl);
            if (mCls == null) continue;
            XposedBridge.hookAllConstructors(mCls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    clampMasks(param.thisObject);
                }
            });
            hookCount++;
        }

        Class<?> vBlurParams = XposedHelpers.findClassIfExists("com.originui.core.blur.VBlurParams", cl);
        if (vBlurParams != null) {
            XposedBridge.hookAllMethods(vBlurParams, "setMaskOpacity2", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                        float v = (Float) param.args[0];
                        if (v > 0.40f) param.args[0] = 0.22f;
                    }
                }
            });
            hookCount++;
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
            return msg;
        }
        return "";
    }

    private static void applyGlassyQsMusicCard(Object playerView, ClassLoader cl) {
        if (!(playerView instanceof View)) return;
        View root = (View) playerView;
        float radiusPx = 62f;
        try {
            int r = XposedHelpers.getIntField(playerView, "radius");
            if (r > 0) radiusPx = r;
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.setIntField(playerView, "bgColor", 0x28FFFFFF);
            XposedHelpers.setIntField(playerView, "bgColorTo", 0x28FFFFFF);
        } catch (Throwable ignored) {}

        GradientDrawable glassPill = new GradientDrawable();
        glassPill.setColor(0x28FFFFFF);
        glassPill.setCornerRadius(radiusPx);
        glassPill.setStroke(2, 0x33FFFFFF);

        try {
            Object bgObj = XposedHelpers.getObjectField(playerView, "bg");
            if (bgObj instanceof ImageView) {
                ImageView bgView = (ImageView) bgObj;
                bgView.setImageDrawable(glassPill);
                bgView.setBackground(null);
                bgView.setImageTintList(null);
                bgView.setAlpha(1.0f);
                attachNativeBlurToView(bgView, cl, radiusPx);
            }
        } catch (Throwable ignored) {}

        try {
            if (root.getParent() instanceof View) {
                attachNativeBlurToView((View) root.getParent(), cl, radiusPx);
            }
            attachNativeBlurToView(root, cl, radiusPx);
        } catch (Throwable ignored) {}
    }

    private static void attachNativeBlurToView(View target, ClassLoader cl, float radiusPx) {
        if (target == null || cl == null) return;
        try {
            Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
            if (vBlurUtils != null) {
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurEffect", target, 1);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialAlpha", target, 0.22f);
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurCornerRadius", target, radiusPx);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialG2Style", target, true);
            }
        } catch (Throwable ignored) {}
    }

    private static void clampMasks(Object obj) {
        if (obj == null) return;
        try {
            Field f1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity1");
            if (f1 != null && f1.getFloat(obj) > 0.35f) f1.setFloat(obj, 0.18f);
            Field f2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity2");
            if (f2 != null && f2.getFloat(obj) > 0.40f) f2.setFloat(obj, 0.22f);
            Field f3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity3");
            if (f3 != null && f3.getFloat(obj) > 0.30f) f3.setFloat(obj, 0.15f);
        } catch (Throwable ignored) {}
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
        final String pkg = lpparam.packageName;
        final boolean isTarget = "android".equals(pkg)
                || "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.android.launcher3".equals(pkg)
                || "com.bbk.launcher2".equals(pkg);

        if (!isTarget) return;

        final StringBuilder logBuf = new StringBuilder();
        String mainRes = patchClassLoader(lpparam.classLoader, pkg + ":main");
        if (!mainRes.isEmpty()) logBuf.append(mainRes);

        try {
            XposedBridge.hookAllConstructors(BaseDexClassLoader.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                        String dexPath = String.valueOf(param.args[0]);
                        if (dexPath.contains("SystemUIPlugin") || dexPath.contains("Launcher") || dexPath.contains("systemui")) {
                            ClassLoader newCl = (ClassLoader) param.thisObject;
                            String subRes = patchClassLoader(newCl, pkg + ":dex");
                            if (!subRes.isEmpty()) {
                                logBuf.append(" | ").append(subRes);
                            }
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}

        if ("com.android.systemui".equals(pkg)) {
            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Context ctx = (Context) param.thisObject;
                    if (!isModuleEnabled(ctx)) return;
                    try {
                        Settings.Global.putString(
                                ctx.getContentResolver(),
                                KEY_APPLIED_AT,
                                String.valueOf(System.currentTimeMillis())
                        );
                        Settings.Global.putString(
                                ctx.getContentResolver(),
                                KEY_LAST_LOG,
                                logBuf.toString()
                        );
                    } catch (Throwable ignored) {}
                }
            });
        }
    }
}
