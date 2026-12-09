package org.openelisglobal.testResult;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A test results file keeps its good rows when the database refuses one row.
 * The file used to run in one transaction, so the refused row marked it
 * rollback-only and the commit dropped every result of the file (OGC-1751).
 */
public class TestResultConfigurationHandlerRowFailureTest extends BaseWebContextSensitiveTest {

    @Autowired
    @Qualifier("testResultConfigurationHandler")
    private DomainConfigurationHandler handler;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/test-result.xml");
    }

    @Test
    public void aResultRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        handler.processConfiguration(csv("testName,resultType,resultValue,flags\n" //
                + "Blood Test,T,Row Failure A,\n" //
                + "Blood Test,T,Row Failure B," + "F".repeat(11) + "\n" //
                + "Urine Test,T,Row Failure C,\n"), "row-failure-test-results.csv");

        assertEquals(List.of("Row Failure A"), rowFailureValuesOf(1));
        assertEquals(List.of("Row Failure C"), rowFailureValuesOf(2));
        assertEquals("SUMMARY file=row-failure-test-results.csv domain=test-results created=2 updated=0 skipped=1",
                handler.getLastSummary().toLine());
    }

    @Test
    public void aFileWhoseRowsAreAllAcceptedLoadsEveryRow() throws Exception {
        handler.processConfiguration(csv("testName,resultType,resultValue,flags\n" //
                + "Blood Test,T,Row Failure A,\n" //
                + "Blood Test,T,Row Failure B,F\n" //
                + "Urine Test,T,Row Failure C,\n"), "row-failure-test-results.csv");

        assertEquals(List.of("Row Failure A", "Row Failure B"), rowFailureValuesOf(1));
        assertEquals(List.of("Row Failure C"), rowFailureValuesOf(2));
    }

    private List<String> rowFailureValuesOf(int testId) {
        return jdbcTemplate.queryForList("SELECT value FROM clinlims.test_result WHERE test_id = ?"
                + " AND value LIKE 'Row Failure %' ORDER BY value", String.class, testId);
    }

    private static ByteArrayInputStream csv(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
