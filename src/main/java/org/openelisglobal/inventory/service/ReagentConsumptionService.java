package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.inventory.valueholder.InventoryUsage;

/**
 * Orchestrates reagent consumption events, result-edit reconciliation,
 * void/rejection auto-credits, and audit trail queries (#3530).
 */
public interface ReagentConsumptionService {

    int MAX_ENTRIES_PER_RESULT = 12;

    InventoryUsage recordConsumptionEvent(ConsumptionEventRequest request, String sysUserId);

    ReconcileResult reconcileAnalysisUsage(ReconcileRequest request, String sysUserId);

    List<UsageEventSummary> voidForAnalysis(Long analysisId, Long testResultId, String sourceTestId, String sysUserId);

    AnalysisUsageState getAnalysisUsageState(Long analysisId);

    record ConsumptionEventRequest(Long reagentLotId, Double quantityUsed, String unit, String sourceType,
            Long sourceResultId, Long sourceAnalysisId, String sourceTestId) {
    }

    record ReagentEntryInput(Long reagentLotId, Double quantityUsed, String unit) {
    }

    record ReconcileRequest(Long analysisId, Long testResultId, String testId, List<ReagentEntryInput> entries) {
    }

    record UsageEventSummary(Long id, Long lotId, String lotNumber, Long reagentId, String reagentName,
            Double quantityUsed, String unit, String sourceType, String voidedEventIds, Timestamp usageDate,
            Integer performedByUser) {
    }

    record ActiveReagentEntry(Long lotId, String lotNumber, Long reagentId, String reagentName, Double quantityUsed,
            String unit, Double remainingQuantity, Integer reorderThreshold, Timestamp expirationDate) {
    }

    record EntryFailure(Long lotId, String lotNumber, String code, String message, Double remainingQuantity,
            String reconcileUrl) {
    }

    record ReconcileResult(List<UsageEventSummary> recordedEvents, List<EntryFailure> errors,
            List<ActiveReagentEntry> activeEntries) {
    }

    record AnalysisUsageState(List<ActiveReagentEntry> activeEntries, List<UsageEventSummary> events) {
    }
}
