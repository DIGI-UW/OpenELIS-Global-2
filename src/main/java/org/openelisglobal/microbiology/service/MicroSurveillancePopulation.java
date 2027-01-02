package org.openelisglobal.microbiology.service;

import java.util.List;

/**
 * Shared population policy for WHONET and future clinical surveillance
 * consumers.
 */
public final class MicroSurveillancePopulation {
    private MicroSurveillancePopulation() {
    }

    public static boolean whonetIncluded(String surveillanceUse, boolean environmental, boolean includeEnvironmental,
            boolean includeScreening, boolean surveySelected, boolean includeTagged) {
        if (environmental && !includeEnvironmental)
            return false;
        return switch (surveillanceUse == null ? "" : surveillanceUse) {
        case "INCLUDE" -> true;
        case "INCLUDE_TAGGED" -> includeTagged;
        case "SCREENING" -> includeScreening;
        case "SURVEY" -> surveySelected;
        default -> false;
        };
    }

    public static boolean clinicalSurveillance(String purpose, boolean environmental, boolean external) {
        return !environmental && !external && "DIAGNOSTIC".equals(purpose);
    }

    public static boolean excludedCulture(String track, List<String> outcomes, boolean receivedIsolate) {
        return (!receivedIsolate && outcomes.isEmpty())
                || ("TB".equalsIgnoreCase(track) && outcomes.contains("CONTAMINATED"));
    }
}
