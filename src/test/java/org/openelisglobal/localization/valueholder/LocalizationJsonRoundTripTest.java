package org.openelisglobal.localization.valueholder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * OGC-1609: a screen posts back the localization it was served (Site
 * Information, any translated setting). The derived {@code siteLabel} and
 * {@code shippedValue} it carries must not make the body unreadable, so the
 * save is not refused with 400.
 */
public class LocalizationJsonRoundTripTest {

    private final ObjectMapper mapper = new ObjectMapper().setSerializationInclusion(Include.NON_NULL);

    /**
     * Serves a whole localization as the application does, less the two lists of
     * the application's active languages, which need the running application.
     */
    private final ObjectMapper servedMapper = new ObjectMapper().setSerializationInclusion(Include.NON_NULL)
            .addMixIn(Localization.class, WithoutActiveLanguages.class);

    @JsonIgnoreProperties({ "allActiveLocales", "localesSortedForDisplay" })
    private abstract static class WithoutActiveLanguages {
    }

    @Test
    public void aLocalizationReadsBackWhatItWasServed() throws Exception {
        Localization localization = new Localization();
        localization.setDescription("Site information banner test");
        localization.setLocalizedValue("en", "Test LIMS");
        localization.setSystemValue("fr", "Test LIMS", true);
        localization.getValues().get("fr").writeSiteLabel("Banniere");

        String values = mapper.writeValueAsString(localization.getValues());
        assertTrue("the response still carries the derived flags", values.contains("\"siteLabel\":true"));
        assertTrue(values.contains("\"shippedValue\":\"Test LIMS\""));
        String served = "{\"description\":\"Site information banner test\",\"english\":\"Test LIMS QA\",\"values\":"
                + values.replaceFirst("\"value\":\"Test LIMS\"", "\"value\":\"Test LIMS QA\"") + "}";

        Localization posted = mapper.readValue(served, Localization.class);

        assertEquals("Test LIMS QA", posted.getValues().get("en").getValue());
        assertEquals("Banniere", posted.getValues().get("fr").getValue());
    }

    /**
     * A body is read in its own order, and {@code localizedValue} writes the
     * request's language. Served after {@code english}, it put the stored English
     * back over the one the user typed, and the save changed nothing. The order was
     * whatever the JVM listed the getters in, so the banner save failed only on
     * some runs.
     */
    @Test
    public void aLocalizationIsServedWithTheEditableLanguagesAfterTheValuesTheyChange() {
        List<String> keys = new ArrayList<>();
        servedMapper.valueToTree(banner()).fieldNames().forEachRemaining(keys::add);

        assertEquals(List.of("id", "description", "values", "localizedValue", "english", "french"), keys.subList(0, 6));
    }

    @Test
    public void aServedLocalizationEditedInEnglishSavesTheEnglishTyped() throws Exception {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        try {
            ObjectNode served = servedMapper.valueToTree(banner());
            served.put("english", "Banner QA");

            Localization posted = servedMapper.treeToValue(served, Localization.class);

            assertEquals("Banner QA", posted.getLocalizedValue("en"));
            assertEquals("Test LIMS", posted.getLocalizedValue("fr"));
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    private static Localization banner() {
        Localization localization = new Localization();
        localization.setId("2");
        localization.setDescription("Site information banner test");
        localization.setLocalizedValue("en", "Test LIMS");
        localization.setLocalizedValue("fr", "Test LIMS");
        return localization;
    }
}
