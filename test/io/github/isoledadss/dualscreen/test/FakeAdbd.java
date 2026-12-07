// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.isoledadss.dualscreen.adb.AdbProtocol;

/**
 * A simulated adbd plus scrcpy server, good enough to exercise the host code: auth with key
 * approval, sync push, shell, local socket refusal then acceptance, video and control streams.
 */
final class FakeAdbd {

    // What the test inspects afterwards.
    final Map<String, byte[]> files = Collections.synchronizedMap(new HashMap<String, byte[]>());
    final Map<String, String> fileModes = Collections.synchronizedMap(new HashMap<String, String>());
    final List<String> shellCommands = Collections.synchronizedList(new ArrayList<String>());
    /** Services other than shell and sync that were opened (tcpip:, usb:). */
    final List<String> services = Collections.synchronizedList(new ArrayList<String>());
    /** What "ip -4 -o addr show" prints on a Samsung with wifi and its hotspot on. */
    static final String IP_ADDRESSES = "1: lo    inet 127.0.0.1/8 scope host lo\\       valid_lft forever preferred_lft forever\n"
            + "19: rmnet_data2    inet 10.120.33.4/29 scope global rmnet_data2\\       valid_lft forever preferred_lft forever\n"
            + "28: wlan0    inet 192.168.1.75/24 brd 192.168.1.255 scope global wlan0\\       valid_lft forever preferred_lft forever\n"
            + "36: swlan0    inet 192.168.43.1/24 brd 192.168.43.255 scope global swlan0\\       valid_lft forever preferred_lft forever\n";
    final ByteArrayOutputStream controlBytes = new ByteArrayOutputStream();
    /** What the device answers to DeviceInfo's getprop line. */
    volatile String getpropAnswer = "35|15|samsung|SM-S921B|";
    /** Control bytes received by a server started with video=false (the gamepad's). */
    final ByteArrayOutputStream padControlBytes = new ByteArrayOutputStream();
    final List<String> closedServices = Collections.synchronizedList(new ArrayList<String>());
    volatile int authPrompts;
    /** TLS handshakes that ended with an accepted client (wireless debugging). */
    volatile int tlsSessions;
    /** With a context, behaves like wireless debugging: STLS after CNXN, then TLS 1.3. */
    volatile javax.net.ssl.SSLContext tlsServer;
    volatile int okaysFromHost;
    volatile int writesToHost;
    volatile String error;

    static final byte[] CONFIG_DATA = filled(20, 7);
    static final byte[] FRAME1 = filled(50000, 3);
    static final byte[] FRAME2 = filled(10, 9);
    static final byte[] FRAME3 = filled(4096 - 12, 5); // packet of exactly 4096 bytes
    static final String APP_LIST = buildAppList();

    /** Same formatting as LogUtils.buildAppListMessage() in the scrcpy server. */
    private static String buildAppList() {
        StringBuilder b = new StringBuilder();
        b.append("[server] INFO: Device: [samsung] samsung SM-S921B (Android 16)\n");
        b.append("[server] INFO: Processing Android apps... (this may take some time)\n");
        b.append("[server] INFO: List of apps:");
        appEntry(b, true, "Ajustes", "com.android.settings");
        appEntry(b, false, "YouTube", "com.google.android.youtube");
        appEntry(b, false, "Una app con un nombre muy largo de verdad", "com.example.largo");
        appEntry(b, false, "Azahar", "io.github.lime3ds.android");
        b.append('\n');
        return b.toString();
    }

    private static void appEntry(StringBuilder b, boolean system, String name, String pkg) {
        final int column = 30;
        int padding = column - name.length();
        b.append("\n ").append(system ? "* " : "- ").append(name);
        if (padding > 0) {
            b.append(String.format("%" + padding + "s", " "));
        } else {
            b.append("\n   ").append(String.format("%" + column + "s", " "));
        }
        b.append(" ").append(pkg);
    }

    private final ServerSocket serverSocket;
    private BigInteger authorizedModulus;
    private BigInteger authorizedExponent;

    FakeAdbd() throws IOException {
        serverSocket = new ServerSocket(0);
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    /** Device-to-host side: one call per transfer, the way adbd queues them on USB. */
    interface Sink {
        void transfer(byte[] data) throws IOException;
    }

    /** Serves one host connection over TCP in a background thread. */
    void serveOnce() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Socket s = serverSocket.accept();
                    final OutputStream out = s.getOutputStream();
                    DeviceConnection d = new DeviceConnection(s.getInputStream(), new Sink() {
                        @Override
                        public void transfer(byte[] data) throws IOException {
                            out.write(data);
                            out.flush();
                        }
                    });
                    d.raw = s;
                    d.run();
                } catch (Exception e) {
                    if (error == null) {
                        error = e.toString();
                    }
                }
            }
        }, "fake-adbd");
        t.setDaemon(true);
        t.start();
    }

    /** Serves one host connection over a simulated USB link. */
    void serveUsb(final SimulatedUsb usb) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    new DeviceConnection(usb.deviceInput(), new Sink() {
                        @Override
                        public void transfer(byte[] data) {
                            usb.deviceTransfer(data);
                        }
                    }).run();
                } catch (Exception e) {
                    if (error == null) {
                        error = e.toString();
                    }
                }
            }
        }, "fake-adbd-usb");
        t.setDaemon(true);
        t.start();
    }

    private static byte[] filled(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i * 31 + seed);
        }
        return b;
    }

    private final class DeviceConnection {
        private DataInputStream in;
        private Sink out;
        /** The TCP socket, when there is one: TLS goes on top of it. */
        Socket raw;
        private final Map<Integer, Stream> byDeviceId = new HashMap<Integer, Stream>();
        private int nextId = 1000;
        /** One simulated scrcpy server per scid, keyed by its socket name. */
        private final Map<String, ServerSim> servers = new HashMap<String, ServerSim>();

        DeviceConnection(java.io.InputStream input, Sink out) {
            this.in = new DataInputStream(input);
            this.out = out;
        }

        void run() throws Exception {
            handshake();
            while (true) {
                Msg m;
                try {
                    m = read();
                } catch (IOException e) {
                    return; // host closed
                }
                switch (m.cmd) {
                    case AdbProtocol.A_OPEN:
                        onOpen(m.arg0, new String(m.payload, 0, m.payload.length - 1, StandardCharsets.UTF_8));
                        break;
                    case AdbProtocol.A_WRTE: {
                        Stream s = byDeviceId.get(m.arg1);
                        if (s == null) {
                            throw new IllegalStateException("WRTE para un canal desconocido");
                        }
                        if (s.hostId != m.arg0) {
                            throw new IllegalStateException("WRTE con id remoto incorrecto");
                        }
                        send(AdbProtocol.A_OKAY, s.deviceId, s.hostId, null);
                        s.received.write(m.payload, 0, m.payload.length);
                        s.onData();
                        break;
                    }
                    case AdbProtocol.A_OKAY: {
                        okaysFromHost++;
                        Stream s = byDeviceId.get(m.arg1);
                        if (s != null) {
                            s.acknowledge();
                        }
                        break;
                    }
                    case AdbProtocol.A_CLSE: {
                        Stream s = byDeviceId.remove(m.arg1);
                        if (s != null) {
                            closedServices.add(s.service);
                        }
                        break;
                    }
                    default:
                        throw new IllegalStateException("Comando inesperado " + Integer.toHexString(m.cmd));
                }
            }
        }

        private void handshake() throws Exception {
            Msg cnxn = read();
            if (cnxn.cmd != AdbProtocol.A_CNXN || cnxn.arg0 != AdbProtocol.A_VERSION) {
                throw new IllegalStateException("CNXN inicial inválido");
            }
            javax.net.ssl.SSLContext tls = tlsServer;
            if (tls != null && raw != null) {
                send(AdbProtocol.A_STLS, AdbProtocol.A_STLS_VERSION, 0, null);
                Msg answer = read();
                if (answer.cmd != AdbProtocol.A_STLS || answer.arg0 != AdbProtocol.A_STLS_VERSION) {
                    throw new IllegalStateException("se esperaba STLS del cliente");
                }
                javax.net.ssl.SSLSocket ssl = TestTls.accept(tls, raw);
                in = new DataInputStream(ssl.getInputStream());
                final OutputStream o = ssl.getOutputStream();
                out = new Sink() {
                    @Override
                    public void transfer(byte[] data) throws IOException {
                        o.write(data);
                        o.flush();
                    }
                };
                tlsSessions++;
                byte[] banner = "device::ro.product.name=fake;ro.product.model=SM-S921B;\0".getBytes(StandardCharsets.UTF_8);
                send(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 1024 * 1024, banner);
                return;
            }
            byte[] token = newToken();
            send(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token);
            while (true) {
                Msg m = read();
                if (m.cmd != AdbProtocol.A_AUTH) {
                    throw new IllegalStateException("Se esperaba AUTH");
                }
                if (m.arg0 == AdbProtocol.AUTH_SIGNATURE) {
                    if (authorizedModulus != null && verify(m.payload, token)) {
                        break;
                    }
                    token = newToken();
                    send(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token);
                } else if (m.arg0 == AdbProtocol.AUTH_RSAPUBLICKEY) {
                    parseAndAuthorize(m.payload);
                    authPrompts++;
                    break; // the user tapped "Allow"
                } else {
                    throw new IllegalStateException("AUTH inesperado");
                }
            }
            byte[] banner = "device::ro.product.name=fake;ro.product.model=SM-S921B;\0".getBytes(StandardCharsets.UTF_8);
            send(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 1024 * 1024, banner);
        }

        private byte[] newToken() {
            byte[] t = new byte[20];
            new SecureRandom().nextBytes(t);
            return t;
        }

        private void parseAndAuthorize(byte[] payload) {
            if (payload[payload.length - 1] != 0) {
                throw new IllegalStateException("La llave pública debe terminar en NUL");
            }
            String text = new String(payload, 0, payload.length - 1, StandardCharsets.UTF_8);
            String b64 = text.substring(0, text.indexOf(' '));
            ByteBuffer b = ByteBuffer.wrap(Base64.getDecoder().decode(b64)).order(ByteOrder.LITTLE_ENDIAN);
            int words = b.getInt();
            long n0inv = b.getInt() & 0xffffffffL;
            BigInteger n = BigInteger.ZERO;
            for (int i = 0; i < words; i++) {
                n = n.or(BigInteger.valueOf(b.getInt() & 0xffffffffL).shiftLeft(32 * i));
            }
            BigInteger rr = BigInteger.ZERO;
            for (int i = 0; i < words; i++) {
                rr = rr.or(BigInteger.valueOf(b.getInt() & 0xffffffffL).shiftLeft(32 * i));
            }
            int e = b.getInt();
            BigInteger r32 = BigInteger.ONE.shiftLeft(32);
            if (!BigInteger.valueOf(n0inv).multiply(n).add(BigInteger.ONE).mod(r32).equals(BigInteger.ZERO)) {
                throw new IllegalStateException("n0inv incorrecto");
            }
            if (!rr.equals(BigInteger.ONE.shiftLeft(words * 64).mod(n))) {
                throw new IllegalStateException("rr incorrecto");
            }
            authorizedModulus = n;
            authorizedExponent = BigInteger.valueOf(e);
        }

        /** Same check as adbd's RSA_verify(NID_sha1, token): PKCS#1 v1.5 over a SHA-1 DigestInfo. */
        private boolean verify(byte[] signature, byte[] token) {
            BigInteger m = new BigInteger(1, signature).modPow(authorizedExponent, authorizedModulus);
            byte[] em = toFixed(m, 256);
            byte[] expected = new byte[256];
            expected[0] = 0;
            expected[1] = 1;
            int tLen = AdbProtocol.SHA1_DIGEST_INFO_PREFIX.length + token.length;
            int psEnd = 256 - tLen - 1;
            for (int i = 2; i < psEnd; i++) {
                expected[i] = (byte) 0xff;
            }
            expected[psEnd] = 0;
            System.arraycopy(AdbProtocol.SHA1_DIGEST_INFO_PREFIX, 0, expected, psEnd + 1,
                    AdbProtocol.SHA1_DIGEST_INFO_PREFIX.length);
            System.arraycopy(token, 0, expected, psEnd + 1 + AdbProtocol.SHA1_DIGEST_INFO_PREFIX.length, token.length);
            return Arrays.equals(em, expected);
        }

        private byte[] toFixed(BigInteger v, int size) {
            byte[] raw = v.toByteArray();
            byte[] out = new byte[size];
            int copy = Math.min(raw.length, size);
            System.arraycopy(raw, raw.length - copy, out, size - copy, copy);
            return out;
        }

        private void onOpen(int hostId, String service) throws IOException {
            if (service.equals("sync:")) {
                accept(hostId, service, new SyncHandler());
            } else if (service.startsWith("shell:") && service.contains("list_apps=true")) {
                shellCommands.add(service.substring(6));
                Stream s = accept(hostId, service, null);
                byte[] text = APP_LIST.getBytes(StandardCharsets.UTF_8);
                int half = text.length / 2;
                writeTo(s, Arrays.copyOfRange(text, 0, half));
                writeTo(s, Arrays.copyOfRange(text, half, text.length));
                closeFromDevice(s);
            } else if (service.startsWith("shell:echo \"$(getprop ro.build.version.sdk)")) {
                shellCommands.add(service.substring(6));
                Stream s = accept(hostId, service, null);
                writeTo(s, (getpropAnswer + "\n").getBytes(StandardCharsets.UTF_8));
                closeFromDevice(s);
            } else if (service.equals("shell:ip -4 -o addr show")) {
                shellCommands.add(service.substring(6));
                Stream s = accept(hostId, service, null);
                writeTo(s, IP_ADDRESSES.getBytes(StandardCharsets.UTF_8));
                closeFromDevice(s);
            } else if (service.startsWith("tcpip:") || service.equals("usb:")) {
                services.add(service);
                Stream s = accept(hostId, service, null);
                String answer = service.equals("usb:") ? "restarting in USB mode\n"
                        : "restarting in TCP mode port: " + service.substring(6) + "\n";
                writeTo(s, answer.getBytes(StandardCharsets.UTF_8));
                closeFromDevice(s);
            } else if (service.startsWith("shell:rm ")) {
                shellCommands.add(service.substring(6));
                Stream s = accept(hostId, service, null);
                closeFromDevice(s);
            } else if (service.startsWith("shell:CLASSPATH=")) {
                String command = service.substring(6);
                shellCommands.add(command);
                int i = command.indexOf("scid=");
                String socket = "localabstract:scrcpy_" + command.substring(i + 5, i + 13);
                if (servers.containsKey(socket)) {
                    throw new IllegalStateException("scid repetido: " + socket);
                }
                boolean videoOn = !command.contains(" video=false");
                servers.put(socket, new ServerSim(videoOn, videoOn ? controlBytes : padControlBytes));
                Stream s = accept(hostId, service, null);
                writeTo(s, "[server] INFO: Device: [samsung] samsung SM-S921B (Android 16)\n"
                        .getBytes(StandardCharsets.UTF_8));
            } else if (servers.containsKey(service)) {
                final ServerSim sim = servers.get(service);
                if (sim.refusalsLeft > 0) {
                    sim.refusalsLeft--;
                    send(AdbProtocol.A_CLSE, 0, hostId, null); // nobody listening yet
                } else if (!sim.videoOn && sim.control == null) {
                    // Control only: dummy byte and device name go to the only socket.
                    sim.control = accept(hostId, service + "#control", new ControlHandler(sim.sink));
                    writeTo(sim.control, new byte[]{0});
                    writeTo(sim.control, deviceName());
                } else if (sim.videoOn && sim.video == null) {
                    sim.video = accept(hostId, service + "#video", null);
                    writeTo(sim.video, new byte[]{0}); // dummy byte
                } else if (sim.videoOn && sim.control == null) {
                    sim.control = accept(hostId, service + "#control", new ControlHandler(sim.sink));
                    Thread sender = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                sendVideo(sim.video);
                            } catch (Exception e) {
                                if (error == null) {
                                    error = e.toString();
                                }
                            }
                        }
                    }, "fake-video");
                    sender.setDaemon(true);
                    sender.start();
                } else {
                    send(AdbProtocol.A_CLSE, 0, hostId, null);
                }
            } else {
                send(AdbProtocol.A_CLSE, 0, hostId, null);
            }
        }

        /**
         * Like adbd: each WRTE waits for the host's OKAY. The payload sizes include multiples
         * of the 512-byte USB packet (1024, 20480 = 16384 + 4096, 4096), which is where a host
         * that asks for more bytes than the message has gets stuck.
         */
        private byte[] deviceName() {
            byte[] name = new byte[64];
            byte[] model = "SM-S921B".getBytes(StandardCharsets.UTF_8);
            System.arraycopy(model, 0, name, 0, model.length);
            return name;
        }

        private void sendVideo(Stream video) throws IOException, InterruptedException {
            writeAndWait(video, deviceName());
            ByteBuffer header = ByteBuffer.allocate(4 + 12);
            header.putInt(0x68323634);
            header.putInt(0x80000000).putInt(1080).putInt(1920); // session metadata
            writeAndWait(video, header.array());
            writeAndWait(video, packet(1L << 62, CONFIG_DATA));
            byte[] f1 = packet(1000L | (1L << 61), FRAME1); // 50012 bytes
            int[] cuts = {0, 1024, 1024 + 16384, 1024 + 16384 + 20480, f1.length};
            for (int i = 0; i + 1 < cuts.length; i++) {
                writeAndWait(video, Arrays.copyOfRange(f1, cuts[i], cuts[i + 1]));
            }
            writeAndWait(video, packet(2000L, FRAME2));
            writeAndWait(video, packet(3000L, FRAME3)); // exactly 4096 bytes
        }

        private void writeAndWait(Stream s, byte[] data) throws IOException, InterruptedException {
            writeTo(s, data);
            if (!s.awaitAcknowledged(5000)) {
                throw new IOException("el host nunca confirmó un WRTE de " + data.length
                        + " bytes: el video quedaría congelado");
            }
        }

        private byte[] packet(long ptsAndFlags, byte[] data) {
            ByteBuffer b = ByteBuffer.allocate(12 + data.length);
            b.putLong(ptsAndFlags).putInt(data.length).put(data);
            return b.array();
        }

        private Stream accept(int hostId, String service, Handler handler) throws IOException {
            Stream s = new Stream(nextId++, hostId, service, handler);
            byDeviceId.put(s.deviceId, s);
            send(AdbProtocol.A_OKAY, s.deviceId, hostId, null);
            return s;
        }

        private void writeTo(Stream s, byte[] data) throws IOException {
            // Real adbd chunks to its max payload and waits for OKAY; here we only chunk.
            int off = 0;
            while (off < data.length) {
                int n = Math.min(data.length - off, 256 * 1024);
                s.sent();
                send(AdbProtocol.A_WRTE, s.deviceId, s.hostId, Arrays.copyOfRange(data, off, off + n));
                writesToHost++;
                off += n;
            }
        }

        private void closeFromDevice(Stream s) throws IOException {
            byDeviceId.remove(s.deviceId);
            closedServices.add(s.service + "(device)");
            send(AdbProtocol.A_CLSE, s.deviceId, s.hostId, null);
        }

        private Msg read() throws IOException {
            byte[] h = new byte[AdbProtocol.HEADER_SIZE];
            in.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            int cmd = b.getInt();
            int a0 = b.getInt();
            int a1 = b.getInt();
            int len = b.getInt();
            int check = b.getInt();
            int magic = b.getInt();
            if (magic != ~cmd) {
                throw new IOException("magic incorrecto");
            }
            if (len > AdbProtocol.MAX_PAYLOAD_OUT) {
                throw new IllegalStateException("El host mandó " + len + " bytes, más de lo anunciado");
            }
            byte[] p = new byte[len];
            in.readFully(p);
            if (AdbProtocol.checksum(p, 0, len) != check) {
                throw new IllegalStateException("checksum incorrecto");
            }
            return new Msg(cmd, a0, a1, p);
        }

        /** Header and payload as separate transfers, payload cut at 16 KiB, as adbd does on USB. */
        private synchronized void send(int cmd, int a0, int a1, byte[] payload) throws IOException {
            int len = payload == null ? 0 : payload.length;
            out.transfer(AdbProtocol.encodeHeader(cmd, a0, a1, payload, 0, len));
            for (int off = 0; off < len; off += 16384) {
                out.transfer(Arrays.copyOfRange(payload, off, Math.min(len, off + 16384)));
            }
        }

        private final class SyncHandler implements Handler {
            @Override
            public void onData(Stream s) throws IOException {
                while (true) {
                    byte[] buf = s.received.toByteArray();
                    if (buf.length < 8) {
                        return;
                    }
                    String id = new String(buf, 0, 4, StandardCharsets.US_ASCII);
                    int value = ByteBuffer.wrap(buf, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    int consumed;
                    if (id.equals("SEND") || id.equals("DATA")) {
                        if (buf.length < 8 + value) {
                            return;
                        }
                        if (id.equals("SEND")) {
                            String spec = new String(buf, 8, value, StandardCharsets.UTF_8);
                            s.path = spec.substring(0, spec.lastIndexOf(','));
                            fileModes.put(s.path, spec.substring(spec.lastIndexOf(',') + 1));
                        } else {
                            s.file.write(buf, 8, value);
                        }
                        consumed = 8 + value;
                    } else if (id.equals("DONE")) {
                        files.put(s.path, s.file.toByteArray());
                        writeTo(s, "OKAY\0\0\0\0".getBytes(StandardCharsets.US_ASCII));
                        consumed = 8;
                    } else if (id.equals("QUIT")) {
                        consumed = 8;
                    } else {
                        throw new IllegalStateException("sync: petición desconocida " + id);
                    }
                    s.received.reset();
                    s.received.write(buf, consumed, buf.length - consumed);
                }
            }
        }

        private final class ControlHandler implements Handler {
            private final ByteArrayOutputStream sink;

            ControlHandler(ByteArrayOutputStream sink) {
                this.sink = sink;
            }

            @Override
            public void onData(Stream s) {
                byte[] buf = s.received.toByteArray();
                s.received.reset();
                synchronized (sink) {
                    sink.write(buf, 0, buf.length);
                }
            }
        }
    }

    private static final class ServerSim {
        final boolean videoOn;
        final ByteArrayOutputStream sink;
        int refusalsLeft;
        Stream video;
        Stream control;

        ServerSim(boolean videoOn, ByteArrayOutputStream sink) {
            this.videoOn = videoOn;
            this.sink = sink;
            this.refusalsLeft = videoOn ? 3 : 1;
        }
    }

    private interface Handler {
        void onData(Stream s) throws IOException;
    }

    private static final class Stream {
        final int deviceId;
        final int hostId;
        final String service;
        final Handler handler;
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        final ByteArrayOutputStream file = new ByteArrayOutputStream();
        String path;
        private int sentCount;
        private int ackedCount;

        synchronized void sent() {
            sentCount++;
        }

        synchronized void acknowledge() {
            ackedCount++;
            notifyAll();
        }

        synchronized boolean awaitAcknowledged(long timeoutMs) throws InterruptedException {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (ackedCount < sentCount) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    return false;
                }
                wait(left);
            }
            return true;
        }

        Stream(int deviceId, int hostId, String service, Handler handler) {
            this.deviceId = deviceId;
            this.hostId = hostId;
            this.service = service;
            this.handler = handler;
        }

        void onData() throws IOException {
            if (handler != null) {
                handler.onData(this);
            }
        }
    }

    private static final class Msg {
        final int cmd;
        final int arg0;
        final int arg1;
        final byte[] payload;

        Msg(int cmd, int arg0, int arg1, byte[] payload) {
            this.cmd = cmd;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.payload = payload;
        }
    }
}
