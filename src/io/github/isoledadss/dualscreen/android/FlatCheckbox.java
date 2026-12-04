// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * A square check box drawn the same on every phone (the system one changes with each
 * manufacturer's theme). The row that holds it takes the taps and calls toggle().
 */
final class FlatCheckbox extends View {

    interface Listener {
        void onChanged(boolean checked);
    }

    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final int size;
    private final float stroke;
    private final float radius;
    private boolean checked;
    private float amount;
    private ValueAnimator animator;
    private Listener listener;

    FlatCheckbox(Context context, Palette p) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        size = Math.round(22 * d);
        stroke = 2f * d;
        radius = 3f * d;
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(stroke);
        box.setColor(p.checkOff);
        fill.setColor(p.accent);
        tick.setStyle(Paint.Style.STROKE);
        tick.setStrokeWidth(2.4f * d);
        tick.setStrokeCap(Paint.Cap.SQUARE);
        tick.setStrokeJoin(Paint.Join.MITER);
        tick.setColor(p.onAccent);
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
            amount = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(amount, target);
        animator.setDuration(120);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                amount = (Float) a.getAnimatedValue();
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
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = getWidth();
        float half = stroke / 2f;
        rect.set(half, half, s - half, s - half);
        if (amount < 1f) {
            c.drawRoundRect(rect, radius, radius, box);
        }
        if (amount > 0f) {
            fill.setAlpha(Math.round(255 * amount));
            rect.set(0, 0, s, s);
            c.drawRoundRect(rect, radius, radius, fill);
            tick.setAlpha(Math.round(255 * amount));
            path.reset();
            path.moveTo(s * 0.24f, s * 0.52f);
            path.lineTo(s * 0.42f, s * 0.70f);
            path.lineTo(s * 0.77f, s * 0.32f);
            c.drawPath(path, tick);
        }
    }

    /** For the row that holds the box: announce it as a check box with its state. */
    static void describe(AccessibilityNodeInfo info, boolean checked) {
        info.setClassName("android.widget.CheckBox");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    static void describe(AccessibilityEvent event, boolean checked) {
        event.setClassName("android.widget.CheckBox");
        event.setChecked(checked);
    }
}
