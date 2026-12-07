package org.openelisglobal.labelpreset.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;

/**
 * The example lab number the preset editor's barcode check measures (OGC-1445)
 * is laid out like the site's generator lays out its numbers, so its Code 128
 * barcode has the same width as a real one.
 */
public class LabelPresetExampleLabNumberTest {

    @Test
    public void siteYearNumbers_arePrefixYearAndCounter() {
        assertEquals("DEV01260000000000001",
                LabelPresetServiceImpl.exampleLabNumber("SITEYEARNUM", validator("DEV01", 20), "26"));
        assertEquals("260000000000001",
                LabelPresetServiceImpl.exampleLabNumber("SITEYEARNUM", validator("", 15), "26"));
    }

    @Test
    public void alphanumNumbers_areYearPrefixAndABase27CounterEndingInALetter() {
        assertEquals("26CPHL00000Y", LabelPresetServiceImpl.exampleLabNumber("ALPHANUM", validator("CPHL", 12), "26"));
        assertEquals("2600000Y", LabelPresetServiceImpl.exampleLabNumber("ALPHANUM", validator("", 8), "26"));
    }

    @Test
    public void dashedYearNumbers_keepTheirDash() {
        assertEquals("26-0000001",
                LabelPresetServiceImpl.exampleLabNumber("YEARNUM_DASH_SEVEN", validator(null, 10), "26"));
    }

    @Test
    public void yearNumbers_areYearAndCounter() {
        assertEquals("26000001", LabelPresetServiceImpl.exampleLabNumber("YEARNUM_SIX", validator(null, 8), "26"));
        assertEquals("260000001", LabelPresetServiceImpl.exampleLabNumber("YEARNUM_SEVEN", validator(null, 9), "26"));
    }

    @Test
    public void otherFormats_arePrefixAndCounter() {
        assertEquals("PRG0001", LabelPresetServiceImpl.exampleLabNumber("PROGRAMNUM", validator("PRG", 7), "26"));
    }

    private static IAccessionNumberValidator validator(String prefix, int maxLength) {
        IAccessionNumberValidator validator = mock(IAccessionNumberValidator.class);
        when(validator.getPrefix()).thenReturn(prefix);
        when(validator.getMaxAccessionLength()).thenReturn(maxLength);
        return validator;
    }
}
