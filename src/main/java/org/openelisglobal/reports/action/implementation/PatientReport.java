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
 * <p>Copyright (C) CIRG, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.reports.action.implementation;

import jakarta.annotation.PostConstruct;
import java.sql.Date;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.PersonAddressService;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.address.valueholder.PersonAddress;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.internationalization.UiMessages;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.patient.action.bean.PatientSearch;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.service.PatientServiceImpl;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.referral.service.ReferralReasonService;
import org.openelisglobal.referral.service.ReferralResultService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralResult;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.reports.action.implementation.reportBeans.ReportComponentLine;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.reports.form.ReportForm.DateType;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimit.valueholder.ResultLimitSelection;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideReasonCode;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.override.valueholder.SampleOrderOverride;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.util.AccessionNumberUtil;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sample.valueholder.SampleAdditionalField.AdditionalFieldName;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleorganization.service.SampleOrganizationService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.context.i18n.LocaleContextHolder;

public abstract class PatientReport extends Report {

    private static String ADDRESS_DEPT_ID;
    private static String ADDRESS_COMMUNE_ID;
    protected String currentContactInfo = "";
    protected String currentSiteInfo = "";

    protected SampleHumanService sampleHumanService = SpringContext.getBean(SampleHumanService.class);
    protected DictionaryService dictionaryService = SpringContext.getBean(DictionaryService.class);
    protected SampleService sampleService = SpringContext.getBean(SampleService.class);
    protected PatientService patientService = SpringContext.getBean(PatientService.class);
    protected PersonService personService = SpringContext.getBean(PersonService.class);
    protected ProviderService providerService = SpringContext.getBean(ProviderService.class);
    protected TestService testService = SpringContext.getBean(TestService.class);
    protected ReferralReasonService referralReasonService = SpringContext.getBean(ReferralReasonService.class);
    protected ReferralService referralService = SpringContext.getBean(ReferralService.class);
    protected ReferralResultService referralResultService = SpringContext.getBean(ReferralResultService.class);
    protected ObservationHistoryService observationService = SpringContext.getBean(ObservationHistoryService.class);
    protected AnalysisService analysisService = SpringContext.getBean(AnalysisService.class);
    protected NoteService noteService = SpringContext.getBean(NoteService.class);
    protected PersonAddressService addressService = SpringContext.getBean(PersonAddressService.class);
    protected AddressPartService addressPartService = SpringContext.getBean(AddressPartService.class);
    protected OrganizationService organizationService = SpringContext.getBean(OrganizationService.class);
    protected SampleOrganizationService sampleOrganizationService = SpringContext
            .getBean(SampleOrganizationService.class);
    protected UserService userService = SpringContext.getBean(UserService.class);;
    private Set<String> reportUserTestIds;
    private List<String> handledOrders;
    private List<Analysis> updatedAnalysis = new ArrayList<>();

    private String lowerNumber;
    private String upperNumber;
    protected String STNumber = null;
    protected String subjectNumber = null;
    protected String healthRegion = null;
    protected String healthDistrict = null;
    protected String patientName = null;
    protected String patientDOB = null;
    protected String currentConclusion = null;

    protected String patientDept = null;
    protected String patientCommune = null;

    protected Provider currentProvider;
    protected Analysis currentAnalysis;
    protected String reportReferralResultValue;
    protected List<ClinicalPatientData> reportItems;
    protected String completionDate;
    protected Sample currentSample;
    protected Patient currentPatient;
    /**
     * The no-patient decision of the current sample when it has no patient: an
     * order taken without one on purpose (OGC-1239). Null otherwise.
     */
    protected SampleOrderOverride currentNoPatientDecision;
    protected Boolean onlyResultsForReportBySite = false;

    protected static final NoteType[] FILTER = { NoteType.EXTERNAL, NoteType.REJECTION_REASON,
            NoteType.NON_CONFORMITY };
    protected Map<String, Boolean> sampleCompleteMap;
    protected Map<String, Boolean> sampleCorrectedMap;

    @PostConstruct
    private void initialize() {
        List<AddressPart> partList = addressPartService.getAll();
        for (AddressPart part : partList) {
            if ("department".equals(part.getPartName())) {
                ADDRESS_DEPT_ID = part.getId();
            } else if ("commune".equals(part.getPartName())) {
                ADDRESS_COMMUNE_ID = part.getId();
            }
        }
    }

    protected abstract String getReportNameForParameterPage();

    protected abstract void postSampleBuild();

    protected abstract void createReportItems();

    protected abstract void setReferredResult(ClinicalPatientData data, Result result);

    protected boolean appendUOMToRange() {
        return true;
    }

    protected boolean augmentResultWithFlag() {
        return true;
    }

    protected boolean useReportingDescription() {
        return true;
    }

    /**
     * The analyses of one sample that the report's reader may see, keeping only
     * tests in their Reports lab units.
     *
     * <p>
     * The set of allowed tests is resolved once per report rather than once per
     * sample: resolving it re-reads every test in the reader's lab units, so a
     * patient with hundreds of samples read the whole catalogue hundreds of times
     * and the report took minutes, long past the point where the browser gives up.
     * A report instance serves a single request, so the set cannot go stale within
     * one run.
     */
    protected Set<String> reportedMicroCases = new HashSet<>();

    protected List<Analysis> includeIssuedMicrobiologyAnalyses(List<Analysis> analyses) {
        var combined = new ArrayList<>(analyses);
        for (var anchor : microbiologyReports().issuedAnalysesForSample(currentSample.getId()))
            if (combined.stream().noneMatch(a -> a.getId().equals(anchor.getId())))
                combined.add(anchor);
        return combined;
    }

    protected org.openelisglobal.microbiology.service.MicroPatientReportService microbiologyReports() {
        return SpringContext.getBean(org.openelisglobal.microbiology.service.MicroPatientReportService.class);
    }

    protected ClinicalPatientData buildMicrobiologyPatientData(
            org.openelisglobal.microbiology.form.MicroPatientReportForm report, boolean hasParentResult) {
        String key = convertToAlphaNumericDisplay(currentSample);
        Boolean completeBefore = sampleCompleteMap.get(key);
        ClinicalPatientData data = buildClinicalPatientData(hasParentResult);
        sampleCompleteMap.put(key, Boolean.TRUE.equals(completeBefore) && !"PRELIMINARY".equals(report.releaseType));
        data.setMicrobiologyRows(org.openelisglobal.microbiology.service.MicroPatientReportRows.of(report));
        data.setTestSection(report.labUnitName);
        data.setSectionSortOrder(SpringContext.getBean(org.openelisglobal.test.service.TestSectionService.class)
                .get(report.labUnitId).getSortOrderInt());
        data.setPanel(null);
        data.setPanelName(null);
        data.setParentResult(null);
        data.setNote(null);
        return data;
    }

    protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
        if (analyses == null) {
            return new ArrayList<>();
        }
        if (reportUserTestIds == null) {
            reportUserTestIds = userService.getTestIdsInUserLabUnits(systemUserId, Constants.ROLE_REPORTS);
        }
        List<Analysis> allowed = new ArrayList<>(analyses.size());
        var microReports = SpringContext
                .getBean(org.openelisglobal.microbiology.service.MicroPatientReportService.class);
        for (Analysis analysis : analyses) {
            Boolean caseAccess = microReports.mayReportAnalysis(analysis.getId(), systemUserId);
            if (caseAccess != null ? caseAccess
                    : analysis.getTest() != null && reportUserTestIds.contains(analysis.getTest().getId())) {
                allowed.add(analysis);
            }
        }
        return allowed;
    }

    protected String convertToAlphaNumericDisplay(Sample currentSample) {
        String accessionNumber = sampleService.getAccessionNumber(currentSample);
        if (AccessionFormat.ALPHANUM.toString()
                .equals(ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat))) {
            return AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(accessionNumber);
        }
        return accessionNumber;
    }

    /**
     * A referred test's row takes the order's details from the row of the test it
     * was referred from: patient, site, dates and the order's own identifiers.
     */
    protected void copyParentData(ClinicalPatientData data, ClinicalPatientData parentData) {
        data.setContactInfo(parentData.getContactInfo());
        data.setSiteInfo(parentData.getSiteInfo());
        data.setReceivedDate(parentData.getReceivedDate());
        data.setDob(parentData.getDob());
        data.setAge(parentData.getAge());
        data.setGender(parentData.getGender());
        data.setNationalId(parentData.getNationalId());
        data.setPatientName(parentData.getPatientName());
        data.setFirstName(parentData.getFirstName());
        data.setLastName(parentData.getLastName());
        data.setDept(parentData.getDept());
        data.setCommune(parentData.getCommune());
        data.setStNumber(parentData.getStNumber());
        data.setSubjectNumber(parentData.getSubjectNumber());
        data.setBillingNumber(parentData.getBillingNumber());
        data.setLabOrderType(parentData.getLabOrderType());
        data.setOrderDate(parentData.getOrderDate());
        data.setContactTracingIndexName(parentData.getContactTracingIndexName());
        data.setContactTracingIndexRecordNumber(parentData.getContactTracingIndexRecordNumber());
        data.setAccessionNumber(parentData.getAccessionNumber());
    }

    public void setRequestParameters(ReportForm form) {
        form.setReportName(getReportNameForParameterPage());

        form.setUsePatientSearch(true);
        form.setPatientSearch(new PatientSearch());
        form.getPatientSearch().setDefaultHeader(false);
        form.setUseAccessionDirect(Boolean.TRUE);
        form.setUseHighAccessionDirect(Boolean.TRUE);
        form.setUseSiteSearch(true);
        form.setReferringSiteList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.SAMPLE_PATIENT_REFERRING_CLINIC));
    }

    @Override
    public void initializeReport(ReportForm form) {
        super.initializeReport();
        errorFound = false;

        lowerNumber = form.getAccessionDirectNoSuffix();
        upperNumber = form.getHighAccessionDirectNoSuffix();

        handledOrders = new ArrayList<>();

        createReportParameters();

        boolean valid;
        List<Sample> reportSampleList = new ArrayList<>();

        if (form.getAnalysisIds() != null && form.getAnalysisIds().size() > 0) {
            reportSampleList = findReportSamples(form.getAnalysisIds());
        } else if (!GenericValidator.isBlankOrNull(lowerNumber) || !GenericValidator.isBlankOrNull(upperNumber)) {
            valid = validateAccessionNumbers();
            if (valid) {
                reportSampleList = findReportSamples(lowerNumber, upperNumber);
            }
        } else if (!GenericValidator.isBlankOrNull(form.getSelPatient())) {
            List<Patient> patientList = new ArrayList<>();
            valid = findPatientById(form.getSelPatient(), patientList);
            if (valid) {
                reportSampleList = findReportSamplesForReportPatient(patientList);
            }
        } else if (!GenericValidator.isBlankOrNull(form.getPatientNumberDirect())) {
            List<Patient> patientList = new ArrayList<>();
            valid = findPatientByPatientNumber(form.getPatientNumberDirect(), patientList);

            if (valid) {
                reportSampleList = findReportSamplesForReportPatient(patientList);
            }
        } else if (!GenericValidator.isBlankOrNull(form.getReferringSiteId())) {
            if (GenericValidator.isBlankOrNull(form.getUpperDateRange())
                    && !GenericValidator.isBlankOrNull(form.getLowerDateRange())) {
                form.setUpperDateRange(form.getLowerDateRange());
            }
            if (!GenericValidator.isBlankOrNull(form.getUpperDateRange())
                    && !GenericValidator.isBlankOrNull(form.getLowerDateRange())) {
                onlyResultsForReportBySite = form.isOnlyResults();
                reportSampleList = findReportSamplesForSite(form.getReferringSiteId(),
                        form.getReferringSiteDepartmentId(), form.isOnlyResults(), form.getDateType(),
                        form.getLowerDateRange(), form.getUpperDateRange());
            }
        }

        sampleCompleteMap = new HashMap<>();
        sampleCorrectedMap = new HashMap<>();
        initializeReportItems();

        if (reportSampleList.isEmpty()) {
            add1LineErrorMessage("report.error.message.noPrintableItems");
        } else {

            for (Sample sample : reportSampleList) {
                currentSample = sample;
                handledOrders.add(sample.getId());
                sampleCompleteMap.put(convertToAlphaNumericDisplay(sample), Boolean.TRUE);
                findCompletionDate();
                findPatientFromSample();
                findNoPatientDecision();
                if (!hasSubject()) {
                    continue;
                }
                findContactInfo();
                findPatientInfo();
                createReportItems();
            }
            if (reportItems.size() == 0) {
                add1LineErrorMessage("report.error.message.noPrintableItems");
            } else {
                postSampleBuild();
                // OGC-686: after the last report item, so the test set is complete.
                // Not in postSampleBuild — that is abstract in five subclasses.
                addAccreditationParameters();
            }
        }

        if (!updatedAnalysis.isEmpty()) {
            try {
                analysisService.updateAllNoAuditTrail(updatedAnalysis);
                // for (Analysis analysis : updatedAnalysis) {
                // analysisService.update(analysis, true);
                // }

            } catch (LIMSRuntimeException e) {
                LogEvent.logError(e);
            }
        }
    }

    private List<Sample> findReportSamplesForSite(String referringSiteId, String referringSiteDepartmentId,
            boolean onlyResults, DateType dateType, String lowerDateRange, String upperDateRange) {
        List<Sample> sampleList = new ArrayList<>();
        String sampleRequesterOrgId = GenericValidator.isBlankOrNull(referringSiteDepartmentId) ? referringSiteId
                : referringSiteDepartmentId;

        if (DateType.ORDER_DATE.equals(dateType)) {
            sampleList = sampleService.getSamplesForSiteBetweenOrderDates(sampleRequesterOrgId,
                    DateUtil.convertStringDateToLocalDate(lowerDateRange),
                    DateUtil.convertStringDateToLocalDate(upperDateRange));
        } else {
            List<Analysis> analysises = analysisService.getAnalysisForSiteBetweenResultDates(sampleRequesterOrgId,
                    DateUtil.convertStringDateToLocalDate(lowerDateRange),
                    DateUtil.convertStringDateToLocalDate(upperDateRange));
            sampleList = sampleService
                    .getSamplesByAnalysisIds(analysises.stream().map(e -> e.getId()).collect(Collectors.toList()));
        }

        if (onlyResults) {
            Set<String> analysisStatusIds = new HashSet<>();
            analysisStatusIds.add(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized));
            sampleList = sampleList.stream().filter(
                    e -> (analysisService.getAnalysesBySampleIdAndStatusId(e.getId(), analysisStatusIds).size() > 0
                            || !SpringContext
                                    .getBean(org.openelisglobal.microbiology.service.MicroPatientReportService.class)
                                    .issuedAnalysesForSample(e.getId()).isEmpty()))
                    .collect(Collectors.toList());
        }

        return sampleList;
    }

    private boolean findPatientById(String patientId, List<Patient> patientList) {
        patientList.add(patientService.get(patientId));
        return !patientList.isEmpty();
    }

    private void findCompletionDate() {
        Date date = sampleService.getCompletedDate(currentSample);
        completionDate = date == null ? null : DateUtil.convertSqlDateToStringDate(date);
    }

    /**
     * The current order's patient department and commune. They are cleared first,
     * so an order with no patient, printed after one with a patient in the same
     * run, does not carry that patient's address (OGC-1239 review).
     */
    private void findPatientInfo() {
        patientDept = "";
        patientCommune = "";
        if (patientService.getPerson(currentPatient) == null) {
            return;
        }

        if (ADDRESS_DEPT_ID != null) {
            PersonAddress deptAddress = addressService
                    .getByPersonIdAndPartId(patientService.getPerson(currentPatient).getId(), ADDRESS_DEPT_ID);

            if (deptAddress != null && !GenericValidator.isBlankOrNull(deptAddress.getValue())) {
                patientDept = dictionaryService.getDictionaryById(deptAddress.getValue()).getDictEntry();
            }
        }

        if (ADDRESS_COMMUNE_ID != null) {
            PersonAddress deptAddress = addressService
                    .getByPersonIdAndPartId(patientService.getPerson(currentPatient).getId(), ADDRESS_COMMUNE_ID);

            if (deptAddress != null) {
                patientCommune = deptAddress.getValue();
            }
        }
    }

    private void findContactInfo() {
        currentContactInfo = "";
        currentSiteInfo = "";
        currentProvider = null;

        // sampleService.getOrganizationRequester(currentSample);
        Organization referringOrg = sampleService.getOrganizationRequester(currentSample,
                TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
        Organization referringDepartmentOrg = sampleService.getOrganizationRequester(currentSample,
                TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID);

        currentSiteInfo += referringOrg == null ? "" : referringOrg.getOrganizationName();
        currentSiteInfo += "|" + (referringDepartmentOrg == null ? "" : referringDepartmentOrg.getOrganizationName());

        // Person person = sampleService.getPersonRequester(currentSample);
        Person person = (ObjectUtils.isNotEmpty(sampleHumanService.getProviderForSample(currentSample)))
                ? sampleHumanService.getProviderForSample(currentSample).getPerson()
                : null;

        if (person != null) {
            PersonService personService = SpringContext.getBean(PersonService.class);
            currentContactInfo = personService.getLastFirstName(person);
            currentProvider = providerService.getProviderByPerson(person);
        }
    }

    private boolean findPatientByPatientNumber(String patientNumber, List<Patient> patientList) {
        PatientIdentityService patientIdentityService = SpringContext.getBean(PatientIdentityService.class);
        patientList.addAll(patientService.getPatientsByNationalId(patientNumber));

        if (patientList.isEmpty()) {
            List<PatientIdentity> identities = patientIdentityService.getPatientIdentitiesByValueAndType(patientNumber,
                    PatientServiceImpl.getPatientSTIdentity());

            if (identities.isEmpty()) {
                identities = patientIdentityService.getPatientIdentitiesByValueAndType(patientNumber,
                        PatientServiceImpl.getPatientSubjectIdentity());
            }

            if (!identities.isEmpty()) {

                for (PatientIdentity patientIdentity : identities) {
                    String reportPatientId = patientIdentity.getPatientId();
                    Patient patient = new Patient();
                    patient.setId(reportPatientId);
                    patientService.getData(patient);
                    patientList.add(patient);
                }
            }
        }

        return !patientList.isEmpty();
    }

    private List<Sample> findReportSamplesForReportPatient(List<Patient> patientList) {
        List<Sample> sampleList = new ArrayList<>();
        for (Patient searchPatient : patientList) {
            sampleList.addAll(sampleHumanService.getSamplesForPatient(searchPatient.getId()));
        }

        return sampleList;
    }

    private boolean validateAccessionNumbers() {

        if (GenericValidator.isBlankOrNull(lowerNumber) && GenericValidator.isBlankOrNull(upperNumber)) {
            add1LineErrorMessage("report.error.message.noParameters");
            return false;
        }

        if (GenericValidator.isBlankOrNull(lowerNumber)) {
            lowerNumber = upperNumber;
        } else if (GenericValidator.isBlankOrNull(upperNumber)) {
            upperNumber = lowerNumber;
        }

        if (lowerNumber.length() != upperNumber.length()
                || !(isInCurrentFormat(lowerNumber) && isInCurrentFormat(upperNumber)
                        || isRecordedLabNumber(lowerNumber) && isRecordedLabNumber(upperNumber))) {
            add1LineErrorMessage("report.error.message.accession.not.valid");
            return false;
        }

        if (lowerNumber.compareToIgnoreCase(upperNumber) > 0) {
            String temp = upperNumber;
            upperNumber = lowerNumber;
            lowerNumber = temp;
        }

        return true;
    }

    private boolean isInCurrentFormat(String labNumber) {
        return AccessionNumberUtil.correctFormat(labNumber,
                false) == IAccessionNumberValidator.ValidationResults.SUCCESS;
    }

    /**
     * Orders keep the lab number they were given, so a number in a format the site
     * no longer uses is still a valid search when an order holds it.
     */
    private boolean isRecordedLabNumber(String labNumber) {
        return sampleService.getSampleByAccessionNumber(labNumber) != null;
    }

    private List<Sample> findReportSamples(String lowerNumber, String upperNumber) {
        List<Sample> sampleList = sampleService.getSamplesByAccessionRange(lowerNumber, upperNumber);
        return sampleList == null ? new ArrayList<>() : sampleList;
    }

    private List<Sample> findReportSamples(List<String> analysisIds) {
        List<Sample> sampleList = sampleService.getSamplesByAnalysisIds(analysisIds);
        return sampleList == null ? new ArrayList<>() : sampleList;
    }

    protected void findPatientFromSample() {
        Patient patient = sampleHumanService.getPatientForSample(currentSample);

        if (patient == null) {
            STNumber = null;
            patientDOB = null;
            currentPatient = null;
            return;
        }

        if (currentPatient == null || !patient.getId().equals(patientService.getPatientId(currentPatient))) {
            STNumber = null;
            patientDOB = null;
            patientService = SpringContext.getBean(PatientService.class);
            personService.getData(patient.getPerson());
            currentPatient = patient;
        }
    }

    @Override
    protected void createReportParameters() {
        super.createReportParameters();
        reportParameters.put("siteId", ConfigurationProperties.getInstance().getPropertyValue(Property.SiteCode));
        reportParameters.put("headerName", getHeaderName());
        if (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.configurationName, "Haiti LNSP")) {
            reportParameters.put("useSTNumber", Boolean.FALSE);
        } else {
            reportParameters.put("useSTNumber", Boolean.TRUE);
        }
        if (ConfigurationProperties.getInstance().isCaseInsensitivePropertyValueEqual(Property.configurationName,
                "CI LNSP")
                || ConfigurationProperties.getInstance().isCaseInsensitivePropertyValueEqual(Property.configurationName,
                        "CI IPCI")
                || ConfigurationProperties.getInstance().isCaseInsensitivePropertyValueEqual(Property.configurationName,
                        "CI_REGIONAL")
                || ConfigurationProperties.getInstance().isCaseInsensitivePropertyValueEqual(Property.configurationName,
                        "RETROCI")
                || ConfigurationProperties.getInstance().isCaseInsensitivePropertyValueEqual(Property.configurationName,
                        "CI_GENERAL")) {
            reportParameters.put("useBillingNumber", Boolean.TRUE);
        } else {
            reportParameters.put("useBillingNumber", Boolean.FALSE);
        }
        if (Boolean.valueOf(ConfigurationProperties.getInstance().getPropertyValue(Property.CONTACT_TRACING))) {
            reportParameters.put("useContactTracing", Boolean.TRUE);
        } else {
            reportParameters.put("useContactTracing", Boolean.FALSE);
        }
    }

    protected abstract String getHeaderName();

    protected String getPatientDOB(Patient patient) {
        if (patientDOB == null) {
            patientDOB = patientService.getBirthdayForDisplay(patient);
        }

        return patientDOB;
    }

    protected String getLazyPatientIdentity(Patient patient, String identity, String id) {
        if (identity == null) {
            identity = " ";
            List<PatientIdentity> identities = patientService.getIdentityList(patient);
            for (PatientIdentity patientIdentity : identities) {
                if (patientIdentity.getIdentityTypeId().equals(id)) {
                    identity = patientIdentity.getIdentityData();
                    break;
                }
            }
        }

        return identity;
    }

    /**
     * Looks up the no-patient decision of the current sample when it has no
     * patient, so an order taken without one prints instead of being skipped.
     */
    protected void findNoPatientDecision() {
        currentNoPatientDecision = currentPatient != null || currentSample == null ? null
                : SpringContext.getBean(SampleOrderOverrideService.class)
                        .findBySampleIdAndType(Long.valueOf(currentSample.getId()), OverrideType.NO_PATIENT)
                        .orElse(null);
    }

    /**
     * Whether the current sample is reported: it has a patient, or it was taken
     * without one on purpose. Any other sample without a patient (an environmental
     * one) has no patient report.
     */
    protected boolean hasSubject() {
        return currentPatient != null || currentNoPatientDecision != null;
    }

    /**
     * The screens' labels in the reader's language, for what the report prints as
     * the screens show it: every language the interface ships, and a site's
     * reworded labels.
     */
    private static UiMessages screenLabels() {
        return UiMessages.cached(LocaleContextHolder.getLocale());
    }

    /**
     * What stands in for the patient's name on an order taken without one, in the
     * words of the tag the order screens show: "No patient (EQA)" for an EQA panel,
     * otherwise "No patient" with the reason the user recorded. A decision saved
     * without a reason stores its code as the reason, which is not printed as if
     * typed.
     */
    static String noPatientName(SampleOrderOverride decision, UiMessages labels) {
        if (decision.getReasonCode() == OverrideReasonCode.EQA) {
            return labels.get("order.noPatient.badge.eqa");
        }
        String reason = decision.getReason() == null ? "" : decision.getReason().trim();
        boolean typed = !reason.isEmpty()
                && (decision.getReasonCode() == null || !reason.equals(decision.getReasonCode().name()));
        String label = labels.get("order.noPatient.badge");
        return typed ? label + ": " + reason : label;
    }

    protected void setPatientName(ClinicalPatientData data) {
        if (currentPatient == null && currentNoPatientDecision != null) {
            data.setPatientName(noPatientName(currentNoPatientDecision, screenLabels()));
            return;
        }
        data.setPatientName(patientService.getLastFirstName(currentPatient));
        data.setFirstName(patientService.getFirstName(currentPatient));
        data.setLastName(patientService.getLastName(currentPatient));
    }

    protected void reportResultAndConclusion(ClinicalPatientData data) {
        List<Result> resultList = analysisService.getResults(currentAnalysis);

        Test test = analysisService.getTest(currentAnalysis);
        // OGC-686: the one place every printed analysis of this family passes
        // through with its test in hand. The recorder filters to claimable statuses
        // itself.
        recordAccreditationCandidate(currentAnalysis, test);
        NoteService noteService = SpringContext.getBean(NoteService.class);
        String note = withRangeNotAppliedNote(
                noteService.getNotesAsString(currentAnalysis, true, true, "<br/>", FILTER, true), resultList);
        if (note != null) {
            data.setNote(note);
        }
        data.setTestSection(analysisService.getTestSection(currentAnalysis).getLocalizedName());
        data.setTestSortOrder(GenericValidator.isBlankOrNull(test.getSortOrder()) ? Integer.MAX_VALUE
                : Integer.parseInt(test.getSortOrder()));
        data.setSectionSortOrder(test.getTestSection().getSortOrderInt());

        if (SpringContext.getBean(IStatusService.class).matches(analysisService.getStatusId(currentAnalysis),
                AnalysisStatus.Canceled)) {
            data.setResult(MessageUtil.getMessage("report.test.status.canceled"));
        } else if (currentAnalysis.isReferredOut() && !reportsReferredTestFromItsOwnResults(test)) {
            setReferredOutResult(data);
            return;
            /*
             * Not sure which rules this would support -- above statement was conditional on
             * no patient alerts if( noResults( resultList ) ){ data.setResult(
             * MessageUtil.getMessage( "report.test.status.referredOut" ) ); }else{
             * setAppropriateResults( resultList, data ); setReferredResult( data,
             * resultList.get( 0 ) ); setNormalRange( data, test, resultList.get( 0 ) ); }
             */
        } else if (!SpringContext.getBean(IStatusService.class).matches(analysisService.getStatusId(currentAnalysis),
                AnalysisStatus.Finalized)
                && !(SpringContext.getBean(IStatusService.class).matches(analysisService.getStatusId(currentAnalysis),
                        AnalysisStatus.TechnicalRejected)
                        && ConfigurationProperties.getInstance().isPropertyValueEqual(
                                ConfigurationProperties.Property.VALIDATE_REJECTED_TESTS, "false"))) {

            if (sampleCompleteMap != null) {
                sampleCompleteMap.put(convertToAlphaNumericDisplay(currentSample), Boolean.FALSE);
            }
            List<TestResultComponent> activeComponents = SpringContext.getBean(TestResultComponentService.class)
                    .getActiveComponentsByTestId(test.getId());
            if (activeComponents.size() > 1 && SpringContext.getBean(IStatusService.class)
                    .matches(analysisService.getStatusId(currentAnalysis), AnalysisStatus.TechnicalAcceptance)) {
                buildMultiComponentRow(resultList, activeComponents, data, true);
            } else {
                setEmptyResult(data);
            }
        } else {
            if (resultList.isEmpty()) {
                setEmptyResult(data);
            } else {
                boolean perComponent = setAppropriateResults(resultList, data);
                Result result = resultList.get(0);
                setCorrectedStatus(result, data);
                data.setFinishDate(analysisService.getCompletedDateForDisplay(currentAnalysis));
                if (!perComponent) {
                    setNormalRange(data, test, result);
                    data.setResult(getAugmentedResult(data, result));
                    data.setAlerts(getResultFlag(result, null, data));
                }
            }
        }

        data.setParentResult(currentAnalysis.getParentResult());
        data.setConclusion(currentConclusion);
    }

    protected void setReferredOutResult(ClinicalPatientData data) {
        data.setResult(MessageUtil.getMessage("report.test.status.inProgress"));
    }

    protected boolean reportsReferredTestFromItsOwnResults(Test test) {
        return false;
    }

    protected static boolean hasSeveralComponents(Test test) {
        return SpringContext.getBean(TestResultComponentService.class).getActiveComponentsByTestId(test.getId())
                .size() > 1;
    }

    /**
     * A result that came back from a reference laboratory prints on the patient
     * report like any other, so the clinician has the value, but the report has to
     * say who produced it. Returns the row's note with that attribution appended.
     */
    protected String noteWithReferralAttribution(String note, Referral referral) {
        if (referral == null || referral.getOrganization() == null) {
            return note;
        }
        String labName = referral.getOrganization().getOrganizationName();
        if (GenericValidator.isBlankOrNull(labName)) {
            return note;
        }
        // The note prints through Jasper's styled-text parser, which reads '<' and
        // '&' as markup.
        String attribution = MessageUtil.getMessage("report.referral.performedBy") + " "
                + labName.replace("&", "&amp;").replace("<", "&lt;");
        return GenericValidator.isBlankOrNull(note) ? attribution : note + "<br/>" + attribution;
    }

    protected void setEmptyResult(ClinicalPatientData data) {
        data.setResult(MessageUtil.getMessage("report.test.status.inProgress"));
    }

    private void setCorrectedStatus(Result result, ClinicalPatientData data) {
        if (currentAnalysis.isCorrectedSincePatientReport() && !GenericValidator.isBlankOrNull(result.getValue())) {
            data.setCorrectedResult(true);
            data.setContactInfo(currentContactInfo);
            sampleCorrectedMap.put(convertToAlphaNumericDisplay(currentSample), true);
            currentAnalysis.setCorrectedSincePatientReport(false);
            updatedAnalysis.add(currentAnalysis);
        }
    }

    private void setNormalRange(ClinicalPatientData data, Test test, Result result) {
        String uom = getUnitOfMeasure(test);
        data.setTestRefRange(addIfNotEmpty(getRange(result), appendUOMToRange() ? uom : null));
        data.setUom(uom);
    }

    private String formatPatientReportResult(Result result) {
        return formatPatientReportResult(result, true);
    }

    private String formatPatientReportResult(Result result, boolean allowCalculatedLog) {
        if (!"N".equals(result.getResultType()) && !"A".equals(result.getResultType())) {
            return SpringContext.getBean(ResultService.class).formatResultForDisplay(result, true);
        }
        TestResultComponent component = result.getTestResult() == null
                || result.getTestResult().getComponentId() == null ? null
                        : SpringContext.getBean(TestResultComponentService.class)
                                .get(result.getTestResult().getComponentId());
        if (component == null && result.getAnalysis() != null && result.getAnalysis().getTest() != null) {
            component = SpringContext.getBean(TestResultComponentService.class)
                    .getActiveComponentsByTestId(result.getAnalysis().getTest().getId()).stream()
                    .filter(TestResultComponent::getIsPrimary).findFirst().orElse(null);
        }
        if ("A".equals(result.getResultType())
                && (!allowCalculatedLog || component == null || !component.getDisplayLog10())) {
            return SpringContext.getBean(ResultService.class).formatResultForDisplay(result, true);
        }
        return org.openelisglobal.reports.action.implementation.reportBeans.NumericReportDisplay.format(result,
                allowCalculatedLog && component != null && component.getDisplayLog10());
    }

    private String getAugmentedResult(ClinicalPatientData data, Result result) {
        String resultValue = data.getResult();
        return resultValue + (augmentResultWithFlag() ? getResultFlag(result, null) : "");
    }

    protected String getResultFlag(Result result, String imbed) {
        return getResultFlag(result, imbed, null);
    }

    protected String getResultFlag(Result result, String imbed, ClinicalPatientData data) {
        String flag = "";
        try {
            if (TypeOfTestResultServiceImpl.ResultType.NUMERIC.matches(result.getResultType())
                    && !GenericValidator.isBlankOrNull(result.getValue())) {
                if (result.getMinNormal() != null & result.getMaxNormal() != null
                        && (result.getMinNormal() != 0.0 || result.getMaxNormal() != 0.0)) {
                    double reported = Double.valueOf(StringUtil.getActualNumericValue(result.getValue()));
                    if (reported < result.getMinNormal()) {
                        flag = "B";
                    } else if (reported > result.getMaxNormal()) {
                        flag = "E";
                    }
                }
                String critical = criticalAlertFlag(result);
                if (!GenericValidator.isBlankOrNull(critical)) {
                    flag = critical;
                }
            } else if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())) {
                boolean isAbnormal;

                if (data == null) {
                    ResultService resultResultService = SpringContext.getBean(ResultService.class);
                    isAbnormal = resultResultService.isAbnormalDictionaryResult(result);
                } else {
                    isAbnormal = data.getAbnormalResult();
                }
                if (isAbnormal) {
                    flag = "*";
                }
            }

            if (!GenericValidator.isBlankOrNull(flag)) {
                if (data != null) {
                    data.setAbnormalResult(Boolean.TRUE);
                    data.setFlagCode(flag);
                }
                if (!GenericValidator.isBlankOrNull(imbed)) {
                    return " <b>" + flag + "," + imbed + "</b>";
                } else {
                    return " <b>" + flag + "</b>";
                }
            }
        } catch (NumberFormatException e) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "getResultFlag", e.getMessage());
            // no-op
        }

        if (!GenericValidator.isBlankOrNull(imbed)) {
            return " (<b>" + imbed + "</b>)";
        }

        return "";
    }

    /**
     * Appends the reason no reference range was applied when the patient's sex or
     * birth date is missing and the test has a range that depends on it, or when
     * the order has no patient and every range of the test depends on one, in the
     * words the Results and Validation screens show. Evaluated when the report is
     * built, so recording the missing value later removes it. Every result with a
     * value is checked, since each part of a multi-part test has its own ranges; a
     * part left off the report is skipped, and a reason shared by several parts is
     * given once.
     */
    protected String withRangeNotAppliedNote(String note, List<Result> resultList) {
        if (currentAnalysis == null || !hasSubject() || resultList == null) {
            return note;
        }
        ResultLimitService resultLimitService = SpringContext.getBean(ResultLimitService.class);
        Set<String> reasons = new LinkedHashSet<>();
        for (Result result : resultList) {
            if (result == null || GenericValidator.isBlankOrNull(result.getValue())) {
                continue;
            }
            try {
                if (isLeftOffReport(result)) {
                    continue;
                }
                ResultLimitSelection selection = resultLimitService.selectResultLimitForResult(currentAnalysis, result,
                        currentPatient, null);
                if (selection.isRangeNotApplied()) {
                    reasons.add(screenLabels().get(selection.getReason().getMessageKey()));
                }
            } catch (RuntimeException e) {
                LogEvent.logError("No range-not-applied note for analysis " + currentAnalysis.getId(), e);
            }
        }
        if (reasons.isEmpty()) {
            return note;
        }
        String reason = String.join("<br/>", reasons);
        return GenericValidator.isBlankOrNull(note) ? reason : note + "<br/>" + reason;
    }

    /** A non-primary part flagged not to print (OGC-1127) is not on the report. */
    private boolean isLeftOffReport(Result result) {
        String componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
        if (componentId == null) {
            return false;
        }
        TestResultComponent component = SpringContext.getBean(TestResultComponentService.class).get(componentId);
        return component != null && !component.getIsPrimary() && !component.getShowOnReport();
    }

    /**
     * OGC-1121 — BB / EE mark a value beyond the authored critical bound of the
     * result's own range, the tier the B / E letters cannot express. The result row
     * carries no critical snapshot, so the bound is read from the range the catalog
     * resolves for this analysis and patient today.
     */
    protected String criticalAlertFlag(Result result) {
        if (currentAnalysis == null || result == null) {
            return "";
        }
        try {
            ResultLimit limit = SpringContext.getBean(ResultLimitService.class).getResultLimitForResult(currentAnalysis,
                    result, currentPatient);
            return ResultAlertFlags.criticalLetter(limit, StringUtil.getActualNumericValue(result.getValue()));
        } catch (RuntimeException e) {
            LogEvent.logError("No critical alert flag for analysis " + currentAnalysis.getId() + ", result "
                    + result.getId() + ": the report prints the value without it", e);
            return "";
        }
    }

    protected String getRange(Result result) {
        ResultService resultResultService = SpringContext.getBean(ResultService.class);
        return resultResultService.getDisplayReferenceRange(result, true);
    }

    protected String getUnitOfMeasure(Test test) {
        return (test != null && test.getUnitOfMeasure() != null) ? test.getUnitOfMeasure().getName() : "";
    }

    /**
     * @return true when the row was filled per component, so the caller must not
     *         overwrite the unit and reference range with test-level values
     */
    private boolean setAppropriateResults(List<Result> resultList, ClinicalPatientData data) {
        String reportResult = "";
        if (!resultList.isEmpty()) {

            List<TestResultComponent> activeComponents = SpringContext.getBean(TestResultComponentService.class)
                    .getActiveComponentsByTestId(analysisService.getTest(currentAnalysis).getId());
            if (activeComponents.size() > 1) {
                buildMultiComponentRow(resultList, activeComponents, data);
                return true;
            }

            // If only one result just get it and get out
            if (resultList.size() == 1) {
                Result result = resultList.get(0);
                if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())) {
                    Dictionary dictionary = new Dictionary();
                    dictionary.setId(result.getValue());
                    dictionaryService.getData(dictionary);
                    ResultService resultResultService = SpringContext.getBean(ResultService.class);
                    data.setAbnormalResult(resultResultService.isAbnormalDictionaryResult(result));

                    if (result.getAnalyte() != null && "Conclusion".equals(result.getAnalyte().getAnalyteName())) {
                        currentConclusion = dictionary.getId() != null ? dictionary.getLocalizedName() : "";
                    } else {
                        reportResult = dictionary.getId() != null ? dictionary.getLocalizedName() : "";
                    }
                } else {
                    ResultService resultResultService = SpringContext.getBean(ResultService.class);
                    reportResult = formatPatientReportResult(result);
                    // TODO - how is this used. Selection types can also have
                    // UOM and reference ranges
                    data.setHasRangeAndUOM(
                            TypeOfTestResultServiceImpl.ResultType.NUMERIC.matches(result.getResultType()));
                }
            } else {
                // If multiple results it can be a quantified result, multiple
                // results with quantified other results or it can be a
                // conclusion
                ResultService resultResultService = SpringContext.getBean(ResultService.class);
                Result result = resultList.get(0);

                if (TypeOfTestResultServiceImpl.ResultType.DICTIONARY
                        .matches(resultResultService.getTestType(result))) {
                    data.setAbnormalResult(resultResultService.isAbnormalDictionaryResult(result));
                    List<Result> dictionaryResults = new ArrayList<>();
                    Result quantification = null;
                    for (Result sibResult : resultList) {
                        if (TypeOfTestResultServiceImpl.ResultType.DICTIONARY.matches(sibResult.getResultType())) {
                            dictionaryResults.add(sibResult);
                        } else if (TypeOfTestResultServiceImpl.ResultType.ALPHA.matches(sibResult.getResultType())
                                && sibResult.getParentResult() != null) {
                            quantification = sibResult;
                        }
                    }

                    Dictionary dictionary = new Dictionary();
                    for (Result sibResult : dictionaryResults) {
                        dictionary.setId(sibResult.getValue());
                        dictionaryService.getData(dictionary);
                        if (sibResult.getAnalyte() != null
                                && "Conclusion".equals(sibResult.getAnalyte().getAnalyteName())) {
                            currentConclusion = dictionary.getId() != null ? dictionary.getLocalizedName() : "";
                        } else {
                            reportResult = dictionary.getId() != null ? dictionary.getLocalizedName() : "";
                            if (quantification != null
                                    && quantification.getParentResult().getId().equals(sibResult.getId())) {
                                reportResult += ": " + quantification.getValue();
                            }
                        }
                    }
                } else if (TypeOfTestResultServiceImpl.ResultType
                        .isMultiSelectVariant(resultResultService.getTestType(result))) {
                    Dictionary dictionary = new Dictionary();
                    StringBuilder multiResult = new StringBuilder();

                    Collections.sort(resultList, new Comparator<Result>() {
                        @Override
                        public int compare(Result o1, Result o2) {
                            if (o1.getGrouping() == o2.getGrouping()) {
                                return Integer.parseInt(o1.getId()) - Integer.parseInt(o2.getId());
                            } else {
                                return o1.getGrouping() - o2.getGrouping();
                            }
                        }
                    });

                    Result quantifiedResult = null;
                    for (Result subResult : resultList) {
                        if (TypeOfTestResultServiceImpl.ResultType.ALPHA.matches(subResult.getResultType())) {
                            quantifiedResult = subResult;
                            resultList.remove(subResult);
                            break;
                        }
                    }
                    int currentGrouping = resultList.get(0).getGrouping();
                    for (Result subResult : resultList) {
                        if (subResult.getGrouping() != currentGrouping) {
                            currentGrouping = subResult.getGrouping();
                            multiResult.append("-------\n");
                        }
                        dictionary.setId(subResult.getValue());
                        dictionaryService.getData(dictionary);

                        if (dictionary.getId() != null) {
                            multiResult.append(dictionary.getLocalizedName());
                            if (quantifiedResult != null
                                    && quantifiedResult.getParentResult().getId().equals(subResult.getId())
                                    && !GenericValidator.isBlankOrNull(quantifiedResult.getValue())) {
                                multiResult.append(": ");
                                multiResult.append(quantifiedResult.getValue());
                            }
                            multiResult.append("\n");
                        }
                    }

                    if (multiResult.length() > 1) {
                        // remove last "\n"
                        multiResult.setLength(multiResult.length() - 1);
                    }

                    reportResult = multiResult.toString();
                }
            }
        }
        data.setResult(reportResult);
        return false;
    }

    /**
     * A multi-component analysis reports one labeled line per component, each
     * formatted by its component's own type. Results whose test_result row has no
     * component (legacy rows) belong to the primary component.
     */
    /**
     * Fill a multi-component row: one line per rendered component in the Result
     * cell, and the matching line in the Unit and Reference-value cells. A
     * component carries its own unit, and its own range for the patient's age and
     * sex, this specimen and that component — resolved through the same selection
     * Results Entry and Validation use, so all three agree. A component without a
     * result is left out (OGC-1608), unless the test is not released yet and still
     * waits on the component, a required one: it then prints as in progress.
     */
    private void buildMultiComponentRow(List<Result> resultList, List<TestResultComponent> components,
            ClinicalPatientData data) {
        buildMultiComponentRow(resultList, components, data, false);
    }

    /**
     * @param validatedOnly the analysis is not released yet: its components are
     *                      validated one by one, so a component prints its value
     *                      only once it was validated on its own and otherwise
     *                      prints its own status: awaiting validation with a value,
     *                      in progress without one when the test waits on it
     */
    private void buildMultiComponentRow(List<Result> resultList, List<TestResultComponent> components,
            ClinicalPatientData data, boolean validatedOnly) {
        ResultService resultResultService = SpringContext.getBean(ResultService.class);
        ResultLimitService resultLimitService = SpringContext.getBean(ResultLimitService.class);
        UnitOfMeasureService unitOfMeasureService = SpringContext.getBean(UnitOfMeasureService.class);

        StringBuilder results = new StringBuilder();
        StringBuilder uoms = new StringBuilder();
        StringBuilder ranges = new StringBuilder();
        List<String> alerts = new ArrayList<>();
        List<ReportComponentLine> lines = new ArrayList<>();
        Set<String> awaitedComponentIds = validatedOnly ? requiredComponentsWithoutResult(resultList, components)
                : Set.of();
        for (TestResultComponent component : components) {
            // OGC-1127: a component flagged not to print is omitted from the report.
            // The primary is always kept so the test never renders with no result.
            if (!component.getIsPrimary() && !component.getShowOnReport()) {
                continue;
            }
            List<Result> componentResults = new ArrayList<>();
            for (Result result : resultList) {
                if (belongsToComponent(result, component)) {
                    componentResults.add(result);
                }
            }
            String componentValue = componentResults.isEmpty() ? null
                    : formatComponentResults(component, componentResults, resultResultService,
                            !hasReceivedLog(component, components, resultList));
            String status = null;
            if (GenericValidator.isBlankOrNull(componentValue)) {
                if (!awaitedComponentIds.contains(component.getId())) {
                    continue;
                }
                status = componentInProgressText();
            } else if (validatedOnly
                    && componentResults.stream().noneMatch(result -> result.getValidatedDate() != null)) {
                status = componentAwaitingValidationText();
            }
            if (status != null) {
                results.append(component.getLocalizedLabel()).append(": ").append(status).append("\n");
                uoms.append("\n");
                ranges.append("\n");
                lines.add(new ReportComponentLine(component.getLocalizedLabel(), status, "", "", ""));
                continue;
            }
            Result first = componentResults.get(0);
            ResultLimit limit = resultLimitService.getResultLimitForResult(currentAnalysis, first, currentPatient,
                    component.getId());
            String letter = ResultAlertFlags.componentLetter(limit, first.getResultType(),
                    StringUtil.getActualNumericValue(first.getValue()));
            alerts.add(letter);
            results.append(component.getLocalizedLabel()).append(": ").append(componentValue);
            if (!letter.isEmpty()) {
                results.append(" <b>").append(letter).append("</b>");
            }
            results.append("\n");

            String uom = componentUomName(component, unitOfMeasureService);
            uoms.append(uom).append("\n");

            String reportingDecimalPlaces = first.getTestResult() == null ? null
                    : first.getTestResult().getReportingDecimalPlaces();
            String range = limit == null ? ""
                    : resultLimitService.getDisplayReferenceRange(limit, reportingDecimalPlaces, " - ");
            ranges.append(range).append("\n");
            lines.add(new ReportComponentLine(component.getLocalizedLabel(), componentValue, letter, range, uom));
        }
        data.setComponents(lines);
        trimTrailingNewline(results);
        trimTrailingNewline(uoms);
        trimTrailingNewline(ranges);

        data.setResult(results.toString());
        data.setUom(uoms.toString());
        data.setTestRefRange(ranges.toString());
        data.setHasRangeAndUOM(ranges.length() > 0 || uoms.length() > 0);
        if (alerts.stream().anyMatch(letter -> !letter.isEmpty())) {
            data.setAbnormalResult(Boolean.TRUE);
            data.setAlerts(" <b>" + ResultAlertFlags.ABNORMAL + "</b>");
        }
    }

    /** What a component without a result prints in place of its value. */
    protected String componentInProgressText() {
        return MessageUtil.getMessage("report.test.status.inProgress");
    }

    /**
     * What a component whose value is entered but not validated prints in place of
     * its value.
     */
    protected String componentAwaitingValidationText() {
        return MessageUtil.getMessage("report.test.status.waitingValidation");
    }

    private static void trimTrailingNewline(StringBuilder builder) {
        if (builder.length() > 0) {
            builder.setLength(builder.length() - 1);
        }
    }

    /** A component's own unit of measure, blank when it has none of its own. */
    private String componentUomName(TestResultComponent component, UnitOfMeasureService unitOfMeasureService) {
        if (component.getUomId() == null) {
            return "";
        }
        UnitOfMeasure uom = unitOfMeasureService.getUnitOfMeasureById(component.getUomId());
        return uom == null || uom.getUnitOfMeasureName() == null ? "" : uom.getUnitOfMeasureName();
    }

    private String buildMultiComponentResult(List<Result> resultList, List<TestResultComponent> components) {
        ResultService resultResultService = SpringContext.getBean(ResultService.class);
        StringBuilder reportBuilder = new StringBuilder();
        for (TestResultComponent component : components) {
            // OGC-1127: a component flagged not to print is omitted from the report.
            // The primary is always kept so the test never renders with no result.
            if (!component.getIsPrimary() && !component.getShowOnReport()) {
                continue;
            }
            List<Result> componentResults = new ArrayList<>();
            for (Result result : resultList) {
                if (result.getParentResult() != null) {
                    continue;
                }
                String componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
                if (componentId == null ? component.getIsPrimary() : component.getId().equals(componentId)) {
                    componentResults.add(result);
                }
            }
            if (componentResults.isEmpty()) {
                continue;
            }
            String componentValue = formatComponentResults(component, componentResults, resultResultService,
                    !hasReceivedLog(component, components, resultList));
            if (GenericValidator.isBlankOrNull(componentValue)) {
                continue;
            }
            reportBuilder.append(component.getLocalizedLabel()).append(": ").append(componentValue).append("\n");
        }
        if (reportBuilder.length() > 0) {
            reportBuilder.setLength(reportBuilder.length() - 1);
        }
        return reportBuilder.toString();
    }

    private boolean hasReceivedLog(TestResultComponent component, List<TestResultComponent> components,
            List<Result> results) {
        String sourceCode = component.getLog10SourceComponentCode();
        if (sourceCode == null) {
            return false;
        }
        return components.stream().filter(source -> sourceCode.equals(source.getCode()))
                .anyMatch(source -> results.stream().anyMatch(result -> belongsToComponent(result, source)
                        && !GenericValidator.isBlankOrNull(result.getEnteredValue())));
    }

    /**
     * The required components the test still waits on (OGC-1608), as Results Entry
     * and Validation decide it.
     */
    private Set<String> requiredComponentsWithoutResult(List<Result> resultList, List<TestResultComponent> components) {
        if (components.isEmpty()) {
            return Set.of();
        }
        Map<String, String> componentResults = new HashMap<>();
        for (TestResultComponent component : components) {
            resultList.stream()
                    .filter(result -> belongsToComponent(result, component)
                            && !GenericValidator.isBlankOrNull(result.getValue()))
                    .findFirst().ifPresent(result -> componentResults.put(component.getId(), result.getValue()));
        }
        return SpringContext.getBean(TestResultComponentService.class)
                .getRequiredComponentsWithoutResult(components.get(0).getTestId(), componentResults).stream()
                .map(TestResultComponent::getId).collect(Collectors.toSet());
    }

    private boolean belongsToComponent(Result result, TestResultComponent component) {
        if (result.getParentResult() != null) {
            return false;
        }
        // Legacy results without a component association belong to the primary,
        // both when printed and when deciding whether a received log is present.
        String componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
        return componentId == null ? component.getIsPrimary() : component.getId().equals(componentId);
    }

    private String formatComponentResults(TestResultComponent component, List<Result> componentResults,
            ResultService resultResultService, boolean allowCalculatedLog) {
        if (TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(component.getResultType())) {
            Collections.sort(componentResults, new Comparator<Result>() {
                @Override
                public int compare(Result o1, Result o2) {
                    if (o1.getGrouping() == o2.getGrouping()) {
                        return Integer.parseInt(o1.getId()) - Integer.parseInt(o2.getId());
                    }
                    return o1.getGrouping() - o2.getGrouping();
                }
            });
            Map<Integer, List<String>> namesByGroup = new LinkedHashMap<>();
            for (Result result : componentResults) {
                Dictionary dictionary = new Dictionary();
                dictionary.setId(result.getValue());
                dictionaryService.getData(dictionary);
                if (dictionary.getId() != null) {
                    namesByGroup.computeIfAbsent(result.getGrouping(), k -> new ArrayList<>())
                            .add(dictionary.getLocalizedName());
                }
            }
            List<String> groups = new ArrayList<>();
            for (List<String> names : namesByGroup.values()) {
                groups.add(String.join(", ", names));
            }
            if (groups.isEmpty()) {
                return "";
            }
            if (TypeOfTestResultServiceImpl.ResultType.CASCADING_MULTISELECT.matches(component.getResultType())) {
                return "[ " + String.join(" ] [ ", groups) + " ]";
            }
            return String.join(", ", groups);
        }

        Result result = componentResults.get(0);
        if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())) {
            Dictionary dictionary = new Dictionary();
            dictionary.setId(result.getValue());
            dictionaryService.getData(dictionary);
            return dictionary.getId() != null ? dictionary.getLocalizedName() : "";
        }
        return formatPatientReportResult(result, allowCalculatedLog);
    }

    protected void setCollectionTime(Set<SampleItem> sampleSet, List<ClinicalPatientData> currentSampleReportItems,
            boolean addAccessionNumber) {
        StringBuilder buffer = new StringBuilder();
        boolean firstItem = true;
        for (SampleItem sampleItem : sampleSet) {
            if (firstItem) {
                firstItem = false;
            } else {
                buffer.append(", ");
            }

            buffer.append(sampleItem.getTypeOfSample().getLocalizedName());
            if (addAccessionNumber) {
                buffer.append(" ");
                buffer.append(sampleItem.getSample().getAccessionNumber() + "-" + sampleItem.getSortOrder());
            }
            if (sampleItem.getCollectionDate() == null) {
                buffer.append(" -- ");
                buffer.append(MessageUtil.getMessage("label.not.available"));
            } else {
                buffer.append(" ");
                buffer.append(
                        DateUtil.convertTimestampToStringDateAndConfiguredHourTime(sampleItem.getCollectionDate()));
            }
        }

        String collectionTimes = buffer.toString();
        for (ClinicalPatientData clinicalPatientData : currentSampleReportItems) {
            clinicalPatientData.setCollectionDateTime(collectionTimes);
        }
    }

    /**
     * @see PatientReport#initializeReportItems()
     */
    protected void initializeReportItems() {
        reportedMicroCases = new HashSet<>();
        reportItems = new ArrayList<>();
    }

    /**
     * If you have a string that you wish to add a suffix like units of measure, use
     * this.
     *
     * @param base something
     * @param plus something to add, if the above is not null or blank.
     * @return the two args put together, or the original if it was blank to begin
     *         with.
     */
    protected String addIfNotEmpty(String base, String plus) {
        return (!GenericValidator.isBlankOrNull(plus)) ? base + " " + plus : base;
    }

    /**
     * Pushes all of the information about a patient, analysis, result and the
     * conclusion into a new reporting object
     *
     * @return A single record
     */
    protected ClinicalPatientData buildClinicalPatientData(boolean hasParent) {
        ClinicalPatientData data = new ClinicalPatientData();
        String testName = null;
        String sortOrder = "";
        String receivedDate = sampleService.getReceivedDateForDisplay(currentSample);

        boolean doAnalysis = analysisService != null;

        if (doAnalysis) {
            testName = getTestName(hasParent);
            if (escapesTestNameAsHtml()) {
                // Not sure if it is a bug in escapeHtml but the wrong markup is
                // generated
                testName = StringEscapeUtils.escapeHtml4(testName).replace("&mu", "&micro");
            }
        }

        if (FormFields.getInstance().useField(Field.SampleEntryUseReceptionHour)) {
            receivedDate += " " + sampleService.getReceivedTimeForDisplay(currentSample);
        }
        ObservationHistoryService observationHistoryService = SpringContext.getBean(ObservationHistoryService.class);

        data.setContactInfo(currentContactInfo);
        data.setSiteInfo(currentSiteInfo);
        data.setReceivedDate(receivedDate);
        data.setDob(getPatientDOB(currentPatient));
        data.setAge(createReadableAge(data.getDob()));
        data.setGender(patientService.getGender(currentPatient));
        data.setNationalId(patientService.getNationalId(currentPatient));
        setPatientName(data);
        data.setDept(patientDept);
        data.setCommune(patientCommune);
        data.setStNumber(getLazyPatientIdentity(currentPatient, STNumber, PatientServiceImpl.getPatientSTIdentity()));
        data.setSubjectNumber(
                getLazyPatientIdentity(currentPatient, subjectNumber, PatientServiceImpl.getPatientSubjectIdentity()));
        data.setHealthRegion(getLazyPatientIdentity(currentPatient, healthRegion,
                PatientServiceImpl.getPatientHealthRegionIdentity()));
        data.setHealthDistrict(getLazyPatientIdentity(currentPatient, healthDistrict,
                PatientServiceImpl.getPatientHealthDistrictIdentity()));

        String orderProgram = observationHistoryService.getValueForSample(ObservationType.PROGRAM,
                sampleService.getId(currentSample));
        data.setLabOrderType(GenericValidator.isBlankOrNull(orderProgram)
                ? microbiologyReports().programNames(sampleService.getId(currentSample))
                : orderProgram);
        data.setTestName(testName);
        data.setPatientSiteNumber(observationHistoryService.getValueForSample(ObservationType.REFERRERS_PATIENT_ID,
                sampleService.getId(currentSample)));
        data.setBillingNumber(observationHistoryService.getValueForSample(ObservationType.BILLING_REFERENCE_NUMBER,
                sampleService.getId(currentSample)));

        if (doAnalysis) {
            data.setPanel(analysisService.getPanel(currentAnalysis));
            if (analysisService.getPanel(currentAnalysis) != null) {
                data.setPanelName(analysisService.getPanel(currentAnalysis).getLocalizedName());
            }
            data.setTestDate(analysisService.getCompletedDateForDisplay(currentAnalysis));
            data.setSampleSortOrder(currentAnalysis.getSampleItem().getSortOrder());
            data.setOrderFinishDate(completionDate);
            data.setOrderDate(DateUtil
                    .convertTimestampToStringDateAndConfiguredHourTime(sampleService.getOrderedDate(currentSample)));
            data.setSampleId(sampleService.getAccessionNumber(currentSample) + "-" + data.getSampleSortOrder());
            data.setSampleType(analysisService.getTypeOfSample(currentAnalysis).getLocalizedName());
            data.setCollectionDateTime(DateUtil.convertTimestampToStringDateAndConfiguredHourTime(
                    currentAnalysis.getSampleItem().getCollectionDate()));
        }
        if (AccessionFormat.ALPHANUM.toString()
                .equals(ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat))) {
            if (doAnalysis) {
                data.setSampleId(AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(
                        sampleService.getAccessionNumber(currentSample)) + "-" + data.getSampleSortOrder());
            }
            data.setAccessionNumber(AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(
                    sampleService.getAccessionNumber(currentSample)) + "-" + data.getSampleSortOrder());
        } else {
            if (doAnalysis) {
                data.setSampleId(sampleService.getAccessionNumber(currentSample) + "-" + data.getSampleSortOrder());
            }
            data.setAccessionNumber(sampleService.getAccessionNumber(currentSample) + "-" + data.getSampleSortOrder());
        }

        if (doAnalysis) {
            reportResultAndConclusion(data);
        }
        if (Boolean.valueOf(ConfigurationProperties.getInstance().getPropertyValue(Property.CONTACT_TRACING))) {
            data.setContactTracingIndexName(
                    sampleService.getSampleAdditionalFieldForSample(sampleService.getId(currentSample),
                            AdditionalFieldName.CONTACT_TRACING_INDEX_NAME).getFieldValue());
            data.setContactTracingIndexRecordNumber(
                    sampleService.getSampleAdditionalFieldForSample(sampleService.getId(currentSample),
                            AdditionalFieldName.CONTACT_TRACING_INDEX_RECORD_NUMBER).getFieldValue());
        }
        String testSection = analysisService.getTestSection(currentAnalysis).getDescription();
        if (testSection.equals("Tuberculose")) {
            data.setTbOrderReason(observationHistoryService.getValueForSample(ObservationType.TB_ORDER_REASON,
                    sampleService.getId(currentSample)));
            data.setTbDiagnosticReason(observationHistoryService.getValueForSample(ObservationType.TB_DIAGNOSTIC_REASON,
                    sampleService.getId(currentSample)));
            data.setTbFollowupReason(observationHistoryService.getValueForSample(ObservationType.TB_FOLLOWUP_REASON,
                    sampleService.getId(currentSample)));
            data.setTbAnalysisMethod(observationHistoryService.getValueForSample(ObservationType.TB_ANALYSIS_METHOD,
                    sampleService.getId(currentSample)));
            data.setTbSampleAspect(observationHistoryService.getValueForSample(ObservationType.TB_SAMPLE_ASPECT,
                    sampleService.getId(currentSample)));
            data.setTbFollowupPeriodLine1(observationHistoryService
                    .getValueForSample(ObservationType.TB_FOLLOWUP_PERIOD_LINE1, sampleService.getId(currentSample)));
            data.setTbFollowupPeriodLine2(observationHistoryService
                    .getValueForSample(ObservationType.TB_FOLLOWUP_PERIOD_LINE2, sampleService.getId(currentSample)));
        }

        return data;
    }

    /**
     * Whether the Test column names the specimen each result was run on. Off by
     * default: it widens the column, and the existing templates were laid out
     * without it.
     */
    protected boolean appendSampleTypeToTestName() {
        return false;
    }

    /**
     * Whether this report's template renders the Test column as HTML. The patient
     * templates do, so an accented name has to arrive escaped. A template that
     * prints the column as plain text must turn this off, or it shows the escape
     * sequence itself rather than the character.
     */
    protected boolean escapesTestNameAsHtml() {
        return true;
    }

    private String getTestName(boolean indent) {
        String testName;

        if (useReportingDescription()) {
            testName = TestServiceImpl.getUserLocalizedReportingTestName(analysisService.getTest(currentAnalysis));
        } else {
            testName = TestServiceImpl.getUserLocalizedTestName(analysisService.getTest(currentAnalysis));
        }

        if (GenericValidator.isBlankOrNull(testName)) {
            testName = TestServiceImpl.getUserLocalizedTestName(analysisService.getTest(currentAnalysis));
        }
        if (appendSampleTypeToTestName() && !GenericValidator.isBlankOrNull(testName)) {
            TypeOfSample typeOfSample = analysisService.getTypeOfSample(currentAnalysis);
            String sampleTypeName = typeOfSample == null ? null : typeOfSample.getLocalizedName();
            if (!GenericValidator.isBlankOrNull(sampleTypeName)) {
                testName = testName + " (" + sampleTypeName + ")";
            }
        }
        return (indent ? "    " : "") + testName;
    }

    /**
     * Given a list of referralResults for a particular analysis, generated the next
     * displayable value made of from one or more of the values from the list
     * starting at the given index. It uses multiresult form the list when the
     * results are for the same test.
     *
     * @param referralResultsForReferral The referral
     * @param i                          starting index.
     * @return last index actually used. If you start with 2 and this routine uses
     *         just item #2, then return result is 2, but if there are two results
     *         for the same test (e.g. a multi-select result) and those are in item
     *         item 2 and item 3 this routine returns #3.
     */
    protected int lastUsedReportReferralResultValue(List<ReferralResult> referralResultsForReferral, int i) {
        ReferralResult referralResult = referralResultsForReferral.get(i);
        reportReferralResultValue = "";
        String currTestId = referralResult.getTestId();
        do {
            reportReferralResultValue += findDisplayableReportResult(referralResult.getResult()) + ", ";
            i++;
            if (i >= referralResultsForReferral.size()) {
                break;
            }
            referralResult = referralResultsForReferral.get(i);
        } while (currTestId.equals(referralResult.getTestId()));
        reportReferralResultValue = reportReferralResultValue.substring(0, reportReferralResultValue.length() - 2);
        i--;
        return i;
    }

    /**
     * Derive the appropriate displayable string results, either dictionary result
     * or direct value.
     *
     * @param result The result
     * @return a reportable result string.
     */
    private String findDisplayableReportResult(Result result) {
        String reportResult = "";
        if (result == null) {
            return reportResult;
        }
        String type = result.getResultType();
        String value = result.getValue();
        if (value == null) {
            return reportResult;
        }
        if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(type)) {
            if (result.getValue() != null && !"null".equals(result.getValue())) {
                Dictionary dictionary = new Dictionary();
                dictionary.setId(result.getValue());
                dictionaryService.getData(dictionary);
                reportResult = dictionary.getId() != null ? dictionary.getLocalizedName() : "";
            }
        } else {
            reportResult = result.getValue();
        }
        return reportResult;
    }

    private String createReadableAge(String dob) {
        if (GenericValidator.isBlankOrNull(dob)) {
            return "";
        }

        dob = dob.replaceAll(DateUtil.AMBIGUOUS_DATE_SEGMENT, "01");
        Date dobDate = DateUtil.convertStringDateToSqlDate(dob);
        int months = DateUtil.getAgeInMonths(dobDate, DateUtil.getNowAsSqlDate());
        if (months > 35) {
            return (months / 12) + " " + MessageUtil.getMessage("abbreviation.year.single");
        } else if (months > 0) {
            return months + " " + MessageUtil.getMessage("abbreviation.month.single");
        } else {
            int days = DateUtil.getAgeInDays(dobDate, DateUtil.getNowAsSqlDate());
            return days + " " + MessageUtil.getMessage("abbreviation.day.single");
        }
    }

    protected static int compareParentResults(Result first, Result second) {
        if (first == null && second == null) {
            return 0;
        }
        if (first == null) {
            return -1;
        }
        if (second == null) {
            return 1;
        }
        return Integer.compare(Integer.parseInt(first.getId()), Integer.parseInt(second.getId()));
    }

    @Override
    public List<String> getReportedOrders() {
        return handledOrders;
    }
}
