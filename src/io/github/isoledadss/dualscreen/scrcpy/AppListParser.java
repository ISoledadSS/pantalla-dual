// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Parses the output of the scrcpy server's list_apps option. Each entry is
 * " * name" (system app) or " - name" (user app), padded to 30 columns, then " package".
 * Names of 30 characters or more put the package on the next, indented line.
 */
public final class AppListParser {

    private static final int COLUMN = 30;

    public static final class App implements Comparable<App> {
        public final String name;
        public final String packageName;
        public final boolean system;

        public App(String name, String packageName, boolean system) {
            this.name = name;
            this.packageName = packageName;
            this.system = system;
        }

        @Override
        public int compareTo(App o) {
            if (system != o.system) {
                return system ? 1 : -1; // user apps first
            }
            int c = name.toLowerCase(Locale.ROOT).compareTo(o.name.toLowerCase(Locale.ROOT));
            return c != 0 ? c : packageName.compareTo(o.packageName);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private AppListParser() {
    }

    public static List<App> parse(String output) {
        List<App> apps = new ArrayList<App>();
        String[] lines = output.split("\r?\n");
        boolean inList = false;
        String pendingName = null;
        boolean pendingSystem = false;
        for (String line : lines) {
            if (!inList) {
                if (line.contains("List of apps:")) {
                    inList = true;
                }
                continue;
            }
            if (line.startsWith(" * ") || line.startsWith(" - ")) {
                boolean system = line.startsWith(" * ");
                String rest = line.substring(3);
                String tail = rest.length() > COLUMN + 1 ? rest.substring(COLUMN + 1).trim() : "";
                if (rest.length() > COLUMN + 1 && rest.charAt(COLUMN) == ' ' && isPackageName(tail)) {
                    apps.add(new App(rest.substring(0, COLUMN).trim(), tail, system));
                    pendingName = null;
                } else {
                    pendingName = rest.trim();
                    pendingSystem = system;
                }
            } else if (pendingName != null && line.startsWith("   ") && isPackageName(line.trim())) {
                apps.add(new App(pendingName, line.trim(), pendingSystem));
                pendingName = null;
            }
        }
        Collections.sort(apps);
        return apps;
    }

    static boolean isPackageName(String s) {
        if (s.isEmpty() || s.indexOf('.') < 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
