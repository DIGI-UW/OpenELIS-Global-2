package org.openelisglobal.security;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import org.springframework.core.io.Resource;

    public class KeystoreUtil {
        public static KeyStore readKeyStoreFile(Resource resource, char[] keystorePwd)
        throws KeyStoreException, CertificateException, NoSuchAlgorithmException, IOException {

        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());

        try (var inputStream = resource.getInputStream()) {
            keyStore.load(inputStream, keystorePwd);
        } catch (FileNotFoundException e) {
            return null;
        }

        return keyStore;
    }

    public static PrivateKey getPrivateKeyFromKeyStore(KeyStore keyStore, char[] keystorePwd, String keyAlias,
            char[] keyPwd) throws CertificateException, NoSuchAlgorithmException, KeyStoreException, IOException,
            UnrecoverableKeyException {
        return (PrivateKey) keyStore.getKey(keyAlias, keyPwd);
    }

    public static PrivateKey getPrivateKeyFromKeyStore(KeyStore keyStore, char[] keyPwd) throws CertificateException,
            NoSuchAlgorithmException, KeyStoreException, IOException, UnrecoverableKeyException {
        String alias = keyStore.aliases().nextElement();
        return (PrivateKey) keyStore.getKey(alias, keyPwd);
    }

    public static Certificate getCertFromKeyStore(KeyStore keyStore, String keyAlias) throws CertificateException,
            NoSuchAlgorithmException, KeyStoreException, IOException, UnrecoverableKeyException {
        return keyStore.getCertificate(keyAlias);
    }

    public static Certificate getCertFromKeyStore(KeyStore keyStore, char[] keyPwd) throws CertificateException,
            NoSuchAlgorithmException, KeyStoreException, IOException, UnrecoverableKeyException {
        String alias = keyStore.aliases().nextElement();
        return keyStore.getCertificate(alias);
    }

    public static KeyCertPair getKeyCertFromKeystore(KeyStore keyStore, char[] keystorePwd, String keyAlias,
            char[] keyPwd) throws CertificateException, NoSuchAlgorithmException, KeyStoreException, IOException,
            UnrecoverableKeyException {
        if (keyAlias == null || keyAlias.trim().isEmpty()) {
    throw new IllegalArgumentException("Key alias must not be null or blank");
}

if (!keyStore.containsAlias(keyAlias)) {
    throw new KeyStoreException("Key alias not found: " + keyAlias);
}

return new KeyCertPair(
        (PrivateKey) keyStore.getKey(keyAlias, keyPwd),
        keyStore.getCertificate(keyAlias));
    }

    public static KeyCertPair getKeyCertFromKeystore(KeyStore keyStore, char[] keystorePwd) throws CertificateException,
            NoSuchAlgorithmException, KeyStoreException, IOException, UnrecoverableKeyException {
        String alias = keyStore.aliases().nextElement();
        return new KeyCertPair((PrivateKey) keyStore.getKey(alias, keystorePwd), keyStore.getCertificate(alias));
    }

    public static class KeyCertPair {

        private PrivateKey key;
        private Certificate cert;

        public KeyCertPair(PrivateKey key, Certificate cert) {
            this.key = key;
            this.cert = cert;
        }

        public PrivateKey getKey() {
            return key;
        }

        public Certificate getCert() {
            return cert;
        }
    }
}
