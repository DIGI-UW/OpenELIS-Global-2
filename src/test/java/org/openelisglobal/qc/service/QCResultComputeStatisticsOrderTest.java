package org.openelisglobal.qc.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.qc.builder.QCResultBuilder;
import org.openelisglobal.qc.dao.QCResultDAO;
import org.openelisglobal.qc.service.calculator.InitialRunsCalculator;
import org.openelisglobal.qc.service.calculator.RollingCalculator;
import org.openelisglobal.qc.valueholder.QCControlLot;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.QCStatistics;
import org.springframework.test.util.ReflectionTestUtils;

public class QCResultComputeStatisticsOrderTest {

    private QCResultDAO resultDAO;
    private QCResultServiceImpl service;

    @Before
    public void setUp() {
        resultDAO = mock(QCResultDAO.class);
        service = new QCResultServiceImpl();
        ReflectionTestUtils.setField(service, "resultDAO", resultDAO);
        ReflectionTestUtils.setField(service, "statisticsCalculators",
                Arrays.asList(new InitialRunsCalculator(), new RollingCalculator()));
    }

    @Test
    public void computeStatistics_initialRuns_queriesAscendingOrder() {
        QCControlLot lot = new QCControlLot();
        lot.setId("lot-initial");
        lot.setCalculationMethod("INITIAL_RUNS");
        lot.setInitialRunsCount(4);

        List<QCResult> ascResults = createResults("lot-initial", "100.0", "100.0", "100.0", "100.0", "200.0", "200.0");
        when(resultDAO.findByControlLotIdOrderByRunDateTime("lot-initial")).thenReturn(ascResults);

        QCStatistics stats = ReflectionTestUtils.invokeMethod(service, "computeStatistics", lot);

        assertNotNull(stats);
        assertEquals(0, new BigDecimal("100.0").compareTo(stats.getMean()));
        verify(resultDAO).findByControlLotIdOrderByRunDateTime("lot-initial");
        verify(resultDAO, never()).findByControlLot(anyString());
    }

    @Test
    public void computeStatistics_rolling_queriesDescendingOrder() {
        QCControlLot lot = new QCControlLot();
        lot.setId("lot-rolling");
        lot.setCalculationMethod("ROLLING");
        lot.setInitialRunsCount(4);

        List<QCResult> descResults = createResults("lot-rolling", "200.0", "200.0", "200.0", "200.0", "100.0", "100.0");
        when(resultDAO.findByControlLot("lot-rolling")).thenReturn(descResults);

        QCStatistics stats = ReflectionTestUtils.invokeMethod(service, "computeStatistics", lot);

        assertNotNull(stats);
        assertEquals(0, new BigDecimal("200.0").compareTo(stats.getMean()));
        verify(resultDAO).findByControlLot("lot-rolling");
        verify(resultDAO, never()).findByControlLotIdOrderByRunDateTime(anyString());
    }

    private List<QCResult> createResults(String lotId, String... values) {
        return Arrays.stream(values)
                .map(v -> QCResultBuilder.create().withControlLotId(lotId).withResultValue(v)
                        .withRunDateTime(new Timestamp(System.currentTimeMillis())).build())
                .collect(java.util.stream.Collectors.toList());
    }
}
