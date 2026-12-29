package org.openelisglobal.testmethod.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.math.BigDecimal;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.testmethod.service.TestMethodRangeService.RangeChange;
import org.openelisglobal.testmethod.service.TestMethodRangeService.RangeDto;
import org.springframework.beans.factory.annotation.Autowired;

/** #3481: test 10 has methods 100 and 200 linked; 400 is the manual method. */
public class TestMethodRangeServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private TestMethodRangeService rangeService;

    @Autowired
    private TestMethodService testMethodService;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/test_method.xml");
        jdbcTemplate.update("INSERT INTO clinlims.method (id, name, description, code, source, is_active, lastupdated)"
                + " VALUES (400, 'MANUAL', 'Manual', 'MANUAL', 'MANUAL', 'Y', now())");
    }

    private RangeDto save(String methodId, String low, String high) {
        return rangeService.upsert("10", methodId, low == null ? null : new BigDecimal(low),
                high == null ? null : new BigDecimal(high), "mg/dL", TEST_SYS_USER_ID);
    }

    private String stored(String methodId) {
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT low_value || '-' || high_value || ' ' || units"
                        + " FROM clinlims.test_method_range WHERE test_id = 10 AND method_id = CAST(? AS numeric)",
                String.class, methodId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<String> history(String methodId) {
        return jdbcTemplate.queryForList(
                "SELECT h.activity FROM clinlims.history h JOIN clinlims.reference_tables r ON r.id = h.reference_table"
                        + " JOIN clinlims.test_method_range m ON m.id = h.reference_key"
                        + " WHERE r.name = 'TEST_METHOD_RANGE' AND m.method_id = CAST(? AS numeric) ORDER BY h.id",
                String.class, methodId);
    }

    @Test
    public void savingInsertsThenUpdatesTheOneRowAndAuditsBoth() {
        save("100", "5", "40");
        assertEquals("5-40 mg/dL", stored("100"));

        save("100", "6", "41");
        assertEquals("6-41 mg/dL", stored("100"));
        assertEquals(List.of("I", "U"), history("100"));
        assertEquals("100", rangeService.getRangesForTest("10").get(0).methodId);
    }

    @Test
    public void savingTheSameValuesAgainWritesNothing() {
        save("100", "5", "40");
        save("100", "5.0", "40.00");

        assertEquals(List.of("I"), history("100"));
        assertEquals("5-40 mg/dL", stored("100"));
    }

    @Test
    public void aBadRangeOrAMethodNotAllowedIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> save("100", "40", "5"));
        assertThrows(IllegalArgumentException.class, () -> save("100", "5", null));
        assertThrows(IllegalArgumentException.class, () -> save("100", null, "40"));
        assertThrows("300 was removed from the test", IllegalArgumentException.class, () -> save("300", "5", "40"));
        assertThrows("no such test", java.util.NoSuchElementException.class,
                () -> rangeService.upsert("999", "400", BigDecimal.ONE, BigDecimal.TEN, null, TEST_SYS_USER_ID));
        assertEquals(0, rangeService.getRangesForTest("10").size());
    }

    @Test
    public void aMethodTurnedOffIsNotGivenARange() {
        save("200", "1", "2");
        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id IN (100, 400)");

        assertThrows(IllegalArgumentException.class, () -> save("100", "5", "40"));
        assertThrows(IllegalArgumentException.class, () -> save("400", "5", "40"));
        assertEquals(0, rangeService.applyToAll("10", "200", TEST_SYS_USER_ID).size());
    }

    @Test
    public void theManualMethodTakesARangeWithoutALink() {
        save("400", "5", "40");
        assertEquals("5-40 mg/dL", stored("400"));
    }

    @Test
    public void aRangeWithoutUnitsShowsTheTestsUnit() {
        jdbcTemplate.update("INSERT INTO clinlims.unit_of_measure (id, name, description, lastupdated)"
                + " VALUES (96481, 'U/L', 'U/L', now())");
        try {
            jdbcTemplate.update("UPDATE clinlims.test SET uom_id = 96481 WHERE id = 10");
            RangeDto saved = rangeService.upsert("10", "100", BigDecimal.ONE, BigDecimal.TEN, " ", TEST_SYS_USER_ID);
            assertEquals("U/L", saved.units);
            assertNull(jdbcTemplate.queryForObject("SELECT units FROM clinlims.test_method_range WHERE test_id = 10",
                    String.class));
        } finally {
            jdbcTemplate.update("UPDATE clinlims.test SET uom_id = NULL WHERE id = 10");
            jdbcTemplate.update("DELETE FROM clinlims.unit_of_measure WHERE id = 96481");
        }
    }

    @Test
    public void applyToAllOverwritesTheOtherMethodsAndReportsBeforeAndAfter() {
        save("100", "5", "40");
        save("200", "1", "2");

        List<RangeChange> changes = rangeService.applyToAll("10", "100", TEST_SYS_USER_ID);

        assertEquals(List.of("200", "400"), changes.stream().map(change -> change.methodId).sorted().toList());
        RangeChange pcr = changes.stream().filter(change -> "200".equals(change.methodId)).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("1").compareTo(pcr.before.low));
        assertEquals(0, new BigDecimal("40").compareTo(pcr.after.high));
        RangeChange manual = changes.stream().filter(change -> "400".equals(change.methodId)).findFirst().orElseThrow();
        assertNull("it had no range before", manual.before);
        for (String methodId : List.of("100", "200", "400")) {
            assertEquals("5-40 mg/dL", stored(methodId));
        }
        assertEquals("nothing left to change", 0, rangeService.applyToAll("10", "100", TEST_SYS_USER_ID).size());
    }

    @Test
    public void applyToAllNeedsASourceWithARange() {
        assertThrows(IllegalArgumentException.class, () -> rangeService.applyToAll("10", "100", TEST_SYS_USER_ID));
        assertThrows(IllegalArgumentException.class, () -> rangeService.applyToAll("10", null, TEST_SYS_USER_ID));
    }

    @Test
    public void clearingDeletesTheRowAndCanBeRepeated() {
        save("100", "5", "40");
        rangeService.clear("10", "100", TEST_SYS_USER_ID);
        rangeService.clear("10", "100", TEST_SYS_USER_ID);
        assertNull(stored("100"));
    }

    @Test
    public void takingAMethodOffTheTestDeletesOnlyItsRange() {
        save("100", "5", "40");
        save("200", "1", "2");

        testMethodService.removeLink("1000", TEST_SYS_USER_ID);

        assertNull(stored("100"));
        assertEquals("1-2 mg/dL", stored("200"));
    }
}
