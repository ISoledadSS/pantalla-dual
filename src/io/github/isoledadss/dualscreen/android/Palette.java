// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

/** Colors of the flat interface, light or dark following the system setting. */
final class Palette {

    final boolean dark;
    final int bg;
    final int surface;
    final int line;
    final int text;
    final int text2;
    final int text3;
    final int accent;
    final int accentSoft;
    final int ink;
    final int onInk;
    final int ok;
    final int okSoft;
    final int error;
    final int errorSoft;
    final int ripple;
    final int switchOff;
    final int thumb;

    private Palette(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg = Color.rgb(14, 17, 22);
            surface = Color.rgb(23, 27, 34);
            line = Color.rgb(36, 42, 53);
            text = Color.rgb(242, 244, 247);
            text2 = Color.rgb(166, 173, 186);
            text3 = Color.rgb(113, 122, 137);
            accent = Color.rgb(45, 212, 191);
            accentSoft = Color.rgb(18, 48, 45);
            ink = Color.rgb(242, 244, 247);
            onInk = Color.rgb(14, 17, 22);
            ok = Color.rgb(74, 222, 128);
            okSoft = Color.rgb(18, 48, 32);
            error = Color.rgb(248, 113, 113);
            errorSoft = Color.rgb(58, 24, 26);
            ripple = Color.argb(40, 255, 255, 255);
            switchOff = Color.rgb(52, 60, 74);
            thumb = Color.rgb(242, 244, 247);
        } else {
            bg = Color.rgb(245, 246, 248);
            surface = Color.WHITE;
            line = Color.rgb(232, 234, 239);
            text = Color.rgb(18, 21, 27);
            text2 = Color.rgb(91, 98, 112);
            text3 = Color.rgb(138, 144, 156);
            accent = Color.rgb(14, 159, 148);
            accentSoft = Color.rgb(227, 245, 243);
            ink = Color.rgb(18, 21, 27);
            onInk = Color.WHITE;
            ok = Color.rgb(22, 163, 74);
            okSoft = Color.rgb(231, 246, 236);
            error = Color.rgb(220, 38, 38);
            errorSoft = Color.rgb(253, 236, 236);
            ripple = Color.argb(28, 0, 0, 0);
            switchOff = Color.rgb(214, 218, 225);
            thumb = Color.WHITE;
        }
    }

    static Palette of(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return new Palette(night == Configuration.UI_MODE_NIGHT_YES);
    }

    /** Dark surfaces drawn over the video during a session, whatever the system theme. */
    static Palette session() {
        return new Palette(true);
    }
}
