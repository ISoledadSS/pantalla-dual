// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Line icons on a 24 x 24 grid, drawn with the same stroke so they look like one family. */
final class Glyph extends Drawable {

    static final int EMULATOR = 0;
    static final int EXTENDED = 1;
    static final int CHEVRON_RIGHT = 2;
    static final int CHEVRON_DOWN = 3;
    static final int DOWNLOAD = 4;

    private final int type;
    private final int size;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    Glyph(int type, int color, int sizePx) {
        this.type = type;
        this.size = sizePx;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f);
        c.scale(s, s);
        paint.setStrokeWidth(1.8f);
        switch (type) {
            case EMULATOR:
                roundRect(c, 4f, 2.5f, 20f, 10.5f, 1.8f);
                roundRect(c, 5.5f, 12.5f, 18.5f, 21.5f, 1.8f);
                line(c, 8.5f, 17f, 10.5f, 17f);
                line(c, 9.5f, 16f, 9.5f, 18f);
                c.drawCircle(15f, 17f, 0.6f, paint);
                break;
            case EXTENDED:
                roundRect(c, 2.5f, 5f, 11f, 19f, 1.8f);
                roundRect(c, 13f, 5f, 21.5f, 19f, 1.8f);
                line(c, 6f, 16f, 7.5f, 16f);
                line(c, 16.5f, 16f, 18f, 16f);
                break;
            case CHEVRON_RIGHT:
                polyline(c, 9.5f, 6f, 15.5f, 12f, 9.5f, 18f);
                break;
            case CHEVRON_DOWN:
                polyline(c, 6f, 9.5f, 12f, 15.5f, 18f, 9.5f);
                break;
            default: // DOWNLOAD
                line(c, 12f, 4f, 12f, 15f);
                polyline(c, 7f, 10.5f, 12f, 15.5f, 17f, 10.5f);
                line(c, 5f, 20f, 19f, 20f);
                break;
        }
        c.restore();
    }

    private void roundRect(Canvas c, float l, float t, float r, float b, float radius) {
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, radius, radius, paint);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void polyline(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
        path.reset();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        c.drawPath(path, paint);
    }

    @Override
    public int getIntrinsicWidth() {
        return size;
    }

    @Override
    public int getIntrinsicHeight() {
        return size;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
