package org.openelisglobal.resultrun.form;

/**
 * A blank, control or duplicate position added to a workplan run by hand
 * (OGC-1200 FR-I2): its test, its control level (controls) or the sample it
 * repeats (duplicates; left out for the technician to pick when recording), and
 * where it goes (left out to go last). Also carries the new place of a moved
 * position.
 */
public record RunPositionForm(String kind, String testId, String controlLevel, String parentAnalysisId,
        Integer position) {
}
