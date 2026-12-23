package org.openelisglobal.testmethod;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.IsolatedDatabase;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * #3481: on a database that already has methods and links, the migration names
 * each method's source, gives every method a code, keeps codes already set, and
 * adds the per-method range table with its rules.
 */
@IsolatedDatabase
public class MethodSourceAndRangesLiquibaseTest {

    private static final String CHANGE_LOG = "liquibase/3.6.x.x/072-method-source-and-ranges.xml";

    private static final int CHANGE_SETS = 5;

    private PostgreSQLContainer<?> postgres;
    private Connection connection;
    private Liquibase changelog;
    private String testId;

    @Before
    public void startWithExistingData() throws Exception {
        postgres = new PostgreSQLContainer<>("postgres:14.4");
        postgres.withCopyFileToContainer(MountableFile.forClasspathResource("postgre-db-init"),
                "/docker-entrypoint-initdb.d");
        postgres.withEnv("POSTGRES_INITDB_ARGS", "--auth-host=md5");
        postgres.withDatabaseName("clinlims").withUsername("clinlims").withPassword("clinlims");
        postgres.start();
        connection = postgres.createConnection("");
        changelog("liquibase/3.5.x.x/039-test-method-links.xml").update(new Contexts("test"));
        changelog("liquibase/3.5.x.x/044-test-method-indexes.xml").update(new Contexts("test"));

        execute("UPDATE clinlims.method SET code = 'PCR_OLD' WHERE id = 31");
        execute("INSERT INTO clinlims.method (id, name, description, code) VALUES (900, 'Taken', 'd', 'STAIN')");
        execute("INSERT INTO clinlims.method (id, name, description) VALUES (901, '?', 'd'), (902, '!', 'd'),"
                + " (903, 'Rapid (blood) test A', 'd')");
        testId = text("SELECT min(id) FROM clinlims.test");
        execute("INSERT INTO clinlims.test_method (id, test_id, method_id, effective_date) VALUES ('link', " + testId
                + ", 31, '2026-01-01')");

        changelog = changelog(CHANGE_LOG);
        changelog.update(new Contexts("test"));
    }

    @After
    public void stop() throws Exception {
        if (connection != null) {
            connection.close();
        }
        if (postgres != null) {
            postgres.stop();
        }
    }

    @Test
    public void existingRowsGetTheirSourceAndCode() throws Exception {
        assertEquals("MANUAL", text("SELECT string_agg(name, ',') FROM clinlims.method WHERE source = 'MANUAL'"));
        assertEquals("0", text("SELECT count(*) FROM clinlims.method WHERE source NOT IN ('MANUAL', 'USER')"));
        assertEquals("USER_ADDED", text("SELECT source FROM clinlims.test_method WHERE id = 'link'"));

        assertEquals("0", text("SELECT count(*) FROM clinlims.method WHERE code IS NULL"));
        assertEquals("a code already set is kept", "PCR_OLD", codeOf(31));
        assertEquals("EIA", codeOf(1));
        assertEquals("HPLC", codeOf(36));
        assertEquals("AUTO", codeOf(3));
        assertEquals("MANUAL", codeOf(4));
        assertEquals("DIANE-TEST", codeOf(27));
        assertEquals("DNA-SEQ", codeOf(37));
        assertEquals("HIV-KIT", codeOf(5));
        assertEquals("SYPHILIS-KIT", codeOf(6));
        assertEquals("a taken code gets a number", "STAIN-2", codeOf(32));
        assertEquals("METHOD", codeOf(901));
        assertEquals("METHOD-2", codeOf(902));
        assertEquals("cut to 16 without a hyphen at the end", "RAPID-BLOOD-TEST", codeOf(903));
        assertEquals("0", text(
                "SELECT count(*) FROM clinlims.method WHERE id NOT IN (31, 900)" + " AND code !~ '^[A-Z0-9-]{2,16}$'"));
        refused("23502", "INSERT INTO clinlims.method (id, name, description) VALUES (904, 'No code', 'd')");
    }

    @Test
    public void onlyAPluginMethodNamesItsPluginAndAnalyzer() throws Exception {
        execute("INSERT INTO clinlims.analyzer (id, name) VALUES (9001, 'Analyzer')");
        refused("23514", "UPDATE clinlims.method SET source = 'OTHER' WHERE id = 1");
        refused("23514", "UPDATE clinlims.method SET source = 'PLUGIN' WHERE id = 1");
        refused("23514", "UPDATE clinlims.method SET source = 'PLUGIN', plugin_id = 'p' WHERE id = 1");
        refused("23514", "UPDATE clinlims.method SET plugin_id = 'p' WHERE id = 1");
        execute("UPDATE clinlims.method SET source = 'PLUGIN', plugin_id = 'p', analyzer_id = 9001 WHERE id = 1");
        assertEquals("PLUGIN", text("SELECT source FROM clinlims.method WHERE id = 1"));
    }

    @Test
    public void aRangeIsACompleteOrderedPairOncePerTestAndMethod() throws Exception {
        refused("23514", insertRange("a", 1, "40", "5"));
        refused("23514", insertRange("a", 1, "5", "NULL"));
        refused("23514", insertRange("a", 1, "NULL", "40"));
        execute(insertRange("a", 1, "5", "40"));
        refused("23505", insertRange("b", 1, "6", "41"));
        execute(insertRange("c", 32, "NULL", "NULL"));
        refused("23503", "DELETE FROM clinlims.method WHERE id = 32");
        assertEquals("2", text("SELECT count(*) FROM clinlims.test_method_range"));
    }

    @Test
    public void theAuditedTablesAreRegisteredOnce() throws Exception {
        assertEquals("TEST_METHOD,TEST_METHOD_RANGE",
                text("SELECT string_agg(name, ',' ORDER BY name) FROM clinlims.reference_tables"
                        + " WHERE name LIKE 'TEST_METHOD%' AND keep_history = 'Y'"));
    }

    @Test
    public void rollbackRemovesTheChangesAndTheyApplyAgain() throws Exception {
        changelog.rollback(CHANGE_SETS, "test");
        assertEquals("0", newColumnsAndTables());
        execute("INSERT INTO clinlims.method (id, name, description) VALUES (905, 'No code', 'd')");

        changelog.update(new Contexts("test"));
        assertEquals("5", newColumnsAndTables());
        assertEquals("NO-CODE", codeOf(905));
        theAuditedTablesAreRegisteredOnce();
    }

    private String newColumnsAndTables() throws Exception {
        return text("SELECT (SELECT count(*) FROM information_schema.columns WHERE table_schema = 'clinlims'"
                + " AND ((table_name = 'method' AND column_name IN ('source', 'plugin_id', 'analyzer_id'))"
                + " OR (table_name = 'test_method' AND column_name = 'source')))"
                + " + (SELECT count(*) FROM information_schema.tables WHERE table_schema = 'clinlims'"
                + " AND table_name = 'test_method_range')");
    }

    private String insertRange(String id, int methodId, String low, String high) {
        return "INSERT INTO clinlims.test_method_range (id, test_id, method_id, low_value, high_value) VALUES ('" + id
                + "', " + testId + ", " + methodId + ", " + low + ", " + high + ")";
    }

    private Liquibase changelog(String file) throws Exception {
        Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        database.setDefaultSchemaName("clinlims");
        return new Liquibase(file, new ClassLoaderResourceAccessor(), database);
    }

    private String codeOf(int methodId) throws Exception {
        return text("SELECT code FROM clinlims.method WHERE id = " + methodId);
    }

    private String text(String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private void refused(String sqlState, String sql) throws Exception {
        assertEquals(sql, sqlState, assertThrows(SQLException.class, () -> execute(sql)).getSQLState());
    }

    private void execute(String sql) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        } catch (SQLException e) {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
            throw e;
        }
    }
}
