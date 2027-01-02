package org.openelisglobal.storage.service;

import java.util.List;

/** Outcome of importing or previewing a storage hierarchy. */
public record StorageLocationImportResult(boolean dryRun, boolean applied, int rowsRead, Counts created, int reused,
        List<RowError> errors, List<String> warnings) {

    /** Locations to create at each level, including when previewing. */
    public record Counts(int rooms, int devices, int shelves, int racks, int boxes) {
    }

    /** Row numbers include the header as row one. */
    public record RowError(int row, String column, String message) {
    }
}
