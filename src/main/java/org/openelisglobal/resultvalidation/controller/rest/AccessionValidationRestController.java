package org.openelisglobal.resultvalidation.controller.rest;

import static org.apache.commons.validator.GenericValidator.isBlankOrNull;

import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.common.services.IResultSaveService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.ResultSaveService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.beanAdapters.ResultSaveBeanAdapter;
import org.openelisglobal.common.services.registration.ValidationUpdateRegister;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.common.services.serviceBeans.ResultSaveBean;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.validator.GenericValidator;
import org.openelisglobal.common.validator.BaseErrors;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.dataexchange.orderresult.OrderResponseWorker.Event;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.qc.service.QcHoldService;
import org.openelisglobal.referencetables.service.ReferenceTablesService;
import org.openelisglobal.reports.service.DocumentTrackService;
import org.openelisglobal.reports.service.DocumentTypeService;
import org.openelisglobal.reports.valueholder.DocumentTrack;
import org.openelisglobal.result.action.util.ResultEntryAlert;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultEntryAcknowledgement;
import org.openelisglobal.resultvalidation.action.util.ResultValidationPaging;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.bean.ValidationQueueFilter;
import org.openelisglobal.resultvalidation.controller.BaseResultValidationController;
import org.openelisglobal.resultvalidation.form.ResultValidationForm;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.resultvalidation.util.ResultValidationSaveService;
import org.openelisglobal.resultvalidation.util.ResultsValidationUtility;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Errors;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping(value = "/rest/")
@PreAuthorize("hasAnyRole('VALIDATION', 'ADMIN')")
public class AccessionValidationRestController extends BaseResultValidationController {
    @Autowired
    private UserService userService;
    @Autowired
    private RoleService roleService;

    @Autowired
    SearchResultsService searchService;

    @Autowired
    private QcHoldService qcHoldService;
    @Autowired
    private ResultEntryAcknowledgementService acknowledgementService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private org.openelisglobal.audittrail.dao.HistoryDAO historyDAO;
    @Autowired
    private org.openelisglobal.validationpolicy.service.AnalysisReviewService analysisReviewService;
    @Autowired
    private org.openelisglobal.esig.service.ElectronicSignatureService electronicSignatureService;
    @Autowired(required = false)
    private TestAlertEvaluationService testAlertEvaluationService;

    private static final String[] ALLOWED_FIELDS = new String[] { "testSectionId", "paging.currentPage", "testSection",
            "testName", "resultList*.accessionNumber", "resultList*.analysisId", "resultList*.testId",
            "resultList*.sampleId", "resultList*.resultType", "resultList*.sampleGroupingNumber", "resultList*.noteId",
            "resultList*.resultId", "resultList*.hasQualifiedResult", "resultList*.sampleIsAccepted",
            "resultList*.sampleIsRejected", "resultList*.result", "resultList*.qualifiedResultValue",
            "resultList*.multiSelectResultValues", "resultList*.isAccepted", "resultList*.isRejected",
            "resultList*.note" };

    // autowiring not needed, using constructor injection
    private AnalysisService analysisService;
    private TestResultService testResultService;
    private SampleHumanService sampleHumanService;
    private DocumentTrackService documentTrackService;
    private TestSectionService testSectionService;
    private SystemUserService systemUserService;
    private ResultValidationService resultValidationService;
    private NoteService noteService;
    private FhirTransformService fhirTransformService;

    private final String RESULT_SUBJECT = "Result Note";
    /**
     * OGC-1028 (FR-F1) — the context axis of a note authored on the Validation
     * page.
     */
    private static final String VALIDATION_NOTE_SUBJECT = "Result Note (Validation)";
    /**
     * OGC-1028 (FR-D4) — same subject Results Entry stamps on a modification note.
     */
    private static final String MODIFICATION_NOTE_SUBJECT = "Result Note (Modification)";
    private static final String NOTE_CONTEXT_VALIDATION = "VALIDATION";
    private static final String NOTE_CONTEXT_MODIFICATION = "MODIFICATION";
    private final String RESULT_TABLE_ID;
    private final String RESULT_REPORT_ID;

    public AccessionValidationRestController(AnalysisService analysisService, TestResultService testResultService,
            SampleHumanService sampleHumanService, DocumentTrackService documentTrackService,
            TestSectionService testSectionService, SystemUserService systemUserService,
            ReferenceTablesService referenceTablesService, DocumentTypeService documentTypeService,
            ResultValidationService resultValidationService, NoteService noteService,
            FhirTransformService fhirTransformService) {

        this.analysisService = analysisService;
        this.testResultService = testResultService;
        this.sampleHumanService = sampleHumanService;
        this.documentTrackService = documentTrackService;
        this.testSectionService = testSectionService;
        this.systemUserService = systemUserService;
        this.resultValidationService = resultValidationService;
        this.noteService = noteService;
        this.fhirTransformService = fhirTransformService;

        RESULT_TABLE_ID = referenceTablesService.getReferenceTableByName("RESULT").getId();
        RESULT_REPORT_ID = documentTypeService.getDocumentTypeByName("resultExport").getId();
    }

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @GetMapping(value = "AccessionValidation", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResultValidationForm showAccessionValidationRange(HttpServletRequest request,
            @RequestParam(required = false) String accessionNumber, @RequestParam(required = false) String date,
            @RequestParam(required = false) String unitType, @RequestParam(defaultValue = "true") Boolean doRange,
            @RequestParam(required = false) String labNumberFrom, @RequestParam(required = false) String labNumberTo,
            @RequestParam(required = false) String testSectionId, @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate, @RequestParam(required = false) String patientId)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        ResultValidationForm newForm = new ResultValidationForm();
        ValidationQueueFilter filter = new ValidationQueueFilter(labNumberFrom, labNumberTo, testSectionId, fromDate,
                toDate, patientId);
        if (!filter.isEmpty()) {
            if (filter.isSingleLabNumber()) {
                newForm.setAccessionNumber(filter.getLabNumberFrom());
            }
            newForm.setTestSectionId(filter.getTestSectionId());
            return getResultValidation(request, newForm, doRange, filter);
        }
        if (StringUtils.isNotBlank(accessionNumber)) {
            newForm.setAccessionNumber(accessionNumber);
        } else if (StringUtils.isNotBlank(date)) {
            newForm.setTestDate(date);
        } else if (StringUtils.isNotBlank(unitType)) {
            newForm.setTestSectionId(unitType);
        }
        return getResultValidation(request, newForm, doRange, null);
    }

    /**
     * OGC-1418: the queue for the one-page search, every criterion combined. One
     * lab number alone keeps loading the order's own queue, as the "By Order"
     * search did.
     */
    private List<AnalysisItem> loadQueue(ValidationQueueFilter filter) {
        ResultsValidationUtility resultsValidationUtility = SpringContext.getBean(ResultsValidationUtility.class);
        if (filter.isSingleLabNumberOnly()) {
            Sample sample = getSample(filter.getLabNumberFrom());
            return sample == null ? new ArrayList<>() : resultsValidationUtility.getValidationAnalysisBySample(sample);
        }
        return resultsValidationUtility.getResultValidationList(getValidationStatus(), filter);
    }

    private ResultValidationForm getResultValidation(HttpServletRequest request, ResultValidationForm form,
            Boolean doRange, ValidationQueueFilter filter)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        String patientName = "";
        String patientInfo = "";
        Patient patient = null;
        List<AnalysisItem> filteredresultList = new ArrayList<>();

        request.getSession().setAttribute(SAVE_DISABLED, "true");

        ResultValidationPaging paging = new ResultValidationPaging();
        String newPage = request.getParameter("page");

        TestSection ts = null;
        form.setSearchFinished(false);

        if (GenericValidator.isBlankOrNull(newPage)) {

            // load testSections for drop down
            String resultsRoleId = roleService.getRoleByName(Constants.ROLE_VALIDATION).getId();
            List<IdValuePair> testSections = userService.getUserViewerTestSections(getSysUserId(request),
                    resultsRoleId);
            form.setTestSections(testSections);
            form.setTestSectionsByName(DisplayListService.getInstance().getList(ListType.TEST_SECTION_BY_NAME));

            if (!GenericValidator.isBlankOrNull(form.getTestSectionId())) {
                ts = testSectionService.get(form.getTestSectionId());
            }

            List<AnalysisItem> resultList = new ArrayList<>();

            ResultsValidationUtility resultsValidationUtility = SpringContext.getBean(ResultsValidationUtility.class);
            if (request.getRequestURI().contains("AccessionValidationRange")) {
                setRequestType(ts == null ? MessageUtil.getMessage("validation.range.title") : ts.getLocalizedName());
            } else if (request.getRequestURI().contains("ResultValidationByTestDate")) {
                setRequestType(ts == null ? MessageUtil.getMessage("validation.date.title") : ts.getLocalizedName());
            }
            if (filter != null) {
                filteredresultList = userService.filterAnalysisResultsByLabUnitRoles(getSysUserId(request),
                        loadQueue(filter), Constants.ROLE_VALIDATION);
                markQcHolds(filteredresultList);
                pinPriorityAlerts(filteredresultList);
                request.setAttribute("pageSize", filteredresultList.size());
                form.setSearchFinished(true);
            } else if (!(GenericValidator.isBlankOrNull(form.getTestSectionId())
                    && GenericValidator.isBlankOrNull(form.getAccessionNumber())
                    && GenericValidator.isBlankOrNull(form.getTestDate()))) {

                if (doRange) {
                    resultList = resultsValidationUtility.getResultValidationList(getValidationStatus(),
                            form.getTestSectionId(), form.getAccessionNumber(), form.getTestDate());
                } else {
                    if (StringUtils.isNotBlank(form.getAccessionNumber())) {
                        Sample sample = getSample(form.getAccessionNumber());
                        if (sample == null) {
                            setEmptyResults(form);
                            return form;
                        } else {
                            resultList = resultsValidationUtility.getValidationAnalysisBySample(sample);
                        }
                    }
                }

                filteredresultList = userService.filterAnalysisResultsByLabUnitRoles(getSysUserId(request), resultList,
                        Constants.ROLE_VALIDATION);
                markQcHolds(filteredresultList);
                pinPriorityAlerts(filteredresultList);
                request.setAttribute("pageSize", filteredresultList.size());
                form.setSearchFinished(true);
            } else {
                resultList = new ArrayList<>();
            }
            paging.setDatabaseResults(request, form, filteredresultList);
        } else {
            paging.page(request, form, Integer.parseInt(newPage));
        }

        addFlashMsgsToRequest(request);

        // Patient info (name, nationalId, gender, DOB) is now populated in
        // ResultsValidationUtility.populatePatientInfo() with a per-sample cache,
        // avoiding the N+1 lookups the old per-row loop had here.

        ResultsValidationUtility servedRows = SpringContext.getBean(ResultsValidationUtility.class);
        servedRows.markServedRows(form.getResultList());
        form.setQcFailureList(servedRows.findUnacknowledgedQcFailures(form.getResultList()));

        SpringContext.getBean(org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy.class)
                .decorateRows(form.getResultList(), getSysUserId(request));
        decorateReviewStates(form.getResultList());
        return form;
    }

    /**
     * OGC-1364 v2: each row says which review level its next signature signs, who
     * signed the earlier ones, and why this user cannot sign it.
     */
    private void decorateReviewStates(List<AnalysisItem> rows) {
        if (rows == null || rows.isEmpty() || !analysisReviewService.isEnabled()) {
            return;
        }
        Map<String, Analysis> analyses = new LinkedHashMap<>();
        for (AnalysisItem row : rows) {
            if (!isBlankOrNull(row.getAnalysisId()) && !analyses.containsKey(row.getAnalysisId())) {
                Analysis analysis = findAnalysis(row.getAnalysisId());
                if (analysis != null) {
                    analyses.put(row.getAnalysisId(), analysis);
                }
            }
        }
        Map<String, org.openelisglobal.validationpolicy.form.ReviewState> states = analysisReviewService
                .statesFor(analyses.values(), getSysUserId(request));
        for (AnalysisItem row : rows) {
            org.openelisglobal.validationpolicy.form.ReviewState state = states.get(row.getAnalysisId());
            if (state != null) {
                row.applyReviewState(state);
            }
        }
    }

    public List<String> getValidationStatus() {
        List<String> validationStatus = new ArrayList<>();
        validationStatus
                .add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance));
        if (ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.VALIDATE_REJECTED_TESTS, "true")) {
            validationStatus
                    .add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalRejected));
        }

        return validationStatus;
    }

    /**
     * The classic form save of the validation page, which no screen calls any more
     * (the page saves row by row and with {@link #releaseAllClear}). Its rows carry
     * their own signatures, so it records no results under a batch signature
     * (OGC-1754): a batch is recorded by Release all clear.
     */
    @PostMapping(value = "AccessionValidation", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<?> showAccessionValidationRangeSave(HttpServletRequest request,
            @Validated(ResultValidationForm.ResultValidation.class) @RequestBody ResultValidationForm form,
            BindingResult result) throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        if ("true".equals(request.getParameter("pageResults"))) {
            return org.springframework.http.ResponseEntity.ok(getResultValidation(request, form, false, null));
        }
        form.setSearchFinished(false);
        // Response-only field; Jackson binding bypasses the @InitBinder allowlist,
        // so clear anything the client posted before the early returns below echo
        // the form back.
        form.setWithheldAccessions(null);

        if (result.hasErrors()) {
            saveErrors(result);
        }
        List<IResultUpdate> updaters = ValidationUpdateRegister.getRegisteredUpdaters();
        boolean areListeners = !updaters.isEmpty();

        request.getSession().setAttribute(SAVE_DISABLED, "true");

        ResultValidationPaging paging = new ResultValidationPaging();
        if (paging.getLoadedPages(request).get(0).isEmpty()) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "ResultValidation()", "Attempted save of stale page.");
            return org.springframework.http.ResponseEntity.ok(form);
        }

        paging.updatePagedResults(request, form);
        List<AnalysisItem> resultItemList = paging.getResults(request);

        String testSectionName = form.getTestSection();
        String testName = form.getTestName();
        setRequestType(testSectionName);
        // ----------------------
        String url = request.getRequestURL().toString();

        Errors errors = validateModifiedItems(resultItemList);
        if (errors.hasErrors()) {
            saveErrors(errors);
            // return findForward(FWD_VALIDATION_ERROR, form);
            return org.springframework.http.ResponseEntity.ok(form);
        }

        List<ResultEntryAlert> alerts = acknowledgementService.alertsForValidationItems(resultItemList);
        List<ResultEntryAlert> owed = alerts.stream().filter(alert -> !alert.isAcknowledged())
                .collect(Collectors.toList());
        if (!owed.isEmpty()) {
            return org.springframework.http.ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(acknowledgementService.refusalBody(owed));
        }

        createSystemUser();

        // Update Lists
        List<Analysis> analysisUpdateList = new ArrayList<>();
        ArrayList<Sample> sampleUpdateList = new ArrayList<>();
        ArrayList<Note> noteUpdateList = new ArrayList<>();
        ArrayList<Result> resultUpdateList = new ArrayList<>();
        List<Result> deletableList = new ArrayList<>();

        // wrapper object for holding modifedResultSet and newResultSet
        IResultSaveService resultSaveService = new ResultValidationSaveService();
        List<Result> correctedList = new ArrayList<>();
        Set<String> raised = priorityRaisedBefore(
                resultItemList.stream().map(AnalysisItem::getAnalysisId).collect(Collectors.toList()));

        // if (testSectionName.equals("serology")) {
        // createUpdateElisaList(resultItemList, analysisUpdateList);
        // } else {
        List<String> withheldAccessions = createUpdateList(resultItemList, analysisUpdateList, resultUpdateList,
                noteUpdateList, deletableList, resultSaveService, areListeners, correctedList);
        // A refused release must travel back to the caller — the only other
        // trace is a backend log line, which reads as a silent failure on screen.
        form.setWithheldAccessions(withheldAccessions);
        // }
        for (ResultEntryAlert alert : alerts) {
            resultUpdateList.stream()
                    .filter(saved -> saved.getAnalysis() != null
                            && alert.getAnalysisId().equals(saved.getAnalysis().getId())
                            && (alert.getComponentId() == null || (saved.getTestResult() != null
                                    && alert.getComponentId().equals(saved.getTestResult().getComponentId()))))
                    .findFirst().ifPresent(alert::setResult);
        }
        updaters = new ArrayList<>(updaters);
        updaters.add(acknowledgementService.acknowledgementRecorder(alerts,
                ResultEntryAcknowledgement.SOURCE_VALIDATION, getSysUserId(request)));
        try {
            updaters.addAll(reviewSteps(analysisUpdateList, resultItemList));
        } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
            return refusalForForm(e);
        }
        try {
            resultValidationService.persistdata(deletableList, analysisUpdateList, resultUpdateList, resultItemList,
                    sampleUpdateList, noteUpdateList, resultSaveService, updaters, getSysUserId(request));

            try {
                fhirTransformService.transformPersistResultValidationFhirObjects(deletableList, analysisUpdateList,
                        resultUpdateList, resultItemList, sampleUpdateList, noteUpdateList);
            } catch (FhirLocalPersistingException e) {
                LogEvent.logError(e);
            }
        } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
            return refusalForForm(e);
        } catch (LIMSRuntimeException e) {
            return saveFailure(e);
        }
        raiseAlertsForCorrections(correctedList, raised);

        for (IResultUpdate updater : updaters) {

            // updater.postTransactionalCommitUpdate(resultSaveService);
        }

        // route save back to RetroC specific ResultValidationRetroCAction
        // if
        // (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.configurationName,
        // "CI RetroCI"))
        // redirectAttributes.addFlashAttribute(FWD_SUCCESS, true);
        if (isBlankOrNull(testSectionName)) {
            // return findForward(forward, form);
            return org.springframework.http.ResponseEntity.ok(form);
        } else {
            Map<String, String> params = new HashMap<>();
            params.put("type", testSectionName);
            params.put("test", testName);
            // return getForwardWithParameters(findForward(forward, form), params);
        }

        return org.springframework.http.ResponseEntity.ok(form);
    }

    /**
     * OGC-1364 v2: the form save goes through the same review levels as the
     * Validation page. A release records the last level, or is refused while
     * earlier levels are unsigned; a rejection restarts the review.
     */
    private List<IResultUpdate> reviewSteps(List<Analysis> analysisUpdateList, List<AnalysisItem> items) {
        List<IResultUpdate> steps = new ArrayList<>();
        if (!analysisReviewService.isEnabled()) {
            return steps;
        }
        IStatusService statusService = SpringContext.getBean(IStatusService.class);
        String finalized = statusService.getStatusID(AnalysisStatus.Finalized);
        String rejected = statusService.getStatusID(AnalysisStatus.BiologistRejected);
        for (Analysis analysis : analysisUpdateList) {
            if (finalized.equals(analysis.getStatusId())) {
                Long signatureId = items.stream().filter(item -> analysis.getId().equals(item.getAnalysisId()))
                        .map(AnalysisItem::getSignatureId).filter(java.util.Objects::nonNull).findFirst().orElse(null);
                steps.add(analysisReviewService.finalLevelRecorder(analysis, getSysUserId(request), signatureId));
            } else if (rejected.equals(analysis.getStatusId())) {
                steps.add(analysisReviewService.restartRecorder(analysis,
                        org.openelisglobal.validationpolicy.valueholder.AnalysisReviewSignOff.SupersededReason.REJECTED,
                        getSysUserId(request)));
            }
        }
        return steps;
    }

    private org.springframework.http.ResponseEntity<Object> refusalForForm(
            org.openelisglobal.validationpolicy.service.ReviewSignRefusedException refusal) {
        org.springframework.http.ResponseEntity<Map<String, Object>> refused = reviewRefusal(refusal);
        return org.springframework.http.ResponseEntity.status(refused.getStatusCode()).body(refused.getBody());
    }

    /**
     * Persists the validator's QC failure acknowledgment (S-08 FR-04) for every lab
     * number the request names: {@code accessionNumbers} for the lab numbers of a
     * validation page, or the single {@code accessionNumber}. Each failed-QC
     * analysis of those samples that has no acknowledgment yet gets one, so the
     * release gate in ResultValidationServiceImpl.persistdata lets their results
     * through. With {@code analysisIds}, the failures the page listed, only those
     * are acknowledged: a failure recorded after the page loaded was not seen, so
     * it waits for the next load, and a listed id that is no such failure gets
     * nothing. 400 without a lab number or a justification of 1 to 500 characters,
     * 404 (and nothing recorded) when a lab number is unknown.
     */
    @PostMapping(value = "AccessionValidation/qc-acknowledgment", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Void> acknowledgeQcFailures(HttpServletRequest request,
            @RequestBody QcAcknowledgmentRequest body) {
        Set<String> accessionNumbers = body == null ? Set.of() : body.labNumbers();
        if (accessionNumbers.isEmpty()) {
            return org.springframework.http.ResponseEntity.badRequest().build();
        }
        String justification = body.getJustification() == null ? "" : body.getJustification().trim();
        if (justification.isEmpty() || justification.length() > 500) {
            return org.springframework.http.ResponseEntity.badRequest().build();
        }
        for (String accessionNumber : accessionNumbers) {
            if (sampleService.getSampleByAccessionNumber(accessionNumber) == null) {
                return org.springframework.http.ResponseEntity.notFound().build();
            }
        }

        List<org.openelisglobal.resultvalidation.bean.QcFailureItem> failures = SpringContext
                .getBean(ResultsValidationUtility.class).findUnacknowledgedQcFailuresForAccessions(accessionNumbers);
        Set<String> listed = body.listedAnalysisIds();
        if (!listed.isEmpty()) {
            failures = failures.stream().filter(failure -> listed.contains(failure.getAnalysisId())).toList();
        }
        if (failures.isEmpty()) {
            return org.springframework.http.ResponseEntity.noContent().build();
        }

        Integer sysUserId;
        try {
            sysUserId = Integer.valueOf(getSysUserId(request));
        } catch (NumberFormatException e) {
            return org.springframework.http.ResponseEntity.status(500).build();
        }
        List<String> analysisIds = new ArrayList<>();
        for (org.openelisglobal.resultvalidation.bean.QcFailureItem failure : failures) {
            analysisIds.add(failure.getAnalysisId());
        }
        resultValidationService.acknowledgeQcFailures(analysisIds, sysUserId, justification);
        return org.springframework.http.ResponseEntity.noContent().build();
    }

    /** Request body for {@link #acknowledgeQcFailures}. */
    public static class QcAcknowledgmentRequest {
        private String accessionNumber;
        private List<String> accessionNumbers;
        private List<String> analysisIds;
        private String justification;

        public String getAccessionNumber() {
            return accessionNumber;
        }

        public List<String> getAnalysisIds() {
            return analysisIds;
        }

        public void setAnalysisIds(List<String> analysisIds) {
            this.analysisIds = analysisIds;
        }

        /** The analysis ids of the failures the page listed, without blanks. */
        Set<String> listedAnalysisIds() {
            Set<String> listed = new LinkedHashSet<>();
            if (analysisIds != null) {
                for (String analysisId : analysisIds) {
                    if (StringUtils.isNotBlank(analysisId)) {
                        listed.add(analysisId.trim());
                    }
                }
            }
            return listed;
        }

        public void setAccessionNumber(String accessionNumber) {
            this.accessionNumber = accessionNumber;
        }

        public List<String> getAccessionNumbers() {
            return accessionNumbers;
        }

        public void setAccessionNumbers(List<String> accessionNumbers) {
            this.accessionNumbers = accessionNumbers;
        }

        public String getJustification() {
            return justification;
        }

        public void setJustification(String justification) {
            this.justification = justification;
        }

        /** Every lab number the request names, without blanks or repeats. */
        Set<String> labNumbers() {
            Set<String> labNumbers = new LinkedHashSet<>();
            if (accessionNumbers != null) {
                for (String labNumber : accessionNumbers) {
                    if (StringUtils.isNotBlank(labNumber)) {
                        labNumbers.add(labNumber.trim());
                    }
                }
            }
            if (StringUtils.isNotBlank(accessionNumber)) {
                labNumbers.add(accessionNumber.trim());
            }
            return labNumbers;
        }
    }

    private Errors validateModifiedItems(List<AnalysisItem> resultItemList) {
        Errors errors = new BaseErrors();

        for (AnalysisItem item : resultItemList) {
            Errors errorList = new BaseErrors();
            validateQuantifiableItems(item, errorList);

            if (errorList.hasErrors()) {
                StringBuilder augmentedAccession = new StringBuilder(item.getAccessionNumber());
                augmentedAccession.append(" : ");
                augmentedAccession.append(item.getTestName());
                String errorMsg = "errors.followingAccession";
                errors.reject(errorMsg, new String[] { augmentedAccession.toString() }, errorMsg);
                errors.addAllErrors(errorList);
            }
        }

        return errors;
    }

    public void validateQuantifiableItems(AnalysisItem analysisItem, Errors errorList) {
        if (analysisItem.isHasQualifiedResult() && isBlankOrNull(analysisItem.getQualifiedResultValue())
                && analysisItemWillBeUpdated(analysisItem)) {
            errorList.reject("errors.missing.result.details", new String[] { "Result" },
                    "errors.missing.result.details");
        }
        // verify that qualifiedResultValue has been entered if required
        if (!isBlankOrNull(analysisItem.getQualifiedDictionaryId())) {
            String[] qualifiedDictionaryIds = analysisItem.getQualifiedDictionaryId().replace("[", "").replace("]", "")
                    .split(",");
            Set<String> qualifiedDictIdsSet = new HashSet<>(Arrays.asList(qualifiedDictionaryIds));

            if (qualifiedDictIdsSet.contains(analysisItem.getResult())
                    && isBlankOrNull(analysisItem.getQualifiedResultValue())) {
                errorList.reject("errors.missing.result.details", new String[] { "Result" },
                        "errors.missing.result.details");
            }
        }
    }

    /**
     * @param correctedList receives the results whose value the validator changed,
     *                      for {@link #raiseAlertsForCorrections} once they are
     *                      saved
     * @return accession numbers whose release was withheld by an open QC failure —
     *         surfaced on the save response so the frontend can warn.
     */
    private List<String> createUpdateList(List<AnalysisItem> analysisItems, List<Analysis> analysisUpdateList,
            List<Result> resultUpdateList, List<Note> noteUpdateList, List<Result> deletableList,
            IResultSaveService resultValidationSave, boolean areListeners, List<Result> correctedList) {

        Set<String> blocked = analysisIdsBlockedFromRelease(analysisItems);

        List<String> analysisIdList = new ArrayList<>();
        Set<String> withheldAccessions = new LinkedHashSet<>();

        for (AnalysisItem analysisItem : analysisItems) {
            if (!analysisItem.isReadOnly() && analysisItemWillBeUpdated(analysisItem)) {

                Analysis analysis = analysisService.get(analysisItem.getAnalysisId());
                analysis.setSysUserId(getSysUserId(request));
                boolean componentOnly = analysisItem.getIsAccepted() && !blocked.contains(analysis.getId())
                        && otherComponentsAwaitValidation(analysis, analysisItem, analysisItems);

                if (!componentOnly && !analysisIdList.contains(analysis.getId())) {

                    boolean releaseBlocked = analysisItem.getIsAccepted() && blocked.contains(analysis.getId());
                    if (releaseBlocked) {
                        // Withhold only the status change. Notes the tech typed are still
                        // saved below, and rejection stays available — for a result whose
                        // control failed, rejecting is usually the correct action.
                        withheldAccessions.add(analysisItem.getAccessionNumber());
                        LogEvent.logWarn(this.getClass().getName(), "createUpdateList",
                                "Release of analysis " + analysis.getId() + " withheld: open QC failure");
                    }

                    if (analysisItem.getIsAccepted() && !releaseBlocked) {
                        analysis.setStatusId(
                                SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized));
                        analysis.setReleasedDate(new java.sql.Timestamp(System.currentTimeMillis()));
                        analysisIdList.add(analysis.getId());
                        analysisUpdateList.add(analysis);
                    }

                    if (analysisItem.getIsRejected()) {
                        analysis.setStatusId(SpringContext.getBean(IStatusService.class)
                                .getStatusID(AnalysisStatus.BiologistRejected));
                        analysisIdList.add(analysis.getId());
                        analysisUpdateList.add(analysis);
                    }
                }

                createNeededNotes(analysisItem, analysis, noteUpdateList);

                List<Result> results = new ArrayList<>();
                if (areResults(analysisItem)) {
                    results = createResultFromAnalysisItem(analysisItem, analysis, analysis, noteUpdateList,
                            deletableList, correctedList);
                    for (Result result : results) {
                        resultUpdateList.add(result);

                        if (!componentOnly && areListeners) {
                            addResultSets(analysis, result, resultValidationSave);
                        }
                    }
                }
                if (componentOnly) {
                    markComponentValidated(analysis, analysisItem, results, resultUpdateList, deletableList);
                }
            }
        }
        clearComponentMarks(analysisIdList, resultUpdateList);
        return new ArrayList<>(withheldAccessions);
    }

    /**
     * A test that is released or sent back no longer has components validated on
     * their own: every mark is cleared, so a later correction re-opens all of its
     * components alike, whichever order they were first validated in.
     */
    private void clearComponentMarks(List<String> settledAnalysisIds, List<Result> resultUpdateList) {
        ResultService resultService = SpringContext.getBean(ResultService.class);
        for (String analysisId : settledAnalysisIds) {
            for (Result stored : resultService.getResultsByAnalysis(analysisService.get(analysisId))) {
                if (stored.getValidatedDate() == null) {
                    continue;
                }
                Result pending = resultUpdateList.stream().filter(r -> stored.getId().equals(r.getId())).findFirst()
                        .orElse(null);
                if (pending != null) {
                    pending.setValidatedDate(null);
                } else {
                    stored.setValidatedDate(null);
                    stored.setSysUserId(getSysUserId(request));
                    resultUpdateList.add(stored);
                }
            }
        }
    }

    /**
     * True when the accepted row is one component of a multi-component test and
     * another component that has a result is neither validated yet nor accepted in
     * this same save, or a required component has no result yet (OGC-1608). The
     * test is then not released: only this component is marked validated, and the
     * test is released with its last component.
     */
    private boolean otherComponentsAwaitValidation(Analysis analysis, AnalysisItem accepted,
            List<AnalysisItem> analysisItems) {
        if (isBlankOrNull(accepted.getResultId())) {
            return false;
        }
        ResultService resultService = SpringContext.getBean(ResultService.class);
        RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
        Result acceptedResult = resultService.get(accepted.getResultId());
        if (acceptedResult == null) {
            return false;
        }
        String acceptedComponent = scope.componentIdOf(acceptedResult);
        if (acceptedComponent == null) {
            return false;
        }
        List<Result> stored = resultService.getResultsByAnalysis(analysis);
        Map<String, String> componentResults = new HashMap<>();
        for (Result other : stored) {
            if (other.getParentResult() == null && !isBlankOrNull(other.getValue())) {
                componentResults.put(scope.componentIdOf(other), other.getValue());
            }
            if (other.getParentResult() != null || other.getId().equals(acceptedResult.getId())
                    || isBlankOrNull(other.getValue()) || other.getValidatedDate() != null
                    || acceptedComponent.equals(scope.componentIdOf(other))) {
                continue;
            }
            boolean acceptedNow = analysisItems.stream()
                    .anyMatch(item -> item.getIsAccepted() && other.getId().equals(item.getResultId()));
            if (!acceptedNow) {
                return true;
            }
        }
        return !SpringContext.getBean(TestResultComponentService.class)
                .getRequiredComponentsWithoutResult(analysisService.getTest(analysis).getId(), componentResults)
                .isEmpty();
    }

    private void markComponentValidated(Analysis analysis, AnalysisItem accepted, List<Result> saved,
            List<Result> resultUpdateList, List<Result> deletableList) {
        java.sql.Timestamp now = new java.sql.Timestamp(System.currentTimeMillis());
        ResultService resultService = SpringContext.getBean(ResultService.class);
        RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
        String componentId = scope.componentIdOf(resultService.get(accepted.getResultId()));
        saved.forEach(result -> result.setValidatedDate(now));
        for (Result stored : resultService.getResultsByAnalysis(analysis)) {
            boolean handled = java.util.stream.Stream.concat(saved.stream(), deletableList.stream())
                    .anyMatch(r -> stored.getId().equals(r.getId()));
            if (!handled && java.util.Objects.equals(componentId, scope.componentIdOf(stored))) {
                stored.setValidatedDate(now);
                stored.setSysUserId(getSysUserId(request));
                resultUpdateList.add(stored);
            }
        }
    }

    private void createNeededNotes(AnalysisItem analysisItem, Analysis analysis, List<Note> noteUpdateList) {
        if (analysisItem.getIsRejected()) {
            Note note = noteService.createSavableNote(analysis, NoteType.INTERNAL,
                    MessageUtil.getMessage("validation.note.retest"), RESULT_SUBJECT, getSysUserId(request));
            noteUpdateList.add(note);
        }

        if (!GenericValidator.isBlankOrNull(analysisItem.getNote())) {
            Note note = noteService.createSavableNote(analysis, noteTypeFor(analysisItem), analysisItem.getNote(),
                    noteSubjectFor(analysisItem), getSysUserId(request));
            noteUpdateList.add(note);
        }
    }

    /**
     * Visibility axis (FR-F1): a chosen "E"/"I" wins; a row saved without a choice
     * keeps the legacy inference — external when accepted, internal otherwise.
     */
    private NoteType noteTypeFor(AnalysisItem analysisItem) {
        if (Note.EXTERNAL.equals(analysisItem.getNoteVisibility())) {
            return NoteType.EXTERNAL;
        }
        if (Note.INTERNAL.equals(analysisItem.getNoteVisibility())) {
            return NoteType.INTERNAL;
        }
        return analysisItem.getIsAccepted() ? NoteType.EXTERNAL : NoteType.INTERNAL;
    }

    /** Context axis (FR-F1): recorded in the subject, as Results Entry does. */
    private String noteSubjectFor(AnalysisItem analysisItem) {
        if (NOTE_CONTEXT_MODIFICATION.equals(analysisItem.getNoteContext())) {
            return MODIFICATION_NOTE_SUBJECT;
        }
        if (NOTE_CONTEXT_VALIDATION.equals(analysisItem.getNoteContext())) {
            return VALIDATION_NOTE_SUBJECT;
        }
        return RESULT_SUBJECT;
    }

    /**
     * OGC-1028 (Validation v4 slice V2, FR-D1) — validate and release ONE analysis
     * from its review panel. Unlike the batch save this is not bound to the session
     * page cache: the analysis is resolved by path id and must still be awaiting
     * validation, otherwise 409 tells the panel the page has gone stale. The row's
     * note is saved with the visibility the validator chose.
     */
    @PostMapping(value = "AccessionValidation/analysis/{analysisId}/release", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> releaseAnalysis(@PathVariable String analysisId,
            @RequestBody AnalysisItem item) {
        Analysis analysis = findAnalysis(analysisId);
        if (analysis == null) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        if (!isAwaitingValidation(analysis)) {
            return errorResponse(409, "notAwaitingValidation");
        }
        org.springframework.http.ResponseEntity<Map<String, Object>> stale = rejectIfStale(item, analysis);
        if (stale != null) {
            return stale;
        }
        bindRowToAnalysis(item, analysis);
        item.setIsAccepted(true);
        item.setIsRejected(false);
        if (isBlankOrNull(item.getNoteContext())) {
            item.setNoteContext(NOTE_CONTEXT_VALIDATION);
        }
        Errors errors = new BaseErrors();
        validateQuantifiableItems(item, errors);
        if (errors.hasErrors()) {
            return errorResponse(400, "invalidResult");
        }

        List<IResultUpdate> registered = ValidationUpdateRegister.getRegisteredUpdaters();
        List<IResultUpdate> updaters = new ArrayList<>(registered);
        IResultUpdate finalLevel = null;
        if (analysisReviewService.isEnabled()) {
            try {
                if (!analysisReviewService.stateOf(analysis, getSysUserId(request)).finalLevel()) {
                    return signEarlierLevel(analysis, item);
                }
                finalLevel = analysisReviewService.finalLevelRecorder(analysis, getSysUserId(request),
                        item.getSignatureId());
            } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
                return reviewRefusal(e);
            }
        }
        IResultSaveService resultSaveService = new ResultValidationSaveService();
        List<Analysis> analysisUpdateList = new ArrayList<>();
        ArrayList<Result> resultUpdateList = new ArrayList<>();
        ArrayList<Note> noteUpdateList = new ArrayList<>();
        List<Result> deletableList = new ArrayList<>();
        List<AnalysisItem> items = new ArrayList<>();
        items.add(item);
        List<Result> correctedList = new ArrayList<>();
        Set<String> raised = priorityRaisedBefore(Collections.singletonList(analysisId));
        if (!createUpdateList(items, analysisUpdateList, resultUpdateList, noteUpdateList, deletableList,
                resultSaveService, !registered.isEmpty(), correctedList).isEmpty()) {
            return errorResponse(409, "qcHold");
        }
        // Accepting one part of the test leaves it awaiting validation, so the last
        // level is signed only when the test is released.
        if (finalLevel != null && !analysisUpdateList.isEmpty()) {
            updaters.add(finalLevel);
        }
        return alertOnSave(persistSingleAnalysis(analysisId, items, analysisUpdateList, resultUpdateList,
                noteUpdateList, deletableList, resultSaveService, updaters,
                analysisUpdateList.isEmpty() ? "accepted" : "released"), correctedList, raised);
    }

    /**
     * OGC-1364 v2: signs a review level that is not the last. The analysis stays
     * awaiting validation; the validator's note, if any, is kept with it.
     */
    private org.springframework.http.ResponseEntity<Map<String, Object>> signEarlierLevel(Analysis analysis,
            AnalysisItem item) {
        org.openelisglobal.validationpolicy.form.ReviewState state = analysisReviewService.signEarlierLevel(analysis,
                getSysUserId(request), item.getSignatureId());
        saveReviewNote(analysis, item);
        Map<String, Object> body = new HashMap<>();
        body.put("analysisId", analysis.getId());
        body.put("outcome", "levelSigned");
        body.put("level", state.signOffs().size());
        body.put("levels", state.levels());
        return org.springframework.http.ResponseEntity.ok(body);
    }

    private void saveReviewNote(Analysis analysis, AnalysisItem item) {
        if (!isBlankOrNull(item.getNote())) {
            Note note = noteService.createSavableNote(analysis, noteTypeFor(item), item.getNote(),
                    VALIDATION_NOTE_SUBJECT, getSysUserId(request));
            if (!noteService.duplicateNoteExists(note)) {
                noteService.insert(note);
            }
        }
    }

    private org.springframework.http.ResponseEntity<Map<String, Object>> reviewRefusal(
            org.openelisglobal.validationpolicy.service.ReviewSignRefusedException refusal) {
        int status = switch (refusal.getCode()) {
        case "roleRequired", "validationRightsRequired", "selfValidationBlocked" -> 403;
        case "signatureUnknown", "signatureMismatch" -> 400;
        default -> 409;
        };
        return errorResponse(status, refusal.getCode());
    }

    /**
     * OGC-1028 (FR-D4) — a validator corrects a result without releasing it. Gated
     * by the same two settings Results Entry honours: {@code modify results role}
     * (403) and {@code modify results note required} (400). The analysis stays
     * awaiting validation, its revision advances so the queue's "Modified" signal
     * lights, and the reason is stored as a modification note with the chosen
     * visibility. A corrected value raises the Alerts dashboard entry and in-app
     * rule alerts at once, as Results Entry does (OGC-1743); email and SMS rules
     * wait for the release.
     */
    @PostMapping(value = "AccessionValidation/analysis/{analysisId}/modify", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> modifyAnalysisResult(
            @PathVariable String analysisId, @RequestBody AnalysisItem item) {
        Analysis analysis = findAnalysis(analysisId);
        if (analysis == null) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        if (!isAwaitingValidation(analysis)) {
            return errorResponse(409, "notAwaitingValidation");
        }
        org.springframework.http.ResponseEntity<Map<String, Object>> stale = rejectIfStale(item, analysis);
        if (stale != null) {
            return stale;
        }
        if (org.openelisglobal.result.action.util.ResultUtil.modifyResultsRoleBased()
                && org.openelisglobal.result.action.util.ResultUtil.userNotInRole(request)) {
            return errorResponse(403, "modifyRoleRequired");
        }
        if (ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.notesRequiredForModifyResults, "true")
                && isBlankOrNull(item.getNote())) {
            return errorResponse(400, "modificationReasonRequired");
        }
        bindRowToAnalysis(item, analysis);
        item.setIsAccepted(false);
        item.setIsRejected(false);
        item.setNoteContext(NOTE_CONTEXT_MODIFICATION);
        if (!areResults(item)) {
            return errorResponse(400, "resultRequired");
        }
        Errors errors = new BaseErrors();
        validateQuantifiableItems(item, errors);
        if (errors.hasErrors()) {
            return errorResponse(400, "invalidResult");
        }
        List<ResultEntryAlert> alerts = acknowledgementService.alertsForValidationItems(List.of(item));
        List<ResultEntryAlert> owed = alerts.stream().filter(alert -> !alert.isAcknowledged())
                .collect(Collectors.toList());
        if (!owed.isEmpty()) {
            return org.springframework.http.ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(acknowledgementService.refusalBody(owed));
        }

        Set<String> raised = priorityRaisedBefore(Collections.singletonList(analysisId));
        analysis.setSysUserId(getSysUserId(request));
        analysis.setRevision(
                org.openelisglobal.resultvalidation.util.ValidationSignals.nextRevision(analysis.getRevision()));
        List<Analysis> analysisUpdateList = new ArrayList<>();
        analysisUpdateList.add(analysis);
        ArrayList<Note> noteUpdateList = new ArrayList<>();
        if (!isBlankOrNull(item.getNote())) {
            noteUpdateList.add(noteService.createSavableNote(analysis, noteTypeFor(item), item.getNote(),
                    MODIFICATION_NOTE_SUBJECT, getSysUserId(request)));
        }
        List<Result> deletableList = new ArrayList<>();
        List<Result> correctedList = new ArrayList<>();
        ArrayList<Result> resultUpdateList = new ArrayList<>(
                createResultFromAnalysisItem(item, analysis, analysis, noteUpdateList, deletableList, correctedList));
        alerts.forEach(alert -> resultUpdateList.stream().findFirst().ifPresent(alert::setResult));
        List<AnalysisItem> items = new ArrayList<>();
        items.add(item);
        List<IResultUpdate> updaters = new ArrayList<>(ValidationUpdateRegister.getRegisteredUpdaters());
        updaters.add(acknowledgementService.acknowledgementRecorder(alerts,
                ResultEntryAcknowledgement.SOURCE_VALIDATION, getSysUserId(request)));
        updaters.add(analysisReviewService.restartRecorder(analysis,
                org.openelisglobal.validationpolicy.valueholder.AnalysisReviewSignOff.SupersededReason.MODIFIED,
                getSysUserId(request)));
        return alertOnSave(persistSingleAnalysis(analysisId, items, analysisUpdateList, resultUpdateList,
                noteUpdateList, deletableList, new ResultValidationSaveService(), updaters, "modified"), correctedList,
                raised);
    }

    /**
     * The save's response, after raising the alerts of the values it corrected when
     * it succeeded.
     */
    private org.springframework.http.ResponseEntity<Map<String, Object>> alertOnSave(
            org.springframework.http.ResponseEntity<Map<String, Object>> saved, List<Result> correctedList,
            Set<String> raised) {
        if (saved.getStatusCode().is2xxSuccessful()) {
            raiseAlertsForCorrections(correctedList, raised);
        }
        return saved;
    }

    /**
     * Read before the save: the analyses that already wait for validation as
     * priority results. Their validators were told when they became one, so a
     * correction that keeps them one does not tell them again (OGC-1506). A read
     * that fails leaves the set empty, so the save goes ahead and at worst repeats
     * a notice.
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
     * OGC-1743: a value the validator changed, by Modify or on release, posts the
     * same CRITICAL_RESULT entry on the Alerts dashboard and fires the same in-app
     * rule alerts as a value saved on Results Entry. Only changed values are
     * evaluated: a value released as entered was evaluated when it was entered.
     */
    private void raiseAlertsForCorrections(List<Result> correctedList, Set<String> raised) {
        if (testAlertEvaluationService == null || correctedList.isEmpty()) {
            return;
        }
        String sysUserId = getSysUserId(request);
        for (Result corrected : correctedList) {
            try {
                testAlertEvaluationService.evaluateAndDispatch(corrected, sysUserId, raised);
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
    }

    private org.springframework.http.ResponseEntity<Map<String, Object>> persistSingleAnalysis(String analysisId,
            List<AnalysisItem> items, List<Analysis> analysisUpdateList, ArrayList<Result> resultUpdateList,
            ArrayList<Note> noteUpdateList, List<Result> deletableList, IResultSaveService resultSaveService,
            List<IResultUpdate> updaters, String outcome) {
        ArrayList<Sample> sampleUpdateList = new ArrayList<>();
        try {
            resultValidationService.persistdata(deletableList, analysisUpdateList, resultUpdateList, items,
                    sampleUpdateList, noteUpdateList, resultSaveService, updaters, getSysUserId(request));
        } catch (org.openelisglobal.resultvalidation.exception.QcAcknowledgmentRequiredException e) {
            return errorResponse(409, "qcAcknowledgmentRequired");
        } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
            return reviewRefusal(e);
        } catch (RuntimeException e) {
            org.springframework.http.ResponseEntity<Map<String, Object>> conflict = concurrentUpdate(e, analysisId);
            if (conflict != null) {
                return conflict;
            }
            if (!(e instanceof LIMSRuntimeException)) {
                throw e;
            }
            LogEvent.logError(e);
            return errorResponse(500, "persistFailed");
        }
        try {
            fhirTransformService.transformPersistResultValidationFhirObjects(deletableList, analysisUpdateList,
                    resultUpdateList, items, sampleUpdateList, noteUpdateList);
        } catch (FhirLocalPersistingException e) {
            LogEvent.logError(e);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("analysisId", analysisId);
        body.put("outcome", outcome);
        return org.springframework.http.ResponseEntity.ok(body);
    }

    private Analysis findAnalysis(String analysisId) {
        try {
            return analysisService.get(analysisId);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean isAwaitingValidation(Analysis analysis) {
        return analysis.getStatusId() != null && getValidationStatus().contains(analysis.getStatusId());
    }

    /**
     * The row echoes what the queue GET served; the identifiers that drive the save
     * are re-derived from the analysis itself so a stale or edited row cannot
     * redirect the write.
     */
    private void bindRowToAnalysis(AnalysisItem item, Analysis analysis) {
        item.setAnalysisId(analysis.getId());
        item.setReadOnly(false);
        if (analysis.getSampleItem() != null && analysis.getSampleItem().getSample() != null) {
            item.setAccessionNumber(analysis.getSampleItem().getSample().getAccessionNumber());
        }
        if (isBlankOrNull(item.getTestId()) && analysis.getTest() != null) {
            item.setTestId(analysis.getTest().getId());
        }
    }

    private org.springframework.http.ResponseEntity<Map<String, Object>> errorResponse(int status, String code) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", code);
        return org.springframework.http.ResponseEntity.status(status).body(body);
    }

    /**
     * Request body for {@link #releaseAllClear}: the page's search key (so the
     * server reloads the very same queue) plus the rows the client holds as Clear
     * (for their identifiers and the validator's note).
     */
    public static class BulkReleaseRequest {
        private String accessionNumber;
        private String testSectionId;
        private String testDate;
        private Boolean doRange;
        private List<AnalysisItem> rows;
        // OGC-1418: the one-page search's full scope, so the release covers exactly
        // the rows that search shows
        private String labNumberFrom;
        private String labNumberTo;
        private String fromDate;
        private String toDate;
        private String patientId;
        private Long signatureId;

        public Long getSignatureId() {
            return signatureId;
        }

        public void setSignatureId(Long signatureId) {
            this.signatureId = signatureId;
        }

        public ValidationQueueFilter queueFilter() {
            return new ValidationQueueFilter(labNumberFrom, labNumberTo, testSectionId, fromDate, toDate, patientId);
        }

        public boolean hasQueueFilter() {
            return !(isBlankOrNull(labNumberFrom) && isBlankOrNull(testSectionId) && isBlankOrNull(fromDate)
                    && isBlankOrNull(toDate) && isBlankOrNull(patientId));
        }

        public String getLabNumberFrom() {
            return labNumberFrom;
        }

        public void setLabNumberFrom(String labNumberFrom) {
            this.labNumberFrom = labNumberFrom;
        }

        public String getLabNumberTo() {
            return labNumberTo;
        }

        public void setLabNumberTo(String labNumberTo) {
            this.labNumberTo = labNumberTo;
        }

        public String getFromDate() {
            return fromDate;
        }

        public void setFromDate(String fromDate) {
            this.fromDate = fromDate;
        }

        public String getToDate() {
            return toDate;
        }

        public void setToDate(String toDate) {
            this.toDate = toDate;
        }

        public String getPatientId() {
            return patientId;
        }

        public void setPatientId(String patientId) {
            this.patientId = patientId;
        }

        public String getAccessionNumber() {
            return accessionNumber;
        }

        public void setAccessionNumber(String accessionNumber) {
            this.accessionNumber = accessionNumber;
        }

        public String getTestSectionId() {
            return testSectionId;
        }

        public void setTestSectionId(String testSectionId) {
            this.testSectionId = testSectionId;
        }

        public String getTestDate() {
            return testDate;
        }

        public void setTestDate(String testDate) {
            this.testDate = testDate;
        }

        public Boolean getDoRange() {
            return doRange;
        }

        public void setDoRange(Boolean doRange) {
            this.doRange = doRange;
        }

        public List<AnalysisItem> getRows() {
            return rows;
        }

        public void setRows(List<AnalysisItem> rows) {
            this.rows = rows;
        }
    }

    /**
     * OGC-1029 (Validation v4 slice V3, FR-B2/B4) — the guarded bulk release. The
     * only bulk action on the page: it releases the requested analyses that the
     * SERVER finds in the Clear lane right now (re-derived from a fresh load of the
     * same queue, never from the client's list), under one e-signature. Anything
     * abnormal, critical, flagged or no longer awaiting validation is skipped and
     * reported back by reason. A test that another of its components still holds
     * open is only validated in part and is reported as accepted, not released.
     * Gated by the "allow bulk release of clear results" site flag (403 when off).
     */
    @PostMapping(value = "AccessionValidation/release-clear", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> releaseAllClear(
            @RequestBody BulkReleaseRequest body) {
        if (!ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.ALLOW_BULK_RELEASE_CLEAR, "true")) {
            return errorResponse(403, "bulkReleaseDisabled");
        }
        if (body == null || body.getRows() == null || body.getRows().isEmpty()) {
            return errorResponse(400, "noRows");
        }

        List<AnalysisItem> serverRows = loadValidationRows(body);
        Map<String, List<AnalysisItem>> serverRowsByAnalysis = groupByAnalysis(serverRows);

        List<String> released = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        Map<String, Analysis> reviewed = new HashMap<>();
        for (Map.Entry<String, AnalysisItem> entry : clearCandidates(body, serverRowsByAnalysis, skipped).entrySet()) {
            List<AnalysisItem> group = serverRowsByAnalysis.get(entry.getKey());
            AnalysisItem clientRow = entry.getValue();
            if (analysisReviewService.isEnabled()) {
                Analysis analysis = findAnalysis(entry.getKey());
                org.openelisglobal.validationpolicy.form.ReviewState state = analysisReviewService.stateOf(analysis,
                        getSysUserId(request));
                if (!state.finalLevel()) {
                    skipped.add(skipReason(entry.getKey(), "earlierLevel"));
                    continue;
                }
                if (state.blockedReason() != null) {
                    skipped.add(skipReason(entry.getKey(), state.blockedReason()));
                    continue;
                }
                reviewed.put(entry.getKey(), analysis);
            }
            for (int i = 0; i < group.size(); i++) {
                AnalysisItem row = group.get(i);
                row.setIsAccepted(true);
                row.setIsRejected(false);
                row.setReadOnly(false);
                row.setNote(i == 0 ? clientRow.getNote() : null);
                row.setNoteVisibility(clientRow.getNoteVisibility());
                row.setNoteContext(isBlankOrNull(clientRow.getNoteContext()) ? NOTE_CONTEXT_VALIDATION
                        : clientRow.getNoteContext());
            }
            released.add(entry.getKey());
        }

        List<String> accepted = new ArrayList<>();
        Map<String, Object> result = new HashMap<>();
        result.put("released", released);
        result.put("accepted", accepted);
        result.put("skipped", skipped);
        if (released.isEmpty()) {
            return org.springframework.http.ResponseEntity.ok(result);
        }

        List<IResultUpdate> registered = ValidationUpdateRegister.getRegisteredUpdaters();
        List<IResultUpdate> updaters = new ArrayList<>(registered);
        IResultSaveService resultSaveService = new ResultValidationSaveService();
        List<Analysis> analysisUpdateList = new ArrayList<>();
        ArrayList<Result> resultUpdateList = new ArrayList<>();
        ArrayList<Note> noteUpdateList = new ArrayList<>();
        List<Result> deletableList = new ArrayList<>();
        boolean qcWithheld = !createUpdateList(serverRows, analysisUpdateList, resultUpdateList, noteUpdateList,
                deletableList, resultSaveService, !registered.isEmpty(), new ArrayList<>()).isEmpty();
        Set<String> updated = analysisUpdateList.stream().map(Analysis::getId).collect(Collectors.toSet());
        Set<String> componentsValidated = resultUpdateList.stream()
                .filter(r -> r.getValidatedDate() != null && r.getAnalysis() != null).map(r -> r.getAnalysis().getId())
                .collect(Collectors.toSet());
        released.removeIf(id -> {
            if (updated.contains(id)) {
                return false;
            }
            if (componentsValidated.contains(id)) {
                return accepted.add(id);
            }
            return qcWithheld && skipped.add(skipReason(id, "qcHold"));
        });
        try {
            for (String id : released) {
                Analysis analysis = reviewed.get(id);
                if (analysis != null) {
                    updaters.add(analysisReviewService.finalLevelRecorder(analysis, getSysUserId(request),
                            body.getSignatureId()));
                }
            }
        } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
            return reviewRefusal(e);
        }
        updaters.add(electronicSignatureService.releasedResultsRecorder(body.getSignatureId(), getSysUserId(request),
                body.getRows().stream().map(AnalysisItem::getAnalysisId).filter(java.util.Objects::nonNull).toList(),
                released));
        ArrayList<Sample> sampleUpdateList = new ArrayList<>();
        try {
            resultValidationService.persistdata(deletableList, analysisUpdateList, resultUpdateList, serverRows,
                    sampleUpdateList, noteUpdateList, resultSaveService, updaters, getSysUserId(request));
        } catch (org.openelisglobal.resultvalidation.exception.QcAcknowledgmentRequiredException e) {
            return errorResponse(409, "qcAcknowledgmentRequired");
        } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
            return reviewRefusal(e);
        } catch (RuntimeException e) {
            org.springframework.http.ResponseEntity<Map<String, Object>> conflict = concurrentUpdate(e, null);
            if (conflict != null) {
                return conflict;
            }
            if (!(e instanceof LIMSRuntimeException)) {
                throw e;
            }
            LogEvent.logError(e);
            return errorResponse(500, "persistFailed");
        }
        try {
            fhirTransformService.transformPersistResultValidationFhirObjects(deletableList, analysisUpdateList,
                    resultUpdateList, serverRows, sampleUpdateList, noteUpdateList);
        } catch (FhirLocalPersistingException e) {
            LogEvent.logError(e);
        }
        return org.springframework.http.ResponseEntity.ok(result);
    }

    /**
     * OGC-1364 v2 — signs the next review level of every requested row that the
     * SERVER finds in the Clear lane, under one e-signature meaning Reviewed. Only
     * levels before the last are signed here; the rows stay awaiting validation and
     * the last level is released with "Release all clear". A row at its last level,
     * one this person cannot sign, or one no longer clear is skipped and reported
     * by reason. Gated like the bulk release, and refused while sequential sign-off
     * is off.
     */
    @PostMapping(value = "AccessionValidation/sign-clear", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> signAllClear(
            @RequestBody BulkReleaseRequest body) {
        if (!ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.ALLOW_BULK_RELEASE_CLEAR, "true")) {
            return errorResponse(403, "bulkReleaseDisabled");
        }
        if (!analysisReviewService.isEnabled()) {
            return errorResponse(409, "sequentialSignOffOff");
        }
        if (body == null || body.getRows() == null || body.getRows().isEmpty()) {
            return errorResponse(400, "noRows");
        }
        String sysUserId = getSysUserId(request);
        try {
            analysisReviewService.checkReviewSignature(body.getSignatureId(), sysUserId);
        } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
            return reviewRefusal(e);
        }
        List<String> signed = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (Map.Entry<String, AnalysisItem> entry : clearCandidates(body, groupByAnalysis(loadValidationRows(body)),
                skipped).entrySet()) {
            Analysis analysis = findAnalysis(entry.getKey());
            try {
                analysisReviewService.signEarlierLevel(analysis, sysUserId, body.getSignatureId());
                saveReviewNote(analysis, entry.getValue());
                signed.add(entry.getKey());
            } catch (org.openelisglobal.validationpolicy.service.ReviewSignRefusedException e) {
                skipped.add(skipReason(entry.getKey(), e.getCode()));
            } catch (RuntimeException e) {
                if (!isConcurrentUpdate(e)) {
                    throw e;
                }
                skipped.add(skipReason(entry.getKey(), "stale"));
            }
        }
        Map<String, Object> result = new HashMap<>();
        result.put("signed", signed);
        result.put("skipped", skipped);
        return org.springframework.http.ResponseEntity.ok(result);
    }

    private static Map<String, List<AnalysisItem>> groupByAnalysis(List<AnalysisItem> serverRows) {
        Map<String, List<AnalysisItem>> byAnalysis = new LinkedHashMap<>();
        for (AnalysisItem row : serverRows) {
            byAnalysis.computeIfAbsent(row.getAnalysisId(), key -> new ArrayList<>()).add(row);
        }
        return byAnalysis;
    }

    /**
     * The requested rows a bulk action may touch: served to this user in the Clear
     * lane, not blocked by self-validation and not changed since the page loaded.
     * Each other row is added to {@code skipped} with its reason.
     */
    private Map<String, AnalysisItem> clearCandidates(BulkReleaseRequest body,
            Map<String, List<AnalysisItem>> serverRowsByAnalysis, List<Map<String, Object>> skipped) {
        Map<String, AnalysisItem> requested = new LinkedHashMap<>();
        for (AnalysisItem clientRow : body.getRows()) {
            if (clientRow != null && !isBlankOrNull(clientRow.getAnalysisId())) {
                requested.putIfAbsent(clientRow.getAnalysisId(), clientRow);
            }
        }
        Map<String, AnalysisItem> candidates = new LinkedHashMap<>();
        for (Map.Entry<String, AnalysisItem> entry : requested.entrySet()) {
            List<AnalysisItem> group = serverRowsByAnalysis.get(entry.getKey());
            if (group == null) {
                skipped.add(skipReason(entry.getKey(), "notFound"));
                continue;
            }
            if (group.stream().anyMatch(AnalysisItem::isSelfValidationBlocked)) {
                skipped.add(skipReason(entry.getKey(), "selfValidationBlocked"));
                continue;
            }
            if (!org.openelisglobal.resultvalidation.util.ValidationSignals.allClear(group)) {
                skipped.add(skipReason(entry.getKey(), "notClear"));
                continue;
            }
            AnalysisItem clientRow = entry.getValue();
            String servedToken = group.get(0).getAnalysisLastupdated();
            if (!isBlankOrNull(clientRow.getAnalysisLastupdated()) && !isBlankOrNull(servedToken)
                    && !clientRow.getAnalysisLastupdated().trim().equals(servedToken.trim())) {
                auditStaleConflict(findAnalysis(entry.getKey()), clientRow.getAnalysisLastupdated());
                skipped.add(skipReason(entry.getKey(), "stale"));
                continue;
            }
            candidates.put(entry.getKey(), clientRow);
        }
        return candidates;
    }

    private Map<String, Object> skipReason(String analysisId, String reason) {
        Map<String, Object> skip = new HashMap<>();
        skip.put("analysisId", analysisId);
        skip.put("reason", reason);
        return skip;
    }

    private static final String STALE_PAGE_CONFLICT_VALIDATION = "STALE_PAGE_CONFLICT_VALIDATION";

    /**
     * OGC-1030 (FR-J1) — the stale-page conflict guard. The row carries the
     * analysis's {@code lastupdated} as it was when the queue was served; if
     * another validator has acted since, the action is refused with 409 naming who
     * changed it and when, and the conflict is written to the audit trail.
     * {@code null} means the row is fresh.
     */
    private org.springframework.http.ResponseEntity<Map<String, Object>> rejectIfStale(AnalysisItem item,
            Analysis analysis) {
        if (!org.openelisglobal.resultvalidation.util.ValidationSignals.isStale(item.getAnalysisLastupdated(),
                analysis.getLastupdated())) {
            return null;
        }
        auditStaleConflict(analysis, item.getAnalysisLastupdated());
        return staleConflict(analysis);
    }

    /**
     * Two validators who release the same row at once both pass the stale check;
     * the second save then loses the optimistic lock on the analysis. That is the
     * same conflict, so it gets the same 409 and the page reloads the row.
     */
    private org.springframework.http.ResponseEntity<Map<String, Object>> concurrentUpdate(RuntimeException error,
            String analysisId) {
        if (!isConcurrentUpdate(error)) {
            return null;
        }
        Analysis current = analysisId == null ? null : findAnalysis(analysisId);
        return current == null ? errorResponse(409, "stale") : staleConflict(current);
    }

    private static boolean isConcurrentUpdate(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof jakarta.persistence.OptimisticLockException
                    || cause instanceof org.hibernate.StaleStateException
                    || cause instanceof org.springframework.dao.OptimisticLockingFailureException) {
                return true;
            }
        }
        return false;
    }

    private org.springframework.http.ResponseEntity<Map<String, Object>> staleConflict(Analysis analysis) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", "stale");
        body.put("analysisId", analysis.getId());
        if (analysis.getLastupdated() != null) {
            body.put("modifiedAt", analysis.getLastupdated().toString());
            body.put("analysisLastupdated", String.valueOf(analysis.getLastupdated().getTime()));
        }
        body.put("modifiedBy", resolveLastModifier(analysis));
        return org.springframework.http.ResponseEntity.status(409).body(body);
    }

    private void auditStaleConflict(Analysis analysis, String clientToken) {
        if (analysis == null) {
            return;
        }
        try {
            // history.activity is a one-character code (I/U/D); the event name and the
            // two tokens go in the changes payload, where the audit viewer shows them.
            org.openelisglobal.audittrail.valueholder.History history = new org.openelisglobal.audittrail.valueholder.History();
            history.setReferenceId(analysis.getId());
            history.setReferenceTable(org.openelisglobal.analysis.service.AnalysisServiceImpl.getTableReferenceId());
            history.setActivity(IActionConstants.AUDIT_TRAIL_UPDATE);
            history.setTimestamp(new java.sql.Timestamp(System.currentTimeMillis()));
            history.setSysUserId(getSysUserId(request));
            String current = analysis.getLastupdated() == null ? ""
                    : String.valueOf(analysis.getLastupdated().getTime());
            history.setChanges(
                    (STALE_PAGE_CONFLICT_VALIDATION + ": page token " + clientToken + " != current " + current)
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            historyDAO.insert(history);
        } catch (RuntimeException e) {
            LogEvent.logError(e);
        }
    }

    /**
     * Who last touched the analysis, from the audit history, named first name first
     * as the sign-offs name a user; a generic label when unknown.
     */
    private String resolveLastModifier(Analysis analysis) {
        try {
            org.openelisglobal.audittrail.valueholder.History latest = null;
            for (org.openelisglobal.audittrail.valueholder.History row : historyDAO.getHistoryByRefIdAndRefTableId(
                    analysis.getId(), org.openelisglobal.analysis.service.AnalysisServiceImpl.getTableReferenceId())) {
                if (latest == null || (row.getTimestamp() != null && latest.getTimestamp() != null
                        && row.getTimestamp().after(latest.getTimestamp()))) {
                    latest = row;
                }
            }
            if (latest != null && !isBlankOrNull(latest.getSysUserId())) {
                SystemUser user = systemUserService.getUserById(latest.getSysUserId());
                if (user != null) {
                    return StringUtils.trim(user.getNameForDisplay());
                }
            }
        } catch (RuntimeException e) {
            LogEvent.logError(e);
        }
        return MessageUtil.getMessage("label.results.anotherUser");
    }

    /**
     * OGC-1030 (FR-D3) — send one result back to the bench for retest: the analysis
     * returns to BiologistRejected (the pipeline restarts at level 1), the legacy
     * "Redo test" note is written and the validator's own note — required when the
     * "retest note required" flag is on — goes with it, internal by default.
     */
    @PostMapping(value = "AccessionValidation/analysis/{analysisId}/retest", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> sendForRetest(@PathVariable String analysisId,
            @RequestBody AnalysisItem item) {
        Analysis analysis = findAnalysis(analysisId);
        if (analysis == null) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        if (!isAwaitingValidation(analysis)) {
            return errorResponse(409, "notAwaitingValidation");
        }
        org.springframework.http.ResponseEntity<Map<String, Object>> stale = rejectIfStale(item, analysis);
        if (stale != null) {
            return stale;
        }
        if (ConfigurationProperties.getInstance().isPropertyValueEqual(
                ConfigurationProperties.Property.RETEST_NOTE_REQUIRED, "true") && isBlankOrNull(item.getNote())) {
            return errorResponse(400, "retestNoteRequired");
        }
        bindRowToAnalysis(item, analysis);
        item.setIsAccepted(false);
        item.setIsRejected(true);
        if (isBlankOrNull(item.getNoteContext())) {
            item.setNoteContext(NOTE_CONTEXT_VALIDATION);
        }
        if (isBlankOrNull(item.getNoteVisibility())) {
            item.setNoteVisibility(Note.INTERNAL);
        }

        List<IResultUpdate> registered = ValidationUpdateRegister.getRegisteredUpdaters();
        List<IResultUpdate> updaters = new ArrayList<>(registered);
        updaters.add(analysisReviewService.restartRecorder(analysis,
                org.openelisglobal.validationpolicy.valueholder.AnalysisReviewSignOff.SupersededReason.RETEST,
                getSysUserId(request)));
        IResultSaveService resultSaveService = new ResultValidationSaveService();
        List<Analysis> analysisUpdateList = new ArrayList<>();
        ArrayList<Result> resultUpdateList = new ArrayList<>();
        ArrayList<Note> noteUpdateList = new ArrayList<>();
        List<Result> deletableList = new ArrayList<>();
        List<AnalysisItem> items = new ArrayList<>();
        items.add(item);
        createUpdateList(items, analysisUpdateList, resultUpdateList, noteUpdateList, deletableList, resultSaveService,
                !registered.isEmpty(), new ArrayList<>());
        return persistSingleAnalysis(analysisId, items, analysisUpdateList, resultUpdateList, noteUpdateList,
                deletableList, resultSaveService, updaters, "retest");
    }

    /**
     * OGC-1030 (FR-D2) — reject a result as a quality event: the client files the
     * non-conformity through the same inline NCE form Results Entry uses, then
     * calls this to send the analysis back (BiologistRejected) with a rejection
     * note that cites the NCE number. Gated by {@code allowResultRejection} (403
     * when off).
     */
    @PostMapping(value = "AccessionValidation/analysis/{analysisId}/reject", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> rejectWithNonConformity(
            @PathVariable String analysisId, @RequestBody AnalysisItem item) {
        if (!ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.allowResultRejection, "true")) {
            return errorResponse(403, "rejectionDisabled");
        }
        Analysis analysis = findAnalysis(analysisId);
        if (analysis == null) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        if (!isAwaitingValidation(analysis)) {
            return errorResponse(409, "notAwaitingValidation");
        }
        org.springframework.http.ResponseEntity<Map<String, Object>> stale = rejectIfStale(item, analysis);
        if (stale != null) {
            return stale;
        }
        bindRowToAnalysis(item, analysis);
        item.setIsAccepted(false);
        item.setIsRejected(true);
        item.setNoteContext(NOTE_CONTEXT_VALIDATION);
        if (isBlankOrNull(item.getNoteVisibility())) {
            item.setNoteVisibility(Note.INTERNAL);
        }

        analysis.setSysUserId(getSysUserId(request));
        analysis.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.BiologistRejected));
        List<Analysis> analysisUpdateList = new ArrayList<>();
        analysisUpdateList.add(analysis);
        ArrayList<Note> noteUpdateList = new ArrayList<>();
        String rejectionText = isBlankOrNull(item.getNceNumber())
                ? MessageUtil.getMessage("validation.note.rejected.noNce")
                : MessageUtil.getMessage("validation.note.rejected", item.getNceNumber());
        noteUpdateList.add(noteService.createSavableNote(analysis, NoteType.INTERNAL, rejectionText,
                VALIDATION_NOTE_SUBJECT, getSysUserId(request)));
        if (!isBlankOrNull(item.getNote())) {
            noteUpdateList.add(noteService.createSavableNote(analysis, noteTypeFor(item), item.getNote(),
                    VALIDATION_NOTE_SUBJECT, getSysUserId(request)));
        }
        List<AnalysisItem> items = new ArrayList<>();
        items.add(item);
        List<IResultUpdate> updaters = new ArrayList<>(ValidationUpdateRegister.getRegisteredUpdaters());
        updaters.add(analysisReviewService.restartRecorder(analysis,
                org.openelisglobal.validationpolicy.valueholder.AnalysisReviewSignOff.SupersededReason.REJECTED,
                getSysUserId(request)));
        return persistSingleAnalysis(analysisId, items, analysisUpdateList, new ArrayList<>(), noteUpdateList,
                new ArrayList<>(), new ResultValidationSaveService(), updaters, "rejected");
    }

    /**
     * OGC-1030 (FR-A4) — the accession's auto-validated results: released at result
     * entry, never by a validator. Read-only, never part of the queue.
     */
    @GetMapping(value = "AccessionValidation/auto-validated", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<List<AnalysisItem>> autoValidatedForAccession(
            @RequestParam String accessionNumber) {
        Sample sample = isBlankOrNull(accessionNumber) ? null : getSample(accessionNumber);
        if (sample == null) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        List<AnalysisItem> rows = SpringContext.getBean(ResultsValidationUtility.class)
                .getAutoValidatedAnalysisBySample(sample);
        return org.springframework.http.ResponseEntity.ok(userService
                .filterAnalysisResultsByLabUnitRoles(getSysUserId(request), rows, Constants.ROLE_VALIDATION));
    }

    /**
     * The same three ways the page loads its queue (lab unit / accession / test
     * date, ranged or not), filtered by the validator's lab-unit roles exactly as
     * the GET is. The run QC and clear lane are marked on the rows of the analyses
     * the request names, the rows the bulk action decides on.
     */
    private List<AnalysisItem> loadValidationRows(BulkReleaseRequest body) {
        ResultsValidationUtility resultsValidationUtility = SpringContext.getBean(ResultsValidationUtility.class);
        List<AnalysisItem> rows = new ArrayList<>();
        boolean doRange = body.getDoRange() == null || body.getDoRange();
        if (body.hasQueueFilter()) {
            rows = loadQueue(body.queueFilter());
        } else if (doRange) {
            if (!(isBlankOrNull(body.getTestSectionId()) && isBlankOrNull(body.getAccessionNumber())
                    && isBlankOrNull(body.getTestDate()))) {
                rows = resultsValidationUtility.getResultValidationList(getValidationStatus(), body.getTestSectionId(),
                        body.getAccessionNumber(), body.getTestDate());
            }
        } else if (!isBlankOrNull(body.getAccessionNumber())) {
            Sample sample = getSample(body.getAccessionNumber());
            if (sample != null) {
                rows = resultsValidationUtility.getValidationAnalysisBySample(sample);
            }
        }
        List<AnalysisItem> visible = userService.filterAnalysisResultsByLabUnitRoles(getSysUserId(request), rows,
                Constants.ROLE_VALIDATION);
        markQcHolds(visible);
        Set<String> named = body.getRows() == null ? Set.of()
                : body.getRows().stream().filter(Objects::nonNull).map(AnalysisItem::getAnalysisId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
        resultsValidationUtility
                .markServedRows(visible.stream().filter(row -> named.contains(row.getAnalysisId())).toList());
        SpringContext.getBean(org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy.class)
                .decorateRows(visible, getSysUserId(request));
        return visible;
    }

    private void addResultSets(Analysis analysis, Result result, IResultSaveService resultValidationSave) {
        // Pool-level analyses (vectorPoolId set) have no sampleItem; skip FHIR result
        // set population for them — vector pool results are not dispatched
        // individually.
        if (analysis.getSampleItem() == null) {
            return;
        }
        Sample sample = analysis.getSampleItem().getSample();
        Patient patient = sampleHumanService.getPatientForSample(sample);
        if (finalResultAlreadySent(result)) {
            result.setResultEvent(Event.CORRECTION);
            resultValidationSave.getModifiedResults()
                    .add(new ResultSet(result, null, null, patient, sample, null, false));
        } else {
            result.setResultEvent(Event.FINAL_RESULT);
            resultValidationSave.getNewResults().add(new ResultSet(result, null, null, patient, sample, null, false));
        }
    }

    // TO DO bug falsely triggered when preliminary result is sent, fails, retries
    // and succeeds
    private boolean finalResultAlreadySent(Result result) {
        List<DocumentTrack> documents = documentTrackService.getByTypeRecordAndTable(RESULT_REPORT_ID, RESULT_TABLE_ID,
                result.getId());
        return documents.size() > 0;
    }

    private boolean analysisItemWillBeUpdated(AnalysisItem analysisItem) {
        return analysisItem.getIsAccepted() || analysisItem.getIsRejected();
    }

    private void createUpdateElisaList(List<AnalysisItem> resultItems, List<Analysis> analysisUpdateList) {

        for (AnalysisItem resultItem : resultItems) {

            if (resultItem.getIsAccepted()) {

                List<Analysis> acceptedAnalysisList = createAnalysisFromElisaAnalysisItem(resultItem);

                for (Analysis analysis : acceptedAnalysisList) {
                    analysis.setStatusId(
                            SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized));
                    analysisUpdateList.add(analysis);
                }
            }

            if (resultItem.getIsRejected()) {
                List<Analysis> rejectedAnalysisList = createAnalysisFromElisaAnalysisItem(resultItem);

                for (Analysis analysis : rejectedAnalysisList) {
                    analysis.setStatusId(
                            SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.BiologistRejected));
                    analysisUpdateList.add(analysis);
                }
            }
        }
    }

    private List<Analysis> createAnalysisFromElisaAnalysisItem(AnalysisItem analysisItem) {

        List<Analysis> analysisList = new ArrayList<>();

        Analysis analysis = new Analysis();

        if (!isBlankOrNull(analysisItem.getMurexResult())) {
            analysis = getAnalysisFromId(analysisItem.getMurexAnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getBiolineResult())) {
            analysis = getAnalysisFromId(analysisItem.getBiolineAnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getIntegralResult())) {
            analysis = getAnalysisFromId(analysisItem.getIntegralAnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getVironostikaResult())) {
            analysis = getAnalysisFromId(analysisItem.getVironostikaAnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getGenieIIResult())) {
            analysis = getAnalysisFromId(analysisItem.getGenieIIAnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getGenieII10Result())) {
            analysis = getAnalysisFromId(analysisItem.getGenieII10AnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getGenieII100Result())) {
            analysis = getAnalysisFromId(analysisItem.getGenieII100AnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getWesternBlot1Result())) {
            analysis = getAnalysisFromId(analysisItem.getWesternBlot1AnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getWesternBlot2Result())) {
            analysis = getAnalysisFromId(analysisItem.getWesternBlot2AnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getP24AgResult())) {
            analysis = getAnalysisFromId(analysisItem.getP24AgAnalysisId());
            analysisList.add(analysis);
        }
        if (!isBlankOrNull(analysisItem.getInnoliaResult())) {
            analysis = getAnalysisFromId(analysisItem.getInnoliaAnalysisId());
            analysisList.add(analysis);
        }

        analysisList.add(analysis);

        return analysisList;
    }

    private Analysis getAnalysisFromId(String id) {
        Analysis analysis = analysisService.get(id);
        analysis.setSysUserId(getSysUserId(request));

        return analysis;
    }

    private List<Result> createResultFromAnalysisItem(AnalysisItem analysisItem, Analysis analysis, Analysis analysis2,
            List<Note> noteUpdateList, List<Result> deletableList, List<Result> correctedList) {

        ResultSaveBean bean = ResultSaveBeanAdapter.fromAnalysisItem(analysisItem);
        ResultSaveService resultSaveService = new ResultSaveService(analysis, getSysUserId(request));
        List<Result> results = resultSaveService.createResultsFromTestResultItem(bean, deletableList);
        if (resultSaveService.isUpdatedResult()) {
            correctedList.addAll(results);
        }
        if (analysisService.releasedResultHasBeenReported(analysis) && resultSaveService.isUpdatedResult()) {
            Note note = noteService.createSavableNote(analysis, NoteType.EXTERNAL,
                    MessageUtil.getMessage("note.corrected.result"), RESULT_SUBJECT, getSysUserId(request));
            if (!noteService.duplicateNoteExists(note)) {
                analysis.setCorrectedSincePatientReport(true);
                noteUpdateList.add(noteService.createSavableNote(analysis, NoteType.EXTERNAL,
                        MessageUtil.getMessage("note.corrected.result"), RESULT_SUBJECT, getSysUserId(request)));
            }
        }
        return results;
    }

    protected TestResult getTestResult(AnalysisItem analysisItem) {
        TestResult testResult = null;
        if (TypeOfTestResultServiceImpl.ResultType.DICTIONARY.matches(analysisItem.getResultType())) {
            testResult = testResultService.getTestResultsByTestAndDictonaryResult(analysisItem.getTestId(),
                    analysisItem.getResult());
        } else {
            List<TestResult> testResultList = testResultService.getActiveTestResultsByTest(analysisItem.getTestId());
            // we are assuming there is only one testResult for a numeric type
            // result
            if (!testResultList.isEmpty()) {
                testResult = testResultList.get(0);
            }
        }
        return testResult;
    }

    /**
     * OGC-1506 FR-E10: marks the rows whose validation, as they stand, will send an
     * alert rule's message outside the laboratory, and moves them to the top of the
     * queue, each group keeping its order. Done before paging, so the first page
     * leads with them. A failure leaves the queue in its usual order, unmarked.
     */
    private void pinPriorityAlerts(List<AnalysisItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Set<String> priority;
        try {
            priority = testAlertEvaluationService.priorityAlertAnalysisIds(
                    items.stream().map(AnalysisItem::getAnalysisId).filter(Objects::nonNull).toList());
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return;
        }
        if (priority.isEmpty()) {
            return;
        }
        List<AnalysisItem> pinned = new ArrayList<>();
        List<AnalysisItem> rest = new ArrayList<>();
        for (AnalysisItem item : items) {
            item.setPriorityAlert(priority.contains(item.getAnalysisId()));
            (item.isPriorityAlert() ? pinned : rest).add(item);
        }
        items.clear();
        items.addAll(pinned);
        items.addAll(rest);
    }

    /**
     * Annotate the rows covered by an open QC failure (OGC-1147), and whether that
     * hold keeps each from release, so the panel never offers a release the server
     * refuses. One batched query for the whole list. A failure here must not blank
     * the validation page — the rows are still correct, they just lose the QC
     * annotation for this load.
     */
    private void markQcHolds(List<AnalysisItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        try {
            Set<String> held = qcHoldService.heldAnalysisIds(analysisIdsOf(items));
            Set<String> blocked = qcHoldService.analysisIdsBlockedFromRelease(held);
            for (AnalysisItem item : items) {
                boolean isHeld = item.getAnalysisId() != null && held.contains(item.getAnalysisId());
                item.setQcHold(isHeld);
                item.setQcHoldBlocksRelease(isHeld && blocked.contains(item.getAnalysisId()));
                if (isHeld) {
                    item.setQcStatus(org.openelisglobal.resultvalidation.util.ValidationSignals.QC_FAIL);
                    item.setClear(false);
                }
            }
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getName(), "markQcHolds",
                    "Could not resolve QC holds for the validation list: " + e.getMessage());
        }
    }

    private boolean areResults(AnalysisItem item) {
        return !(isBlankOrNull(item.getResult())
                || (TypeOfTestResultServiceImpl.ResultType.DICTIONARY.matches(item.getResultType())
                        && "0".equals(item.getResult())))
                || (TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(item.getResultType())
                        && !isBlankOrNull(item.getMultiSelectResultValues()));
    }

    private SystemUser createSystemUser() {
        return systemUserService.get(getSysUserId(request));
    }

    private Sample getSample(String accessionNumber) {
        return sampleService.getSampleByAccessionNumber(accessionNumber);
    }

    private Patient getPatient(Sample sample) {
        return sampleHumanService.getPatientForSample(sample);
    }

    private void setEmptyResults(ResultValidationForm form)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
        form.setResultList(new ArrayList<AnalysisItem>());
    }

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "accessionValidationRangeDefinition";
        } else if (FWD_FAIL.equals(forward)) {
            return "homePageDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/AccessionValidationRange";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "homePageDefinition";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "accessionValidationRangeDefinition";
        } else {
            return "PageNotFound";
        }
    }
}
