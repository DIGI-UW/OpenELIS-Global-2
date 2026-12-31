package org.openelisglobal.analyzerresults.service;

import java.sql.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyzerresults.action.beanitems.AnalyzerResultItem;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.analyzerresults.valueholder.SampleGrouping;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.domain.Domain;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.QAService;
import org.openelisglobal.common.services.QAService.QAObservationType;
import org.openelisglobal.common.services.ResultSaveService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.services.StatusSet;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.patient.util.PatientUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.result.action.util.ResultEntryAlert;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultEntryAcknowledgement;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleqaevent.service.SampleQaEventService;
import org.openelisglobal.sampleqaevent.valueholder.SampleQaEvent;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.test.service.EffectiveTestStatusService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl.ResultType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.Errors;

@Service
public class AnalyzerResultsAcceptServiceImpl implements AnalyzerResultsAcceptService {

    private static final String REJECT_VALUE = "XXXX";
    private static final String RESULT_SUBJECT = "Analyzer Result Note";

    @Autowired
    private AnalyzerResultsService analyzerResultsService;
    @Autowired
    private AnalyzerResultPlacementService placementService;
    @Autowired
    private org.openelisglobal.microbiology.service.MicroIncomingAnalyzerAdapter microbiology;
    @Autowired
    private ResultEntryAcknowledgementService acknowledgementService;
    @Autowired
    private EffectiveTestStatusService effectiveTestStatusService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private TestService testService;
    @Autowired
    private TestResultService testResultService;
    @Autowired
    private TestResultComponentService testResultComponentService;
    @Autowired
    private TypeOfSampleService typeOfSampleService;
    @Autowired
    private TypeOfSampleTestService typeOfSampleTestService;
    @Autowired
    private NoteService noteService;
    @Autowired
    private SampleQaEventService sampleQaEventService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private ResultLimitService resultLimitService;
    @Lazy
    @Autowired
    private RunQcService runQcService;
    @Autowired
    private SiteInformationService siteInformationService;
    @Autowired(required = false)
    private ConfigurationProperties configurationProperties;

    private final ThreadLocal<String> callDbsSampleTypeId = new ThreadLocal<>();
    private static final AtomicBoolean warnedMissingDbsSetting = new AtomicBoolean(false);
    private static final AtomicBoolean warnedDbsTypeNotFound = new AtomicBoolean(false);

    // ---------------------------------------------------------------
    // Public entry point
    // ---------------------------------------------------------------

    @Override
    @Transactional
    public List<Result> acceptAndPersist(List<AnalyzerResultItem> allResults, String sysUserId) {
        return acceptAndPersist(allResults, sysUserId, List.of());
    }

    @Override
    @Transactional
    public List<Result> acceptAndPersist(List<AnalyzerResultItem> allResults, String sysUserId,
            List<ResultEntryAlert> alerts) {
        try {
            String resolved = resolveDbsSampleTypeIdInternal();
            callDbsSampleTypeId.set(resolved != null ? resolved : "");

            List<AnalyzerResultItem> actionableResults = extractActionableResult(allResults);
            retainResolvableResults(actionableResults);
            applyRedirects(actionableResults, sysUserId);
            keepGroupingsOnOneOrder(actionableResults);
            holdValuesThatFitNoOption(actionableResults, sysUserId);

            if (actionableResults.isEmpty()) {
                return List.of();
            }

            // A result whose specimen ID matches several analyses has no placement
            // until the reviewer chooses one; its row stays staged, the rest proceed.
            holdRowsAwaitingPlacement(actionableResults, sysUserId);
            if (actionableResults.isEmpty()) {
                return List.of();
            }

            // OGC-1145 FR-8 — never first-match a specimen: any accepted grouping
            // whose test is specimen-ambiguous and carries no reviewer choice stays
            // staged, flagged awaiting_specimen, so the review page shows its
            // chooser; everything else in the batch proceeds normally.
            holdGroupsAwaitingSpecimen(actionableResults, sysUserId);
            if (actionableResults.isEmpty()) {
                return List.of();
            }

            // Only the explicit review action transfers staged observations to a case.
            var routed = microbiology.acceptReviewed(actionableResults, sysUserId);
            actionableResults.removeIf(item -> routed.contains(item.getId()));
            if (actionableResults.isEmpty())
                return List.of();

            List<AnalyzerResults> deletableAnalyzerResults = getRemovableAnalyzerResults(actionableResults);

            List<SampleGrouping> sampleGroupList = new ArrayList<>();
            buildSampleGroupings(actionableResults, sampleGroupList, sysUserId);

            LogEvent.logInfo(this.getClass().getSimpleName(), "acceptAndPersist",
                    "Accept: " + actionableResults.size() + " actionable, " + sampleGroupList.size()
                            + " sample groupings, " + deletableAnalyzerResults.size() + " to delete from staging");

            // A deliberately skipped observation keeps its staging row for later review.
            Set<String> skippedResultIds = sampleGroupList.stream().flatMap(group -> group.skippedResultIds.stream())
                    .collect(Collectors.toSet());
            deletableAnalyzerResults.removeIf(staged -> skippedResultIds.contains(staged.getId()));
            // A grouping whose every row was skipped has nothing to save.
            sampleGroupList.removeIf(grouping -> grouping.resultList.isEmpty());
            long expectedResults = actionableResults.stream()
                    .filter(item -> !item.getIsDeleted() && !skippedResultIds.contains(item.getId())).count();
            long builtResults = sampleGroupList.stream().mapToLong(group -> group.resultList.size()).sum();
            if (builtResults != expectedResults) {
                throw new IllegalStateException("Analyzer review would remove " + expectedResults
                        + " observations but persist " + builtResults);
            }

            List<Result> recorded = analyzerResultsService.persistAnalyzerResults(deletableAnalyzerResults,
                    sampleGroupList, sysUserId);
            removePartsOfEarlierReadings(sampleGroupList, sysUserId);
            recordAcknowledgements(alerts, sampleGroupList, sysUserId);
            return recorded;
        } finally {
            callDbsSampleTypeId.remove();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> stillInReview(List<AnalyzerResultItem> allResults) {
        List<AnalyzerResultItem> actedOn = allResults.stream()
                .filter(item -> item.getIsAccepted() || item.getIsRejected() || item.getIsDeleted()).toList();
        Map<String, AnalyzerResults> staged = new HashMap<>();
        actedOn.stream().map(AnalyzerResultItem::getAnalyzerId).filter(Objects::nonNull).distinct()
                .flatMap(analyzerId -> analyzerResultsService.getResultsbyAnalyzer(analyzerId).stream())
                .forEach(row -> staged.put(row.getId(), row));
        Map<String, String> reasons = new LinkedHashMap<>();
        for (AnalyzerResultItem item : actedOn) {
            AnalyzerResults row = item.getAnalyzerId() == null
                    ? analyzerResultsService.getMatch("id", item.getId()).orElse(null)
                    : staged.get(item.getId());
            boolean shownAsCopy = item.isReadOnly() && row != null && !GenericValidator.isBlankOrNull(row.getTestId())
                    && GenericValidator.isBlankOrNull(row.getImportIssueReason());
            if (row != null && !shownAsCopy && (!row.isReadOnly()
                    || AnalyzerResults.IMPORT_ISSUE_UNKNOWN_RESULT_VALUE.equals(row.getImportIssueReason()))) {
                reasons.put(item.getId(), Objects.toString(row.getImportIssueReason(), ""));
            }
        }
        return reasons;
    }

    /** Each acknowledged value names the analysis and result it was saved as. */
    private void recordAcknowledgements(List<ResultEntryAlert> alerts, List<SampleGrouping> sampleGroupList,
            String sysUserId) {
        if (alerts.isEmpty()) {
            return;
        }
        for (ResultEntryAlert alert : alerts) {
            sampleGroupList.stream()
                    .filter(group -> group.sample != null
                            && Objects.equals(group.sample.getAccessionNumber(), alert.getAccessionNumber()))
                    .flatMap(group -> group.resultList.stream()).filter(result -> savedFor(result, alert)).findFirst()
                    .ifPresent(result -> {
                        alert.setResult(result);
                        alert.setAnalysisId(result.getAnalysis().getId());
                    });
        }
        acknowledgementService.recordAcknowledgements(alerts, ResultEntryAcknowledgement.SOURCE_ANALYZER_REVIEW,
                sysUserId);
    }

    private static boolean savedFor(Result result, ResultEntryAlert alert) {
        if (result == null || result.getAnalysis() == null || result.getAnalysis().getTest() == null
                || !Objects.equals(result.getAnalysis().getTest().getId(), alert.getTestId())) {
            return false;
        }
        return alert.getComponentId() == null || (result.getTestResult() != null
                && Objects.equals(alert.getComponentId(), result.getTestResult().getComponentId()));
    }

    /**
     * OGC-1667: a reading saved over a test an instrument already resulted replaces
     * that reading whole. A part the earlier reading stored that this one does not
     * carry is removed, as results entry removes a replaced value, so the test
     * never holds two runs at once. A part stays when it has no instrument run (it
     * was entered in results entry), when this reading still has it in review, and
     * when another record refers to it (a critical callback, a calculation, a test
     * kit). A part the earlier run stored and someone then corrected in results
     * entry is still that run's, and is replaced with it.
     */
    private void removePartsOfEarlierReadings(List<SampleGrouping> sampleGroupList, String sysUserId) {
        Map<String, Analysis> analyses = new LinkedHashMap<>();
        Map<String, Set<String>> savedParts = new HashMap<>();
        Map<String, Set<Long>> savedRuns = new HashMap<>();
        for (SampleGrouping grouping : sampleGroupList) {
            for (int i = 0; i < grouping.resultList.size(); i++) {
                Analysis analysis = grouping.analysisList.get(i);
                Result result = grouping.resultList.get(i);
                if (analysis.getId() == null || result.getRunId() == null) {
                    continue;
                }
                analyses.putIfAbsent(analysis.getId(), analysis);
                savedParts.computeIfAbsent(analysis.getId(), id -> new HashSet<>()).add(partOf(result));
                savedRuns.computeIfAbsent(analysis.getId(), id -> new HashSet<>()).add(result.getRunId());
            }
        }
        analyses.forEach((analysisId, analysis) -> {
            Set<Long> runs = savedRuns.get(analysisId);
            Set<String> carried = savedParts.get(analysisId);
            String testId = analysis.getTest() == null ? null : analysis.getTest().getId();
            runs.forEach(runId -> analyzerResultsService.getAllMatching("runId", runId).stream()
                    .filter(staged -> Objects.equals(staged.getTestId(), testId))
                    .forEach(staged -> carried.add(partOf(staged.getComponentId()))));
            Set<String> replaceable = new HashSet<>(resultService.getReplaceableInstrumentResultIds(analysisId, runs));
            List<Result> earlierParts = resultService.getResultsByAnalysis(analysis).stream()
                    .filter(stored -> replaceable.contains(stored.getId()) && !carried.contains(partOf(stored)))
                    .toList();
            if (!earlierParts.isEmpty()) {
                ResultSaveService.removeDeletedResultsInTransaction(earlierParts, sysUserId);
            }
        });
    }

    private String partOf(Result result) {
        return partOf(result.getTestResult() == null ? null : result.getTestResult().getComponentId());
    }

    private String partOf(String componentId) {
        return onMainRecord(componentId) ? "" : componentId;
    }

    /**
     * Never use client-supplied review flags to remove a server-held observation.
     */
    private void retainResolvableResults(List<AnalyzerResultItem> actionableResults) {
        Map<Long, Set<String>> heldTestsByRun = new HashMap<>();
        actionableResults.removeIf(item -> {
            AnalyzerResults staged = analyzerResultsService.get(item.getId());
            if (staged == null) {
                throw new IllegalStateException("Analyzer result is no longer staged: " + item.getId());
            }
            if (AnalyzerResults.IMPORT_ISSUE_AWAITING_SPECIMEN.equals(staged.getImportIssueReason())
                    && item.getIsAccepted() && staged.getTestId() != null
                    && Objects.equals(staged.getTestId(), item.getTestId())) {
                restoreStagedIdentity(item, staged);
                if (needsSpecimenChoice(item)) {
                    return true;
                }
                item.setReadOnly(false);
                return false;
            }
            if (AnalyzerResults.IMPORT_ISSUE_AWAITING_PLACEMENT.equals(staged.getImportIssueReason())
                    && (item.getIsAccepted() || item.getIsRejected()) && staged.getTestId() != null
                    && Objects.equals(staged.getTestId(), item.getTestId())) {
                restoreStagedIdentity(item, staged);
                item.setReadOnly(false);
                return false;
            }
            if (!GenericValidator.isBlankOrNull(staged.getImportIssueReason())
                    || GenericValidator.isBlankOrNull(staged.getTestId())
                    || analyzerResultsService.isCopyOfAStagedReading(staged)
                    || (staged.isReadOnly() && staged.getIsControl())) {
                return true;
            }
            if (item.getIsAccepted() && staged.getRunId() != null && heldTestsByRun
                    .computeIfAbsent(staged.getRunId(), runQcService::heldTestIds).contains(staged.getTestId())) {
                return true;
            }
            restoreStagedIdentity(item, staged);
            item.setReadOnly(false);
            return false;
        });
    }

    /**
     * The internal notes an accepted result takes: the reviewer's note, and the
     * warnings the instrument raised about its sample, each as its own note.
     */
    private List<Note> notesFor(Analysis analysis, AnalyzerResultItem resultItem, String sysUserId) {
        List<Note> notes = new ArrayList<>();
        if (!GenericValidator.isBlankOrNull(resultItem.getNote())) {
            notes.add(noteService.createSavableNote(analysis, NoteServiceImpl.NoteType.INTERNAL, resultItem.getNote(),
                    RESULT_SUBJECT, sysUserId));
        }
        if (!GenericValidator.isBlankOrNull(resultItem.getInstrumentSampleFlags())) {
            notes.add(
                    noteService.createSavableNote(analysis, NoteServiceImpl.NoteType.INTERNAL,
                            MessageUtil.getMessage("note.analyzer.sampleFlags",
                                    new String[] { resultItem.getInstrumentSampleFlags() }),
                            RESULT_SUBJECT, sysUserId));
        }
        return notes;
    }

    /**
     * Everything the review page derives from the staged row is the staged row's:
     * order, test, component, control flag, analyzer, completion time, result type
     * and precision. It is an analyzer result, never a manual analysis. The
     * reviewer supplies only the action, specimen choice, note, result and reflex
     * selection.
     */
    private void restoreStagedIdentity(AnalyzerResultItem item, AnalyzerResults staged) {
        item.setAccessionNumber(staged.getAccessionNumber());
        item.setInstrumentSpecimenId(staged.getInstrumentSpecimenId());
        item.setInstrumentPatientId(staged.getInstrumentPatientId());
        item.setInstrumentPatientName(staged.getInstrumentPatientName());
        item.setInstrumentSampleFlags(staged.getInstrumentSampleFlags());
        item.setTestId(staged.getTestId());
        item.setComponentId(staged.getComponentId());
        item.setIsControl(staged.getIsControl());
        item.setAnalyzerId(staged.getAnalyzerId());
        item.setRunId(staged.getRunId());
        item.setCompleteDate(staged.getCompleteDateForDisplay());
        item.setCompletedAt(staged.getCompleteDate());
        item.setTestResultType(staged.getResultType());
        item.setTestName(staged.getTestName());
        item.setReportingDecimalPlaces(reportingDecimalPlacesFor(staged));
        item.setManual(false);
    }

    @Override
    public String reportingDecimalPlacesFor(AnalyzerResults staged) {
        if (staged.getTestId() == null || GenericValidator.isBlankOrNull(staged.getResult())) {
            return null;
        }
        if (staged.getComponentId() != null) {
            return testResultComponentService.getMatch("id", staged.getComponentId())
                    .map(TestResultComponent::getReportingDecimalPlaces).map(String::valueOf).orElse(null);
        }
        List<TestResult> testResults = testResultService.getActiveTestResultsByTest(staged.getTestId());
        if (testResults == null || testResults.isEmpty()) {
            return null;
        }
        return filterTestResultsByComponent(testResults, null).get(0).getReportingDecimalPlaces();
    }

    /**
     * A sample grouping is one order's results; a row whose staged order differs
     * from the rest of its grouping stays staged rather than joining that order.
     */
    private void keepGroupingsOnOneOrder(List<AnalyzerResultItem> actionableResults) {
        Map<Integer, String> orderByGrouping = new HashMap<>();
        actionableResults.removeIf(item -> {
            String order = orderByGrouping.computeIfAbsent(item.getSampleGroupingNumber(),
                    grouping -> item.getAccessionNumber());
            if (Objects.equals(order, item.getAccessionNumber())) {
                return false;
            }
            LogEvent.logWarn(this.getClass().getSimpleName(), "keepGroupingsOnOneOrder",
                    "Analyzer result " + item.getId() + " belongs to order " + item.getAccessionNumber()
                            + ", not its grouping's order " + order + "; it stays staged.");
            return true;
        });
    }

    /**
     * Removes each accepted result that none of its test's options can store: text
     * that is none of its answers, or a number or text where the test takes the
     * other. The staged row stays in review, held as an unknown result value, so
     * the value is mapped on the analyzer's mapping instead of an option being
     * chosen for it.
     */
    private void holdValuesThatFitNoOption(List<AnalyzerResultItem> actionableResults, String sysUserId) {
        List<AnalyzerResultItem> held = actionableResults.stream()
                .filter(item -> item.getIsAccepted() && !GenericValidator.isBlankOrNull(item.getTestId()))
                .filter(this::fitsNoOption).toList();
        actionableResults.removeAll(held);
        for (AnalyzerResultItem item : held) {
            AnalyzerResults stagedRow = analyzerResultsService.get(item.getId());
            stagedRow.setReadOnly(true);
            stagedRow.setImportIssueReason(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_RESULT_VALUE);
            stagedRow.setSysUserId(sysUserId);
            analyzerResultsService.update(stagedRow);
            LogEvent.logWarn(this.getClass().getSimpleName(), "holdValuesThatFitNoOption", "holding analyzer result "
                    + item.getId() + " for test " + item.getTestId() + ": its value fits none of the test's options");
        }
    }

    // ---------------------------------------------------------------
    // Placement hold
    // ---------------------------------------------------------------

    /**
     * Removes each patient result whose analysis cannot be told without a choice:
     * several analyses match its specimen ID and the reviewer chose none of them,
     * or the instrument's patient is not the order's patient and the reviewer gave
     * no note saying why. The staged row keeps its place in review, flagged
     * {@code awaiting_placement}. The choice and the note are made on a test's main
     * result and hold for its parts, which have no controls of their own.
     */
    private void holdRowsAwaitingPlacement(List<AnalyzerResultItem> actionableResults, String sysUserId) {
        Map<DecisionKey, String> chosenByTest = new HashMap<>();
        Set<DecisionKey> explainedTests = new HashSet<>();
        for (AnalyzerResultItem item : actionableResults) {
            if (!GenericValidator.isBlankOrNull(item.getChosenAnalysisId())) {
                chosenByTest.putIfAbsent(DecisionKey.of(item), item.getChosenAnalysisId());
            }
            if (!GenericValidator.isBlankOrNull(item.getNote())) {
                explainedTests.add(DecisionKey.of(item));
            }
        }
        for (AnalyzerResultItem item : actionableResults) {
            if (GenericValidator.isBlankOrNull(item.getChosenAnalysisId())) {
                item.setChosenAnalysisId(chosenByTest.get(DecisionKey.of(item)));
            }
        }
        List<AnalyzerResultItem> held = actionableResults.stream()
                .filter(item -> !item.getIsControl() && !GenericValidator.isBlankOrNull(item.getTestId()))
                .filter(item -> awaitsPlacement(item, explainedTests.contains(DecisionKey.of(item)))).toList();
        holdForPlacement(actionableResults, held, sysUserId);
    }

    private void holdForPlacement(List<AnalyzerResultItem> actionableResults, List<AnalyzerResultItem> held,
            String sysUserId) {
        actionableResults.removeAll(held);
        for (AnalyzerResultItem item : held) {
            AnalyzerResults stagedRow = analyzerResultsService.get(item.getId());
            if (stagedRow != null) {
                stagedRow.setImportIssueReason(AnalyzerResults.IMPORT_ISSUE_AWAITING_PLACEMENT);
                stagedRow.setSysUserId(sysUserId);
                analyzerResultsService.update(stagedRow);
            }
            LogEvent.logWarn(this.getClass().getSimpleName(), "holdForPlacement",
                    "holding specimen " + specimenIdOf(item) + " test " + item.getTestId()
                            + " awaiting placement: its analysis is not determined");
        }
    }

    /**
     * The reviewer placed a grouping's results on another existing order, the way
     * to correct a specimen ID the instrument misread. It takes a reason, which is
     * recorded on each analysis, and an order that exists; without either, the
     * grouping's rows stay staged instead of guessing.
     */
    private void applyRedirects(List<AnalyzerResultItem> actionableResults, String sysUserId) {
        Map<Integer, AnalyzerResultItem> requests = new HashMap<>();
        for (AnalyzerResultItem item : actionableResults) {
            if (!item.getIsControl() && !GenericValidator.isBlankOrNull(item.getRedirectAccession())) {
                requests.putIfAbsent(item.getSampleGroupingNumber(), item);
            }
        }
        if (requests.isEmpty()) {
            return;
        }
        List<AnalyzerResultItem> held = new ArrayList<>();
        for (AnalyzerResultItem item : actionableResults) {
            AnalyzerResultItem request = requests.get(item.getSampleGroupingNumber());
            if (request == null || item.getIsControl()) {
                continue;
            }
            String target = request.getRedirectAccession().trim();
            if (GenericValidator.isBlankOrNull(request.getRedirectReason())
                    || sampleService.getSampleByAccessionNumber(target) == null) {
                held.add(item);
                continue;
            }
            String reported = specimenIdOf(item);
            String note = "Instrument reported specimen ID " + reported + "; the reviewer placed it on order " + target
                    + ": " + request.getRedirectReason().trim();
            item.setNote(GenericValidator.isBlankOrNull(item.getNote()) ? note : item.getNote() + " " + note);
            item.setAccessionNumber(target);
            item.setInstrumentSpecimenId(target);
        }
        holdForPlacement(actionableResults, held, sysUserId);
    }

    private boolean awaitsPlacement(AnalyzerResultItem item, boolean explained) {
        AnalyzerResultPlacement placed = placementOf(item);
        boolean unchosen = placed.state() == AnalyzerResultPlacement.State.MULTI_TUBE
                && !isCandidate(placed, item.getChosenAnalysisId());
        boolean unexplainedPatient = placed.patient().status() == AnalyzerResultPlacement.PatientStatus.MISMATCH
                && !explained;
        return unchosen || unexplainedPatient;
    }

    private static boolean isCandidate(AnalyzerResultPlacement placed, String analysisId) {
        return !GenericValidator.isBlankOrNull(analysisId)
                && placed.analyses().stream().anyMatch(candidate -> candidate.analysisId().equals(analysisId));
    }

    private AnalyzerResultPlacement placementOf(AnalyzerResultItem item) {
        return placementService.place(specimenIdOf(item), item.getTestId(), item.getInstrumentPatientId(),
                item.getInstrumentPatientName());
    }

    private static String specimenIdOf(AnalyzerResultItem item) {
        return GenericValidator.isBlankOrNull(item.getInstrumentSpecimenId()) ? item.getAccessionNumber()
                : item.getInstrumentSpecimenId();
    }

    // ---------------------------------------------------------------
    // OGC-1145 FR-8 — awaiting-specimen hold
    // ---------------------------------------------------------------

    /**
     * Removes every grouping that contains an accepted, specimen-ambiguous row
     * without a reviewer-chosen sample type, and flags its staged rows
     * {@code awaiting_specimen} so they stay in review with the chooser.
     */
    private void holdGroupsAwaitingSpecimen(List<AnalyzerResultItem> actionableResults, String sysUserId) {
        Set<Integer> heldGroups = new HashSet<>();
        Map<Integer, List<AnalyzerResultItem>> groupings = new HashMap<>();
        for (AnalyzerResultItem item : actionableResults) {
            if (item.getIsAccepted() && needsSpecimenChoice(item)) {
                heldGroups.add(item.getSampleGroupingNumber());
            }
            groupings.computeIfAbsent(item.getSampleGroupingNumber(), grouping -> new ArrayList<>()).add(item);
        }
        groupings.forEach((grouping, items) -> {
            if (!heldGroups.contains(grouping) && hasUnusableSpecimenChoice(items)) {
                heldGroups.add(grouping);
            }
        });
        if (heldGroups.isEmpty()) {
            return;
        }
        List<AnalyzerResultItem> heldItems = new ArrayList<>();
        for (AnalyzerResultItem item : actionableResults) {
            if (heldGroups.contains(item.getSampleGroupingNumber())) {
                heldItems.add(item);
            }
        }
        actionableResults.removeAll(heldItems);
        for (AnalyzerResultItem item : heldItems) {
            AnalyzerResults stagedRow = analyzerResultsService.get(item.getId());
            if (stagedRow != null) {
                stagedRow.setImportIssueReason(AnalyzerResults.IMPORT_ISSUE_AWAITING_SPECIMEN);
                stagedRow.setSysUserId(sysUserId);
                analyzerResultsService.update(stagedRow);
            }
            LogEvent.logWarn(this.getClass().getSimpleName(), "holdGroupsAwaitingSpecimen",
                    "holding accession " + item.getAccessionNumber() + " test " + item.getTestId()
                            + " awaiting specimen: no sample type usable by every result in its grouping was chosen");
        }
    }

    /**
     * A grouping's new analyses are all persisted on its one sample item, whose
     * type must suit every one of them. The grouping waits for a decision when
     * reviewers chose different types or when no type suits every new test, instead
     * of saving a result on a specimen its test cannot use.
     */
    private boolean hasUnusableSpecimenChoice(List<AnalyzerResultItem> grouping) {
        List<AnalyzerResultItem> newAnalyses = newAnalysisRows(grouping).stream()
                .filter(AnalyzerResultItem::getIsAccepted).toList();
        long choices = newAnalyses.stream().map(AnalyzerResultItem::getTypeOfSampleId)
                .filter(choice -> !GenericValidator.isBlankOrNull(choice)).distinct().count();
        List<String> sharedTypes = sharedSampleTypeIds(newAnalyses);
        return choices > 1 || (sharedTypes != null && sharedTypes.isEmpty());
    }

    /**
     * The rows that create an analysis: patient results for an active test the
     * order does not have yet. A result for an inactive test creates nothing and
     * stays staged.
     */
    private List<AnalyzerResultItem> newAnalysisRows(List<AnalyzerResultItem> grouping) {
        return grouping.stream()
                .filter(item -> !item.getIsControl() && !GenericValidator.isBlankOrNull(item.getTestId())
                        && getExistingAnalysis(item) == null
                        && effectiveTestStatusService.isEffectivelyActive(testService.get(item.getTestId())))
                .toList();
    }

    /**
     * The sample types every given new analysis can be collected on: the first
     * test's types, in link order, that each other test also has, narrowed to the
     * reviewer's choice. A test without sample-type links does not constrain them.
     * Null when none of the tests has links.
     */
    private List<String> sharedSampleTypeIds(List<AnalyzerResultItem> newAnalyses) {
        String chosen = groupingSpecimenChoice(newAnalyses);
        List<String> shared = null;
        for (AnalyzerResultItem item : newAnalyses) {
            List<String> types = typeOfSampleTestService.getTypeOfSampleTestsForTest(item.getTestId()).stream()
                    .map(TypeOfSampleTest::getTypeOfSampleId).toList();
            if (types.isEmpty()) {
                continue;
            }
            if (shared == null) {
                shared = types.stream().filter(type -> chosen == null || chosen.equals(type))
                        .collect(Collectors.toCollection(ArrayList::new));
            } else {
                shared.retainAll(types);
            }
        }
        return shared;
    }

    /**
     * The sample types, in preference order, for a grouping's sample item: those
     * its new analyses share. Otherwise, as for a rejected grouping with no shared
     * type or new tests without sample-type links, the first new test's types (the
     * first result's test's when nothing is new), narrowed to the reviewer's
     * choice.
     */
    private List<String> groupingSampleTypeIds(List<AnalyzerResultItem> grouping) {
        List<AnalyzerResultItem> newAnalyses = newAnalysisRows(grouping);
        List<String> sharedTypes = sharedSampleTypeIds(newAnalyses);
        if (sharedTypes != null && !sharedTypes.isEmpty()) {
            return sharedTypes;
        }
        AnalyzerResultItem decidingRow = newAnalyses.isEmpty() ? grouping.get(0) : newAnalyses.get(0);
        List<String> types = typeOfSampleTestService.getTypeOfSampleTestsForTest(decidingRow.getTestId()).stream()
                .map(TypeOfSampleTest::getTypeOfSampleId).toList();
        String chosen = groupingSpecimenChoice(grouping);
        return !GenericValidator.isBlankOrNull(chosen) && types.contains(chosen) ? List.of(chosen) : types;
    }

    private String groupingSpecimenChoice(List<AnalyzerResultItem> groupedAnalyzerResultItems) {
        return groupedAnalyzerResultItems.stream().map(AnalyzerResultItem::getTypeOfSampleId)
                .filter(choice -> !GenericValidator.isBlankOrNull(choice)).findFirst().orElse(null);
    }

    /**
     * True when accepting this row would force a specimen guess: its test runs on
     * more than one sample type, the reviewer chose none, no existing sample item
     * on the accession pins one of the candidates, and no special-case rule
     * (RetroCI LDBS→DBS) applies.
     */
    boolean needsSpecimenChoice(AnalyzerResultItem item) {
        if (item.getIsControl() || GenericValidator.isBlankOrNull(item.getTestId())) {
            return false;
        }
        List<TypeOfSampleTest> candidates = typeOfSampleTestService.getTypeOfSampleTestsForTest(item.getTestId());
        if (candidates.size() <= 1 || candidates.stream()
                .anyMatch(candidate -> candidate.getTypeOfSampleId().equals(item.getTypeOfSampleId()))) {
            return false;
        }
        String dbsSampleTypeId = resolveDbsSampleTypeId();
        if (isRetroCi() && dbsSampleTypeId != null && item.getAccessionNumber() != null
                && item.getAccessionNumber().startsWith("LDBS")
                && candidates.stream().anyMatch(c -> dbsSampleTypeId.equals(c.getTypeOfSampleId()))) {
            return false;
        }
        Sample sample = sampleService.getSampleByAccessionNumber(item.getAccessionNumber());
        if (sample != null) {
            for (Analysis analysis : analysisService.getAnalysesBySampleId(sample.getId())) {
                for (TypeOfSampleTest candidate : candidates) {
                    if (candidate.getTypeOfSampleId().equals(analysis.getSampleItem().getTypeOfSampleId())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // ---------------------------------------------------------------
    // Extraction helpers
    // ---------------------------------------------------------------

    /**
     * Applies the reviewer's decisions. Accept, retest and ignore are decided per
     * test on each tube: a test's components follow its decision, and the other
     * tests, and the same test on another tube of the order, keep their own. Every
     * row of a grouping takes its specimen's accession.
     */
    List<AnalyzerResultItem> extractActionableResult(List<AnalyzerResultItem> resultItemList) {
        List<AnalyzerResultItem> actionableResultList = new ArrayList<>();
        Map<DecisionKey, AnalyzerResultItem> selectedActions = new HashMap<>();
        for (AnalyzerResultItem item : resultItemList) {
            if (item.getIsAccepted() || item.getIsRejected() || item.getIsDeleted()) {
                selectedActions.putIfAbsent(DecisionKey.of(item), item);
            }
        }

        Map<Integer, String> accessionByGrouping = new HashMap<>();
        for (AnalyzerResultItem resultItem : resultItemList) {
            String accessionNumber = accessionByGrouping.computeIfAbsent(resultItem.getSampleGroupingNumber(),
                    grouping -> resultItem.getAccessionNumber());
            AnalyzerResultItem action = selectedActions.getOrDefault(DecisionKey.of(resultItem), resultItem);
            resultItem.setAccessionNumber(accessionNumber);
            resultItem.setIsAccepted(action.getIsAccepted());
            resultItem.setIsRejected(action.getIsRejected());
            resultItem.setIsDeleted(action.getIsDeleted());

            if (resultItem.getIsAccepted() || resultItem.getIsRejected() || resultItem.getIsDeleted()) {
                actionableResultList.add(resultItem);
            }
        }

        return actionableResultList;
    }

    /**
     * One test on one tube. A row staged without a tube id counts as its
     * accession's tube, as staging and placement count it.
     */
    private record DecisionKey(int grouping, String testId, String tube) {

        static DecisionKey of(AnalyzerResultItem item) {
            String tube = GenericValidator.isBlankOrNull(item.getInstrumentSpecimenId()) ? item.getAccessionNumber()
                    : item.getInstrumentSpecimenId();
            return new DecisionKey(item.getSampleGroupingNumber(), item.getTestId(), tube);
        }
    }

    /**
     * The staged rows a save removes: only those the reviewer acted on. A row
     * nobody acted on, such as a control waiting for the QC module, stays.
     */
    List<AnalyzerResults> getRemovableAnalyzerResults(List<AnalyzerResultItem> actionableResults) {
        Set<AnalyzerResults> deletableAnalyzerResults = new HashSet<>();
        for (AnalyzerResultItem resultItem : actionableResults) {
            AnalyzerResults result = new AnalyzerResults();
            result.setId(resultItem.getId());
            deletableAnalyzerResults.add(result);
        }
        return new ArrayList<>(deletableAnalyzerResults);
    }

    // ---------------------------------------------------------------
    // SampleGrouping construction (was createResultsFromItems)
    // ---------------------------------------------------------------

    void buildSampleGroupings(List<AnalyzerResultItem> actionableResults, List<SampleGrouping> sampleGroupList,
            String sysUserId) {
        int groupingNumber = -1;
        List<AnalyzerResultItem> groupedResultList = new ArrayList<>();

        for (AnalyzerResultItem analyzerResultItem : actionableResults) {
            if (analyzerResultItem.getIsDeleted()) {
                LogEvent.logInfo(this.getClass().getSimpleName(), "buildSampleGroupings",
                        "Skipping deleted item: " + analyzerResultItem.getAccessionNumber());
                continue;
            }

            if (analyzerResultItem.getSampleGroupingNumber() != groupingNumber) {
                groupingNumber = analyzerResultItem.getSampleGroupingNumber();

                SampleGrouping sampleGrouping = createRecordsForNewResult(groupedResultList, sysUserId);

                if (sampleGrouping != null) {
                    sampleGrouping.triggersToSelectedReflexesMap = new HashMap<>();
                    sampleGroupList.add(sampleGrouping);
                }

                groupedResultList = new ArrayList<>();
            }

            if (!analyzerResultItem.isReadOnly()) {
                groupedResultList.add(analyzerResultItem);
            } else {
                LogEvent.logWarn(this.getClass().getSimpleName(), "buildSampleGroupings",
                        "Skipping read-only item: accession=" + analyzerResultItem.getAccessionNumber() + ", test="
                                + analyzerResultItem.getTestName() + ", testId=" + analyzerResultItem.getTestId());
            }
        }

        // for the last set of results the grouping number will not change
        SampleGrouping sampleGrouping = createRecordsForNewResult(groupedResultList, sysUserId);
        if (sampleGrouping != null) {
            sampleGrouping.triggersToSelectedReflexesMap = new HashMap<>();
            sampleGroupList.add(sampleGrouping);
        }
    }

    private SampleGrouping createRecordsForNewResult(List<AnalyzerResultItem> groupedAnalyzerResultItems,
            String sysUserId) {

        if (groupedAnalyzerResultItems != null && !groupedAnalyzerResultItems.isEmpty()) {
            String accessionNumber = groupedAnalyzerResultItems.get(0).getAccessionNumber();
            StatusSet statusSet = statusService.getStatusSetForAccessionNumber(accessionNumber);

            LogEvent.logInfo(this.getClass().getSimpleName(), "createRecordsForNewResult",
                    "Accession: " + accessionNumber + ", sampleStatus="
                            + (statusSet != null ? statusSet.getSampleRecordStatus() : "null") + ", patientStatus="
                            + (statusSet != null ? statusSet.getPatientRecordStatus() : "null") + ", noEntryDone="
                            + noEntryDone(statusSet, accessionNumber));

            if (noEntryDone(statusSet, accessionNumber)) {
                LogEvent.logInfo(this.getClass().getSimpleName(), "createRecordsForNewResult",
                        "Path: createGroupForNoSampleEntryDone for " + accessionNumber);
                return createGroupForNoSampleEntryDone(groupedAnalyzerResultItems, statusSet, sysUserId);
            } else if (statusSet
                    .getSampleRecordStatus() == org.openelisglobal.common.services.StatusService.RecordStatus.NotRegistered
                    && statusSet
                            .getPatientRecordStatus() == org.openelisglobal.common.services.StatusService.RecordStatus.NotRegistered) {
                LogEvent.logInfo(this.getClass().getSimpleName(), "createRecordsForNewResult",
                        "Path: createGroupForPreviousAnalyzerDone for " + accessionNumber);
                return createGroupForPreviousAnalyzerDone(groupedAnalyzerResultItems, statusSet, sysUserId);
            } else if (statusSet
                    .getSampleRecordStatus() == org.openelisglobal.common.services.StatusService.RecordStatus.NotRegistered) {
                LogEvent.logInfo(this.getClass().getSimpleName(), "createRecordsForNewResult",
                        "Path: createGroupForDemographicsEntered for " + accessionNumber);
                return createGroupForDemographicsEntered(groupedAnalyzerResultItems, statusSet, sysUserId);
            } else {
                LogEvent.logInfo(this.getClass().getSimpleName(), "createRecordsForNewResult",
                        "Path: createGroupForSampleAndDemographicsEntered for " + accessionNumber);
                return createGroupForSampleAndDemographicsEntered(groupedAnalyzerResultItems, statusSet, sysUserId);
            }
        }

        return null;
    }

    private boolean noEntryDone(StatusSet statusSet, String accessionNumber) {
        boolean sampleOrPatientEntryDone = statusSet.getPatientRecordStatus() != null
                || statusSet.getSampleRecordStatus() != null;

        if (sampleOrPatientEntryDone) {
            return false;
        }

        return sampleService.getSampleByAccessionNumber(accessionNumber) == null;
    }

    // ---------------------------------------------------------------
    // Group-creation methods (one per status scenario)
    // ---------------------------------------------------------------

    private SampleGrouping createGroupForPreviousAnalyzerDone(List<AnalyzerResultItem> groupedAnalyzerResultItems,
            StatusSet statusSet, String sysUserId) {
        SampleGrouping sampleGrouping = new SampleGrouping();
        Sample sample = sampleService
                .getSampleByAccessionNumber(groupedAnalyzerResultItems.get(0).getAccessionNumber());

        List<Analysis> analysisList = new ArrayList<>();
        List<Result> resultList = new ArrayList<>();
        Map<Result, String> resultToUserSelectionMap = new HashMap<>();
        List<List<Note>> noteList = new ArrayList<>();

        Patient patient = sampleHumanService.getPatientForSample(sample);
        createAndAddItems_Analysis_Results(groupedAnalyzerResultItems, analysisList, resultList,
                resultToUserSelectionMap, noteList, sampleGrouping, patient, sysUserId);
        recordResultsOnOrder(sampleGrouping, sample, resultList, false, sysUserId);

        SampleItem sampleItem = getOrCreateSampleItem(groupedAnalyzerResultItems, sample, sysUserId);

        sampleGrouping.sample = sample;
        sampleGrouping.sampleItem = sampleItem;
        sampleGrouping.analysisList = analysisList;
        sampleGrouping.resultList = resultList;
        sampleGrouping.noteList = noteList;
        sampleGrouping.addSample = false;
        sampleGrouping.addSampleItem = sampleItem.getId() == null;
        sampleGrouping.statusSet = statusSet;
        sampleGrouping.accepted = groupedAnalyzerResultItems.get(0).getIsAccepted();
        sampleGrouping.patient = patient;
        sampleGrouping.resultToUserserSelectionMap = resultToUserSelectionMap;

        return sampleGrouping;
    }

    SampleItem getOrCreateSampleItem(List<AnalyzerResultItem> groupedAnalyzerResultItems, Sample sample,
            String sysUserId) {
        List<Analysis> dBAnalysisList = analysisService.getAnalysesBySampleId(sample.getId());
        List<String> typeOfSampleIds = groupingSampleTypeIds(groupedAnalyzerResultItems);

        SampleItem sampleItem = null;
        int maxSampleItemSortOrder = 0;

        for (Analysis dbAnalysis : dBAnalysisList) {
            if (!GenericValidator.isBlankOrNull(dbAnalysis.getSampleItem().getSortOrder())) {
                maxSampleItemSortOrder = Math.max(maxSampleItemSortOrder,
                        Integer.parseInt(dbAnalysis.getSampleItem().getSortOrder()));
            }
            if (typeOfSampleIds.contains(dbAnalysis.getSampleItem().getTypeOfSampleId())) {
                sampleItem = dbAnalysis.getSampleItem();
                break;
            }
        }

        boolean newSampleItem = sampleItem == null;

        if (newSampleItem) {
            sampleItem = new SampleItem();
            sampleItem.setSysUserId(sysUserId);
            sampleItem.setSortOrder(Integer.toString(maxSampleItemSortOrder + 1));
            sampleItem.setStatusId(statusService.getStatusID(SampleStatus.Entered));
            if (typeOfSampleIds.size() > 1) {
                // Accepted ambiguous groups are intercepted by the FR-8
                // awaiting-specimen hold before reaching here; this fallback
                // (e.g. rejected results) stays deterministic with a warning.
                LogEvent.logWarn(this.getClass().getSimpleName(), "getOrCreateSampleItem",
                        "creating sample item for accession " + groupedAnalyzerResultItems.get(0).getAccessionNumber()
                                + " whose results can use " + typeOfSampleIds.size()
                                + " sample types and no specimen context; using the primary link");
            }
            TypeOfSample typeOfSample = typeOfSampleService.get(typeOfSampleIds.get(0));
            sampleItem.setTypeOfSample(typeOfSample);
        }
        return sampleItem;
    }

    private SampleGrouping createGroupForDemographicsEntered(List<AnalyzerResultItem> groupedAnalyzerResultItems,
            StatusSet statusSet, String sysUserId) {
        SampleGrouping sampleGrouping = new SampleGrouping();
        Sample sample = sampleService
                .getSampleByAccessionNumber(groupedAnalyzerResultItems.get(0).getAccessionNumber());

        SampleItem sampleItem = getOrCreateSampleItem(groupedAnalyzerResultItems, sample, sysUserId);

        List<Analysis> analysisList = new ArrayList<>();
        List<Result> resultList = new ArrayList<>();
        Map<Result, String> resultToUserSelectionMap = new HashMap<>();
        List<List<Note>> noteList = new ArrayList<>();

        Patient patient = sampleHumanService.getPatientForSample(sample);
        createAndAddItems_Analysis_Results(groupedAnalyzerResultItems, analysisList, resultList,
                resultToUserSelectionMap, noteList, sampleGrouping, patient, sysUserId);
        recordResultsOnOrder(sampleGrouping, sample, resultList, true, sysUserId);

        sampleGrouping.sample = sample;
        sampleGrouping.sampleItem = sampleItem;
        sampleGrouping.analysisList = analysisList;
        sampleGrouping.resultList = resultList;
        sampleGrouping.noteList = noteList;
        sampleGrouping.addSample = false;
        sampleGrouping.updateSample = true;
        sampleGrouping.statusSet = statusSet;
        sampleGrouping.addSampleItem = sampleItem.getId() == null;
        sampleGrouping.accepted = groupedAnalyzerResultItems.get(0).getIsAccepted();
        sampleGrouping.patient = patient;
        sampleGrouping.resultToUserserSelectionMap = resultToUserSelectionMap;

        return sampleGrouping;
    }

    private SampleGrouping createGroupForSampleAndDemographicsEntered(
            List<AnalyzerResultItem> groupedAnalyzerResultItems, StatusSet statusSet, String sysUserId) {
        SampleGrouping sampleGrouping = new SampleGrouping();
        Sample sample = sampleService
                .getSampleByAccessionNumber(groupedAnalyzerResultItems.get(0).getAccessionNumber());

        List<Analysis> analysisList = new ArrayList<>();
        List<Result> resultList = new ArrayList<>();
        Map<Result, String> resultToUserSelectionMap = new HashMap<>();
        List<List<Note>> noteList = new ArrayList<>();

        // New analyses are persisted on the grouping's sample item; an existing
        // analysis keeps its own, which serves only when nothing new is added.
        SampleItem newAnalysisSampleItem = null;
        SampleItem existingAnalysisSampleItem = null;
        Patient patient = sampleHumanService.getPatientForSample(sample);

        for (AnalyzerResultItem resultItem : groupedAnalyzerResultItems) {
            Analysis analysis = getExistingAnalysis(resultItem);

            if (analysis == null) {
                Test test = testService.get(resultItem.getTestId());
                // OGC-189 (M4): gate creation only — an analysis that already
                // exists (the loop above) still accepts its result per D3.
                if (!effectiveTestStatusService.isEffectivelyActive(test)) {
                    LogEvent.logWarn(this.getClass().getSimpleName(), "persistResults",
                            "Analyzer result skipped: no analysis created for test id " + resultItem.getTestId()
                                    + " because its lab unit is inactive (OGC-189).");
                    sampleGrouping.skippedResultIds.add(resultItem.getId());
                    continue;
                }
                analysis = new Analysis();
                analysis.setTest(test);
                if (newAnalysisSampleItem == null) {
                    newAnalysisSampleItem = sampleItemForNewAnalyses(groupedAnalyzerResultItems, sample, sysUserId);
                }
                analysis.setSampleItem(newAnalysisSampleItem);
            } else {
                keepStoredState(sampleGrouping, analysis);
                if (existingAnalysisSampleItem == null) {
                    existingAnalysisSampleItem = analysis.getSampleItem();
                    existingAnalysisSampleItem.setSysUserId(sysUserId);
                }
            }

            populateAnalysis(resultItem, analysis, analysis.getTest());
            analysis.setSysUserId(sysUserId);
            analysisList.add(analysis);

            Result result = getResult(analysis, patient, resultItem, sampleGrouping, sysUserId);
            resultToUserSelectionMap.put(result, resultItem.getReflexSelectionId());

            resultList.add(result);

            noteList.add(notesFor(analysis, resultItem, sysUserId));
        }
        recordResultsOnOrder(sampleGrouping, sample, resultList, true, sysUserId);

        SampleItem sampleItem = newAnalysisSampleItem != null ? newAnalysisSampleItem : existingAnalysisSampleItem;
        sampleGrouping.sample = sample;
        sampleGrouping.sampleItem = sampleItem;
        sampleGrouping.analysisList = analysisList;
        sampleGrouping.resultList = resultList;
        sampleGrouping.noteList = noteList;
        sampleGrouping.addSample = false;
        sampleGrouping.updateSample = true;
        sampleGrouping.statusSet = statusSet;
        sampleGrouping.addSampleItem = (sampleItem == null || sampleItem.getId() == null);
        sampleGrouping.accepted = groupedAnalyzerResultItems.get(0).getIsAccepted();
        sampleGrouping.patient = patient;
        sampleGrouping.resultToUserserSelectionMap = resultToUserSelectionMap;

        return sampleGrouping;
    }

    /**
     * The one sample item that a grouping's new analyses on an entered order share:
     * the order's own item of a type they can all use, else a new item of the first
     * such type.
     */
    private SampleItem sampleItemForNewAnalyses(List<AnalyzerResultItem> grouping, Sample sample, String sysUserId) {
        List<String> typeIds = groupingSampleTypeIds(grouping);
        List<SampleItem> sampleItemsForSample = sampleItemService.getSampleItemsBySampleId(sample.getId());
        SampleItem sampleItem = null;
        for (SampleItem item : sampleItemsForSample) {
            if (!typeIds.isEmpty() && item.getTypeOfSample() != null
                    && typeIds.contains(item.getTypeOfSample().getId())) {
                sampleItem = item;
            }
        }
        if (sampleItem == null && typeIds.isEmpty() && !sampleItemsForSample.isEmpty()) {
            sampleItem = sampleItemsForSample.get(0);
        }
        if (sampleItem == null) {
            sampleItem = new SampleItem();
            sampleItem.setSortOrder("1");
            sampleItem.setStatusId(statusService.getStatusID(SampleStatus.Entered));
            sampleItem.setCollectionDate(DateUtil.getNowAsTimestamp());
            if (!typeIds.isEmpty()) {
                sampleItem.setTypeOfSample(typeOfSampleService.get(typeIds.get(0)));
            }
        }
        sampleItem.setSysUserId(sysUserId);
        return sampleItem;
    }

    /**
     * Marks an existing order as updated by a grouping that saves results on it.
     * The order is a managed entity, so any change to it is written at commit even
     * when the grouping is then discarded because every result was skipped. The
     * grouping keeps the order as stored before, so the save audits the change.
     */
    private void recordResultsOnOrder(SampleGrouping grouping, Sample sample, List<Result> resultList,
            boolean startEnteredOrder, String sysUserId) {
        if (resultList.isEmpty()) {
            return;
        }
        grouping.storedSample = sampleService.getStoredCopy(sample.getId());
        if (startEnteredOrder && statusService.getStatusID(OrderStatus.Entered).equals(sample.getStatusId())) {
            sample.setStatusId(statusService.getStatusID(OrderStatus.Started));
        }
        sample.setEnteredDate(new Date(new java.util.Date().getTime()));
        sample.setSysUserId(sysUserId);
    }

    private SampleGrouping createGroupForNoSampleEntryDone(List<AnalyzerResultItem> groupedAnalyzerResultItems,
            StatusSet statusSet, String sysUserId) {
        SampleGrouping sampleGrouping = new SampleGrouping();
        Sample sample = new Sample();
        SampleHuman sampleHuman = new SampleHuman();
        SampleItem sampleItem = new SampleItem();
        sampleItem.setSysUserId(sysUserId);
        sampleItem.setSortOrder("1");
        sampleItem.setStatusId(statusService.getStatusID(SampleStatus.Entered));

        List<Analysis> analysisList = new ArrayList<>();
        List<Result> resultList = new ArrayList<>();
        Map<Result, String> resultToUserSelectionMap = new HashMap<>();
        List<List<Note>> noteList = new ArrayList<>();

        sample.setAccessionNumber(groupedAnalyzerResultItems.get(0).getAccessionNumber());
        sample.setDomain("H");
        sample.setStatusId(statusService.getStatusID(OrderStatus.Started));
        sample.setEnteredDate(new Date(new java.util.Date().getTime()));
        sample.setReceivedDate(new Date(new java.util.Date().getTime()));
        sample.setSysUserId(sysUserId);

        sampleHuman.setPatientId(PatientUtil.getUnknownPatient().getId());
        sampleHuman.setSysUserId(sysUserId);

        Patient patient = PatientUtil.getUnknownPatient();
        createAndAddItems_Analysis_Results(groupedAnalyzerResultItems, analysisList, resultList,
                resultToUserSelectionMap, noteList, sampleGrouping, patient, sysUserId);

        addSampleTypeToSampleItem(sampleItem, analysisList, sample.getAccessionNumber(), groupedAnalyzerResultItems);

        sampleGrouping.sample = sample;
        sampleGrouping.sampleHuman = sampleHuman;
        sampleGrouping.sampleItem = sampleItem;
        sampleGrouping.patient = patient;
        sampleGrouping.analysisList = analysisList;
        sampleGrouping.resultList = resultList;
        sampleGrouping.noteList = noteList;
        sampleGrouping.addSample = true;
        sampleGrouping.addSampleItem = true;
        sampleGrouping.statusSet = statusSet;
        sampleGrouping.accepted = groupedAnalyzerResultItems.get(0).getIsAccepted();
        sampleGrouping.resultToUserserSelectionMap = resultToUserSelectionMap;

        return sampleGrouping;
    }

    // ---------------------------------------------------------------
    // Analysis / Result / Note construction
    // ---------------------------------------------------------------

    private void createAndAddItems_Analysis_Results(List<AnalyzerResultItem> groupedAnalyzerResultItems,
            List<Analysis> analysisList, List<Result> resultList, Map<Result, String> resultToUserSelectionMap,
            List<List<Note>> noteList, SampleGrouping grouping, Patient patient, String sysUserId) {

        for (AnalyzerResultItem resultItem : groupedAnalyzerResultItems) {
            Analysis analysis = getExistingAnalysis(resultItem);

            if (analysis == null) {
                Test test = testService.get(resultItem.getTestId());
                // OGC-189 (M4): no NEW analysis for a test whose lab unit is
                // switched off. Decision D3 draws the line here — this branch
                // creates work that did not exist, so it is gated; the else
                // branch below completes an analysis that already exists, which
                // must keep flowing so an in-flight specimen is never stranded.
                if (!effectiveTestStatusService.isEffectivelyActive(test)) {
                    LogEvent.logWarn(this.getClass().getSimpleName(), "persistAnalyzerResults",
                            "Analyzer result skipped: no analysis created for test id " + resultItem.getTestId()
                                    + " because its lab unit is inactive (OGC-189).");
                    grouping.skippedResultIds.add(resultItem.getId());
                    continue;
                }
                analysis = new Analysis();
                populateAnalysis(resultItem, analysis, test);
            } else {
                keepStoredState(grouping, analysis);
                String statusId = statusService
                        .getStatusID(resultItem.getIsAccepted() ? AnalysisStatus.TechnicalAcceptance
                                : AnalysisStatus.TechnicalRejected);
                analysis.setStatusId(statusId);
                analysis.setAnalyzerId(resultItem.getAnalyzerId());
                analysis.setRevision(nextRevision(analysis));
            }

            analysis.setSysUserId(sysUserId);
            analysisList.add(analysis);

            Result result = getResult(analysis, patient, resultItem, grouping, sysUserId);
            resultList.add(result);
            resultToUserSelectionMap.put(result, resultItem.getReflexSelectionId());
            noteList.add(notesFor(analysis, resultItem, sysUserId));
        }
    }

    /**
     * The existing Result bound to the given component, preferring the last match
     * to preserve prior single-component behavior. Null when none of the analysis's
     * results belongs to that component. A main row (null) names no component; its
     * result is stored on no component or on the test's primary one, the rows
     * {@link #filterTestResultsByComponent} binds it to (OGC-1667: a later reading
     * added a second main result instead of replacing the first).
     */
    private Result findResultForComponent(List<Result> resultList, String componentId) {
        Result match = null;
        for (Result candidate : resultList) {
            String candidateComponentId = candidate.getTestResult() == null ? null
                    : candidate.getTestResult().getComponentId();
            if (componentId == null ? onMainRecord(candidateComponentId) : componentId.equals(candidateComponentId)) {
                match = candidate;
            }
        }
        return match;
    }

    /**
     * The one analysis this result lands on: the single match, or the reviewer's
     * pick among several. Null when the test is not ordered. Never the first of
     * many.
     */
    private Analysis getExistingAnalysis(AnalyzerResultItem resultItem) {
        AnalyzerResultPlacement placed = placementOf(resultItem);
        String chosen = resultItem.getChosenAnalysisId();
        if (isCandidate(placed, chosen)) {
            return analysisService.get(chosen);
        }
        return placed.proposedAnalysisId() != null && placed.analyses().size() == 1
                ? analysisService.get(placed.proposedAnalysisId())
                : null;
    }

    /**
     * Keeps the analysis as stored before this save changes it, so its audit
     * records the change. The first time only: by the next result of the test it
     * already holds this save's changes.
     */
    private void keepStoredState(SampleGrouping grouping, Analysis analysis) {
        grouping.storedAnalyses.computeIfAbsent(analysis.getId(), analysisService::getStoredCopy);
    }

    private Result getResult(Analysis analysis, Patient patient, AnalyzerResultItem resultItem, SampleGrouping grouping,
            String sysUserId) {
        Result result = null;

        if (analysis.getId() != null) {
            List<Result> resultList = resultService.getResultsByAnalysis(analysis);

            // OGC-1129: update the existing Result for THIS component, not just the last
            // one — otherwise multiplex components sharing an analysis clobber each other.
            result = findResultForComponent(resultList, resultItem.getComponentId());
            if (result != null) {
                grouping.storedResults.computeIfAbsent(result.getId(), resultService::getStoredCopy);
                String resultValue = resultItem.getIsRejected() ? REJECT_VALUE : resultItem.getResult();
                TestResult resolvedTestResult = getTestResultForResult(resultItem);
                result.setTestResult(resolvedTestResult);
                if (resolvedTestResult != null && "D".equals(resolvedTestResult.getTestResultType())
                        && !resultItem.getIsRejected()) {
                    result.setValue(resolvedTestResult.getValue());
                    result.setResultType("D");
                } else {
                    result.setValue(resultValue);
                }
                applyReportingDecimalPlaces(result, resultItem, "getResult");
                result.setSysUserId(sysUserId);

                setAnalyte(result);
            }
        }

        if (result == null) {
            result = createNewResult(resultItem, patient, sysUserId);
        }
        result.setRunId(resultItem.getRunId());

        return result;
    }

    private Result createNewResult(AnalyzerResultItem resultItem, Patient patient, String sysUserId) {
        Result result = new Result();
        String rawValue = resultItem.getIsRejected() ? REJECT_VALUE : resultItem.getResult();
        TestResult resolvedTestResult = getTestResultForResult(resultItem);
        result.setTestResult(resolvedTestResult);
        if (resolvedTestResult != null && "D".equals(resolvedTestResult.getTestResultType())
                && !resultItem.getIsRejected()) {
            result.setValue(resolvedTestResult.getValue());
            result.setResultType("D");
        } else if (resolvedTestResult != null) {
            result.setValue(rawValue);
            result.setResultType(resolvedTestResult.getTestResultType());
        } else {
            result.setValue(rawValue);
            result.setResultType(resultItem.getTestResultType());
        }
        applyReportingDecimalPlaces(result, resultItem, "createNewResult");

        addMinMaxNormal(result, resultItem, patient);
        result.setSysUserId(sysUserId);

        return result;
    }

    /**
     * The current configuration's precision. A blank one clears what a replaced
     * result carried, so it is reported as a new result under the same
     * configuration would be.
     */
    private static void applyReportingDecimalPlaces(Result result, AnalyzerResultItem resultItem, String caller) {
        if (GenericValidator.isBlankOrNull(resultItem.getReportingDecimalPlaces())) {
            result.clearReportingDecimalPlaces();
        } else if (StringUtil.isInteger(resultItem.getReportingDecimalPlaces())) {
            result.setReportingDecimalPlaces(Integer.parseInt(resultItem.getReportingDecimalPlaces()));
        } else {
            LogEvent.logWarn(AnalyzerResultsAcceptServiceImpl.class.getSimpleName(), caller,
                    "Invalid reportingDecimalPlaces value for testId '" + resultItem.getTestId() + "'");
        }
    }

    private void populateAnalysis(AnalyzerResultItem resultItem, Analysis analysis, Test test) {
        if (!statusService.getStatusID(AnalysisStatus.Canceled).equals(analysis.getStatusId())) {
            String statusId = statusService.getStatusID(
                    resultItem.getIsAccepted() ? AnalysisStatus.TechnicalAcceptance : AnalysisStatus.TechnicalRejected);
            analysis.setStatusId(statusId);
            analysis.setAnalysisType(resultItem.getManual() ? IActionConstants.ANALYSIS_TYPE_MANUAL
                    : IActionConstants.ANALYSIS_TYPE_AUTO);
            analysis.setCompletedDate(resultItem.getCompletedAt());
            analysis.setTest(test);
            analysis.setTestSection(test.getTestSection());
            analysis.setIsReportable(test.getIsReportable());
            analysis.setRevision(nextRevision(analysis));
            analysis.setAnalyzerId(resultItem.getAnalyzerId());
        }
    }

    /**
     * A first result leaves the revision alone ("0" for a new analysis). Saving a
     * result over one the analysis already holds is a correction, so the revision
     * rises above 1, which validation reads as modified and reports as corrected.
     */
    private String nextRevision(Analysis analysis) {
        boolean replacing = analysis.getId() != null && !resultService.getResultsByAnalysis(analysis).isEmpty();
        if (!replacing) {
            return GenericValidator.isBlankOrNull(analysis.getRevision()) ? "0" : analysis.getRevision();
        }
        int current = StringUtil.isInteger(analysis.getRevision()) ? Integer.parseInt(analysis.getRevision().trim())
                : 0;
        return String.valueOf(Math.max(current, 1) + 1);
    }

    private void setAnalyte(Result result) {
        TestAnalyte testAnalyte = ResultUtil.getTestAnalyteForResult(result);

        if (testAnalyte != null) {
            result.setAnalyte(testAnalyte.getAnalyte());
        }
    }

    /**
     * The option a result is stored on. A result staged as an answer takes the
     * answer whose id it carries. Any other result takes an option of its own kind:
     * text one that takes text, a number one that takes a number. A staged row is a
     * number unless its type says text. Null when its test has no such option. A
     * value is never read as an answer, by its text or by its digits; the
     * analyzer's mapping names the answer.
     */
    TestResult getTestResultForResult(AnalyzerResultItem resultItem) {
        return optionFor(resultItem, testResultService.getActiveTestResultsByTest(resultItem.getTestId()));
    }

    private TestResult optionFor(AnalyzerResultItem resultItem, List<TestResult> all) {
        if (all == null || all.isEmpty()) {
            return null;
        }
        // OGC-1129: bind to the test_result rows of the resolved component so the
        // created Result carries the component (null = PRIMARY, today's behavior).
        List<TestResult> candidates = filterTestResultsByComponent(all, resultItem.getComponentId());
        if (resultItem.getIsRejected()) {
            // A rejected result stores no value; its option only ties it to its component.
            return candidates.get(0);
        }
        if (!ResultType.isDictionaryVariant(resultItem.getTestResultType())) {
            boolean text = ResultType.isTextOnlyVariant(resultItem.getTestResultType());
            return candidates.stream().filter(
                    candidate -> !isAnswer(candidate) && text != ResultType.isNumeric(candidate.getTestResultType()))
                    .findFirst().orElse(null);
        }
        String answer = resultItem.getResult() == null ? "" : resultItem.getResult().trim();
        // Another component of the test can offer the same answer, so the answer is
        // matched among this record's own options, never test-wide.
        return candidates.stream().filter(candidate -> isAnswer(candidate) && answer.equals(candidate.getValue()))
                .findFirst().orElse(null);
    }

    private static boolean isAnswer(TestResult option) {
        return ResultType.isDictionaryVariant(option.getTestResultType());
    }

    /** Whether the test has options and the result's value fits none of them. */
    private boolean fitsNoOption(AnalyzerResultItem item) {
        List<TestResult> options = testResultService.getActiveTestResultsByTest(item.getTestId());
        return options != null && !options.isEmpty() && optionFor(item, options) == null;
    }

    /**
     * Keep only the test_result rows belonging to the resolved component. A main
     * result (null) takes the rows on no component or on the test's primary
     * component, never another component's: the rows come back in no set order.
     * Falls back to the full list when no row matches, so a test whose test_result
     * rows predate components still works.
     */
    private List<TestResult> filterTestResultsByComponent(List<TestResult> candidates, String componentId) {
        List<TestResult> filtered = new ArrayList<>();
        for (TestResult candidate : candidates) {
            String candidateComponentId = candidate.getComponentId();
            if (componentId == null ? onMainRecord(candidateComponentId) : componentId.equals(candidateComponentId)) {
                filtered.add(candidate);
            }
        }
        return filtered.isEmpty() ? candidates : filtered;
    }

    private boolean onMainRecord(String componentId) {
        return componentId == null || testResultComponentService.getMatch("id", componentId)
                .map(TestResultComponent::getIsPrimary).orElse(false);
    }

    private void addMinMaxNormal(Result result, AnalyzerResultItem resultItem, Patient patient) {
        boolean limitsFound = false;

        if (resultItem != null) {
            // OGC-1145 Phase 2: the reviewer-resolved specimen (when present)
            // selects a scoped limit over the shared set.
            ResultLimit resultLimit = resultLimitService.getResultLimitForTestAndPatient(resultItem.getTestId(),
                    patient, resultItem.getTypeOfSampleId());
            if (resultLimit != null) {
                result.setMinNormal(resultLimit.getLowNormal());
                result.setMaxNormal(resultLimit.getHighNormal());
                limitsFound = true;
            }
        }

        if (!limitsFound) {
            result.setMinNormal(Double.NEGATIVE_INFINITY);
            result.setMaxNormal(Double.POSITIVE_INFINITY);
        }
    }

    // ---------------------------------------------------------------
    // Sample type helpers
    // ---------------------------------------------------------------

    private void addSampleTypeToSampleItem(SampleItem sampleItem, List<Analysis> analysisList, String accessionNumber,
            List<AnalyzerResultItem> grouping) {
        if (analysisList.size() > 0) {
            String typeOfSampleId = getTypeOfSampleId(groupingSampleTypeIds(grouping), accessionNumber);
            sampleItem.setTypeOfSample(typeOfSampleService.get(typeOfSampleId));
        }
    }

    String getTypeOfSampleId(List<String> typeOfSampleIds, String accessionNumber) {
        String dbsSampleTypeId = resolveDbsSampleTypeId();
        if (isRetroCi() && dbsSampleTypeId != null && accessionNumber != null && accessionNumber.startsWith("LDBS")
                && typeOfSampleIds.contains(dbsSampleTypeId)) {
            return dbsSampleTypeId;
        }
        if (typeOfSampleIds.size() > 1) {
            // Accepted ambiguous groups are intercepted by the FR-8 hold; this
            // fallback stays deterministic with a warning.
            LogEvent.logWarn(this.getClass().getSimpleName(), "getTypeOfSampleId",
                    "accession " + accessionNumber + " can use " + typeOfSampleIds.size()
                            + " sample types and no specimen context; using the primary link");
        }
        return typeOfSampleIds.get(0);
    }

    // ---------------------------------------------------------------
    // QA / validation helpers
    // ---------------------------------------------------------------

    boolean getQaEventByTestSection(Analysis analysis) {
        if (analysis == null) {
            return false;
        }
        if (analysis.getTestSection() != null && analysis.getSampleItem().getSample() != null) {
            Sample sample = analysis.getSampleItem().getSample();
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

    List<SampleQaEvent> getSampleQaEvents(Sample sample) {
        return sampleQaEventService.getSampleQaEventsBySample(sample);
    }

    public Errors validateSavableItems(List<AnalyzerResultItem> savableResults, Errors errors) {
        for (AnalyzerResultItem item : savableResults) {
            if (item.getIsAccepted() && item.isUserChoicePending()) {
                StringBuilder augmentedAccession = new StringBuilder(item.getAccessionNumber());
                augmentedAccession.append(" : ");
                augmentedAccession.append(item.getTestName());
                augmentedAccession.append(" - ");
                augmentedAccession.append(MessageUtil.getMessage("error.reflexStep.notChosen"));
                String errorMsg = "errors.followingAccession";
                errors.reject(errorMsg, new String[] { augmentedAccession.toString() }, errorMsg);
            }
        }

        return errors;
    }

    // ---------------------------------------------------------------
    // Configuration constants (copied from controller)
    // ---------------------------------------------------------------

    public static final String RETROCI_DBS_SAMPLE_TYPE_CONFIG = "retroci.dbs.sampleType";

    private boolean isRetroCi() {
        ConfigurationProperties config = configurationProperties;
        if (config == null) {
            try {
                config = ConfigurationProperties.getInstance();
            } catch (Exception e) {
                return false;
            }
        }
        return config != null
                && config.isPropertyValueEqual(ConfigurationProperties.Property.configurationName, "CI_GENERAL");
    }

    public AnalyzerResultsAcceptServiceImpl(TypeOfSampleService typeOfSampleService) {
        this(typeOfSampleService, null);
    }

    @Autowired
    public AnalyzerResultsAcceptServiceImpl(TypeOfSampleService typeOfSampleService,
            SiteInformationService siteInformationService) {
        this.typeOfSampleService = typeOfSampleService;
        this.siteInformationService = siteInformationService;
    }

    /**
     * Resolves the DBS sample type ID dynamically when running in RetroCI mode. The
     * type is identified by a configured site setting (ID or abbreviation, falling
     * back to description). Reading the setting at result processing time ensures
     * catalog changes take effect without restarting the server. If the setting is
     * missing or the referenced sample type cannot be found, a warning is logged
     * and null is returned (LDBS accessions will not default to DBS).
     *
     * <p>
     * Within an {@link #acceptAndPersist} invocation, the result is resolved once
     * and cached for the call. If called directly outside acceptAndPersist, it
     * resolves directly.
     * </p>
     */
    String resolveDbsSampleTypeId() {
        String cached = callDbsSampleTypeId.get();
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }
        return resolveDbsSampleTypeIdInternal();
    }

    private String resolveDbsSampleTypeIdInternal() {
        if (!isRetroCi()) {
            return null;
        }
        if (siteInformationService == null || typeOfSampleService == null) {
            return null;
        }
        SiteInformation siteInfo = siteInformationService.getSiteInformationByName(RETROCI_DBS_SAMPLE_TYPE_CONFIG);
        if (siteInfo == null || GenericValidator.isBlankOrNull(siteInfo.getValue())) {
            siteInfo = siteInformationService.getSiteInformationByName("retrociDbsSampleType");
        }
        if (siteInfo == null || GenericValidator.isBlankOrNull(siteInfo.getValue())) {
            if (warnedMissingDbsSetting.compareAndSet(false, true)) {
                LogEvent.logWarn(AnalyzerResultsAcceptServiceImpl.class.getSimpleName(), "resolveDbsSampleTypeId",
                        "No RetroCI DBS sample type configured; LDBS accessions will not default to DBS");
            }
            return null;
        }
        String configValue = siteInfo.getValue().trim();
        TypeOfSample typeOfSample = null;
        if (configValue.matches("\\d+")) {
            typeOfSample = typeOfSampleService.getTypeOfSampleById(configValue);
        }
        if (typeOfSample == null) {
            typeOfSample = typeOfSampleService.getTypeOfSampleByLocalAbbrevAndDomain(configValue,
                    Domain.CLINICAL.name());
        }
        if (typeOfSample == null) {
            TypeOfSample searchType = new TypeOfSample();
            searchType.setDescription(configValue);
            searchType.setDomain(Domain.CLINICAL.name());
            typeOfSample = typeOfSampleService.getTypeOfSampleByDescriptionAndDomain(searchType, false);
        }
        if (typeOfSample == null) {
            if (warnedDbsTypeNotFound.compareAndSet(false, true)) {
                LogEvent.logWarn(AnalyzerResultsAcceptServiceImpl.class.getSimpleName(), "resolveDbsSampleTypeId",
                        "Configured RetroCI DBS sample type '" + configValue
                                + "' not found; LDBS accessions will not default to DBS");
            }
            return null;
        }
        return typeOfSample.getId();
    }
}
