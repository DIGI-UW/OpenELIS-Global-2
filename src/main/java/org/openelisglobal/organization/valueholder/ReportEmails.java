package org.openelisglobal.organization.valueholder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OGC-1506 FR-B1: an organization's report email addresses, kept in one column
 * separated by ";" (the separator the Locations import and export use).
 */
public final class ReportEmails {

    public static final String SEPARATOR = ";";

    private ReportEmails() {
    }

    /**
     * The addresses held in {@code stored}, trimmed, in order, each once (compared
     * without case); a comma or a space separates addresses as well as ";".
     */
    public static List<String> parse(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return distinct(Arrays.asList(stored.split("[;,\\s]+")));
    }

    /**
     * The addresses trimmed, blanks dropped and each kept once (compared without
     * case), in the order given.
     */
    public static List<String> distinct(List<String> addresses) {
        Map<String, String> kept = new LinkedHashMap<>();
        if (addresses != null) {
            for (String address : addresses) {
                if (address != null && !address.isBlank()) {
                    kept.putIfAbsent(address.trim().toLowerCase(Locale.ROOT), address.trim());
                }
            }
        }
        return new ArrayList<>(kept.values());
    }

    /** The addresses as stored, or null when there are none. */
    public static String join(List<String> addresses) {
        List<String> clean = distinct(addresses);
        return clean.isEmpty() ? null : String.join(SEPARATOR, clean);
    }
}
