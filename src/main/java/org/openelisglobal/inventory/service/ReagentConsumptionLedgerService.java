package org.openelisglobal.inventory.service;

import org.openelisglobal.inventory.valueholder.InventoryUsage;

/**
 * Atomic per-lot consumption and compensating-credit ledger operations. Each
 * method executes inside a single transaction updating
 * {@code InventoryLot.currentQuantity}, {@code InventoryTransaction}, and
 * {@code InventoryUsage} together (#3530).
 */
public interface ReagentConsumptionLedgerService {

    InventoryUsage applyConsumption(Long lotId, Double quantity, Long testResultId, Long analysisId, String sourceType,
            String sourceTestId, String unit, String sysUserId);

    InventoryUsage applyCredit(Long lotId, Double creditQuantity, Long testResultId, Long analysisId, String sourceType,
            String sourceTestId, String unit, String voidedEventIds, String sysUserId);
}
