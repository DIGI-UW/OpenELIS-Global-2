package org.openelisglobal.notification;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Properties;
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
 * OGC-1503: a patient notice subject or message still at the shipped text that
 * named the test gets the notice that names the laboratory, in the site's
 * default language; an edited one is left alone, a rollback restores the old
 * text, and a database without the table is marked as run.
 */
@IsolatedDatabase
public class PatientNoticeDefaultLiquibaseTest {

    private static final String CHANGE_LOG = "liquibase/3.6.x.x/072-patient-notice-names-no-test.xml";

    private static final String OLD_SUBJECT = "[testName] results ready";
    private static final String OLD_MESSAGE = "[testName] results are ready. Please contact your clinician or the laboratory.";
    private static final String NEW_SUBJECT = "[labName]: your results are ready";
    private static final String NEW_MESSAGE = "[labName]: your results are ready. Please contact your clinician or the laboratory.";
    private static final String EDITED_MESSAGE = "Your [testName] result is [testResult].";
    private static final String EDITED_SUBJECT = "Lab results";

    @Test
    public void onlyTheShippedTextIsReplacedAndRollbackRestoresIt() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            createTemplateTable(connection);
            siteLanguage(connection, "en-US");
            insert(connection, 1, "TEST_RESULT", OLD_SUBJECT, OLD_MESSAGE);
            insert(connection, 2, "TEST_RESULT", OLD_SUBJECT, EDITED_MESSAGE);
            insert(connection, 3, "TEST_RESULT", EDITED_SUBJECT, OLD_MESSAGE);
            insert(connection, 4, "REFERRAL_OUT", OLD_SUBJECT, OLD_MESSAGE);
            Liquibase changelog = changelog(connection);

            changelog.update(new Contexts("test"));
            assertTemplate(connection, 1, NEW_SUBJECT, NEW_MESSAGE);
            assertTemplate(connection, 2, NEW_SUBJECT, EDITED_MESSAGE);
            assertTemplate(connection, 3, EDITED_SUBJECT, NEW_MESSAGE);
            assertTemplate(connection, 4, OLD_SUBJECT, OLD_MESSAGE);

            changelog.rollback(1, "test");
            assertTemplate(connection, 1, OLD_SUBJECT, OLD_MESSAGE);
            assertTemplate(connection, 2, OLD_SUBJECT, EDITED_MESSAGE);
            assertTemplate(connection, 3, EDITED_SUBJECT, OLD_MESSAGE);
            assertTemplate(connection, 4, OLD_SUBJECT, OLD_MESSAGE);

            changelog.update(new Contexts("test"));
            assertTemplate(connection, 1, NEW_SUBJECT, NEW_MESSAGE);
        }
    }

    @Test
    public void aFrenchOrSpanishSiteGetsTheNoticeInItsLanguage() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            createTemplateTable(connection);
            insert(connection, 1, "TEST_RESULT", OLD_SUBJECT, OLD_MESSAGE);
            Liquibase changelog = changelog(connection);

            for (String locale : new String[] { "fr-FR", "es" }) {
                Properties bundle = bundle(locale.substring(0, 2));
                siteLanguage(connection, locale);

                changelog.update(new Contexts("test"));
                assertTemplate(connection, 1, bundle.getProperty("notification.template.TEST_RESULT.subject"),
                        bundle.getProperty("notification.template.TEST_RESULT.message"));

                changelog.rollback(1, "test");
                assertTemplate(connection, 1, OLD_SUBJECT, OLD_MESSAGE);
            }
        }
    }

    @Test
    public void aDatabaseWithoutTheTemplateTableIsMarkedAsRun() throws Exception {
        try (PostgreSQLContainer<?> postgres = startDatabase(); Connection connection = postgres.createConnection("")) {
            execute(connection, "DROP TABLE IF EXISTS clinlims.notification_payload_template");

            changelog(connection).update(new Contexts("test"));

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

    private static void createTemplateTable(Connection connection) throws Exception {
        execute(connection, "DROP TABLE IF EXISTS clinlims.notification_payload_template");
        execute(connection,
                "CREATE TABLE clinlims.notification_payload_template (id INTEGER PRIMARY KEY,"
                        + " message_template VARCHAR(10000), subject_template VARCHAR(255), type VARCHAR(255),"
                        + " sys_user_id INTEGER, last_updated TIMESTAMP)");
    }

    private static void siteLanguage(Connection connection, String locale) throws Exception {
        execute(connection, "DROP TABLE IF EXISTS clinlims.site_information CASCADE");
        execute(connection, "CREATE TABLE clinlims.site_information (name VARCHAR(255), value VARCHAR(255))");
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO clinlims.site_information (name, value) VALUES ('default language locale', ?)")) {
            statement.setString(1, locale);
            statement.executeUpdate();
        }
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }

    private static Properties bundle(String language) throws Exception {
        Properties bundle = new Properties();
        try (var in = PatientNoticeDefaultLiquibaseTest.class.getClassLoader()
                .getResourceAsStream("languages/message_" + language + ".properties")) {
            bundle.load(in);
        }
        return bundle;
    }

    private static void insert(Connection connection, int id, String type, String subject, String message)
            throws Exception {
        try (PreparedStatement statement = connection
                .prepareStatement("INSERT INTO clinlims.notification_payload_template"
                        + " (id, type, subject_template, message_template, sys_user_id) VALUES (?, ?, ?, ?, 1)")) {
            statement.setInt(1, id);
            statement.setString(2, type);
            statement.setString(3, subject);
            statement.setString(4, message);
            statement.executeUpdate();
        }
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }

    private static void assertTemplate(Connection connection, int id, String subject, String message) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT subject_template, message_template FROM clinlims.notification_payload_template WHERE id = ?")) {
            statement.setInt(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue("template " + id + " must exist", rows.next());
                assertEquals("subject of template " + id, subject, rows.getString(1));
                assertEquals("message of template " + id, message, rows.getString(2));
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
