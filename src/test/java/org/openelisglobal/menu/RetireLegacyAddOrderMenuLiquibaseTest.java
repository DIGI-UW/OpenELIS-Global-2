package org.openelisglobal.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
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
 * The legacy Add Order screen is retired (OGC-1239): its menu entry is turned
 * off by Liquibase, a rollback turns it back on, and a database where it is
 * already off or absent is left as it is.
 */
@IsolatedDatabase
public class RetireLegacyAddOrderMenuLiquibaseTest {

    private static final String CHANGE_LOG = "liquibase/3.6.x.x/059-retire-legacy-add-order-menu.xml";

    private static final String LEGACY_ENTRY = "menu_sample_add";

    @Test
    public void theLegacyAddOrderEntryIsTurnedOffAndRollbackTurnsItBackOn() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            Liquibase changelog = changelog(connection);
            assertTrue("the seeded database shows the legacy entry", isActive(connection, LEGACY_ENTRY));
            boolean clinicalBefore = isActive(connection, "menu_sample_create");

            changelog.update(new Contexts("test"));
            assertFalse("the legacy entry is turned off", isActive(connection, LEGACY_ENTRY));
            assertEquals("its neighbours are untouched", clinicalBefore, isActive(connection, "menu_sample_create"));
            assertEquals("the row is kept, so role permissions on it stay intact", 1, rowCount(connection));

            changelog.rollback(1, "test");
            assertTrue("rollback turns the legacy entry back on", isActive(connection, LEGACY_ENTRY));

            changelog.update(new Contexts("test"));
            assertFalse("it can be applied again after a rollback", isActive(connection, LEGACY_ENTRY));
        }
    }

    @Test
    public void aDatabaseWithoutAnActiveLegacyEntryIsLeftAsItIs() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            execute(connection, "UPDATE clinlims.menu SET is_active = false WHERE element_id = '" + LEGACY_ENTRY + "'");
            Liquibase changelog = changelog(connection);

            changelog.update(new Contexts("test"));
            assertFalse(isActive(connection, LEGACY_ENTRY));
            assertEquals("MARK_RAN", execType(connection));

            execute(connection, "DELETE FROM clinlims.databasechangelog");
            execute(connection, "DELETE FROM clinlims.menu WHERE element_id = '" + LEGACY_ENTRY + "'");
            changelog.update(new Contexts("test"));
            assertEquals(0, rowCount(connection));
            assertEquals("MARK_RAN", execType(connection));
        }
    }

    private static PostgreSQLContainer<?> startDatabase() {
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

    private static Liquibase changelog(Connection connection) throws Exception {
        Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        database.setDefaultSchemaName("clinlims");
        return new Liquibase(CHANGE_LOG, new ClassLoaderResourceAccessor(), database);
    }

    private static boolean isActive(Connection connection, String elementId) throws Exception {
        try (PreparedStatement statement = connection
                .prepareStatement("SELECT is_active FROM clinlims.menu WHERE element_id = ?")) {
            statement.setString(1, elementId);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(elementId + " must exist", rows.next());
                return rows.getBoolean(1);
            }
        }
    }

    private static int rowCount(Connection connection) throws Exception {
        try (PreparedStatement statement = connection
                .prepareStatement("SELECT COUNT(*) FROM clinlims.menu WHERE element_id = ?")) {
            statement.setString(1, LEGACY_ENTRY);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private static String execType(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT exectype FROM clinlims.databasechangelog ORDER BY orderexecuted DESC LIMIT 1")) {
            assertTrue("the changeset must be recorded", rows.next());
            return rows.getString(1);
        }
    }

    private static void execute(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }
}
