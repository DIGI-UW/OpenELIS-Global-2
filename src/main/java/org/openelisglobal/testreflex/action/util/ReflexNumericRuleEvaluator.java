package org.openelisglobal.testreflex.action.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.BoundedDecimal;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.testreflex.valueholder.TestReflex;

/**
 * Pure numeric relation evaluator for {@link TestReflex} rules. Extracted from
 * {@link TestReflexUtil} so numeric boundary and range parsing can be verified
 * without initializing Spring static state.
 */
public final class ReflexNumericRuleEvaluator {

    private static final Pattern NUMERIC_RANGE_PATTERN = Pattern.compile(
            "^\\s*([+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?)\\s*-\\s*([+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?)\\s*$");

    private ReflexNumericRuleEvaluator() {
    }

    public static double[] parseNumericRange(String encodedRange) {
        if (GenericValidator.isBlankOrNull(encodedRange)) {
            return null;
        }
        Matcher matcher = NUMERIC_RANGE_PATTERN.matcher(encodedRange);
        if (!matcher.matches()) {
            return null;
        }
        try {
            double lower = Double.parseDouble(matcher.group(1));
            double upper = Double.parseDouble(matcher.group(2));
            if (lower > upper) {
                return null;
            }
            return new double[] { lower, upper };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean matches(TestReflex reflexTest, Result result) {
        if (reflexTest == null || result == null || reflexTest.getRelation() == null) {
            return false;
        }
        // a blanked value (e.g. a rejected result, OGC-1023) or one that is not a
        // plain number ("<5") can trigger nothing — parsing it would throw and fail the
        // whole save
        String trimmedResult = StringUtils.trimToEmpty(result.getValue());
        if (!BoundedDecimal.isBoundedDecimal(trimmedResult)
                || GenericValidator.isBlankOrNull(reflexTest.getNonDictionaryValue())) {
            return false;
        }
        boolean rangeKnown = result.getMinNormal() != null && result.getMaxNormal() != null;
        double numericResult = Double.parseDouble(trimmedResult);
        switch (reflexTest.getRelation()) {
        case EQUALS:
            return Double.valueOf(reflexTest.getNonDictionaryValue()).equals(Double.valueOf(trimmedResult));
        case NOT_EQUALS:
            return !(Double.valueOf(reflexTest.getNonDictionaryValue()).equals(Double.valueOf(trimmedResult)));
        case GREATER_THAN:
            return Double.parseDouble(reflexTest.getNonDictionaryValue()) < numericResult;
        case LESS_THAN:
            return Double.parseDouble(reflexTest.getNonDictionaryValue()) > numericResult;
        case GREATER_THAN_OR_EQUAL:
            return Double.parseDouble(reflexTest.getNonDictionaryValue()) <= numericResult;
        case LESS_THAN_OR_EQUAL:
            return Double.parseDouble(reflexTest.getNonDictionaryValue()) >= numericResult;
        case INSIDE_NORMAL_RANGE:
            return rangeKnown && numericResult >= result.getMinNormal() && numericResult <= result.getMaxNormal();
        case OUTSIDE_NORMAL_RANGE:
            return rangeKnown && !(numericResult >= result.getMinNormal() && numericResult <= result.getMaxNormal());
        case BETWEEN:
            double[] bounds = parseNumericRange(reflexTest.getNonDictionaryValue());
            if (bounds == null) {
                LogEvent.logWarn(ReflexNumericRuleEvaluator.class.getSimpleName(), "matches",
                        "Could not parse BETWEEN range for TestReflex " + reflexTest.getId() + ": "
                                + reflexTest.getNonDictionaryValue());
                return false;
            }
            return numericResult >= bounds[0] && numericResult <= bounds[1];
        default:
            return false;
        }
    }
}
