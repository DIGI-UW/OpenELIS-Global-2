package org.openelisglobal.analyzer.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.PersistenceException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Set;
import org.openelisglobal.analyzer.dao.AnalyzerMappingDAO;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.audittrail.dao.AuditTrailService;
import org.openelisglobal.common.action.IActionConstants;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyzerLifecycleServiceImpl implements AnalyzerLifecycleService {

    private final AnalyzerService analyzerService;
    private final AnalyzerMappingDAO mappingDAO;
    private final AnalyzerResultsService analyzerResultsService;
    private final AnalyzerActivationRecordService activationRecordService;
    private final AuditTrailService auditTrailService;
    private final BridgeAnalyzerConnectionClient bridgeClient;
    private final BridgeProfileCatalogService profileCatalogService;
    private final InstrumentRegisterService instrumentRegisterService;
    private final InstrumentServiceStatusService serviceStatusService;
    private final AnalyzerMethodLinkService methodLinkService;

    public AnalyzerLifecycleServiceImpl(AnalyzerService analyzerService, AnalyzerMappingDAO mappingDAO,
            AnalyzerResultsService analyzerResultsService, AnalyzerActivationRecordService activationRecordService,
            AuditTrailService auditTrailService, BridgeAnalyzerConnectionClient bridgeClient,
            BridgeProfileCatalogService profileCatalogService, InstrumentRegisterService instrumentRegisterService,
            InstrumentServiceStatusService serviceStatusService, AnalyzerMethodLinkService methodLinkService) {
        this.analyzerService = analyzerService;
        this.mappingDAO = mappingDAO;
        this.analyzerResultsService = analyzerResultsService;
        this.activationRecordService = activationRecordService;
        this.auditTrailService = auditTrailService;
        this.bridgeClient = bridgeClient;
        this.profileCatalogService = profileCatalogService;
        this.instrumentRegisterService = instrumentRegisterService;
        this.serviceStatusService = serviceStatusService;
        this.methodLinkService = methodLinkService;
    }

    @Override
    @Transactional
    public void retire(String analyzerId, String actor) {
        Analyzer analyzer = find(analyzerId);
        if (analyzer.getStatus() == Analyzer.AnalyzerStatus.ACTIVE
                || analyzer.getStatus() == Analyzer.AnalyzerStatus.VALIDATION || analyzer.isActive()) {
            throw new AnalyzerRequestException("analyzer.lifecycle.error.running",
                    "Deactivate the analyzer before retiring it");
        }
        requireStoppedReception(analyzer);
        save(analyzer, Analyzer.AnalyzerStatus.RETIRED, actor);
        serviceStatusService.refresh(Set.of(analyzer.getId()), LocalDate.now(), actor, "Retired");
    }

    @Override
    @Transactional
    public void restore(String analyzerId, String actor) {
        Analyzer analyzer = find(analyzerId);
        if (analyzer.getStatus() != Analyzer.AnalyzerStatus.RETIRED) {
            throw new AnalyzerRequestException("analyzer.lifecycle.error.notRetired", "The analyzer is not retired");
        }
        instrumentRegisterService.requireFreeInRegister(analyzer.getId(), analyzer.getName(),
                analyzer.getSerialNumber(), analyzer.getKindId());
        save(analyzer, Analyzer.AnalyzerStatus.INACTIVE, actor);
        serviceStatusService.refresh(Set.of(analyzer.getId()), LocalDate.now(), actor, "Restored");
        // An administrator may have removed its links while it was retired.
        methodLinkService.sync(analyzer.getId(), actor);
    }

    @Override
    @Transactional
    public void delete(String analyzerId, String actor) {
        Analyzer analyzer = find(analyzerId);
        if (!analyzer.isSendsResults()) {
            throw new AnalyzerRequestException("analyzer.instrument.error.neverDeleted",
                    "An instrument that does not send results is retired, never deleted");
        }
        if (analyzer.getLastActivatedDate() != null
                || !analyzerResultsService.getResultsbyAnalyzer(analyzer.getId()).isEmpty()
                || !activationRecordService.findByAnalyzerId(analyzer.getId()).isEmpty()) {
            throw inUse();
        }
        // The rows go by SQL, so the deletion is recorded here, as the audited services
        // record theirs.
        requireStoppedReception(analyzer);
        auditTrailService.saveHistory(null, analyzer, actor, IActionConstants.AUDIT_TRAIL_DELETE, "analyzer");
        methodLinkService.release(analyzer.getId(), actor);
        try {
            mappingDAO.deleteAnalyzerWithItsMappings(analyzer.getId());
        } catch (PersistenceException | DataIntegrityViolationException referenced) {
            throw inUse();
        }
    }

    private static AnalyzerRequestException inUse() {
        return new AnalyzerRequestException("analyzer.lifecycle.error.inUse",
                "The analyzer has results or history; retire it instead");
    }

    /**
     * A failed local save or compensation can leave Bridge reception running, so
     * retirement and deletion wait for the Bridge to confirm a stop. A connection
     * the Bridge no longer holds (see {@link BridgeConnectionLoss}) receives
     * nothing; any other failed read is passed on, so the caller says why.
     */
    private void requireStoppedReception(Analyzer analyzer) {
        if (analyzer.getBridgeConnectionId() == null || analyzer.getBridgeConnectionId().isBlank()) {
            return;
        }
        String bridgeId = analyzer.getBridgeId();
        ObjectNode connection;
        try {
            connection = (bridgeId == null ? bridgeClient : bridgeClient.remote(bridgeId))
                    .getConnection(analyzer.getBridgeConnectionId());
        } catch (BridgeAnalyzerConnectionException failure) {
            if (BridgeConnectionLoss.confirmed(failure, profileCatalogService, bridgeId)) {
                return;
            }
            throw failure;
        }
        if (connection == null || !"INACTIVE".equals(connection.path("actualRuntimeState").asText())) {
            throw new AnalyzerRequestException("analyzer.lifecycle.error.running",
                    "Deactivate the analyzer before retiring it");
        }
    }

    private void save(Analyzer persisted, Analyzer.AnalyzerStatus status, String actor) {
        // The audited service compares the update with the managed object, so the
        // change goes on a copy.
        Analyzer update = new Analyzer();
        BeanUtils.copyProperties(persisted, update);
        update.setTestUnitIds(new ArrayList<>(persisted.getTestUnitIds()));
        update.setStatus(status);
        update.setActive(false);
        update.setSysUserId(actor);
        analyzerService.update(update);
    }

    /**
     * The analyzer, locked the way activation locks it, so a retirement and an
     * activation of one analyzer run one after the other.
     */
    private Analyzer find(String analyzerId) {
        if (analyzerId == null || analyzerId.isBlank()) {
            throw new IllegalArgumentException("Analyzer ID is required");
        }
        String id = analyzerId.trim();
        analyzerService.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException("Analyzer not found: " + analyzerId));
        return analyzerService.getWithMapping(id)
                .orElseThrow(() -> new IllegalArgumentException("Analyzer not found: " + analyzerId));
    }
}
