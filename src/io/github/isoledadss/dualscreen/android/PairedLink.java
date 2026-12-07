// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.List;

import io.github.isoledadss.dualscreen.adb.MdnsBrowser;
import io.github.isoledadss.dualscreen.adb.PairingClient;

/**
 * Wireless debugging (Android 11+) from this phone's side: what pairing left behind (the main
 * phone's GUID) and finding it on the network.
 */
final class PairedLink {

    /** The GUID the main phone gave when pairing; it also announces itself by that name. */
    static final String PREF_GUID = "tls_guid";

    private PairedLink() {
    }

    static boolean isPaired(SharedPreferences prefs) {
        return !prefs.getString(PREF_GUID, "").isEmpty();
    }

    static String guid(SharedPreferences prefs) {
        return prefs.getString(PREF_GUID, "");
    }

    static void forget(SharedPreferences prefs) {
        prefs.edit().remove(PREF_GUID).apply();
    }

    /** mDNS with the multicast lock held (without it, some wifi chips drop multicast). */
    static List<MdnsBrowser.Service> browse(Context context, String type, String wanted, int timeoutMs) {
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock lock = null;
        try {
            if (wifi != null) {
                lock = wifi.createMulticastLock("pantalla-dual-mdns");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
            return MdnsBrowser.browse(type, wanted, timeoutMs);
        } catch (IOException | RuntimeException e) {
            return Collections.emptyList();
        } finally {
            if (lock != null) {
                lock.release();
            }
        }
    }

    /** The paired main phone with its wireless debugging on, or null. */
    static MdnsBrowser.Service find(Context context, SharedPreferences prefs, int timeoutMs) {
        String guid = guid(prefs);
        if (guid.isEmpty()) {
            return null;
        }
        for (MdnsBrowser.Service s : browse(context, MdnsBrowser.ADB_TLS_CONNECT, guid, timeoutMs)) {
            if (s.instance.equalsIgnoreCase(guid)) {
                return s;
            }
        }
        return null;
    }

    /** A phone showing the pairing code right now, or null. */
    static MdnsBrowser.Service findPairing(Context context, int timeoutMs) {
        List<MdnsBrowser.Service> found = browse(context, MdnsBrowser.ADB_TLS_PAIRING, null, timeoutMs);
        return found.isEmpty() ? null : found.get(0);
    }

    static Socket open(Context context, InetAddress address, int port, int timeoutMs) throws IOException {
        Socket s = WirelessLink.socketFor(WirelessLink.wifi(context), address.getHostAddress());
        try {
            s.setTcpNoDelay(true);
            s.setKeepAlive(true);
            s.connect(new InetSocketAddress(address, port), timeoutMs);
            return s;
        } catch (IOException e) {
            s.close();
            throw e;
        }
    }

    /** Pairs with the code; on success the main phone keeps our key and we keep its GUID. */
    static String pair(Context context, SharedPreferences prefs, InetAddress address, int port, String code,
                       KeystoreTlsIdentity identity) throws IOException {
        String guid = PairingClient.pair(open(context, address, port, 5000), code, identity);
        prefs.edit().putString(PREF_GUID, guid).apply();
        return guid;
    }
}
