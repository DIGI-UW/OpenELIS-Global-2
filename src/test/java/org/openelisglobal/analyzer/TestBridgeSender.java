package org.openelisglobal.analyzer;

import org.openelisglobal.analyzer.dao.AnalyzerBridgePairingDAO;
import org.openelisglobal.analyzer.valueholder.AnalyzerBridgePairing;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Register a synthetic sender for deliveries that exercise the real ownership
 * check.
 */
public final class TestBridgeSender implements AutoCloseable {
    private final AnalyzerBridgePairingDAO dao;
    private final TransactionTemplate transaction;
    private final AnalyzerBridgePairing row = new AnalyzerBridgePairing();

    public TestBridgeSender(AnalyzerBridgePairingDAO dao, PlatformTransactionManager manager) {
        transaction = new TransactionTemplate(manager);
        this.dao = dao;
        if (dao.findCurrent().isPresent())
            throw new IllegalStateException("Test requires a clean pairing table");
        row.setClientPrivateKey("test-only");
        row.setClientCertificate("test-only");
        row.setBridgeCertificateSha256("ef".repeat(32));
        dao.insert(row);
    }

    public String pin() {
        return row.getBridgeCertificateSha256();
    }

    @Override
    public void close() {
        transaction.executeWithoutResult(status -> dao.findByFingerprint(pin()).ifPresent(dao::delete));
    }
}
