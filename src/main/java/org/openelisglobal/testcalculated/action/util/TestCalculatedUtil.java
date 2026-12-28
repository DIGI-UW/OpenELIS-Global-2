package org.openelisglobal.testcalculated.action.util;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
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
        for (ResultSet resultSet : resultSetList) {
            if (resultSet.result == null) {
                continue;
            }
            if (resultSet.result.getTestResult() == null) {
                continue;
            }
            for (Calculation calculation : calculations) {
                if (!isActive(calculation)) {
                    continue;
                }
                List<ResultCalculation> resultCalculations = resultcalculationService
                        .getResultCalculationByPatientAndCalculation(resultSet.patient, calculation).stream()
                        .filter(calc -> sameOrder(calc, resultSet.result)).collect(Collectors.toList());

                if (resultCalculations.isEmpty()) {
                    Boolean createResultCalculation = false;
                    for (Operation oper : calculation.getOperations()) {
                        if (operandReads(oper, resultSet.result)) {
                            createResultCalculation = true;
                            break;
                        }
                    }
                    if (createResultCalculation) {
                        ResultCalculation calc = new ResultCalculation();
                        calc.setCalculation(calculation);
                        calc.setPatient(resultSet.patient);
                        Set<Test> tests = new HashSet<>();
                        calculation.getOperations().forEach(oper -> {
                            if (oper.getType().equals(Operation.OperationType.TEST_RESULT)) {
                                Test test = testService.getActiveTestById(Integer.valueOf(oper.getValue()));
                                tests.add(test);
                            }
                        });
                        calc.setTest(tests);
                        Map<Integer, Integer> map = new HashMap<>();
                        // One slot per operand, not per test: two components of
                        // the same test are two operands and two measurements.
                        calculation.getOperations().forEach(oper -> {
                            if (oper.getType().equals(Operation.OperationType.TEST_RESULT)) {
                                map.put(oper.getId(), null);
                            }
                        });
                        for (Operation oper : calculation.getOperations()) {
                            if (operandReads(oper, resultSet.result) && resultSet.result.getId() != null) {
                                map.put(oper.getId(), Integer.valueOf(resultSet.result.getId()));
                            }
                        }
                        calc.setOperandResultMap(map);
                        resultcalculationService.insert(calc);
                    }

                } else {
                    for (ResultCalculation resultCalculation : resultCalculations) {
                        if (resultSet.result.getId() != null) {
                            for (Operation oper : resultCalculation.getCalculation().getOperations()) {
                                if (operandReads(oper, resultSet.result)) {
                                    resultCalculation.getOperandResultMap().put(oper.getId(),
                                            Integer.valueOf(resultSet.result.getId()));
                                }
                            }
                        }

                        resultcalculationService.update(resultCalculation);
                    }
                }
            }
        }

        for (ResultSet resultSet : resultSetList) {
            if (resultSet.result == null) {
                continue;
            }
            List<ResultCalculation> resultCalculations = new ArrayList<>();
            if (resultSet.result.getTestResult() == null) {
                continue;
            } else {
                resultCalculations = resultcalculationService
                        .getResultCalculationByPatientAndTest(resultSet.patient,
                                resultSet.result.getTestResult().getTest())
                        .stream().filter(calc -> expressions.containsKey(calc.getCalculation().getId()))
                        .filter(calc -> runsFor(ruleResultScope, calc.getCalculation(), resultSet.result))
                        .filter(calc -> sameOrder(calc, resultSet.result)).collect(Collectors.toList());
            }

            if (!resultCalculations.isEmpty()) {
                for (ResultCalculation resultCalculation : resultCalculations) {
                    Boolean isMissingParams = hasUnboundOperand(resultCalculation);
                    for (Map.Entry<Integer, Integer> entry : resultCalculation.getOperandResultMap().entrySet()) {
                        if (isMissingParams || entry.getValue() == null) {
                            isMissingParams = true;
                            break;
                        }
                        // a parameter whose result was blanked (e.g. rejected,
                        // OGC-1023) is as missing as one never entered — its empty
                        // value would otherwise reach the math expression and blow
                        // up the whole save with a NumberFormatException
                        Result paramResult = resultService.get(entry.getValue().toString());
                        if (paramResult == null || !isUsableOperandValue(paramResult.getValue())) {
                            isMissingParams = true;
                            break;
                        }
                    }
                    Calculation calculation = resultCalculation.getCalculation();
                    if (!isMissingParams && usesAgeWithoutBirthDate(calculation, resultSet.patient)) {
                        isMissingParams = true;
                    }
                    String value = null;
                    if (!isMissingParams) {
                        try {
                            value = expressions.get(calculation.getId()).evaluate(operation -> {
                                if (operation.getType() == Operation.OperationType.PATIENT_ATTRIBUTE) {
                                    return new CalculationExpression.Operand(
                                            DateUtil.getAgeInYears(new Date(resultSet.patient.getBirthDate().getTime()),
                                                    ageDate(resultCalculation, resultSet, calculation)));
                                }
                                return calculationOperand(operation, resultCalculation);
                            });
                        } catch (IllegalArgumentException e) {
                            // A rejected rule must not clear or overwrite a recorded clinical result.
                            LogEvent.logError("TestCalculatedUtil", "addNewTestsToDBForCalculatedTests",
                                    "Invalid Calculation Rule: " + calculation.getId() + ": " + e.getMessage());
                            continue;
                        }
                    }
                    Result entered = enteredAtDestination(resultCalculation, resultSet, calculation);
                    if (entered != null) {
                        noteKeptEntry(entered, calculation, value, sysUserId);
                        continue;
                    }
                    Analysis analysis = createCalculatedResult(resultCalculation, resultSet, calculation, value,
                            sysUserId);
                    if (analysis != null) {
                        analyses.add(analysis);
                    }
                }
            }
        }
        return analyses;
    }

    /**
     * A calculated result that a user has just saved a value on is theirs from then
     * on: the calculation lets go of the row, so a later change to one of its
     * inputs does not write over what they entered.
     */
    private void releaseResultsSavedByHand(List<ResultSet> resultSetList) {
        for (ResultSet resultSet : resultSetList) {
            if (resultSet.result == null || resultSet.result.getId() == null) {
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
            Calculation calculation) {
        if (resultCalculation.getResult() != null || calculation.getTestId() == null) {
            return null;
        }
        Analysis destination = orderedDestination(resultSet.result, calculation);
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
     * the calculation reports on, found without creating anything.
     */
    private Analysis orderedDestination(Result trigger, Calculation calculation) {
        Analysis currentAnalysis = trigger.getAnalysis();
        if (currentAnalysis == null || calculation.getTestId() == null) {
            return null;
        }
        Test test = testService.get(calculation.getTestId().toString());
        SampleItem targetItem = null;
        if (calculation.getSampleId() != null) {
            targetItem = currentAnalysis.getSampleItem() == null ? null
                    : ruleResultScope.sampleItemForTarget(currentAnalysis.getSampleItem().getSample(),
                            calculation.getSampleId().toString());
            if (targetItem == null) {
                return null;
            }
        }
        return orderedTargetAnalysis(currentAnalysis, test, targetItem);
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
            Calculation calculation, String value, String systemUserId) {
        Test test = testService.get(calculation.getTestId().toString());
        String resultType = test == null ? null
                : ruleResultScope.resultTypeForComponent(test.getId(), calculation.getComponentId(),
                        testService.getResultType(test));
        Analysis analysis = null;
        if (test != null) {
            if (hasUnboundOperand(resultCalculation)) {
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
                    && !holdsOwnAnswer(resultCalculation, resultSet, calculation)) {
                return null;
            }
            TestResult testResult = getTestResultForCalculation(calculation);
            Result result = storedResult(resultCalculation);
            if (result == null) {
                result = new Result();
            }
            Result current = currentResult(resultCalculation, resultSet, calculation);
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
                    calculation.getNote(),
                    calculation.getSampleId() == null ? null : calculation.getSampleId().toString(),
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
    private boolean holdsOwnAnswer(ResultCalculation resultCalculation, ResultSet resultSet, Calculation calculation) {
        Result current = currentResult(resultCalculation, resultSet, calculation);
        return current != null && StringUtils.isNotBlank(current.getValue())
                && current.getValue().equals(calculation.getResult());
    }

    /** The result this calculation is about to write over, if there is one. */
    private Result currentResult(ResultCalculation resultCalculation, ResultSet resultSet, Calculation calculation) {
        Result current = storedResult(resultCalculation);
        if (current == null) {
            Analysis destination = orderedDestination(resultSet.result, calculation);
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
    private Date ageDate(ResultCalculation resultCalculation, ResultSet resultSet, Calculation calculation) {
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
     * the target specimen. A calculation that writes another component of the test
     * it reads writes into that same analysis, and a calculation whose resulting
     * test was ordered fills that order; creating a second analysis instead left
     * the ordered one empty forever and printed the test twice on the report.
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
        String canceled = SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled);
        for (Analysis ordered : analysisService.getAnalysesBySampleItem(item)) {
            if (ordered.getTest() != null && test.getId().equals(ordered.getTest().getId())
                    && !canceled.equals(ordered.getStatusId())) {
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
            String targetSampleTypeId, boolean valueReplaced, boolean valueFilled, String componentId) {
        Analysis currentAnalysis = result.getAnalysis();
        if (existingAnalysis != null && (existingAnalysis.getParentAnalysis() == null
                || existingAnalysis.getId().equals(currentAnalysis.getId()))) {
            return fillOrderedAnalysis(existingAnalysis, currentAnalysis, calculationName, systemUserId,
                    resultCalculated, externalNote, valueReplaced, valueFilled, componentId);
        }
        if (existingAnalysis == null) {
            SampleItem targetItem = ruleResultScope.resolveOrCreateSampleItemForTarget(
                    currentAnalysis.getSampleItem() == null ? null : currentAnalysis.getSampleItem().getSample(),
                    targetSampleTypeId, systemUserId);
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
        SampleItem targetItem = ruleResultScope.resolveOrCreateSampleItemForTarget(
                currentAnalysis.getSampleItem() == null ? null : currentAnalysis.getSampleItem().getSample(),
                targetSampleTypeId, systemUserId);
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
