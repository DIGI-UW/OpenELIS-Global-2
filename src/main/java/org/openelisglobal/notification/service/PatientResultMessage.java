package org.openelisglobal.notification.service;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.openelisglobal.internationalization.MessageUtil;

/**
 * OGC-1506 FR-F3, FR-D2: the message that carries one test's result to a
 * patient who agreed to it at order entry, in the shipped "patient result" text
 * of the site's language. The fields are {@code [labName]},
 * {@code [patientFirstName]}, {@code [testName]}, {@code [result]} and
 * {@code [labContact]}; the patient's other names and identifiers never appear
 * (FR-D1). A line whose fields all render empty is left out, such as the
 * contact line when no lab contact is set. A result sent again after a
 * correction uses the "corrected" text, which says it replaces the earlier one.
 * An alert rule's instruction to the patient about the result goes inside the
 * message (FR-F6), in the "instruction with result" text, as
 * {@code [instruction]}.
 */
final class PatientResultMessage {

    static final String PREFIX = "message.delivery.template.result.";
    static final String CORRECTED_PREFIX = "message.delivery.template.result.corrected.";
    static final String INSTRUCTION_PREFIX = "message.delivery.template.alert.patientResult.";
    static final String CORRECTED_INSTRUCTION_PREFIX = "message.delivery.template.alert.patientResult.corrected.";
    private static final String INSTRUCTION = "instruction";

    private final Map<String, String> fields;
    private final Locale locale;
    private final boolean corrected;

    PatientResultMessage(String labName, String patientFirstName, String testName, String result, String labContact,
            Locale locale) {
        this(Map.of("labName", PatientMessageText.orEmpty(labName), "patientFirstName",
                PatientMessageText.orEmpty(patientFirstName), "testName", PatientMessageText.orEmpty(testName),
                "result", PatientMessageText.orEmpty(result), "labContact", PatientMessageText.orEmpty(labContact)),
                locale, false);
    }

    private PatientResultMessage(Map<String, String> fields, Locale locale, boolean corrected) {
        this.fields = fields;
        this.locale = locale;
        this.corrected = corrected;
    }

    /** The same result, as a correction of one the patient already received. */
    PatientResultMessage asCorrection() {
        return new PatientResultMessage(fields, locale, true);
    }

    /**
     * The same result carrying an alert rule's instruction to the patient. A blank
     * instruction leaves the message as it was.
     */
    PatientResultMessage withInstruction(String instruction) {
        String text = PatientMessageText.orEmpty(instruction);
        if (text.isEmpty()) {
            return this;
        }
        Map<String, String> withInstruction = new HashMap<>(fields);
        withInstruction.put(INSTRUCTION, text);
        return new PatientResultMessage(Map.copyOf(withInstruction), locale, corrected);
    }

    private String prefix() {
        if (fields.containsKey(INSTRUCTION)) {
            return corrected ? CORRECTED_INSTRUCTION_PREFIX : INSTRUCTION_PREFIX;
        }
        return corrected ? CORRECTED_PREFIX : PREFIX;
    }

    String emailSubject() {
        return PatientMessageText.email(MessageUtil.getMessage(prefix() + "email.subject", locale), fields);
    }

    String emailBody() {
        return PatientMessageText.email(MessageUtil.getMessage(prefix() + "email.body", locale), fields);
    }

    /**
     * The text message. A patient with no first name is not greeted by an empty
     * one: the text then names only the laboratory.
     */
    String text() {
        String key = prefix() + (fields.get("patientFirstName").isEmpty() ? "text.noName" : "text");
        return PatientMessageText.text(MessageUtil.getMessage(key, locale), fields);
    }
}
