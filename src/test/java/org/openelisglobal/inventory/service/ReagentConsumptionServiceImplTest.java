package org.openelisglobal.inventory.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReagentEntryInput;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReconcileRequest;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReconcileResult;
import org.openelisglobal.inventory.service.ReagentConsumptionService.UsageEventSummary;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.inventory.valueholder.InventoryUsage;

@RunWith(MockitoJUnitRunner.class)
public class ReagentConsumptionServiceImplTest {

    @Mock
    private ReagentConsumptionLedgerService ledgerService;

    @Mock
    private InventoryUsageService usageService;

    @Mock
    private InventoryLotService inventoryLotService;

    @InjectMocks
    private ReagentConsumptionServiceImpl service;

    @Test
    public void reconcileAnalysisUsage_downwardEditAndLotSwap_issuesCompensatingCreditsWithVoidedEventIds() {
        InventoryItem item = new InventoryItem();
        item.setId(1L);
        item.setName("Glucose HK");
        item.setUnits("mL");

        InventoryLot oldLot = new InventoryLot();
        oldLot.setId(11L);
        oldLot.setLotNumber("LOT-OLD");
        oldLot.setCurrentQuantity(5.0);
        oldLot.setInventoryItem(item);

        InventoryLot reducedLot = new InventoryLot();
        reducedLot.setId(12L);
        reducedLot.setLotNumber("LOT-RED");
        reducedLot.setCurrentQuantity(10.0);
        reducedLot.setInventoryItem(item);

        InventoryLot newLot = new InventoryLot();
        newLot.setId(13L);
        newLot.setLotNumber("LOT-NEW");
        newLot.setCurrentQuantity(20.0);
        newLot.setInventoryItem(item);

        InventoryUsage priorOld = usage(101L, item, oldLot, 3.0, "RESULT_ENTRY", null);
        InventoryUsage priorRed = usage(102L, item, reducedLot, 4.0, "RESULT_ENTRY", null);
        InventoryUsage creditOld = usage(103L, item, oldLot, -3.0, "RESULT_EDIT", "101");
        InventoryUsage creditRed = usage(104L, item, reducedLot, -1.5, "RESULT_EDIT", "102");
        InventoryUsage consumeNew = usage(105L, item, newLot, 2.0, "RESULT_ENTRY", null);

        when(usageService.getByAnalysisIdChronological(28L)).thenReturn(List.of(priorOld, priorRed))
                .thenReturn(List.of(priorOld, priorRed, creditOld, creditRed, consumeNew));
        when(ledgerService.applyCredit(11L, 3.0, 50L, 28L, "RESULT_EDIT", "6", "mL", "101", "9")).thenReturn(creditOld);
        when(ledgerService.applyCredit(12L, 1.5, 50L, 28L, "RESULT_EDIT", "6", "mL", "102", "9")).thenReturn(creditRed);
        when(ledgerService.applyConsumption(13L, 2.0, 50L, 28L, "RESULT_ENTRY", "6", "mL", "9")).thenReturn(consumeNew);

        ReconcileRequest request = new ReconcileRequest(28L, 50L, "6",
                List.of(new ReagentEntryInput(12L, 2.5, "mL"), new ReagentEntryInput(13L, 2.0, "mL")));

        ReconcileResult result = service.reconcileAnalysisUsage(request, "9");

        assertTrue(result.errors().isEmpty());
        assertEquals(3, result.recordedEvents().size());
        assertEquals(2, result.activeEntries().size());
        verify(ledgerService).applyCredit(11L, 3.0, 50L, 28L, "RESULT_EDIT", "6", "mL", "101", "9");
        verify(ledgerService).applyCredit(12L, 1.5, 50L, 28L, "RESULT_EDIT", "6", "mL", "102", "9");
        verify(ledgerService).applyConsumption(13L, 2.0, 50L, 28L, "RESULT_ENTRY", "6", "mL", "9");
    }

    @Test
    public void reconcileAnalysisUsage_constraintFailureReturnsReconcileUrlWithoutThrowing() {
        InventoryItem item = new InventoryItem();
        item.setId(1L);
        item.setName("Glucose HK");
        item.setUnits("mL");

        InventoryLot lot = new InventoryLot();
        lot.setId(11L);
        lot.setLotNumber("LOT-LOW");
        lot.setCurrentQuantity(1.0);
        lot.setInventoryItem(item);

        when(usageService.getByAnalysisIdChronological(28L)).thenReturn(List.of());
        when(ledgerService.applyConsumption(eq(11L), eq(5.0), isNull(), eq(28L), eq("RESULT_ENTRY"), eq("6"), eq("mL"),
                eq("9")))
                .thenThrow(new InventoryLotUnavailableException("INVENTORY_LOT_INSUFFICIENT_QUANTITY", "LOT-LOW"));
        when(inventoryLotService.get(11L)).thenReturn(lot);

        ReconcileResult result = service.reconcileAnalysisUsage(
                new ReconcileRequest(28L, null, "6", List.of(new ReagentEntryInput(11L, 5.0, "mL"))), "9");

        assertEquals(1, result.errors().size());
        assertEquals("INVENTORY_LOT_INSUFFICIENT_QUANTITY", result.errors().get(0).code());
        assertEquals("/inventory?lotId=11&lotNumber=LOT-LOW", result.errors().get(0).reconcileUrl());
    }

    @Test
    public void voidForAnalysis_creditsActiveConsumptionWithResultVoidAndVoidedIds() {
        InventoryItem item = new InventoryItem();
        item.setId(1L);
        item.setName("Glucose HK");
        item.setUnits("mL");

        InventoryLot lot = new InventoryLot();
        lot.setId(11L);
        lot.setLotNumber("LOT-2026");
        lot.setInventoryItem(item);

        InventoryUsage prior = usage(201L, item, lot, 2.5, "RESULT_ENTRY", null);
        InventoryUsage voidCredit = usage(202L, item, lot, -2.5, "RESULT_VOID", "201");

        when(usageService.getByAnalysisIdChronological(28L)).thenReturn(List.of(prior));
        when(ledgerService.applyCredit(11L, 2.5, 50L, 28L, "RESULT_VOID", "6", "mL", "201", "9"))
                .thenReturn(voidCredit);

        List<UsageEventSummary> credits = service.voidForAnalysis(28L, 50L, "6", "9");

        verify(ledgerService).applyCredit(11L, 2.5, 50L, 28L, "RESULT_VOID", "6", "mL", "201", "9");
        assertEquals(1, credits.size());
        assertEquals("RESULT_VOID", credits.get(0).sourceType());
        assertEquals("201", credits.get(0).voidedEventIds());
        assertEquals(Double.valueOf(-2.5), credits.get(0).quantityUsed());
    }

    @Test
    public void voidForAnalysis_skipsEventsAlreadyVoided() {
        InventoryItem item = new InventoryItem();
        item.setId(1L);
        item.setName("Glucose HK");
        item.setUnits("mL");

        InventoryLot lot = new InventoryLot();
        lot.setId(11L);
        lot.setLotNumber("LOT-2026");
        lot.setInventoryItem(item);

        InventoryUsage prior = usage(201L, item, lot, 2.5, "RESULT_ENTRY", null);
        InventoryUsage alreadyVoided = usage(202L, item, lot, -2.5, "RESULT_VOID", "201");

        when(usageService.getByAnalysisIdChronological(28L)).thenReturn(List.of(prior, alreadyVoided));

        List<UsageEventSummary> credits = service.voidForAnalysis(28L, 50L, "6", "9");

        assertTrue(credits.isEmpty());
        verifyZeroInteractions(ledgerService);
    }

    @Test
    public void reconcileAnalysisUsage_emptyEntriesCreditsAllPriorUsage() {
        InventoryItem item = new InventoryItem();
        item.setId(1L);
        item.setName("Glucose HK");
        item.setUnits("mL");

        InventoryLot lot = new InventoryLot();
        lot.setId(11L);
        lot.setLotNumber("LOT-2026");
        lot.setInventoryItem(item);

        InventoryUsage prior = usage(201L, item, lot, 2.5, "RESULT_ENTRY", null);
        InventoryUsage editCredit = usage(202L, item, lot, -2.5, "RESULT_EDIT", "201");

        when(usageService.getByAnalysisIdChronological(28L)).thenReturn(List.of(prior), List.of(prior, editCredit));
        when(ledgerService.applyCredit(11L, 2.5, 50L, 28L, "RESULT_EDIT", "6", "mL", "201", "9"))
                .thenReturn(editCredit);

        ReconcileResult result = service.reconcileAnalysisUsage(new ReconcileRequest(28L, 50L, "6", List.of()), "9");

        verify(ledgerService).applyCredit(11L, 2.5, 50L, 28L, "RESULT_EDIT", "6", "mL", "201", "9");
        assertEquals(1, result.recordedEvents().size());
        assertTrue(result.activeEntries().isEmpty());
    }

    @Test(expected = IllegalArgumentException.class)
    public void reconcileAnalysisUsage_rejectsMoreThanTwelveEntries() {
        List<ReagentEntryInput> tooMany = java.util.Collections.nCopies(13, new ReagentEntryInput(11L, 1.0, "mL"));
        service.reconcileAnalysisUsage(new ReconcileRequest(28L, 50L, "6", tooMany), "9");
    }

    private static InventoryUsage usage(Long id, InventoryItem item, InventoryLot lot, double qty, String sourceType,
            String voidedIds) {
        InventoryUsage u = new InventoryUsage();
        u.setId(id);
        u.setInventoryItem(item);
        u.setLot(lot);
        u.setQuantityUsed(qty);
        u.setSourceType(sourceType);
        u.setVoidedEventIds(voidedIds);
        u.setUnit(item.getUnits());
        u.setUsageDate(new Timestamp(System.currentTimeMillis()));
        u.setPerformedByUser(9);
        return u;
    }
}
