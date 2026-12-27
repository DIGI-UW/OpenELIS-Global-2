package org.openelisglobal.analyzer.dao;

import java.util.Optional;
import org.hibernate.Session;
import org.openelisglobal.analyzer.valueholder.AnalyzerBridgePairing;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerBridgePairingDAOImpl extends BaseDAOImpl<AnalyzerBridgePairing, String>
        implements AnalyzerBridgePairingDAO {

    @Override
    @Transactional(readOnly = true)
    public java.util.List<AnalyzerBridgePairing> findRemotes() {
        return entityManager
                .createQuery("FROM AnalyzerBridgePairing p WHERE p.bridgeName IS NOT NULL ORDER BY p.bridgeName",
                        AnalyzerBridgePairing.class)
                .getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnalyzerBridgePairing> findRemote(String id) {
        return entityManager.createQuery("FROM AnalyzerBridgePairing p WHERE p.bridgeName IS NOT NULL AND p.id = :id",
                AnalyzerBridgePairing.class).setParameter("id", id).getResultList().stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnalyzerBridgePairing> findByFingerprint(String fingerprint) {
        return entityManager
                .createQuery("FROM AnalyzerBridgePairing p WHERE p.bridgeCertificateSha256 = :pin",
                        AnalyzerBridgePairing.class)
                .setParameter("pin", fingerprint).getResultList().stream().findFirst();
    }

    public AnalyzerBridgePairingDAOImpl() {
        super(AnalyzerBridgePairing.class);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnalyzerBridgePairing> findCurrent() {
        return entityManager.unwrap(Session.class)
                .createQuery("FROM AnalyzerBridgePairing p WHERE p.bridgeName IS NULL ORDER BY p.id",
                        AnalyzerBridgePairing.class)
                .setMaxResults(1).getResultList().stream().findFirst();
    }
}
