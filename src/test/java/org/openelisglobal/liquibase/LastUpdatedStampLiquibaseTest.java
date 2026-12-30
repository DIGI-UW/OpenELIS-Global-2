package org.openelisglobal.liquibase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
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
 * OGC-1205: lastupdated is the optimistic-lock version of the entities, and the
 * ci_TB seed (and others) inserted rows without it. Hibernate then updates such
 * a row "where lastupdated = ?", which never matches NULL, so it could never be
 * saved: every Display Order save in the Sample Type Editor failed. A fresh
 * install must leave no such row, an upgraded one must have them stamped, and a
 * row inserted without the column later must still get one.
 */
@IsolatedDatabase
public class LastUpdatedStampLiquibaseTest {

    private static final String CHANGELOG = "liquibase/base-changelog.xml";
    private static final String STAMP = "20261230T2120-OGC-1205-stamp-seeded-rows-lastupdated";
    private static final String STAMP_LAST_UPDATED = STAMP + "-last-updated";
    private static final String TB_STOOL = "SELECT id FROM clinlims.type_of_sample WHERE local_abbrev = 'Selles'";

    @Test
    public void seededRowsWithoutLastUpdatedAreStampedOnInstallAndUpgrade() throws Exception {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:14.4")) {
            postgres.withCopyFileToContainer(MountableFile.forClasspathResource("postgre-db-init"),
                    "/docker-entrypoint-initdb.d");
            postgres.withEnv("POSTGRES_INITDB_ARGS", "--auth-host=md5");
            postgres.withDatabaseName("clinlims");
            postgres.withUsername("clinlims");
            postgres.withPassword("clinlims");
            postgres.start();

            try (Connection connection = postgres.createConnection("")) {
                update(connection);
                assertNotNull("the ci_TB seed created the stool sample type", longValue(connection, TB_STOOL));
                assertEquals("rows left without lastupdated on a fresh install", List.of(),
                        tablesWithoutLastUpdated(connection));

                long stool = longValue(connection, TB_STOOL);
                rewindToBeforeTheStamp(connection, stool);
                update(connection);

                assertEquals("EXECUTED", stringValue(connection,
                        "SELECT exectype FROM clinlims.databasechangelog WHERE id = '" + STAMP + "'"));
                assertEquals("rows left without lastupdated after the upgrade", List.of(),
                        tablesWithoutLastUpdated(connection));
                assertEquals("a versioned update of the stamped sample type matches it", 1,
                        versionedUpdate(connection, stool));
                execute(connection, "INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev,"
                        + " is_active, sort_order, name_localization_id) SELECT 95699, 'Stamp probe', 'H', 'STAMP',"
                        + " true, 9999, name_localization_id FROM clinlims.type_of_sample WHERE id = " + stool);
                assertNotNull("a later insert without lastupdated is stamped", stringValue(connection,
                        "SELECT lastupdated::text FROM clinlims.type_of_sample WHERE id = 95699"));
                execute(connection,
                        "INSERT INTO clinlims.localization_value (id, localization_id, locale, value)"
                                + " SELECT 95699, localization_id, 'zz', 'Stamp probe' FROM clinlims.localization_value"
                                + " ORDER BY id LIMIT 1");
                assertNotNull("a later insert without last_updated is stamped", stringValue(connection,
                        "SELECT last_updated::text FROM clinlims.localization_value WHERE id = 95699"));
                assertEquals("EXECUTED", stringValue(connection,
                        "SELECT exectype FROM clinlims.databasechangelog WHERE id = '" + STAMP_LAST_UPDATED + "'"));
            }
        }
    }

    private static void update(Connection connection) throws Exception {
        Database database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        database.setDefaultSchemaName("clinlims");
        new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database).update(new Contexts("test,ci_TB"));
    }

    /** The database as 3.6 left it: the stamp not run, seeded rows unstamped. */
    private static void rewindToBeforeTheStamp(Connection connection, long stool) throws Exception {
        execute(connection,
                "DELETE FROM clinlims.databasechangelog WHERE id IN ('" + STAMP + "', '" + STAMP_LAST_UPDATED + "')");
        execute(connection, "ALTER TABLE clinlims.localization_value ALTER COLUMN last_updated DROP DEFAULT");
        execute(connection, "UPDATE clinlims.localization_value SET last_updated = NULL WHERE id = (SELECT min(id)"
                + " FROM clinlims.localization_value)");
        execute(connection, "ALTER TABLE clinlims.type_of_sample ALTER COLUMN lastupdated DROP DEFAULT");
        execute(connection, "ALTER TABLE clinlims.dictionary ALTER COLUMN lastupdated DROP DEFAULT");
        execute(connection, "UPDATE clinlims.type_of_sample SET lastupdated = NULL WHERE id = " + stool);
        execute(connection, "UPDATE clinlims.dictionary SET lastupdated = NULL WHERE id = (SELECT min(id)"
                + " FROM clinlims.dictionary)");
        assertTrue("the rewind left unstamped rows", tablesWithoutLastUpdated(connection).size() >= 3);
    }

    private static int versionedUpdate(Connection connection, long id) throws Exception {
        Timestamp version;
        try (PreparedStatement read = connection
                .prepareStatement("SELECT lastupdated FROM clinlims.type_of_sample WHERE id = ?")) {
            read.setLong(1, id);
            try (ResultSet result = read.executeQuery()) {
                result.next();
                version = result.getTimestamp(1);
            }
        }
        try (PreparedStatement write = connection.prepareStatement("UPDATE clinlims.type_of_sample SET"
                + " lastupdated = now(), sort_order = 1 WHERE id = ? AND lastupdated = ?")) {
            write.setLong(1, id);
            write.setTimestamp(2, version);
            int updated = write.executeUpdate();
            commit(connection);
            return updated;
        }
    }

    private static List<String> tablesWithoutLastUpdated(Connection connection) throws Exception {
        List<String[]> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet result = statement
                        .executeQuery("SELECT c.table_name, c.column_name FROM information_schema.columns c"
                                + " JOIN information_schema.tables t ON t.table_schema = c.table_schema"
                                + " AND t.table_name = c.table_name WHERE c.table_schema = 'clinlims'"
                                + " AND c.column_name IN ('lastupdated', 'last_updated') AND t.table_type = 'BASE TABLE'"
                                + " AND c.table_name <> 'electronic_signature' ORDER BY c.table_name, c.column_name")) {
            while (result.next()) {
                columns.add(new String[] { result.getString(1), result.getString(2) });
            }
        }
        List<String> unstamped = new ArrayList<>();
        for (String[] column : columns) {
            long rows = longValue(connection,
                    "SELECT count(*) FROM clinlims.\"" + column[0] + "\" WHERE \"" + column[1] + "\" IS NULL");
            if (rows > 0) {
                unstamped.add(column[0] + "." + column[1] + "=" + rows);
            }
        }
        return unstamped;
    }

    private static void execute(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
        commit(connection);
    }

    private static void commit(Connection connection) throws Exception {
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }

    private static Long longValue(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getLong(1) : null;
        }
    }

    private static String stringValue(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }
}
