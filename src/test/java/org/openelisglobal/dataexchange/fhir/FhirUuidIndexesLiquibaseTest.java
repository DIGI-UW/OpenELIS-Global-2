package org.openelisglobal.dataexchange.fhir;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;

/**
 * #5312: the test database is built by the same Liquibase changelog as a real
 * upgrade, so each clinical table must come out of it with a valid B-tree index
 * on fhir_uuid.
 */
public class FhirUuidIndexesLiquibaseTest extends BaseWebContextSensitiveTest {

    private static final List<String> TABLES = List.of("analysis", "result", "sample", "sample_item", "patient");

    @Test
    public void eachClinicalTableHasAValidBtreeIndexOnFhirUuid() {
        for (String table : TABLES) {
            String index = "idx_" + table + "_fhir_uuid";
            List<String> definitions = jdbcTemplate.queryForList(
                    "SELECT indexdef FROM pg_indexes WHERE schemaname = 'clinlims' AND indexname = ?", String.class,
                    index);
            assertEquals(index, List.of("CREATE INDEX " + index + " ON clinlims." + table + " USING btree (fhir_uuid)"),
                    definitions);

            List<Boolean> valid = jdbcTemplate.queryForList("SELECT i.indisvalid FROM pg_index i"
                    + " JOIN pg_class c ON c.oid = i.indexrelid JOIN pg_namespace n ON n.oid = c.relnamespace"
                    + " WHERE n.nspname = 'clinlims' AND c.relname = ?", Boolean.class, index);
            assertEquals(index + " must be valid", List.of(Boolean.TRUE), valid);
        }
    }
}
