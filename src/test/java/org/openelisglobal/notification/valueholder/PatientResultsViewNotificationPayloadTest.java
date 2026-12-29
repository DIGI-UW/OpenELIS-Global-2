package org.openelisglobal.notification.valueholder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PatientResultsViewNotificationPayloadTest {

    @Test
    public void getSubjectAndMessage_renderDollarSignsAndBackslashesLiterally() {
        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate(
                "Subject: [testName] [accessPassword] [accessAddress] [testResult] [patientFirstName] [patientLastNameInitial] [labName]");
        template.setMessageTemplate(
                "Message: [testName] | [accessPassword] | [accessAddress] | [testResult] | [patientFirstName] | [patientLastNameInitial] | [labName]");

        PatientResultsViewNotificationPayload payload = new PatientResultsViewNotificationPayload("pw$1",
                "https://lab/$a/view", "Test\\Name$", "$100\\unit", "Al$1", "D\\", "Lab$1\\", template);

        assertEquals("Subject: Test\\Name$ pw$1 https://lab/$a/view $100\\unit Al$1 D\\ Lab$1\\", payload.getSubject());
        assertEquals("Message: Test\\Name$ | pw$1 | https://lab/$a/view | $100\\unit | Al$1 | D\\ | Lab$1\\",
                payload.getMessage());
    }

    @Test
    public void getSubjectAndMessage_handleNullTemplateAndNullStringsWithoutNpe() {
        PatientResultsViewNotificationPayload nullTemplatePayload = new PatientResultsViewNotificationPayload("pw",
                "url", "test", "res", "First", "L", "Lab", null);
        assertEquals("", nullTemplatePayload.getSubject());
        assertEquals("", nullTemplatePayload.getMessage());

        NotificationPayloadTemplate emptyTemplate = new NotificationPayloadTemplate();
        PatientResultsViewNotificationPayload nullStringsPayload = new PatientResultsViewNotificationPayload("pw",
                "url", "test", "res", "First", "L", "Lab", emptyTemplate);
        assertEquals("", nullStringsPayload.getSubject());
        assertEquals("", nullStringsPayload.getMessage());
    }

    @Test
    public void getSubjectAndMessage_handleNullFieldValuesWithoutNpe() {
        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate(
                "[testName]-[accessPassword]-[accessAddress]-[testResult]-[patientFirstName]-[patientLastNameInitial]-[labName]");
        template.setMessageTemplate(
                "[testName]|[accessPassword]|[accessAddress]|[testResult]|[patientFirstName]|[patientLastNameInitial]|[labName]");

        PatientResultsViewNotificationPayload payload = new PatientResultsViewNotificationPayload(null, null, null,
                null, null, null, null, template);

        assertEquals("------", payload.getSubject());
        assertEquals("||||||", payload.getMessage());
    }

    @Test
    public void theShippedNoticeRendersTheLabNameAlone() {
        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate("[labName]: your results are ready");
        template.setMessageTemplate(
                "[labName]: your results are ready. Please contact your clinician or the laboratory.");

        PatientResultsViewNotificationPayload payload = new PatientResultsViewNotificationPayload("K7M-PQ4", "",
                "HIV Viral Load", "Detected", "", "", "Central Public Health Laboratory", template);

        assertEquals("Central Public Health Laboratory: your results are ready", payload.getSubject());
        assertEquals("Central Public Health Laboratory: your results are ready. Please contact your clinician"
                + " or the laboratory.", payload.getMessage());
    }
}
