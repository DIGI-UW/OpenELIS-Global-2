package org.openelisglobal.resultrun.valueholder;

/**
 * What a planned position of a workplan run holds (OGC-1200 FR-I2): one of the
 * batch's samples, or a blank, a control or a duplicate placed among them.
 */
public enum RunPositionKind {
    SAMPLE, BLANK, CONTROL, DUPLICATE;

    /** Whether the position is a QC row rather than a sample. */
    public boolean isQc() {
        return this != SAMPLE;
    }
}
