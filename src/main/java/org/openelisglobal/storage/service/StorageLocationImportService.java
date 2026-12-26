package org.openelisglobal.storage.service;

import java.io.Reader;
import java.util.List;

/** Imports storage paths from a CSV file. */
public interface StorageLocationImportService {
    List<String> COLUMNS = List.of("room", "room_code", "device", "device_code", "device_type", "shelf", "rack",
            "rack_code", "box", "box_code", "box_rows", "box_columns");

    /** Preview or apply the entire file in one transaction. */
    StorageLocationImportResult importLocations(Reader csv, boolean dryRun, String sysUserId);
}
