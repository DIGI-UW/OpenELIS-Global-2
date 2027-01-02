package org.openelisglobal.common.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StringUtilTest {

    private static final String VALID_INTEGER = "123";

    @Test
    public void isNullorNill_shouldReturnTrueForNull() {
        assertTrue(StringUtil.isNullorNill(null));
    }

    @Test
    public void isNullorNill_shouldReturnTrueForEmptyString() {
        assertTrue(StringUtil.isNullorNill(""));
    }

    @Test
    public void isNullorNill_shouldReturnTrueForNullString() {
        assertTrue(StringUtil.isNullorNill("null"));
    }

    @Test
    public void isNullorNill_shouldReturnFalseForValidString() {
        assertFalse(StringUtil.isNullorNill("test"));
    }

    @Test
    public void requireText_shouldReturnTrimmedValue() {
        assertEquals("a b", StringUtil.requireText(" a b\t", "actor"));
    }

    @Test
    public void requireText_shouldNameTheLabelWhenTextIsMissing() {
        for (String missing : new String[] { null, "", " \t\n" }) {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                    () -> StringUtil.requireText(missing, "actor"));
            assertEquals("actor is required", thrown.getMessage());
        }
    }

    @Test
    public void isInteger_shouldReturnTrueForValidInteger() {
        assertTrue(StringUtil.isInteger(VALID_INTEGER));
        assertTrue(StringUtil.isInteger("-456"));
    }

    @Test
    public void isInteger_shouldReturnFalseForInvalidValue() {
        assertFalse(StringUtil.isInteger("12.34"));
        assertFalse(StringUtil.isInteger("abc"));
    }

    @Test
    public void isNumeric_shouldReturnTrueForValidNumbers() {
        assertTrue(StringUtil.isNumeric(VALID_INTEGER));
        assertTrue(StringUtil.isNumeric("3.14"));
        assertTrue(StringUtil.isNumeric("-45.67"));
    }

    @Test
    public void isNumeric_shouldReturnFalseForInvalidValue() {
        assertFalse(StringUtil.isNumeric("abc"));
        assertFalse(StringUtil.isNumeric(null));
    }

    @Test
    public void isNumeric_shouldAcceptScientificNotationInEveryWrittenForm() {
        assertTrue(StringUtil.isNumeric("1.5e5"));
        assertTrue(StringUtil.isNumeric("1.5E+05"));
        assertTrue(StringUtil.isNumeric("1.5 x 10^5"));
        assertTrue(StringUtil.isNumeric("1.5×10⁵"));
        assertTrue(StringUtil.isNumeric("2 X 10^-3"));
        assertTrue(StringUtil.isNumeric("10⁻³"));
    }

    @Test
    public void isNumeric_shouldRejectBareSuperscriptsAndNonFiniteValues() {
        assertFalse(StringUtil.isNumeric("3²"));
        assertFalse(StringUtil.isNumeric("3.5⁻³"));
        assertFalse(StringUtil.isNumeric("NaN"));
        assertFalse(StringUtil.isNumeric("Infinity"));
        assertFalse(StringUtil.isNumeric("1e400"));
        assertFalse(StringUtil.isNumeric("1.5e"));
    }

    @Test
    public void normalizeScientificNotation_shouldRewriteEveryFormAsCanonicalENotation() {
        assertEquals("1.5e5", StringUtil.normalizeScientificNotation("1.5e5"));
        assertEquals("1.5e5", StringUtil.normalizeScientificNotation("1.5E+05"));
        assertEquals("1.5e5", StringUtil.normalizeScientificNotation("1.5 x 10^5"));
        assertEquals("1.5e5", StringUtil.normalizeScientificNotation("1.5×10⁵"));
        assertEquals("1.5e5", StringUtil.normalizeScientificNotation(" 1.5*10^5 "));
        assertEquals("2e-3", StringUtil.normalizeScientificNotation("2×10⁻³"));
        assertEquals("1e-3", StringUtil.normalizeScientificNotation("10⁻³"));
        assertEquals("-1e3", StringUtil.normalizeScientificNotation("-10^3"));
        assertEquals("-2.5e-7", StringUtil.normalizeScientificNotation("-2.5E-07"));
    }

    @Test
    public void normalizeScientificNotation_shouldLeaveEverythingElseUnchanged() {
        assertEquals("3", StringUtil.normalizeScientificNotation("3"));
        assertEquals("3.14", StringUtil.normalizeScientificNotation("3.14"));
        assertEquals("3²", StringUtil.normalizeScientificNotation("3²"));
        assertEquals("abc", StringUtil.normalizeScientificNotation("abc"));
        assertEquals("", StringUtil.normalizeScientificNotation(""));
        assertEquals(null, StringUtil.normalizeScientificNotation(null));
    }

    @Test
    public void getActualNumericValue_shouldStripTheComparatorAndNormalize() {
        assertEquals("1.5e5", StringUtil.getActualNumericValue("<1.5×10⁵"));
        assertEquals("1.5e5", StringUtil.getActualNumericValue("1.5E5"));
        assertEquals("12.5", StringUtil.getActualNumericValue(">12.5"));
        assertEquals("NaN", StringUtil.getActualNumericValue("3²"));
        assertEquals("NaN", StringUtil.getActualNumericValue("abc"));
    }

    @Test
    public void getActualNumericValue_acceptsEachQualifiedQuantityWithoutChangingItsDigits() {
        for (String comparator : new String[] { "<", "<=", ">", ">=" }) {
            assertEquals("12.50", StringUtil.getActualNumericValue(" " + comparator + " 12.50 "));
            assertEquals("1.5e5", StringUtil.getActualNumericValue(comparator + "1.5×10⁵"));
        }
    }

    @Test
    public void getActualNumericValue_doesNotRepairMalformedQualifiers() {
        for (String malformed : new String[] { "<<12", ">>12", "<>12", "12>", "=12", ">=x" }) {
            assertEquals(malformed, "NaN", StringUtil.getActualNumericValue(malformed));
        }
    }

    @Test
    public void roundToPlaces_roundsHalfUp() {
        assertEquals("1", StringUtil.roundToPlaces("0.9", 0));
        assertEquals("1.0", StringUtil.roundToPlaces("0.95", 1));
        assertEquals("70", StringUtil.roundToPlaces("69.9", 0));
        assertEquals("12.35", StringUtil.roundToPlaces("12.345", 2));
        assertEquals("12.50", StringUtil.roundToPlaces("12.5", 2));
    }

    @Test
    public void roundToPlaces_leavesWhatItCannotRoundSafely() {
        assertEquals("<0.55", StringUtil.roundToPlaces("<0.55", 0));
        assertEquals("<5.00", StringUtil.roundToPlaces("<5", 2));
        assertEquals("1.567e5", StringUtil.roundToPlaces("1.567e5", 2));
        assertEquals("abc", StringUtil.roundToPlaces("abc", 1));
        assertEquals("12.345", StringUtil.roundToPlaces("12.345", -1));
        assertEquals(null, StringUtil.roundToPlaces(null, 1));
    }

    @Test
    public void roundToPlaces_dropsTrailingZerosBehindAComparator() {
        assertEquals("<40", StringUtil.roundToPlaces("<40.00", 0));
        assertEquals(">1.5", StringUtil.roundToPlaces(">1.50", 1));
        assertEquals("<40.50", StringUtil.roundToPlaces("<40.50", 0));
    }

    @Test
    public void isScientificNotation_shouldRecogniseEveryWrittenFormAndNothingElse() {
        assertTrue(StringUtil.isScientificNotation("1.5e5"));
        assertTrue(StringUtil.isScientificNotation("1.5E+05"));
        assertTrue(StringUtil.isScientificNotation("1.5 x 10^5"));
        assertTrue(StringUtil.isScientificNotation("1.5×10⁵"));
        assertTrue(StringUtil.isScientificNotation("10⁻³"));
        assertTrue(StringUtil.isScientificNotation("<1.5E-3"));
        assertFalse(StringUtil.isScientificNotation("150000"));
        assertFalse(StringUtil.isScientificNotation("3²"));
        assertFalse(StringUtil.isScientificNotation("abc"));
        assertFalse(StringUtil.isScientificNotation(null));
    }

    @Test
    public void blankIfNull_shouldReturnEmptyStringForNull() {
        assertEquals("", StringUtil.blankIfNull(null));
    }

    @Test
    public void blankIfNull_shouldReturnValueForNonNull() {
        assertEquals("test", StringUtil.blankIfNull("test"));
    }

    @Test
    public void safeEquals_shouldReturnTrueForBothNull() {
        assertTrue(StringUtil.safeEquals(null, null));
    }

    @Test
    public void safeEquals_shouldReturnTrueForEqualStrings() {
        assertTrue(StringUtil.safeEquals("hello", "hello"));
    }

    @Test
    public void safeEquals_shouldReturnFalseForDifferentStrings() {
        assertFalse(StringUtil.safeEquals("hello", "world"));
    }

    @Test
    public void containsOnly_shouldReturnTrueForMatchingChars() {
        assertTrue(StringUtil.containsOnly("aaaa", 'a'));
    }

    @Test
    public void containsOnly_shouldReturnFalseForMixedChars() {
        assertFalse(StringUtil.containsOnly("aaba", 'a'));
    }

    @Test
    public void containsOnly_shouldReturnFalseForNull() {
        assertFalse(StringUtil.containsOnly(null, 'a'));
    }

    @Test
    public void ellipsisString_shouldTruncateLongText() {
        assertEquals("Hello...", StringUtil.ellipsisString("Hello World", 5));
    }

    @Test
    public void ellipsisString_shouldReturnShortTextUnchanged() {
        assertEquals("Hi", StringUtil.ellipsisString("Hi", 10));
    }

    @Test
    public void capitalize_shouldCapitalizeFirstLetter() {
        assertEquals("Hello", StringUtil.capitalize("hello"));
    }

    @Test
    public void toArray_shouldSplitByComma() {
        String[] result = StringUtil.toArray("a, b, c");
        assertArrayEquals(new String[] { "a", "b", "c" }, result);
    }

    @Test
    public void toArray_shouldReturnEmptyArrayForNull() {
        assertArrayEquals(new String[0], StringUtil.toArray(null));
    }

    @Test
    public void replaceCharAtIndex_shouldReplaceCharacter() {
        assertEquals("hallo", StringUtil.replaceCharAtIndex("hello", 'a', 1));
    }

    @Test
    public void replaceCharAtIndex_shouldReturnUnchangedForInvalidIndex() {
        assertEquals("hello", StringUtil.replaceCharAtIndex("hello", 'a', -1));
    }

    @Test
    public void repeat_shouldRepeatString() {
        assertEquals("ababab", StringUtil.repeat("ab", 3));
    }

    @Test
    public void countInstances_shouldCountOccurrences() {
        assertEquals(3, StringUtil.countInstances("hello world", 'l'));
    }

    @Test
    public void joinNonBlank_shouldSkipBlankParts() {
        assertEquals("ID-1, 01/01/1990", StringUtil.joinNonBlank(", ", "ID-1", "", "01/01/1990"));
        assertEquals("ID-1, F, 01/01/1990", StringUtil.joinNonBlank(", ", " ID-1 ", "F", "01/01/1990"));
        assertEquals("", StringUtil.joinNonBlank(", ", null, " ", ""));
    }
}
