package org.openelisglobal.notification.valueholder;

public class PatientResultsViewNotificationPayload implements NotificationPayload {

    private String accessPassword;

    private String accessAddress;

    private String testName;

    private String testResult;

    private String patientFirstName;

    private String patientLastNameInitial;

    private String labName;

    private NotificationPayloadTemplate payloadTemplate;

    public PatientResultsViewNotificationPayload(String accessPassword, String accessAddress, String testName,
            String testResult, String patientFirstName, String patientLastNameInitial, String labName,
            NotificationPayloadTemplate payloadTemplate) {
        this.accessPassword = accessPassword;
        this.accessAddress = accessAddress;
        this.testName = testName;
        this.testResult = testResult;
        this.patientFirstName = patientFirstName;
        this.patientLastNameInitial = patientLastNameInitial;
        this.labName = labName;
        this.payloadTemplate = payloadTemplate;
    }

    @Override
    public String getMessage() {
        return payloadTemplate == null ? "" : substitute(payloadTemplate.getMessageTemplate());
    }

    @Override
    public String getSubject() {
        return payloadTemplate == null ? "" : substitute(payloadTemplate.getSubjectTemplate());
    }

    private String substitute(String template) {
        if (template == null) {
            return "";
        }
        String result = template;
        result = result.replace("[testName]", testName == null ? "" : testName);
        result = result.replace("[accessPassword]", accessPassword == null ? "" : accessPassword);
        result = result.replace("[accessAddress]", accessAddress == null ? "" : accessAddress);
        result = result.replace("[testResult]", testResult == null ? "" : testResult);
        result = result.replace("[patientFirstName]", patientFirstName == null ? "" : patientFirstName);
        result = result.replace("[patientLastNameInitial]",
                patientLastNameInitial == null ? "" : patientLastNameInitial);
        result = result.replace("[labName]", labName == null ? "" : labName);
        return result;
    }
}
