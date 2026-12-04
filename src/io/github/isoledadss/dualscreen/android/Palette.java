// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

/**
 * Colors of the interface: ink on paper, one blue for what can be touched, and the status colors.
 * The dark variant follows the system's dark theme; the session over the video always uses it.
 */
final class Palette {

    final boolean dark;
    final int bg;
    final int text;
    final int text2;
    final int line;
    final int accent;
    final int onAccent;
    final int ok;
    final int error;
    final int ripple;
    final int checkOff;
    /** Translucent ink of the line drawings: lighter blocks and darker lines. */
    final int inkSoft;
    final int inkStrong;

    private Palette(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg = Color.rgb(20, 22, 25);
            text = Color.rgb(242, 243, 244);
            text2 = Color.rgb(184, 191, 204);
            line = Color.rgb(41, 45, 50);
            accent = Color.rgb(138, 181, 255);
            onAccent = Color.BLACK;
            ok = Color.rgb(48, 213, 169);
            error = Color.rgb(255, 107, 92);
            ripple = Color.argb(40, 255, 255, 255);
            checkOff = Color.rgb(110, 118, 132);
            inkSoft = Color.argb(71, 242, 243, 244);
            inkStrong = Color.argb(140, 242, 243, 244);
        } else {
            bg = Color.WHITE;
            text = Color.rgb(13, 25, 48);
            text2 = Color.rgb(92, 99, 112);
            line = Color.rgb(222, 224, 226);
            accent = Color.rgb(28, 79, 206);
            onAccent = Color.WHITE;
            ok = Color.rgb(26, 127, 82);
            error = Color.rgb(198, 40, 40);
            ripple = Color.argb(26, 13, 25, 48);
            checkOff = Color.rgb(92, 99, 112);
            inkSoft = Color.argb(71, 13, 25, 48);
            inkStrong = Color.argb(140, 13, 25, 48);
        }
    }

    static Palette of(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return new Palette(night == Configuration.UI_MODE_NIGHT_YES);
    }

    /** The session screen, over the video, whatever the system theme. */
    static Palette session() {
        return new Palette(true);
    }
}
