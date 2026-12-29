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
                                || "vendor.display.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "persist.sys.enable_third_blur".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) param.setResult("1");
                        else if ("persist.sys.dynamic_blur_enabled".equals(k))
                            param.setResult(RendererTuner.isStaticBlurEnabled() ? "0" : "1");
                        else if ("persist.sys.add_blurnoise_supported".equals(k))
                            param.setResult(RendererTuner.isBlurNoiseEnabled() ? "1" : "0");
                        else if ("ro.sf.blurs_are_expensive".equals(k))
                            param.setResult(RendererTuner.isExpensiveGuardEnabled() ? "1" : "0");
                        else if ("persist.sys.sf.disable_blurs".equals(k))
                            param.setResult(RendererTuner.getMaxRadiusPx() <= 0 ? "1" : "0");
                        else if ("persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) param.setResult("false");
                        else if ("persist.sys.static_blur_mode".equals(k))
                            param.setResult(RendererTuner.isStaticBlurEnabled() ? "true" : "false");
                        else if ("persist.blur.GPU.enable".equals(k))
                            param.setResult(RendererTuner.isGpuBlurEnabled() ? "true" : "false");
                        // Exact strings confirmed in V2336 /system/lib64/libhwui.so & /system/bin/surfaceflinger
                        else if ("debug.hwui.vivo_blur_dualKawase".equals(k))
                            param.setResult(RendererTuner.isDualKawaseEnabled() ? "true" : "false");
                        else if ("debug.hwui.vivo_blur_opt".equals(k))
                            param.setResult(RendererTuner.isHwuiBlurOptEnabled() ? "true" : "false");
                        else if ("debug.hwui.vivo_blur_draw_on_underlay".equals(k))
                            param.setResult(RendererTuner.isDrawOnUnderlayEnabled() ? "true" : "false");
                        else if ("persist.debug.sfblurcache_supported".equals(k))
                            param.setResult(RendererTuner.isSfBlurCacheEnabled() ? "1" : "0");
                        else if ("debug.renderengine.window_blur_extension".equals(k))
                            param.setResult(RendererTuner.isWinBlurExtEnabled() ? "true" : "false");
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.system.vivo.tierlevel".equals(k)
                                || "ro.surface_flinger.supports_background_blur".equals(k)
                                || "vendor.display.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)
                                || "ro.launcher.blur.appLaunch".equals(k)) param.setResult(1);
                        else if ("persist.sys.dynamic_blur_enabled".equals(k))
                            param.setResult(RendererTuner.isStaticBlurEnabled() ? 0 : 1);
                        else if ("persist.sys.add_blurnoise_supported".equals(k))
                            param.setResult(RendererTuner.isBlurNoiseEnabled() ? 1 : 0);
                        else if ("ro.sf.blurs_are_expensive".equals(k))
                            param.setResult(RendererTuner.isExpensiveGuardEnabled() ? 1 : 0);
                        else if ("persist.sys.sf.disable_blurs".equals(k))
                            param.setResult(RendererTuner.getMaxRadiusPx() <= 0 ? 1 : 0);
                        else if ("persist.debug.sfblurcache_supported".equals(k))
                            param.setResult(RendererTuner.isSfBlurCacheEnabled() ? 1 : 0);
                        else if ("debug.hwui.vivo_blur_dualKawase".equals(k))
                            param.setResult(RendererTuner.isDualKawaseEnabled() ? 1 : 0);
                        else if ("debug.hwui.vivo_blur_opt".equals(k))
                            param.setResult(RendererTuner.isHwuiBlurOptEnabled() ? 1 : 0);
                        else if ("debug.hwui.vivo_blur_draw_on_underlay".equals(k))
                            param.setResult(RendererTuner.isDrawOnUnderlayEnabled() ? 1 : 0);
                        else if ("debug.renderengine.window_blur_extension".equals(k))
                            param.setResult(RendererTuner.isWinBlurExtEnabled() ? 1 : 0);
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String k = String.valueOf(param.args[0]);
                        if ("ro.surface_flinger.supports_background_blur".equals(k)
                                || "vendor.display.supports_background_blur".equals(k)
                                || "persist.sys.background_blur_supported".equals(k)) param.setResult(true);
                        else if ("persist.sys.dynamic_blur_enabled".equals(k))
                            param.setResult(!RendererTuner.isStaticBlurEnabled());
                        else if ("persist.blur.GPU.enable".equals(k))
                            param.setResult(RendererTuner.isGpuBlurEnabled());
                        else if ("persist.sys.add_blurnoise_supported".equals(k))
                            param.setResult(RendererTuner.isBlurNoiseEnabled());
                        else if ("ro.sf.blurs_are_expensive".equals(k))
                            param.setResult(RendererTuner.isExpensiveGuardEnabled());
                        else if ("persist.sys.sf.disable_blurs".equals(k))
                            param.setResult(RendererTuner.getMaxRadiusPx() <= 0);
                        else if ("persist.sys.disable_blur_view".equals(k)
                                || "persist.sys.disable_glass_blur".equals(k)
                                || "persist.vivo.opsz.lowram".equals(k)) param.setResult(false);
                        else if ("persist.sys.static_blur_mode".equals(k))
                            param.setResult(RendererTuner.isStaticBlurEnabled());
                        else if ("debug.hwui.vivo_blur_dualKawase".equals(k))
                            param.setResult(RendererTuner.isDualKawaseEnabled());
                        else if ("debug.hwui.vivo_blur_opt".equals(k))
                            param.setResult(RendererTuner.isHwuiBlurOptEnabled());
                        else if ("debug.hwui.vivo_blur_draw_on_underlay".equals(k))
                            param.setResult(RendererTuner.isDrawOnUnderlayEnabled());
                        else if ("persist.debug.sfblurcache_supported".equals(k))
                            param.setResult(RendererTuner.isSfBlurCacheEnabled());
                        else if ("debug.renderengine.window_blur_extension".equals(k))
                            param.setResult(RendererTuner.isWinBlurExtEnabled());
                    }
                });
                RendererTuner.recordGate("Zygote", "SystemProperties.hwui+sf+vivoBlur", "dynamic");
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

        // 1. Keep active fill CRISP SOLID WHITE with flat edge
        try {
            Object progObj = XposedHelpers.getObjectField(seekBar, "mProgressView");
            if (progObj instanceof View) {
                View progView = (View) progObj;
                try { XposedHelpers.callMethod(progView, "clearBlurBg"); } catch (Throwable ignored) {}
                GradientDrawable fill = new GradientDrawable();
                fill.setColor(0xEBFFFFFF);
                fill.setCornerRadius(0f);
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
                applyNativeBlur(bgView, cl, radius, RendererTuner.tuneMaterialAlpha(0.16f));
            }
        } catch (Throwable ignored) {}
    }

    private static void applyNativeBlur(View target, ClassLoader cl, float radiusPx, float alpha) {
        if (target == null || cl == null) return;
        if (AgslLiquidGlassRenderer.shouldReplaceVivoBlur()) {
            // Use Android's native BackgroundBlurDrawable + Liquid Glass specular rim instead of Vivo blur
            AgslLiquidGlassRenderer.applySystemBackgroundBlur(target, radiusPx);
            return;
        }
        if (RendererTuner.getMaxRadiusPx() <= 0 || !RendererTuner.isTargetEnabled(RendererTuner.TARGET_IVIVOBLUR)) return;
        try {
            Class<?> vBlurUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
            if (vBlurUtils != null) {
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurEffect", target, 1);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialAlpha", target, alpha);
                XposedHelpers.callStaticMethod(vBlurUtils, "setBlurCornerRadius", target, radiusPx);
                XposedHelpers.callStaticMethod(vBlurUtils, "setMaterialG2Style", target, RendererTuner.getQualityLevel() >= 1);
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
            applyNativeBlur(container, cl, radiusPx, RendererTuner.tuneMaterialAlpha(0.18f));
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
        float alphaCap = RendererTuner.getMaterialAlphaCap();
        float darkCap = Math.max(RendererTuner.getDarkenCap(), Math.min(alphaCap, 0.14f));
        try {
            Field c1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor1");
            Field f1 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity1");
            if (f1 != null && (c1 == null || !isLightColor(c1.getInt(obj)))) {
                float cur = f1.getFloat(obj);
                if (cur > darkCap) f1.setFloat(obj, Math.min(cur, darkCap));
            }
            Field c2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor2");
            Field f2 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity2");
            if (f2 != null && (c2 == null || !isLightColor(c2.getInt(obj)))) {
                float cur = f2.getFloat(obj);
                if (cur > darkCap) f2.setFloat(obj, Math.min(cur, darkCap));
            }
            Field c3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskColor3");
            Field f3 = XposedHelpers.findFieldIfExists(obj.getClass(), "maskOpacity3");
            if (f3 != null && (c3 == null || !isLightColor(c3.getInt(obj)))) {
                float cur = f3.getFloat(obj);
                if (cur > darkCap) f3.setFloat(obj, Math.min(cur, darkCap));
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
                                if (param.args[i] instanceof Float) {
                                    param.args[i] = RendererTuner.tuneDarkenPercent((Float) param.args[i]);
                                }
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(blurDelegator, "setMaterialGrayRatio", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null) {
                            for (int i = 0; i < param.args.length; i++) {
                                if (param.args[i] instanceof Float) {
                                    param.args[i] = RendererTuner.tuneDarkenPercent((Float) param.args[i]);
                                }
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(blurDelegator, "setMaterialCustomized", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null) return;
                        float cap = RendererTuner.getMaterialAlphaCap();
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof Float) {
                                float v = (Float) param.args[i];
                                if (v >= 0.0f && v <= 1.0f && v > cap) param.args[i] = cap;
                            }
                        }
                    }
                });
                RendererTuner.recordGate("SystemUI", "VivoMaterialBlurDelegator.material", "alpha/darken");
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
                    "supportAtomIsland", "enableSuperQSEditOpt", "fullUsageForRightSpace", "isFeatureForOS3_1",
                    "canShowBoostMode", "isSupportQsIconSymbols", "isSupportNightPear",
                    "supportFlashChargeEffect", "isSupportWireless", "isSupport80wOrAbove",
                    "isSupport200wOrAbove"
            };
            for (String em : enableMethods) hookCount += hookBooleanMethod(pluginFacade, em, true);

            for (String optMethod : new String[]{"enableQSHwLayer", "enableQsHardwareOptimize"}) {
                try {
                    for (Method m : pluginFacade.getDeclaredMethods()) {
                        if (m.getName().equals(optMethod) && m.getReturnType() == boolean.class) {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    param.setResult(RendererTuner.isOptAlgorithmEnabled());
                                }
                            });
                            hookCount++;
                        }
                    }
                } catch (Throwable ignored) {}
            }

            String[] disableMethods = {
                    "isLowPerformanceDevice", "isNotSupportTimeAnimation", "isNotRunCustomizerAnim",
                    "isQs2x2MusicDefaultClose", "disableDecimalChargeAnim", "shouldHideSilentTile",
                    "isOptimizeFor4G", "isOptimizeFor6G", "isIslandTextVibrancyEffectDisableDevices",
                    "shouldDisablePickupCodeAnim", "isNotSupportOutBatteryPercentage"
            };
            for (String dm : disableMethods) hookCount += hookBooleanMethod(pluginFacade, dm, false);
            hookCount += hookIntMethod(pluginFacade, "getPerformanceLevel", 1);
            RendererTuner.recordGate("SystemUI", "SystemPropertiesFacade.perf", "opt/tier");
        }

        // Install Android 16-17 Liquid Glass system blur interceptor (replaces Vivo native blur funnel)
        if (source.contains("systemui") || source.contains("SystemUIPlugin") || source.contains("launcher")) {
            AgslLiquidGlassRenderer.installSystemBlurInterceptor(cl, source);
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
        if (lpparam == null || lpparam.packageName == null) return;
        final String pkg = lpparam.packageName;

        if ("com.lyfofashu05.originflagship".equals(pkg)) {
            try {
                XposedHelpers.findAndHookMethod(
                        "com.lyfofashu05.originflagship.ModuleStatus",
                        lpparam.classLoader,
                        "isModuleActive",
                        XC_MethodReplacement.returnConstant(true)
                );
            } catch (Throwable ignored) {}
            return;
        }

        if (!FlagshipPrefs.isEnabled(FlagshipPrefs.BASE_MASTER, true)) return;

        if ("com.vivo.musicwidgetmix".equals(pkg)) {
            return;
        }

        final boolean isTarget = "android".equals(pkg)
                || "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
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
                    RendererTuner.setReporterContext(sSysUiContext);
                    flushLogToSettings();
                }
            });
        }
    }

}
