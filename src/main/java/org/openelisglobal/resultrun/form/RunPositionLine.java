package org.openelisglobal.resultrun.form;

/**
 * One planned position of a workplan run as the run view and the bench sheet
 * show it (OGC-1200 FR-I2, FR-I4): its place, what it holds (a sample, or a
 * blank, a control of a level or a duplicate of a sample) and, for a QC
 * position, whether its value is recorded and what it came to. A planned
 * duplicate with no parent waits for the technician's pick. Required says the
 * test's policy requires this kind on every run, so removing the last one
 * leaves it missing. A duplicate whose aliquot is made carries the aliquot's
 * number, {@code {labNo}-{n}.{m}}, and the address its label prints by (FR-I3).
 */
public record RunPositionLine(Long id, int position, String kind, String testId, String testName, String analysisId,
        String accession, String controlLevel, String parentAnalysisId, String parentAccession, boolean filled,
        String outcome, boolean required, String aliquotNumber, String aliquotLabel) {
}
