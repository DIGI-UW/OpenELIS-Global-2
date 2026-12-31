package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.inventory.dao.InventoryItemDAO;
import org.openelisglobal.inventory.dao.InventoryLotDAO;
import org.openelisglobal.inventory.dao.InventoryUsageDAO;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryUsageServiceImpl extends AuditableBaseObjectServiceImpl<InventoryUsage, Long>
        implements InventoryUsageService {

    @Autowired
    private InventoryUsageDAO inventoryUsageDAO;

    @Autowired
    private InventoryLotDAO inventoryLotDAO;

    @Autowired
    private InventoryItemDAO inventoryItemDAO;

    public InventoryUsageServiceImpl() {
        super(InventoryUsage.class);
    }

    @Override
    protected InventoryUsageDAO getBaseObjectDAO() {
        return inventoryUsageDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByTestResultId(Long testResultId) {
        return inventoryUsageDAO.getByTestResultId(testResultId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByLotId(Long lotId) {
        return inventoryUsageDAO.getByLotId(lotId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByInventoryItemId(Long itemId) {
        return inventoryUsageDAO.getByInventoryItemId(itemId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByAnalysisId(Long analysisId) {
        return inventoryUsageDAO.getByAnalysisId(analysisId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByAnalysisIdChronological(Long analysisId) {
        return inventoryUsageDAO.getByAnalysisIdChronological(analysisId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByDateRange(Timestamp startDate, Timestamp endDate) {
        return inventoryUsageDAO.getByDateRange(startDate, endDate);
    }

    @Override
    @Transactional
    public InventoryUsage recordUsage(Long lotId, Long itemId, Double quantityUsed, Long testResultId, Long analysisId,
            String sysUserId) {

        InventoryLot lot = inventoryLotDAO.get(lotId)
                .orElseThrow(() -> new IllegalArgumentException("Lot not found: " + lotId));

        InventoryItem item = inventoryItemDAO.get(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Inventory item not found: " + itemId));

        if (!item.getId().equals(lot.getInventoryItem().getId())) {
            throw new IllegalArgumentException("Lot does not belong to inventory item: " + itemId);
        }
        return recordUsage(lot, quantityUsed, testResultId, analysisId, sysUserId);
    }

    @Override
    @Transactional
    public InventoryUsage recordUsage(InventoryLot lot, Double quantityUsed, Long testResultId, Long analysisId,
            String sysUserId) {
        if (quantityUsed == null || quantityUsed <= 0) {
            throw new IllegalArgumentException("Quantity used must be greater than 0");
        }
        return recordUsageEvent(lot, quantityUsed, testResultId, analysisId, null, null, null, null, sysUserId);
    }

    @Override
    @Transactional
    public InventoryUsage recordUsageEvent(InventoryLot lot, Double quantityUsed, Long testResultId, Long analysisId,
            String sourceType, String sourceTestId, String unit, String voidedEventIds, String sysUserId) {
        if (lot == null || lot.getInventoryItem() == null) {
            throw new IllegalArgumentException("Managed inventory lot is required");
        }

        if (quantityUsed == null || quantityUsed == 0.0) {
            throw new IllegalArgumentException("Quantity used must be non-zero");
        }

        InventoryUsage usage = new InventoryUsage();
        usage.setLot(lot);
        usage.setInventoryItem(lot.getInventoryItem());
        usage.setQuantityUsed(quantityUsed);
        usage.setTestResultId(testResultId);
        usage.setAnalysisId(analysisId);
        usage.setSourceType(sourceType);
        usage.setSourceTestId(sourceTestId);
        usage.setUnit(unit != null ? unit : lot.getInventoryItem().getUnits());
        usage.setVoidedEventIds(voidedEventIds);
        usage.setUsageDate(new Timestamp(System.currentTimeMillis()));
        usage.setSysUserId(sysUserId);
        usage.setPerformedByUser(Integer.valueOf(sysUserId));

        Long id = insert(usage);
        return get(id);
    }
}
