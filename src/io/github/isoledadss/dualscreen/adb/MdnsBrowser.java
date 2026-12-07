// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A small multicast DNS browser (RFC 6762/6763), only what finding adbd needs: with wireless
 * debugging the main phone announces "_adb-tls-connect._tcp" (port changes each time it is turned
 * on) and, while the pairing dialog is open, "_adb-tls-pairing._tcp".
 *
 * <p>Queries go out twice per interface: from port 5353, so that responders answer to the group,
 * and from a port of our own, which RFC 6762 treats as a "legacy" query answered by unicast.
 */
public final class MdnsBrowser {

    public static final String ADB_TLS_CONNECT = "_adb-tls-connect._tcp.local";
    public static final String ADB_TLS_PAIRING = "_adb-tls-pairing._tcp.local";

    static final int TYPE_A = 1;
    static final int TYPE_PTR = 12;
    static final int TYPE_SRV = 33;
    private static final int CLASS_IN = 1;
    private static final int MDNS_PORT = 5353;
    private static final String GROUP = "224.0.0.251";

    /** One announced service, resolved to an IPv4 address and port. */
    public static final class Service {
        /** The instance label: for adbd, its GUID ("adb-R5CX12345-AbCdEf"). */
        public final String instance;
        public final InetAddress address;
        public final int port;

        Service(String instance, InetAddress address, int port) {
            this.instance = instance;
            this.address = address;
            this.port = port;
        }

        @Override
        public String toString() {
            return instance + " @ " + address.getHostAddress() + ":" + port;
        }
    }

    private MdnsBrowser() {
    }

    /**
     * Looks for {@code type} for up to {@code timeoutMs}. Returns as soon as {@code wanted} (an
     * instance label) is resolved, or, if {@code wanted} is null, as soon as any instance is.
     */
    public static List<Service> browse(String type, String wanted, int timeoutMs) throws IOException {
        List<NetworkInterface> ifaces = interfaces();
        if (ifaces.isEmpty()) {
            return Collections.emptyList();
        }
        InetAddress group = InetAddress.getByName(GROUP);
        MulticastSocket listen = null;
        MulticastSocket ask = null;
        Collector collector = new Collector(type);
        try {
            try {
                listen = new MulticastSocket(null);
                listen.setReuseAddress(true);
                listen.bind(new InetSocketAddress(MDNS_PORT));
                for (NetworkInterface nif : ifaces) {
                    try {
                        listen.joinGroup(new InetSocketAddress(group, MDNS_PORT), nif);
                    } catch (IOException ignored) {
                        // an interface without multicast after all
                    }
                }
                listen.setTimeToLive(255);
                listen.setSoTimeout(50);
            } catch (IOException e) {
                if (listen != null) {
                    listen.close();
                }
                listen = null; // port 5353 not available: unicast answers still work
            }
            ask = new MulticastSocket(0);
            ask.setTimeToLive(255);
            ask.setSoTimeout(50);

            long start = System.currentTimeMillis();
            long nextQuery = start;
            int round = 0;
            byte[] buffer = new byte[9000];
            while (true) {
                long now = System.currentTimeMillis();
                if (now - start >= timeoutMs) {
                    break;
                }
                if (now >= nextQuery) {
                    sendQueries(collector, type, ifaces, group, listen, ask);
                    round++;
                    nextQuery = now + Math.min(1000L * round, 2000L);
                }
                receive(ask, buffer, collector);
                if (listen != null) {
                    receive(listen, buffer, collector);
                }
                if (collector.done(wanted)) {
                    break;
                }
            }
            return collector.resolved();
        } finally {
            if (ask != null) {
                ask.close();
            }
            if (listen != null) {
                listen.close();
            }
        }
    }

    private static void sendQueries(Collector collector, String type, List<NetworkInterface> ifaces,
                                    InetAddress group, MulticastSocket listen, MulticastSocket ask) {
        // The browse question, plus SRV and A questions for what is still missing.
        List<Object[]> questions = new ArrayList<Object[]>();
        questions.add(new Object[] {type, TYPE_PTR});
        for (String name : collector.missingSrv()) {
            questions.add(new Object[] {name, TYPE_SRV});
        }
        for (String host : collector.missingAddress()) {
            questions.add(new Object[] {host, TYPE_A});
        }
        byte[] query = query(questions);
        DatagramPacket packet = new DatagramPacket(query, query.length, group, MDNS_PORT);
        for (NetworkInterface nif : ifaces) {
            for (MulticastSocket s : new MulticastSocket[] {listen, ask}) {
                if (s == null) {
                    continue;
                }
                try {
                    s.setNetworkInterface(nif);
                    s.send(packet);
                } catch (IOException ignored) {
                    // this interface cannot send multicast right now
                }
            }
        }
    }

    private static void receive(MulticastSocket s, byte[] buffer, Collector collector) {
        DatagramPacket p = new DatagramPacket(buffer, buffer.length);
        try {
            s.receive(p);
        } catch (SocketTimeoutException e) {
            return;
        } catch (IOException e) {
            return;
        }
        try {
            collector.add(Arrays.copyOfRange(p.getData(), p.getOffset(), p.getOffset() + p.getLength()),
                    p.getAddress());
        } catch (RuntimeException malformed) {
            // not our business: a broken packet from someone else on the network
        }
    }

    /** IPv4 interfaces that are up and can multicast (wifi, hotspot, ethernet). */
    static List<NetworkInterface> interfaces() throws IOException {
        List<NetworkInterface> out = new ArrayList<NetworkInterface>();
        Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
        if (all == null) {
            return out;
        }
        for (NetworkInterface nif : Collections.list(all)) {
            if (!nif.isUp() || nif.isLoopback() || !nif.supportsMulticast()) {
                continue;
            }
            for (InetAddress a : Collections.list(nif.getInetAddresses())) {
                if (a instanceof Inet4Address && !a.isLinkLocalAddress()) {
                    out.add(nif);
                    break;
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ DNS messages

    static byte[] query(List<Object[]> questions) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeShort(b, 0); // id: 0 for multicast; legacy responders copy it back
        writeShort(b, 0); // standard query
        writeShort(b, questions.size());
        writeShort(b, 0);
        writeShort(b, 0);
        writeShort(b, 0);
        for (Object[] q : questions) {
            writeName(b, (String) q[0]);
            writeShort(b, (Integer) q[1]);
            writeShort(b, CLASS_IN);
        }
        return b.toByteArray();
    }

    static void writeName(ByteArrayOutputStream b, String name) {
        for (String label : name.split("\\.")) {
            byte[] l = label.getBytes(StandardCharsets.UTF_8);
            if (l.length == 0 || l.length > 63) {
                throw new IllegalArgumentException("bad DNS label: " + name);
            }
            b.write(l.length);
            b.write(l, 0, l.length);
        }
        b.write(0);
    }

    private static void writeShort(ByteArrayOutputStream b, int v) {
        b.write((v >> 8) & 0xff);
        b.write(v & 0xff);
    }

    /** Everything learned so far from the answers, keyed by lower-case names. */
    static final class Collector {
        private final String type;
        /** instance full name -> instance label, in arrival order. */
        private final Map<String, String> instances = new LinkedHashMap<String, String>();
        /** instance full name -> {target host, port}. */
        private final Map<String, Object[]> srv = new HashMap<String, Object[]>();
        private final Map<String, InetAddress> addresses = new HashMap<String, InetAddress>();
        /** instance full name -> where its answer came from (when no A record shows up). */
        private final Map<String, InetAddress> senders = new HashMap<String, InetAddress>();

        Collector(String type) {
            this.type = type.toLowerCase(Locale.ROOT);
        }

        void add(byte[] msg, InetAddress from) {
            int flags = u16(msg, 2);
            if ((flags & 0x8000) == 0) {
                return; // a query, not an answer
            }
            int qd = u16(msg, 4);
            int records = u16(msg, 6) + u16(msg, 8) + u16(msg, 10);
            int[] pos = {12};
            for (int i = 0; i < qd; i++) {
                readName(msg, pos);
                pos[0] += 4;
            }
            for (int i = 0; i < records; i++) {
                String name = readName(msg, pos).toLowerCase(Locale.ROOT);
                int rtype = u16(msg, pos[0]);
                int rdlength = u16(msg, pos[0] + 8);
                int rdata = pos[0] + 10;
                if (rdata + rdlength > msg.length) {
                    return;
                }
                if (rtype == TYPE_PTR && name.equals(type)) {
                    int[] p = {rdata};
                    String full = readName(msg, p);
                    String key = full.toLowerCase(Locale.ROOT);
                    String suffix = "." + type;
                    if (key.endsWith(suffix) && !instances.containsKey(key)) {
                        instances.put(key, full.substring(0, full.length() - suffix.length()));
                    }
                    if (from != null && !senders.containsKey(key)) {
                        senders.put(key, from);
                    }
                } else if (rtype == TYPE_SRV) {
                    int port = u16(msg, rdata + 4);
                    int[] p = {rdata + 6};
                    String target = readName(msg, p).toLowerCase(Locale.ROOT);
                    srv.put(name, new Object[] {target, port});
                    if (from != null && !senders.containsKey(name)) {
                        senders.put(name, from);
                    }
                } else if (rtype == TYPE_A && rdlength == 4) {
                    try {
                        addresses.put(name, InetAddress.getByAddress(Arrays.copyOfRange(msg, rdata, rdata + 4)));
                    } catch (IOException ignored) {
                        // four bytes are always an address
                    }
                }
                pos[0] = rdata + rdlength;
            }
        }

        List<String> missingSrv() {
            List<String> out = new ArrayList<String>();
            for (String full : instances.keySet()) {
                if (!srv.containsKey(full)) {
                    out.add(full);
                }
            }
            return out;
        }

        List<String> missingAddress() {
            List<String> out = new ArrayList<String>();
            for (String full : instances.keySet()) {
                Object[] s = srv.get(full);
                if (s != null && !addresses.containsKey((String) s[0]) && !out.contains((String) s[0])) {
                    out.add((String) s[0]);
                }
            }
            return out;
        }

        boolean done(String wanted) {
            for (Service s : resolved()) {
                if (wanted == null || s.instance.equalsIgnoreCase(wanted)) {
                    return true;
                }
            }
            return false;
        }

        List<Service> resolved() {
            List<Service> out = new ArrayList<Service>();
            for (Map.Entry<String, String> e : instances.entrySet()) {
                Object[] s = srv.get(e.getKey());
                if (s == null) {
                    continue;
                }
                InetAddress a = addresses.get((String) s[0]);
                if (a == null) {
                    a = senders.get(e.getKey()); // the answer came from the host itself
                }
                if (a instanceof Inet4Address) {
                    out.add(new Service(e.getValue(), a, (Integer) s[1]));
                }
            }
            return out;
        }
    }

    /** A name at pos[0] (compression pointers followed); pos[0] moves past it. */
    static String readName(byte[] msg, int[] pos) {
        StringBuilder name = new StringBuilder();
        int p = pos[0];
        int end = -1;
        int jumps = 0;
        while (true) {
            int len = msg[p] & 0xff;
            if (len == 0) {
                p++;
                break;
            }
            if ((len & 0xc0) == 0xc0) {
                if (++jumps > 32) {
                    throw new IllegalArgumentException("DNS name loop");
                }
                if (end < 0) {
                    end = p + 2;
                }
                p = ((len & 0x3f) << 8) | (msg[p + 1] & 0xff);
                continue;
            }
            if (name.length() > 0) {
                name.append('.');
            }
            name.append(new String(msg, p + 1, len, StandardCharsets.UTF_8));
            p += 1 + len;
        }
        pos[0] = end >= 0 ? end : p;
        return name.toString();
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
    }

}
