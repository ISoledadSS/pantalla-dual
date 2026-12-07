// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;

import io.github.isoledadss.dualscreen.adb.SocketTransport;
import io.github.isoledadss.dualscreen.scrcpy.Wireless;

/** The wireless link from this phone's side: its own wifi, the saved addresses, and connecting. */
final class WirelessLink {

    static final String PREF_LINK = "conexion";
    static final String LINK_CABLE = "cable";
    static final String LINK_WIRELESS = "red";
    /** Present (even empty) once the main phone was prepared; the addresses where it listens. */
    static final String PREF_ADDRESSES = "red_direcciones";

    /** This phone on a wifi: the network itself, to send sockets through it, and its addresses. */
    static final class Wifi {
        final Network network;
        final Wireless.LocalNetwork local;

        Wifi(Network network, Wireless.LocalNetwork local) {
            this.network = network;
            this.local = local;
        }
    }

    private WirelessLink() {
    }

    static boolean isWireless(SharedPreferences prefs) {
        return LINK_WIRELESS.equals(prefs.getString(PREF_LINK, LINK_CABLE));
    }

    static void setWireless(SharedPreferences prefs, boolean wireless) {
        prefs.edit().putString(PREF_LINK, wireless ? LINK_WIRELESS : LINK_CABLE).apply();
    }

    static boolean isPrepared(SharedPreferences prefs) {
        return prefs.contains(PREF_ADDRESSES);
    }

    static List<Wireless.Address> saved(SharedPreferences prefs) {
        return Wireless.decode(prefs.getString(PREF_ADDRESSES, ""));
    }

    static void save(SharedPreferences prefs, List<Wireless.Address> addresses) {
        prefs.edit().putString(PREF_ADDRESSES, Wireless.encode(addresses)).apply();
    }

    static void forget(SharedPreferences prefs) {
        prefs.edit().remove(PREF_ADDRESSES).apply();
    }

    /** This phone's address and gateway on wifi, or null if it is not on any wifi. */
    static Wireless.LocalNetwork localWifi(Context context) {
        Wifi w = wifi(context);
        return w != null ? w.local : null;
    }

    /** The wifi this phone is on, or null. */
    @SuppressWarnings("deprecation") // getAllNetworks: the replacement needs API 31
    static Wifi wifi(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return null;
        }
        try {
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    continue;
                }
                LinkProperties lp = cm.getLinkProperties(n);
                if (lp == null) {
                    continue;
                }
                String ip = null;
                int prefix = 24;
                for (LinkAddress a : lp.getLinkAddresses()) {
                    if (a.getAddress() instanceof Inet4Address) {
                        ip = a.getAddress().getHostAddress();
                        prefix = a.getPrefixLength();
                    }
                }
                String gateway = null;
                for (RouteInfo r : lp.getRoutes()) {
                    if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address) {
                        gateway = r.getGateway().getHostAddress();
                    }
                }
                if (ip != null) {
                    return new Wifi(n, new Wireless.LocalNetwork(ip, prefix, gateway));
                }
            }
        } catch (RuntimeException e) {
            // A network that disappears while we look at it: same as no wifi.
        }
        return null;
    }

    static List<String> candidates(Context context, SharedPreferences prefs) {
        return Wireless.candidates(saved(prefs), localWifi(context));
    }

    /**
     * A socket for {@code ip}: tied to the wifi when {@code ip} is on it. Without this, if the wifi
     * has no internet (a hotspot without mobile data), Android sends it by mobile data and it never
     * arrives. Addresses elsewhere (this phone's own hotspot) keep the normal routes.
     */
    static Socket socketFor(Wifi wifi, String ip) {
        Socket s = new Socket();
        if (wifi != null && wifi.local.ip != null
                && Wireless.sameSubnet(ip, wifi.local.ip, wifi.local.prefix)) {
            try {
                wifi.network.bindSocket(s);
            } catch (IOException | RuntimeException ignored) {
                // the wifi just went away: the default route is all that is left
            }
        }
        return s;
    }

    /** First address where adbd answers, or null. Only opens and closes a socket: adbd shows nothing. */
    static String probe(Context context, List<String> candidates, int timeoutMs) {
        Wifi wifi = wifi(context);
        for (String ip : candidates) {
            Socket s = socketFor(wifi, ip);
            try {
                s.connect(new InetSocketAddress(ip, SocketTransport.DEFAULT_PORT), timeoutMs);
                return ip;
            } catch (IOException ignored) {
                // next one
            } finally {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
        }
        return null;
    }

    /** Opens the ADB socket at the first address that answers. */
    static SocketTransport connect(Context context, List<String> candidates, int timeoutMs) throws IOException {
        Wifi wifi = wifi(context);
        if (candidates.isEmpty()) {
            throw new IOException(wifi == null ? NOT_ON_WIFI
                    : "No sé dónde buscar al principal. Prepáralo una vez por cable.");
        }
        IOException last = null;
        for (String ip : candidates) {
            try {
                return SocketTransport.connect(socketFor(wifi, ip), ip, SocketTransport.DEFAULT_PORT, timeoutMs);
            } catch (IOException e) {
                last = e;
            }
        }
        throw new IOException(wifi == null ? NOT_ON_WIFI
                : "No encuentro al principal en la red (probé " + Wireless.join(candidates)
                + "). Si lo reiniciaste, prepáralo otra vez por cable.", last);
    }

    static final String NOT_ON_WIFI = "Este teléfono no está en ningún wifi. Conéctalo al punto de acceso del "
            + "principal o al mismo wifi que él.";
}
