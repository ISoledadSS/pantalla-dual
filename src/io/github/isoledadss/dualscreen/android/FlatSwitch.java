// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * A flat on/off switch that looks the same on every phone (the system Switch changes with
 * each manufacturer's theme). The row that holds it handles the taps and calls toggle().
 */
final class FlatSwitch extends View {

    interface Listener {
        void onChanged(boolean checked);
    }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final ArgbEvaluator argb = new ArgbEvaluator();
    private final int onColor;
    private final int offColor;
    private final int width;
    private final int height;
    private boolean checked;
    private float position;
    private ValueAnimator animator;
    private Listener listener;

    FlatSwitch(Context context, Palette p) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        width = Math.round(44 * d);
        height = Math.round(26 * d);
        onColor = p.accent;
        offColor = p.switchOff;
        knob.setColor(p.thumb);
        knobEdge.setStyle(Paint.Style.STROKE);
        knobEdge.setStrokeWidth(Math.max(1f, d * 0.5f));
        knobEdge.setColor(p.dark ? 0x00000000 : 0x1F000000);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the row speaks for it
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    boolean isChecked() {
        return checked;
    }

    void setChecked(boolean value, boolean animate) {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        checked = value;
        float target = value ? 1f : 0f;
        if (!animate) {
            position = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(position, target);
        animator.setDuration(160);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                position = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    void toggle() {
        setChecked(!checked, true);
        if (listener != null) {
            listener.onChanged(checked);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight();
        float w = getWidth();
        track.setColor((Integer) argb.evaluate(position, offColor, onColor));
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, h / 2f, h / 2f, track);
        float inset = h * 0.115f;
        float r = h / 2f - inset;
        float x = inset + r + position * (w - 2 * (inset + r));
        c.drawCircle(x, h / 2f, r, knob);
        c.drawCircle(x, h / 2f, r, knobEdge);
    }

    /** For the row that contains the switch: announce it as a switch with its state. */
    static void describe(AccessibilityNodeInfo info, boolean checked) {
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    static void describe(AccessibilityEvent event, boolean checked) {
        event.setClassName("android.widget.Switch");
        event.setChecked(checked);
    }
}
