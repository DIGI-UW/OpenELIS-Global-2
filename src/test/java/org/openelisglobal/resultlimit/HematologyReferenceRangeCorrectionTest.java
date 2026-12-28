package org.openelisglobal.resultlimit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.w3c.dom.NodeList;

/**
 * #5436: an upgrade corrects the shipped adult male MCH range (result_limits
 * 85, test 189) and the adult female RBC range (result_limits 18, test 14), and
 * leaves a range a laboratory has already changed as it is. The changeset's own
 * SQL runs against rows this test puts in place and restores afterwards, so a
 * fixture that emptied result_limits earlier in the suite makes no difference.
 */
public class HematologyReferenceRangeCorrectionTest extends BaseWebContextSensitiveTest {

    private static final String CHANGESET = "liquibase/3.6.x.x/083-correct-hematology-reference-ranges.xml";
    private static final double EXACT = 1e-9;

    @Autowired
    private javax.sql.DataSource dataSource;

    private JdbcTemplate jdbc;
    private List<Map<String, Object>> savedLimits;
    private final List<Long> insertedTests = new ArrayList<>();

    @Before
    public void putShippedRanges() {
        jdbc = new JdbcTemplate(dataSource);
        savedLimits = jdbc.queryForList("SELECT id, test_id, test_result_type_id, min_age, max_age, gender,"
                + " low_normal, high_normal FROM clinlims.result_limits WHERE id IN (18, 85)");
        ensureTest(14);
        ensureTest(189);
        putLimit(18, 14, "F", 4.8, 5.5);
        putLimit(85, 189, "M", 0.05, 0.2);
    }

    @After
    public void restore() {
        List<Object> kept = new ArrayList<>();
        for (Map<String, Object> row : savedLimits) {
            jdbc.update(
                    "UPDATE clinlims.result_limits SET test_id = ?, test_result_type_id = ?, min_age = ?, max_age = ?,"
                            + " gender = ?, low_normal = ?, high_normal = ? WHERE id = ?",
                    row.get("test_id"), row.get("test_result_type_id"), row.get("min_age"), row.get("max_age"),
                    row.get("gender"), row.get("low_normal"), row.get("high_normal"), row.get("id"));
            kept.add(((Number) row.get("id")).longValue());
        }
        for (long id : new long[] { 18, 85 }) {
            if (!kept.contains(id)) {
                jdbc.update("DELETE FROM clinlims.result_limits WHERE id = ?", id);
            }
        }
        for (Long id : insertedTests) {
            jdbc.update("DELETE FROM clinlims.test WHERE id = ?", id);
        }
    }

    @Test
    public void theShippedRangesAreCorrected() throws Exception {
        runChangeset();

        assertRange(85, 25.6, 32.2);
        assertRange(18, 3.93, 5.22);
    }

    @Test
    public void aRangeTheLaboratoryChangedIsLeftAsItIs() throws Exception {
        putLimit(85, 189, "M", 27.0, 33.0);
        putLimit(18, 14, "F", 4.0, 5.4);

        runChangeset();

        assertRange(85, 27.0, 33.0);
        assertRange(18, 4.0, 5.4);
    }

    @Test
    public void runningItAgainChangesNothing() throws Exception {
        runChangeset();
        runChangeset();

        assertRange(85, 25.6, 32.2);
        assertRange(18, 3.93, 5.22);
    }

    @Test
    public void anUpgradeRunsTheChangeset() {
        assertEquals("the changelog includes " + CHANGESET, Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.databasechangelog"
                        + " WHERE id = 'OGC-5436-correct-hematology-reference-ranges'", Integer.class));
    }

    private void runChangeset() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(CHANGESET)) {
            assertNotNull(CHANGESET + " is on the classpath", in);
            NodeList sql = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in)
                    .getElementsByTagName("sql");
            assertEquals("one sql block in " + CHANGESET, 1, sql.getLength());
            jdbc.execute(sql.item(0).getTextContent());
        }
    }

    private void assertRange(long id, double low, double high) {
        Map<String, Object> row = jdbc
                .queryForMap("SELECT low_normal, high_normal FROM clinlims.result_limits WHERE id = ?", id);
        assertEquals("low_normal of result_limits " + id, low, ((Number) row.get("low_normal")).doubleValue(), EXACT);
        assertEquals("high_normal of result_limits " + id, high, ((Number) row.get("high_normal")).doubleValue(),
                EXACT);
    }

    private void ensureTest(long id) {
        Integer present = jdbc.queryForObject("SELECT count(*) FROM clinlims.test WHERE id = ?", Integer.class, id);
        if (present == 0) {
            jdbc.update(
                    "INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated)"
                            + " VALUES (?, ?, ?, 'Y', ?, NOW())",
                    id, "HematologyRange" + id, "hematology range " + id, UUID.randomUUID().toString());
            insertedTests.add(id);
        }
    }

    private void putLimit(long id, long testId, String gender, double low, double high) {
        int updated = jdbc.update(
                "UPDATE clinlims.result_limits SET test_id = ?, gender = ?, min_age = 0,"
                        + " max_age = 'Infinity', low_normal = ?, high_normal = ? WHERE id = ?",
                testId, gender, low, high, id);
        if (updated == 0) {
            jdbc.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age,"
                    + " gender, low_normal, high_normal, lastupdated) VALUES (?, ?, (SELECT id FROM"
                    + " clinlims.type_of_test_result WHERE test_result_type = 'N'), 0, 'Infinity', ?, ?, ?, NOW())", id,
                    testId, gender, low, high);
        }
    }
}
