package org.openelisglobal.testcalculated.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testcalculated.dao.TestCalculationDAO;
import org.openelisglobal.testcalculated.valueholder.Calculation;
import org.openelisglobal.testcalculated.valueholder.Operation;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TestCalculationServiceImpl extends AuditableBaseObjectServiceImpl<Calculation, Integer>
        implements TestCalculationService {

    public static final String INVALID_LOGIC = "error.invalid.calculation.logic";
    public static final String DUPLICATE_NAME = "calculation.error.duplicateName";
    public static final String DUPLICATE_NAME_INACTIVE = "calculation.error.duplicateNameInactive";
    public static final String SELF_REFERENCE = "calculation.error.selfReference";
    public static final String DUPLICATE_DESTINATION = "calculation.error.duplicateDestination";
    public static final String CYCLE = "calculation.error.cycle";
    public static final String FINAL_RESULT_REQUIRED = "calculation.error.finalResultRequired";
    public static final String FINAL_SAMPLE_TYPE_REQUIRED = "calculation.error.finalSampleTypeRequired";
    public static final String TEST_NOT_ON_SAMPLE_TYPE = "reflex.error.testNotOnSampleType";
    public static final String REPEATED_OPERATION = "calculation.error.repeatedOperation";

    @Autowired
    TestCalculationDAO testCalculationDAOdao;

    @Autowired
    private RuleResultScope ruleResultScope;

    @Autowired
    private TestService testService;

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    public TestCalculationServiceImpl() {
        super(Calculation.class);
    }

    @Override
    protected TestCalculationDAO getBaseObjectDAO() {
        return testCalculationDAOdao;
    }

    /**
     * Updates a rule and deletes the operations the update took off it (OGC-1821):
     * they were kept as rows of no rule that nothing reads.
     */
    @Override
    @Transactional
    public Calculation update(Calculation calculation) {
        List<Integer> held = testCalculationDAOdao.getOperationIds(calculation.getId());
        Calculation updated = super.update(calculation);
        testCalculationDAOdao.deleteOperationsOfNoRule(held);
        return updated;
    }

    @Override
    @Transactional
    public void deleteOperationsOfNoRule(Collection<Integer> operationIds) {
        testCalculationDAOdao.deleteOperationsOfNoRule(operationIds);
    }

    @Override
    @Transactional(readOnly = true)
    public void validateRule(Calculation calculation, boolean willBeActive) {
        requireEachOperationOnce(calculation);
        try {
            CalculationExpression.compile(calculation.getOperations(), this::readsCodedResult);
        } catch (IllegalArgumentException e) {
            throw new CalculationRuleViolation(INVALID_LOGIC, Map.of());
        }
        List<Calculation> others = getAll().stream().filter(other -> !sameRule(other, calculation))
                .collect(Collectors.toList());
        String name = StringUtils.trimToEmpty(calculation.getName());
        for (Calculation other : others) {
            if (!name.isEmpty() && name.equals(StringUtils.trim(other.getName()))) {
                throw new CalculationRuleViolation(
                        Boolean.TRUE.equals(other.getActive()) ? DUPLICATE_NAME : DUPLICATE_NAME_INACTIVE,
                        Map.of("name", name));
            }
        }
        if (calculation.getTestId() == null) {
            throw new CalculationRuleViolation(FINAL_RESULT_REQUIRED, Map.of());
        }
        if (calculation.getSampleId() == null) {
            throw new CalculationRuleViolation(FINAL_SAMPLE_TYPE_REQUIRED, Map.of());
        }
        requireTestOnSampleType(String.valueOf(calculation.getTestId()), calculation.getSampleId().toString());
        if (calculation.getOperations() != null) {
            for (Operation operation : calculation.getOperations()) {
                if (Operation.OperationType.TEST_RESULT.equals(operation.getType())
                        && StringUtils.isNotBlank(operation.getValue()) && operation.getScopedSampleTypeId() != null) {
                    requireTestOnSampleType(operation.getValue().trim(), operation.getScopedSampleTypeId());
                }
            }
        }
        Map<String, String> primaries = new HashMap<>();
        Measurement destination = destinationOf(calculation, primaries);
        for (Measurement operand : operandsOf(calculation, primaries)) {
            if (operand.sameAs(destination)) {
                throw new CalculationRuleViolation(SELF_REFERENCE,
                        Map.of("rule", name, "test", testName(destination.testId())));
            }
        }
        if (!willBeActive) {
            return;
        }
        List<Calculation> active = others.stream()
                .filter(other -> Boolean.TRUE.equals(other.getActive()) && other.getTestId() != null)
                .collect(Collectors.toList());
        for (Calculation other : active) {
            if (destinationOf(other, primaries).sameAs(destination) && !writesAnotherAnswer(calculation, other)) {
                throw new CalculationRuleViolation(DUPLICATE_DESTINATION, Map.of("rule", name, "test",
                        testName(destination.testId()), "other", StringUtils.defaultString(other.getName())));
            }
        }
        List<Calculation> loop = loopBackTo(calculation, calculation, active, primaries, new ArrayList<>(),
                new HashSet<>());
        if (loop != null) {
            List<String> names = new ArrayList<>();
            names.add(name);
            loop.forEach(step -> names.add(StringUtils.defaultString(step.getName())));
            names.add(name);
            throw new CalculationRuleViolation(CYCLE, Map.of("rule", name, "cycle", String.join(" → ", names)));
        }
    }

    /**
     * The active rules, in order, that take the candidate's result and lead back to
     * one of its own inputs; null when there is no such chain.
     */
    private List<Calculation> loopBackTo(Calculation candidate, Calculation from, List<Calculation> active,
            Map<String, String> primaries, List<Calculation> path, Set<Integer> visited) {
        for (Calculation next : active) {
            if (visited.contains(next.getId()) || !feeds(from, next, primaries)) {
                continue;
            }
            visited.add(next.getId());
            path.add(next);
            if (feeds(next, candidate, primaries)) {
                return path;
            }
            List<Calculation> found = loopBackTo(candidate, next, active, primaries, path, visited);
            if (found != null) {
                return found;
            }
            path.remove(path.size() - 1);
        }
        return null;
    }

    /**
     * Whether the result {@code writer} produces is one of {@code reader}'s inputs.
     */
    private boolean feeds(Calculation writer, Calculation reader, Map<String, String> primaries) {
        Measurement written = destinationOf(writer, primaries);
        return operandsOf(reader, primaries).stream().anyMatch(operand -> operand.sameAs(written));
    }

    private Measurement destinationOf(Calculation calculation, Map<String, String> primaries) {
        String testId = String.valueOf(calculation.getTestId());
        return new Measurement(testId, componentOrPrimary(testId, calculation.getComponentId(), primaries),
                calculation.getSampleId() == null ? null : calculation.getSampleId().toString());
    }

    private List<Measurement> operandsOf(Calculation calculation, Map<String, String> primaries) {
        List<Measurement> operands = new ArrayList<>();
        if (calculation.getOperations() == null) {
            return operands;
        }
        for (Operation operation : calculation.getOperations()) {
            if (Operation.OperationType.TEST_RESULT.equals(operation.getType())
                    && StringUtils.isNotBlank(operation.getValue())) {
                String testId = operation.getValue().trim();
                operands.add(new Measurement(testId, componentOrPrimary(testId, operation.getComponentId(), primaries),
                        operation.getScopedSampleTypeId()));
            }
        }
        return operands;
    }

    /**
     * A rule that names no component reads or writes the test's primary, so both
     * spellings of the same measurement compare equal.
     */
    private String componentOrPrimary(String testId, String componentId, Map<String, String> primaries) {
        if (StringUtils.isNotBlank(componentId)) {
            return componentId;
        }
        return primaries.computeIfAbsent(testId,
                id -> StringUtils.defaultString(ruleResultScope.primaryComponentId(id)));
    }

    /**
     * Refuses a rule that lists one stored operation twice (OGC-1821): two copies
     * of one row cannot both be written, and the save failed with a server error.
     */
    private static void requireEachOperationOnce(Calculation calculation) {
        if (calculation.getOperations() == null) {
            return;
        }
        Set<Integer> seen = new HashSet<>();
        for (Operation operation : calculation.getOperations()) {
            if (operation != null && operation.getId() != null && !seen.add(operation.getId())) {
                throw new CalculationRuleViolation(REPEATED_OPERATION, Map.of());
            }
        }
    }

    /**
     * Refuses a test its sample type does not offer, as the reflex rules do
     * (OGC-1821): a final result test there was written to a specimen that does not
     * offer it, and an operand there matched no result, so the rule looked
     * configured and never ran. An operand with no sample type reads every specimen
     * and is not checked.
     */
    private void requireTestOnSampleType(String testId, String sampleTypeId) {
        if (typeOfSampleService == null) {
            return;
        }
        boolean offered = GenericValidator.isInt(sampleTypeId)
                && typeOfSampleService.getActiveTestsBySampleTypeId(sampleTypeId, false).stream()
                        .anyMatch(test -> testId.equals(test.getId()));
        if (!offered) {
            throw new CalculationRuleViolation(TEST_NOT_ON_SAMPLE_TYPE, Map.of("test", shownName(testId)));
        }
    }

    /**
     * The test's name as the user sees it, or its id when there is no such test.
     */
    private String shownName(String testId) {
        try {
            Test test = testService.getTestById(testId);
            return test == null ? testId : TestServiceImpl.getUserLocalizedTestName(test);
        } catch (RuntimeException e) {
            LogEvent.logDebug(getClass().getSimpleName(), "shownName", "no test " + testId + ": " + e.getMessage());
            return testId;
        }
    }

    private boolean readsCodedResult(Operation operation) {
        Test test = testService.getTestById(operation.getValue());
        return test != null && "D".equals(ruleResultScope.resultTypeForComponent(test.getId(),
                operation.getComponentId(), testService.getResultType(test)));
    }

    private String testName(String testId) {
        Test test = testService.get(testId);
        return test == null ? testId : TestServiceImpl.getLocalizedTestNameWithType(test);
    }

    private static boolean writesAnotherAnswer(Calculation a, Calculation b) {
        return StringUtils.isNotBlank(a.getResult()) && StringUtils.isNotBlank(b.getResult())
                && !a.getResult().trim().equals(b.getResult().trim());
    }

    private static boolean sameRule(Calculation a, Calculation b) {
        return a.getId() != null && a.getId().equals(b.getId());
    }

    /**
     * One measurement: a test, its component, and the specimen it is taken on. A
     * rule that names no specimen covers every specimen of the test.
     */
    private record Measurement(String testId, String componentId, String sampleTypeId) {
        boolean sameAs(Measurement other) {
            return testId.equals(other.testId)
                    && Objects.equals(StringUtils.trimToEmpty(componentId), StringUtils.trimToEmpty(other.componentId))
                    && (sampleTypeId == null || other.sampleTypeId == null || sampleTypeId.equals(other.sampleTypeId));
        }
    }
}
