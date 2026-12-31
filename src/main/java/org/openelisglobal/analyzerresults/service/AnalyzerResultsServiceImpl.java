package org.openelisglobal.analyzerresults.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyzerresults.dao.AnalyzerResultsDAO;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.analyzerresults.valueholder.SampleGrouping;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.RecordStatus;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultrun.service.ResultRunService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testcalculated.action.util.TestCalculatedUtil;
import org.openelisglobal.testreflex.action.util.TestReflexBean;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyzerResultsServiceImpl extends AuditableBaseObjectServiceImpl<AnalyzerResults, String>
        implements AnalyzerResultsService {
    @Autowired
    protected AnalyzerResultsDAO baseObjectDAO;

    @Autowired
    private NoteService noteService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultService resultService;
    @Autowired
    @Lazy
    private ResultRunService resultRunService;
    @Autowired
    @Lazy
    private org.openelisglobal.result.service.QcEvaluationService qcEvaluationService;

    AnalyzerResultsServiceImpl() {
        super(AnalyzerResults.class);
        this.auditTrailLog = true;
    }

    @Override
    protected AnalyzerResultsDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerResults> getResultsbyAnalyzer(String analyzerId) {
        return baseObjectDAO.getAllMatchingOrdered("analyzerId", analyzerId, "id", false);
    }

    @Override
    public AnalyzerResults readAnalyzerResults(String idString) {
        return getBaseObjectDAO().readAnalyzerResults(idString);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerResults> findHeldMappingResultsByAnalyzer(String analyzerId) {
        return getBaseObjectDAO().findHeldMappingResultsByAnalyzer(analyzerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> countHeldResultsByAnalyzerIds(List<String> analyzerIds) {
        return getBaseObjectDAO().countHeldResultsByAnalyzerIds(analyzerIds);
    }

    /**
     * Stage each distinct delivery. The importer owns replay prevention through
     * durable receipts; similar results remain visible for explicit local review.
     * Held recovery updates its retained row by ID, never by value or timestamp.
     */
    @Override
    @Transactional
    public void insertAnalyzerResults(List<AnalyzerResults> results, String sysUserId) {
        try {
            for (AnalyzerResults result : results) {
                // A control material is reused across independent runs. Delivery receipts
                // reject retransmissions; patient duplicate review must not suppress QC.
                List<AnalyzerResults> previous = result.getIsControl() ? List.of()
                        : baseObjectDAO.getDuplicateResultByAccessionAndTest(result);
                AnalyzerResults prior = previous == null || previous.isEmpty() ? null : previous.get(0);
                AnalyzerResults earlierReading = prior != null || result.getIsControl() ? null
                        : earlierReadingOf(result);
                if (prior != null) {
                    result.setDuplicateAnalyzerResultId(prior.getId());
                    result.setReadOnly(true);
                } else if (earlierReading != null) {
                    result.setDuplicateAnalyzerResultId(earlierReading.getId());
                    result.setReadOnly(true);
                }
                result.setSysUserId(sysUserId);
                String id = insert(result);
                result.setId(id);
                if (prior != null) {
                    prior.setDuplicateAnalyzerResultId(id);
                    prior.setSysUserId(sysUserId);
                    update(prior);
                }
            }
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in AnalyzerResult insertAnalyzerResult()", e);
        }
    }

    /**
     * Every way a value leaves staging (accepted, rejected, ignored, dismissed or
     * remapped away) passes here, so the run it came in is told once.
     */
    @Override
    @Transactional
    public void delete(AnalyzerResults analyzerResult) {
        Long runId = analyzerResult.getRunId();
        super.delete(analyzerResult);
        resultRunService.rowLeftStaging(runId, analyzerResult.getSysUserId());
    }

    @Override
    @Transactional
    public List<Result> persistAnalyzerResults(List<AnalyzerResults> deletableAnalyzerResults,
            List<SampleGrouping> sampleGroupList, String sysUserId) {
        removeFromReview(deletableAnalyzerResults, sysUserId);

        return insertResults(sampleGroupList, sysUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isCopyOfAStagedReading(AnalyzerResults row) {
        return isUnheldCopy(row) && otherReadingsOf(row).stream().anyMatch(other -> stagedBefore(other, row));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean differsFromEarlierReadings(AnalyzerResults row) {
        if (!isUnheldCopy(row)) {
            return false;
        }
        List<AnalyzerResults> earlier = otherReadingsOf(row).stream().filter(other -> stagedBefore(other, row))
                .toList();
        return !earlier.isEmpty() && earlier.stream().noneMatch(other -> sameValue(row, other));
    }

    @Override
    @Transactional
    public void removeFromReview(List<AnalyzerResults> rows, String sysUserId) {
        Set<String> handledIds = new HashSet<>();
        rows.forEach(row -> handledIds.add(row.getId()));
        List<AnalyzerResults> handled = new ArrayList<>();
        for (AnalyzerResults row : rows) {
            AnalyzerResults staged = get(row.getId());
            staged.setSysUserId(sysUserId);
            handled.add(staged);
        }
        Map<String, List<AnalyzerResults>> readings = new LinkedHashMap<>();
        handled.stream().filter(row -> !row.getIsControl())
                .forEach(row -> readings.computeIfAbsent(readingKeyOf(row), key -> new ArrayList<>()).add(row));
        readings.values().forEach(reading -> settleReadingsAfter(reading, handledIds, sysUserId));
        handled.forEach(this::delete);
    }

    /**
     * OGC-1667: the readings of a test staged after a decided one leave review with
     * it, message by message, oldest first. A message whose every value, with its
     * units, is a value of the decided reading is that reading sent again and is
     * removed. The first message with another value is a different reading: it is
     * reviewed as a reading of its own, whole, and the messages after it wait on
     * it. Completion times cannot tell them apart: many instruments and parts carry
     * none, so the receipt time stands in.
     */
    private void settleReadingsAfter(List<AnalyzerResults> reading, Set<String> handledIds, String sysUserId) {
        long decidedUpTo = reading.stream().mapToLong(AnalyzerResultsServiceImpl::idOf).max().orElse(0);
        Map<String, List<AnalyzerResults>> laterByMessage = new LinkedHashMap<>();
        otherReadingsOf(reading.get(0)).stream()
                .filter(row -> !handledIds.contains(row.getId()) && isUnheldCopy(row) && idOf(row) > decidedUpTo)
                .sorted(Comparator.comparing(AnalyzerResultsServiceImpl::idOf))
                .forEach(row -> laterByMessage.computeIfAbsent(readingKeyOf(row), key -> new ArrayList<>()).add(row));
        for (List<AnalyzerResults> later : laterByMessage.values()) {
            later.forEach(row -> row.setSysUserId(sysUserId));
            if (later.stream().allMatch(row -> reading.stream().anyMatch(decided -> sameValue(row, decided)))) {
                later.forEach(row -> {
                    handledIds.add(row.getId());
                    delete(row);
                });
                continue;
            }
            later.forEach(row -> {
                row.setReadOnly(false);
                row.setDuplicateAnalyzerResultId(null);
                update(row);
            });
            return;
        }
    }

    /**
     * The staged rows of the other readings of this row's test on its tube: every
     * part of the other messages. A row of no known message has only the rows of
     * its own part as readings, as it was staged.
     */
    private List<AnalyzerResults> otherReadingsOf(AnalyzerResults row) {
        String message = messageOf(row);
        if (message == null) {
            List<AnalyzerResults> samePart = baseObjectDAO.getDuplicateResultByAccessionAndTest(row);
            return samePart == null ? List.of()
                    : samePart.stream().filter(other -> !other.getId().equals(row.getId())).toList();
        }
        return baseObjectDAO.getStagedRowsOfTest(row).stream().filter(other -> !message.equals(messageOf(other)))
                .toList();
    }

    /**
     * OGC-1667: the reading a row of a later message follows, while another message
     * of its test on its tube is still staged: the main row of the latest such
     * message, else its first row.
     */
    private AnalyzerResults earlierReadingOf(AnalyzerResults row) {
        if (messageOf(row) == null) {
            return null;
        }
        List<AnalyzerResults> others = otherReadingsOf(row);
        if (others.isEmpty()) {
            return null;
        }
        String latest = readingKeyOf(others.get(others.size() - 1));
        List<AnalyzerResults> reading = others.stream().filter(other -> latest.equals(readingKeyOf(other))).toList();
        return reading.stream().filter(other -> other.getComponentId() == null).findFirst().orElse(reading.get(0));
    }

    /**
     * The message a staged row arrived in: its run, one per message; else the
     * message the instrument sent it in. Null when neither is known.
     */
    private static String messageOf(AnalyzerResults row) {
        if (row.getRunId() != null) {
            return "run:" + row.getRunId();
        }
        if (GenericValidator.isBlankOrNull(row.getSourceConnectionId())
                || GenericValidator.isBlankOrNull(row.getSourceMessageId())) {
            return null;
        }
        return "message:" + row.getSourceConnectionId() + "|" + row.getSourceMessageId();
    }

    /** One reading: the rows of one message, or a row of no known message alone. */
    private static String readingKeyOf(AnalyzerResults row) {
        String message = messageOf(row);
        return message == null ? "row:" + row.getId() : message;
    }

    private static boolean isUnheldCopy(AnalyzerResults row) {
        return row != null && row.isReadOnly() && !row.getIsControl()
                && GenericValidator.isBlankOrNull(row.getImportIssueReason());
    }

    /** The same part with the same instrument value and units. */
    private static boolean sameValue(AnalyzerResults row, AnalyzerResults other) {
        return Objects.equals(row.getComponentId(), other.getComponentId())
                && Objects.equals(row.getRawSubIdentity(), other.getRawSubIdentity())
                && Objects.equals(instrumentValue(row), instrumentValue(other))
                && Objects.equals(row.getUnits(), other.getUnits());
    }

    private static String instrumentValue(AnalyzerResults row) {
        return GenericValidator.isBlankOrNull(row.getRawResultValue()) ? row.getResult() : row.getRawResultValue();
    }

    private static boolean stagedBefore(AnalyzerResults earlier, AnalyzerResults later) {
        return idOf(earlier) < idOf(later);
    }

    private static long idOf(AnalyzerResults row) {
        return Long.parseLong(row.getId());
    }

    private List<Result> insertResults(List<SampleGrouping> sampleGroupList, String sysUserId) {
        for (SampleGrouping grouping : sampleGroupList) {
            if (grouping.addSample) {
                // try {
                sampleService.insertDataWithAccessionNumber(grouping.sample);
                // } catch (LIMSRuntimeException e) {
                // Errors errors = new BaseErrors();
                // String errorMsg = "warning.duplicate.accession";
                // errors.reject(errorMsg, new String[] { grouping.sample.getAccessionNumber()
                // },
                // errorMsg);
                // saveErrors(errors);
                // return false;
                // }
            } else if (grouping.storedSample != null) {
                sampleService.updateAgainst(grouping.sample, grouping.storedSample);
            } else if (grouping.updateSample) {
                sampleService.update(grouping.sample);
            }

            String sampleId = grouping.sample.getId();

            if (grouping.addSample) {
                grouping.sampleHuman.setSampleId(sampleId);
                sampleHumanService.insert(grouping.sampleHuman);

                RecordStatus patientStatus = grouping.statusSet.getPatientRecordStatus() == null
                        ? RecordStatus.NotRegistered
                        : null;
                RecordStatus sampleStatus = grouping.statusSet.getSampleRecordStatus() == null
                        ? RecordStatus.NotRegistered
                        : null;
                SpringContext.getBean(IStatusService.class).persistRecordStatusForSample(grouping.sample, sampleStatus,
                        grouping.patient, patientStatus, sysUserId);
            }

            if (grouping.addSampleItem) {
                grouping.sampleItem.setSample(grouping.sample);
                sampleItemService.insert(grouping.sampleItem);
            }

            for (int i = 0; i < grouping.analysisList.size(); i++) {

                Analysis analysis = grouping.analysisList.get(i);
                if (GenericValidator.isBlankOrNull(analysis.getId())) {
                    analysis.setSampleItem(grouping.sampleItem);
                    analysisService.insert(analysis);
                } else {
                    Analysis storedAnalysis = grouping.storedAnalyses.remove(analysis.getId());
                    if (storedAnalysis == null) {
                        analysisService.update(analysis);
                    } else {
                        analysisService.updateAgainst(analysis, storedAnalysis);
                    }
                }

                Result result = grouping.resultList.get(i);
                if (GenericValidator.isBlankOrNull(result.getId())) {
                    result.setAnalysis(analysis);
                    setAnalyte(result);
                    qcEvaluationService.evaluateQc(result);
                    resultService.insert(result);
                } else {
                    qcEvaluationService.evaluateQc(result);
                    Result storedResult = grouping.storedResults.remove(result.getId());
                    if (storedResult == null) {
                        resultService.update(result);
                    } else {
                        resultService.updateAgainst(result, storedResult);
                    }
                }

                // The note was made for the analysis (its reference table), which has an id
                // only now.
                for (Note note : grouping.noteList.get(i)) {
                    note.setReferenceId(analysis.getId());
                    if (!alreadyOnAnalysis(note)) {
                        noteService.insert(note);
                    }
                }
            }
        }

        qcEvaluationService.reevaluateDuplicatesOf(
                sampleGroupList.stream().flatMap(grouping -> grouping.resultList.stream()).toList());

        TestReflexUtil testReflexUtil = new TestReflexUtil();
        testReflexUtil.addNewTestsToDBForReflexTests(convertGroupListToTestReflexBeans(sampleGroupList), sysUserId);
        List<ResultSet> accepted = acceptedResultSets(sampleGroupList);
        TestCalculatedUtil calculations = new TestCalculatedUtil();
        calculations.addNewTestsToDBForCalculatedTests(accepted, sysUserId);

        List<Result> recorded = new ArrayList<>();
        accepted.forEach(resultSet -> recorded.add(resultSet.result));
        recorded.addAll(calculations.getCalculatedResults());
        return recorded;
    }

    private List<ResultSet> acceptedResultSets(List<SampleGrouping> sampleGroupList) {
        List<ResultSet> resultSets = new ArrayList<>();
        for (SampleGrouping sampleGroup : sampleGroupList) {
            if (sampleGroup.accepted) {
                for (Result result : sampleGroup.resultList) {
                    resultSets.add(new ResultSet(result, null, null, sampleGroup.patient, sampleGroup.sample,
                            sampleGroup.triggersToSelectedReflexesMap, false));
                }
            }
        }
        return resultSets;
    }

    /**
     * An analysis carries a note once: each part of a result, and a rerun, may
     * bring the same one. Compared as the note service's duplicate rule compares
     * them.
     */
    private boolean alreadyOnAnalysis(Note note) {
        return noteService.getNotesByNoteTypeRefIdRefTable(note).stream()
                .anyMatch(existing -> sameNoteText(existing.getText(), note.getText())
                        && sameNoteText(existing.getSubject(), note.getSubject()));
    }

    private static boolean sameNoteText(String one, String other) {
        return Objects.equals(one == null ? null : one.trim().toLowerCase(),
                other == null ? null : other.trim().toLowerCase());
    }

    private List<TestReflexBean> convertGroupListToTestReflexBeans(List<SampleGrouping> sampleGroupList) {
        List<TestReflexBean> reflexBeanList = new ArrayList<>();

        for (SampleGrouping sampleGroup : sampleGroupList) {
            if (sampleGroup.accepted) {
                for (Result result : sampleGroup.resultList) {
                    TestReflexBean reflex = new TestReflexBean();
                    reflex.setPatient(sampleGroup.patient);
                    reflex.setTriggersToSelectedReflexesMap(sampleGroup.triggersToSelectedReflexesMap);
                    reflex.setResult(result);
                    reflex.setSample(sampleGroup.sample);
                    reflexBeanList.add(reflex);
                }
            }
        }

        return reflexBeanList;
    }

    private void setAnalyte(Result result) {
        TestAnalyte testAnalyte = ResultUtil.getTestAnalyteForResult(result);

        if (testAnalyte != null) {
            result.setAnalyte(testAnalyte.getAnalyte());
        }
    }
}
