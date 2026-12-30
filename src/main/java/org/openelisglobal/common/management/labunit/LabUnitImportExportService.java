package org.openelisglobal.common.management.labunit;

import java.io.InputStream;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;

/**
 * OGC-189 M5b: export, non-mutating preview, and apply operations for Lab Units
 * (test sections).
 */
public interface LabUnitImportExportService {

    /** Exports managed lab units as JSON for scope: config, with_tests, or full. */
    String exportJson(String scope);

    /** Exports managed lab units as CSV for scope: config, with_tests, or full. */
    String exportCsv(String scope);

    /**
     * Evaluates an uploaded JSON or CSV file against current database state without
     * persisting any changes.
     */
    ImportPlan preview(InputStream in, String fileName, String mode);

    /**
     * Applies valid new/updated rows from an uploaded JSON or CSV file according to
     * the requested import mode (create_only, update_only, both). Rejected rows,
     * skipped rows, and missing test references are reported without aborting valid
     * rows.
     */
    ImportPlan apply(InputStream in, String fileName, String mode, String sysUserId);
}
