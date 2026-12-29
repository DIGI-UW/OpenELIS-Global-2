package org.openelisglobal.qc.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.qc.dao.QCResultDAO;
import org.openelisglobal.qc.dao.QCStatisticsDAO;
import org.openelisglobal.qc.service.calculator.SampleStatistics;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.QCStatistics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service implementation for QC Statistics calculation and management.
 * Implements statistical calculations per US6.
 */
@Service
public class QCStatisticsServiceImpl extends AuditableBaseObjectServiceImpl<QCStatistics, String>
        implements QCStatisticsService {

    private static final int SCALE = 5;

    @Autowired
    private QCStatisticsDAO statisticsDAO;

    @Autowired
    private QCResultDAO resultDAO;

    @Autowired
    private UserContextHolder userContextHolder;

    public QCStatisticsServiceImpl() {
        super(QCStatistics.class);
    }

    @Override
    protected QCStatisticsDAO getBaseObjectDAO() {
        return statisticsDAO;
    }

    @Override
    @Transactional
    public QCStatistics calculateInitialRunsStatistics(String controlLotId, Integer requiredRuns)
            throws IllegalArgumentException {
        return calculateInitialRunsStatistics(controlLotId, requiredRuns, null);
    }

    @Override
    @Transactional
    public QCStatistics calculateInitialRunsStatistics(String controlLotId, Integer requiredRuns, Integer systemUserId)
            throws IllegalArgumentException {
        // Initial-runs statistics must use the earliest N runs in chronological order.
        List<QCResult> results = resultDAO.findByControlLotIdOrderByRunDateTime(controlLotId);
        validateSampleSize(requiredRuns, results);
        return buildAndPersistStatistics(controlLotId, results.subList(0, requiredRuns), requiredRuns, "INITIAL_RUNS",
                systemUserId);
    }

    @Override
    @Transactional
    public QCStatistics calculateRollingStatistics(String controlLotId, Integer windowSize)
            throws IllegalArgumentException {
        return calculateRollingStatistics(controlLotId, windowSize, null);
    }

    @Override
    @Transactional
    public QCStatistics calculateRollingStatistics(String controlLotId, Integer windowSize, Integer systemUserId)
            throws IllegalArgumentException {
        // Use the most recent N results for rolling window. findByControlLot orders
        // by run date DESC, so the newest runs are at the head of the list.
        List<QCResult> results = resultDAO.findByControlLot(controlLotId);
        validateSampleSize(windowSize, results);
        return buildAndPersistStatistics(controlLotId, results.subList(0, windowSize), windowSize, "ROLLING",
                systemUserId);
    }

    private void validateSampleSize(Integer requestedRuns, List<QCResult> results) {
        if (requestedRuns == null || requestedRuns < 2) {
            throw new IllegalArgumentException("At least 2 runs are required to calculate statistics");
        }
        if (results.size() < requestedRuns) {
            throw new IllegalArgumentException(
                    String.format("Insufficient data: %d results found, %d required", results.size(), requestedRuns));
        }
    }

    private QCStatistics buildAndPersistStatistics(String controlLotId, List<QCResult> sampleResults, int numValues,
            String calculationMethod, Integer explicitSystemUserId) {
        Integer resolvedUserId = resolveSystemUserId(explicitSystemUserId);
        SampleStatistics stats = SampleStatistics.of(sampleResults, SCALE);

        invalidateOldStatistics(controlLotId);

        Timestamp now = new Timestamp(System.currentTimeMillis());
        QCStatistics statistics = new QCStatistics();
        statistics.setId(UUID.randomUUID().toString());
        statistics.setControlLotId(controlLotId);
        statistics.setMean(stats.mean());
        statistics.setStandardDeviation(stats.standardDeviation());
        statistics.setNumValues(numValues);
        statistics.setCalculationMethod(calculationMethod);
        statistics.setCalculationDate(now);
        statistics.setValidityStart(now);
        statistics.setSystemUserId(resolvedUserId);
        statistics.setSysUserId(String.valueOf(resolvedUserId));

        String id = statisticsDAO.insert(statistics);
        return statisticsDAO.get(id).orElse(null);
    }

    private Integer resolveSystemUserId(Integer explicitSystemUserId) {
        if (explicitSystemUserId != null) {
            return explicitSystemUserId;
        }
        return Integer.valueOf(userContextHolder.requireSysUserId());
    }

    @Override
    @Transactional(readOnly = true)
    public QCStatistics getLatestStatistics(String controlLotId) {
        return statisticsDAO.findLatestByControlLot(controlLotId);
    }

    @Override
    public BigDecimal calculateMean(List<QCResult> results) throws IllegalArgumentException {
        return SampleStatistics.mean(results, SCALE);
    }

    @Override
    public BigDecimal calculateStandardDeviation(List<QCResult> results) throws IllegalArgumentException {
        return SampleStatistics.of(results, SCALE).standardDeviation();
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCStatistics> getStatisticsByMethod(String controlLotId, String calculationMethod) {
        return statisticsDAO.findByCalculationMethod(controlLotId, calculationMethod);
    }

    @Override
    @Transactional
    public QCStatistics updateStatistics(QCStatistics statistics) {
        return statisticsDAO.update(statistics);
    }

    @Override
    @Transactional
    public void invalidateOldStatistics(String controlLotId) {
        QCStatistics latest = statisticsDAO.findLatestByControlLot(controlLotId);
        if (latest != null && latest.getValidityEnd() == null) {
            latest.setValidityEnd(new Timestamp(System.currentTimeMillis()));
            statisticsDAO.update(latest);
        }
    }
}
