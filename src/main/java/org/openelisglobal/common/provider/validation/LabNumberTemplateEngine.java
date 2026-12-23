package org.openelisglobal.common.provider.validation;

import java.time.LocalDate;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds lab numbers from a template an administrator writes, such as
 * {@code {PREFIX}-{YYYY}-{SEQ:5}}, which gives {@code LAB-2026-00007}.
 *
 * <p>
 * Tokens: {@code {PREFIX}}, {@code {YYYY}}, {@code {YY}}, {@code {MM}},
 * {@code {DD}} and exactly one {@code {SEQ:N}}, where N is the number of
 * sequence digits, from 1 to 10. Any other text is copied as it is.
 *
 * <p>
 * The administrator never writes a regular expression. {@link #toRegex} builds
 * one from the template, quoting the literal text, so a template cannot produce
 * a pattern that backtracks badly.
 *
 * <p>
 * The date is a parameter rather than read from the clock, so the result
 * depends only on the arguments.
 */
public final class LabNumberTemplateEngine {

    public static final int MIN_SEQ_DIGITS = 1;
    public static final int MAX_SEQ_DIGITS = 10;

    private static final Pattern TOKEN = Pattern.compile("\\{([A-Z]+)(?::(\\d+))?\\}");
    private static final Set<String> DATE_AND_PREFIX_TOKENS = Set.of("PREFIX", "YYYY", "YY", "MM", "DD");
    private static final String SEQ = "SEQ";

    private LabNumberTemplateEngine() {
    }

    /**
     * Checks a template.
     *
     * @return a message describing the first problem found, or {@code null} when
     *         the template is valid
     */
    public static String validateTemplate(String template) {
        if (template == null || template.isBlank()) {
            return "The template must not be empty";
        }
        int seqCount = 0;
        int literalStart = 0;
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            String literalError = checkLiteral(template.substring(literalStart, matcher.start()));
            if (literalError != null) {
                return literalError;
            }
            literalStart = matcher.end();

            String name = matcher.group(1);
            String digits = matcher.group(2);
            if (SEQ.equals(name)) {
                if (digits == null) {
                    return "{SEQ} needs a number of digits, for example {SEQ:5}";
                }
                int width = parseWidth(digits);
                if (width < MIN_SEQ_DIGITS || width > MAX_SEQ_DIGITS) {
                    return "{SEQ:N} needs N from " + MIN_SEQ_DIGITS + " to " + MAX_SEQ_DIGITS;
                }
                seqCount++;
            } else if (DATE_AND_PREFIX_TOKENS.contains(name)) {
                if (digits != null) {
                    return "{" + name + "} does not take a number";
                }
            } else {
                return "Unknown token {" + name + "}";
            }
        }
        String literalError = checkLiteral(template.substring(literalStart));
        if (literalError != null) {
            return literalError;
        }
        if (seqCount == 0) {
            return "The template needs a {SEQ:N} token";
        }
        if (seqCount > 1) {
            return "The template can have only one {SEQ:N} token";
        }
        return null;
    }

    /**
     * Builds a lab number from a valid template.
     *
     * @param seq    the sequence number, from 0 up to the largest number that fits
     *               in the template's {@code {SEQ:N}} digits
     * @param prefix the value for {@code {PREFIX}}; {@code null} is treated as
     *               empty
     * @param date   the date the number is for
     * @throws IllegalArgumentException when the template is invalid, the date is
     *                                  missing, or the sequence number does not fit
     */
    public static String generate(String template, long seq, String prefix, LocalDate date) {
        requireValid(template);
        if (date == null) {
            throw new IllegalArgumentException("The date must not be null");
        }
        if (seq < 0) {
            throw new IllegalArgumentException("The sequence number must not be negative");
        }
        String safePrefix = prefix == null ? "" : prefix;

        StringBuilder result = new StringBuilder();
        int literalStart = 0;
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            result.append(template, literalStart, matcher.start());
            literalStart = matcher.end();
            switch (matcher.group(1)) {
            case "PREFIX" -> result.append(safePrefix);
            case "YYYY" -> result.append(String.format("%04d", date.getYear()));
            case "YY" -> result.append(String.format("%02d", date.getYear() % 100));
            case "MM" -> result.append(String.format("%02d", date.getMonthValue()));
            case "DD" -> result.append(String.format("%02d", date.getDayOfMonth()));
            case SEQ -> result.append(formatSeq(seq, parseWidth(matcher.group(2))));
            default -> throw new IllegalStateException("Unexpected token " + matcher.group());
            }
        }
        result.append(template, literalStart, template.length());
        return result.toString();
    }

    /**
     * Builds a pattern that matches the numbers a valid template generates for the
     * given prefix, for any date and sequence number. Use
     * {@code pattern.matcher(labNumber).matches()}.
     *
     * @throws IllegalArgumentException when the template is invalid
     */
    public static Pattern toRegex(String template, String prefix) {
        requireValid(template);
        String safePrefix = prefix == null ? "" : prefix;

        StringBuilder regex = new StringBuilder();
        int literalStart = 0;
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            appendQuoted(regex, template.substring(literalStart, matcher.start()));
            literalStart = matcher.end();
            switch (matcher.group(1)) {
            case "PREFIX" -> appendQuoted(regex, safePrefix);
            case "YYYY" -> regex.append("\\d{4}");
            case "YY" -> regex.append("\\d{2}");
            case "MM" -> regex.append("(?:0[1-9]|1[0-2])");
            case "DD" -> regex.append("(?:0[1-9]|[12]\\d|3[01])");
            case SEQ -> regex.append("\\d{").append(parseWidth(matcher.group(2))).append('}');
            default -> throw new IllegalStateException("Unexpected token " + matcher.group());
            }
        }
        appendQuoted(regex, template.substring(literalStart));
        return Pattern.compile(regex.toString());
    }

    private static void requireValid(String template) {
        String error = validateTemplate(template);
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
    }

    private static String checkLiteral(String literal) {
        if (literal.indexOf('{') >= 0 || literal.indexOf('}') >= 0) {
            return "Unknown token or stray brace in \"" + literal + "\"";
        }
        return null;
    }

    private static int parseWidth(String digits) {
        // more than two digits is always out of range, and would overflow a long
        // read
        return digits.length() > 2 ? Integer.MAX_VALUE : Integer.parseInt(digits);
    }

    private static String formatSeq(long seq, int width) {
        String digits = Long.toString(seq);
        if (digits.length() > width) {
            throw new IllegalArgumentException("Sequence number " + seq + " does not fit in " + width + " digits");
        }
        return "0".repeat(width - digits.length()) + digits;
    }

    private static void appendQuoted(StringBuilder regex, String literal) {
        if (!literal.isEmpty()) {
            regex.append(Pattern.quote(literal));
        }
    }
}
