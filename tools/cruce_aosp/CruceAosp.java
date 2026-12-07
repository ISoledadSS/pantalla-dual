// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.security.interfaces.RSAPublicKey;

import io.github.isoledadss.dualscreen.adb.AdbConnection;
import io.github.isoledadss.dualscreen.adb.PairingClient;
import io.github.isoledadss.dualscreen.adb.SocketTransport;

/**
 * The app's client against AOSP's own code (see cruce_aosp.sh). Exits with 0 when the result is
 * the expected one: pairing with the right code works and with a wrong one fails; TLS works with
 * an authorized key and is refused with an unknown one.
 */
public final class CruceAosp {

    public static void main(String[] a) throws Exception {
        boolean ok = a[0].equals("emparejar") ? pair(a[1], Integer.parseInt(a[2]), a[3], a[4])
                : tls(a[1], Integer.parseInt(a[2]), a[3].equals("si"));
        System.exit(ok ? 0 : 1);
    }

    private static boolean pair(String server, int port, String serverCode, String clientCode) throws Exception {
        Process p = new ProcessBuilder(server, String.valueOf(port), serverCode).redirectErrorStream(true).start();
        BufferedReader r = waitReady(p);
        TestIdentity me = new TestIdentity("PantallaDual@cruce");
        String guid = null;
        try {
            guid = PairingClient.pair(new Socket("127.0.0.1", port), clientCode, me);
        } catch (IOException e) {
            System.out.println("cliente: " + e.getMessage());
        }
        boolean serverGotKey = false;
        String line;
        while ((line = r.readLine()) != null) {
            if (line.startsWith("OK ")) {
                serverGotKey = line.contains("datos=" + me.publicKeyString());
            }
        }
        p.waitFor();
        boolean expectOk = serverCode.equals(clientCode);
        System.out.println("emparejar (" + (expectOk ? "mismo código" : "otro código") + "): cliente "
                + (guid != null ? "obtuvo " + guid : "falló") + ", servidor " + (serverGotKey ? "guardó la llave" : "no"));
        return expectOk ? "adb-R5CX12345-AbCdEf".equals(guid) && serverGotKey : guid == null && !serverGotKey;
    }

    private static boolean tls(String server, int port, boolean authorized) throws Exception {
        TestIdentity me = new TestIdentity("PantallaDual@cruce");
        TestIdentity other = new TestIdentity("otro");
        String modulus = ((RSAPublicKey) (authorized ? me : other).keys.getPublic()).getModulus().toString(16);
        Process p = new ProcessBuilder(server, String.valueOf(port), modulus).redirectErrorStream(true).start();
        BufferedReader r = waitReady(p);
        boolean connected = false;
        String problem = null;
        try {
            AdbConnection c = AdbConnection.connect(SocketTransport.connect("127.0.0.1", port, 2000), null, me,
                    null, 5000);
            connected = c.getDeviceBanner().contains("SM-S921B");
            c.close();
        } catch (IOException e) {
            problem = e.getMessage();
        }
        while (r.readLine() != null) {
            // drain
        }
        p.waitFor();
        System.out.println("tls (" + (authorized ? "llave autorizada" : "llave desconocida") + "): "
                + (connected ? "conectado" : "rechazado: " + problem));
        return authorized ? connected : AdbConnection.NOT_PAIRED.equals(problem);
    }

    private static BufferedReader waitReady(Process p) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        String line;
        while ((line = r.readLine()) != null && !line.equals("LISTO")) {
            System.out.println("servidor: " + line);
        }
        return r;
    }
}
