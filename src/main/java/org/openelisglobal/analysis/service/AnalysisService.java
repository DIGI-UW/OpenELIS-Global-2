package org.openelisglobal.analysis.service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;

public interface AnalysisService extends BaseObjectService<Analysis, String> {
    void getData(Analysis analysis);

    /**
     * A copy of the analysis as stored, to pass to {@code updateAgainst} after
     * changing the loaded analysis in place. Take it before the first change: in
     * the same session the audit's own re-read returns the changed instance.
     */
    Analysis getStoredCopy(String analysisId);

    Analysis getAnalysisById(String analysisId);

    List<Analysis> getAnalysisByTestDescriptionAndCompletedDateRange(List<String> descriptions, Date sqlDayOne,
            Date sqlDayTwo);

    List<Analysis> getMaxRevisionPendingAnalysesReadyForReportPreviewBySample(Sample sample);

    List<Analysis> getMaxRevisionAnalysesReadyForReportPreviewBySample(List<String> accessionNumbers);

    List<Analysis> getMaxRevisionPendingAnalysesReadyToBeReportedBySample(Sample sample);

    List<Analysis> getAnalysesBySampleIdExcludedByStatusId(String id, Set<String> statusIds);

    List<Analysis> getAnalysisStartedOrCompletedInDateRange(Date lowDate, Date highDate);

    List<Analysis> getAnalysisByTestIdAndTestSectionIdsAndStartedInDateRange(Date lowDate, Date highDate, String testId,
            List<String> testScectionIds);

    List<Analysis> getAllAnalysisByTestSectionAndStatus(String testSectionId, List<String> analysisStatusList,
            List<String> sampleStatusList);

    List<Analysis> getAllAnalysisByTestSectionAndStatusExcludingQc(String testSectionId,
            List<String> analysisStatusList, List<String> sampleStatusList);

    List<Analysis> getAllAnalysisByTestSectionAndStatus(String testSectionId, List<String> statusIdList,
            boolean sortedByDateAndAccession);

    /**
     * OGC-189 (M2): ids of the lab units (test sections) that still hold in-flight
     * work — at least one analysis not yet Finalized, Canceled or rejected.
     *
     * <p>
     * Drives the "isActive OR hasContent" rule for viewer controls, so a
     * deactivated unit stays on worklists until its pending analyses are finished
     * and then drops out by itself. Never used to gate order entry — choosers
     * filter on {@code isActive} alone.
     */
    Set<String> getTestSectionIdsWithPendingAnalyses();

    /**
     * OGC-189: ids of the lab units that hold <em>any</em> analysis, whatever its
     * status — including finalized, canceled and rejected.
     *
     * <p>
     * This is the "hasContent" half of the viewer rule. It deliberately counts
     * completed work: the guardrail requires that "ALL tests should be able to be
     * completed, <b>and the historical data viewed</b>, regardless of these
     * settings" (comment 37313 §2). Counting only pending analyses meant a
     * finalized result in a deactivated unit became invisible on the results pages
     * and unreachable for reporting the moment it was entered — the data was there,
     * and nobody could retrieve it.
     *
     * <p>
     * Consequence, accepted deliberately: a unit that has ever processed work stays
     * in viewer lists for good. Its results are permanent records, so that is the
     * correct trade against a shorter dropdown.
     */
    Set<String> getTestSectionIdsWithAnyAnalyses();

    /**
     * OGC-189 (M3): analysis counts for a lab unit's deactivation impact summary.
     * Index 0 = pending (still in flight), index 1 = historical.
     */
    long[] countAnalysesForLabUnit(String testSectionId);

    List<Analysis> getMaxRevisionAnalysesBySampleIncludeCanceled(SampleItem sampleItem);

    List<Analysis> getAnalysisByTestNamesAndCompletedDateRange(List<String> testNames, Date lowDate, Date highDate);

    List<Analysis> getAnalysesBySampleIdTestIdAndStatusId(List<String> sampleIdList, List<String> testIdList,
            List<String> statusIdList);

    List<Analysis> getMaxRevisionParentTestAnalysesBySample(SampleItem sampleItem);

    List<Analysis> getAnalysesBySampleItemsExcludingByStatusIds(SampleItem sampleItem, Set<String> statusIds);

    List<Analysis> getAnalysisStartedOnRangeByStatusId(Date lowDate, Date highDate, String statusID);

    List<Analysis> getRevisionHistoryOfAnalysesBySample(SampleItem sampleItem);

    List<Analysis> getAnalysisCollectedOnExcludedByStatusId(Date collectionDate, Set<String> statusIds);

    Analysis getPreviousAnalysisForAmendedAnalysis(Analysis analysis);

    List<Analysis> getAllAnalysisByTestSectionAndExcludedStatus(String testSectionId, List<String> statusIdList);

    List<Analysis> getAnalysesBySampleStatusIdExcludingByStatusId(String statusId, Set<String> statusIds);

    List<Analysis> getAnalysesBySampleItemIdAndStatusId(String sampleItemId, String statusId);

    List<Analysis> getAnalysisStartedOnExcludedByStatusId(Date collectionDate, Set<String> statusIds);

    int getCountOfAnalysisStartedOnExcludedByStatusId(Date collectionDate, Set<String> statusIds);

    List<Analysis> getAnalysisByTestSectionAndCompletedDateRange(String sectionID, Date lowDate, Date highDate);

    List<Analysis> getMaxRevisionAnalysesReadyToBeReported();

    void getMaxRevisionAnalysisBySampleAndTest(Analysis analysis);

    List<Analysis> getAllAnalysisByTestAndExcludedStatus(String testId, List<String> statusIdList);

    List<Analysis> getAnalysesAlreadyReportedBySample(Sample sample);

    List<Analysis> getRevisionHistoryOfAnalysesBySampleAndTest(SampleItem sampleItem, Test test,
            boolean includeLatestRevision);

    List<Analysis> getAnalysesBySampleStatusId(String statusId);

    List<Analysis> getAnalysisEnteredAfterDate(Timestamp latestCollectionDate);

    List<Analysis> getAnalysesBySampleIdAndStatusId(String id, Set<String> analysisStatusIds);

    List<Analysis> getAnalysesByPriorityAndStatusId(OrderPriority priority, List<String> analysisStatusIds);

    List<Analysis> getAnalysisStartedOn(Date collectionDate);

    List<Analysis> getMaxRevisionAnalysesBySample(SampleItem sampleItem);

    List<Analysis> getAllChildAnalysesByResult(Result result);

    List<Analysis> getAnalysesBySampleId(String id);

    List<Analysis> getAnalysesReadyToBeReported();

    List<Analysis> getAnalysisBySampleAndTestIds(String sampleKey, List<String> testIds);

    List<Analysis> getAnalysisCompleteInRange(Timestamp lowDate, Timestamp highDate);

    List<Object[]> getAffectedSampleItemIdsByAnalyzerAndTestCompletedInRange(String analyzerId, String testId,
            Timestamp lowDate, Timestamp highDate);

    boolean existsAnalysisCompletedBeforeByAnalyzerAndTest(String analyzerId, String testId, Timestamp before);

    /**
     * Lab-unit-keyed affected-analysis window for bench controls (OGC-1147).
     */
    List<Object[]> getAffectedSampleItemIdsByTestSectionAndTestCompletedInRange(String testSectionId, String testId,
            Timestamp lowDate, Timestamp highDate);

    /** Lab-unit-keyed counterpart used for cap-reason accuracy (OGC-1147). */
    boolean existsAnalysisCompletedBeforeByTestSectionAndTest(String testSectionId, String testId, Timestamp before);

    List<Analysis> getAnalysesForStatusId(String statusId);

    List<Analysis> getAnalysesForStatusIdExcludingQc(String statusId);

    List<Analysis> getCollectedAnalysesForStatusIdsExcludingQc(List<String> statusIds);

    int getCountOfAnalysesForStatusIds(List<String> statusIdList);

    int getCountOfAnalysesForStatusIdsExcludingQc(List<String> statusIdList);

    int getCountOfCollectedAnalysesForStatusIdsExcludingQc(List<String> statusIdList);

    List<Analysis> getAllMaxRevisionAnalysesPerTest(Test test);

    List<Analysis> getAnalysisByAccessionAndTestId(String accessionNumber, String testId);

    List<Analysis> getAnalysisCollectedOn(Date collectionDate);

    List<Analysis> getAllAnalysisByTestAndStatus(String testId, List<String> statusIdList);

    List<Analysis> getPendingAnalysesForWorkplan(List<String> statusIdList, List<String> testIdList,
            Collection<String> excludedAnalysisIds, int maxResults);

    List<Analysis> getAnalysesByIdsWithDetails(List<String> analysisIds);

    List<Analysis> getAnalysesBySampleItem(SampleItem sampleItem);

    List<Analysis> getAnalysesByVectorPoolId(String vectorPoolId);

    List<Analysis> getAllAnalysisByTestsAndStatus(List<String> testIdList, List<String> statusIdList);

    Analysis buildAnalysis(Test test, SampleItem sampleItem);

    void updateAnalysises(List<Analysis> cancelAnalysis, List<Analysis> newAnalysis, String sysUserId);

    void updateAllNoAuditTrail(List<Analysis> updatedAnalysis);

    void updateNoAuditTrail(Analysis analysis);

    String getTestDisplayName(Analysis analysis);

    String getCompletedDateForDisplay(Analysis analysis);

    String getAnalysisType(Analysis analysis);

    String getJSONMultiSelectResults(Analysis analysis);

    String getCSVMultiselectResults(Analysis analysis);

    Result getQuantifiedResult(Analysis analysis);

    String getStatusId(Analysis analysis);

    Boolean getTriggeredReflex(Analysis analysis);

    boolean resultIsConclusion(Result currentResult, Analysis analysis);

    boolean isParentNonConforming(Analysis analysis);

    Test getTest(Analysis analysis);

    List<Result> getResults(Analysis analysis);

    boolean hasBeenCorrectedSinceLastPatientReport(Analysis analysis);

    boolean patientReportHasBeenDone(Analysis analysis);

    /**
     * A patient report has shown this analysis's released result, so a change to
     * the value is a correction: the analysis was released before the last patient
     * report of its sample, or a correction since a report is already recorded. A
     * report printed while the result awaited release masked it, so changing that
     * result is not a correction.
     */
    boolean releasedResultHasBeenReported(Analysis analysis);

    String getNotesAsString(Analysis analysis, boolean prefixType, boolean prefixTimestamp, String noteSeparator,
            boolean excludeExternPrefix);

    String getOrderAccessionNumber(Analysis analysis);

    TypeOfSample getTypeOfSample(Analysis analysis);

    Panel getPanel(Analysis analysis);

    /**
     * The analysis's own section when one is assigned, else the test's home
     * section. Null only when neither is known.
     */
    TestSection getTestSection(Analysis analysis);

    List<Analysis> getAllAnalysisByTestsAndStatus(List<String> list, List<String> analysisStatusList,
            List<String> sampleStatusList);

    List<Analysis> get(List<String> value);

    List<Analysis> getAllAnalysisByTestsAndStatusAndCompletedDateRange(List<String> nfsTestIdList,
            List<String> analysisStatusList, List<String> sampleStatusList, Date lowDate, Date highDate);

    List<Analysis> getPageAnalysisByTestSectionAndStatus(String testSectionId, List<String> analysisStatusList,
            List<String> sampleStatusList);

    int getCountAnalysisByTestSectionAndStatus(String testSectionId, List<String> analysisStatusList,
            List<String> sampleStatusList);

    int getCountAnalysisByTestSectionAndStatusExcludingQc(String testSectionId, List<String> analysisStatusList,
            List<String> sampleStatusList);

    List<Analysis> getPageAnalysisByTestSectionAndStatus(String sectionId, List<String> statusList,
            boolean sortedByDateAndAccession);

    List<Analysis> getPageAnalysisByTestSectionAndStatusExcludingQc(String sectionId, List<String> statusList,
            boolean sortedByDateAndAccession);

    List<Analysis> getPageAnalysisAtAccessionNumberAndStatus(String accessionNumber, List<String> statusList,
            boolean sortedByDateAndAccession);

    List<Analysis> getPageAnalysisAtAccessionNumberAndStatusExcludingQc(String accessionNumber, List<String> statusList,
            boolean sortedByDateAndAccession);

    int getCountAnalysisByTestSectionAndStatus(String sectionId, List<String> statusList);

    int getCountAnalysisByTestSectionAndStatusExcludingQc(String sectionId, List<String> statusList);

    int getCountAnalysisByStatusFromAccession(List<String> analysisStatusList, List<String> sampleStatusList,
            String accessionNumber);

    List<Analysis> getPageAnalysisByStatusFromAccession(List<String> analysisStatusList, List<String> sampleStatusList,
            String accessionNumber);

    List<Analysis> getPageAnalysisByStatusFromAccession(List<String> analysisStatusList, List<String> sampleStatusList,
            String accessionNumber, String upperRangeAccessionNumber, boolean doRange, boolean finished);

    List<Analysis> getAnalysisForSiteBetweenResultDates(String referringSiteId, LocalDate lowerDate,
            LocalDate upperDate);

    List<Analysis> getStudyAnalysisForSiteBetweenResultDates(String referringSiteId, LocalDate lowerDate,
            LocalDate upperDate);

    List<Analysis> getAnalysesCompletedOnByStatusId(Date completedDate, String statusId);

    List<Analysis> getAnalysesResultEnteredOnExcludedByStatusId(Date completedDate, Set<String> statusIds);

    int getCountOfAnalysisCompletedOnByStatusId(Date completedDate, List<String> statusIds);

    int getCountOfAnalysisStartedOnByStatusId(Date startedDate, List<String> statusIds);

    /**
     * Test-section-scoped counterpart of
     * {@link #getCountOfAnalysesForStatusIdsExcludingQc(List)}. Returns 0 for an
     * empty section list.
     */
    int getCountOfAnalysesForStatusIdsAndTestSectionsExcludingQc(List<String> statusIdList,
            List<String> testSectionIds);

    /**
     * Test-section-scoped counterpart of
     * {@link #getCountOfCollectedAnalysesForStatusIdsExcludingQc(List)}. Returns 0
     * for an empty section list.
     */
    int getCountOfCollectedAnalysesForStatusIdsAndTestSectionsExcludingQc(List<String> statusIdList,
            List<String> testSectionIds);

    /**
     * Test-section-scoped counterpart of
     * {@link #getCountOfAnalysisCompletedOnByStatusId(Date, List)}. Returns 0 for
     * an empty section list.
     */
    int getCountOfAnalysisCompletedOnByStatusIdAndTestSections(Date completedDate, List<String> statusIds,
            List<String> testSectionIds);

    /**
     * Test-section-scoped counterpart of
     * {@link #getCountOfAnalysisStartedOnExcludedByStatusId(Date, Set)}. Returns 0
     * for an empty section list.
     */
    int getCountOfAnalysisStartedOnExcludedByStatusIdAndTestSections(Date startedDate, Set<String> statusIds,
            List<String> testSectionIds);

    /**
     * Test-section-scoped counterpart of
     * {@link #getCountOfAnalysisStartedOnByStatusId(Date, List)}. Returns 0 for an
     * empty section list.
     */
    int getCountOfAnalysisStartedOnByStatusIdAndTestSections(Date startedDate, List<String> statusIds,
            List<String> testSectionIds);

    /**
     * Analyses started on the given date with any of the statuses (same predicate
     * as the count).
     */
    List<Analysis> getAnalysisStartedOnByStatusId(Date startedDate, List<String> statusIds);

    String getMethodId(Analysis analysis);

    /**
     * The analysis of the test on the sample item: the oldest one that is not
     * cancelled, or the oldest cancelled one when the test was never ordered again.
     * A test cancelled and ordered again has two analyses on the item, and the new
     * one is the work in progress (OGC-1745).
     *
     * @param sampleItemId the sample item ID
     * @param testId       the test ID
     * @return the analysis, or null when the item never had the test
     */
    Analysis getAnalysisBySampleItemAndTest(String sampleItemId, String testId);

    /**
     * The analyses without each cancelled one whose test was ordered again on the
     * same sample item: a cancelled analysis is left out when the list holds a
     * later analysis of the same test on that item that is not cancelled. A
     * cancelled test that was not ordered again stays, so a report still prints it
     * as cancelled (OGC-1745).
     *
     * @param analyses the analyses of an order, in any order
     * @return the analyses kept, in the order given
     */
    List<Analysis> withoutReorderedCancellations(List<Analysis> analyses);
}
