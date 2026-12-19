package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * The alphanumeric display groups only numbers this generator made. Orders keep
 * the number they were given when a site changes its lab number format, and
 * those print as they are.
 */
public class AlphanumLabNumberDisplayTest {

    @Test
    public void anAlphanumericNumberIsGroupedForDisplay() {
        assertEquals("26-000-24R", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("2600024R"));
        assertEquals("26-CPHL-000-001", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("26CPHL000001"));
        assertEquals("26-CPHL-000-001", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("26cphl000001"));
    }

    @Test
    public void aSiteYearNumberPrintsAsItIs() {
        assertEquals("DEV01260000000000001",
                AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("DEV01260000000000001"));
        assertEquals("V1RPT0000009301", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("V1RPT0000009301"));
    }

    @Test
    public void aDashedNumberPrintsAsItIs() {
        assertEquals("26-000001", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("26-000001"));
        assertEquals("26-000-24R", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("26-000-24R"));
    }

    @Test
    public void aNumberWhoseLastSixAreNotBase27PrintsAsItIs() {
        assertEquals("26CPHL00000A", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("26CPHL00000A"));
    }

    @Test
    public void aShortOrEmptyNumberPrintsAsItIs() {
        assertEquals("26CPHL", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("26CPHL"));
        assertEquals("", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(""));
        assertNull(AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(null));
    }
}
