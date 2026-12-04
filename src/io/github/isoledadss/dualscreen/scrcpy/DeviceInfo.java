// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.io.IOException;
import java.util.Locale;

import io.github.isoledadss.dualscreen.adb.AdbConnection;
import io.github.isoledadss.dualscreen.adb.AdbStream;
import io.github.isoledadss.dualscreen.adb.AdbSync;

/** What the app needs to know about the main phone: Android version and a readable name. */
public final class DeviceInfo {

    /** Android 10: scrcpy cannot create a virtual display before it. */
    public static final int MIN_SDK_VIRTUAL_DISPLAY = 29;

    static final String COMMAND = "shell:echo \"$(getprop ro.build.version.sdk)|$(getprop ro.build.version.release)"
            + "|$(getprop ro.product.manufacturer)|$(getprop ro.product.model)|$(getprop ro.product.marketname)\"";

    public final int sdk;
    public final String release;
    public final String manufacturer;
    public final String model;
    public final String marketName;

    DeviceInfo(int sdk, String release, String manufacturer, String model, String marketName) {
        this.sdk = sdk;
        this.release = release;
        this.manufacturer = manufacturer;
        this.model = model;
        this.marketName = marketName;
    }

    public static DeviceInfo query(AdbConnection adb) throws IOException {
        AdbStream s = adb.open(COMMAND, 5000);
        if (s == null) {
            throw new IOException("El teléfono principal no respondió a getprop");
        }
        try {
            return parse(AdbSync.readAll(s.getInputStream(), 4096));
        } finally {
            s.close();
        }
    }

    public static DeviceInfo parse(String output) {
        String line = output.trim();
        int nl = line.indexOf('\n');
        if (nl >= 0) {
            line = line.substring(0, nl).trim();
        }
        String[] f = line.split("\\|", -1);
        int sdk = 0;
        try {
            sdk = Integer.parseInt(field(f, 0));
        } catch (NumberFormatException ignored) {
            // unknown: the server will complain if something is missing
        }
        return new DeviceInfo(sdk, field(f, 1), field(f, 2), field(f, 3), field(f, 4));
    }

    private static String field(String[] f, int i) {
        return i < f.length ? f[i].trim() : "";
    }

    /** "Redmi Note 12", "Samsung SM-S921B", or "" if getprop said nothing. */
    public String displayName() {
        if (!marketName.isEmpty()) {
            return marketName;
        }
        if (model.isEmpty()) {
            return "";
        }
        if (manufacturer.isEmpty() || model.toLowerCase(Locale.ROOT).startsWith(manufacturer.toLowerCase(Locale.ROOT))) {
            return model;
        }
        return manufacturer.substring(0, 1).toUpperCase(Locale.ROOT) + manufacturer.substring(1) + " " + model;
    }

    public boolean supportsVirtualDisplay() {
        return sdk == 0 || sdk >= MIN_SDK_VIRTUAL_DISPLAY;
    }
}
