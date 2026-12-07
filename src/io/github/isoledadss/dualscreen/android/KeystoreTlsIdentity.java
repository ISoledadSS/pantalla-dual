// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;

import javax.security.auth.x500.X500Principal;

import io.github.isoledadss.dualscreen.adb.AdbProtocol;
import io.github.isoledadss.dualscreen.adb.AdbTlsIdentity;

/**
 * The key for wireless debugging, in the Android Keystore like the USB one, and never exported.
 * It is a separate key because TLS 1.3 signs with RSA-PSS, which the USB key was not created
 * for. Conscrypt does the PSS encoding and asks the Keystore for the raw RSA operation
 * ("RSA/ECB/NoPadding" with the private key, a signature to Keymaster): hence the "no padding"
 * authorization. The Keystore also writes the self-signed certificate that TLS sends.
 */
final class KeystoreTlsIdentity implements AdbTlsIdentity {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "pantalla_dual_adb_tls_rsa2048";

    private final PrivateKey privateKey;
    private final X509Certificate certificate;
    private final String publicKeyString;

    private KeystoreTlsIdentity(PrivateKey privateKey, X509Certificate certificate, String name) {
        this.privateKey = privateKey;
        this.certificate = certificate;
        RSAPublicKey pub = (RSAPublicKey) certificate.getPublicKey();
        this.publicKeyString = AdbProtocol.publicKeyString(pub.getModulus(), pub.getPublicExponent(), name);
    }

    static KeystoreTlsIdentity loadOrCreate(String name) throws IOException {
        try {
            KeyStore ks = KeyStore.getInstance(KEYSTORE);
            ks.load(null);
            if (!ks.containsAlias(ALIAS)) {
                KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE);
                g.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
                        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                                KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setCertificateSubject(new X500Principal("CN=Pantalla Dual"))
                        .setCertificateSerialNumber(BigInteger.ONE)
                        .build());
                g.generateKeyPair();
            }
            PrivateKey priv = (PrivateKey) ks.getKey(ALIAS, null);
            Certificate cert = ks.getCertificate(ALIAS);
            if (priv == null || !(cert instanceof X509Certificate)) {
                throw new IOException("No se pudo leer la llave de la depuración inalámbrica");
            }
            return new KeystoreTlsIdentity(priv, (X509Certificate) cert, name);
        } catch (GeneralSecurityException e) {
            throw new IOException("No se pudo crear la llave de la depuración inalámbrica: " + e.getMessage(), e);
        }
    }

    @Override
    public PrivateKey privateKey() {
        return privateKey;
    }

    @Override
    public X509Certificate certificate() {
        return certificate;
    }

    @Override
    public String publicKeyString() {
        return publicKeyString;
    }
}
