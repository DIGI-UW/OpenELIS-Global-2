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
 * <p>Copyright (C) CIRG, University of Washington, Seattle WA. All Rights Reserved. I-TECH,
 * University of Washington, Seattle WA.
 */
package org.openelisglobal.resultvalidation.util;

import jakarta.annotation.PostConstruct;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.alert.valueholder.Alert;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.analyzer.service.AnalyzerService;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.QAService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.RecordStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.history.service.HistoryService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.patient.form.PatientInfoForm;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.util.PatientUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.NceSpecimenService;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qaevent.valueholder.NceSpecimen;
import org.openelisglobal.referencetables.service.ReferenceTablesService;
import org.openelisglobal.referencetables.valueholder.ReferenceTables;
import org.openelisglobal.result.action.util.CriticalRangeFormat;
import org.openelisglobal.result.action.util.ResultsLoadUtility;
import org.openelisglobal.result.action.util.StoredDictionaryResult;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.service.ResultServiceImpl;
import org.openelisglobal.result.service.ResultSignatureService;
import org.openelisglobal.result.valueholder.QcEvaluation;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultSignature;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimit.valueholder.ResultLimitSelection;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.resultrun.form.RunQcFact;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.resultvalidation.action.util.ResultValidationItem;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.bean.QcFailureItem;
import org.openelisglobal.resultvalidation.bean.ValidationQueueFilter;
import org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.override.valueholder.SampleOrderOverride;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.statusofsample.util.StatusRules;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.openelisglobal.validationpolicy.service.AnalysisAutoReleaseService;
import org.openelisglobal.validationpolicy.valueholder.AnalysisAutoRelease;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ResultsValidationUtility {

    @Autowired
    protected DictionaryService dictionaryService;
    @Autowired
    private ResultSelfValidationPolicy selfValidationPolicy;
    @Autowired
    protected PatientService patientService;
    @Autowired
    protected TestSectionService testSectionService;
    @Autowired
    protected ResultService resultService;
    @Autowired
    protected RuleResultScope ruleResultScope;
    @Autowired
    protected TestResultService testResultService;
    @Autowired
    protected TestService testService;
    @Autowired
    protected SampleService sampleService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private ResultValidationService resultValidationService;
    @Autowired
    protected ObservationHistoryService observationHistoryService;
    @Autowired
    protected AnalyteService analyteService;
    @Autowired
    protected ObservationHistoryTypeService ohTypeService;
    @Autowired
    protected AnalysisService analysisService;
    @Autowired
    protected ResultLimitService resultLimitService;
    @Autowired
    protected org.openelisglobal.qc.dao.SampleItemQcProfileDAO sampleItemQcProfileDAO;
    @Autowired
    protected org.openelisglobal.vector.service.VectorPoolService vectorPoolService;
    @Autowired
    protected org.openelisglobal.analysis.service.AnalysisAnchorService analysisAnchorService;
    @Autowired
    protected org.openelisglobal.samplehuman.service.SampleHumanService sampleHumanService;
    @Autowired
    protected org.openelisglobal.sample.override.service.SampleOrderOverrideService sampleOrderOverrideService;
    @Autowired
    protected org.openelisglobal.testresultcomponent.service.TestResultComponentService testResultComponentService;
    @Autowired
    protected org.openelisglobal.unitofmeasure.service.UnitOfMeasureService unitOfMeasureService;

    protected String SAMPLE_STATUS_OBSERVATION_HISTORY_TYPE_ID;
    protected String CD4_COUNT_SORT_NUMBER;

    protected String ANALYTE_CD4_CT_GENERATED_ID;
    protected String CONCLUSION_ID;

    protected List<String> notValidStatus = new ArrayList<>();
    protected Map<String, String> testIdToUnits = new ConcurrentHashMap<>();
    protected String totalTestName = "";
    private static boolean depersonalize = FormFields.getInstance().useField(Field.DepersonalizedResults);

    @PostConstruct
    private void initilaizeGlobalVariables() {
        notValidStatus.add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized));
        notValidStatus.add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled));
        notValidStatus.add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.BiologistRejected));
        notValidStatus.add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted));
        notValidStatus
                .add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NonConforming_depricated));
        Analyte analyte = new Analyte();
        analyte.setAnalyteName("Conclusion");
        analyte = analyteService.getAnalyteByName(analyte, false);
        CONCLUSION_ID = analyte.getId();
        analyte = new Analyte();
        analyte.setAnalyteName("generated CD4 Count");
        analyte = analyteService.getAnalyteByName(analyte, false);
        ANALYTE_CD4_CT_GENERATED_ID = analyte == null ? "" : analyte.getId();

        Test test = testService.getTestByLocalizedName("CD4 absolute count", Locale.ENGLISH);
        if (test != null) {
            CD4_COUNT_SORT_NUMBER = test.getSortOrder();
        }

        ObservationHistoryType oht = ohTypeService.getByName("SampleRecordStatus");
        if (oht != null) {
            SAMPLE_STATUS_OBSERVATION_HISTORY_TYPE_ID = oht.getId();
        }
    }

    public List<AnalysisItem> getResultValidationList(List<String> statusList, String testSectionId,
            String accessionNumber, String date) {

        List<AnalysisItem> resultList = new ArrayList<>();

        if (!GenericValidator.isBlankOrNull(testSectionId)) {
            List<ResultValidationItem> testList = getPageUnValidatedTestResultItemsInTestSection(testSectionId,
                    statusList);
            resultList = testResultListToAnalysisItemList(testList);
            sortByAccessionNumberAndOrder(resultList);
            setGroupingNumbers(resultList);
        } else if (!GenericValidator.isBlankOrNull(accessionNumber)) {
            List<ResultValidationItem> testList = getPageUnValidatedTestResultItemsAtAccessionNumber(accessionNumber,
                    statusList);
            resultList = testResultListToAnalysisItemList(testList);
            sortByAccessionNumberAndOrder(resultList);
            setGroupingNumbers(resultList);
        } else if (!GenericValidator.isBlankOrNull(date)) {
            List<ResultValidationItem> testList = getPageUnValidatedTestResultItemsByTestDate(date, statusList);
            resultList = testResultListToAnalysisItemList(testList);
            sortByAccessionNumberAndOrder(resultList);
            setGroupingNumbers(resultList);
        }

        return resultList;
    }

    /**
     * OGC-1418: the queue for every criterion of the search at once. The most
     * selective criterion loads the candidates (lab numbers, then the Lab Unit,
     * then the patient, then the start dates) and the others filter them, so Lab
     * Unit + date range + lab number narrow one another rather than the first one
     * given winning.
     */
    public List<AnalysisItem> getResultValidationList(List<String> statusList, ValidationQueueFilter filter) {
        if (filter == null || filter.isEmpty()) {
            return new ArrayList<>();
        }
        Set<String> patientSampleIds = patientSampleIds(filter.getPatientId());
        java.sql.Date fromDate = sqlDate(filter.getFromDate());
        java.sql.Date toDate = sqlDate(filter.getToDate());
        List<Analysis> candidates = candidateAnalyses(statusList, filter, patientSampleIds, fromDate, toDate);
        List<Analysis> matching = candidates.stream()
                .filter(analysis -> matches(analysis, filter, patientSampleIds, fromDate, toDate))
                .collect(Collectors.toList());
        List<ResultValidationItem> testList = getGroupedTestsForAnalysisList(excludeQcAnalyses(matching),
                !StatusRules.useRecordStatusForValidation());
        List<AnalysisItem> resultList = testResultListToAnalysisItemList(testList);
        sortByAccessionNumberAndOrder(resultList);
        setGroupingNumbers(resultList);
        return resultList;
    }

    private List<Analysis> candidateAnalyses(List<String> statusList, ValidationQueueFilter filter,
            Set<String> patientSampleIds, java.sql.Date fromDate, java.sql.Date toDate) {
        if (!GenericValidator.isBlankOrNull(filter.getLabNumberFrom())) {
            return analysisService.getPageAnalysisAtAccessionNumberAndStatusExcludingQc(filter.getLabNumberFrom(),
                    statusList, false);
        }
        if (!GenericValidator.isBlankOrNull(filter.getTestSectionId())) {
            return analysisService.getPageAnalysisByTestSectionAndStatusExcludingQc(filter.getTestSectionId(),
                    statusList, false);
        }
        if (patientSampleIds != null) {
            Set<String> statuses = new HashSet<>(statusList);
            List<Analysis> analyses = new ArrayList<>();
            for (String sampleId : patientSampleIds) {
                analyses.addAll(analysisService.getAnalysesBySampleIdAndStatusId(sampleId, statuses));
            }
            return analyses;
        }
        java.sql.Date low = fromDate != null ? fromDate : java.sql.Date.valueOf("1900-01-01");
        java.sql.Date high = java.sql.Date
                .valueOf((toDate != null ? toDate.toLocalDate() : java.time.LocalDate.now()).plusDays(1));
        List<Analysis> analyses = new ArrayList<>();
        for (String statusId : statusList) {
            analyses.addAll(analysisService.getAnalysisStartedOnRangeByStatusId(low, high, statusId));
        }
        return analyses;
    }

    private boolean matches(Analysis analysis, ValidationQueueFilter filter, Set<String> patientSampleIds,
            java.sql.Date fromDate, java.sql.Date toDate) {
        if (!GenericValidator.isBlankOrNull(filter.getTestSectionId()) && (analysis.getTestSection() == null
                || !filter.getTestSectionId().equals(analysis.getTestSection().getId()))) {
            return false;
        }
        if (fromDate != null || toDate != null) {
            if (analysis.getStartedDate() == null) {
                return false;
            }
            java.time.LocalDate started = analysis.getStartedDate().toLocalDateTime().toLocalDate();
            if ((fromDate != null && started.isBefore(fromDate.toLocalDate()))
                    || (toDate != null && started.isAfter(toDate.toLocalDate()))) {
                return false;
            }
        }
        Sample sample = analysisAnchorService.resolveSample(analysis);
        if (patientSampleIds != null && (sample == null || !patientSampleIds.contains(sample.getId()))) {
            return false;
        }
        return filter.matchesLabNumber(sample == null ? null : sample.getAccessionNumber());
    }

    /** The patient's samples, or null when the search names no patient. */
    private Set<String> patientSampleIds(String patientId) {
        if (GenericValidator.isBlankOrNull(patientId)) {
            return null;
        }
        return sampleHumanService.getSamplesForPatient(patientId).stream().map(Sample::getId)
                .collect(Collectors.toSet());
    }

    private static java.sql.Date sqlDate(String date) {
        return GenericValidator.isBlankOrNull(date) ? null : DateUtil.convertStringDateToSqlDate(date);
    }

    public int getCountResultValidationList(List<String> statusList, String testSectionId) {

        // List<AnalysisItem> resultList = new ArrayList<>();
        int count = 0;
        if (!GenericValidator.isBlankOrNull(testSectionId)) {
            count = getCountUnValidatedTestResultItemsInTestSection(testSectionId, statusList);
            // resultList = testResultListToAnalysisItemList(testList);
            // sortByAccessionNumberAndOrder(resultList);
            // setGroupingNumbers(resultList);
        }

        return count;
    }

    @SuppressWarnings("unchecked")
    public final List<ResultValidationItem> getPageUnValidatedTestResultItemsInTestSection(String sectionId,
            List<String> statusList) {

        // QC samples are evaluated automatically by the QC engine and don't require a
        // validator sign-off, so they're hidden from the validation workbench. Failed
        // QC is surfaced separately on the validation screen via the QC acknowledgment
        // banner.
        List<Analysis> analysisList = analysisService.getPageAnalysisByTestSectionAndStatusExcludingQc(sectionId,
                statusList, false);
        return getGroupedTestsForAnalysisList(analysisList, !StatusRules.useRecordStatusForValidation());
    }

    @SuppressWarnings("unchecked")
    public final List<ResultValidationItem> getPageUnValidatedTestResultItemsAtAccessionNumber(String accessionNumber,
            List<String> statusList) {

        // The DAO query uses LEFT JOIN + EXISTS so it returns both sampleItem-anchored
        // (member-level) and vectorPoolId-anchored (pool-level) analyses in one call.
        List<Analysis> analysisList = analysisService
                .getPageAnalysisAtAccessionNumberAndStatusExcludingQc(accessionNumber, statusList, false);
        return getGroupedTestsForAnalysisList(analysisList, !StatusRules.useRecordStatusForValidation());
    }

    @SuppressWarnings("unchecked")
    public final List<ResultValidationItem> getPageUnValidatedTestResultItemsByTestDate(String date,
            List<String> statusList) {

        List<Analysis> analysisList = analysisService.getAnalysisStartedOn(DateUtil.convertStringDateToSqlDate(date))
                .stream().filter(analysis -> statusList.contains(analysis.getStatusId())).collect(Collectors.toList());
        return getGroupedTestsForAnalysisList(excludeQcAnalyses(analysisList),
                !StatusRules.useRecordStatusForValidation());
    }

    /**
     * Drops any analysis whose sample item has a QC profile (BLANK / DUPLICATE /
     * CONTROL). QC outcomes are evaluated automatically by the QC engine and
     * surfaced via the validation-screen acknowledgment banner — they don't need an
     * individual sign-off.
     */
    private List<Analysis> excludeQcAnalyses(List<Analysis> analyses) {
        if (analyses == null || analyses.isEmpty()) {
            return analyses;
        }
        java.util.Set<Integer> sampleItemIds = new java.util.HashSet<>();
        for (Analysis a : analyses) {
            if (a.getSampleItem() != null && a.getSampleItem().getId() != null) {
                try {
                    sampleItemIds.add(Integer.valueOf(a.getSampleItem().getId()));
                } catch (NumberFormatException ignored) {
                    // SampleItem.id should always be numeric; skip rather than fail.
                }
            }
        }
        if (sampleItemIds.isEmpty()) {
            return analyses;
        }
        java.util.Set<Integer> qcSampleItemIds = new java.util.HashSet<>();
        for (org.openelisglobal.qc.valueholder.SampleItemQcProfile profile : sampleItemQcProfileDAO
                .findBySampleItemIds(new java.util.ArrayList<>(sampleItemIds))) {
            qcSampleItemIds.add(profile.getSampleItemId());
        }
        if (qcSampleItemIds.isEmpty()) {
            return analyses;
        }
        return analyses.stream().filter(a -> {
            try {
                return !qcSampleItemIds.contains(Integer.valueOf(a.getSampleItem().getId()));
            } catch (NumberFormatException e) {
                return true;
            }
        }).collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    public final int getCountUnValidatedTestResultItemsInTestSection(String sectionId, List<String> statusList) {
        return analysisService.getCountAnalysisByTestSectionAndStatusExcludingQc(sectionId, statusList);
    }

    protected final void sortByAccessionNumberAndOrder(List<AnalysisItem> resultItemList) {
        Collections.sort(resultItemList, new Comparator<AnalysisItem>() {
            @Override
            public final int compare(AnalysisItem a, AnalysisItem b) {
                int accessionComp = a.getAccessionNumber().compareTo(b.getAccessionNumber());
                return ((accessionComp == 0)
                        ? Integer.parseInt(a.getTestSortNumber()) - Integer.parseInt(b.getTestSortNumber())
                        : accessionComp);
            }
        });
    }

    protected final void setGroupingNumbers(List<AnalysisItem> resultList) {
        String currentAccessionNumber = null;
        AnalysisItem headItem = null;
        int groupingCount = 1;

        for (AnalysisItem analysisResultItem : resultList) {
            if (!analysisResultItem.getAccessionNumber().equals(currentAccessionNumber)) {
                currentAccessionNumber = analysisResultItem.getAccessionNumber();
                headItem = analysisResultItem;
                groupingCount++;
            } else {
                if (headItem == null) {
                    throw new IllegalStateException("headItem should not be null here");
                }
                headItem.setMultipleResultForSample(true);
                analysisResultItem.setMultipleResultForSample(true);
            }

            analysisResultItem.setSampleGroupingNumber(groupingCount);
        }
    }

    /*
     * N.B. The ignoreRecordStatus is an abomination and should be removed. It is a
     * quick and dirty fix for workplan and validation using the same code but
     * having different rules
     */
    public final List<ResultValidationItem> getGroupedTestsForAnalysisList(Collection<Analysis> filteredAnalysisList,
            boolean ignoreRecordStatus) throws LIMSRuntimeException {

        List<ResultValidationItem> selectedTestList = new ArrayList<>();
        Map<String, Boolean> accessionToValid = new HashMap<>();
        Dictionary dictionary;

        // Cache patient info per sample to avoid repeated DB lookups (N+1 prevention)
        Map<String, String[]> samplePatientInfoCache = new HashMap<>();
        var resultedInCase = selfValidationPolicy
                .casesResultingCultureTests(filteredAnalysisList.stream().map(Analysis::getId).toList()).keySet();

        for (Analysis analysis : filteredAnalysisList) {
            if (resultedInCase.contains(analysis.getId()))
                continue;
            // Use AnalysisAnchorService — same pattern as ResultsLoadUtility — so both
            // sampleItem-anchored and vectorPoolId-anchored analyses resolve correctly.
            org.openelisglobal.analysis.service.AnalysisAnchor anchor = analysisAnchorService.resolveAnchor(analysis);
            if (anchor == null || anchor.getSample() == null) {
                continue;
            }

            boolean ready = ignoreRecordStatus || sampleReadyForValidation(anchor.getSample(), accessionToValid);
            if (ready) {
                List<ResultValidationItem> testResultItemList = getResultItemFromAnalysis(analysis, anchor);
                // NB. The resultValue is filled in during getResultItemFromAnalysis as a side
                // effect of setResult
                for (ResultValidationItem validationItem : testResultItemList) {
                    if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(validationItem.getResultType())) {
                        dictionary = new Dictionary();
                        String resultValue = null;
                        try {
                            dictionary.setId(validationItem.getResultValue());
                            dictionaryService.getData(dictionary);
                            resultValue = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation())
                                    ? dictionary.getDictEntry()
                                    : dictionary.getLocalAbbreviation();
                        } catch (RuntimeException e) {
                            LogEvent.logInfo(this.getClass().getSimpleName(), "getGroupedTestsForAnalysisList",
                                    e.getMessage());
                            // no-op
                        }

                        validationItem.setResultValue(resultValue);
                    }

                    validationItem.setAnalysis(analysis);
                    validationItem.setNonconforming(QAService.isAnalysisParentNonConforming(analysis) || StatusService
                            .getInstance().matches(analysis.getStatusId(), AnalysisStatus.TechnicalRejected));

                    populatePatientInfo(validationItem, analysis, samplePatientInfoCache);

                    selectedTestList.add(validationItem);
                }
            }
        }

        return selectedTestList;
    }

    /**
     * Populates patientName and patientInfo on the given validation item, using a
     * per-sample cache to avoid N+1 DB lookups. Respects the depersonalize flag. An
     * order taken without a patient carries its no-patient decision instead, so the
     * row can say why there is no patient (OGC-1239).
     *
     * <p>
     * Uses {@link StringUtil#joinNonBlank} so a missing sex or birth date does not
     * leave empty "{@code , ,}" segments in the displayed string.
     */
    private void populatePatientInfo(ResultValidationItem validationItem, Analysis analysis,
            Map<String, String[]> samplePatientInfoCache) {
        org.openelisglobal.analysis.service.AnalysisAnchor anchor = analysisAnchorService.resolveAnchor(analysis);
        if (anchor == null || anchor.getSample() == null) {
            return;
        }
        Sample sample = anchor.getSample();
        String sampleId = sample.getId();

        String[] cached = samplePatientInfoCache.get(sampleId);
        if (cached == null) {
            Patient patient = sampleHumanService.getPatientForSample(sample);
            String patientName = "";
            String patientInfo = "";
            String noPatientReasonCode = null;
            String noPatientReason = null;
            if (patient == null) {
                SampleOrderOverride decision = sampleOrderOverrideService
                        .findBySampleIdAndType(Long.valueOf(sampleId), OverrideType.NO_PATIENT).orElse(null);
                if (decision != null) {
                    noPatientReasonCode = decision.getReasonCode() == null ? null : decision.getReasonCode().name();
                    noPatientReason = decision.getReason();
                }
            } else {
                if (depersonalize) {
                    String nationalId = patientService.getNationalId(patient);
                    patientInfo = GenericValidator.isBlankOrNull(nationalId) ? patientService.getExternalId(patient)
                            : nationalId;
                } else {
                    patientName = patientService.getLastFirstName(patient);
                    patientInfo = StringUtil.joinNonBlank(", ", patientService.getNationalId(patient),
                            patientService.getGender(patient), patientService.getBirthdayForDisplay(patient));
                }
            }
            cached = new String[] { patientName, patientInfo, noPatientReasonCode, noPatientReason };
            samplePatientInfoCache.put(sampleId, cached);
        }

        validationItem.setPatientName(cached[0]);
        validationItem.setPatientInfo(cached[1]);
        validationItem.setNoPatientReasonCode(cached[2]);
        validationItem.setNoPatientReason(cached[3]);
    }

    public final int getCountGroupedTestsForAnalysisList(Collection<Analysis> filteredAnalysisList,
            boolean ignoreRecordStatus) throws LIMSRuntimeException {

        List<ResultValidationItem> selectedTestList = new ArrayList<>();
        Map<String, Boolean> accessionToValid = new HashMap<>();
        Dictionary dictionary;

        for (Analysis analysis : filteredAnalysisList) {
            org.openelisglobal.analysis.service.AnalysisAnchor anchor = analysisAnchorService.resolveAnchor(analysis);
            if (anchor == null || anchor.getSample() == null) {
                continue;
            }

            boolean countReady = ignoreRecordStatus || sampleReadyForValidation(anchor.getSample(), accessionToValid);
            if (countReady) {
                List<ResultValidationItem> testResultItemList = getResultItemFromAnalysis(analysis, anchor);
                // NB. The resultValue is filled in during getResultItemFromAnalysis as a side
                // effect of setResult
                for (ResultValidationItem validationItem : testResultItemList) {
                    if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(validationItem.getResultType())) {
                        dictionary = new Dictionary();
                        String resultValue = null;
                        try {
                            dictionary.setId(validationItem.getResultValue());
                            dictionaryService.getData(dictionary);
                            resultValue = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation())
                                    ? dictionary.getDictEntry()
                                    : dictionary.getLocalAbbreviation();
                        } catch (RuntimeException e) {
                            LogEvent.logInfo(this.getClass().getSimpleName(), "getGroupedTestsForAnalysisList",
                                    e.getMessage());
                            // no-op
                        }

                        validationItem.setResultValue(resultValue);
                    }

                    validationItem.setAnalysis(analysis);
                    validationItem.setNonconforming(QAService.isAnalysisParentNonConforming(analysis) || StatusService
                            .getInstance().matches(analysis.getStatusId(), AnalysisStatus.TechnicalRejected));
                    selectedTestList.add(validationItem);
                }
            }
        }

        return selectedTestList.size();
    }

    protected final boolean sampleReadyForValidation(Sample sample) {
        return getSampleRecordStatus(sample) != RecordStatus.NotRegistered;
    }

    private boolean sampleReadyForValidation(Sample sample, Map<String, Boolean> accessionToValid) {
        String accessionNumber = sample.getAccessionNumber();
        if (accessionNumber == null) {
            return sampleReadyForValidation(sample);
        }
        return accessionToValid.computeIfAbsent(accessionNumber, key -> sampleReadyForValidation(sample));
    }

    /**
     * For a multi-component test, label the row with its component so validators
     * can tell the values apart (the component is resolved via the result's
     * test_result row).
     */
    protected String appendComponentLabel(String displayTestName, Result result, Test test) {
        if (result == null || result.getTestResult() == null || result.getTestResult().getComponentId() == null) {
            return displayTestName;
        }
        List<org.openelisglobal.testresultcomponent.valueholder.TestResultComponent> components = testResultComponentService
                .getActiveComponentsByTestId(test.getId());
        if (components.size() < 2) {
            return displayTestName;
        }
        for (org.openelisglobal.testresultcomponent.valueholder.TestResultComponent component : components) {
            if (component.getId().equals(result.getTestResult().getComponentId())
                    && !GenericValidator.isBlankOrNull(component.getLocalizedLabel())) {
                return displayTestName + " — " + component.getLocalizedLabel();
            }
        }
        return displayTestName;
    }

    /**
     * A part of a multi-component test carries its own unit, blank when it has
     * none, as Results Entry shows it; every other row carries the test's unit.
     */
    protected String rowUnits(String testId, Result result) {
        String componentId = result == null || result.getTestResult() == null ? null
                : result.getTestResult().getComponentId();
        if (componentId != null) {
            List<org.openelisglobal.testresultcomponent.valueholder.TestResultComponent> components = testResultComponentService
                    .getActiveComponentsByTestId(testId);
            if (components.size() > 1) {
                for (org.openelisglobal.testresultcomponent.valueholder.TestResultComponent component : components) {
                    if (component.getId().equals(componentId)) {
                        if (component.getUomId() == null) {
                            return "";
                        }
                        org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure uom = unitOfMeasureService
                                .getUnitOfMeasureById(component.getUomId());
                        return uom == null || uom.getUnitOfMeasureName() == null ? "" : uom.getUnitOfMeasureName();
                    }
                }
            }
        }
        return getUnitsByTestId(testId);
    }

    public final List<ResultValidationItem> getResultItemFromAnalysis(Analysis analysis) throws LIMSRuntimeException {
        org.openelisglobal.analysis.service.AnalysisAnchor anchor = analysisAnchorService.resolveAnchor(analysis);
        return getResultItemFromAnalysis(analysis, anchor);
    }

    public final List<ResultValidationItem> getResultItemFromAnalysis(Analysis analysis,
            org.openelisglobal.analysis.service.AnalysisAnchor anchor) throws LIMSRuntimeException {
        List<ResultValidationItem> testResultList = new ArrayList<>();

        if (anchor == null || anchor.getSample() == null) {
            return testResultList;
        }

        List<Result> resultList = resultService.getResultsByAnalysis(analysis);
        NoteType[] noteTypes = { NoteType.EXTERNAL, NoteType.INTERNAL, NoteType.REJECTION_REASON,
                NoteType.NON_CONFORMITY };
        NoteService noteService = SpringContext.getBean(NoteService.class);
        String notes = noteService.getNotesAsString(analysis, true, true, "<br/>", noteTypes, false);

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

        // Resolve accession number and sort order via anchor — works for both
        // sampleItem-anchored (member-level) and vectorPoolId-anchored (pool-level).
        String accessionNumber = anchor.getSample().getAccessionNumber();
        String sortOrder = anchor.getSampleItem() != null ? anchor.getSampleItem().getSortOrder() : "1";

        ResultValidationItem parentItem = null;
        for (Result result : resultList) {
            if (result != null && (result.getValidatedDate() != null
                    || (result.getParentResult() != null && result.getParentResult().getValidatedDate() != null))) {
                continue;
            }
            if (parentItem != null && result.getParentResult() != null
                    && parentItem.getResultId().equals(result.getParentResult().getId())) {
                parentItem.setQualifiedResultValue(result.getValue());
                parentItem.setHasQualifiedResult(true);
                parentItem.setQualificationResultId(result.getId());
                continue;
            }

            ResultValidationItem resultItem = createTestResultItem(analysis, analysis.getTest(), sortOrder, result,
                    accessionNumber, notes);

            notes = null; // we only want it once
            if (resultItem.getQualifiedDictionaryId() != null) {
                parentItem = resultItem;
            }

            testResultList.add(resultItem);
        }

        return testResultList;
    }

    protected final ResultValidationItem createTestResultItem(Analysis analysis, Test test, String sequenceNumber,
            Result result, String accessionNumber, String notes) {

        List<TestResult> testResults = getPossibleResultsForTest(test);
        // Results Entry narrows these to the row's own component so the significant
        // digits (and hence the rendered range) come from that component; do the same
        // here or the two screens print the same range to different precision.
        String rowComponentId = result == null || result.getTestResult() == null ? null
                : result.getTestResult().getComponentId();
        if (rowComponentId != null) {
            List<TestResult> componentRows = new ArrayList<>();
            for (TestResult testResult : testResults) {
                if (rowComponentId.equals(testResult.getComponentId())) {
                    componentRows.add(testResult);
                }
            }
            if (!componentRows.isEmpty()) {
                testResults = componentRows;
            }
        }

        // The same display name Results Entry shows, so a row reads identically on
        // both screens — including naming the specimen the row is actually for.
        String displayTestName = analysisService.getTestDisplayName(analysis);
        displayTestName = appendComponentLabel(displayTestName, result, test);

        // Results Entry chooses the range for the sample's patient; this screen used to
        // leave the patient null, so an age- or sex-specific band never matched and the
        // row showed a different range from the one the technician entered against.
        Patient patient = analysis.getSampleItem() == null || analysis.getSampleItem().getSample() == null ? null
                : sampleService.getPatient(analysis.getSampleItem().getSample());

        // The same range selection Results Entry uses: the component's own range on a
        // multi-component test, else the test-level one, both chosen for the patient
        // and scoped to this specimen.
        ResultLimitSelection rangeSelection = SpringContext.getBean(ResultLimitService.class)
                .selectResultLimitForResult(analysis, result, patient, null);
        ResultLimit resultLimit = rangeSelection.getResultLimit();
        ResultValidationItem testItem = new ResultValidationItem();

        testItem.setAccessionNumber(accessionNumber);
        testItem.setAnalysis(analysis);
        testItem.setSequenceNumber(sequenceNumber);
        testItem.setTestName(displayTestName);
        testItem.setTestId(test.getId());
        setResultLimitDependencies(resultLimit, testItem, testResults);
        testItem.setRangeNotAppliedReason(
                rangeSelection.isRangeNotApplied() ? rangeSelection.getReason().getMessageKey() : null);
        boolean criticalAnswer = result != null && "D".equals(result.getResultType())
                && testResultService.isCriticalAnswer(test.getId(),
                        result.getTestResult() == null ? null : result.getTestResult().getComponentId(),
                        result.getValue());
        testItem.setCritical(criticalAnswer || ValidationSignals.isCritical(resultLimit, result));
        testItem.setAnalysisMethod(analysis.getAnalysisType());
        testItem.setResult(result);
        testItem.setDictionaryResults(
                StoredDictionaryResult.withStoredValue(getAnyDictonaryValues(testResults), result, dictionaryService));
        // The test-level type is the first test_result row's, which for a
        // multi-component test is the primary's; an entered result knows its
        // own component's type, so prefer the stored one.
        if (result != null && !GenericValidator.isBlankOrNull(result.getResultType())) {
            testItem.setResultType(result.getResultType());
        } else {
            testItem.setResultType(getTestResultType(testResults));
        }
        testItem.setResultFlag(criticalAnswer ? ValidationSignals.FLAG_CRITICAL
                : ValidationSignals.resultFlag(resultLimit, testItem.getResultType(),
                        result == null ? null : result.getValue()));
        testItem.setCriticalRange(CriticalRangeFormat.display(resultLimit, testItem.getResultType()));
        testItem.setTestSortNumber(test.getSortOrder());
        testItem.setReflexGroup(analysis.getTriggeredReflex());
        testItem.setChildReflex(analysis.getTriggeredReflex() && isConclusion(result, analysis));
        testItem.setQualifiedDictionaryId(getQualifiedDictionaryId(testResults));
        testItem.setPastNotes(notes);

        testItem.setNormalResult(ValidationSignals.isNormalResult(resultLimit, result));

        return testItem;
    }

    private void setResultLimitDependencies(ResultLimit resultLimit, ResultValidationItem testItem,
            List<TestResult> testResults) {
        if (resultLimit != null) {
            testItem.setResultLimitId(resultLimit.getId());
            testItem.setLowerCritical(ValidationSignals.authoredBound(resultLimit.getLowCritical()));
            testItem.setHigherCritical(ValidationSignals.authoredBound(resultLimit.getHighCritical()));

            testItem.setNormalRange(SpringContext.getBean(ResultLimitService.class).getDisplayReferenceRange(
                    resultLimit, testResults.isEmpty() ? null : testResults.get(0).getReportingDecimalPlaces(), " - "));
        }
    }

    protected final String getQualifiedDictionaryId(List<TestResult> testResults) {
        String qualDictionaryIds = "";
        for (TestResult testResult : testResults) {
            if (testResult.getIsQuantifiable()) {
                if (!"".equals(qualDictionaryIds)) {
                    qualDictionaryIds += ",";
                }
                qualDictionaryIds += testResult.getValue();
            }
        }
        return "".equals(qualDictionaryIds) ? null : "[" + qualDictionaryIds + "]";
    }

    protected final String augmentUOMWithRange(String uom, Result result) {
        if (result == null) {
            return uom;
        }
        ResultService resultResultService = SpringContext.getBean(ResultService.class);
        String range = resultResultService.getDisplayReferenceRange(result, true);
        uom = StringUtil.blankIfNull(uom);
        return GenericValidator.isBlankOrNull(range) ? uom : (uom + " ( " + range + " )");
    }

    protected final boolean isConclusion(Result testResult, Analysis analysis) {
        List<Result> results = resultService.getResultsByAnalysis(analysis);
        if (results.size() == 1) {
            return false;
        }

        Long testResultId = Long.parseLong(testResult.getId());
        // This based on the fact that the conclusion is always added
        // after the shared result so if there is a result with a larger id
        // then this is not a conclusion
        for (Result result : results) {
            if (Long.parseLong(result.getId()) > testResultId) {
                return false;
            }
        }

        return true;
    }

    protected final List<TestResult> getPossibleResultsForTest(Test test) {
        return testResultService.getAllActiveTestResultsPerTest(test);
    }

    protected final List<IdValuePair> getAnyDictonaryValues(List<TestResult> testResults) {
        List<IdValuePair> values = null;
        Dictionary dictionary;

        if (testResults != null) {
            for (TestResult testResult : StoredDictionaryResult.inConfiguredOrder(testResults)) {
                // Note: result group use to be a criteria but was removed, if
                // results are not as expected investigate
                // A multi-component test mixes row types, so dictionary options
                // are collected from any dictionary-variant row rather than
                // gating on the first row's type.
                if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(testResult.getTestResultType())) {
                    if (values == null) {
                        values = new ArrayList<>();
                        values.add(new IdValuePair("0", ""));
                    }
                    dictionary = dictionaryService.getDataForId(testResult.getValue());
                    String displayValue = dictionary.getLocalizedName();

                    if ("unknown".equals(displayValue)) {
                        displayValue = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation())
                                ? dictionary.getDictEntry()
                                : dictionary.getLocalAbbreviation();
                    }
                    values.add(new IdValuePair(testResult.getValue(), displayValue));
                }
            }
        }

        return values;
    }

    protected final String getTestResultType(List<TestResult> testResults) {
        String testResultType = TypeOfTestResultServiceImpl.ResultType.NUMERIC.getCharacterValue();

        if (testResults != null && testResults.size() > 0) {
            testResultType = testResults.get(0).getTestResultType();
        }

        return testResultType;
    }

    public final List<AnalysisItem> testResultListToAnalysisItemList(List<ResultValidationItem> testResultList) {
        List<AnalysisItem> analysisResultList = new ArrayList<>();

        // Condense each analysis component's multiselect selections into one row,
        // carrying any qualified result; other components keep their own rows.
        Map<String, AnalysisItem> condensedMultiSelectByComponent = new HashMap<>();
        Map<String, String> primaryByTest = new HashMap<>();
        for (ResultValidationItem testResultItem : testResultList) {
            boolean multiSelect = TypeOfTestResultServiceImpl.ResultType
                    .isMultiSelectVariant(testResultItem.getResultType());
            String componentKey = multiSelect
                    ? testResultItem.getAnalysis().getId() + "|"
                            + ruleResultScope.componentIdOf(testResultItem.getResult(), primaryByTest)
                    : null;

            if (!multiSelect || !condensedMultiSelectByComponent.containsKey(componentKey)) {
                AnalysisItem convertedItem = testResultItemToAnalysisItem(testResultItem, primaryByTest);
                analysisResultList.add(convertedItem);
                if (multiSelect) {
                    condensedMultiSelectByComponent.put(componentKey, convertedItem);
                }
            }

            AnalysisItem condensedItem = multiSelect ? condensedMultiSelectByComponent.get(componentKey) : null;
            if (condensedItem != null && testResultItem.isHasQualifiedResult()) {
                condensedItem.setQualifiedResultValue(testResultItem.getQualifiedResultValue());
                condensedItem.setQualifiedDictionaryId(testResultItem.getQualifiedDictionaryId());
                condensedItem.setHasQualifiedResult(true);
                condensedItem.setNormalRange(testResultItem.getNormalRange());
                condensedItem.setPatientName(testResultItem.getPatientName());
                condensedItem.setPatientInfo(testResultItem.getPatientInfo());
                condensedItem.setNoPatientReasonCode(testResultItem.getNoPatientReasonCode());
                condensedItem.setNoPatientReason(testResultItem.getNoPatientReason());
            }
        }

        return analysisResultList;
    }

    /**
     * The signals of the rows a caller serves: the verdict of the run each result
     * came from (OGC-1200 FR-G3) and, from it, the clear lane (OGC-1226). Callers
     * mark the rows they serve, the page shown or the analyses a bulk action names,
     * never the whole queue: the run lookup costs several queries per run, and a
     * Lab Unit queue of 1800 results, each in its own run of one, took four minutes
     * and timed out at the proxy. Marking again is harmless: the outcome is the
     * same.
     */
    public void markServedRows(List<AnalysisItem> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        markRunQc(rows);
        markClearLane(rows);
    }

    /**
     * OGC-1200 FR-G3: the verdict of the run a result came from reaches the row's
     * quality-control slot, so a recorded failure, one accepted despite QC
     * included, keeps the row out of Clear (clearance FR-1), and a passing run
     * reads as passed without clearing the row by itself (D-056). No control and
     * Not required are no fact and leave the slot as it was. A lookup failure is
     * not swallowed: a row is never assumed clear.
     */
    private void markRunQc(List<AnalysisItem> rows) {
        if (rows.isEmpty()) {
            return;
        }
        Map<String, RunQcFact> facts = SpringContext.getBean(RunQcService.class)
                .qcOfAnalyses(rows.stream().map(AnalysisItem::getAnalysisId).filter(Objects::nonNull).toList());
        for (AnalysisItem row : rows) {
            RunQcFact fact = facts.get(row.getAnalysisId());
            if (fact == null) {
                continue;
            }
            row.setRunQc(fact);
            if (fact.failed()) {
                row.setQcStatus(ValidationSignals.QC_FAIL);
            } else if (fact.passed() && !ValidationSignals.QC_FAIL.equals(row.getQcStatus())) {
                row.setQcStatus(ValidationSignals.QC_PASS);
            }
        }
    }

    /**
     * OGC-1226 (FR-4, FR-5) — the lane verdict the page shows, decided here on the
     * rows the queue serves: an analysis is clear only when every one of its rows
     * is, so all rows of one analysis carry the same verdict.
     */
    private void markClearLane(List<AnalysisItem> rows) {
        Map<String, List<AnalysisItem>> rowsByAnalysis = new LinkedHashMap<>();
        for (AnalysisItem row : rows) {
            rowsByAnalysis.computeIfAbsent(row.getAnalysisId(), key -> new ArrayList<>()).add(row);
        }
        for (List<AnalysisItem> group : rowsByAnalysis.values()) {
            boolean clear = ValidationSignals.allClear(group);
            for (AnalysisItem row : group) {
                row.setClear(clear);
            }
        }
    }

    protected final RecordStatus getSampleRecordStatus(Sample sample) {

        List<ObservationHistory> ohList = observationHistoryService.getAll(null, sample,
                SAMPLE_STATUS_OBSERVATION_HISTORY_TYPE_ID);

        if (ohList.isEmpty()) {
            return null;
        }

        return SpringContext.getBean(IStatusService.class).getRecordStatusForID(ohList.get(0).getValue());
    }

    /**
     * OGC-1027 — the "Check before release" inputs for one queue row, loaded once
     * per rendered row. The rules live in {@link ValidationSignals}; this only
     * fetches what they need. Services are resolved lazily so no new
     * construction-time edge is added to this bean.
     */
    private void populateReleaseSignals(AnalysisItem analysisResultItem, ResultValidationItem testResultItem) {
        analysisResultItem.setCritical(testResultItem.isCritical());
        Analysis analysis = testResultItem.getAnalysis();
        if (analysis == null) {
            analysisResultItem.setQcStatus(ValidationSignals.QC_UNKNOWN);
            return;
        }
        analysisResultItem.setModified(ValidationSignals.isModified(analysis.getRevision()));
        analysisResultItem.setNceOpen(hasOpenNonConformity(analysis));
        analysisResultItem.setAckPending(hasOpenCriticalAlert(analysis));
        analysisResultItem.setQcStatus(qcStatusFor(analysis));
    }

    /**
     * Whether a non-conformity is still open against the analysis's sample item.
     * Public since OGC-1226 so result entry can feed the same clearance rule.
     */
    public boolean hasOpenNonConformity(Analysis analysis) {
        if (analysis == null || analysis.getSampleItem() == null
                || GenericValidator.isBlankOrNull(analysis.getSampleItem().getId())) {
            return false;
        }
        Integer sampleItemId;
        try {
            sampleItemId = Integer.valueOf(analysis.getSampleItem().getId());
        } catch (NumberFormatException e) {
            return false;
        }
        List<NceSpecimen> specimens = SpringContext.getBean(NceSpecimenService.class)
                .getSpecimenBySampleItemId(sampleItemId);
        if (specimens == null || specimens.isEmpty()) {
            return false;
        }
        NCEventService ncEventService = SpringContext.getBean(NCEventService.class);
        for (NceSpecimen specimen : specimens) {
            if (specimen == null || specimen.getNceId() == null) {
                continue;
            }
            NcEvent event = ncEventService.get(specimen.getNceId());
            if (event != null && ValidationSignals.isNceOpen(event.getStatus())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasOpenCriticalAlert(Analysis analysis) {
        Long analysisId;
        try {
            analysisId = Long.valueOf(analysis.getId());
        } catch (NumberFormatException e) {
            return false;
        }
        List<Alert> alerts = SpringContext.getBean(AlertService.class).getAlertsByEntity("ANALYSIS", analysisId);
        return ValidationSignals.hasOpenCriticalAlert(alerts);
    }

    /**
     * PASS only when every result of the analysis was evaluated and passed; FAIL as
     * soon as any failed; otherwise UNKNOWN — never read as passed (FR-A2).
     */
    private String qcStatusFor(Analysis analysis) {
        List<Result> results = resultService.getResultsByAnalysis(analysis);
        if (results == null || results.isEmpty()) {
            return ValidationSignals.QC_UNKNOWN;
        }
        boolean allPass = true;
        for (Result result : results) {
            QcEvaluation evaluation = result == null ? null : result.getQcEvaluation();
            if (evaluation == QcEvaluation.FAIL) {
                return ValidationSignals.QC_FAIL;
            }
            if (evaluation != QcEvaluation.PASS) {
                allPass = false;
            }
        }
        return allPass ? ValidationSignals.QC_PASS : ValidationSignals.QC_UNKNOWN;
    }

    /**
     * OGC-1028 — the read-only review-summary fields for one queue row (FR-C1,
     * FR-C4, FR-G1): who entered the result and when, the authored critical range,
     * and the row's result component for multi-component ordering.
     */
    private void populateReviewSummary(AnalysisItem analysisResultItem, ResultValidationItem testResultItem) {
        analysisResultItem.setCriticalRange(testResultItem.getCriticalRange());
        analysisResultItem.setRangeNotAppliedReason(testResultItem.getRangeNotAppliedReason());
        Analysis analysis = testResultItem.getAnalysis();
        Result result = testResultItem.getResult();
        if (result != null) {
            List<ResultSignature> signatures = SpringContext.getBean(ResultSignatureService.class)
                    .getResultSignaturesByResult(result);
            String enteredBy = ValidationSignals.enteredBy(signatures);
            analysisResultItem.setEnteredBy(
                    GenericValidator.isBlankOrNull(enteredBy) ? recordedByFromHistory(result) : enteredBy);
        }
        if (analysis != null && analysis.getEnteredDate() != null) {
            analysisResultItem.setEnteredDate(DateUtil.convertTimestampToStringDate(analysis.getEnteredDate()) + " "
                    + DateUtil.convertTimestampToStringTime(analysis.getEnteredDate()));
        }
        String componentId = result == null || result.getTestResult() == null ? null
                : result.getTestResult().getComponentId();
        if (!GenericValidator.isBlankOrNull(componentId)
                && !GenericValidator.isBlankOrNull(testResultItem.getTestId())) {
            org.openelisglobal.testresultcomponent.valueholder.TestResultComponent component = ValidationSignals
                    .componentOf(testResultComponentService.getComponentsByTestId(testResultItem.getTestId()),
                            componentId);
            if (component != null) {
                analysisResultItem.setComponentLabel(component.getLocalizedLabel());
                analysisResultItem.setComponentDisplayOrder(component.getDisplayOrder());
            }
        }
        if (analysis != null && analysis.getLastupdated() != null) {
            analysisResultItem.setAnalysisLastupdated(String.valueOf(analysis.getLastupdated().getTime()));
        }
        if (analysis != null && analysis.getSampleItem() != null) {
            analysisResultItem.setSampleItemId(analysis.getSampleItem().getId());
        }
        analysisResultItem.setMethodName(methodNameFor(analysis));
        analysisResultItem.setAnalyzerName(analyzerNameFor(analysis));
        analysisResultItem.setAnalysisNotes(
                analysis == null ? new ArrayList<>() : reviewNotesLoader().buildAnalysisNotes(analysis));
    }

    /**
     * "Entered by" when no bench signature exists (technician names switched off):
     * the user the audit trail records as last writing the result's value.
     */
    private String recordedByFromHistory(Result result) {
        if (GenericValidator.isBlankOrNull(result.getId())) {
            return "";
        }
        ReferenceTables resultTable = SpringContext.getBean(ReferenceTablesService.class)
                .getReferenceTableByName("RESULT");
        if (resultTable == null) {
            return "";
        }
        String userId = ValidationSignals.lastValueWriterId(SpringContext.getBean(HistoryService.class)
                .getHistoryByRefIdAndRefTableId(result.getId(), resultTable.getId()));
        if (userId == null) {
            return "";
        }
        return SpringContext.getBean(SystemUserService.class).getMatch("id", userId).map(SystemUser::getNameForDisplay)
                .orElse("");
    }

    private ResultsLoadUtility reviewNotesLoader;

    /**
     * The structured-notes builder lives on the Results Entry loader; one prototype
     * instance is enough because the method is stateless.
     */
    private ResultsLoadUtility reviewNotesLoader() {
        if (reviewNotesLoader == null) {
            reviewNotesLoader = SpringContext.getBean(ResultsLoadUtility.class);
        }
        return reviewNotesLoader;
    }

    /** FR-G1 — the method as its own field, never folded into the analyzer. */
    private String methodNameFor(Analysis analysis) {
        if (analysis == null) {
            return null;
        }
        try {
            String methodId = analysisService.getMethodId(analysis);
            if (GenericValidator.isBlankOrNull(methodId)) {
                return null;
            }
            Method method = SpringContext.getBean(MethodService.class).findById(methodId);
            return method == null ? null : method.getMethodName();
        } catch (RuntimeException e) {
            LogEvent.logDebug(e);
            return null;
        }
    }

    /** FR-G1 — the analyzer instance the result came from, by its own name. */
    private String analyzerNameFor(Analysis analysis) {
        if (analysis == null || GenericValidator.isBlankOrNull(analysis.getAnalyzerId())) {
            return null;
        }
        try {
            Analyzer analyzer = SpringContext.getBean(AnalyzerService.class).get(analysis.getAnalyzerId());
            return analyzer == null ? null : analyzer.getName();
        } catch (RuntimeException e) {
            LogEvent.logDebug(e);
            return null;
        }
    }

    public final AnalysisItem testResultItemToAnalysisItem(ResultValidationItem testResultItem,
            Map<String, String> primaryByTest) {
        AnalysisItem analysisResultItem = new AnalysisItem();
        String testUnits = rowUnits(testResultItem.getTestId(), testResultItem.getResult());
        String testName = testResultItem.getTestName();
        String sortOrder = testResultItem.getTestSortNumber();
        Result result = testResultItem.getResult();

        if (result != null && result.getAnalyte() != null
                && ANALYTE_CD4_CT_GENERATED_ID.equals(testResultItem.getResult().getAnalyte().getId())) {
            testUnits = "";
            testName = MessageUtil.getMessage("result.conclusion.cd4");
            analysisResultItem.setShowAcceptReject(false);
            sortOrder = CD4_COUNT_SORT_NUMBER;
        } else if (testResultItem.getTestName().equals(totalTestName)) {
            analysisResultItem.setShowAcceptReject(false);
            analysisResultItem.setReadOnly(true);
            testUnits = testResultItem.getUnitsOfMeasure();
            analysisResultItem.setIsHighlighted(!"100.0".equals(testResultItem.getResult().getValue()));
        }

        testUnits = augmentUOMWithRange(testUnits, testResultItem.getResult());

        analysisResultItem.setAccessionNumber(testResultItem.getAccessionNumber());
        analysisResultItem.setLowerCritical(testResultItem.getLowerCritical());
        analysisResultItem.setHigherCritical(testResultItem.getHigherCritical());
        analysisResultItem.setResultFlag(testResultItem.getResultFlag());
        analysisResultItem.setNormalRange(testResultItem.getNormalRange());
        analysisResultItem.setPatientName(testResultItem.getPatientName());
        analysisResultItem.setPatientInfo(testResultItem.getPatientInfo());
        analysisResultItem.setNoPatientReasonCode(testResultItem.getNoPatientReasonCode());
        analysisResultItem.setNoPatientReason(testResultItem.getNoPatientReason());
        analysisResultItem.setTestName(testName);
        analysisResultItem.setUnits(testUnits);
        analysisResultItem.setAnalysisId(testResultItem.getAnalysis().getId());
        // Whoever releases this result has to know it came from a reference
        // laboratory rather than from this laboratory's bench.
        analysisResultItem.setReferredOut(testResultItem.getAnalysis().isReferredOut());
        analysisResultItem.setPastNotes(testResultItem.getPastNotes());
        analysisResultItem.setResultId(testResultItem.getResultId());
        if (result != null && result.getTestResult() != null) {
            analysisResultItem.setTestResultComponentId(result.getTestResult().getComponentId());
        }
        analysisResultItem.setResultType(testResultItem.getResultType());
        analysisResultItem.setTestId(testResultItem.getTestId());
        analysisResultItem.setTestSortNumber(sortOrder);
        analysisResultItem.setDictionaryResults(testResultItem.getDictionaryResults());
        analysisResultItem.setNormal(testResultItem.isNormalResult());
        if (result != null) {
            if (TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(testResultItem.getResultType())) {
                String componentId = ruleResultScope.componentIdOf(result, primaryByTest);
                analysisResultItem.setMultiSelectResultValues(ResultServiceImpl
                        .getJSONStringForMultiSelect(resultService.getResultsByAnalysis(testResultItem.getAnalysis())
                                .stream().filter(r -> java.util.Objects
                                        .equals(ruleResultScope.componentIdOf(r, primaryByTest), componentId))
                                .collect(Collectors.toList())));
            } else {
                analysisResultItem.setResult("N".equals(result.getResultType()) ? result.getEnteredValue()
                        : getFormattedResult(testResultItem));
                analysisResultItem.setDisplayResult(getFormattedResult(testResultItem));
            }

            if (TypeOfTestResultServiceImpl.ResultType.NUMERIC.matches(testResultItem.getResultType())) {
                // analysisResultItem.setReportingDecimalPlaces( result.getMinNormal().equals(
                // result.getMaxNormal())? -1 : result.getReportingDecimalPlaces());
                analysisResultItem.setReportingDecimalPlaces(result.getReportingDecimalPlaces());
            }
        }
        analysisResultItem.setReflexGroup(testResultItem.isReflexGroup());
        analysisResultItem.setChildReflex(testResultItem.isChildReflex());
        analysisResultItem
                .setNonconforming(testResultItem.isNonconforming() || SpringContext.getBean(IStatusService.class)
                        .matches(testResultItem.getAnalysis().getStatusId(), AnalysisStatus.TechnicalRejected));
        populateReleaseSignals(analysisResultItem, testResultItem);
        populateReviewSummary(analysisResultItem, testResultItem);
        analysisResultItem.setQualifiedDictionaryId(testResultItem.getQualifiedDictionaryId());
        analysisResultItem.setQualifiedResultValue(testResultItem.getQualifiedResultValue());
        analysisResultItem.setQualifiedResultId(testResultItem.getQualificationResultId());
        analysisResultItem.setHasQualifiedResult(testResultItem.isHasQualifiedResult());

        Analysis itemAnalysis = testResultItem.getAnalysis();
        if (itemAnalysis != null && itemAnalysis.getSampleItem() != null) {
            Timestamp holdingStart = itemAnalysis.getSampleItem().getCollectionDate() != null
                    ? itemAnalysis.getSampleItem().getCollectionDate()
                    : itemAnalysis.getSampleItem().getReceivedDate();
            if (holdingStart != null) {
                analysisResultItem.setCollectionDate(DateUtil.convertTimestampToStringDate(holdingStart) + " "
                        + DateUtil.convertTimestampToStringTime(holdingStart));
            }
        }
        if (itemAnalysis != null && itemAnalysis.getTest() != null) {
            analysisResultItem.setTimeHolding(itemAnalysis.getTest().getTimeHolding());
        }
        if (itemAnalysis != null && itemAnalysis.getCompletedDate() != null) {
            analysisResultItem.setResultDate(DateUtil.convertTimestampToStringDate(itemAnalysis.getCompletedDate())
                    + " " + DateUtil.convertTimestampToStringTime(itemAnalysis.getCompletedDate()));
        }
        if (itemAnalysis != null && itemAnalysis.getVectorPoolId() != null
                && !itemAnalysis.getVectorPoolId().isBlank()) {
            analysisResultItem.setVectorPoolId(itemAnalysis.getVectorPoolId());
            try {
                analysisResultItem.setVectorPoolMemberCount(
                        vectorPoolService.countMembersByPoolId(Integer.parseInt(itemAnalysis.getVectorPoolId())));
            } catch (NumberFormatException ignored) {
            }
            if (itemAnalysis.getSampleTypeName() != null) {
                analysisResultItem.setSampleType(itemAnalysis.getSampleTypeName());
            }
        }

        analysisResultItem.setExpandedUncertainty(testResultItem.getExpandedUncertainty());

        return analysisResultItem;
    }

    protected final String getFormattedResult(ResultValidationItem testResultItem) {
        ResultService resultService = SpringContext.getBean(ResultService.class);
        return resultService.formatResultForDisplay(testResultItem.getResult(), false);
    }

    public final String getUnitsByTestId(String testId) {

        String uomName = null;

        if (testId != null) {
            uomName = testIdToUnits.get(testId);
            if (uomName == null) {
                Test test = new Test();
                test.setId(testId);
                test = testService.getTestById(test);

                if (test != null && test.getUnitOfMeasure() != null && test.getUnitOfMeasure().getName() != null) {
                    uomName = test.getUnitOfMeasure().getName();
                    testIdToUnits.put(testId, uomName);
                } else {
                    uomName = "";
                    testIdToUnits.put(testId, uomName);
                }
            }
        }
        return uomName;
    }

    public List<AnalysisItem> getValidationAnalysisBySample(Sample sample) {
        List<AnalysisItem> resultList = new ArrayList<>();

        List<ResultValidationItem> testList = getGroupedTestsForSample(sample);
        resultList = testResultListToAnalysisItemList(testList);
        sortByAccessionNumberAndOrder(resultList);
        setGroupingNumbers(resultList);

        return resultList;
    }

    /**
     * OGC-1030 (FR-A4) — the sample's analyses that were released at result entry
     * without a validator, served read-only behind the queue's "Include
     * auto-validated" toggle; never part of the queue itself, never releasable.
     *
     * <p>
     * OGC-1017: an automatic release is recorded when it happens, with who saved
     * the result and the rule that released it. A recorded analysis is shown while
     * no validator released it after that record. An analysis released before the
     * records existed falls back to OGC-1030's reading: Finalized with no release
     * date and no validator e-signature. Every validator release stamps
     * {@code released_date}, and the bulk release signs once for the whole set, so
     * a missing signature alone does not mean no validator (OGC-1361).
     *
     * <p>
     * The rows carry the verdict of the run each result came from, as the queue's
     * served rows do; they are one sample's, so the run lookup stays small. They
     * are never in the clear lane.
     */
    public List<AnalysisItem> getAutoValidatedAnalysisBySample(Sample sample) {
        String finalizedId = SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized);
        List<Analysis> finalized = excludeQcAnalyses(
                new ArrayList<>(analysisService.getAnalysesBySampleIdAndStatusId(sample.getId(), Set.of(finalizedId))));
        AnalysisAutoReleaseService autoReleases = SpringContext.getBean(AnalysisAutoReleaseService.class);
        Map<String, AnalysisAutoRelease> recorded = autoReleases
                .latestOf(finalized.stream().map(Analysis::getId).toList());
        org.openelisglobal.esig.service.ElectronicSignatureService signatures = SpringContext
                .getBean(org.openelisglobal.esig.service.ElectronicSignatureService.class);
        List<Analysis> autoValidated = new ArrayList<>();
        Map<String, AnalysisAutoRelease> current = new HashMap<>();
        for (Analysis analysis : finalized) {
            AnalysisAutoRelease release = recorded.get(analysis.getId());
            if (release != null) {
                if (autoReleases.isCurrent(release, analysis)) {
                    autoValidated.add(analysis);
                    current.put(analysis.getId(), release);
                }
                continue;
            }
            if (analysis.getReleasedDate() != null) {
                continue;
            }
            boolean signedByValidator;
            try {
                signedByValidator = !signatures.getValidationSignatures(Long.parseLong(analysis.getId())).isEmpty();
            } catch (RuntimeException e) {
                signedByValidator = false;
            }
            if (!signedByValidator) {
                autoValidated.add(analysis);
            }
        }
        List<AnalysisItem> rows = testResultListToAnalysisItemList(
                getGroupedTestsForAnalysisList(autoValidated, !StatusRules.useRecordStatusForValidation()));
        markRunQc(rows);
        SystemUserService systemUsers = SpringContext.getBean(SystemUserService.class);
        for (AnalysisItem row : rows) {
            row.setAutoValidated(true);
            row.setReadOnly(true);
            row.setClear(false);
            AnalysisAutoRelease release = current.get(row.getAnalysisId());
            if (release != null) {
                row.setAutoReleasedAt(DateUtil
                        .convertTimestampToStringDateAndTime(Timestamp.from(release.getReleasedAt().toInstant())));
                SystemUser releasedBy = release.getReleasedBy() == null ? null
                        : systemUsers.get(String.valueOf(release.getReleasedBy()));
                row.setAutoReleasedBy(releasedBy == null ? "" : StringUtils.trim(releasedBy.getNameForDisplay()));
                row.setAutoReleaseRule(autoReleases.describe(release));
            }
        }
        sortByAccessionNumberAndOrder(rows);
        return rows;
    }

    public List<ResultValidationItem> getGroupedTestsForSample(Sample sample) {
        Set<String> excludedAnalysisStatus = new HashSet<>();
        excludedAnalysisStatus.addAll(this.notValidStatus);
        List<Analysis> analysisList = new ArrayList<>(
                analysisService.getAnalysesBySampleIdExcludedByStatusId(sample.getId(), excludedAnalysisStatus));
        // For vector-domain samples also include pool-level analyses (vectorPoolId set,
        // sampleItem null) — the base query joins through sampleItem and misses them.
        if ("V".equals(sample.getDomain())) {
            List<org.openelisglobal.vector.valueholder.VectorPool> pools = vectorPoolService
                    .getBySampleId(sample.getId());
            for (org.openelisglobal.vector.valueholder.VectorPool pool : pools) {
                List<Analysis> poolAnalyses = analysisService.getAnalysesByVectorPoolId(String.valueOf(pool.getId()));
                if (poolAnalyses != null) {
                    for (Analysis a : poolAnalyses) {
                        if (!excludedAnalysisStatus.contains(a.getStatusId())) {
                            analysisList.add(a);
                        }
                    }
                }
            }
        }
        // QC analyses don't require validator sign-off (the QC engine evaluates them
        // automatically; failures surface via the validation screen's QC banner).
        return getGroupedTestsForAnalysisList(excludeQcAnalyses(analysisList),
                !StatusRules.useRecordStatusForValidation());
    }

    /**
     * The failed QC of the samples behind the given validation rows that no
     * validator has acknowledged yet (S-08 FR-04), one item per analysis, each
     * naming its own lab number. These are the analyses the release gate in
     * {@code ResultValidationServiceImpl} refuses to release past, so the page
     * lists them for every search it serves: a lab number, a Lab Unit, a date, a
     * range, and each page of the queue.
     */
    public List<QcFailureItem> findUnacknowledgedQcFailures(Collection<AnalysisItem> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> accessionNumbers = new LinkedHashSet<>();
        for (AnalysisItem row : rows) {
            if (row != null && !GenericValidator.isBlankOrNull(row.getAccessionNumber())) {
                accessionNumbers.add(row.getAccessionNumber());
            }
        }
        return findUnacknowledgedQcFailuresForAccessions(accessionNumbers);
    }

    /**
     * The unacknowledged failed QC of the samples with the given lab numbers; see
     * {@link #findUnacknowledgedQcFailures(Collection)}.
     */
    public List<QcFailureItem> findUnacknowledgedQcFailuresForAccessions(Collection<String> accessionNumbers) {
        if (accessionNumbers == null || accessionNumbers.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Result> failedResultByAnalysis = new LinkedHashMap<>();
        for (Result result : resultService.getFailedQcResultsForAccessionNumbers(new ArrayList<>(accessionNumbers))) {
            Analysis analysis = result.getAnalysis();
            if (analysis != null && analysis.getId() != null) {
                failedResultByAnalysis.putIfAbsent(analysis.getId(), result);
            }
        }
        failedResultByAnalysis.keySet()
                .removeAll(resultValidationService.getAcknowledgedAnalysisIds(failedResultByAnalysis.keySet()));
        if (failedResultByAnalysis.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> sampleItemIds = new ArrayList<>();
        for (Result result : failedResultByAnalysis.values()) {
            SampleItem sampleItem = result.getAnalysis().getSampleItem();
            if (sampleItem != null && sampleItem.getId() != null) {
                sampleItemIds.add(sampleItem.getId());
            }
        }
        Map<String, String> qcTypeBySampleItem = new HashMap<>();
        for (org.openelisglobal.qc.valueholder.SampleItemQcProfile profile : sampleItemService
                .getQcProfiles(sampleItemIds)) {
            qcTypeBySampleItem.put(String.valueOf(profile.getSampleItemId()), profile.getQcType());
        }

        List<QcFailureItem> failures = new ArrayList<>();
        for (Result result : failedResultByAnalysis.values()) {
            Analysis analysis = result.getAnalysis();
            SampleItem sampleItem = analysis.getSampleItem();
            QcFailureItem item = new QcFailureItem();
            item.setAnalysisId(analysis.getId());
            item.setAccessionNumber(sampleItem == null || sampleItem.getSample() == null ? null
                    : sampleItem.getSample().getAccessionNumber());
            item.setQcType(sampleItem == null ? null : qcTypeBySampleItem.get(sampleItem.getId()));
            item.setTestName(analysis.getTest() != null ? analysis.getTest().getName() : null);
            item.setResultValue(result.getValue());
            item.setQcEvaluationDetail(result.getQcEvaluationDetail());
            failures.add(item);
        }
        return failures;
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
}
