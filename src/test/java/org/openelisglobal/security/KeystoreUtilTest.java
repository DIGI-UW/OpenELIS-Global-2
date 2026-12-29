
package org.openelisglobal.security;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import org.junit.Test;
import org.springframework.core.io.ByteArrayResource;

public class KeystoreUtilTest {

    private static class TrackingResource extends ByteArrayResource {

        private boolean streamClosed;

        public TrackingResource(byte[] data) {
            super(data);
        }

        @Override
        public ByteArrayInputStream getInputStream() throws IOException {
            return new ByteArrayInputStream(getByteArray()) {
                @Override
                public void close() throws IOException {
                    streamClosed = true;
                    super.close();
                }
            };
        }
    }

    private static class TestKeyStoreSpi extends KeyStoreSpi {

        private final PrivateKey expectedKey;
        private final Certificate expectedCert;

        TestKeyStoreSpi(PrivateKey key, Certificate cert) {
            this.expectedKey = key;
            this.expectedCert = cert;
        }

        @Override
        public Key engineGetKey(String alias, char[] password) throws UnrecoverableKeyException {
            return "my-test-alias".equals(alias) ? expectedKey : null;
        }

        @Override
        public Certificate[] engineGetCertificateChain(String alias) {
            return null;
        }

        @Override
        public Certificate engineGetCertificate(String alias) {
            return "my-test-alias".equals(alias) ? expectedCert : null;
        }

        @Override
        public Date engineGetCreationDate(String alias) {
            return null;
        }

        @Override
        public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void engineSetCertificateEntry(String alias, Certificate cert) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void engineDeleteEntry(String alias) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Enumeration<String> engineAliases() {
            return Collections.enumeration(Arrays.asList("wrong-alias", "my-test-alias"));
        }

        @Override
        public boolean engineContainsAlias(String alias) {
            return "my-test-alias".equals(alias) || "wrong-alias".equals(alias);
        }

        @Override
        public int engineSize() {
            return 2;
        }

        @Override
        public boolean engineIsKeyEntry(String alias) {
            return "my-test-alias".equals(alias) || "wrong-alias".equals(alias);
        }

        @Override
        public boolean engineIsCertificateEntry(String alias) {
            return false;
        }

        @Override
        public String engineGetCertificateAlias(Certificate cert) {
            return expectedCert.equals(cert) ? "my-test-alias" : null;
        }

        @Override
        public void engineStore(OutputStream stream, char[] password) {
        }

        @Override
        public void engineLoad(InputStream stream, char[] password) {
        }
    }

    private static class TestKeyStore extends KeyStore {

        TestKeyStore(PrivateKey key, Certificate cert) {
            super(new TestKeyStoreSpi(key, cert), new Provider("TestProvider", 1.0, "Test provider") {
                private static final long serialVersionUID = 1L;
            }, "TestKeyStore");
        }
    }

    @Test
    public void readKeyStoreFileClosesInputStream() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        keyStore.load(null, null);
        keyStore.store(output, "test-password".toCharArray());

        TrackingResource resource = new TrackingResource(output.toByteArray());

        KeystoreUtil.readKeyStoreFile(resource, "test-password".toCharArray());

        assertTrue(resource.streamClosed);
    }
    @Test
    public void getKeyCertFromKeystoreRejectsBlankAlias() throws Exception {
        KeyStore keyStore = new TestKeyStore(null, null);
        keyStore.load(null, null);

        try {
            KeystoreUtil.getKeyCertFromKeystore(
                    keyStore, "store-password".toCharArray(), "   ", "key-password".toCharArray());
            throw new AssertionError("Expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("must not be null or blank"));
        }
}

    @Test
    public void getKeyCertFromKeystoreRejectsNullAlias() throws Exception {
        KeyStore keyStore = new TestKeyStore(null, null);
        keyStore.load(null, null);

        try {
            KeystoreUtil.getKeyCertFromKeystore(
                    keyStore, "store-password".toCharArray(), null, "key-password".toCharArray());
            throw new AssertionError("Expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("must not be null or blank"));
        }
    }
    @Test
    public void getKeyCertFromKeystoreUsesProvidedAlias() throws Exception {
        PrivateKey expectedKey = new PrivateKey() {
            private static final long serialVersionUID = 1L;

            @Override
            public String getAlgorithm() {
                return "Test";
            }

            @Override
            public String getFormat() {
                return "Test";
            }

            @Override
            public byte[] getEncoded() {
                return new byte[0];
            }
        };

        Certificate expectedCert = new Certificate("Test") {
            private static final long serialVersionUID = 1L;

            @Override
            public byte[] getEncoded() {
                return new byte[0];
            }

            @Override
            public void verify(java.security.PublicKey key) {
            }

            @Override
            public void verify(java.security.PublicKey key, String provider) {
            }

            @Override
            public String toString() {
                return "Test certificate";
            }

            @Override
            public java.security.PublicKey getPublicKey() {
                return null;
            }
        };

        KeyStore keyStore = new TestKeyStore(expectedKey, expectedCert);
        keyStore.load(null, null);

        KeystoreUtil.KeyCertPair result = KeystoreUtil.getKeyCertFromKeystore(keyStore, "store-password".toCharArray(),
                "my-test-alias", "key-password".toCharArray());

        assertSame(expectedKey, result.getKey());
        assertSame(expectedCert, result.getCert());
    }
}
