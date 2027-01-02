package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.common.util.BoundedDecimal;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstOverrideEventDAO;
import org.openelisglobal.microbiology.dao.MicroAstPanelAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstPanelDAO;
import org.openelisglobal.microbiology.dao.MicroAstReadingDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseAmendmentDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroInterpretationRuleDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.dao.MicroReportingRuleDAO;
import org.openelisglobal.microbiology.form.MicroAstOverrideEventForm;
import org.openelisglobal.microbiology.form.MicroAstSetupForm;
import org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm;
import org.openelisglobal.microbiology.form.MicroReportingRulePreviewResultForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstAttemptType;
import org.openelisglobal.microbiology.valueholder.MicroAstInterpretation;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroAstOverrideAction;
import org.openelisglobal.microbiology.valueholder.MicroAstOverrideEvent;
import org.openelisglobal.microbiology.valueholder.MicroAstPanel;
import org.openelisglobal.microbiology.valueholder.MicroAstPanelAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivity;
import org.openelisglobal.microbiology.valueholder.MicroCaseActivityType;
import org.openelisglobal.microbiology.valueholder.MicroCaseAmendment;
import org.openelisglobal.microbiology.valueholder.MicroCaseFinalReleaseState;
import org.openelisglobal.microbiology.valueholder.MicroCaseStage;
import org.openelisglobal.microbiology.valueholder.MicroInterpretationRule;
import org.openelisglobal.microbiology.valueholder.MicroInventoryUsageContext;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.microbiology.valueholder.MicroReportingRule;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroAstServiceImpl implements MicroAstService {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> NOT_TESTED_REASONS = Set.of("NOT_REPORTED_BY_REFERENCE_LAB", "NOT_PERFORMED",
            "INSUFFICIENT_GROWTH", "CONTAMINATED", "OTHER");
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseAuthorizationService authorization;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy selfValidation;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroAstReportChoiceService reportChoices;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroAstPanelAssignmentService panelAssignments;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroAstQcService astQc;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationService organizations;
    private final String defaultBreakpointAuthority;
    private final String defaultBreakpointVersion;

    private final MicroAstRunDAO runDAO;
    private final MicroAstReadingDAO readingDAO;
    private final MicroIsolateDAO isolateDAO;
    private final MicroCaseDAO caseDAO;
    private final MicroCaseActivityDAO activityDAO;
    private final MicroBreakpointService breakpointService;
    private final MicroAstInterpretationService interpretationService;
    private final MicroCaseAmendmentDAO amendmentDAO;
    private final MicroReagentLotService reagentLotService;
    private final MicroOrganismDAO organismDAO;
    private final SampleItemService sampleItemService;
    private final MicroAstPanelDAO panelDAO;
    private final MicroAstOverrideEventDAO overrideEventDAO;
    private final SystemUserService systemUserService;
    private final MicroAstPanelAntibioticDAO panelAntibioticDAO;
    private final MicroAstRunAntibioticDAO runAntibioticDAO;
    private final MicroAntibioticDAO antibioticDAO;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroReportingRuleDAO reportingRuleDAO;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseContextService caseContext;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroInterpretationRuleDAO interpretationRuleDAO;
    @org.springframework.beans.factory.annotation.Autowired
    private OrganizationService organizationService;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.analyzer.service.AnalyzerService analyzers;

    public MicroAstServiceImpl(MicroAstRunDAO runDAO, MicroAstReadingDAO readingDAO, MicroIsolateDAO isolateDAO,
            MicroCaseDAO caseDAO, MicroCaseActivityDAO activityDAO, MicroBreakpointService breakpointService,
            MicroAstInterpretationService interpretationService, MicroCaseAmendmentDAO amendmentDAO,
            MicroReagentLotService reagentLotService, MicroOrganismDAO organismDAO, SampleItemService sampleItemService,
            MicroAstPanelDAO panelDAO, MicroAstOverrideEventDAO overrideEventDAO, SystemUserService systemUserService,
            MicroAstPanelAntibioticDAO panelAntibioticDAO, MicroAstRunAntibioticDAO runAntibioticDAO,
            MicroAntibioticDAO antibioticDAO,
            @org.springframework.beans.factory.annotation.Value("${org.openelisglobal.microbiology.defaultBreakpointAuthority:CLSI}") String defaultBreakpointAuthority,
            @org.springframework.beans.factory.annotation.Value("${org.openelisglobal.microbiology.defaultBreakpointVersion:2026}") String defaultBreakpointVersion) {
        this.defaultBreakpointAuthority = defaultBreakpointAuthority;
        this.defaultBreakpointVersion = defaultBreakpointVersion;
        this.runDAO = runDAO;
        this.readingDAO = readingDAO;
        this.isolateDAO = isolateDAO;
        this.caseDAO = caseDAO;
        this.activityDAO = activityDAO;
        this.breakpointService = breakpointService;
        this.interpretationService = interpretationService;
        this.amendmentDAO = amendmentDAO;
        this.reagentLotService = reagentLotService;
        this.organismDAO = organismDAO;
        this.sampleItemService = sampleItemService;
        this.panelDAO = panelDAO;
        this.overrideEventDAO = overrideEventDAO;
        this.systemUserService = systemUserService;
        this.panelAntibioticDAO = panelAntibioticDAO;
        this.runAntibioticDAO = runAntibioticDAO;
        this.antibioticDAO = antibioticDAO;
    }

    @Override
    @Transactional
    public MicroAstRun startRun(String isolateId, String panelId, String performedBy) {
        return startRun(isolateId, panelId, null, performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRun(String isolateId, String panelId, String breakpointStandardId, String performedBy) {
        return startRun(isolateId, panelId, breakpointStandardId, List.of(), performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRun(String isolateId, String panelId, String breakpointStandardId,
            List<MicroLotSelection> lotSelections, String performedBy) {
        return startRun(isolateId, panelId, breakpointStandardId, null, lotSelections, performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRun(String isolateId, String panelId, String breakpointStandardId,
            String panelAdjustmentReason, List<MicroLotSelection> lotSelections, String performedBy) {
        return startRun(isolateId, panelId, breakpointStandardId, panelAdjustmentReason,
                MicroAstTechnique.LEGACY_UNSPECIFIED_MIC, lotSelections, performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRun(String isolateId, String panelId, String breakpointStandardId,
            String panelAdjustmentReason, MicroAstTechnique technique, List<MicroLotSelection> lotSelections,
            String performedBy) {
        return startRun(isolateId, panelId, breakpointStandardId, panelAdjustmentReason, technique, lotSelections, null,
                performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRun(String isolateId, String panelId, String breakpointStandardId,
            String panelAdjustmentReason, MicroAstTechnique technique, List<MicroLotSelection> lotSelections,
            List<String> orderedAntibioticIds, String performedBy) {
        return startRun(new MicroAstRunSetupCommand(isolateId, panelId, breakpointStandardId, panelAdjustmentReason,
                technique, lotSelections, orderedAntibioticIds, false, null, null), performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRun(MicroAstRunSetupCommand command, String performedBy) {
        MicroCaseServiceImpl.requireText(command.isolateId(), "isolateId");
        String clinicalContext = MicroBreakpointClinicalContext.validate(command.clinicalContext());
        MicroAstTechnique technique = command.technique();
        if (technique == null) {
            throw new IllegalArgumentException("AST_TECHNIQUE_REQUIRED");
        }
        if (command.awaitAnalyzerResults()) {
            MicroCaseServiceImpl.requireText(command.analyzerInstrumentId(), "analyzerInstrumentId");
            MicroCaseServiceImpl.requireText(command.analyzerCardId(), "analyzerCardId");
        }
        var lab = MicroPerformingLab.of(organizations, command.performingLabId(), command.referenceLabNumber());
        if (lab.performingLabId() != null && (command.awaitAnalyzerResults()
                || trimToNull(command.analyzerInstrumentId()) != null || trimToNull(command.analyzerCardId()) != null))
            throw new IllegalArgumentException("AST_REFERRED_RUN_ANALYZER");
        String analyzerId = trimToNull(command.analyzerInstrumentId());
        if (analyzerId != null && (!analyzerId.matches("\\d{1,9}") || analyzers.getMatch("id", analyzerId).isEmpty()))
            throw new IllegalArgumentException("AST_ANALYZER_NOT_FOUND");
        MicroIsolate isolate = isolateDAO.get(command.isolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        if (!MicroIsolateIdentificationStatus.CONFIRMED.name().equals(isolate.getIdentificationStatus())
                || isolate.getOrganismId() == null || isolate.getOrganismId().trim().isEmpty()) {
            throw new IllegalStateException("AST_ISOLATE_IDENTIFICATION_REQUIRED");
        }
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        MicroCase microCase = requireMutableCase(isolate.getCaseId());
        MicroOrganism organism = organismDAO.get(isolate.getOrganismId())
                .orElseThrow(() -> new IllegalArgumentException("AST_ORGANISM_NOT_FOUND"));
        PanelSelection panelSelection = resolvePanel(organism, command.panelId());
        if (isolate.getCancelledAt() != null)
            throw new MicroAstConflictException("ISOLATE_CANCELLED");
        MicroAstPanelAssignmentService.requireCompatible(organism, panelSelection.panel);
        for (MicroAstRun existing : runDAO.getByIsolateId(isolate.getId())) {
            if (List.of("CANCELLED", "INVALIDATED", "RERUN_REQUIRED").contains(existing.getStatus()))
                continue;
            MicroAstPanel existingPanel = panelDAO.get(existing.getPanelId()).orElseThrow();
            if (java.util.Objects.equals(existingPanel.getLogicalKey(), panelSelection.panel.getLogicalKey()))
                throw new MicroAstConflictException("AST_PANEL_ALREADY_ACTIVE");
        }
        if (panelAssignments.getAssignments(isolate.getId()).stream()
                .noneMatch(a -> a.getPanelId().equals(panelSelection.panel.getId())))
            panelAssignments.assign(isolate.getId(), panelSelection.panel.getId(), performedBy);
        OrderedSelection orderedSelection = resolveOrderedAntibiotics(panelSelection.panel.getId(),
                command.orderedAntibioticIds());
        boolean adjusted = panelSelection.adjusted || orderedSelection.adjusted;
        if (adjusted && (command.panelAdjustmentReason() == null || command.panelAdjustmentReason().trim().isEmpty())) {
            throw new IllegalArgumentException("AST_PANEL_ADJUSTMENT_REASON_REQUIRED");
        }
        MicroBreakpointStandard standard = resolveStandard(command.breakpointStandardId());
        MicroAstRun run = new MicroAstRun();
        run.setIsolateId(command.isolateId());
        run.setPanelId(panelSelection.panel.getId());
        run.setPanelVersion(panelSelection.panel.getVersionNumber());
        run.setPanelProvenance(adjusted ? "ADJUSTED" : "ORGANISM_DEFAULT");
        run.setPanelAdjustmentReason(adjusted ? command.panelAdjustmentReason().trim() : null);
        run.setBreakpointStandardId(standard.getId());
        run.setBreakpointVersion(standard.getVersion());
        run.setClinicalContext(clinicalContext);
        run.setAttemptType(MicroAstAttemptType.ORIGINAL.name());
        run.setTechnique(technique.name());
        run.setMethod(technique.measurementType().name());
        run.setAnalyzerInstrumentId(trimToNull(command.analyzerInstrumentId()));
        run.setAnalyzerCardId(trimToNull(command.analyzerCardId()));
        run.setReportable(false);
        if (isAmendmentInProgress(microCase)) {
            run.setAmendmentId(requireOpenAmendment(microCase.getId()).getId());
        }
        run.setStatus(command.awaitAnalyzerResults() ? MicroAstRunStatus.AWAITING_RESULTS.name()
                : MicroAstRunStatus.IN_PROGRESS.name());
        run.setStartedAt(MicroCaseServiceImpl.now());
        run.setStartedBy(performedBy);
        run.setPerformingLabId(lab.performingLabId());
        run.setReferenceLabNumber(lab.referenceLabNumber());
        runDAO.insert(run);
        snapshotOrderedAntibiotics(run, orderedSelection.antibiotics);
        var created = JSON.createObjectNode().put("astRunId", run.getId());
        if (lab.performingLabId() != null)
            created.setAll(lab.named(organizations));
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_RUN_CREATED, performedBy, "AST run created",
                created.toString());
        reagentLotService.recordSelections(isolate.getCaseId(), MicroInventoryUsageContext.AST_SETUP, run.getId(),
                command.lotSelections(), performedBy);
        return run;
    }

    @Override
    @Transactional(readOnly = true)
    public MicroAstSetupForm getSetup(String isolateId) {
        MicroCaseServiceImpl.requireText(isolateId, "isolateId");
        MicroIsolate isolate = isolateDAO.get(isolateId)
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        if (!MicroIsolateIdentificationStatus.CONFIRMED.name().equals(isolate.getIdentificationStatus())
                || isolate.getOrganismId() == null || isolate.getOrganismId().isBlank()) {
            throw new IllegalStateException("AST_ISOLATE_IDENTIFICATION_REQUIRED");
        }
        MicroOrganism organism = organismDAO.get(isolate.getOrganismId())
                .orElseThrow(() -> new IllegalArgumentException("AST_ORGANISM_NOT_FOUND"));
        MicroAstSetupForm form = new MicroAstSetupForm();
        form.isolateId = isolateId;
        form.panelProvenance = "UNASSIGNED";
        String defaultPanelId = MicroAstPanelAssignmentService.defaultPanelId(organism);
        if (defaultPanelId != null && !defaultPanelId.isBlank()) {
            MicroAstPanel panel = panelDAO.get(defaultPanelId)
                    .orElseThrow(() -> new IllegalStateException("AST_ORDERED_PANEL_NOT_FOUND"));
            form.orderedPanelId = panel.getId();
            form.orderedPanelLabel = panel.getName();
            form.orderedPanelVersion = panel.getVersionNumber();
            form.panelProvenance = "ORGANISM_DEFAULT";
        }
        return form;
    }

    @Override
    @Transactional
    public MicroAstRun startRepeatRun(String sourceRunId, MicroAstAttemptType attemptType, String reason,
            MicroAstMethod method, String performedBy) {
        return startRepeatRun(sourceRunId, attemptType, reason, MicroAstTechnique.legacyFor(method), List.of(),
                performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRepeatRun(String sourceRunId, MicroAstAttemptType attemptType, String reason,
            MicroAstMethod method, List<MicroLotSelection> lotSelections, String performedBy) {
        return startRepeatRun(sourceRunId, attemptType, reason, MicroAstTechnique.legacyFor(method), lotSelections,
                performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRepeatRun(String sourceRunId, MicroAstAttemptType attemptType, String reason,
            MicroAstTechnique technique, String performedBy) {
        return startRepeatRun(sourceRunId, attemptType, reason, technique, List.of(), performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRepeatRun(String sourceRunId, MicroAstAttemptType attemptType, String reason,
            MicroAstTechnique technique, List<MicroLotSelection> lotSelections, String performedBy) {
        return startRepeatRun(sourceRunId, attemptType, reason, technique, lotSelections, List.of(), performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRepeatRun(String sourceRunId, MicroAstAttemptType attemptType, String reason,
            MicroAstTechnique technique, List<MicroLotSelection> lotSelections, List<String> orderedAntibioticIds,
            String performedBy) {
        return startRepeatRun(sourceRunId, attemptType, reason, technique, lotSelections, orderedAntibioticIds, null,
                null, performedBy);
    }

    @Override
    @Transactional
    public MicroAstRun startRepeatRun(String sourceRunId, MicroAstAttemptType attemptType, String reason,
            MicroAstTechnique technique, List<MicroLotSelection> lotSelections, List<String> orderedAntibioticIds,
            String performingLabId, String referenceLabNumber, String performedBy) {
        MicroCaseServiceImpl.requireText(sourceRunId, "sourceRunId");
        if (attemptType == null || MicroAstAttemptType.ORIGINAL.equals(attemptType)) {
            throw new IllegalArgumentException("AST_REPEAT_OR_RETEST_REQUIRED");
        }
        requireAttemptReason(reason);
        if (technique == null) {
            throw new IllegalArgumentException("AST_TECHNIQUE_REQUIRED");
        }
        var lab = MicroPerformingLab.of(organizations, performingLabId, referenceLabNumber);
        MicroAstRun source = runDAO.get(sourceRunId)
                .orElseThrow(() -> new IllegalArgumentException("AST source run not found"));
        if (!MicroAstRunStatus.REVIEWED.name().equals(source.getStatus())) {
            throw new MicroAstConflictException("AST_SOURCE_RUN_REVIEW_REQUIRED");
        }
        MicroIsolate isolate = isolateDAO.get(source.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        MicroCase microCase = requireMutableCase(isolate.getCaseId());
        if (isAmendmentInProgress(microCase) && reportChoices.getSelectedReadings(isolate.getId()).stream()
                .noneMatch(r -> source.getId().equals(r.getAstRunId()))) {
            throw new MicroAstConflictException("AST_AMENDMENT_SOURCE_MUST_BE_REPORTABLE");
        }
        List<MicroAstRunAntibiotic> scopedOrder = resolveRepeatOrder(source, orderedAntibioticIds);

        MicroAstRun run = new MicroAstRun();
        run.setIsolateId(source.getIsolateId());
        run.setPanelId(source.getPanelId());
        run.setPanelVersion(source.getPanelVersion());
        run.setPanelProvenance(source.getPanelProvenance());
        run.setPanelAdjustmentReason(source.getPanelAdjustmentReason());
        run.setBreakpointStandardId(source.getBreakpointStandardId());
        run.setBreakpointVersion(source.getBreakpointVersion());
        run.setClinicalContext(source.getClinicalContext());
        run.setAttemptType(attemptType.name());
        run.setSourceRunId(source.getId());
        run.setAttemptReason(reason.trim());
        run.setTechnique(technique.name());
        run.setMethod(technique.measurementType().name());
        run.setReportable(false);
        if (isAmendmentInProgress(microCase)) {
            run.setAmendmentId(requireOpenAmendment(microCase.getId()).getId());
        }
        run.setStatus(MicroAstRunStatus.IN_PROGRESS.name());
        run.setStartedAt(MicroCaseServiceImpl.now());
        run.setStartedBy(performedBy);
        run.setPerformingLabId(lab.performingLabId());
        run.setReferenceLabNumber(lab.referenceLabNumber());
        runDAO.insert(run);
        snapshotRepeatOrder(source, run, scopedOrder);
        var created = JSON.createObjectNode().put("astRunId", run.getId()).put("sourceRunId", source.getId());
        if (lab.performingLabId() != null)
            created.setAll(lab.named(organizations));
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_RUN_CREATED, performedBy,
                attemptType.name() + " AST run created", created.toString());
        reagentLotService.recordSelections(isolate.getCaseId(), MicroInventoryUsageContext.AST_SETUP, run.getId(),
                lotSelections, performedBy);
        return run;
    }

    @Override
    @Transactional
    public MicroAstReading recordReading(String runId, String antibioticId, MicroAstMethod method, BigDecimal rawValue,
            String performedBy) {
        MicroAstRun run = requireRun(runId);
        MicroAstMethod expected = measurementTypeFor(run);
        if (!expected.equals(method)) {
            throw new MicroAstConflictException("AST_RUN_MEASUREMENT_TYPE_MISMATCH");
        }
        return recordReading(run, antibioticId, expected, rawValue, performedBy);
    }

    @Override
    @Transactional
    public MicroAstReading recordReading(String runId, String antibioticId, BigDecimal rawValue, String performedBy) {
        MicroAstRun run = requireRun(runId);
        return recordReading(run, antibioticId, measurementTypeFor(run), rawValue, performedBy);
    }

    private MicroAstReading recordReading(MicroAstRun run, String antibioticId, MicroAstMethod method,
            BigDecimal rawValue, String performedBy) {
        requireBoundedRawValue(rawValue);
        String runId = run.getId();
        MicroCaseServiceImpl.requireText(runId, "runId");
        MicroCaseServiceImpl.requireText(antibioticId, "antibioticId");
        requireUnreviewedRun(run);
        if (runAntibioticDAO.getByRunIdAndAntibioticId(runId, antibioticId).isEmpty()) {
            throw new MicroAstConflictException("AST_ANTIBIOTIC_NOT_ORDERED");
        }
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        MicroCase microCase = requireMutableRun(run, isolate.getCaseId());
        MicroBreakpointRule rule = findRule(run, isolate, microCase, antibioticId, method);
        MicroAstInterpretation interpretation = interpretReading(run, rule, method, rawValue);

        MicroAstReading reading = new MicroAstReading();
        reading.setAstRunId(runId);
        reading.setAntibioticId(antibioticId);
        reading.setMethod(method.name());
        reading.setRawValue(rawValue);
        reading.setRawText(rawValue == null ? null : rawValue.toPlainString());
        reading.setInterpretation(interpretation.name());
        reading.setBreakpointRuleId(rule == null ? null : rule.getId());
        reading.setSource("MANUAL_ENTRY");
        reading.setMatchedBy(matchedBy(rule));
        reading.setUnits(rule != null && rule.getUnits() != null && !rule.getUnits().isBlank() ? rule.getUnits()
                : defaultUnits(method));
        reading.setCreatedAt(MicroCaseServiceImpl.now());
        reading.setCreatedBy(performedBy);
        reading.setEntrySequence(readingDAO.getAllByRunId(reading.getAstRunId()).stream()
                .mapToLong(MicroAstReading::getEntrySequence).max().orElse(0) + 1);
        readingDAO.insert(reading);
        clearNotTested(run, isolate, antibioticId, performedBy);
        applyInterpretationRule(run, isolate, reading, performedBy);
        applyReportDefault(run, antibioticId, effectiveInterpretation(reading));
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_READING_RECORDED, performedBy,
                "AST reading recorded", "{\"astRunId\":\"" + runId + "\",\"readingId\":\"" + reading.getId() + "\"}");
        return reading;
    }

    @Override
    @Transactional
    public MicroAstReading overrideReading(String readingId, MicroAstInterpretation overrideInterpretation,
            String overrideReason, String performedBy) {
        MicroCaseServiceImpl.requireText(readingId, "readingId");
        if (overrideInterpretation == null) {
            throw new IllegalArgumentException("overrideInterpretation is required");
        }
        interpretationService.validateOverride(overrideInterpretation, overrideReason);
        MicroAstReading reading = readingDAO.get(readingId)
                .orElseThrow(() -> new IllegalArgumentException("AST reading not found"));
        requireLiveReading(reading);
        MicroAstRun run = runDAO.get(reading.getAstRunId())
                .orElseThrow(() -> new IllegalArgumentException("AST run not found"));
        requireUnreviewedRun(run);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireMutableRun(run, isolate.getCaseId());
        String fromInterpretation = effectiveInterpretation(reading);
        reading.setOverrideInterpretation(overrideInterpretation.name());
        reading.setOverrideReason(overrideReason.trim());
        reading.setOverrideRuleId(null);
        reading.setOverrideRuleVersion(null);
        recordOverrideEvent(readingId, MicroAstOverrideAction.OVERRIDE, fromInterpretation,
                overrideInterpretation.name(), overrideReason, performedBy, null);
        MicroAstReading updated = readingDAO.update(reading);
        applyReportDefault(run, reading.getAntibioticId(), overrideInterpretation.name());
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_READING_OVERRIDDEN, performedBy,
                "AST interpretation overridden", "{\"readingId\":\"" + readingId + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstReading revertOverride(String readingId, String reason, String performedBy) {
        MicroCaseServiceImpl.requireText(readingId, "readingId");
        MicroCaseServiceImpl.requireText(reason, "reason");
        MicroAstReading reading = readingDAO.get(readingId)
                .orElseThrow(() -> new IllegalArgumentException("AST reading not found"));
        requireLiveReading(reading);
        if (reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank()) {
            throw new MicroAstConflictException("AST_OVERRIDE_NOT_ACTIVE");
        }
        MicroAstRun run = runDAO.get(reading.getAstRunId())
                .orElseThrow(() -> new IllegalArgumentException("AST run not found"));
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireMutableRun(run, isolate.getCaseId());
        requireUnreviewedRun(run);
        recordOverrideEvent(readingId, MicroAstOverrideAction.REVERT, reading.getOverrideInterpretation(),
                reading.getInterpretation(), reason, performedBy, null);
        reading.setOverrideInterpretation(null);
        reading.setOverrideReason(null);
        reading.setOverrideRuleId(null);
        reading.setOverrideRuleVersion(null);
        MicroAstReading updated = readingDAO.update(reading);
        applyReportDefault(run, reading.getAntibioticId(), reading.getInterpretation());
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_READING_OVERRIDDEN, performedBy,
                "AST interpretation override reverted", "{\"readingId\":\"" + readingId + "\"}");
        return updated;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstOverrideEventForm> getOverrideHistoryForRun(String runId) {
        MicroCaseServiceImpl.requireText(runId, "runId");
        Map<String, String> userDisplayById = new HashMap<>();
        return overrideEventDAO.getByRunId(runId).stream().map(event -> {
            MicroAstOverrideEventForm form = new MicroAstOverrideEventForm();
            form.id = event.getId();
            form.readingId = event.getReadingId();
            form.action = event.getAction();
            form.fromInterpretation = event.getFromInterpretation();
            form.toInterpretation = event.getToInterpretation();
            form.reason = event.getReason();
            form.performedAt = event.getPerformedAt();
            form.performedBy = event.getPerformedBy();
            form.performedByDisplay = MicrobiologyUserDisplayResolver.resolve(systemUserService, event.getPerformedBy(),
                    userDisplayById);
            form.ruleId = event.getRuleId();
            form.ruleVersion = event.getRuleVersion();
            return form;
        }).toList();
    }

    @Override
    @Transactional
    public MicroAstRun reviewRun(String runId, String performedBy) {
        MicroCaseServiceImpl.requireText(runId, "runId");
        MicroAstRun run = runDAO.get(runId).orElseThrow(() -> new IllegalArgumentException("AST run not found"));
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireMutableRun(run, isolate.getCaseId());
        if (astQc.blocksValidation(runId))
            throw new MicroAstConflictException("AST_QC_HOLD");
        requireReviewableLifecycle(run);
        if (selfValidation.blockedForEntryUsers(java.util.stream.Stream
                .of(latestReadings(runId).stream().map(MicroAstReading::getCreatedBy),
                        overrideEventDAO.getByRunId(runId).stream().map(MicroAstOverrideEvent::getPerformedBy),
                        runAntibioticDAO.getByRunId(runId).stream().map(MicroAstRunAntibiotic::getNotTestedBy))
                .flatMap(users -> users).filter(java.util.Objects::nonNull).toList(), performedBy))
            throw new org.springframework.security.access.AccessDeniedException("MICROBIOLOGY_SELF_VALIDATION_BLOCKED");
        requireCompleteOrderedResults(runId);
        requireResolvedAnalyzerFlags(run, latestReadings(runId));
        run.setStatus(MicroAstRunStatus.REVIEWED.name());
        run.setReviewedAt(MicroCaseServiceImpl.now());
        run.setReviewedBy(performedBy);
        MicroAstRun updated = runDAO.update(run);
        reportChoices.defaultFromReviewedRun(updated, performedBy);
        synchronizeReportableRuns(run.getIsolateId());
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_REVIEWED, performedBy, "AST reviewed",
                "{\"astRunId\":\"" + runId + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstRun applyAnalyzerResults(MicroAstAnalyzerResultBatch batch, String performedBy) {
        if (batch == null) {
            throw new IllegalArgumentException("AST_ANALYZER_BATCH_REQUIRED");
        }
        MicroCaseServiceImpl.requireText(batch.runId(), "runId");
        MicroAstRun run = requireRun(batch.runId());
        if (batch.sourceEventId() != null && batch.sourceEventId().equals(run.getSourceEventId())) {
            return run;
        }
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        MicroCase microCase = requireMutableRun(run, isolate.getCaseId());
        if (!MicroAstRunStatus.AWAITING_RESULTS.name().equals(run.getStatus())
                && !MicroAstRunStatus.RESULTS_IN.name().equals(run.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_NOT_AWAITING_ANALYZER_RESULTS");
        }
        if (batch.readings().isEmpty()) {
            throw new IllegalArgumentException("AST_ANALYZER_READINGS_REQUIRED");
        }
        batch.readings().forEach(reading -> requireBoundedRawValue(reading.rawValue()));
        if (run.getAnalyzerInstrumentId() != null && batch.analyzerInstrumentId() != null
                && !run.getAnalyzerInstrumentId().equals(batch.analyzerInstrumentId())) {
            throw new MicroAstConflictException("AST_ANALYZER_INSTRUMENT_MISMATCH");
        }
        if (run.getAnalyzerCardId() != null && batch.analyzerCardId() != null
                && !run.getAnalyzerCardId().equals(batch.analyzerCardId())) {
            throw new MicroAstConflictException("AST_ANALYZER_CARD_MISMATCH");
        }
        run.setAnalyzerInstrumentId(firstNonBlank(batch.analyzerInstrumentId(), run.getAnalyzerInstrumentId()));
        run.setAnalyzerCardId(firstNonBlank(batch.analyzerCardId(), run.getAnalyzerCardId()));
        run.setAnalyzerSoftwareVersion(trimToNull(batch.analyzerSoftwareVersion()));
        run.setAnalyzerOrganismId(trimToNull(batch.analyzerOrganismId()));
        run.setAnalyzerOrganismName(trimToNull(batch.analyzerOrganismName()));
        run.setAnalyzerOrganismConfidence(batch.analyzerOrganismConfidence());
        run.setAnalyzerExpertFlags(join(batch.analyzerExpertFlags()));
        run.setInstrumentQcReference(trimToNull(batch.instrumentQcReference()));
        run.setAnalyzerLoadedAt(batch.loadedAt());
        run.setAnalyzerCompletedAt(batch.completedAt());
        run.setAnalyzerMessageCodes(join(batch.analyzerMessageCodes()));
        run.setSourceEventId(trimToNull(batch.sourceEventId()));

        for (MicroAstAnalyzerReading analyzerReading : batch.readings()) {
            appendAnalyzerReading(run, isolate, microCase, analyzerReading, performedBy);
        }
        if (Boolean.FALSE.equals(batch.qcPassed())) {
            run.setQcState("FAILED");
            run.setStatus(MicroAstRunStatus.QC_FAILED.name());
        } else {
            run.setQcState(Boolean.TRUE.equals(batch.qcPassed()) ? "PASSED" : "NOT_REPORTED");
            run.setStatus(MicroAstRunStatus.RESULTS_IN.name());
        }
        MicroAstRun updated = runDAO.update(run);
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_ANALYZER_RESULTS_RECEIVED, performedBy,
                "Analyzer AST results received", "{\"astRunId\":\"" + run.getId() + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstRun recordAnalyzerQcFailure(String runId, String instrumentQcReference, List<String> messageCodes,
            String sourceEventId, String performedBy) {
        MicroAstRun run = requireRun(runId);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        requireMutableRun(run, isolate.getCaseId());
        if (!MicroAstRunStatus.AWAITING_RESULTS.name().equals(run.getStatus())
                && !MicroAstRunStatus.RESULTS_IN.name().equals(run.getStatus())
                && !MicroAstRunStatus.QC_FAILED.name().equals(run.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_NOT_AWAITING_ANALYZER_RESULTS");
        }
        run.setInstrumentQcReference(trimToNull(instrumentQcReference));
        run.setAnalyzerMessageCodes(join(messageCodes));
        run.setSourceEventId(trimToNull(sourceEventId));
        run.setQcState("FAILED");
        run.setStatus(MicroAstRunStatus.QC_FAILED.name());
        MicroAstRun updated = runDAO.update(run);
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_ANALYZER_QC_FAILED, performedBy,
                "Analyzer AST QC failure received", "{\"astRunId\":\"" + runId + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstRun acknowledgeAnalyzerFlags(String runId, String reason, String performedBy) {
        MicroCaseServiceImpl.requireText(reason, "reason");
        MicroAstRun run = requireRun(runId);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireMutableRun(run, isolate.getCaseId());
        run.setAnalyzerFlagsAcknowledgedAt(MicroCaseServiceImpl.now());
        run.setAnalyzerFlagsAcknowledgedBy(performedBy);
        run.setAnalyzerFlagsAcknowledgementReason(reason.trim());
        MicroAstRun updated = runDAO.update(run);
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_ANALYZER_FLAGS_ACKNOWLEDGED, performedBy,
                "Analyzer AST flags acknowledged", "{\"astRunId\":\"" + runId + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstRun overrideQcFailure(String runId, String reason, String performedBy) {
        MicroCaseServiceImpl.requireText(reason, "reason");
        MicroAstRun run = requireRun(runId);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireMutableRun(run, isolate.getCaseId());
        if (!MicroAstRunStatus.QC_FAILED.name().equals(run.getStatus())) {
            throw new MicroAstConflictException("AST_QC_FAILURE_NOT_ACTIVE");
        }
        run.setQcState("OVERRIDDEN");
        run.setQcOverrideReason(reason.trim());
        run.setQcOverriddenAt(MicroCaseServiceImpl.now());
        run.setQcOverriddenBy(performedBy);
        run.setStatus(MicroAstRunStatus.RESULTS_IN.name());
        MicroAstRun updated = runDAO.update(run);
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_QC_OVERRIDDEN, performedBy,
                "Analyzer AST QC failure overridden", "{\"astRunId\":\"" + runId + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstRun invalidateAndRepeat(String runId, String reason, String analyzerCardId, String performingLabId,
            String referenceLabNumber, String performedBy) {
        requireAttemptReason(reason);
        var lab = MicroPerformingLab.of(organizations, performingLabId, referenceLabNumber);
        MicroAstRun source = requireRun(runId);
        MicroIsolate isolate = isolateDAO.get(source.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        requireMutableRun(source, isolate.getCaseId());
        if (!MicroAstRunStatus.QC_FAILED.name().equals(source.getStatus())
                && !MicroAstRunStatus.RESULTS_IN.name().equals(source.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_CANNOT_BE_INVALIDATED");
        }
        source.setStatus(MicroAstRunStatus.INVALIDATED.name());
        source.setReportable(false);
        runDAO.update(source);

        MicroAstRun repeat = copyRunForAttempt(source, MicroAstAttemptType.REPEAT, reason, performedBy);
        if (lab.performingLabId() != null)
            repeat.setAnalyzerInstrumentId(null);
        if (repeat.getAnalyzerInstrumentId() != null) {
            MicroCaseServiceImpl.requireText(analyzerCardId, "analyzerCardId");
            repeat.setAnalyzerCardId(analyzerCardId.trim());
        }
        repeat.setStatus(repeat.getAnalyzerInstrumentId() == null ? MicroAstRunStatus.IN_PROGRESS.name()
                : MicroAstRunStatus.AWAITING_RESULTS.name());
        repeat.setPerformingLabId(lab.performingLabId());
        repeat.setReferenceLabNumber(lab.referenceLabNumber());
        runDAO.insert(repeat);
        copyOrderedAntibiotics(source, repeat);
        var invalidated = JSON.createObjectNode().put("astRunId", runId).put("repeatRunId", repeat.getId());
        if (lab.performingLabId() != null)
            invalidated.setAll(lab.named(organizations));
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_RUN_INVALIDATED, performedBy,
                "AST run invalidated and repeated", invalidated.toString());
        return repeat;
    }

    @Override
    @Transactional
    public MicroAstRun cancelRun(String runId, String reason, String performedBy) {
        requireAttemptReason(reason);
        MicroAstRun run = requireRun(runId);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        requireMutableRun(run, isolate.getCaseId());
        if (!Set.of(MicroAstRunStatus.IN_PROGRESS.name(), MicroAstRunStatus.AWAITING_RESULTS.name())
                .contains(run.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_CANNOT_BE_CANCELLED");
        }
        run.setStatus(MicroAstRunStatus.CANCELLED.name());
        run.setReportable(false);
        MicroAstRun updated = runDAO.update(run);
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_RUN_CANCELLED, performedBy, reason.trim(),
                "{\"astRunId\":\"" + runId + "\"}");
        return updated;
    }

    @Override
    @Transactional
    public MicroAstReading markEnteredInError(String readingId, String reason, String performedBy) {
        MicroCaseServiceImpl.requireText(readingId, "readingId");
        requireAttemptReason(reason);
        MicroAstReading reading = readingDAO.get(readingId)
                .orElseThrow(() -> new IllegalArgumentException("AST reading not found"));
        requireNotMarked(reading);
        if (!"MANUAL_ENTRY".equals(reading.getSource())) {
            throw new MicroAstConflictException("AST_READING_FROM_ANALYZER");
        }
        MicroAstRun run = requireRun(reading.getAstRunId());
        requireUnreviewedRun(run);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        requireMutableRun(run, isolate.getCaseId());
        reading.setEnteredInErrorAt(MicroCaseServiceImpl.now());
        reading.setEnteredInErrorBy(performedBy);
        reading.setEnteredInErrorReason(reason.trim());
        MicroAstReading updated = readingDAO.update(reading);
        String agent = antibioticDAO.get(reading.getAntibioticId()).map(MicroAntibiotic::getDisplayName)
                .orElse(reading.getAntibioticId());
        String value = (reading.getRawText() != null ? reading.getRawText()
                : reading.getRawValue() == null ? "" : reading.getRawValue().toPlainString())
                + (reading.getUnits() == null || reading.getUnits().isBlank() ? "" : " " + reading.getUnits());
        try {
            recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_READING_ENTERED_IN_ERROR, performedBy,
                    MessageUtil.getMessage("microbiology.ast.enteredInError.note",
                            new Object[] { isolate.getIsolateLabel(), agent, value, reason.trim() }),
                    JSON.writeValueAsString(Map.of("isolateId", isolate.getId(), "astRunId", run.getId(), "readingId",
                            readingId, "antibioticId", reading.getAntibioticId())));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
        return updated;
    }

    @Override
    @Transactional
    public MicroAstRunAntibiotic markNotTested(String runId, String antibioticId, String reason, String note,
            String performedBy) {
        if (reason == null || !NOT_TESTED_REASONS.contains(reason))
            throw new IllegalArgumentException("AST_NOT_TESTED_REASON_REQUIRED");
        if ("OTHER".equals(reason) && trimToNull(note) == null)
            throw new IllegalArgumentException("AST_NOT_TESTED_NOTE_REQUIRED");
        MicroAstRun run = requireRun(runId);
        requireUnreviewedRun(run);
        MicroAstRunAntibiotic ordered = runAntibioticDAO.getByRunIdAndAntibioticId(runId, antibioticId)
                .orElseThrow(() -> new MicroAstConflictException("AST_ANTIBIOTIC_NOT_ORDERED"));
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        requireMutableRun(run, isolate.getCaseId());
        if (readingDAO.getByRunId(runId).stream().anyMatch(r -> antibioticId.equals(r.getAntibioticId())))
            throw new MicroAstConflictException("AST_AGENT_HAS_READING");
        ordered.setNotTestedReason(reason);
        ordered.setNotTestedNote(trimToNull(note));
        ordered.setNotTestedBy(performedBy);
        ordered.setNotTestedAt(MicroCaseServiceImpl.now());
        MicroAstRunAntibiotic updated = runAntibioticDAO.update(ordered);
        String label = MessageUtil.getMessage("microbiology.ast.notTestedReason." + reason);
        recordAgentActivity(isolate, run, antibioticId, MicroCaseActivityType.AST_AGENT_NOT_TESTED, performedBy,
                MessageUtil.getMessage("microbiology.ast.notTested.note", new Object[] { isolate.getIsolateLabel(),
                        agentName(antibioticId),
                        ordered.getNotTestedNote() == null ? label : label + ", " + ordered.getNotTestedNote() }));
        return updated;
    }

    private void clearNotTested(MicroAstRun run, MicroIsolate isolate, String antibioticId, String performedBy) {
        runAntibioticDAO.getByRunIdAndAntibioticId(run.getId(), antibioticId)
                .filter(ordered -> ordered.getNotTestedReason() != null).ifPresent(ordered -> {
                    ordered.setNotTestedReason(null);
                    ordered.setNotTestedNote(null);
                    ordered.setNotTestedBy(null);
                    ordered.setNotTestedAt(null);
                    runAntibioticDAO.update(ordered);
                    recordAgentActivity(isolate, run, antibioticId, MicroCaseActivityType.AST_AGENT_NOT_TESTED_CLEARED,
                            performedBy, MessageUtil.getMessage("microbiology.ast.notTestedCleared.note",
                                    new Object[] { isolate.getIsolateLabel(), agentName(antibioticId) }));
                });
    }

    private String agentName(String antibioticId) {
        return antibioticDAO.get(antibioticId).map(MicroAntibiotic::getDisplayName).orElse(antibioticId);
    }

    private void recordAgentActivity(MicroIsolate isolate, MicroAstRun run, String antibioticId,
            MicroCaseActivityType type, String performedBy, String note) {
        try {
            recordActivity(isolate.getCaseId(), type, performedBy, note, JSON.writeValueAsString(
                    Map.of("isolateId", isolate.getId(), "astRunId", run.getId(), "antibioticId", antibioticId)));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void requireNotMarked(MicroAstReading reading) {
        if (reading.getEnteredInErrorAt() != null) {
            throw new MicroAstConflictException("AST_READING_ENTERED_IN_ERROR");
        }
    }

    private void requireLiveReading(MicroAstReading reading) {
        if (readingDAO.getByRunId(reading.getAstRunId()).stream().noneMatch(r -> r.getId().equals(reading.getId()))) {
            throw new MicroAstConflictException("AST_READING_ENTERED_IN_ERROR");
        }
    }

    @Override
    @Transactional
    public MicroAstRun selectReportableRun(String runId, String performedBy) {
        MicroAstRun selected = requireRun(runId);
        MicroIsolate isolate = requireSelectable(selected, performedBy);
        for (MicroAstReading reading : reportChoices.latest(runId))
            reportChoices.select(selected.getIsolateId(), reading.getAntibioticId(), reading.getId(),
                    "Select validated attempt", performedBy);
        List<String> notTested = reportChoices.dropNotTested(selected, antibioticId -> true);
        synchronizeReportableRuns(selected.getIsolateId());
        String note = notTested.isEmpty() ? "Reportable AST attempt selected"
                : "Reportable AST attempt selected; not tested: "
                        + notTested.stream().map(this::agentName).collect(Collectors.joining(", "));
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_REPORTABLE_SELECTED, performedBy, note,
                "{\"astRunId\":\"" + selected.getId() + "\",\"notTestedAntibioticIds\":["
                        + notTested.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(",")) + "]}");
        return selected;
    }

    @Override
    @Transactional
    public void selectNotTested(String runId, String antibioticId, String reason, String performedBy) {
        MicroAstRun run = requireRun(runId);
        MicroIsolate isolate = requireSelectable(run, performedBy);
        MicroCaseServiceImpl.requireText(reason, "reason");
        if (reportChoices.dropNotTested(run, antibioticId::equals).isEmpty())
            throw new MicroAstConflictException("AST_REPORT_NOTHING_TO_DROP");
        synchronizeReportableRuns(isolate.getId());
        recordAgentActivity(isolate, run, antibioticId, MicroCaseActivityType.AST_REPORTABLE_SELECTED, performedBy,
                "Reportable AST attempt selected; not tested: " + agentName(antibioticId) + "; reason: "
                        + reason.trim());
    }

    private MicroIsolate requireSelectable(MicroAstRun run, String performedBy) {
        if (!MicroAstRunStatus.REVIEWED.name().equals(run.getStatus()))
            throw new MicroAstConflictException("REPORTABLE_AST_RUN_MUST_BE_REVIEWED");
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireMutableCase(isolate.getCaseId());
        return isolate;
    }

    @Override
    @Transactional
    public MicroAstRunAntibiotic setReported(String runId, String antibioticId, boolean reported, String performedBy) {
        MicroAstRun run = requireRun(runId);
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        requireOpenRun(run);
        MicroAstRunAntibiotic ordered = runAntibioticDAO.getByRunIdAndAntibioticId(runId, antibioticId)
                .orElseThrow(() -> new MicroAstConflictException("AST_ANTIBIOTIC_NOT_ORDERED"));
        if (reported && latestReadings(runId).stream().anyMatch(
                reading -> antibioticId.equals(reading.getAntibioticId()) && needsBreakpointOverride(reading)))
            throw new MicroAstConflictException("AST_NO_BREAKPOINT_UNRESOLVED");
        ordered.setReported(reported);
        ordered.setReportManual(true);
        MicroAstRunAntibiotic updated = runAntibioticDAO.update(ordered);
        String agent = antibioticDAO.get(antibioticId).map(MicroAntibiotic::getDisplayName).orElse(antibioticId);
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.REPORT_CHOICE_CHANGED, performedBy, agent
                + (reported ? ": changed from not reported to reported" : ": changed from reported to not reported"),
                "{\"astRunId\":\"" + runId + "\",\"antibioticId\":\"" + antibioticId + "\",\"reported\":" + reported
                        + "}");
        return updated;
    }

    @Override
    @Transactional
    public void resetReportDefaults(String isolateId, String performedBy) {
        MicroCaseServiceImpl.requireText(isolateId, "isolateId");
        MicroIsolate isolate = isolateDAO.get(isolateId)
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), performedBy,
                org.openelisglobal.common.constants.Constants.ROLE_RESULTS,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        for (MicroAstRun run : runDAO.getByIsolateId(isolateId)) {
            Map<String, MicroAstReading> latest = latestReadings(run.getId()).stream()
                    .collect(Collectors.toMap(MicroAstReading::getAntibioticId, reading -> reading));
            for (MicroAstRunAntibiotic ordered : runAntibioticDAO.getByRunId(run.getId())) {
                ordered.setReportManual(false);
                ordered.setReported(
                        defaultReported(run, ordered.getReportBehavior(), latest.get(ordered.getAntibioticId())));
                runAntibioticDAO.update(ordered);
            }
        }
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.REPORT_CHOICE_CHANGED, performedBy,
                "Report choices reset to defaults", "{\"isolateId\":\"" + isolateId + "\"}");
    }

    @Override
    @Transactional
    public void reapplyReportingRules(String antibioticId, String performedBy) {
        Set<String> changedCaseIds = new LinkedHashSet<>();
        for (MicroAstRunAntibiotic ordered : runAntibioticDAO.getByAntibioticIdForCasesNotFinalReleased(antibioticId)) {
            MicroAstRun run = runDAO.get(ordered.getAstRunId()).orElse(null);
            if (run == null || !reapplyReportingRule(run, ordered)) {
                continue;
            }
            MicroIsolate isolate = isolateDAO.get(run.getIsolateId()).orElse(null);
            if (isolate != null) {
                changedCaseIds.add(isolate.getCaseId());
            }
        }
        for (String caseId : changedCaseIds) {
            recordActivity(caseId, MicroCaseActivityType.REPORT_CHOICE_CHANGED, performedBy,
                    "Report choices updated by a reporting rule change", "{\"antibioticId\":\"" + antibioticId + "\"}");
        }
    }

    @Override
    @Transactional
    public void reapplyRulesForIsolate(String isolateId, String performedBy) {
        MicroCaseServiceImpl.requireText(isolateId, "isolateId");
        MicroIsolate isolate = isolateDAO.get(isolateId).orElse(null);
        if (isolate == null) {
            return;
        }
        MicroCase microCase = caseDAO.get(isolate.getCaseId()).orElse(null);
        if (microCase != null
                && MicroCaseFinalReleaseState.FINAL_RELEASED.name().equals(microCase.getFinalReleaseState())) {
            return;
        }
        for (MicroAstRun run : runDAO.getByIsolateId(isolateId)) {
            if (Set.of("REVIEWED", "INVALIDATED", "RERUN_REQUIRED", "CANCELLED").contains(run.getStatus())) {
                continue;
            }
            for (MicroAstReading reading : latestReadings(run.getId())) {
                if (reading.getOverrideRuleId() != null) {
                    String reason = "Expert rule no longer applies after re-identification";
                    recordOverrideEvent(reading.getId(), MicroAstOverrideAction.REVERT,
                            reading.getOverrideInterpretation(), reading.getInterpretation(), reason, performedBy,
                            reading.getOverrideRuleId(), reading.getOverrideRuleVersion());
                    reading.setOverrideInterpretation(null);
                    reading.setOverrideReason(null);
                    reading.setOverrideRuleId(null);
                    reading.setOverrideRuleVersion(null);
                    readingDAO.update(reading);
                    recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_READING_OVERRIDDEN, performedBy,
                            reason, "{\"readingId\":\"" + reading.getId() + "\"}");
                }
                applyInterpretationRule(run, isolate, reading, performedBy);
            }
        }
        boolean changed = false;
        for (MicroAstRun run : runDAO.getByIsolateId(isolateId)) {
            for (MicroAstRunAntibiotic ordered : runAntibioticDAO.getByRunId(run.getId())) {
                changed |= reapplyReportingRule(run, ordered);
            }
        }
        if (changed) {
            recordActivity(isolate.getCaseId(), MicroCaseActivityType.REPORT_CHOICE_CHANGED, performedBy,
                    "Report choices updated after re-identification", "{\"isolateId\":\"" + isolateId + "\"}");
        }
    }

    private boolean reapplyReportingRule(MicroAstRun run, MicroAstRunAntibiotic ordered) {
        String antibioticId = ordered.getAntibioticId();
        var rule = findReportingRule(run, antibioticId);
        String reportBehavior = reportBehavior(rule);
        ordered.setReportBehavior(reportBehavior);
        ordered.setReportRuleId(rule.map(MicroReportingRule::getId).orElse(null));
        boolean changed = false;
        if (!ordered.isReportManual()) {
            MicroAstReading reading = latestReadings(run.getId()).stream()
                    .filter(latest -> antibioticId.equals(latest.getAntibioticId())).findFirst().orElse(null);
            boolean reported = defaultReported(run, reportBehavior, reading);
            changed = reported != ordered.isReported();
            ordered.setReported(reported);
        }
        runAntibioticDAO.update(ordered);
        return changed;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstRun> getRunsForIsolate(String isolateId) {
        return runDAO.getByIsolateId(isolateId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstReading> getReadingsForRun(String runId) {
        return readingDAO.getByRunId(runId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstReading> getReadingHistoryForRun(String runId) {
        return readingDAO.getAllByRunId(runId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstRunAntibiotic> getOrderedAntibioticsForRun(String runId) {
        return runAntibioticDAO.getByRunId(runId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstPanelAntibiotic> getPanelAntibiotics(String panelId) {
        MicroCaseServiceImpl.requireText(panelId, "panelId");
        return panelAntibioticDAO.getByPanelId(panelId);
    }

    private void snapshotPanelAntibiotics(MicroAstRun run, String panelId) {
        snapshotOrderedAntibiotics(run, resolveOrderedAntibiotics(panelId, null).antibiotics);
    }

    private void requireCompleteOrderedResults(String runId) {
        List<MicroAstRunAntibiotic> ordered = runAntibioticDAO.getByRunId(runId);
        if (ordered.isEmpty()) {
            throw new MicroAstConflictException("AST_ORDERED_RESULTS_INCOMPLETE");
        }
        Set<String> enteredAntibioticIds = readingDAO.getByRunId(runId).stream().map(MicroAstReading::getAntibioticId)
                .collect(Collectors.toSet());
        if (ordered.stream().anyMatch(agent -> agent.getNotTestedReason() == null
                && !enteredAntibioticIds.contains(agent.getAntibioticId()))) {
            throw new MicroAstConflictException("AST_ORDERED_RESULTS_INCOMPLETE");
        }
    }

    private void requireReviewableLifecycle(MicroAstRun run) {
        if (MicroAstRunStatus.QC_FAILED.name().equals(run.getStatus()) || "FAILED".equals(run.getQcState())) {
            throw new MicroAstConflictException("AST_QC_FAILURE_UNRESOLVED");
        }
        if (MicroAstRunStatus.AWAITING_RESULTS.name().equals(run.getStatus())) {
            throw new MicroAstConflictException("AST_ANALYZER_RESULTS_PENDING");
        }
        if (!MicroAstRunStatus.IN_PROGRESS.name().equals(run.getStatus())
                && !MicroAstRunStatus.RESULTS_IN.name().equals(run.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_NOT_REVIEWABLE");
        }
    }

    private void requireResolvedAnalyzerFlags(MicroAstRun run, List<MicroAstReading> latestReadings) {
        if (run.getAnalyzerExpertFlags() != null && !run.getAnalyzerExpertFlags().isBlank()
                && run.getAnalyzerFlagsAcknowledgedAt() == null) {
            throw new MicroAstConflictException("AST_ANALYZER_FLAGS_UNRESOLVED");
        }
        Set<String> unreported = runAntibioticDAO.getByRunId(run.getId()).stream()
                .filter(ordered -> !ordered.isReported()).map(MicroAstRunAntibiotic::getAntibioticId)
                .collect(Collectors.toSet());
        if (latestReadings.stream().filter(reading -> !unreported.contains(reading.getAntibioticId()))
                .anyMatch(MicroAstServiceImpl::needsBreakpointOverride)) {
            throw new MicroAstConflictException("AST_NO_BREAKPOINT_UNRESOLVED");
        }
        if (latestReadings.stream().anyMatch(this::hasUnresolvedInstrumentMismatch)) {
            throw new MicroAstConflictException("AST_INSTRUMENT_INTERPRETATION_MISMATCH");
        }
        if (run.getAnalyzerFlagsAcknowledgedAt() == null
                && latestReadings.stream().anyMatch(MicroAstReading::contradictsExpertRule)) {
            throw new MicroAstConflictException("AST_INTRINSIC_RESISTANCE_UNVERIFIED");
        }
    }

    private static boolean needsBreakpointOverride(MicroAstReading reading) {
        return ("NONE".equals(reading.getMatchedBy())
                || MicroAstInterpretation.NO_BREAKPOINT.name().equals(reading.getInterpretation()))
                && (reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank());
    }

    private boolean hasUnresolvedInstrumentMismatch(MicroAstReading reading) {
        return reading.getInstrumentInterpretation() != null && !reading.getInstrumentInterpretation().isBlank()
                && !reading.getInstrumentInterpretation().equals(reading.getInterpretation())
                && (reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank());
    }

    @Override
    public List<MicroAstReading> latestReadings(String runId) {
        Map<String, MicroAstReading> latestByAntibiotic = new HashMap<>();
        Comparator<MicroAstReading> revisionOrder = Comparator.comparingLong(MicroAstReading::getEntrySequence)
                .thenComparing(MicroAstReading::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(MicroAstReading::getId, Comparator.nullsFirst(Comparator.naturalOrder()));
        for (MicroAstReading reading : readingDAO.getByRunId(runId)) {
            latestByAntibiotic.merge(reading.getAntibioticId(), reading,
                    (current, candidate) -> revisionOrder.compare(candidate, current) > 0 ? candidate : current);
        }
        return List.copyOf(latestByAntibiotic.values());
    }

    private MicroAstInterpretation interpretReading(MicroAstRun run, MicroBreakpointRule rule, MicroAstMethod method,
            BigDecimal rawValue) {
        String standardId = run.getBreakpointStandardId();
        MicroBreakpointStandard standard = standardId == null || standardId.isBlank()
                ? breakpointService.getActiveStandard(defaultBreakpointAuthority, defaultBreakpointVersion)
                : breakpointService.getStandard(standardId);
        boolean whonetRule = rule != null && rule.getOrganismCodeType() != null;
        if (standard != null && ("CLSI".equals(standard.getAuthority()) || whonetRule)) {
            return interpretationService.interpret(rule, method, rawValue, standard.getAuthority());
        }
        return interpretationService.interpret(rule, method, rawValue);
    }

    private void appendAnalyzerReading(MicroAstRun run, MicroIsolate isolate, MicroCase microCase,
            MicroAstAnalyzerReading analyzerReading, String performedBy) {
        MicroCaseServiceImpl.requireText(analyzerReading.antibioticId(), "antibioticId");
        if (runAntibioticDAO.getByRunIdAndAntibioticId(run.getId(), analyzerReading.antibioticId()).isEmpty()) {
            throw new MicroAstConflictException("AST_ANTIBIOTIC_NOT_ORDERED");
        }
        MicroAstMethod method = measurementTypeFor(run);
        MicroBreakpointRule rule = findRule(run, isolate, microCase, analyzerReading.antibioticId(), method);
        MicroAstReading reading = new MicroAstReading();
        reading.setAstRunId(run.getId());
        reading.setAntibioticId(analyzerReading.antibioticId());
        reading.setMethod(method.name());
        reading.setRawValue(analyzerReading.rawValue());
        reading.setRawText(analyzerReading.rawValue() == null ? null : analyzerReading.rawValue().toPlainString());
        reading.setInterpretation(interpretReading(run, rule, method, analyzerReading.rawValue()).name());
        reading.setBreakpointRuleId(rule == null ? null : rule.getId());
        reading.setSource("ANALYZER_AUTO");
        reading.setMatchedBy(matchedBy(rule));
        reading.setUnits(firstNonBlank(analyzerReading.units(), defaultUnits(method)));
        reading.setInstrumentInterpretation(validInterpretation(analyzerReading.instrumentInterpretation()));
        reading.setAnalyzerResultReference(trimToNull(analyzerReading.analyzerResultReference()));
        reading.setCreatedAt(MicroCaseServiceImpl.now());
        reading.setCreatedBy(performedBy);
        reading.setEntrySequence(readingDAO.getAllByRunId(reading.getAstRunId()).stream()
                .mapToLong(MicroAstReading::getEntrySequence).max().orElse(0) + 1);
        readingDAO.insert(reading);
        clearNotTested(run, isolate, reading.getAntibioticId(), performedBy);
        applyInterpretationRule(run, isolate, reading, performedBy);
        applyReportDefault(run, reading.getAntibioticId(), effectiveInterpretation(reading));
    }

    /** The reading is kept as plain text too, so its exponent must be small. */
    private static void requireBoundedRawValue(BigDecimal rawValue) {
        if (rawValue != null && !BoundedDecimal.isBounded(rawValue)) {
            throw new IllegalArgumentException("AST_RAW_VALUE_INVALID");
        }
    }

    private String validInterpretation(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return MicroAstInterpretation.valueOf(value.trim()).name();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("AST_INSTRUMENT_INTERPRETATION_INVALID");
        }
    }

    private MicroAstRun copyRunForAttempt(MicroAstRun source, MicroAstAttemptType attemptType, String reason,
            String performedBy) {
        MicroAstRun repeat = new MicroAstRun();
        repeat.setIsolateId(source.getIsolateId());
        repeat.setPanelId(source.getPanelId());
        repeat.setPanelVersion(source.getPanelVersion());
        repeat.setPanelProvenance(source.getPanelProvenance());
        repeat.setPanelAdjustmentReason(source.getPanelAdjustmentReason());
        repeat.setBreakpointStandardId(source.getBreakpointStandardId());
        repeat.setBreakpointVersion(source.getBreakpointVersion());
        repeat.setClinicalContext(source.getClinicalContext());
        repeat.setAttemptType(attemptType.name());
        repeat.setSourceRunId(source.getId());
        repeat.setAttemptReason(reason.trim());
        repeat.setTechnique(source.getTechnique());
        repeat.setMethod(source.getMethod());
        repeat.setAnalyzerInstrumentId(source.getAnalyzerInstrumentId());
        repeat.setAnalyzerCardId(null);
        repeat.setReportable(false);
        repeat.setStartedAt(MicroCaseServiceImpl.now());
        repeat.setStartedBy(performedBy);
        return repeat;
    }

    private String join(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.stream().map(MicroAstServiceImpl::trimToNull).filter(value -> value != null)
                .collect(Collectors.joining("|"));
    }

    private static String firstNonBlank(String preferred, String fallback) {
        String normalized = trimToNull(preferred);
        return normalized == null ? trimToNull(fallback) : normalized;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void snapshotOrderedAntibiotics(MicroAstRun run, List<OrderedAntibiotic> antibiotics) {
        for (OrderedAntibiotic source : antibiotics) {
            var rule = findReportingRule(run, source.antibioticId);
            String reportBehavior = reportBehavior(rule);
            MicroAstRunAntibiotic ordered = new MicroAstRunAntibiotic();
            ordered.setAstRunId(run.getId());
            ordered.setAntibioticId(source.antibioticId);
            ordered.setDisplayOrder(source.displayOrder);
            ordered.setReportBehavior(reportBehavior);
            ordered.setReportRuleId(rule.map(MicroReportingRule::getId).orElse(null));
            ordered.setDiskContent(source.diskContent);
            ordered.setReported(defaultReported(reportBehavior, null));
            runAntibioticDAO.insert(ordered);
        }
    }

    private void copyOrderedAntibiotics(MicroAstRun source, MicroAstRun target) {
        List<MicroAstRunAntibiotic> sourceRows = runAntibioticDAO.getByRunId(source.getId());
        if (sourceRows.isEmpty()) {
            snapshotPanelAntibiotics(target, source.getPanelId());
            return;
        }
        for (MicroAstRunAntibiotic sourceRow : sourceRows) {
            MicroAstRunAntibiotic ordered = new MicroAstRunAntibiotic();
            ordered.setAstRunId(target.getId());
            ordered.setAntibioticId(sourceRow.getAntibioticId());
            ordered.setDisplayOrder(sourceRow.getDisplayOrder());
            ordered.setReportBehavior(sourceRow.getReportBehavior());
            ordered.setReportRuleId(sourceRow.getReportRuleId());
            ordered.setDiskContent(sourceRow.getDiskContent());
            ordered.setReported(sourceRow.isReported());
            ordered.setReportManual(sourceRow.isReportManual());
            runAntibioticDAO.insert(ordered);
        }
    }

    private List<MicroAstRunAntibiotic> resolveRepeatOrder(MicroAstRun source, List<String> requestedAntibioticIds) {
        List<MicroAstRunAntibiotic> sourceRows = runAntibioticDAO.getByRunId(source.getId());
        if (requestedAntibioticIds == null || requestedAntibioticIds.isEmpty()) {
            return sourceRows;
        }
        List<String> requested = normalizeOrderedAntibioticIds(requestedAntibioticIds);
        Set<String> requestedSet = Set.copyOf(requested);
        List<MicroAstRunAntibiotic> selected = sourceRows.stream()
                .filter(row -> requestedSet.contains(row.getAntibioticId())).toList();
        if (selected.size() != requested.size()) {
            throw new MicroAstConflictException("AST_REPEAT_ANTIBIOTIC_NOT_IN_SOURCE");
        }
        return selected;
    }

    private void snapshotRepeatOrder(MicroAstRun source, MicroAstRun target, List<MicroAstRunAntibiotic> scopedOrder) {
        if (scopedOrder.isEmpty()) {
            snapshotPanelAntibiotics(target, source.getPanelId());
            return;
        }
        for (MicroAstRunAntibiotic sourceRow : scopedOrder) {
            MicroAstRunAntibiotic ordered = new MicroAstRunAntibiotic();
            ordered.setAstRunId(target.getId());
            ordered.setAntibioticId(sourceRow.getAntibioticId());
            ordered.setDisplayOrder(sourceRow.getDisplayOrder());
            ordered.setReportBehavior(sourceRow.getReportBehavior());
            ordered.setReportRuleId(sourceRow.getReportRuleId());
            ordered.setDiskContent(sourceRow.getDiskContent());
            ordered.setReported(sourceRow.isReported());
            ordered.setReportManual(sourceRow.isReportManual());
            runAntibioticDAO.insert(ordered);
        }
    }

    /**
     * Resolves the breakpoint standard to interpret against: the run's snapshotted
     * choice when present, otherwise the configured default so runs started before
     * this field existed, or without an explicit choice, keep working.
     */
    private MicroBreakpointRule findRule(MicroAstRun run, MicroIsolate isolate, MicroCase microCase,
            String antibioticId, MicroAstMethod method) {
        String standardId = run.getBreakpointStandardId();
        if (standardId == null || standardId.trim().isEmpty()) {
            MicroBreakpointStandard standard = breakpointService.getActiveStandard(defaultBreakpointAuthority,
                    defaultBreakpointVersion);
            if (standard == null) {
                return null;
            }
            standardId = standard.getId();
        }
        var organism = isolate.getOrganismId() == null ? null : organismDAO.get(isolate.getOrganismId()).orElse(null);
        boolean ntm = organism != null && "NTM".equals(organism.getSusceptibilityProtocol());
        Set<String> organismGroups = organism == null || ntm ? Set.of() : labGroups(organism);
        String specimenTypeId = null;
        String specimenCode = null;
        if (microCase.getSampleItemId() != null) {
            SampleItem sampleItem = sampleItemService.getData(microCase.getSampleItemId());
            specimenTypeId = sampleItem == null ? null : sampleItemService.getTypeOfSampleId(sampleItem);
            specimenCode = sampleItem == null || sampleItem.getTypeOfSample() == null ? null
                    : sampleItem.getTypeOfSample().getWhonetCode();
        }
        String technique = run.getTechnique();
        if (technique != null && !technique.isBlank() && !MicroAstTechnique.valueOf(technique).isLegacyUnspecified()) {
            MicroBreakpointRule techniqueRule = findContextRule(run, standardId, isolate.getOrganismId(),
                    organismGroups, antibioticId, technique, specimenTypeId, method.name());
            if (techniqueRule != null && (!ntm || isolate.getOrganismId().equals(techniqueRule.getOrganismId()))) {
                return techniqueRule;
            }
        }
        var rule = findContextRule(run, standardId, isolate.getOrganismId(), organismGroups, antibioticId,
                method.name(), specimenTypeId, method.name());
        if (rule == null && !ntm) {
            return breakpointService.findWhonetBreakpointRule(standardId, isolate.getOrganismId(), antibioticId,
                    method.name(), diskContent(run, antibioticId, method.name()), specimenCode,
                    run.getClinicalContext());
        }
        return rule != null && ntm && !isolate.getOrganismId().equals(rule.getOrganismId()) ? null : rule;
    }

    private MicroBreakpointRule findContextRule(MicroAstRun run, String standardId, String organismId,
            Set<String> organismGroups, String antibioticId, String method, String specimenTypeId,
            String breakpointType) {
        String diskContent = diskContent(run, antibioticId, breakpointType);
        if (run.getClinicalContext() == null && diskContent == null)
            return breakpointService.findBreakpointRule(standardId, organismId, organismGroups, antibioticId, method,
                    specimenTypeId, breakpointType);
        return breakpointService.findContextualBreakpointRule(standardId, organismId, organismGroups, antibioticId,
                method, specimenTypeId, breakpointType, run.getClinicalContext(), diskContent);
    }

    // A zone breakpoint applies only to the disk content recorded for this drug on
    // the run.
    private String diskContent(MicroAstRun run, String antibioticId, String breakpointType) {
        return "ZONE".equals(breakpointType)
                ? runAntibioticDAO.getByRunIdAndAntibioticId(run.getId(), antibioticId)
                        .map(MicroAstRunAntibiotic::getDiskContent).orElse(null)
                : null;
    }

    private String matchedBy(MicroBreakpointRule rule) {
        if (rule == null) {
            return "NONE";
        }
        if (rule.getSpecimenTypeId() != null && !rule.getSpecimenTypeId().isBlank()) {
            return "SPECIMEN";
        }
        if (rule.getOrganismId() != null && !rule.getOrganismId().isBlank()) {
            return "ORGANISM";
        }
        if (rule.getOrganismGroup() != null && !rule.getOrganismGroup().isBlank()) {
            return "GROUP";
        }
        if ("WHONET_ORG_CODE".equals(rule.getOrganismCodeType())) {
            return "ORGANISM";
        }
        if (rule.getOrganismCodeType() != null && !"ALL".equals(rule.getOrganismCodeType())) {
            return "GROUP";
        }
        return "STANDARD";
    }

    private String defaultUnits(MicroAstMethod method) {
        return MicroAstMethod.ZONE.equals(method) ? "mm" : "mg/L";
    }

    private void applyReportDefault(MicroAstRun run, String antibioticId, String interpretation) {
        MicroAstRunAntibiotic ordered = runAntibioticDAO.getByRunIdAndAntibioticId(run.getId(), antibioticId)
                .orElse(null);
        if (ordered == null || ordered.isReportManual()) {
            return;
        }
        ordered.setReported(defaultReported(ordered.getReportBehavior(), interpretation));
        runAntibioticDAO.update(ordered);
    }

    private static String reportBehavior(java.util.Optional<MicroReportingRule> rule) {
        return rule.map(MicroReportingRule::getReportBehavior).orElse("ALWAYS");
    }

    private static boolean defaultReported(MicroAstRun run, String reportBehavior, MicroAstReading reading) {
        if (reading == null) {
            return defaultReported(reportBehavior, null);
        }
        return !(MicroAstRunStatus.REVIEWED.name().equals(run.getStatus()) && needsBreakpointOverride(reading))
                && defaultReported(reportBehavior, MicroAstReportChoiceService.interpretation(reading));
    }

    static boolean defaultReported(String reportBehavior, String interpretation) {
        if ("DONT_REPORT".equals(reportBehavior)) {
            return false;
        }
        if ("SUPPRESS_UNLESS_RESISTANT".equals(reportBehavior)) {
            return MicroAstInterpretation.RESISTANT.name().equals(interpretation);
        }
        if ("CASCADE".equals(reportBehavior)) {
            return false;
        }
        return true;
    }

    private static Set<String> labGroups(MicroOrganism organism) {
        return Set.copyOf(organism.getLabGroups());
    }

    private java.util.Optional<MicroReportingRule> findReportingRule(MicroAstRun run, String antibioticId) {
        MicroIsolate isolate = isolateDAO.get(run.getIsolateId()).orElse(null);
        if (isolate == null || isolate.getOrganismId() == null) {
            return java.util.Optional.empty();
        }
        MicroOrganism organism = organismDAO.get(isolate.getOrganismId()).orElse(null);
        if (organism == null) {
            return java.util.Optional.empty();
        }
        MicroCase microCase = caseDAO.get(isolate.getCaseId()).orElse(null);
        String sampleTypeId = null;
        if (microCase != null && microCase.getSampleItemId() != null) {
            SampleItem sampleItem = sampleItemService.getData(microCase.getSampleItemId());
            sampleTypeId = sampleItem == null ? null : sampleItemService.getTypeOfSampleId(sampleItem);
        }
        return reportingRuleDAO.findBest(antibioticId, isolate.getOrganismId(), labGroups(organism), sampleTypeId,
                run.getClinicalContext(), microCase == null || microCase.getSampleId() == null ? List.of()
                        : caseContext.requestingLocationIds(microCase.getSampleId()));
    }

    @Override
    @Transactional(readOnly = true)
    public MicroReportingRulePreviewResultForm previewReportingRules(MicroReportingRulePreviewForm request) {
        MicroOrganism organism = java.util.Optional.ofNullable(trimToNull(request.organismId)).flatMap(organismDAO::get)
                .orElseThrow(() -> new IllegalArgumentException("REPORTING_RULE_PREVIEW_ORGANISM_REQUIRED"));
        String organismId = organism.getId();
        Set<String> organismGroups = labGroups(organism);
        String clinicalContext = MicroBreakpointClinicalContext.validate(request.clinicalContext);
        String sampleTypeId = trimToNull(request.sampleTypeId);
        List<String> locationIds = java.util.Optional.ofNullable(trimToNull(request.locationId))
                .map(organizationService::getOrganizationById)
                .map(location -> location.getOrganization() == null ? List.of(location.getId())
                        : List.of(location.getId(), location.getOrganization().getId()))
                .orElse(List.of());
        String defaultPanelId = MicroAstPanelAssignmentService.defaultPanelId(organism);
        MicroReportingRulePreviewResultForm result = new MicroReportingRulePreviewResultForm();
        result.defaultPanelName = defaultPanelId == null ? null
                : panelDAO.get(defaultPanelId).map(MicroAstPanel::getName).orElse(null);
        List<MicroReportingRulePreviewForm.Reading> readings = request.readings == null ? List.of() : request.readings;
        for (MicroReportingRulePreviewForm.Reading reading : readings) {
            String antibioticId = reading == null ? null : trimToNull(reading.antibioticId);
            if (antibioticId == null) {
                continue;
            }
            MicroReportingRulePreviewResultForm.Row row = new MicroReportingRulePreviewResultForm.Row();
            row.antibioticId = antibioticId;
            row.antibioticName = antibioticDAO.get(antibioticId).map(MicroAntibiotic::getDisplayName)
                    .orElse(antibioticId);
            row.measured = reading.interpretation;
            row.interpretation = reading.interpretation;
            interpretationRuleDAO.findBest(antibioticId, organismId, organismGroups)
                    .filter(rule -> rule.getInterpretation() != null
                            && !rule.getInterpretation().equals(reading.interpretation))
                    .ifPresent(rule -> {
                        row.interpretation = rule.getInterpretation();
                        row.expertRule = expertRuleReason(organism, antibioticId, row.antibioticName,
                                rule.getVersion());
                    });
            var reportingRule = reportingRuleDAO.findBest(antibioticId, organismId, organismGroups, sampleTypeId,
                    clinicalContext, locationIds);
            row.reportBehavior = reportBehavior(reportingRule);
            if (reportingRule.isPresent()) {
                MicroReportingRule rule = reportingRule.get();
                row.reportRuleId = rule.getId();
                row.note = rule.noteFor(row.interpretation);
            }
            row.reported = defaultReported(row.reportBehavior, row.interpretation);
            result.rows.add(row);
        }
        return result;
    }

    private void applyInterpretationRule(MicroAstRun run, MicroIsolate isolate, MicroAstReading reading,
            String performedBy) {
        if (isolate == null || isolate.getOrganismId() == null) {
            return;
        }
        MicroOrganism organism = organismDAO.get(isolate.getOrganismId()).orElse(null);
        if (organism == null) {
            return;
        }
        MicroInterpretationRule rule = interpretationRuleDAO
                .findBest(reading.getAntibioticId(), isolate.getOrganismId(), labGroups(organism)).orElse(null);
        if (rule == null || rule.getInterpretation() == null
                || rule.getInterpretation().equals(reading.getInterpretation())) {
            return;
        }
        String reason = expertRuleReason(organism, reading.getAntibioticId(),
                antibioticDAO.get(reading.getAntibioticId()).map(MicroAntibiotic::getDisplayName).orElse(null),
                rule.getVersion());
        reading.setOverrideInterpretation(rule.getInterpretation());
        reading.setOverrideReason(reason);
        reading.setOverrideRuleId(rule.getId());
        reading.setOverrideRuleVersion(rule.getVersion());
        if (reading.contradictsExpertRule()) {
            run.setAnalyzerFlagsAcknowledgedAt(null);
            run.setAnalyzerFlagsAcknowledgedBy(null);
            run.setAnalyzerFlagsAcknowledgementReason(null);
            runDAO.update(run);
        }
        readingDAO.update(reading);
        recordOverrideEvent(reading.getId(), MicroAstOverrideAction.OVERRIDE, reading.getInterpretation(),
                rule.getInterpretation(), reason, performedBy, rule.getId(), rule.getVersion());
        recordActivity(isolate.getCaseId(), MicroCaseActivityType.AST_READING_OVERRIDDEN, performedBy, reason,
                "{\"readingId\":\"" + reading.getId() + "\",\"ruleId\":\"" + rule.getId() + "\"}");
    }

    static String expertRuleReason(MicroOrganism organism, String antibioticId, String antibioticDisplayName,
            int ruleVersion) {
        String organismLabel = firstNonBlank(organism.getDisplayName(), organism.getOrganismGroup());
        String antibioticLabel = firstNonBlank(antibioticDisplayName, antibioticId);
        return "Expert rule: " + organismLabel + ", " + antibioticLabel + " always R (v" + ruleVersion + ")";
    }

    private String effectiveInterpretation(MicroAstReading reading) {
        return reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank()
                ? reading.getInterpretation()
                : reading.getOverrideInterpretation();
    }

    private void recordOverrideEvent(String readingId, MicroAstOverrideAction action, String fromInterpretation,
            String toInterpretation, String reason, String performedBy, String ruleId) {
        recordOverrideEvent(readingId, action, fromInterpretation, toInterpretation, reason, performedBy, ruleId, null);
    }

    private void recordOverrideEvent(String readingId, MicroAstOverrideAction action, String fromInterpretation,
            String toInterpretation, String reason, String performedBy, String ruleId, Integer ruleVersion) {
        MicroCaseServiceImpl.requireText(performedBy, "performedBy");
        MicroAstOverrideEvent event = new MicroAstOverrideEvent();
        event.setReadingId(readingId);
        event.setAction(action.name());
        event.setFromInterpretation(fromInterpretation);
        event.setToInterpretation(toInterpretation);
        event.setReason(reason.trim());
        event.setPerformedAt(MicroCaseServiceImpl.now());
        event.setPerformedBy(performedBy);
        event.setRuleId(ruleId);
        event.setRuleVersion(ruleVersion);
        overrideEventDAO.insert(event);
    }

    private MicroAstRun requireRun(String runId) {
        MicroCaseServiceImpl.requireText(runId, "runId");
        return runDAO.get(runId).orElseThrow(() -> new IllegalArgumentException("AST run not found"));
    }

    private MicroAstMethod measurementTypeFor(MicroAstRun run) {
        if (run.getTechnique() != null && !run.getTechnique().isBlank()) {
            MicroAstMethod derived = MicroAstTechnique.valueOf(run.getTechnique()).measurementType();
            if (run.getMethod() != null && !run.getMethod().isBlank() && !derived.name().equals(run.getMethod())) {
                throw new MicroAstConflictException("AST_RUN_TECHNIQUE_MEASUREMENT_MISMATCH");
            }
            if (run.getMethod() == null || run.getMethod().isBlank()) {
                run.setMethod(derived.name());
                runDAO.update(run);
            }
            return derived;
        }
        if (run.getMethod() == null || run.getMethod().isBlank()) {
            throw new MicroAstConflictException("AST_RUN_MEASUREMENT_TYPE_REQUIRED");
        }
        return MicroAstMethod.valueOf(run.getMethod());
    }

    private void requireAttemptReason(String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("AST_ATTEMPT_REASON_REQUIRED");
        }
    }

    private PanelSelection resolvePanel(MicroOrganism organism, String requestedPanelId) {
        String orderedPanelId = MicroAstPanelAssignmentService.defaultPanelId(organism);
        String selectedPanelId = requestedPanelId == null || requestedPanelId.isBlank() ? orderedPanelId
                : requestedPanelId;
        if (selectedPanelId == null || selectedPanelId.isBlank()) {
            throw new IllegalStateException("AST_ORDERED_PANEL_REQUIRED");
        }
        MicroAstPanel panel = panelDAO.get(selectedPanelId)
                .orElseThrow(() -> new IllegalArgumentException("AST_PANEL_NOT_FOUND"));
        boolean adjusted = orderedPanelId == null || !orderedPanelId.equals(selectedPanelId);
        return new PanelSelection(panel, adjusted);
    }

    private OrderedSelection resolveOrderedAntibiotics(String panelId, List<String> requestedAntibioticIds) {
        List<MicroAstPanelAntibiotic> panelRows = panelAntibioticDAO.getByPanelId(panelId);
        if (panelRows.isEmpty()) {
            throw new IllegalStateException("AST_PANEL_HAS_NO_ANTIBIOTICS");
        }
        List<String> baselineIds = panelRows.stream().map(MicroAstPanelAntibiotic::getAntibioticId).toList();
        List<String> requestedIds = requestedAntibioticIds == null ? baselineIds
                : normalizeOrderedAntibioticIds(requestedAntibioticIds);
        Map<String, MicroAstPanelAntibiotic> panelByAntibiotic = new HashMap<>();
        for (MicroAstPanelAntibiotic row : panelRows) {
            panelByAntibiotic.put(row.getAntibioticId(), row);
        }
        List<OrderedAntibiotic> ordered = new ArrayList<>();
        int displayOrder = 1;
        for (String antibioticId : requestedIds) {
            MicroAstPanelAntibiotic panelRow = panelByAntibiotic.get(antibioticId);
            if (panelRow == null) {
                MicroAntibiotic antibiotic = antibioticDAO.get(antibioticId)
                        .orElseThrow(() -> new IllegalArgumentException("AST_ANTIBIOTIC_NOT_FOUND"));
                if (!"Y".equalsIgnoreCase(antibiotic.getIsActive())) {
                    throw new IllegalArgumentException("AST_ANTIBIOTIC_NOT_ACTIVE");
                }
            }
            ordered.add(new OrderedAntibiotic(antibioticId, displayOrder++,
                    panelRow == null ? null : panelRow.getDiskContent()));
        }
        return new OrderedSelection(ordered, !requestedIds.equals(baselineIds));
    }

    private List<String> normalizeOrderedAntibioticIds(List<String> requestedAntibioticIds) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String antibioticId : requestedAntibioticIds) {
            if (antibioticId == null || antibioticId.isBlank() || !normalized.add(antibioticId.trim())) {
                throw new IllegalArgumentException("AST_ORDERED_ANTIBIOTICS_INVALID");
            }
        }
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("AST_ORDERED_ANTIBIOTICS_REQUIRED");
        }
        return List.copyOf(normalized);
    }

    private MicroBreakpointStandard resolveStandard(String requestedStandardId) {
        if (requestedStandardId == null || requestedStandardId.isBlank()) {
            var preferred = breakpointService.getDefaultStandard();
            if (preferred != null && preferred.configured) {
                if (!preferred.available) {
                    throw new IllegalArgumentException("AST_BREAKPOINT_DEFAULT_NOT_AVAILABLE");
                }
                requestedStandardId = preferred.standardId;
            }
        }
        if (requestedStandardId != null && !requestedStandardId.isBlank()) {
            MicroBreakpointStandard selected = breakpointService.getStandard(requestedStandardId);
            if (selected == null || !"Y".equals(selected.getIsActive())
                    || !"ACTIVE".equals(selected.getLifecycleStatus())) {
                throw new IllegalArgumentException("AST_BREAKPOINT_STANDARD_NOT_AVAILABLE");
            }
            return selected;
        }
        List<MicroBreakpointStandard> active = breakpointService.getActiveStandards().stream()
                .filter(standard -> "ACTIVE".equals(standard.getLifecycleStatus())).toList();
        if (active.size() != 1) {
            throw new IllegalArgumentException("AST_BREAKPOINT_STANDARD_REQUIRED");
        }
        return active.get(0);
    }

    private record PanelSelection(MicroAstPanel panel, boolean adjusted) {
    }

    private record OrderedSelection(List<OrderedAntibiotic> antibiotics, boolean adjusted) {
    }

    private record OrderedAntibiotic(String antibioticId, Integer displayOrder, String diskContent) {
    }

    private void synchronizeReportableRuns(String isolateId) {
        var selected = reportChoices.getSelectedReadings(isolateId).stream().map(MicroAstReading::getAstRunId)
                .collect(Collectors.toSet());
        for (var run : runDAO.getByIsolateId(isolateId)) {
            run.setReportable(selected.contains(run.getId()));
            runDAO.update(run);
        }
    }

    private MicroCase requireMutableCase(String caseId) {
        MicroCase microCase = caseDAO.getForUpdate(caseId);
        if (microCase == null)
            throw new IllegalArgumentException("Case not found");
        MicroCaseMutationGuard.requireMutable(microCase);
        return microCase;
    }

    /**
     * A reviewed run is a released clinical statement; further results belong to a
     * repeat or retest run, which carries its own review.
     */
    private void requireUnreviewedRun(MicroAstRun run) {
        if (MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_ALREADY_REVIEWED");
        }
        requireOpenRun(run);
    }

    private void requireOpenRun(MicroAstRun run) {
        if (Set.of("INVALIDATED", "RERUN_REQUIRED", "CANCELLED").contains(run.getStatus())) {
            throw new MicroAstConflictException("AST_RUN_NOT_EDITABLE");
        }
    }

    private MicroCase requireMutableRun(MicroAstRun run, String caseId) {
        MicroCase microCase = requireMutableCase(caseId);
        if (!isAmendmentInProgress(microCase)) {
            return microCase;
        }
        MicroCaseAmendment amendment = requireOpenAmendment(caseId);
        if (!amendment.getId().equals(run.getAmendmentId())) {
            throw new MicroAmendmentConflictException("AMENDMENT_NEW_AST_RUN_REQUIRED");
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

    private boolean isAmendmentInProgress(MicroCase microCase) {
        return MicroCaseStage.AMENDED.name().equals(microCase.getStage())
                && MicroCaseFinalReleaseState.AMENDMENT_IN_PROGRESS.name().equals(microCase.getFinalReleaseState());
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
}
