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
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleAction;
import org.openelisglobal.testreflex.action.bean.ReflexRuleCondition;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions.NumericRelationOptions;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions.OverallOptions;
import org.openelisglobal.testreflex.dao.ReflexRuleDAO;
import org.openelisglobal.testreflex.service.ReflexRuleViolation;
import org.openelisglobal.testreflex.service.TestReflexServiceImpl;

@RunWith(MockitoJUnitRunner.class)
public class ReflexRuleValidationTest {

    @Mock
    private ReflexRuleDAO reflexRuleDAO;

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
        missingRelation.setConditions(Set.of(noRelation));
        assertViolation(() -> service.validateRule(missingRelation), TestReflexServiceImpl.CONDITION_INCOMPLETE,
                Map.of("missing", "relation"));
    }

    @Test
    public void validateRule_rejectsEmptyActions() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        ReflexRule rule = validRule(null, "No Actions");
        rule.setActions(Set.of());

        assertViolation(() -> service.validateRule(rule), TestReflexServiceImpl.ACTIONS_REQUIRED, Map.of());
    }

    @Test
    public void validateRule_acceptsCompleteUniqueRule() {
        when(reflexRuleDAO.getAll()).thenReturn(List.of());
        service.validateRule(validRule(null, "Valid Rule"));
    }

    private static ReflexRule validRule(Integer id, String name) {
        ReflexRule rule = new ReflexRule();
        rule.setId(id);
        rule.setRuleName(name);
        rule.setOverall(OverallOptions.ALL);
        rule.setActive(true);

        ReflexRuleCondition condition = new ReflexRuleCondition();
        condition.setTestId("10");
        condition.setRelation(NumericRelationOptions.OUTSIDE_NORMAL_RANGE);
        rule.setConditions(Set.of(condition));

        ReflexRuleAction action = new ReflexRuleAction();
        action.setReflexTestId("20");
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

