package org.openelisglobal.testalertrule.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.internationalization.MessageUtil;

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

    private static final Pattern FIELD = Pattern.compile("\\[(\\w+)\\]");

    private final Map<String, String> fields;
    private final Locale locale;

    PatientInstructionMessage(String labName, String patientFirstName, String instruction, String labContact,
            Locale locale) {
        this.fields = Map.of("labName", orEmpty(labName), "patientFirstName", orEmpty(patientFirstName), "instruction",
                orEmpty(instruction), "labContact", orEmpty(labContact));
        this.locale = locale;
    }

    String emailSubject() {
        return hasInstruction() ? render(MessageUtil.getMessage(EMAIL_SUBJECT, locale), "\n") : null;
    }

    String emailBody() {
        return hasInstruction() ? render(MessageUtil.getMessage(EMAIL_BODY, locale), "\n") : null;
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
        return render(MessageUtil.getMessage(key, locale), " ");
    }

    private boolean hasInstruction() {
        return !fields.get("instruction").isEmpty();
    }

    private String render(String template, String joiner) {
        List<String> lines = new ArrayList<>();
        for (String line : template.split("\n", -1)) {
            Matcher matcher = FIELD.matcher(line);
            StringBuilder rendered = new StringBuilder();
            boolean hasField = false;
            boolean anyFilled = false;
            while (matcher.find()) {
                String value = fields.get(matcher.group(1));
                if (value == null) {
                    matcher.appendReplacement(rendered, Matcher.quoteReplacement(matcher.group()));
                    continue;
                }
                hasField = true;
                anyFilled |= !value.isEmpty();
                matcher.appendReplacement(rendered, Matcher.quoteReplacement(value));
            }
            matcher.appendTail(rendered);
            if (!hasField || anyFilled) {
                lines.add(rendered.toString());
            }
        }
        if (" ".equals(joiner)) {
            return String.join(" ", lines.stream().map(String::strip).filter(line -> !line.isEmpty()).toList());
        }
        return String.join(joiner, lines).replaceAll("\n{3,}", "\n\n").strip();
    }

    private static String orEmpty(String value) {
        return GenericValidator.isBlankOrNull(value) ? "" : value.strip();
    }
}
