package org.openelisglobal.testcalculated.action.util;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.BoundedDecimal;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testcalculated.service.CalculationExpression;
import org.openelisglobal.testcalculated.service.ResultCalculationService;
import org.openelisglobal.testcalculated.service.TestCalculationService;
import org.openelisglobal.testcalculated.valueholder.Calculation;
import org.openelisglobal.testcalculated.valueholder.Operation;
import org.openelisglobal.testcalculated.valueholder.ResultCalculation;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;

@Service
@DependsOn({ "springContext" })
public class TestCalculatedUtil {

    private TestResultService testResultService = SpringContext.getBean(TestResultService.class);

    private ResultCalculationService resultcalculationService = SpringContext.getBean(ResultCalculationService.class);

    private TestCalculationService calculationService = SpringContext.getBean(TestCalculationService.class);

    private TestService testService = SpringContext.getBean(TestService.class);

    private ResultService resultService = SpringContext.getBean(ResultService.class);

    private AnalysisService analysisService = SpringContext.getBean(AnalysisService.class);

    private NoteService noteService = SpringContext.getBean(NoteService.class);

    private ResultLimitService resultLimitService = SpringContext.getBean(ResultLimitService.class);

    private RuleResultScope ruleResultScope = SpringContext.getBean(RuleResultScope.class);
    private final List<Result> calculatedResults = new ArrayList<>();

    /**
     * The results this instance calculated and stored, so the caller can put them
     * through the same alert rules as results a user entered.
     */
    public List<Result> getCalculatedResults() {
        return calculatedResults;
    }

    private String CALCULATION_SUBJECT = "Calculated Result Note";

    private static final String CORRECTED_RESULT_SUBJECT = "Result Note";

    /**
     * Recalculates every calculation one of the saved results is a parameter of,
     * once per order, from the order's results as they now stand.
     *
     * <p>
     * A calculation used to be one stored row per order that each saved result was
     * bound into, so with two tubes of one sample type the second tube's input
     * replaced the first tube's and the value was written on whichever tube the
     * lookup found first (OGC-1822). Each run now reads the order's live results
     * for every parameter: a parameter found on one tube is shared, a parameter
     * found on several tubes of one type gives one value per tube, each from that
     * tube's own copy and written on that tube.
     */
    public List<Analysis> addNewTestsToDBForCalculatedTests(List<ResultSet> resultSetList, String sysUserId)
            throws IllegalStateException {
        calculatedResults.clear();
        releaseResultsSavedByHand(resultSetList);
        List<Analysis> analyses = new ArrayList<>();
        Map<Integer, CalculationExpression> expressions = new HashMap<>();
        List<Calculation> calculations = new ArrayList<>();
        for (Calculation calculation : calculationService.getAll()) {
            if (!isActive(calculation))
                continue;
            try {
                expressions.put(calculation.getId(), CalculationExpression.compile(calculation.getOperations()));
                calculations.add(calculation);
            } catch (IllegalArgumentException e) {
                LogEvent.logError("TestCalculatedUtil", "addNewTestsToDBForCalculatedTests",
                        "Invalid Calculation Rule: " + calculation.getId() + ": " + e.getMessage());
            }
        }
        Set<String> saved = new HashSet<>();
        for (ResultSet resultSet : resultSetList) {
            if (resultSet.result != null && resultSet.result.getId() != null) {
                saved.add(resultSet.result.getId());
            }
        }
        Map<String, ResultSet> runs = new LinkedHashMap<>();
        Map<String, Calculation> calculationOfRun = new HashMap<>();
        for (Calculation calculation : inputsFirst(calculations, resultSetList)) {
            for (ResultSet resultSet : resultSetList) {
                if (resultSet.result == null || resultSet.result.getTestResult() == null
                        || !runsFor(ruleResultScope, calculation, resultSet.result)) {
                    continue;
                }
                Sample order = orderOf(resultSet);
                String run = calculation.getId() + ":" + (order == null ? "" : order.getId());
                if (!runs.containsKey(run)) {
                    runs.put(run, resultSet);
                    calculationOfRun.put(run, calculation);
                }
            }
        }
        for (Map.Entry<String, ResultSet> run : runs.entrySet()) {
            Calculation calculation = calculationOfRun.get(run.getKey());
            analyses.addAll(recalculate(calculation, expressions.get(calculation.getId()), run.getValue(),
                    resultSetList, saved, sysUserId));
        }
        return analyses;
    }

    /**
     * The calculations this save runs, in the order they must run: a rule that
     * reads the test another rule writes runs after that rule, so it reads the
     * value written in this save rather than the one from before. Rules were run in
     * the order they were read, which changes as they are edited, so a rule could
     * read its input's old value. Otherwise rules run by id; rules that read each
     * other are refused when saved, and any left are taken by id.
     */
    private List<Calculation> inputsFirst(List<Calculation> calculations, List<ResultSet> resultSetList) {
        List<Calculation> remaining = new ArrayList<>();
        for (Calculation calculation : calculations) {
            if (resultSetList.stream()
                    .anyMatch(resultSet -> resultSet.result != null && resultSet.result.getTestResult() != null
                            && runsFor(ruleResultScope, calculation, resultSet.result))) {
                remaining.add(calculation);
            }
        }
        remaining.sort(Comparator.comparingLong(calculation -> numericId(String.valueOf(calculation.getId()))));
        Map<Calculation, String> writes = new HashMap<>();
        for (Calculation calculation : remaining) {
            if (calculation.getTestId() != null) {
                String test = calculation.getTestId().toString();
                writes.put(calculation,
                        StringUtils.isNotBlank(calculation.getComponentId()) ? calculation.getComponentId()
                                : StringUtils.defaultString(ruleResultScope.primaryComponentId(test)));
            }
        }
        List<Calculation> ordered = new ArrayList<>();
        while (!remaining.isEmpty()) {
            Calculation next = remaining.stream()
                    .filter(candidate -> remaining.stream()
                            .noneMatch(other -> other != candidate && readsResultOf(candidate, other, writes)))
                    .findFirst().orElse(remaining.get(0));
            ordered.add(next);
            remaining.remove(next);
        }
        return ordered;
    }

    /**
     * Whether a parameter of the reader reads the test the writer writes: the same
     * test, and the same component when both name one.
     */
    private static boolean readsResultOf(Calculation reader, Calculation writer, Map<Calculation, String> writes) {
        if (writer.getTestId() == null) {
            return false;
        }
        String test = writer.getTestId().toString();
        String component = writes.get(writer);
        for (Operation operation : reader.getOperations()) {
            if (Operation.OperationType.TEST_RESULT.equals(operation.getType()) && test.equals(operation.getValue())
                    && (StringUtils.isBlank(operation.getComponentId()) || StringUtils.isBlank(component)
                            || component.equals(operation.getComponentId()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * One value of a calculation on an order: the result each parameter reads, the
     * tube the value belongs on (null when the order has no single tube for it, and
     * the value goes where it always has), the result that stands as its trigger
     * for notes and lineage, and whether it is the value of one tube among several
     * rather than the order's single value.
     */
    private static final class Instance {
        private final Map<Integer, Integer> bindings;
        private final SampleItem home;
        private final Result trigger;
        private final boolean ofOneTube;

        private Instance(Map<Integer, Integer> bindings, SampleItem home, Result trigger, boolean ofOneTube) {
            this.bindings = bindings;
            this.home = home;
            this.trigger = trigger;
            this.ofOneTube = ofOneTube;
        }
    }

    /**
     * Recalculates one calculation on one order. Each value is matched to the
     * stored row that wrote it on the same tube, so a correction updates that value
     * in place; a stored row no value matches any more (its input was cancelled,
     * rejected or blanked, or it now has a copy on another tube) has the value it
     * wrote cleared, as a blanked input always cleared it. Those are cleared first,
     * so a value written to the same place in this run is not cleared after it.
     *
     * <p>
     * A value written on a test that has since been cancelled or rejected, or on a
     * rejected tube, is left as it is: clearing it used to put that test back on
     * the worklist. A cleared value keeps the result its added test was added
     * under, rather than taking the other tube's.
     *
     * <p>
     * A value whose inputs and their results are unchanged and that this save did
     * not touch is left alone, so saving one tube does not rewrite the others.
     */
    private List<Analysis> recalculate(Calculation calculation, CalculationExpression expression, ResultSet run,
            List<ResultSet> resultSetList, Set<String> saved, String sysUserId) {
        List<ResultCalculation> rows = resultcalculationService
                .getResultCalculationByPatientAndCalculation(run.patient, calculation).stream()
                .filter(row -> sameOrder(row, run.result)).collect(Collectors.toList());
        Sample order = orderOf(run);
        List<Analysis> orderAnalyses = order == null || order.getId() == null ? List.of()
                : analysisService.getAnalysesBySampleId(order.getId());
        List<Result> live = liveResults(order, orderAnalyses, run.result, resultSetList, rows);
        List<Instance> instances = instances(calculation, live, orderAnalyses, run.result, saved);
        Map<Instance, ResultCalculation> matched = match(instances, rows);
        List<Analysis> analyses = new ArrayList<>();
        for (ResultCalculation orphan : rows) {
            Result written = storedResult(orphan);
            if (written == null || StringUtils.isBlank(written.getValue())
                    || written.getAnalysis() != null && !liveNow(written.getAnalysis())) {
                continue;
            }
            bind(orphan, new HashMap<>());
            Analysis analysis = evaluate(orphan, calculation, expression,
                    instanceResultSet(run, addedUnder(written, run.result)), tubeOf(written), true, sysUserId);
            if (analysis != null) {
                analyses.add(analysis);
                rewritten(orphan, saved);
            }
        }
        for (Instance instance : instances) {
            ResultCalculation row = matched.get(instance);
            if (row == null) {
                if (instance.bindings.isEmpty()) {
                    continue;
                }
                row = newResultCalculation(calculation, run.patient);
            } else if (boundTo(row).equals(instance.bindings)
                    && instance.bindings.values().stream().noneMatch(id -> saved.contains(String.valueOf(id)))) {
                continue;
            }
            bind(row, instance.bindings);
            Analysis analysis = evaluate(row, calculation, expression, instanceResultSet(run, instance.trigger),
                    instance.home, instance.ofOneTube, sysUserId);
            if (analysis != null) {
                analyses.add(analysis);
                rewritten(row, saved);
            }
        }
        return analyses;
    }

    /**
     * Counts a value this save wrote as changed, as if the user had saved it, so a
     * rule reading it recalculates in the same save; otherwise a rule reading it on
     * a tube whose own inputs were not saved kept its old value.
     */
    private static void rewritten(ResultCalculation row, Set<String> saved) {
        if (row.getResult() != null && row.getResult().getId() != null) {
            saved.add(row.getResult().getId());
        }
    }

    /**
     * The results the order's parameters can be read from: a usable value on an
     * analysis that is not cancelled or rejected, on a specimen that is not
     * rejected. The run's trigger, the order's results this save recorded and the
     * results a stored row already reads are added when the order's tubes do not
     * reach them, as for an analysis that hangs off no tube.
     */
    private List<Result> liveResults(Sample order, List<Analysis> orderAnalyses, Result trigger,
            List<ResultSet> resultSetList, List<ResultCalculation> rows) {
        Map<String, Result> live = new LinkedHashMap<>();
        for (Analysis analysis : orderAnalyses) {
            if (isLive(analysis)) {
                for (Result result : resultService.getResultsByAnalysis(analysis)) {
                    if (isUsableOperandValue(result.getValue())) {
                        live.putIfAbsent(result.getId(), result);
                    }
                }
            }
        }
        String orderId = order == null ? null : order.getId();
        List<Result> reached = new ArrayList<>();
        reached.add(trigger);
        for (ResultSet resultSet : resultSetList) {
            if (resultSet.result != null && orderId != null && orderId.equals(sampleIdOf(resultSet.result))) {
                reached.add(resultSet.result);
            }
        }
        for (ResultCalculation row : rows) {
            for (Integer bound : boundTo(row).values()) {
                reached.add(resultService.get(bound.toString()));
            }
        }
        for (Result result : reached) {
            if (result != null && result.getId() != null && !live.containsKey(result.getId())
                    && (orderId == null || sampleIdOf(result) == null || orderId.equals(sampleIdOf(result)))
                    && result.getAnalysis() != null && liveNow(result.getAnalysis())
                    && isUsableOperandValue(result.getValue())) {
                live.put(result.getId(), result);
            }
        }
        return new ArrayList<>(live.values());
    }

    /**
     * Whether a calculation may read the analysis's results or write into it: it is
     * not cancelled or rejected (a result rejected on the Results page included),
     * and its tube is not rejected.
     */
    private static boolean isLive(Analysis analysis) {
        IStatusService statusService = SpringContext.getBean(IStatusService.class);
        return !new HashSet<>(List.of(statusService.getStatusID(AnalysisStatus.Canceled),
                statusService.getStatusID(AnalysisStatus.SampleRejected),
                statusService.getStatusID(AnalysisStatus.RejectedByReferenceLab),
                statusService.getStatusID(AnalysisStatus.TechnicalRejected))).contains(analysis.getStatusId())
                && (analysis.getSampleItem() == null || !analysis.getSampleItem().isRejected());
    }

    /**
     * Whether the analysis is live as this save left it. A result read in this save
     * can point at a copy of its analysis loaded before the save changed it: the
     * audit trail detaches the copy it updates, so a calculated test rejected in
     * the same save as its input's correction still looked live, and took the
     * corrected value.
     */
    private boolean liveNow(Analysis analysis) {
        Analysis current = analysis.getId() == null ? null : analysisService.get(analysis.getId());
        return isLive(current == null ? analysis : current);
    }

    /**
     * The result a value being cleared keeps as its trigger: the one its added test
     * was added under, so clearing it does not hand the test to another tube's
     * result. A test the order carried has no such result, and keeps the run's.
     */
    private static Result addedUnder(Result written, Result fallback) {
        Analysis analysis = written.getAnalysis();
        Result parent = analysis == null || analysis.getParentAnalysis() == null ? null : analysis.getParentResult();
        return parent != null && parent.getAnalysis() != null ? parent : fallback;
    }

    /**
     * The values the calculation has on the order. A parameter whose test is on one
     * tube is shared by every value; parameters whose test is on several tubes of
     * one sample type give one value per tube holding a result for them, each
     * reading that tube's copy. A tube whose own copy is pending, cancelled or
     * rejected leaves that parameter unread for its value rather than borrowing
     * another tube's, which mixed two tubes' inputs into one value.
     *
     * <p>
     * Two cases have no tube to tell the values apart, and give none: parameters on
     * several tubes of two different types, and per-tube values whose resulting
     * test belongs on another type, which would all land on one place.
     */
    private List<Instance> instances(Calculation calculation, List<Result> live, List<Analysis> orderAnalyses,
            Result runTrigger, Set<String> saved) {
        Map<Integer, Map<String, Result>> byTube = new LinkedHashMap<>();
        Map<Integer, Set<String>> carriers = new HashMap<>();
        for (Operation operation : calculation.getOperations()) {
            if (!Operation.OperationType.TEST_RESULT.equals(operation.getType())) {
                continue;
            }
            Map<String, Result> tubes = new LinkedHashMap<>();
            for (Result result : live) {
                if (operandReads(operation, result)) {
                    tubes.merge(tubeKey(result), result, TestCalculatedUtil::later);
                }
            }
            byTube.put(operation.getId(), tubes);
            Set<String> carrying = new HashSet<>(tubes.keySet());
            for (Analysis analysis : orderAnalyses) {
                if (carries(operation, analysis)) {
                    carrying.add(tubeKey(analysis.getSampleItem()));
                }
            }
            carriers.put(operation.getId(), carrying);
        }
        List<Integer> perTube = carriers.entrySet().stream().filter(entry -> entry.getValue().size() > 1)
                .map(Map.Entry::getKey).collect(Collectors.toList());
        if (perTube.isEmpty()) {
            Map<Integer, Integer> bindings = new HashMap<>();
            List<Result> bound = new ArrayList<>();
            byTube.forEach((operation, tubes) -> tubes.values().forEach(result -> {
                bindings.put(operation, Integer.valueOf(result.getId()));
                bound.add(result);
            }));
            return List.of(new Instance(bindings, singleHome(calculation, bound, orderAnalyses),
                    triggerOf(bound, saved, runTrigger, null), false));
        }
        Map<String, SampleItem> tubes = new LinkedHashMap<>();
        Set<String> types = new HashSet<>();
        for (Integer operation : perTube) {
            for (Result result : byTube.get(operation).values()) {
                SampleItem tube = tubeOf(result);
                tubes.putIfAbsent(tubeKey(result), tube);
                types.add(tube == null ? "" : String.valueOf(tube.getTypeOfSampleId()));
            }
        }
        if (types.size() > 1) {
            return List.of();
        }
        List<Instance> instances = new ArrayList<>();
        List<Map.Entry<String, SampleItem>> inTubeOrder = new ArrayList<>(tubes.entrySet());
        inTubeOrder.sort(Comparator
                .comparingLong((Map.Entry<String, SampleItem> tube) -> tube.getValue() == null ? 0L
                        : numericId(tube.getValue().getSortOrder()))
                .thenComparingLong(tube -> numericId(tube.getKey())));
        if (inTubeOrder.isEmpty()
                || inTubeOrder.size() == 1 && !placeable(inTubeOrder.get(0).getValue(), calculation)) {
            String only = inTubeOrder.isEmpty() ? null : inTubeOrder.get(0).getKey();
            Map<Integer, Integer> bindings = new HashMap<>();
            List<Result> bound = new ArrayList<>();
            byTube.forEach((operation, onTubes) -> {
                Result result = !perTube.contains(operation) ? onTubes.values().stream().findFirst().orElse(null)
                        : only == null ? null : onTubes.get(only);
                if (result != null) {
                    bindings.put(operation, Integer.valueOf(result.getId()));
                    bound.add(result);
                }
            });
            return List.of(new Instance(bindings, null, triggerOf(bound, saved, runTrigger, null), false));
        }
        for (Map.Entry<String, SampleItem> tube : inTubeOrder) {
            if (!placeable(tube.getValue(), calculation)) {
                return List.of();
            }
            Map<Integer, Integer> bindings = new HashMap<>();
            List<Result> bound = new ArrayList<>();
            byTube.forEach((operation, onTubes) -> {
                Result result = perTube.contains(operation) ? onTubes.get(tube.getKey())
                        : onTubes.values().stream().findFirst().orElse(null);
                if (result != null) {
                    bindings.put(operation, Integer.valueOf(result.getId()));
                    bound.add(result);
                }
            });
            instances
                    .add(new Instance(bindings, tube.getValue(), triggerOf(bound, saved, null, tube.getValue()), true));
        }
        return instances;
    }

    /** Of two copies of a parameter on one tube, the one recorded last. */
    private static Result later(Result one, Result other) {
        return numericId(other.getAnalysis().getId()) > numericId(one.getAnalysis().getId())
                || numericId(other.getAnalysis().getId()) == numericId(one.getAnalysis().getId())
                        && numericId(other.getId()) > numericId(one.getId()) ? other : one;
    }

    private static long numericId(String id) {
        return StringUtils.isNumeric(id) ? Long.parseLong(id) : 0L;
    }

    /**
     * Whether the analysis is of the test the parameter reads, on the specimen it
     * reads, whatever its status.
     */
    private boolean carries(Operation operation, Analysis analysis) {
        return analysis.getTest() != null && operation.getValue() != null
                && operation.getValue().equals(analysis.getTest().getId())
                && ruleResultScope.matchesSampleType(analysis, operation.getScopedSampleTypeId());
    }

    /**
     * The tube a single value belongs on, null when there is no single such tube
     * and the value goes where it always has:
     * <ol>
     * <li>the tube of the parameter it writes into, when it writes a test it reads;
     * <li>the tube of the resulting test's type where the order already carries the
     * resulting test, so that test is filled rather than a second one added on the
     * input's tube; the input's own when several tubes carry it;
     * <li>the one tube of the resulting test's type its parameters were read on.
     * </ol>
     */
    private SampleItem singleHome(Calculation calculation, List<Result> bound, List<Analysis> orderAnalyses) {
        String resultingTest = calculation.getTestId() == null ? null : calculation.getTestId().toString();
        Map<String, SampleItem> ofResultingTest = new LinkedHashMap<>();
        Map<String, SampleItem> ofResultingType = new LinkedHashMap<>();
        for (Result result : bound) {
            SampleItem tube = tubeOf(result);
            if (tube == null) {
                continue;
            }
            if (resultingTest != null && result.getTestResult() != null && result.getTestResult().getTest() != null
                    && resultingTest.equals(result.getTestResult().getTest().getId())) {
                ofResultingTest.put(tube.getId(), tube);
            }
            if (placeable(tube, calculation)) {
                ofResultingType.put(tube.getId(), tube);
            }
        }
        if (!ofResultingTest.isEmpty()) {
            return only(ofResultingTest);
        }
        Map<String, SampleItem> ordered = new LinkedHashMap<>();
        for (Analysis analysis : orderAnalyses) {
            if (resultingTest != null && analysis.getTest() != null && resultingTest.equals(analysis.getTest().getId())
                    && isLive(analysis) && placeable(analysis.getSampleItem(), calculation)) {
                ordered.put(analysis.getSampleItem().getId(), analysis.getSampleItem());
            }
        }
        if (ordered.isEmpty()) {
            return only(ofResultingType);
        }
        if (ordered.size() > 1) {
            ordered.keySet().retainAll(ofResultingType.keySet());
        }
        return only(ordered);
    }

    private static SampleItem only(Map<String, SampleItem> tubes) {
        return tubes.size() == 1 ? tubes.values().iterator().next() : null;
    }

    /**
     * The result standing as a value's trigger: one this save recorded among those
     * it reads, else the save's own trigger for a single value, else what it reads
     * on its tube.
     */
    private static Result triggerOf(List<Result> bound, Set<String> saved, Result runTrigger, SampleItem home) {
        for (Result result : bound) {
            if (saved.contains(result.getId())) {
                return result;
            }
        }
        if (runTrigger != null) {
            return runTrigger;
        }
        for (Result result : bound) {
            SampleItem tube = tubeOf(result);
            if (tube != null && home != null && tube.getId().equals(home.getId())) {
                return result;
            }
        }
        return bound.isEmpty() ? null : bound.get(0);
    }

    /**
     * Pairs each value with the stored row that wrote it on its tube, or that read
     * that tube before writing anything; then with the row that read the same
     * results and wrote a test since cancelled or rejected, so the value the lab
     * cancelled is not added again on another tube while a repeat, which reads new
     * results, still gets its own; then the rest with a row not yet written, a
     * single value with no tube of its own taking the order's one row as before.
     * The rows left in {@code rows} afterwards match no value.
     */
    private Map<Instance, ResultCalculation> match(List<Instance> instances, List<ResultCalculation> rows) {
        Map<Instance, ResultCalculation> matched = new HashMap<>();
        for (Instance instance : instances) {
            if (instance.home == null) {
                continue;
            }
            ResultCalculation row = rows.stream().filter(candidate -> writtenOn(candidate, instance.home)).findFirst()
                    .orElseGet(() -> rows.stream()
                            .filter(candidate -> candidate.getResult() == null && readsOn(candidate, instance.home))
                            .findFirst().orElse(null));
            if (row != null) {
                matched.put(instance, row);
                rows.remove(row);
            }
        }
        for (Instance instance : instances) {
            if (matched.containsKey(instance) || instance.bindings.isEmpty()) {
                continue;
            }
            ResultCalculation row = rows.stream()
                    .filter(candidate -> !writesLive(candidate) && boundTo(candidate).equals(instance.bindings))
                    .findFirst().orElse(null);
            if (row != null) {
                matched.put(instance, row);
                rows.remove(row);
            }
        }
        for (Instance instance : instances) {
            if (matched.containsKey(instance)) {
                continue;
            }
            ResultCalculation row = null;
            if (instance.home == null && instances.size() == 1) {
                row = rows.stream().filter(candidate -> candidate.getResult() != null).findFirst()
                        .orElse(rows.isEmpty() ? null : rows.get(0));
            } else {
                row = rows.stream().filter(candidate -> candidate.getResult() == null).findFirst().orElse(null);
            }
            if (row != null) {
                matched.put(instance, row);
                rows.remove(row);
            }
        }
        return matched;
    }

    /**
     * Whether the row has written nothing yet, or wrote a test that is still live.
     */
    private boolean writesLive(ResultCalculation row) {
        Result written = storedResult(row);
        return written == null || written.getAnalysis() == null || liveNow(written.getAnalysis());
    }

    private boolean writtenOn(ResultCalculation row, SampleItem tube) {
        SampleItem written = tubeOf(storedResult(row));
        return written != null && written.getId().equals(tube.getId());
    }

    private boolean readsOn(ResultCalculation row, SampleItem tube) {
        for (Integer bound : boundTo(row).values()) {
            SampleItem read = tubeOf(resultService.get(bound.toString()));
            if (read != null && read.getId().equals(tube.getId())) {
                return true;
            }
        }
        return false;
    }

    private static Map<Integer, Integer> boundTo(ResultCalculation row) {
        return row.getOperandResultMap() == null ? new HashMap<>() : new HashMap<>(row.getOperandResultMap());
    }

    private ResultCalculation newResultCalculation(Calculation calculation, Patient patient) {
        ResultCalculation row = new ResultCalculation();
        row.setCalculation(calculation);
        row.setPatient(patient);
        Set<Test> tests = new HashSet<>();
        for (Operation operation : calculation.getOperations()) {
            if (Operation.OperationType.TEST_RESULT.equals(operation.getType())) {
                tests.add(testService.getActiveTestById(Integer.valueOf(operation.getValue())));
            }
        }
        row.setTest(tests);
        return row;
    }

    private void bind(ResultCalculation row, Map<Integer, Integer> bindings) {
        if (row.getOperandResultMap() == null) {
            row.setOperandResultMap(new HashMap<>(bindings));
        } else {
            row.getOperandResultMap().clear();
            row.getOperandResultMap().putAll(bindings);
        }
        if (row.getId() == null) {
            resultcalculationService.insert(row);
        } else {
            resultcalculationService.update(row);
        }
    }

    private static ResultSet instanceResultSet(ResultSet run, Result trigger) {
        if (trigger == null || trigger == run.result) {
            return run;
        }
        return new ResultSet(trigger, null, null, run.patient, run.sample, run.triggersToSelectedReflexesMap, false);
    }

    /**
     * Computes one value from the parameters its row reads and writes it, unless a
     * parameter is unread or unusable, the rule cannot be evaluated, or someone
     * entered a value where it would go.
     *
     * <p>
     * A row whose test has since been cancelled or rejected, or sits on a rejected
     * tube, does not write again: rewriting it put the test back on the worklist
     * the lab had taken it off. When the lab ordered the test again where the value
     * goes, the row moves to that test and fills it. A row that has written nothing
     * writes nothing where the lab took the resulting test off (see
     * {@link #takenOff}).
     */
    private Analysis evaluate(ResultCalculation resultCalculation, Calculation calculation,
            CalculationExpression expression, ResultSet resultSet, SampleItem home, boolean ofOneTube,
            String sysUserId) {
        if (!writesLive(resultCalculation)) {
            Analysis cancelled = storedResult(resultCalculation).getAnalysis();
            Analysis orderedAgain = orderedDestination(resultSet.result, calculation, home);
            if (orderedAgain == null || orderedAgain.getId() == null || !isLive(orderedAgain)
                    || orderedAgain.getId().equals(cancelled.getId())) {
                return null;
            }
            resultCalculation.setResult(null);
        } else if (storedResult(resultCalculation) == null
                && takenOff(resultSet.result, calculation, home, ofOneTube)) {
            return null;
        }
        boolean isMissingParams = hasUnboundOperand(resultCalculation);
        for (Map.Entry<Integer, Integer> entry : resultCalculation.getOperandResultMap().entrySet()) {
            if (isMissingParams || entry.getValue() == null) {
                isMissingParams = true;
                break;
            }
            Result paramResult = resultService.get(entry.getValue().toString());
            if (paramResult == null || !isUsableOperandValue(paramResult.getValue())) {
                isMissingParams = true;
                break;
            }
        }
        if (!isMissingParams && usesAgeWithoutBirthDate(calculation, resultSet.patient)) {
            isMissingParams = true;
        }
        String value = null;
        if (!isMissingParams) {
            try {
                value = expression.evaluate(operation -> {
                    if (operation.getType() == Operation.OperationType.PATIENT_ATTRIBUTE) {
                        return new CalculationExpression.Operand(
                                DateUtil.getAgeInYears(new Date(resultSet.patient.getBirthDate().getTime()),
                                        ageDate(resultCalculation, resultSet, calculation, home)));
                    }
                    return calculationOperand(operation, resultCalculation);
                });
            } catch (IllegalArgumentException e) {
                LogEvent.logError("TestCalculatedUtil", "addNewTestsToDBForCalculatedTests",
                        "Invalid Calculation Rule: " + calculation.getId() + ": " + e.getMessage());
                return null;
            }
        }
        Result entered = enteredAtDestination(resultCalculation, resultSet, calculation, home);
        if (entered != null) {
            noteKeptEntry(entered, calculation, value, sysUserId);
            return null;
        }
        return createCalculatedResult(resultCalculation, resultSet, calculation, value, home, sysUserId);
    }

    private Sample orderOf(ResultSet resultSet) {
        Result result = resultSet.result;
        if (result != null && result.getAnalysis() != null && result.getAnalysis().getSampleItem() != null
                && result.getAnalysis().getSampleItem().getSample() != null) {
            return result.getAnalysis().getSampleItem().getSample();
        }
        return resultSet.sample;
    }

    private static SampleItem tubeOf(Result result) {
        return result == null || result.getAnalysis() == null ? null : result.getAnalysis().getSampleItem();
    }

    private static String tubeKey(Result result) {
        return tubeKey(tubeOf(result));
    }

    private static String tubeKey(SampleItem tube) {
        return tube == null || tube.getId() == null ? "" : tube.getId();
    }

    /**
     * Whether a value may be written on this tube: the calculation reports on the
     * tube's type, or names no type.
     */
    private static boolean placeable(SampleItem tube, Calculation calculation) {
        return tube != null && (calculation.getSampleId() == null
                || calculation.getSampleId().toString().equals(tube.getTypeOfSampleId()));
    }

    /**
     * The tube a value is written on: its own when it may be written there,
     * otherwise the order's tube of the calculation's type, added when missing.
     */
    private SampleItem targetItem(SampleItem home, Calculation calculation, Analysis currentAnalysis,
            String systemUserId) {
        if (placeable(home, calculation)) {
            return home;
        }
        return ruleResultScope.resolveOrCreateSampleItemForTarget(
                currentAnalysis.getSampleItem() == null ? null : currentAnalysis.getSampleItem().getSample(),
                calculation.getSampleId() == null ? null : calculation.getSampleId().toString(), systemUserId);
    }

    /**
     * A calculated result that a user has just saved a value on is theirs from then
     * on: the calculation lets go of the row, so a later change to one of its
     * inputs does not write over what they entered.
     *
     * <p>
     * A result saved as rejected ("Reject result") stays with its row, so the rule
     * goes on leaving the rejected test alone; letting it go made the next
     * correction of the input write into the rejected test, or add a new one on the
     * input's tube. The analysis is read as this save stored it: the result the
     * page hands over still carries the copy loaded before the rejection.
     */
    private void releaseResultsSavedByHand(List<ResultSet> resultSetList) {
        for (ResultSet resultSet : resultSetList) {
            if (resultSet.result == null || resultSet.result.getId() == null) {
                continue;
            }
            Analysis savedOn = resultSet.result.getAnalysis() == null || resultSet.result.getAnalysis().getId() == null
                    ? null
                    : analysisService.get(resultSet.result.getAnalysis().getId());
            if (savedOn != null && !isLive(savedOn)) {
                continue;
            }
            for (ResultCalculation owner : resultcalculationService
                    .getResultCalculationsByResultId(resultSet.result.getId())) {
                owner.setResult(null);
                resultcalculationService.update(owner);
            }
        }
    }

    /**
     * The value already recorded where the calculation would write, when someone
     * entered it rather than this rule; null when the rule may write there.
     *
     * <p>
     * A value typed in is what was measured, and a rule never writes over it. A
     * rule that reads its own result, two rules that read each other's, or a rule
     * whose input was saved after its result was typed, used to replace what the
     * technician had entered without a word. The rule may write an empty place, or
     * the row it wrote itself that nobody has since saved by hand.
     */
    private Result enteredAtDestination(ResultCalculation resultCalculation, ResultSet resultSet,
            Calculation calculation, SampleItem home) {
        if (resultCalculation.getResult() != null || calculation.getTestId() == null) {
            return null;
        }
        Analysis destination = orderedDestination(resultSet.result, calculation, home);
        if (destination == null || destination.getId() == null) {
            return null;
        }
        String testId = calculation.getTestId().toString();
        String component = StringUtils.isNotBlank(calculation.getComponentId()) ? calculation.getComponentId()
                : ruleResultScope.primaryComponentId(testId);
        for (Result recorded : resultService.getResultsByAnalysis(destination)) {
            if (StringUtils.isNotBlank(recorded.getValue()) && ruleResultScope.matchesComponent(recorded, component)
                    && resultcalculationService.getResultCalculationsByResultId(recorded.getId()).isEmpty()) {
                return recorded;
            }
        }
        return null;
    }

    /**
     * The analysis of the resulting test the order already carries on the specimen
     * the calculation reports on, found without creating anything: the value's own
     * tube when it may be written there.
     */
    private Analysis orderedDestination(Result trigger, Calculation calculation, SampleItem home) {
        Analysis currentAnalysis = trigger.getAnalysis();
        if (currentAnalysis == null || calculation.getTestId() == null) {
            return null;
        }
        SampleItem targetItem = destinationTube(currentAnalysis, calculation, home);
        if (targetItem == null) {
            return null;
        }
        return orderedTargetAnalysis(currentAnalysis, testService.get(calculation.getTestId().toString()), targetItem);
    }

    /**
     * The existing tube the value goes on: its own tube when it may be written
     * there, else the order's tube of the type the calculation reports on, else the
     * trigger's tube; null when the order has no such tube yet.
     */
    private SampleItem destinationTube(Analysis currentAnalysis, Calculation calculation, SampleItem home) {
        if (placeable(home, calculation)) {
            return home;
        }
        if (calculation.getSampleId() != null) {
            return currentAnalysis.getSampleItem() == null ? null
                    : ruleResultScope.sampleItemForTarget(currentAnalysis.getSampleItem().getSample(),
                            calculation.getSampleId().toString());
        }
        return currentAnalysis.getSampleItem();
    }

    /**
     * Whether the lab took the resulting test off where the value goes, so a rule
     * writes nothing rather than filling the rejected test or adding the test back
     * as a calculated one.
     * <ul>
     * <li>The value of one tube looks at its own tube: the tube carries the test,
     * and every copy there is cancelled or rejected.
     * <li>The order's single value looks at every tube of the order it could be
     * written on that is not itself rejected: the order carries the test there, and
     * no copy is live. It used to look only at the tube it would be written on, so
     * with the test cancelled or rejected on another tube, a rule that had not
     * written yet (a second coded rule, a test cancelled before its input had a
     * value, an input rejected and typed again) added the test on the input's tube.
     * A copy on a rejected tube does not count: the lab took the specimen off, not
     * the test.
     * </ul>
     */
    private boolean takenOff(Result trigger, Calculation calculation, SampleItem home, boolean ofOneTube) {
        Analysis currentAnalysis = trigger.getAnalysis();
        if (currentAnalysis == null || calculation.getTestId() == null) {
            return false;
        }
        String test = calculation.getTestId().toString();
        List<Analysis> carried;
        if (ofOneTube) {
            SampleItem tube = destinationTube(currentAnalysis, calculation, home);
            if (tube == null || tube.getId() == null) {
                return false;
            }
            carried = analysisService.getAnalysesBySampleItem(tube);
        } else {
            Sample order = currentAnalysis.getSampleItem() == null ? null : currentAnalysis.getSampleItem().getSample();
            if (order == null || order.getId() == null) {
                return false;
            }
            carried = analysisService.getAnalysesBySampleId(order.getId()).stream()
                    .filter(analysis -> placeable(analysis.getSampleItem(), calculation)
                            && !analysis.getSampleItem().isRejected())
                    .collect(Collectors.toList());
        }
        List<Analysis> copies = carried.stream()
                .filter(analysis -> analysis.getTest() != null && test.equals(analysis.getTest().getId()))
                .collect(Collectors.toList());
        return !copies.isEmpty() && copies.stream().noneMatch(TestCalculatedUtil::isLive);
    }

    /**
     * Leaves both values where the lab can see them: when the rule would have given
     * something other than what was entered, the analysis gets an internal note
     * naming the rule and the value it calculated.
     */
    private void noteKeptEntry(Result entered, Calculation calculation, String value, String systemUserId) {
        if (value == null || entered.getAnalysis() == null || !BoundedDecimal.isBoundedDecimal(value)) {
            return;
        }
        if (BoundedDecimal.isBoundedDecimal(entered.getValue())
                && new BigDecimal(value).compareTo(new BigDecimal(entered.getValue())) == 0) {
            return;
        }
        Note note = noteService.createSavableNote(
                entered.getAnalysis(), NoteType.INTERNAL, "Calculation rule " + calculation.getName() + " gave " + value
                        + "; the entered result " + entered.getValue() + " was kept.",
                CALCULATION_SUBJECT, systemUserId);
        if (!noteService.duplicateNoteExists(note)) {
            noteService.save(note);
        }
    }

    /**
     * Whether a parameter of the calculation has no result yet. The binding is an
     * element collection, which stores no null values, so a parameter never
     * measured on the order (its test not ordered) is missing from the map once it
     * is read back rather than present as null. Asking the map for a null missed
     * it: the rule ran without that parameter, failed, and wrote an empty value
     * over a result entered by hand, released or not.
     */
    static boolean hasUnboundOperand(ResultCalculation resultCalculation) {
        Map<Integer, Integer> bound = resultCalculation.getOperandResultMap();
        for (Operation operation : resultCalculation.getCalculation().getOperations()) {
            if (Operation.OperationType.TEST_RESULT.equals(operation.getType())
                    && (bound == null || bound.get(operation.getId()) == null)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A calculation that has not written this order's result yet never replaces a
     * value already recorded there with an empty one: that value was entered by
     * hand, and a rule that cannot produce a value has nothing to put in its place.
     */
    private Analysis createCalculatedResult(ResultCalculation resultCalculation, ResultSet resultSet,
            Calculation calculation, String value, SampleItem home, String systemUserId) {
        Test test = testService.get(calculation.getTestId().toString());
        String resultType = test == null ? null
                : ruleResultScope.resultTypeForComponent(test.getId(), calculation.getComponentId(),
                        testService.getResultType(test));
        Analysis analysis = null;
        if (test != null) {
            if (hasUnboundOperand(resultCalculation) && resultCalculation.getResult() == null) {
                if (Boolean.valueOf(value)) {
                    if (StringUtils.isNotBlank(calculation.getNote())) {
                        Note note = noteService.createSavableNote(resultSet.result.getAnalysis(), NoteType.EXTERNAL,
                                calculation.getNote(), CALCULATION_SUBJECT, systemUserId);
                        if (!noteService.duplicateNoteExists(note)) {
                            noteService.save(note);
                        }
                    }
                }
                return analysis;
            }
            if (isAnswerType(resultType) && !"true".equals(value)
                    && !holdsOwnAnswer(resultCalculation, resultSet, calculation, home)) {
                return null;
            }
            TestResult testResult = getTestResultForCalculation(calculation);
            Result result = storedResult(resultCalculation);
            if (result == null) {
                result = new Result();
            }
            Result current = currentResult(resultCalculation, resultSet, calculation, home);
            String previousValue = current == null ? null : current.getValue();
            result.setTestResult(testResult);
            if (testResult.getReportingDecimalPlaces() != null) {
                result.setReportingDecimalPlaces(Integer.valueOf(testResult.getReportingDecimalPlaces()));
            }
            result.setResultType(resultType);
            result.setSysUserId(systemUserId);
            Boolean resultCalculated = false;
            if (value != null) {
                if ("D".equals(resultType)) {
                    if (Boolean.valueOf(value)) {
                        result.setValue(calculation.getResult());
                        resultCalculated = true;
                    } else {
                        result.setValue("");
                    }
                } else if ("R".equals(resultType) || "A".equals(resultType)) {
                    if (Boolean.valueOf(value)) {
                        result.setValue(calculation.getResult());
                        resultCalculated = true;
                    } else {
                        result.setValue("");
                    }
                } else if ("N".equals(resultType)) {
                    result.setValue(value);
                    resultCalculated = true;
                }
            } else {
                result.setValue("");
            }
            analysis = createCalculatedAnalysis(resultCalculation.getResult() == null ? null : result.getAnalysis(),
                    test, resultSet.result, value, calculation.getName(), systemUserId, resultCalculated,
                    calculation.getNote(), calculation, home,
                    replacesValue(resultCalculation, previousValue, result.getValue()),
                    StringUtils.isBlank(previousValue) && StringUtils.isNotBlank(result.getValue()),
                    calculation.getComponentId());
            if (analysis == null) {
                return null;
            }
            if (resultCalculation.getResult() == null) {
                Result recorded = recordedResultFor(analysis, testResult);
                if (recorded != null && StringUtils.isBlank(result.getValue())
                        && StringUtils.isNotBlank(recorded.getValue())) {
                    return null;
                }
                if (recorded != null) {
                    recorded.setTestResult(result.getTestResult());
                    recorded.setReportingDecimalPlaces(result.getReportingDecimalPlaces());
                    recorded.setResultType(result.getResultType());
                    recorded.setSysUserId(systemUserId);
                    recorded.setValue(result.getValue());
                    result = recorded;
                }
            }
            result.setAnalysis(analysis);
            applyReferenceRange(result, analysis, test, resultCalculation);
            if (result.getId() == null) {
                resultService.insert(result);
            } else {
                resultService.update(result);
            }
            resultCalculation.setResult(result);
            resultcalculationService.update(resultCalculation);
            if (resultCalculated) {
                calculatedResults.add(result);
            }
        }
        return analysis;
    }

    // Another rule may have written the same row earlier in this save; the audit
    // trail detaches the copy it updated, so read the row as it now stands.
    private Result storedResult(ResultCalculation resultCalculation) {
        return resultCalculation.getResult() == null ? null : resultService.get(resultCalculation.getResult().getId());
    }

    private static boolean isAnswerType(String resultType) {
        return "D".equals(resultType) || "R".equals(resultType) || "A".equals(resultType);
    }

    // Rules share a coded result; one whose condition fails clears only its own
    // answer.
    private boolean holdsOwnAnswer(ResultCalculation resultCalculation, ResultSet resultSet, Calculation calculation,
            SampleItem home) {
        Result current = currentResult(resultCalculation, resultSet, calculation, home);
        return current != null && StringUtils.isNotBlank(current.getValue())
                && current.getValue().equals(calculation.getResult());
    }

    /**
     * The result this calculation is about to write over, on its tube, if there is
     * one.
     */
    private Result currentResult(ResultCalculation resultCalculation, ResultSet resultSet, Calculation calculation,
            SampleItem home) {
        Result current = storedResult(resultCalculation);
        if (current == null) {
            Analysis destination = orderedDestination(resultSet.result, calculation, home);
            current = destination == null || destination.getId() == null ? null
                    : recordedResultFor(destination, getTestResultForCalculation(calculation));
        }
        return current;
    }

    /**
     * Whether this save replaces a recorded value with a different one. A rule that
     * has no result of its own yet never clears a recorded value.
     */
    private static boolean replacesValue(ResultCalculation resultCalculation, String previous, String value) {
        if (StringUtils.isBlank(previous)) {
            return false;
        }
        if (StringUtils.isBlank(value)) {
            return resultCalculation.getResult() != null;
        }
        if (BoundedDecimal.isBoundedDecimal(previous) && BoundedDecimal.isBoundedDecimal(value)) {
            return new BigDecimal(previous).compareTo(new BigDecimal(value)) != 0;
        }
        return !previous.equals(value);
    }

    private void createInternalNote(Analysis newAnalysis, Analysis currentAnalysis, String calculatioName,
            String systemUserId, String externalNote) {
        List<Note> notes = new ArrayList<>();
        Note note = noteService.createSavableNote(newAnalysis, NoteType.INTERNAL,
                "Result Successfully Calculated From Calculation Rule :" + calculatioName, CALCULATION_SUBJECT,
                systemUserId);
        if (!noteService.duplicateNoteExists(note)) {
            notes.add(note);
        }

        Note note2 = noteService.createSavableNote(newAnalysis, NoteType.INTERNAL,
                "Calculation Parameters include Result of Test "
                        + currentAnalysis.getTest().getLocalizedReportingName().getLocalizedValue(),
                CALCULATION_SUBJECT, systemUserId);
        if (!noteService.duplicateNoteExists(note2)) {
            notes.add(note2);
        }

        if (StringUtils.isNotBlank(externalNote)) {
            Note note3 = noteService.createSavableNote(newAnalysis, NoteType.EXTERNAL, externalNote,
                    CALCULATION_SUBJECT, systemUserId);
            if (!noteService.duplicateNoteExists(note3)) {
                notes.add(note3);
            }
        }

        noteService.saveAll(notes);
    }

    private void createMissingValueInternalNote(Analysis newAnalysis, Analysis currentAnalysis, String calculatioName,
            String systemUserId) {
        List<Note> notes = new ArrayList<>();
        Note note = noteService.createSavableNote(newAnalysis, NoteType.INTERNAL,
                "Result Missing Calculation Parameters From Calculation Rule : " + calculatioName, CALCULATION_SUBJECT,
                systemUserId);
        if (!noteService.duplicateNoteExists(note)) {
            notes.add(note);
        }
        Note note2 = noteService.createSavableNote(newAnalysis, NoteType.INTERNAL,
                "Calculation Parameters include Result of Test : "
                        + currentAnalysis.getTest().getLocalizedReportingName().getLocalizedValue(),
                CALCULATION_SUBJECT, systemUserId);
        if (!noteService.duplicateNoteExists(note2)) {
            notes.add(note2);
        }
        noteService.saveAll(notes);
    }

    /**
     * The test_result row the calculated value is written through, and with it the
     * component the value lands on. Without a destination component this took
     * whichever row sorted last, so on a multi-component test the value went
     * wherever that fell rather than where the lab configured it.
     */
    private TestResult getTestResultForCalculation(Calculation calculation) {
        Test test = testService.get(calculation.getTestId().toString());
        String destinationComponentId = calculation.getComponentId() == null
                ? ruleResultScope.primaryComponentId(test.getId())
                : calculation.getComponentId();
        String resultType = ruleResultScope.resultTypeForComponent(test.getId(), destinationComponentId,
                testService.getResultType(test));
        if ("D".equals(resultType)) {
            return testResultService.getTestResultsByTestAndDictonaryResult(test.getId(), calculation.getResult(),
                    destinationComponentId);
        } else {
            List<TestResult> testResultList = testResultService.getActiveTestResultsByTest(test.getId());
            if (destinationComponentId != null) {
                for (TestResult testResult : testResultList) {
                    if (destinationComponentId.equals(testResult.getComponentId())) {
                        return testResult;
                    }
                }
            }
            // No row carries the component - a test configured before
            // components, whose rows all belong to the primary.
            if (!testResultList.isEmpty()) {
                return testResultList.get(testResultList.size() - 1);
            }
        }

        return null;
    }

    /**
     * Whether the recorded result is one this calculation actually reads.
     *
     * <p>
     * A calculation runs because one of its parameters was measured, and a
     * parameter is a test AND a specimen AND a component. Asking only which test
     * the calculation mentions is what let a COVID-19 PCR result recorded on Dry
     * Tube re-run a calculation whose operand names the numeric Ct Value on
     * Respiratory Swab: same test, different measurement entirely. The operands
     * already know what they read, so the same question is asked of them here as
     * when they are bound.
     */
    /**
     * Whether this calculation should run because of the recorded result: it is
     * switched on, and the result is one of its parameters.
     */
    static boolean runsFor(RuleResultScope scope, Calculation calculation, Result result) {
        return isActive(calculation) && isTriggeredBy(scope, calculation, result);
    }

    /**
     * Whether the calculation is switched on right now.
     *
     * <p>
     * Deactivating a calculation flips this flag and leaves everything else in
     * place, including the result_calculation rows that bind a patient's results to
     * its parameters. Those rows are what the recomputation pass reads, and it read
     * them without asking, so a deactivated rule went on producing results from
     * every later result of a test it mentions - the switch turned nothing off for
     * any patient it had already run for.
     *
     * <p>
     * Read at execution rather than trusted from the row's existence: the flag is
     * the lab's current instruction, and it can change between the row being
     * written and the next result arriving.
     */
    static boolean isActive(Calculation calculation) {
        return calculation != null && Boolean.TRUE.equals(calculation.getActive());
    }

    static boolean isTriggeredBy(RuleResultScope scope, Calculation calculation, Result result) {
        if (calculation == null) {
            return false;
        }
        for (Operation oper : calculation.getOperations()) {
            if (operandReads(scope, oper, result)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether this operand reads the given result: the operand names a test, a
     * specimen and a component, and all three have to be the result's. Matching on
     * the test alone is what let a calculation configured for Ct Value pick up the
     * coded PCR Result recorded beside it.
     */
    static boolean operandReads(RuleResultScope scope, Operation operation, Result result) {
        if (operation == null || !Operation.OperationType.TEST_RESULT.equals(operation.getType())) {
            return false;
        }
        return scope.matchesTrigger(result, operation.getValue(), operation.getComponentId(),
                operation.getScopedSampleTypeId());
    }

    private boolean operandReads(Operation operation, Result result) {
        return operandReads(ruleResultScope, operation, result);
    }

    /**
     * Whether a stored result can stand for a parameter: a number, or the id of the
     * answer a coded result recorded.
     */
    static boolean isUsableOperandValue(String value) {
        return BoundedDecimal.isBoundedDecimal(value);
    }

    /**
     * A calculation reading the patient's age cannot run for a patient with no
     * birth date; it is skipped like one with a missing operand.
     */
    static boolean usesAgeWithoutBirthDate(Calculation calculation, Patient patient) {
        if (patient != null && patient.getBirthDate() != null) {
            return false;
        }
        return calculation.getOperations().stream()
                .anyMatch(oper -> oper.getType() == Operation.OperationType.PATIENT_ATTRIBUTE
                        && Operation.PatientAttribute.AGE.toString().equals(oper.getValue()));
    }

    /**
     * The date a calculation takes the patient's age on, read from the specimen its
     * result is reported on. That is not always the specimen of the result that
     * made the rule run, and the two can be collected on different days.
     */
    private Date ageDate(ResultCalculation resultCalculation, ResultSet resultSet, Calculation calculation,
            SampleItem home) {
        Analysis trigger = resultSet.result.getAnalysis();
        SampleItem triggerItem = trigger == null ? null : trigger.getSampleItem();
        Result stored = storedResult(resultCalculation);
        Analysis written = stored == null ? null : stored.getAnalysis();
        // The same choice createCalculatedAnalysis makes: an analysis that was ordered
        // stays on its own specimen, a generated one is placed again on every run.
        if (written != null && (written.getParentAnalysis() == null
                || trigger != null && written.getId().equals(trigger.getId()))) {
            return ageDate(written.getSampleItem(), resultSet.sample);
        }
        if (placeable(home, calculation)) {
            return ageDate(home, resultSet.sample);
        }
        if (calculation.getSampleId() == null || triggerItem == null) {
            return ageDate(triggerItem, resultSet.sample);
        }
        // Not on the order yet: the specimen that gets added takes the order's date.
        return ageDate(
                ruleResultScope.sampleItemForTarget(triggerItem.getSample(), calculation.getSampleId().toString()),
                triggerItem.getSample());
    }

    /**
     * When the specimen was collected, or when the order was received if no
     * collection date is recorded, so entering or recalculating a result later does
     * not change the age.
     *
     * @param orderSample used when there is no sample item, as for a vector pool
     */
    static Date ageDate(SampleItem item, Sample orderSample) {
        if (item != null && item.getCollectionDate() != null) {
            return item.getCollectionDate();
        }
        Sample sample = item == null || item.getSample() == null ? orderSample : item.getSample();
        if (sample != null && sample.getCollectionDate() != null) {
            return sample.getCollectionDate();
        }
        if (sample != null && sample.getReceivedTimestamp() != null) {
            return sample.getReceivedTimestamp();
        }
        return new Date();
    }

    private CalculationExpression.Operand calculationOperand(Operation operation, ResultCalculation calculation) {
        Integer resultId = calculation.getOperandResultMap().get(operation.getId());
        Result result = resultId == null ? null : resultService.get(resultId.toString());
        String resultType = result == null ? null
                : ruleResultScope.resultTypeForComponent(result.getTestResult().getTest().getId(),
                        ruleResultScope.componentIdOf(result),
                        testService.getResultType(result.getTestResult().getTest()));
        if ("D".equals(resultType)) {
            return CalculationExpression.Operand.answer(CalculationExpression.number(result.getValue()));
        }
        if (!"N".equals(resultType)) {
            throw new IllegalArgumentException("A numeric or coded calculation operand is missing");
        }
        return new CalculationExpression.Operand(CalculationExpression.number(result.getValue()), result.getMinNormal(),
                result.getMaxNormal());
    }

    /**
     * Whether a patient's calculation belongs to the order the result was recorded
     * on. Calculation state is stored per patient, so without this a second order
     * for the same patient re-ran the first order's calculation: the new order's
     * value was written into the earlier, possibly validated, result and the new
     * order got none. An order is identified through the calculation's own result,
     * or the first operand result it has bound; when neither resolves to a sample
     * the calculation is treated as belonging to the order.
     */
    private boolean sameOrder(ResultCalculation resultCalculation, Result result) {
        String resultSample = sampleIdOf(result);
        if (resultSample == null) {
            return true;
        }
        String calculationSample = resultCalculation.getResult() == null ? null
                : sampleIdOf(resultCalculation.getResult());
        if (calculationSample == null && resultCalculation.getOperandResultMap() != null) {
            for (Integer operandResultId : resultCalculation.getOperandResultMap().values()) {
                if (operandResultId != null) {
                    calculationSample = sampleIdOf(resultService.get(operandResultId.toString()));
                    if (calculationSample != null) {
                        break;
                    }
                }
            }
        }
        return calculationSample == null || calculationSample.equals(resultSample);
    }

    private String sampleIdOf(Result result) {
        if (result == null || result.getAnalysis() == null || result.getAnalysis().getSampleItem() == null
                || result.getAnalysis().getSampleItem().getSample() == null) {
            return null;
        }
        return result.getAnalysis().getSampleItem().getSample().getId();
    }

    /**
     * The result row of the destination component already recorded on the target
     * analysis, so a calculated value lands on the component the order carries
     * rather than beside it as a second row.
     */
    private Result recordedResultFor(Analysis analysis, TestResult destination) {
        if (analysis.getId() == null || destination == null) {
            return null;
        }
        for (Result recorded : resultService.getResultsByAnalysis(analysis)) {
            TestResult recordedTestResult = recorded.getTestResult();
            if (recordedTestResult == null) {
                continue;
            }
            boolean sameComponent = destination.getComponentId() == null ? recordedTestResult.getComponentId() == null
                    : destination.getComponentId().equals(recordedTestResult.getComponentId());
            if (sameComponent) {
                return recorded;
            }
        }
        return null;
    }

    /**
     * The reference range stored with a calculated result is the one Results Entry
     * shows for it: the destination component's range for this patient on the
     * analysis's specimen. Looking the range up by test alone handed a component
     * the first matching range of the test, often another component's.
     */
    private void applyReferenceRange(Result result, Analysis analysis, Test test, ResultCalculation resultCalculation) {
        ResultLimit resultLimit = analysis.getSampleItem() == null
                ? resultLimitService.getResultLimitForTestAndPatient(test.getId(), resultCalculation.getPatient())
                : resultLimitService.getResultLimitForResult(analysis, result, resultCalculation.getPatient());
        if (resultLimit != null) {
            result.setMaxNormal(resultLimit.getHighNormal());
            result.setMinNormal(resultLimit.getLowNormal());
        }
    }

    /**
     * The analysis the order already holds for the calculation's resulting test on
     * the target specimen, never one cancelled or rejected (a rejected one was
     * filled again). A calculation that writes another component of the test it
     * reads writes into that same analysis, and a calculation whose resulting test
     * was ordered fills that order; creating a second analysis instead left the
     * ordered one empty forever and printed the test twice on the report.
     */
    private Analysis orderedTargetAnalysis(Analysis currentAnalysis, Test test, SampleItem targetItem) {
        SampleItem item = targetItem != null ? targetItem : currentAnalysis.getSampleItem();
        if (item == null || test == null) {
            return null;
        }
        if (currentAnalysis.getTest() != null && test.getId().equals(currentAnalysis.getTest().getId())
                && currentAnalysis.getSampleItem() != null
                && item.getId().equals(currentAnalysis.getSampleItem().getId())) {
            return currentAnalysis;
        }
        if (item.getId() == null) {
            return null;
        }
        for (Analysis ordered : analysisService.getAnalysesBySampleItem(item)) {
            if (ordered.getTest() != null && test.getId().equals(ordered.getTest().getId()) && isLive(ordered)) {
                return ordered;
            }
        }
        return null;
    }

    /**
     * Fill an analysis the order already carries with a calculated value. Only what
     * the calculation changes is touched: the analysis moves out of NotStarted once
     * a value is calculated, and is flagged as calculated; it keeps its own test,
     * specimen, revision and lineage.
     *
     * <p>
     * A released analysis whose value changes goes back for validation, because
     * nobody has checked the new value. That includes a value written where the
     * released result was empty. An analysis whose value is cleared goes back to
     * NotStarted only when no other part of it holds a result. If a patient report
     * already showed an old value it is also marked as corrected, like a change
     * made by hand. The analysis being saved keeps the status that save gave it.
     */
    private Analysis fillOrderedAnalysis(Analysis ordered, Analysis currentAnalysis, String calculationName,
            String systemUserId, Boolean resultCalculated, String externalNote, boolean valueReplaced,
            boolean valueFilled, String componentId) {
        Analysis target = analysisService.get(ordered.getId());
        IStatusService statusService = SpringContext.getBean(IStatusService.class);
        if (resultCalculated && statusService.getStatusID(AnalysisStatus.NotStarted).equals(target.getStatusId())) {
            target.setStatusId(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance));
        } else if ((valueReplaced || valueFilled) && !target.getId().equals(currentAnalysis.getId())
                && statusService.getStatusID(AnalysisStatus.Finalized).equals(target.getStatusId())) {
            target.setStatusId(
                    statusService.getStatusID(resultCalculated || anotherPartHoldsAResult(target, componentId)
                            ? AnalysisStatus.TechnicalAcceptance
                            : AnalysisStatus.NotStarted));
            if (valueReplaced && analysisService.releasedResultHasBeenReported(target)) {
                target.setCorrectedSincePatientReport(true);
                Note corrected = noteService.createSavableNote(target, NoteType.EXTERNAL,
                        MessageUtil.getMessage("note.corrected.result"), CORRECTED_RESULT_SUBJECT, systemUserId);
                if (!noteService.duplicateNoteExists(corrected)) {
                    noteService.save(corrected);
                }
            }
        }
        if (target.getStartedDate() == null) {
            target.setStartedDate(DateUtil.getNowAsTimestamp());
        }
        if (resultCalculated) {
            target.setEnteredDate(DateUtil.getNowAsTimestamp());
        }
        target.setResultCalculated(resultCalculated);
        target.setSysUserId(systemUserId);
        try {
            analysisService.update(target);
        } catch (Exception e) {
            return null;
        }
        if (resultCalculated) {
            createInternalNote(target, currentAnalysis, calculationName, systemUserId, externalNote);
        } else {
            createMissingValueInternalNote(target, currentAnalysis, calculationName, systemUserId);
        }
        return target;
    }

    /** Whether a part other than the one being written holds a result. */
    private boolean anotherPartHoldsAResult(Analysis analysis, String componentId) {
        String writtenPart = StringUtils.isBlank(componentId)
                ? ruleResultScope.primaryComponentId(analysis.getTest().getId())
                : componentId;
        return resultService.getResultsByAnalysis(analysis).stream()
                .anyMatch(stored -> stored.getParentResult() == null && StringUtils.isNotBlank(stored.getValue())
                        && !Objects.equals(writtenPart, ruleResultScope.componentIdOf(stored)));
    }

    private Analysis createCalculatedAnalysis(Analysis existingAnalysis, Test test, Result result, String value,
            String calculationName, String systemUserId, Boolean resultCalculated, String externalNote,
            Calculation calculation, SampleItem home, boolean valueReplaced, boolean valueFilled, String componentId) {
        Analysis currentAnalysis = result.getAnalysis();
        if (existingAnalysis != null && (existingAnalysis.getParentAnalysis() == null
                || existingAnalysis.getId().equals(currentAnalysis.getId()))) {
            return fillOrderedAnalysis(existingAnalysis, currentAnalysis, calculationName, systemUserId,
                    resultCalculated, externalNote, valueReplaced, valueFilled, componentId);
        }
        if (existingAnalysis == null) {
            SampleItem targetItem = targetItem(home, calculation, currentAnalysis, systemUserId);
            Analysis ordered = orderedTargetAnalysis(currentAnalysis, test, targetItem);
            if (ordered != null) {
                return fillOrderedAnalysis(ordered, currentAnalysis, calculationName, systemUserId, resultCalculated,
                        externalNote, valueReplaced, valueFilled, componentId);
            }
        }
        Analysis generatedAnalysis = null;
        if (existingAnalysis != null) {
            generatedAnalysis = analysisService.get(existingAnalysis.getId());
        } else {
            generatedAnalysis = new Analysis();
        }
        generatedAnalysis.setTest(test);
        generatedAnalysis.setIsReportable(currentAnalysis.getIsReportable());
        generatedAnalysis.setAnalysisType(currentAnalysis.getAnalysisType());
        generatedAnalysis.setRevision(currentAnalysis.getRevision());
        generatedAnalysis.setStartedDate(DateUtil.getNowAsTimestamp());
        if (resultCalculated) {
            generatedAnalysis.setStatusId(
                    SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance));
            generatedAnalysis.setEnteredDate(DateUtil.getNowAsTimestamp());
        } else {
            generatedAnalysis
                    .setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted));
        }
        generatedAnalysis.setParentAnalysis(currentAnalysis);
        generatedAnalysis.setParentResult(result);
        // The calculation names the specimen its result belongs on; the
        // triggering result's specimen only decided that it should run. The
        // order is given that specimen when it does not already hold one, so a
        // calculation configured to report on DBS reports on DBS rather than on
        // whatever happened to feed it.
        SampleItem targetItem = targetItem(home, calculation, currentAnalysis, systemUserId);
        if (targetItem != null) {
            generatedAnalysis.setSampleItem(targetItem);
            generatedAnalysis.setSampleTypeName(
                    targetItem.getTypeOfSample() == null ? null : targetItem.getTypeOfSample().getLocalizedName());
        } else {
            generatedAnalysis.setSampleItem(currentAnalysis.getSampleItem());
            generatedAnalysis.setSampleTypeName(currentAnalysis.getSampleTypeName());
        }
        generatedAnalysis.setTestSection(currentAnalysis.getTestSection());
        generatedAnalysis.setSysUserId(systemUserId);
        generatedAnalysis.setResultCalculated(resultCalculated);
        if (existingAnalysis != null) {
            try {
                analysisService.update(generatedAnalysis);
            } catch (Exception e) {
                return null;
            }

        } else {
            try {
                analysisService.insert(generatedAnalysis);
            } catch (Exception e) {
                return null;
            }
        }
        if (resultCalculated) {
            createInternalNote(generatedAnalysis, currentAnalysis, calculationName, systemUserId, externalNote);
        } else {
            createMissingValueInternalNote(generatedAnalysis, currentAnalysis, calculationName, systemUserId);
        }
        return generatedAnalysis;
    }
}
