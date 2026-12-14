package org.openelisglobal.qc.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.qc.dao.QCControlLotDAO;
import org.openelisglobal.qc.dao.QCStatisticsDAO;
import org.openelisglobal.qc.valueholder.QCControlLot;
import org.openelisglobal.qc.valueholder.QCControlLotStatus;
import org.openelisglobal.qc.valueholder.QCStatistics;
import org.openelisglobal.qc.valueholder.WestgardRuleConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service implementation for QC Control Lot management. Implements business
 * logic for control lot lifecycle per US6.
 */
@Service
public class QCControlLotServiceImpl extends AuditableBaseObjectServiceImpl<QCControlLot, String>
        implements QCControlLotService {

    @Autowired
    private org.openelisglobal.test.service.TestService testService;

    @Autowired
    private QCControlLotDAO controlLotDAO;

    @Autowired
    private QCStatisticsDAO statisticsDAO;

    @Autowired
    private QCControlLotValidator validator;

    @Autowired
    private WestgardRuleConfigService ruleConfigService;

    public QCControlLotServiceImpl() {
        super(QCControlLot.class);
        this.auditTrailLog = true;
    }

    @Override
    protected QCControlLotDAO getBaseObjectDAO() {
        return controlLotDAO;
    }

    @Override
    @Transactional
    public QCControlLot createControlLot(QCControlLot controlLot) throws IllegalArgumentException {
        // All lots start as ESTABLISHMENT — validated before insert
        controlLot.setStatus(QCControlLotStatus.ESTABLISHMENT);
        validator.validate(controlLot);

        String id = controlLotDAO.insert(controlLot);
        QCControlLot persisted = controlLotDAO.get(id).orElse(null);

        // MANUFACTURER_FIXED: seed stats, then activate (validator runs again)
        if (persisted != null && "MANUFACTURER_FIXED".equals(persisted.getCalculationMethod())) {
            seedManufacturerStatistics(persisted);
            persisted.setStatus(QCControlLotStatus.ACTIVE);
            validator.validate(persisted);
            controlLotDAO.update(persisted);
        }

        // Seed default Westgard rule configs if none exist for this test+instrument.
        // Skipped for bench lots: westgard_rule_config is keyed (test_id,
        // instrument_id) with instrument_id still NOT NULL, so there is nothing to
        // key a bench config on. A manual method's limits come from the fixed
        // manufacturer mean/SD anyway, not from run-history rules.
        if (persisted != null && StringUtils.isNotBlank(persisted.getInstrumentId())) {
            ensureRuleConfigsExist(persisted.getTestId(), persisted.getInstrumentId());
        }

        return persisted;
    }

    @Override
    @Transactional
    public QCControlLot update(QCControlLot controlLot) {
        // For MANUFACTURER_FIXED: seed stats before validation so ACTIVE check passes
        if ("MANUFACTURER_FIXED".equals(controlLot.getCalculationMethod()) && controlLot.getManufacturerMean() != null
                && controlLot.getManufacturerStdDev() != null) {
            invalidateExistingStatistics(controlLot.getId());
            seedManufacturerStatistics(controlLot);
        }

        validator.validate(controlLot);
        return super.update(controlLot);
    }

    @Override
    @Transactional
    public QCControlLot activateControlLot(String controlLotId) {
        QCControlLot controlLot = controlLotDAO.get(controlLotId).orElse(null);
        if (controlLot == null) {
            throw new IllegalArgumentException("Control lot not found: " + controlLotId);
        }

        controlLot.setStatus(QCControlLotStatus.ACTIVE);
        validator.validate(controlLot);
        controlLotDAO.update(controlLot);
        return controlLot;
    }

    @Override
    @Transactional
    public QCControlLot deactivateControlLot(String controlLotId) {
        QCControlLot controlLot = controlLotDAO.get(controlLotId).orElse(null);
        if (controlLot != null) {
            controlLot.setStatus(QCControlLotStatus.EXPIRED);
            controlLotDAO.update(controlLot);
        }
        return controlLot;
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCControlLot> getActiveControlLots(String testId, String instrumentId) {
        return withTestNames(controlLotDAO.getActiveByTestAndInstrument(testId, instrumentId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCControlLot> getActiveBenchControlLots(String testId) {
        return withTestNames(controlLotDAO.getActiveBenchByTest(testId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCControlLot> getActiveBenchControlLotsByProductNames(java.util.Collection<String> lowerNames) {
        return controlLotDAO.getActiveBenchByProductNames(lowerNames);
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCControlLot> getActiveControlLotsByInstrument(String instrumentId) {
        return withTestNames(controlLotDAO.getActiveByInstrument(instrumentId));
    }

    private List<QCControlLot> withTestNames(List<QCControlLot> lots) {
        java.util.Map<String, String> names = new java.util.HashMap<>();
        for (org.openelisglobal.test.valueholder.Test test : testService
                .getTestsByIds(lots.stream().map(QCControlLot::getTestId).distinct().toList())) {
            names.put(test.getId(), test.getLocalizedName());
        }
        for (QCControlLot lot : lots) {
            String name = names.get(lot.getTestId());
            lot.setTestName(name == null || name.isBlank() ? lot.getTestId() : name);
        }
        return lots;
    }

    @Override
    @Transactional(readOnly = true)
    public QCControlLot getControlLotByLotNumber(String lotNumber) {
        return controlLotDAO.getByLotNumber(lotNumber);
    }

    @Override
    @Transactional
    public void checkAndExpireLots(String testId, String instrumentId) {
        List<QCControlLot> activeLots = controlLotDAO.getActiveByTestAndInstrument(testId, instrumentId);
        Timestamp now = new Timestamp(System.currentTimeMillis());

        for (QCControlLot lot : activeLots) {
            if (lot.getExpirationDate() != null && lot.getExpirationDate().before(now)) {
                lot.setStatus(QCControlLotStatus.EXPIRED);
                controlLotDAO.update(lot);
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<QCControlLot> getAllControlLots() {
        return controlLotDAO.getAll();
    }

    private void invalidateExistingStatistics(String controlLotId) {
        QCStatistics existing = statisticsDAO.findLatestByControlLot(controlLotId);
        if (existing != null && existing.getValidityEnd() == null) {
            existing.setValidityEnd(new Timestamp(System.currentTimeMillis()));
            statisticsDAO.update(existing);
        }
    }

    /**
     * Ensure Westgard rule configs exist for a test+instrument combination. Creates
     * STANDARD preset defaults if none exist, so that rule evaluation is active
     * from the first QC result.
     */
    private void ensureRuleConfigsExist(String testId, String instrumentId) {
        List<WestgardRuleConfig> existing = ruleConfigService.findByTestAndInstrument(testId, instrumentId);
        if (existing.isEmpty()) {
            ruleConfigService.createDefaultConfig(testId, instrumentId);
            LogEvent.logInfo(this.getClass().getName(), "ensureRuleConfigsExist",
                    "Seeded default Westgard rule configs for test " + testId + ", instrument " + instrumentId);
        }
    }

    private void seedManufacturerStatistics(QCControlLot controlLot) {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        QCStatistics stats = new QCStatistics();
        stats.setId(UUID.randomUUID().toString());
        stats.setControlLotId(controlLot.getId());
        stats.setMean(BigDecimal.valueOf(controlLot.getManufacturerMean()));
        stats.setStandardDeviation(BigDecimal.valueOf(controlLot.getManufacturerStdDev()));
        stats.setNumValues(0);
        stats.setCalculationMethod("MANUFACTURER_FIXED");
        stats.setCalculationDate(now);
        stats.setValidityStart(now);
        stats.setSystemUserId(controlLot.getSystemUserId());

        statisticsDAO.insert(stats);
    }
}
