package com.lyfofashu05.originflagship;

import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import java.util.WeakHashMap;

public final class LiquidWiggleController {

    public static final class WiggleState implements Choreographer.FrameCallback {
        final View target;
        float scaleX = 1.0f;
        float scaleY = 1.0f;
        float velX = 0.0f;
        float velY = 0.0f;
        float targetScaleX = 1.0f;
        float targetScaleY = 1.0f;

        float wiggleIntensity = 0.0f;
        float targetWiggle = 0.0f;
        float touchNormX = 0.5f;
        float touchNormY = 0.5f;

        boolean running = false;
        long lastFrameNs = 0L;

        // Tuned for crisp 120fps liquid glass elasticity
        private static final float STIFFNESS = 420.0f;
        private static final float DAMPING = 18.0f;

        WiggleState(View target) {
            this.target = target;
        }

        void onTouch(MotionEvent ev) {
            int w = Math.max(1, target.getWidth());
            int h = Math.max(1, target.getHeight());
            touchNormX = Math.max(0f, Math.min(1f, ev.getX() / w));
            touchNormY = Math.max(0f, Math.min(1f, ev.getY() / h));

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    targetScaleX = 1.035f;
                    targetScaleY = 0.965f;
                    targetWiggle = 1.0f;
                    start();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx = (touchNormX - 0.5f) * 0.04f;
                    float dy = (touchNormY - 0.5f) * 0.04f;
                    targetScaleX = 1.03f + Math.abs(dx) - Math.abs(dy) * 0.5f;
                    targetScaleY = 0.97f + Math.abs(dy) - Math.abs(dx) * 0.5f;
                    targetWiggle = 1.0f;
                    start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    targetScaleX = 1.0f;
                    targetScaleY = 1.0f;
                    targetWiggle = 0.0f;
                    // Give a slight release kick for liquid bounce-back
                    velX -= 0.45f;
                    velY += 0.45f;
                    start();
                    break;
            }
        }

        void start() {
            if (!running && target.isAttachedToWindow()) {
                running = true;
                lastFrameNs = 0L;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override
        public void doFrame(long frameTimeNanos) {
            if (!target.isAttachedToWindow()) {
                running = false;
                return;
            }
            float dt = (lastFrameNs == 0L) ? 0.0083f : Math.min(0.033f, (frameTimeNanos - lastFrameNs) * 1e-9f);
            lastFrameNs = frameTimeNanos;

            float forceX = (targetScaleX - scaleX) * STIFFNESS;
            float forceY = (targetScaleY - scaleY) * STIFFNESS;
            velX = (velX + forceX * dt) * (float) Math.exp(-DAMPING * dt);
            velY = (velY + forceY * dt) * (float) Math.exp(-DAMPING * dt);
            scaleX += velX * dt;
            scaleY += velY * dt;

            wiggleIntensity += (targetWiggle - wiggleIntensity) * Math.min(1f, dt * 16f);

            target.setScaleX(scaleX);
            target.setScaleY(scaleY);
            target.invalidate();

            boolean settled = Math.abs(scaleX - targetScaleX) < 0.0008f
                    && Math.abs(scaleY - targetScaleY) < 0.0008f
                    && Math.abs(velX) < 0.002f
                    && Math.abs(velY) < 0.002f
                    && Math.abs(wiggleIntensity - targetWiggle) < 0.005f;

            if (settled) {
                scaleX = targetScaleX;
                scaleY = targetScaleY;
                wiggleIntensity = targetWiggle;
                target.setScaleX(scaleX);
                target.setScaleY(scaleY);
                running = false;
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }

    private static final WeakHashMap<View, WiggleState> sStates = new WeakHashMap<>();

    private LiquidWiggleController() {}

    public static WiggleState attach(final View target) {
        if (target == null) return null;
        WiggleState state;
        synchronized (sStates) {
            state = sStates.get(target);
            if (state != null) return state;
            state = new WiggleState(target);
            sStates.put(target, state);
        }

        final WiggleState ref = state;
        // Non-consuming listener: drives wiggle physics while preserving clicks & long-presses
        target.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                ref.onTouch(event);
                return false;
            }
        });
        return state;
    }

    public static WiggleState get(View target) {
        if (target == null) return null;
        synchronized (sStates) {
            return sStates.get(target);
        }
    }
}
