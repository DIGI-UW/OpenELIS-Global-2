package org.openelisglobal.analyzer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.util.text.TextEncryptor;
import org.openelisglobal.analyzer.dao.AnalyzerBridgePairingDAO;
import org.openelisglobal.analyzer.valueholder.AnalyzerBridgePairing;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.security.KeystoreUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class AnalyzerBridgePairingServiceImpl implements AnalyzerBridgePairingService {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    // The pin is checked whenever the Analyzers page loads; an unreachable Bridge
    // must not hold the page for the full pairing timeout.
    private static final Duration PIN_CHECK_TIMEOUT = Duration.ofSeconds(5);
    private static final Set<String> REFUSALS = Set.of("analyzer.bridgePairing.error.wrongCode",
            "analyzer.bridgePairing.error.closed");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AnalyzerBridgePairingDAO dao;
    private final TextEncryptor encryptor;
    private final String bridgeUrl;
    private final String configuredCode;
    private final String certificateFile;
    private final String serverKeyStore;
    private final String serverKeyStoreCredential;

    // The WAR runs in two web contexts, each with its own copy of this service, and
    // either may pair. The stored pairing is the only shared state, so the pin is
    // read from it; only the TLS context built for a pin is kept.
    /** The TLS context for each paired Bridge, by its certificate fingerprint. */
    private final Map<String, PairedBridge> pairedBridges = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile String unreadablePairingLogged;
    // A code the Bridge refused will be refused again; retrying it would use up the
    // Bridge's attempts before the right code is entered on the Analyzers page.
    private volatile boolean configuredCodeRefused;

    public AnalyzerBridgePairingServiceImpl(AnalyzerBridgePairingDAO dao, TextEncryptor encryptor,
            @Value("${analyzer.bridge.url:}") String bridgeUrl,
            @Value("${analyzer.bridge.pairing-code:}") String configuredCode,
            @Value("${analyzer.bridge.pairing-certificate-file:}") String certificateFile,
            @Value("${server.ssl.key-store:}") String serverKeyStore,
            @Value("${server.ssl.key-store-password:}") String serverKeyStoreCredential) {
        this.dao = dao;
        this.encryptor = encryptor;
        this.bridgeUrl = bridgeUrl == null ? "" : bridgeUrl.trim().replaceAll("/+$", "");
        this.configuredCode = configuredCode == null ? "" : configuredCode.trim();
        this.certificateFile = certificateFile.trim();
        this.serverKeyStore = serverKeyStore;
        this.serverKeyStoreCredential = serverKeyStoreCredential;
    }

    @Override
    public Status getStatus() {
        Optional<AnalyzerBridgePairing> record = dao.findCurrent();
        String clientFingerprint = record.map(this::clientFingerprint).orElse(null);
        boolean keyReadable = record.map(r -> readableIdentity(r).isPresent()).orElse(true);
        boolean paired = keyReadable && record.map(r -> r.getBridgeCertificateSha256() != null).orElse(false);
        return new Status(bridgeUrl, paired, paired ? record.get().getBridgeCertificateSha256() : null,
                clientFingerprint, paired ? record.get().getPairedAt().toInstant() : null,
                !certificateFile.isEmpty() && !configuredCode.isEmpty() && !configuredCodeRefused && keyReadable,
                paired && !bridgeUrl.isEmpty() ? checkPin(record.get(), bridgeUrl).orElse(null) : null, keyReadable,
                !certificateFile.isEmpty());
    }

    @Override
    public synchronized Status pair(String code, String fingerprint, String sysUserId) {
        if (bridgeUrl.isEmpty()) {
            throw new BridgePairingException("analyzer.bridgePairing.error.notConfigured");
        }
        if (code == null || code.isBlank()) {
            throw new BridgePairingException("analyzer.bridgePairing.error.codeRequired");
        }
        return pairVerified(code.trim(), expectedFingerprint(fingerprint), sysUserId);
    }

    @Override
    public java.util.List<Remote> remotes() {
        return dao.findRemotes().stream().map(this::remote).toList();
    }

    private Remote remote(AnalyzerBridgePairing row) {
        return new Remote(row.getId(), row.getBridgeName(), row.getBridgeUrl(), row.getBridgeCertificateSha256());
    }

    private AnalyzerBridgePairing requireRemote(String id) {
        if (id == null || !id.matches("[1-9][0-9]{0,9}")) {
            throw new BridgePairingException("analyzer.bridgePairing.error.notConfigured");
        }
        return dao.findRemote(id)
                .orElseThrow(() -> new BridgePairingException("analyzer.bridgePairing.error.notConfigured"));
    }

    @Override
    public Status remoteStatus(String id) {
        AnalyzerBridgePairing row = requireRemote(id);
        boolean readable = readableIdentity(row).isPresent();
        return new Status(row.getBridgeUrl(), readable, row.getBridgeCertificateSha256(), clientFingerprint(row),
                row.getPairedAt().toInstant(), false, readable ? checkPin(row, row.getBridgeUrl()).orElse(null) : null,
                readable, false);
    }

    @Override
    public Destination destination(String id) {
        AnalyzerBridgePairing row = requireRemote(id);
        return new Destination(row.getBridgeUrl(), credentials(Optional.of(row))
                .orElseThrow(() -> new BridgePairingException("analyzer.bridgePairing.error.identity")));
    }

    @Override
    public boolean ownsConnection(String bridgeId, String certificateSha256) {
        if (certificateSha256 == null)
            return false;
        return (bridgeId == null ? dao.findCurrent() : dao.findRemote(bridgeId))
                .map(AnalyzerBridgePairing::getBridgeCertificateSha256).filter(certificateSha256::equals).isPresent();
    }

    @Override
    public synchronized Remote pairRemote(String id, String name, String url, String code, String fingerprint,
            String actor) {
        String label = name == null ? "" : name.trim();
        String address = url == null ? "" : url.trim().replaceAll("/+$", "");
        URI target;
        try {
            target = URI.create(address);
        } catch (IllegalArgumentException badUrl) {
            throw new BridgePairingException("analyzer.bridgePairing.error.invalidRemote");
        }
        if (label.isBlank() || label.length() > 100 || address.length() > 512
                || !"https".equalsIgnoreCase(target.getScheme()) || target.getHost() == null
                || target.getUserInfo() != null || !target.getPath().isEmpty() || target.getQuery() != null
                || target.getFragment() != null || target.getPort() == 0 || target.getPort() > 65535) {
            throw new BridgePairingException("analyzer.bridgePairing.error.invalidRemote");
        }
        if (code == null || code.isBlank())
            throw new BridgePairingException("analyzer.bridgePairing.error.codeRequired");
        String pin = parseFingerprint(fingerprint);
        if (address.equalsIgnoreCase(bridgeUrl)
                || dao.findCurrent().filter(p -> pin.equals(p.getBridgeCertificateSha256())).isPresent()
                || remotes().stream().anyMatch(other -> !other.id().equals(id) && (label.equalsIgnoreCase(other.name())
                        || address.equalsIgnoreCase(other.url()) || pin.equals(other.fingerprint())))) {
            throw new BridgePairingException("analyzer.bridgePairing.error.duplicateRemote");
        }
        AnalyzerBridgePairing row = id == null ? new AnalyzerBridgePairing() : requireRemote(id);
        BridgeTls.Identity client = id == null ? newIdentity() : readableIdentity(row).orElseGet(this::newIdentity);
        X509Certificate served = requestPairing(client, code.trim(), pin, address);
        store(row, client);
        row.setBridgeName(label);
        savePairing(row, served, address, pin, actor);
        if (id == null) {
            String inserted = dao.insert(row);
            if (row.getId() == null)
                row.setId(inserted);
        } else {
            dao.update(row);
        }
        pairedBridges.clear();
        LogEvent.logInfo(getClass().getSimpleName(), "pairRemote",
                "Paired remote Bridge " + row.getId() + " by user " + actor);
        return remote(row);
    }

    private void savePairing(AnalyzerBridgePairing row, X509Certificate served, String address, String fingerprint,
            String actor) {
        try {
            row.setBridgeCertificate(BridgeTls.pem(served));
        } catch (CertificateException e) {
            throw new BridgePairingException("analyzer.bridgePairing.error.invalidAnswer", e);
        }
        row.setBridgeUrl(address);
        row.setBridgeCertificateSha256(fingerprint);
        row.setPairedAt(Timestamp.from(Instant.now()));
        row.setPairedBy(actor);
    }

    private Status pairVerified(String code, String expected, String sysUserId) {
        if (!"https".equalsIgnoreCase(URI.create(bridgeUrl).getScheme())) {
            throw new BridgePairingException("analyzer.bridgePairing.error.notConfigured");
        }
        if (dao.findByFingerprint(expected).filter(p -> p.getBridgeName() != null).isPresent()) {
            throw new BridgePairingException("analyzer.bridgePairing.error.duplicateRemote");
        }
        AnalyzerBridgePairing record = identity();
        Optional<BridgeTls.Identity> readable = readableIdentity(record);
        BridgeTls.Identity client = readable.isPresent() ? readable.get() : newIdentity();
        X509Certificate served = requestPairing(client, code, expected, bridgeUrl);
        if (readable.isEmpty()) {
            store(record, client);
            LogEvent.logWarn(getClass().getSimpleName(), "pair",
                    "Replaced the Analyzer Bridge client key this installation could not read with a new one.");
        }
        savePairing(record, served, bridgeUrl, expected, sysUserId);
        dao.update(record);
        pairedBridges.clear();
        LogEvent.logInfo(getClass().getSimpleName(), "pair",
                "Paired with the Analyzer Bridge at " + bridgeUrl + ", certificate " + expected);
        return getStatus();
    }

    private String expectedFingerprint(String entered) {
        if (!certificateFile.isEmpty()) {
            try {
                return BridgeTls.sha256(BridgeTls.certificate(Files.readString(Path.of(certificateFile))));
            } catch (IOException | CertificateException e) {
                throw new BridgePairingException("analyzer.bridgePairing.error.bundledCertificate", e);
            }
        }
        return parseFingerprint(entered);
    }

    private static String parseFingerprint(String entered) {
        String value = entered == null ? "" : entered.trim();
        if (!value.matches("(?i)([0-9a-f]{64}|([0-9a-f]{2}:){31}[0-9a-f]{2})")) {
            throw new BridgePairingException("analyzer.bridgePairing.error.fingerprintRequired");
        }
        return value.replace(":", "").toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public Optional<PairedBridge> getPairedBridge() {
        return credentials(dao.findCurrent().filter(r -> r.getBridgeCertificateSha256() != null));
    }

    private Optional<PairedBridge> credentials(Optional<AnalyzerBridgePairing> record) {
        if (record.isEmpty()) {
            return Optional.empty();
        }
        String fingerprint = record.get().getBridgeCertificateSha256();
        PairedBridge cached = pairedBridges.get(fingerprint);
        if (cached != null) {
            return Optional.of(cached);
        }
        try {
            SSLContext context = BridgeTls.context(clientIdentity(record.get()),
                    new BridgeTls.PinnedServerTrustManager(fingerprint));
            cached = new PairedBridge(fingerprint, context);
            pairedBridges.put(fingerprint, cached);
            return Optional.of(cached);
        } catch (GeneralSecurityException e) {
            if (!fingerprint.equals(unreadablePairingLogged)) {
                unreadablePairingLogged = fingerprint;
                LogEvent.logError(getClass().getSimpleName(), "getPairedBridge",
                        "The stored Analyzer Bridge pairing cannot be read (" + e.getMessage()
                                + "); OpenELIS answers as not paired. A key stored before this installation's"
                                + " encryption key is recovered by the encrypted secrets upgrade"
                                + " (docs/upgrades/installation-encryption.md); otherwise set a new pairing code"
                                + " on the Bridge and pair on the Analyzers page to replace the key.");
            }
            return Optional.empty();
        }
    }

    @Override
    public boolean isPairedBridge(X509Certificate certificate) {
        if (certificate == null) {
            return false;
        }
        String pinned = dao.findCurrent().map(AnalyzerBridgePairing::getBridgeCertificateSha256).orElse(null);
        try {
            String fingerprint = BridgeTls.sha256(certificate);
            return fingerprint.equalsIgnoreCase(pinned) || dao.findByFingerprint(fingerprint).isPresent();
        } catch (CertificateException e) {
            return false;
        }
    }

    @Override
    @Scheduled(initialDelay = 5_000, fixedDelay = 30_000)
    public synchronized void pairWithConfiguredCode() {
        if (certificateFile.isEmpty() || configuredCode.isEmpty() || configuredCodeRefused
                || !"https".equalsIgnoreCase(URI.create(bridgeUrl).getScheme())) {
            return;
        }
        Optional<AnalyzerBridgePairing> pinned = dao.findCurrent().filter(r -> r.getBridgeCertificateSha256() != null);
        if (pinned.isPresent()) {
            Optional<PinCheck> check = checkPin(pinned.get(), bridgeUrl);
            if (check.orElse(null) != PinCheck.BRIDGE_UNPAIRED) {
                return;
            }
        }
        try {
            String expected = expectedFingerprint(null);
            if (pinned.isPresent() && !expected.equalsIgnoreCase(pinned.get().getBridgeCertificateSha256())) {
                return;
            }
            pairVerified(configuredCode, expected, null);
        } catch (BridgePairingException e) {
            if (REFUSALS.contains(e.getMessage())) {
                configuredCodeRefused = true;
                LogEvent.logError(getClass().getSimpleName(), "pairWithConfiguredCode",
                        "The Analyzer Bridge at " + bridgeUrl + " refused the configured pairing code ("
                                + e.getMessage()
                                + "); it is not tried again. Enter the Bridge's code on the Analyzers page.");
                return;
            }
            LogEvent.logWarn(getClass().getSimpleName(), "pairWithConfiguredCode",
                    "Could not pair with the Analyzer Bridge at " + bridgeUrl + " yet: " + e.getMessage());
        }
    }

    /**
     * Asks the Bridge at the configured address for its pairing state using its
     * saved certificate pin. {@code UNREACHABLE} when nothing answers at the
     * address in time (refused, unknown host, or no answer before the timeout),
     * empty when the answer cannot be read.
     */
    private Optional<PinCheck> checkPin(AnalyzerBridgePairing record, String bridgeUrl) {
        if (!"https".equalsIgnoreCase(URI.create(bridgeUrl).getScheme())) {
            return Optional.empty();
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(PIN_CHECK_TIMEOUT)
                    .sslContext(BridgeTls.context(clientIdentity(record),
                            new BridgeTls.PinnedServerTrustManager(record.getBridgeCertificateSha256())))
                    .build();
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create(bridgeUrl + "/pairing")).timeout(PIN_CHECK_TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Optional.empty();
            }
            JsonNode answer = JSON.readTree(response.body());
            JsonNode paired = answer == null ? null : answer.get("paired");
            if (paired == null || !paired.isBoolean()) {
                return Optional.empty();
            }
            return Optional.of(paired.booleanValue() ? PinCheck.MATCHES : PinCheck.BRIDGE_UNPAIRED);
        } catch (SSLHandshakeException e) {
            return BridgeTls.PinMismatch.caused(e) ? Optional.of(PinCheck.OTHER_CERTIFICATE) : Optional.empty();
        } catch (ConnectException | HttpTimeoutException | UnresolvedAddressException e) {
            return Optional.of(PinCheck.UNREACHABLE);
        } catch (GeneralSecurityException | IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private X509Certificate requestPairing(BridgeTls.Identity identity, String code, String expected,
            String bridgeUrl) {
        HttpResponse<String> response;
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
                    .sslContext(BridgeTls.context(identity, new BridgeTls.PinnedServerTrustManager(expected))).build();
            Map<String, String> body = new LinkedHashMap<>();
            body.put("code", code);
            servedCertificateFingerprint().ifPresent(fingerprint -> body.put("serverCertificateSha256", fingerprint));
            response = client.send(
                    HttpRequest.newBuilder(URI.create(bridgeUrl + "/pairing")).timeout(TIMEOUT)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (GeneralSecurityException e) {
            throw new BridgePairingException("analyzer.bridgePairing.error.identity", e);
        } catch (SSLHandshakeException e) {
            throw new BridgePairingException(
                    BridgeTls.PinMismatch.caused(e) ? "analyzer.bridgePairing.error.certificateMismatch"
                            : "analyzer.bridgePairing.error.unreachable",
                    e);
        } catch (IOException e) {
            throw new BridgePairingException("analyzer.bridgePairing.error.unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BridgePairingException("analyzer.bridgePairing.error.unreachable", e);
        }
        switch (response.statusCode()) {
        case 200:
            try {
                JsonNode answer = JSON.readTree(response.body());
                if (answer == null || !expected.equalsIgnoreCase(answer.path("bridgeCertificateSha256").asText())) {
                    throw new BridgePairingException("analyzer.bridgePairing.error.certificateMismatch");
                }
                return (X509Certificate) response.sslSession().orElseThrow().getPeerCertificates()[0];
            } catch (IOException e) {
                throw new BridgePairingException("analyzer.bridgePairing.error.invalidAnswer", e);
            }
        case 403:
            throw new BridgePairingException("analyzer.bridgePairing.error.wrongCode");
        case 409:
            throw new BridgePairingException("analyzer.bridgePairing.error.closed");
        default:
            throw new BridgePairingException("analyzer.bridgePairing.error.refused");
        }
    }

    /** The pairing record with OpenELIS's client identity, created on first use. */
    private AnalyzerBridgePairing identity() {
        Optional<AnalyzerBridgePairing> existing = dao.findCurrent();
        if (existing.isPresent()) {
            return existing.get();
        }
        AnalyzerBridgePairing record = new AnalyzerBridgePairing();
        store(record, newIdentity());
        dao.insert(record);
        return record;
    }

    private BridgeTls.Identity newIdentity() {
        try {
            return BridgeTls.generateIdentity();
        } catch (GeneralSecurityException e) {
            throw new BridgePairingException("analyzer.bridgePairing.error.identity", e);
        }
    }

    private void store(AnalyzerBridgePairing record, BridgeTls.Identity identity) {
        try {
            record.setClientPrivateKey(
                    encryptor.encrypt(Base64.getEncoder().encodeToString(identity.privateKey().getEncoded())));
            record.setClientCertificate(BridgeTls.pem(identity.certificate()));
        } catch (GeneralSecurityException e) {
            throw new BridgePairingException("analyzer.bridgePairing.error.identity", e);
        }
    }

    /**
     * The client identity of a pairing record. A key this installation cannot
     * decrypt (stored under another key) is a security failure like any other, so
     * callers handle it as one rather than letting it escape as a 500.
     */
    private BridgeTls.Identity clientIdentity(AnalyzerBridgePairing record) throws GeneralSecurityException {
        byte[] privateKey;
        try {
            privateKey = Base64.getDecoder().decode(encryptor.decrypt(record.getClientPrivateKey()));
        } catch (EncryptionOperationNotPossibleException | IllegalArgumentException e) {
            throw new GeneralSecurityException("the client key cannot be decrypted with this installation's key", e);
        }
        return new BridgeTls.Identity(BridgeTls.privateKey(privateKey),
                BridgeTls.certificate(record.getClientCertificate()));
    }

    private Optional<BridgeTls.Identity> readableIdentity(AnalyzerBridgePairing record) {
        try {
            return Optional.of(clientIdentity(record));
        } catch (GeneralSecurityException e) {
            return Optional.empty();
        }
    }

    private String clientFingerprint(AnalyzerBridgePairing record) {
        try {
            return BridgeTls.sha256(BridgeTls.certificate(record.getClientCertificate()));
        } catch (CertificateException e) {
            return null;
        }
    }

    /**
     * The certificate OpenELIS serves HTTPS with, which the Bridge pins for its
     * calls to OpenELIS. Without it the Bridge accepts only what its own trust
     * store validates.
     */
    private Optional<String> servedCertificateFingerprint() {
        if (serverKeyStore == null || serverKeyStore.isBlank()) {
            return Optional.empty();
        }
        try {
            char[] credential = serverKeyStoreCredential == null ? new char[0] : serverKeyStoreCredential.toCharArray();
            KeyStore keyStore = KeystoreUtil.readKeyStoreFile(new DefaultResourceLoader().getResource(serverKeyStore),
                    credential);
            return Optional
                    .of(BridgeTls.sha256((X509Certificate) KeystoreUtil.getCertFromKeyStore(keyStore, credential)));
        } catch (Exception e) {
            LogEvent.logWarn(getClass().getSimpleName(), "servedCertificateFingerprint",
                    "Cannot read the HTTPS certificate from " + serverKeyStore + ": " + e.getMessage());
            return Optional.empty();
        }
    }
}
