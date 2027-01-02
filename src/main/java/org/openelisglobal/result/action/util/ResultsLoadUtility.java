/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) The Minnesota Department of Health. All Rights Reserved.
 *
 * <p>Contributor(s): CIRG, University of Washington, Seattle WA.
 */
package org.openelisglobal.result.action.util;

import jakarta.annotation.PostConstruct;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisAnchor;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analysis.valueholder.ResultFile;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.QAService;
import org.openelisglobal.common.services.QAService.QAObservationType;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.eqa.service.EQAParticipantResultService;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.eqa.valueholder.SampleEQA;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory.ValueType;
import org.openelisglobal.patient.form.PatientInfoForm;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.util.PatientUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.result.service.ResultInventoryService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.service.ResultServiceImpl;
import org.openelisglobal.result.service.ResultSignatureService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultInventory;
import org.openelisglobal.result.valueholder.ResultSignature;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimit.valueholder.ResultLimitSelection;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.resultvalidation.util.ValidationSignals;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.override.valueholder.SampleOrderOverride;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleqaevent.service.SampleQaEventService;
import org.openelisglobal.sampleqaevent.valueholder.SampleQaEvent;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.statusofsample.util.StatusRules;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.test.beanItems.TestResultItem.ResultDisplayType;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testcatalog.service.TestQcPolicyService;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.openelisglobal.testreflex.valueholder.TestReflex;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.openelisglobal.vector.service.VectorPoolService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Service;

@Service
@Scope("prototype")
public class ResultsLoadUtility {

    private static final boolean SORT_FORWARD = true;

    public static final String TESTKIT = "TestKit";

    private static final String NO_PATIENT_NAME = " ";
    private static final String NO_PATIENT_INFO = " ";

    private List<Sample> samples;
    private String currentDate = "";
    private Sample currSample;

    private Set<String> excludedAnalysisStatus = new HashSet<>();
    private List<String> analysisStatusList = new ArrayList<>();
    private List<String> sampleStatusList = new ArrayList<>();

    // TODO: Re-enable after new inventory frontend integration
    // private List<InventoryKitItem> activeKits;

    private Patient currentPatient;

    @Autowired
    private PatientService patientService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private RuleResultScope ruleResultScope;
    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private ResultSignatureService resultSignatureService;
    @Autowired
    private ResultInventoryService resultInventoryService;
    @Autowired
    private ObservationHistoryService observationHistoryService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ReferralService referralService;
    @Autowired
    private AnalyteService analyteService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private TestService testService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private SampleQaEventService sampleQaEventService;
    @Autowired
    private TestResultService testResultService;
    @Autowired
    private SampleEQAService sampleEQAService;
    @Autowired
    private SampleOrderOverrideService sampleOrderOverrideService;
    @Autowired
    private EQAParticipantResultService eqaParticipantResultService;
    @Autowired
    private org.openelisglobal.qc.dao.SampleItemQcProfileDAO sampleItemQcProfileDAO;
    @Autowired
    private AnalysisAnchorService analysisAnchorService;
    @Autowired
    private VectorPoolService vectorPoolService;
    @Autowired
    private org.openelisglobal.testresultcomponent.service.TestResultComponentService testResultComponentService;
    @Autowired
    private org.openelisglobal.unitofmeasure.service.UnitOfMeasureService unitOfMeasureService;
    @Lazy
    @Autowired
    private TestQcPolicyService testQcPolicyService;

    private final StatusRules statusRules = new StatusRules();

    // QC profile lookup populated per-call by getGroupedTestsForAnalysisList. Keyed
    // by
    // SampleItem.id (as Integer). Used to stamp qcType / parentSampleItemId on each
    // TestResultItem so the frontend can tag QC rows and the sort step can group
    // them
    // under their parent client sample.
    private java.util.Map<Integer, org.openelisglobal.qc.valueholder.SampleItemQcProfile> qcProfilesBySampleItemId = java.util.Collections
            .emptyMap();

    private boolean inventoryNeeded = false;

    private String ANALYTE_CONCLUSION_ID;
    private String ANALYTE_CD4_CNT_CONCLUSION_ID;
    private static final String NUMERIC_RESULT_TYPE = "N";
    private static boolean depersonalize = FormFields.getInstance().useField(Field.DepersonalizedResults);
    private boolean useTechSignature = ConfigurationProperties.getInstance()
            .isPropertyValueEqual(Property.resultTechnicianName, "true");
    private static boolean supportReferrals = FormFields.getInstance().useField(Field.ResultsReferral);
    private static boolean useInitialSampleCondition = FormFields.getInstance().useField(Field.InitialSampleCondition);
    private boolean useCurrentUserAsTechDefault = ConfigurationProperties.getInstance()
            .isPropertyValueEqual(Property.autoFillTechNameUser, "true");
    private String currentUserName = "";
    private int reflexGroup = 1;
    private boolean lockCurrentResults = false;

    @PostConstruct
    public void initializeGlobalVariables() {
        Analyte analyte = new Analyte();
        analyte.setAnalyteName("Conclusion");
        analyte = analyteService.getAnalyteByName(analyte, false);
        ANALYTE_CONCLUSION_ID = analyte == null ? "" : analyte.getId();
        analyte = new Analyte();
        analyte.setAnalyteName("generated CD4 Count");
        analyte = analyteService.getAnalyteByName(analyte, false);
        ANALYTE_CD4_CNT_CONCLUSION_ID = analyte == null ? "" : analyte.getId();
    }

    public void setSysUser(String currentUserId) {
        if (useCurrentUserAsTechDefault) {
            SystemUser systemUser = new SystemUser();
            systemUser.setId(currentUserId);
            systemUserService.getData(systemUser);

            if (systemUser.getId() != null) {
                currentUserName = systemUser.getFirstName() + " " + systemUser.getLastName();
            }
        }
    }

    /*
     * N.B. The patient info is used to determine the limits for the results, not
     * for including patient information
     */
    public List<TestResultItem> getGroupedTestsForSample(Sample sample) {
        return getGroupedTestsForSample(sample, sampleHumanService.getPatientForSample(sample));
    }

    /*
     * N.B. The patient info is used to determine the limits for the results, not
     * for including patient information
     */
    public List<TestResultItem> getGroupedTestsForSample(Sample sample, Patient patient) {

        reflexGroup = 1;
        // TODO: Re-enable after new inventory frontend integration
        // activeKits = null;
        samples = new ArrayList<>();

        if (sample != null) {
            samples.add(sample);
        }

        currentPatient = patient;
        if (patient != null && patient.getPerson() != null) {
            PersonService personService = SpringContext.getBean(PersonService.class);
            personService.getData(patient.getPerson());
        }

        return getGroupedTestsForSamples();
    }

    public List<TestResultItem> getGroupedTestsForPatient(Patient patient) {
        reflexGroup = 1;
        // TODO: Re-enable after new inventory frontend integration
        // activeKits = null;
        inventoryNeeded = false;

        currentPatient = patient;
        PersonService personService = SpringContext.getBean(PersonService.class);
        personService.getData(patient.getPerson());

        samples = sampleHumanService.getSamplesForPatient(patient.getId());

        return getGroupedTestsForSamples();
    }

    public void addIdentifingPatientInfo(Patient patient, PatientInfoForm form) {

        if (patient == null) {
            return;
        }

        PatientIdentityTypeMap identityMap = PatientIdentityTypeMap.getInstance();
        List<PatientIdentity> identityList = PatientUtil.getIdentityListForPatient(patient);

        if (!depersonalize) {
            form.setFirstName(patient.getPerson().getFirstName());
            form.setLastName(patient.getPerson().getLastName());
            form.setDob(patient.getBirthDateForDisplay());
            form.setGender(patient.getGender());
        }

        form.setSt(identityMap.getIdentityValue(identityList, "ST"));
        form.setNationalId(GenericValidator.isBlankOrNull(patient.getNationalId()) ? patient.getExternalId()
                : patient.getNationalId());
        form.setSubjectNumber(patientService.getSubjectNumber(patient));
    }

    public List<TestResultItem> getUnfinishedTestResultItemsInTestSection(String testSectionId) {

        // QC sample items are hidden from the test-section landing; users see them only
        // after filtering by an accession via getUnfinishedTestResultItemsByAccession.
        List<Analysis> fullAnalysisList = analysisService.getAllAnalysisByTestSectionAndStatusExcludingQc(testSectionId,
                analysisStatusList, sampleStatusList);

        return getGroupedTestsForAnalysisList(fullAnalysisList, SORT_FORWARD);
    }

    public int getTotalCountAnalysisByTestSectionAndStatus(String testSectionId) {
        return analysisService.getCountAnalysisByTestSectionAndStatusExcludingQc(testSectionId, analysisStatusList,
                sampleStatusList);
    }

    public List<TestResultItem> getGroupedTestsForAnalysisList(List<Analysis> filteredAnalysisList, boolean forwardSort)
            throws LIMSRuntimeException {

        // TODO: Re-enable after new inventory frontend integration
        // activeKits = null;
        inventoryNeeded = false;
        reflexGroup = 1;

        qcProfilesBySampleItemId = loadQcProfilesForAnalyses(filteredAnalysisList);

        List<TestResultItem> selectedTestList = new ArrayList<>();
        Map<String, Optional<SampleOrderOverride>> noPatientDecisions = new HashMap<>();

        for (Analysis analysis : filteredAnalysisList) {
            patientService = SpringContext.getBean(PatientService.class);
            SampleService sampleService = SpringContext.getBean(SampleService.class);
            AnalysisAnchor anchor = analysisAnchorService.resolveAnchor(analysis);
            if (anchor == null || anchor.getSample() == null) {
                continue;
            }
            Sample sample = anchor.getSample();
            currentPatient = sampleService.getPatient(sample);

            String patientName = "";
            String patientInfo = "";
            // A blinded EQA order has no patient at all. Reading identity off a null
            // one used to render the literal words "null" into the Sample Info cell
            // — "nullnull, null, N" — which reads like corrupt data.
            String nationalId = currentPatient == null ? null : patientService.getNationalId(currentPatient);
            if (currentPatient == null) {
                patientInfo = "";
            } else if (depersonalize) {
                patientInfo = GenericValidator.isBlankOrNull(nationalId) ? patientService.getExternalId(currentPatient)
                        : nationalId;
            } else {
                patientName = patientService.getLastFirstName(currentPatient);
                patientInfo = patientInfo(nationalId, patientService.getGender(currentPatient),
                        patientService.getBirthdayForDisplay(currentPatient));
            }

            currSample = sample;
            List<TestResultItem> testResultItemList = getTestResultItemFromAnalysis(analysis, anchor, patientName,
                    patientInfo, nationalId);

            SampleOrderOverride noPatientDecision = currentPatient != null ? null
                    : noPatientDecisions
                            .computeIfAbsent(sample.getId(), sampleId -> sampleOrderOverrideService
                                    .findBySampleIdAndType(Long.valueOf(sampleId), OverrideType.NO_PATIENT))
                            .orElse(null);
            for (TestResultItem selectionItem : testResultItemList) {
                if (noPatientDecision != null) {
                    selectionItem.setNoPatientReasonCode(noPatientDecision.getReasonCode() == null ? null
                            : noPatientDecision.getReasonCode().name());
                    selectionItem.setNoPatientReason(noPatientDecision.getReason());
                }
                selectedTestList.add(selectionItem);
            }
        }

        if (forwardSort) {
            sortByAccessionAndSequence(selectedTestList);
        } else {
            reverseSortByAccessionAndSequence(selectedTestList);
        }

        // Group QC rows under their parent client sample. Must run AFTER the
        // accession/sequence sort so the client rows are in their final order first.
        groupQcRowsUnderParent(selectedTestList);

        setSampleGroupingNumbers(selectedTestList);
        addUserSelectionReflexes(selectedTestList);

        return selectedTestList;
    }

    private java.util.Map<Integer, org.openelisglobal.qc.valueholder.SampleItemQcProfile> loadQcProfilesForAnalyses(
            List<Analysis> analyses) {
        if (analyses == null || analyses.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (Analysis a : analyses) {
            if (a.getSampleItem() != null && a.getSampleItem().getId() != null) {
                try {
                    ids.add(Integer.valueOf(a.getSampleItem().getId()));
                } catch (NumberFormatException ignored) {
                    // SampleItem.id should always be numeric; skip rather than fail enrichment.
                }
            }
        }
        if (ids.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        java.util.Map<Integer, org.openelisglobal.qc.valueholder.SampleItemQcProfile> map = new java.util.HashMap<>();
        for (org.openelisglobal.qc.valueholder.SampleItemQcProfile profile : sampleItemQcProfileDAO
                .findBySampleItemIds(new java.util.ArrayList<>(ids))) {
            map.put(profile.getSampleItemId(), profile);
        }
        return map;
    }

    /**
     * Reorders the list so QC rows immediately follow their parent client sample:
     * <ul>
     * <li>DUPLICATE rows are inserted right after the row whose sampleItemId
     * matches the duplicate's parentSampleItemId.</li>
     * <li>BLANK and CONTROL rows (no parent linkage) are moved to the end of their
     * accession group.</li>
     * </ul>
     * Package-private so the unit test can exercise it without a DB.
     */
    void groupQcRowsUnderParent(List<TestResultItem> rows) {
        if (rows == null || rows.size() < 2) {
            return;
        }
        List<TestResultItem> clientRows = new ArrayList<>();
        List<TestResultItem> duplicateRows = new ArrayList<>();
        List<TestResultItem> orphanQcRows = new ArrayList<>();
        for (TestResultItem row : rows) {
            String qcType = row.getQcType();
            if (GenericValidator.isBlankOrNull(qcType)) {
                clientRows.add(row);
            } else if ("DUPLICATE".equals(qcType) && !GenericValidator.isBlankOrNull(row.getParentSampleItemId())) {
                duplicateRows.add(row);
            } else {
                orphanQcRows.add(row);
            }
        }
        if (duplicateRows.isEmpty() && orphanQcRows.isEmpty()) {
            return;
        }

        List<TestResultItem> reordered = new ArrayList<>(clientRows);

        // Pass 1: place each DUPLICATE immediately after its parent client row. If
        // multiple DUPLICATEs share a parent they form a contiguous block, kept in
        // their original relative order.
        for (TestResultItem dup : duplicateRows) {
            int insertAt = reordered.size();
            for (int i = 0; i < reordered.size(); i++) {
                if (dup.getParentSampleItemId().equals(reordered.get(i).getSampleItemId())) {
                    insertAt = i + 1;
                    while (insertAt < reordered.size() && "DUPLICATE".equals(reordered.get(insertAt).getQcType())
                            && dup.getParentSampleItemId().equals(reordered.get(insertAt).getParentSampleItemId())) {
                        insertAt++;
                    }
                    break;
                }
            }
            reordered.add(insertAt, dup);
        }

        // Pass 2: append BLANK / CONTROL at the end of their accession group (after any
        // DUPLICATEs placed in pass 1).
        for (TestResultItem qc : orphanQcRows) {
            int insertAt = reordered.size();
            String accession = qc.getAccessionNumber();
            if (accession != null) {
                for (int i = reordered.size() - 1; i >= 0; i--) {
                    if (accession.equals(reordered.get(i).getAccessionNumber())) {
                        insertAt = i + 1;
                        break;
                    }
                }
            }
            reordered.add(insertAt, qc);
        }

        rows.clear();
        rows.addAll(reordered);
    }

    private void reverseSortByAccessionAndSequence(List<? extends ResultItem> selectedTest) {
        Collections.sort(selectedTest, new Comparator<ResultItem>() {
            @Override
            public int compare(ResultItem a, ResultItem b) {
                int accessionSort = b.getSequenceAccessionNumber().compareTo(a.getSequenceAccessionNumber());

                if (accessionSort == 0) { // only the accession number sorting is reversed
                    if (!GenericValidator.isBlankOrNull(a.getTestSortOrder())
                            && !GenericValidator.isBlankOrNull(b.getTestSortOrder())) {
                        try {
                            return Integer.parseInt(a.getTestSortOrder()) - Integer.parseInt(b.getTestSortOrder());
                        } catch (NumberFormatException e) {
                            return a.getTestName().compareTo(b.getTestName());
                        }

                    } else {
                        return a.getTestName().compareTo(b.getTestName());
                    }
                }

                return accessionSort;
            }
        });
    }

    public void sortByAccessionAndSequence(List<? extends ResultItem> selectedTest) {
        Collections.sort(selectedTest, new Comparator<ResultItem>() {
            @Override
            public int compare(ResultItem a, ResultItem b) {
                int accessionSort = a.getSequenceAccessionNumber().compareTo(b.getSequenceAccessionNumber());

                if (accessionSort == 0) {
                    if (!GenericValidator.isBlankOrNull(a.getTestSortOrder())
                            && !GenericValidator.isBlankOrNull(b.getTestSortOrder())) {
                        try {
                            return Integer.parseInt(a.getTestSortOrder()) - Integer.parseInt(b.getTestSortOrder());
                        } catch (NumberFormatException e) {
                            return a.getTestName().compareTo(b.getTestName());
                        }

                    } else if (!GenericValidator.isBlankOrNull(a.getTestName())
                            && !GenericValidator.isBlankOrNull(b.getTestName())) {
                        return a.getTestName().compareTo(b.getTestName());
                    }
                }

                return accessionSort;
            }
        });
    }

    public void setSampleGroupingNumbers(List<? extends ResultItem> selectedTests) {
        int groupingNumber = 1; // the header is always going to be 0

        String currentSequenceAccession = "";

        for (ResultItem item : selectedTests) {
            if (!currentSequenceAccession.equals(item.getSequenceAccessionNumber()) || item.getIsGroupSeparator()) {
                groupingNumber++;
                currentSequenceAccession = item.getSequenceAccessionNumber();
                item.setShowSampleDetails(true);
            } else {
                item.setShowSampleDetails(false);
            }

            item.setSampleGroupingNumber(groupingNumber);
        }
    }

    @SuppressWarnings("unchecked")
    public List<Test> getTestsInSection(String id) {

        return testService.getTestsByTestSection(id);
    }

    // Anchor-less overload: for non-pool analyses the sample item resolves
    // straight off the analysis, so callers (and tests) that have no
    // AnalysisAnchor can load results without constructing one.
    private List<TestResultItem> getTestResultItemFromAnalysis(Analysis analysis, String patientName,
            String patientInfo, String nationalId) throws LIMSRuntimeException {
        return getTestResultItemFromAnalysis(analysis, null, patientName, patientInfo, nationalId);
    }

    /**
     * The patient's identifier, sex and birth date as one line, leaving out what
     * the order does not have: an environmental or vector order has no patient, and
     * showed a row of bare commas.
     */
    static String patientInfo(String... parts) {
        return Arrays.stream(parts).filter(part -> !GenericValidator.isBlankOrNull(part))
                .collect(Collectors.joining(", "));
    }

    private List<TestResultItem> getTestResultItemFromAnalysis(Analysis analysis, AnalysisAnchor anchor,
            String patientName, String patientInfo, String nationalId) throws LIMSRuntimeException {
        List<TestResultItem> testResultList = new ArrayList<>();

        // Pool-anchored analyses have a null analysis.sampleItem; fall back to the
        // anchor's representative pool member so sortOrder / typeOfSampleId etc.
        // resolve.
        SampleItem sampleItem = anchor != null && anchor.getSampleItem() != null ? anchor.getSampleItem()
                : analysis.getSampleItem();
        if (sampleItem == null) {
            return testResultList;
        }
        Sample sample = anchor != null && anchor.getSample() != null ? anchor.getSample() : sampleItem.getSample();
        List<Result> resultList = resultService.getResultsByAnalysis(analysis);
        Map<String, String> primaryByTest = new HashMap<>();

        ResultInventory testKit = null;

        String techSignature = "";
        String techSignatureId = "";

        if (resultList == null) {
            return testResultList;
        }

        // For historical reasons we add a null member to the collection if it
        // is empty
        // this should be refactored.
        // The result list are results associated with the analysis, if there is
        // none we want
        // to present the user with a blank one
        if (resultList.isEmpty()) {
            resultList.add(null);
        }

        // Multi-component tests (v2.4 FRS §Result Components) render one result
        // field per active component: existing results are bucketed to their
        // component via their test_result row, and components not yet recorded get
        // a blank placeholder row appended.
        Test analysisTest = analysisService.getTest(analysis);
        List<TestResultComponent> activeComponents = analysisTest == null ? new ArrayList<>()
                : testResultComponentService.getActiveComponentsByTestId(analysisTest.getId());
        boolean multiComponent = activeComponents.size() > 1;
        Set<String> coveredComponentIds = new HashSet<>();
        Set<String> multiSelectComponentIds = new HashSet<>();

        boolean multiSelectionResult = false;
        for (Result result : resultList) {
            // If the parentResult has a value then this result was handled with
            // the parent
            if (result != null && result.getParentResult() != null) {
                continue;
            }

            if (result != null) {
                if (useTechSignature) {
                    List<ResultSignature> signatures = resultSignatureService.getResultSignaturesByResults(resultList);

                    for (ResultSignature signature : signatures) {
                        // we no longer use supervisor signature but there may be some in db
                        if (!signature.getIsSupervisor()) {
                            techSignature = signature.getNonUserName();
                            techSignatureId = signature.getId();
                        }
                    }
                }

                testKit = getInventoryForResult(result);

                multiSelectionResult = TypeOfTestResultServiceImpl.ResultType
                        .isMultiSelectVariant(result.getResultType());
            }

            TestResultComponent component = null;
            if (multiComponent) {
                component = result == null ? activeComponents.get(0) : resolveComponent(result, activeComponents);
                coveredComponentIds.add(component.getId());
                // A multiselect result set collapses into a single row per
                // component (the values travel as JSON in
                // multiSelectResultValues), while other components' results
                // must still get their own rows.
                if (multiSelectionResult && !multiSelectComponentIds.add(component.getId())) {
                    continue;
                }
            }

            String initialConditions = getInitialSampleConditionString(sampleItem);
            NoteType[] noteTypes = { NoteType.EXTERNAL, NoteType.INTERNAL, NoteType.REJECTION_REASON,
                    NoteType.NON_CONFORMITY };
            NoteService noteService = SpringContext.getBean(NoteService.class);
            String notes = noteService.getNotesAsString(analysis, true, true, "<br/>", noteTypes, false);

            TestResultItem resultItem = createTestResultItem(analysis, sampleItem, testKit, notes,
                    sampleItem.getSortOrder(), result, sample.getAccessionNumber(), patientName, patientInfo,
                    techSignature, techSignatureId, initialConditions, SpringContext.getBean(TypeOfSampleService.class)
                            .getTypeOfSampleNameForId(sampleItem.getTypeOfSampleId()),
                    component, primaryByTest);
            resultItem.setNationalId(nationalId);
            applyQcMetadata(resultItem, sampleItem, result);
            // Pool-anchored: expose the pool id + member count so the frontend can
            // cluster rows and render a localized "Pool of N {animal}" label via
            // React Intl. The animal name reuses the already-set sampleType field.
            if (analysis.getVectorPoolId() != null && !analysis.getVectorPoolId().isBlank()) {
                resultItem.setVectorPoolId(analysis.getVectorPoolId());
                resultItem.setVectorPoolMemberCount(countPoolMembers(analysis));
                resultItem.setVectorPoolLabel(poolDisplayLabel(analysis));
            }
            // SampleItem-anchored copies (member-level analyses created by
            // confirmResultForAllMembers, vectorPoolId = null) intentionally show flat
            // with no pool tag. The pool-level aggregate row already carries the
            // "Pool of N" label so attaching it to every individual copy is redundant
            // and was explicitly removed per design review.
            testResultList.add(resultItem);

            if (multiSelectionResult && !multiComponent) {
                break;
            }
        }

        // Blank placeholder rows for components without a recorded result yet.
        if (multiComponent) {
            String initialConditions = getInitialSampleConditionString(sampleItem);
            NoteType[] noteTypes = { NoteType.EXTERNAL, NoteType.INTERNAL, NoteType.REJECTION_REASON,
                    NoteType.NON_CONFORMITY };
            String notes = SpringContext.getBean(NoteService.class).getNotesAsString(analysis, true, true, "<br/>",
                    noteTypes, false);
            for (TestResultComponent component : activeComponents) {
                if (coveredComponentIds.contains(component.getId())) {
                    continue;
                }
                TestResultItem resultItem = createTestResultItem(analysis, sampleItem, null, notes,
                        sampleItem.getSortOrder(), null, sampleItem.getSample().getAccessionNumber(), patientName,
                        patientInfo, techSignature, techSignatureId, initialConditions,
                        SpringContext.getBean(TypeOfSampleService.class)
                                .getTypeOfSampleNameForId(sampleItem.getTypeOfSampleId()),
                        component, primaryByTest);
                resultItem.setNationalId(nationalId);
                testResultList.add(resultItem);
            }
        }

        return testResultList;
    }

    private void applyQcMetadata(TestResultItem resultItem, SampleItem sampleItem, Result result) {
        if (resultItem == null || sampleItem == null || sampleItem.getId() == null) {
            return;
        }
        Integer sampleItemId;
        try {
            sampleItemId = Integer.valueOf(sampleItem.getId());
        } catch (NumberFormatException e) {
            return;
        }
        org.openelisglobal.qc.valueholder.SampleItemQcProfile profile = qcProfilesBySampleItemId.get(sampleItemId);
        if (profile != null) {
            resultItem.setQcType(profile.getQcType());
            if (profile.getParentSampleItemId() != null) {
                resultItem.setParentSampleItemId(String.valueOf(profile.getParentSampleItemId()));
            }
        }
        if (result != null && result.getQcEvaluation() != null) {
            resultItem.setQcStatus(result.getQcEvaluation().name());
            resultItem.setQcDetail(result.getQcEvaluationDetail());
        }
    }

    /**
     * The status a component row of a multi-component analysis shows. The parts are
     * entered and validated one by one while the analysis stays in technical
     * acceptance, so each row reports its own part: not tested while it has no
     * value, finalized once it was validated on its own, technical acceptance while
     * its value awaits validation. Any other analysis status (not started,
     * finalized, rejected, cancelled) applies to every part alike.
     *
     * @param result the part's top-level result, null when it has none
     */
    public static String componentStatusId(String analysisStatusId, Result result) {
        IStatusService statusService = SpringContext.getBean(IStatusService.class);
        if (!statusService.matches(analysisStatusId, AnalysisStatus.TechnicalAcceptance)) {
            return analysisStatusId;
        }
        if (result == null || GenericValidator.isBlankOrNull(result.getValue())) {
            return statusService.getStatusID(AnalysisStatus.NotStarted);
        }
        if (result.getValidatedDate() != null) {
            return statusService.getStatusID(AnalysisStatus.Finalized);
        }
        return analysisStatusId;
    }

    /**
     * The component an existing result belongs to: via its test_result row's
     * component_id, defaulting to the primary component (NULL component_id rows are
     * legacy rows owned by the primary).
     */
    private TestResultComponent resolveComponent(Result result, List<TestResultComponent> components) {
        String componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
        if (componentId != null) {
            for (TestResultComponent component : components) {
                if (componentId.equals(component.getId())) {
                    return component;
                }
            }
        }
        for (TestResultComponent component : components) {
            if (component.getIsPrimary()) {
                return component;
            }
        }
        return components.get(0);
    }

    /** The component's own unit of measure (blank when it has none). */
    private String componentUomName(TestResultComponent component) {
        if (component.getUomId() == null) {
            return "";
        }
        org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure uom = unitOfMeasureService
                .getUnitOfMeasureById(component.getUomId());
        return uom == null || uom.getUnitOfMeasureName() == null ? "" : uom.getUnitOfMeasureName();
    }

    private String getInitialSampleConditionString(SampleItem sampleItem) {
        if (useInitialSampleCondition) {
            List<ObservationHistory> observationList = observationHistoryService
                    .getObservationHistoriesBySampleItemId(sampleItem.getId());
            StringBuilder conditions = new StringBuilder();

            for (ObservationHistory observation : observationList) {
                if (ValueType.DICTIONARY.getCode().equals(observation.getValueType())) {
                    Dictionary dictionary = dictionaryService.getDictionaryById(observation.getValue());
                    if (dictionary != null) {
                        conditions.append(dictionary.getLocalizedName());
                        conditions.append(", ");
                    }
                } else if (ValueType.LITERAL.getCode().equals(observation.getValueType())) {
                    conditions.append(observation.getValue());
                    conditions.append(", ");
                } else if (ValueType.KEY.getCode().equals(observation.getValueType())) {
                    Localization localization = localizationService.get(observation.getValue());
                    conditions.append(localization.getLocalizedValue());
                    conditions.append(", ");
                }
            }

            if (conditions.length() > 2) {
                return conditions.substring(0, conditions.length() - 2);
            }
        }

        return null;
    }

    private ResultInventory getInventoryForResult(Result result) throws LIMSRuntimeException {
        List<ResultInventory> inventoryList = resultInventoryService.getResultInventorysByResult(result);

        return inventoryList.size() > 0 ? inventoryList.get(0) : null;
    }

    private List<TestResultItem> getGroupedTestsForSamples() {

        List<TestResultItem> testList = new ArrayList<>();

        TestResultItem[] tests = getSortedTestsFromSamples();

        String currentAccessionNumber = "";

        for (TestResultItem testItem : tests) {
            if (!currentAccessionNumber.equals(testItem.getAccessionNumber())) {

                TestResultItem separatorItem = new TestResultItem();
                separatorItem.setIsGroupSeparator(true);
                separatorItem.setAccessionNumber(testItem.getAccessionNumber());
                separatorItem.setReceivedDate(testItem.getReceivedDate());
                testList.add(separatorItem);

                currentAccessionNumber = testItem.getAccessionNumber();
                reflexGroup++;
            }

            testList.add(testItem);
        }

        return testList;
    }

    private TestResultItem[] getSortedTestsFromSamples() {

        List<TestResultItem> testList = new ArrayList<>();

        for (Sample sample : samples) {
            currSample = sample;
            List<SampleItem> sampleItems = getSampleItemsForSample(sample);

            for (SampleItem item : sampleItems) {
                List<Analysis> analysisList = getAnalysisForSampleItem(item);

                for (Analysis analysis : analysisList) {

                    List<TestResultItem> selectedItemList = getTestResultItemFromAnalysis(analysis,
                            analysisAnchorService.resolveAnchor(analysis), NO_PATIENT_NAME, NO_PATIENT_INFO, "");

                    for (TestResultItem selectedItem : selectedItemList) {
                        testList.add(selectedItem);
                    }
                }
            }
        }

        reverseSortByAccessionAndSequence(testList);
        setSampleGroupingNumbers(testList);
        addUserSelectionReflexes(testList);

        TestResultItem[] testArray = new TestResultItem[testList.size()];
        testList.toArray(testArray);

        return testArray;
    }

    private void addUserSelectionReflexes(List<TestResultItem> testList) {
        TestReflexUtil reflexUtil = new TestReflexUtil();

        Map<String, TestResultItem> groupedSibReflexMapping = new HashMap<>();

        for (TestResultItem resultItem : testList) {
            // N.B. showSampleDetails should be renamed. It means that it is the first
            // result for that group of accession numbers
            if (resultItem.isShowSampleDetails()) {
                groupedSibReflexMapping = new HashMap<>();
                reflexGroup++;
            }

            if (resultItem.isReflexGroup()) {
                resultItem.setReflexParentGroup(reflexGroup);
            }

            List<TestReflex> reflexList = reflexUtil.getPossibleUserChoiceTestReflexsForTest(resultItem.getTestId());
            resultItem.setUserChoiceReflex(reflexList.size() > 0);

            boolean possibleSibs = !groupedSibReflexMapping.isEmpty();

            for (TestReflex testReflex : reflexList) {
                if (!GenericValidator.isBlankOrNull(testReflex.getSiblingReflexId())) {
                    if (possibleSibs) {
                        TestResultItem sibTestResultItem = groupedSibReflexMapping.get(testReflex.getSiblingReflexId());
                        if (sibTestResultItem != null) {
                            Random r = new Random();
                            String key1 = Long.toString(Math.abs(r.nextLong()), 36);
                            String key2 = Long.toString(Math.abs(r.nextLong()), 36);

                            sibTestResultItem.setThisReflexKey(key1);
                            sibTestResultItem.setSiblingReflexKey(key2);

                            resultItem.setThisReflexKey(key2);
                            resultItem.setSiblingReflexKey(key1);

                            break;
                        }
                    }
                    groupedSibReflexMapping.put(testReflex.getId(), resultItem);
                }
            }
        }
    }

    private List<SampleItem> getSampleItemsForSample(Sample sample) {
        return sampleItemService.getSampleItemsBySampleId(sample.getId());
    }

    private List<Analysis> getAnalysisForSampleItem(SampleItem item) {
        return analysisService.getAnalysesBySampleItemsExcludingByStatusIds(item, excludedAnalysisStatus);
    }

    private TestResultItem createTestResultItem(Analysis analysis, SampleItem displaySampleItem,
            ResultInventory testKit, String notes, String sequenceNumber, Result result, String accessionNumber,
            String patientName, String patientInfo, String techSignature, String techSignatureId,
            String initialSampleConditions, String sampleType, TestResultComponent component,
            Map<String, String> primaryByTest) {

        TestService testService = SpringContext.getBean(TestService.class);
        Test test = analysisService.getTest(analysis);

        // Guard against null test - this can happen if analysis has null test_id or
        // test relationship isn't loaded
        if (test == null) {
            LogEvent.logError(this.getClass().getSimpleName(), "createTestResultItem",
                    "Analysis " + analysis.getId() + " has null test. Cannot create TestResultItem.");
            // Return a minimal TestResultItem with error indication
            TestResultItem errorItem = new TestResultItem();
            errorItem.setAccessionNumber(accessionNumber);
            errorItem.setAnalysisId(analysis.getId());
            errorItem.setSequenceNumber(sequenceNumber);
            errorItem.setTestName("ERROR: Test not found for analysis");
            return errorItem;
        }

        // Multi-component rows take their reference range from their own component's
        // limits (chosen for the patient's age/gender); other rows use the test-level
        // limits. Either way the selection is patient-conditional (OGC-1127/OGC-949).
        ResultLimitService resultLimitService = SpringContext.getBean(ResultLimitService.class);
        ResultLimitSelection rangeSelection = resultLimitService.selectResultLimitForResult(analysis, result,
                currentPatient, component == null ? null : component.getId());
        ResultLimit resultLimit = rangeSelection.getResultLimit();

        String receivedDate = currSample == null ? getCurrentDate() : currSample.getReceivedDateForDisplay();
        String testMethodName = testService.getTestMethodName(test);
        List<TestResult> testResults = testService.getPossibleTestResults(test);
        // Multi-component rows see only their component's test_result rows so the
        // widget type, dictionary options and reporting decimal places are per
        // component
        // (NULL component_id rows are legacy rows owned by the primary).
        if (component != null) {
            List<TestResult> componentRows = new ArrayList<>();
            for (TestResult testResult : testResults) {
                if (component.getId().equals(testResult.getComponentId())
                        || (component.getIsPrimary() && testResult.getComponentId() == null)) {
                    componentRows.add(testResult);
                }
            }
            testResults = componentRows;
        }

        String testKitId = null;
        String testKitInventoryId = null;
        Result testKitResult = new Result();
        boolean testKitInactive = false;

        if (testKit != null) {
            testKitId = testKit.getId();
            testKitInventoryId = testKit.getInventoryLocationId();
            testKitResult.setId(testKit.getResultId());
            resultService.getData(testKitResult);
            // TODO: Re-enable after new inventory frontend integration
            // testKitInactive = kitNotInActiveKitList(testKitInventoryId);
        }

        String displayTestName = analysisService.getTestDisplayName(analysis);

        boolean isConclusion = false;
        boolean isCD4Conclusion = false;

        if (result != null && result.getAnalyte() != null) {
            isConclusion = result.getAnalyte().getId().equals(ANALYTE_CONCLUSION_ID);
            isCD4Conclusion = result.getAnalyte().getId().equals(ANALYTE_CD4_CNT_CONCLUSION_ID);

            if (isConclusion) {
                displayTestName = MessageUtil.getMessage("result.conclusion");
            } else if (isCD4Conclusion) {
                displayTestName = MessageUtil.getMessage("result.conclusion.cd4");
            }
        }

        if (component != null && !isConclusion && !isCD4Conclusion
                && !GenericValidator.isBlankOrNull(component.getLocalizedLabel())) {
            displayTestName += " — " + component.getLocalizedLabel();
        }

        String referralId = null;
        String referralReasonId = null;
        boolean referralCanceled = false;
        if (supportReferrals) {
            Referral referral = referralService.getReferralByAnalysisId(analysis.getId());
            if (referral != null) {
                referralCanceled = referral.isCanceled();
                referralId = referral.getId();
                if (!referral.isCanceled()) {
                    referralReasonId = referral.getReferralReasonId();
                }
            }
        }

        String uom = testService.getUOM(test, isCD4Conclusion);
        if (component != null) {
            uom = componentUomName(component);
        }

        String testDate;
        Timestamp completedTs = analysis.getCompletedDate();
        if (completedTs != null) {
            testDate = analysisService.getCompletedDateForDisplay(analysis) + " "
                    + DateUtil.formatTimeAsText(new java.util.Date(completedTs.getTime()));
        } else {
            testDate = DateUtil.getCurrentDateAsText() + " " + DateUtil.getCurrentTimeAsText();
        }
        ResultDisplayType resultDisplayType = testService.getDisplayTypeForTestMethod(test);
        if (resultDisplayType != ResultDisplayType.TEXT) {
            inventoryNeeded = true;
        }
        ResultFile file = analysis.getResultFile();

        TestResultItem.ResultFileForm form = new TestResultItem.ResultFileForm();
        if (file != null) {
            form.setFileName(file.getFileName());
            form.setFileType(file.getFileType());
            form.setContent(file.getContent());
            form.setUploadedAt(file.getUploadedAt());
            form.setLastupdated(file.getLastupdated());
        }

        TestResultItem testItem = new TestResultItem();

        testItem.setAccessionNumber(accessionNumber);
        testItem.setAnalysisId(analysis.getId());
        // OGC-1020 (FR-O2): version token the unified Results page round-trips
        // on save so a stale editor is rejected instead of overwriting
        if (analysis.getLastupdated() != null) {
            testItem.setAnalysisLastupdated(String.valueOf(analysis.getLastupdated().getTime()));
        }
        // Set SampleItem ID for storage location lookup. For pool-anchored
        // analyses (no direct sampleItem), use the resolved representative member
        // so the row still has a usable storage lookup target.
        SampleItem itemForDisplay = displaySampleItem != null ? displaySampleItem : analysis.getSampleItem();
        if (itemForDisplay != null && itemForDisplay.getId() != null) {
            testItem.setSampleItemId(itemForDisplay.getId());
        }
        testItem.setSampleItemExternalId(itemForDisplay != null ? itemForDisplay.getExternalId() : null);
        testItem.setSequenceNumber(sequenceNumber);
        testItem.setReceivedDate(receivedDate);
        testItem.setTestName(displayTestName);
        testItem.setTestId(test.getId());
        if (component != null) {
            testItem.setTestResultComponentId(component.getId());
        }
        setResultLimitDependencies(resultLimit, testItem, testResults, analysis);
        testItem.setRangeNotAppliedReason(
                rangeSelection.isRangeNotApplied() ? rangeSelection.getReason().getMessageKey() : null);
        testItem.setPatientName(patientName);
        testItem.setPatientInfo(patientInfo);
        testItem.setReportable(testService.isReportable(test));
        testItem.setUnitsOfMeasure(uom);
        testItem.setTestDate(testDate);
        SampleItem resolvedItem = displaySampleItem != null ? displaySampleItem : analysis.getSampleItem();
        if (resolvedItem != null) {
            Timestamp holdingStart = resolvedItem.getCollectionDate() != null ? resolvedItem.getCollectionDate()
                    : resolvedItem.getReceivedDate();
            if (holdingStart != null) {
                testItem.setCollectionDate(DateUtil.convertTimestampToStringDate(holdingStart) + " "
                        + DateUtil.convertTimestampToStringTime(holdingStart));
            }
        }
        testItem.setTimeHolding(test.getTimeHolding());
        testItem.setResultDisplayType(resultDisplayType);
        testItem.setAnalysisMethod(analysisService.getAnalysisType(analysis));
        testItem.setTestMethod(analysisService.getMethodId(analysis));
        testItem.setAnalyzerId(analysis.getAnalyzerId());
        testItem.setInstrumentRequired(testQcPolicyService.policyOf(test.getId()).isInstrumentRequired());
        testItem.setResult(result);
        // Persisted-result id: the saved-state signal the frontend gates
        // post-save actions on (e.g. OGC-714 critical-callback logging).
        if (result != null && result.getId() != null) {
            testItem.setResultId(result.getId());
        }
        List<Result> componentResults = component == null ? null
                : resultService.getResultsByAnalysis(analysis).stream()
                        .filter(r -> component.getId().equals(ruleResultScope.componentIdOf(r, primaryByTest)))
                        .collect(Collectors.toList());
        testItem.setResultValue(componentResults != null && result != null
                && TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(result.getResultType())
                        ? selectionNames(componentResults)
                        : getFormattedResultValue(result));
        testItem.setRawResultValue(result == null ? "" : StringUtil.blankIfNull(result.getEnteredValue()));
        testItem.setMultiSelectResultValues(
                componentResults == null ? analysisService.getJSONMultiSelectResults(analysis)
                        : ResultServiceImpl.getJSONStringForMultiSelect(componentResults));
        testItem.setAnalysisStatusId(component == null ? analysisService.getStatusId(analysis)
                : componentStatusId(analysisService.getStatusId(analysis), result));
        // Display type selection:
        // - For existing results with a stored non-blank value whose type differs
        // from the test's configured type, prefer the STORED type for display.
        // Otherwise the cell renders the wrong widget (e.g. a <Select> when the
        // stored value is a raw number) and the value becomes invisible.
        // - This happens when an analyzer sends a result that doesn't match the
        // test's configured expectation — analyzers don't always know the
        // downstream display contract. Dropping the value is worse than
        // showing it as text, and a warning is logged to surface the mismatch
        // for eventual test-configuration cleanup.
        // - For new rows (no stored result) we must use the test's configured
        // type, because that's the only signal available for widget choice.
        String configuredType = component != null && !GenericValidator.isBlankOrNull(component.getResultType())
                ? component.getResultType()
                : testService.getResultType(test);
        if (result != null && !GenericValidator.isBlankOrNull(result.getResultType())
                && !GenericValidator.isBlankOrNull(result.getValue())
                && !result.getResultType().equals(configuredType)) {
            LogEvent.logWarn(getClass().getSimpleName(), "createTestResultItem",
                    "Result type mismatch for test " + test.getId() + " (" + test.getDescription() + "): configured="
                            + configuredType + " stored=" + result.getResultType() + " — preferring stored type so the"
                            + " value remains visible to the user");
            testItem.setResultType(result.getResultType());
        } else {
            testItem.setResultType(configuredType);
        }
        setDictionaryResults(testItem, isConclusion, result, testResults);

        // OGC-1022 (R3, FR-L1): computed here, after the value and result type are
        // both on the item — setResultLimitDependencies runs before the value is
        // set, so its valid/normal booleans can't see the saved value
        testItem.setValid(getIsValid(testItem.getRawResultValue(), resultLimit));
        testItem.setNormal(getIsNormal(testItem.getRawResultValue(), resultLimit));
        if (analysis != null && NUMERIC_RESULT_TYPE.equals(testItem.getResultType())) {
            testItem.setComplianceStatuses(SpringContext.getBean(ResultLimitService.class)
                    .getComplianceResultsForAnalysis(analysis, testItem.getRawResultValue()));
        }
        testItem.setResultFlag(computeResultFlag(testItem.getRawResultValue(), testItem.getResultType(), resultLimit));
        testItem.setCriticalRange(CriticalRangeFormat.display(resultLimit, testItem.getResultType()));

        testItem.setTechnician(techSignature);
        testItem.setTechnicianSignatureId(techSignatureId);
        testItem.setTestKitId(testKitId);
        testItem.setTestKitInventoryId(testKitInventoryId);
        testItem.setTestKitInactive(testKitInactive);
        testItem.setReadOnly(isReadOnly(isConclusion, isCD4Conclusion) && result != null && result.getId() != null);
        testItem.setReferralId(referralId);
        testItem.setReferredOut(!GenericValidator.isBlankOrNull(referralId) && !referralCanceled);
        testItem.setShadowReferredOut(testItem.isReferredOut());
        testItem.setReferralReasonId(referralReasonId);
        testItem.setReferralCanceled(referralCanceled);
        testItem.setInitialSampleCondition(initialSampleConditions);
        testItem.setSampleType(sampleType);
        testItem.setTestSortOrder(testService.getSortOrder(test));
        testItem.setFailedValidation(statusRules.hasFailedValidation(analysisService.getStatusId(analysis)));
        if (useCurrentUserAsTechDefault && GenericValidator.isBlankOrNull(testItem.getTechnician())) {
            testItem.setTechnician(currentUserName);
        }
        testItem.setReflexGroup(analysisService.getTriggeredReflex(analysis));
        testItem.setChildReflex(
                analysisService.getTriggeredReflex(analysis) && analysisService.resultIsConclusion(result, analysis));
        testItem.setPastNotes(notes);
        testItem.setAnalysisNotes(buildAnalysisNotes(analysis));
        testItem.setResultFile(form);
        testItem.setNonconforming(
                analysisService.isParentNonConforming(analysis) || SpringContext.getBean(IStatusService.class)
                        .matches(analysisService.getStatusId(analysis), AnalysisStatus.TechnicalRejected));
        if (FormFields.getInstance().useField(Field.QaEventsBySection)) {
            testItem.setNonconforming(testItem.isNonconforming() || getQaEventByTestSection(analysis));
        }

        // EQA indicator: look up the SampleEQA record for this sample. Pool-anchored
        // analyses resolve their Sample via vector_pool, so go through the helper.
        Sample eqaSample = analysisAnchorService.resolveSample(analysis);
        try {
            if (eqaSample != null) {
                Long sampleId = Long.parseLong(eqaSample.getId());
                SampleEQA sampleEQA = sampleEQAService.findBySampleId(sampleId).orElse(null);
                if (sampleEQA != null && Boolean.TRUE.equals(sampleEQA.getIsEqaSample())) {
                    testItem.setEqaSample(true);
                    if (sampleEQA.getEqaPriority() != null) {
                        testItem.setEqaPriority(sampleEQA.getEqaPriority().name());
                    }
                }
                // Only schemes that opted in show the Analyst column,
                // and the scheme id is what its picker reads its eligible list from.
                sampleEQAService.findPerAnalystSchemeId(sampleId).ifPresent(schemeId -> {
                    testItem.setEqaPerAnalyst(true);
                    testItem.setEqaSchemeId(String.valueOf(schemeId));
                    eqaParticipantResultService.findAssignedAnalystId(Long.valueOf(analysis.getId()))
                            .ifPresent(analystId -> testItem.setEqaAnalystId(String.valueOf(analystId)));
                });
            }
        } catch (RuntimeException e) {
            String sampleIdStr = eqaSample != null ? eqaSample.getId() : "null";
            LogEvent.logError(
                    "Error looking up EQA status for analysis " + analysis.getId() + ", sample " + sampleIdStr, e);
        }

        Result quantifiedResult = analysisService.getQuantifiedResult(analysis);
        if (quantifiedResult != null) {
            testItem.setQualifiedResultId(quantifiedResult.getId());
            testItem.setQualifiedResultValue(quantifiedResult.getValue());
            testItem.setHasQualifiedResult(true);
        }

        if (!testResults.isEmpty() && NUMERIC_RESULT_TYPE.equals(testResults.get(0).getTestResultType())
                && !GenericValidator.isBlankOrNull(testResults.get(0).getReportingDecimalPlaces())) {
            testItem.setReportingDecimalPlaces(Integer.parseInt(testResults.get(0).getReportingDecimalPlaces()));
        }

        if (test.getDefaultTestResult() != null) {
            testItem.setDefaultResultValue(test.getDefaultTestResult().getValue());
        }
        if (result != null) {
            if (result.getExpandedUncertainty() != null) {
                testItem.setExpandedUncertainty(result.getExpandedUncertainty().stripTrailingZeros().toPlainString());
            }
            if (result.getCoverageFactor() != null) {
                testItem.setCoverageFactor(result.getCoverageFactor().stripTrailingZeros().toPlainString());
            }
        }
        return testItem;
    }

    private boolean isReadOnly(boolean isConclusion, boolean isCD4Conclusion) {
        return isConclusion || isCD4Conclusion || isLockCurrentResults();
    }

    private void setResultLimitDependencies(ResultLimit resultLimit, TestResultItem testItem,
            List<TestResult> testResults, Analysis analysis) {
        if (resultLimit != null) {
            testItem.setResultLimitId(resultLimit.getId());
            testItem.setLowerNormalRange(
                    resultLimit.getLowNormal() == Double.NEGATIVE_INFINITY ? 0 : resultLimit.getLowNormal());
            testItem.setUpperNormalRange(
                    resultLimit.getHighNormal() == Double.POSITIVE_INFINITY ? 0 : resultLimit.getHighNormal());
            testItem.setLowerAbnormalRange(
                    resultLimit.getLowValid() == Double.NEGATIVE_INFINITY ? 0 : resultLimit.getLowValid());
            testItem.setUpperAbnormalRange(
                    resultLimit.getHighValid() == Double.POSITIVE_INFINITY ? 0 : resultLimit.getHighValid());
            testItem.setLowerCritical(ValidationSignals.authoredBound(resultLimit.getLowCritical()));
            testItem.setHigherCritical(ValidationSignals.authoredBound(resultLimit.getHighCritical()));

            testItem.setValid(getIsValid(testItem.getRawResultValue(), resultLimit));
            testItem.setNormal(getIsNormal(testItem.getRawResultValue(), resultLimit));
            testItem.setNormalRange(SpringContext.getBean(ResultLimitService.class).getDisplayReferenceRange(
                    resultLimit, testResults.isEmpty() ? null : testResults.get(0).getReportingDecimalPlaces(), " - "));
        }

    }

    private void setDictionaryResults(TestResultItem testItem, boolean isConclusion, Result result,
            List<TestResult> testResults) {
        if (isConclusion) {
            testItem.setDictionaryResults(getAnyDictionaryValues(result));
        } else {
            setDictionaryResults(testItem, testResults, result);
        }
    }

    private void setDictionaryResults(TestResultItem testItem, List<TestResult> testResults, Result result) {

        List<IdValuePair> values = null;
        Dictionary dictionary;

        if (testResults != null && !testResults.isEmpty()
                && TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(testResults.get(0).getTestResultType())) {
            values = new ArrayList<>();

            Collections.sort(testResults, new Comparator<TestResult>() {
                @Override
                public int compare(TestResult o1, TestResult o2) {
                    if (GenericValidator.isBlankOrNull(o1.getSortOrder())
                            || GenericValidator.isBlankOrNull(o2.getSortOrder())) {
                        return 1;
                    }

                    return Integer.parseInt(o1.getSortOrder()) - Integer.parseInt(o2.getSortOrder());
                }
            });

            String qualifiedDictionaryIds = "";
            for (TestResult testResult : testResults) {
                if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(testResult.getTestResultType())) {
                    dictionary = new Dictionary();
                    dictionary.setId(testResult.getValue());
                    dictionaryService.getData(dictionary);
                    String displayValue = dictionary.getLocalizedName();

                    if ("unknown".equals(displayValue)) {
                        displayValue = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation())
                                ? dictionary.getDictEntry()
                                : dictionary.getLocalAbbreviation();
                    }
                    values.add(new IdValuePair(testResult.getValue(), displayValue));
                    if (testResult.getIsQuantifiable()) {
                        if (!GenericValidator.isBlankOrNull(qualifiedDictionaryIds)) {
                            qualifiedDictionaryIds += ",";
                        }
                        qualifiedDictionaryIds += testResult.getValue();
                        setQualifiedValues(testItem, result);
                    }
                }
            }

            if (!GenericValidator.isBlankOrNull(qualifiedDictionaryIds)) {
                testItem.setQualifiedDictionaryId("[" + qualifiedDictionaryIds + "]");
            }
        }
        if (!GenericValidator.isBlankOrNull(testItem.getQualifiedResultValue())) {
            testItem.setHasQualifiedResult(true);
        }

        testItem.setDictionaryResults(StoredDictionaryResult.withStoredValue(values, result, dictionaryService));
    }

    private void setQualifiedValues(TestResultItem testItem, Result result) {
        if (result != null) {
            List<Result> results = resultService.getChildResults(result.getId());
            if (!results.isEmpty()) {
                Result childResult = results.get(0);
                testItem.setQualifiedResultId(childResult.getId());
                testItem.setQualifiedResultValue(childResult.getValue());
            }
        }
    }

    private String getFormattedResultValue(Result result) {
        ResultService resultResultService = SpringContext.getBean(ResultService.class);
        return result != null ? resultResultService.formatResultForDisplay(result, false) : "";
    }

    private String selectionNames(List<Result> results) {
        return results.stream()
                .filter(r -> TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(r.getResultType())
                        && !GenericValidator.isBlankOrNull(r.getValue()))
                .map(r -> dictionaryService.getDataForId(r.getValue()).getDictEntry()).collect(Collectors.joining(","));
    }

    private List<IdValuePair> getAnyDictionaryValues(Result result) {
        List<IdValuePair> values = null;

        if (result != null && TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())) {
            values = new ArrayList<>();

            Dictionary dictionaryValue = new Dictionary();
            dictionaryValue.setId(result.getValue());
            dictionaryService.getData(dictionaryValue);

            List<Dictionary> dictionaryList = dictionaryService
                    .getDictionaryEntriesByCategoryId(dictionaryValue.getDictionaryCategory().getId());

            for (Dictionary dictionary : dictionaryList) {
                String displayValue = dictionary.getLocalizedName();

                if ("unknown".equals(displayValue)) {
                    displayValue = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation())
                            ? dictionary.getDictEntry()
                            : dictionary.getLocalAbbreviation();
                }
                values.add(new IdValuePair(dictionary.getId(), displayValue));
            }
        }

        return values;
    }

    private boolean getIsValid(String resultValue, ResultLimit resultLimit) {
        boolean valid = true;

        if (!GenericValidator.isBlankOrNull(resultValue) && resultLimit != null) {
            try {
                // the row carries the value as written, so read the number it denotes
                double value = Double.valueOf(StringUtil.normalizeScientificNotation(resultValue));

                valid = value >= resultLimit.getLowValid() && value <= resultLimit.getHighValid();

            } catch (NumberFormatException e) {
                LogEvent.logInfo(this.getClass().getSimpleName(), "getIsValid", e.getMessage());
                // no-op
            }
        }
        return valid;
    }

    /**
     * OGC-1022 (R3, FR-L1) — one flag per numeric value, judged against the
     * patient-conditional limit: INVALID outside the valid range, CRITICAL outside
     * an authored critical bound, ABNORMAL outside the reference range, NORMAL
     * inside it. {@code Double.POSITIVE_INFINITY} is the editor's "not authored"
     * sentinel for both critical bounds (see TestCatalogEditorRestController), so
     * an unset bound never fires.
     */
    private String computeResultFlag(String resultValue, String resultType, ResultLimit limit) {
        return ValidationSignals.resultFlag(limit, resultType, resultValue);
    }

    private boolean getIsNormal(String resultValue, ResultLimit resultLimit) {
        boolean normal = true;

        if (!GenericValidator.isBlankOrNull(resultValue) && resultLimit != null) {
            try {
                // the row carries the value as written, so read the number it denotes
                double value = Double.valueOf(StringUtil.normalizeScientificNotation(resultValue));

                normal = value >= resultLimit.getLowNormal() && value <= resultLimit.getHighNormal();
            } catch (NumberFormatException e) {
                LogEvent.logInfo(this.getClass().getSimpleName(), "getIsNormal", e.getMessage());
                // no-op
            }
        }

        return normal;
    }

    // TODO: Re-enable after new inventory frontend integration
    // private boolean kitNotInActiveKitList(String testKitId) {
    // List<InventoryKitItem> activeKits = getActiveKits();
    //
    // for (InventoryKitItem kit : activeKits) {
    // // The locationID is the reference held in the DB
    // if (testKitId.equals(kit.getInventoryLocationId())) {
    // return false;
    // }
    // }
    //
    // return true;
    // }

    private String getCurrentDate() {
        if (GenericValidator.isBlankOrNull(currentDate)) {
            currentDate = DateUtil.getCurrentDateAsText();
        }

        return currentDate;
    }

    public boolean inventoryNeeded() {
        return inventoryNeeded;
    }

    public void addExcludedAnalysisStatus(AnalysisStatus status) {
        excludedAnalysisStatus.add(SpringContext.getBean(IStatusService.class).getStatusID(status));
    }

    public void addIncludedSampleStatus(OrderStatus status) {
        sampleStatusList.add(SpringContext.getBean(IStatusService.class).getStatusID(status));
    }

    public void addIncludedAnalysisStatus(AnalysisStatus status) {
        analysisStatusList.add(SpringContext.getBean(IStatusService.class).getStatusID(status));
    }

    // TODO: Re-enable after new inventory frontend integration
    // TODO: Re-enable after new inventory frontend integration
    // // private List<InventoryKitItem> getActiveKits() {
    // if (activeKits == null) {
    // InventoryUtility inventoryUtil =
    // SpringContext.getBean(InventoryUtility.class);
    // activeKits = inventoryUtil.getExistingActiveInventory();
    // }
    //
    // return activeKits;
    // }

    public void setLockCurrentResults(boolean lockCurrentResults) {
        this.lockCurrentResults = lockCurrentResults;
    }

    public boolean isLockCurrentResults() {
        return lockCurrentResults;
    }

    private boolean getQaEventByTestSection(Analysis analysis) {

        Sample sample = analysisAnchorService.resolveSample(analysis);
        if (analysis.getTestSection() != null && sample != null) {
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

    public List<TestResultItem> getUnfinishedTestResultItemsByAccession(String accessionNumber) {
        LogEvent.logInfo(this.getClass().getSimpleName(), "getUnfinishedTestResultItemsByAccession",
                "Searching for unfinished tests with accessionNumber: " + accessionNumber + ", "
                        + "analysisStatusList size: " + (analysisStatusList != null ? analysisStatusList.size() : 0)
                        + ", " + "sampleStatusList size: " + (sampleStatusList != null ? sampleStatusList.size() : 0));
        List<Analysis> analysisList = analysisService.getPageAnalysisByStatusFromAccession(analysisStatusList,
                sampleStatusList, accessionNumber);
        LogEvent.logInfo(this.getClass().getSimpleName(), "getUnfinishedTestResultItemsByAccession",
                "Found " + (analysisList != null ? analysisList.size() : 0) + " analyses for accessionNumber: "
                        + accessionNumber);

        List<TestResultItem> result = getGroupedTestsForAnalysisList(analysisList, SORT_FORWARD);
        LogEvent.logInfo(this.getClass().getSimpleName(), "getUnfinishedTestResultItemsByAccession",
                "getGroupedTestsForAnalysisList returned " + (result != null ? result.size() : 0)
                        + " test result items");
        return result;
    }

    public List<TestResultItem> getUnfinishedTestResultItemsByAccession(String accessionNumber,
            String upperRangeAccessionNumber, boolean doRange, boolean finished) {
        List<Analysis> analysisList = analysisService.getPageAnalysisByStatusFromAccession(analysisStatusList,
                sampleStatusList, accessionNumber, upperRangeAccessionNumber, doRange, finished);

        return getGroupedTestsForAnalysisList(analysisList, SORT_FORWARD);
    }

    public int getTotalCountAnalysisByAccessionAndStatus(String accessionNumber) {
        return analysisService.getCountAnalysisByStatusFromAccession(analysisStatusList, sampleStatusList,
                accessionNumber);
    }

    private int countPoolMembers(Analysis analysis) {
        try {
            Integer poolId = Integer.valueOf(analysis.getVectorPoolId());
            return vectorPoolService.countMembersByPoolId(poolId);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String poolDisplayLabel(Analysis analysis) {
        if (analysis == null || analysis.getVectorPoolId() == null || analysis.getVectorPoolId().isBlank()) {
            return "";
        }
        Integer poolId;
        try {
            poolId = Integer.valueOf(analysis.getVectorPoolId());
        } catch (NumberFormatException e) {
            return "";
        }
        org.openelisglobal.vector.valueholder.VectorPool pool = vectorPoolService.get(poolId);
        if (pool == null || pool.getParentPool() == null || pool.getParentPool().getId() == null) {
            return "";
        }
        // Prefer the structured externalId set by the deconvolution service so that
        // the results page and the deconvolution worklist show the same identifier.
        if (pool.getExternalId() != null && !pool.getExternalId().isBlank() && pool.getSampleId() != null) {
            Sample sample = SpringContext.getBean(SampleService.class).get(pool.getSampleId());
            String acc = sample != null ? sample.getAccessionNumber() : null;
            if (acc != null && pool.getExternalId().startsWith(acc)) {
                return pool.getExternalId().substring(acc.length());
            }
        }
        List<org.openelisglobal.vector.valueholder.VectorPool> siblings = vectorPoolService
                .getByParentPoolId(pool.getParentPool().getId());
        for (int i = 0; i < siblings.size(); i++) {
            if (poolId.equals(siblings.get(i).getId())) {
                return "-s" + (i + 1);
            }
        }
        return "";
    }

    /**
     * OGC-1021 (R2, FR-J1) — this analysis's notes as structured items so the
     * unified panel can render each with its context (subject) and visibility
     * (noteType) tags. pastNotes remains the legacy flat string.
     */
    public List<TestResultItem.AnalysisNote> buildAnalysisNotes(Analysis analysis) {
        List<TestResultItem.AnalysisNote> items = new ArrayList<>();
        NoteService noteService = SpringContext.getBean(NoteService.class);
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

    /**
     * The note's systemUser is a lazy proxy whose session is closed by the time
     * results are assembled, so only its identifier is safe to read; the author is
     * reloaded by id and named first name first, as "Entered by" and the sign-offs
     * name a user.
     */
    private String getNoteAuthorDisplayName(Note note) {
        if (note.getSystemUser() == null || GenericValidator.isBlankOrNull(note.getSystemUser().getId())) {
            return "";
        }
        SystemUser author = SpringContext.getBean(SystemUserService.class).get(note.getSystemUser().getId());
        return author != null ? StringUtils.trimToEmpty(author.getNameForDisplay()) : "";
    }
}
