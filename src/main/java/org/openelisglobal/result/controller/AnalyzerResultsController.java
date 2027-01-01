package org.openelisglobal.result.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyzer.service.AnalyzerService;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzerimport.service.AnalyzerDeliveryBundleService;
import org.openelisglobal.analyzerresults.action.AnalyzerResultsPaging;
import org.openelisglobal.analyzerresults.action.beanitems.AnalyzerResultItem;
import org.openelisglobal.analyzerresults.service.AnalyzerResultPlacement;
import org.openelisglobal.analyzerresults.service.AnalyzerResultPlacementService;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsAcceptService;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.paging.PagingBean.Paging;
import org.openelisglobal.common.services.QAService;
import org.openelisglobal.common.services.QAService.QAObservationType;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.result.action.util.ResultEntryAlert;
import org.openelisglobal.result.form.AnalyzerResultsForm;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultrun.form.RunHoldCause;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleqaevent.service.SampleQaEventService;
import org.openelisglobal.sampleqaevent.valueholder.SampleQaEvent;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.openelisglobal.testreflex.service.TestReflexService;
import org.openelisglobal.testreflex.valueholder.TestReflex;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.owasp.encoder.Encode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@PreAuthorize("hasAnyRole('ANALYSER_IMPORT', 'ADMIN')")
public class AnalyzerResultsController extends BaseController {

    private static final String[] ALLOWED_FIELDS = new String[] { "paging.currentPage", "resultList*.id",
            "resultList*.sampleGroupingNumber", "resultList*.readOnly", "resultList*.testResultType",
            "resultList*.testId", "resultList*.accessionNumber", "resultList*.isAccepted", "resultList*.isRejected",
            "resultList*.isDeleted", "resultList*.result", "resultList*.completeDate", "resultList*.note",
            "resultList*.reflexSelectionId", "resultList*.typeOfSampleId", };

    private static final String REJECT_VALUE = "XXXX";
    private static final String RESULT_SUBJECT = "Analyzer Result Note";

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @org.springframework.context.annotation.Lazy
    @Autowired
    private org.openelisglobal.resultrun.service.RunQcService runQcService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private TestService testService;
    @Autowired
    private TypeOfSampleTestService typeOfSampleTestService;
    @Autowired
    private AnalyzerResultsService analyzerResultsService;
    @Autowired
    private AnalyzerResultPlacementService placementService;
    @Autowired
    private AnalyzerDeliveryBundleService deliveryBundleService;
    @Autowired
    private AnalyzerResultsAcceptService acceptService;
    @Autowired
    private TestAlertEvaluationService testAlertEvaluationService;
    @Autowired
    private ResultEntryAcknowledgementService acknowledgementService;
    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private TestResultService testResultService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private TypeOfSampleTestService sampleTypeTestService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private TestReflexService testReflexService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private SampleQaEventService sampleQaEventService;
    @Autowired
    private NoteService noteService;
    @Autowired
    private AnalyzerService analyzerService;
    @Autowired
    private TestResultComponentService testResultComponentService;

    private TypeOfSampleService typeOfSampleService;

    private TestReflexUtil reflexUtil = new TestReflexUtil();

    public AnalyzerResultsController(TypeOfSampleService typeOfSampleService) {
        this.typeOfSampleService = typeOfSampleService;
    }

    @RequestMapping(value = "/AnalyzerResults", method = RequestMethod.GET)
    public ModelAndView showAnalyzerResults(@Valid @ModelAttribute("form") AnalyzerResultsForm oldForm,
            BindingResult result, HttpServletRequest request)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
        AnalyzerResultsForm form = new AnalyzerResultsForm();

        request.getSession().setAttribute(SAVE_DISABLED, TRUE);

        String analyzerId = getAnalyzerIdFromRequest();
        if (!GenericValidator.isBlankOrNull(analyzerId)) {
            Analyzer analyzer = analyzerService.get(analyzerId);
            form.setType(analyzer.getName());
        }

        AnalyzerResultsPaging paging = new AnalyzerResultsPaging();
        List<AnalyzerResults> analyzerResultsList = getAnalyzerResults();
        if (GenericValidator.isBlankOrNull(request.getParameter("page"))) {
            // get list of AnalyzerData from table based on analyzer type
            if (analyzerResultsList.isEmpty()) {
                form.setResultList(new ArrayList<AnalyzerResultItem>());
                form.setDisplayNotFoundMsg(true);
                paging.setEmptyPageBean(request, form);

            } else {
                paging.setDatabaseResults(request, form, getAnalyzerResultItemList(analyzerResultsList, form));
            }
        } else {
            paging.setDatabaseResults(request, form, getAnalyzerResultItemList(analyzerResultsList, form));
            paging.page(request, form, Integer.parseInt(request.getParameter("page")));
        }

        addFlashMsgsToRequest(request);
        return findForward(FWD_SUCCESS, form);
    }

    @RequestMapping(value = "/rest/AnalyzerResults", produces = MediaType.APPLICATION_JSON_VALUE, method = RequestMethod.GET)
    @ResponseBody
    public AnalyzerResultsForm showRestAnalyzerResults(@RequestParam(required = false) String id,
            HttpServletRequest request)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
        AnalyzerResultsForm form = new AnalyzerResultsForm();

        request.getSession().setAttribute(SAVE_DISABLED, TRUE);

        if (!GenericValidator.isBlankOrNull(id)) {
            try {
                Analyzer analyzer = analyzerService.get(id);
                form.setType(analyzer.getName());
            } catch (Exception e) {
                LogEvent.logWarn(AnalyzerResultsController.class.getSimpleName(), "showRestAnalyzerResults",
                        "Could not resolve analyzer for id: " + id);
            }
        }
        if (GenericValidator.isBlankOrNull(id)) {
            return form;
        }
        List<AnalyzerResults> analyzerResultsList = new ArrayList<>();
        try {
            analyzerResultsList = getAnalyzerResults();
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "showRestAnalyzerResults",
                    "Error loading analyzer results: " + e.getMessage());
            LogEvent.logError(e);
            return form;
        }

        try {
            AnalyzerResultsPaging paging = new AnalyzerResultsPaging();
            if (GenericValidator.isBlankOrNull(request.getParameter("page"))) {
                if (analyzerResultsList.isEmpty()) {
                    form.setResultList(new ArrayList<AnalyzerResultItem>());
                    form.setDisplayNotFoundMsg(true);
                    paging.setEmptyPageBean(request, form);
                } else {
                    paging.setDatabaseResults(request, form, getAnalyzerResultItemList(analyzerResultsList, form));
                }
            } else {
                paging.setDatabaseResults(request, form, getAnalyzerResultItemList(analyzerResultsList, form));
                paging.page(request, form, Integer.parseInt(request.getParameter("page")));
            }
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "showRestAnalyzerResults",
                    "Error processing analyzer results for display: " + e.getMessage());
            LogEvent.logError(e);
            // Return what we have — results loaded but display processing failed
            form.setResultList(new ArrayList<AnalyzerResultItem>());
            form.setDisplayNotFoundMsg(true);
        }

        addFlashMsgsToRequest(request);
        return form;
    }

    private List<AnalyzerResultItem> getAnalyzerResultItemList(List<AnalyzerResults> analyzerResultsList,
            AnalyzerResultsForm form) {
        /*
         * The problem we are solving is that the accession numbers may not be
         * consecutive but we still want to maintain the order So we will form the
         * groups (by analyzer runs) by going in order but if the accession number is in
         * another group it will be boosted to the first group
         */
        boolean missingTest = false;
        List<AnalyzerResultItem> analyzerResultItemList = new ArrayList<>();
        List<List<AnalyzerResultItem>> accessionGroupedResultsList = groupAnalyzerResults(analyzerResultsList);

        int sampleGroupingNumber = 0;
        for (List<AnalyzerResultItem> group : accessionGroupedResultsList) {
            sampleGroupingNumber++;
            AnalyzerResultItem groupHeader = null;
            for (AnalyzerResultItem resultItem : group) {
                if (groupHeader == null) {
                    groupHeader = resultItem;
                    setNonConformityStateForResultItem(resultItem);
                    if (FormFields.getInstance().useField(Field.QaEventsBySection)) {
                        if (resultItem.getAnalysisId() != null) {
                            resultItem.setNonconforming(getQaEventByTestSection(
                                    analysisService.getAnalysisById(resultItem.getAnalysisId())));
                        }
                    }
                }
                resultItem.setSampleGroupingNumber(sampleGroupingNumber);

                // There are two reasons there may not be a test id,
                // 1. it could not be found due to missing mapping
                // 2. it may not be looked for if the results are read
                // only
                // we only want to capture 1.
                if (GenericValidator.isBlankOrNull(resultItem.getTestId()) && !resultItem.isReadOnly()) {
                    groupHeader.setGroupIsReadOnly(true);
                    missingTest = true;
                } else if (resultItem.getIsControl()) {
                    groupHeader.setGroupIsReadOnly(true);
                }

                analyzerResultItemList.add(resultItem);
            }
            preTickMatchedGroup(group);
        }

        form.setDisplayMissingTestMsg(Boolean.valueOf(missingTest));
        return analyzerResultItemList;
    }

    private void setNonConformityStateForResultItem(AnalyzerResultItem resultItem) {
        boolean nonconforming = false;

        Sample sample = sampleService.getSampleByAccessionNumber(resultItem.getAccessionNumber());
        if (sample != null) {
            nonconforming = QAService.isOrderNonConforming(sample);
            // The sample is nonconforming, now we have to check if any sample items are
            // non_conforming and
            // if they are are they for this test
            // Note we only have to check one test since the sample item is the same for all
            // the tests

            if (nonconforming) {
                List<SampleItem> nonConformingSampleItems = QAService.getNonConformingSampleItems(sample);
                // If there is a nonconforming sample item then we need to check if it is the
                // one for this
                // test if it is then it is nonconforming if not then it is not nonconforming
                TypeOfSample sampleType = analysisService
                        .getTypeOfSample(analysisService.get(resultItem.getAnalysisId()));
                nonconforming = false;
                for (SampleItem nonConformingSampleItem : nonConformingSampleItems) {
                    if (sampleType.getId().equals(nonConformingSampleItem.getTypeOfSample().getId())) {
                        nonconforming = true;
                        break;
                    }
                }
            }
        }
        resultItem.setNonconforming(nonconforming);
    }

    private List<List<AnalyzerResultItem>> groupAnalyzerResults(List<AnalyzerResults> analyzerResultsList) {
        Map<String, Integer> accessionToAccessionGroupMap = new HashMap<>();
        List<List<AnalyzerResultItem>> accessionGroupedResultsList = new ArrayList<>();
        // The rows of one test on one specimen (its number, call and parts) share a
        // placement, so each is worked out once per page build.
        Map<List<String>, AnalyzerResultPlacement> placements = new HashMap<>();
        // The rows of one delivery share its receipt, looked up once per page build.
        Map<List<String>, java.util.Optional<String>> receipts = new HashMap<>();

        for (AnalyzerResults analyzerResult : analyzerResultsList) {
            AnalyzerResultItem resultItem = analyzerResultsToAnalyzerResultItem(analyzerResult, placements, receipts);
            Integer groupIndex = accessionToAccessionGroupMap.get(resultItem.getAccessionNumber());
            List<AnalyzerResultItem> group;
            if (groupIndex == null) {
                group = new ArrayList<>();
                accessionGroupedResultsList.add(group);
                accessionToAccessionGroupMap.put(resultItem.getAccessionNumber(),
                        accessionGroupedResultsList.size() - 1);
            } else {
                group = accessionGroupedResultsList.get(groupIndex.intValue());
            }

            group.add(resultItem);
        }
        return accessionGroupedResultsList;
    }

    // resolveMissingTests was removed: it mutated the DB on GET requests,
    // used testName (display name) as a cache lookup key, and didn't update
    // readOnly — causing the accept flow to skip mapped results.
    // Test resolution now happens once at FHIR import time.

    private List<AnalyzerResults> getAnalyzerResults() {
        return analyzerResultsService.getResultsbyAnalyzer(getAnalyzerIdFromRequest());
    }

    protected AnalyzerResultItem analyzerResultsToAnalyzerResultItem(AnalyzerResults result,
            Map<List<String>, AnalyzerResultPlacement> placements,
            Map<List<String>, java.util.Optional<String>> receipts) {

        AnalyzerResultItem resultItem = new AnalyzerResultItem();
        boolean held = !GenericValidator.isBlankOrNull(result.getImportIssueReason());
        boolean awaitingReview = AnalyzerResults.IMPORT_ISSUE_AWAITING_SPECIMEN.equals(result.getImportIssueReason())
                || AnalyzerResults.IMPORT_ISSUE_AWAITING_PLACEMENT.equals(result.getImportIssueReason());
        resultItem.setAccessionNumber(result.getAccessionNumber());
        resultItem.setInstrumentSpecimenId(result.getInstrumentSpecimenId());
        resultItem.setDeliveryReceiptId(deliveryReceiptIdOf(result, receipts));
        resultItem.setAnalyzerId(result.getAnalyzerId());
        resultItem.setIsControl(result.getIsControl());
        resultItem.setTestName(result.getTestName());
        resultItem.setUnits(getUnits(result.getUnits()));
        resultItem.setId(result.getId());
        resultItem.setTestId(result.getTestId());
        resultItem.setComponentId(result.getComponentId());
        if (!GenericValidator.isBlankOrNull(result.getComponentId())) {
            resultItem.setComponentLabel(testResultComponentService.getMatch("id", result.getComponentId())
                    .map(TestResultComponent::getLocalizedLabel).orElse(null));
        }
        resultItem.setCompleteDate(result.getCompleteDateForDisplay());
        resultItem.setLastUpdated(result.getLastupdated());
        boolean readOnlyRow = result.isReadOnly() && (!GenericValidator.isBlankOrNull(result.getImportIssueReason())
                || result.getIsControl() || analyzerResultsService.isCopyOfAStagedReading(result));
        resultItem.setReadOnly((held && !awaitingReview) || readOnlyRow || result.getTestId() == null);
        resultItem.setDifferentReading(readOnlyRow && analyzerResultsService.differsFromEarlierReadings(result));
        resultItem.setResult(
                held && !awaitingReview ? result.getRawResultValue() : getResultForItem(result, readOnlyRow));
        resultItem.setReportingDecimalPlaces(acceptService.reportingDecimalPlacesFor(result));
        resultItem.setTestResultType(result.getResultType());
        resultItem
                .setDictionaryResultList(held && !awaitingReview ? new ArrayList<>() : getDictionaryResultList(result));
        resultItem.setIsHighlighted(!GenericValidator.isBlankOrNull(result.getDuplicateAnalyzerResultId())
                || GenericValidator.isBlankOrNull(result.getTestId()));
        resultItem.setUserChoiceReflex(giveUserChoice(result));
        resultItem.setUserChoicePending(false);
        resultItem.setImportIssueReason(result.getImportIssueReason());
        RunHoldCause hold = GenericValidator.isBlankOrNull(result.getImportIssueReason()) && result.getRunId() != null
                && result.getTestId() != null ? runQcService.holdCauses(result.getRunId()).get(result.getTestId())
                        : null;
        if (hold != null) {
            resultItem
                    .setImportIssueReason(hold == RunHoldCause.QC_MISSING ? AnalyzerResults.IMPORT_ISSUE_RUN_QC_MISSING
                            : AnalyzerResults.IMPORT_ISSUE_RUN_QC_FAILED);
            resultItem.setReadOnly(true);
            resultItem.setHeldRunId(result.getRunId());
        }
        resultItem.setSourceProfileId(result.getSourceProfileId());
        resultItem.setSourceProfileRevision(result.getSourceProfileRevision());
        resultItem.setSourceProtocol(result.getSourceProtocol());
        resultItem.setSourceTransport(result.getSourceTransport());
        resultItem.setRawTestCode(result.getRawTestCode());
        resultItem.setRawSubIdentity(result.getRawSubIdentity());
        resultItem.setRawResultValue(result.getRawResultValue());
        resultItem.setInstrumentNote(result.getInstrumentNote());
        resultItem.setInstrumentFlags(result.getInstrumentFlags());
        resultItem.setInstrumentSampleFlags(result.getInstrumentSampleFlags());
        resultItem.setAssayName(result.getAssayName());
        resultItem.setInstrumentReading(result.isInstrumentReading());
        resultItem.setAssayVersion(result.getAssayVersion());
        resultItem.setInstrumentOperator(result.getInstrumentOperator());

        if (resultItem.isUserChoiceReflex()) {
            setChoiceForCurrentValue(resultItem, result);
            resultItem.setUserChoicePending(!GenericValidator.isBlankOrNull(resultItem.getSelectionOneText()));
        }
        addSampleTypeOptionsIfAmbiguous(resultItem, result);
        placeForReview(resultItem, result, placements);
        return resultItem;
    }

    /** Shows where a patient result would land and why. */
    private void placeForReview(AnalyzerResultItem resultItem, AnalyzerResults result,
            Map<List<String>, AnalyzerResultPlacement> placements) {
        if (resultItem.getIsControl() || GenericValidator.isBlankOrNull(result.getTestId())
                || (!GenericValidator.isBlankOrNull(result.getImportIssueReason())
                        && !AnalyzerResults.IMPORT_ISSUE_AWAITING_PLACEMENT.equals(result.getImportIssueReason())
                        && !AnalyzerResults.IMPORT_ISSUE_AWAITING_SPECIMEN.equals(result.getImportIssueReason()))) {
            return;
        }
        String specimenId = GenericValidator.isBlankOrNull(result.getInstrumentSpecimenId())
                ? result.getAccessionNumber()
                : result.getInstrumentSpecimenId();
        List<String> key = java.util.Arrays.asList(specimenId, result.getTestId(), result.getInstrumentPatientId(),
                result.getInstrumentPatientName());
        resultItem.setPlacement(placements.computeIfAbsent(key, ignored -> placementService.place(specimenId,
                result.getTestId(), result.getInstrumentPatientId(), result.getInstrumentPatientName())));
    }

    /**
     * A sample warning applies to the whole accession, even when only a read-only
     * copy carries it, and two different values for one test are the reviewer's to
     * choose between. Leave the decisions to the reviewer so saving another sample
     * cannot accept this one by default.
     */
    private void preTickMatchedGroup(List<AnalyzerResultItem> group) {
        if (group.stream().anyMatch(item -> item.getIsControl() || item.isDifferentReading()
                || !GenericValidator.isBlankOrNull(item.getInstrumentSampleFlags()))) {
            return;
        }
        List<AnalyzerResultItem> saved = group.stream().filter(item -> !item.isReadOnly()).toList();
        boolean matched = !saved.isEmpty() && saved.stream()
                .allMatch(item -> item.getPlacement() != null
                        && item.getPlacement().state() == AnalyzerResultPlacement.State.RESOLVED
                        && patientAgrees(item.getPlacement())
                        && GenericValidator.isBlankOrNull(item.getImportIssueReason()) && !item.isUserChoiceReflex());
        if (matched) {
            saved.forEach(item -> item.setIsAccepted(true));
        }
    }

    /**
     * A result with no reported patient, or whose patient is the order's, may be
     * pre-ticked.
     */
    private static boolean patientAgrees(AnalyzerResultPlacement placement) {
        var status = placement.patient().status();
        return status == AnalyzerResultPlacement.PatientStatus.NOT_REPORTED
                || status == AnalyzerResultPlacement.PatientStatus.MATCH;
    }

    private String deliveryReceiptIdOf(AnalyzerResults result, Map<List<String>, java.util.Optional<String>> receipts) {
        if (GenericValidator.isBlankOrNull(result.getSourceConnectionId())
                || GenericValidator.isBlankOrNull(result.getSourceMessageId())) {
            return null;
        }
        return receipts.computeIfAbsent(List.of(result.getSourceConnectionId(), result.getSourceMessageId()),
                key -> deliveryBundleService.findReceiptId(key.get(0), key.get(1))).orElse(null);
    }

    /**
     * OGC-1145 FR-8 — when the row's test runs on several sample types, the message
     * carried no specimen, and the accession has no sample item that pins one of
     * them, offer the candidate types so the reviewer chooses instead of the system
     * first-matching. Control rows never need a specimen choice.
     */
    private void addSampleTypeOptionsIfAmbiguous(AnalyzerResultItem resultItem, AnalyzerResults result) {
        if (resultItem.getIsControl() || GenericValidator.isBlankOrNull(result.getTestId())) {
            return;
        }
        List<TypeOfSampleTest> candidates = typeOfSampleTestService.getTypeOfSampleTestsForTest(result.getTestId());
        if (candidates.size() <= 1) {
            return;
        }
        Sample sample = sampleService.getSampleByAccessionNumber(result.getAccessionNumber());
        if (sample != null) {
            for (Analysis analysis : analysisService.getAnalysesBySampleId(sample.getId())) {
                for (TypeOfSampleTest candidate : candidates) {
                    if (candidate.getTypeOfSampleId().equals(analysis.getSampleItem().getTypeOfSampleId())) {
                        return;
                    }
                }
            }
        }
        List<IdValuePair> options = new ArrayList<>();
        for (TypeOfSampleTest candidate : candidates) {
            TypeOfSample typeOfSample = typeOfSampleService.get(candidate.getTypeOfSampleId());
            if (typeOfSample != null) {
                options.add(new IdValuePair(typeOfSample.getId(), typeOfSample.getLocalizedName()));
            }
        }
        resultItem.setSampleTypeOptions(options);
    }

    private boolean giveUserChoice(AnalyzerResults result) {
        /*
         * This is how we figure out if the user will be able to select 1. Is the test
         * involved with triggering a user selection reflex 2. If the reflex has sibs
         * has the sample been entered yet 3. If the sample has been entered have all of
         * the sibling tests been ordered
         */
        if (!TestReflexUtil.isTriggeringUserChoiceReflexTestId(result.getTestId())) {
            return false;
        }

        if (!TestReflexUtil.testIsTriggeringReflexWithSibs(result.getTestId())) {
            return false;
        }

        Sample sample = getSampleForAnalyzerResult(result);
        if (sample == null) {
            return false;
        }

        List<TestReflex> reflexes = reflexUtil.getPossibleUserChoiceTestReflexsForTest(result.getTestId());

        List<Analysis> analysisList = analysisService.getAnalysesBySampleId(sample.getId());
        Set<String> analysisTestIds = new HashSet<>();

        for (Analysis analysis : analysisList) {
            analysisTestIds.add(analysis.getTest().getId());
        }

        for (TestReflex reflex : reflexes) {
            if (!analysisTestIds.contains(reflex.getTest().getId())) {
                return false;
            }
        }
        return true;
    }

    private Sample getSampleForAnalyzerResult(AnalyzerResults result) {
        return sampleService.getSampleByAccessionNumber(result.getAccessionNumber());
    }

    private void setChoiceForCurrentValue(AnalyzerResultItem resultItem, AnalyzerResults analyzerResult) {
        /*
         * If there are no siblings for the reflex then we just need to find if there
         * are choices for the current value
         *
         * If there are siblings then we need to find if they are currently satisfied
         */
        TestReflex selectionOne = null;
        TestReflex selectionTwo = null;

        if (!TestReflexUtil.testIsTriggeringReflexWithSibs(analyzerResult.getTestId())) {
            List<TestReflex> reflexes = reflexUtil.getTestReflexsForDictioanryResultTestId(analyzerResult.getResult(),
                    analyzerResult.getTestId(), true);
            resultItem.setReflexSelectionId(null);
            for (TestReflex reflex : reflexes) {
                if (selectionOne == null) {
                    selectionOne = reflex;
                } else {
                    selectionTwo = reflex;
                }
            }

        } else {

            Sample sample = getSampleForAnalyzerResult(analyzerResult);

            List<Analysis> analysisList = analysisService.getAnalysesBySampleId(sample.getId());

            List<TestReflex> reflexesForDisplayedTest = reflexUtil.getTestReflexsForDictioanryResultTestId(
                    analyzerResult.getResult(), analyzerResult.getTestId(), true);

            for (TestReflex possibleTestReflex : reflexesForDisplayedTest) {
                if (TestReflexUtil.isUserChoiceReflex(possibleTestReflex)) {
                    if (GenericValidator.isBlankOrNull(possibleTestReflex.getSiblingReflexId())) {
                        if (possibleTestReflex.getActionScriptlet() != null) {
                            selectionOne = possibleTestReflex;
                            break;
                        } else if (selectionOne == null) {
                            selectionOne = possibleTestReflex;
                        } else {
                            selectionTwo = possibleTestReflex;
                            break;
                        }
                    } else {
                        // find if the sibling reflex is satisfied
                        TestReflex sibTestReflex = testReflexService.get(possibleTestReflex.getSiblingReflexId());
                        // TestResult sibTestResult =
                        // testResultService.get(sibTestReflex.getTestResultId());

                        for (Analysis analysis : analysisList) {
                            List<Result> resultList = resultService.getResultsByAnalysis(analysis);
                            Test test = analysis.getTest();

                            for (Result result : resultList) {
                                TestResult testResult = testResultService
                                        .getTestResultsByTestAndDictonaryResult(test.getId(), result.getValue());
                                if (testResult != null && testResult.getId().equals(sibTestReflex.getTestResultId())) {
                                    if (possibleTestReflex.getActionScriptlet() != null) {
                                        selectionOne = possibleTestReflex;
                                        break;
                                    } else if (selectionOne == null) {
                                        selectionOne = possibleTestReflex;
                                    } else {
                                        selectionTwo = possibleTestReflex;
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        populateAnalyzerResultItemWithReflexes(resultItem, selectionOne, selectionTwo);
    }

    private void populateAnalyzerResultItemWithReflexes(AnalyzerResultItem resultItem, TestReflex selectionOne,
            TestReflex selectionTwo) {
        if (selectionOne != null) {
            if (selectionTwo == null && !GenericValidator.isBlankOrNull(selectionOne.getActionScriptletId())
                    && !GenericValidator.isBlankOrNull(selectionOne.getTestId())) {

                resultItem.setSelectionOneText(TestReflexUtil.makeReflexTestName(selectionOne));
                resultItem.setSelectionOneValue(TestReflexUtil.makeReflexTestValue(selectionOne));
                resultItem.setSelectionTwoText(TestReflexUtil.makeReflexScriptName(selectionTwo));
                resultItem.setSelectionTwoValue(TestReflexUtil.makeReflexScriptValue(selectionOne));
            } else if (selectionTwo != null) {
                if (selectionOne.getTest() != null) {
                    resultItem.setSelectionOneText(TestReflexUtil.makeReflexTestName(selectionOne));
                    resultItem.setSelectionOneValue(TestReflexUtil.makeReflexTestValue(selectionOne));
                } else {
                    resultItem.setSelectionOneText(TestReflexUtil.makeReflexScriptName(selectionOne));
                    resultItem.setSelectionOneValue(TestReflexUtil.makeReflexScriptValue(selectionOne));
                }

                if (selectionTwo.getTest() != null) {
                    resultItem.setSelectionTwoText(TestReflexUtil.makeReflexTestName(selectionTwo));
                    resultItem.setSelectionTwoValue(TestReflexUtil.makeReflexTestValue(selectionOne));
                } else {
                    resultItem.setSelectionTwoText(TestReflexUtil.makeReflexScriptName(selectionTwo));
                    resultItem.setSelectionTwoValue(TestReflexUtil.makeReflexScriptValue(selectionOne));
                }
            }
        }
    }

    private String getResultForItem(AnalyzerResults result, boolean readOnlyRow) {
        if (TypeOfTestResultServiceImpl.ResultType.NUMERIC.matches(result.getResultType())) {
            // The review value is submitted for persistence; reporting precision must
            // never change the measurement a reviewer accepts or edits.
            return result.getResult();
        }

        if (TypeOfTestResultServiceImpl.ResultType.isTextOnlyVariant(result.getResultType())
                || GenericValidator.isBlankOrNull(result.getResultType())
                || GenericValidator.isBlankOrNull(result.getResult())) {

            return result.getResult();
        }

        // If it's readonly or the selectlist can not be gotten then we want the result
        // otherwise we want the id so the correct selection will be choosen
        if (readOnlyRow || result.getTestId() == null || result.getIsControl()) {
            return dictionaryService.get(result.getResult()).getDictEntry();
        } else {
            return result.getResult();
        }
    }

    private String getUnits(String units) {
        if (GenericValidator.isBlankOrNull(units) || "null".equals(units)) {
            return "";
        }
        return units;
    }

    private List<Dictionary> getDictionaryResultList(AnalyzerResults result) {
        if (!TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())
                || result.getTestId() == null) {
            return null;
        }

        List<Dictionary> dictionaryList = new ArrayList<>();
        List<TestResult> testResults = GenericValidator.isBlankOrNull(result.getComponentId())
                ? testResultService.getActiveTestResultsByTest(result.getTestId())
                : testResultService.getActiveOptionsByComponentId(result.getComponentId());
        for (TestResult testResult : testResults) {
            if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(testResult.getTestResultType())) {
                dictionaryList.add(dictionaryService.get(testResult.getValue()));
            }
        }
        return dictionaryList;
    }

    protected String getAnalyzerIdFromRequest() {
        String idParam = request.getParameter("id");
        return idParam == null || idParam.isBlank() ? null : idParam;
    }

    /**
     * A save answers 200 when it took some rows and kept others in review, so it
     * names each row the reviewer acted on that is still staged, with the reason it
     * is held, rather than letting the page report every row saved.
     */
    private void writeLeftInReview(HttpServletResponse response, List<AnalyzerResultItem> resultItemList,
            Map<String, String> reasons) throws java.io.IOException {
        if (reasons.isEmpty()) {
            return;
        }
        List<Map<String, String>> leftInReview = new ArrayList<>();
        for (AnalyzerResultItem item : resultItemList) {
            if (reasons.containsKey(item.getId())) {
                Map<String, String> row = new LinkedHashMap<>();
                row.put("id", item.getId());
                row.put("accessionNumber", item.getAccessionNumber());
                row.put("testName", item.getTestName());
                row.put("reason", reasons.get(item.getId()));
                leftInReview.add(row);
            }
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        new ObjectMapper().writeValue(response.getWriter(), Map.of("leftInReview", leftInReview));
    }

    private void writeErrorResponse(HttpServletResponse response, String safeMessage) {
        try {
            response.setContentType("text/plain");
            response.getWriter().write(safeMessage);
        } catch (Exception writeError) {
            LogEvent.logWarn(AnalyzerResultsController.class.getSimpleName(), "writeErrorResponse",
                    "Failed to write error response body: " + writeError.getMessage());
        }
    }

    private boolean getQaEventByTestSection(Analysis analysis) {
        if (analysis == null) {
            return false;
        }
        if (analysis.getTestSection() != null && analysis.getSampleItem().getSample() != null) {
            Sample sample = analysis.getSampleItem().getSample();
            List<SampleQaEvent> sampleQaEventsList = getSampleQaEvents(sample);
            for (SampleQaEvent event : sampleQaEventsList) {
                QAService qa = new QAService(event);
                if (!GenericValidator.isBlankOrNull(qa.getObservationValue(QAObservationType.SECTION))
                        && qa.getObservationValue(QAObservationType.SECTION)
                                .equals(analysis.getTestSection().getNameKey())) {
                    return true;
                }
            }
        }
        return false;
    }

    public List<SampleQaEvent> getSampleQaEvents(Sample sample) {
        return sampleQaEventService.getSampleQaEventsBySample(sample);
    }

    @RequestMapping(value = "/rest/AnalyzerResults", method = RequestMethod.POST)
    @ResponseBody
    public void showRestAnalyzerResultsSave(HttpServletRequest request, HttpServletResponse response, @Validated({
            Paging.class, AnalyzerResultsForm.AnalyzerResuts.class }) @RequestBody AnalyzerResultsForm form) {

        try {
            AnalyzerResultsPaging paging = new AnalyzerResultsPaging();
            paging.updatePagedResults(request, form);
            // Only the page the reviewer sent is acted on. The session cache holds every page,
            // and matched groups are pre-ticked on all of them, so a save of page one must not
            // accept the rows of a page nobody opened.
            List<AnalyzerResultItem> resultItemList = paging.getSubmittedPage(form);

            for (AnalyzerResultItem item : resultItemList) {
                if (item.getIsAccepted() || item.getIsRejected() || item.getIsDeleted()) {
                    LogEvent.logInfo(this.getClass().getSimpleName(), "showRestAnalyzerResultsSave",
                            "POST item: accession=" + item.getAccessionNumber() + ", test=" + item.getTestName()
                                    + ", testId=" + item.getTestId() + ", readOnly=" + item.isReadOnly() + ", accepted="
                                    + item.getIsAccepted());
                }
            }
            List<ResultEntryAlert> alerts = acknowledgementService.alertsForAnalyzerItems(resultItemList);
            List<ResultEntryAlert> owed = alerts.stream().filter(alert -> !alert.isAcknowledged())
                    .collect(Collectors.toList());
            if (!owed.isEmpty()) {
                response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding("UTF-8");
                new ObjectMapper().writeValue(response.getWriter(), acknowledgementService.refusalBody(owed));
                return;
            }
            evaluateAlerts(acceptService.acceptAndPersist(resultItemList, getSysUserId(request), alerts),
                    getSysUserId(request));
            writeLeftInReview(response, resultItemList, acceptService.stillInReview(resultItemList));

        } catch (LIMSRuntimeException e) {
            LogEvent.logError(e.getMessage(), e);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            writeErrorResponse(response, "Error saving analyzer results");
        } catch (Exception e) {
            LogEvent.logError("Unexpected error saving analyzer results", e);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            writeErrorResponse(response, "Unexpected error saving analyzer results");
        }

    }

    @RequestMapping(value = "/AnalyzerResults", method = RequestMethod.POST)
    public ModelAndView showAnalyzerResultsSave(HttpServletRequest request,
            @ModelAttribute("form") @Validated({ Paging.class,
                    AnalyzerResultsForm.AnalyzerResuts.class }) AnalyzerResultsForm form,
            BindingResult result, RedirectAttributes redirectAttibutes) {
        if (result.hasErrors()) {
            saveErrors(result);
            return findForward(FWD_FAIL_INSERT, form);
        }

        AnalyzerResultsPaging paging = new AnalyzerResultsPaging();
        paging.updatePagedResults(request, form);
        // Same rule as the REST save: only the page that was sent is acted on.
        List<AnalyzerResultItem> resultItemList = paging.getSubmittedPage(form);

        try {
            evaluateAlerts(acceptService.acceptAndPersist(resultItemList, getSysUserId(request)),
                    getSysUserId(request));
        } catch (LIMSRuntimeException e) {
            LogEvent.logError(e.getMessage(), e);
            String errorMsg = "errors.UpdateException";
            result.reject(errorMsg);
            saveErrors(result);

            return findForward(FWD_VALIDATION_ERROR, form);
        }

        redirectAttibutes.addFlashAttribute(FWD_SUCCESS, true);
        return findForward(FWD_SUCCESS_INSERT, form);
        // if (GenericValidator.isBlankOrNull(form.getType())) {
        // return findForward(FWD_SUCCESS_INSERT, form);
        // } else {
        // Map<String, String> params = new HashMap<>();
        // params.put("type", form.getType());
        // // params.put("page", form.getPaging().getCurrentPage());
        // params.put("forward", FWD_SUCCESS_INSERT);
        // return getForwardWithParameters(findForward(FWD_SUCCESS_INSERT, form),
        // params);
        // }
    }

    // After the accept commits, as Results Entry does: an alert never fails the
    // accept.
    private void evaluateAlerts(List<Result> recorded, String sysUserId) {
        Set<String> raised = new HashSet<>();
        for (Result result : recorded) {
            try {
                testAlertEvaluationService.evaluateAndDispatch(result, sysUserId, raised);
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
    }

    // ── Accept business logic extracted to AnalyzerResultsAcceptServiceImpl
    // (Constitution IV) ──

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "analyzerResultsDefinition";
        } else if (FWD_FAIL.equals(forward)) {
            return "homePageDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return redirectInsertSuccess();
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "analyzerResultsDefinition";
        } else if (FWD_VALIDATION_ERROR.equals(forward)) {
            return "analyzerResultsDefinition";
        } else {
            return "PageNotFound";
        }
    }

    private String redirectInsertSuccess() {
        String idParam = request.getParameter("id");
        String successUrl = "redirect:/AnalyzerResults";
        if (idParam != null && !idParam.isBlank()) {
            successUrl += "?id=" + Encode.forUriComponent(idParam);
        }
        if (request.getParameter("page") != null) {
            successUrl += (successUrl.contains("?") ? "&" : "?") + "page="
                    + Encode.forUriComponent(request.getParameter("page"));
        }
        if (request.getParameter("searchTerm") != null) {
            successUrl += "&searchTerm=" + Encode.forUriComponent(request.getParameter("searchTerm"));
        }
        return successUrl;
    }

    @Override
    protected String getPageTitleKey() {
        return "banner.menu.results.analyzer";
    }

    @Override
    protected String getPageSubtitleKey() {
        return null;
    }

}
