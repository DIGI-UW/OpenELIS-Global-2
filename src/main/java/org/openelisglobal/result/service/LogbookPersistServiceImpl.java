package org.openelisglobal.result.service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.ResultSaveService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.orderresult.OrderResponseWorker.Event;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.qaevent.service.TestRejectionNceService;
import org.openelisglobal.referral.service.ReferralResultService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.service.ReferralSetService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralResult;
import org.openelisglobal.referral.valueholder.ReferralSet;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.testcalculated.action.util.TestCalculatedUtil;
import org.openelisglobal.testreflex.action.util.TestReflexBean;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.openelisglobal.validationpolicy.service.AnalysisAutoReleaseService;
import org.openelisglobal.vector.deconvolution.service.VectorDeconvolutionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LogbookPersistServiceImpl implements LogbookResultsPersistService {

    @Autowired
    private org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy selfValidationPolicy;

    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private ResultSignatureService resultSigService;
    @Autowired
    private ResultInventoryService resultInventoryService;
    @Autowired
    private NoteService noteService;
    @Autowired
    private TestRejectionNceService testRejectionNceService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private ReferralService referralService;
    @Autowired
    private ReferralResultService referralResultService;
    @Autowired
    private ReferralSetService referralSetService;
    @Autowired
    private QcEvaluationService qcEvaluationService;
    @Autowired
    private VectorDeconvolutionService vectorDeconvolutionService;
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    @Lazy
    @Autowired
    private AnalysisAutoReleaseService autoReleaseService;
    @Autowired
    private IStatusService statusService;

    @Override
    @Transactional
    public List<Analysis> persistDataSet(ResultsUpdateDataSet actionDataSet, List<IResultUpdate> updaters,
            String sysUserId) {
        for (Analysis analysis : actionDataSet.getModifiedAnalysis()) {
            selfValidationPolicy.requireCaseWriteAccess(analysis, sysUserId,
                    org.openelisglobal.common.constants.Constants.ROLE_RESULTS);
        }
        for (Note note : actionDataSet.getNoteList()) {
            // A note already recorded on the analysis (the same text posted again with
            // a row) is kept once; refusing it used to fail the whole save, value and
            // all, as "An error occurred while updating" (OGC-1569).
            if (noteService.duplicateNoteExists(note)) {
                continue;
            }
            noteService.insert(note);
            // Every rejection opens its NCE (trigger: TEST_REJECTION). All
            // rejection paths funnel through this persist, so the hook lives
            // here, not in each controller. A failed NCE must never block a
            // tech saving results — log and move on.
            if (Note.REJECT_REASON.equals(note.getNoteType())) {
                try {
                    testRejectionNceService.createForRejection(note);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "persistDataSet",
                            "NCE creation for rejected analysis " + note.getReferenceId() + " failed: "
                                    + e.getMessage());
                }
            }
        }

        for (ResultSet resultSet : actionDataSet.getNewResults()) {
            resultSet.result.setResultEvent(Event.PRELIMINARY_RESULT);
            resultSet.result.setFhirUuid(UUID.randomUUID());
            String resultId;

            // Check if result already exists for this specific Analysis (not Sample+Test)
            // This allows different aliquots (SampleItems) of the same sample to have
            // results for the same test type, since each aliquot has its own Analysis
            if (resultSet.result.getId() == null) {
                qcEvaluationService.evaluateQc(resultSet.result);
                resultId = resultService.insert(resultSet.result);
            } else {
                continue;
            }

            if (resultSet.signature != null) {
                resultSet.signature.setResultId(resultSet.result.getId());
                resultSigService.insert(resultSet.signature);
            }

            if (resultSet.testKit != null && resultSet.testKit.getInventoryLocationId() != null) {
                resultSet.testKit.setResultId(resultSet.result.getId());
                resultInventoryService.insert(resultSet.testKit);
            }
            resultSet.result.setId(resultId);
        }

        for (ReferralSet referralSet : actionDataSet.getSavableReferralSets()) {
            if (referralSet != null) {
                saveReferralsWithRequiredObjects(referralSet, sysUserId);
            }
        }

        for (ResultSet resultSet : actionDataSet.getModifiedResults()) {
            resultSet.result.setResultEvent(Event.RESULT);
            qcEvaluationService.evaluateQc(resultSet.result);
            resultService.update(resultSet.result);

            if (resultSet.signature != null) {
                resultSet.signature.setResultId(resultSet.result.getId());
                if (resultSet.alwaysInsertSignature) {
                    resultSigService.insert(resultSet.signature);
                } else {
                    resultSigService.update(resultSet.signature);
                }
            }

            if (resultSet.testKit != null && resultSet.testKit.getInventoryLocationId() != null) {
                resultSet.testKit.setResultId(resultSet.result.getId());
                if (resultSet.testKit.getId() == null) {
                    resultInventoryService.insert(resultSet.testKit);
                } else {
                    resultInventoryService.update(resultSet.testKit);
                }
            }
        }

        qcEvaluationService.reevaluateDuplicatesOf(java.util.stream.Stream
                .concat(actionDataSet.getNewResults().stream(), actionDataSet.getModifiedResults().stream())
                .map(resultSet -> resultSet.result).toList());

        for (Analysis analysis : actionDataSet.getModifiedAnalysis()) {
            analysisService.update(analysis);
        }

        ResultSaveService.removeDeletedResultsInTransaction(actionDataSet.getDeletableResults(), sysUserId);

        List<Analysis> reflexAnalysises = setTestReflexes(actionDataSet, sysUserId);

        setSampleStatus(actionDataSet, sysUserId);

        evaluateVectorResults(actionDataSet, sysUserId);

        advanceReferralsForManualEntry(actionDataSet, sysUserId);

        for (IResultUpdate updater : updaters) {
            updater.transactionalUpdate(actionDataSet);
        }

        String finalizedId = statusService.getStatusID(AnalysisStatus.Finalized);
        List<Analysis> releasedAtEntry = actionDataSet.getModifiedAnalysis().stream()
                .filter(analysis -> actionDataSet.getReleasedAtEntry().contains(analysis.getId())
                        && finalizedId.equals(analysis.getStatusId()))
                .toList();
        if (!releasedAtEntry.isEmpty()) {
            autoReleaseService.record(releasedAtEntry, sysUserId);
        }

        // Results finalized at entry skip validation, so announce them here too,
        // but not the ones that were already finalized before this save.
        eventPublisher.publishEvent(ResultsValidatedEvent.finalized(actionDataSet.getModifiedAnalysis().stream()
                .filter(analysis -> !actionDataSet.getFinalizedBeforeSave().contains(analysis.getId())).toList()));
        return reflexAnalysises;
    }

    /**
     * OGC-799 Manual Entry hook: when a Result is saved against an Analysis whose
     * Referral is still Outstanding, advance the referral to COMPLETED and set its
     * manually_entered flag so the row routes from Outstanding → History. Only the
     * referral's own bookkeeping is touched — the Analysis status stays under the
     * Result Validation workflow's control.
     *
     * <p>
     * {@code markReferralCompletedFromManualEntry} joins this transaction rather
     * than opening its own: {@code persistDataSet} has already flushed the Analysis
     * updates above and holds those row locks, so a second connection writing the
     * same rows would block indefinitely. The per-referral catch keeps an expected
     * no-op or a FHIR-sync problem from aborting the result save; a genuine DB
     * failure inside the joined transaction still rolls the whole save back, which
     * is the correct outcome once both writes share one transaction.
     */
    private void advanceReferralsForManualEntry(ResultsUpdateDataSet actionDataSet, String sysUserId) {
        Set<String> analysisIds = new HashSet<>();
        for (ResultSet rs : actionDataSet.getNewResults()) {
            collectAnalysisId(rs, analysisIds);
        }
        for (ResultSet rs : actionDataSet.getModifiedResults()) {
            collectAnalysisId(rs, analysisIds);
        }
        // A refer-out saved in this same request is a request going out, not a result
        // coming back from the reference lab. Completing it here would close it the
        // instant it was raised (OGC-1188).
        Set<String> referralsRaisedInThisSave = new HashSet<>();
        for (ReferralSet referralSet : actionDataSet.getSavableReferralSets()) {
            if (referralSet != null && referralSet.getReferral() != null && referralSet.getReferral().getId() != null) {
                referralsRaisedInThisSave.add(referralSet.getReferral().getId());
            }
        }
        for (String analysisId : analysisIds) {
            try {
                Referral referral = referralService.getReferralByAnalysisId(analysisId);
                if (referral != null && referral.getId() != null
                        && !referralsRaisedInThisSave.contains(referral.getId())) {
                    referralService.markReferralCompletedFromManualEntry(referral.getId(), sysUserId);
                    recordReferenceLabReportDate(referral.getId(), reportDateFor(actionDataSet, analysisId), sysUserId);
                }
            } catch (Exception e) {
                LogEvent.logError(this.getClass().getSimpleName(), "advanceReferralsForManualEntry",
                        "failed to advance referral for analysis " + analysisId);
                LogEvent.logError(e);
            }
        }
    }

    /**
     * The date the reference laboratory itself reported the result, as typed on the
     * row being saved. Only the electronic path used to set it, so a manually
     * entered result left the External Referrals report's report-date column blank.
     */
    private String reportDateFor(ResultsUpdateDataSet actionDataSet, String analysisId) {
        for (TestResultItem item : actionDataSet.getModifiedItems()) {
            if (analysisId.equals(item.getAnalysisId()) && item.getReferralItem() != null) {
                return item.getReferralItem().getReferredReportDate();
            }
        }
        return null;
    }

    private void recordReferenceLabReportDate(String referralId, String reportDate, String sysUserId) {
        if (GenericValidator.isBlankOrNull(reportDate)) {
            return;
        }
        Timestamp reported = DateUtil.convertStringDateToTruncatedTimestamp(reportDate);
        if (reported == null) {
            return;
        }
        for (ReferralResult referralResult : referralResultService.getReferralResultsForReferral(referralId)) {
            referralResult.setReferralReportDate(reported);
            referralResult.setSysUserId(sysUserId);
            referralResultService.update(referralResult);
        }
    }

    private void collectAnalysisId(ResultSet rs, Set<String> analysisIds) {
        if (rs != null && rs.result != null && rs.result.getAnalysis() != null
                && rs.result.getAnalysis().getId() != null) {
            analysisIds.add(rs.result.getAnalysis().getId());
        }
    }

    private void evaluateVectorResults(ResultsUpdateDataSet actionDataSet, String sysUserId) {
        Set<ResultSet> evaluated = new HashSet<>();
        evaluated.addAll(actionDataSet.getNewResults());
        evaluated.addAll(actionDataSet.getModifiedResults());
        for (ResultSet resultSet : evaluated) {
            if (resultSet == null || resultSet.result == null) {
                continue;
            }
            org.openelisglobal.analysis.valueholder.Analysis analysis = resultSet.result.getAnalysis();
            if (analysis == null || analysis.getVectorPoolId() == null || analysis.getVectorPoolId().isBlank()) {
                continue;
            }
            try {
                Long poolId = Long.valueOf(analysis.getVectorPoolId());
                vectorDeconvolutionService.evaluateResultEntered(poolId, sysUserId);
            } catch (NumberFormatException e) {
                // pool id not numeric — skip silently
            }
        }
        // Completion is now triggered by confirmResultForAllMembers(), not by result
        // entry — so evaluateChildResultsForCompletion is no longer called here.
    }

    private void saveReferralsWithRequiredObjects(ReferralSet referralSet, String sysUserId) {

        if (referralSet.getReferral().getId() != null) {
            referralService.update(referralSet.getReferral());
            referralSetService.updateReferralSets(Arrays.asList(referralSet), new ArrayList<>(), new HashSet<>(),
                    new ArrayList<>(), sysUserId);
        } else {
            // a brand-new referral (results-entry refer-out) is fully persisted
            // right here; running updateReferralSets on it as well re-saved the
            // referenced Result through a merge-detached copy whose version was
            // already stale from this request's own result save — an
            // OptimisticLockException that failed the whole save (OGC-1023). The
            // update pass belongs to the referred-out page's edit flow only.
            Referral referral = referralSet.getReferral();
            referralService.insert(referral);
            referralSetService.insertInitialDraftHistory(referral.getId(), sysUserId);
            // The send date the bench entered on the Refer Out row IS the handoff: the
            // specimen left with it, so dispatch now rather than waiting for a shipment
            // box that this workflow never creates. Dispatch is what writes the history
            // row, pushes the FHIR Task the reference lab polls for, and fires the
            // notification. Without a date the referral stays DRAFT for a box to send
            // (OGC-1188).
            if (referral.getSentDate() != null) {
                referralService.dispatchReferral(referral.getId(), referral.getSentDate(), sysUserId,
                        "Handed off from Result Entry");
            }
            ReferralResult referralResult = referralSet.getNextReferralResult();
            referralResult.setReferralId(referral.getId());
            referralResult.setSysUserId(sysUserId);
            referralResultService.insert(referralResult);
            if (referralSet.getNote() != null) {
                noteService.insert(referralSet.getNote());
            }
        }
    }

    /**
     * The tests reflex and calculation rules generated. A calculation may fill the
     * analysis a reflex has just added; that generated test is listed once.
     */
    protected List<Analysis> setTestReflexes(ResultsUpdateDataSet actionDataSet, String sysUserId) {
        TestReflexUtil testReflexUtil = new TestReflexUtil();
        TestCalculatedUtil testCaliculatedUtil = new TestCalculatedUtil();
        // A copy, not the data set's own list: getNewResults() hands back the
        // live collection, so appending the modified results to it left every
        // edited result filed as newly entered as well. Callers that go on to
        // read both lists - the two result-entry controllers, which evaluate
        // alert rules over new plus modified - then saw each edit twice and
        // raised the alert twice.
        List<ResultSet> allResults = new ArrayList<>(actionDataSet.getNewResults());
        allResults.addAll(actionDataSet.getModifiedResults());
        List<Analysis> reflexAnalysises = testReflexUtil
                .addNewTestsToDBForReflexTests(convertToTestReflexBeanList(allResults), sysUserId);
        testReflexUtil.updateModifiedReflexes(convertToTestReflexBeanList(actionDataSet.getModifiedResults()),
                sysUserId);
        List<Analysis> caclculatedAnalyses = testCaliculatedUtil.addNewTestsToDBForCalculatedTests(allResults,
                sysUserId);
        actionDataSet.getCalculatedResults().addAll(testCaliculatedUtil.getCalculatedResults());
        for (Analysis calculated : caclculatedAnalyses) {
            if (reflexAnalysises.stream()
                    .noneMatch(added -> added.getId() != null && added.getId().equals(calculated.getId()))) {
                reflexAnalysises.add(calculated);
            }
        }
        return reflexAnalysises;
    }

    private List<TestReflexBean> convertToTestReflexBeanList(List<ResultSet> resultSetList) {
        List<TestReflexBean> reflexBeanList = new ArrayList<>();

        for (ResultSet resultSet : resultSetList) {
            TestReflexBean reflex = new TestReflexBean();
            reflex.setPatient(resultSet.patient);

            if (resultSet.triggersToSelectedReflexesMap.size() > 0 && resultSet.multipleResultsForAnalysis) {
                for (String trigger : resultSet.triggersToSelectedReflexesMap.keySet()) {
                    if (trigger.equals(resultSet.result.getValue())) {
                        HashMap<String, List<String>> reducedMap = new HashMap<>(1);
                        reducedMap.put(trigger, resultSet.triggersToSelectedReflexesMap.get(trigger));
                        reflex.setTriggersToSelectedReflexesMap(reducedMap);
                    }
                }
                if (reflex.getTriggersToSelectedReflexesMap() == null) {
                    reflex.setTriggersToSelectedReflexesMap(new HashMap<String, List<String>>());
                }
            } else {
                reflex.setTriggersToSelectedReflexesMap(resultSet.triggersToSelectedReflexesMap);
            }

            reflex.setResult(resultSet.result);
            reflex.setSample(resultSet.sample);
            reflexBeanList.add(reflex);
        }

        return reflexBeanList;
    }

    private void setSampleStatus(ResultsUpdateDataSet actionDataSet, String sysUserId) {
        Set<Sample> sampleSet = new HashSet<>();

        for (ResultSet resultSet : actionDataSet.getNewResults()) {
            sampleSet.add(resultSet.sample);
        }

        String sampleTestingStartedId = SpringContext.getBean(IStatusService.class).getStatusID(OrderStatus.Started);
        String sampleNonConformingId = SpringContext.getBean(IStatusService.class)
                .getStatusID(OrderStatus.NonConforming_depricated);

        for (Sample sample : sampleSet) {
            if (!(sample.getStatusId().equals(sampleNonConformingId)
                    || sample.getStatusId().equals(sampleTestingStartedId))) {
                Sample newSample = sampleService.get(sample.getId());

                newSample.setStatusId(sampleTestingStartedId);
                newSample.setSysUserId(sysUserId);
                sampleService.update(newSample);
            }
        }
    }
}
