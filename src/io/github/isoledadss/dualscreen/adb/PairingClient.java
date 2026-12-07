// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/**
 * "adb pair" from this phone: wireless debugging's pairing with the 6-digit code that the main
 * phone shows. On success adbd keeps our public key, as if someone had tapped "Always allow", and
 * answers with its GUID, which is also the name it announces itself with on the network.
 *
 * <p>Protocol (AOSP pairing_connection): TLS 1.3 where both sides accept any certificate; the
 * code plus 64 bytes exported from that TLS session go into SPAKE2; then each side sends a
 * PeerInfo (8192 bytes) sealed with AES-128-GCM. Packets: version (1), type (0 SPAKE2, 1 PeerInfo),
 * payload size (big-endian uint32), payload.
 */
public final class PairingClient {

    static final int HEADER_VERSION = 1;
    static final int TYPE_SPAKE2_MSG = 0;
    static final int TYPE_PEER_INFO = 1;
    static final int PEER_INFO_SIZE = 8192;
    static final int PEER_RSA_PUB_KEY = 0;
    static final int PEER_DEVICE_GUID = 1;
    private static final int MAX_PAYLOAD = PEER_INFO_SIZE * 2;

    public static final String WRONG_CODE = "El código no coincide. Revisa los 6 dígitos que muestra el principal; "
            + "cambian cada vez que abres la opción de vincular con código.";

    private PairingClient() {
    }

    /**
     * Pairs over {@code socket} (connected to the port that the main phone shows next to the
     * code). Returns the main phone's GUID ("adb-SERIAL-xxxxxx"). The socket is closed at the end.
     */
    public static String pair(Socket socket, String code, AdbTlsIdentity identity) throws IOException {
        byte[] codeBytes = code.trim().getBytes(StandardCharsets.UTF_8);
        if (codeBytes.length == 0) {
            throw new IOException("Falta el código de vinculación");
        }
        SSLSocket tls = null;
        try {
            tls = AdbTls.client(socket, identity);
            byte[] exported = AdbTls.exportedKey(tls);
            byte[] password = new byte[codeBytes.length + exported.length];
            System.arraycopy(codeBytes, 0, password, 0, codeBytes.length);
            System.arraycopy(exported, 0, password, codeBytes.length, exported.length);
            Arrays.fill(exported, (byte) 0);
            PairingAuth auth = PairingAuth.client(password);
            Arrays.fill(password, (byte) 0);

            DataInputStream in = new DataInputStream(tls.getInputStream());
            OutputStream out = tls.getOutputStream();

            writePacket(out, TYPE_SPAKE2_MSG, auth.message());
            byte[] theirs = readPacket(in, TYPE_SPAKE2_MSG);
            auth.initCipher(theirs);

            byte[] info = new byte[PEER_INFO_SIZE];
            info[0] = PEER_RSA_PUB_KEY;
            byte[] key = identity.publicKeyString().getBytes(StandardCharsets.UTF_8);
            if (key.length > PEER_INFO_SIZE - 2) {
                throw new IOException("Llave pública demasiado larga");
            }
            System.arraycopy(key, 0, info, 1, key.length);
            writePacket(out, TYPE_PEER_INFO, auth.encrypt(info));

            byte[] sealed = readPacket(in, TYPE_PEER_INFO);
            byte[] peer;
            try {
                peer = auth.decrypt(sealed);
            } catch (GeneralSecurityException e) {
                throw new IOException(WRONG_CODE, e);
            }
            if (peer.length != PEER_INFO_SIZE || peer[0] != PEER_DEVICE_GUID) {
                throw new IOException("El principal respondió algo que no es su identificador");
            }
            int end = 1;
            while (end < peer.length && peer[end] != 0) {
                end++;
            }
            String guid = new String(peer, 1, end - 1, StandardCharsets.UTF_8);
            if (guid.isEmpty()) {
                throw new IOException("El principal no envió su identificador");
            }
            return guid;
        } catch (EOFException e) {
            // adbd hangs up when the code is wrong: its decryption fails before it answers.
            throw new IOException(WRONG_CODE, e);
        } catch (SSLException e) {
            throw new IOException("Falló la conexión cifrada con el principal: " + e.getMessage(), e);
        } catch (GeneralSecurityException e) {
            throw new IOException("Falló el emparejamiento: " + e.getMessage(), e);
        } finally {
            try {
                if (tls != null) {
                    tls.close();
                } else {
                    socket.close();
                }
            } catch (IOException ignored) {
                // nothing else to do
            }
        }
    }

    static void writePacket(OutputStream out, int type, byte[] payload) throws IOException {
        byte[] header = new byte[6];
        header[0] = HEADER_VERSION;
        header[1] = (byte) type;
        int n = payload.length;
        header[2] = (byte) (n >>> 24);
        header[3] = (byte) (n >>> 16);
        header[4] = (byte) (n >>> 8);
        header[5] = (byte) n;
        byte[] packet = new byte[6 + n];
        System.arraycopy(header, 0, packet, 0, 6);
        System.arraycopy(payload, 0, packet, 6, n);
        out.write(packet);
        out.flush();
    }

    static byte[] readPacket(DataInputStream in, int expectedType) throws IOException {
        int version = in.readUnsignedByte();
        int type = in.readUnsignedByte();
        int size = in.readInt();
        if (version != HEADER_VERSION) {
            throw new IOException("Versión de emparejamiento desconocida: " + version);
        }
        if (type != expectedType) {
            throw new IOException("Paquete de emparejamiento inesperado: " + type);
        }
        if (size <= 0 || size > MAX_PAYLOAD) {
            throw new IOException("Paquete de emparejamiento de tamaño inválido: " + size);
        }
        byte[] payload = new byte[size];
        in.readFully(payload);
        return payload;
    }
}
