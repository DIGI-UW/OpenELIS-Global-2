package org.openelisglobal.compliance.service;

import java.util.List;
import org.openelisglobal.sample.valueholder.Sample;

public interface ComplianceEvaluationService {

    /**
     * Evaluate all results for a sample against its linked compliance standard.
     * Returns null if no standard is linked or no results exist.
     */
    ComplianceEvaluationResult evaluate(Sample sample);

    /**
     * Whether the order still has a test waiting for a result or for validation
     * (OGC-552, OGC-1620): every test that was not cancelled must be validated and
     * released before a certificate is offered.
     */
    boolean awaitsValidation(Sample sample);

    /** How many tests the order has, not counting cancelled ones. */
    int orderedTestCount(Sample sample);

    /**
     * Every validated result of the order, sample by sample (OGC-1617), with the
     * guideline value and status of each linked standard that sets a limit for the
     * test, one line per such standard. A test no standard covers is listed once
     * with an empty guideline.
     */
    List<EnvironmentalReportRow> reportRows(Sample sample);

    /**
     * The order's samples in order, each with the tests requested on it named once,
     * cancelled tests left out (OGC-1757).
     */
    List<EnvironmentalReportSample> requestedSamples(Sample sample);

    /**
     * When the laboratory received the order: the earliest "received at lab" time
     * recorded on its samples, or the order's own received time when no sample has
     * one (OGC-1757). Environmental order entry records the time per sample; the
     * order's time is only the moment the entry form was opened.
     */
    java.sql.Timestamp receivedAt(Sample sample);

    /**
     * A collection condition picked from a dictionary list (collection method,
     * weather), which the order stores as the entry's text, read as the entry's
     * label in the reader's language (OGC-1757). A value no entry of the list
     * matches, typed or since renamed, reads as stored.
     */
    String dictionaryLabel(String categoryName, String storedEntry);
}
