package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * A lab number template turns a sequence number, a prefix and a date into a lab
 * number, and the pattern built from the same template recognises the numbers
 * it makes.
 */
public class LabNumberTemplateEngineTest {

    private static final LocalDate JAN_15_2026 = LocalDate.of(2026, 1, 15);

    // --- generate ---

    @Test
    public void generateFillsPrefixYearAndPaddedSequence() {
        assertEquals("LAB-2026-00007",
                LabNumberTemplateEngine.generate("{PREFIX}-{YYYY}-{SEQ:5}", 7, "LAB", JAN_15_2026));
    }

    @Test
    public void generateFillsShortYearMonthAndDay() {
        assertEquals("260115-042", LabNumberTemplateEngine.generate("{YY}{MM}{DD}-{SEQ:3}", 42, null, JAN_15_2026));
    }

    @Test
    public void generateTreatsMissingPrefixAsEmpty() {
        assertEquals("-001", LabNumberTemplateEngine.generate("{PREFIX}-{SEQ:3}", 1, null, JAN_15_2026));
    }

    @Test
    public void generateCopiesTheTextBetweenTokens() {
        assertEquals("A.B_1-x", LabNumberTemplateEngine.generate("A.B_{SEQ:1}-x", 1, "", JAN_15_2026));
    }

    // --- sequenceKey ---

    @Test
    public void sequenceKeyChangesWithTheDatePartsOfTheTemplate() {
        assertEquals("LAB-2026-{SEQ}",
                LabNumberTemplateEngine.sequenceKey("{PREFIX}-{YYYY}-{SEQ:5}", "LAB", JAN_15_2026));
        assertEquals("LAB-2027-{SEQ}",
                LabNumberTemplateEngine.sequenceKey("{PREFIX}-{YYYY}-{SEQ:5}", "LAB", LocalDate.of(2027, 1, 1)));
        assertEquals("2601{SEQ}", LabNumberTemplateEngine.sequenceKey("{YY}{MM}{SEQ:4}", null, JAN_15_2026));
    }

    @Test
    public void sequenceKeyOfATemplateWithoutADateStaysTheSame() {
        assertEquals(LabNumberTemplateEngine.sequenceKey("{PREFIX}{SEQ:8}", "LAB", JAN_15_2026),
                LabNumberTemplateEngine.sequenceKey("{PREFIX}{SEQ:8}", "LAB", LocalDate.of(2030, 6, 1)));
    }

    @Test
    public void generateAcceptsTheLargestSequenceThatFits() {
        assertEquals("999", LabNumberTemplateEngine.generate("{SEQ:3}", 999, "", JAN_15_2026));
    }

    @Test
    public void generateRejectsASequenceThatDoesNotFit() {
        assertThrows(IllegalArgumentException.class,
                () -> LabNumberTemplateEngine.generate("{SEQ:3}", 1000, "", JAN_15_2026));
    }

    @Test
    public void generateRejectsANegativeSequence() {
        assertThrows(IllegalArgumentException.class,
                () -> LabNumberTemplateEngine.generate("{SEQ:3}", -1, "", JAN_15_2026));
    }

    @Test
    public void generateRejectsAnInvalidTemplate() {
        assertThrows(IllegalArgumentException.class,
                () -> LabNumberTemplateEngine.generate("{PREFIX}-{YYYY}", 1, "LAB", JAN_15_2026));
    }

    @Test
    public void generateRejectsAMissingDate() {
        assertThrows(IllegalArgumentException.class, () -> LabNumberTemplateEngine.generate("{SEQ:3}", 1, "", null));
    }

    // --- validateTemplate ---

    @Test
    public void validTemplatesHaveNoError() {
        assertNull(LabNumberTemplateEngine.validateTemplate("{PREFIX}-{YYYY}-{SEQ:5}"));
        assertNull(LabNumberTemplateEngine.validateTemplate("{SEQ:1}"));
        assertNull(LabNumberTemplateEngine.validateTemplate("X{YY}{MM}{DD}{SEQ:10}"));
    }

    @Test
    public void emptyTemplateIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate(null));
        assertNotNull(LabNumberTemplateEngine.validateTemplate(""));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("   "));
    }

    @Test
    public void templateWithoutSequenceIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{PREFIX}-{YYYY}"));
    }

    @Test
    public void templateWithTwoSequencesIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SEQ:3}-{SEQ:3}"));
    }

    @Test
    public void sequenceWidthOutsideOneToTenIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SEQ:0}"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SEQ:11}"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SEQ:99999999999999999999}"));
    }

    @Test
    public void sequenceWithoutWidthIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SEQ}"));
    }

    @Test
    public void unknownTokenIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SITE}-{SEQ:3}"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{yyyy}-{SEQ:3}"));
    }

    @Test
    public void dateTokenWithWidthIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{YYYY:2}-{SEQ:3}"));
    }

    @Test
    public void strayBraceIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{SEQ:3}}"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("{-{SEQ:3}"));
    }

    @Test
    public void textWithCharactersLabNumbersMayNotHoldIsInvalid() {
        assertNotNull(LabNumberTemplateEngine.validateTemplate("LAB/{SEQ:3}"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("A({SEQ:3})"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("A B{SEQ:3}"));
        assertNotNull(LabNumberTemplateEngine.validateTemplate("<b>{SEQ:3}"));
    }

    // --- toRegex ---

    @Test
    public void regexForADateMatchesOnlyThatYear() {
        Pattern pattern = LabNumberTemplateEngine.toRegex("{PREFIX}-{YYYY}-{SEQ:3}", "LAB", JAN_15_2026);

        assertTrue(pattern.matcher("LAB-2026-001").matches());
        assertFalse(pattern.matcher("LAB-2025-001").matches());
    }

    @Test
    public void regexForADateAcceptsAnyMonthAndDayOfThatYear() {
        Pattern pattern = LabNumberTemplateEngine.toRegex("{YY}{MM}{DD}-{SEQ:3}", "", JAN_15_2026);

        assertTrue(pattern.matcher("260114-001").matches());
        assertTrue(pattern.matcher("261231-001").matches());
        assertFalse(pattern.matcher("251231-001").matches());
        assertFalse(pattern.matcher("261301-001").matches());
    }

    @Test
    public void regexMatchesWhatGenerateProduces() {
        String template = "{PREFIX}-{YYYY}{MM}{DD}-{SEQ:5}";
        Pattern pattern = LabNumberTemplateEngine.toRegex(template, "LAB");
        String labNumber = LabNumberTemplateEngine.generate(template, 123, "LAB", JAN_15_2026);

        assertTrue(pattern.matcher(labNumber).matches());
    }

    @Test
    public void regexRejectsWrongPrefixAndWrongSequenceWidth() {
        Pattern pattern = LabNumberTemplateEngine.toRegex("{PREFIX}-{SEQ:5}", "LAB");

        assertTrue(pattern.matcher("LAB-00001").matches());
        assertFalse(pattern.matcher("XYZ-00001").matches());
        assertFalse(pattern.matcher("LAB-0001").matches());
        assertFalse(pattern.matcher("LAB-000001").matches());
    }

    @Test
    public void regexRejectsImpossibleMonthAndDay() {
        Pattern pattern = LabNumberTemplateEngine.toRegex("{MM}{DD}{SEQ:2}", "");

        assertTrue(pattern.matcher("123101").matches());
        assertFalse(pattern.matcher("133101").matches());
        assertFalse(pattern.matcher("123201").matches());
    }

    @Test
    public void regexTreatsLiteralTextAndPrefixAsPlainCharacters() {
        Pattern pattern = LabNumberTemplateEngine.toRegex("{PREFIX}.{SEQ:2}", "A+B");

        assertTrue(pattern.matcher("A+B.01").matches());
        assertFalse(pattern.matcher("AAB.01").matches());
        assertFalse(pattern.matcher("A+BX01").matches());
    }

    @Test
    public void regexRejectsAnInvalidTemplate() {
        assertThrows(IllegalArgumentException.class, () -> LabNumberTemplateEngine.toRegex("{SEQ:0}", ""));
    }
}
