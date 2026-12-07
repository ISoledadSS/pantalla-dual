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

/**
 * The app's drawings: the mark, the three mode pictures and the small marks of the lists.
 * Each one is drawn on its own grid and scaled to its bounds, so it stays sharp at any size.
 */
final class Drawings {

    static final int EMULATOR = 0;
    static final int EXTENDED = 1;
    static final int CONTROLLER = 2;
    static final int BLUETOOTH = 3;

    private Drawings() {
    }

    /**
     * Two screens side by side, the main one in outline and the second one filled, under a
     * measuring line that spans both: one picture across two phones.
     */
    static Drawable mark(Palette p, int widthPx) {
        return new Mark(p.text, p.accent, p.bg, widthPx);
    }

    /**
     * The mode pictures, in the proportions of a phone: landscape with controls around a screen,
     * landscape that is all controller, or portrait with an app.
     */
    static Drawable mode(int which, Palette p, int widthPx) {
        return new Mode(which, p, widthPx);
    }

    static Drawable chevron(int color, float strokePx, int widthPx, int heightPx) {
        return new Chevron(color, strokePx, widthPx, heightPx);
    }

    /** A bar along the bottom edge, for the chosen option of a text selector. */
    static Drawable underline(int color, int thicknessPx, int insetPx) {
        return new Underline(color, thicknessPx, insetPx);
    }

    // ------------------------------------------------------------------ shared plumbing

    private abstract static class Grid extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();
        private final float gridW;
        private final float gridH;
        private final int width;
        private final int height;

        Grid(float gridW, float gridH, int widthPx) {
            this.gridW = gridW;
            this.gridH = gridH;
            this.width = widthPx;
            this.height = Math.round(widthPx * gridH / gridW);
        }

        abstract void drawGrid(Canvas c);

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float s = Math.min(b.width() / gridW, b.height() / gridH);
            c.save();
            c.translate(b.left + (b.width() - gridW * s) / 2f, b.top + (b.height() - gridH * s) / 2f);
            c.scale(s, s);
            drawGrid(c);
            c.restore();
        }

        void fill(int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
        }

        void stroke(int color, float width) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        void rect(Canvas c, float l, float t, float right, float bottom) {
            r.set(l, t, right, bottom);
            c.drawRect(r, paint);
        }

        void round(Canvas c, float l, float t, float right, float bottom, float radius) {
            r.set(l, t, right, bottom);
            c.drawRoundRect(r, radius, radius, paint);
        }

        @Override
        public int getIntrinsicWidth() {
            return width;
        }

        @Override
        public int getIntrinsicHeight() {
            return height;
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

    // ------------------------------------------------------------------ the mark

    private static final class Mark extends Grid {
        private final int ink;
        private final int accent;
        private final int paper;

        Mark(int ink, int accent, int paper, int widthPx) {
            super(52.8f, 38f, widthPx);
            this.ink = ink;
            this.accent = accent;
            this.paper = paper;
        }

        @Override
        void drawGrid(Canvas c) {
            fill(ink);
            // measuring line across the top, with its end ticks
            rect(c, 11.5f, 2.2f, 51.5f, 4.8f);
            rect(c, 10.2f, 0f, 12.8f, 7f);
            rect(c, 50.2f, 0f, 52.8f, 7f);
            // and down the left side
            rect(c, 2.2f, 11.5f, 4.8f, 36.7f);
            rect(c, 0f, 10.2f, 7f, 12.8f);
            rect(c, 0f, 35.4f, 7f, 38f);
            // the main screen, in outline
            fill(paper);
            round(c, 12.8f, 12.8f, 28.6f, 35.4f, 1f);
            stroke(ink, 2.6f);
            round(c, 12.8f, 12.8f, 28.6f, 35.4f, 1f);
            // the second screen, the one this app drives
            fill(accent);
            round(c, 33.1f, 11.5f, 51.5f, 36.7f, 1.5f);
        }
    }

    // ------------------------------------------------------------------ the modes

    private static final class Mode extends Grid {
        private final int which;
        private final Palette p;

        Mode(int which, Palette p, int widthPx) {
            super(which == EXTENDED ? 56f : 100f, which == EXTENDED ? 100f : 56f, widthPx);
            this.which = which;
            this.p = p;
        }

        @Override
        void drawGrid(Canvas c) {
            if (which == EMULATOR) {
                fill(p.bg);
                round(c, 2.3f, 2.3f, 97.7f, 53.7f, 6f);
                // the bottom screen in the middle, 4:3
                fill(p.inkSoft);
                rect(c, 33f, 9f, 67f, 34.5f);
                // the d-pad and the circle pad on the left
                fill(p.inkStrong);
                rect(c, 11f, 34f, 25f, 38.6f);
                rect(c, 15.7f, 29.3f, 20.3f, 43.3f);
                fill(p.inkSoft);
                c.drawCircle(18f, 17f, 5.5f, paint);
                // the four face buttons on the right
                fill(p.inkStrong);
                c.drawCircle(82f, 30f, 2.8f, paint);
                c.drawCircle(82f, 42f, 2.8f, paint);
                c.drawCircle(76f, 36f, 2.8f, paint);
                c.drawCircle(88f, 36f, 2.8f, paint);
                fill(p.inkSoft);
                c.drawCircle(82f, 17f, 4f, paint);
                // SELECT and START under the screen
                rect(c, 38f, 43f, 47f, 46f);
                rect(c, 53f, 43f, 62f, 46f);
                stroke(p.text, 4.4f);
                round(c, 2.3f, 2.3f, 97.7f, 53.7f, 6f);
            } else if (which == CONTROLLER) {
                fill(p.bg);
                round(c, 2.3f, 2.3f, 97.7f, 53.7f, 6f);
                // shoulder buttons along the top
                fill(p.inkSoft);
                rect(c, 10f, 9f, 27f, 12f);
                rect(c, 73f, 9f, 90f, 12f);
                // left stick above, d-pad further in
                c.drawCircle(21f, 25f, 6.5f, paint);
                fill(p.inkStrong);
                rect(c, 30f, 36.7f, 43f, 41.3f);
                rect(c, 34.2f, 32.5f, 38.8f, 45.5f);
                // the four face buttons above, right stick further in
                c.drawCircle(79f, 19.5f, 2.8f, paint);
                c.drawCircle(79f, 30.5f, 2.8f, paint);
                c.drawCircle(73.5f, 25f, 2.8f, paint);
                c.drawCircle(84.5f, 25f, 2.8f, paint);
                fill(p.inkSoft);
                c.drawCircle(63.5f, 39f, 5.5f, paint);
                // SELECT and START in the middle
                rect(c, 42f, 22f, 48f, 25f);
                rect(c, 52f, 22f, 58f, 25f);
                stroke(p.text, 4.4f);
                round(c, 2.3f, 2.3f, 97.7f, 53.7f, 6f);
            } else if (which == BLUETOOTH) {
                // Two phones as gamepads, one behind the other: one more player each.
                fill(p.bg);
                round(c, 34f, 2.3f, 97.7f, 38f, 5f);
                fill(p.inkSoft);
                c.drawCircle(86f, 10.5f, 2.3f, paint);
                c.drawCircle(86f, 20.5f, 2.3f, paint);
                c.drawCircle(81f, 15.5f, 2.3f, paint);
                c.drawCircle(91f, 15.5f, 2.3f, paint);
                stroke(p.text2, 3.6f);
                round(c, 34f, 2.3f, 97.7f, 38f, 5f);
                // the front one covers the corner of the other
                fill(p.bg);
                round(c, 2.3f, 18f, 66f, 53.7f, 5f);
                fill(p.inkStrong);
                rect(c, 10.5f, 33.7f, 23.5f, 38.3f);
                rect(c, 14.7f, 29.5f, 19.3f, 42.5f);
                c.drawCircle(52f, 30.3f, 2.6f, paint);
                c.drawCircle(52f, 41.7f, 2.6f, paint);
                c.drawCircle(46.3f, 36f, 2.6f, paint);
                c.drawCircle(57.7f, 36f, 2.6f, paint);
                fill(p.inkSoft);
                rect(c, 28.5f, 34.5f, 33f, 37.5f);
                rect(c, 35.5f, 34.5f, 40f, 37.5f);
                stroke(p.text, 4.4f);
                round(c, 2.3f, 18f, 66f, 53.7f, 5f);
            } else {
                fill(p.bg);
                round(c, 2.3f, 2.3f, 53.7f, 97.7f, 6f);
                // an app: its bar, a picture and a few lines of text
                fill(p.inkStrong);
                rect(c, 10f, 12f, 46f, 16.4f);
                fill(p.inkSoft);
                rect(c, 10f, 23f, 46f, 47f);
                fill(p.inkStrong);
                rect(c, 10f, 54f, 46f, 58.4f);
                fill(p.inkSoft);
                rect(c, 10f, 64f, 40f, 68.4f);
                rect(c, 10f, 74f, 43f, 78.4f);
                fill(p.inkStrong);
                rect(c, 21f, 88f, 35f, 90.6f);
                stroke(p.text, 4.4f);
                round(c, 2.3f, 2.3f, 53.7f, 97.7f, 6f);
            }
        }
    }

    // ------------------------------------------------------------------ small marks

    private static final class Chevron extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int width;
        private final int height;

        Chevron(int color, float strokePx, int width, int height) {
            this.width = width;
            this.height = height;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokePx);
            paint.setStrokeCap(Paint.Cap.SQUARE);
            paint.setStrokeJoin(Paint.Join.MITER);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float w = Math.min(b.width(), width);
            float h = Math.min(b.height(), height);
            float x0 = b.left + (b.width() - w) / 2f;
            float y0 = b.top + (b.height() - h) / 2f;
            float pad = paint.getStrokeWidth();
            path.reset();
            path.moveTo(x0 + pad, y0 + pad);
            path.lineTo(x0 + w - pad, y0 + h / 2f);
            path.lineTo(x0 + pad, y0 + h - pad);
            c.drawPath(path, paint);
        }

        @Override
        public int getIntrinsicWidth() {
            return width;
        }

        @Override
        public int getIntrinsicHeight() {
            return height;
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

    private static final class Underline extends Drawable {
        private final Paint paint = new Paint();
        private final int thickness;
        private final int inset;

        Underline(int color, int thickness, int inset) {
            paint.setColor(color);
            this.thickness = thickness;
            this.inset = inset;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            c.drawRect(b.left + inset, b.bottom - thickness, b.right - inset, b.bottom, paint);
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
}
