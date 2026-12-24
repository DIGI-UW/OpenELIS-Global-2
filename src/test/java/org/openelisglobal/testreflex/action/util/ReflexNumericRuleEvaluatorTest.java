package org.openelisglobal.testreflex.action.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions.NumericRelationOptions;
import org.openelisglobal.testreflex.valueholder.TestReflex;

public class ReflexNumericRuleEvaluatorTest {

    private static TestReflex reflex(NumericRelationOptions relation, String nonDictionaryValue) {
        TestReflex reflex = new TestReflex();
        reflex.setRelation(relation);
        reflex.setNonDictionaryValue(nonDictionaryValue);
        return reflex;
    }

    private static Result result(String value) {
        Result result = new Result();
        result.setValue(value);
        return result;
    }

    @Test
    public void between_matchesPositiveBounds() {
        TestReflex rule = reflex(NumericRelationOptions.BETWEEN, "10.0-20.0");

        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("10.0")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("15.5")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("20.0")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("9.9")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("20.1")));
    }

    @Test
    public void between_matchesNegativeToPositiveBounds() {
        TestReflex rule = reflex(NumericRelationOptions.BETWEEN, "-10.0-5.0");

        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("-10.0")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("-3.5")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("0")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("5.0")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("-10.1")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("5.1")));
    }

    @Test
    public void between_matchesNegativeToNegativeBounds() {
        TestReflex rule = reflex(NumericRelationOptions.BETWEEN, "-20.0--5.0");

        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("-20.0")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("-12.5")));
        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("-5.0")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("-20.1")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("-4.9")));
    }

    @Test
    public void between_matchesScientificNotationBounds() {
        TestReflex rule = reflex(NumericRelationOptions.BETWEEN, "1.0E-5-2.0E-5");

        assertTrue(ReflexNumericRuleEvaluator.matches(rule, result("0.000015")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("0.00003")));
    }

    @Test
    public void between_returnsFalseOnMalformedRangeWithoutThrowing() {
        assertNull(ReflexNumericRuleEvaluator.parseNumericRange("10.0"));
        assertNull(ReflexNumericRuleEvaluator.parseNumericRange("abc-def"));
        assertNull(ReflexNumericRuleEvaluator.parseNumericRange(""));
        assertFalse(ReflexNumericRuleEvaluator.matches(reflex(NumericRelationOptions.BETWEEN, "10.0"), result("10.0")));
    }

    @Test
    public void parseNumericRange_parsesSignedDecimalsAndWhitespace() {
        assertArrayEquals(new double[] { -10.5, -2.25 },
                ReflexNumericRuleEvaluator.parseNumericRange(" -10.5 - -2.25 "), 0.0001);
    }

    @Test
    public void nonPlainOrBlankResults_returnFalseWithoutThrowing() {
        TestReflex rule = reflex(NumericRelationOptions.BETWEEN, "-10.0-5.0");

        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("<5")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result("")));
        assertFalse(ReflexNumericRuleEvaluator.matches(rule, result(null)));
    }
}
