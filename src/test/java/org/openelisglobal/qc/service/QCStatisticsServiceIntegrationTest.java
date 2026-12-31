package org.openelisglobal.qc.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.qc.dao.QCResultDAO;
import org.openelisglobal.qc.dao.QCStatisticsDAO;
import org.openelisglobal.qc.valueholder.QCControlLot;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.QCSource;
import org.openelisglobal.qc.valueholder.QCStatistics;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integration tests verifying real PostgreSQL persistence and chronological
 * window selection in {@link QCStatisticsService} and {@link QCResultService}.
 */
public class QCStatisticsServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String TEST_ID = "1";
    private static final String ANALYZER_ID = "1";
    private static final String LOT_ID = "lot-initial-runs";

    @Autowired
    private QCStatisticsService statisticsService;

    @Autowired
    private QCControlLotService controlLotService;

    @Autowired
    private QCResultService qcResultService;

    @Autowired
    private QCResultDAO qcResultDAO;

    @Autowired
    private QCStatisticsDAO qcStatisticsDAO;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/qc-initial-runs.xml");
        authenticateAs("testUser");
    }

    @Test
    public void calculateInitialRunsAndRolling_persistsWithIdUserAndCorrectChronologicalWindows() {
        // Earliest 5 runs have value 100.0; 3 later runs have value 200.0.
        for (int day = 1; day <= 5; day++) {
            seedResult(LOT_ID, new BigDecimal("100.0"), LocalDateTime.of(2025, 1, day, 10, 0));
        }
        for (int day = 6; day <= 8; day++) {
            seedResult(LOT_ID, new BigDecimal("200.0"), LocalDateTime.of(2025, 1, day, 10, 0));
        }

        // Recalculate INITIAL_RUNS(5): must persist with id/sys_user_id and use the
        // earliest 5 runs (mean 100.0).
        QCStatistics initialStats = statisticsService.calculateInitialRunsStatistics(LOT_ID, 5);
        assertNotNull(initialStats);
        assertNotNull(initialStats.getId());
        assertEquals(Integer.valueOf(1), initialStats.getSystemUserId());
        assertEquals("INITIAL_RUNS", initialStats.getCalculationMethod());
        assertEquals(Integer.valueOf(5), initialStats.getNumValues());
        assertEquals(0, new BigDecimal("100.00000").compareTo(initialStats.getMean()));
        assertEquals(0, new BigDecimal("0.00000").compareTo(initialStats.getStandardDeviation()));
        assertNull(initialStats.getValidityEnd());

        // Recalculate ROLLING(5): must persist with id/sys_user_id and use the newest
        // 5 runs (two 100.0 + three 200.0 => mean 160.0), invalidating prior stats.
        QCStatistics rollingStats = statisticsService.calculateRollingStatistics(LOT_ID, 5);
        assertNotNull(rollingStats);
        assertNotNull(rollingStats.getId());
        assertEquals(Integer.valueOf(1), rollingStats.getSystemUserId());
        assertEquals("ROLLING", rollingStats.getCalculationMethod());
        assertEquals(Integer.valueOf(5), rollingStats.getNumValues());
        assertEquals(0, new BigDecimal("160.00000").compareTo(rollingStats.getMean()));
        assertNull(rollingStats.getValidityEnd());

        List<QCStatistics> allStats = qcStatisticsDAO.findAllByControlLot(LOT_ID);
        assertEquals(2, allStats.size());
        assertEquals("Exactly one prior statistics row should be invalidated", 1L,
                allStats.stream().filter(s -> s.getValidityEnd() != null).count());
    }

    @Test
    public void bootstrapInitialRuns_withPreexistingExtraRuns_usesEarliestRuns() {
        QCControlLot lot = new QCControlLot();
        lot.setId(UUID.randomUUID().toString());
        lot.setLotNumber("LOT-BOOT-ORDER-" + System.currentTimeMillis());
        lot.setProductName("Glucose Control Level 2");
        lot.setControlLevel("HIGH");
        lot.setTestId(TEST_ID);
        lot.setInstrumentId(ANALYZER_ID);
        lot.setCalculationMethod("INITIAL_RUNS");
        lot.setInitialRunsCount(5);
        lot.setActivationDate(new Timestamp(System.currentTimeMillis()));
        lot.setSystemUserId(1);
        QCControlLot created = controlLotService.createControlLot(lot);

        // Seed 5 early runs (100.0) and 1 later run (200.0) before bootstrap.
        for (int day = 1; day <= 5; day++) {
            seedResult(created.getId(), new BigDecimal("100.0"), LocalDateTime.of(2025, 2, day, 9, 0));
        }
        seedResult(created.getId(), new BigDecimal("200.0"), LocalDateTime.of(2025, 2, 6, 9, 0));

        // Adding another later run (200.0) triggers tryBootstrapStatistics with 7
        // total runs present; InitialRunsCalculator must still select the earliest 5.
        qcResultService.createQCResult(ANALYZER_ID, TEST_ID, created.getId(), "HIGH", new BigDecimal("200.0"), "mg/dL",
                LocalDateTime.of(2025, 2, 7, 9, 0));

        QCStatistics bootstrapped = statisticsService.getLatestStatistics(created.getId());
        assertNotNull(bootstrapped);
        assertEquals("INITIAL_RUNS", bootstrapped.getCalculationMethod());
        assertEquals(0, new BigDecimal("100.00000").compareTo(bootstrapped.getMean()));
    }

    private void seedResult(String controlLotId, BigDecimal value, LocalDateTime runTime) {
        QCResult result = new QCResult();
        result.setId(UUID.randomUUID().toString());
        result.setControlLotId(controlLotId);
        result.setTestId(TEST_ID);
        result.setInstrumentId(ANALYZER_ID);
        result.setResultValue(value);
        result.setSource(QCSource.ASTM);
        result.setUnitOfMeasure("mg/dL");
        result.setRunDateTime(Timestamp.valueOf(runTime));
        result.setResultStatus("PENDING");
        result.setNonConformityFlag(false);
        result.setSystemUserId(1);
        result.setSysUserId("1");
        qcResultDAO.insert(result);
    }
}
