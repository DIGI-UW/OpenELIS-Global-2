package org.openelisglobal.common.management.labunit;

import java.util.List;
import java.util.Map;

/**
 * OGC-189 M5b: request/response contracts for Lab Units Import/Export.
 *
 * <p>
 * Lab units ({@code test_section}) have no {@code code} column, so import
 * matches existing units case-insensitively by fallback-locale name. A preview
 * evaluates every row against the current database state without writing
 * anything.
 */
public final class LabUnitImportExportApi {

    private LabUnitImportExportApi() {
    }

    // test_section column limits (mirrored from LabUnitManagementRestController)
    public static final int NAME_MAX_LENGTH = 20;
    public static final int DESCRIPTION_MAX_LENGTH = 60;

    public static final String EXPORT_FORMAT_NAME = "openelis-lab-units";
    public static final int EXPORT_FORMAT_VERSION = 1;

    public static final String FORMAT_JSON = "json";
    public static final String FORMAT_CSV = "csv";

    public static final String SCOPE_CONFIG = "config";
    public static final String SCOPE_WITH_TESTS = "with_tests";
    public static final String SCOPE_FULL = "full";

    public static final String MODE_CREATE_ONLY = "create_only";
    public static final String MODE_UPDATE_ONLY = "update_only";
    public static final String MODE_BOTH = "both";

    public static final String OUTCOME_NEW = "new";
    public static final String OUTCOME_UPDATED = "updated";
    public static final String OUTCOME_UNCHANGED = "unchanged";
    public static final String OUTCOME_SKIPPED = "skipped";
    public static final String OUTCOME_REJECTED = "rejected";

    public static final String COUNT_SKIPPED_TESTS = "skippedTests";

    public record ExportTestRef(String id, String name, String description, String domain, Boolean isActive,
            Boolean orderable) {
    }

    public record ExportLabUnit(String name, Map<String, String> names, String description, String domain,
            Boolean isActive, Boolean isExternal, Integer sortOrder, Boolean requireTrackedMedia,
            String gramStainTestName, List<ExportTestRef> tests) {
    }

    public record ExportDocument(String format, int version, String scope, String exportedAt,
            List<ExportLabUnit> labUnits) {
    }

    public record FieldDiff(String field, String oldValue, String newValue) {
    }

    public record SkippedTest(String name, String reason) {
    }

    public record PlanRow(int line, String name, String domain, String outcome, String existingId, String reason,
            List<FieldDiff> diffs, List<String> testsToAssign, List<SkippedTest> skippedTests) {
    }

    public record ImportPlan(String mode, boolean applied, Map<String, Integer> counts, List<PlanRow> rows,
            List<String> errors) {
    }

    public static boolean isValidMode(String mode) {
        return MODE_CREATE_ONLY.equals(mode) || MODE_UPDATE_ONLY.equals(mode) || MODE_BOTH.equals(mode);
    }

    public static boolean isValidScope(String scope) {
        return SCOPE_CONFIG.equals(scope) || SCOPE_WITH_TESTS.equals(scope) || SCOPE_FULL.equals(scope);
    }

    public static boolean isValidFormat(String format) {
        return FORMAT_JSON.equals(format) || FORMAT_CSV.equals(format);
    }
}
