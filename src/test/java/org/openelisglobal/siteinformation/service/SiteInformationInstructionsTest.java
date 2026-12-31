package org.openelisglobal.siteinformation.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import org.junit.After;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * The General Configuration menus describe each setting through its instruction
 * key. A key with no message used to be shown raw ("siteInformation.instruction
 * .validate.all" for "validate all results") because the message source answers
 * a missing key with the key itself; such a key now falls through to the
 * description key, then the stored description. In French the description is
 * marked translated only when its message has French of its own (OGC-556).
 */
public class SiteInformationInstructionsTest extends BaseWebContextSensitiveTest {

    private SiteInformation setting(String instructionKey, String descriptionKey, String description) {
        SiteInformation siteInformation = new SiteInformation();
        siteInformation.setInstructionKey(instructionKey);
        siteInformation.setDescriptionKey(descriptionKey);
        siteInformation.setDescription(description);
        return siteInformation;
    }

    @After
    public void resetLanguage() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    public void getMessageIfPresent_returnsNullForAMissingOrBlankKey() {
        assertNull(MessageUtil.getMessageIfPresent("siteInformation.instruction.validate.all"));
        assertNull(MessageUtil.getMessageIfPresent(""));
        assertNull(MessageUtil.getMessageIfPresent(null));
    }

    @Test
    public void anInstructionKeyWithAMessageDescribesTheSetting() {
        String described = SiteInformationInstructions
                .describe(setting("instructions.results.technician", null, "stored description"));

        assertTrue(described, described.startsWith("If true then the techincians name"));
    }

    @Test
    public void aMissingInstructionKeyFallsBackToTheStoredDescription() {
        assertEquals("all results should be validated even if normal",
                SiteInformationInstructions.describe(setting("siteInformation.instruction.validate.all", null,
                        "all results should be validated even if normal")));
    }

    @Test
    public void aMissingInstructionKeyFallsBackToTheDescriptionKeyFirst() {
        String described = SiteInformationInstructions.describe(
                setting("no.such.instruction.key", "siteInformation.instruction.headerInfo", "stored description"));

        assertTrue(described, described.startsWith("This text appears under the lab name in the header"));
    }

    @Test
    public void noKeysAtAllUseTheStoredDescription() {
        assertEquals("stored description", SiteInformationInstructions.describe(setting("", "", "stored description")));
    }

    @Test
    public void anInstructionWithItsOwnFrenchIsTranslatedInFrench() {
        LocaleContextHolder.setLocale(Locale.FRENCH);
        SiteInformation sorting = setting("siteInformation.instruction.sortQaEvents", "siteInfo.sortQaEvents",
                "sort qa events in lists");

        assertTrue(SiteInformationInstructions.isTranslated(sorting));
        String described = SiteInformationInstructions.describe(sorting);
        assertTrue(described, described.startsWith("Allumer va trier"));
    }

    @Test
    public void anInstructionWithoutFrenchIsAnsweredInEnglishAndNotTranslated() {
        LocaleContextHolder.setLocale(Locale.FRENCH);
        SiteInformation sexRequired = setting("instructions.patient.sex.required", null, "stored description");

        assertFalse(SiteInformationInstructions.isTranslated(sexRequired));
        assertEquals(MessageUtil.getMessage("instructions.patient.sex.required", null, Locale.ENGLISH),
                SiteInformationInstructions.describe(sexRequired));
    }

    @Test
    public void aStoredDescriptionIsNotTranslated() {
        LocaleContextHolder.setLocale(Locale.FRENCH);

        assertFalse(SiteInformationInstructions.isTranslated(setting(null, null, "stored description")));
        assertFalse(SiteInformationInstructions
                .isTranslated(setting("siteInformation.instruction.validate.all", "", "stored description")));
    }

    @Test
    public void nothingIsMarkedTranslatedInEnglish() {
        SiteInformation sorting = setting("siteInformation.instruction.sortQaEvents", null, "stored description");

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertFalse(SiteInformationInstructions.isTranslated(sorting));
        LocaleContextHolder.setLocale(Locale.UK);
        assertFalse(SiteInformationInstructions.isTranslated(sorting));
    }
}
