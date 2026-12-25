package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.Test;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;

/**
 * The patient notice offers the laboratory's name, and no longer offers a
 * results-view address that no page serves and that always rendered empty
 * (OGC-1503).
 */
public class EventVariableRegistryTest {

    @Test
    public void thePatientNoticeOffersTheLabNameAndNoResultsAddress() {
        List<String> tokens = EventVariableRegistry.variablesFor(NotificationPayloadType.TEST_RESULT).stream()
                .map(EventVariableRegistry.Variable::getToken).collect(Collectors.toList());

        assertTrue(tokens.toString(), tokens.contains("labName"));
        assertFalse(tokens.toString(), tokens.contains("accessAddress"));
        Map<String, String> samples = EventVariableRegistry.sampleValuesFor(NotificationPayloadType.TEST_RESULT);
        assertEquals("Central Public Health Laboratory", samples.get("labName"));
        assertFalse(samples.containsKey("accessAddress"));
    }

    @Test
    public void aResultsAddressInAPatientNoticeIsRefused() {
        assertEquals(List.of("accessAddress"), EventVariableRegistry.disallowedTokens(
                NotificationPayloadType.TEST_RESULT, "[labName]: see [accessAddress] for [testName]"));
    }
}
