package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator.ValidationResults;
import org.openelisglobal.common.service.AccessionService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;

/**
 * CUSTOM lab numbers take the shape of the administrator's template, count on
 * from the stored sequence for the template's date, and skip numbers already on
 * a sample.
 */
public class TemplateAccessionValidatorTest {

    private static final Clock JAN_15_2026 = Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneOffset.UTC);
    private static final String TEMPLATE = "{PREFIX}-{YYYY}-{SEQ:5}";
    private static final String KEY_2026 = "LAB-2026-{SEQ}";

    private SampleService sampleService;
    private AccessionService accessionService;
    private TemplateAccessionValidator validator;

    @Before
    public void setUp() {
        sampleService = mock(SampleService.class);
        accessionService = mock(AccessionService.class);
        validator = validator(TEMPLATE, true);
    }

    private TemplateAccessionValidator validator(String template, boolean strict) {
        return new TemplateAccessionValidator(sampleService, accessionService, () -> template, () -> "LAB",
                () -> strict, JAN_15_2026);
    }

    @Test
    public void reservingTakesTheNextNumberFromTheSequenceForTheTemplatesYear() {
        when(accessionService.getNextNumberIncrement(KEY_2026, AccessionFormat.CUSTOM)).thenReturn(42L);

        assertEquals("LAB-2026-00042", validator.getNextAccessionNumber(null, true));
    }

    @Test
    public void reservingSkipsANumberAlreadyOnASample() {
        when(accessionService.getNextNumberIncrement(KEY_2026, AccessionFormat.CUSTOM)).thenReturn(1L, 2L);
        when(sampleService.getSampleByAccessionNumber("LAB-2026-00001")).thenReturn(new Sample());

        assertEquals("LAB-2026-00002", validator.getNextAvailableAccessionNumber(null, true));
    }

    @Test
    public void suggestingANumberLeavesTheSequenceAsItIs() {
        when(accessionService.getNextNumberNoIncrement(KEY_2026, AccessionFormat.CUSTOM)).thenReturn(7L);
        when(sampleService.getSampleByAccessionNumber("LAB-2026-00007")).thenReturn(new Sample());

        assertEquals("LAB-2026-00008", validator.getNextAvailableAccessionNumber(null, false));
        verify(accessionService, never()).getNextNumberIncrement(anyString(), any());
    }

    @Test
    public void aSequenceThatNoLongerFitsTheTemplateIsRefused() {
        TemplateAccessionValidator twoDigits = validator("{PREFIX}{SEQ:2}", true);
        when(accessionService.getNextNumberIncrement("LAB{SEQ}", AccessionFormat.CUSTOM)).thenReturn(100L);

        assertThrows(IllegalArgumentException.class, () -> twoDigits.getNextAccessionNumber(null, true));
    }

    @Test
    public void aNumberOfTheTemplatesShapeIsValid() {
        assertEquals(ValidationResults.SUCCESS, validator.validFormat("LAB-2026-00001", true));
    }

    @Test
    public void aNumberOfAnotherLengthFailsOnLength() {
        assertEquals(ValidationResults.LENGTH_FAIL, validator.validFormat("LAB-2026-0001", true));
    }

    @Test
    public void aNumberOfTheRightLengthButAnotherShapeFailsOnFormat() {
        assertEquals(ValidationResults.FORMAT_FAIL, validator.validFormat("XYZ-2026-00001", true));
        assertEquals(ValidationResults.FORMAT_FAIL, validator.validFormat("LAB-2026-0000A", true));
    }

    @Test
    public void lastYearsNumberFailsOnYearOnlyWhenTheDateIsChecked() {
        assertEquals(ValidationResults.YEAR_FAIL, validator.validFormat("LAB-2025-00001", true));
        assertEquals(ValidationResults.SUCCESS, validator.validFormat("LAB-2025-00001", false));
    }

    @Test
    public void aLabelPrintedYesterdayIsStillAccepted() {
        TemplateAccessionValidator daily = validator("{PREFIX}-{YYYY}{MM}{DD}-{SEQ:5}", true);

        assertEquals(ValidationResults.SUCCESS, daily.validFormat("LAB-20260114-00001", true));
        assertEquals(ValidationResults.YEAR_FAIL, daily.validFormat("LAB-20251231-00001", true));
    }

    @Test
    public void withValidationOffOnlyBlacklistedCharactersFail() {
        TemplateAccessionValidator lenient = validator(TEMPLATE, false);

        assertEquals(ValidationResults.SUCCESS, lenient.validFormat("anything-123", true));
        assertEquals(ValidationResults.FORMAT_FAIL, lenient.validFormat("bad<1>", true));
    }

    @Test
    public void aNumberAlreadyOnASampleIsReportedAsUsed() {
        when(sampleService.getSampleByAccessionNumber("LAB-2026-00001")).thenReturn(new Sample());

        assertEquals(ValidationResults.USED_FAIL,
                validator.checkAccessionNumberValidity("LAB-2026-00001", null, null, null));
        assertEquals(ValidationResults.SUCCESS,
                validator.checkAccessionNumberValidity("LAB-2026-00002", null, null, null));
    }

    @Test
    public void theLengthIsTheLengthOfAGeneratedNumber() {
        assertEquals(14, validator.getMaxAccessionLength());
        assertEquals(14, validator.getMinAccessionLength());
        assertEquals(14, validator.getChangeableLength());
        assertEquals(0, validator.getInvarientLength());
    }

    @Test
    public void anInvalidStoredTemplateIsReportedRatherThanUsed() {
        TemplateAccessionValidator broken = validator("{PREFIX}-{YYYY}", true);

        assertThrows(IllegalStateException.class, () -> broken.getNextAccessionNumber(null, true));
        verify(accessionService, never()).getNextNumberIncrement(anyString(), any());
    }
}
