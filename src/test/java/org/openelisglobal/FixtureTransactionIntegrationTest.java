package org.openelisglobal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.Test;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fixture replacement belongs to the test transaction, including cascading
 * deletes.
 */
@Transactional
public class FixtureTransactionIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private LocalizationService localizations;
    @Autowired
    private IStatusService statusService;
    private Map<String, Object> originalTranslations;
    private Map<String, Object> translationsWithProbe;
    private List<String> originalAddressParts;
    private Integer originalStatusCount;
    private String probeDescription;

    @BeforeTransaction
    public void snapshotOriginalTranslations() {
        originalTranslations = translationSnapshot();
        // Ensure baseline address parts exist if an earlier non-transactional suite
        // (e.g. under reversealphabetical order) replaced address_part before this
        // test.
        resyncSequence("clinlims.address_part_seq", "clinlims.address_part");
        for (String baselinePart : List.of("department", "commune", "village", "street")) {
            jdbcTemplate.update("INSERT INTO clinlims.address_part (id, part_name)"
                    + " SELECT nextval('clinlims.address_part_seq'), ?"
                    + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.address_part WHERE LOWER(part_name) = LOWER(?))",
                    baselinePart, baselinePart);
        }
        originalAddressParts = addressPartNames();
        originalStatusCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.status_of_sample",
                Integer.class);
        // An owned sentinel makes this test meaningful even after a legacy suite
        // has already replaced some of the original seed rows.
        probeDescription = "Fixture rollback " + UUID.randomUUID();
        Localization probe = new Localization();
        probe.setDescription(probeDescription);
        probe.setLocalizedValue("en", probeDescription);
        probe.setSysUserId(TEST_SYS_USER_ID);
        localizations.insert(probe);
        translationsWithProbe = translationSnapshot();
    }

    @Test
    public void fixtureIsVisibleToRealServicesWithoutCommittingOverTheOriginalRecords() throws Exception {
        executeDataSetWithStateManagement("testdata/localization.xml");
        assertEquals("Hello", localizations.get("1").getEnglish());
        assertEquals("Bonjour", localizations.get("1").getFrench());
        assertEquals(Integer.valueOf(3),
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM localization", Integer.class));
    }

    @Test
    public void cleanupAndSubsequentServiceWritesShareTheFixtureTransaction() throws Exception {
        executeDataSetWithStateManagement("testdata/localization.xml");
        cleanRowsInCurrentConnection(new String[] { "localization" });
        assertEquals(Integer.valueOf(0),
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM localization", Integer.class));

        Localization replacement = new Localization();
        replacement.setDescription("Replacement owned by the rollback transaction");
        replacement.setEnglish("Replacement");
        replacement.setSysUserId(TEST_SYS_USER_ID);
        String id = localizations.insert(replacement);
        assertEquals("Replacement", localizations.get(id).getEnglish());
        assertEquals(Integer.valueOf(1),
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM localization", Integer.class));
        // The common @AfterTransaction assertion verifies that cleanup and the
        // replacement both rolled back, preserving the pre-test records exactly.
    }

    @Test
    public void cleanStatusOfSampleInTransaction_restoresExternalOrderStatusesAndRollsBackSafely() throws Exception {
        executeDataSetWithStateManagement("testdata/result.xml");
        cleanRowsInCurrentConnection(new String[] { "status_of_sample" });

        assertEquals("cleanRowsInCurrentConnection must restore all 5 EXTERNAL_ORDER rows", Integer.valueOf(5),
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM clinlims.status_of_sample WHERE status_type = 'EXTERNAL_ORDER'",
                        Integer.class));
        for (ExternalOrderStatus status : ExternalOrderStatus.values()) {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM clinlims.status_of_sample WHERE status_type = 'EXTERNAL_ORDER' AND name = ?",
                    Integer.class, status.name());
            assertEquals("Expected one row for " + status, Integer.valueOf(1), count);
            String cachedId = statusService.getStatusID(status);
            assertNotNull("Cached ID missing after cleanup for " + status, cachedId);
            assertTrue("Cached ID was -1 after cleanup for " + status, !"-1".equals(cachedId));
        }
        Long maxId = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM clinlims.status_of_sample",
                Long.class);
        Long seqLastValue = jdbcTemplate.queryForObject("SELECT last_value FROM clinlims.status_of_sample_seq",
                Long.class);
        assertTrue("status_of_sample_seq (" + seqLastValue + ") must not trail MAX(id) (" + maxId + ")",
                seqLastValue >= maxId);
    }

    @Test
    public void addressPartFixtureRollsBackWithoutWipingBaselineParts() throws Exception {
        executeDataSetWithStateManagement("testdata/address-part.xml");

        assertEquals(Integer.valueOf(3),
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.address_part", Integer.class));
        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM clinlims.address_part WHERE LOWER(part_name) = 'department'", Integer.class));
        // @AfterTransaction verifies committed address_part rows (including department,
        // commune, village, street) survive rollback.
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void standaloneCleanupCommitsItsOwnTransaction() throws Exception {
        String table = createOwnedCleanupTable();
        try {
            cleanRowsInCurrentConnection(new String[] { table });
            // No test transaction: this independent read observes the commit.
            assertEquals(Integer.valueOf(0),
                    jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        } finally {
            jdbcTemplate.execute("DROP TABLE " + table);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void standaloneCleanupRollsBackAllTablesIfAnyCleanupFails() throws Exception {
        String table = createOwnedCleanupTable();
        try {
            try {
                cleanRowsInCurrentConnection(new String[] { table, table + "_missing" });
                fail("The absent second table must fail cleanup");
            } catch (SQLException expected) {
                assertEquals("42P01", expected.getSQLState());
            }
            assertEquals("The successful first cleanup must also roll back", Integer.valueOf(3),
                    jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        } finally {
            jdbcTemplate.execute("DROP TABLE " + table);
        }
    }

    private String createOwnedCleanupTable() {
        // Own the entire table so committed cleanup never destroys application seeds
        // or another suite's data. PostgreSQL DDL here belongs only to the test DB.
        String table = "fixture_cleanup_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.execute("CREATE TABLE " + table + " (id INTEGER PRIMARY KEY)");
        jdbcTemplate.update("INSERT INTO " + table + " (id) VALUES (1), (2), (3)");
        return table;
    }

    @AfterTransaction
    public void originalTranslationsSurviveRollback() {
        try {
            assertEquals("Fixture replacement must roll back with the test, including dependent translations",
                    translationsWithProbe, translationSnapshot());
        } finally {
            localizations.getAllMatching("description", probeDescription).forEach(row -> {
                row.setSysUserId(TEST_SYS_USER_ID);
                localizations.delete(row);
            });
        }
        assertEquals("Remove only the sentinel owned by this check", originalTranslations, translationSnapshot());
        assertEquals("Transactional fixture load must roll back address_part completely", originalAddressParts,
                addressPartNames());
        for (String baselinePart : List.of("department", "commune", "village", "street")) {
            assertTrue("Baseline address_part missing after rollback: " + baselinePart,
                    originalAddressParts.contains(baselinePart));
        }
        assertEquals("Transactional status_of_sample cleanup must roll back completely", originalStatusCount,
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.status_of_sample", Integer.class));
        for (ExternalOrderStatus status : ExternalOrderStatus.values()) {
            String cachedId = statusService.getStatusID(status);
            assertNotNull("Cached ID missing after rollback for " + status, cachedId);
            assertTrue("Cached ID was -1 after rollback for " + status, !"-1".equals(cachedId));
        }
    }

    private List<String> addressPartNames() {
        return jdbcTemplate.queryForList("SELECT LOWER(part_name) FROM clinlims.address_part ORDER BY id",
                String.class);
    }

    private Map<String, Object> translationSnapshot() {
        return jdbcTemplate.queryForMap("SELECT " + "(SELECT COUNT(*) FROM localization) AS localizations, "
                + "(SELECT md5(string_agg(id::text || ':' || locale || ':' || value, '|' ORDER BY id)) "
                + "FROM localization_value) AS translations, " + "(SELECT COUNT(*) FROM test_section) AS lab_units, "
                + "(SELECT md5(string_agg(id::text || ':' || value, '|' ORDER BY id)) "
                + "FROM site_information WHERE tag = 'localization') AS configuration_references");
    }
}
