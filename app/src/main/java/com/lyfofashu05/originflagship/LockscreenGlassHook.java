package com.lyfofashu05.originflagship;

import android.animation.ValueAnimator;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LockscreenGlassHook implements IXposedHookLoadPackage {

    private static final long SCREEN_OFF_DEFER_MS = 450L;
    private static final long WIDGET_HOLD_DELAY_MS = 190L;
    private static final int MAX_HEADSUP_BLUR_RADIUS = 24;

    private static final Set<ClassLoader> PATCHED_CLS =
            Collections.newSetFromMap(new WeakHashMap<ClassLoader, Boolean>());
    private static final Map<View, Runnable> PENDING_GLASS_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());
    private static final Map<View, Runnable> PENDING_RIM_CLEARS =
            Collections.synchronizedMap(new WeakHashMap<View, Runnable>());

    private static final ThreadLocal<Boolean> IN_DEFERRED_CLEAR = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_DATE_GLASS = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_TIME_BLUR_CUSTOMIZED = new ThreadLocal<>();
    private static final Set<View> WIDGET_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<View, Boolean>()));
    private static final Map<View, WidgetHoldState> WIDGET_HOLD_STATES =
            Collections.synchronizedMap(new WeakHashMap<View, WidgetHoldState>());
    private static volatile View sActiveHeldWidget = null;
    private static boolean sWidgetHoldHooksInstalled = false;

    private static final class WidgetHoldState {
        boolean held = false;
        boolean down = false;
        float downRawX = 0f;
        float downRawY = 0f;
        Runnable holdRunnable = null;
        ValueAnimator animator = null;
        float currentScaleX = 1f;
        float currentScaleY = 1f;
        float currentMilky = 0f;
        float smoothNx = 0f;
        float smoothNy = 0f;
        float pivotXFrac = 0.5f;
        float pivotYFrac = 0.5f;
    }

    private static final Pattern DATE_TEXT_PATTERN = Pattern.compile(
            ".*\\b(mon|tue|wed|thu|fri|sat|sun|monday|tuesday|wednesday|thursday|friday|saturday|sunday|"
                    + "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|"
                    + "january|february|march|april|june|july|august|september|october|november|december)\\b.*"
    );

    private static boolean isKeyguardTimeView(View v) {
        Object cur = v;
        for (int depth = 0; depth < 6 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName().toLowerCase(Locale.ROOT);
            if (cn.contains("keyguard.time") || cn.contains("timecomponent")
                    || cn.contains("s9time") || cn.contains("keyguardclock")
                    || cn.contains("timefont")) {
                return true;
            }
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static boolean isKeyguardWidgetView(View v) {
        if (v == null) return false;
        if (WIDGET_VIEWS.contains(v)) return true;
        Object cur = v;
        for (int depth = 0; depth < 6 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName().toLowerCase(Locale.ROOT);
            if (cn.contains("keyguard.appwidget") || cn.contains("keyguardwidget")
                    || cn.contains("keyguard.widget")) {
                return true;
            }
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static boolean isKeyguardShortcutView(View v) {
        if (v == null) return false;
        Object cur = v;
        for (int depth = 0; depth < 6 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName().toLowerCase(Locale.ROOT);
            if (cn.contains("shortcuticon") || cn.contains("quicktoolview")
                    || cn.contains("keyguard.tools")) {
                return true;
            }
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static volatile long sLastKgCheckMs = 0L;
    private static volatile boolean sLastKgLocked = false;
    private static volatile KeyguardManager sKgMgr = null;

    private static boolean isKeyguardLockedCached(View v) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastKgCheckMs < 200L && sLastKgCheckMs != 0L) return sLastKgLocked;
        sLastKgCheckMs = now;
        try {
            if (sKgMgr == null && v != null && v.getContext() != null) {
                sKgMgr = (KeyguardManager) v.getContext().getSystemService(Context.KEYGUARD_SERVICE);
            }
            if (sKgMgr != null) sLastKgLocked = sKgMgr.isKeyguardLocked();
        } catch (Throwable ignored) {}
        return sLastKgLocked;
    }

    private static boolean isCollapsedNotifPillBg(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object parent = ((View) viewObj).getParent();
        if (parent instanceof View) {
            return parent.getClass().getName().contains("VivoKeyguardNotifiNumberView");
        }
        return false;
    }

    private static boolean isLockscreenNotifCardBg(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        View v = (View) viewObj;
        if (v.getVisibility() != View.VISIBLE) return false;
        if (!isKeyguardLockedCached(v)) return false;
        Object parent = v.getParent();
        if (!(parent instanceof View) || !parent.getClass().getName().contains("ExpandableNotificationRow")) {
            return false;
        }
        View row = (View) parent;
        if (row.getVisibility() != View.VISIBLE || isHeadsUpRowObject(row)) return false;
        // Skip child/collapsed rows nested inside an expanded parent group card
        // so NO phantom collapsed rim renders inside the middle of an expanded notification!
        try {
            Object isChild = XposedHelpers.callMethod(row, "isChildInGroup");
            if (Boolean.TRUE.equals(isChild)) return false;
        } catch (Throwable ignored) {}
        Object gp = row.getParent();
        for (int i = 0; i < 3 && gp instanceof View; i++) {
            String gpn = gp.getClass().getName();
            if (gpn.contains("NotificationChildrenContainer")
                    || gpn.contains("ExpandableNotificationRow")) {
                return false;
            }
            gp = ((View) gp).getParent();
        }
        return true;
    }

    private static boolean isKeyguardTimeOrWidgetView(View v) {
        return isKeyguardTimeView(v) || isKeyguardWidgetView(v) || isKeyguardShortcutView(v);
    }

    private static boolean containsClockDescendant(View v, int depth) {
        if (v == null || depth > 6) return false;
        String cn = v.getClass().getName().toLowerCase(Locale.ROOT);
        if (cn.contains("keyguard.time") || cn.contains("timecomponent")
                || cn.contains("s9time") || cn.contains("keyguardclock")
                || cn.contains("timefont")) {
            return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int n = Math.min(vg.getChildCount(), 16);
            for (int i = 0; i < n; i++) {
                if (containsClockDescendant(vg.getChildAt(i), depth + 1)) return true;
            }
        }
        return false;
    }

    private static View resolveWidgetRoot(View v) {
        if (v == null) return null;
        if (isKeyguardTimeView(v)) return null;
        int screenW = 1080;
        int screenH = 2400;
        try {
            if (v.getResources() != null && v.getResources().getDisplayMetrics() != null) {
                screenW = Math.max(v.getResources().getDisplayMetrics().widthPixels, 720);
                screenH = Math.max(v.getResources().getDisplayMetrics().heightPixels, 1280);
            }
        } catch (Throwable ignored) {}
        if (v.getWidth() > screenW * 0.62f || v.getHeight() > screenH * 0.25f) return null;
        if (containsClockDescendant(v, 0)) return null;
        View best = v;
        Object cur = v;
        for (int depth = 0; depth < 3 && cur instanceof View; depth++) {
            View cv = (View) cur;
            if (cv.getWidth() > screenW * 0.62f || cv.getHeight() > screenH * 0.25f) break;
            if (containsClockDescendant(cv, 0)) break;
            String cn = cv.getClass().getName().toLowerCase(Locale.ROOT);
            if (cn.contains("widgetitem") || cn.contains("widgetpreview")
                    || cn.contains("appwidgethostview") || cn.contains("widgetcontainer")) {
                best = cv;
                break;
            }
            cur = cv.getParent();
        }
        return best;
    }

    private static boolean isRegisteredWidgetOrChild(View rawV) {
        if (rawV == null || WIDGET_VIEWS.isEmpty()) return false;
        Object cur = rawV;
        for (int depth = 0; depth < 4 && cur instanceof View; depth++) {
            if (WIDGET_VIEWS.contains(cur)) return true;
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static boolean isWidgetHoldActiveFor(View v) {
        if (v == null || WIDGET_HOLD_STATES.isEmpty()) return false;
        Object cur = v;
        for (int depth = 0; depth < 5 && cur instanceof View; depth++) {
            WidgetHoldState st = WIDGET_HOLD_STATES.get(cur);
            if (st != null && (st.down || st.held)) return true;
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static WidgetHoldState getWidgetHoldState(View v) {
        WidgetHoldState st = WIDGET_HOLD_STATES.get(v);
        if (st == null) {
            st = new WidgetHoldState();
            WIDGET_HOLD_STATES.put(v, st);
        }
        return st;
    }

    /**
     * Kyant0 DampedDragAnimation elastic liquid-glass curve (in-place ONLY, ZERO translation):
     * gentle scale + SDF-clipped inner center milky glow + silky spring back on release.
     */
    private static void animateWidgetElastic(final View v, final WidgetHoldState st,
                                             final float targetSX, final float targetSY,
                                             final float targetMilky, final long durationMs) {
        if (v == null || st == null) return;
        if (st.animator != null) {
            st.animator.cancel();
            st.animator = null;
        }
        final float startSX = st.currentScaleX;
        final float startSY = st.currentScaleY;
        final float startM = st.currentMilky;
        final float px = v.getWidth() * st.pivotXFrac;
        final float py = v.getHeight() * st.pivotYFrac;
        final float dirX = st.smoothNx;
        final float dirY = st.smoothNy;
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(durationMs);
        va.setInterpolator(new LinearInterpolator());
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                // Closed-form underdamped spring response (zeta ~0.46, smooth zero-tremor settle)
                float spring = 1f - (float) (Math.exp(-5.4 * t) * Math.cos(11.6 * t));
                float sx = startSX + (targetSX - startSX) * spring;
                float sy = startSY + (targetSY - startSY) * spring;
                float m = startM + (targetMilky - startM) * Math.min(1f, t * 1.4f);
                st.currentScaleX = sx;
                st.currentScaleY = sy;
                st.currentMilky = m;
                v.setPivotX(px);
                v.setPivotY(py);
                v.setScaleX(sx);
                v.setScaleY(sy);
                Kyant0ClockRenderer.setSingleWidgetTouchGlow(v, m, dirX, dirY);
                v.invalidate();
            }
        });
        st.animator = va;
        va.start();
    }

    private static synchronized void ensureWidgetHoldHooks() {
        if (sWidgetHoldHooksInstalled) return;
        sWidgetHoldHooksInstalled = true;
        try {
            XposedBridge.hookAllMethods(View.class, "dispatchTouchEvent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!Kyant0ClockRenderer.isWidgetElasticHoldEnabled()) return;
                        if (!(param.thisObject instanceof View) || param.args == null || param.args.length < 1) return;
                        if (!(param.args[0] instanceof MotionEvent)) return;
                        final View rawV = (View) param.thisObject;
                        // Strictly leave Clock & date touch/drag 100% stock!
                        if (isKeyguardTimeView(rawV)) return;
                        final MotionEvent ev = (MotionEvent) param.args[0];
                        final int act = ev.getActionMasked();

                        if (act == MotionEvent.ACTION_DOWN) {
                            // ONLY match real registered widgets from updateWidgetBlurCustomized!
                            if (!isRegisteredWidgetOrChild(rawV)) return;
                            final View v = resolveWidgetRoot(rawV);
                            if (v == null || isKeyguardTimeView(v)) return;
                            if (sActiveHeldWidget != null && sActiveHeldWidget != v) {
                                View prev = sActiveHeldWidget;
                                WidgetHoldState prevSt = WIDGET_HOLD_STATES.get(prev);
                                if (prevSt != null && (prevSt.down || prevSt.held)) {
                                    prevSt.down = false;
                                    prevSt.held = false;
                                    if (prevSt.holdRunnable != null) {
                                        prev.removeCallbacks(prevSt.holdRunnable);
                                        prevSt.holdRunnable = null;
                                    }
                                    animateWidgetElastic(prev, prevSt, 1.0f, 1.0f, 0f, 320L);
                                }
                            }
                            final WidgetHoldState st = getWidgetHoldState(v);
                            if (st.down) return;
                            sActiveHeldWidget = v;
                            st.down = true;
                            st.held = false;
                            st.downRawX = ev.getRawX();
                            st.downRawY = ev.getRawY();
                            st.smoothNx = 0f;
                            st.smoothNy = 0f;
                            st.pivotXFrac = 0.5f;
                            st.pivotYFrac = 0.5f;
                            if (st.holdRunnable != null) v.removeCallbacks(st.holdRunnable);
                            st.holdRunnable = new Runnable() {
                                @Override
                                public void run() {
                                    if (!st.down || sActiveHeldWidget != v
                                            || !Kyant0ClockRenderer.isWidgetElasticHoldEnabled()) return;
                                    st.held = true;
                                    v.setAlpha(1.0f);
                                    // Rock-steady hold: NO tremor, NO jump, just subtle inner glow ready for drag!
                                    st.currentMilky = 0.35f;
                                    Kyant0ClockRenderer.setSingleWidgetTouchGlow(v, 0.35f, 0f, 0f);
                                    v.invalidate();
                                }
                            };
                            v.postDelayed(st.holdRunnable, WIDGET_HOLD_DELAY_MS);
                        } else if (act == MotionEvent.ACTION_MOVE) {
                            final View v = sActiveHeldWidget;
                            if (v == null) return;
                            final WidgetHoldState st = WIDGET_HOLD_STATES.get(v);
                            if (st == null || !st.held) return;
                            if (st.animator != null) {
                                st.animator.cancel();
                                st.animator = null;
                            }
                            float dx = ev.getRawX() - st.downRawX;
                            float dy = ev.getRawY() - st.downRawY;
                            float dist = (float) Math.hypot(dx, dy);
                            float targetNx = 0f;
                            float targetNy = 0f;
                            // 6px deadzone eliminates micro finger tremor while holding still!
                            if (dist >= 6f) {
                                float refW = Math.max(v.getWidth(), 140f);
                                float refH = Math.max(v.getHeight(), 140f);
                                targetNx = Math.max(-1f, Math.min(1f, dx / (refW * 0.90f)));
                                targetNy = Math.max(-1f, Math.min(1f, dy / (refH * 0.90f)));
                            }
                            // Low-pass EMA smoothing eliminates jitter completely
                            st.smoothNx += (targetNx - st.smoothNx) * 0.22f;
                            st.smoothNy += (targetNy - st.smoothNy) * 0.22f;

                            // Snap tiny noise to exact zero
                            float nx = Math.abs(st.smoothNx) < 0.015f ? 0f : st.smoothNx;
                            float ny = Math.abs(st.smoothNy) < 0.015f ? 0f : st.smoothNy;

                            // ONE-SIDED opposite-edge anchor pivot:
                            //   pull down (+ny) -> pivotY = 0 (TOP pinned, ONLY bottom stretches!)
                            //   pull up   (-ny) -> pivotY = h (BOTTOM pinned, ONLY top stretches!)
                            //   pull right(+nx) -> pivotX = 0 (LEFT pinned, ONLY right stretches!)
                            //   pull left (-nx) -> pivotX = w (RIGHT pinned, ONLY left stretches!)
                            st.pivotXFrac = Math.max(0f, Math.min(1f, 0.5f - 0.5f * nx));
                            st.pivotYFrac = Math.max(0f, Math.min(1f, 0.5f - 0.5f * ny));

                            // Pure one-sided capped stretch (0..+5.5%), ZERO squish on opposite axis!
                            float sx = 1.0f + Math.min(0.055f, Math.abs(nx) * 0.055f);
                            float sy = 1.0f + Math.min(0.055f, Math.abs(ny) * 0.055f);
                            float mag = Math.min(1f, (float) Math.hypot(nx, ny));
                            float glow = Math.min(1.0f, 0.35f + mag * 0.65f);

                            v.setPivotX(v.getWidth() * st.pivotXFrac);
                            v.setPivotY(v.getHeight() * st.pivotYFrac);
                            v.setScaleX(sx);
                            v.setScaleY(sy);
                            st.currentScaleX = sx;
                            st.currentScaleY = sy;
                            st.currentMilky = glow;
                            Kyant0ClockRenderer.setSingleWidgetTouchGlow(v, glow, nx, ny);
                            v.invalidate();
                        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                            final View v = sActiveHeldWidget;
                            if (v == null) return;
                            final WidgetHoldState st = WIDGET_HOLD_STATES.get(v);
                            if (st == null || (!st.down && !st.held)) return;
                            st.down = false;
                            if (st.holdRunnable != null) {
                                v.removeCallbacks(st.holdRunnable);
                                st.holdRunnable = null;
                            }
                            sActiveHeldWidget = null;
                            if (st.held) {
                                st.held = false;
                                animateWidgetElastic(v, st, 1.0f, 1.0f, 0f, 440L);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        // Prevent Vivo's stock greyed-out alpha dimming ONLY on the active widget & its children
        try {
            XposedBridge.hookAllMethods(View.class, "setAlpha", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (WIDGET_HOLD_STATES.isEmpty() || !Kyant0ClockRenderer.isWidgetElasticHoldEnabled()) return;
                        if (!(param.thisObject instanceof View) || param.args == null || param.args.length < 1) return;
                        if (!(param.args[0] instanceof Float)) return;
                        float alpha = (Float) param.args[0];
                        if (alpha >= 0.96f) return;
                        View v = (View) param.thisObject;
                        if (isKeyguardTimeView(v)) return;
                        if (isWidgetHoldActiveFor(v)) {
                            param.args[0] = 1.0f;
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    private static boolean isLockscreenDateView(View v) {
        if (v == null) return false;
        String clsName = v.getClass().getName().toLowerCase(Locale.ROOT);
        if (clsName.contains("date") || clsName.contains("week") || clsName.contains("lunar")) {
            return true;
        }
        try {
            int id = v.getId();
            if (id != View.NO_ID && v.getResources() != null) {
                String entry = v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                if (entry.contains("date") || entry.contains("week") || entry.contains("lunar")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) {
                String txt = cs.toString().trim().toLowerCase(Locale.ROOT);
                if (!txt.isEmpty() && txt.length() <= 36
                        && (DATE_TEXT_PATTERN.matcher(txt).matches()
                        || txt.contains("\u6708") || txt.contains("\u65e5"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static View findKeyguardTimeContainer(View sourceView) {
        View container = sourceView;
        for (int i = 0; i < 3; i++) {
            if (!(container.getParent() instanceof View)) break;
            View parent = (View) container.getParent();
            String pcn = parent.getClass().getName().toLowerCase(Locale.ROOT);
            if (pcn.contains("keyguard.time") || pcn.contains("timecomponent")
                    || pcn.contains("s9time") || pcn.contains("keyguardclock")
                    || pcn.contains("time")) {
                container = parent;
            } else {
                break;
            }
        }
        return container;
    }

    private static void collectDateViews(View root, View skip, List<View> out, int depth) {
        if (root == null || depth > 5) return;
        if (root != skip && isLockscreenDateView(root)) {
            out.add(root);
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectDateViews(vg.getChildAt(i), skip, out, depth + 1);
            }
        }
    }

    private static void propagateDelegatorGlassToDateViews(
            final Object delegator,
            final Method method,
            final View sourceView,
            final Object[] origArgs
    ) {
        if (delegator == null || method == null || sourceView == null || origArgs == null || origArgs.length == 0) return;
        if (Boolean.TRUE.equals(IN_DATE_GLASS.get())) return;
        if (!isKeyguardTimeView(sourceView)) return;

        View container = findKeyguardTimeContainer(sourceView);
        List<View> dateViews = new ArrayList<>();
        collectDateViews(container, sourceView, dateViews, 0);
        if (dateViews.isEmpty()) return;

        IN_DATE_GLASS.set(Boolean.TRUE);
        try {
            for (View dv : dateViews) {
                Object[] copy = origArgs.clone();
                copy[0] = dv;
                try {
                    XposedBridge.invokeOriginalMethod(method, delegator, copy);
                } catch (Throwable ignored) {}
            }
        } finally {
            IN_DATE_GLASS.set(Boolean.FALSE);
        }
    }

    private static void propagateVivoViewGlassToDateViews(
            final View sourceView,
            final Method method,
            final Object[] origArgs
    ) {
        if (sourceView == null || method == null || origArgs == null) return;
        if (Boolean.TRUE.equals(IN_DATE_GLASS.get())) return;
        if (!isKeyguardTimeView(sourceView)) return;

        View container = findKeyguardTimeContainer(sourceView);
        List<View> dateViews = new ArrayList<>();
        collectDateViews(container, sourceView, dateViews, 0);
        if (dateViews.isEmpty()) return;

        Object[] argsCopy = origArgs.clone();
        IN_DATE_GLASS.set(Boolean.TRUE);
        try {
            for (View dv : dateViews) {
                try {
                    Object vivoView = XposedHelpers.getObjectField(dv, "mVivoView");
                    if (vivoView != null && method.getDeclaringClass().isInstance(vivoView)) {
                        XposedBridge.invokeOriginalMethod(method, vivoView, argsCopy);
                    }
                } catch (Throwable ignored) {}
            }
        } finally {
            IN_DATE_GLASS.set(Boolean.FALSE);
        }
    }

    private static volatile String sCachedLiquidGlassShader = null;
    private static volatile boolean sFrameworkHooked = false;
    private static volatile boolean sIsThemeEditorProcess = false;
    private static volatile int sDebugLogCount = 0;
    private static volatile int sNotifDebugLogCount = 0;

    private static void patchFrameworkLiquidGlass(ClassLoader cl) {
        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_LIQUID_GLASS", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_REALTIME_BLUR", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_NATIVE_BLUR", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_SUPPORT_SPACE_SYSTEM", Boolean.TRUE);
                XposedHelpers.setStaticObjectField(blurSettings, "s_VERSION_SPACE_SYSTEM", Integer.valueOf(2));
                String shader = loadLiquidGlassShaderFromVivoRes();
                String effective = Kyant0ClockRenderer.getEffectiveShader(shader);
                if (effective != null) {
                    XposedHelpers.setStaticObjectField(blurSettings, "s_LIQUID_GLASS_SHADER_STRING", effective);
                }
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> lightConfig = XposedHelpers.findClassIfExists("android.view.sdf.utils.LightConfig", cl);
            if (lightConfig != null) {
                XposedHelpers.setStaticBooleanField(lightConfig, "enableLight", true);
                XposedHelpers.setStaticFloatField(lightConfig, "ampFactor", 1.65f);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isHeadsUpRowObject(Object rowObj) {
        if (rowObj == null) return false;
        try {
            Object pinned = XposedHelpers.callMethod(rowObj, "isPinned");
            if (Boolean.TRUE.equals(pinned)) return true;
        } catch (Throwable ignored) {}
        try {
            Object headsUp = XposedHelpers.callMethod(rowObj, "isHeadsUp");
            if (Boolean.TRUE.equals(headsUp)) return true;
        } catch (Throwable ignored) {}
        try {
            Object headsUpState = XposedHelpers.callMethod(rowObj, "isHeadsUpState");
            if (Boolean.TRUE.equals(headsUpState)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isInsideHeadsUpRow(Object viewObj) {
        if (!(viewObj instanceof View)) return false;
        Object cur = viewObj;
        for (int depth = 0; depth < 8 && cur instanceof View; depth++) {
            String cn = cur.getClass().getName();
            if (cn.contains("ExpandableNotificationRow")) {
                return isHeadsUpRowObject(cur);
            }
            if (cn.contains("HeadsUp")) {
                return true;
            }
            cur = ((View) cur).getParent();
        }
        return false;
    }

    private static void cancelPending(Map<View, Runnable> map, View v) {
        if (v == null) return;
        Runnable old = map.remove(v);
        if (old != null) v.removeCallbacks(old);
    }

    private static void scheduleDeferred(
            final Map<View, Runnable> map,
            final View v,
            final XC_MethodHook.MethodHookParam param
    ) {
        cancelPending(map, v);
        final Object target = param.thisObject;
        final Object[] argsCopy = (param.args != null) ? param.args.clone() : new Object[0];
        Runnable task = new Runnable() {
            @Override
            public void run() {
                map.remove(v);
                IN_DEFERRED_CLEAR.set(Boolean.TRUE);
                try {
                    XposedBridge.invokeOriginalMethod(param.method, target, argsCopy);
                } catch (Throwable ignored) {
                } finally {
                    IN_DEFERRED_CLEAR.set(Boolean.FALSE);
                }
            }
        };
        map.put(v, task);
        v.postDelayed(task, SCREEN_OFF_DEFER_MS);
    }

    private static String loadLiquidGlassShaderFromVivoRes() {
        if (sCachedLiquidGlassShader != null && !sCachedLiquidGlassShader.isEmpty()) {
            return sCachedLiquidGlassShader;
        }
        String[] apkPaths = {
                "/system/framework/vivo-res.apk",
                "/system_ext/framework/vivo-res.apk",
                "/product/framework/vivo-res.apk"
        };
        for (String path : apkPaths) {
            try (ZipFile zf = new ZipFile(path)) {
                ZipEntry entry = zf.getEntry("res/raw/shader_liquid_glass_effect.agsl");
                if (entry != null) {
                    try (InputStream is = zf.getInputStream(entry);
                         ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
                        String agsl = bos.toString(StandardCharsets.UTF_8.name());
                        if (!agsl.isEmpty()) {
                            sCachedLiquidGlassShader = agsl;
                            return agsl;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void installLockscreenFrameworkHooks(final ClassLoader cl, final boolean isSystemUi) {
        if (sFrameworkHooked) return;
        sFrameworkHooked = true;

        patchFrameworkLiquidGlass(cl);

        // Only ensure glass blur isn't hard-disabled by prop (never touch tierlevel/series/lowram/multiwindow)
        try {
            Class<?> sysProps = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
            if (sysProps != null) {
                XposedBridge.hookAllMethods(sysProps, "get", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && "persist.sys.disable_glass_blur".equals(param.args[0])) {
                            param.setResult("false");
                        }
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getBoolean", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && "persist.sys.disable_glass_blur".equals(param.args[0])) {
                            param.setResult(false);
                        }
                    }
                });
                XposedBridge.hookAllMethods(sysProps, "getInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0
                                && "debug.liquidglass.light.fps".equals(param.args[0])) {
                            param.setResult(Kyant0ClockRenderer.getTargetGlassFps());
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> blurSettings = XposedHelpers.findClassIfExists("android.view.blur.BlurRenderSettings", cl);
            if (blurSettings != null) {
                XposedBridge.hookAllMethods(blurSettings, "getLiquidGlassString", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Kyant0ClockRenderer.isEnabled()) {
                            param.setResult(Kyant0ClockRenderer.KYANT0_VIVO_SDF_AGSL);
                            Context ctx = (param.args != null && param.args.length > 0 && param.args[0] instanceof Context)
                                    ? (Context) param.args[0] : null;
                            Kyant0ClockRenderer.logDiag(ctx, "getLiquidGlassString -> KYANT0_VIVO_SDF_AGSL");
                            return;
                        }
                        Object res = param.getResult();
                        if (res == null || String.valueOf(res).trim().isEmpty()) {
                            String shader = loadLiquidGlassShaderFromVivoRes();
                            if (shader != null) param.setResult(shader);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Concrete VivoBlurRender: SpaceSystem & Glass enabled normally
        try {
            Class<?> vivoBlurRender = XposedHelpers.findClassIfExists("android.view.blur.VivoBlurRender", cl);
            if (vivoBlurRender != null) {
                try { XposedBridge.hookAllMethods(vivoBlurRender, "isSupportGlassEffect", XC_MethodReplacement.returnConstant(Boolean.TRUE)); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "isSpaceSystemEnabled", XC_MethodReplacement.returnConstant(Boolean.TRUE)); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "getSpaceSystemVersion", XC_MethodReplacement.returnConstant(2)); } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(vivoBlurRender, "getSpaceSystemLevel", XC_MethodReplacement.returnConstant(1)); } catch (Throwable ignored) {}
                try {
                    XposedBridge.hookAllMethods(vivoBlurRender, "initInputLRSync", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                                int cap = Kyant0ClockRenderer.getTargetGlassFps();
                                if ((Integer) param.args[0] > cap) {
                                    param.args[0] = cap;
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}

        // FtFeature: answer glass feature keys normally everywhere
        try {
            Class<?> ftFeature = XposedHelpers.findClassIfExists("android.util.FtFeature", cl);
            if (ftFeature != null) {
                XposedBridge.hookAllMethods(ftFeature, "isFeatureSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) return;
                        String key = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if (key.contains("glass")) {
                            param.setResult(true);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // Direct RuntimeShader hijack & live Kyant0 uniform sync (1:1 parity on lockscreen + editor)
        try {
            Class<?> rtShader = XposedHelpers.findClassIfExists("android.graphics.RuntimeShader", cl);
            if (rtShader != null) {
                XposedBridge.hookAllConstructors(rtShader, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length < 1 || !(param.args[0] instanceof String)) return;
                        String src = (String) param.args[0];
                        if (Kyant0ClockRenderer.isEnabled() && Kyant0ClockRenderer.isVivoLiquidGlassShader(src)) {
                            param.args[0] = Kyant0ClockRenderer.KYANT0_VIVO_SDF_AGSL;
                        } else if (Kyant0ClockRenderer.isWidgetEnabled() && Kyant0ClockRenderer.isVivoWidgetVibrancyShader(src)) {
                            param.args[0] = Kyant0ClockRenderer.KYANT0_WIDGET_VIBRANCY_AGSL;
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length < 1 || !(param.args[0] instanceof String)) return;
                        String src = (String) param.args[0];
                        boolean isClock = src.contains(Kyant0ClockRenderer.SHADER_MARKER);
                        boolean isWidget = src.contains(Kyant0ClockRenderer.WIDGET_SHADER_MARKER);
                        if (isClock || isWidget) {
                            if (param.hasThrowable()) {
                                Kyant0ClockRenderer.logDiag(null,
                                        (isWidget ? "WIDGET_RT_ERR: " : "RT_ERR: ") + param.getThrowable());
                                return;
                            }
                            Kyant0ClockRenderer.trackAndApply(
                                    param.thisObject,
                                    (sIsThemeEditorProcess ? "theme:" : "sysui:") + (isWidget ? "widget" : "clock")
                            );
                        }
                    }
                });

                XposedBridge.hookAllMethods(rtShader, "setFloatUniform", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length < 2 || !(param.args[0] instanceof String)) return;
                        String uName = (String) param.args[0];
                        if ("uLightIndensity".equals(uName) && param.args.length == 2 && param.args[1] instanceof Float) {
                            if ((Float) param.args[1] < 1.25f) param.args[1] = 1.25f;
                        } else if ("uGlobalIntensity".equals(uName) && param.args.length == 2 && param.args[1] instanceof Float) {
                            float v = (Float) param.args[1];
                            if (sDebugLogCount < 16) {
                                sDebugLogCount++;
                                Kyant0ClockRenderer.logDiag(null, "uGlobalIntensity=" + v
                                        + " tracked=" + Kyant0ClockRenderer.isTrackedShader(param.thisObject));
                            }
                            if (v > 0f && v < 1.0f) param.args[1] = 1.0f;
                        } else if ("uMaskColor".equals(uName) && param.args.length == 5 && param.args[4] instanceof Float) {
                            float a = (Float) param.args[4];
                            if (a > 0f && a < 0.34f) param.args[4] = 0.34f;
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length < 2 || !(param.args[0] instanceof String)) return;
                        String uName = (String) param.args[0];
                        if (("uGlobalIntensity".equals(uName) || "uLightIndensity".equals(uName))
                                && param.args.length == 2) {
                            Kyant0ClockRenderer.applyUniformsIfTracked(param.thisObject, (Method) param.method);
                        } else if ("uGeneratorLight1".equals(uName)) {
                            Kyant0ClockRenderer.applyUniformsIfTracked(param.thisObject, null);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        // VivoViewImpl: allow Liquid Glass / SpaceSystem normally on all views; keep light 24px blur cap on Heads-Up popups
        try {
            Class<?> vivoViewImpl = XposedHelpers.findClassIfExists("android.view.VivoViewImpl", cl);
            if (vivoViewImpl != null) {
                XposedBridge.hookAllMethods(vivoViewImpl, "setLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        View v = null;
                        try {
                            Object obj = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (obj instanceof View) v = (View) obj;
                        } catch (Throwable ignored) {}

                        if (sDebugLogCount < 8) {
                            sDebugLogCount++;
                            Kyant0ClockRenderer.logDiag(
                                    v != null ? v.getContext() : null,
                                    "setLiquidGlassEffect view=" + (v != null ? v.getClass().getName() : "null")
                                            + " kyant=" + Kyant0ClockRenderer.isEnabled()
                            );
                        }

                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                            float val = (Float) param.args[0];
                            if (val <= 0f) {
                                if (isSystemUi && v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                    scheduleDeferred(PENDING_GLASS_CLEARS, v, param);
                                    param.setResult(null);
                                    return;
                                }
                            } else {
                                cancelPending(PENDING_GLASS_CLEARS, v);
                                patchFrameworkLiquidGlass(cl);
                                if (val < 1.35f) param.args[0] = 1.35f;
                            }
                        } else {
                            patchFrameworkLiquidGlass(cl);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DATE_GLASS.get()) || Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float && (Float) param.args[0] <= 0f) {
                            return;
                        }
                        try {
                            Object obj = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (obj instanceof View) {
                                propagateVivoViewGlassToDateViews((View) obj, (Method) param.method, param.args);
                            }
                        } catch (Throwable ignored) {}
                    }
                });

                XposedBridge.hookAllMethods(vivoViewImpl, "setLiquidGlassRimLight", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        View v = null;
                        try {
                            Object obj = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (obj instanceof View) v = (View) obj;
                        } catch (Throwable ignored) {}

                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer) {
                            int state = (Integer) param.args[0];
                            if (state == 0) {
                                if (isSystemUi && v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                    scheduleDeferred(PENDING_RIM_CLEARS, v, param);
                                    param.setResult(null);
                                    return;
                                }
                            } else {
                                cancelPending(PENDING_RIM_CLEARS, v);
                                patchFrameworkLiquidGlass(cl);
                                if (param.args.length >= 2) param.args[1] = 1.65f;
                            }
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DATE_GLASS.get()) || Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Integer && (Integer) param.args[0] == 0) {
                            return;
                        }
                        try {
                            Object obj = XposedHelpers.getObjectField(param.thisObject, "mView");
                            if (obj instanceof View) {
                                propagateVivoViewGlassToDateViews((View) obj, (Method) param.method, param.args);
                            }
                        } catch (Throwable ignored) {}
                    }
                });

                // Cap heavy blur radius on Heads-Up popups; drive native clock/widget/shortcut pre-blur independently from Studio sliders
                for (Method m : vivoViewImpl.getDeclaredMethods()) {
                    if (m.isSynthetic() || m.isBridge()) continue;
                    String mName = m.getName();
                    if ("setLiquidGlassEffect".equals(mName) || "setLiquidGlassRimLight".equals(mName)) continue;
                    String lower = mName.toLowerCase(Locale.ROOT);
                    if ((lower.startsWith("set") || lower.startsWith("update")) && lower.contains("blurradius")) {
                        try {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam param) {
                                    Object v = null;
                                    try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                    if (v instanceof View && param.args != null) {
                                        View view = (View) v;
                                        boolean isShortcut = isKeyguardShortcutView(view);
                                        boolean isWidget = !isShortcut && isKeyguardWidgetView(view);
                                        boolean isClock = !isShortcut && !isWidget && isKeyguardTimeView(view);
                                        if ((isShortcut && Kyant0ClockRenderer.isShortcutEnabled())
                                                || (isWidget && Kyant0ClockRenderer.isWidgetEnabled())
                                                || (isClock && Kyant0ClockRenderer.isEnabled())) {
                                            float ratio = isShortcut
                                                    ? Kyant0ClockRenderer.getShortcutBlurRatio()
                                                    : (isWidget
                                                        ? Kyant0ClockRenderer.getWidgetBlurRatio()
                                                        : Kyant0ClockRenderer.getBlurRatio());
                                            for (int i = 0; i < param.args.length; i++) {
                                                if (param.args[i] instanceof Integer) {
                                                    param.args[i] = Math.round((Integer) param.args[i] * ratio);
                                                } else if (param.args[i] instanceof Float) {
                                                    param.args[i] = (Float) param.args[i] * ratio;
                                                }
                                            }
                                            return;
                                        }
                                    }
                                    if (isInsideHeadsUpRow(v) && param.args != null) {
                                        for (int i = 0; i < param.args.length; i++) {
                                            if (param.args[i] instanceof Integer && (Integer) param.args[i] > MAX_HEADSUP_BLUR_RADIUS) {
                                                param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                                            } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                                param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                                            }
                                        }
                                    }
                                }
                            });
                        } catch (Throwable ignored) {}
                    }
                }
                try {
                    XposedBridge.hookAllMethods(vivoViewImpl, "chooseMaterialBlurIteration", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args == null || param.args.length < 1) return;
                            if (!(param.args[0] instanceof Integer)) return;
                            Object v = null;
                            try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                            if (!(v instanceof View)) return;
                            View view = (View) v;
                            boolean isShortcut = isKeyguardShortcutView(view);
                            boolean isWidget = !isShortcut && isKeyguardWidgetView(view);
                            boolean isClock = !isShortcut && !isWidget && isKeyguardTimeView(view);
                            if ((isShortcut && Kyant0ClockRenderer.isShortcutEnabled())
                                    || (isWidget && Kyant0ClockRenderer.isWidgetEnabled())
                                    || (isClock && Kyant0ClockRenderer.isEnabled())) {
                                int orig = (Integer) param.args[0];
                                int targetIter = isShortcut
                                        ? Kyant0ClockRenderer.getShortcutHardwareBlurIterations(orig)
                                        : (isWidget
                                            ? Kyant0ClockRenderer.getWidgetHardwareBlurIterations(orig)
                                            : Kyant0ClockRenderer.getHardwareBlurIterations(orig));
                                if (sDebugLogCount < 24) {
                                    sDebugLogCount++;
                                    Kyant0ClockRenderer.logDiag(view.getContext(),
                                            "HW_BLUR iter shortcut=" + isShortcut + " widget=" + isWidget
                                                    + " " + orig + "->" + targetIter);
                                }
                                param.args[0] = targetIter;
                            }
                        }
                    });
                } catch (Throwable ignored) {}

                // Framework-level blur gates: Clock, Widgets & Shortcuts have independent Kyant0 controls
                // Strictly scoped to keyguard clock/widget/shortcut views — QS/Control Center/Notifications untouched!
                for (final String blurFn : new String[]{"setMaterialCustomized", "setBlurCustomized", "setWindowBlurCustomized"}) {
                    try {
                        XposedBridge.hookAllMethods(vivoViewImpl, blurFn, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (param.args == null || param.args.length < 1) return;
                                if (!(param.args[0] instanceof Float)) return;
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!(v instanceof View)) return;
                                View view = (View) v;
                                boolean isShortcut = isKeyguardShortcutView(view);
                                boolean isWidget = !isShortcut && isKeyguardWidgetView(view);
                                boolean isClock = !isShortcut && !isWidget && isKeyguardTimeView(view);
                                if (isShortcut && !Kyant0ClockRenderer.isShortcutEnabled()) return;
                                if (isWidget && !Kyant0ClockRenderer.isWidgetEnabled()) return;
                                if (isClock && !Kyant0ClockRenderer.isEnabled()) return;
                                if (!isShortcut && !isWidget && !isClock) return;
                                float orig = (Float) param.args[0];
                                float hwStrength = isShortcut
                                        ? Kyant0ClockRenderer.getShortcutHardwareBlurStrength()
                                        : (isWidget
                                            ? Kyant0ClockRenderer.getWidgetHardwareBlurStrength()
                                            : Kyant0ClockRenderer.getHardwareBlurStrength());
                                float target = (isWidget || isShortcut) ? hwStrength : Math.min(orig, hwStrength);
                                param.args[0] = target;
                                if (sDebugLogCount < 36) {
                                    sDebugLogCount++;
                                    Kyant0ClockRenderer.logDiag(view.getContext(),
                                            "FW_BLUR " + blurFn + " view=" + view.getClass().getSimpleName()
                                                    + " sc=" + isShortcut + " widget=" + isWidget
                                                    + " f0=" + orig + "->" + target);
                                }
                            }
                        });
                    } catch (Throwable ignored) {}
                }

                // Prevent framework from downsampling widget/clock/shortcut uBackground when Frost Blur <= 2px
                for (final String scaleFn : new String[]{"setVibrancyScaleFix", "setBlurScale", "setBlurBackgroundScale"}) {
                    try {
                        XposedBridge.hookAllMethods(vivoViewImpl, scaleFn, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (param.args == null || param.args.length < 1) return;
                                if (!(param.args[0] instanceof Float)) return;
                                Object v = null;
                                try { v = XposedHelpers.getObjectField(param.thisObject, "mView"); } catch (Throwable ignored) {}
                                if (!(v instanceof View)) return;
                                View view = (View) v;
                                boolean isShortcut = isKeyguardShortcutView(view);
                                boolean isWidget = !isShortcut && isKeyguardWidgetView(view);
                                boolean isClock = !isShortcut && !isWidget && isKeyguardTimeView(view);
                                if (isShortcut && Kyant0ClockRenderer.isShortcutEnabled()
                                        && Kyant0ClockRenderer.getShortcutBlurPx() <= 2.0f) {
                                    param.args[0] = 1.0f;
                                } else if (isWidget && Kyant0ClockRenderer.isWidgetEnabled()
                                        && Kyant0ClockRenderer.getWidgetBlurPx() <= 2.0f) {
                                    param.args[0] = 1.0f;
                                } else if (isClock && Kyant0ClockRenderer.isEnabled()
                                        && Kyant0ClockRenderer.getBlurPx() <= 2.0f) {
                                    param.args[0] = 1.0f;
                                }
                            }
                        });
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void patchLockscreenClassLoader(final ClassLoader cl, final String tag, final boolean isSystemUi) {
        if (cl == null) return;
        synchronized (PATCHED_CLS) {
            if (PATCHED_CLS.contains(cl)) return;
            PATCHED_CLS.add(cl);
        }

        patchFrameworkLiquidGlass(cl);
        int hooks = 0;

        // Enable Liquid Fusion in both Editor and SystemUIPlugin
        Class<?> vFeatureUtils = XposedHelpers.findClassIfExists("com.originui.core.utils.VFeatureUtils", cl);
        if (vFeatureUtils != null) hooks += hookBooleanMethod(vFeatureUtils, "isLiquidFusionEnabled", true);

        // 1. THEME EDITOR (com.bbk.theme — zero QS/Notifications here)
        if (sIsThemeEditorProcess) {
            try {
                Class<?> tierEnum = XposedHelpers.findClassIfExists("com.bbk.theme.utils.glass.MaterialEffectTier", cl);
                Class<?> xdC = XposedHelpers.findClassIfExists("xd.c", cl);
                if (tierEnum != null && xdC != null) {
                    Object strongTier = XposedHelpers.getStaticObjectField(tierEnum, "STRONG");
                    if (strongTier != null) {
                        XposedBridge.hookAllMethods(xdC, "getEffectTier", XC_MethodReplacement.returnConstant(strongTier));
                        hooks++;
                    }
                }
            } catch (Throwable ignored) {}

            Class<?> themeUcI = XposedHelpers.findClassIfExists("uc.i", cl);
            if (themeUcI != null) {
                hooks += hookBooleanMethod(themeUcI, "isClockBlurSupported", true);
                hooks += hookBooleanMethod(themeUcI, "isSimplifiedMode", false);
                hooks += hookBooleanMethod(themeUcI, "getHasWidgetGlass", true);
            }

            Class<?> themeUcB = XposedHelpers.findClassIfExists("uc.b", cl);
            if (themeUcB != null) hooks += hookBooleanMethod(themeUcB, "isSupportBlur", true);

            Class<?> themeGlassUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.u3", cl);
            if (themeGlassUtil != null) {
                hooks += hookBooleanMethod(themeGlassUtil, "isGlassSupported", true);
                hooks += hookBooleanMethod(themeGlassUtil, "isSupportGlassEffect", true);
                hooks += hookBooleanMethod(themeGlassUtil, "isSupportL2Glass", true);
                hooks += hookBooleanMethod(themeGlassUtil, "isL2GlassActive", true);
            }

            Class<?> themeBlurUtil = XposedHelpers.findClassIfExists("com.bbk.theme.utils.p0", cl);
            if (themeBlurUtil != null) {
                hooks += hookBooleanMethod(themeBlurUtil, "isFeatureSupportBlur", true);
                hooks += hookBooleanMethod(themeBlurUtil, "isSupportBlur", true);
            }

            Class<?> themeEditerDeep = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.utils.w1", cl);
            if (themeEditerDeep != null) {
                hooks += hookBooleanMethod(themeEditerDeep, "isMachineSupportDeep", true);
                hooks += hookBooleanMethod(themeEditerDeep, "isWallPaperNotSupportDeep", false);
            }

            Class<?> themeEditerLight = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.utils.f1", cl);
            if (themeEditerLight != null) {
                hooks += hookBooleanMethod(themeEditerLight, "isSupportReflectLight", true);
                hooks += hookBooleanMethod(themeEditerLight, "isSupportTouchLight", true);
            }

            Class<?> editThemeInfo = XposedHelpers.findClassIfExists("com.bbk.theme.themeEditer.bean.EditThemeInfo", cl);
            if (editThemeInfo != null) hooks += hookBooleanMethod(editThemeInfo, "is3DSupport", true);
        }

        // 2. HEADS-UP TINT REMOVAL + LOCKSCREEN NOTIFICATION & COLLAPSED PILL KYANT0 GLASS
        if (isSystemUi) {
            // 2a. NotificationBackgroundView: strip tint + render Kyant0 Liquid Glass on Lockscreen cards & collapsed pill
            Class<?> notifBgView = XposedHelpers.findClassIfExists(
                    "com.android.systemui.statusbar.notification.row.NotificationBackgroundView", cl
            );
            if (notifBgView != null) {
                XC_MethodHook stripNotifTint = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof Integer)) return;
                        if (isInsideHeadsUpRow(param.thisObject)
                                || (Kyant0ClockRenderer.isNotifEnabled()
                                    && (isCollapsedNotifPillBg(param.thisObject)
                                        || isLockscreenNotifCardBg(param.thisObject)))) {
                            param.args[0] = 0;
                        }
                    }
                };
                try { XposedBridge.hookAllMethods(notifBgView, "setTint", stripNotifTint); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(notifBgView, "setTintColor", stripNotifTint); hooks++; } catch (Throwable ignored) {}

                try {
                    XposedBridge.hookAllMethods(notifBgView, "onDraw", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isNotifEnabled()) return;
                            if (!(param.thisObject instanceof View)) return;
                            if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof Canvas)) return;
                            final View bgView = (View) param.thisObject;
                            if (bgView.getAlpha() <= 0.01f) return;

                            // Skip backgroundDimmed / secondary overlay layers so only ONE clean glass sheet draws
                            Object bgRoleTag = bgView.getTag(0x5F4E4247);
                            if (bgRoleTag == null) {
                                boolean isNormal = true;
                                try {
                                    int id = bgView.getId();
                                    if (id != View.NO_ID && bgView.getResources() != null) {
                                        String entry = bgView.getResources().getResourceEntryName(id);
                                        if (entry != null && entry.toLowerCase(Locale.ROOT).contains("dimmed")) {
                                            isNormal = false;
                                        }
                                    }
                                } catch (Throwable ignored) {}
                                bgRoleTag = isNormal ? Boolean.TRUE : Boolean.FALSE;
                                bgView.setTag(0x5F4E4247, bgRoleTag);
                            }
                            if (Boolean.FALSE.equals(bgRoleTag)) {
                                param.setResult(null);
                                return;
                            }

                            boolean isPill = isCollapsedNotifPillBg(bgView);
                            boolean isLsCard = !isPill && isLockscreenNotifCardBg(bgView);
                            if (!isPill && !isLsCard) return;

                            // Realtime ZERO-DELAY position/height tracker:
                            // 1px threshold + same-frame invalidate() (no 16ms postInvalidateOnAnimation lag!)
                            if (bgView.getTag(0x5F4E5447) == null) {
                                bgView.setTag(0x5F4E5447, Boolean.TRUE);
                                bgView.getViewTreeObserver().addOnPreDrawListener(
                                        new android.view.ViewTreeObserver.OnPreDrawListener() {
                                            private int lastX = Integer.MIN_VALUE;
                                            private int lastY = Integer.MIN_VALUE;
                                            private int lastW = -1;
                                            private int lastAH = -1;
                                            private final int[] loc = new int[2];

                                            @Override
                                            public boolean onPreDraw() {
                                                if (!bgView.isAttachedToWindow()) return true;
                                                if (!Kyant0ClockRenderer.isNotifEnabled()) return true;
                                                if (!isCollapsedNotifPillBg(bgView) && !isLockscreenNotifCardBg(bgView)) return true;
                                                bgView.getLocationOnScreen(loc);
                                                int w = bgView.getWidth();
                                                int ah = bgView.getHeight();
                                                try {
                                                    int f = XposedHelpers.getIntField(bgView, "mActualHeight");
                                                    if (f > 0) ah = f;
                                                } catch (Throwable ignored) {}
                                                if (Math.abs(loc[0] - lastX) >= 2
                                                        || Math.abs(loc[1] - lastY) >= 2
                                                        || Math.abs(w - lastW) >= 2
                                                        || Math.abs(ah - lastAH) >= 2) {
                                                    lastX = loc[0];
                                                    lastY = loc[1];
                                                    lastW = w;
                                                    lastAH = ah;
                                                    bgView.invalidate();
                                                }
                                                return true;
                                            }
                                        });
                            }

                            // ALWAYS use full outer notification card bounds (never a partial dirty clip rect
                            // or stale collapsed height when parent ExpandableNotificationRow is taller/expanded).
                            float topPx = 0f;
                            float drawH = bgView.getHeight();
                            try { topPx = XposedHelpers.getIntField(bgView, "mBackgroundTop"); } catch (Throwable ignored) {}
                            try {
                                int actualH = XposedHelpers.getIntField(bgView, "mActualHeight");
                                if (actualH > 8) drawH = actualH - topPx;
                            } catch (Throwable ignored) {}
                            if (!isPill && bgView.getParent() instanceof View) {
                                View pRow = (View) bgView.getParent();
                                try {
                                    int pActualH = XposedHelpers.getIntField(pRow, "mActualHeight");
                                    if (pActualH - topPx > drawH + 1f) {
                                        drawH = pActualH - topPx;
                                    }
                                } catch (Throwable ignored) {}
                            }
                            if (drawH <= 12f) {
                                param.setResult(null);
                                return;
                            }

                            float density = bgView.getResources() != null
                                    ? bgView.getResources().getDisplayMetrics().density : 2.75f;
                            float cornerR = isPill
                                    ? drawH * 0.5f
                                    : Math.min(drawH * 0.5f, 24f * density);
                            if (LockscreenShortcutGlassHook.drawKyant0RoundedRectGlass(
                                    bgView, (Canvas) param.args[0], topPx, drawH, cornerR)) {
                                if (sNotifDebugLogCount < 16) {
                                    sNotifDebugLogCount++;
                                    Kyant0ClockRenderer.logDiag(bgView.getContext(),
                                            "LS_NOTIF_GLASS pill=" + isPill + " " + bgView.getWidth() + "x" + Math.round(drawH)
                                                    + " blurPx=" + Kyant0ClockRenderer.getNotifBlurPx());
                                }
                                param.setResult(null);
                            }
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}
            }

            // 2a-2. Skip VivoNotificationBlurController double stock blur behind Lockscreen cards & collapsed pill
            Class<?> lsNotifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
            if (lsNotifBlurCtrl != null) {
                try {
                    XposedBridge.hookAllMethods(lsNotifBlurCtrl, "updateBlurVisible", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isNotifEnabled()) return;
                            if (param.args != null && param.args.length > 0
                                    && (isCollapsedNotifPillBg(param.args[0]) || isLockscreenNotifCardBg(param.args[0]))) {
                                param.setResult(0);
                            }
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}
                try {
                    XposedBridge.hookAllMethods(lsNotifBlurCtrl, "setMaterialRegion", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isNotifEnabled()) return;
                            if (param.args != null && param.args.length > 0
                                    && (isCollapsedNotifPillBg(param.args[0]) || isLockscreenNotifCardBg(param.args[0]))) {
                                param.setResult(null);
                            }
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}
            }

            // 2a-3. Lockscreen PIN Keypad & Input Field Kyant0 Liquid Glass + Elastic Stretch
            // Proven from device dump:
            //   * VivoNumKeyBg & vivo_pin_edittext are blurred via BlurDrawableController (NOT View.onDraw!)
            //   * VivoNumKeyAmbientBg draws the muddy stock ambient plate
            //   * VivoNumKeyBoardLightView draws the stock tap glow (100% UNTOUCHED!)
            final AtomicInteger keypadLogCount = new AtomicInteger(0);
            final java.util.Set<View> stretchedKeys =
                    Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<View, Boolean>()));

            final java.util.function.Consumer<View> ensureKeyStretch = key -> {
                if (key == null || !stretchedKeys.add(key)) return;
                try {
                    if (keypadLogCount.getAndIncrement() < 24) {
                        Kyant0ClockRenderer.logDiag(key.getContext(),
                                "KEYPAD_STRETCH_HOOKED view=" + key.getClass().getSimpleName());
                    }
                    key.post(() -> {
                        try {
                            key.setPivotX(key.getWidth() * 0.5f);
                            key.setPivotY(key.getHeight() * 0.5f);
                        } catch (Throwable ignored) {}
                    });
                    // Use non-consuming dispatch hook helper via subclassed click/press state?
                    // Safer: wrap via Field mListenerInfo.mOnTouchListener if present (zero stock break!)
                    Object li = null;
                    try { li = XposedHelpers.callMethod(key, "getListenerInfo"); } catch (Throwable ignored) {}
                    final android.view.View.OnTouchListener orig = li != null
                            ? (android.view.View.OnTouchListener) XposedHelpers.getObjectField(li, "mOnTouchListener")
                            : null;
                    key.setOnTouchListener((v, ev) -> {
                        if (Kyant0ClockRenderer.isKeypadElasticEnabled() && ev != null) {
                            int act = ev.getActionMasked();
                            if (act == MotionEvent.ACTION_DOWN) {
                                v.animate().cancel();
                                v.setPivotX(v.getWidth() * 0.5f);
                                v.setPivotY(v.getHeight() * 0.5f);
                                v.animate().scaleX(1.10f).scaleY(1.10f)
                                        .setDuration(85L)
                                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                                        .start();
                            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                                v.animate().cancel();
                                v.animate().scaleX(1.0f).scaleY(1.0f)
                                        .setDuration(260L)
                                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.0f))
                                        .start();
                            }
                        }
                        return orig != null && orig.onTouch(v, ev);
                    });
                } catch (Throwable ignored) {}
            };

            final java.util.function.Function<View, Integer> classifyKeypadView = v -> {
                if (v == null) return 0; // 0=none, 1=circle key bg, 2=pin input capsule, 3=ambient hide
                String cn = v.getClass().getName();
                if ("com.android.keyguard.vivo.bouncer.VivoNumKeyBg".equals(cn)) return 1;
                if ("com.android.keyguard.vivo.bouncer.VivoNumKeyAmbientBg".equals(cn)) return 3;
                Object kpTag = v.getTag(0x5F4B5049);
                if (kpTag instanceof Integer) return (Integer) kpTag;
                int role = 0;
                try {
                    int id = v.getId();
                    if (id != View.NO_ID && v.getResources() != null) {
                        String name = v.getResources().getResourceEntryName(id);
                        if ("vivo_pin_edittext".equals(name)) role = 2;
                        else if ("vivo_num_key_bg".equals(name)) role = 1;
                        else if ("vivo_num_key_ambient_bg".equals(name)) role = 3;
                    }
                } catch (Throwable ignored) {}
                try { v.setTag(0x5F4B5049, role); } catch (Throwable ignored) {}
                return role;
            };

            // A) Swap incoming stock/BlurDrawable background directly on VivoNumKeyBg & vivo_pin_edittext
            try {
                XposedBridge.hookAllMethods(android.view.View.class, "setBackgroundDrawable", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!Kyant0ClockRenderer.isKeypadEnabled()) return;
                        if (!(param.thisObject instanceof View)) return;
                        if (param.args == null || param.args.length == 0) return;
                        if (param.args[0] instanceof LockscreenShortcutGlassHook.Kyant0KeypadGlassDrawable) return;
                        View v = (View) param.thisObject;
                        int role = classifyKeypadView.apply(v);
                        if (role == 1 || role == 2) {
                            param.args[0] = new LockscreenShortcutGlassHook.Kyant0KeypadGlassDrawable(v, role == 1);
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                try { v.setRenderEffect(null); } catch (Throwable ignored) {}
                            }
                            if (keypadLogCount.getAndIncrement() < 24) {
                                Kyant0ClockRenderer.logDiag(v.getContext(),
                                        "KEYPAD_BG_SWAP role=" + role + " view=" + v.getClass().getSimpleName());
                            }
                            if (role == 1 && v.getParent() instanceof View) {
                                View p = (View) v.getParent();
                                if (p.getClass().getName().contains("VivoNumPadKey")) {
                                    ensureKeyStretch.accept(p);
                                }
                            }
                        } else if (role == 3) {
                            param.args[0] = null;
                            v.setAlpha(0f);
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}

            // B) Intercept Vivo BlurDrawableController directly so NO stock blur registers on keypad/PIN!
            Class<?> blurDrawCtrlCls = XposedHelpers.findClassIfExists(
                    "com.vivo.blur.BlurDrawableController", cl);
            if (blurDrawCtrlCls != null) {
                for (Method m : blurDrawCtrlCls.getDeclaredMethods()) {
                    if (m.isSynthetic() || m.isBridge()) continue;
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (!Kyant0ClockRenderer.isKeypadEnabled()) return;
                                if (param.args == null || param.args.length == 0) return;
                                for (Object arg : param.args) {
                                    if (!(arg instanceof View)) continue;
                                    View v = (View) arg;
                                    int role = classifyKeypadView.apply(v);
                                    if (role == 1 || role == 2) {
                                        LockscreenShortcutGlassHook.applyKeypadGlassBackground(v, role == 1);
                                        if (keypadLogCount.getAndIncrement() < 24) {
                                            Kyant0ClockRenderer.logDiag(v.getContext(),
                                                    "KEYPAD_BLUR_KILL " + param.method.getName()
                                                            + " role=" + role + " view=" + v.getClass().getSimpleName());
                                        }
                                        if (role == 1 && v.getParent() instanceof View) {
                                            View p = (View) v.getParent();
                                            if (p.getClass().getName().contains("VivoNumPadKey")) {
                                                ensureKeyStretch.accept(p);
                                            }
                                        }
                                        param.setResult(m.getReturnType() == boolean.class ? false
                                                : (m.getReturnType() == int.class ? 0 : null));
                                        return;
                                    } else if (role == 3) {
                                        v.setAlpha(0f);
                                        param.setResult(m.getReturnType() == boolean.class ? false
                                                : (m.getReturnType() == int.class ? 0 : null));
                                        return;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
            }

            // C) Guarantee attachment on VivoNumKeyBg & VivoNumKeyAmbientBg construction
            Class<?> numKeyBgCls = XposedHelpers.findClassIfExists(
                    "com.android.keyguard.vivo.bouncer.VivoNumKeyBg", cl);
            if (numKeyBgCls != null) {
                try {
                    XposedBridge.hookAllConstructors(numKeyBgCls, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isKeypadEnabled()) return;
                            if (!(param.thisObject instanceof View)) return;
                            final View bg = (View) param.thisObject;
                            bg.post(() -> {
                                LockscreenShortcutGlassHook.applyKeypadGlassBackground(bg, true);
                                if (bg.getParent() instanceof View) {
                                    View p = (View) bg.getParent();
                                    if (p.getClass().getName().contains("VivoNumPadKey")) {
                                        ensureKeyStretch.accept(p);
                                    }
                                }
                            });
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}
            }

            Class<?> numKeyAmbientCls = XposedHelpers.findClassIfExists(
                    "com.android.keyguard.vivo.bouncer.VivoNumKeyAmbientBg", cl);
            if (numKeyAmbientCls != null) {
                try {
                    XposedBridge.hookAllConstructors(numKeyAmbientCls, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isKeypadEnabled()) return;
                            if (!(param.thisObject instanceof View)) return;
                            final View amb = (View) param.thisObject;
                            amb.setAlpha(0f);
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}
            }

            // D) Guarantee elastic stretch hook on VivoNumPadKey even if BlurDrawableController never fires
            Class<?> numPadKeyCls = XposedHelpers.findClassIfExists(
                    "com.android.keyguard.vivo.bouncer.VivoNumPadKey", cl);
            if (numPadKeyCls != null) {
                try {
                    XposedBridge.hookAllConstructors(numPadKeyCls, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!(param.thisObject instanceof View)) return;
                            final View key = (View) param.thisObject;
                            key.post(() -> ensureKeyStretch.accept(key));
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}
            }

            // 2b. Heads-Up tint removal on ExpandableNotificationRow / ActivatableNotificationView
            for (String rowClsName : new String[]{
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
                    "com.android.systemui.statusbar.notification.row.ActivatableNotificationView"
            }) {
                Class<?> rCls = XposedHelpers.findClassIfExists(rowClsName, cl);
                if (rCls == null) continue;
                XC_MethodHook clearRowTint = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isHeadsUpRowObject(param.thisObject)
                                && param.args != null && param.args.length > 0
                                && param.args[0] instanceof Integer) {
                            param.args[0] = 0;
                        }
                    }
                };
                try { XposedBridge.hookAllMethods(rCls, "setBackgroundTintColor", clearRowTint); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(rCls, "setTintColor", clearRowTint); hooks++; } catch (Throwable ignored) {}
            }

            // 2c. VivoNotificationBlurController: cap heavy laggy blur radius to 24px
            Class<?> notifBlurCtrl = XposedHelpers.findClassIfExists("com.vivo.blur.VivoNotificationBlurController", cl);
            if (notifBlurCtrl != null) {
                XC_MethodHook capReturnRadius = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (res instanceof Integer && (Integer) res > MAX_HEADSUP_BLUR_RADIUS) {
                            param.setResult(MAX_HEADSUP_BLUR_RADIUS);
                        } else if (res instanceof Float && (Float) res > (float) MAX_HEADSUP_BLUR_RADIUS) {
                            param.setResult((float) MAX_HEADSUP_BLUR_RADIUS);
                        }
                    }
                };
                XC_MethodHook capArgRadius = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null) return;
                        for (int i = 0; i < param.args.length; i++) {
                            if (param.args[i] instanceof Integer && (Integer) param.args[i] > MAX_HEADSUP_BLUR_RADIUS) {
                                param.args[i] = MAX_HEADSUP_BLUR_RADIUS;
                            } else if (param.args[i] instanceof Float && (Float) param.args[i] > (float) MAX_HEADSUP_BLUR_RADIUS) {
                                param.args[i] = (float) MAX_HEADSUP_BLUR_RADIUS;
                            }
                        }
                    }
                };
                try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotifBlurRadius", capReturnRadius); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(notifBlurCtrl, "getNotificationBlurRadius", capReturnRadius); hooks++; } catch (Throwable ignored) {}
                try { XposedBridge.hookAllMethods(notifBlurCtrl, "setNotifBlurRadius", capArgRadius); hooks++; } catch (Throwable ignored) {}
                hooks++;
            }
        }

        // 3. NATIVE STOCK CLOCK LIQUID GLASS GATES
        Class<?> clockMaterialCls = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial", cl
        );
        if (clockMaterialCls != null) {
            try { XposedHelpers.setStaticObjectField(clockMaterialCls, "sIsGlassSupported", Boolean.TRUE); hooks++; } catch (Throwable ignored) {}
            try { XposedHelpers.setStaticObjectField(clockMaterialCls, "sIsBlurSupported", Boolean.TRUE); hooks++; } catch (Throwable ignored) {}
        }

        Class<?> clockCompanion = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.material.entity.ClockMaterial$Companion", cl
        );
        if (clockCompanion != null) {
            for (String mName : new String[]{"initGlassSupported", "access$initGlassSupported"}) {
                try {
                    XposedBridge.hookAllMethods(clockCompanion, mName, XC_MethodReplacement.returnConstant(Boolean.TRUE));
                    hooks++;
                } catch (Throwable ignored) {}
            }
            hooks += hookBooleanMethod(clockCompanion, "isGlassSupported", true);
            hooks += hookBooleanMethod(clockCompanion, "isBlurSupported", true);
            hooks += hookBooleanMethod(clockCompanion, "isNormalFusionForGlass", true);
        }

        Class<?> timeStyleData = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.time.model.TimeStyleData", cl
        );
        if (timeStyleData != null) {
            try {
                XposedBridge.hookAllMethods(timeStyleData, "fixTimeBlurSupport", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length >= 2) {
                            param.args[0] = true;
                            param.args[1] = true;
                        }
                    }
                });
                hooks++;
            } catch (Throwable ignored) {}
        }

        // 4. LOCKSCREEN WIDGET GLASS GATES
        String[] widgetExactClasses = {
                "com.vivo.systemuiplugin.keyguard.appwidget.entity.WidgetMaterial",
                "com.vivo.systemuiplugin.keyguard.appwidget.entity.WidgetMaterial$Companion",
                "com.vivo.systemuiplugin.keyguard.appwidget.util.WidgetBlurHelper"
        };
        for (String clsName : widgetExactClasses) {
            Class<?> c = XposedHelpers.findClassIfExists(clsName, cl);
            if (c == null) continue;
            hooks += hookBooleanMethod(c, "isGlassSupported", true);
            hooks += hookBooleanMethod(c, "isSupportGlass", true);
            hooks += hookBooleanMethod(c, "isSupportGlassEffect", true);
            hooks += hookBooleanMethod(c, "isBlurSupported", true);
            hooks += hookBooleanMethod(c, "isSupportBlur", true);
        }

        // 5. KEYGUARD-ONLY BLUR DELEGATOR
        Class<?> kgBlurDelegator = XposedHelpers.findClassIfExists(
                "com.vivo.systemuiplugin.keyguard.blur.VivoMaterialBlurDelegator", cl
        );
        if (kgBlurDelegator != null) {
            try {
                XposedBridge.hookAllMethods(kgBlurDelegator, "setLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            cancelPending(PENDING_GLASS_CLEARS, (View) param.args[0]);
                        }
                        patchFrameworkLiquidGlass(cl);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            propagateDelegatorGlassToDateViews(param.thisObject, (Method) param.method, (View) param.args[0], param.args);
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "clearLiquidGlassEffect", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(IN_DEFERRED_CLEAR.get())) return;
                        if (isSystemUi && param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            View v = (View) param.args[0];
                            if (v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                                scheduleDeferred(PENDING_GLASS_CLEARS, v, param);
                                param.setResult(null);
                            }
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "setLiquidGlassRimLightIfNeeded", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        patchFrameworkLiquidGlass(cl);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof View) {
                            propagateDelegatorGlassToDateViews(param.thisObject, (Method) param.method, (View) param.args[0], param.args);
                        }
                    }
                });

                XposedBridge.hookAllMethods(kgBlurDelegator, "setEnableWindowBlurDrawFallbackColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                            param.args[0] = false;
                        }
                    }
                });
                // Exact verified hardware blur entry points (from kyant_prod_research dump):
                //   updateTimeBlurCustomized stock f1=0.37 (normalized 0..1 scale, NOT pixels!)
                //   Mapping 0..32px -> f1=0.00..0.42 uses Vivo's hardware separable Gaussian pyramid:
                //     0 lines, 0 banding, 0 grain, ~12x lower GPU load than per-pixel AGSL multi-tap blur!
                try {
                    XposedBridge.hookAllMethods(kgBlurDelegator, "updateTimeBlurCustomized", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isEnabled() || param.args == null || param.args.length < 6) return;
                            if (!(param.args[0] instanceof View)) return;
                            IN_TIME_BLUR_CUSTOMIZED.set(Boolean.TRUE);
                            View v = (View) param.args[0];
                            float hwStrength = Kyant0ClockRenderer.getHardwareBlurStrength();
                            if (sDebugLogCount < 24) {
                                sDebugLogCount++;
                                Kyant0ClockRenderer.logDiag(v.getContext(),
                                        "HW_BLUR updateTimeBlurCustomized f1=" + param.args[4]
                                                + "->" + hwStrength + " f2=" + param.args[5]);
                            }
                            if (param.args[4] instanceof Float) param.args[4] = hwStrength;
                            if (hwStrength <= 0.001f && param.args[5] instanceof Float) param.args[5] = 0f;
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            IN_TIME_BLUR_CUSTOMIZED.set(Boolean.FALSE);
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}

                // Lockscreen Widgets 1:1 Kyant0 parity:
                //   Widgets call updateWidgetBlurCustomized() -> setMaterialCustomized(f1=0.37) ->
                //   setVibrancyEffect(shader_vibrancy_effect.agsl, uType=2).
                //   Our RuntimeShader.<init> hook swaps shader_vibrancy_effect.agsl directly with
                //   KYANT0_WIDGET_VIBRANCY_AGSL, keeping R/G/B masks & crisp icons 100% intact!
                try {
                    XposedBridge.hookAllMethods(kgBlurDelegator, "updateWidgetBlurCustomized", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!Kyant0ClockRenderer.isWidgetEnabled() || param.args == null || param.args.length < 4) return;
                            if (!(param.args[0] instanceof View)) return;
                            View v = (View) param.args[0];
                            WIDGET_VIEWS.add(v);
                            View root = resolveWidgetRoot(v);
                            if (root != null) WIDGET_VIEWS.add(root);
                            ensureWidgetHoldHooks();
                            if (param.args[2] != null) {
                                Kyant0ClockRenderer.registerWidgetShader(v, param.args[2]);
                                if (root != null) Kyant0ClockRenderer.registerWidgetShader(root, param.args[2]);
                                Kyant0ClockRenderer.applyUniformsIfTracked(param.args[2], null);
                            }
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}

                try {
                    XposedBridge.hookAllMethods(kgBlurDelegator, "setMaterialCustomized", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args == null || param.args.length < 3) return;
                            if (!(param.args[0] instanceof View)) return;
                            // Avoid double-scaling f1 when updateTimeBlurCustomized already mapped it
                            if (Boolean.TRUE.equals(IN_TIME_BLUR_CUSTOMIZED.get())) return;
                            View v = (View) param.args[0];
                            boolean isWidget = isKeyguardWidgetView(v);
                            boolean isClock = !isWidget && isKeyguardTimeView(v);
                            if (isWidget && !Kyant0ClockRenderer.isWidgetEnabled()) return;
                            if (isClock && !Kyant0ClockRenderer.isEnabled()) return;
                            if (!isWidget && !isClock) return;
                            if (param.args[1] instanceof Float) {
                                float orig = (Float) param.args[1];
                                float hwStrength = isWidget
                                        ? Kyant0ClockRenderer.getWidgetHardwareBlurStrength()
                                        : Kyant0ClockRenderer.getHardwareBlurStrength();
                                float target = isWidget ? hwStrength : Math.min(orig, hwStrength);
                                if (sDebugLogCount < 24) {
                                    sDebugLogCount++;
                                    Kyant0ClockRenderer.logDiag(v.getContext(),
                                            "HW_BLUR setMaterialCustomized view=" + v.getClass().getSimpleName()
                                                    + " widget=" + isWidget + " f1=" + orig + "->" + target);
                                }
                                param.args[1] = target;
                            }
                        }
                    });
                    hooks++;
                } catch (Throwable ignored) {}

                for (Method dm : kgBlurDelegator.getDeclaredMethods()) {
                    if (dm.isSynthetic() || dm.isBridge()) continue;
                    String dName = dm.getName();
                    if (!dName.toLowerCase(Locale.ROOT).contains("blurradius")) continue;
                    try {
                        XposedBridge.hookMethod(dm, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (param.args == null || param.args.length < 2) return;
                                if (!(param.args[0] instanceof View)) return;
                                View v = (View) param.args[0];
                                boolean isWidget = isKeyguardWidgetView(v);
                                boolean isClock = !isWidget && isKeyguardTimeView(v);
                                if (isWidget && !Kyant0ClockRenderer.isWidgetEnabled()) return;
                                if (isClock && !Kyant0ClockRenderer.isEnabled()) return;
                                if (!isWidget && !isClock) return;
                                float ratio = isWidget
                                        ? Kyant0ClockRenderer.getWidgetBlurRatio()
                                        : Kyant0ClockRenderer.getBlurRatio();
                                for (int i = 1; i < param.args.length; i++) {
                                    if (param.args[i] instanceof Integer) {
                                        param.args[i] = Math.round((Integer) param.args[i] * ratio);
                                    } else if (param.args[i] instanceof Float) {
                                        param.args[i] = (Float) param.args[i] * ratio;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
                for (String fpsMethod : new String[]{"setMaterialFps", "setMaterialGlobalRecordingFrameRate"}) {
                    try {
                        XposedBridge.hookAllMethods(kgBlurDelegator, fpsMethod, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (!Kyant0ClockRenderer.isEnabled() || param.args == null || param.args.length < 2) return;
                                if (!(param.args[0] instanceof View)) return;
                                if (!isKeyguardTimeOrWidgetView((View) param.args[0])) return;
                                if (param.args[1] instanceof Integer) {
                                    int cap = Kyant0ClockRenderer.getTargetGlassFps();
                                    if ((Integer) param.args[1] > cap) {
                                        param.args[1] = cap;
                                    }
                                }
                            }
                        });
                        hooks++;
                    } catch (Throwable ignored) {}
                }
                hooks += 4;
            } catch (Throwable ignored) {}
        }

        if (hooks > 0) {
            XposedBridge.log("LockscreenGlassHook -> patched " + tag + " (hooks=" + hooks
                    + ", shaderLoaded=" + (sCachedLiquidGlassShader != null) + ")");
        }
    }

    private static int hookBooleanMethod(Class<?> cls, String name, boolean result) {
        int count = 0;
        try {
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getReturnType() == boolean.class) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(result));
                    count++;
                }
            }
        } catch (Throwable ignored) {}
        return count;
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!FlagshipPrefs.isModuleEnabled(FlagshipPrefs.LS_CLOCK_WIDGETS_GLASS, true)) return;
        final String pkg = lpparam.packageName;
        final boolean isTarget = "com.android.systemui".equals(pkg)
                || "com.vivo.systemuiplugin".equals(pkg)
                || "com.bbk.theme".equals(pkg);
        if (!isTarget) return;

        final boolean isSystemUi = "com.android.systemui".equals(pkg);
        if ("com.bbk.theme".equals(pkg)) {
            sIsThemeEditorProcess = true;
        }

        XposedBridge.log("LockscreenGlassHook -> handleLoadPackage: " + pkg);
        installLockscreenFrameworkHooks(lpparam.classLoader, isSystemUi);
        patchLockscreenClassLoader(lpparam.classLoader, pkg + ":main", isSystemUi);

        if ("com.bbk.theme".equals(pkg)) {
            XC_MethodHook clCatcher = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                        String dexPath = String.valueOf(param.args[0]).toLowerCase(Locale.ROOT);
                        if (dexPath.contains("systemuiplugin") || dexPath.contains("keyguard")) {
                            patchLockscreenClassLoader((ClassLoader) param.thisObject, "Theme:Plugin", false);
                        }
                    }
                }
            };
            try { XposedBridge.hookAllConstructors(PathClassLoader.class, clCatcher); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllConstructors(DexClassLoader.class, clCatcher); } catch (Throwable ignored) {}
        }

        if (isSystemUi) {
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
                                patchLockscreenClassLoader((ClassLoader) res, "SysUI:PluginCtx", true);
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
                                patchLockscreenClassLoader(((Context) res).getClassLoader(), "SysUI:PluginFactory", true);
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }
}
