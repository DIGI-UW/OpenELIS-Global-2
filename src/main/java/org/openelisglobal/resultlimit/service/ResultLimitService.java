package org.openelisglobal.resultlimit.service;

import java.util.List;
import java.util.Map;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.valueholder.ComplianceEvaluation;
import org.openelisglobal.resultlimit.valueholder.ResultLimitSelection;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.test.valueholder.Test;

public interface ResultLimitService extends BaseObjectService<ResultLimit, String> {

    List<ResultLimit> getAllResultLimits() throws LIMSRuntimeException;

    List<ResultLimit> getPageOfResultLimits(int startingRecNo) throws LIMSRuntimeException;

    void getData(ResultLimit resultLimit) throws LIMSRuntimeException;

    List<ResultLimit> getAllResultLimitsForTest(String testId) throws LIMSRuntimeException;

    /**
     * The test's numeric reference ranges: the rows the Ranges editor lists and
     * {@link #saveRangesForTest} manages. Dictionary (select-list) limits are left
     * out, as that save never changes them.
     */
    List<ResultLimit> getNumericRangesForTest(String testId);

    /** OGC-949 M7: reference ranges scoped to a result component. */
    List<ResultLimit> getResultLimitsByComponentId(String componentId);

    /**
     * OGC-949 M7: atomically replace a test's reference ranges with {@code desired}
     * (diff-save). Rows with an id that still exist are updated in place; rows
     * without an id are inserted (numeric result-type FK resolved here); existing
     * rows absent from {@code desired} are deleted. Runs in one transaction so a
     * partial failure rolls the whole set back.
     */
    void saveRangesForTest(String testId, List<ResultLimit> desired, String sysUserId);

    /**
     * {@link #saveRangesForTest} for several tests in one transaction: either every
     * test gets its ranges or none does (the group editor's "set all to").
     */
    void saveRangesForTests(Map<String, List<ResultLimit>> desiredByTestId, String sysUserId);

    ResultLimit getResultLimitById(String resultLimitId) throws LIMSRuntimeException;

    String getDisplayAgeRange(ResultLimit resultLimit, String separator);

    String getDisplayValidRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator);

    String getDisplayReportingRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator);

    String getDisplayCriticalRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator);

    String getDisplayReferenceRange(ResultLimit resultLimit, String reportingDecimalPlaces, String separator);

    String getDisplayNormalRange(double low, double high, String reportingDecimalPlaces, String separator);

    ResultLimit getResultLimitForTestAndPatient(String testId, Patient patient);

    /**
     * OGC-1145 Phase 2 — specimen-aware selection: limits scoped to
     * {@code sampleTypeId} win over shared (null-scope) rows; null sample type
     * evaluates against the shared set.
     */
    ResultLimit getResultLimitForTestAndPatient(String testId, Patient patient, String sampleTypeId);

    ResultLimit getResultLimitForTestAndPatient(Test test, Patient patient);

    /**
     * OGC-1127/OGC-949 — the reference range for a specific result component,
     * chosen for the patient's age/gender exactly as the test-level selection does
     * but scoped to the component's own limits. Returns null when the component has
     * no matching range.
     */
    ResultLimit getResultLimitForComponentAndPatient(String componentId, Patient patient);

    /** Specimen-aware variant of the component selection (OGC-1145 Phase 2). */
    ResultLimit getResultLimitForComponentAndPatient(String componentId, Patient patient, String sampleTypeId);

    List<IdValuePair> getPredefinedAgeRanges();

    List<ResultLimit> getResultLimits(String testId);

    List<ResultLimit> getResultLimits(Test test);

    ResultLimit getResultLimitForAnalysis(Analysis analysis);

    /**
     * Gives a result row with no normal range the range of its analysis's limit for
     * the patient and sample type, so the reports print it and flag the value. A
     * row that already has a range keeps it.
     */
    void setNormalRangeWhereMissing(Result result);

    List<ComplianceEvaluation> getComplianceResultsForAnalysis(Analysis analysis);

    List<ComplianceEvaluation> getComplianceResultsForAnalysis(Analysis analysis, String resultValue);

    /**
     * The reference range for one displayed result row: a multi-component test uses
     * the range of the component the result belongs to, any other test uses the
     * test-level range, and both are chosen for the patient's age/gender and scoped
     * to the analysis's specimen.
     *
     * <p>
     * This is the single selection behind both Results Entry and Validation, so the
     * two screens cannot show different ranges for the same result.
     */
    ResultLimit getResultLimitForResult(Analysis analysis, Result result, Patient patient);

    /**
     * As above, but for a caller that already knows which component it is rendering
     * — a results screen lays out one row per component, including components with
     * no result recorded yet, and each row must show its own component's range.
     * {@code componentId} wins when set; otherwise the component is derived from
     * the result.
     */
    ResultLimit getResultLimitForResult(Analysis analysis, Result result, Patient patient, String componentId);

    /**
     * As {@link #getResultLimitForResult(Analysis, Result, Patient, String)}, and
     * also says why no range was applied when the patient's sex or birth date is
     * missing and the test has a range that depends on it.
     */
    ResultLimitSelection selectResultLimitForResult(Analysis analysis, Result result, Patient patient,
            String componentId);

    /** A test ordered on a specimen, before or after its analysis exists. */
    record OrderedTest(String testId, String sampleTypeId) {
    }

    /**
     * The ordered tests whose reference range will not be applied for the patient
     * because the patient's sex or birth date is missing, by display name and
     * without repeats; empty when every range applies.
     */
    List<String> getTestNamesWithRangeNotApplied(List<OrderedTest> orderedTests, Patient patient);
}
