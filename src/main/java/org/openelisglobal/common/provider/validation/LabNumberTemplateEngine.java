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
    private static final Pattern LITERAL = Pattern.compile("[A-Za-z0-9._-]*");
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
        return fill(template, prefix, date, seq);
    }

    /**
     * The key the sequence for a date is counted under: the template filled in for
     * the prefix and date, with the sequence left as {@code {SEQ}}. Numbers whose
     * template has a year start again from one each year, those with a month each
     * month, and those with a day each day; a template without a date counts on.
     *
     * @throws IllegalArgumentException when the template is invalid or the date is
     *                                  missing
     */
    public static String sequenceKey(String template, String prefix, LocalDate date) {
        requireValid(template);
        if (date == null) {
            throw new IllegalArgumentException("The date must not be null");
        }
        return fill(template, prefix, date, null);
    }

    /**
     * Builds a pattern that matches the numbers a valid template generates for the
     * given prefix, for any date and sequence number. Use
     * {@code pattern.matcher(labNumber).matches()}.
     *
     * @throws IllegalArgumentException when the template is invalid
     */
    public static Pattern toRegex(String template, String prefix) {
        return toRegex(template, prefix, null);
    }

    /**
     * Builds a pattern that matches the numbers a valid template generates for the
     * given prefix in the year of the given date, for any sequence number. Only
     * {@code {YYYY}} and {@code {YY}} are tied to the date; {@code {MM}} and
     * {@code {DD}} accept any month and day, so a number printed on a label before
     * midnight is still accepted the next day, as the site-year format only
     * compares the year. With a {@code null} date it matches any date.
     *
     * @throws IllegalArgumentException when the template is invalid
     */
    public static Pattern toRegex(String template, String prefix, LocalDate date) {
        requireValid(template);
        String safePrefix = prefix == null ? "" : prefix;

        StringBuilder regex = new StringBuilder();
        int literalStart = 0;
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            appendQuoted(regex, template.substring(literalStart, matcher.start()));
            literalStart = matcher.end();
            String name = matcher.group(1);
            if (date != null && ("YYYY".equals(name) || "YY".equals(name))) {
                appendQuoted(regex, formatDatePart(name, date));
                continue;
            }
            switch (name) {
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

    /**
     * Fills in a valid template. A {@code null} sequence is left as {@code {SEQ}}.
     */
    private static String fill(String template, String prefix, LocalDate date, Long seq) {
        String safePrefix = prefix == null ? "" : prefix;
        StringBuilder result = new StringBuilder();
        int literalStart = 0;
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            result.append(template, literalStart, matcher.start());
            literalStart = matcher.end();
            String name = matcher.group(1);
            if ("PREFIX".equals(name)) {
                result.append(safePrefix);
            } else if (SEQ.equals(name)) {
                result.append(seq == null ? "{SEQ}" : formatSeq(seq, parseWidth(matcher.group(2))));
            } else {
                result.append(formatDatePart(name, date));
            }
        }
        result.append(template, literalStart, template.length());
        return result.toString();
    }

    private static String formatDatePart(String name, LocalDate date) {
        return switch (name) {
        case "YYYY" -> String.format("%04d", date.getYear());
        case "YY" -> String.format("%02d", date.getYear() % 100);
        case "MM" -> String.format("%02d", date.getMonthValue());
        case "DD" -> String.format("%02d", date.getDayOfMonth());
        default -> throw new IllegalStateException("Unexpected token {" + name + "}");
        };
    }

    private static void requireValid(String template) {
        String error = validateTemplate(template);
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
    }

    /**
     * Text between tokens may hold letters, digits and {@code - _ .}: lab numbers
     * are refused elsewhere when they hold characters such as {@code / ( ) $ +}.
     */
    private static String checkLiteral(String literal) {
        if (literal.indexOf('{') >= 0 || literal.indexOf('}') >= 0) {
            return "Unknown token or stray brace in \"" + literal + "\"";
        }
        if (!LITERAL.matcher(literal).matches()) {
            return "The template text \"" + literal + "\" may hold only letters, digits and - _ .";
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
