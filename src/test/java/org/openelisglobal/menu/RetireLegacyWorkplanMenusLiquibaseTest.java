package org.openelisglobal.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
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
 * The legacy workplan pages are retired (OGC-1807): their four Workplan menu
 * entries are deleted by Liquibase, Batch Workplan stays as the menu's one
 * entry, and a rollback puts the four entries back where they were.
 */
@IsolatedDatabase
public class RetireLegacyWorkplanMenusLiquibaseTest {

    private static final String CHANGE_LOG = "liquibase/3.6.x.x/changes/20261230T2335-OGC-1807-retire-legacy-workplan-menus.xml";

    private static final String LEGACY = "'menu_workplan_test', 'menu_workplan_panel', 'menu_workplan_bench',"
            + " 'menu_workplan_priority'";

    @Test
    public void theFourLegacyEntriesGoBatchWorkplanStaysAndRollbackRestoresThem() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            execute(connection,
                    "INSERT INTO clinlims.menu (id, parent_id, presentation_order, element_id, action_url, display_key,"
                            + " tool_tip_key, new_window, is_active) SELECT nextval('clinlims.menu_seq'), id, 4,"
                            + " 'menu_workplan_priority', '/WorkPlanByPriority?type=priority',"
                            + " 'banner.menu.workplan.priority', 'tooltip.bannner.menu.workplan.priority', false, true"
                            + " FROM clinlims.menu WHERE element_id = 'menu_workplan'");
            execute(connection,
                    "INSERT INTO clinlims.menu (id, parent_id, presentation_order, element_id, action_url, display_key,"
                            + " tool_tip_key, new_window, is_active) SELECT nextval('clinlims.menu_seq'), id, 1,"
                            + " 'menu_workplan_batch', '/Workplan', 'banner.menu.workplan.batch',"
                            + " 'tooltip.banner.menu.workplan.batch', false, true"
                            + " FROM clinlims.menu WHERE element_id = 'menu_workplan'");
            assertEquals("the upgraded database holds the four legacy entries", 4, legacyCount(connection));
            Liquibase changelog = changelog(connection);

            changelog.update(new Contexts("test"));
            assertEquals("the legacy entries are gone", 0, legacyCount(connection));
            assertEquals("Batch Workplan is the Workplan menu's one entry", List.of("menu_workplan_batch|/Workplan|t"),
                    workplanChildren(connection));

            changelog.rollback(1, "test");
            assertEquals("rollback puts the four entries back under Workplan, in their order",
                    List.of("menu_workplan_batch|/Workplan|t", "menu_workplan_test|/WorkPlanByTest?type=test|t",
                            "menu_workplan_panel|/WorkPlanByPanel?type=panel|t",
                            "menu_workplan_bench|/WorkPlanByTestSection?type=|t",
                            "menu_workplan_priority|/WorkPlanByPriority?type=priority|t"),
                    workplanChildren(connection));

            changelog.update(new Contexts("test"));
            assertEquals("it can be applied again after a rollback", 0, legacyCount(connection));
            assertEquals(List.of("menu_workplan_batch|/Workplan|t"), workplanChildren(connection));
        }
    }

    @Test
    public void aDatabaseWithoutTheLegacyEntriesIsLeftAsItIs() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            execute(connection, "DELETE FROM clinlims.menu WHERE element_id IN (" + LEGACY + ")");
            int before = menuCount(connection);

            changelog(connection).update(new Contexts("test"));

            assertEquals(0, legacyCount(connection));
            assertEquals("no other entry is touched", before, menuCount(connection));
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

    private static int legacyCount(Connection connection) throws Exception {
        return count(connection, "SELECT COUNT(*) FROM clinlims.menu WHERE element_id IN (" + LEGACY + ")");
    }

    private static int menuCount(Connection connection) throws Exception {
        return count(connection, "SELECT COUNT(*) FROM clinlims.menu");
    }

    private static int count(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    private static List<String> workplanChildren(Connection connection) throws Exception {
        List<String> children = new ArrayList<>();
        try (PreparedStatement statement = connection
                .prepareStatement("SELECT child.element_id, child.action_url, child.is_active FROM clinlims.menu child"
                        + " JOIN clinlims.menu parent ON parent.id = child.parent_id"
                        + " WHERE parent.element_id = 'menu_workplan'"
                        + " ORDER BY child.presentation_order, child.element_id");
                ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                children.add(rows.getString(1) + "|" + rows.getString(2) + "|" + (rows.getBoolean(3) ? "t" : "f"));
            }
        }
        return children;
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
