package org.openelisglobal.testalertrule.service;

import java.util.Locale;
import java.util.Map;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notification.service.PatientMessageText;

/**
 * OGC-1506 FR-E2, FR-D2: what an alert rule sends the patient, the rule's
 * instruction in the "instruction only" text of the site's language, never the
 * alert the laboratory's own recipients get. The fields are {@code [labName]},
 * {@code [patientFirstName]}, {@code [instruction]} and {@code [labContact]}. A
 * line whose fields all render empty is left out, such as the questions line
 * when no lab contact is set; a text message joins its lines with a space. A
 * rule with no instruction has nothing to say to the patient: each part is then
 * null, so the patient's Skipped row carries no text a resend could send.
 */
final class PatientInstructionMessage {

    static final String EMAIL_SUBJECT = "message.delivery.template.alert.patientInstruction.email.subject";
    static final String EMAIL_BODY = "message.delivery.template.alert.patientInstruction.email.body";
    static final String TEXT = "message.delivery.template.alert.patientInstruction.text";
    static final String TEXT_NO_NAME = "message.delivery.template.alert.patientInstruction.text.noName";

    private final Map<String, String> fields;
    private final Locale locale;

    PatientInstructionMessage(String labName, String patientFirstName, String instruction, String labContact,
            Locale locale) {
        this.fields = Map.of("labName", PatientMessageText.orEmpty(labName), "patientFirstName",
                PatientMessageText.orEmpty(patientFirstName), "instruction", PatientMessageText.orEmpty(instruction),
                "labContact", PatientMessageText.orEmpty(labContact));
        this.locale = locale;
    }

    String emailSubject() {
        return hasInstruction() ? PatientMessageText.email(MessageUtil.getMessage(EMAIL_SUBJECT, locale), fields)
                : null;
    }

    String emailBody() {
        return hasInstruction() ? PatientMessageText.email(MessageUtil.getMessage(EMAIL_BODY, locale), fields) : null;
    }

    /**
     * The text message. A patient with no first name is not greeted by an empty
     * one: the text then names only the laboratory.
     */
    String text() {
        if (!hasInstruction()) {
            return null;
        }
        String key = fields.get("patientFirstName").isEmpty() ? TEXT_NO_NAME : TEXT;
        return PatientMessageText.text(MessageUtil.getMessage(key, locale), fields);
    }

    private boolean hasInstruction() {
        return !fields.get("instruction").isEmpty();
    }
}
