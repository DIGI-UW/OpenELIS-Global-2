package org.openelisglobal.systemuser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;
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
 * The page-access check lets a role reach an address when it holds the module
 * the address is registered under. User search has to follow the User
 * Management page, or an account administrator opens the page without its list.
 */
@IsolatedDatabase
public class UserSearchPageGrantLiquibaseTest {

    private static final String CHANGE_LOG = "liquibase/3.6.x.x/070-user-search-follows-user-management.xml";
    private static final String SEARCH = "/SearchUnifiedSystemUserMenu";
    private static final String PAGE = "/UnifiedSystemUser";

    @Test
    public void searchIsHeldByTheRolesThatHoldThePage() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            registerSearchUnderSystemUser(connection);
            Set<String> pageRoles = rolesHolding(connection, PAGE);
            assertEquals("both administrator roles hold the page", 2, pageRoles.size());
            assertNotEquals(pageRoles, rolesHolding(connection, SEARCH));

            Liquibase changelog = changelog(connection);
            changelog.update(new Contexts("test"));
            assertEquals(pageRoles, rolesHolding(connection, SEARCH));

            changelog.rollback(1, "test");
            assertNotEquals(pageRoles, rolesHolding(connection, SEARCH));
        }
    }

    /** As 2.6.x.x/add_user_filter_permision.xml leaves an installed database. */
    private static void registerSearchUnderSystemUser(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO clinlims.system_module_url (id, url_path, system_module_id)"
                    + " SELECT nextval('clinlims.system_module_url_seq'), '" + SEARCH
                    + "', id FROM clinlims.system_module WHERE name = 'SystemUser'");
        }
    }

    private static Set<String> rolesHolding(Connection connection, String urlPath) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT rm.system_role_id" + " FROM clinlims.system_module_url u JOIN clinlims.system_role_module rm"
                        + " ON rm.system_module_id = u.system_module_id WHERE u.url_path = ?")) {
            statement.setString(1, urlPath);
            Set<String> roles = new TreeSet<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    roles.add(rows.getString(1));
                }
            }
            return roles;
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
}
