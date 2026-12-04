// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.graphics.Typeface;

/**
 * Barlow (SIL Open Font License 1.1, licencias/Barlow-OFL.txt) in the three weights the app uses.
 * Loaded from assets so it works from Android 7; if a file is missing, the system font stands in.
 */
final class Fonts {

    private static Typeface regular;
    private static Typeface medium;
    private static Typeface semibold;

    private Fonts() {
    }

    static synchronized Typeface regular(Context context) {
        if (regular == null) {
            regular = load(context, "fuentes/barlow_regular.ttf", Typeface.DEFAULT);
        }
        return regular;
    }

    static synchronized Typeface medium(Context context) {
        if (medium == null) {
            medium = load(context, "fuentes/barlow_medium.ttf", Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return medium;
    }

    static synchronized Typeface semibold(Context context) {
        if (semibold == null) {
            semibold = load(context, "fuentes/barlow_semibold.ttf", Typeface.DEFAULT_BOLD);
        }
        return semibold;
    }

    private static Typeface load(Context context, String path, Typeface fallback) {
        try {
            return Typeface.createFromAsset(context.getApplicationContext().getAssets(), path);
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
