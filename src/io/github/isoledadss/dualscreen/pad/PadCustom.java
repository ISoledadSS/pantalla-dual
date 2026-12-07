// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Where the user moved each control of one layout, and how big they made it. A place is the
 * control's center as a fraction of the screen's width and height, so it carries over to another
 * resolution, and a scale against the control's own default size. Controls with no place stay
 * where the layout puts them. Immutable: every change returns a new one.
 */
public final class PadCustom {

    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 2f;

    public static final PadCustom NONE = new PadCustom(new TreeMap<String, Place>());

    public static final class Place {
        /** Center, 0..1 across the width. */
        public final float x;
        /** Center, 0..1 down the height. */
        public final float y;
        public final float scale;

        public Place(float x, float y, float scale) {
            this.x = clamp(x, 0f, 1f);
            this.y = clamp(y, 0f, 1f);
            this.scale = clamp(scale, MIN_SCALE, MAX_SCALE);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Place)) {
                return false;
            }
            Place p = (Place) o;
            return p.x == x && p.y == y && p.scale == scale;
        }

        @Override
        public int hashCode() {
            return Float.floatToIntBits(x) * 31 * 31 + Float.floatToIntBits(y) * 31 + Float.floatToIntBits(scale);
        }
    }

    private final Map<String, Place> places;

    private PadCustom(Map<String, Place> places) {
        this.places = Collections.unmodifiableMap(places);
    }

    public Place get(String id) {
        return places.get(id);
    }

    public boolean isEmpty() {
        return places.isEmpty();
    }

    public PadCustom with(String id, Place place) {
        if (!validId(id) || place == null) {
            return this;
        }
        TreeMap<String, Place> copy = new TreeMap<String, Place>(places);
        copy.put(id, place);
        return new PadCustom(copy);
    }

    public PadCustom without(String id) {
        if (!places.containsKey(id)) {
            return this;
        }
        TreeMap<String, Place> copy = new TreeMap<String, Place>(places);
        copy.remove(id);
        return new PadCustom(copy);
    }

    /** "dpad=0.3400,0.4400,1.000;face=..." in a stable order, for the preferences. */
    public String encode() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Place> e : places.entrySet()) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            Place p = e.getValue();
            sb.append(e.getKey()).append('=')
                    .append(String.format(Locale.ROOT, "%.4f,%.4f,%.3f", p.x, p.y, p.scale));
        }
        return sb.toString();
    }

    /** What encode() wrote; anything malformed is skipped, never thrown. */
    public static PadCustom decode(String text) {
        if (text == null || text.isEmpty()) {
            return NONE;
        }
        TreeMap<String, Place> map = new TreeMap<String, Place>();
        for (String entry : text.split(";")) {
            int eq = entry.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String id = entry.substring(0, eq).trim();
            String[] v = entry.substring(eq + 1).split(",");
            if (!validId(id) || v.length != 3 || map.size() >= 64) {
                continue;
            }
            try {
                float x = Float.parseFloat(v[0].trim());
                float y = Float.parseFloat(v[1].trim());
                float s = Float.parseFloat(v[2].trim());
                if (Float.isNaN(x) || Float.isNaN(y) || Float.isNaN(s)
                        || Float.isInfinite(x) || Float.isInfinite(y) || Float.isInfinite(s)) {
                    continue;
                }
                map.put(id, new Place(x, y, s));
            } catch (NumberFormatException e) {
                // skip it
            }
        }
        return map.isEmpty() ? NONE : new PadCustom(map);
    }

    static boolean validId(String id) {
        if (id == null || id.isEmpty() || id.length() > 24) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_')) {
                return false;
            }
        }
        return true;
    }

    static float clamp(float v, float min, float max) {
        return v < min ? min : v > max ? max : v;
    }
}
