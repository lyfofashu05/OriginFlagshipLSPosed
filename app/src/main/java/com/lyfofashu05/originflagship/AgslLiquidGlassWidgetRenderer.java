package com.lyfofashu05.originflagship;

import android.app.Application;
import android.app.WallpaperManager;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.HardwareRenderer;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.NinePatchDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

public final class AgslLiquidGlassWidgetRenderer {

    // Strictly target ONLY the requested Vivo system widget packages; leave all other widgets stock
    private static final Set<String> TARGET_WIDGET_PACKAGES = new HashSet<>(Arrays.asList(
            "com.vivo.timerwidget",          // Clock & Time+Weather
            "com.me.originclock",            // Origin Clock
            "com.vivo.deskclock",            // DeskClock
            "com.vivo.widgetweather",        // Weather
            "com.vivo.weather",              // Weather alt
            "com.vivo.healthwidget",         // Health / Daily activities
            "com.vivo.devicepower",          // Device management / Battery
            "com.vivo.notes",                // Notes / Memo
            "com.vivo.recorder",             // Recorder
            "com.android.bbksoundrecorder",  // Recorder system pkg
            "com.vivo.recorderwidget",       // Recorder widget pkg
            "com.vivo.musicwidgetmix",       // Origin Player
            "com.vivo.musicmixcard"          // Origin Player card
    ));

    private static final Set<View> MANAGED_CARDS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> STRIPPED_INNER_VIEWS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<ImageView> STRIPPED_BG_IMAGES =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final java.util.Map<Bitmap, Bitmap> KEYED_RING_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static volatile boolean sInstalled = false;
    private static volatile ClassLoader sLauncherCl = null;
    private static volatile Bitmap sCachedWallpaper = null;
    private static volatile BitmapShader sWallpaperShader = null;
    private static volatile int sScreenW = 1080;
    private static volatile int sScreenH = 2400;
    private static volatile long sLastWallpaperAttemptMs = 0L;

    private static volatile int sLastDragSourceX = 0;
    private static volatile int sLastDragSourceY = 0;
    private static volatile float sLastDragRadius = 64f;
    private static volatile boolean sLastDragWasManaged = false;

    private static final String LIQUID_GLASS_A16_AGSL =
            "uniform shader uWallpaper;\n" +
            "uniform float2 uViewPos;\n" +
            "uniform float2 uViewSize;\n" +
            "uniform float uRadius;\n" +
            "uniform float uBlurRadius;\n" +
            "uniform float uRefraction;\n" +
            "uniform float uIsDark;\n" +
            "\n" +
            "float sdSquircle(float2 p, float2 halfSize, float r) {\n" +
            "    float cr = min(r * 1.18, min(halfSize.x, halfSize.y));\n" +
            "    float2 q = abs(p) - halfSize + float2(cr);\n" +
            "    float2 mq = max(q, 0.0);\n" +
            "    float n = 3.6;\n" +
            "    float pNorm = pow(pow(mq.x, n) + pow(mq.y, n), 1.0 / n);\n" +
            "    return min(max(q.x, q.y), 0.0) + pNorm - cr;\n" +
            "}\n" +
            "\n" +
            "half4 sampleFrosted17(float2 uv, float radius) {\n" +
            "    half4 sum = uWallpaper.eval(uv) * 0.16;\n" +
            "    float r1 = radius * 0.48;\n" +
            "    float r2 = radius;\n" +
            "    sum += uWallpaper.eval(uv + float2( r1,  0.0)) * 0.065;\n" +
            "    sum += uWallpaper.eval(uv + float2(-r1,  0.0)) * 0.065;\n" +
            "    sum += uWallpaper.eval(uv + float2( 0.0,  r1)) * 0.065;\n" +
            "    sum += uWallpaper.eval(uv + float2( 0.0, -r1)) * 0.065;\n" +
            "    float d1 = r1 * 0.7071;\n" +
            "    sum += uWallpaper.eval(uv + float2( d1,  d1)) * 0.055;\n" +
            "    sum += uWallpaper.eval(uv + float2(-d1,  d1)) * 0.055;\n" +
            "    sum += uWallpaper.eval(uv + float2( d1, -d1)) * 0.055;\n" +
            "    sum += uWallpaper.eval(uv + float2(-d1, -d1)) * 0.055;\n" +
            "    sum += uWallpaper.eval(uv + float2( r2,  0.0)) * 0.045;\n" +
            "    sum += uWallpaper.eval(uv + float2(-r2,  0.0)) * 0.045;\n" +
            "    sum += uWallpaper.eval(uv + float2( 0.0,  r2)) * 0.045;\n" +
            "    sum += uWallpaper.eval(uv + float2( 0.0, -r2)) * 0.045;\n" +
            "    float d2 = r2 * 0.7071;\n" +
            "    sum += uWallpaper.eval(uv + float2( d2,  d2)) * 0.045;\n" +
            "    sum += uWallpaper.eval(uv + float2(-d2,  d2)) * 0.045;\n" +
            "    sum += uWallpaper.eval(uv + float2( d2, -d2)) * 0.045;\n" +
            "    sum += uWallpaper.eval(uv + float2(-d2, -d2)) * 0.045;\n" +
            "    return sum;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 halfSize = uViewSize * 0.5;\n" +
            "    float2 p = fragCoord - halfSize;\n" +
            "    float dist = sdSquircle(p, halfSize, uRadius);\n" +
            "    if (dist > 0.75) {\n" +
            "        return half4(0.0);\n" +
            "    }\n" +
            "\n" +
            "    float rimWidth = 30.0;\n" +
            "    float edgeT = clamp(1.0 + dist / rimWidth, 0.0, 1.0);\n" +
            "    float lensProfile = edgeT * edgeT * (3.0 - 2.0 * edgeT);\n" +
            "    float2 gradDir = length(p) > 0.001 ? normalize(p) : float2(0.0);\n" +
            "    float2 refractVec = -gradDir * (lensProfile * uRefraction);\n" +
            "\n" +
            "    float2 baseUv = uViewPos + fragCoord + refractVec;\n" +
            "    float disp = lensProfile * 2.1;\n" +
            "    half4 cR = sampleFrosted17(baseUv + gradDir * disp, uBlurRadius);\n" +
            "    half4 cG = sampleFrosted17(baseUv, uBlurRadius);\n" +
            "    half4 cB = sampleFrosted17(baseUv - gradDir * disp, uBlurRadius);\n" +
            "    half3 glass = half3(cR.r, cG.g, cB.b);\n" +
            "\n" +
            "    float luma = dot(glass, half3(0.299, 0.587, 0.114));\n" +
            "    glass = mix(half3(luma), glass, 1.26);\n" +
            "\n" +
            "    half3 bodyTint = uIsDark > 0.5 ? half3(0.09, 0.11, 0.15) : half3(0.97, 0.985, 1.0);\n" +
            "    float bodyAlpha = uIsDark > 0.5 ? 0.32 : 0.24;\n" +
            "    glass = mix(glass, bodyTint, bodyAlpha);\n" +
            "\n" +
            "    float outerRim = smoothstep(-2.8, -0.35, dist) * (1.0 - smoothstep(-0.35, 0.65, dist));\n" +
            "    float innerCaustic = smoothstep(-7.5, -2.5, dist) * (1.0 - smoothstep(-2.5, -0.5, dist));\n" +
            "    float2 lightDir = normalize(float2(-0.62, -0.78));\n" +
            "    float facing = dot(gradDir, lightDir);\n" +
            "    float primarySpec = pow(clamp(facing * 0.5 + 0.5, 0.0, 1.0), 2.4);\n" +
            "    float bounceSpec = pow(clamp(-facing * 0.5 + 0.5, 0.0, 1.0), 3.0);\n" +
            "\n" +
            "    float rimLight = outerRim * mix(0.16, 0.72, primarySpec) + innerCaustic * (0.22 * bounceSpec);\n" +
            "    glass += half3(1.0) * rimLight;\n" +
            "\n" +
            "    float vertSheen = pow(clamp(1.0 - fragCoord.y / max(uViewSize.y, 1.0), 0.0, 1.0), 1.8);\n" +
            "    glass += half3(1.0) * (vertSheen * (uIsDark > 0.5 ? 0.05 : 0.08));\n" +
            "\n" +
            "    float aa = 1.0 - smoothstep(-0.85, 0.65, dist);\n" +
            "    return half4(clamp(glass, 0.0, 1.0) * aa, aa);\n" +
            "}\n";

    public static void install(ClassLoader cl) {
        if (sInstalled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        sInstalled = true;
        sLauncherCl = cl;

        // Block Vivo's VBlurUtils (including R8-renamed methods) from applying native material blur on managed widgets
        try {
            Class<?> vBlur = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
            if (vBlur != null) {
                for (java.lang.reflect.Method m : vBlur.getDeclaredMethods()) {
                    if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    // Any static VBlurUtils(View, ...) or VBlurUtils(Context, View, ...) mutator (void or boolean)
                    int viewArgIdx = -1;
                    if (pts.length >= 2 && pts[0] == View.class) viewArgIdx = 0;
                    else if (pts.length >= 3 && pts[0] == Context.class && pts[1] == View.class) viewArgIdx = 1;

                    if (viewArgIdx >= 0 && (m.getReturnType() == void.class || m.getReturnType() == boolean.class)) {
                        final int idx = viewArgIdx;
                        final boolean isBool = (m.getReturnType() == boolean.class);
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (param.args != null && param.args.length > idx && param.args[idx] instanceof View) {
                                    View v = (View) param.args[idx];
                                    if (MANAGED_CARDS.contains(v) || findAncestorManagedCard(v) != null) {
                                        if (isBool) param.setResult(false);
                                        else param.setResult(null);
                                    }
                                }
                            }
                        });
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(View.class, "setBackgroundResource", int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View) {
                        View v = (View) param.thisObject;
                        if (MANAGED_CARDS.contains(v) || STRIPPED_INNER_VIEWS.contains(v)) {
                            param.setResult(null);
                        }
                    }
                }
            });
            XposedHelpers.findAndHookMethod(View.class, "setBackground", Drawable.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View) {
                        View v = (View) param.thisObject;
                        Object bg = (param.args != null && param.args.length > 0) ? param.args[0] : null;
                        if (MANAGED_CARDS.contains(v) && !(bg instanceof LiquidGlassDrawable)) {
                            param.setResult(null);
                        } else if (STRIPPED_INNER_VIEWS.contains(v) && bg != null) {
                            param.setResult(null);
                        }
                    }
                }
            });
            XposedHelpers.findAndHookMethod(ImageView.class, "setImageDrawable", Drawable.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ImageView && STRIPPED_BG_IMAGES.contains(param.thisObject)) {
                        if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                            param.setResult(null);
                        }
                    }
                }
            });
            XposedHelpers.findAndHookMethod(ImageView.class, "setImageResource", int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof ImageView && STRIPPED_BG_IMAGES.contains(param.thisObject)) {
                        param.setResult(null);
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedBridge.hookAllMethods(View.class, "performLongClick", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    View card = findAncestorManagedCard(v);
                    if (card != null) {
                        int[] loc = new int[2];
                        card.getLocationOnScreen(loc);
                        sLastDragSourceX = loc[0];
                        sLastDragSourceY = loc[1];
                        sLastDragWasManaged = true;
                        Drawable bg = card.getBackground();
                        if (bg instanceof LiquidGlassDrawable) {
                            sLastDragRadius = ((LiquidGlassDrawable) bg).mRadius;
                        }
                    } else {
                        sLastDragWasManaged = false;
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            Class<?> dragViewCls = XposedHelpers.findClassIfExists("com.android.launcher3.dragndrop.DragView", cl);
            if (dragViewCls != null) {
                XposedBridge.hookAllConstructors(dragViewCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!sLastDragWasManaged || !(param.thisObject instanceof View)) return;
                        final View dragView = (View) param.thisObject;
                        dragView.post(() -> attachLiquidGlassToFloatingDragView(dragView));
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> dragLayerCls = XposedHelpers.findClassIfExists("com.android.launcher3.dragndrop.DragLayer", cl);
            if (dragLayerCls != null) {
                XposedBridge.hookAllMethods(ViewGroup.class, "addView", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!sLastDragWasManaged) return;
                        if (param.thisObject == null || !dragLayerCls.isInstance(param.thisObject)) return;
                        if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof View)) return;
                        final View child = (View) param.args[0];
                        if (child.getClass().getName().contains("DragView")) {
                            child.post(() -> attachLiquidGlassToFloatingDragView(child));
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Hook standard AppWidgetHostView ONLY for TARGET_WIDGET_PACKAGES (both updateAppWidget & onLayout)
        try {
            XposedBridge.hookAllMethods(AppWidgetHostView.class, "updateAppWidget", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof AppWidgetHostView)) return;
                    final AppWidgetHostView host = (AppWidgetHostView) param.thisObject;
                    try { attachLiquidGlassToHost(host); } catch (Throwable ignored) {}
                    host.post(() -> {
                        try { attachLiquidGlassToHost(host); } catch (Throwable ignored) {}
                    });
                    host.postDelayed(() -> {
                        try { attachLiquidGlassToHost(host); } catch (Throwable ignored) {}
                    }, 180L);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("OriginFlagshipHook -> AppWidgetHostView hook err: " + t);
        }

        // Hook Vivo QuickCards / Atomic Cards (Origin Player) added into workspace
        try {
            XposedBridge.hookAllMethods(ViewGroup.class, "addView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof ViewGroup)) return;
                    final ViewGroup vgChild = (ViewGroup) param.args[0];
                    String cn = vgChild.getClass().getName();
                    if (cn.contains("CardHostView") || cn.contains("QuickCard") || cn.contains("AtomicWidget") || cn.contains("VivoCard")) {
                        vgChild.post(() -> attachLiquidGlassToGenericContainer(vgChild, true, "com.vivo.musicwidgetmix"));
                    }
                }
            });
        } catch (Throwable ignored) {}

        XposedBridge.log("OriginFlagshipHook -> A16 Targeted System-Widget AGSL Liquid Glass Renderer installed");
    }

    private static View findAncestorManagedCard(View v) {
        View cur = v;
        int depth = 0;
        while (cur != null && depth < 14) {
            if (MANAGED_CARDS.contains(cur)) return cur;
            ViewParent p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
            depth++;
        }
        return null;
    }

    private static void attachLiquidGlassToFloatingDragView(View dragView) {
        try {
            if (dragView == null) return;
            ensureWallpaperShader(dragView.getContext());
            if (sWallpaperShader == null) return;

            final float radius = sLastDragRadius;
            final LiquidGlassDrawable glassDrawable = new LiquidGlassDrawable(dragView, radius);
            glassDrawable.setFallbackPos(sLastDragSourceX, sLastDragSourceY);
            MANAGED_CARDS.add(dragView);
            dragView.setBackground(glassDrawable);

            dragView.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int w = view.getWidth();
                    int h = view.getHeight();
                    if (w > 0 && h > 0) {
                        outline.setRoundRect(0, 0, w, h, radius);
                    }
                }
            });
            dragView.setClipToOutline(true);

            dragView.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                private float lastTx = Float.NaN;
                private float lastTy = Float.NaN;

                @Override
                public boolean onPreDraw() {
                    if (!dragView.isAttachedToWindow()) return true;
                    float tx = dragView.getTranslationX();
                    float ty = dragView.getTranslationY();
                    if (tx != lastTx || ty != lastTy) {
                        lastTx = tx;
                        lastTy = ty;
                        glassDrawable.invalidateSelf();
                    }
                    return true;
                }
            });
            dragView.invalidate();
        } catch (Throwable ignored) {}
    }

    private static boolean isWorkspaceWidgetView(View widgetHost) {
        try {
            if (!widgetHost.isAttachedToWindow()) return false;
            ViewParent p = widgetHost.getParent();
            int depth = 0;
            while (p != null && depth < 8) {
                String cls = p.getClass().getName();
                if (cls.contains("RecyclerView") || cls.contains("Sheet") || cls.contains("Picker") || cls.contains("Preview")) {
                    return false;
                }
                if (cls.contains("CellLayout") || cls.contains("Workspace")) {
                    return true;
                }
                p = p.getParent();
                depth++;
            }
            return widgetHost.getWidth() > 0 && widgetHost.getHeight() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static synchronized void ensureWallpaperShader(Context ctx) {
        if (sWallpaperShader != null) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastWallpaperAttemptMs < 3000L) return;
        sLastWallpaperAttemptMs = now;

        try {
            Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
            if (appCtx == null) {
                appCtx = (Application) XposedHelpers.callStaticMethod(
                        Class.forName("android.app.ActivityThread"), "currentApplication");
            }
            if (appCtx == null) return;

            sScreenW = Math.max(1, appCtx.getResources().getDisplayMetrics().widthPixels);
            sScreenH = Math.max(1, appCtx.getResources().getDisplayMetrics().heightPixels);

            try {
                IntentFilter filter = new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED);
                appCtx.registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context c, Intent intent) {
                        synchronized (AgslLiquidGlassWidgetRenderer.class) {
                            sCachedWallpaper = null;
                            sWallpaperShader = null;
                            sLastWallpaperAttemptMs = 0L;
                        }
                    }
                }, filter);
            } catch (Throwable ignored) {}

            WallpaperManager wm = WallpaperManager.getInstance(appCtx);
            Drawable wpDrawable = wm.getDrawable();
            if (wpDrawable == null) return;

            Bitmap raw;
            if (wpDrawable instanceof BitmapDrawable && ((BitmapDrawable) wpDrawable).getBitmap() != null) {
                raw = ((BitmapDrawable) wpDrawable).getBitmap();
            } else {
                int dw = Math.max(1, wpDrawable.getIntrinsicWidth());
                int dh = Math.max(1, wpDrawable.getIntrinsicHeight());
                raw = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(raw);
                wpDrawable.setBounds(0, 0, dw, dh);
                wpDrawable.draw(c);
            }

            Bitmap scaled = Bitmap.createBitmap(sScreenW, sScreenH, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(scaled);
            float scale = Math.max((float) sScreenW / raw.getWidth(), (float) sScreenH / raw.getHeight());
            float dx = (sScreenW - raw.getWidth() * scale) * 0.5f;
            float dy = (sScreenH - raw.getHeight() * scale) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            sc.drawBitmap(raw, m, p);

            sCachedWallpaper = scaled;
            sWallpaperShader = new BitmapShader(sCachedWallpaper, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        } catch (Throwable t) {
            XposedBridge.log("OriginFlagshipHook -> ensureWallpaperShader err: " + t);
        }
    }

    private static View findFullCardView(ViewGroup host) {
        if (host.getChildCount() == 0) return null;
        View root = host.getChildAt(0);
        if (root == null) return null;

        int hostW = host.getWidth();
        int hostH = host.getHeight();

        ArrayDeque<View> q = new ArrayDeque<>();
        q.add(root);
        int visited = 0;
        View bestFallback = root;

        while (!q.isEmpty() && visited < 28) {
            View v = q.poll();
            visited++;
            Drawable bg = v.getBackground();
            int vw = v.getWidth();
            int vh = v.getHeight();
            boolean fullBounds = (hostW <= 0 || hostH <= 0) || (vw >= hostW * 0.80f && vh >= hostH * 0.80f);
            if (bg != null && fullBounds && !(v instanceof ImageView)) {
                return v;
            }
            if (fullBounds && v instanceof ViewGroup) {
                bestFallback = v;
            }
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    q.add(vg.getChildAt(i));
                }
            }
        }
        return bestFallback;
    }

    /**
     * Deep-strips opaque sub-panels inside target system widgets:
     * - Clock left/right split backgrounds
     * - Recorder white/black full-width waveform band
     * - Health square activity-rings backdrop box
     * - Notes full-bleed background ImageView
     * Preserves small badges/pills (like "Distance 0 km"), icons, and text.
     */
    private static void stripAllInnerOpaquePanels(View cardRoot) {
        if (!(cardRoot instanceof ViewGroup)) return;
        int rootW = cardRoot.getWidth();
        int rootH = cardRoot.getHeight();

        ArrayDeque<View> q = new ArrayDeque<>();
        q.add(cardRoot);
        int visited = 0;

        while (!q.isEmpty() && visited < 48) {
            View v = q.poll();
            visited++;

            if (v != cardRoot) {
                int vw = v.getWidth();
                int vh = v.getHeight();

                // Match:
                // 1) Half-card split panels (e.g. Clock left/right halves >= 38% width & >= 70% height)
                // 2) Full-width horizontal strips (e.g. Recorder waveform bar >= 80% width & >= 15% height)
                // 3) Large square inner boxes (e.g. Health rings box >= 35% width & >= 55% height)
                // 4) Full-card containers (>= 70% width & >= 50% height)
                boolean isSplitOrBoxPanel = (rootW <= 0 || rootH <= 0)
                        || (vw >= rootW * 0.35f && vh >= rootH * 0.55f)
                        || (vw >= rootW * 0.80f && vh >= rootH * 0.15f);

                Drawable bg = v.getBackground();
                if (bg != null && isSplitOrBoxPanel && !(v instanceof TextView) && isOpaqueCardSurface(bg)) {
                    STRIPPED_INNER_VIEWS.add(v);
                    v.setBackground(null);
                }

                // ONLY strip full-bleed card canvas ImageViews (>= 92% width AND >= 92% height, e.g. Notes card bg);
                // NEVER touch widget icons (like Device Battery phone/earbuds icons or Health rings)!
                if (v instanceof ImageView && rootW > 0 && rootH > 0) {
                    ImageView iv = (ImageView) v;
                    if (vw >= rootW * 0.88f && vh >= rootH * 0.88f && iv.getId() != android.R.id.icon) {
                        Drawable img = iv.getDrawable();
                        if (img != null) {
                            STRIPPED_BG_IMAGES.add(iv);
                            iv.setImageDrawable(null);
                        }
                    }
                }
            }

            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    q.add(vg.getChildAt(i));
                }
            }
        }
    }

    private static boolean isOpaqueCardSurface(Drawable d) {
        if (d instanceof ColorDrawable) {
            return Color.alpha(((ColorDrawable) d).getColor()) > 120;
        }
        return d instanceof GradientDrawable
                || d instanceof StateListDrawable
                || d instanceof LayerDrawable
                || d instanceof NinePatchDrawable
                || d instanceof RippleDrawable
                || d instanceof InsetDrawable
                || d instanceof BitmapDrawable;
    }

    private static boolean isTargetSystemWidgetPackage(String pkg) {
        if (pkg == null) return false;
        if (TARGET_WIDGET_PACKAGES.contains(pkg)) return true;
        String p = pkg.toLowerCase();
        if (!p.startsWith("com.vivo.") && !p.startsWith("com.android.bbk") && !p.startsWith("com.me.origin")) {
            return false;
        }
        return p.contains("recorder")
                || p.contains("soundrecorder")
                || p.contains("timerwidget")
                || p.contains("clock")
                || p.contains("weather")
                || p.contains("health")
                || p.contains("devicepower")
                || p.contains("notes")
                || p.contains("music");
    }

    private static void attachLiquidGlassToHost(AppWidgetHostView host) {
        if (host == null || host.getChildCount() == 0) return;
        if (host.getAppWidgetId() <= 0) return;
        AppWidgetProviderInfo info = host.getAppWidgetInfo();
        if (info == null || info.provider == null) return;

        String pkg = info.provider.getPackageName();
        if (!isTargetSystemWidgetPackage(pkg)) {
            return;
        }

        attachLiquidGlassToGenericContainer(host, false, pkg);
    }

    private static void clearStockVivoBlurIfPresent(View rootCard) {
        ArrayDeque<View> q = new ArrayDeque<>();
        if (rootCard.getParent() instanceof View) {
            q.add((View) rootCard.getParent());
        }
        q.add(rootCard);
        int visited = 0;
        while (!q.isEmpty() && visited < 40) {
            View target = q.poll();
            visited++;
            try {
                target.setRenderEffect(null);
            } catch (Throwable ignored) {}
            // Call Vivo framework View blur/material reset methods if present on Android 16 Vivo ROM
            String[] viewClearMethods = {"clearMaterial", "disableMaterial", "clearBlur", "removeBlurEffect"};
            for (String mName : viewClearMethods) {
                try {
                    XposedHelpers.callMethod(target, mName);
                } catch (Throwable ignored) {}
            }
            try {
                XposedHelpers.callMethod(target, "setMaterial", 0, 0);
            } catch (Throwable ignored) {}
            try {
                XposedHelpers.callMethod(target, "setBlurRadius", 0f);
            } catch (Throwable ignored) {}
            try {
                ClassLoader cl = sLauncherCl != null ? sLauncherCl : target.getClass().getClassLoader();
                if (cl != null) {
                    Class<?> vBlur = XposedHelpers.findClassIfExists("com.originui.core.utils.VBlurUtils", cl);
                    if (vBlur != null) {
                        // Call any single-arg static void VBlurUtils(View) method (clearMaterial / R8 equivalent)
                        for (java.lang.reflect.Method m : vBlur.getDeclaredMethods()) {
                            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                                    && m.getReturnType() == void.class
                                    && m.getParameterTypes().length == 1
                                    && m.getParameterTypes()[0] == View.class) {
                                try { m.invoke(null, target); } catch (Throwable ignored) {}
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}

            if (target instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) target;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    q.add(vg.getChildAt(i));
                }
            }
        }
    }

    /**
     * Health / Daily activities renders circular rings inside a square ImageView (often wrapped
     * in LayerDrawable / StateListDrawable or tinted off-white #E8ECF6).
     * 1) Clips the square rings view into a true circle via ViewOutlineProvider.setOval()
     * 2) Renders any Drawable to an ARGB_8888 Bitmap and keys out light neutral background pixels.
     */
    /**
     * Crash-free Health rings treatment:
     * Never mutate/recycle RemoteViews Bitmaps on CPU (which causes OOM/recycled-bitmap crashes
     * and eats the dark-mode green ring track). Instead, leave the rings Bitmap 100% untouched!
     */
    private static void keyOutWhiteSquareBitmaps(View cardRoot) {
        if (!(cardRoot instanceof ViewGroup)) return;
        int rootW = cardRoot.getWidth();
        int rootH = cardRoot.getHeight();
        if (rootW <= 0 || rootH <= 0) return;

        ArrayDeque<View> q = new ArrayDeque<>();
        q.add(cardRoot);
        int visited = 0;
        while (!q.isEmpty() && visited < 48) {
            View v = q.poll();
            visited++;
            if (v instanceof ImageView && !STRIPPED_BG_IMAGES.contains(v)) {
                ImageView iv = (ImageView) v;
                int vw = iv.getWidth();
                int vh = iv.getHeight();
                // Target the square rings graphic (~96..380px, aspect ratio ~1:1, < 75% of card width)
                if (vw >= 96 && vh >= 96 && vw < rootW * 0.75f && Math.abs(vw - vh) <= 32) {
                    iv.setClipToOutline(false);
                    Drawable d = iv.getDrawable();
                    if (d instanceof BitmapDrawable) {
                        Bitmap srcBmp = ((BitmapDrawable) d).getBitmap();
                        if (srcBmp != null && !srcBmp.isRecycled()) {
                            Bitmap cached = KEYED_RING_CACHE.get(srcBmp);
                            if (cached != null && !cached.isRecycled()) {
                                iv.setImageBitmap(cached);
                            } else {
                                Bitmap keyed = makeNeutralSquareTransparent(srcBmp);
                                if (keyed != null) {
                                    KEYED_RING_CACHE.put(srcBmp, keyed);
                                    iv.setImageBitmap(keyed);
                                }
                            }
                        }
                    }
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    q.add(vg.getChildAt(i));
                }
            }
        }
    }

    /**
     * Flood-fills ONLY neutral low-chroma grey/white square corners (#EFF0F7 light or #1F2735 dark)
     * and the center hole, while strictly protecting chromatic green/orange/blue ring tracks!
     * Never recycles srcBmp so RemoteViews never crashes.
     */
    private static Bitmap makeNeutralSquareTransparent(Bitmap src) {
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            if (w <= 16 || h <= 16 || w > 640 || h > 640) return null;

            int[] samples = {
                    src.getPixel(2, 2),
                    src.getPixel(w - 3, 2),
                    src.getPixel(2, h - 3),
                    src.getPixel(w - 3, h - 3)
            };
            int valid = 0;
            int sumR = 0, sumG = 0, sumB = 0;
            for (int c : samples) {
                if (Color.alpha(c) > 200) {
                    int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                    int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                    // Corner square fill is always low-chroma neutral white/grey/slate (chroma <= 26)
                    if (chroma <= 26) {
                        valid++;
                        sumR += r; sumG += g; sumB += b;
                    }
                }
            }
            if (valid < 3) return null;

            int bgR = sumR / valid;
            int bgG = sumG / valid;
            int bgB = sumB / valid;

            int[] pixels = new int[w * h];
            src.getPixels(pixels, 0, w, 0, 0, w, h);
            boolean[] seen = new boolean[w * h];
            int[] stack = new int[w * h];
            int sp = 0;

            int[] seeds = {0, w - 1, (h - 1) * w, h * w - 1, (h / 2) * w + (w / 2)};
            for (int s : seeds) {
                if (s >= 0 && s < pixels.length && !seen[s]) {
                    seen[s] = true;
                    stack[sp++] = s;
                }
            }

            while (sp > 0) {
                int idx = stack[--sp];
                int c = pixels[idx];
                int a = (c >>> 24) & 0xFF;
                if (a == 0) continue;
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                int dist = Math.abs(r - bgR) + Math.abs(g - bgG) + Math.abs(b - bgB);
                // Strict chroma <= 22 & dist <= 28 ensures green (#203B34, chroma=27) & orange/blue rings are NEVER eaten
                if (dist <= 28 && chroma <= 22) {
                    pixels[idx] = 0x00000000;
                    int x = idx % w;
                    int y = idx / w;
                    if (x > 0 && !seen[idx - 1]) { seen[idx - 1] = true; stack[sp++] = idx - 1; }
                    if (x + 1 < w && !seen[idx + 1]) { seen[idx + 1] = true; stack[sp++] = idx + 1; }
                    if (y > 0 && !seen[idx - w]) { seen[idx - w] = true; stack[sp++] = idx - w; }
                    if (y + 1 < h && !seen[idx + w]) { seen[idx + w] = true; stack[sp++] = idx + 1; }
                }
            }

            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            out.setPixels(pixels, 0, w, 0, 0, w, h);
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void softenOriginPlayerKeys(View cardRoot) {
        if (!(cardRoot instanceof ViewGroup)) return;
        int rootH = cardRoot.getHeight();
        if (rootH <= 0) return;

        int uiMode = cardRoot.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean isDark = (uiMode == Configuration.UI_MODE_NIGHT_YES);

        ArrayDeque<View> q = new ArrayDeque<>();
        q.add(cardRoot);
        int visited = 0;
        while (!q.isEmpty() && visited < 48) {
            View v = q.poll();
            visited++;
            if (v != cardRoot) {
                int vw = v.getWidth();
                int vh = v.getHeight();
                // Circular media control buttons inside 4x1 Origin Player (~45%..88% of pill height, roughly square)
                if (vw >= rootH * 0.42f && vw <= rootH * 0.92f && Math.abs(vw - vh) <= 18) {
                    Drawable bg = v.getBackground();
                    if (bg != null && !(bg instanceof LiquidGlassDrawable) && isOpaqueCardSurface(bg)) {
                        GradientDrawable softFrost = new GradientDrawable();
                        softFrost.setShape(GradientDrawable.OVAL);
                        softFrost.setColor(isDark ? 0x33FFFFFF : 0x48FFFFFF);
                        softFrost.setStroke(2, isDark ? 0x2EFFFFFF : 0x66FFFFFF);
                        STRIPPED_INNER_VIEWS.remove(v);
                        v.setBackground(softFrost);
                    }
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    q.add(vg.getChildAt(i));
                }
            }
        }
    }

    private static void attachLiquidGlassToGenericContainer(ViewGroup host, boolean isQuickCard, String pkgName) {
        try {
            if (host == null || host.getChildCount() == 0) return;
            if (!isWorkspaceWidgetView(host)) return;

            ensureWallpaperShader(host.getContext());

            View card = findFullCardView(host);
            if (card == null) return;

            float radius = 64f;
            try {
                radius = Settings.System.getFloat(
                        host.getContext().getContentResolver(), "launcher_widget_radius", 64f);
            } catch (Throwable ignored) {}
            if (isQuickCard && card.getHeight() > 0 && card.getHeight() <= 190) {
                radius = card.getHeight() * 0.5f;
            }

            clearStockVivoBlurIfPresent(host);
            clearStockVivoBlurIfPresent(card);
            stripAllInnerOpaquePanels(card);
            // If card is nested inside host's child(0), ensure host & intermediate wrapper don't hold Vivo stock blur/bg
            if (host.getChildCount() > 0) {
                View hChild = host.getChildAt(0);
                if (hChild != null && hChild != card) {
                    MANAGED_CARDS.add(hChild);
                    if (hChild.getBackground() != null && !(hChild.getBackground() instanceof LiquidGlassDrawable)) {
                        hChild.setBackground(null);
                    }
                }
            }
            if (pkgName != null && pkgName.contains("health")) {
                keyOutWhiteSquareBitmaps(card);
            }
            if (isQuickCard) {
                softenOriginPlayerKeys(card);
            }

            Drawable existing = card.getBackground();
            if (!(existing instanceof LiquidGlassDrawable)) {
                final LiquidGlassDrawable glassDrawable = new LiquidGlassDrawable(card, radius);
                MANAGED_CARDS.add(card);
                card.setBackground(glassDrawable);

                card.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    private int lastX = Integer.MIN_VALUE;
                    private int lastY = Integer.MIN_VALUE;
                    private final int[] loc = new int[2];

                    @Override
                    public boolean onPreDraw() {
                        if (!card.isAttachedToWindow()) return true;
                        card.getLocationOnScreen(loc);
                        if (loc[0] != lastX || loc[1] != lastY) {
                            lastX = loc[0];
                            lastY = loc[1];
                            glassDrawable.invalidateSelf();
                        }
                        return true;
                    }
                });
            } else {
                ((LiquidGlassDrawable) existing).setCornerRadius(radius);
            }

            final float finalRadius = radius;
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int w = view.getWidth();
                    int h = view.getHeight();
                    if (w > 0 && h > 0) {
                        outline.setRoundRect(0, 0, w, h, Math.min(finalRadius, Math.min(w, h) * 0.5f));
                    }
                }
            });
            card.setClipToOutline(true);
            card.invalidate();
        } catch (Throwable t) {
            XposedBridge.log("OriginFlagshipHook -> attachLiquidGlass err: " + t);
        }
    }

    private static Bitmap renderAgslOffscreenGpu(int w, int h, float posX, float posY, float radius, boolean isDark) {
        if (sWallpaperShader == null || w <= 0 || h <= 0) return null;
        ImageReader reader = null;
        HardwareRenderer renderer = null;
        try {
            reader = ImageReader.newInstance(
                    w, h, PixelFormat.RGBA_8888, 1,
                    HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
            renderer = new HardwareRenderer();
            renderer.setSurface(reader.getSurface());

            RenderNode node = new RenderNode("LiquidGlassDragSnapshot");
            node.setPosition(0, 0, w, h);

            RuntimeShader shader = new RuntimeShader(LIQUID_GLASS_A16_AGSL);
            shader.setInputShader("uWallpaper", sWallpaperShader);
            shader.setFloatUniform("uViewPos", posX, posY);
            shader.setFloatUniform("uViewSize", (float) w, (float) h);
            shader.setFloatUniform("uRadius", radius);
            shader.setFloatUniform("uBlurRadius", 28.0f);
            shader.setFloatUniform("uRefraction", 16.0f);
            shader.setFloatUniform("uIsDark", isDark ? 1.0f : 0.0f);

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(shader);

            android.graphics.RecordingCanvas rc = node.beginRecording(w, h);
            rc.drawRect(0f, 0f, (float) w, (float) h, p);
            node.endRecording();

            renderer.setContentRoot(node);
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();

            Image img = reader.acquireLatestImage();
            if (img != null) {
                HardwareBuffer hb = img.getHardwareBuffer();
                if (hb != null) {
                    Bitmap hwBmp = Bitmap.wrapHardwareBuffer(hb, null);
                    Bitmap swBmp = hwBmp != null ? hwBmp.copy(Bitmap.Config.ARGB_8888, false) : null;
                    if (hwBmp != null) hwBmp.recycle();
                    hb.close();
                    img.close();
                    return swBmp;
                }
                img.close();
            }
        } catch (Throwable ignored) {
        } finally {
            if (renderer != null) {
                try { renderer.destroy(); } catch (Throwable ignored) {}
            }
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static final class LiquidGlassDrawable extends Drawable {
        private final View mHostView;
        private RuntimeShader mShader;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] mLoc = new int[2];
        private float mRadius;
        private int mFallbackX = -1;
        private int mFallbackY = -1;

        LiquidGlassDrawable(View hostView, float radius) {
            this.mHostView = hostView;
            this.mRadius = radius;
            try {
                this.mShader = new RuntimeShader(LIQUID_GLASS_A16_AGSL);
                this.mPaint.setShader(mShader);
            } catch (Throwable t) {
                this.mShader = null;
            }
        }

        void setCornerRadius(float radius) {
            this.mRadius = radius;
            invalidateSelf();
        }

        void setFallbackPos(int x, int y) {
            this.mFallbackX = x;
            this.mFallbackY = y;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;

            if (sWallpaperShader == null) {
                ensureWallpaperShader(mHostView.getContext());
                if (sWallpaperShader == null) return;
            }

            int uiMode = mHostView.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            boolean isDark = (uiMode == Configuration.UI_MODE_NIGHT_YES);

            mHostView.getLocationOnScreen(mLoc);
            float posX = mLoc[0];
            float posY = mLoc[1];
            if (posX == 0f && posY == 0f && mFallbackX >= 0) {
                posX = mFallbackX;
                posY = mFallbackY;
            }

            if (!canvas.isHardwareAccelerated() || mShader == null) {
                Bitmap gpuSnapshot = renderAgslOffscreenGpu(w, h, posX, posY, mRadius, isDark);
                if (gpuSnapshot != null) {
                    canvas.drawBitmap(gpuSnapshot, 0f, 0f, null);
                    gpuSnapshot.recycle();
                }
                return;
            }

            try {
                mShader.setInputShader("uWallpaper", sWallpaperShader);
                mShader.setFloatUniform("uViewPos", posX, posY);
                mShader.setFloatUniform("uViewSize", (float) w, (float) h);
                mShader.setFloatUniform("uRadius", mRadius);
                mShader.setFloatUniform("uBlurRadius", 28.0f);
                mShader.setFloatUniform("uRefraction", 16.0f);
                mShader.setFloatUniform("uIsDark", isDark ? 1.0f : 0.0f);

                canvas.drawRect(0f, 0f, (float) w, (float) h, mPaint);
            } catch (Throwable ignored) {}
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            mPaint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
