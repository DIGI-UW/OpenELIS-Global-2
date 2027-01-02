package org.openelisglobal.result.controller.rest;

import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.ObjectNotFoundException;
import org.hibernate.StaleStateException;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.service.AnalysisServiceImpl;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.audittrail.dao.HistoryDAO;
import org.openelisglobal.audittrail.valueholder.History;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IResultSaveService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.registration.ResultUpdateRegister;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.common.util.validator.CustomDateValidator;
import org.openelisglobal.common.util.validator.CustomDateValidator.DateRelation;
import org.openelisglobal.dataexchange.fhir.exception.FhirPersistanceException;
import org.openelisglobal.dataexchange.fhir.exception.FhirTransformationException;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.eqa.service.EQACycleSubmissionService;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.service.MicroCaseLockedException;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.notifications.service.StatPriorityNotificationService;
import org.openelisglobal.referral.action.beanitems.ReferralItem;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.result.action.util.ResultEntryAlert;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.action.util.ResultsLoadUtility;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.result.controller.LogbookResultsBaseController;
import org.openelisglobal.result.form.LogbookResultsForm;
import org.openelisglobal.result.form.SingleResultEntryForm;
import org.openelisglobal.result.service.AnalysisTimelineService;
import org.openelisglobal.result.service.LogbookResultsPersistService;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.result.service.ResultEntryPresenceService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultEntryAcknowledgement;
import org.openelisglobal.resultrun.form.WaitingRun;
import org.openelisglobal.resultrun.service.ResultRunService;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testcatalog.service.TestQcPolicyService;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.openelisglobal.testreagentlink.valueholder.TestReagentLink;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.testresultinterpretation.service.TestResultInterpretationService;
import org.openelisglobal.testresultinterpretation.valueholder.TestResultInterpretation;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.Errors;
import org.springframework.validation.ObjectError;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * REST surface for the unified Results worklist (OGC-1020, slice R1 of
 * OGC-811).
 *
 * <p>
 * Concurrency model (multi-component FRS §O — optimistic, never locking):
 * <ul>
 * <li><b>FR-O1</b> — the save payload is one analysis ({@code
 * SingleResultEntryForm}); saving a row can never write another row.</li>
 * <li><b>FR-O2</b> — the client round-trips {@code analysisLastupdated} (loaded
 * via {@code ResultsLoadUtility}); a mismatch is rejected 409 naming who saved
 * and when. Hibernate's {@code @Version} on {@code
 * Analysis.lastupdated} remains the transactional backstop.</li>
 * <li><b>FR-O3</b> — session-bound, in-memory presence; advisory only.</li>
 * </ul>
 *
 * Audit: result/analysis writes are recorded automatically in the {@code
 * history} table by the audited services (activity 'I' = RESULT_SAVED, 'U' =
 * RESULT_MODIFIED semantics; the single-char activity column predates named
 * events).
 */
@Controller
@RequestMapping(value = "/rest/results-entry")
public class ResultEntryRestController extends LogbookResultsBaseController {

    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultRunService resultRunService;
    @Autowired
    private RunQcService runQcService;
    @Autowired
    private TestQcPolicyService testQcPolicyService;
    @Lazy
    @Autowired
    private AnalyzerResultsService analyzerResultsService;

    @Autowired(required = false)
    private org.openelisglobal.notifications.service.HeaderNotificationService headerNotificationService;
    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private UserService userService;
    @Autowired
    private RoleService roleService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private LogbookResultsPersistService logbookPersistService;
    @Autowired
    private FhirTransformService fhirTransformService;
    @Autowired
    private ResultEntryPresenceService presenceService;
    @Autowired
    private HistoryDAO historyDAO;
    @Autowired(required = false)
    private TestAlertEvaluationService testAlertEvaluationService;
    @Autowired
    private StatPriorityNotificationService statPriorityNotificationService;
    @Autowired
    private AnalysisTimelineService analysisTimelineService;
    @Autowired
    private ResultEntryAcknowledgementService acknowledgementService;
    @Autowired
    private org.openelisglobal.esig.service.ElectronicSignatureService electronicSignatureService;
    @Autowired
    private TestResultComponentService testResultComponentService;
    @Autowired
    private TestResultInterpretationService interpretationService;
    @Autowired
    private NoteService noteService;
    @Autowired
    private TestReagentLinkService testReagentLinkService;
    @Autowired
    private org.openelisglobal.result.service.ResultService resultService;
    @Autowired
    private org.openelisglobal.inventory.service.InventoryItemService inventoryItemService;
    @Autowired(required = false)
    private org.openelisglobal.inventory.service.ReagentConsumptionService reagentConsumptionService;
    @Autowired
    private SampleEQAService sampleEQAService;
    @Autowired
    private EQACycleSubmissionService cycleSubmissionService;
    @Autowired
    private ReferralService referralService;

    /**
     * Lab Units the user may enter results for, each carrying its domain so the
     * page can derive {@code currentDomain} (FR-M1).
     *
     * <p>
     * OGC-189 (M2): a <em>viewer</em> control, so it lists {@code isActive OR
     * hasContent}. A lab unit deactivated while analyses are still in flight stays
     * here until they are finished — filtering it out would strand that work on a
     * worklist nobody can reach.
     */
    @GetMapping(value = "lab-units", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    @PreAuthorize("hasRole('RESULTS')")
    public List<Map<String, String>> getUserLabUnits(HttpServletRequest request) {
        Role resultsRole = roleService.getRoleByName(Constants.ROLE_RESULTS);
        if (resultsRole == null) {
            return Collections.emptyList();
        }
        List<IdValuePair> sections = userService.getUserViewerTestSections(getSysUserId(request), resultsRole.getId());
        List<Map<String, String>> labUnits = new ArrayList<>();
        for (IdValuePair pair : sections) {
            Map<String, String> unit = new HashMap<>();
            unit.put("id", pair.getId());
            unit.put("value", pair.getValue());
            TestSection section = testSectionService.get(pair.getId());
            unit.put("domain",
                    section != null && !GenericValidator.isBlankOrNull(section.getDomain()) ? section.getDomain()
                            : "CLINICAL");
            labUnits.add(unit);
        }
        return labUnits;
    }

    /**
     * OGC-1022 (R3, FR-H1/H2) — this analysis's own event timeline, newest first,
     * paginated 25/50/100. Creation, status transitions, result value changes,
     * bound notes, retest revisions and reflex children — never patient trends or
     * Westgard statistics (D7).
     */
    @GetMapping(value = "analysis/{analysisId}/history", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    @PreAuthorize("hasAnyRole('RESULTS', 'VALIDATION')")
    public ResponseEntity<Map<String, Object>> getAnalysisHistory(@PathVariable String analysisId,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "25") int pageSize,
            @RequestParam(required = false) String componentId) {
        Analysis analysis;
        try {
            analysis = analysisService.get(analysisId);
        } catch (RuntimeException e) {
            analysis = null;
        }
        if (analysis == null) {
            return ResponseEntity.notFound().build();
        }
        int boundedPageSize = pageSize == 50 || pageSize == 100 ? pageSize : 25;
        int boundedPage = Math.max(1, page);

        List<AnalysisTimelineService.AnalysisTimelineEvent> all = analysisTimelineService.getTimeline(analysis);
        // OGC-811 — component-aware presentation: a component row sees its own
        // events plus every analysis-level event (componentId null: creation,
        // status, referral, NCE, legacy records). No componentId param = the
        // unchanged analysis-level contract.
        if (!GenericValidator.isBlankOrNull(componentId)) {
            all = all.stream()
                    .filter(event -> event.getComponentId() == null || componentId.equals(event.getComponentId()))
                    .collect(java.util.stream.Collectors.toList());
        }
        int from = Math.min(all.size(), (boundedPage - 1) * boundedPageSize);
        int to = Math.min(all.size(), from + boundedPageSize);

        Map<String, Object> body = new HashMap<>();
        body.put("events", all.subList(from, to));
        body.put("total", all.size());
        body.put("page", boundedPage);
        body.put("pageSize", boundedPageSize);
        return ResponseEntity.ok(body);
    }

    /**
     * OGC-1026 (R7, FR-G1) — the interpretation rule buckets configured on a test's
     * components (Test Catalog Editor, OGC-949 M7), readable by the Results role.
     * The catalog editor's own endpoint is ADMIN-only, which would silently hide
     * the buckets from bench techs.
     */
    @GetMapping(value = "test/{testId}/interpretations", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    @PreAuthorize("hasRole('RESULTS')")
    public ResponseEntity<List<Map<String, Object>>> getTestInterpretations(@PathVariable String testId) {
        List<Map<String, Object>> buckets = new ArrayList<>();
        for (TestResultComponent component : testResultComponentService.getActiveComponentsByTestId(testId)) {
            for (TestResultInterpretation interpretation : interpretationService
                    .getActiveByComponentId(component.getId())) {
                Map<String, Object> bucket = new HashMap<>();
                bucket.put("componentId", component.getId());
                bucket.put("id", interpretation.getId());
                bucket.put("valueMatch", interpretation.getValueMatch());
                bucket.put("text", interpretation.getInterpretationText());
                bucket.put("severity", interpretation.getSeverity());
                bucket.put("color", interpretation.getColor());
                bucket.put("displayOrder", interpretation.getDisplayOrder());
                buckets.add(bucket);
            }
        }
        return ResponseEntity.ok(buckets);
    }

    /**
     * OGC-1024 (R5) — the reagents linked to a test (Test Catalog Editor), readable
     * by the Results role so the bench Reagents &amp; QC section can surface lots
     * and record consumption. The catalog's own endpoint is ADMIN-only.
     */
    @GetMapping(value = "test/{testId}/reagents", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    @PreAuthorize("hasRole('RESULTS')")
    public ResponseEntity<List<Map<String, Object>>> getTestReagentLinks(@PathVariable String testId) {
        List<Map<String, Object>> reagents = new ArrayList<>();
        for (TestReagentLink link : testReagentLinkService.getByTestId(testId)) {
            Map<String, Object> reagent = new HashMap<>();
            reagent.put("reagentId", link.getReagentId());
            reagent.put("usageType", link.getUsageType());
            reagent.put("quantityPerTest", link.getQuantityPerTest());
            reagent.put("quantityUnit", link.getQuantityUnit());
            if (link.getReagentId() != null) {
                org.openelisglobal.inventory.valueholder.InventoryItem item = inventoryItemService
                        .get(link.getReagentId());
                if (item != null) {
                    reagent.put("name", item.getName());
                    reagent.put("units", item.getUnits());
                }
            }
            reagents.add(reagent);
        }
        return ResponseEntity.ok(reagents);
    }

    /**
     * Per-analysis result save (FR-O1/FR-O2). The path names the one analysis this
     * request may write; the body carries its edited values and the version token
     * it was loaded with.
     */
    @PostMapping(value = "analysis/{analysisId}/result", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    @PreAuthorize("hasRole('RESULTS')")
    public ResponseEntity<Map<String, Object>> saveSingleAnalysisResult(HttpServletRequest request,
            @PathVariable String analysisId,
            @Validated(LogbookResultsForm.LogbookResults.class) @RequestBody SingleResultEntryForm form) {

        TestResultItem item = form.getTestResult();
        Map<String, Object> body = new HashMap<>();

        if (item == null || !analysisId.equals(item.getAnalysisId())) {
            body.put("error", "Payload analysisId does not match the path analysisId — a save may only write the"
                    + " analysis it names (FR-O1).");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
        }

        Analysis analysis;
        try {
            analysis = analysisService.get(analysisId);
        } catch (ObjectNotFoundException e) {
            return ResponseEntity.notFound().build();
        }
        if (analysis == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }

        ResponseEntity<Map<String, Object>> staleResponse = rejectIfStale(item, analysis, body);
        if (staleResponse != null) {
            return staleResponse;
        }

        Optional<AnalyzerResults> runValue = Optional.empty();
        if (StringUtils.isNotBlank(form.getRunRowId())) {
            runValue = resultRunService.stagedValueFor(form.getRunRowId(), analysis, item.getTestResultComponentId());
            if (runValue.isEmpty()) {
                body.put("error", MessageUtil.getMessage("run.refusal.notInRun"));
                return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
            }
        }

        Optional<WaitingRun> waiting = resultRunService.waitingFor(analysis, item.getTestResultComponentId());
        Long acceptedRun = runValue.map(AnalyzerResults::getRunId).orElse(null);
        if (waiting.isPresent() && !waiting.get().runId().equals(acceptedRun)) {
            body.put("error",
                    MessageUtil.getMessage(waiting.get().refusalKey(), new String[] { waiting.get().label() }));
            body.put("waitingRun", waiting.get());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
        }

        if (acceptedRun == null && StringUtils.isNotBlank(item.getResultValue())) {
            resultRunService.holdRunsOfOneMissingControl(List.of(analysis.getId()), getSysUserId(request));
        }
        Optional<Long> holdingRun = holdingRun(acceptedRun, analysis);
        if (holdingRun.isPresent()) {
            WaitingRun held = resultRunService.heldRun(holdingRun.get(),
                    analysis.getTest() == null ? null : analysis.getTest().getId());
            body.put("error", MessageUtil.getMessage(held.refusalKey(), new String[] { held.label() }));
            body.put("waitingRun", held);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
        }

        // A test carrying a live referral is not referred again, and the bench has to
        // be told rather than have the refer-out quietly dropped from the save.
        if (item.isRefer() && ResultUtil.hasOpenReferral(analysis)) {
            body.put("error", MessageUtil.getMessage("referral.error.alreadyReferred"));
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
        }
        String referralDateError = referralDatesError(item);
        if (referralDateError != null) {
            body.put("error", referralDateError);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
        }

        item.setModified(true);
        reuseExistingResultForComponent(item, analysis);

        boolean useTechnicianName = ConfigurationProperties.getInstance()
                .isPropertyValueEqual(Property.resultTechnicianName, "true");
        boolean alwaysValidate = ConfigurationProperties.getInstance()
                .isPropertyValueEqual(Property.ALWAYS_VALIDATE_RESULTS, "true");
        boolean supportReferrals = FormFields.getInstance().useField(Field.ResultsReferral);
        String statusRuleSet = ConfigurationProperties.getInstance().getPropertyValueUpperCase(Property.StatusRules);

        ResultsUpdateDataSet dataSet = new ResultsUpdateDataSet(getSysUserId(request));
        dataSet.filterModifiedItems(Collections.singletonList(item));

        Errors errors = dataSet.validateModifiedItems();
        if (errors.hasErrors()) {
            body.put("error", joinErrorMessages(errors));
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
        }

        if (isAnswered(item) && capturesAnalyst(analysis)) {
            if (GenericValidator.isBlankOrNull(item.getEqaAnalystId())) {
                body.put("error", MessageUtil.getMessage("eqa.result.analystRequired"));
                return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
            }
            if (cycleSubmissionService.participantRowTaken(analysis)) {
                body.put("error", MessageUtil.getMessage("eqa.result.providerSampleCodeRequired"));
                return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
            }
        }

        if (isAnswered(item) && noInstrumentNamed(item, analysis, runValue)) {
            body.put("error", MessageUtil.getMessage("analyzer.picker.instrumentRequired"));
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
        }

        List<ResultEntryAlert> alerts = acknowledgementService.alertsForItems(Collections.singletonList(item));
        List<ResultEntryAlert> owed = alerts.stream().filter(alert -> !alert.isAcknowledged())
                .collect(Collectors.toList());
        if (!owed.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(acknowledgementService.refusalBody(owed));
        }

        IResultUpdate signedEntry;
        try {
            signedEntry = StringUtils.isNotBlank(form.getSigningGrant())
                    ? electronicSignatureService.grantedResultRecorder(form.getSigningGrant(), getSysUserId(request),
                            analysisId)
                    : electronicSignatureService.enteredResultRecorder(form.getSignatureId(), getSysUserId(request),
                            analysisId);
        } catch (IllegalArgumentException e) {
            LogEvent.logWarn(getClass().getSimpleName(), "saveSingleAnalysisResult", e.getMessage());
            body.put("error", MessageUtil.getMessage("esig.grant.unusable"));
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
        }

        Set<String> raised = priorityRaisedBefore(Collections.singletonList(analysisId));
        ResultUtil.createResultsFromItems(dataSet, supportReferrals, alwaysValidate, useTechnicianName, statusRuleSet,
                request);
        ResultUtil.createAnalysisOnlyUpdates(dataSet, request);
        ResultUtil.holdOpenWhileRequiredComponentsBlank(dataSet);

        IResultUpdate workplanRuns = null;
        if (runValue.isPresent()) {
            recordRunProvenance(dataSet, analysisId, runValue.get());
        } else {
            workplanRuns = resultRunService.recordIntoWorkplanRuns(resultsOf(dataSet), getSysUserId(request));
            runQcService.detachFromDecidedRuns(resultsOf(dataSet));
        }

        List<IResultUpdate> updaters = new ArrayList<>(ResultUpdateRegister.getRegisteredUpdaters());
        if (workplanRuns != null) {
            updaters.add(workplanRuns);
            updaters.add(resultRunService.recordRunsOfOne(getSysUserId(request)));
        }
        updaters.add(acknowledgementService.acknowledgementRecorder(alerts,
                runValue.isPresent() ? ResultEntryAcknowledgement.SOURCE_ANALYZER_REVIEW
                        : ResultEntryAcknowledgement.SOURCE_RESULTS_ENTRY,
                getSysUserId(request)));
        runValue.ifPresent(staged -> updaters.add(leavesStaging(staged, getSysUserId(request))));
        updaters.add(signedEntry);
        try {
            List<Analysis> reflexAnalyses = logbookPersistService.persistDataSet(dataSet, updaters,
                    getSysUserId(request));
            body.put("reflex", reflexAnalyses.stream().filter(e -> !e.getResultCalculated())
                    .map(e -> analysisService.getOrderAccessionNumber(e)).collect(Collectors.toList()));
            body.put("calculated", reflexAnalyses.stream().filter(e -> e.getResultCalculated())
                    .map(e -> analysisService.getOrderAccessionNumber(e)).collect(Collectors.toList()));
            recordEqaAnalyst(item, getSysUserId(request));

            // A generated test outlives the page that generated it, so saying so
            // has to outlive it too: the logbook page has always recorded these
            // through the notification system, and a toast that disappears on
            // navigation is not a record. Same service the alerts use.
            notifyGenerated(getSysUserId(request), reflexAnalyses.stream().filter(e -> !e.getResultCalculated()),
                    "notification.reflex.created");
            notifyGenerated(getSysUserId(request), reflexAnalyses.stream().filter(e -> e.getResultCalculated()),
                    "notification.calculated.created");

            try {
                fhirTransformService.transformPersistResultsEntryFhirObjects(dataSet);
            } catch (FhirTransformationException | FhirPersistanceException e) {
                LogEvent.logError(e);
            }
            if (testAlertEvaluationService != null) {
                String currentUser = getSysUserId(request);
                // corrections matter as much as first entries — a modified value
                // can cross a critical bound (OGC-1022 R3)
                Stream.concat(dataSet.getNewResults().stream(), dataSet.getModifiedResults().stream()).forEach(rs -> {
                    try {
                        testAlertEvaluationService.evaluateAndDispatch(rs.result, currentUser, raised);
                    } catch (RuntimeException ex) {
                        LogEvent.logError(ex);
                    }
                });
                dataSet.getCalculatedResults().forEach(calculated -> {
                    try {
                        testAlertEvaluationService.evaluateAndDispatch(calculated, currentUser, raised);
                    } catch (RuntimeException ex) {
                        LogEvent.logError(ex);
                    }
                });
            }
            notifyStatResults(dataSet);
        } catch (LIMSRuntimeException e) {
            if (isConcurrentWrite(e)) {
                return rejectStale(analysis, body);
            }
            LogEvent.logError(e);
            body.put("error", "errors.UpdateException");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
        } catch (OptimisticLockingFailureException | OptimisticLockException e) {
            return rejectStale(analysis, body);
        } catch (MicroCaseLockedException e) {
            body.put("error", MessageUtil.getMessage("result.refusal." + e.getMessage()));
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
        }

        for (IResultUpdate updater : updaters) {
            try {
                updater.postTransactionalCommitUpdate(dataSet);
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }

        // #3530: voiding/rejecting an analysis issues compensating positive credit
        // events
        // so prior consumption is reversed without deleting any ledger rows.
        if (item.isShadowRejected() && reagentConsumptionService != null) {
            try {
                Long persistedResultId = GenericValidator.isBlankOrNull(item.getResultId()) ? null
                        : Long.valueOf(item.getResultId());
                reagentConsumptionService.voidForAnalysis(Long.valueOf(analysisId), persistedResultId, item.getTestId(),
                        getSysUserId(request));
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }

        Analysis persisted = analysisService.get(analysisId);
        if (persisted != null && persisted.getLastupdated() != null) {
            body.put("analysisLastupdated", String.valueOf(persisted.getLastupdated().getTime()));
        }
        // The save is what moved the analysis on, so the row that caused it should
        // not have to be told by a page reload: without this the Status column and
        // the filter counts above it go on describing the worklist as it was, and
        // the "Not started" filter keeps offering rows that have just been
        // resulted (OGC-1179).
        if (persisted != null) {
            body.put("analysisStatusId", analysisService.getStatusId(persisted));
            Map<String, String> componentStatusIds = componentStatusIds(persisted);
            if (!componentStatusIds.isEmpty()) {
                body.put("componentStatusIds", componentStatusIds);
            }
            body.put("analysisNotes", buildAnalysisNotes(persisted));
            body.put("referredOut", supportReferrals && isReferredOut(persisted));
        }
        // The persisted result's id — the client's row must adopt it, or a row
        // saved from the blank placeholder state keeps a null resultId and every
        // subsequent save INSERTS another result (duplicate component rows).
        //
        // Its value is echoed in both forms for the same reason the loader sends
        // both: the row displays what is reported and edits what is stored, and a
        // row that stayed on screen after saving would otherwise keep editing the
        // value it held before.
        Stream.concat(dataSet.getNewResults().stream(), dataSet.getModifiedResults().stream()).map(rs -> rs.result)
                .filter(r -> r != null && r.getId() != null).findFirst().ifPresent(r -> {
                    body.put("resultId", r.getId());
                    body.put("rawResultValue", StringUtil.blankIfNull(r.getEnteredValue()));
                    body.put("resultValue",
                            TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(r.getResultType())
                                    ? componentSelections(r)
                                    : resultService.formatResultForDisplay(r, false));
                });
        return ResponseEntity.ok(body);
    }

    /**
     * Read before the save: the analyses that already wait for validation as
     * priority results, whose validators were told when they became one (OGC-1506).
     * A read that fails leaves the set empty, so the save goes ahead and at worst
     * repeats a notice.
     */
    private Set<String> priorityRaisedBefore(List<String> analysisIds) {
        if (testAlertEvaluationService == null) {
            return new HashSet<>();
        }
        try {
            return testAlertEvaluationService.raisedBeforeSave(analysisIds);
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return new HashSet<>();
        }
    }

    /**
     * Whether the test is at a reference laboratory once the save is done, by the
     * rule the worklist loads it with: it has a referral that is not cancelled. The
     * row that referred it then shows the referral without a reload, and stops
     * offering to refer the test a second time (OGC-1750).
     */
    private boolean isReferredOut(Analysis analysis) {
        Referral referral = referralService.getReferralByAnalysisId(analysis.getId());
        return referral != null && !referral.isCanceled();
    }

    private String componentSelections(Result saved) {
        RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
        DictionaryService dictionaries = SpringContext.getBean(DictionaryService.class);
        String componentId = scope.componentIdOf(saved);
        return resultService.getResultsByAnalysis(saved.getAnalysis()).stream()
                .filter(r -> TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(r.getResultType())
                        && !GenericValidator.isBlankOrNull(r.getValue())
                        && java.util.Objects.equals(scope.componentIdOf(r), componentId))
                .map(r -> dictionaries.getDataForId(r.getValue()).getDictEntry()).collect(Collectors.joining(","));
    }

    /**
     * Each part's status after a save, keyed by component id, for a test with more
     * than one part; empty otherwise. Every part's row on Results Entry shows its
     * own status and a save can move the test from one status to another, so the
     * page is told every part's status, not only the saved part's. A result whose
     * test_result row names no component belongs to the primary.
     */
    private Map<String, String> componentStatusIds(Analysis analysis) {
        Map<String, String> statuses = new HashMap<>();
        Test test = analysisService.getTest(analysis);
        List<TestResultComponent> components = test == null ? List.of()
                : testResultComponentService.getActiveComponentsByTestId(test.getId());
        if (components.size() < 2) {
            return statuses;
        }
        String primaryId = components.stream().filter(TestResultComponent::getIsPrimary).map(TestResultComponent::getId)
                .findFirst().orElse(components.get(0).getId());
        Map<String, Result> resultByComponent = new HashMap<>();
        for (Result result : resultService.getResultsByAnalysis(analysis)) {
            if (result.getParentResult() != null) {
                continue;
            }
            String componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
            resultByComponent.putIfAbsent(GenericValidator.isBlankOrNull(componentId) ? primaryId : componentId,
                    result);
        }
        String analysisStatusId = analysisService.getStatusId(analysis);
        for (TestResultComponent component : components) {
            statuses.put(component.getId(),
                    ResultsLoadUtility.componentStatusId(analysisStatusId, resultByComponent.get(component.getId())));
        }
        return statuses;
    }

    /**
     * A first entry on a STAT order tells the validators of the analysis's lab
     * unit, as the logbook pages always have; this page used to tell no one
     * (OGC-1506). A correction reuses the saved result, so it is not new, and a
     * later part of a test with several parts is not the analysis's first result,
     * so neither tells anyone again. The result is already saved, so a notice that
     * cannot be sent is logged and never turns the save into a failure.
     */
    private void notifyStatResults(ResultsUpdateDataSet dataSet) {
        try {
            statPriorityNotificationService.notifyStatResults(
                    dataSet.getNewResults().stream().map(saved -> saved.result).collect(Collectors.toList()));
        } catch (RuntimeException e) {
            LogEvent.logError("sending the STAT result notices", e);
        }
    }

    /**
     * Idempotency guard for the per-analysis save: a payload with a BLANK resultId
     * means "new result" to the legacy save service — but if this analysis already
     * has a persisted result for the row's component (the client's row state was
     * stale, e.g. saved from a placeholder row that never learned its persisted
     * id), inserting again duplicates the component. Bind the item to the existing
     * result so the save UPDATES it. Multiselect rows legitimately hold several
     * results per component and manage their own lifecycle — they are left alone.
     */
    private void reuseExistingResultForComponent(TestResultItem item, Analysis analysis) {
        if (!GenericValidator.isBlankOrNull(item.getResultId())
                || org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl.ResultType
                        .isMultiSelectVariant(item.getResultType())) {
            return;
        }
        String itemComponentId = item.getTestResultComponentId();
        String primaryComponentId = null;
        if (itemComponentId != null && analysis.getTest() != null) {
            // ensureSinglePrimary guarantees exactly one active component
            // carries the flag (TestResultComponentServiceImpl)
            primaryComponentId = testResultComponentService.getActiveComponentsByTestId(analysis.getTest().getId())
                    .stream().filter(c -> Boolean.TRUE.equals(c.getIsPrimary())).map(TestResultComponent::getId)
                    .findFirst().orElse(null);
        }
        org.openelisglobal.result.valueholder.Result latestMatch = null;
        for (org.openelisglobal.result.valueholder.Result existing : resultService.getResultsByAnalysis(analysis)) {
            String existingComponentId = existing.getTestResult() != null ? existing.getTestResult().getComponentId()
                    : null;
            boolean matches = java.util.Objects.equals(existingComponentId, itemComponentId)
                    // legacy results carry no component id; the loader buckets
                    // them onto the PRIMARY component's row
                    || (existingComponentId == null && itemComponentId != null
                            && itemComponentId.equals(primaryComponentId));
            if (matches && (latestMatch == null
                    || Long.parseLong(existing.getId()) > Long.parseLong(latestMatch.getId()))) {
                latestMatch = existing;
            }
        }
        if (latestMatch != null) {
            item.setResultId(latestMatch.getId());
        }
    }

    /**
     * FR-O3 presence heartbeat. Body: {@code analysisId} the caller currently has
     * open in Edit (null/blank = none) and the {@code visibleAnalysisIds} on their
     * screen. Returns analysisId → display name of the OTHER user editing it.
     */
    /** Records generated tests under the header bell. */
    private void notifyGenerated(String currentUser, Stream<Analysis> analyses, String messageKey) {
        if (headerNotificationService == null) {
            return;
        }
        List<String> accessions = analyses.map(e -> analysisService.getOrderAccessionNumber(e))
                .collect(Collectors.toList());
        if (accessions.isEmpty()) {
            return;
        }
        try {
            headerNotificationService.notifyOrders(currentUser, MessageUtil.getMessage(messageKey), accessions);
        } catch (RuntimeException ex) {
            // Recording the notification must never fail the save it describes.
            LogEvent.logError(ex);
        }
    }

    private static boolean isAnswered(TestResultItem item) {
        return !GenericValidator.isBlankOrNull(item.getResultValue())
                || !GenericValidator.isBlankOrNull(item.getMultiSelectResultValues());
    }

    /**
     * OGC-1015 FR-F3: the test requires the instrument used to be named, and
     * neither the save, the analysis nor the run value it accepts names one. A save
     * that leaves the analyzer out keeps the analysis's own; a blank one clears it.
     */
    private boolean noInstrumentNamed(TestResultItem item, Analysis analysis, Optional<AnalyzerResults> runValue) {
        if (analysis.getTest() == null
                || !testQcPolicyService.policyOf(analysis.getTest().getId()).isInstrumentRequired()) {
            return false;
        }
        if (runValue.isPresent() && StringUtils.isNotBlank(runValue.get().getAnalyzerId())) {
            return false;
        }
        return StringUtils.isBlank(item.getAnalyzerId() == null ? analysis.getAnalyzerId() : item.getAnalyzerId());
    }

    private boolean capturesAnalyst(Analysis analysis) {
        if (analysis.getSampleItem() == null || analysis.getSampleItem().getSample() == null) {
            return false;
        }
        return sampleEQAService.findPerAnalystSchemeId(Long.valueOf(analysis.getSampleItem().getSample().getId()))
                .isPresent();
    }

    // Logged, not thrown: the clinical result is already saved.
    private void recordEqaAnalyst(TestResultItem item, String sysUserId) {
        if (GenericValidator.isBlankOrNull(item.getEqaAnalystId())) {
            return;
        }
        try {
            cycleSubmissionService.assignAnalyst(analysisService.get(item.getAnalysisId()),
                    Long.valueOf(item.getEqaAnalystId()), sysUserId);
        } catch (RuntimeException e) {
            LogEvent.logError("recording the EQA analyst for analysis " + item.getAnalysisId(), e);
        }
    }

    @PostMapping(value = "presence", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    @PreAuthorize("hasRole('RESULTS')")
    public Map<String, String> presenceHeartbeat(HttpServletRequest request, @RequestBody PresenceHeartbeatForm form) {
        String sessionId = request.getSession().getId();
        presenceService.heartbeat(sessionId, getUserDisplayName(getSysUserId(request)), form.getAnalysisId());
        return presenceService.getPresence(
                form.getVisibleAnalysisIds() == null ? Collections.emptyList() : form.getVisibleAnalysisIds(),
                sessionId);
    }

    public static class PresenceHeartbeatForm {
        private String analysisId;
        private List<String> visibleAnalysisIds;

        public String getAnalysisId() {
            return analysisId;
        }

        public void setAnalysisId(String analysisId) {
            this.analysisId = analysisId;
        }

        public List<String> getVisibleAnalysisIds() {
            return visibleAnalysisIds;
        }

        public void setVisibleAnalysisIds(List<String> visibleAnalysisIds) {
            this.visibleAnalysisIds = visibleAnalysisIds;
        }
    }

    /**
     * The validation errors as one line for the bench, each resolved with its
     * arguments so the accession and the refused value are named rather than left
     * as "{0}" (OGC-1408). The per-accession header ends with a colon and
     * introduces the errors after it, so those follow it with a space; errors are
     * otherwise separated with a semicolon.
     */
    private static String joinErrorMessages(Errors errors) {
        StringBuilder joined = new StringBuilder();
        for (ObjectError error : errors.getAllErrors()) {
            String text = MessageUtil.getMessage(error.getCode(), error.getArguments()).trim();
            if (joined.length() > 0) {
                joined.append(joined.charAt(joined.length() - 1) == ':' ? " " : "; ");
            }
            joined.append(text);
        }
        return joined.toString();
    }

    /**
     * Why the referral dates on a save cannot be stored, or null when they can: the
     * send date of a new referral and the reference laboratory's report date.
     */
    private static String referralDatesError(TestResultItem item) {
        ReferralItem referral = item.getReferralItem();
        if (referral == null) {
            return null;
        }
        String error = item.isRefer() ? typedDateError(referral.getReferredSendDate()) : null;
        return error != null ? error : typedDateError(referral.getReferredReportDate());
    }

    /**
     * Why a typed date cannot be saved, or null when it can. It is read in the
     * lab's date format and the save path parses it leniently, so a day and month
     * in the wrong order would otherwise become a date months away.
     */
    private static String typedDateError(String typed) {
        if (GenericValidator.isBlankOrNull(typed)) {
            return null;
        }
        CustomDateValidator validator = CustomDateValidator.getInstance();
        Date date = validator.getDate(typed.trim());
        if (date == null) {
            return MessageUtil.getMessage("errors.date", new String[] { typed });
        }
        if (IActionConstants.INVALID_TO_LARGE.equals(validator.validateDate(date, DateRelation.PAST))) {
            return MessageUtil.getMessage("error.date.inFuture");
        }
        return null;
    }

    /**
     * A value accepted from a run names the run and keeps what the analyzer
     * reported beside what was accepted (FR-E10a, FR-E13).
     */
    private static void recordRunProvenance(ResultsUpdateDataSet dataSet, String analysisId, AnalyzerResults staged) {
        String reported = StringUtils.isNotBlank(staged.getRawResultValue()) ? staged.getRawResultValue()
                : staged.getResult();
        Stream.concat(dataSet.getNewResults().stream(), dataSet.getModifiedResults().stream())
                .map(resultSet -> resultSet.result)
                .filter(result -> result.getAnalysis() != null && analysisId.equals(result.getAnalysis().getId()))
                .forEach(result -> {
                    result.setRunId(staged.getRunId());
                    result.setAnalyzerReportedValue(reported);
                });
    }

    private static List<Result> resultsOf(ResultsUpdateDataSet dataSet) {
        return Stream.concat(dataSet.getNewResults().stream(), dataSet.getModifiedResults().stream())
                .map(resultSet -> resultSet.result).toList();
    }

    /** The accepted value leaves staging in the same transaction as the save. */
    private IResultUpdate leavesStaging(AnalyzerResults staged, String sysUserId) {
        return new IResultUpdate() {
            @Override
            public void transactionalUpdate(IResultSaveService saveService) {
                analyzerResultsService.delete(staged.getId(), sysUserId);
            }

            @Override
            public void postTransactionalCommitUpdate(IResultSaveService saveService) {
            }
        };
    }

    /**
     * The run that holds this analysis's test (OGC-1200 FR-C4): the run a value is
     * being accepted from, or the run its stored result came from. A held row is
     * not accepted, entered or edited until the hold is dispositioned.
     */
    private Optional<Long> holdingRun(Long acceptedRun, Analysis analysis) {
        String testId = analysis.getTest() == null ? null : analysis.getTest().getId();
        if (acceptedRun != null && testId != null && runQcService.heldTestIds(acceptedRun).contains(testId)) {
            return Optional.of(acceptedRun);
        }
        return Optional.ofNullable(runQcService.entryHoldingRuns(List.of(analysis.getId())).get(analysis.getId()));
    }

    private ResponseEntity<Map<String, Object>> rejectIfStale(TestResultItem item, Analysis analysis,
            Map<String, Object> body) {
        Timestamp current = analysis.getLastupdated();
        String clientToken = item.getAnalysisLastupdated();
        if (current != null && !GenericValidator.isBlankOrNull(clientToken)
                && current.getTime() != Long.parseLong(clientToken)) {
            return rejectStale(analysis, body);
        }
        return null;
    }

    /**
     * 409 body for FR-O2: names who last saved this analysis and when, so the stale
     * editor gets "updated by {0} at {1} — refresh" rather than a silent merge. The
     * stale editor always loses; the active user's save is never overwritten.
     */
    /**
     * A save that lost to another save of the same rows: a stale version, or a row
     * the other save already changed or removed (two accepts of one run value).
     */
    static boolean isConcurrentWrite(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof StaleStateException || cause instanceof OptimisticLockException
                    || cause instanceof OptimisticLockingFailureException) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }

    private ResponseEntity<Map<String, Object>> rejectStale(Analysis analysis, Map<String, Object> body) {
        body.put("error", "error.results.staleSave");
        if (analysis.getLastupdated() != null) {
            body.put("modifiedAt", analysis.getLastupdated().toString());
            body.put("analysisLastupdated", String.valueOf(analysis.getLastupdated().getTime()));
        }
        body.put("modifiedBy", resolveLastModifier(analysis));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    private String resolveLastModifier(Analysis analysis) {
        try {
            List<History> rows = historyDAO.getHistoryByRefIdAndRefTableId(analysis.getId(),
                    AnalysisServiceImpl.getTableReferenceId());
            History latest = null;
            for (History row : rows) {
                if (latest == null || (row.getTimestamp() != null && latest.getTimestamp() != null
                        && row.getTimestamp().after(latest.getTimestamp()))) {
                    latest = row;
                }
            }
            if (latest != null) {
                return getUserDisplayName(latest.getSysUserId());
            }
        } catch (RuntimeException e) {
            LogEvent.logError(e);
        }
        return MessageUtil.getMessage("label.results.anotherUser");
    }

    private String getUserDisplayName(String sysUserId) {
        try {
            SystemUser user = systemUserService.getUserById(sysUserId);
            if (user != null) {
                return StringUtils.trim(user.getNameForDisplay());
            }
        } catch (RuntimeException e) {
            LogEvent.logError(e);
        }
        return MessageUtil.getMessage("label.results.anotherUser");
    }

    private List<TestResultItem.AnalysisNote> buildAnalysisNotes(Analysis analysis) {
        List<TestResultItem.AnalysisNote> items = new ArrayList<>();
        if (noteService == null || analysis == null) {
            return items;
        }
        for (Note note : noteService.getNotes(analysis)) {
            TestResultItem.AnalysisNote item = new TestResultItem.AnalysisNote();
            item.setText(note.getText());
            item.setNoteType(note.getNoteType());
            item.setSubject(note.getSubject());
            item.setAuthor(getNoteAuthorDisplayName(note));
            item.setDate(
                    note.getLastupdated() != null ? DateUtil.convertTimestampToStringDateAndTime(note.getLastupdated())
                            : "");
            item.setTestResultComponentId(note.getTestResultComponentId());
            items.add(item);
        }
        return items;
    }

    private String getNoteAuthorDisplayName(Note note) {
        if (note.getSystemUser() == null || GenericValidator.isBlankOrNull(note.getSystemUser().getId())) {
            return "";
        }
        if (systemUserService == null) {
            return "";
        }
        SystemUser author = systemUserService.get(note.getSystemUser().getId());
        return author != null ? author.getDisplayName() : "";
    }

    @Override
    protected String findLocalForward(String forward) {
        return "PageNotFound";
    }
}
