package org.openelisglobal.microbiology.service;

import java.util.List;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroCriticalCommunicationDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.form.MicroCaseReadinessForm;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseFinalReleaseState;
import org.openelisglobal.microbiology.valueholder.MicroCriticalCommunication;
import org.openelisglobal.microbiology.valueholder.MicroCriticalCommunicationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.openelisglobal.microbiology.valueholder.MicroReportVersionType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroCaseReadinessServiceImpl implements MicroCaseReadinessService {

    @org.springframework.beans.factory.annotation.Autowired
    private MicroIsolateWorkspaceServiceImpl isolateWorkspace;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroDstService dst;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseFinalRequirementsService requirements;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseInoculationDAO cultures;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO links;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroAstReportChoiceService choices;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.referral.dao.ReferralDAO referrals;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.common.services.IStatusService statuses;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroIncomingItemDAO incoming;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroAstReadingDAO readings;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroAntibioticDAO antibiotics;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroAstRunAntibioticDAO runAntibiotics;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroReportVersionDAO reportVersions;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroReportProjectionService projection;
    private final MicroCaseDAO caseDAO;
    private final MicroIsolateDAO isolateDAO;
    private final MicroAstRunDAO astRunDAO;
    private final MicroCriticalCommunicationDAO communicationDAO;

    public MicroCaseReadinessServiceImpl(MicroCaseDAO caseDAO, MicroIsolateDAO isolateDAO, MicroAstRunDAO astRunDAO,
            MicroCriticalCommunicationDAO communicationDAO) {
        this.caseDAO = caseDAO;
        this.isolateDAO = isolateDAO;
        this.astRunDAO = astRunDAO;
        this.communicationDAO = communicationDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public MicroCaseReadinessForm getReadiness(String caseId) {
        MicroCaseServiceImpl.requireText(caseId, "caseId");
        MicroCase microCase = caseDAO.get(caseId).orElseThrow(() -> new IllegalArgumentException("Case not found"));
        MicroCaseReadinessForm readiness = new MicroCaseReadinessForm();
        readiness.caseId = microCase.getId();
        var lastReport = reportVersions.getLatestByCaseId(caseId);
        readiness.partialReportUnchanged = lastReport != null
                && MicroReportVersionType.PRELIMINARY.name().equals(lastReport.getReleaseType())
                && lastReport.getContent().equals(projection.preview(caseId).getContent());
        readiness.pendingIncomingIds = incoming.forCase(caseId).stream()
                .filter(i -> java.util.Set.of("WAITING", "NEEDS_AMENDMENT").contains(i.getState())).map(i -> i.getId())
                .toList();
        readiness.finalReleaseReady = true;
        List<MicroIsolate> isolates = isolateDAO.getWorkspace(caseId).stream().filter(i -> i.getCancelledAt() == null)
                .toList();
        var cultureRows = cultures.getRows(caseId).stream().filter(r -> r.getCancelledAt() == null).toList();
        var caseAnalyses = links.getAnalyses(caseId);
        var cultureOrders = caseAnalyses.stream().filter(analysis -> {
            var link = links.getByCaseAndAnalysis(caseId, analysis.getId());
            return link.isCultureOrder() && link.getCancelledAt() == null;
        }).toList();
        boolean pendingCultureSetup = cultureOrders.stream()
                .anyMatch(analysis -> analysis.getSampleItem() == null || cultureRows.stream()
                        .noneMatch(row -> analysis.getSampleItem().getId().equals(row.getSourceSampleItemId())));
        if (pendingCultureSetup
                || cultureRows.stream().anyMatch(row -> row.getOutcome() == null || row.getOutcomeAt() == null))
            addBlocker(readiness, "CULTURE_OUTCOME_REQUIRED");
        boolean reportableAnalysis = caseAnalyses.stream()
                .anyMatch(analysis -> links.getByCaseAndAnalysis(caseId, analysis.getId()).getCancelledAt() == null
                        && MicroPatientReportService.onPatientReport(analysis));
        if (!reportableAnalysis && cultureRows.isEmpty() && isolates.isEmpty())
            addBlocker(readiness, "REPORTABLE_WORK_REQUIRED");
        for (var analysis : caseAnalyses) {
            var link = links.getByCaseAndAnalysis(caseId, analysis.getId());
            if (MicroPatientReportService.selected(link) && MicroPatientReportService.onPatientReport(analysis)
                    && !"Finalized".equals(statuses.getAnalysisStatusForID(analysis.getStatusId()).name()))
                addBlocker(readiness, "SELECTED_RESULT_VALIDATION_REQUIRED");
        }
        var sources = cultures.getSources(caseId).stream().map(si -> si.getId()).distinct().toList();
        if (referrals.getWorkspaceReferrals(sources).stream().filter(referral -> {
            var analysis = referral.getAnalysis();
            if (analysis == null)
                return false;
            var link = links.getByCaseAndAnalysis(caseId, analysis.getId());
            return link != null && MicroPatientReportService.onPatientReport(analysis)
                    && (link.getCaseRole() == org.openelisglobal.microbiology.valueholder.MicroCaseRole.CULTURE
                            || MicroPatientReportService.selected(link));
        }).anyMatch(referral -> referral.getStatus() == null || !java.util.Set
                .of(org.openelisglobal.referral.valueholder.ReferralStatus.COMPLETED,
                        org.openelisglobal.referral.valueholder.ReferralStatus.CANCELLED)
                .contains(referral.getStatus())))
            addBlocker(readiness, "REFERRAL_COMPLETION_REQUIRED");
        readiness.blockers.addAll(requirements.blockers(caseId));
        readiness.blockerLabels = requirements.labels(caseId);
        if (dst.evaluate(caseId).unresolvedDiscordance)
            addBlocker(readiness, "TB_DISCORDANCE_UNRESOLVED");
        boolean noGrowthReady = !cultureRows.isEmpty() && cultureRows.stream().allMatch(row -> java.util.Set
                .of("NO_GROWTH", "CONTAMINATED").contains(row.getOutcome() == null ? "" : row.getOutcome()));
        if (isolates.isEmpty() && (!cultureRows.isEmpty() || !cultureOrders.isEmpty()) && !noGrowthReady) {
            readiness.finalReleaseReady = false;
            readiness.blockers.add("ISOLATE_REQUIRED");
        }
        if (hasOpenCriticalFollowUp(caseId)) {
            readiness.finalReleaseReady = false;
            readiness.blockers.add("CRITICAL_FOLLOW_UP_REQUIRED");
        }
        var astNotPerformed = choices.getAstNotPerformed(caseId);
        boolean amending = MicroCaseFinalReleaseState.AMENDMENT_IN_PROGRESS.name()
                .equals(microCase.getFinalReleaseState());
        for (MicroIsolate isolate : isolates) {
            if (isolateWorkspace.mismatch(isolate) && isolate.getMismatchAcknowledgedAt() == null) {
                readiness.finalReleaseReady = false;
                addBlocker(readiness, "REPORTED_IDENTIFICATION_MISMATCH");
            }
            List<MicroAstRun> activeRuns = activeAstRuns(isolate.getId());
            List<MicroAstRun> reviewedRuns = activeRuns.stream()
                    .filter(run -> MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())).toList();
            readiness.astRunsTotal += activeRuns.size();
            readiness.astRunsComplete += reviewedRuns.size();
            if (reviewedRuns.size() < activeRuns.size())
                addBlocker(readiness, "AST_RUN_OPEN");
            boolean identified = MicroIsolateIdentificationStatus.CONFIRMED.name()
                    .equals(isolate.getIdentificationStatus()) && isolate.getOrganismId() != null
                    && !isolate.getOrganismId().isBlank();
            if (!identified) {
                readiness.isolatesPendingIdentification++;
                readiness.finalReleaseReady = false;
                addBlocker(readiness, "ISOLATE_IDENTIFICATION_REQUIRED");
            } else {
                readiness.astResultsNotSelected += choices.getUnselectedValidatedAntibioticIds(isolate.getId()).size();
                for (String readingId : choices.newerAttemptReadingIds(isolate.getId())) {
                    readiness.astNewerAttemptReadingIds.add(readingId);
                    var antibioticId = readings.get(readingId).map(reading -> reading.getAntibioticId())
                            .orElseGet(() -> runAntibiotics.get(readingId).orElseThrow().getAntibioticId());
                    readiness.astNewerAttemptAgents.add(isolate.getIsolateLabel() + " "
                            + antibiotics.get(antibioticId).orElseThrow().getDisplayName());
                }
            }
            boolean unreviewedWork = activeRuns.stream()
                    .anyMatch(run -> "QC_FAILED".equals(run.getStatus()) || "FAILED".equals(run.getQcState()));
            if (unreviewedWork)
                addBlocker(readiness, "AST_REVIEW_REQUIRED");
            if (MicroIsolateSignificance.CLINICALLY_SIGNIFICANT.name().equals(isolate.getSignificance())
                    && choices.getChoices(isolate.getId()).isEmpty()
                    && (amending || !astNotPerformed.containsKey(isolate.getId()))) {
                readiness.finalReleaseReady = false;
                if (identified && (activeRuns.isEmpty() || (reviewedRuns.size() == activeRuns.size()
                        && choices.getUnselectedValidatedAntibioticIds(isolate.getId()).isEmpty()))) {
                    if (activeRuns.isEmpty())
                        readiness.significantIsolatesAwaitingAstSetup++;
                    addBlocker(readiness, "AST_RESULTS_MISSING");
                    readiness.astMissingIsolates
                            .add(new MicroCaseReadinessForm.MissingIsolate(isolate.getId(), isolate.getIsolateLabel(),
                                    astNotPerformed.containsKey(isolate.getId())
                                            ? astNotPerformed.get(isolate.getId()).reason()
                                            : null,
                                    !activeRuns.isEmpty()));
                } else {
                    addBlocker(readiness, "AST_REVIEW_REQUIRED");
                }
            }
            try {
                choices.getSelectedReadings(isolate.getId());
            } catch (MicroAstConflictException invalidSelection) {
                addBlocker(readiness, "REPORTABLE_AST_READING_REQUIRED");
            }

        }
        readiness.finalReleaseReady = readiness.finalReleaseReady && readiness.blockers.isEmpty();
        readiness.releasableWithReason = !readiness.blockers.isEmpty()
                && readiness.blockers.stream().allMatch("AST_RESULTS_MISSING"::equals);
        return readiness;
    }

    private List<MicroAstRun> activeAstRuns(String isolateId) {
        return astRunDAO.getByIsolateId(isolateId).stream()
                .filter(run -> !MicroAstRunStatus.INVALIDATED.name().equals(run.getStatus())
                        && !MicroAstRunStatus.RERUN_REQUIRED.name().equals(run.getStatus())
                        && !MicroAstRunStatus.CANCELLED.name().equals(run.getStatus()))
                .toList();
    }

    private void addBlocker(MicroCaseReadinessForm readiness, String blocker) {
        if (!readiness.blockers.contains(blocker)) {
            readiness.blockers.add(blocker);
        }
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
