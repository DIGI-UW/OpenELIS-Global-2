package org.openelisglobal.clinicalfinding.service;

import java.util.List;
import java.util.Locale;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingPage;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingSelection;

/**
 * OGC-1686: the coded clinical findings an order carries, and the list they are
 * picked from (the {@value #CATEGORY} dictionary category, whose entries and
 * codes the dictionaries and answer-terminology catalog CSVs load).
 */
public interface ClinicalFindingService {

    String CATEGORY = "clinicalFindings";

    /** How far back a finding counts toward "seen here". */
    int SEEN_MONTHS = 12;

    /**
     * Finds list entries by name in any language, synonym or code, with case,
     * accents and punctuation ignored. Ranked: an exact code or name, then a name
     * that starts with the text, then a word that starts with it, then anywhere;
     * within each, the entries this lab recorded most in the last
     * {@value #SEEN_MONTHS} months first, then by name.
     *
     * @param seenOnly only entries recorded in the last {@value #SEEN_MONTHS}
     *                 months
     */
    ClinicalFindingPage search(String text, Locale locale, int page, int pageSize, boolean includeInactive,
            boolean seenOnly);

    /** The findings recorded on the order, in the order they were picked. */
    List<ClinicalFindingSelection> getForSample(String sampleId);

    /**
     * Makes the order's findings the given ones, in their order. A finding the
     * order already has keeps the code and text it was recorded with; a new one
     * from the list is recorded with the entry's code and its name in the locale. A
     * list entry id that is not a clinical finding is kept as the text it came
     * with.
     */
    void replaceForSample(String sampleId, List<ClinicalFindingSelection> selections, Locale locale, String sysUserId);

    /**
     * The findings an incoming order's reasons stand for: the list entry carrying a
     * reason's code, or, when the list holds none, the reason as sent.
     */
    List<ClinicalFindingSelection> fromReasons(List<CodeableConcept> reasons, Locale locale);

    /**
     * The order's findings as FHIR reason codes: each one's text, with its code
     * when its code system has a URI (a source with none, such as a lab's own
     * "ICD10", would be a bogus system, so that finding goes as text).
     */
    List<CodeableConcept> reasonsForSample(String sampleId);
}
