package org.openelisglobal.delivery.service;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The address check on the Email channel's sender and reply-to. It runs on what
 * an administrator types, so a long value must be refused quickly.
 */
public class DeliveryChannelEmailCheckTest {

    @Test
    public void acceptsAnAddressWithOneOrMoreDotsInItsDomain() {
        assertCheck(true, "lab@example.org");
        assertCheck(true, "results.desk@lab.health.gov.pg");
    }

    @Test
    public void refusesAValueThatIsNotAnAddress() {
        for (String value : new String[] { "lab", "lab@", "@example.org", "lab@example", "lab@example.", "lab@.org",
                "lab@@example.org", "lab desk@example.org" }) {
            assertCheck(false, value);
        }
    }

    @Test(timeout = 5000)
    public void refusesALongMalformedValueWithoutBacktracking() {
        assertCheck(false, "!@" + "!.".repeat(500_000) + "@");
    }

    private static void assertCheck(boolean expected, String value) {
        Boolean accepted = ReflectionTestUtils.invokeMethod(DeliveryChannelServiceImpl.class, "isEmail", value);
        assertEquals(value.substring(0, Math.min(40, value.length())), expected, accepted);
    }
}
