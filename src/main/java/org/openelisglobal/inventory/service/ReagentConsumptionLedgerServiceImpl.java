package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import org.openelisglobal.inventory.valueholder.InventoryEnums.LotStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.ReferenceType;
import org.openelisglobal.inventory.valueholder.InventoryEnums.TransactionType;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReagentConsumptionLedgerServiceImpl implements ReagentConsumptionLedgerService {

    @Autowired
    private InventoryLotService inventoryLotService;

    @Autowired
    private InventoryTransactionService transactionService;

    @Autowired
    private InventoryUsageService usageService;

    @Override
    @Transactional(noRollbackFor = { InventoryLotUnavailableException.class, IllegalArgumentException.class })
    public InventoryUsage applyConsumption(Long lotId, Double quantity, Long testResultId, Long analysisId,
            String sourceType, String sourceTestId, String unit, String sysUserId) {
        if (lotId == null) {
            throw new IllegalArgumentException("lotId is required");
        }
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("Quantity used must be greater than 0");
        }

        InventoryLot lot = inventoryLotService.getForUpdate(lotId);
        if (lot == null) {
            throw new InventoryLotUnavailableException("INVENTORY_LOT_NOT_FOUND", String.valueOf(lotId));
        }
        validateConsumableLot(lot, quantity);

        double remaining = roundTwoDecimals(lot.getCurrentQuantity() - quantity);
        lot.setCurrentQuantity(remaining);
        if (remaining == 0.0) {
            lot.setStatus(LotStatus.CONSUMED);
        }
        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
        inventoryLotService.update(lot);

        String resolvedSource = sourceType != null && !sourceType.isBlank() ? sourceType : "RESULT_ENTRY";
        String refType = testResultId != null ? ReferenceType.TEST_RESULT.name() : ReferenceType.MANUAL.name();
        String notes = analysisId != null ? resolvedSource + " consumption for analysis " + analysisId
                : resolvedSource + " consumption";
        transactionService.recordTransaction(lot.getId(), TransactionType.CONSUMPTION, -quantity, remaining,
                testResultId, refType, notes, sysUserId);

        return usageService.recordUsageEvent(lot, quantity, testResultId, analysisId, resolvedSource, sourceTestId,
                unit, null, sysUserId);
    }

    @Override
    @Transactional
    public InventoryUsage applyCredit(Long lotId, Double creditQuantity, Long testResultId, Long analysisId,
            String sourceType, String sourceTestId, String unit, String voidedEventIds, String sysUserId) {
        if (lotId == null) {
            throw new IllegalArgumentException("lotId is required");
        }
        if (creditQuantity == null || creditQuantity <= 0) {
            throw new IllegalArgumentException("Credit quantity must be greater than 0");
        }

        InventoryLot lot = inventoryLotService.getForUpdate(lotId);
        if (lot == null) {
            throw new IllegalArgumentException("Lot not found: " + lotId);
        }

        double current = lot.getCurrentQuantity() == null ? 0.0 : lot.getCurrentQuantity();
        double restored = roundTwoDecimals(current + creditQuantity);
        lot.setCurrentQuantity(restored);
        if (lot.getStatus() == LotStatus.CONSUMED && restored > 0.0) {
            lot.setStatus(LotStatus.ACTIVE);
        }
        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
        inventoryLotService.update(lot);

        String resolvedSource = sourceType != null && !sourceType.isBlank() ? sourceType : "RESULT_EDIT";
        String notes = analysisId != null ? resolvedSource + " credit for analysis " + analysisId
                : resolvedSource + " credit";
        transactionService.recordTransaction(lot.getId(), TransactionType.ADJUSTMENT, creditQuantity, restored,
                testResultId, ReferenceType.TEST_RESULT.name(), notes, sysUserId);

        return usageService.recordUsageEvent(lot, -creditQuantity, testResultId, analysisId, resolvedSource,
                sourceTestId, unit, voidedEventIds, sysUserId);
    }

    private void validateConsumableLot(InventoryLot lot, Double quantityNeeded) {
        String lotNumber = lot.getLotNumber();
        if (lot.isExpired()) {
            throw new InventoryLotUnavailableException("INVENTORY_LOT_EXPIRED", lotNumber);
        }
        if (lot.getQcStatus() != QCStatus.PASSED) {
            String code = lot.getQcStatus() == QCStatus.FAILED ? "INVENTORY_LOT_QC_FAILED"
                    : "INVENTORY_LOT_QC_NOT_PASSED";
            throw new InventoryLotUnavailableException(code, lotNumber);
        }
        if (lot.getStatus() != LotStatus.ACTIVE && lot.getStatus() != LotStatus.IN_USE) {
            String status = lot.getStatus() == null ? "STATUS_UNKNOWN" : lot.getStatus().name();
            throw new InventoryLotUnavailableException("INVENTORY_LOT_" + status, lotNumber);
        }
        if (lot.getCurrentQuantity() == null || lot.getCurrentQuantity() < quantityNeeded) {
            throw new InventoryLotUnavailableException("INVENTORY_LOT_INSUFFICIENT_QUANTITY", lotNumber);
        }
    }

    private static double roundTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
