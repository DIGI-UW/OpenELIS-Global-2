package org.openelisglobal.liquibase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.BeforeClass;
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

    private static final String TB_TESTS = "SELECT t.id::text FROM clinlims.test t JOIN clinlims.test_section s"
            + " ON s.id = t.test_section_id WHERE s.name = 'TB'";
    private static final String TB_SAMPLE_TYPES = "SELECT st.sample_type_id::text FROM clinlims.sampletype_test st"
            + " WHERE st.test_id::text IN (" + TB_TESTS + ")";
    private static final String TB_PANELS = "SELECT pi.panel_id::text FROM clinlims.panel_item pi"
            + " WHERE pi.test_id::text IN (" + TB_TESTS + ")";
    private static final String TB_SECTION = "SELECT id::text FROM clinlims.test_section WHERE name = 'TB'";
    private static final String TB_CATEGORIES = "SELECT id::text FROM clinlims.dictionary_category"
            + " WHERE name LIKE 'TB %'";
    /**
     * The entries the TB setup creates. Its results name their choices by text, the
     * first entry of that text, and several entries share a text, so which one a
     * result points to differs even between two fresh installs: results are
     * compared by the text of their choice.
     */
    private static final String TB_DICTIONARY = "SELECT d.id::text FROM clinlims.dictionary d"
            + " WHERE d.dictionary_category_id::text IN (" + TB_CATEGORIES
            + ") OR d.display_key LIKE 'dictionary.tb.%'";
    private static final String TB_LOCALIZATIONS = "SELECT l::text FROM (SELECT name_localization_id AS l"
            + " FROM clinlims.test WHERE id::text IN (" + TB_TESTS + ") UNION SELECT reporting_name_localization_id"
            + " FROM clinlims.test WHERE id::text IN (" + TB_TESTS + ") UNION SELECT name_localization_id"
            + " FROM clinlims.type_of_sample WHERE id::text IN (" + TB_SAMPLE_TYPES + ") UNION SELECT"
            + " label_localization_id FROM clinlims.test_result_component WHERE test_id::text IN (" + TB_TESTS
            + ") UNION SELECT name_localization_id FROM clinlims.dictionary WHERE id::text IN (" + TB_DICTIONARY
            + ")) l";
    private static final String TB_OBSERVATION_TYPES = "SELECT id::text FROM clinlims.observation_history_type"
            + " WHERE type_name LIKE 'Tb%'";
    private static final String TB_COMPONENTS = "SELECT c.id::text FROM clinlims.test_result_component c"
            + " WHERE c.test_id::text IN (" + TB_TESTS + ")";

    /** The columns that point at a TB row, and the rows of each kind. */
    private static final Map<String, String> TB_REFERENCES = Map.ofEntries(Map.entry("test_id", TB_TESTS),
            Map.entry("tst_id", TB_TESTS), Map.entry("sample_type_id", TB_SAMPLE_TYPES),
            Map.entry("type_of_sample_id", TB_SAMPLE_TYPES), Map.entry("typeofsample_id", TB_SAMPLE_TYPES),
            Map.entry("panel_id", TB_PANELS), Map.entry("test_section_id", TB_SECTION),
            Map.entry("lab_unit", TB_SECTION), Map.entry("dictionary_category_id", TB_CATEGORIES),
            Map.entry("component_id", TB_COMPONENTS), Map.entry("localization_id", TB_LOCALIZATIONS));

    private static final Map<String, String> TB_OWN_ROWS = Map.of("test", TB_TESTS, "type_of_sample", TB_SAMPLE_TYPES,
            "panel", TB_PANELS, "test_section", TB_SECTION, "dictionary_category", TB_CATEGORIES, "dictionary",
            TB_DICTIONARY, "localization", TB_LOCALIZATIONS, "observation_history_type", TB_OBSERVATION_TYPES);

    /**
     * The TB rows of each table a foreign key can point at, for the columns whose
     * name does not say what they point at (test_reflex.add_test_id,
     * sample_item.typeosamp_id).
     */
    private static final Map<String, String> TB_ROWS_BY_TABLE = Map.of("test", TB_TESTS, "type_of_sample",
            TB_SAMPLE_TYPES, "panel", TB_PANELS, "test_section", TB_SECTION, "dictionary_category", TB_CATEGORIES,
            "dictionary", TB_DICTIONARY, "localization", TB_LOCALIZATIONS, "observation_history_type",
            TB_OBSERVATION_TYPES, "test_result_component", TB_COMPONENTS);

    /**
     * 3.6.x.x/022 seeds the TB observation types, with descriptions of its own, on
     * a database without ci_TB, and the TB setup then leaves them; nothing reads
     * the description, type_name is the key.
     */
    private static final Set<String> NOT_COMPARED = Set.of("observation_history_type by id: values description");

    /**
     * Columns holding another row's key as text, compared by what that row says.
     */
    private static final Map<String, String> VALUE_EXPRESSIONS = Map.of("test_result.value",
            "CASE WHEN tst_rslt_type IN ('D', 'M', 'C') THEN (SELECT d.dict_entry FROM clinlims.dictionary d"
                    + " WHERE d.id::text = value) ELSE value END");

    private static Map<String, String> freshSetup;
    private static Map<String, String> freshFootprint;

    @BeforeClass
    public static void freshTbInstall() throws Exception {
        try (PostgreSQLContainer<?> postgres = database(); Connection connection = postgres.createConnection("")) {
            update(connection, "test,ci_TB");
            freshSetup = tbSetup(connection);
            freshFootprint = tbFootprint(connection);
        }
        assertTrue("the TB methods are linked to tests: " + freshSetup,
                Integer.parseInt(freshSetup.get("method tests")) > 0);
        assertTrue("the TB tests have English names: " + freshSetup,
                freshSetup.get("TB test names en").contains("GeneXpert MTB/RIF"));
        assertEquals("the Classic Bacteriology report entry gives a reason the frontend can show",
                "reporting.design.pending", freshSetup.get("classic report hint"));
    }

    @Test
    public void tbContextTurnedOnAfterAnUpgradeGivesTheTbSetupOfAFreshTbInstall() throws Exception {
        try (PostgreSQLContainer<?> postgres = database(); Connection connection = postgres.createConnection("")) {
            update(connection, "test");
            assertEquals("no TB setup before ci_TB is turned on", "0",
                    value(connection, "SELECT count(*) FROM information_schema.tables"
                            + " WHERE table_schema = 'clinlims' AND table_name = 'tb_method_test'"));

            update(connection, "test,ci_TB");

            assertTbSetupOfAFreshInstall(connection);
        }
    }

    /**
     * 3.5.x.x drops localization.english and localization.french in two changesets,
     * so a boot that stopped between them leaves only french.
     */
    @Test
    public void tbContextTurnedOnAfterAnUpgradeThatStoppedBetweenTheTwoColumnDropsGivesTheSameSetup() throws Exception {
        try (PostgreSQLContainer<?> postgres = database(); Connection connection = postgres.createConnection("")) {
            update(connection, "test");
            execute(connection, "ALTER TABLE clinlims.localization ADD COLUMN french text");
            execute(connection, "UPDATE clinlims.localization l SET french = v.value FROM clinlims.localization_value v"
                    + " WHERE v.localization_id = l.id AND v.locale = 'fr'");
            execute(connection, "DELETE FROM clinlims.databasechangelog WHERE id = '3.5.0-012-drop-french-column'");
            assertEquals("only french is left, as after a boot that stopped between the drops", "french",
                    value(connection,
                            "SELECT string_agg(column_name, ',') FROM information_schema.columns"
                                    + " WHERE table_schema = 'clinlims' AND table_name = 'localization'"
                                    + " AND column_name IN ('english', 'french')"));

            update(connection, "test,ci_TB");

            assertTbSetupOfAFreshInstall(connection);
        }
    }

    private static void assertTbSetupOfAFreshInstall(Connection connection) throws Exception {
        assertEquals(freshSetup, tbSetup(connection));
        assertEquals("the localization table keeps its current shape", "0",
                value(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'clinlims'"
                        + " AND table_name = 'localization' AND column_name IN ('english', 'french')"));
        Map<String, String> footprint = tbFootprint(connection);
        List<String> differences = new ArrayList<>();
        for (String key : new TreeSet<>(freshFootprint.keySet())) {
            if (!NOT_COMPARED.contains(key) && !Objects.equals(freshFootprint.get(key), footprint.get(key))) {
                differences.add(key + ": fresh install " + freshFootprint.get(key) + ", here " + footprint.get(key));
            }
        }
        assertTrue(
                "the rows that point at a TB test, sample type, panel or section match a fresh install in"
                        + " number, empty columns and values:\n" + String.join("\n", differences),
                differences.isEmpty());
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

    /**
     * For every table with a column pointing at a TB test, sample type, panel,
     * section, dictionary entry, result component or localization, found by the
     * column's name or by its foreign key, and for those TB rows themselves: how
     * many rows there are, how many leave each column empty and, keys and times
     * aside, the values of each column. A later migration that filled a table or a
     * column for the rows it found shows up here when ci_TB came after it.
     */
    private static Map<String, String> tbFootprint(Connection connection) throws Exception {
        Map<String, Map<String, String>> columns = new TreeMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT c.table_name, c.column_name,"
                + " c.data_type FROM information_schema.columns c JOIN information_schema.tables t"
                + " ON t.table_schema = c.table_schema AND t.table_name = c.table_name"
                + " WHERE c.table_schema = 'clinlims' AND t.table_type = 'BASE TABLE'"
                + " ORDER BY c.table_name, c.ordinal_position"); ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                columns.computeIfAbsent(result.getString(1), table -> new LinkedHashMap<>()).put(result.getString(2),
                        result.getString(3));
            }
        }
        Map<String, String> foreignKeyTargets = foreignKeyTargets(connection);
        Map<String, String> footprint = new TreeMap<>();
        for (Map.Entry<String, Map<String, String>> table : columns.entrySet()) {
            for (String reference : table.getValue().keySet()) {
                String tbRows = TB_REFERENCES.get(reference);
                if (tbRows == null) {
                    String target = foreignKeyTargets.get(table.getKey() + "." + reference);
                    tbRows = target == null ? null : TB_ROWS_BY_TABLE.get(target);
                }
                if (tbRows != null) {
                    count(connection, table.getKey(), reference, tbRows, table.getValue(), footprint);
                }
            }
            String ownRows = TB_OWN_ROWS.get(table.getKey());
            if (ownRows != null) {
                count(connection, table.getKey(), "id", ownRows, table.getValue(), footprint);
            }
        }
        return footprint;
    }

    /** The table each single-column foreign key points at, by "table.column". */
    private static Map<String, String> foreignKeyTargets(Connection connection) throws Exception {
        Map<String, String> targets = new TreeMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT source.relname, a.attname,"
                + " target.relname FROM pg_constraint fk JOIN pg_class source ON source.oid = fk.conrelid"
                + " JOIN pg_namespace n ON n.oid = source.relnamespace JOIN pg_class target"
                + " ON target.oid = fk.confrelid JOIN pg_attribute a ON a.attrelid = fk.conrelid"
                + " AND a.attnum = fk.conkey[1] WHERE fk.contype = 'f' AND n.nspname = 'clinlims'"
                + " AND cardinality(fk.conkey) = 1"); ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                targets.put(result.getString(1) + "." + result.getString(2), result.getString(3));
            }
        }
        return targets;
    }

    /**
     * Keys, uuids and times differ between two databases however they were built;
     * every other column is compared by its values.
     */
    private static boolean comparesValues(String column, String type) {
        String name = column.toLowerCase(Locale.ROOT);
        return !(name.endsWith("id") || name.contains("uuid") || name.contains("updated") || type.startsWith("time")
                || type.equals("date"));
    }

    private static void count(Connection connection, String table, String reference, String tbRows,
            Map<String, String> columns, Map<String, String> footprint) throws Exception {
        List<String> names = new ArrayList<>(columns.keySet());
        StringBuilder sql = new StringBuilder("SELECT count(*)::text");
        for (String column : names) {
            String value = "(" + VALUE_EXPRESSIONS.getOrDefault(table + "." + column, "\"" + column + "\"") + ")::text";
            sql.append(", count(*) FILTER (WHERE \"").append(column).append("\" IS NULL)::text");
            sql.append(comparesValues(column, columns.get(column))
                    ? ", md5(coalesce(string_agg(" + value + ", '|' ORDER BY " + value + "), ''))"
                    : ", ''");
        }
        sql.append(" FROM clinlims.\"").append(table).append("\" WHERE \"").append(reference).append("\"::text IN (")
                .append(tbRows).append(")");
        try (PreparedStatement statement = connection.prepareStatement(sql.toString());
                ResultSet result = statement.executeQuery()) {
            result.next();
            String key = table + " by " + reference;
            footprint.put(key + ": rows", result.getString(1));
            for (int i = 0; i < names.size(); i++) {
                footprint.put(key + ": empty " + names.get(i), result.getString(2 + 2 * i));
                if (comparesValues(names.get(i), columns.get(names.get(i)))) {
                    footprint.put(key + ": values " + names.get(i), result.getString(3 + 2 * i));
                }
            }
        }
    }

    /**
     * Liquibase leaves the connection out of auto-commit and rolls back what is
     * pending when it starts, so the change is committed here.
     */
    private static void execute(Connection connection, String sql) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.execute();
        }
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }

    private static String value(Connection connection, String sql) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            result.next();
            return result.getString(1);
        }
    }
}
