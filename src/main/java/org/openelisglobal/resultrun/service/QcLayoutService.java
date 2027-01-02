package org.openelisglobal.resultrun.service;

import java.util.List;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.resultrun.form.QcLayoutForm;
import org.openelisglobal.resultrun.form.QcLayoutOption;

/**
 * Named QC layouts (OGC-1200 FR-I5, FR-I6): kept on Workplan Configuration,
 * offered when a batch of one of their tests is created, and used to lay its
 * run out instead of the test's placement rules. Refusals are
 * {@link IllegalArgumentException}s whose message says what to change.
 */
public interface QcLayoutService {

    /** Every layout, active or not, by name. */
    List<QcLayoutForm> getAll();

    /** Saves a new layout, or the layout of {@code form.id()}. */
    QcLayoutForm save(QcLayoutForm form, String sysUserId);

    /**
     * Deactivates or reactivates a layout; a layout is never deleted. A layout
     * comes back only while no other active layout is the default of one of the
     * tests it is the default of.
     */
    QcLayoutForm setActive(Long id, boolean active, String sysUserId);

    /**
     * The active layouts a batch of the test in the lab unit can be laid out by.
     */
    List<QcLayoutOption> optionsFor(String testId, String testSectionId);

    /**
     * How many samples a batch laid out by the layout holds, after checking that
     * the layout is active, belongs to the batch's lab unit and applies to its one
     * test.
     */
    int samplePlacesForBatch(Long layoutId, List<String> testIds, String testSectionId);

    /** How many of the layout's slots hold a sample, active or not. */
    int samplePlaces(Long layoutId);

    /** The active tests of a lab unit a layout can apply to, by name. */
    List<IdValuePair> testsOf(String testSectionId);

    /** The layout's name, or null when there is none. */
    String nameOf(Long layoutId);
}
