package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.jasypt.util.text.AES256TextEncryptor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analyzer.dao.AnalyzerBridgePairingDAO;
import org.openelisglobal.analyzer.valueholder.AnalyzerBridgePairing;

public class AnalyzerBridgePairingServiceTest {

    private static final String CODE = "ABCD-EFGH-JKLM";

    private final AtomicReference<AnalyzerBridgePairing> stored = new AtomicReference<>();
    private AnalyzerBridgePairingDAO dao;
    private AES256TextEncryptor encryptor;
    private FakeBridge bridge;
    @org.junit.Rule
    public org.junit.rules.TemporaryFolder folder = new org.junit.rules.TemporaryFolder();
    private Path certificateFile;

    @Before
    public void setUp() throws Exception {
        dao = mock(AnalyzerBridgePairingDAO.class);
        when(dao.findCurrent()).thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(dao.insert(any())).thenAnswer(invocation -> {
            stored.set(invocation.getArgument(0));
            return "1";
        });
        when(dao.update(any())).thenAnswer(invocation -> {
            stored.set(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        encryptor = new AES256TextEncryptor();
        encryptor.setPassword(java.util.UUID.randomUUID().toString());
        bridge = new FakeBridge(CODE);
        certificateFile = folder.newFile("bridge.crt").toPath();
        Files.writeString(certificateFile, BridgeTls.pem(bridge.identity.certificate()));
    }

    @After
    public void tearDown() {
        bridge.close();
    }

    private AnalyzerBridgePairingServiceImpl service(String configuredCode) {
        return new AnalyzerBridgePairingServiceImpl(dao, encryptor, bridge.url() + "/", configuredCode,
                configuredCode.isEmpty() ? "" : certificateFile.toString(), "", "");
    }

    @Test
    public void pairingPinsTheBridgeAndTheBridgePinsOpenElis() {
        AnalyzerBridgePairingService pairing = service("");

        AnalyzerBridgePairingService.Status status = pairing.pair(CODE, sha256(bridge.identity.certificate()), "7");

        assertTrue(status.paired());
        assertEquals(sha256(bridge.identity.certificate()), status.bridgeCertificateSha256());
        assertEquals(status.clientCertificateSha256(), bridge.pairedClient());
        assertEquals("7", stored.get().getPairedBy());
        assertTrue(pairing.isPairedBridge(bridge.identity.certificate()));
    }

    @Test
    public void twoBridgesHaveIndependentPinsClientsAndConnectionOwnership() throws Exception {
        AnalyzerBridgePairingService pairing = service(CODE);
        pairing.pairWithConfiguredCode();
        String localPin = sha256(bridge.identity.certificate());
        AtomicReference<AnalyzerBridgePairing> other = new AtomicReference<>();
        org.mockito.Mockito.doAnswer(call -> {
            other.set(call.getArgument(0));
            return "2";
        }).when(dao).insert(any());
        when(dao.findRemote("2")).thenAnswer(call -> Optional.ofNullable(other.get()));
        when(dao.findRemotes()).thenAnswer(call -> other.get() == null ? List.of() : List.of(other.get()));
        try (FakeBridge second = new FakeBridge(CODE)) {
            String remotePin = sha256(second.identity.certificate());
            when(dao.findByFingerprint(remotePin)).thenAnswer(call -> Optional.ofNullable(other.get()));
            assertThrows(BridgePairingException.class,
                    () -> pairing.pairRemote(null, "Lab", second.url(), CODE, "0".repeat(64), "7"));
            assertNull(second.pairedClient());
            assertEquals("2", pairing.pairRemote(null, "Lab", second.url(), CODE, remotePin, "7").id());
            assertTrue(pairing.isPairedBridge(second.identity.certificate()));
            assertTrue(pairing.isPairedBridge(bridge.identity.certificate()));
            assertTrue(pairing.ownsConnection(null, localPin));
            assertTrue(pairing.ownsConnection("2", remotePin));
            assertFalse(pairing.ownsConnection(null, remotePin));
            assertFalse(pairing.ownsConnection("2", localPin));
            BridgeHttpClient http = new BridgeHttpClient(pairing);
            assertEquals(200, http.remote("2").get(second.url() + "/api/ping", java.time.Duration.ofSeconds(3)).status);
            assertEquals(200, http.get(bridge.url() + "/api/ping", java.time.Duration.ofSeconds(3)).status);
            assertEquals(AnalyzerBridgePairingService.PinCheck.MATCHES, pairing.remoteStatus("2").pinCheck());
            assertThrows(BridgePairingException.class, () -> http.remote("999"));
            assertThrows(BridgePairingException.class,
                    () -> pairing.pairRemote(null, "Duplicate", second.url(), CODE, remotePin, "7"));
            org.mockito.Mockito.doAnswer(call -> {
                other.set(call.getArgument(0));
                return other.get();
            }).when(dao).update(any());
            try (FakeBridge replacement = new FakeBridge(CODE)) {
                String newPin = sha256(replacement.identity.certificate());
                when(dao.findByFingerprint(remotePin)).thenReturn(Optional.empty());
                when(dao.findByFingerprint(newPin)).thenAnswer(call -> Optional.ofNullable(other.get()));
                assertEquals("2", pairing.pairRemote("2", "Lab", replacement.url(), CODE, newPin, "7").id());
                assertFalse(pairing.ownsConnection("2", remotePin));
                assertFalse(pairing.isPairedBridge(second.identity.certificate()));
                assertTrue(pairing.ownsConnection("2", newPin));
                assertEquals(200,
                        http.remote("2").get(replacement.url() + "/api/ping", java.time.Duration.ofSeconds(3)).status);
            }
            assertEquals(localPin, pairing.getStatus().bridgeCertificateSha256());
        }
    }

    @Test
    public void thePrivateKeyIsStoredEncrypted() throws Exception {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");

        String storedKey = stored.get().getClientPrivateKey();

        assertThrows(java.security.GeneralSecurityException.class,
                () -> BridgeTls.privateKey(java.util.Base64.getDecoder().decode(storedKey)));
        BridgeTls.privateKey(java.util.Base64.getDecoder().decode(encryptor.decrypt(storedKey)));
    }

    /**
     * A pairing stored under another installation key (one from before the install
     * key, not yet upgraded) cannot be read. Every Bridge call used to answer a
     * bare 500; it now reads as not paired.
     */
    @Test
    public void aPairingThisInstallationCannotDecryptReadsAsNotPaired() {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        AES256TextEncryptor otherKey = new AES256TextEncryptor();
        otherKey.setPassword(java.util.UUID.randomUUID().toString());

        AnalyzerBridgePairingService reinstalled = new AnalyzerBridgePairingServiceImpl(dao, otherKey,
                bridge.url() + "/", "", "", "", "");

        assertTrue(reinstalled.getPairedBridge().isEmpty());
        assertFalse(reinstalled.getStatus().paired());
    }

    /**
     * An unreadable stored key cannot pair on its own, so the page must not say it
     * will, and it says the key is the problem.
     */
    @Test
    public void anUnreadableKeyIsReportedAndDoesNotPairOnItsOwn() {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        AES256TextEncryptor otherKey = new AES256TextEncryptor();
        otherKey.setPassword(java.util.UUID.randomUUID().toString());

        AnalyzerBridgePairingService.Status status = new AnalyzerBridgePairingServiceImpl(dao, otherKey,
                bridge.url() + "/", CODE, certificateFile.toString(), "", "").getStatus();

        assertFalse(status.clientKeyReadable());
        assertFalse(status.pairsAutomatically());
        assertTrue(service(CODE).getStatus().clientKeyReadable());
    }

    /**
     * Another installation's key sometimes decrypts without an error into text that
     * is no key at all, about one time in two hundred and fifty; that key is as
     * unreadable as one that does not decrypt, never an IllegalArgumentException.
     */
    @Test
    public void aKeyThatDecryptsToSomethingElseIsUnreadableToo() {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        stored.get().setClientPrivateKey(encryptor.encrypt("?not a key?"));
        bridge.forget();

        assertFalse(service(CODE).getStatus().clientKeyReadable());
        assertThrows(BridgePairingException.class,
                () -> service("").pair("WRONG", sha256(bridge.identity.certificate()), "8"));
    }

    /**
     * Pairing again with a new code from the Bridge replaces a key this
     * installation cannot read, where every attempt used to fail with the key error
     * until the row was deleted by hand.
     */
    @Test
    public void aNewCodeReplacesAKeyThisInstallationCannotRead() {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        String unreadableKey = stored.get().getClientPrivateKey();
        AES256TextEncryptor otherKey = new AES256TextEncryptor();
        otherKey.setPassword(java.util.UUID.randomUUID().toString());
        AnalyzerBridgePairingService reinstalled = new AnalyzerBridgePairingServiceImpl(dao, otherKey,
                bridge.url() + "/", "", "", "", "");
        bridge.forget();

        AnalyzerBridgePairingService.Status status = reinstalled.pair(CODE, sha256(bridge.identity.certificate()), "8");

        assertTrue(status.paired());
        assertTrue(status.clientKeyReadable());
        assertEquals(status.clientCertificateSha256(), bridge.pairedClient());
        assertFalse(unreadableKey.equals(stored.get().getClientPrivateKey()));
        assertTrue(reinstalled.getPairedBridge().isPresent());
    }

    @Test
    public void aRefusedCodeLeavesAnUnreadableKeyAsItWas() {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        String unreadableKey = stored.get().getClientPrivateKey();
        AES256TextEncryptor otherKey = new AES256TextEncryptor();
        otherKey.setPassword(java.util.UUID.randomUUID().toString());
        AnalyzerBridgePairingService reinstalled = new AnalyzerBridgePairingServiceImpl(dao, otherKey,
                bridge.url() + "/", "", "", "", "");
        bridge.forget();

        assertThrows(BridgePairingException.class,
                () -> reinstalled.pair("WRONG", sha256(bridge.identity.certificate()), "8"));

        assertEquals(unreadableKey, stored.get().getClientPrivateKey());
        assertEquals(unreadableKey, dao.findCurrent().orElseThrow().getClientPrivateKey());
    }

    @Test
    public void callsAfterPairingTrustOnlyThePairedBridge() throws Exception {
        AnalyzerBridgePairingService pairing = service("");
        pairing.pair(CODE, sha256(bridge.identity.certificate()), "7");

        HttpClient client = HttpClient.newBuilder().sslContext(pairing.getPairedBridge().orElseThrow().sslContext())
                .build();
        HttpResponse<String> paired = client.send(
                HttpRequest.newBuilder(URI.create(bridge.url() + "/api/ping")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, paired.statusCode());

        try (FakeBridge impostor = new FakeBridge(CODE)) {
            assertThrows(javax.net.ssl.SSLHandshakeException.class,
                    () -> client.send(HttpRequest.newBuilder(URI.create(impostor.url() + "/api/ping")).build(),
                            HttpResponse.BodyHandlers.ofString()));
        }
    }

    @Test
    public void aWrongCodeLeavesOpenElisUnpaired() {
        AnalyzerBridgePairingService pairing = service("");

        BridgePairingException error = assertThrows(BridgePairingException.class,
                () -> pairing.pair("WRONG", sha256(bridge.identity.certificate()), "7"));

        assertEquals("analyzer.bridgePairing.error.wrongCode", error.getMessage());
        assertFalse(pairing.getStatus().paired());
        assertTrue(pairing.getPairedBridge().isEmpty());
    }

    @Test
    public void aBridgeThatAnswersForAnotherCertificateIsNotPinned() throws Exception {
        bridge.announce(sha256(BridgeTls.generateIdentity().certificate()));
        AnalyzerBridgePairingService pairing = service("");

        BridgePairingException error = assertThrows(BridgePairingException.class,
                () -> pairing.pair(CODE, sha256(bridge.identity.certificate()), "7"));

        assertEquals("analyzer.bridgePairing.error.certificateMismatch", error.getMessage());
        assertFalse(pairing.getStatus().paired());
    }

    @Test
    public void remotePairingRequiresTheRightFingerprintBeforeSendingTheCode() throws Exception {
        AnalyzerBridgePairingService pairing = service("");
        for (String invalid : new String[] { null, "", "aa", "not a fingerprint" }) {
            assertEquals("analyzer.bridgePairing.error.fingerprintRequired",
                    assertThrows(BridgePairingException.class, () -> pairing.pair(CODE, invalid, "7")).getMessage());
        }
        String other = sha256(BridgeTls.generateIdentity().certificate());
        assertEquals("analyzer.bridgePairing.error.certificateMismatch",
                assertThrows(BridgePairingException.class, () -> pairing.pair(CODE, other, "7")).getMessage());
        assertEquals(0, bridge.pairingAttempts.get());
        String display = java.util.HexFormat.ofDelimiter(":").withUpperCase()
                .formatHex(java.util.HexFormat.of().parseHex(sha256(bridge.identity.certificate())));
        assertTrue(pairing.pair(CODE, display, "7").paired());
    }

    @Test
    public void unavailableBundledCertificateCannotBeOverriddenFromTheForm() throws Exception {
        Files.delete(certificateFile);
        AnalyzerBridgePairingService bundled = service(CODE);
        bundled.pairWithConfiguredCode();
        assertThrows(BridgePairingException.class,
                () -> bundled.pair(CODE, sha256(bridge.identity.certificate()), "7"));
        assertEquals(0, bridge.pairingAttempts.get());
    }

    @Test
    public void aPlainHttpAddressCannotReceiveTheCode() {
        AnalyzerBridgePairingService insecure = new AnalyzerBridgePairingServiceImpl(dao, encryptor,
                bridge.url().replace("https:", "http:"), CODE, certificateFile.toString(), "", "");
        insecure.pairWithConfiguredCode();
        assertEquals("analyzer.bridgePairing.error.notConfigured",
                assertThrows(BridgePairingException.class, () -> insecure.pair(CODE, null, "7")).getMessage());
        assertEquals(0, bridge.pairingAttempts.get());
    }

    @Test
    public void aClosedBridgeSaysSo() {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        stored.set(null);

        BridgePairingException error = assertThrows(BridgePairingException.class,
                () -> service("").pair(CODE, sha256(bridge.identity.certificate()), "7"));

        assertEquals("analyzer.bridgePairing.error.closed", error.getMessage());
    }

    @Test
    public void theConfiguredCodePairsOnceAndOnlyWhileUnpaired() {
        AnalyzerBridgePairingService pairing = service(CODE);
        assertTrue(pairing.getStatus().pairsAutomatically());

        pairing.pairWithConfiguredCode();
        String pairedClient = bridge.pairedClient();
        pairing.pairWithConfiguredCode();

        assertTrue(pairing.getStatus().paired());
        assertNull(stored.get().getPairedBy());
        assertEquals(pairedClient, bridge.pairedClient());
    }

    @Test
    public void aPairingMadeInTheOtherWebContextIsTrustedWithoutARestart() throws Exception {
        AnalyzerBridgePairingService delivery = service("");
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        assertTrue(delivery.isPairedBridge(bridge.identity.certificate()));
        delivery.getPairedBridge().orElseThrow();

        try (FakeBridge reinstalled = new FakeBridge(CODE)) {
            new AnalyzerBridgePairingServiceImpl(dao, encryptor, reinstalled.url() + "/", "", "", "", "").pair(CODE,
                    sha256(reinstalled.identity.certificate()), "7");

            assertTrue(delivery.isPairedBridge(reinstalled.identity.certificate()));
            assertFalse("the replaced Bridge is no longer trusted",
                    delivery.isPairedBridge(bridge.identity.certificate()));
            assertEquals(sha256(reinstalled.identity.certificate()),
                    delivery.getPairedBridge().orElseThrow().bridgeCertificateSha256());
        }
    }

    @Test
    public void aConfiguredCodeTheBridgeRefusesIsNotTriedAgain() {
        AnalyzerBridgePairingService pairing = service("WRONG-CODE");

        pairing.pairWithConfiguredCode();
        pairing.pairWithConfiguredCode();

        assertEquals("the Bridge keeps its attempts for the code entered on the page", 1, bridge.pairingAttempts.get());
        assertFalse(pairing.getStatus().paired());
        assertFalse("the page asks for the code instead", pairing.getStatus().pairsAutomatically());
        assertTrue(pairing.pair(CODE, sha256(bridge.identity.certificate()), "7").paired());
    }

    @Test
    public void openElisSendsTheCertificateItServesSoTheBridgeCanPinIt() throws Exception {
        BridgeTls.Identity served = BridgeTls.generateIdentity();
        Path keyStore = Files.createTempFile("served", ".p12");
        String storeCredential = java.util.UUID.randomUUID().toString();
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry("served", served.privateKey(), storeCredential.toCharArray(),
                new X509Certificate[] { served.certificate() });
        try (OutputStream out = Files.newOutputStream(keyStore)) {
            store.store(out, storeCredential.toCharArray());
        }

        new AnalyzerBridgePairingServiceImpl(dao, encryptor, bridge.url(), "", "", "file:" + keyStore, storeCredential)
                .pair(CODE, sha256(bridge.identity.certificate()), "7");

        assertEquals(List.of(sha256(served.certificate())), bridge.receivedServerFingerprints);
    }

    @Test
    public void withoutABridgeUrlThereIsNothingToPairWith() {
        AnalyzerBridgePairingServiceImpl pairing = new AnalyzerBridgePairingServiceImpl(dao, encryptor, "", CODE, "",
                "", "");

        BridgePairingException error = assertThrows(BridgePairingException.class,
                () -> pairing.pair(CODE, sha256(bridge.identity.certificate()), "7"));

        assertEquals("analyzer.bridgePairing.error.notConfigured", error.getMessage());
        pairing.pairWithConfiguredCode();
        assertNull(stored.get());
    }

    @Test
    public void certificateReplacementRequiresFreshVerificationAndAnExplicitPairing() throws Exception {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");

        try (FakeBridge reinstalled = new FakeBridge(CODE)) {
            AnalyzerBridgePairingService copied = new AnalyzerBridgePairingServiceImpl(dao, encryptor,
                    reinstalled.url(), CODE, certificateFile.toString(), "", "");
            assertEquals(AnalyzerBridgePairingService.PinCheck.OTHER_CERTIFICATE, copied.getStatus().pinCheck());

            Files.writeString(certificateFile, BridgeTls.pem(reinstalled.identity.certificate()));
            copied.pairWithConfiguredCode();
            assertEquals(0, reinstalled.pairingAttempts.get());
            assertEquals(sha256(bridge.identity.certificate()), stored.get().getBridgeCertificateSha256());

            copied.pair(CODE, null, "7");

            assertEquals(sha256(reinstalled.identity.certificate()), stored.get().getBridgeCertificateSha256());
            assertTrue("deliveries from the reinstalled Bridge are accepted",
                    copied.isPairedBridge(reinstalled.identity.certificate()));
            assertFalse(copied.isPairedBridge(bridge.identity.certificate()));
            assertEquals(AnalyzerBridgePairingService.PinCheck.MATCHES, copied.getStatus().pinCheck());
        }
    }

    @Test
    public void theConfiguredCodePairsAgainWithABridgeThatLostThePairing() {
        AnalyzerBridgePairingService pairing = service(CODE);
        pairing.pairWithConfiguredCode();
        bridge.forget();
        assertEquals(AnalyzerBridgePairingService.PinCheck.BRIDGE_UNPAIRED, pairing.getStatus().pinCheck());

        pairing.pairWithConfiguredCode();

        assertEquals(2, bridge.pairingAttempts.get());
        assertEquals(stored.get().getBridgeCertificateSha256(), sha256(bridge.identity.certificate()));
        assertEquals(AnalyzerBridgePairingService.PinCheck.MATCHES, pairing.getStatus().pinCheck());
    }

    @Test
    public void aStateAnswerWithoutAPairedFlagIsReadAsUnknownAndChangesNothing() {
        AnalyzerBridgePairingService pairing = service(CODE);
        pairing.pairWithConfiguredCode();

        for (String answer : new String[] { "{}", "", "[]", "{\"paired\":\"yes\"}" }) {
            bridge.answerStateWith(answer);
            assertNull(answer, pairing.getStatus().pinCheck());
            pairing.pairWithConfiguredCode();
        }

        assertEquals(1, bridge.pairingAttempts.get());
    }

    @Test
    public void aPinTheBridgeStillPresentsIsLeftAlone() {
        AnalyzerBridgePairingService pairing = service(CODE);
        pairing.pairWithConfiguredCode();
        java.sql.Timestamp pairedAt = stored.get().getPairedAt();

        pairing.pairWithConfiguredCode();
        pairing.pairWithConfiguredCode();

        assertEquals(1, bridge.pairingAttempts.get());
        assertEquals(pairedAt, stored.get().getPairedAt());
        assertEquals(AnalyzerBridgePairingService.PinCheck.MATCHES, pairing.getStatus().pinCheck());
    }

    @Test
    public void withoutAConfiguredCodeAStalePinIsReportedButKept() throws Exception {
        service("").pair(CODE, sha256(bridge.identity.certificate()), "7");
        String pinned = stored.get().getBridgeCertificateSha256();

        try (FakeBridge reinstalled = new FakeBridge(CODE)) {
            AnalyzerBridgePairingService copied = new AnalyzerBridgePairingServiceImpl(dao, encryptor,
                    reinstalled.url(), "", "", "", "");

            copied.pairWithConfiguredCode();

            assertEquals(AnalyzerBridgePairingService.PinCheck.OTHER_CERTIFICATE, copied.getStatus().pinCheck());
            assertTrue(copied.getStatus().paired());
            assertEquals(0, reinstalled.pairingAttempts.get());
            assertEquals(pinned, stored.get().getBridgeCertificateSha256());
        }
    }

    /**
     * OGC-1546: an unreachable Bridge is reported as such, so the Analyzers page
     * can say so instead of showing it paired, and the pin is kept and not
     * re-paired.
     */
    @Test
    public void anUnreachableBridgeKeepsThePinAndIsReportedUnreachable() {
        AnalyzerBridgePairingService pairing = service(CODE);
        pairing.pairWithConfiguredCode();
        String pinned = stored.get().getBridgeCertificateSha256();
        bridge.close();

        pairing.pairWithConfiguredCode();

        assertTrue(pairing.getStatus().paired());
        assertEquals(AnalyzerBridgePairingService.PinCheck.UNREACHABLE, pairing.getStatus().pinCheck());
        assertEquals(pinned, stored.get().getBridgeCertificateSha256());
        assertEquals(1, bridge.pairingAttempts.get());
    }

    /**
     * OGC-1546: a Bridge that takes the request and never answers is as unreachable
     * as one that refuses it.
     */
    @Test
    public void aBridgeThatNeverAnswersIsReportedUnreachable() {
        AnalyzerBridgePairingService pairing = service(CODE);
        pairing.pairWithConfiguredCode();
        bridge.stallStateAnswers();

        assertEquals(AnalyzerBridgePairingService.PinCheck.UNREACHABLE, pairing.getStatus().pinCheck());
    }

    /**
     * OGC-1546: a site that was paired and later had its Bridge address removed
     * still gets its status, so the page can say no address is configured; the pin
     * check used to fail on the empty address and answer 500.
     */
    @Test
    public void aStoredPinWithTheBridgeUrlRemovedIsReportedWithoutAPinCheck() {
        service(CODE).pairWithConfiguredCode();
        AnalyzerBridgePairingService withoutUrl = new AnalyzerBridgePairingServiceImpl(dao, encryptor, "", CODE, "", "",
                "");

        AnalyzerBridgePairingService.Status status = withoutUrl.getStatus();

        assertEquals("", status.bridgeUrl());
        assertNull(status.pinCheck());
    }

    @Test
    public void anUnpairedOpenElisHasNoPinToCheck() {
        assertNull(service("").getStatus().pinCheck());
        assertEquals(0, bridge.pairingAttempts.get());
    }

    private static String sha256(X509Certificate certificate) {
        try {
            return BridgeTls.sha256(certificate);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
