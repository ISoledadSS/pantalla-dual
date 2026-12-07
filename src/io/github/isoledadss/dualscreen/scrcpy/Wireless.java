// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where to find the main phone on the network: its addresses, read once over the cable before
 * "adb tcpip", and the order in which to try them from wherever this phone is connected now.
 */
public final class Wireless {

    /** IPv4 addresses of every interface, one per line. Works from adb shell on any recent Android. */
    public static final String ADDRESSES_COMMAND = "ip -4 -o addr show";

    private static final Pattern LINE = Pattern.compile(
            "^\\s*\\d+:\\s+([^\\s:@]+)(?:@\\S+)?\\s+inet\\s+(\\d{1,3}(?:\\.\\d{1,3}){3})/(\\d{1,2})");

    /** One address of the main phone and the interface it was on. */
    public static final class Address {
        public final String iface;
        public final String ip;
        public final int prefix;

        public Address(String iface, String ip, int prefix) {
            this.iface = iface;
            this.ip = ip;
            this.prefix = prefix;
        }

        /** Samsung calls its hotspot swlan0; others ap0, softap0 or wlan1. */
        public boolean isHotspot() {
            return iface.startsWith("swlan") || iface.startsWith("ap") || iface.startsWith("softap")
                    || iface.equals("wlan1");
        }

        public String kind() {
            if (isHotspot()) {
                return "punto de acceso";
            }
            if (iface.startsWith("p2p")) {
                return "wifi directo";
            }
            if (iface.startsWith("eth")) {
                return "ethernet";
            }
            return "wifi";
        }

        String encode() {
            return iface + " " + ip + "/" + prefix;
        }
    }

    /** This phone on its current wifi: its own address and the router (or hotspot) it goes through. */
    public static final class LocalNetwork {
        public final String ip;
        public final int prefix;
        public final String gateway;

        public LocalNetwork(String ip, int prefix, String gateway) {
            this.ip = ip;
            this.prefix = prefix;
            this.gateway = gateway;
        }
    }

    private Wireless() {
    }

    /** Wifi, hotspot and Ethernet addresses; loopback, mobile data and link-local ones are left out. */
    public static List<Address> parseAddresses(String output) {
        List<Address> list = new ArrayList<Address>();
        if (output == null) {
            return list;
        }
        for (String line : output.split("\n")) {
            Matcher m = LINE.matcher(line);
            if (!m.find()) {
                continue;
            }
            String iface = m.group(1);
            String ip = m.group(2);
            int prefix = Integer.parseInt(m.group(3));
            if (!usable(iface) || ip.startsWith("169.254.") || toInt(ip) == null || prefix > 32) {
                continue;
            }
            list.add(new Address(iface, ip, prefix));
        }
        return list;
    }

    private static boolean usable(String iface) {
        return iface.startsWith("wlan") || iface.startsWith("swlan") || iface.startsWith("ap")
                || iface.startsWith("softap") || iface.startsWith("p2p") || iface.startsWith("eth");
    }

    public static String encode(List<Address> list) {
        StringBuilder b = new StringBuilder();
        for (Address a : list) {
            if (b.length() > 0) {
                b.append(',');
            }
            b.append(a.encode());
        }
        return b.toString();
    }

    public static List<Address> decode(String saved) {
        List<Address> list = new ArrayList<Address>();
        if (saved == null || saved.isEmpty()) {
            return list;
        }
        for (String item : saved.split(",")) {
            String[] parts = item.trim().split(" ");
            if (parts.length != 2) {
                continue;
            }
            int slash = parts[1].indexOf('/');
            if (slash < 0) {
                continue;
            }
            try {
                String ip = parts[1].substring(0, slash);
                int prefix = Integer.parseInt(parts[1].substring(slash + 1));
                if (toInt(ip) != null) {
                    list.add(new Address(parts[0], ip, prefix));
                }
            } catch (NumberFormatException ignored) {
                // a damaged entry is skipped
            }
        }
        return list;
    }

    /**
     * The order to try: saved addresses on this phone's own subnet first, then this phone's gateway
     * (when it is on the main phone's hotspot, the gateway is the main phone), then everything else.
     */
    public static List<String> candidates(List<Address> saved, LocalNetwork local) {
        List<String> out = new ArrayList<String>();
        if (local != null && local.ip != null) {
            for (Address a : saved) {
                if (sameSubnet(a.ip, local.ip, Math.min(a.prefix, local.prefix))) {
                    addOnce(out, a.ip);
                }
            }
        }
        if (local != null && local.gateway != null && toInt(local.gateway) != null) {
            addOnce(out, local.gateway);
        }
        for (Address a : saved) {
            addOnce(out, a.ip);
        }
        return out;
    }

    /** "192.168.43.1 (punto de acceso) y 192.168.1.75 (wifi)". */
    public static String describe(List<Address> list) {
        List<String> parts = new ArrayList<String>();
        for (Address a : list) {
            parts.add(a.ip + " (" + a.kind() + ")");
        }
        return join(parts);
    }

    public static String join(List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        List<String> head = new ArrayList<String>(parts.subList(0, parts.size() - 1));
        StringBuilder b = new StringBuilder();
        for (String p : head) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(p);
        }
        return b.append(" y ").append(parts.get(parts.size() - 1)).toString();
    }

    public static boolean sameSubnet(String a, String b, int prefix) {
        Integer x = toInt(a);
        Integer y = toInt(b);
        if (x == null || y == null || prefix < 0 || prefix > 32) {
            return false;
        }
        int mask = prefix == 0 ? 0 : -1 << (32 - prefix);
        return (x & mask) == (y & mask);
    }

    static Integer toInt(String ip) {
        String[] p = ip.split("\\.");
        if (p.length != 4) {
            return null;
        }
        int v = 0;
        for (String part : p) {
            if (part.isEmpty() || part.length() > 3) {
                return null;
            }
            int n;
            try {
                n = Integer.parseInt(part);
            } catch (NumberFormatException e) {
                return null;
            }
            if (n < 0 || n > 255) {
                return null;
            }
            v = (v << 8) | n;
        }
        return v;
    }

    private static void addOnce(List<String> list, String ip) {
        if (!list.contains(ip)) {
            list.add(ip);
        }
    }

    /** Unmodifiable empty list, so callers never get null. */
    public static List<Address> none() {
        return Collections.emptyList();
    }
}
