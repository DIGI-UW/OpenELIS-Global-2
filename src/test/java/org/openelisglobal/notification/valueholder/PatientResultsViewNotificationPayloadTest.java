package org.openelisglobal.notification.valueholder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PatientResultsViewNotificationPayloadTest {

    @Test
    public void getSubjectAndMessage_renderDollarSignsAndBackslashesLiterally() {
        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate(
                "Subject: [testName] [accessPassword] [accessAddress] [testResult] [patientFirstName] [patientLastNameInitial]");
        template.setMessageTemplate(
                "Message: [testName] | [accessPassword] | [accessAddress] | [testResult] | [patientFirstName] | [patientLastNameInitial]");

        PatientResultsViewNotificationPayload payload = new PatientResultsViewNotificationPayload("pw$1",
                "https://lab/$a/view", "Test\\Name$", "$100\\unit", "Al$1", "D\\", template);

        assertEquals("Subject: Test\\Name$ pw$1 https://lab/$a/view $100\\unit Al$1 D\\", payload.getSubject());
        assertEquals("Message: Test\\Name$ | pw$1 | https://lab/$a/view | $100\\unit | Al$1 | D\\",
                payload.getMessage());
    }

    @Test
    public void getSubjectAndMessage_handleNullTemplateAndNullStringsWithoutNpe() {
        PatientResultsViewNotificationPayload nullTemplatePayload = new PatientResultsViewNotificationPayload("pw",
                "url", "test", "res", "First", "L", null);
        assertEquals("", nullTemplatePayload.getSubject());
        assertEquals("", nullTemplatePayload.getMessage());

        NotificationPayloadTemplate emptyTemplate = new NotificationPayloadTemplate();
        PatientResultsViewNotificationPayload nullStringsPayload = new PatientResultsViewNotificationPayload("pw",
                "url", "test", "res", "First", "L", emptyTemplate);
        assertEquals("", nullStringsPayload.getSubject());
        assertEquals("", nullStringsPayload.getMessage());
    }

    @Test
    public void getSubjectAndMessage_handleNullFieldValuesWithoutNpe() {
        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate(
                "[testName]-[accessPassword]-[accessAddress]-[testResult]-[patientFirstName]-[patientLastNameInitial]");
        template.setMessageTemplate(
                "[testName]|[accessPassword]|[accessAddress]|[testResult]|[patientFirstName]|[patientLastNameInitial]");

        PatientResultsViewNotificationPayload payload = new PatientResultsViewNotificationPayload(null, null, null,
                null, null, null, template);

        assertEquals("-----", payload.getSubject());
        assertEquals("|||||", payload.getMessage());
    }
}
