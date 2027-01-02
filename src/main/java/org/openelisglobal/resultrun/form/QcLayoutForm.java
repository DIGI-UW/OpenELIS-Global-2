package org.openelisglobal.resultrun.form;

import java.util.List;

/**
 * A named QC layout as Workplan Configuration shows and saves it (OGC-1200
 * FR-I5). {@code slots} lists only the blank, control and duplicate slots;
 * every other slot up to {@code capacity} holds a sample.
 */
public record QcLayoutForm(Long id, String name, String testSectionId, String testSectionName, Integer capacity,
        Boolean active, List<Slot> slots, List<LayoutTest> tests, Integer samplePlaces) {

    /**
     * A blank, a control of a level, or a duplicate of the sample in another slot
     * ({@code duplicateOfSlot}) or, when that is empty, of the next sample.
     */
    public record Slot(Integer slot, String kind, String controlLevel, Integer duplicateOfSlot) {
    }

    /** A test the layout applies to, and whether it is that test's default. */
    public record LayoutTest(String testId, String testName, Boolean isDefault) {
    }
}
