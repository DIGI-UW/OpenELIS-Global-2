package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import java.util.List;

/**
 * Combined reagent name and lot number search with FIFO (receiptDate ASC) lot
 * ordering for Result Entry fallback reagent capture (#3530).
 */
public interface ReagentSearchService {

    int MAX_SEARCH_RESULTS = 20;
    int EXPIRING_SOON_DAYS = 7;

    List<ReagentSearchMatch> search(String query);

    List<ReagentLotOption> getFifoLotsForReagent(Long reagentId);

    record ReagentSearchMatch(String matchType, Long reagentId, String reagentName, String unit,
            Integer reorderThreshold, int activeLotCount, Long lotId, String lotNumber, Timestamp expirationDate,
            Timestamp receiptDate, Double remainingQuantity, boolean expired, boolean expiringSoon, boolean selectable,
            boolean fifoSuggested) {
    }

    record ReagentLotOption(Long lotId, String lotNumber, Long reagentId, String reagentName, String unit,
            Integer reorderThreshold, Timestamp expirationDate, Timestamp receiptDate, Double remainingQuantity,
            boolean expired, boolean expiringSoon, boolean selectable, boolean fifoSuggested, String status,
            String qcStatus) {
    }
}
