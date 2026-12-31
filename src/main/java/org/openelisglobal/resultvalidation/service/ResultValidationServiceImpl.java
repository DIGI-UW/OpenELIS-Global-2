package org.openelisglobal.resultvalidation.service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.audittrail.dao.AuditTrailService;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IResultSaveService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.ResultSaveService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.QcEvaluation;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.dao.ValidationQcAcknowledgmentDAO;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.resultvalidation.exception.QcAcknowledgmentRequiredException;
import org.openelisglobal.resultvalidation.valueholder.ValidationQcAcknowledgment;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResultValidationServiceImpl implements ResultValidationService {

    private AnalysisService analysisService;
    private ResultService resultService;
    private NoteService noteService;
    private SampleService sampleService;

    @Autowired
    private ResultSelfValidationPolicy selfValidationPolicy;

    @Autowired
    private ValidationQcAcknowledgmentDAO qcAcknowledgmentDAO;
    @Autowired
    private AuditTrailService auditTrailService;
    @org.springframework.context.annotation.Lazy
    @Autowired
    private org.openelisglobal.resultrun.service.RunQcService runQcService;
    @org.springframework.context.annotation.Lazy
    @Autowired
    private org.openelisglobal.result.service.QcEvaluationService qcEvaluationService;
    @Autowired
    private org.openelisglobal.qc.dao.SampleItemQcProfileDAO sampleItemQcProfileDAO;
    @Autowired
    private ApplicationEventPublisher eventPublisher;

    public ResultValidationServiceImpl(AnalysisService analysisService, ResultService resultService,
            NoteService noteService, SampleService sampleService) {
        this.analysisService = analysisService;
        this.resultService = resultService;
        this.noteService = noteService;
        this.sampleService = sampleService;
    }

    @Override
    @Transactional
    public void persistdata(List<Result> deletableList, List<Analysis> analysisUpdateList,
            ArrayList<Result> resultUpdateList, List<AnalysisItem> resultItemList, ArrayList<Sample> sampleUpdateList,
            ArrayList<Note> noteUpdateList, IResultSaveService resultSaveService, List<IResultUpdate> updaters,
            String sysUserId) {
        java.util.Set<String> checked = new java.util.HashSet<>();
        for (Analysis analysis : analysisUpdateList) {
            selfValidationPolicy.requireCaseWriteAccess(analysis, sysUserId,
                    org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
            checked.add(analysis.getId());
            if (getFinalizedStatusId().equals(analysis.getStatusId()))
                selfValidationPolicy.requireAnotherValidator(analysis, sysUserId);
        }
        for (Result result : java.util.stream.Stream.concat(resultUpdateList.stream(), deletableList.stream())
                .toList()) {
            if (result.getAnalysis() != null && checked.add(result.getAnalysis().getId()))
                selfValidationPolicy.requireCaseWriteAccess(result.getAnalysis(), sysUserId,
                        org.openelisglobal.common.constants.Constants.ROLE_VALIDATION);
        }
        ResultSaveService.removeDeletedResultsInTransaction(deletableList, sysUserId);

        for (Result resultUpdate : resultUpdateList) {
            if (resultUpdate.getId() != null) {
                resultService.update(resultUpdate);
            } else {
                LogEvent.logWarn(this.getClass().getSimpleName(), "persistdata",
                        "validating a result that doesn't exist yet. Creating result.");
                String id = resultService.insert(resultUpdate);
                LogEvent.logWarn(this.getClass().getSimpleName(), "persistdata",
                        "Result with id: " + id + " created while validating");
            }
        }
        qcEvaluationService.reevaluateDuplicatesOf(resultUpdateList);

        // S-08 FR-04 release gate: refuse to release any analysis in this batch if its
        // batch (same sample) has failed QC samples without an acknowledgment row.
        enforceQcAcknowledgment(analysisUpdateList);

        // Once the client analyses are about to be released, transition any sibling QC
        // analyses on the same sample to Finalized too — leaves released_date null so
        // they aren't mistaken for released patient results, but lets the sample roll
        // up
        // to "Finished" via the existing finished-status check below.
        java.util.Map<String, Analysis> storedQcStates = transitionQcAnalysesInBatch(analysisUpdateList, sysUserId);

        // update analysis
        for (Analysis analysis : analysisUpdateList) {
            Analysis storedQcState = storedQcStates.get(analysis.getId());
            if (storedQcState != null) {
                analysisService.updateAgainst(analysis, storedQcState);
            } else {
                analysisService.update(analysis);
            }
        }

        runQcService.parentResultsSaved(resultUpdateList.stream().map(Result::getAnalysis)
                .filter(java.util.Objects::nonNull).map(Analysis::getId).toList(), sysUserId);

        checkIfSamplesFinished(resultItemList, sampleUpdateList);

        // update finished samples
        for (Sample sample : sampleUpdateList) {
            sampleService.update(sample);
        }

        // create or update notes
        for (Note note : noteUpdateList) {
            if (note != null) {
                if (note.getId() == null) {
                    if (!noteService.duplicateNoteExists(note)) {
                        noteService.insert(note);
                    }
                } else {
                    noteService.update(note);
                }
            }
        }

        for (IResultUpdate updater : updaters) {
            updater.transactionalUpdate(resultSaveService);
        }

        eventPublisher.publishEvent(ResultsValidatedEvent.finalized(analysisUpdateList));
    }

    private void checkIfSamplesFinished(List<AnalysisItem> resultItemList, List<Sample> sampleUpdateList) {
        String currentSampleId = "";
        boolean sampleFinished = true;
        List<Integer> sampleFinishedStatus = getSampleFinishedStatuses();

        for (AnalysisItem analysisItem : resultItemList) {
            String analysisSampleId = sampleService.getSampleByAccessionNumber(analysisItem.getAccessionNumber())
                    .getId();
            if (!analysisSampleId.equals(currentSampleId)) {

                currentSampleId = analysisSampleId;

                List<Analysis> analysisList = analysisService.getAnalysesBySampleId(currentSampleId);

                for (Analysis analysis : analysisList) {
                    if (!sampleFinishedStatus.contains(Integer.parseInt(analysis.getStatusId()))) {
                        sampleFinished = false;
                        break;
                    }
                }

                if (sampleFinished) {
                    Sample sample = sampleService.get(currentSampleId);
                    sample.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(OrderStatus.Finished));
                    sampleUpdateList.add(sample);
                }

                sampleFinished = true;
            }
        }
    }

    /**
     * Returns the release-status id (Finalized). Cached on first call.
     */
    private String getFinalizedStatusId() {
        return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized);
    }

    /**
     * Transitions QC analyses (BLANK / DUPLICATE / CONTROL) on any sample whose
     * client analyses are being released to Finalized status, so the sample as a
     * whole can roll up to "Finished". {@code released_date} is intentionally left
     * null — QC results aren't released to patients. A cancelled QC analysis stays
     * cancelled.
     *
     * @return each transitioned analysis as stored before the transition, by id, so
     *         its update is audited against the status it left: the analysis is
     *         changed in place in this session, where the audit's own re-read would
     *         return the changed instance
     */
    private java.util.Map<String, Analysis> transitionQcAnalysesInBatch(List<Analysis> analysisUpdateList,
            String sysUserId) {
        java.util.Map<String, Analysis> storedStates = new java.util.HashMap<>();
        if (analysisUpdateList == null || analysisUpdateList.isEmpty()) {
            return storedStates;
        }
        String finalizedStatusId = getFinalizedStatusId();
        java.util.Set<String> samplesBeingReleased = new java.util.HashSet<>();
        for (Analysis a : analysisUpdateList) {
            if (finalizedStatusId.equals(a.getStatusId()) && a.getSampleItem() != null
                    && a.getSampleItem().getSample() != null) {
                samplesBeingReleased.add(a.getSampleItem().getSample().getId());
            }
        }
        if (samplesBeingReleased.isEmpty()) {
            return storedStates;
        }

        String canceledStatusId = SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled);
        java.util.Set<String> alreadyInUpdateList = new java.util.HashSet<>();
        for (Analysis a : analysisUpdateList) {
            alreadyInUpdateList.add(a.getId());
        }

        for (String sampleId : samplesBeingReleased) {
            List<Analysis> batch = analysisService.getAnalysesBySampleId(sampleId);
            if (batch == null) {
                continue;
            }
            for (Analysis sibling : batch) {
                if (sibling.getSampleItem() == null || sibling.getSampleItem().getId() == null) {
                    continue;
                }
                if (alreadyInUpdateList.contains(sibling.getId())) {
                    continue;
                }
                if (finalizedStatusId.equals(sibling.getStatusId()) || canceledStatusId.equals(sibling.getStatusId())) {
                    continue;
                }
                Integer sampleItemIdInt;
                try {
                    sampleItemIdInt = Integer.valueOf(sibling.getSampleItem().getId());
                } catch (NumberFormatException e) {
                    continue;
                }
                if (sampleItemQcProfileDAO.findBySampleItemId(sampleItemIdInt).isEmpty()) {
                    continue;
                }
                storedStates.put(sibling.getId(), analysisService.getStoredCopy(sibling.getId()));
                sibling.setStatusId(finalizedStatusId);
                sibling.setSysUserId(sysUserId);
                // released_date intentionally left null — these are QC results, not
                // released patient results.
                analysisUpdateList.add(sibling);
            }
        }
        return storedStates;
    }

    /**
     * Throws {@link QcAcknowledgmentRequiredException} if any analysis being
     * transitioned to Finalized belongs to a batch (sample) that has failed QC
     * results without a corresponding acknowledgment row.
     */
    private void enforceQcAcknowledgment(List<Analysis> analysisUpdateList) {
        if (analysisUpdateList == null || analysisUpdateList.isEmpty()) {
            return;
        }

        String finalizedStatusId = getFinalizedStatusId();
        // Distinct sample ids whose batch we need to gate-check.
        java.util.Set<String> sampleIdsToCheck = new java.util.HashSet<>();
        for (Analysis a : analysisUpdateList) {
            if (finalizedStatusId.equals(a.getStatusId()) && a.getSampleItem() != null
                    && a.getSampleItem().getSample() != null) {
                sampleIdsToCheck.add(a.getSampleItem().getSample().getId());
            }
        }
        if (sampleIdsToCheck.isEmpty()) {
            return;
        }

        java.util.List<String> unacknowledged = new java.util.ArrayList<>();
        for (String sampleId : sampleIdsToCheck) {
            List<Analysis> batch = analysisService.getAnalysesBySampleId(sampleId);
            if (batch == null) {
                continue;
            }
            for (Analysis sibling : batch) {
                List<Result> siblingResults = resultService.getResultsByAnalysis(sibling);
                if (siblingResults == null) {
                    continue;
                }
                boolean failed = false;
                for (Result r : siblingResults) {
                    if (r.getQcEvaluation() == QcEvaluation.FAIL) {
                        failed = true;
                        break;
                    }
                }
                if (!failed) {
                    continue;
                }
                Integer analysisIdInt;
                try {
                    analysisIdInt = Integer.valueOf(sibling.getId());
                } catch (NumberFormatException e) {
                    continue;
                }
                if (qcAcknowledgmentDAO.findByAnalysisId(analysisIdInt).isEmpty()) {
                    unacknowledged.add(sibling.getId());
                }
            }
        }

        if (!unacknowledged.isEmpty()) {
            throw new QcAcknowledgmentRequiredException(
                    "QC failures must be acknowledged before releasing results. Unacknowledged analyses: "
                            + unacknowledged);
        }
    }

    @Override
    @Transactional
    public void persistQcAcknowledgment(ValidationQcAcknowledgment acknowledgment) {
        qcAcknowledgmentDAO.insert(acknowledgment);
        // Mirror to the generic history audit trail (S-08 FR-04 requires acknowledgment
        // + justification to be in the audit trail; the dedicated table holds the full
        // record, this row makes it discoverable from the standard audit-trail UI).
        if (acknowledgment.getAcknowledgedBy() != null) {
            auditTrailService.saveNewHistory(acknowledgment, acknowledgment.getAcknowledgedBy().toString(),
                    "validation_qc_acknowledgment");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ValidationQcAcknowledgment> getQcAcknowledgmentsByAnalysisId(Integer analysisId) {
        return qcAcknowledgmentDAO.findByAnalysisId(analysisId);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> getAcknowledgedAnalysisIds(Collection<String> analysisIds) {
        return qcAcknowledgmentDAO.findAcknowledgedAnalysisIds(numericIds(analysisIds)).stream().map(String::valueOf)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional
    public int acknowledgeQcFailures(Collection<String> analysisIds, Integer acknowledgedBy, String justification) {
        Set<Integer> pending = new LinkedHashSet<>(numericIds(analysisIds));
        pending.removeAll(qcAcknowledgmentDAO.findAcknowledgedAnalysisIds(pending));
        Timestamp now = new Timestamp(System.currentTimeMillis());
        for (Integer analysisId : pending) {
            ValidationQcAcknowledgment acknowledgment = new ValidationQcAcknowledgment();
            acknowledgment.setAnalysisId(analysisId);
            acknowledgment.setAcknowledgedBy(acknowledgedBy);
            acknowledgment.setAcknowledgedAt(now);
            acknowledgment.setJustification(justification);
            persistQcAcknowledgment(acknowledgment);
        }
        return pending.size();
    }

    private static List<Integer> numericIds(Collection<String> ids) {
        if (ids == null) {
            return new ArrayList<>();
        }
        return ids.stream().filter(id -> id != null && !id.isEmpty() && id.chars().allMatch(Character::isDigit))
                .map(Integer::valueOf).distinct().collect(Collectors.toList());
    }

    private List<Integer> getSampleFinishedStatuses() {
        ArrayList<Integer> sampleFinishedStatus = new ArrayList<>();
        sampleFinishedStatus.add(
                Integer.parseInt(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized)));
        sampleFinishedStatus.add(
                Integer.parseInt(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled)));
        sampleFinishedStatus.add(Integer.parseInt(
                SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NonConforming_depricated)));
        return sampleFinishedStatus;
    }
}
