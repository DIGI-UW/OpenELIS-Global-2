package org.openelisglobal.notification.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.validator.GenericValidator;

/**
 * OGC-1506 FR-A13: renders the shipped texts sent to a patient. Fields are
 * written {@code [name]}; a field the text does not know is left as written. A
 * line whose fields all render empty is left out, such as a greeting with no
 * first name or a questions line with no lab contact. An email keeps its line
 * breaks, with at most one blank line in a row; a text message joins its lines
 * with a space.
 */
public final class PatientMessageText {

    private static final Pattern FIELD = Pattern.compile("\\[(\\w+)\\]");

    private PatientMessageText() {
    }

    /** The text as an email subject or body, keeping its lines. */
    public static String email(String template, Map<String, String> fields) {
        return String.join("\n", lines(template, fields)).replaceAll("\n{3,}", "\n\n").strip();
    }

    /** The text as a text message, its lines joined with a space. */
    public static String text(String template, Map<String, String> fields) {
        return String.join(" ",
                lines(template, fields).stream().map(String::strip).filter(line -> !line.isEmpty()).toList());
    }

    /** A blank or missing value as the empty string, otherwise stripped. */
    public static String orEmpty(String value) {
        return GenericValidator.isBlankOrNull(value) ? "" : value.strip();
    }

    private static List<String> lines(String template, Map<String, String> fields) {
        List<String> lines = new ArrayList<>();
        if (template == null) {
            return lines;
        }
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
        return lines;
    }
}
