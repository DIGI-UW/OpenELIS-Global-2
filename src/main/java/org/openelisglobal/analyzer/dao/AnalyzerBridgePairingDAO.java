package org.openelisglobal.analyzer.dao;

import java.util.Optional;
import org.openelisglobal.analyzer.valueholder.AnalyzerBridgePairing;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerBridgePairingDAO extends BaseDAO<AnalyzerBridgePairing, String> {

    /** The deployment-configured pairing, if OpenELIS has created its identity. */
    Optional<AnalyzerBridgePairing> findCurrent();

    java.util.List<AnalyzerBridgePairing> findRemotes();

    Optional<AnalyzerBridgePairing> findRemote(String id);

    Optional<AnalyzerBridgePairing> findByFingerprint(String fingerprint);
}
