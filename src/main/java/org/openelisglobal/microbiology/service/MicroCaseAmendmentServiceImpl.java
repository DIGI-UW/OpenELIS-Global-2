package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseAmendmentDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivity;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivityType;
import org.openelisglobal.microbiology.valueholder.MicroCaseAmendment;
import org.openelisglobal.microbiology.valueholder.MicroCaseAmendmentStatus;
import org.openelisglobal.microbiology.valueholder.MicroCaseFinalReleaseState;
import org.openelisglobal.microbiology.valueholder.MicroCaseStage;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroCaseAmendmentServiceImpl implements MicroCaseAmendmentService {
    private static final ObjectMapper JSON = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Autowired
    private MicroPatientReportService patientReports;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroAstReportChoiceService choices;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroReportVersionDAO versions;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO analyses;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroAstPanelAssignmentService panelAssignments;
    private final MicroCaseDAO caseDAO;
    private final MicroCaseAmendmentDAO amendmentDAO;
    private final MicroCaseActivityDAO activityDAO;
    private final MicroReportVersionService reportVersionService;
    private final MicroAstRunDAO astRunDAO;
    private final MicroIsolateDAO isolateDAO;
    private final MicroIdentificationHistoryService identificationHistoryService;

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.systemuser.service.SystemUserService systemUsers;

    @Override
    public String userDisplay(String userId) {
        return MicrobiologyUserDisplayResolver.resolve(systemUsers, userId, new java.util.HashMap<>());
    }

    public MicroCaseAmendmentServiceImpl(MicroCaseDAO caseDAO, MicroCaseAmendmentDAO amendmentDAO,
            MicroCaseActivityDAO activityDAO, MicroReportVersionService reportVersionService, MicroAstRunDAO astRunDAO,
            MicroIsolateDAO isolateDAO, MicroIdentificationHistoryService identificationHistoryService) {
        this.caseDAO = caseDAO;
        this.amendmentDAO = amendmentDAO;
        this.activityDAO = activityDAO;
        this.reportVersionService = reportVersionService;
        this.astRunDAO = astRunDAO;
        this.isolateDAO = isolateDAO;
        this.identificationHistoryService = identificationHistoryService;
    }

    @Override
    @Transactional
    public MicroCaseAmendment openAmendment(String caseId, String reason, String performedBy) {
        MicroCaseServiceImpl.requireText(caseId, "caseId");
        requireReason(reason);
        MicroCase microCase = getCase(caseId);
        if (amendmentDAO.getOpenByCaseId(caseId) != null) {
            throw new MicroAmendmentConflictException("AMENDMENT_ALREADY_OPEN");
        }
        if (!MicroCaseStage.FINAL_RELEASED.name().equals(microCase.getStage())
                || !MicroCaseFinalReleaseState.FINAL_RELEASED.name().equals(microCase.getFinalReleaseState())) {
            throw new MicroAmendmentConflictException("AMENDMENT_REQUIRES_FINAL_RELEASE");
        }

        reportVersionService.ensureFinalBaseline(microCase);
        Timestamp now = MicroCaseServiceImpl.now();
        MicroCaseAmendment amendment = new MicroCaseAmendment();
        amendment.setCaseId(caseId);
        amendment.setSequenceNumber(amendmentDAO.getNextSequence(caseId));
        amendment.setStatus(MicroCaseAmendmentStatus.OPEN.name());
        amendment.setReason(reason.trim());
        amendment.setOpenedAt(now);
        amendment.setOpenedBy(performedBy);
        amendmentDAO.insert(amendment);

        microCase.setStage(MicroCaseStage.AMENDED.name());
        microCase.setFinalReleaseState(MicroCaseFinalReleaseState.AMENDMENT_IN_PROGRESS.name());
        microCase.setClosedAt(null);
        microCase.setClosedBy(null);
        caseDAO.update(microCase);
        recordActivity(caseId, MicroCaseActivityType.AMENDMENT_OPENED, performedBy,
                "Amendment " + amendment.getSequenceNumber() + " opened", amendment.getId());
        return amendment;
    }

    @Override
    @Transactional
    public MicroCaseAmendment completeAmendment(String caseId, MicroReportProjectionResult projection,
            String performedBy, Long signatureId) {
        MicroCase microCase = requireActiveAmendmentCase(caseId);
        MicroCaseAmendment amendment = requireOpenAmendment(caseId);
        reportVersionService.recordAmendedFinal(amendment, projection, performedBy);
        close(amendment, MicroCaseAmendmentStatus.RELEASED, null, performedBy);
        relock(microCase, MicroCaseServiceImpl.now(), performedBy);
        recordActivity(caseId, MicroCaseActivityType.AMENDMENT_RELEASED, performedBy,
                "Amendment " + amendment.getSequenceNumber() + " released", amendment.getId(), signatureId);
        return amendment;
    }

    @Override
    @Transactional
    public MicroCaseAmendment cancelAmendment(String caseId, String reason, String performedBy) {
        requireReason(reason);
        MicroCase microCase = requireActiveAmendmentCase(caseId);
        MicroCaseAmendment amendment = requireOpenAmendment(caseId);
        identificationHistoryService.revertAmendment(amendment.getId(), reason.trim(), performedBy);
        for (MicroAstRun run : astRunDAO.getByAmendmentId(amendment.getId())) {
            run.setReportable(false);
            run.setStatus(MicroAstRunStatus.CANCELLED.name());
            astRunDAO.update(run);
            restoreSourceSelection(run);
        }
        restoreRetiredRuns(amendment);
        Timestamp cancelledAt = MicroCaseServiceImpl.now();
        for (MicroIsolate isolate : isolateDAO.getByAmendmentId(amendment.getId())) {
            isolate.setCancelledAt(cancelledAt);
            isolateDAO.update(isolate);
        }
        for (MicroIsolate isolate : isolateDAO.getByCaseId(caseId))
            panelAssignments.undoSince(isolate.getId(), amendment.getOpenedAt());
        var baseline = versions.getLatestByCaseId(caseId);
        if (baseline != null && baseline.getStructuredContent() != null) {
            var report = patientReports.decode(baseline.getStructuredContent());
            choices.restore(caseId, report, performedBy);
            var selected = java.util.stream.Stream.concat(report.initial.stream(), report.additional.stream())
                    .map(org.openelisglobal.microbiology.form.MicroPatientReportForm.Test::analysisId)
                    .collect(java.util.stream.Collectors.toSet());
            for (var analysis : analyses.getByCaseId(caseId)) {
                analysis.setSelectedForReport(selected.contains(analysis.getAnalysisId()));
                analyses.update(analysis);
            }
        }
        close(amendment, MicroCaseAmendmentStatus.CANCELLED, reason.trim(), performedBy);
        relock(microCase, baseline.getReleasedAt(), baseline.getReleasedBy());
        recordActivity(caseId, MicroCaseActivityType.AMENDMENT_CANCELLED, performedBy,
                "Amendment " + amendment.getSequenceNumber() + " cancelled", amendment.getId());
        return amendment;
    }

    private void restoreRetiredRuns(MicroCaseAmendment amendment) {
        for (MicroCaseActivity activity : activityDAO.getByCaseId(amendment.getCaseId())) {
            if (!MicroCaseActivityType.AST_RUN_INVALIDATED.name().equals(activity.getActivityType())
                    || activity.getOccurredAt().before(amendment.getOpenedAt()))
                continue;
            for (JsonNode runId : structuredData(activity).path("astRunIds"))
                astRunDAO.get(runId.asText())
                        .filter(run -> MicroAstRunStatus.RERUN_REQUIRED.name().equals(run.getStatus())
                                && run.getAmendmentId() == null && run.getReviewedAt() != null)
                        .ifPresent(run -> {
                            run.setStatus(MicroAstRunStatus.REVIEWED.name());
                            astRunDAO.update(run);
                        });
        }
    }

    private static JsonNode structuredData(MicroCaseActivity activity) {
        try {
            return JSON.readTree(activity.getStructuredData() == null ? "{}" : activity.getStructuredData());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unreadable activity " + activity.getId(), e);
        }
    }

    private void restoreSourceSelection(MicroAstRun run) {
        if (run.getSourceRunId() == null || run.getSourceRunId().trim().isEmpty()) {
            return;
        }
        MicroAstRun source = astRunDAO.get(run.getSourceRunId()).orElse(null);
        if (source != null && MicroAstRunStatus.REVIEWED.name().equals(source.getStatus()) && !source.isReportable()) {
            source.setReportable(true);
            astRunDAO.update(source);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public MicroCaseAmendment getOpenAmendment(String caseId) {
        MicroCaseServiceImpl.requireText(caseId, "caseId");
        return amendmentDAO.getOpenByCaseId(caseId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCaseAmendment> getHistory(String caseId) {
        MicroCaseServiceImpl.requireText(caseId, "caseId");
        return amendmentDAO.getByCaseId(caseId);
    }

    private MicroCase getCase(String caseId) {
        return caseDAO.get(caseId).orElseThrow(() -> new IllegalArgumentException("Case not found"));
    }

    private MicroCase requireActiveAmendmentCase(String caseId) {
        MicroCase microCase = getCase(caseId);
        if (!MicroCaseStage.AMENDED.name().equals(microCase.getStage())
                || !MicroCaseFinalReleaseState.AMENDMENT_IN_PROGRESS.name().equals(microCase.getFinalReleaseState())) {
            throw new MicroAmendmentConflictException("AMENDMENT_NOT_OPEN");
        }
        return microCase;
    }

    private MicroCaseAmendment requireOpenAmendment(String caseId) {
        MicroCaseAmendment amendment = amendmentDAO.getOpenByCaseId(caseId);
        if (amendment == null) {
            throw new MicroAmendmentConflictException("AMENDMENT_NOT_OPEN");
        }
        return amendment;
    }

    private void close(MicroCaseAmendment amendment, MicroCaseAmendmentStatus status, String closingReason,
            String performedBy) {
        amendment.setStatus(status.name());
        amendment.setClosedAt(MicroCaseServiceImpl.now());
        amendment.setClosedBy(performedBy);
        amendment.setClosingReason(closingReason);
        amendmentDAO.update(amendment);
    }

    private void relock(MicroCase microCase, Timestamp releasedAt, String releasedBy) {
        microCase.setStage(MicroCaseStage.FINAL_RELEASED.name());
        microCase.setFinalReleaseState(MicroCaseFinalReleaseState.FINAL_RELEASED.name());
        microCase.setClosedAt(releasedAt);
        microCase.setClosedBy(releasedBy);
        caseDAO.update(microCase);
    }

    private void requireReason(String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("AMENDMENT_REASON_REQUIRED");
        }
    }

    private void recordActivity(String caseId, MicroCaseActivityType activityType, String performedBy, String note,
            String amendmentId) {
        recordActivity(caseId, activityType, performedBy, note, amendmentId, null);
    }

    private void recordActivity(String caseId, MicroCaseActivityType activityType, String performedBy, String note,
            String amendmentId, Long signatureId) {
        MicroCaseActivity activity = new MicroCaseActivity();
        activity.setCaseId(caseId);
        activity.setActivityType(activityType.name());
        activity.setOccurredAt(MicroCaseServiceImpl.now());
        activity.setPerformedBy(performedBy);
        activity.setNote(note);
        activity.setStructuredData("{\"amendmentId\":\"" + amendmentId + "\""
                + (signatureId == null ? "" : ",\"signatureId\":" + signatureId) + "}");
        activityDAO.insert(activity);
    }
}
