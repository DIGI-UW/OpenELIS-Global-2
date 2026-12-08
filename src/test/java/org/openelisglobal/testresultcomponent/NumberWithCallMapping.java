package org.openelisglobal.testresultcomponent;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * An instrument mapping whose main record of a test carries a number and a
 * call, as a GeneXpert viral load is mapped: the number lands on the test's
 * primary component, the call on another component, whose answers are not
 * detected (the normal one) and detected.
 */
public final class NumberWithCallMapping {

    public static final String NOT_DETECTED = "97811";
    public static final String DETECTED = "97812";

    private static final String ANALYZER_ID = "97801";

    private NumberWithCallMapping() {
    }

    /**
     * @param inForce whether the instrument uses this mapping revision; one it does
     *                not use is a draft
     */
    public static void add(JdbcTemplate jdbc, String testId, String callComponentId, boolean inForce) {
        jdbc.update("INSERT INTO clinlims.analyzer (id, name, is_active, last_updated) VALUES (CAST(? AS numeric),"
                + " 'Number and call 97801', true, NOW())", ANALYZER_ID);
        jdbc.update(
                "INSERT INTO clinlims.analyzer_mapping (id, analyzer_id, revision_number, profile_id,"
                        + " profile_revision, profile_fingerprint, mapping_fingerprint, created_by) VALUES (CAST(? AS"
                        + " numeric), CAST(? AS numeric), 1, 'site.number-call-97801', 1, ?, ?, '1')",
                ANALYZER_ID, ANALYZER_ID, "sha256:" + "a".repeat(64), "sha256:" + "b".repeat(64));
        jdbc.update("INSERT INTO clinlims.analyzer_mapping_test (mapping_id, source_row_key, sub_identity,"
                + " mapping_state, origin, test_id, call_component_id, enabled) VALUES (CAST(? AS numeric), 'VL', '',"
                + " 'BOUND', 'DEFAULT', CAST(? AS numeric), ?, true)", ANALYZER_ID, testId, callComponentId);
        if (inForce) {
            jdbc.update("UPDATE clinlims.analyzer SET mapping_id = CAST(? AS numeric) WHERE id = CAST(? AS numeric)",
                    ANALYZER_ID, ANALYZER_ID);
        }
        jdbc.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated) VALUES"
                + " (97811, 'Not detected 97801', 'Y', NOW()), (97812, 'Detected 97801', 'Y', NOW())");
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, is_active, is_normal,"
                + " sort_order, component_id, lastupdated) VALUES (97811, CAST(? AS numeric), 'D', ?, true, true, 1, ?,"
                + " NOW()), (97812, CAST(? AS numeric), 'D', ?, true, false, 2, ?, NOW())", testId, NOT_DETECTED,
                callComponentId, testId, DETECTED, callComponentId);
    }

    /** Stores the call's answer on the call's result. */
    public static void storeCall(JdbcTemplate jdbc, String resultId, String answer) {
        jdbc.update("UPDATE clinlims.result SET result_type = 'D', value = ?, test_result_id = CAST(? AS numeric)"
                + " WHERE id = CAST(? AS numeric)", answer, answer, resultId);
    }
}
