package org.openelisglobal.resultrun.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.exception.ConstraintViolationException;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.inventory.service.InventoryLotService;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.QcViolationNceService;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qc.dao.QCResultDAO;
import org.openelisglobal.qc.form.BenchQCCaptureForm;
import org.openelisglobal.qc.service.QCControlLotService;
import org.openelisglobal.qc.service.QCResultService;
import org.openelisglobal.qc.service.QcItemRules;
import org.openelisglobal.qc.valueholder.QCControlLot;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.RunControlVerdict;
import org.openelisglobal.qc.valueholder.RunVerdictSource;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultrun.dao.ResultRunDAO;
import org.openelisglobal.resultrun.dao.ResultRunEventDAO;
import org.openelisglobal.resultrun.dao.ResultRunQcItemDAO;
import org.openelisglobal.resultrun.dao.ResultRunRetestDAO;
import org.openelisglobal.resultrun.dao.ResultRunRetestDAO.RetestedSample;
import org.openelisglobal.resultrun.dao.ResultRunTestDispositionDAO;
import org.openelisglobal.resultrun.form.RunHoldCause;
import org.openelisglobal.resultrun.form.RunLink;
import org.openelisglobal.resultrun.form.RunQcBlock;
import org.openelisglobal.resultrun.form.RunQcFact;
import org.openelisglobal.resultrun.form.RunTestVerdict;
import org.openelisglobal.resultrun.valueholder.ResultRun;
import org.openelisglobal.resultrun.valueholder.ResultRunEvent;
import org.openelisglobal.resultrun.valueholder.ResultRunQcItem;
import org.openelisglobal.resultrun.valueholder.ResultRunRetest;
import org.openelisglobal.resultrun.valueholder.ResultRunState;
import org.openelisglobal.resultrun.valueholder.ResultRunTestDisposition;
import org.openelisglobal.resultrun.valueholder.RunQcItemKind;
import org.openelisglobal.resultrun.valueholder.RunTestAction;
import org.openelisglobal.resultvalidation.util.ValidationSignals;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testcatalog.service.TestQcPolicyService;
import org.openelisglobal.testcatalog.service.TestQcTargetService;
import org.openelisglobal.testcatalog.valueholder.TestQcPolicy;
import org.openelisglobal.testcatalog.valueholder.TestQcTarget;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl.ResultType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunQcServiceImpl implements RunQcService {

    static final String SYSTEM_USER_ID = "1";

    @Autowired
    private ResultRunDAO resultRunDAO;
    @Autowired
    private ResultRunEventDAO resultRunEventDAO;
    @Autowired
    private QCResultDAO qcResultDAO;
    @Lazy
    @Autowired
    private QCControlLotService qcControlLotService;
    @Lazy
    @Autowired
    private RunPositionService runPositionService;
    @Lazy
    @Autowired
    private InventoryLotService inventoryLotService;
    @Lazy
    @Autowired
    private TestQcTargetService testQcTargetService;
    @Lazy
    @Autowired
    private SystemUserService systemUserService;
    @Lazy
    @Autowired
    private QCResultService qcResultService;
    @Lazy
    @Autowired
    private TestService testService;
    @Autowired
    private ResultRunTestDispositionDAO dispositionDAO;
    @Lazy
    @Autowired
    private AnalyzerResultsService analyzerResultsService;
    @Lazy
    @Autowired
    private QcViolationNceService qcViolationNceService;
    @Lazy
    @Autowired
    private NCEventService ncEventService;
    @Autowired
    private ResultRunRetestDAO retestDAO;
    @Lazy
    @Autowired
    private TestQcPolicyService testQcPolicyService;
    @Lazy
    @Autowired
    private IStatusService statusService;
    @Autowired
    private ResultRunQcItemDAO qcItemDAO;
    @Lazy
    @Autowired
    private org.openelisglobal.result.service.ResultService resultService;
    @Lazy
    @Autowired
    private org.openelisglobal.analysis.service.AnalysisService analysisService;
    @Lazy
    @Autowired
    private org.openelisglobal.testresultcomponent.service.TestResultComponentService testResultComponentService;
    @Lazy
    @Autowired
    private org.openelisglobal.testresult.service.TestResultService testResultService;
    @Lazy
    @Autowired
    private org.openelisglobal.dictionary.service.DictionaryService dictionaryService;
    @Lazy
    @Autowired
    private org.openelisglobal.sampleitem.service.SampleItemService sampleItemService;
    @Lazy
    @Autowired
    private org.openelisglobal.result.service.ResultSignatureService resultSignatureService;
    @Lazy
    @Autowired
    private org.openelisglobal.history.service.HistoryService historyService;
    @Lazy
    @Autowired
    private org.openelisglobal.referencetables.service.ReferenceTablesService referenceTablesService;
    @Lazy
    @Autowired
    private org.openelisglobal.result.service.QcEvaluationService qcEvaluationService;

    @Override
    @Transactional(readOnly = true)
    public Map<String, RunTestVerdict> testVerdicts(Long runId) {
        return assess(runId).verdicts();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, List<String>> missingQc(Long runId) {
        return assess(runId).missing();
    }

    /**
     * Each covered test's verdict, the kinds a test whose verdict is No control
     * lacks, and the tests' policies.
     */
    private record Assessment(Map<String, RunTestVerdict> verdicts, Map<String, List<String>> missing,
            Map<String, TestQcPolicy> policies) {
    }

    private Assessment assess(Long runId) {
        List<QCResult> controls = qcResultDAO.findByRunIds(List.of(runId));
        List<ResultRunQcItem> items = qcItemDAO.getItems(List.of(runId));
        Set<String> tests = new LinkedHashSet<>();
        resultRunDAO.getStagedRows(List.of(runId)).stream()
                .filter(row -> !row.getIsControl() && StringUtils.isNotBlank(row.getTestId()))
                .map(AnalyzerResults::getTestId).forEach(tests::add);
        resultRunDAO.getTestIdsOfResults(runId).stream().filter(Objects::nonNull).forEach(tests::add);
        resultRunDAO.getBatchTestIds(runId).stream().filter(Objects::nonNull).forEach(tests::add);
        controls.stream().map(QCResult::getTestId).filter(Objects::nonNull).forEach(tests::add);
        items.stream().map(ResultRunQcItem::getTestId).filter(Objects::nonNull).forEach(tests::add);
        dispositionDAO.getDispositions(runId).stream().map(ResultRunTestDisposition::getTestId).filter(Objects::nonNull)
                .forEach(tests::add);
        Map<String, TestQcPolicy> policies = testQcPolicyService.policiesOf(tests);
        boolean runOfOne = isRunOfOne(runId);
        Map<String, RunTestVerdict> verdicts = new LinkedHashMap<>();
        Map<String, List<String>> missing = new LinkedHashMap<>();
        for (String testId : tests) {
            List<QCResult> testControls = controls.stream().filter(c -> testId.equals(c.getTestId())).toList();
            List<ResultRunQcItem> testItems = items.stream().filter(item -> testId.equals(item.getTestId())).toList();
            RunTestVerdict verdict = verdictOf(testControls, testItems, policies.get(testId), runOfOne);
            verdicts.put(testId, verdict);
            if (verdict == RunTestVerdict.NO_CONTROL) {
                missing.put(testId, List.copyOf(missingKinds(testControls, testItems, policies.get(testId), runOfOne)));
            }
        }
        return new Assessment(verdicts, missing, policies);
    }

    private boolean isRunOfOne(Long runId) {
        return resultRunDAO.get(runId).map(run -> run.getAnalysisId() != null).orElse(false);
    }

    /** What result_run_qc_item.observed_value (numeric(15,5)) holds. */
    static final BigDecimal MAX_ITEM_VALUE = BigDecimal.TEN.pow(10);
    /** The length of result_run_qc_item.observed_outcome. */
    static final int MAX_OUTCOME_LENGTH = 40;

    static RunTestVerdict verdictOf(List<QCResult> covering, TestQcPolicy policy) {
        return verdictOf(covering, List.of(), policy, false);
    }

    /**
     * FR-C12: Fail if a control failed, or a blank or duplicate failed under a Hold
     * failure policy; No control if a kind the test requires per run is missing (a
     * run of one requires no blank or duplicate, FR-H4); Not evaluated if any
     * control was never judged (an analyzer-sent control counts as recorded and
     * does not trigger a missing-control hold even when a control is required);
     * Pass with warning if the only failures are blanks or duplicates under a Warn
     * policy; Not required if nothing is required and nothing recorded; Not
     * evaluated if only unjudged items were recorded; Pass if what was recorded
     * passes. An item Not evaluated or Below LOQ counts as present.
     */
    static RunTestVerdict verdictOf(List<QCResult> controls, List<ResultRunQcItem> items, TestQcPolicy policy,
            boolean runOfOne) {
        if (controls.stream().anyMatch(control -> control.getRunVerdict() == RunControlVerdict.FAIL)
                || items.stream().anyMatch(item -> item.getEvaluation() == QcItemRules.Evaluation.FAIL
                        && holdsWhenFails(item.getKind(), policy))) {
            return RunTestVerdict.FAIL;
        }
        if (!missingKinds(controls, items, policy, runOfOne).isEmpty()) {
            return RunTestVerdict.NO_CONTROL;
        }
        if (controls.stream().anyMatch(control -> control.getRunVerdict() != RunControlVerdict.PASS)) {
            return RunTestVerdict.NOT_EVALUATED;
        }
        if (items.stream().anyMatch(item -> item.getEvaluation() == QcItemRules.Evaluation.FAIL)) {
            return RunTestVerdict.PASS_WITH_WARNING;
        }
        if (controls.isEmpty() && items.isEmpty()) {
            return RunTestVerdict.NOT_REQUIRED;
        }
        if (controls.isEmpty()
                && items.stream().noneMatch(item -> item.getEvaluation() == QcItemRules.Evaluation.PASS)) {
            return RunTestVerdict.NOT_EVALUATED;
        }
        return RunTestVerdict.PASS;
    }

    /**
     * A failed blank or duplicate holds its test unless its policy only warns; Hold
     * by default (FR-H1).
     */
    static boolean holdsWhenFails(RunQcItemKind kind, TestQcPolicy policy) {
        if (policy == null) {
            return true;
        }
        return kind == RunQcItemKind.BLANK ? policy.holdsWhenBlankFails() : policy.holdsWhenDuplicateFails();
    }

    /**
     * The kinds the test requires per run that are not recorded: CONTROL, BLANK or
     * DUPLICATE.
     */
    static Set<String> missingKinds(List<QCResult> controls, List<ResultRunQcItem> items, TestQcPolicy policy,
            boolean runOfOne) {
        Set<String> missing = new LinkedHashSet<>();
        if (policy == null) {
            return missing;
        }
        if (policy.isControlRequired() && controls.isEmpty()) {
            missing.add("CONTROL");
        }
        if (!runOfOne && policy.isBlankRequired()
                && items.stream().noneMatch(item -> item.getKind() == RunQcItemKind.BLANK)) {
            missing.add(RunQcItemKind.BLANK.name());
        }
        if (!runOfOne && policy.isDuplicateRequired()
                && items.stream().noneMatch(item -> item.getKind() == RunQcItemKind.DUPLICATE)) {
            missing.add(RunQcItemKind.DUPLICATE.name());
        }
        return missing;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> heldTestIds(Long runId) {
        return new LinkedHashSet<>(holdCauses(runId).keySet());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, RunHoldCause> holdCauses(Long runId) {
        Map<String, RunHoldCause> causes = holdCausesOf(runId);
        dispositionDAO.getDispositions(runId).forEach(decision -> causes.remove(decision.getTestId()));
        return causes;
    }

    /**
     * Every test the run holds or held, decided or not: a failed control holds its
     * test (FR-C4), and so does a required control that is missing under a Hold
     * policy, while the run is open or held (FR-A3, FR-C7). A run that is complete
     * is never held by a policy changed after it.
     */
    private Map<String, RunHoldCause> holdCausesOf(Long runId) {
        Map<String, RunHoldCause> causes = new LinkedHashMap<>();
        failedTestIds(runId).forEach(testId -> causes.put(testId, RunHoldCause.QC_FAILED));
        missingHeldTestIds(runId).forEach(testId -> causes.putIfAbsent(testId, RunHoldCause.QC_MISSING));
        return causes;
    }

    private Set<String> missingHeldTestIds(Long runId) {
        ResultRun run = resultRunDAO.get(runId).orElse(null);
        if (run == null || run.getState() == null || !run.getState().isActive()) {
            return Set.of();
        }
        Assessment assessment = assess(runId);
        return assessment.missing().entrySet().stream()
                .filter(entry -> holdsWhenMissing(entry.getValue(), assessment.policies().get(entry.getKey())))
                .map(Map.Entry::getKey).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** FR-H1: a missing kind holds its test unless its policy only warns. */
    static boolean holdsWhenMissing(Collection<String> kinds, TestQcPolicy policy) {
        return policy != null && (kinds.contains("CONTROL") && policy.holdsWhenControlMissing()
                || kinds.contains(RunQcItemKind.BLANK.name()) && policy.holdsWhenBlankMissing()
                || kinds.contains(RunQcItemKind.DUPLICATE.name()) && policy.holdsWhenDuplicateMissing());
    }

    private Set<String> failedTestIds(Long runId) {
        Set<String> failed = qcResultDAO.findByRunIds(List.of(runId)).stream()
                .filter(control -> control.getRunVerdict() == RunControlVerdict.FAIL).map(QCResult::getTestId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        List<ResultRunQcItem> failedItems = qcItemDAO.getItems(List.of(runId)).stream()
                .filter(item -> item.getEvaluation() == QcItemRules.Evaluation.FAIL).toList();
        if (!failedItems.isEmpty()) {
            Map<String, TestQcPolicy> policies = testQcPolicyService
                    .policiesOf(failedItems.stream().map(ResultRunQcItem::getTestId).distinct().toList());
            failedItems.stream().filter(item -> holdsWhenFails(item.getKind(), policies.get(item.getTestId())))
                    .map(ResultRunQcItem::getTestId).forEach(failed::add);
        }
        return failed;
    }

    /**
     * The tests whose stored results the run keeps from release: every failed test
     * but one accepted despite the failure.
     */
    private Set<String> blockingTestIds(Long runId) {
        Set<String> blocking = new LinkedHashSet<>(holdCausesOf(runId).keySet());
        dispositionDAO.getDispositions(runId).stream()
                .filter(decision -> decision.getAction() == RunTestAction.ACCEPT_DESPITE)
                .forEach(decision -> blocking.remove(decision.getTestId()));
        return blocking;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> holdingRuns(Collection<String> analysisIds) {
        return runsHolding(analysisIds, this::blockingTestIds);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, RunQcFact> qcOfAnalyses(Collection<String> analysisIds) {
        List<String> ids = analysisIds == null ? List.of()
                : analysisIds.stream().filter(StringUtils::isNumeric).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<String, Object[]> latestRunOfAnalysis = new HashMap<>();
        for (Object[] row : resultRunDAO.getRunsOfAnalyses(ids)) {
            String analysisId = String.valueOf(row[0]);
            Object[] known = latestRunOfAnalysis.get(analysisId);
            if (known == null || ((Number) row[1]).longValue() > ((Number) known[1]).longValue()) {
                latestRunOfAnalysis.put(analysisId, row);
            }
        }
        Map<Long, Map<String, RunQcFact>> factsByRun = new HashMap<>();
        Map<String, RunQcFact> facts = new HashMap<>();
        latestRunOfAnalysis.forEach((analysisId, row) -> {
            Long runId = ((Number) row[1]).longValue();
            RunQcFact fact = factsByRun.computeIfAbsent(runId, this::factsOfRun).get(String.valueOf(row[2]));
            if (fact != null) {
                facts.put(analysisId, fact);
            }
        });
        return facts;
    }

    private Map<String, RunQcFact> factsOfRun(Long runId) {
        Assessment assessment = assess(runId);
        Map<String, RunTestVerdict> verdicts = assessment.verdicts();
        List<QCResult> controls = controlsOf(runId);
        List<ResultRunQcItem> items = qcItemDAO.getItems(List.of(runId));
        Map<String, QCControlLot> lots = new HashMap<>();
        Map<String, ResultRunTestDisposition> decisions = new HashMap<>();
        dispositionDAO.getDispositions(runId).forEach(decision -> decisions.put(decision.getTestId(), decision));
        String reagentLot = reagentLotOf(runId);
        Map<String, List<RunQcBlock.ItemLine>> fieldItems = fieldItemsOf(runId);
        Map<String, RunQcFact> facts = new HashMap<>();
        verdicts.forEach((testId, verdict) -> {
            ResultRunTestDisposition decision = decisions.get(testId);
            facts.put(testId, new RunQcFact(runId, ResultRun.labelOf(runId), verdict.name(),
                    decision == null ? null : decision.getAction().name(),
                    decision == null ? null : decision.getReason(),
                    decision == null || decision.getNceId() == null ? null : nceNumberOf(decision.getNceId()),
                    controls.stream().filter(control -> testId.equals(control.getTestId()))
                            .map(control -> controlLine(control, lots)).toList(),
                    assessment.missing().getOrDefault(testId, List.of()),
                    itemLinesOf(testId,
                            items.stream().filter(item -> testId.equals(item.getTestId())).map(this::itemLine).toList(),
                            fieldItems),
                    reagentLot));
        });
        return facts;
    }

    /** FR-G3: the lot number of the reagent lot recorded on the run, if any. */
    private String reagentLotOf(Long runId) {
        return resultRunDAO.get(runId).map(ResultRun::getReagentLotId)
                .flatMap(lotId -> inventoryLotService.getMatch("id", lotId)).map(InventoryLot::getLotNumber)
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> entryHoldingRuns(Collection<String> analysisIds) {
        return runsHolding(analysisIds, this::heldTestIds);
    }

    private Map<String, Long> runsHolding(Collection<String> analysisIds, Function<Long, Set<String>> testsHeldBy) {
        List<String> ids = analysisIds == null ? List.of()
                : analysisIds.stream().filter(StringUtils::isNumeric).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, Set<String>> heldByRun = new HashMap<>();
        Map<String, Long> held = new HashMap<>();
        for (Object[] row : resultRunDAO.getRunsOfAnalyses(ids)) {
            String analysisId = String.valueOf(row[0]);
            Long runId = ((Number) row[1]).longValue();
            String testId = String.valueOf(row[2]);
            if (heldByRun.computeIfAbsent(runId, testsHeldBy).contains(testId)) {
                held.put(analysisId, runId);
            }
        }
        return held;
    }

    @Override
    @Transactional(readOnly = true)
    public void detachFromDecidedRuns(Collection<Result> results) {
        if (results == null) {
            return;
        }
        Map<Long, Set<String>> setAsideByRun = new HashMap<>();
        for (Result result : results) {
            if (result == null || result.getRunId() == null || result.getAnalysis() == null
                    || result.getAnalysis().getTest() == null) {
                continue;
            }
            Set<String> setAside = setAsideByRun.computeIfAbsent(result.getRunId(),
                    runId -> dispositionDAO.getDispositions(runId).stream()
                            .filter(decision -> decision.getAction() != RunTestAction.ACCEPT_DESPITE)
                            .map(ResultRunTestDisposition::getTestId).collect(Collectors.toSet()));
            if (setAside.contains(result.getAnalysis().getTest().getId())) {
                result.setRunId(null);
                result.setAnalyzerReportedValue(null);
            }
        }
    }

    @Override
    @Transactional
    public void attachAnalyzerControl(QCResult control, Long runId, String componentId) {
        if (control == null || runId == null) {
            return;
        }
        control.setRunId(runId);
        if (control.getQualitativeOutcome() != null) {
            control.setRunVerdict(
                    control.getQualitativeOutcome().isFailing() ? RunControlVerdict.FAIL : RunControlVerdict.PASS);
            control.setVerdictSource(RunVerdictSource.COMPUTED);
        } else if (control.getResultValue() != null) {
            judgeAgainstTarget(control, componentId);
        }
        qcResultDAO.update(control);
        logControl(control, SYSTEM_USER_ID);
        refreshState(runId, SYSTEM_USER_ID);
    }

    private void judgeAgainstTarget(QCResult control, String componentId) {
        QCControlLot lot = control.getControlLotId() == null ? null
                : qcControlLotService.get(control.getControlLotId());
        TestQcTarget target = lot == null ? null
                : testQcTargetService.resolveEffectiveTarget(control.getTestId(), componentId, lot.getControlLevel(),
                        lot.getId());
        if (target == null || target.getExpectedValue() == null || target.getUncertainty() == null) {
            return;
        }
        BigDecimal expected = target.getExpectedValue();
        BigDecimal uncertainty = target.getUncertainty();
        control.setExpectedValue(expected);
        control.setUncertainty(uncertainty);
        boolean within = control.getResultValue().subtract(expected).abs().compareTo(uncertainty) <= 0;
        control.setRunVerdict(within ? RunControlVerdict.PASS : RunControlVerdict.FAIL);
        control.setVerdictSource(RunVerdictSource.COMPUTED);
    }

    @Override
    @Transactional
    public void attachRecordedControl(QCResult control, Long runId, String sysUserId) {
        control.setRunId(runId);
        control.setRunVerdict(control.getQualitativeOutcome() != null && control.getQualitativeOutcome().isFailing()
                ? RunControlVerdict.FAIL
                : RunControlVerdict.PASS);
        control.setVerdictSource(RunVerdictSource.DECLARED);
        qcResultDAO.update(control);
        logControl(control, sysUserId);
        refreshState(runId, sysUserId);
    }

    /**
     * A measured control whose stated Pass or Fail disagrees with its own value
     * against the expected value and uncertainty typed with it.
     */
    static boolean contradictsItsNumbers(BenchQCCaptureForm capture) {
        if (capture.resultValue() == null || capture.expectedValue() == null || capture.uncertainty() == null
                || capture.qualitativeOutcome() == null) {
            return false;
        }
        boolean within = capture.resultValue().subtract(capture.expectedValue()).abs()
                .compareTo(capture.uncertainty()) <= 0;
        return within == capture.qualitativeOutcome().isFailing();
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCResult> controlsOf(Long runId) {
        return qcResultDAO.findByRunIds(List.of(runId));
    }

    @Override
    @Transactional
    public void refreshState(Long runId, String sysUserId) {
        ResultRun run = resultRunDAO.get(runId).orElse(null);
        if (run == null) {
            return;
        }
        Map<String, RunHoldCause> causes = holdCauses(runId);
        Set<String> held = causes.keySet();
        Set<String> wasHeld = new HashSet<>();
        for (ResultRunEvent event : resultRunEventDAO.getEvents(runId)) {
            if (ResultRunEvent.TEST_HELD.equals(event.getEvent())) {
                wasHeld.add(event.getTestId());
            } else if (ResultRunEvent.TEST_RELEASED.equals(event.getEvent())) {
                wasHeld.remove(event.getTestId());
            }
        }
        held.stream().filter(testId -> !wasHeld.contains(testId)).forEach(testId -> log(runId, ResultRunEvent.TEST_HELD,
                testId, causes.get(testId) == RunHoldCause.QC_MISSING ? "qcMissing" : "qcFailed", sysUserId));
        wasHeld.stream().filter(testId -> !held.contains(testId))
                .forEach(testId -> log(runId, ResultRunEvent.TEST_RELEASED, testId, null, sysUserId));
        if (run.getState() == null || !run.getState().isActive()) {
            return;
        }
        ResultRunState state = held.isEmpty() ? ResultRunState.OPEN : ResultRunState.HELD;
        if (run.getState() != state) {
            run.setState(state);
            run.setSysUserId(sysUserId);
            resultRunDAO.update(run);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasDecisions(Long runId) {
        return runId != null && !dispositionDAO.getDispositions(runId).isEmpty();
    }

    @Override
    @Transactional
    public void refreshActiveRunsOfTest(String testId, String sysUserId) {
        if (StringUtils.isBlank(testId)) {
            return;
        }
        for (ResultRun run : resultRunDAO.getActiveRuns()) {
            if (testVerdicts(run.getId()).containsKey(testId)) {
                refreshState(run.getId(), sysUserId);
            }
        }
    }

    private void logControl(QCResult control, String sysUserId) {
        String detail = (control.getRunVerdict() == null ? "NOT_EVALUATED" : control.getRunVerdict().name())
                + (control.getVerdictSource() == null ? "" : " " + control.getVerdictSource().name());
        log(control.getRunId(), ResultRunEvent.CONTROL_RECORDED, control.getTestId(), detail, sysUserId);
    }

    private void log(Long runId, String eventName, String testId, String detail, String sysUserId) {
        ResultRunEvent event = new ResultRunEvent();
        event.setRunId(runId);
        event.setEvent(eventName);
        event.setTestId(testId);
        event.setDetail(detail);
        event.setActorId(sysUserId);
        event.setOccurredAt(new Timestamp(System.currentTimeMillis()));
        event.setSysUserId(sysUserId);
        resultRunEventDAO.insert(event);
    }

    @Override
    @Transactional(readOnly = true)
    public RunQcBlock qcBlock(Long runId) {
        Assessment assessment = assess(runId);
        Map<String, RunTestVerdict> verdicts = assessment.verdicts();
        List<QCResult> controls = controlsOf(runId);
        Map<String, QCControlLot> lots = new HashMap<>();
        Map<String, ResultRunTestDisposition> decisions = new HashMap<>();
        dispositionDAO.getDispositions(runId).forEach(decision -> decisions.put(decision.getTestId(), decision));
        Map<String, RunHoldCause> everHeld = holdCausesOf(runId);
        decisions.keySet().forEach(testId -> everHeld.putIfAbsent(testId,
                verdicts.get(testId) == RunTestVerdict.FAIL ? RunHoldCause.QC_FAILED : RunHoldCause.QC_MISSING));
        Map<String, RunHoldCause> held = new LinkedHashMap<>(everHeld);
        decisions.keySet().forEach(held::remove);
        Map<String, List<RunLink>> retestOf = retestOf(runId);
        Map<String, List<RunLink>> supersededBy = supersededBy(runId);
        List<ResultRunQcItem> items = qcItemDAO.getItems(List.of(runId));
        Map<String, List<RunQcBlock.ItemLine>> fieldItems = fieldItemsOf(runId);
        List<RunQcBlock.TestLine> lines = verdicts.entrySet().stream().map(entry -> {
            ResultRunTestDisposition decision = decisions.get(entry.getKey());
            List<String> missing = assessment.missing().getOrDefault(entry.getKey(), List.of());
            return new RunQcBlock.TestLine(entry.getKey(), TestServiceImpl.getUserLocalizedTestName(entry.getKey()),
                    entry.getValue().name(),
                    controls.stream().filter(control -> entry.getKey().equals(control.getTestId()))
                            .map(control -> controlLine(control, lots)).toList(),
                    decision == null ? null : decision.getAction().name(),
                    decision == null || decision.getNceId() == null ? null : nceNumberOf(decision.getNceId()),
                    retestOf.getOrDefault(entry.getKey(), List.of()),
                    offersRetestLinks(entry.getKey(), held.keySet(), decision)
                            ? retestSuggestions(runId, entry.getKey())
                            : List.of(),
                    supersededBy.getOrDefault(entry.getKey(), List.of()), held.get(entry.getKey()),
                    whenMissingOf(missing, assessment.policies().get(entry.getKey())), missing,
                    itemLinesOf(entry.getKey(), items.stream().filter(item -> entry.getKey().equals(item.getTestId()))
                            .map(this::itemLine).toList(), fieldItems));
        }).toList();
        return new RunQcBlock(overallOf(verdicts.values(), held.keySet(), everHeld), lines);
    }

    private static String whenMissingOf(List<String> missing, TestQcPolicy policy) {
        if (missing.isEmpty()) {
            return null;
        }
        return holdsWhenMissing(missing, policy) ? "HOLD" : "WARN";
    }

    private String nceNumberOf(Integer nceId) {
        NcEvent nce = ncEventService.get(nceId);
        return nce == null ? null : nce.getNceNumber();
    }

    /**
     * Held while a held test is undecided; Decided once every held test has a
     * decision, so a failure, or a missing control, stays visible after it is dealt
     * with; No control when a test lacks a required control and its policy only
     * warns (FR-E2).
     */
    static String overallOf(Collection<RunTestVerdict> verdicts, Set<String> heldUndecided,
            Map<String, RunHoldCause> everHeld) {
        if (!heldUndecided.isEmpty()) {
            return "HELD";
        }
        if (!everHeld.isEmpty()) {
            return everHeld.values().stream().allMatch(cause -> cause == RunHoldCause.QC_MISSING) ? "DECIDED_MISSING"
                    : "DECIDED";
        }
        if (verdicts.contains(RunTestVerdict.NO_CONTROL)) {
            return RunTestVerdict.NO_CONTROL.name();
        }
        if (verdicts.contains(RunTestVerdict.PASS_WITH_WARNING)) {
            return RunTestVerdict.PASS_WITH_WARNING.name();
        }
        if (verdicts.contains(RunTestVerdict.NOT_EVALUATED)) {
            return RunTestVerdict.NOT_EVALUATED.name();
        }
        if (verdicts.contains(RunTestVerdict.PASS)) {
            return RunTestVerdict.PASS.name();
        }
        return RunTestVerdict.NOT_REQUIRED.name();
    }

    private RunQcBlock.ItemLine itemLine(ResultRunQcItem item) {
        String observed = item.getObservedValue() != null ? item.getObservedValue().stripTrailingZeros().toPlainString()
                : qcOutcomes(item.getTestId()).stream()
                        .filter(answer -> answer.getId().equals(item.getObservedOutcome()))
                        .map(org.openelisglobal.common.util.IdValuePair::getValue).findFirst()
                        .orElse(item.getObservedOutcome());
        String parentAccession = null;
        if (item.getParentAnalysisId() != null) {
            org.openelisglobal.analysis.valueholder.Analysis parent = analysisService
                    .getMatch("id", item.getParentAnalysisId()).orElse(null);
            parentAccession = parent == null || parent.getSampleItem() == null
                    || parent.getSampleItem().getSample() == null ? null
                            : parent.getSampleItem().getSample().getAccessionNumber();
        }
        SystemUser user = StringUtils.isBlank(item.getRecordedBy()) ? null
                : systemUserService.getUserById(item.getRecordedBy());
        return new RunQcBlock.ItemLine(item.getId(), item.getKind().name(), observed, parentAccession,
                item.getEvaluation().name(), item.getDetail(),
                user == null ? null : StringUtils.trim(user.getNameForDisplay()),
                item.getRecordedAt() == null ? null : item.getRecordedAt().toInstant().toString(),
                RunQcBlock.ItemLine.LAB, null);
    }

    /**
     * FR-C13: the field blanks and duplicates made at environmental order entry
     * whose results landed in the run, by test, each judged by the S-08 evaluator
     * exactly as Validation's acknowledgment reads it. They are shown, never
     * counted: a field item's failure flags its own order at validation and holds
     * neither the run nor the test, and it stands in for no lab item a policy
     * requires.
     */
    private Map<String, List<RunQcBlock.ItemLine>> fieldItemsOf(Long runId) {
        List<Result> results = resultRunDAO.getResultsOfRun(runId).stream()
                .filter(result -> StringUtils.isNotBlank(result.getValue()) && result.getAnalysis() != null
                        && result.getAnalysis().getTest() != null && result.getAnalysis().getSampleItem() != null)
                .toList();
        if (results.isEmpty()) {
            return Map.of();
        }
        Map<String, org.openelisglobal.qc.valueholder.SampleItemQcProfile> profiles = new HashMap<>();
        sampleItemService.getQcProfiles(
                results.stream().map(result -> result.getAnalysis().getSampleItem().getId()).distinct().toList())
                .forEach(profile -> profiles.put(String.valueOf(profile.getSampleItemId()), profile));
        Map<String, List<RunQcBlock.ItemLine>> lines = new LinkedHashMap<>();
        Set<String> shownAnalyses = new HashSet<>();
        for (Result result : results) {
            org.openelisglobal.analysis.valueholder.Analysis analysis = result.getAnalysis();
            org.openelisglobal.qc.valueholder.SampleItemQcProfile profile = profiles
                    .get(analysis.getSampleItem().getId());
            RunQcItemKind kind = profile == null ? null : fieldKindOf(profile.getQcType());
            if (kind == null || !shownAnalyses.add(analysis.getId())) {
                continue;
            }
            QcItemRules.Outcome outcome = qcEvaluationService.outcomeOf(result)
                    .orElse(new QcItemRules.Outcome(QcItemRules.Evaluation.NOT_EVALUATED, null));
            lines.computeIfAbsent(analysis.getTest().getId(), testId -> new java.util.ArrayList<>())
                    .add(new RunQcBlock.ItemLine(Long.valueOf(result.getId()), kind.name(), observedOf(result), null,
                            outcome.evaluation().name(), outcome.detail(), enteredByOf(result),
                            result.getLastupdated() == null ? null : result.getLastupdated().toInstant().toString(),
                            RunQcBlock.ItemLine.FIELD, analysis.getSampleItem().getSample() == null ? null
                                    : analysis.getSampleItem().getSample().getAccessionNumber()));
        }
        return lines;
    }

    /**
     * Who entered a field item's value, as Validation's "Entered by" reads it: the
     * bench signature, else the user whose audit row last wrote the value.
     */
    private String enteredByOf(Result result) {
        String signed = ValidationSignals.enteredBy(resultSignatureService.getResultSignaturesByResult(result));
        if (StringUtils.isNotBlank(signed)) {
            return signed;
        }
        org.openelisglobal.referencetables.valueholder.ReferenceTables resultTable = referenceTablesService
                .getReferenceTableByName("RESULT");
        String userId = resultTable == null ? null
                : ValidationSignals.lastValueWriterId(
                        historyService.getHistoryByRefIdAndRefTableId(result.getId(), resultTable.getId()));
        SystemUser user = userId == null ? null : systemUserService.getUserById(userId);
        return user == null ? null : StringUtils.trim(user.getNameForDisplay());
    }

    /** A field item FR-C13 shows: a blank or a duplicate, not a field control. */
    private static RunQcItemKind fieldKindOf(String qcType) {
        if (RunQcItemKind.BLANK.name().equals(qcType)) {
            return RunQcItemKind.BLANK;
        }
        return RunQcItemKind.DUPLICATE.name().equals(qcType) ? RunQcItemKind.DUPLICATE : null;
    }

    /** A result's value as the run shows it: a coded answer by its name. */
    private String observedOf(Result result) {
        if (ResultType.isDictionaryVariant(result.getResultType()) && StringUtils.isNumeric(result.getValue())) {
            org.openelisglobal.dictionary.valueholder.Dictionary entry = dictionaryService
                    .getDictionaryById(result.getValue());
            if (entry != null) {
                return entry.getDisplayValue();
            }
        }
        BigDecimal number = numberOf(result.getValue());
        return number == null ? result.getValue() : number.stripTrailingZeros().toPlainString();
    }

    /** The run's own items of a test, then the field items that landed in it. */
    private static List<RunQcBlock.ItemLine> itemLinesOf(String testId, List<RunQcBlock.ItemLine> runItems,
            Map<String, List<RunQcBlock.ItemLine>> fieldItems) {
        List<RunQcBlock.ItemLine> lines = new java.util.ArrayList<>(runItems);
        lines.addAll(fieldItems.getOrDefault(testId, List.of()));
        return lines;
    }

    @Override
    @Transactional
    public ResultRunQcItem recordQcItem(Long runId, org.openelisglobal.resultrun.form.RunQcItemForm form,
            String sysUserId) {
        if (form == null || form.testId() == null || !testVerdicts(runId).containsKey(form.testId())) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.testNotInRun"));
        }
        if (form.kind() == null) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.qcItemKind"));
        }
        if (dispositionDAO.getDispositions(runId).stream()
                .anyMatch(decision -> form.testId().equals(decision.getTestId()))) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.decided"));
        }
        BigDecimal value = numberOf(form.value());
        String outcome = StringUtils.trimToNull(form.outcome());
        if (value == null && outcome == null) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.qcItemValue"));
        }
        if (value != null && value.abs().compareTo(MAX_ITEM_VALUE) >= 0
                || outcome != null && outcome.length() > MAX_OUTCOME_LENGTH) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.qcItemTooLarge"));
        }
        if (form.kind() == RunQcItemKind.DUPLICATE && (StringUtils.isBlank(form.parentAnalysisId())
                || !analysesOfRunTest(runId, form.testId()).contains(form.parentAnalysisId()))) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.qcItemParent"));
        }
        ResultRunQcItem item = new ResultRunQcItem();
        item.setRunId(runId);
        item.setTestId(form.testId());
        item.setKind(form.kind());
        item.setObservedValue(value);
        item.setObservedOutcome(value == null ? outcome : null);
        item.setParentAnalysisId(form.kind() == RunQcItemKind.DUPLICATE ? form.parentAnalysisId() : null);
        item.setRecordedBy(sysUserId);
        item.setRecordedAt(new Timestamp(System.currentTimeMillis()));
        item.setSysUserId(sysUserId);
        evaluate(item);
        qcItemDAO.insert(item);
        runPositionService.fillItem(item);
        log(runId, ResultRunEvent.QC_ITEM_RECORDED, item.getTestId(),
                item.getKind().name() + " " + item.getEvaluation().name(), sysUserId);
        refreshState(runId, sysUserId);
        return item;
    }

    @Override
    @Transactional(readOnly = true)
    public List<org.openelisglobal.common.util.IdValuePair> duplicateCandidates(Long runId, String testId) {
        if (StringUtils.isBlank(testId)) {
            return List.of();
        }
        return analysesOfRunTest(runId, testId).stream()
                .map(analysisId -> analysisService.getMatch("id", analysisId).orElse(null)).filter(Objects::nonNull)
                .filter(analysis -> analysis.getSampleItem() != null && analysis.getSampleItem().getSample() != null)
                .map(analysis -> new org.openelisglobal.common.util.IdValuePair(analysis.getId(),
                        analysis.getSampleItem().getSample().getAccessionNumber()))
                .toList();
    }

    @Override
    @Transactional
    public void reevaluateDuplicates(Long runId, String sysUserId) {
        reevaluate(qcItemDAO.getItems(List.of(runId)).stream().filter(item -> item.getKind() == RunQcItemKind.DUPLICATE)
                .toList(), sysUserId);
    }

    @Override
    @Transactional
    public void parentResultsSaved(Collection<String> analysisIds, String sysUserId) {
        List<String> ids = analysisIds == null ? List.of()
                : analysisIds.stream().filter(StringUtils::isNumeric).distinct().toList();
        if (!ids.isEmpty()) {
            reevaluate(qcItemDAO.getDuplicatesOfAnalyses(ids), sysUserId);
        }
    }

    private void reevaluate(List<ResultRunQcItem> duplicates, String sysUserId) {
        Set<Long> changedRuns = new LinkedHashSet<>();
        for (ResultRunQcItem item : duplicates) {
            QcItemRules.Evaluation before = item.getEvaluation();
            String detailBefore = item.getDetail();
            evaluate(item);
            if (item.getEvaluation() != before || !Objects.equals(item.getDetail(), detailBefore)) {
                item.setSysUserId(sysUserId);
                qcItemDAO.update(item);
                log(item.getRunId(), ResultRunEvent.QC_ITEM_EVALUATED, item.getTestId(),
                        item.getKind().name() + " " + item.getEvaluation().name(), sysUserId);
                changedRuns.add(item.getRunId());
            }
        }
        changedRuns.forEach(runId -> refreshState(runId, sysUserId));
    }

    /**
     * FR-C10, FR-C11, FR-C13: one set of rules with S-08's field items. A blank is
     * held to the test's blank ceiling; a duplicate to the test's RPD limit against
     * its parent's result, a pair both below the test's limit of quantitation being
     * neither passed nor failed. A qualitative blank must read Negative or Not
     * detected, and a qualitative pair must agree.
     */
    @Override
    @Transactional(readOnly = true)
    public List<org.openelisglobal.common.util.IdValuePair> qcOutcomes(String testId) {
        if (StringUtils.isBlank(testId)) {
            return List.of();
        }
        Map<String, org.openelisglobal.common.util.IdValuePair> answers = new LinkedHashMap<>();
        for (org.openelisglobal.testresult.valueholder.TestResult answer : testResultService
                .getActiveTestResultsByTest(testId)) {
            if (ResultType.isDictionaryVariant(answer.getTestResultType()) && StringUtils.isNumeric(answer.getValue())
                    && !answers.containsKey(answer.getValue())) {
                org.openelisglobal.dictionary.valueholder.Dictionary entry = dictionaryService
                        .getDictionaryById(answer.getValue());
                if (entry != null) {
                    answers.put(answer.getValue(),
                            new org.openelisglobal.common.util.IdValuePair(entry.getId(), entry.getDisplayValue()));
                }
            }
        }
        return List.copyOf(answers.values());
    }

    /**
     * A qualitative outcome as the rules read it: one of the test's dictionary
     * answers, by id, reads as its base entry; anything else as written.
     */
    private String outcomeEntry(String testId, String outcome) {
        if (outcome == null || !StringUtils.isNumeric(outcome)
                || qcOutcomes(testId).stream().noneMatch(answer -> outcome.equals(answer.getId()))) {
            return outcome;
        }
        org.openelisglobal.dictionary.valueholder.Dictionary entry = dictionaryService.getDictionaryById(outcome);
        return entry == null ? outcome : entry.getDictEntry();
    }

    private void evaluate(ResultRunQcItem item) {
        org.openelisglobal.qc.valueholder.TestQcThreshold threshold = testService.getQcThreshold(item.getTestId())
                .orElse(null);
        QcItemRules.Outcome outcome;
        if (item.getKind() == RunQcItemKind.BLANK) {
            outcome = item.getObservedValue() != null
                    ? QcItemRules.blank(item.getObservedValue(),
                            threshold == null ? null : threshold.getBlankThreshold())
                    : QcItemRules.qualitativeBlank(outcomeEntry(item.getTestId(), item.getObservedOutcome()));
        } else {
            Result parent = parentResultOf(item.getParentAnalysisId());
            String parentValue = parent == null ? null : parent.getValue();
            outcome = item.getObservedValue() != null
                    ? QcItemRules.duplicate(numberOf(parentValue), item.getObservedValue(),
                            threshold == null ? null : threshold.getRpdThreshold(), loqOf(item.getTestId()))
                    : QcItemRules.qualitativeDuplicate(
                            parent != null && ResultType.isDictionaryVariant(parent.getResultType())
                                    ? outcomeEntry(item.getTestId(), parentValue)
                                    : parentValue,
                            outcomeEntry(item.getTestId(), item.getObservedOutcome()));
        }
        item.setEvaluation(outcome.evaluation());
        item.setDetail(outcome.detail());
    }

    private Result parentResultOf(String analysisId) {
        org.openelisglobal.analysis.valueholder.Analysis parent = StringUtils.isNumeric(analysisId)
                ? analysisService.getMatch("id", analysisId).orElse(null)
                : null;
        if (parent == null) {
            return null;
        }
        String component = parent.getTest() == null ? null : comparedComponentId(parent.getTest().getId());
        return resultService.getResultsByAnalysis(parent).stream()
                .filter(result -> StringUtils.isNotBlank(result.getValue()))
                .filter(result -> component == null || isOfComponent(result, component)).findFirst().orElse(null);
    }

    /**
     * The part of a multi-part test a duplicate repeats, the one whose LOQ applies:
     * the primary, else the first; null for a test of one part.
     */
    private String comparedComponentId(String testId) {
        List<org.openelisglobal.testresultcomponent.valueholder.TestResultComponent> components = testResultComponentService
                .getActiveComponentsByTestId(testId);
        if (components.size() < 2) {
            return null;
        }
        return components.stream().filter(component -> component.getIsPrimary()).findFirst().orElse(components.get(0))
                .getId();
    }

    /** A result whose answer row names no part (a legacy row) is the primary's. */
    private static boolean isOfComponent(Result result, String componentId) {
        String own = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
        return own == null || own.equals(componentId);
    }

    private BigDecimal loqOf(String testId) {
        List<org.openelisglobal.testresultcomponent.valueholder.TestResultComponent> components = testResultComponentService
                .getActiveComponentsByTestId(testId);
        return components.stream().filter(component -> component.getIsPrimary()).findFirst()
                .or(() -> components.stream().findFirst())
                .map(org.openelisglobal.testresultcomponent.valueholder.TestResultComponent::getLoq).orElse(null);
    }

    private static BigDecimal numberOf(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private RunQcBlock.ControlLine controlLine(QCResult control, Map<String, QCControlLot> lots) {
        QCControlLot lot = control.getControlLotId() == null ? null
                : lots.computeIfAbsent(control.getControlLotId(), qcControlLotService::get);
        String observed = control.getResultValue() != null
                ? control.getResultValue().stripTrailingZeros().toPlainString()
                : control.getQualitativeOutcome() == null ? null : control.getQualitativeOutcome().name();
        String expected = control.getExpectedValue() == null ? null
                : control.getExpectedValue().stripTrailingZeros().toPlainString()
                        + (control.getUncertainty() == null ? ""
                                : " ± " + control.getUncertainty().stripTrailingZeros().toPlainString());
        return new RunQcBlock.ControlLine(control.getId(),
                lot == null ? control.getControlLabel() : lot.getControlLevel(),
                lot == null ? null : lot.getLotNumber(), observed, expected,
                control.getRunVerdict() == null ? null : control.getRunVerdict().name(),
                control.getVerdictSource() == null ? null : control.getVerdictSource().name(), operatorOf(control),
                control.getRunDateTime() == null ? null : control.getRunDateTime().toInstant().toString());
    }

    private String operatorOf(QCResult control) {
        Integer userId = control.getTechnicianId() != null ? control.getTechnicianId() : control.getSystemUserId();
        if (userId == null) {
            return null;
        }
        SystemUser user = systemUserService.getUserById(String.valueOf(userId));
        return user == null ? null : StringUtils.trim(user.getNameForDisplay());
    }

    @Override
    @Transactional
    public QCResult recordControl(Long runId, BenchQCCaptureForm capture, int sysUserId) {
        if (capture.testId() == null || !testVerdicts(runId).containsKey(capture.testId())) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.testNotInRun"));
        }
        if (contradictsItsNumbers(capture)) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.outcomeContradicts"));
        }
        String decidedTest = capture.testId();
        if (dispositionDAO.getDispositions(runId).stream()
                .anyMatch(decision -> decidedTest.equals(decision.getTestId()))) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.decided"));
        }
        if (StringUtils.isBlank(capture.testSectionId()) && capture.testId() != null) {
            Test test = testService.get(capture.testId());
            capture = new BenchQCCaptureForm(capture.source(), capture.testId(),
                    test == null || test.getTestSection() == null ? null : test.getTestSection().getId(),
                    capture.controlLotId(), capture.controlLabel(), capture.resultValue(), capture.unitOfMeasure(),
                    capture.qualitativeOutcome(), capture.expectedValue(), capture.uncertainty(), capture.runDateTime(),
                    capture.notes());
        }
        QCResult control = qcResultService.createBenchQCResult(capture, sysUserId);
        attachRecordedControl(control, runId, String.valueOf(sysUserId));
        QCControlLot lot = control.getControlLotId() == null ? null
                : qcControlLotService.get(control.getControlLotId());
        runPositionService.fillControl(runId, control, lot == null ? control.getControlLabel() : lot.getControlLevel());
        return control;
    }

    @Override
    @Transactional
    public ResultRunTestDisposition decide(Long runId, String testId, RunTestAction action, String reason,
            boolean fileNce, String sysUserId) {
        if (action == null || testId == null || !heldTestIds(runId).contains(testId)) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.notHeld"));
        }
        if (action == RunTestAction.ACCEPT_DESPITE && StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.reasonRequired"));
        }
        ResultRun run = resultRunDAO.get(runId).orElseThrow();
        List<String> analysisIds = analysesOfRunTest(runId, testId);
        ResultRunTestDisposition decision = new ResultRunTestDisposition();
        decision.setRunId(runId);
        decision.setTestId(testId);
        decision.setAction(action);
        decision.setReason(StringUtils.trimToNull(reason));
        decision.setDecidedBy(sysUserId);
        decision.setDecidedAt(new Timestamp(System.currentTimeMillis()));
        decision.setSysUserId(sysUserId);
        try {
            dispositionDAO.insert(decision);
        } catch (RuntimeException e) {
            if (isDuplicateDecision(e)) {
                throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.notHeld"));
            }
            throw e;
        }
        if (action == RunTestAction.ACCEPT_DESPITE || (action == RunTestAction.REJECT && fileNce)) {
            decision.setNceId(fileNce(run, testId, action, decision, analysisIds, sysUserId).getId());
            dispositionDAO.update(decision);
        }
        if (action == RunTestAction.RETEST) {
            rememberSetAside(decision, analysisIds, sysUserId);
        }
        if (action != RunTestAction.ACCEPT_DESPITE) {
            resultRunDAO.getStagedRows(List.of(runId)).stream()
                    .filter(row -> !row.getIsControl() && testId.equals(row.getTestId())).forEach(row -> {
                        releaseLaterReadingsOf(row, sysUserId);
                        analyzerResultsService.delete(row);
                    });
        }
        log(runId, eventOf(action), testId, decision.getNceId() == null ? null : "nce " + decision.getNceId(),
                sysUserId);
        refreshState(runId, sysUserId);
        if (action != RunTestAction.ACCEPT_DESPITE) {
            closeSetAsideRunOfOne(runId, sysUserId);
        }
        return decision;
    }

    /**
     * FR-A3: a Retest or Reject dispositions a run of one's only row, so the run
     * closes; the row's next control or value opens a fresh run of one instead of
     * recording into the decided run.
     */
    private void closeSetAsideRunOfOne(Long runId, String sysUserId) {
        ResultRun run = resultRunDAO.get(runId).orElse(null);
        if (run == null || run.getAnalysisId() == null || run.getState() == null || !run.getState().isActive()) {
            return;
        }
        Timestamp now = new Timestamp(System.currentTimeMillis());
        run.setState(ResultRunState.COMPLETE);
        run.setCompletedAt(now);
        run.setLastActivityAt(now);
        run.setSysUserId(sysUserId);
        resultRunDAO.update(run);
    }

    /**
     * A reading of the same sample and test that arrived after this one was flagged
     * as its duplicate; with this one set aside it is a reading of its own again,
     * open to review and acceptance.
     */
    private void releaseLaterReadingsOf(AnalyzerResults row, String sysUserId) {
        for (AnalyzerResults later : analyzerResultsService.getAllMatching("duplicateAnalyzerResultId", row.getId())) {
            if (later.getId().equals(row.getId())) {
                continue;
            }
            later.setDuplicateAnalyzerResultId(null);
            later.setReadOnly(false);
            later.setSysUserId(sysUserId);
            analyzerResultsService.update(later);
        }
    }

    /**
     * The analyses of one test in a run: those resulted in it or staged from it,
     * and, while it is its batch's open run, the batch's analyses of that test it
     * still waits for. An analysis resulted in an earlier run of the batch is that
     * run's.
     */
    private List<String> analysesOfRunTest(Long runId, String testId) {
        Set<String> ids = new java.util.LinkedHashSet<>(resultRunDAO.getAnalysisIdsOfRunTest(runId, testId));
        ids.addAll(resultRunDAO.getBatchAnalysisIdsAwaiting(runId, statusService.getStatusID(AnalysisStatus.Canceled),
                testId));
        return List.copyOf(ids);
    }

    private void rememberSetAside(ResultRunTestDisposition decision, List<String> analysisIds, String sysUserId) {
        for (String analysisId : analysisIds) {
            ResultRunRetest retest = new ResultRunRetest();
            retest.setDispositionId(decision.getId());
            retest.setAnalysisId(analysisId);
            retest.setSysUserId(sysUserId);
            retestDAO.insert(retest);
        }
    }

    /**
     * A run may be the retest of an earlier run's test unless its own control holds
     * that test undecided or it set the test aside itself.
     */
    private static boolean offersRetestLinks(String testId, Set<String> held, ResultRunTestDisposition decision) {
        return !held.contains(testId) && (decision == null || decision.getAction() == RunTestAction.ACCEPT_DESPITE);
    }

    private List<RunLink> retestSuggestions(Long runId, String testId) {
        Map<Long, Long> unlinkedByRun = retestDAO.findUnlinked(testId, analysesOfRunTest(runId, testId), runId).stream()
                .collect(Collectors.groupingBy(RetestedSample::runId, java.util.TreeMap::new, Collectors.counting()));
        return unlinkedByRun.entrySet().stream().map(entry -> new RunLink(entry.getKey(),
                ResultRun.labelOf(entry.getKey()), entry.getValue().intValue(), setAsideCount(entry.getKey(), testId)))
                .toList();
    }

    private int setAsideCount(Long runId, String testId) {
        return (int) retestDAO.findSetAsideBy(runId).stream().filter(sample -> testId.equals(sample.testId())).count();
    }

    private Map<String, List<RunLink>> retestOf(Long runId) {
        Map<String, Map<Long, Long>> byTest = retestDAO.findRetestedIn(runId).stream()
                .collect(Collectors.groupingBy(RetestedSample::testId,
                        Collectors.groupingBy(RetestedSample::runId, java.util.TreeMap::new, Collectors.counting())));
        Map<String, List<RunLink>> links = new HashMap<>();
        byTest.forEach(
                (testId, counts) -> links
                        .put(testId,
                                counts.entrySet().stream()
                                        .map(entry -> new RunLink(entry.getKey(), ResultRun.labelOf(entry.getKey()),
                                                entry.getValue().intValue(), setAsideCount(entry.getKey(), testId)))
                                        .toList()));
        return links;
    }

    private Map<String, List<RunLink>> supersededBy(Long runId) {
        Map<String, List<RetestedSample>> byTest = retestDAO.findSetAsideBy(runId).stream()
                .collect(Collectors.groupingBy(RetestedSample::testId));
        Map<String, List<RunLink>> links = new HashMap<>();
        byTest.forEach((testId, samples) -> {
            Map<Long, Long> byRetestRun = samples.stream().filter(sample -> sample.retestedInRunId() != null)
                    .collect(Collectors.groupingBy(RetestedSample::retestedInRunId, java.util.TreeMap::new,
                            Collectors.counting()));
            if (!byRetestRun.isEmpty()) {
                links.put(testId,
                        byRetestRun
                                .entrySet().stream().map(entry -> new RunLink(entry.getKey(),
                                        ResultRun.labelOf(entry.getKey()), entry.getValue().intValue(), samples.size()))
                                .toList());
            }
        });
        return links;
    }

    @Override
    @Transactional
    public void confirmRetest(Long runId, String testId, Long retestOfRunId, String sysUserId) {
        ResultRunTestDisposition decision = testId == null ? null
                : dispositionDAO.getDispositions(runId).stream().filter(d -> testId.equals(d.getTestId())).findFirst()
                        .orElse(null);
        List<RetestedSample> unlinked = testId == null || retestOfRunId == null
                || !offersRetestLinks(testId, heldTestIds(runId), decision) ? List.of()
                        : retestDAO.findUnlinked(testId, analysesOfRunTest(runId, testId), runId).stream()
                                .filter(sample -> retestOfRunId.equals(sample.runId())).toList();
        int linked = unlinked.isEmpty() ? 0
                : retestDAO.link(unlinked.get(0).dispositionId(),
                        unlinked.stream().map(RetestedSample::analysisId).toList(), runId, sysUserId,
                        new Timestamp(System.currentTimeMillis()));
        if (linked == 0) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.noRetestToLink"));
        }
        log(retestOfRunId, ResultRunEvent.SUPERSEDED, testId,
                "by " + ResultRun.labelOf(runId) + ": " + linked + " of " + setAsideCount(retestOfRunId, testId),
                sysUserId);
        supersedeIfRetested(retestOfRunId, sysUserId);
    }

    @Override
    @Transactional
    public void supersedeIfRetested(Long runId, String sysUserId) {
        ResultRun run = runId == null ? null : resultRunDAO.get(runId).orElse(null);
        if (run == null || run.getState() == ResultRunState.SUPERSEDED
                || (run.getState() == ResultRunState.OPEN && resultRunDAO.countStagedRows(runId) > 0)) {
            return;
        }
        Map<String, List<RetestedSample>> setAside = retestDAO.findSetAsideBy(runId).stream()
                .collect(Collectors.groupingBy(RetestedSample::testId));
        if (setAside.isEmpty()) {
            return;
        }
        Set<String> covered = testVerdicts(runId).keySet();
        boolean replaced = !covered.isEmpty() && covered.stream().allMatch(testId -> setAside.containsKey(testId)
                && setAside.get(testId).stream().allMatch(sample -> sample.retestedInRunId() != null));
        if (!replaced) {
            return;
        }
        run.setState(ResultRunState.SUPERSEDED);
        run.setSysUserId(sysUserId);
        resultRunDAO.update(run);
        log(runId, ResultRunEvent.SUPERSEDED, null,
                setAside.values().stream().flatMap(List::stream).map(RetestedSample::retestedInRunId).distinct()
                        .sorted().map(ResultRun::labelOf).collect(Collectors.joining(", ", "by ", "")),
                sysUserId);
    }

    /**
     * A second decision on the same test that passed the held check together with
     * the first, and lost on the run-and-test unique key when the first committed.
     */
    static boolean isDuplicateDecision(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null
                    && violation.getConstraintName().toLowerCase().endsWith("uq_run_test_disposition")) {
                return true;
            }
        }
        return false;
    }

    private static String eventOf(RunTestAction action) {
        return switch (action) {
        case RETEST -> ResultRunEvent.RETEST_REQUESTED;
        case REJECT -> ResultRunEvent.REJECTED_QC;
        case ACCEPT_DESPITE -> ResultRunEvent.ACCEPTED_DESPITE_QC;
        };
    }

    private NcEvent fileNce(ResultRun run, String testId, RunTestAction action, ResultRunTestDisposition decision,
            List<String> analysisIds, String sysUserId) {
        String testName = TestServiceImpl.getUserLocalizedTestName(testId);
        String failing = controlsOf(run.getId()).stream().filter(
                control -> testId.equals(control.getTestId()) && control.getRunVerdict() == RunControlVerdict.FAIL)
                .map(control -> {
                    RunQcBlock.ControlLine line = controlLine(control, new HashMap<>());
                    return (line.level() == null ? "" : line.level() + " ")
                            + (line.observed() == null ? "" : line.observed())
                            + (line.expected() == null ? "" : " against " + line.expected());
                }).collect(Collectors.joining("; "));
        List<String> failingItems = qcItemDAO.getItems(List.of(run.getId())).stream()
                .filter(item -> testId.equals(item.getTestId()) && item.getEvaluation() == QcItemRules.Evaluation.FAIL)
                .map(this::itemLine)
                .map(line -> "Failing " + line.kind().toLowerCase()
                        + (line.parentAccession() == null ? "" : " of " + line.parentAccession()) + ": " + line.detail()
                        + ".")
                .toList();
        boolean missing = holdCausesOf(run.getId()).get(testId) == RunHoldCause.QC_MISSING;
        String what = missing ? kindsInWords(assess(run.getId()).missing().getOrDefault(testId, List.of("CONTROL")))
                : null;
        String verb = missing
                ? action == RunTestAction.ACCEPT_DESPITE ? "accepted without its required " + what
                        : "rejected for a missing " + what
                : action == RunTestAction.ACCEPT_DESPITE ? "accepted despite the QC failure" : "rejected on QC";
        String title = (missing ? "Missing " + what + " on " : "QC failure on ") + testName + " in " + run.getLabel()
                + ": " + verb;
        String cause;
        if (missing) {
            cause = "The test requires a " + what + " on every run, and none was recorded on this one.";
        } else if (failing.isBlank() && !failingItems.isEmpty()) {
            cause = String.join(" ", failingItems);
        } else {
            cause = "Failing control: " + (failing.isBlank() ? "not recorded" : failing) + "."
                    + (failingItems.isEmpty() ? "" : " " + String.join(" ", failingItems));
        }
        String description = testName + " in " + run.getLabel()
                + (run.getAnalyzerId() == null ? "" : " (analyzer " + run.getAnalyzerId() + ")") + " was " + verb + ". "
                + cause + " " + analysisIds.size() + " affected result(s)."
                + (decision.getReason() == null ? "" : " Reason: " + decision.getReason());
        return qcViolationNceService.createNceForRunDecision(String.valueOf(decision.getId()), title, description,
                analysisIds, sysUserId);
    }

    /** CONTROL, BLANK, DUPLICATE as "control", "control and blank", ... */
    static String kindsInWords(List<String> kinds) {
        List<String> words = kinds.stream().map(kind -> kind.toLowerCase()).toList();
        if (words.size() <= 1) {
            return words.isEmpty() ? "control" : words.get(0);
        }
        return String.join(", ", words.subList(0, words.size() - 1)) + " and " + words.get(words.size() - 1);
    }
}
