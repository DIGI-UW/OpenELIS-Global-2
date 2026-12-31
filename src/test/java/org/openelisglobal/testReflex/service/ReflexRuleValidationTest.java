package org.openelisglobal.testReflex.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleAction;
import org.openelisglobal.testreflex.action.bean.ReflexRuleCondition;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions.NumericRelationOptions;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions.OverallOptions;
import org.openelisglobal.testreflex.dao.ReflexRuleDAO;
import org.openelisglobal.testreflex.service.ReflexRuleViolation;
import org.openelisglobal.testreflex.service.TestReflexServiceImpl;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;

@RunWith(MockitoJUnitRunner.class)
public class ReflexRuleValidationTest {

    @Mock
    private ReflexRuleDAO reflexRuleDAO;

    @Mock
    private TestService testService;

    @Mock
    private RuleResultScope ruleResultScope;

    @Mock
    private TestResultComponentService testResultComponentService;

    @InjectMocks
    private TestReflexServiceImpl service;

    @Test
    public void validateRule_rejectsBlankName() {
        ReflexRule rule = validRule(null, "   ");
        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.NAME_REQUIRED, Map.of());
    }

    @Test
    public void validateRule_rejectsDuplicateActiveNameCaseInsensitively() {
        ReflexRule existing = validRule(1, "TSH Reflex");
        existing.setActive(true);
        when(reflexRuleDAO.getAll()).thenReturn(List.of(existing));

        ReflexRule candidate = validRule(null, "  tsh reflex  ");
        assertViolation(() -> service.validateRule(candidate), TestReflexServiceImpl.DUPLICATE_NAME,
                Map.of("name", "tsh reflex"));
    }

    @Test
    public void validateRule_rejectsDuplicateInactiveNameWithDistinctKey() {
        ReflexRule existing = validRule(1, "TSH Reflex");
        existing.setActive(false);
        when(reflexRuleDAO.getAll()).thenReturn(List.of(existing));

        ReflexRule candidate = validRule(null, "TSH Reflex");
        assertViolation(() -> service.validateRule(candidate), TestReflexServiceImpl.DUPLICATE_NAME_INACTIVE,
                Map.of("name", "TSH Reflex"));
    }

    @Test
    public void validateRule_allowsUpdatingRuleWithItsOwnName() {
        ReflexRule existing = validRule(1, "TSH Reflex");
        when(reflexRuleDAO.getAll()).thenReturn(List.of(existing));

        service.validateRule(validRule(1, "TSH Reflex"));
    }

    @Test
    public void validateRule_rejectsEmptyConditions() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        ReflexRule rule = validRule(null, "New Rule");
        rule.setConditions(Set.of());

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.CONDITIONS_REQUIRED, Map.of());
    }

    @Test
    public void validateRule_rejectsConditionMissingTestOrRelation() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());

        ReflexRule missingTest = validRule(null, "Missing Test");
        ReflexRuleCondition noTest = new ReflexRuleCondition();
        noTest.setRelation(NumericRelationOptions.EQUALS);
        missingTest.setConditions(Set.of(noTest));
        assertViolation(() -> service.validateRule(missingTest), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "test"));

        ReflexRule missingRelation = validRule(null, "Missing Relation");
        ReflexRuleCondition noRelation = new ReflexRuleCondition();
        noRelation.setTestId("10");
        noRelation.setSampleId("2");
        missingRelation.setConditions(Set.of(noRelation));
        assertViolation(() -> service.validateRule(missingRelation), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "relation"));
    }

    @Test
    public void validateRule_rejectsConditionWithoutSampleType() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        ReflexRule rule = validRule(null, "No Condition Sample Type");
        rule.getConditions().iterator().next().setSampleId("");

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "sample type"));
    }

    /**
     * OGC-1821: an action with no test was saved as a reflex row that adds nothing,
     * and every result entered for the trigger test then failed.
     */
    @Test
    public void validateRule_rejectsActionWithoutTestOrSampleType() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());

        ReflexRule noTest = validRule(null, "No Action Test");
        noTest.getActions().iterator().next().setReflexTestId("");
        assertViolation(() -> service.validateRule(noTest), TestReflexServiceImpl.ACTION_INCOMPLETE,
                Map.of("missing", "test"));

        ReflexRule noSampleType = validRule(null, "No Action Sample Type");
        noSampleType.getActions().iterator().next().setSampleId(null);
        assertViolation(() -> service.validateRule(noSampleType), TestReflexServiceImpl.ACTION_INCOMPLETE,
                Map.of("missing", "sample type"));
    }

    @Test
    public void validateRule_rejectsEmptyActions() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        ReflexRule rule = validRule(null, "No Actions");
        rule.setActions(Set.of());

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.ACTIONS_REQUIRED, Map.of());
    }

    @Test
    public void validateRule_rejectsActionsContainingNull() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        ReflexRule rule = validRule(null, "Null Action");
        rule.setActions(java.util.Collections.singleton(null));

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.ACTIONS_REQUIRED, Map.of());
    }

    @Test
    public void validateRule_acceptsCompleteUniqueRule() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        service.validateRule(validRule(null, "Valid Rule"));
    }

    @Test
    public void validateRule_rejectsComponentNotOnTest() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        TestResultComponent other = new TestResultComponent();
        other.setId("55");
        when(testResultComponentService.getActiveComponentsByTestId("10")).thenReturn(List.of(other));

        ReflexRule rule = validRule(null, "Invalid Component");
        ReflexRuleCondition condition = rule.getConditions().iterator().next();
        condition.setComponentId("99");

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.CONDITION_INVALID_COMPONENT,
                Map.of("testId", "10", "componentId", "99"));
    }

    @Test
    public void validateRule_rejectsBlankCodedConditionValue() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        org.openelisglobal.test.valueholder.Test triggerTest = triggerTest("10", "D");
        when(testService.getTestById("10")).thenReturn(triggerTest);
        when(testService.getResultType(triggerTest)).thenReturn("D");
        when(ruleResultScope.resultTypeForComponent("10", null, "D")).thenReturn("D");

        ReflexRule rule = validRule(null, "Blank Coded Value");
        ReflexRuleCondition condition = rule.getConditions().iterator().next();
        condition.setRelation(NumericRelationOptions.EQUALS);
        condition.setValue("  ");

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "value"));
    }

    @Test
    public void validateRule_rejectsBlankOrNonNumericValueForNumericCondition() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        org.openelisglobal.test.valueholder.Test triggerTest = triggerTest("10", "N");
        when(testService.getTestById("10")).thenReturn(triggerTest);
        when(testService.getResultType(triggerTest)).thenReturn("N");
        when(ruleResultScope.resultTypeForComponent("10", null, "N")).thenReturn("N");

        ReflexRule blankValueRule = validRule(null, "Blank Numeric Value");
        ReflexRuleCondition blankCondition = blankValueRule.getConditions().iterator().next();
        blankCondition.setRelation(NumericRelationOptions.GREATER_THAN);
        blankCondition.setValue("");
        assertViolation(() -> service.validateRule(blankValueRule), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "value"));

        ReflexRule badValueRule = validRule(null, "Non-Numeric Value");
        ReflexRuleCondition badCondition = badValueRule.getConditions().iterator().next();
        badCondition.setRelation(NumericRelationOptions.GREATER_THAN);
        badCondition.setValue("abc");
        assertViolation(() -> service.validateRule(badValueRule), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "value"));
    }

    @Test
    public void validateRule_rejectsBlankOrNonNumericSecondValueForBetween() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        org.openelisglobal.test.valueholder.Test triggerTest = triggerTest("10", "N");
        when(testService.getTestById("10")).thenReturn(triggerTest);
        when(testService.getResultType(triggerTest)).thenReturn("N");
        when(ruleResultScope.resultTypeForComponent("10", null, "N")).thenReturn("N");

        ReflexRule blankValue2Rule = validRule(null, "Blank Between Upper");
        ReflexRuleCondition blankCondition = blankValue2Rule.getConditions().iterator().next();
        blankCondition.setRelation(NumericRelationOptions.BETWEEN);
        blankCondition.setValue("1.5");
        blankCondition.setValue2("");
        assertViolation(() -> service.validateRule(blankValue2Rule), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "value2"));

        ReflexRule badValue2Rule = validRule(null, "Bad Between Upper");
        ReflexRuleCondition badCondition = badValue2Rule.getConditions().iterator().next();
        badCondition.setRelation(NumericRelationOptions.BETWEEN);
        badCondition.setValue("1.5");
        badCondition.setValue2("high");
        assertViolation(() -> service.validateRule(badValue2Rule), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "value2"));
    }

    private static org.openelisglobal.test.valueholder.Test triggerTest(String id, String resultType) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(id);
        return test;
    }

    private static ReflexRule validRule(Integer id, String name) {
        ReflexRule rule = new ReflexRule();
        rule.setId(id);
        rule.setRuleName(name);
        rule.setOverall(OverallOptions.ALL);
        rule.setActive(true);

        ReflexRuleCondition condition = new ReflexRuleCondition();
        condition.setTestId("10");
        condition.setSampleId("2");
        condition.setRelation(NumericRelationOptions.OUTSIDE_NORMAL_RANGE);
        rule.setConditions(Set.of(condition));

        ReflexRuleAction action = new ReflexRuleAction();
        action.setReflexTestId("20");
        action.setSampleId("2");
        rule.setActions(Set.of(action));
        return rule;
    }

    private static void assertViolation(Runnable check, String expectedKey, Map<String, String> expectedArgs) {
        try {
            check.run();
            fail("Expected ReflexRuleViolation: " + expectedKey);
        } catch (ReflexRuleViolation violation) {
            assertEquals(expectedKey, violation.getMessageKey());
            assertEquals(expectedArgs, violation.getMessageArgs());
        }
    }
}
