// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.video;

/**
 * Finds the picture inside the black that the main phone's app left around it. Some apps draw their
 * second screen in a box of their own and paint the rest of the virtual screen black, whatever its
 * size; cutting that black off is the only way to fill this screen with them. Works on a small copy
 * of one frame; the answer is a share of the frame on each side, so it holds at any size.
 */
public final class BlackBorders {

    /**
     * Brighter than this in any channel is picture. Video black decodes to 0, or to 16 when the
     * colour range is read wrong; a night sky in a launcher's art can be little more than that.
     */
    static final int LIT = 20;
    /** A row or column with fewer lit pixels than this share of its length is border: noise, a thin line. */
    static final float MIN_LIT_SHARE = 0.02f;
    /** Less black than this share of the frame on every side is nothing to cut. */
    static final float MIN_CUT = 0.02f;
    /** The picture must keep this share of the frame each way: less is a dark scene, not a box. */
    static final float MIN_PICTURE = 0.15f;

    private BlackBorders() {
    }

    /**
     * {left, top, right, bottom} of the picture, each from 0 to 1 across the frame; {0, 0, 1, 1}
     * when there is no black to cut; null when the frame is nearly all black, so there is no telling.
     * {@code argb} holds the frame row by row, as {@code Bitmap.getPixels} gives it.
     */
    public static float[] find(int[] argb, int width, int height) {
        if (width <= 0 || height <= 0 || argb.length < width * height) {
            return null;
        }
        int[] rows = new int[height];
        int[] cols = new int[width];
        for (int y = 0; y < height; y++) {
            int base = y * width;
            for (int x = 0; x < width; x++) {
                int p = argb[base + x];
                if (((p >> 16) & 0xff) > LIT || ((p >> 8) & 0xff) > LIT || (p & 0xff) > LIT) {
                    rows[y]++;
                    cols[x]++;
                }
            }
        }
        int rowNeeds = Math.max(1, Math.round(width * MIN_LIT_SHARE));
        int colNeeds = Math.max(1, Math.round(height * MIN_LIT_SHARE));
        int top = first(rows, rowNeeds);
        int left = first(cols, colNeeds);
        if (top < 0 || left < 0) {
            return null;
        }
        float l = left / (float) width;
        float t = top / (float) height;
        float r = (last(cols, colNeeds) + 1) / (float) width;
        float b = (last(rows, rowNeeds) + 1) / (float) height;
        if (r - l < MIN_PICTURE || b - t < MIN_PICTURE) {
            return null;
        }
        if (l < MIN_CUT && t < MIN_CUT && 1f - r < MIN_CUT && 1f - b < MIN_CUT) {
            return new float[]{0f, 0f, 1f, 1f};
        }
        return new float[]{l, t, r, b};
    }

    /** True when {@link #find} found no black worth cutting. */
    public static boolean isWhole(float[] picture) {
        return picture[0] == 0f && picture[1] == 0f && picture[2] == 1f && picture[3] == 1f;
    }

    private static int first(int[] counts, int needs) {
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] >= needs) {
                return i;
            }
        }
        return -1;
    }

    private static int last(int[] counts, int needs) {
        for (int i = counts.length - 1; i >= 0; i--) {
            if (counts[i] >= needs) {
                return i;
            }
        }
        return -1;
    }
}
