package org.openelisglobal.resultrun.form;

import java.util.List;

/**
 * A QC layout a batch of a test can be laid out by (OGC-1200 FR-I6), with the
 * kinds the test's QC policy requires that the layout places none of.
 */
public record QcLayoutOption(Long id, String name, int capacity, int samplePlaces, boolean isDefault,
        List<String> missingRequired) {
}
