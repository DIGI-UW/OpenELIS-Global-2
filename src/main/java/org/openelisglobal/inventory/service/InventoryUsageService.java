package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.inventory.valueholder.InventoryUsage;

public interface InventoryUsageService extends BaseObjectService<InventoryUsage, Long> {

    /**
     * Get usage records by test result ID (for Lot Traceability Report)
     */
    List<InventoryUsage> getByTestResultId(Long testResultId);

    /**
     * Get usage records by lot ID
     */
    List<InventoryUsage> getByLotId(Long lotId);

    /**
     * Get usage records by inventory item ID
     */
    List<InventoryUsage> getByInventoryItemId(Long itemId);

    /**
     * Get usage records by analysis ID
     */
    List<InventoryUsage> getByAnalysisId(Long analysisId);

    /**
     * Get usage records by analysis ID chronologically with item &amp; lot fetched.
     */
    List<InventoryUsage> getByAnalysisIdChronological(Long analysisId);

    /** Usage with startDate <= usageDate < endDate. */
    List<InventoryUsage> getByDateRange(Timestamp startDate, Timestamp endDate);

    /**
     * Record inventory usage for a test result
     *
     * @param lotId        The lot ID used
     * @param itemId       The inventory item ID
     * @param quantityUsed The quantity consumed
     * @param testResultId The test result ID
     * @param analysisId   The analysis ID
     * @param sysUserId    The user performing the action
     * @return The created usage record
     */
    InventoryUsage recordUsage(Long lotId, Long itemId, Double quantityUsed, Long testResultId, Long analysisId,
            String sysUserId);

    /** Records usage for an already validated, managed lot. */
    InventoryUsage recordUsage(InventoryLot lot, Double quantityUsed, Long testResultId, Long analysisId,
            String sysUserId);

    /**
     * Records an immutable consumption (> 0) or compensating credit (< 0) event
     * with source provenance and superseded event IDs.
     */
    InventoryUsage recordUsageEvent(InventoryLot lot, Double quantityUsed, Long testResultId, Long analysisId,
            String sourceType, String sourceTestId, String unit, String voidedEventIds, String sysUserId);
}
