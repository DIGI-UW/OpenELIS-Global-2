package org.openelisglobal.liquibase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.LinkedHashMap;
import java.util.Map;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.Test;
import org.openelisglobal.IsolatedDatabase;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * OGC-1738: the TB setup ships in the {@code ci_TB} Liquibase context, written
 * against {@code localization.english} and {@code localization.french}, which
 * 3.5.x.x moved to {@code localization_value} and dropped. Turning
 * {@code ci_TB} on for a database already past 3.5.x.x stopped the boot. The TB
 * setup it gets must be the one a fresh install with {@code ci_TB} gets, with
 * the localization table left in its current shape.
 */
@IsolatedDatabase
public class TbContextLiquibaseTest {

    private static final String CHANGELOG = "liquibase/base-changelog.xml";

    @Test
    public void tbContextTurnedOnAfterAnUpgradeGivesTheTbSetupOfAFreshTbInstall() throws Exception {
        Map<String, String> freshInstall;
        try (PostgreSQLContainer<?> postgres = database(); Connection connection = postgres.createConnection("")) {
            update(connection, "test,ci_TB");
            freshInstall = tbSetup(connection);
        }

        try (PostgreSQLContainer<?> postgres = database(); Connection connection = postgres.createConnection("")) {
            update(connection, "test");
            assertEquals("no TB setup before ci_TB is turned on", "0",
                    value(connection, "SELECT count(*) FROM information_schema.tables"
                            + " WHERE table_schema = 'clinlims' AND table_name = 'tb_method_test'"));

            update(connection, "test,ci_TB");

            assertEquals(freshInstall, tbSetup(connection));
            assertEquals("the localization table keeps its current shape", "0",
                    value(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'clinlims'"
                            + " AND table_name = 'localization' AND column_name IN ('english', 'french')"));
        }

        assertTrue("the TB methods are linked to tests: " + freshInstall,
                Integer.parseInt(freshInstall.get("method tests")) > 0);
        assertTrue("the TB tests have English names: " + freshInstall,
                freshInstall.get("TB test names en").contains("GeneXpert MTB/RIF"));
        assertEquals("the Classic Bacteriology report entry gives a reason the frontend can show",
                "reporting.design.pending", freshInstall.get("classic report hint"));
    }

    private static PostgreSQLContainer<?> database() {
        PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:14.4");
        postgres.withCopyFileToContainer(MountableFile.forClasspathResource("postgre-db-init"),
                "/docker-entrypoint-initdb.d");
        postgres.withEnv("POSTGRES_INITDB_ARGS", "--auth-host=md5");
        postgres.withDatabaseName("clinlims");
        postgres.withUsername("clinlims");
        postgres.withPassword("clinlims");
        postgres.start();
        return postgres;
    }

    private static void update(Connection connection, String contexts) throws Exception {
        Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        database.setDefaultSchemaName("clinlims");
        new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database).update(new Contexts(contexts));
    }

    /**
     * What the TB page and its reports read: the TB section's tests with their
     * English and French names, the method-to-test and method-to-panel links, the
     * TB observation types, the French name of the Sputum sample type and the hint
     * of the Classic Bacteriology report entry, which has no page.
     */
    private static Map<String, String> tbSetup(Connection connection) throws Exception {
        String tbTests = " FROM clinlims.test t JOIN clinlims.test_section s ON s.id = t.test_section_id"
                + " WHERE s.name = 'TB'";
        Map<String, String> setup = new LinkedHashMap<>();
        setup.put("TB tests", value(connection, "SELECT count(*)" + tbTests));
        setup.put("TB test names en",
                value(connection,
                        "SELECT string_agg(v.value, '|' ORDER BY v.value)" + tbTests.replace(" WHERE",
                                " JOIN clinlims.localization_value v ON v.localization_id = t.name_localization_id"
                                        + " AND v.locale = 'en' WHERE")));
        setup.put("TB test names fr",
                value(connection,
                        "SELECT string_agg(v.value, '|' ORDER BY v.value)" + tbTests.replace(" WHERE",
                                " JOIN clinlims.localization_value v ON v.localization_id = t.name_localization_id"
                                        + " AND v.locale = 'fr' WHERE")));
        setup.put("method tests", value(connection, "SELECT count(*) FROM clinlims.tb_method_test"));
        setup.put("method panels", value(connection, "SELECT count(*) FROM clinlims.tb_method_panel"));
        setup.put("TB observation types",
                value(connection,
                        "SELECT string_agg(type_name, '|' ORDER BY type_name) FROM clinlims.observation_history_type"
                                + " WHERE type_name LIKE 'Tb%'"));
        setup.put("Sputum fr",
                value(connection,
                        "SELECT string_agg(v.value, '|' ORDER BY v.value) FROM clinlims.type_of_sample ts"
                                + " JOIN clinlims.localization_value v ON v.localization_id = ts.name_localization_id"
                                + " AND v.locale = 'fr' WHERE ts.description = 'Sputum'"));
        setup.put("classic report hint", value(connection,
                "SELECT tool_tip_key FROM clinlims.menu WHERE element_id = 'menu_report_microbiology_classic'"));
        return setup;
    }

    private static String value(Connection connection, String sql) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            result.next();
            return result.getString(1);
        }
    }
}
