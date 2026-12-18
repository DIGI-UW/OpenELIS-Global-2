
package org.openelisglobal.result.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.InvocationTargetException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.StaleObjectStateException;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.paging.PagingUtility;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.registration.ResultUpdateRegister;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.dataexchange.fhir.exception.FhirPersistanceException;
import org.openelisglobal.dataexchange.fhir.exception.FhirTransformationException;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.eqa.service.EQACycleSubmissionService;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.service.MicroCaseLockedException;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.referral.service.ReferralTypeService;
import org.openelisglobal.referral.valueholder.ReferralType;
import org.openelisglobal.result.action.util.ResultEntryAlert;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.action.util.ResultsLoadUtility;
import org.openelisglobal.result.action.util.ResultsPaging;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.result.controller.LogbookResultsBaseController;
import org.openelisglobal.result.form.LogbookResultsForm;
import org.openelisglobal.result.form.LogbookResultsForm.LogbookResults;
import org.openelisglobal.result.form.StatusResultsForm;
import org.openelisglobal.result.service.LogbookResultsPersistService;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultEntryAcknowledgement;
import org.openelisglobal.resultrun.form.WaitingRun;
import org.openelisglobal.resultrun.service.ResultRunService;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.statusofsample.util.StatusRules;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Errors;
import org.springframework.validation.ObjectError;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping(value = "/rest/")
public class LogbookResultsRestController extends LogbookResultsBaseController {

    private final String[] ALLOWED_FIELDS = new String[] { "accessionNumber", "collectionDate", "recievedDate",
            "selectedTest", "selectedAnalysisStatus", "selectedSampleStatus", "testSectionId", "methodId", "type",
            "currentPageID", "testResult*.accessionNumber", "testResult*.isModified", "testResult*.analysisId",
            "testResult*.resultId", "testResult*.testId", "testResult*.technicianSignatureId", "testResult*.testKitId",
            "testResult*.resultLimitId", "testResult*.resultType", "testResult*.valid", "testResult*.referralId",
            "testResult*.referralCanceled", "testResult*.considerRejectReason", "testResult*.hasQualifiedResult",
            "testResult*.shadowResultValue", "testResult*.reflexJSONResult", "testResult*.testDate",
            "testResult*.analysisMethod", "testResult*.testMethod", "testResult*.testKitInventoryId",
            "testResult*.forceTechApproval", "testResult*.forceTechApprovalNote", "testResult*.lowerNormalRange",
            "testResult*.upperNormalRange", "testResult*.reportingDecimalPlaces", "testResult*.resultValue",
            "testResult*.qualifiedResultValue", "testResult*.multiSelectResultValues", "testResult*.testMethod",
            "testResult*.multiSelectResultValues", "testResult*.qualifiedResultValue",
            "testResult*.qualifiedResultValue", "testResult*.shadowReferredOut", "testResult*.referredOut",
            "testResult*.referralReasonId", "testResult*.technician", "testResult*.shadowRejected",
            "testResult*.rejected", "testResult*.rejectReasonId", "testResult*.note", "paging.currentPage",
            // The Analyst column's chosen value. Without this the column posts and
            // is silently dropped: the binder accepts only what this list names.
            // eqaPerAnalyst and eqaSchemeId are deliberately NOT here. They are
            // server-populated for rendering, and the save re-derives both from the
            // sample rather than trusting the row.
            "testResult*.eqaAnalystId", "testResult*.resultFile", "testResult*.resultFile.fileName",
            "testResult*.resultFile.fileType", "testResult*.resultFile.base64Content", "testResult*.refer",
            "testResult*.referralItem.referralReasonId", "testResult*.referralItem.referredInstituteId",
            "testResult*.referralItem.referredTestId", "testResult*.referralItem.referredSendDate",
            "testResult*.referralItem.referredReportDate", "testResult*.expandedUncertainty",
            "testResult*.coverageFactor" };

    @Autowired
    private ResultEntryAcknowledgementService acknowledgementService;
    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private LogbookResultsPersistService logbookPersistService;
    @Autowired
    private ResultSelfValidationPolicy selfValidationPolicy;
    @Autowired
    private EQACycleSubmissionService cycleSubmissionService;
    @Autowired
    private SampleEQAService sampleEQAService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultRunService resultRunService;
    @Autowired
    private RunQcService runQcService;
    @Autowired
    private AnalysisAnchorService analysisAnchorService;
    @Autowired
    private FhirTransformService fhirTransformService;
    @Autowired
    private UserService userService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    PatientService patientService;
    @Autowired
    SearchResultsService searchService;
    @Autowired
    SampleItemService sampleItemService;
    @Autowired
    private UserRoleService userRoleService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private NotificationDAO notificationDAO;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private org.openelisglobal.notifications.service.HeaderNotificationService headerNotificationService;
    @Autowired
    private org.openelisglobal.testalertrule.service.TestAlertEvaluationService testAlertEvaluationService;

    private final String REFERRAL_CONFORMATION_ID;
    private static final String REFLEX_ACCESSIONS = "reflex_accessions";

    public LogbookResultsRestController(ReferralTypeService referralTypeService) {
        ReferralType referralType = referralTypeService.getReferralTypeByName("Confirmation");
        if (referralType != null) {
            REFERRAL_CONFORMATION_ID = referralType.getId();
        } else {
            REFERRAL_CONFORMATION_ID = null;
        }
    }

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @GetMapping(value = "LogbookResults", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public LogbookResultsForm showRestLogbookResults(@RequestParam(required = false) String labNumber,
            @RequestParam(required = false) String patientPK, @RequestParam(required = false) String collectionDate,
            @RequestParam(required = false) String recievedDate, @RequestParam(required = false) String selectedTest,
            @RequestParam(required = false) String selectedSampleStatus,
            @RequestParam(required = false) String selectedAnalysisStatus,
            @RequestParam(required = false) String upperRangeAccessionNumber,
            @RequestParam(required = false) boolean doRange,
            @RequestParam(required = false, defaultValue = "false") boolean finished,
            @Validated(LogbookResults.class) @ModelAttribute("form") LogbookResultsForm form, BindingResult result)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        StatusResultsForm statusResultsForm = new StatusResultsForm();
        statusResultsForm.setCollectionDate(collectionDate);
        statusResultsForm.setRecievedDate(recievedDate);
        statusResultsForm.setSelectedTest(selectedTest);
        statusResultsForm.setSelectedSampleStatus(selectedSampleStatus);
        statusResultsForm.setSelectedAnalysisStatus(selectedAnalysisStatus);

        LogbookResultsForm newForm = new LogbookResultsForm();
        if (!(result.hasFieldErrors("type") || result.hasFieldErrors("testSectionId")
                || result.hasFieldErrors("methodId") || result.hasFieldErrors("accessionNumber"))) {
            newForm.setType(form.getType());
            newForm.setTestSectionId(form.getTestSectionId());

            String currentDate = getCurrentDate();
            newForm.setCurrentDate(currentDate);
            newForm.setAccessionNumber(labNumber);
        }
        newForm.setDisplayTestSections(true);
        newForm.setSearchByRange(false);

        return getLogbookResults(request, newForm, statusResultsForm, labNumber, patientPK, upperRangeAccessionNumber,
                doRange, finished);
    }

    private LogbookResultsForm getLogbookResults(HttpServletRequest request, LogbookResultsForm form,
            StatusResultsForm statusResultsForm, String labNumber, String patientPK, String upperRangeAccessionNumber,
            boolean doRange, boolean finished)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        String patientName = "";
        String patientInfo = "";
        Patient patient = null;

        request.getSession().setAttribute(SAVE_DISABLED, TRUE);

        List<TestResultItem> tests = new ArrayList<>();
        List<TestResultItem> filteredTests = new ArrayList<>();

        ResultsPaging paging = new ResultsPaging();
        // TODO: Re-enable after new inventory frontend integration
        // List<InventoryKitItem> inventoryList = new ArrayList<>();
        ResultsLoadUtility resultsLoadUtility = SpringContext.getBean(ResultsLoadUtility.class);
        resultsLoadUtility.setSysUser(getSysUserId(request));

        String requestedPage = request.getParameter("page");

        if (GenericValidator.isBlankOrNull(requestedPage)) {
            requestedPage = "1";
            resultsLoadUtility.addExcludedAnalysisStatus(AnalysisStatus.Canceled);
            resultsLoadUtility.addExcludedAnalysisStatus(AnalysisStatus.SampleRejected);
            new StatusRules().setAllowableStatusForLoadingResults(resultsLoadUtility);

            // OGC-1020: the unified worklist combines the Lab Unit selector
            // with date/status filters; when any of those are present the
            // status-results search runs (section passed as a constraint)
            // instead of the unit branch, which ignores them. Legacy pages
            // never send both, so their behavior is unchanged.
            boolean hasStatusSearchFilters = statusResultsForm != null
                    && (!GenericValidator.isBlankOrNull(statusResultsForm.getCollectionDate())
                            || !GenericValidator.isBlankOrNull(statusResultsForm.getRecievedDate())
                            || !GenericValidator.isBlankOrNull(statusResultsForm.getSelectedTest())
                            || !GenericValidator.isBlankOrNull(statusResultsForm.getSelectedAnalysisStatus())
                            || !GenericValidator.isBlankOrNull(statusResultsForm.getSelectedSampleStatus()));

            if (!GenericValidator.isBlankOrNull(form.getTestSectionId()) && hasStatusSearchFilters) {
                tests.clear();
                LogbookStatusResults sectionStatusResults = new LogbookStatusResults(analysisService, sampleService,
                        sampleItemService);
                tests = keepAccession(sectionStatusResults.setSearchResults(statusResultsForm, resultsLoadUtility,
                        form.getTestSectionId()), labNumber);
                filteredTests = userService.filterResultsByLabUnitRoles(getSysUserId(request), tests,
                        Constants.ROLE_RESULTS);
                request.setAttribute("pageSize", filteredTests.size());
                form.setSearchFinished(true);
            } else if (!GenericValidator.isBlankOrNull(form.getTestSectionId())) {
                tests = keepAccession(
                        resultsLoadUtility.getUnfinishedTestResultItemsInTestSection(form.getTestSectionId()),
                        labNumber);
                filteredTests = userService.filterResultsByLabUnitRoles(getSysUserId(request), tests,
                        Constants.ROLE_RESULTS);
                int count = resultsLoadUtility.getTotalCountAnalysisByTestSectionAndStatus(form.getTestSectionId());
                request.setAttribute("analysisCount", count);
                request.setAttribute("pageSize", filteredTests.size());

                TestSection ts = null;
                if (!GenericValidator.isBlankOrNull(form.getTestSectionId())) {
                    ts = testSectionService.get(form.getTestSectionId());
                }
                setRequestType(ts == null ? MessageUtil.getMessage("workplan.unit.types") : ts.getLocalizedName());

                if (ts != null) {
                    // this does not look right what happens after a new page!!!
                    boolean isHaitiClinical = ConfigurationProperties.getInstance()
                            .isPropertyValueEqual(Property.configurationName, "Haiti Clinical");
                    if (resultsLoadUtility.inventoryNeeded()
                            || (isHaitiClinical && ("VCT").equals(ts.getTestSectionName()))) {
                        // TODO: Re-enable after new inventory frontend integration
                        // InventoryUtility inventoryUtility =
                        // SpringContext.getBean(InventoryUtility.class);
                        // inventoryList = inventoryUtility.getExistingActiveInventory();

                        form.setDisplayTestKit(true);
                    }
                }
                form.setSearchFinished(true);
            } else if (!GenericValidator.isBlankOrNull(statusResultsForm.getCollectionDate())
                    || !GenericValidator.isBlankOrNull(statusResultsForm.getRecievedDate())
                    || !GenericValidator.isBlankOrNull(statusResultsForm.getSelectedTest())
                    || !GenericValidator.isBlankOrNull(statusResultsForm.getSelectedAnalysisStatus())
                    || !GenericValidator.isBlankOrNull(statusResultsForm.getSelectedSampleStatus())) {
                tests.clear();
                LogbookStatusResults reactLogbookStatusResults = new LogbookStatusResults(analysisService,
                        sampleService, sampleItemService);

                tests = keepAccession(reactLogbookStatusResults.setSearchResults(statusResultsForm, resultsLoadUtility),
                        labNumber);
                filteredTests = userService.filterResultsByLabUnitRoles(getSysUserId(request), tests,
                        Constants.ROLE_RESULTS);

                request.setAttribute("pageSize", filteredTests.size());

            } else if (!GenericValidator.isBlankOrNull(form.getAccessionNumber())
                    || !GenericValidator.isBlankOrNull(patientPK)) {
                tests.clear();
                if (doRange) {
                    tests = resultsLoadUtility.getUnfinishedTestResultItemsByAccession(labNumber,
                            upperRangeAccessionNumber, doRange, finished);
                } else {
                    resultsLoadUtility.addIncludedAnalysisStatus(AnalysisStatus.Finalized);
                    resultsLoadUtility.addIncludedSampleStatus(OrderStatus.Finished);
                    resultsLoadUtility.setLockCurrentResults(
                            ResultUtil.modifyResultsRoleBased() && ResultUtil.userNotInRole(request));
                    tests = resultsLoadUtility.getUnfinishedTestResultItemsByAccession(labNumber);
                }

                // if no test try patientID
                if (tests.isEmpty()) {
                    String statusRules = ConfigurationProperties.getInstance()
                            .getPropertyValueUpperCase(Property.StatusRules);
                    if (statusRules.equals(STATUS_RULES_RETROCI)) {
                        resultsLoadUtility.addExcludedAnalysisStatus(AnalysisStatus.TechnicalRejected);
                    }

                    if (StringUtils.isBlank(patientPK)) {
                        return (form);
                    }
                    patient = patientService.get(patientPK);

                    tests = resultsLoadUtility.getGroupedTestsForPatient(patient);
                    patientName = patientService.getLastFirstName(patient);
                    patientInfo = StringUtil.joinNonBlank(", ", patient.getNationalId(), patient.getGender(),
                            patient.getBirthDateForDisplay());
                }

                filteredTests = userService.filterResultsByLabUnitRoles(getSysUserId(request), tests,
                        Constants.ROLE_RESULTS);

                int count = resultsLoadUtility.getTotalCountAnalysisByAccessionAndStatus(form.getAccessionNumber());

                request.setAttribute("analysisCount", count);
                request.setAttribute("pageSize", filteredTests.size());
                form.setSearchFinished(true);
            } else {
                tests = new ArrayList<>();
            }

            if (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.PATIENT_DATA_ON_RESULTS_BY_ROLE,
                    "true") && !userHasPermissionForModule(request, "PatientResults")) {
                for (TestResultItem resultItem : filteredTests) {
                    resultItem.setPatientInfo("---");
                }
            }

            for (TestResultItem resultItem : filteredTests) {
                Result newResult = new Result();
                if (resultItem.getResult() != null) {
                    newResult.setId(resultItem.getResult().getId());
                    resultItem.setResult(newResult);
                }
            }

            resultRunService.markWaiting(filteredTests);
            selfValidationPolicy.markResultedInCase(filteredTests);
            paging.setDatabaseResults(request, form, filteredTests);
            LogEvent.logInfo(this.getClass().getSimpleName(), "getLogbookResults",
                    "After setDatabaseResults: form.getTestResult() size="
                            + (form.getTestResult() != null ? form.getTestResult().size() : 0));

        } else {
            int requestedPageNumber = Integer.parseInt(requestedPage);
            paging.page(request, form, requestedPageNumber);
        }
        form.setDisplayTestKit(false);
        // TODO: Re-enable after new inventory frontend integration
        // List<String> hivKits = new ArrayList<>();
        // List<String> syphilisKits = new ArrayList<>();
        // for (InventoryKitItem item : inventoryList) {
        // if (item.getType().equals("HIV")) {
        // hivKits.add(item.getInventoryLocationId());
        // } else {
        // syphilisKits.add(item.getInventoryLocationId());
        // }
        // }
        // form.setHivKits(hivKits);
        // form.setSyphilisKits(syphilisKits);

        // Temporary fix: Set empty lists
        form.setHivKits(new ArrayList<String>());
        form.setSyphilisKits(new ArrayList<String>());
        // TODO: Re-enable after new inventory frontend integration
        // form.setInventoryItems(inventoryList);

        addFlashMsgsToRequest(request);

        for (TestResultItem resultItem : filteredTests) {
            AddPatientIdToResult(patient, resultItem);
            if (!GenericValidator.isBlankOrNull(patientName)) {
                resultItem.setPatientName(patientName);
            }
            if (!GenericValidator.isBlankOrNull(patientInfo)) {
                resultItem.setPatientInfo(patientInfo);
            }
        }

        return (form);
    }

    /**
     * The Results page sends a typed lab number together with the Lab Unit or date
     * filters; those branches load by unit or date, so the lab number narrows what
     * they found instead of being ignored.
     */
    private List<TestResultItem> keepAccession(List<TestResultItem> tests, String labNumber) {
        if (GenericValidator.isBlankOrNull(labNumber)) {
            return tests;
        }
        return tests.stream().filter(test -> labNumber.equals(test.getAccessionNumber())).collect(Collectors.toList());
    }

    private void AddPatientIdToResult(Patient patient, TestResultItem resultItem) {
        if (patient != null) {
            resultItem.setPatientId(patient.getId());
        } else if (resultItem.getAccessionNumber() != null) {
            // Si le patient n'est pas défini globalement, le récupérer via l'échantillon
            Sample sample = sampleService.getSampleByAccessionNumber(resultItem.getAccessionNumber());
            if (sample != null) {
                Patient itemPatient = sampleHumanService.getPatientForSample(sample);
                if (itemPatient != null) {
                    resultItem.setPatientId(itemPatient.getId());
                }
            }
        }
    }

    private String getCurrentDate() {
        Date today = Calendar.getInstance().getTime();
        return DateUtil.formatDateAsText(today);
    }

    @PostMapping(value = "LogbookResults", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, ?>> showReactLogbookResultsUpdate(HttpServletRequest request,
            @Validated(LogbookResultsForm.LogbookResults.class) @RequestBody LogbookResultsForm form,
            BindingResult result) throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        boolean useTechnicianName = ConfigurationProperties.getInstance()
                .isPropertyValueEqual(Property.resultTechnicianName, "true");
        boolean alwaysValidate = ConfigurationProperties.getInstance()
                .isPropertyValueEqual(Property.ALWAYS_VALIDATE_RESULTS, "true");
        boolean supportReferrals = FormFields.getInstance().useField(Field.ResultsReferral);
        Map<String, List<String>> reflexMap = new HashMap<>();
        String statusRuleSet = ConfigurationProperties.getInstance().getPropertyValueUpperCase(Property.StatusRules);

        if ("true".equals(request.getParameter("pageResults"))) {
            getLogbookResults(request, form, null, "", "", null, true, true);
            return ResponseEntity.ok(reflexMap);
        }

        if (result.hasErrors()) {
            saveErrors(result);
            return ResponseEntity.badRequest().body(validationErrorBody(result));
        }

        List<Result> checkPagedResults = new PagingUtility<Result>().getLoadedPages(request.getSession());
        List<Result> checkResults = (List<Result>) checkPagedResults.get(0);
        if (checkResults.size() == 0 && form.getTestResult() != null && !form.getTestResult().isEmpty()) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "LogbookResults()", "Attempted save of stale page.");

            List<TestResultItem> resultList = form.getTestResult();
            for (TestResultItem item : resultList) {
                item.setFailedValidation(true);
                item.setNote("Result has been saved by another user.");
            }

            ResultsUpdateDataSet actionDataSet = new ResultsUpdateDataSet(getSysUserId(request));
            actionDataSet.filterModifiedItems(form.getTestResult());

            Errors errors = actionDataSet.validateModifiedItems();
            saveErrors(errors);
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", MessageUtil.getMessage("error.results.staleSave")));
        }

        List<IResultUpdate> updaters = ResultUpdateRegister.getRegisteredUpdaters();

        ResultsPaging paging = new ResultsPaging();
        paging.updatePagedResults(request, form);
        List<TestResultItem> tests = paging.getResults(request);

        ResultsUpdateDataSet actionDataSet = new ResultsUpdateDataSet(getSysUserId(request));
        actionDataSet.filterModifiedItems(tests);

        Errors errors = actionDataSet.validateModifiedItems();

        if (errors.hasErrors()) {
            saveErrors(errors);
            return ResponseEntity.badRequest().body(validationErrorBody(errors));
        }

        rejectEqaRowsMissingAnalyst(tests);

        for (TestResultItem modified : actionDataSet.getModifiedItems()) {
            Optional<WaitingRun> waiting = resultRunService.waitingFor(analysisService.get(modified.getAnalysisId()),
                    modified.getTestResultComponentId());
            if (waiting.isPresent()) {
                Map<String, Object> refusal = new HashMap<>();
                refusal.put("error",
                        MessageUtil.getMessage(waiting.get().refusalKey(), new String[] { waiting.get().label() }));
                refusal.put("waitingRun", waiting.get());
                return ResponseEntity.status(HttpStatus.CONFLICT).body(refusal);
            }
        }

        resultRunService.holdRunsOfOneMissingControl(
                actionDataSet.getModifiedItems().stream().filter(item -> StringUtils.isNotBlank(item.getResultValue()))
                        .map(TestResultItem::getAnalysisId).filter(Objects::nonNull).toList(),
                getSysUserId(request));
        Map<String, Long> holding = runQcService.entryHoldingRuns(actionDataSet.getModifiedItems().stream()
                .map(TestResultItem::getAnalysisId).filter(Objects::nonNull).toList());
        if (!holding.isEmpty()) {
            Map<String, Object> refusal = new HashMap<>();
            TestResultItem heldItem = actionDataSet.getModifiedItems().stream()
                    .filter(item -> holding.containsKey(item.getAnalysisId())).findFirst().orElseThrow();
            WaitingRun held = resultRunService.heldRun(holding.get(heldItem.getAnalysisId()), heldItem.getTestId());
            refusal.put("error", heldRowRefusal(heldItem, held));
            refusal.put("waitingRun", held);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(refusal);
        }

        List<ResultEntryAlert> alerts = acknowledgementService.alertsForItems(actionDataSet.getModifiedItems());
        List<ResultEntryAlert> owed = alerts.stream().filter(alert -> !alert.isAcknowledged())
                .collect(Collectors.toList());
        if (!owed.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(acknowledgementService.refusalBody(owed));
        }
        updaters = new ArrayList<>(updaters);
        updaters.add(acknowledgementService.acknowledgementRecorder(alerts,
                ResultEntryAcknowledgement.SOURCE_RESULTS_ENTRY, getSysUserId(request)));

        ResultUtil.createResultsFromItems(actionDataSet, supportReferrals, alwaysValidate, useTechnicianName,
                statusRuleSet, request);
        ResultUtil.createAnalysisOnlyUpdates(actionDataSet, request);
        ResultUtil.holdOpenWhileRequiredComponentsBlank(actionDataSet);
        List<Result> savedResults = java.util.stream.Stream
                .concat(actionDataSet.getNewResults().stream(), actionDataSet.getModifiedResults().stream())
                .map(resultSet -> resultSet.result).toList();
        updaters.add(resultRunService.recordIntoWorkplanRuns(savedResults, getSysUserId(request)));
        updaters.add(resultRunService.recordRunsOfOne(getSysUserId(request)));
        runQcService.detachFromDecidedRuns(savedResults);

        try {
            List<Analysis> reflexAnalysises = logbookPersistService.persistDataSet(actionDataSet, updaters,
                    getSysUserId(request));
            reflexMap.put("reflex", reflexAnalysises.stream().filter(e -> !e.getResultCalculated())
                    .map(e -> analysisService.getOrderAccessionNumber(e)).collect(Collectors.toList()));
            reflexMap.put("calculated", reflexAnalysises.stream().filter(e -> e.getResultCalculated())
                    .map(e -> analysisService.getOrderAccessionNumber(e)).collect(Collectors.toList()));
            recordEqaAnalysts(tests, getSysUserId(request));
            try {
                fhirTransformService.transformPersistResultsEntryFhirObjects(actionDataSet);
            } catch (FhirTransformationException | FhirPersistanceException e) {
                LogEvent.logError(e);
            }
            List<Analysis> newResultAnalyses = actionDataSet.getNewResults().stream().map(a -> a.result.getAnalysis())
                    .collect(Collectors.toList());
            sendStatResultNotifications(newResultAnalyses);

            String currentUser = getSysUserId(request);
            // Reflex / calculated tests triggered by this result entry: surface in
            // the header bell (not just the transient toast on the results page).
            List<String> reflexAccessions = reflexMap.get("reflex");
            if (reflexAccessions != null && !reflexAccessions.isEmpty()) {
                headerNotificationService.notifyUser(currentUser, MessageUtil.getMessage("notification.reflex.created")
                        + " " + String.join(", ", reflexAccessions));
            }
            List<String> calcAccessions = reflexMap.get("calculated");
            if (calcAccessions != null && !calcAccessions.isEmpty()) {
                headerNotificationService.notifyUser(currentUser,
                        MessageUtil.getMessage("notification.calculated.created") + " "
                                + String.join(", ", calcAccessions));
            }
            // OGC-763: evaluate per-test alert rules on the newly entered results and
            // dispatch matches to the header bell.
            if (testAlertEvaluationService != null) {
                // An edited value is as alertable as a first one - a result
                // corrected into the critical range has to raise the alert the
                // original value did not.
                List<ResultSet> alertable = new ArrayList<>(actionDataSet.getNewResults());
                alertable.addAll(actionDataSet.getModifiedResults());
                Set<String> raised = new HashSet<>();
                alertable.forEach(rs -> {
                    try {
                        testAlertEvaluationService.evaluateAndDispatch(rs.result, currentUser, raised);
                    } catch (RuntimeException ex) {
                        LogEvent.logError(ex);
                    }
                });
                actionDataSet.getCalculatedResults().forEach(calculated -> {
                    try {
                        testAlertEvaluationService.evaluateAndDispatch(calculated, currentUser, raised);
                    } catch (RuntimeException ex) {
                        LogEvent.logError(ex);
                    }
                });
            }
        } catch (LIMSRuntimeException e) {
            String errorMsg;
            if (e.getCause() instanceof StaleObjectStateException) {
                errorMsg = "errors.OptimisticLockException";
            } else {
                LogEvent.logError(e);
                errorMsg = "errors.UpdateException";
            }

            errors.reject(errorMsg, errorMsg);
            saveErrors(errors);
            Map<String, Object> failure = new HashMap<>();
            failure.put("error", MessageUtil.getMessage(errorMsg));
            return ResponseEntity.status(e.getCause() instanceof StaleObjectStateException ? HttpStatus.CONFLICT
                    : HttpStatus.INTERNAL_SERVER_ERROR).body(failure);
        } catch (MicroCaseLockedException e) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(Map.of("error", MessageUtil.getMessage("result.refusal." + e.getMessage())));
        }

        for (IResultUpdate updater : updaters) {
            try {
                updater.postTransactionalCommitUpdate(actionDataSet);
            } catch (Exception e) {
                LogEvent.logError(this.getClass().getSimpleName(), "showLogbookResultsUpdate",
                        "error doing a post transactional commit");
                LogEvent.logError(e);
            }
        }

        if (GenericValidator.isBlankOrNull(form.getType())) {
        } else {
            Map<String, String> params = new HashMap<>();
            params.put("type", form.getType());
        }
        return ResponseEntity.ok(reflexMap);
    }

    private Map<String, Object> validationErrorBody(Errors errors) {
        List<String> messages = new ArrayList<>();
        for (ObjectError err : errors.getAllErrors()) {
            String msg = err.getCode() == null ? null : MessageUtil.getMessage(err.getCode(), err.getArguments());
            if (GenericValidator.isBlankOrNull(msg) || msg.equals(err.getCode())) {
                msg = err.getDefaultMessage();
            }
            if (!GenericValidator.isBlankOrNull(msg)) {
                messages.add(msg.trim());
            }
        }
        Map<String, Object> body = new HashMap<>();
        body.put("error", messages.isEmpty() ? "Validation failed" : String.join(" ", messages));
        body.put("errors", messages);
        return body;
    }

    /**
     * OGC-1200: a page save is refused whole when one of its rows is held, so the
     * refusal names that row's lab number and test as well as the run.
     */
    static String heldRowRefusal(TestResultItem heldItem, WaitingRun held) {
        return MessageUtil.getMessage("run.refusal.heldRow", new String[] { heldItem.getAccessionNumber(),
                heldItem.getTestName(), MessageUtil.getMessage(held.refusalKey(), new String[] { held.label() }) });
    }

    private String findLogBookForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "resultsLogbookDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/LogbookResults";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "resultsLogbookDefinition";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "resultsLogbookDefinition";
        } else {
            return "PageNotFound";
        }
    }

    private String findAccessionForward(String forward) {
        if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/AccessionResults";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "accessionResultDefinition";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "accessionResultDefinition";
        } else {
            return "PageNotFound";
        }
    }

    private String findPatientForward(String forward) {
        if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/PatientResults";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "patientResultDefinition";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "patientResultDefinition";
        } else {
            return "PageNotFound";
        }
    }

    private String findStatusForward(String forward) {
        if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/StatusResults?blank=true";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "statusResultDefinition";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "statusResultDefinition";
        } else {
            return "PageNotFound";
        }
    }

    private String findRangeForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "resultsLogbookDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/RangeResults";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "resultsLogbookDefinition";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "resultsLogbookDefinition";
        } else {
            return "PageNotFound";
        }
    }

    @Override
    protected String findLocalForward(String forward) {
        if (request.getRequestURL().indexOf("RangeResults") >= 0) {
            return findRangeForward(forward);
        } else if (request.getRequestURL().indexOf("LogbookResults") >= 0) {
            return findLogBookForward(forward);
        } else if (request.getRequestURL().indexOf("AccessionResults") >= 0) {
            return findAccessionForward(forward);
        } else if (request.getRequestURL().indexOf("PatientResults") >= 0) {
            return findPatientForward(forward);
        } else if (request.getRequestURL().indexOf("StatusResults") >= 0) {
            return findStatusForward(forward);
        } else {
            return "PageNotFound";
        }
    }

    private Patient getPatient(String patientID) {
        return patientService.get(patientID);
    }

    /**
     * — a scheme that captures analysts may not have a result saved without one.
     * Refused before anything persists, so a half-attributed save cannot happen;
     * the grid marks the same rows invalid, and this is the contract for any other
     * caller.
     *
     * <p>
     * Whether the scheme captures analysts is asked of the database, not read off
     * the posted row. {@code TestResultItem.eqaPerAnalyst} is populated for the
     * grid to render but is deliberately not a bound field: a modified row replaces
     * its session copy wholesale (see
     * {@code ResultsPaging.TestItemPageHelper#updateCache}), so anything the binder
     * does not accept arrives at its default — and a rule that a client can switch
     * off by omitting a field is not a rule.
     *
     * <p>
     * Only modified rows are checked, so an untouched grid costs nothing.
     */
    private void rejectEqaRowsMissingAnalyst(List<TestResultItem> tests) {
        Map<String, Boolean> perAnalystByAnalysis = new HashMap<>();
        for (TestResultItem item : tests) {
            boolean answered = !GenericValidator.isBlankOrNull(item.getResultValue())
                    || !GenericValidator.isBlankOrNull(item.getMultiSelectResultValues());
            if (!item.getIsModified() || !answered || !GenericValidator.isBlankOrNull(item.getEqaAnalystId())
                    || GenericValidator.isBlankOrNull(item.getAnalysisId())) {
                continue;
            }
            if (perAnalystByAnalysis.computeIfAbsent(item.getAnalysisId(), this::capturesAnalyst)) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        MessageUtil.getMessage("eqa.result.analystRequired"));
            }
        }
    }

    /** Whether this analysis belongs to an EQA scheme that records the analyst. */
    private boolean capturesAnalyst(String analysisId) {
        try {
            Analysis analysis = analysisService.get(analysisId);
            if (analysis == null || analysis.getSampleItem() == null || analysis.getSampleItem().getSample() == null) {
                return false;
            }
            return sampleEQAService.findPerAnalystSchemeId(Long.valueOf(analysis.getSampleItem().getSample().getId()))
                    .isPresent();
        } catch (RuntimeException e) {
            LogEvent.logError("checking EQA per-analyst capture for analysis " + analysisId, e);
            return false;
        }
    }

    /**
     * — mirrors the analyst chosen on the grid onto the EQA participant result.
     * Failure here must not lose the clinical result that was just saved, so it is
     * logged rather than thrown.
     */
    private void recordEqaAnalysts(List<TestResultItem> tests, String sysUserId) {
        for (TestResultItem item : tests) {
            // No eqaPerAnalyst check here either: assignAnalyst re-derives the
            // scheme from the sample and refuses on its own, so the posted row only
            // has to say who.
            if (GenericValidator.isBlankOrNull(item.getEqaAnalystId())
                    || GenericValidator.isBlankOrNull(item.getAnalysisId())) {
                continue;
            }
            try {
                cycleSubmissionService.assignAnalyst(analysisService.get(item.getAnalysisId()),
                        Long.valueOf(item.getEqaAnalystId()), sysUserId);
            } catch (RuntimeException e) {
                LogEvent.logError("recording the EQA analyst for analysis " + item.getAnalysisId(), e);
            }
        }
    }

    void sendStatResultNotifications(List<Analysis> newResultAnalyses) {
        if (newResultAnalyses == null || newResultAnalyses.isEmpty()) {
            return;
        }
        List<String> systemUserIds = userRoleService.getUserIdsForRole(Constants.ROLE_VALIDATION);
        if (systemUserIds == null || systemUserIds.isEmpty()) {
            return;
        }
        String message = MessageUtil.getMessage("notification.result.stat");
        String prefix = (message != null && message.endsWith(" ")) ? message : message + " ";
        for (String userId : systemUserIds) {
            // Pool-anchored analyses have analysis.sampleItem == null; resolve
            // the owning Sample via AnalysisAnchorService so vector orders
            // don't NPE in this STAT-notification path.
            List<Analysis> userAnalyses = userService
                    .filterAnalysesByLabUnitRoles(userId, newResultAnalyses, Constants.ROLE_VALIDATION).stream()
                    .filter(a -> {
                        Sample s = analysisAnchorService.resolveSample(a);
                        return s != null && OrderPriority.STAT.equals(s.getPriority());
                    }).collect(Collectors.toList());

            if (userAnalyses != null && !userAnalyses.isEmpty()) {
                List<String> userTests = userAnalyses.stream().map(a -> {
                    Sample s = analysisAnchorService.resolveSample(a);
                    String accession = s != null ? s.getAccessionNumber() : "";
                    return AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(accession) + " - "
                            + a.getTest().getLocalizedName();
                }).collect(Collectors.toList());
                String testString = String.join(", ", userTests);
                try {
                    Notification notification = new Notification();
                    notification.setMessage(prefix + testString);
                    notification.setUser(systemUserService.getUserById(userId));
                    notification.setCreatedDate(OffsetDateTime.now());
                    notification.setReadAt(null);
                    notificationDAO.save(notification);
                } catch (Exception e) {
                }
            }
        }
    }
}
