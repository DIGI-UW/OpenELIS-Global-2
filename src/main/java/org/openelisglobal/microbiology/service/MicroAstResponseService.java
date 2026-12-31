package org.openelisglobal.microbiology.service;

import java.util.*;
import java.util.stream.Collectors;
import org.openelisglobal.microbiology.dao.MicroReportingRuleDAO;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.microbiology.valueholder.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroAstResponseService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroAntibioticDAO antibiotics;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroReportingRuleDAO reportingRules;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroIsolateDAO isolates;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseDAO cases;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO standards;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroAstPanelDAO panels;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.systemuser.service.SystemUserService systemUserService;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO breakpointRules;
    private final MicroAstService astService;

    public MicroAstResponseService(MicroAstService astService) {
        this.astService = astService;
    }

    public MicroAstReadingForm toReadingFormWithHistory(MicroAstReading reading) {
        return toReadingForm(reading, astService.getOverrideHistoryForRun(reading.getAstRunId()));
    }

    public List<MicroAstRunForm> runs(String isolateId) {
        return astService.getRunsForIsolate(isolateId).stream().map(this::toRunFormWithReadings).toList();
    }

    public List<MicroAstRunAntibioticForm> panelAntibiotics(String panelId) {
        return astService.getPanelAntibiotics(panelId).stream().map(ordered -> {
            var f = new MicroAstRunAntibioticForm();
            f.antibioticId = ordered.getAntibioticId();
            f.displayOrder = ordered.getDisplayOrder();
            return f;
        }).toList();
    }

    public MicroAstRunForm toRunFormWithReadings(MicroAstRun run) {
        MicroAstRunForm form = toRunForm(run);
        List<MicroAstOverrideEventForm> overrideHistory = astService.getOverrideHistoryForRun(run.getId());
        for (MicroAstReading reading : astService.getReadingsForRun(run.getId())) {
            form.readings.add(toReadingForm(reading, overrideHistory));
        }
        Set<String> live = form.readings.stream().map(reading -> reading.id).collect(Collectors.toSet());
        Set<String> current = astService.latestReadings(run.getId()).stream().map(MicroAstReading::getId)
                .collect(Collectors.toSet());
        Map<String, String> userDisplayById = new java.util.HashMap<>();
        for (MicroAstReading reading : astService.getReadingHistoryForRun(run.getId())) {
            MicroAstReadingForm entry = toReadingForm(reading, overrideHistory);
            entry.historyStatus = reading.getEnteredInErrorAt() != null ? "ENTERED_IN_ERROR"
                    : current.contains(reading.getId()) ? "CURRENT"
                            : live.contains(reading.getId()) ? "REPLACED" : "VOIDED";
            if (reading.getEnteredInErrorAt() != null) {
                entry.enteredInErrorAt = reading.getEnteredInErrorAt();
                entry.enteredInErrorBy = reading.getEnteredInErrorBy();
                entry.enteredInErrorByDisplay = MicrobiologyUserDisplayResolver.resolve(systemUserService,
                        reading.getEnteredInErrorBy(), userDisplayById);
                entry.enteredInErrorReason = reading.getEnteredInErrorReason();
            }
            form.history.add(entry);
        }
        return form;
    }

    public MicroAstRunForm toRunForm(MicroAstRun run) {
        MicroAstRunForm form = new MicroAstRunForm();
        form.id = run.getId();
        form.isolateId = run.getIsolateId();
        form.panelId = run.getPanelId();
        form.panelVersion = run.getPanelVersion();
        form.panelLabel = panels.get(run.getPanelId()).map(p -> p.getName() + " v" + p.getVersionNumber()).orElse(null);
        form.panelProvenance = run.getPanelProvenance();
        form.panelAdjustmentReason = run.getPanelAdjustmentReason();
        form.breakpointStandardId = run.getBreakpointStandardId();
        form.breakpointAuthority = run.getBreakpointStandardId() == null ? null
                : standards.get(run.getBreakpointStandardId()).map(MicroBreakpointStandard::getAuthority).orElse(null);
        form.breakpointVersion = run.getBreakpointVersion();
        form.attemptType = run.getAttemptType();
        form.sourceRunId = run.getSourceRunId();
        form.attemptReason = run.getAttemptReason();
        form.method = run.getMethod();
        form.technique = run.getTechnique();
        form.clinicalContext = run.getClinicalContext();
        form.performingLabId = run.getPerformingLabId();
        form.referenceLabNumber = run.getReferenceLabNumber();
        form.measurementType = run.getMethod();
        form.reportable = run.isReportable();
        form.status = run.getStatus();
        form.startedAt = run.getStartedAt();
        form.startedBy = run.getStartedBy();
        form.reviewedAt = run.getReviewedAt();
        form.reviewedBy = run.getReviewedBy();
        form.analyzerInstrumentId = run.getAnalyzerInstrumentId();
        form.analyzerCardId = run.getAnalyzerCardId();
        form.analyzerSoftwareVersion = run.getAnalyzerSoftwareVersion();
        form.analyzerOrganismId = run.getAnalyzerOrganismId();
        form.analyzerOrganismName = run.getAnalyzerOrganismName();
        form.analyzerOrganismConfidence = run.getAnalyzerOrganismConfidence();
        form.analyzerExpertFlags = run.getAnalyzerExpertFlags();
        form.instrumentQcReference = run.getInstrumentQcReference();
        form.qcState = run.getQcState();
        form.qcOverrideReason = run.getQcOverrideReason();
        form.qcOverriddenAt = run.getQcOverriddenAt();
        form.qcOverriddenBy = run.getQcOverriddenBy();
        form.analyzerFlagsAcknowledgedAt = run.getAnalyzerFlagsAcknowledgedAt();
        form.analyzerFlagsAcknowledgedBy = run.getAnalyzerFlagsAcknowledgedBy();
        form.analyzerFlagsAcknowledgementReason = run.getAnalyzerFlagsAcknowledgementReason();
        form.analyzerLoadedAt = run.getAnalyzerLoadedAt();
        form.analyzerCompletedAt = run.getAnalyzerCompletedAt();
        form.analyzerMessageCodes = run.getAnalyzerMessageCodes();
        form.sourceEventId = run.getSourceEventId();
        var readings = astService.getReadingsForRun(run.getId());
        form.intrinsicContradiction = astService.latestReadings(run.getId()).stream()
                .anyMatch(MicroAstReading::contradictsExpertRule);
        var orderedAntibiotics = astService.getOrderedAntibioticsForRun(run.getId());
        boolean released = orderedAntibiotics.stream().anyMatch(ordered -> ordered.getReportRuleId() != null)
                && finalReleased(run);
        Map<String, MicroAstReading> lastReadings = readings.stream().collect(
                Collectors.toMap(MicroAstReading::getAntibioticId, reading -> reading, (first, second) -> second));
        for (MicroAstRunAntibiotic ordered : orderedAntibiotics) {
            MicroAstRunAntibioticForm orderedForm = new MicroAstRunAntibioticForm();
            orderedForm.antibioticId = ordered.getAntibioticId();
            orderedForm.antibioticName = antibiotics.get(ordered.getAntibioticId()).orElseThrow().getDisplayName();
            orderedForm.displayOrder = ordered.getDisplayOrder();
            orderedForm.reportBehavior = ordered.getReportBehavior();
            orderedForm.reportRuleId = ordered.getReportRuleId();
            if (orderedForm.reportRuleId != null && !released) {
                var last = lastReadings.get(ordered.getAntibioticId());
                var interpretation = last == null ? null : MicroAstReportChoiceService.interpretation(last);
                var rule = reportingRules.get(orderedForm.reportRuleId).orElse(null);
                orderedForm.ruleNote = rule == null ? null : rule.noteFor(interpretation);
            }
            orderedForm.reported = ordered.isReported();
            orderedForm.notTestedReason = ordered.getNotTestedReason();
            orderedForm.notTestedNote = ordered.getNotTestedNote();
            orderedForm.reportManual = ordered.isReportManual();
            form.orderedAntibiotics.add(orderedForm);
        }
        return form;
    }

    public MicroAstReadingForm toReadingForm(MicroAstReading reading) {
        return toReadingForm(reading, List.of());
    }

    public MicroAstReadingForm toReadingForm(MicroAstReading reading, List<MicroAstOverrideEventForm> overrideHistory) {
        MicroAstReadingForm form = new MicroAstReadingForm();
        form.id = reading.getId();
        form.astRunId = reading.getAstRunId();
        form.antibioticId = reading.getAntibioticId();
        form.measurementType = reading.getMethod();
        form.method = reading.getMethod();
        form.rawValue = reading.getRawValue();
        form.rawText = reading.getRawText();
        form.interpretation = reading.getInterpretation();
        form.breakpointRuleId = reading.getBreakpointRuleId();
        form.breakpointSiteOfInfection = reading.getBreakpointRuleId() == null ? null
                : breakpointRules.get(reading.getBreakpointRuleId())
                        .map(org.openelisglobal.microbiology.valueholder.MicroBreakpointRule::getSiteOfInfection)
                        .orElse(null);
        form.source = reading.getSource();
        form.matchedBy = reading.getMatchedBy();
        form.units = reading.getUnits();
        form.instrumentInterpretation = reading.getInstrumentInterpretation();
        form.analyzerResultReference = reading.getAnalyzerResultReference();
        form.overrideInterpretation = reading.getOverrideInterpretation();
        form.overrideReason = reading.getOverrideReason();
        form.overrideRuleId = reading.getOverrideRuleId();
        form.overrideRuleVersion = reading.getOverrideRuleVersion();
        form.createdAt = reading.getCreatedAt();
        form.createdBy = reading.getCreatedBy();
        form.overrideHistory = overrideHistory.stream().filter(event -> reading.getId().equals(event.readingId))
                .toList();
        return form;
    }

    private boolean finalReleased(MicroAstRun run) {
        return isolates.get(run.getIsolateId()).flatMap(isolate -> cases.get(isolate.getCaseId()))
                .map(c -> "FINAL_RELEASED".equals(c.getFinalReleaseState())).orElse(false);
    }
}
