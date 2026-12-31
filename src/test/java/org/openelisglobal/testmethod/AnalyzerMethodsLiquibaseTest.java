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
 * #3481: the analyzer method columns leave existing methods and links as they
 * are, refuse half-filled rows, and can be rolled back once they hold data.
 */
@IsolatedDatabase
public class AnalyzerMethodsLiquibaseTest {

    private static final String CHANGE_LOG = "liquibase/3.6.x.x/changes/20261231T0950-3481-analyzer-methods.xml";

    private static final int CHANGE_SETS = 3;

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
        for (String earlier : new String[] { "3.5.x.x/039-test-method-links.xml", "3.5.x.x/044-test-method-indexes.xml",
                "3.6.x.x/081-method-source-and-ranges.xml" }) {
            changelog("liquibase/" + earlier).update(new Contexts("test"));
        }
        // Only the column this migration adds matters here, not the rest of the table.
        execute("CREATE TABLE clinlims.analyzer_mapping (id NUMERIC(10) PRIMARY KEY)");
        execute("INSERT INTO clinlims.analyzer_mapping VALUES (1)");
        testId = text("SELECT min(id) FROM clinlims.test");
        execute(insertLink("user", 1, "USER_ADDED"));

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
    public void existingRowsStayAsTheyWere() throws Exception {
        assertEquals("0", text("SELECT count(*) FROM clinlims.method WHERE plugin_id IS NOT NULL"));
        assertEquals("0", text("SELECT count(*) FROM clinlims.method WHERE source NOT IN ('MANUAL', 'USER')"));
        assertEquals("USER_ADDED", text("SELECT source FROM clinlims.test_method WHERE id = 'user'"));
        assertEquals("a mapping whose model was never read is told apart from one without a model", "1",
                text("SELECT count(*) FROM clinlims.analyzer_mapping WHERE model IS NULL"));
    }

    @Test
    public void onlyAPluginMethodNeedsAModelAndAModelHasOneMethod() throws Exception {
        refused("23514", "UPDATE clinlims.method SET source = 'PLUGIN' WHERE id = 31");
        refused("23514", "UPDATE clinlims.method SET plugin_id = 'genexpert' WHERE source = 'MANUAL'");
        refused("23514", "UPDATE clinlims.method SET source = 'OTHER' WHERE id = 31");
        execute("UPDATE clinlims.method SET source = 'PLUGIN', plugin_id = 'genexpert' WHERE id = 31");
        refused("23505", "UPDATE clinlims.method SET plugin_id = 'genexpert' WHERE id = 32");
        execute("UPDATE clinlims.method SET plugin_id = 'bc-5380' WHERE id = 32");
        assertEquals("a lab's own method can be the analyzer's", "USER",
                text("SELECT source FROM clinlims.method WHERE plugin_id = 'bc-5380'"));
    }

    @Test
    public void onlyAnAnalyzerLinkNamesAnAnalyzer() throws Exception {
        refused("23514", insertLink("auto", 31, "ANALYZER_AUTO"));
        refused("23514", "UPDATE clinlims.test_method SET analyzer_id = 7 WHERE id = 'user'");
        execute("UPDATE clinlims.test_method SET source = 'ANALYZER_AUTO', analyzer_id = 7 WHERE id = 'user'");
        refused("23514", "UPDATE clinlims.test_method SET source = 'OTHER' WHERE id = 'user'");
    }

    @Test
    public void rollbackKeepsAnalyzerMethodsAndLinksAsTheLabsOwnAndAppliesAgain() throws Exception {
        execute("UPDATE clinlims.method SET source = 'PLUGIN', plugin_id = 'genexpert' WHERE id = 31");
        execute("INSERT INTO clinlims.test_method (id, test_id, method_id, effective_date, source, analyzer_id)"
                + " VALUES ('auto', " + testId + ", 31, '2026-01-01', 'ANALYZER_AUTO', 7)");

        changelog.rollback(CHANGE_SETS, "test");

        assertEquals("0", newColumns());
        assertEquals("USER", text("SELECT source FROM clinlims.method WHERE id = 31"));
        assertEquals("USER_ADDED", text("SELECT source FROM clinlims.test_method WHERE id = 'auto'"));
        refused("23514", "UPDATE clinlims.method SET source = 'PLUGIN' WHERE id = 31");
        refused("23514", "UPDATE clinlims.test_method SET source = 'ANALYZER_AUTO' WHERE id = 'auto'");

        changelog.update(new Contexts("test"));
        assertEquals("3", newColumns());
    }

    private String newColumns() throws Exception {
        return text("SELECT count(*) FROM information_schema.columns WHERE table_schema = 'clinlims'"
                + " AND (table_name, column_name) IN (('method', 'plugin_id'), ('test_method', 'analyzer_id'),"
                + " ('analyzer_mapping', 'model'))");
    }

    private String insertLink(String id, int methodId, String source) {
        return "INSERT INTO clinlims.test_method (id, test_id, method_id, effective_date, source) VALUES ('" + id
                + "', " + testId + ", " + methodId + ", '2026-01-01', '" + source + "')";
    }

    private Liquibase changelog(String file) throws Exception {
        Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        database.setDefaultSchemaName("clinlims");
        return new Liquibase(file, new ClassLoaderResourceAccessor(), database);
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
