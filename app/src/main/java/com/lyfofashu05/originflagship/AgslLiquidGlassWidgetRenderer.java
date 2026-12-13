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
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

public final class AgslLiquidGlassWidgetRenderer {

    private static final Set<View> MANAGED_CARDS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile boolean sInstalled = false;
    private static volatile Bitmap sCachedWallpaper = null;
    private static volatile BitmapShader sWallpaperShader = null;
    private static volatile int sScreenW = 1080;
    private static volatile int sScreenH = 2400;
    private static volatile long sLastWallpaperAttemptMs = 0L;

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

        try {
            XposedHelpers.findAndHookMethod(View.class, "setBackgroundResource", int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View && MANAGED_CARDS.contains(param.thisObject)) {
                        param.setResult(null);
                    }
                }
            });
            XposedHelpers.findAndHookMethod(View.class, "setBackground", Drawable.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View && MANAGED_CARDS.contains(param.thisObject)) {
                        Object bg = (param.args != null && param.args.length > 0) ? param.args[0] : null;
                        if (!(bg instanceof LiquidGlassDrawable)) {
                            param.setResult(null);
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedBridge.hookAllMethods(AppWidgetHostView.class, "updateAppWidget", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof AppWidgetHostView)) return;
                    final AppWidgetHostView host = (AppWidgetHostView) param.thisObject;
                    host.post(() -> {
                        try {
                            attachLiquidGlass(host);
                        } catch (Throwable ignored) {}
                    });
                }
            });
            XposedBridge.log("OriginFlagshipHook -> A16 AgslLiquidGlassWidgetRenderer installed (drag+picker safe)");
        } catch (Throwable t) {
            XposedBridge.log("OriginFlagshipHook -> AgslLiquidGlassWidgetRenderer hook err: " + t);
        }
    }

    private static boolean isWorkspaceWidget(AppWidgetHostView host) {
        try {
            if (!host.isAttachedToWindow()) return false;
            if (host.getAppWidgetId() <= 0) return false;
            AppWidgetProviderInfo info = host.getAppWidgetInfo();
            if (info == null || info.provider == null) return false;

            // Walk ancestors: workspace widgets sit inside CellLayout / Workspace; widget picker previews sit inside RecyclerView / BottomSheet
            ViewParent p = host.getParent();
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
            return host.getWidth() > 0 && host.getHeight() > 0;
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

    private static View findFullCardView(AppWidgetHostView host) {
        if (host.getChildCount() == 0) return null;
        View root = host.getChildAt(0);
        if (root == null) return null;

        int hostW = host.getWidth();
        int hostH = host.getHeight();

        ArrayDeque<View> q = new ArrayDeque<>();
        q.add(root);
        int visited = 0;
        View bestFallback = root;

        while (!q.isEmpty() && visited < 24) {
            View v = q.poll();
            visited++;
            Drawable bg = v.getBackground();
            int vw = v.getWidth();
            int vh = v.getHeight();
            boolean fullBounds = (hostW <= 0 || hostH <= 0) || (vw >= hostW * 0.80f && vh >= hostH * 0.80f);
            if (bg != null && fullBounds) {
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

    private static void stripInnerOpaqueCardSurfaces(View cardRoot) {
        if (!(cardRoot instanceof ViewGroup)) return;
        int rootW = cardRoot.getWidth();
        int rootH = cardRoot.getHeight();
        ViewGroup vg = (ViewGroup) cardRoot;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            Drawable bg = child.getBackground();
            if (bg != null && isOpaqueCardSurface(bg)) {
                if (rootW <= 0 || child.getWidth() >= rootW * 0.75f || child.getHeight() >= rootH * 0.75f) {
                    child.setBackground(null);
                }
            }
        }
    }

    private static boolean isOpaqueCardSurface(Drawable d) {
        if (d instanceof ColorDrawable) {
            return Color.alpha(((ColorDrawable) d).getColor()) > 200;
        }
        return d instanceof GradientDrawable || d instanceof StateListDrawable || d instanceof LayerDrawable;
    }

    private static void attachLiquidGlass(AppWidgetHostView host) {
        try {
            if (host == null || host.getChildCount() == 0) return;
            if (!isWorkspaceWidget(host)) return;

            AppWidgetProviderInfo info = host.getAppWidgetInfo();
            if (info != null && info.provider != null
                    && "com.vivo.devicepower".equals(info.provider.getPackageName())) {
                return;
            }

            ensureWallpaperShader(host.getContext());

            View card = findFullCardView(host);
            if (card == null) return;

            float radius = 64f;
            try {
                radius = Settings.System.getFloat(
                        host.getContext().getContentResolver(), "launcher_widget_radius", 64f);
            } catch (Throwable ignored) {}

            stripInnerOpaqueCardSurfaces(card);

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
                        outline.setRoundRect(0, 0, w, h, finalRadius);
                    }
                }
            });
            card.setClipToOutline(true);
            card.invalidate();
        } catch (Throwable t) {
            XposedBridge.log("OriginFlagshipHook -> attachLiquidGlass err: " + t);
        }
    }

    private static final class LiquidGlassDrawable extends Drawable {
        private final View mHostView;
        private RuntimeShader mShader;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mSoftwareFallbackFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mSoftwareFallbackStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBoundsF = new RectF();
        private final int[] mLoc = new int[2];
        private float mRadius;

        LiquidGlassDrawable(View hostView, float radius) {
            this.mHostView = hostView;
            this.mRadius = radius;
            try {
                this.mShader = new RuntimeShader(LIQUID_GLASS_A16_AGSL);
                this.mPaint.setShader(mShader);
            } catch (Throwable t) {
                this.mShader = null;
                XposedBridge.log("OriginFlagshipHook -> RuntimeShader compile err: " + t);
            }
            mSoftwareFallbackStroke.setStyle(Paint.Style.STROKE);
            mSoftwareFallbackStroke.setStrokeWidth(2.5f);
        }

        void setCornerRadius(float radius) {
            this.mRadius = radius;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;

            int uiMode = mHostView.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            boolean isDark = (uiMode == Configuration.UI_MODE_NIGHT_YES);

            // Software Canvas (e.g. Launcher DragShadow during tap-and-hold):
            // RuntimeShader does not render on software bitmaps, so draw clean frosted glass fallback
            if (!canvas.isHardwareAccelerated() || mShader == null || sWallpaperShader == null) {
                if (sWallpaperShader == null) {
                    ensureWallpaperShader(mHostView.getContext());
                }
                if (!canvas.isHardwareAccelerated() || mShader == null || sWallpaperShader == null) {
                    mBoundsF.set(0f, 0f, (float) w, (float) h);
                    mSoftwareFallbackFill.setColor(isDark ? 0x66181D26 : 0x66F5F9FF);
                    mSoftwareFallbackStroke.setColor(isDark ? 0x44FFFFFF : 0x88FFFFFF);
                    canvas.drawRoundRect(mBoundsF, mRadius, mRadius, mSoftwareFallbackFill);
                    canvas.drawRoundRect(mBoundsF, mRadius, mRadius, mSoftwareFallbackStroke);
                    return;
                }
            }

            try {
                mHostView.getLocationOnScreen(mLoc);
                mShader.setInputShader("uWallpaper", sWallpaperShader);
                mShader.setFloatUniform("uViewPos", (float) mLoc[0], (float) mLoc[1]);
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
