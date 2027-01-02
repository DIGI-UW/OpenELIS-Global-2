package org.openelisglobal.resultlimit.service;

import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.compliance.service.ComplianceThresholdService;
import org.openelisglobal.compliance.valueholder.ComplianceThreshold;
import org.openelisglobal.compliance.valueholder.ThresholdType;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.valueholder.ComplianceEvaluation;
import org.openelisglobal.resultlimit.valueholder.ResultLimitSelection;
import org.openelisglobal.resultlimit.valueholder.ResultLimitSelection.RangeNotAppliedReason;
import org.openelisglobal.resultlimits.dao.ResultLimitDAO;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.sample.service.SampleComplianceStandardService;
import org.openelisglobal.sample.valueholder.SampleComplianceStandard;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@DependsOn({ "springContext" })
public class ResultLimitServiceImpl extends AuditableBaseObjectServiceImpl<ResultLimit, String>
        implements ResultLimitService {

    private static final double INVALID_PATIENT_AGE = Double.MIN_VALUE;

    private String NUMERIC_RESULT_TYPE_ID;
    private String SELECT_LIST_RESULT_TYPE_IDS;

    @Autowired
    protected ResultLimitDAO baseObjectDAO;

    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private SiteInformationService siteInformationService;
    @Autowired
    private TypeOfTestResultService typeOfTestResultService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private SampleComplianceStandardService sampleComplianceStandardService;
    @Autowired
    private ComplianceThresholdService complianceThresholdService;
    // Lazy breaks a constructor-time cycle: ResultServiceImpl still resolves
    // this service through a SpringContext.getBean field initializer, and the
    // anchor service reaches back to ResultService through Sample and Analysis
    // (resultService -> resultLimitService -> analysisAnchorService ->
    // sampleService -> analysisService -> resultService). Which bean enters the
    // loop first depends on context build order, so an eager reference here
    // boots or dies by luck.
    @Lazy
    @Autowired
    private org.openelisglobal.analysis.service.AnalysisAnchorService analysisAnchorService;
    @Autowired
    private TestResultComponentService testResultComponentService;
    @Lazy
    @Autowired
    private TestResultService testResultService;

    @PostConstruct
    public void initializeGlobalVariables() {
        NUMERIC_RESULT_TYPE_ID = typeOfTestResultService.getTypeOfTestResultByType("N").getId();
        SELECT_LIST_RESULT_TYPE_IDS = typeOfTestResultService.getTypeOfTestResultByType("D").getId()
                + typeOfTestResultService.getTypeOfTestResultByType("M").getId();
    }

    public ResultLimitServiceImpl() {
        super(ResultLimit.class);
        this.auditTrailLog = true;
    }

    @Override
    protected ResultLimitDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getResultLimitsByComponentId(String componentId) {
        Map<String, Object> propertyValues = new HashMap<>();
        propertyValues.put("componentId", componentId);
        return baseObjectDAO.getAllMatching(propertyValues);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getNumericRangesForTest(String testId) {
        List<ResultLimit> numeric = new ArrayList<>();
        for (ResultLimit limit : getBaseObjectDAO().getAllResultLimitsForTest(testId)) {
            if (NUMERIC_RESULT_TYPE_ID.equals(limit.getResultTypeId())) {
                numeric.add(limit);
            }
        }
        return numeric;
    }

    @Override
    @Transactional
    public void saveRangesForTests(Map<String, List<ResultLimit>> desiredByTestId, String sysUserId) {
        for (Map.Entry<String, List<ResultLimit>> entry : desiredByTestId.entrySet()) {
            saveRangesForTest(entry.getKey(), entry.getValue(), sysUserId);
        }
    }

    @Override
    @Transactional
    public void saveRangesForTest(String testId, List<ResultLimit> desired, String sysUserId) {
        // The Ranges editor only manages NUMERIC reference ranges. Dictionary /
        // select-list limits (those carrying normal_dictionary_id, a non-numeric
        // result type) belong to a different concern and MUST be left untouched —
        // diffing/deleting against the full set would wipe them.
        Map<String, ResultLimit> numericById = new HashMap<>();
        for (ResultLimit limit : getBaseObjectDAO().getAllResultLimitsForTest(testId)) {
            if (NUMERIC_RESULT_TYPE_ID.equals(limit.getResultTypeId())) {
                numericById.put(limit.getId(), limit);
            }
        }
        Set<String> kept = new HashSet<>();
        for (ResultLimit incoming : desired) {
            ResultLimit target;
            if (incoming.getId() != null && numericById.containsKey(incoming.getId())) {
                target = numericById.get(incoming.getId());
                kept.add(incoming.getId());
            } else {
                target = new ResultLimit();
                target.setTestId(testId);
                // Reference ranges are numeric; the result-type FK is NOT NULL, so
                // resolve it here rather than forcing callers to know type ids.
                target.setResultTypeId(NUMERIC_RESULT_TYPE_ID);
            }
            // Copy only the editor-managed fields. The dictionary normal is not edited
            // here, so the managed row keeps its existing value.
            target.setComponentId(incoming.getComponentId());
            target.setSampleTypeId(incoming.getSampleTypeId());
            target.setGender(incoming.getGender());
            target.setMinAge(incoming.getMinAge());
            target.setMaxAge(incoming.getMaxAge());
            target.setLowNormal(incoming.getLowNormal());
            target.setHighNormal(incoming.getHighNormal());
            target.setLowCritical(incoming.getLowCritical());
            target.setHighCritical(incoming.getHighCritical());
            target.setLowValid(incoming.getLowValid());
            target.setHighValid(incoming.getHighValid());
            target.setLowReportingRange(incoming.getLowReportingRange());
            target.setHighReportingRange(incoming.getHighReportingRange());
            target.setSysUserId(sysUserId);
            if (target.getId() != null) {
                update(target);
            } else {
                insert(target);
            }
        }
        // Delete only numeric rows the editor dropped; dictionary limits never enter
        // numericById, so they are preserved.
        for (ResultLimit limit : numericById.values()) {
            if (!kept.contains(limit.getId())) {
                limit.setSysUserId(sysUserId);
                delete(limit);
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForTestAndPatient(Test test, Patient patient) {
        return getResultLimitForTestAndPatient(test.getId(), patient);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForTestAndPatient(String testId, Patient patient) {
        return getResultLimitForTestAndPatient(testId, patient, null);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForTestAndPatient(String testId, Patient patient, String sampleTypeId) {
        return selectWithSpecimenPrecedence(getResultLimits(testId), sampleTypeId, patient);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForComponentAndPatient(String componentId, Patient patient) {
        return getResultLimitForComponentAndPatient(componentId, patient, null);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForComponentAndPatient(String componentId, Patient patient, String sampleTypeId) {
        if (GenericValidator.isBlankOrNull(componentId)) {
            return null;
        }
        return selectWithSpecimenPrecedence(getResultLimitsByComponentId(componentId), sampleTypeId, patient);
    }

    /**
     * OGC-1145 Phase 2 — specimen precedence over a limit pool: a row scoped to the
     * given sample type wins for the patients it matches, and the shared
     * (null-scope) rows back every patient the override does not cover. An override
     * for Female adults on one specimen therefore leaves Male and paediatric
     * patients on that specimen with the shared ranges, which is what the range
     * coverage check assumes; selecting from the override rows alone left them with
     * no range at all. Without a specimen in context, shared rows are preferred so
     * an override for one specimen never leaks into another's evaluation. The full
     * pool is the last resort only without a specimen in context (legacy data where
     * every row predates scoping); with one, a specimen that has neither its own
     * nor a shared range has none, rather than borrowing another specimen's.
     */
    private ResultLimit selectWithSpecimenPrecedence(List<ResultLimit> pool, String sampleTypeId, Patient patient) {
        return selectWithSpecimenPrecedenceAndReason(pool, sampleTypeId, patient).getResultLimit();
    }

    private ResultLimitSelection selectWithSpecimenPrecedenceAndReason(List<ResultLimit> pool, String sampleTypeId,
            Patient patient) {
        if (pool == null || pool.isEmpty()) {
            return ResultLimitSelection.of(null);
        }
        List<ResultLimit> shared = new ArrayList<>();
        List<ResultLimit> scoped = new ArrayList<>();
        for (ResultLimit limit : pool) {
            if (GenericValidator.isBlankOrNull(limit.getSampleTypeId())) {
                shared.add(limit);
            } else if (sampleTypeId != null && sampleTypeId.equals(limit.getSampleTypeId())) {
                scoped.add(limit);
            }
        }
        ResultLimitSelection override = null;
        if (!scoped.isEmpty()) {
            override = selectForPatientWithReason(scoped, patient);
            if (override.hasResultLimit() || shared.isEmpty()) {
                return override;
            }
        }
        if (shared.isEmpty() && sampleTypeId != null) {
            return ResultLimitSelection.of(null);
        }
        ResultLimitSelection fallback = selectForPatientWithReason(shared.isEmpty() ? new ArrayList<>(pool) : shared,
                patient);
        return override == null ? fallback : fallback.combinedWith(override);
    }

    /** Pick the best-matching limit from a pool for the patient's age/gender. */
    private ResultLimit selectForPatient(List<ResultLimit> resultLimits, Patient patient) {
        return selectForPatientWithReason(resultLimits, patient).getResultLimit();
    }

    /**
     * Selects from a pool for the patient. When the patient's sex or birth date is
     * missing only a range that does not depend on the missing value is used, never
     * a range borrowed from one sex or one age band. When nothing applies and a
     * range would have applied had the value been recorded, the selection carries
     * that reason so it can be shown on the result. Without a patient only a range
     * scoped to neither sex nor age applies; when every range is scoped, the result
     * is not evaluated and says there is no patient (OGC-1239).
     */
    private ResultLimitSelection selectForPatientWithReason(List<ResultLimit> resultLimits, Patient patient) {
        if (resultLimits.isEmpty()) {
            return ResultLimitSelection.of(null);
        }
        if (patient == null) {
            ResultLimit universal = neutralResultLimit(resultLimits);
            return universal != null ? ResultLimitSelection.of(universal)
                    : new ResultLimitSelection(new ResultLimit(), RangeNotAppliedReason.NO_PATIENT);
        }
        boolean sexMissing = GenericValidator.isBlankOrNull(patient.getGender());
        boolean ageMissing = patient.getBirthDate() == null;
        if (!sexMissing && !ageMissing) {
            return ResultLimitSelection.of(ageAndGenderBasedResultLimit(resultLimits, patient));
        }
        ResultLimit limit = sexMissing && ageMissing ? neutralResultLimit(resultLimits)
                : sexMissing ? sexNeutralResultLimit(resultLimits, patient)
                        : ageNeutralResultLimit(resultLimits, patient);
        if (limit != null) {
            return ResultLimitSelection.of(limit);
        }
        boolean sexMattered = sexMissing && anyRangeNeedsSex(resultLimits, patient);
        boolean ageMattered = ageMissing && anyRangeNeedsAge(resultLimits, patient);
        return new ResultLimitSelection(new ResultLimit(), RangeNotAppliedReason.of(sexMattered, ageMattered));
    }

    private ResultLimit defaultResultLimit(List<ResultLimit> resultLimits) {
        ResultLimit limit = neutralResultLimit(resultLimits);
        return limit == null ? new ResultLimit() : limit;
    }

    private ResultLimit neutralResultLimit(List<ResultLimit> resultLimits) {
        for (ResultLimit limit : resultLimits) {
            if (GenericValidator.isBlankOrNull(limit.getGender()) && limit.ageLimitsAreDefault()) {
                return limit;
            }
        }
        return null;
    }

    /**
     * Sex unknown, age known: a sex-neutral range for the age, else for any age.
     */
    private ResultLimit sexNeutralResultLimit(List<ResultLimit> resultLimits, Patient patient) {
        for (ResultLimit limit : resultLimits) {
            if (GenericValidator.isBlankOrNull(limit.getGender()) && !limit.ageLimitsAreDefault()
                    && patientInAgeRange(patient, limit)) {
                return limit;
            }
        }
        return neutralResultLimit(resultLimits);
    }

    /**
     * Age unknown, sex known: an any-age range for the sex, else for either sex.
     */
    private ResultLimit ageNeutralResultLimit(List<ResultLimit> resultLimits, Patient patient) {
        for (ResultLimit limit : resultLimits) {
            if (limit.ageLimitsAreDefault() && patient.getGender().equals(limit.getGender())) {
                return limit;
            }
        }
        return neutralResultLimit(resultLimits);
    }

    /** A sex-specific range that would match the patient on age (or any age). */
    private boolean anyRangeNeedsSex(List<ResultLimit> resultLimits, Patient patient) {
        for (ResultLimit limit : resultLimits) {
            if (!GenericValidator.isBlankOrNull(limit.getGender()) && (patient.getBirthDate() == null
                    || limit.ageLimitsAreDefault() || patientInAgeRange(patient, limit))) {
                return true;
            }
        }
        return false;
    }

    /** An age-banded range that would match the patient on sex (or either sex). */
    private boolean anyRangeNeedsAge(List<ResultLimit> resultLimits, Patient patient) {
        for (ResultLimit limit : resultLimits) {
            if (!limit.ageLimitsAreDefault() && (GenericValidator.isBlankOrNull(patient.getGender())
                    || GenericValidator.isBlankOrNull(limit.getGender())
                    || patient.getGender().equals(limit.getGender()))) {
                return true;
            }
        }
        return false;
    }

    private ResultLimit genderBasedResultLimit(List<ResultLimit> resultLimits, Patient patient) {

        ResultLimit resultLimit = null;

        // First we look for a limit with no age
        for (ResultLimit limit : resultLimits) {
            if (limit.ageLimitsAreDefault() && patient.getGender().equals(limit.getGender())) {

                resultLimit = limit;
                break;
            }
        }

        // drop the age limit
        if (resultLimit == null) {
            for (ResultLimit limit : resultLimits) {
                if (patient.getGender().equals(limit.getGender())) {
                    resultLimit = limit;
                    break;
                }
            }
        }
        return resultLimit == null ? defaultResultLimit(resultLimits) : resultLimit;
    }

    /*
     * We only get here if patient has age and gender
     */
    private ResultLimit ageAndGenderBasedResultLimit(List<ResultLimit> resultLimits, Patient patient) {

        ResultLimit resultLimit = null;

        List<ResultLimit> fullySpecifiedLimits = new ArrayList<>();
        // first age and gender matter
        for (ResultLimit limit : resultLimits) {
            if (patient.getGender().equals(limit.getGender()) && !limit.ageLimitsAreDefault()) {

                // if fully qualified don't retest for only part of the
                // qualification
                fullySpecifiedLimits.add(limit);

                if (patientInAgeRange(patient, limit)) {

                    resultLimit = limit;
                    break;
                }
            }
        }

        resultLimits.removeAll(fullySpecifiedLimits);

        // second only age matters — but a gender-specific range must NOT apply to the
        // other gender (a Male range must never show for a Female patient), so the
        // age-only fallback is restricted to gender-neutral limits.
        if (resultLimit == null) {
            for (ResultLimit limit : resultLimits) {
                if (GenericValidator.isBlankOrNull(limit.getGender()) && !limit.ageLimitsAreDefault()
                        && patientInAgeRange(patient, limit)) {

                    resultLimit = limit;
                    break;
                }
            }
        }

        // third only gender matters
        return resultLimit == null ? genderBasedResultLimit(resultLimits, patient) : resultLimit;
    }

    private boolean patientInAgeRange(Patient patient, ResultLimit limit) {
        return getCurrPatientAge(patient) >= limit.getMinAge() && getCurrPatientAge(patient) <= limit.getMaxAge();
    }

    private double getCurrPatientAge(Patient patient) {
        if (patient.getBirthDate() != null) {

            Calendar dob = Calendar.getInstance();
            dob.setTime(patient.getBirthDate());

            return DateUtil.getAgeInDays(patient.getBirthDate(), new Date());
        }

        return INVALID_PATIENT_AGE;
    }

    @Override
    @Transactional(readOnly = true)
    public String getDisplayNormalRange(double low, double high, String reportingDecimalPlaces, String separator) {

        if (low == Float.NEGATIVE_INFINITY && high == Float.POSITIVE_INFINITY) {
            return MessageUtil.getMessage("result.anyValue");
        }

        if (low == high) {
            return "";
        }

        if (high == Float.POSITIVE_INFINITY) {
            return "> " + StringUtil.doubleWithReportingDecimalPlaces(low, rangeDigits(reportingDecimalPlaces, low));
        }

        if (low == Float.NEGATIVE_INFINITY) {
            return "< " + StringUtil.doubleWithReportingDecimalPlaces(high, rangeDigits(reportingDecimalPlaces, high));
        }

        String digits = rangeDigits(reportingDecimalPlaces, low, high);
        return StringUtil.doubleWithReportingDecimalPlaces(low, digits) + separator
                + StringUtil.doubleWithReportingDecimalPlaces(high, digits);
    }

    /**
     * The test's decimal places, widened to what the limits themselves need, so a
     * range of 0.7 to 1.1 on a test set to whole numbers reads 0.7 - 1.1 rather
     * than 1 - 1. Never discard digits from the stored reference bound.
     */
    static String rangeDigits(String reportingDecimalPlaces, double... limits) {
        if (GenericValidator.isBlankOrNull(reportingDecimalPlaces) || reportingDecimalPlaces.equals("-1")) {
            return reportingDecimalPlaces;
        }
        int digits;
        try {
            digits = Integer.parseInt(reportingDecimalPlaces.trim());
        } catch (NumberFormatException e) {
            return reportingDecimalPlaces;
        }
        for (double limit : limits) {
            if (Double.isInfinite(limit) || Double.isNaN(limit)) {
                continue;
            }
            int needed = Math.max(0, new java.math.BigDecimal(Double.toString(limit)).stripTrailingZeros().scale());
            digits = Math.max(digits, needed);
        }
        return String.valueOf(digits);
    }

    @Override
    @Transactional(readOnly = true)
    public String getDisplayReferenceRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator) {
        String range = "";
        if (resultLimit != null && !GenericValidator.isBlankOrNull(resultLimit.getResultTypeId())) {
            if (NUMERIC_RESULT_TYPE_ID.equals(resultLimit.getResultTypeId())) {
                range = getDisplayNormalRange(resultLimit.getLowNormal(), resultLimit.getHighNormal(),
                        reportingDecimalPlaces, separator);
            } else if (SELECT_LIST_RESULT_TYPE_IDS.contains(resultLimit.getResultTypeId())
                    && !GenericValidator.isBlankOrNull(resultLimit.getDictionaryNormalId())) {
                return dictionaryService.getDataForId(resultLimit.getDictionaryNormalId()).getLocalizedName();
            }
        }
        return range;
    }

    /**
     * Get the valid range for numeric result limits. For other result types an
     * empty string will be returned
     *
     * @param resultLimit            The limit from which we will get the valid
     *                               range
     * @param reportingDecimalPlaces The optional number of decimal places to
     *                               display
     * @param separator              -- how to separate the numbers
     * @return The range
     */
    @Override
    @Transactional(readOnly = true)
    public String getDisplayValidRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator) {
        String range = "";
        if (resultLimit != null && !GenericValidator.isBlankOrNull(resultLimit.getResultTypeId())) {
            if (NUMERIC_RESULT_TYPE_ID.equals(resultLimit.getResultTypeId())) {
                range = getDisplayNormalRange(resultLimit.getLowValid(), resultLimit.getHighValid(),
                        reportingDecimalPlaces, separator);
            }
        }
        return range;
    }

    /**
     * Get the valid range for numeric result limits. For other result types an
     * empty string will be returned
     *
     * @param resultLimit            The limit from which we will get the valid
     *                               reporting range
     * @param reportingDecimalPlaces The optional number of decimal places to
     *                               display
     * @param separator              -- how to separate the numbers
     * @return The range
     */
    @Override
    @Transactional(readOnly = true)
    public String getDisplayReportingRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator) {
        String range = "";
        if (resultLimit != null && !GenericValidator.isBlankOrNull(resultLimit.getResultTypeId())) {
            if (NUMERIC_RESULT_TYPE_ID.equals(resultLimit.getResultTypeId())) {
                range = getDisplayNormalRange(resultLimit.getLowReportingRange(), resultLimit.getHighReportingRange(),
                        reportingDecimalPlaces, separator);
            }
        }
        return range;
    }

    /**
     * Get the valid low critical range for numeric result limits. For other result
     * types an empty string will be returned
     *
     * @param resultLimit            The limit from which we will get the valid
     *                               reporting range
     * @param reportingDecimalPlaces The optional number of decimal places to
     *                               display
     * @param separator              -- how to separate the numbers
     * @return The range
     */
    @Override
    @Transactional(readOnly = true)
    public String getDisplayCriticalRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator) {
        String range = "";
        if (resultLimit != null && !GenericValidator.isBlankOrNull(resultLimit.getResultTypeId())) {
            if (NUMERIC_RESULT_TYPE_ID.equals(resultLimit.getResultTypeId())) {
                range = getDisplayNormalRange(resultLimit.getLowCritical(), resultLimit.getHighCritical(),
                        reportingDecimalPlaces, separator);
            }
        }
        return range;
    }

    // absorbs rounding in stored ages, such as 334.58 days for 11 months
    private static final double AGE_ROUNDING_TOLERANCE_DAYS = 0.01;

    @Override
    @Transactional(readOnly = true)
    public String getDisplayAgeRange(ResultLimit resultLimit, String separator) {
        if (resultLimit.getMinAge() == 0 && resultLimit.getMaxAge() == Float.POSITIVE_INFINITY) {
            return MessageUtil.getMessage("age.anyAge");
        }

        NumberFormat nf = DecimalFormat.getInstance();
        nf.setMaximumFractionDigits(0);
        double minDays = resultLimit.getMinAge() + AGE_ROUNDING_TOLERANCE_DAYS;
        double minYears = Math.floor(minDays / 365);
        minDays = minDays - (minYears * 365);
        double minMonths = Math.floor(minDays * 12 / 365);
        minDays = Math.floor(minDays - minMonths * 365 / 12);

        if (resultLimit.getMaxAge() == Float.POSITIVE_INFINITY) {
            return ">" + nf.format(minYears) + MessageUtil.getContextualMessage("abbreviation.year.single")
                    + nf.format(minMonths) + MessageUtil.getContextualMessage("abbreviation.month.single")
                    + nf.format(minDays) + MessageUtil.getContextualMessage("abbreviation.day.single");
        }

        double maxDays = resultLimit.getMaxAge() + AGE_ROUNDING_TOLERANCE_DAYS;
        double maxYears = Math.floor(maxDays / 365);
        maxDays = maxDays - (maxYears * 365);
        double maxMonths = Math.floor(maxDays * 12 / 365);
        maxDays = Math.floor(maxDays - maxMonths * 365 / 12);

        return nf.format(minDays) + MessageUtil.getContextualMessage("abbreviation.day.single") + "/"
                + nf.format(minMonths) + MessageUtil.getContextualMessage("abbreviation.month.single") + "/"
                + nf.format(minYears) + MessageUtil.getContextualMessage("abbreviation.year.single") + separator
                + nf.format(maxDays) + MessageUtil.getContextualMessage("abbreviation.day.single") + "/"
                + nf.format(maxMonths) + MessageUtil.getContextualMessage("abbreviation.month.single") + "/"
                + nf.format(maxYears) + MessageUtil.getContextualMessage("abbreviation.year.single");
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getResultLimits(Test test) {
        return getResultLimits(test.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getResultLimits(String testId) {
        return baseObjectDAO.getAllResultLimitsForTest(testId);
    }

    /**
     * The id in the returned set of IdValuePair refers to the upper end of the age
     * range in months It will be either a number or "Infinity"
     *
     * @return A list of pairs
     */
    @Override
    @Transactional(readOnly = true)
    public List<IdValuePair> getPredefinedAgeRanges() {
        List<IdValuePair> ages = new ArrayList<>();

        List<SiteInformation> siteInformationList = siteInformationService
                .getSiteInformationByDomainName("resultAgeRange");

        for (SiteInformation info : siteInformationList) {
            String localizedName = null;
            if ("new born".equals(info.getName())) {
                localizedName = info.getLocalizedName();
            } else if ("infant".equals(info.getName())) {
                localizedName = info.getLocalizedName();
            } else if ("young child".equals(info.getName())) {
                localizedName = info.getLocalizedName();
            } else if ("child".equals(info.getName())) {
                localizedName = info.getLocalizedName();
            } else if ("adult".equals(info.getName())) {
                localizedName = info.getLocalizedName();
            }

            ages.add(new IdValuePair(info.getValue(), localizedName));
        }

        Collections.sort(ages, AGE_RANGE_COMPARATOR);

        return ages;
    }

    public static final Comparator<IdValuePair> AGE_RANGE_COMPARATOR = (o1, o2) -> {
        boolean o1Inf = "Infinity".equals(o1.getId());
        boolean o2Inf = "Infinity".equals(o2.getId());
        if (o1Inf && o2Inf) {
            return 0;
        }
        if (o1Inf) {
            return 1;
        }
        if (o2Inf) {
            return -1;
        }
        return Integer.compare(Integer.parseInt(o1.getId()), Integer.parseInt(o2.getId()));
    };

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getAllResultLimits() throws LIMSRuntimeException {
        return getBaseObjectDAO().getAllResultLimits();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getPageOfResultLimits(int startingRecNo) throws LIMSRuntimeException {
        return getBaseObjectDAO().getPageOfResultLimits(startingRecNo);
    }

    @Override
    @Transactional(readOnly = true)
    public void getData(ResultLimit resultLimit) throws LIMSRuntimeException {
        getBaseObjectDAO().getData(resultLimit);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultLimit> getAllResultLimitsForTest(String testId) throws LIMSRuntimeException {
        return getBaseObjectDAO().getAllResultLimitsForTest(testId);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitById(String resultLimitId) throws LIMSRuntimeException {
        return getBaseObjectDAO().getResultLimitById(resultLimitId);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForResult(Analysis analysis, Result result, Patient patient) {
        return getResultLimitForResult(analysis, result, patient, null);
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForResult(Analysis analysis, Result result, Patient patient, String componentId) {
        return selectResultLimitForResult(analysis, result, patient, componentId).getResultLimit();
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimitSelection selectResultLimitForResult(Analysis analysis, Result result, Patient patient,
            String componentId) {
        String sampleTypeId = analysis == null || analysis.getSampleItem() == null ? null
                : analysis.getSampleItem().getTypeOfSampleId();
        String testId = analysis == null || analysis.getTest() == null ? null : analysis.getTest().getId();
        return selectForTest(testId, result, componentId, sampleTypeId, patient);
    }

    private ResultLimitSelection selectForTest(String testId, Result result, String componentId, String sampleTypeId,
            Patient patient) {
        if (testId == null) {
            return ResultLimitSelection.of(null);
        }
        String scope = componentId;
        if (scope == null) {
            TestResultComponent component = resolveComponentForResult(testId, result);
            scope = component == null ? null : component.getId();
        }
        List<ResultLimit> pool = scope == null ? getResultLimits(testId) : getResultLimitsByComponentId(scope);
        return selectWithSpecimenPrecedenceAndReason(pool, sampleTypeId, patient);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getTestNamesWithRangeNotApplied(List<OrderedTest> orderedTests, Patient patient) {
        Set<String> names = new LinkedHashSet<>();
        if (orderedTests == null || patient == null) {
            return new ArrayList<>(names);
        }
        for (OrderedTest ordered : orderedTests) {
            if (ordered == null || GenericValidator.isBlankOrNull(ordered.testId())) {
                continue;
            }
            if (selectForTest(ordered.testId(), null, null, ordered.sampleTypeId(), patient).isRangeNotApplied()) {
                names.add(TestServiceImpl.getUserLocalizedTestName(ordered.testId()));
            }
        }
        return new ArrayList<>(names);
    }

    /**
     * The component whose range governs this result, or null when the test is not
     * multi-component and therefore has only test-level ranges. A result points at
     * its component through its test_result row; legacy rows with no component id
     * belong to the primary.
     */
    private TestResultComponent resolveComponentForResult(String testId, Result result) {
        List<TestResultComponent> components = testResultComponentService.getActiveComponentsByTestId(testId);
        if (components.size() < 2) {
            return null;
        }
        String componentId = result == null || result.getTestResult() == null ? null
                : result.getTestResult().getComponentId();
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

    @Override
    @Transactional(readOnly = true)
    public void setNormalRangeWhereMissing(Result result) {
        if (result == null || result.getAnalysis() == null || result.getAnalysis().getTest() == null
                || result.getMinNormal() != null || result.getMaxNormal() != null) {
            return;
        }
        ResultLimit resultLimit = getResultLimitForAnalysis(result.getAnalysis());
        if (resultLimit != null) {
            result.setMinNormal(resultLimit.getLowNormal());
            result.setMaxNormal(resultLimit.getHighNormal());
            Integer decimalPlaces = numericReportingDecimalPlaces(result.getAnalysis().getTest());
            if (result.getReportingDecimalPlaces() < 0 && decimalPlaces != null) {
                result.setReportingDecimalPlaces(decimalPlaces);
            }
        }
    }

    /**
     * The decimal places a numeric test reports with, as the Results page reads
     * them for a new row: from the test's first active result definition.
     */
    private Integer numericReportingDecimalPlaces(Test test) {
        List<TestResult> testResults = testResultService.getAllActiveTestResultsPerTest(test);
        if (testResults.isEmpty() || !"N".equals(testResults.get(0).getTestResultType())
                || GenericValidator.isBlankOrNull(testResults.get(0).getReportingDecimalPlaces())) {
            return null;
        }
        return Integer.valueOf(testResults.get(0).getReportingDecimalPlaces());
    }

    @Override
    @Transactional(readOnly = true)
    public ResultLimit getResultLimitForAnalysis(Analysis analysis) {
        // Pool-anchored analyses have no direct sample item; resolve the
        // representative sample so the patient lookup still works.
        org.openelisglobal.sample.valueholder.Sample sample = analysisAnchorService.resolveSample(analysis);
        // OGC-1145 Phase 2: the analysis's sample item pins the specimen, so a
        // limit scoped to that sample type wins over the shared set.
        String sampleTypeId = analysis.getSampleItem() != null ? analysis.getSampleItem().getTypeOfSampleId() : null;
        return getResultLimitForTestAndPatient(analysis.getTest().getId(),
                sample != null ? sampleHumanService.getPatientForSample(sample) : null, sampleTypeId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComplianceEvaluation> getComplianceResultsForAnalysis(Analysis analysis) {
        return getComplianceResultsForAnalysis(analysis, null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComplianceEvaluation> getComplianceResultsForAnalysis(Analysis analysis, String resultValue) {
        if (GenericValidator.isBlankOrNull(resultValue)) {
            return List.of();
        }

        org.openelisglobal.sample.valueholder.Sample resolvedSample = analysisAnchorService.resolveSample(analysis);
        if (resolvedSample == null) {
            return List.of();
        }
        String sampleId = resolvedSample.getId();
        List<SampleComplianceStandard> links = sampleComplianceStandardService.getAllForSample(sampleId);

        if (links.isEmpty()) {
            return List.of();
        }

        String testId = analysis.getTest().getId();
        List<ComplianceEvaluation> evaluations = new ArrayList<>();

        for (SampleComplianceStandard link : links) {
            String standardId = link.getComplianceStandard().getId();
            List<ComplianceThreshold> thresholds = complianceThresholdService
                    .getThresholdsByTestAndStandard(testId, standardId).stream()
                    .filter(t -> Boolean.TRUE.equals(t.getIsActive())).collect(Collectors.toList());

            if (thresholds.isEmpty()) {
                continue;
            }

            String standardName = buildStandardLabel(link);
            boolean pass = evaluatePassAgainstThresholds(resultValue, thresholds);
            evaluations.add(new ComplianceEvaluation(standardId, standardName, pass));
        }

        return evaluations;
    }

    private boolean evaluatePassAgainstThresholds(String rawValue, List<ComplianceThreshold> thresholds) {
        String cleaned = rawValue.replace("<", "").replace(">", "").trim();
        BigDecimal value;
        try {
            value = new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return true;
        }
        for (ComplianceThreshold threshold : thresholds) {
            ThresholdType type = threshold.getThresholdType();
            if (type == null || type.requiresManualReview() || type.usesValueMapping()) {
                continue;
            }
            if (!type.evaluate(value, threshold.getMinValue(), threshold.getMaxValue(), threshold.getTargetValue())) {
                return false;
            }
        }
        return true;
    }

    private String buildStandardLabel(SampleComplianceStandard link) {
        String regulationNumber = link.getComplianceStandard().getRegulationNumber();
        String name = link.getComplianceStandard().getName();
        if (!GenericValidator.isBlankOrNull(regulationNumber)) {
            return regulationNumber;
        }
        return name;
    }
}
