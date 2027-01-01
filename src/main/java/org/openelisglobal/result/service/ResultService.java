package org.openelisglobal.result.service;

import java.sql.Date;
import java.util.Collection;
import java.util.List;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testresult.valueholder.TestResult;

public interface ResultService extends BaseObjectService<Result, String> {
    void getData(Result result);

    List<Result> getResultsForTestSectionInDateRange(String testSectionId, Date lowDate, Date highDate);

    void getResultByAnalysisAndAnalyte(Result result, Analysis analysis, TestAnalyte ta);

    List<Result> getResultsByAnalysis(Analysis analysis);

    List<String> getReplaceableInstrumentResultIds(String analysisId, Collection<Long> exceptRunIds);

    /**
     * A copy of the result as stored, to pass to {@code updateAgainst} after
     * changing the loaded result in place. Take it before the first change: in the
     * same session the audit's own re-read returns the changed instance.
     */
    Result getStoredCopy(String resultId);

    List<Result> getResultsForAnalysisIdList(List<String> analysisIdList);

    /**
     * The results whose QC evaluation failed, on any analysis of the samples with
     * the given lab numbers, ordered by analysis.
     */
    List<Result> getFailedQcResultsForAccessionNumbers(List<String> accessionNumbers);

    List<Result> getResultsForPanelInDateRange(String panelId, Date lowDate, Date highDate);

    List<Result> getResultsForSample(Sample sample);

    Result getResultForAnalyteInAnalysisSet(String analyteId, List<String> analysisIDList);

    List<Result> getResultsForTestInDateRange(String testId, Date startDate, Date endDate);

    void getResultByTestResult(Result result, TestResult testResult);

    Result getResultForAnalyteAndSampleItem(String analyteId, String sampleItemId);

    List<Result> getResultsForTestAndSample(String sampleId, String testId);

    List<Result> getReportableResultsByAnalysis(Analysis analysis);

    List<Result> getChildResults(String resultId);

    List<Result> getAllResults();

    Result getResultById(Result result);

    Result getResultById(String resultId);

    List<Result> getPageOfResults(int startingRecNo);

    String getSignature(Result result);

    String getLastUpdatedTime(Result result);

    boolean isAbnormalDictionaryResult(Result result);

    String getDisplayReferenceRange(Result result, boolean includeSelectList);

    String formatResultForDisplay(Result result, String separator, boolean printable, boolean includeUOM);

    String formatSimpleResultForDisplay(Result result);

    String getTestType(Result result);

    String getTestTime(Result result);

    String getLOINCCode(Result result);

    String getTestDescription(Result result);

    String getReportingTestName(Result result);

    String formatResultForDisplay(Result result, boolean printable);

    String getResultValueForDisplay(Result result, String string, boolean b, boolean c);

    String getUOM(Result result);

    Result getResultByFhirUuid(String fhirUuid);

    List<Result> getResultsByPatientUuid(String patientUuid);
}
