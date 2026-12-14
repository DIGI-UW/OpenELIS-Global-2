package org.openelisglobal.validation.constraintvalidator;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Covers the name charset that applies when a site sets none. The pattern is
 * the one {@link NameValidator#refreshConfiguration()} builds, so a regression
 * back to an ASCII-only default fails here.
 */
public class NameValidatorTest {

    private static final String DEFAULT_NAME_PATTERN = "(?iu)^[" + NameValidator.DEFAULT_NAME_CHARSET + "]*$";

    private static boolean accepts(String value) {
        return value.matches(DEFAULT_NAME_PATTERN);
    }

    @Test
    public void acceptsAsciiName() {
        assertTrue(accepts("Ashmit Kumar Singh"));
    }

    @Test
    public void acceptsVietnameseName() {
        // Nguyễn
        assertTrue(accepts("Nguy\u1EC5n"));
    }

    @Test
    public void acceptsDevanagariName() {
        // अश्मित
        assertTrue(accepts("\u0905\u0936\u094D\u092E\u093F\u0924"));
    }

    @Test
    public void acceptsEmptyName() {
        assertTrue(accepts(""));
    }

    @Test
    public void rejectsLineBreak() {
        assertFalse(accepts("Nguy\n\u1EC5n"));
    }

    @Test
    public void rejectsTab() {
        assertFalse(accepts("Nguy\t\u1EC5n"));
    }

    @Test
    public void rejectsBidirectionalOverride() {
        assertFalse(accepts("Nguy\u202E\u1EC5n"));
    }

    @Test
    public void rejectsMarkup() {
        assertFalse(accepts("<b>Jane"));
    }

    @Test
    public void acceptsApostropheHyphenAndPeriod() {
        assertTrue(accepts("O'Brien-Smith Jr."));
    }

    @Test
    public void asciiOnlyDefaultWouldHaveRejectedVietnameseName() {
        assertFalse("Nguy\u1EC5n".matches("(?iu)^[0-9a-z .'_@-]*$"));
    }
}
