// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;

import io.github.isoledadss.dualscreen.adb.AdbProtocol;
import io.github.isoledadss.dualscreen.adb.AdbSigner;

/**
 * The ADB identity of this phone. The private key lives in the Android Keystore (hardware
 * backed where available) and never leaves it: we only ask the Keystore to sign tokens.
 */
public final class KeystoreAdbSigner implements AdbSigner {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "pantalla_dual_adb_rsa2048";

    private final PrivateKey privateKey;
    private final RSAPublicKey publicKey;
    private final String name;

    private KeystoreAdbSigner(PrivateKey privateKey, RSAPublicKey publicKey, String name) {
        this.privateKey = privateKey;
        this.publicKey = publicKey;
        this.name = name;
    }

    public static KeystoreAdbSigner loadOrCreate(String name) throws IOException {
        try {
            KeyStore ks = KeyStore.getInstance(KEYSTORE);
            ks.load(null);
            if (!ks.containsAlias(ALIAS)) {
                KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE);
                g.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
                        .setDigests(KeyProperties.DIGEST_NONE)
                        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                        .build());
                g.generateKeyPair();
            }
            PrivateKey priv = (PrivateKey) ks.getKey(ALIAS, null);
            Certificate cert = ks.getCertificate(ALIAS);
            if (priv == null || cert == null) {
                throw new IOException("No se pudo leer la llave de depuración");
            }
            return new KeystoreAdbSigner(priv, (RSAPublicKey) cert.getPublicKey(), name);
        } catch (GeneralSecurityException e) {
            throw new IOException("No se pudo crear la llave de depuración: " + e.getMessage(), e);
        }
    }

    @Override
    public byte[] signToken(byte[] token) throws GeneralSecurityException {
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(privateKey);
        s.update(AdbProtocol.SHA1_DIGEST_INFO_PREFIX);
        s.update(token);
        return s.sign();
    }

    @Override
    public byte[] publicKeyPayload() {
        return AdbProtocol.publicKeyPayload(publicKey.getModulus(), publicKey.getPublicExponent(), name);
    }
}
