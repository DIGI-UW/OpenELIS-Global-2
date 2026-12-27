package org.openelisglobal.clinicalfinding.bean;

/**
 * OGC-1686: one clinical findings list entry a search found: its name in the
 * user's language, the code it is recorded with, what the text matched (its
 * name, a synonym or a code, with the matched text), and how many orders named
 * it in the last 12 months.
 *
 * @param matchedOn NAME, SYNONYM or CODE
 */
public record ClinicalFindingMatch(String dictionaryId, String name, String code, String system, String matchedOn,
        String matchedText, long seenCount, boolean active) {
}
