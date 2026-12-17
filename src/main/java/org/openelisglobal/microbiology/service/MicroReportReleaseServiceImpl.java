package org.openelisglobal.microbiology.service;

import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroCriticalCommunicationDAO;
import org.openelisglobal.microbiology.form.MicroCaseReadinessForm;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivity;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivityType;
import org.openelisglobal.microbiology.valueholder.MicroCaseFinalReleaseState;
import org.openelisglobal.microbiology.valueholder.MicroCaseStage;
import org.openelisglobal.microbiology.valueholder.MicroCriticalCommunication;
import org.openelisglobal.microbiology.valueholder.MicroCriticalCommunicationStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroReportReleaseServiceImpl implements MicroReportReleaseService {

    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseAuthorizationService authorization;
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
        return releaseFinal(caseId, performedBy, java.util.List.of(), java.util.List.of());
    }

    @Override
    @Transactional
    public MicroCase releaseFinal(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds) {
        var current = authorization.requireWrite(caseId, performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        if ("AMENDMENT_IN_PROGRESS".equals(current.getFinalReleaseState()))
            throw new MicroAmendmentConflictException("AMENDED_RELEASE_REQUIRED");
        MicroCaseReadinessForm readiness = readinessService.getReadiness(caseId);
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
        recordActivity(caseId, MicroCaseActivityType.FINAL_REPORT_RELEASED, performedBy, "Final report released");
        return updated;
    }

    @Override
    @Transactional
    public MicroCase releaseAmended(String caseId, String performedBy) {
        return releaseAmended(caseId, performedBy, java.util.List.of(), java.util.List.of());
    }

    @Override
    @Transactional
    public MicroCase releaseAmended(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds) {
        authorization.requireWrite(caseId, performedBy, org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        MicroCaseReadinessForm readiness = readinessService.getReadiness(caseId);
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
        amendmentService.completeAmendment(caseId, projection, performedBy);
        return getCase(caseId);
    }

    private MicroCase getCase(String caseId) {
        MicroCaseServiceImpl.requireText(caseId, "caseId");
        return caseDAO.get(caseId).orElseThrow(() -> new IllegalArgumentException("Case not found"));
    }

    private void recordActivity(String caseId, MicroCaseActivityType activityType, String performedBy, String note) {
        MicroCaseActivity activity = new MicroCaseActivity();
        activity.setCaseId(caseId);
        activity.setActivityType(activityType.name());
        activity.setOccurredAt(MicroCaseServiceImpl.now());
        activity.setPerformedBy(performedBy);
        activity.setNote(note);
        activityDAO.insert(activity);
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
