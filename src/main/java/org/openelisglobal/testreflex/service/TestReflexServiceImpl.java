package org.openelisglobal.testreflex.service;

import jakarta.persistence.OptimisticLockException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.StaleStateException;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testanalyte.service.TestAnalyteService;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleAction;
import org.openelisglobal.testreflex.action.bean.ReflexRuleCondition;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions.NumericRelationOptions;
import org.openelisglobal.testreflex.dao.ReflexRuleDAO;
import org.openelisglobal.testreflex.dao.TestReflexDAO;
import org.openelisglobal.testreflex.valueholder.TestReflex;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TestReflexServiceImpl extends AuditableBaseObjectServiceImpl<TestReflex, String>
        implements TestReflexService {
    @Autowired
    protected TestReflexDAO baseObjectDAO;
    @Autowired
    protected ReflexRuleDAO reflexRuleDAO;
    @Autowired
    TestReflexService reflexService;
    @Autowired
    private TestService testService;
    @Autowired
    private TestResultService testResultService;
    @Autowired
    DictionaryService dictionaryService;
    @Autowired
    TypeOfSampleService typeOfSampleService;
    @Autowired
    AnalyteService analyteService;
    @Autowired
    TestAnalyteService testAnalyteService;
    @Autowired
    private RuleResultScope ruleResultScope;
    @Autowired
    private org.openelisglobal.testresultcomponent.service.TestResultComponentService testResultComponentService;

    static final String REFLEX_RESULT_GROUP = "30";
    static final String REFLEX_RESULT_TYPE = "R";

    TestReflexServiceImpl() {
        super(TestReflex.class);
    }

    @Override
    protected TestReflexDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public void getData(TestReflex testReflex) {
        getBaseObjectDAO().getData(testReflex);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getPageOfTestReflexs(int startingRecNo) {
        return getBaseObjectDAO().getPageOfTestReflexs(startingRecNo);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getTestReflexesByTestResult(TestResult testResult) {
        return getBaseObjectDAO().getTestReflexesByTestResult(testResult);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getTestReflexsByTestAndFlag(String testId, String flag) {
        return getBaseObjectDAO().getTestReflexsByTestAndFlag(testId, flag);
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getTotalTestReflexCount() {
        return getBaseObjectDAO().getTotalTestReflexCount();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getAllTestReflexs() {
        return getBaseObjectDAO().getAllTestReflexs();
    }

    @Override
    public boolean isReflexedTest(Analysis analysis) {
        return getBaseObjectDAO().isReflexedTest(analysis);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getFlaggedTestReflexesByTestResult(TestResult testResult, String flag) {
        return getBaseObjectDAO().getFlaggedTestReflexesByTestResult(testResult, flag);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getTestReflexesByTestResultAndTestAnalyte(TestResult testResult, TestAnalyte testAnalyte) {
        return getBaseObjectDAO().getTestReflexesByTestResultAndTestAnalyte(testResult, testAnalyte);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getTestReflexsByTestResultAnalyteTest(String testResultId, String analyteId,
            String testId) {
        return getBaseObjectDAO().getTestReflexsByTestResultAnalyteTest(testResultId, analyteId, testId);
    }

    @Override
    public String insert(TestReflex testReflex) {
        if (duplicateTestReflexExists(testReflex)) {
            throw new LIMSDuplicateRecordException(
                    "Duplicate record exists for " + TestServiceImpl.getUserLocalizedTestName(testReflex.getTest())
                            + IActionConstants.BLANK + testReflex.getTestAnalyte().getAnalyte().getAnalyteName()
                            + IActionConstants.BLANK + testReflex.getTestResult().getValue() + IActionConstants.BLANK
                            + TestServiceImpl.getUserLocalizedTestName(testReflex.getAddedTest()));
        }
        return super.insert(testReflex);
    }

    @Override
    public TestReflex save(TestReflex testReflex) {
        if (duplicateTestReflexExists(testReflex)) {
            throw new LIMSDuplicateRecordException(
                    "Duplicate record exists for " + TestServiceImpl.getUserLocalizedTestName(testReflex.getTest())
                            + IActionConstants.BLANK + testReflex.getTestAnalyte().getAnalyte().getAnalyteName()
                            + IActionConstants.BLANK + testReflex.getTestResult().getValue() + IActionConstants.BLANK
                            + TestServiceImpl.getUserLocalizedTestName(testReflex.getAddedTest()));
        }
        return super.save(testReflex);
    }

    @Override
    public TestReflex update(TestReflex testReflex) {
        if (duplicateTestReflexExists(testReflex)) {
            throw new LIMSDuplicateRecordException(
                    "Duplicate record exists for " + TestServiceImpl.getUserLocalizedTestName(testReflex.getTest())
                            + IActionConstants.BLANK + testReflex.getTestAnalyte().getAnalyte().getAnalyteName()
                            + IActionConstants.BLANK + testReflex.getTestResult().getValue() + IActionConstants.BLANK
                            + TestServiceImpl.getUserLocalizedTestName(testReflex.getAddedTest()));
        }
        return super.update(testReflex);
    }

    private boolean duplicateTestReflexExists(TestReflex testReflex) {
        return baseObjectDAO.duplicateTestReflexExists(testReflex);
    }

    @Override
    public List<TestReflex> getTestReflexsByTestAnalyteId(String testAnalyteId) {
        return baseObjectDAO.getTestReflexsByTestAnalyteId(testAnalyteId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestReflex> getTestReflexsByTestId(String testId) {
        return baseObjectDAO.getTestReflexsByTestId(testId);
    }

    public static final String NAME_REQUIRED = "reflex.error.nameRequired";
    public static final String DUPLICATE_NAME = "calculation.error.duplicateName";
    public static final String DUPLICATE_NAME_INACTIVE = "calculation.error.duplicateNameInactive";
    public static final String CONDITIONS_REQUIRED = "reflex.error.conditionsRequired";
    public static final String CONDITION_INCOMPLETE = "reflex.error.conditionIncomplete";
    public static final String CONDITION_INVALID_COMPONENT = "reflex.error.conditionInvalidComponent";
    public static final String ACTIONS_REQUIRED = "reflex.error.actionsRequired";
    public static final String ACTION_INCOMPLETE = "reflex.error.actionIncomplete";
    public static final String TEST_NOT_ON_SAMPLE_TYPE = "reflex.error.testNotOnSampleType";
    public static final String CHANGED_SINCE_READ = "reflex.error.changedSinceRead";
    public static final String REPEATED_ROW = "reflex.error.repeatedRow";
    public static final String REPEATED_CONDITION = "reflex.error.repeatedCondition";
    public static final String REPEATED_ACTION = "reflex.error.repeatedAction";

    /**
     * Refuses a rule the results pages cannot run. Each condition and action names
     * a sample type and a test that sample type offers (OGC-1821): an action with
     * no test, or with a test its sample type does not offer, was saved as a reflex
     * row that adds no test, and every result then entered for the test the rule
     * watches failed with a server error; such a condition saved no reflex row, so
     * the rule looked configured and never checked it.
     */
    @Override
    @Transactional(readOnly = true)
    public void validateRule(ReflexRule reflexRule) {
        if (reflexRule == null || GenericValidator.isBlankOrNull(reflexRule.getRuleName())) {
            throw new ReflexRuleViolation(NAME_REQUIRED, Map.of());
        }
        String trimmedName = reflexRule.getRuleName().trim();
        for (ReflexRule existing : getAllReflexRules()) {
            if (existing == null || existing.getRuleName() == null) {
                continue;
            }
            if (reflexRule.getId() != null && reflexRule.getId().equals(existing.getId())) {
                continue;
            }
            if (trimmedName.equalsIgnoreCase(existing.getRuleName().trim())) {
                String key = Boolean.FALSE.equals(existing.getActive()) ? DUPLICATE_NAME_INACTIVE : DUPLICATE_NAME;
                throw new ReflexRuleViolation(key, Map.of("name", trimmedName));
            }
        }
        if (reflexRule.getConditions() == null || reflexRule.getConditions().isEmpty()) {
            throw new ReflexRuleViolation(CONDITIONS_REQUIRED, Map.of());
        }
        for (ReflexRuleCondition condition : reflexRule.getConditions()) {
            if (condition == null || GenericValidator.isBlankOrNull(condition.getTestId())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "test"));
            }
            if (GenericValidator.isBlankOrNull(condition.getSampleId())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "sample type"));
            }
            requireTestOnSampleType(condition.getTestId(), condition.getSampleId());
            if (condition.getRelation() == null) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "relation"));
            }
            String componentId = blankToNull(condition.getComponentId());
            if (componentId != null && testResultComponentService != null
                    && !componentBelongsToTest(componentId, condition.getTestId())) {
                throw new ReflexRuleViolation(CONDITION_INVALID_COMPONENT,
                        Map.of("testId", condition.getTestId(), "componentId", componentId));
            }
            validateConditionValue(condition, componentId);
        }
        if (reflexRule.getActions() == null || reflexRule.getActions().isEmpty()
                || reflexRule.getActions().stream().anyMatch(Objects::isNull)) {
            throw new ReflexRuleViolation(ACTIONS_REQUIRED, Map.of());
        }
        for (ReflexRuleAction action : reflexRule.getActions()) {
            if (GenericValidator.isBlankOrNull(action.getSampleId())) {
                throw new ReflexRuleViolation(ACTION_INCOMPLETE, Map.of("missing", "sample type"));
            }
            if (GenericValidator.isBlankOrNull(action.getReflexTestId())) {
                throw new ReflexRuleViolation(ACTION_INCOMPLETE, Map.of("missing", "test"));
            }
            requireTestOnSampleType(action.getReflexTestId(), action.getSampleId());
        }
        requireEachRowOnce(reflexRule.getConditions(), ReflexRuleCondition::getId);
        requireEachRowOnce(reflexRule.getActions(), ReflexRuleAction::getId);
        requireDistinctConditions(reflexRule.getConditions());
        requireDistinctActions(reflexRule.getActions());
    }

    /**
     * Refuses two conditions that check one test, component, sample type and
     * relation for the same value (OGC-1821): they write the same reflex row, and
     * the second was refused as a duplicate with a server error. Numbers compare as
     * numbers, so 5 and 5.0 are the same value. The same value on two sample types
     * of one test is two reflex rows, since a result fires only the rows of its own
     * sample type.
     */
    private static void requireDistinctConditions(Collection<ReflexRuleCondition> conditions) {
        Set<List<String>> seen = new HashSet<>();
        for (ReflexRuleCondition condition : conditions) {
            String value2 = condition.getRelation() == NumericRelationOptions.BETWEEN
                    ? sameNumber(condition.getValue2())
                    : "";
            List<String> key = List.of(condition.getTestId().trim(),
                    Objects.toString(blankToNull(condition.getComponentId()), ""),
                    Objects.toString(blankToNull(condition.getSampleId()), "").trim(), condition.getRelation().name(),
                    sameNumber(condition.getValue()), value2);
            if (!seen.add(key)) {
                throw new ReflexRuleViolation(REPEATED_CONDITION, Map.of());
            }
        }
    }

    /**
     * Refuses two actions that add one test on one sample type (OGC-1821): each
     * condition writes the same reflex row for both, and the second was refused as
     * a duplicate with a server error. One test added on two sample types is two
     * reflex rows.
     */
    private static void requireDistinctActions(Collection<ReflexRuleAction> actions) {
        Set<String> added = new HashSet<>();
        for (ReflexRuleAction action : actions) {
            if (!added.add(action.getReflexTestId().trim() + "|"
                    + Objects.toString(blankToNull(action.getSampleId()), "").trim())) {
                throw new ReflexRuleViolation(REPEATED_ACTION, Map.of());
            }
        }
    }

    private static String sameNumber(String value) {
        String trimmed = value == null ? "" : value.trim();
        try {
            return Double.toString(Double.parseDouble(trimmed));
        } catch (NumberFormatException e) {
            return trimmed;
        }
    }

    /**
     * Refuses a rule that lists one stored condition or action twice (OGC-1821):
     * two copies of one row cannot both be written, and the save failed with a
     * server error.
     */
    private static <T> void requireEachRowOnce(Collection<T> rows, Function<T, Integer> idOf) {
        Set<Integer> seen = new HashSet<>();
        for (T row : rows) {
            Integer id = idOf.apply(row);
            if (id != null && !seen.add(id)) {
                throw new ReflexRuleViolation(REPEATED_ROW, Map.of());
            }
        }
    }

    /**
     * Refuses a test its sample type does not offer, naming the test as the user
     * sees it.
     */
    private void requireTestOnSampleType(String testId, String sampleTypeId) {
        if (typeOfSampleService != null && !testAndSampleMatches(testId, sampleTypeId)) {
            throw testNotOnSampleType(testId);
        }
    }

    private ReflexRuleViolation testNotOnSampleType(String testId) {
        String name = null;
        try {
            Test test = testService == null ? null : testService.getTestById(testId);
            name = test == null ? null : TestServiceImpl.getUserLocalizedTestName(test);
        } catch (RuntimeException e) {
            LogEvent.logDebug(getClass().getSimpleName(), "testNotOnSampleType",
                    "no test " + testId + ": " + e.getMessage());
        }
        return new ReflexRuleViolation(TEST_NOT_ON_SAMPLE_TYPE, Map.of("test", name == null ? testId : name));
    }

    private void validateConditionValue(ReflexRuleCondition condition, String componentId) {
        if (testService == null || ruleResultScope == null) {
            return;
        }
        Test triggerTest = testService.getTestById(condition.getTestId());
        if (triggerTest == null) {
            return;
        }
        String resultType = ruleResultScope.resultTypeForComponent(triggerTest.getId(), componentId,
                testService.getResultType(triggerTest));
        if ("D".equals(resultType)) {
            if (GenericValidator.isBlankOrNull(condition.getValue())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "value"));
            }
        } else if ("N".equals(resultType)) {
            if (!isParseableDouble(condition.getValue())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "value"));
            }
            if (condition.getRelation() == NumericRelationOptions.BETWEEN
                    && !isParseableDouble(condition.getValue2())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "value2"));
            }
        }
    }

    private static boolean isParseableDouble(String value) {
        if (GenericValidator.isBlankOrNull(value)) {
            return false;
        }
        try {
            Double.parseDouble(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Override
    @Transactional()
    public void saveOrUpdateReflexRule(ReflexRule reflexRule) {
        fillMissingTestNames(reflexRule);
        if (reflexRule.getId() == null) {
            processReflexRule(reflexRule);
            reflexRuleDAO.insert(reflexRule);
            return;
        }
        ReflexRule stored = reflexRuleDAO.get(reflexRule.getId()).orElse(null);
        if (stored == null || !sameVersion(reflexRule.getLastupdated(), stored.getLastupdated())) {
            throw changedSinceRead(reflexRule.getRuleName());
        }
        clearRuleTestReflexes(stored);
        List<Integer> heldConditions = idsOf(stored.getConditions(), ReflexRuleCondition::getId);
        List<Integer> heldActions = idsOf(stored.getActions(), ReflexRuleAction::getId);
        processReflexRule(reflexRule);
        reflexRuleDAO.update(reflexRule);
        reflexRuleDAO.deleteRowsOfNoRule(heldConditions, heldActions);
    }

    @Override
    @Transactional
    public void deleteRowsOfNoRule(Collection<Integer> conditionIds, Collection<Integer> actionIds) {
        reflexRuleDAO.deleteRowsOfNoRule(conditionIds, actionIds);
    }

    /**
     * The ids of a stored rule's rows, taken before an update: the update's rows
     * that no rule holds afterwards are deleted (OGC-1821), as they were kept as
     * rows of no rule that nothing reads.
     */
    private static <T> List<Integer> idsOf(Collection<T> rows, Function<T, Integer> idOf) {
        List<Integer> ids = new ArrayList<>();
        if (rows != null) {
            rows.stream().filter(Objects::nonNull).map(idOf).filter(Objects::nonNull).forEach(ids::add);
        }
        return ids;
    }

    /**
     * Stores a test name a request left out as the page sends it, "": the columns
     * are NOT NULL, and a rule sent without them failed with a server error after
     * passing every check (OGC-1821). The rules are read by test id.
     */
    private static void fillMissingTestNames(ReflexRule rule) {
        if (rule.getConditions() != null) {
            rule.getConditions().stream().filter(c -> c != null && c.getTestName() == null)
                    .forEach(c -> c.setTestName(""));
        }
        if (rule.getActions() != null) {
            rule.getActions().stream().filter(a -> a != null && a.getReflexTestName() == null)
                    .forEach(a -> a.setReflexTestName(""));
        }
    }

    /**
     * Whether a copy read at {@code read} is the stored version, to the millisecond
     * the page receives it in.
     */
    private static boolean sameVersion(Timestamp read, Timestamp stored) {
        return read != null && stored != null && read.getTime() == stored.getTime();
    }

    private static ReflexRuleViolation changedSinceRead(String ruleName) {
        return new ReflexRuleViolation(CHANGED_SINCE_READ, Map.of("name", ruleName == null ? "" : ruleName.trim()));
    }

    /**
     * Deletes the reflex rows written for the conditions, so none of them fires
     * until the rule writes its rows again.
     */
    private void clearTestReflexes(Collection<ReflexRuleCondition> conditions) {
        if (conditions == null) {
            return;
        }
        for (ReflexRuleCondition condition : conditions) {
            if (condition.getId() != null && condition.getTestAnalyteId() != null) {
                baseObjectDAO.getTestReflexsByTestAnalyteId(condition.getTestAnalyteId().toString())
                        .forEach(baseObjectDAO::delete);
            }
        }
    }

    /**
     * Deletes every reflex row the stored rule fires: those of its conditions, and
     * those its analyte still fires for conditions taken off it, in the rule
     * builder or by a configuration file whose loader replaced the conditions on
     * this same stored copy (OGC-1821). A row whose test analyte a condition of
     * another rule holds stays.
     */
    private void clearRuleTestReflexes(ReflexRule stored) {
        Map<String, TestReflex> rows = new LinkedHashMap<>();
        baseObjectDAO.getTestReflexesOfRule(stored.getAnalyteId(), stored.getId())
                .forEach(row -> rows.put(row.getId(), row));
        if (stored.getConditions() != null) {
            for (ReflexRuleCondition condition : stored.getConditions()) {
                if (condition.getId() != null && condition.getTestAnalyteId() != null) {
                    baseObjectDAO.getTestReflexsByTestAnalyteId(condition.getTestAnalyteId().toString())
                            .forEach(row -> rows.putIfAbsent(row.getId(), row));
                }
            }
        }
        rows.values().forEach(baseObjectDAO::delete);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReflexRule> getAllReflexRules() {
        return reflexRuleDAO.getAll();
    }

    @Override
    @Transactional()
    public boolean deactivateReflexRule(String id) {
        return deactivateReflexRule(id, null);
    }

    @Override
    @Transactional()
    public boolean deactivateReflexRule(String id, Timestamp readVersion) {
        Optional<ReflexRule> rule = reflexRuleDAO.get(Integer.valueOf(id));
        if (rule.isPresent()) {
            ReflexRule loaded = rule.get();
            checkReadVersion(loaded, readVersion);
            try {
                clearRuleTestReflexes(loaded);
                loaded.setActive(false);
                reflexRuleDAO.update(loaded);
            } catch (RuntimeException e) {
                throw changedSinceReadOr(e, loaded.getRuleName());
            }
            return true;
        }
        return false;
    }

    @Override
    @Transactional()
    public boolean activateReflexRule(String id) {
        return activateReflexRule(id, null);
    }

    @Override
    @Transactional()
    public boolean activateReflexRule(String id, Timestamp readVersion) {
        Optional<ReflexRule> rule = reflexRuleDAO.get(Integer.valueOf(id));
        if (rule.isPresent()) {
            ReflexRule loaded = rule.get();
            checkReadVersion(loaded, readVersion);
            requireRunnable(loaded);
            try {
                clearRuleTestReflexes(loaded);
                loaded.setActive(true);
                processReflexRule(loaded);
                reflexRuleDAO.update(loaded);
            } catch (RuntimeException e) {
                throw changedSinceReadOr(e, loaded.getRuleName());
            }
            return true;
        }
        return false;
    }

    /**
     * The refusal a switch gets when another save or switch of the rule committed
     * while it ran, so the two read the same version and only one could write
     * (OGC-1821); any other failure as it was.
     */
    private static RuntimeException changedSinceReadOr(RuntimeException failure, String ruleName) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException || cause instanceof StaleStateException
                    || cause instanceof OptimisticLockingFailureException) {
                return changedSinceRead(ruleName);
            }
        }
        return failure;
    }

    /**
     * Refuses to switch on a stored rule a condition of which names no test or
     * sample type, or a test its sample type no longer offers, as after the test
     * was retired or taken off the sample type while the rule was off. Such a
     * condition writes no reflex row, so the rule showed as on and never fired
     * (OGC-1821). The action's test is checked as the rows are written.
     */
    private void requireRunnable(ReflexRule rule) {
        if (rule.getConditions() == null) {
            return;
        }
        for (ReflexRuleCondition condition : rule.getConditions()) {
            if (GenericValidator.isBlankOrNull(condition.getTestId())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "test"));
            }
            if (GenericValidator.isBlankOrNull(condition.getSampleId())) {
                throw new ReflexRuleViolation(CONDITION_INCOMPLETE, Map.of("missing", "sample type"));
            }
            requireTestOnSampleType(condition.getTestId(), condition.getSampleId());
        }
    }

    private static void checkReadVersion(ReflexRule stored, Timestamp readVersion) {
        if (readVersion != null && !sameVersion(readVersion, stored.getLastupdated())) {
            throw changedSinceRead(stored.getRuleName());
        }
    }

    private void processReflexRule(ReflexRule rule) {
        Analyte analyte = null;
        if (rule.getId() != null && rule.getAnalyteId() != null) {
            analyte = analyteService.get(rule.getAnalyteId().toString());
            analyte.setAnalyteName(rule.getRuleName());
            analyte = analyteService.update(analyte);
        } else {
            analyte = new Analyte();
            analyte.setAnalyteName(rule.getRuleName());
            analyte.setIsActive(IActionConstants.YES);
            analyte = analyteService.save(analyte);
            rule.setAnalyteId(Integer.valueOf(analyte.getId()));
        }

        clearTestReflexes(rule.getConditions());

        for (ReflexRuleCondition condition : rule.getConditions()) {
            // A condition may only name a component of the test it triggers on;
            // anything else can never match a result and would save as a rule
            // that looks configured and silently never fires.
            if (!componentBelongsToTest(condition.getComponentId(), condition.getTestId())) {
                throw new LIMSRuntimeException("Reflex condition names a component that is not on test "
                        + condition.getTestId() + ": " + condition.getComponentId());
            }
        }

        if (Boolean.FALSE.equals(rule.getActive())) {
            return;
        }

        for (ReflexRuleCondition condition : rule.getConditions()) {
            if (testAndSampleMatches(condition.getTestId(), condition.getSampleId())) {
                TestAnalyte testAnalyte = null;
                Test triggerTest = null;
                if (condition.getId() != null && condition.getTestAnalyteId() != null) {
                    testAnalyte = testAnalyteService.get(condition.getTestAnalyteId().toString());
                    triggerTest = testService.getTestById(condition.getTestId());
                    testAnalyte.setTest(triggerTest);
                    testAnalyte = testAnalyteService.update(testAnalyte);
                } else {
                    testAnalyte = new TestAnalyte();
                    testAnalyte.setAnalyte(analyte);
                    triggerTest = testService.getTestById(condition.getTestId());
                    testAnalyte.setTest(triggerTest);
                    testAnalyte.setResultGroup(REFLEX_RESULT_GROUP);
                    testAnalyte.setTestAnalyteType(REFLEX_RESULT_TYPE);
                    testAnalyte = testAnalyteService.save(testAnalyte);
                    condition.setTestAnalyteId(Integer.valueOf(testAnalyte.getId()));
                }
                for (ReflexRuleAction action : rule.getActions()) {
                    TestReflex reflex = new TestReflex();
                    setTestReflexTest(triggerTest, condition, action, reflex, testAnalyte);
                    reflexService.save(reflex);
                    action.setTestReflexId(Integer.valueOf(reflex.getId()));
                }
            }
        }
    }

    private void setTestReflexTest(Test triggerTest, ReflexRuleCondition condition, ReflexRuleAction action,
            TestReflex reflex, TestAnalyte testAnalyte) {
        List<TestResult> results = testResultService.getActiveTestResultsByTest(triggerTest.getId());
        if (results.isEmpty()) {
            results = List.of(createDefaultTestResult(triggerTest));
        }
        // The condition names a component, and the component - not the parent
        // test - owns the result type. A test whose primary component is coded
        // and whose secondary is numeric has no single type, so asking the test
        // hands a numeric condition the coded branch and it never fires.
        String componentId = blankToNull(condition.getComponentId());
        condition.setComponentId(componentId);
        String resultType = ruleResultScope.resultTypeForComponent(triggerTest.getId(), componentId,
                testService.getResultType(triggerTest));
        if (!GenericValidator.isBlankOrNull(componentId)) {
            List<TestResult> componentResults = results.stream().filter(res -> componentId.equals(res.getComponentId()))
                    .collect(Collectors.toList());
            if (!componentResults.isEmpty()) {
                results = componentResults;
            }
        }
        reflex.setComponentId(componentId);
        reflex.setSampleTypeId(blankToNull(condition.getSampleId()));
        if (resultType.equals("D")) {
            TestResult answer = codedAnswer(triggerTest, results, condition.getValue());
            condition.setValue(answer.getValue());
            reflex.setTestResult(answer);
        } else {
            reflex.setTestResult(results.get(0));
            if (resultType.equals("N")) {
                Double value = Double.parseDouble(condition.getValue());
                if (condition.getRelation().equals(NumericRelationOptions.BETWEEN)) {
                    reflex.setNonDictionaryValue(value.toString() + "-" + Double.parseDouble(condition.getValue2()));
                } else {
                    reflex.setNonDictionaryValue(value.toString());
                }
            } else {
                reflex.setNonDictionaryValue(condition.getValue());
            }
        }
        reflex.setRelation(condition.getRelation());
        reflex.setTestAnalyte(testAnalyte);
        reflex.setTest(triggerTest);
        reflex.setInternalNote(action.getInternalNote());
        reflex.setExternalNote(action.getExternalNote());
        if (testAndSampleMatches(action.getReflexTestId(), action.getSampleId())) {
            Test reflexTest = testService.getTestById(action.getReflexTestId());
            reflex.setAddedTest(reflexTest);
            // The action's specimen is where the generated test is reported,
            // and it is the lab's instruction rather than something to work
            // out: a rule reading Respiratory Swab and adding a test on DBS
            // means DBS. It was validated here and then dropped, so the
            // executor had only the trigger's specimen to go on and filed the
            // generated test against whatever fired the rule.
            reflex.setAddedSampleTypeId(blankToNull(action.getSampleId()));
        } else {
            throw GenericValidator.isBlankOrNull(action.getReflexTestId())
                    ? new ReflexRuleViolation(ACTION_INCOMPLETE, Map.of("missing", "test"))
                    : testNotOnSampleType(action.getReflexTestId());
        }
    }

    private TestResult createDefaultTestResult(Test triggerTest) {
        TestResult defaultResult = new TestResult();
        defaultResult.setTest(triggerTest);
        defaultResult.setTestResultType(testService.getResultType(triggerTest));
        defaultResult.setSortOrder("0");
        defaultResult.setIsActive(true);
        return testResultService.save(defaultResult);
    }

    /** "" is what an unset picker posts; the column wants NULL. */
    private static String blankToNull(String value) {
        return GenericValidator.isBlankOrNull(value) ? null : value;
    }

    /**
     * The option a condition on a coded test fires on. The rule editor names the
     * answer by its dictionary id; a reflex-rules configuration file names it by
     * its dictionary entry or local abbreviation. A value that names no option is
     * refused: binding an arbitrary option instead saves a rule that looks
     * configured and fires on the wrong answer. The caller stores the answer's
     * dictionary id on the condition, which is how the rule editor and the rules
     * endpoint show it. An option whose dictionary entry is gone is skipped rather
     * than failing every rule on the test.
     */
    private TestResult codedAnswer(Test triggerTest, List<TestResult> options, String conditionValue) {
        String wanted = conditionValue == null ? "" : conditionValue.trim();
        if (wanted.isEmpty()) {
            throw new LIMSRuntimeException("Reflex condition on test " + triggerTest.getId() + " names no answer");
        }
        Optional<TestResult> byId = options.stream().filter(option -> wanted.equals(option.getValue())).findFirst();
        if (byId.isPresent()) {
            return byId.get();
        }
        for (TestResult option : options) {
            Dictionary entry = GenericValidator.isBlankOrNull(option.getValue()) ? null
                    : dictionaryService.getDataForId(option.getValue());
            if (entry != null && (wanted.equalsIgnoreCase(entry.getDictEntry())
                    || wanted.equalsIgnoreCase(entry.getLocalAbbreviation()))) {
                return option;
            }
        }
        throw new LIMSRuntimeException(
                "Reflex condition value '" + wanted + "' names no answer of test " + triggerTest.getId());
    }

    private boolean componentBelongsToTest(String componentId, String testId) {
        if (GenericValidator.isBlankOrNull(componentId)) {
            return true;
        }
        if (GenericValidator.isBlankOrNull(testId)) {
            return false;
        }
        return testResultComponentService.getActiveComponentsByTestId(testId).stream()
                .anyMatch(c -> componentId.equals(c.getId()));
    }

    /**
     * Whether the sample type offers the test. A sample type id given that is not a
     * number names no sample type; looking it up failed with a server error
     * (OGC-1821).
     */
    private Boolean testAndSampleMatches(String testId, String sampleTypeId) {
        if (!GenericValidator.isBlankOrNull(sampleTypeId) && !GenericValidator.isInt(sampleTypeId)) {
            return false;
        }
        List<Test> testList = typeOfSampleService.getActiveTestsBySampleTypeId(sampleTypeId, false);
        List<String> testIdList = new ArrayList<>();
        testList.forEach(test -> {
            testIdList.add(test.getId());
        });
        return testIdList.contains(testId);
    }

    @Override
    public List<TestReflex> getTestReflexsByAnalyteAndTest(String analyteId, String testId) {
        return getBaseObjectDAO().getTestReflexsByAnalyteAndTest(analyteId, testId);
    }

    @Override
    public ReflexRule getReflexRuleByAnalyteId(String analyteId) {
        return reflexRuleDAO.getReflexRuleByAnalyteId(analyteId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isReflexRuleActive(TestReflex reflex) {
        if (reflex == null || reflex.getTestAnalyte() == null || reflex.getTestAnalyte().getAnalyte() == null
                || GenericValidator.isBlankOrNull(reflex.getTestAnalyte().getAnalyte().getId())) {
            return true;
        }
        ReflexRule rule = reflexRuleDAO.getReflexRuleByAnalyteId(reflex.getTestAnalyte().getAnalyte().getId());
        return rule == null || Boolean.TRUE.equals(rule.getActive());
    }
}
