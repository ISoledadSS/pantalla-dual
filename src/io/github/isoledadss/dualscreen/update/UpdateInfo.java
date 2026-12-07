// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.update;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What the newest release says about itself, in its actualizacion.txt: one "key=value" per line,
 * a blank line, and the release notes (the same Markdown as notas/vX.Y.md). The workflow that
 * publishes a release writes it with tools/actualizacion.sh and uploads it under that fixed name,
 * so the newest one is always at releases/latest/download/actualizacion.txt, with no API.
 *
 * Every field is checked before anything is downloaded: the names go into a URL and the hash
 * decides whether the APK is accepted.
 */
public final class UpdateInfo {

    public static final String REPOSITORY = "https://github.com/ISoledadSS/pantalla-dual";
    public static final String MANIFEST_URL = REPOSITORY + "/releases/latest/download/actualizacion.txt";
    public static final int MAX_MANIFEST_BYTES = 64 * 1024;
    public static final long MAX_APK_BYTES = 32L * 1024 * 1024;

    private static final Pattern VERSION = Pattern.compile("[0-9]{1,3}(\\.[0-9]{1,3}){1,2}");
    private static final Pattern HEX64 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,10}");

    /** As in versionName: "0.7". */
    public final String version;
    /** As in versionCode: 7. */
    public final int code;
    /** "v0.7". */
    public final String tag;
    /** "PantallaDual-v0.7.apk". */
    public final String apk;
    public final long size;
    /** Lowercase hex. */
    public final String sha256;
    /** The APK's minSdkVersion: older phones are not offered it. */
    public final int minSdk;
    /** Markdown; empty if the release has none. */
    public final String notes;

    private UpdateInfo(String version, int code, long size, String sha256, int minSdk, String notes) {
        this.version = version;
        this.code = code;
        this.tag = "v" + version;
        this.apk = "PantallaDual-v" + version + ".apk";
        this.size = size;
        this.sha256 = sha256;
        this.minSdk = minSdk;
        this.notes = notes;
    }

    public boolean isNewerThan(int installedCode) {
        return code > installedCode;
    }

    public boolean fits(int sdk) {
        return sdk >= minSdk;
    }

    /** The APK of this very release (not "latest", which could change while downloading). */
    public String apkUrl() {
        return REPOSITORY + "/releases/download/" + tag + "/" + apk;
    }

    /** Throws IllegalArgumentException, in Spanish, if anything is missing or out of place. */
    public static UpdateInfo parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("actualizacion.txt vacío");
        }
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        Map<String, String> fields = new HashMap<String, String>();
        int i = 0;
        for (; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                i++;
                break;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("Línea no válida en actualizacion.txt: " + shorten(line));
            }
            String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (fields.put(key, line.substring(eq + 1).trim()) != null) {
                throw new IllegalArgumentException("Campo repetido en actualizacion.txt: " + key);
            }
        }
        StringBuilder notes = new StringBuilder();
        for (; i < lines.length; i++) {
            notes.append(lines[i]).append('\n');
        }

        String version = require(fields, "version");
        if (!VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("Versión no válida: " + shorten(version));
        }
        // tag and apk are written by the release workflow from the version; anything else means
        // the file was not made by it, and these names go into a URL.
        if (!("v" + version).equals(require(fields, "tag"))) {
            throw new IllegalArgumentException("La etiqueta no corresponde a la versión " + version);
        }
        if (!("PantallaDual-v" + version + ".apk").equals(require(fields, "apk"))) {
            throw new IllegalArgumentException("El nombre del APK no corresponde a la versión " + version);
        }
        int code = (int) number(fields, "code", 1, Integer.MAX_VALUE);
        long size = number(fields, "size", 1, MAX_APK_BYTES);
        String sha256 = require(fields, "sha256").toLowerCase(Locale.ROOT);
        if (!HEX64.matcher(sha256).matches()) {
            throw new IllegalArgumentException("SHA-256 no válido");
        }
        int minSdk = (int) number(fields, "minsdk", 1, 1000);
        return new UpdateInfo(version, code, size, sha256, minSdk, notes.toString().trim());
    }

    private static String require(Map<String, String> fields, String key) {
        String value = fields.get(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Falta «" + key + "» en actualizacion.txt");
        }
        return value;
    }

    private static long number(Map<String, String> fields, String key, long min, long max) {
        String value = require(fields, key);
        if (!NUMBER.matcher(value).matches()) {
            throw new IllegalArgumentException("«" + key + "» no es un número: " + shorten(value));
        }
        long n = Long.parseLong(value);
        if (n < min || n > max) {
            throw new IllegalArgumentException("«" + key + "» fuera de rango: " + value);
        }
        return n;
    }

    private static String shorten(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "..." : s;
    }
}
