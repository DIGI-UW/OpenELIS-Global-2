package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import org.openelisglobal.esig.service.ElectronicSignatureService;
import org.openelisglobal.esig.valueholder.SignatureMeaning;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroCriticalCommunicationDAO;
import org.openelisglobal.microbiology.form.MicroCaseReadinessForm;
import org.openelisglobal.microbiology.form.MicroReportReleaseRequestForm;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivity;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivityType;
import org.openelisglobal.microbiology.valueholder.MicroCaseFinalReleaseState;
import org.openelisglobal.microbiology.valueholder.MicroCaseStage;
import org.openelisglobal.microbiology.valueholder.MicroCriticalCommunication;
import org.openelisglobal.microbiology.valueholder.MicroCriticalCommunicationStatus;
import org.openelisglobal.microbiology.valueholder.MicroReportVersion;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroReportReleaseServiceImpl implements MicroReportReleaseService {
    private static final ObjectMapper JSON = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseAuthorizationService authorization;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationService organizations;
    @org.springframework.beans.factory.annotation.Autowired
    private ElectronicSignatureService electronicSignatures;
    private final MicroCaseDAO caseDAO;
    private final MicroCaseActivityDAO activityDAO;
    private final MicroCaseReadinessService readinessService;
    private final MicroCriticalCommunicationDAO communicationDAO;
    private final MicroReportProjectionService reportProjectionService;
    private final MicroReportVersionService reportVersionService;
    private final MicroCaseAmendmentService amendmentService;

    public MicroReportReleaseServiceImpl(MicroCaseDAO caseDAO, MicroCaseActivityDAO activityDAO,
            MicroCaseReadinessService readinessService, MicroCriticalCommunicationDAO communicationDAO,
            MicroReportProjectionService reportProjectionService, MicroReportVersionService reportVersionService,
            MicroCaseAmendmentService amendmentService) {
        this.caseDAO = caseDAO;
        this.activityDAO = activityDAO;
        this.readinessService = readinessService;
        this.communicationDAO = communicationDAO;
        this.reportProjectionService = reportProjectionService;
        this.reportVersionService = reportVersionService;
        this.amendmentService = amendmentService;
    }

    @Override
    @Transactional
    public MicroCase releasePreliminary(String caseId, String performedBy) {
        authorization.requireWrite(caseId, performedBy, org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        MicroCase microCase = getCase(caseId);
        if ("AMENDMENT_IN_PROGRESS".equals(microCase.getFinalReleaseState()))
            throw new MicroAmendmentConflictException("AMENDED_RELEASE_REQUIRED");
        if (MicroCaseFinalReleaseState.FINAL_RELEASED.name().equals(microCase.getFinalReleaseState())
                || MicroCaseStage.FINAL_RELEASED.name().equals(microCase.getStage())) {
            throw new IllegalStateException("Preliminary release is blocked: CASE_FINAL_RELEASED");
        }
        MicroReportProjectionResult projection = reportProjectionService.releasePreliminary(caseId, performedBy);
        microCase.setFinalReleaseState(MicroCaseFinalReleaseState.PRELIMINARY_RELEASED.name());
        // Partial reporting does not change the current laboratory work stage.
        MicroCase updated = caseDAO.update(microCase);
        reportVersionService.recordPreliminary(caseId, projection, performedBy);
        recordActivity(caseId, MicroCaseActivityType.PRELIMINARY_REPORT_RELEASED, performedBy,
                projection.isMappingConfigured() ? "Partial report released and projected"
                        : "Partial report released; standard report mapping is not configured");
        return updated;
    }

    @Override
    @Transactional
    public MicroCase releaseFinal(String caseId, String performedBy) {
        return releaseFinal(caseId, performedBy, java.util.List.of(), java.util.List.of(), java.util.List.of());
    }

    @Override
    @Transactional
    public MicroCase releaseFinal(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed) {
        return releaseFinal(caseId, performedBy, confirmedIncomingIds, confirmedNewerReadingIds, astNotPerformed, null);
    }

    @Override
    @Transactional
    public MicroCase releaseFinal(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed, Long signatureId) {
        var current = authorization.requireWrite(caseId, performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        signatureId = requireReleaseSignature(current, signatureId, performedBy);
        if ("AMENDMENT_IN_PROGRESS".equals(current.getFinalReleaseState()))
            throw new MicroAmendmentConflictException("AMENDED_RELEASE_REQUIRED");
        MicroCaseReadinessForm readiness = recordAstNotPerformed(caseId, readinessService.getReadiness(caseId),
                astNotPerformed, performedBy);
        if (confirmedIncomingIds == null || !confirmedIncomingIds.containsAll(readiness.pendingIncomingIds))
            throw new IllegalArgumentException("MICROBIOLOGY_INCOMING_CONFIRM_RELEASE");
        if (confirmedNewerReadingIds == null
                || !confirmedNewerReadingIds.containsAll(readiness.astNewerAttemptReadingIds))
            throw new IllegalArgumentException("MICROBIOLOGY_AST_NEWER_ATTEMPT_CONFIRM_RELEASE");
        if (!readiness.finalReleaseReady) {
            throw new MicroReleaseBlockedException("Final release is blocked: " + String.join(", ", readiness.blockers),
                    readiness.blockers);
        }
        if (hasOpenCriticalFollowUp(caseId)) {
            throw new MicroReleaseBlockedException("Final release is blocked: CRITICAL_FOLLOW_UP_REQUIRED",
                    java.util.List.of("CRITICAL_FOLLOW_UP_REQUIRED"));
        }
        MicroReportProjectionResult projection = reportProjectionService.releaseFinal(caseId, performedBy);
        MicroCase microCase = getCase(caseId);
        microCase.setStage(MicroCaseStage.FINAL_RELEASED.name());
        microCase.setFinalReleaseState(MicroCaseFinalReleaseState.FINAL_RELEASED.name());
        microCase.setClosedAt(MicroCaseServiceImpl.now());
        microCase.setClosedBy(performedBy);
        MicroCase updated = caseDAO.update(microCase);
        reportVersionService.recordInitialFinal(caseId, projection, performedBy);
        recordActivity(caseId, MicroCaseActivityType.FINAL_REPORT_RELEASED, performedBy, "Final report released",
                signatureId == null ? null : "{\"signatureId\":" + signatureId + "}");
        return updated;
    }

    @Override
    @Transactional
    public MicroCase releaseAmended(String caseId, String performedBy) {
        return releaseAmended(caseId, performedBy, java.util.List.of(), java.util.List.of(), java.util.List.of());
    }

    @Override
    @Transactional
    public MicroCase releaseAmended(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed) {
        return releaseAmended(caseId, performedBy, confirmedIncomingIds, confirmedNewerReadingIds, astNotPerformed,
                null);
    }

    @Override
    @Transactional
    public MicroCase releaseAmended(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed, Long signatureId) {
        var current = authorization.requireWrite(caseId, performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        signatureId = requireReleaseSignature(current, signatureId, performedBy);
        MicroCaseReadinessForm readiness = recordAstNotPerformed(caseId, readinessService.getReadiness(caseId),
                astNotPerformed, performedBy);
        if (confirmedIncomingIds == null || !confirmedIncomingIds.containsAll(readiness.pendingIncomingIds))
            throw new IllegalArgumentException("MICROBIOLOGY_INCOMING_CONFIRM_RELEASE");
        if (confirmedNewerReadingIds == null
                || !confirmedNewerReadingIds.containsAll(readiness.astNewerAttemptReadingIds))
            throw new IllegalArgumentException("MICROBIOLOGY_AST_NEWER_ATTEMPT_CONFIRM_RELEASE");
        if (!readiness.finalReleaseReady) {
            throw new MicroReleaseBlockedException(
                    "Amended release is blocked: " + String.join(", ", readiness.blockers), readiness.blockers);
        }
        if (hasOpenCriticalFollowUp(caseId)) {
            throw new MicroReleaseBlockedException("Amended release is blocked: CRITICAL_FOLLOW_UP_REQUIRED",
                    java.util.List.of("CRITICAL_FOLLOW_UP_REQUIRED"));
        }
        MicroReportProjectionResult projection = reportProjectionService.releaseAmended(caseId, performedBy);
        amendmentService.completeAmendment(caseId, projection, performedBy, signatureId);
        return getCase(caseId);
    }

    private Long requireReleaseSignature(MicroCase microCase, Long signatureId, String performedBy) {
        if (!electronicSignatures.isEsigEnabled())
            return null;
        if (signatureId == null)
            throw new IllegalArgumentException("MICROBIOLOGY_RELEASE_SIGNATURE_REQUIRED");
        var signature = electronicSignatures.getMatch("id", signatureId).orElse(null);
        var oldest = Timestamp.from(Instant.now().minus(ElectronicSignatureService.SIGNING_GRANT_LIFETIME));
        var lastRelease = reportVersionService.getVersions(microCase.getId()).stream()
                .map(MicroReportVersion::getReleasedAt).filter(Objects::nonNull).max(Comparator.naturalOrder())
                .orElse(null);
        if (signature == null || !String.valueOf(signature.getSignerId()).equals(performedBy)
                || signature.getSignatureMeaning() != SignatureMeaning.VALIDATED_AND_RELEASED
                || !"REPORT".equals(signature.getRecordType()) || microCase.getSampleItemId() == null
                || !Long.valueOf(microCase.getSampleItemId()).equals(signature.getRecordId())
                || signature.getSignedAt().before(oldest)
                || lastRelease != null && !signature.getSignedAt().after(lastRelease))
            throw new IllegalArgumentException("MICROBIOLOGY_RELEASE_SIGNATURE_INVALID");
        return signatureId;
    }

    private MicroCase getCase(String caseId) {
        MicroCaseServiceImpl.requireText(caseId, "caseId");
        return caseDAO.get(caseId).orElseThrow(() -> new IllegalArgumentException("Case not found"));
    }

    private void recordActivity(String caseId, MicroCaseActivityType activityType, String performedBy, String note) {
        recordActivity(caseId, activityType, performedBy, note, null);
    }

    private void recordActivity(String caseId, MicroCaseActivityType activityType, String performedBy, String note,
            String structuredData) {
        MicroCaseActivity activity = new MicroCaseActivity();
        activity.setCaseId(caseId);
        activity.setActivityType(activityType.name());
        activity.setOccurredAt(MicroCaseServiceImpl.now());
        activity.setPerformedBy(performedBy);
        activity.setNote(note);
        activity.setStructuredData(structuredData);
        activityDAO.insert(activity);
    }

    private MicroCaseReadinessForm recordAstNotPerformed(String caseId, MicroCaseReadinessForm readiness,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> reasons, String performedBy) {
        if (reasons == null || reasons.isEmpty())
            return readiness;
        var missing = new java.util.ArrayList<>(
                readiness.astMissingIsolates.stream().map(MicroCaseReadinessForm.MissingIsolate::id).toList());
        var tested = readiness.astMissingIsolates.stream().filter(MicroCaseReadinessForm.MissingIsolate::tested)
                .map(MicroCaseReadinessForm.MissingIsolate::id).toList();
        var amendment = amendmentService.getOpenAmendment(caseId);
        var labs = organizations.getOrganizationsByTypeName("organizationName", "referralLab").stream()
                .filter(o -> "Y".equals(o.getIsActive())).toList();
        for (var entry : reasons) {
            String note = entry.note() == null ? "" : entry.note().trim();
            var lab = labs.stream().filter(o -> o.getId().equals(entry.organizationId())).findFirst();
            String statement = switch (entry.reason() == null ? "" : entry.reason()) {
            case "NOT_REQUESTED", "NOT_INDICATED", "REFERRED" ->
                MessageUtil.getMessage("microbiology.astNotPerformed." + entry.reason());
            case "NO_REPORTABLE_RESULT" -> tested.contains(entry.isolateId())
                    ? MessageUtil.getMessage("microbiology.astNotPerformed.NO_REPORTABLE_RESULT")
                    : null;
            case "REFERENCE_LAB" -> lab.map(
                    o -> MessageUtil.getMessage("microbiology.astNotPerformed.REFERENCE_LAB", o.getOrganizationName()))
                    .orElse(null);
            case "OTHER" -> note.isEmpty() || note.length() > 4000 ? null
                    : MessageUtil.getMessage("microbiology.astNotPerformed.OTHER", note);
            default -> null;
            };
            if (statement == null || !missing.remove(entry.isolateId()))
                throw new IllegalArgumentException("MICROBIOLOGY_AST_NOT_PERFORMED_INVALID");
            com.fasterxml.jackson.databind.node.ObjectNode data = JSON
                    .valueToTree(new MicroReportReleaseRequestForm.AstNotPerformed(entry.isolateId(), entry.reason(),
                            "REFERENCE_LAB".equals(entry.reason()) ? entry.organizationId() : null,
                            "OTHER".equals(entry.reason()) ? note : null));
            data.put("amendmentId", amendment == null ? null : amendment.getId());
            MicroCaseActivity activity = new MicroCaseActivity();
            activity.setCaseId(caseId);
            activity.setActivityType(MicroCaseActivityType.AST_NOT_PERFORMED_RECORDED.name());
            activity.setOccurredAt(MicroCaseServiceImpl.now());
            activity.setPerformedBy(performedBy);
            activity.setNote(statement);
            activity.setStructuredData(data.toString());
            activityDAO.insert(activity);
        }
        if (missing.isEmpty() && readiness.releasableWithReason)
            readiness.finalReleaseReady = true;
        return readiness;
    }

    private boolean hasOpenCriticalFollowUp(String caseId) {
        for (MicroCriticalCommunication communication : communicationDAO.getByCaseId(caseId)) {
            if (Boolean.TRUE.equals(communication.getFollowUpNeeded()) && !MicroCriticalCommunicationStatus.CLOSED
                    .name().equals(communication.getAcknowledgementStatus())) {
                return true;
            }
        }
        return false;
    }
}
