package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;

/**
 * The shipped patient notice says the results are ready and names the
 * laboratory; it never names the test or carries the result (OGC-1503, FR-F2).
 */
public class DefaultPayloadTemplatesTest {

    @Test
    public void thePatientNoticeNamesTheLaboratoryAndNeitherTheTestNorItsResult() {
        DefaultPayloadTemplates.Default notice = DefaultPayloadTemplates.forType(NotificationPayloadType.TEST_RESULT);

        assertEquals("[labName]: your results are ready", notice.getSubject());
        assertEquals("[labName]: your results are ready. Please contact your clinician or the laboratory.",
                notice.getMessage());
        for (String text : List.of(notice.getSubject(), notice.getMessage())) {
            assertFalse(text, text.contains("[testName]"));
            assertFalse(text, text.contains("[testResult]"));
        }
        assertEquals("every field of the notice is one its type offers", List.of(),
                EventVariableRegistry.disallowedTokens(NotificationPayloadType.TEST_RESULT,
                        notice.getSubject() + " " + notice.getMessage()));
    }

    @Test
    public void theSiteLanguageComesFromTheDefaultLanguageLocale() {
        assertEquals(Locale.FRANCE, DefaultPayloadTemplates.siteLocale(withLanguage("fr-FR")));
        assertEquals(Locale.forLanguageTag("es"), DefaultPayloadTemplates.siteLocale(withLanguage("es")));
    }

    @Test
    public void aSiteWithNoLanguageSetReadsEnglish() {
        assertEquals(Locale.ENGLISH, DefaultPayloadTemplates.siteLocale(withLanguage(null)));
        assertEquals(Locale.ENGLISH, DefaultPayloadTemplates.siteLocale(null));
        assertTrue(DefaultPayloadTemplates.hasDefault(NotificationPayloadType.TEST_RESULT));
    }

    private static ConfigurationProperties withLanguage(String tag) {
        ConfigurationProperties properties = mock(ConfigurationProperties.class);
        when(properties.getPropertyValue(Property.DEFAULT_LANG_LOCALE)).thenReturn(tag);
        return properties;
    }
}
