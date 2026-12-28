package org.ozeki.sms.service;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;

/**
 * OGC-1506: a text to the patient that passes 160 characters (a result with the
 * lab's name and contact) still fits the Ozeki gateway's outbox, which the
 * gateway sends as a multi-part SMS. The service writing it is a mock in the
 * test context, so the row is written as {@code OzekiMessageOutServiceImpl}
 * writes it.
 */
public class OzekiMessageOutTableIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String RECEIVER = "+256700001506";

    @After
    public void cleanUp() {
        jdbcTemplate.update("DELETE FROM clinlims.ozekimessageout WHERE receiver = ?", RECEIVER);
    }

    @Test
    public void aTextLongerThanOneSmsIsQueuedWhole() {
        String text = "Kisumu County Referral Laboratory: Mary, your Total cholesterol result has been corrected."
                + " It is now 5.20 mmol/L.\nPlease contact your clinician or the lab (0800 100 200, lab@example.org).";

        jdbcTemplate.update("INSERT INTO clinlims.ozekimessageout (receiver, msg, status) VALUES (?, ?, 'send')",
                RECEIVER, text);

        assertEquals(text, jdbcTemplate.queryForObject("SELECT msg FROM clinlims.ozekimessageout WHERE receiver = ?",
                String.class, RECEIVER));
    }
}
