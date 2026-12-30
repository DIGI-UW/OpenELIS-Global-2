package org.openelisglobal.inventory.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.inventory.service.ReagentSearchService.ReagentLotOption;
import org.openelisglobal.inventory.service.ReagentSearchService.ReagentSearchMatch;
import org.openelisglobal.inventory.valueholder.InventoryEnums.LotStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;

@RunWith(MockitoJUnitRunner.class)
public class ReagentSearchServiceImplTest {

    @Mock
    private InventoryItemService inventoryItemService;

    @Mock
    private InventoryLotService inventoryLotService;

    @InjectMocks
    private ReagentSearchServiceImpl service;

    @Test
    public void search_blankQuery_returnsEmpty() {
        assertTrue(service.search(null).isEmpty());
        assertTrue(service.search("   ").isEmpty());
    }

    @Test
    public void search_lotMatchesWinPrecedenceAndCapsAtTwenty() {
        InventoryItem glucose = item(1L, "Glucose HK", "mL", 5);
        InventoryItem hiv = item(2L, "HIV Rapid Kit", "tests", 10);

        InventoryLot lotMatch = lot(11L, glucose, "LOT-2026-01",
                Timestamp.from(Instant.now().plus(30, ChronoUnit.DAYS)),
                Timestamp.from(Instant.now().minus(10, ChronoUnit.DAYS)), 12.0, LotStatus.ACTIVE, QCStatus.PASSED);

        when(inventoryLotService.searchLotsByLotNumber("glucose", 20)).thenReturn(List.of(lotMatch));
        // Even if glucose matches by name too, lot match already covered reagent 1 ->
        // deduplicated
        List<InventoryItem> extraItems = new ArrayList<>();
        extraItems.add(glucose);
        extraItems.add(hiv);
        for (long i = 100; i < 125; i++) {
            extraItems.add(item(i, "Extra Reagent " + i, "mL", null));
        }
        when(inventoryItemService.searchByName("glucose")).thenReturn(extraItems);
        when(inventoryLotService.getLotsByItemFIFO(2L))
                .thenReturn(List.of(lot(21L, hiv, "HIV-1", Timestamp.from(Instant.now().plus(20, ChronoUnit.DAYS)),
                        null, 25.0, LotStatus.ACTIVE, QCStatus.PASSED)));

        List<ReagentSearchMatch> results = service.search("glucose");

        assertEquals(20, results.size());
        assertEquals("LOT", results.get(0).matchType());
        assertEquals("LOT-2026-01", results.get(0).lotNumber());
        assertEquals("REAGENT", results.get(1).matchType());
        assertEquals(Long.valueOf(2L), results.get(1).reagentId());
        assertEquals(1, results.get(1).activeLotCount());
    }

    @Test
    public void getFifoLotsForReagent_tagsFirstUnexpiredSelectableAsFifoAndMarksExpiredDisabled() {
        InventoryItem reagent = item(1L, "Glucose HK", "mL", 5);
        Timestamp expiredDate = Timestamp.from(Instant.now().minus(2, ChronoUnit.DAYS));
        Timestamp soonDate = Timestamp.from(Instant.now().plus(3, ChronoUnit.DAYS));
        Timestamp laterDate = Timestamp.from(Instant.now().plus(60, ChronoUnit.DAYS));

        InventoryLot expiredOldest = lot(10L, reagent, "LOT-EXP", expiredDate,
                Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS)), 5.0, LotStatus.ACTIVE, QCStatus.PASSED);
        InventoryLot expiringFifo = lot(11L, reagent, "LOT-FIFO", soonDate,
                Timestamp.from(Instant.now().minus(10, ChronoUnit.DAYS)), 8.0, LotStatus.ACTIVE, QCStatus.PASSED);
        InventoryLot newer = lot(12L, reagent, "LOT-NEW", laterDate,
                Timestamp.from(Instant.now().minus(2, ChronoUnit.DAYS)), 20.0, LotStatus.ACTIVE, QCStatus.PASSED);

        when(inventoryLotService.getLotsByItemFIFO(1L)).thenReturn(List.of(expiredOldest, expiringFifo, newer));

        List<ReagentLotOption> options = service.getFifoLotsForReagent(1L);

        assertEquals(3, options.size());
        assertTrue(options.get(0).expired());
        assertFalse(options.get(0).selectable());
        assertFalse(options.get(0).fifoSuggested());

        assertFalse(options.get(1).expired());
        assertTrue(options.get(1).selectable());
        assertTrue(options.get(1).fifoSuggested());
        assertTrue(options.get(1).expiringSoon());

        assertFalse(options.get(2).fifoSuggested());
        assertFalse(options.get(2).expiringSoon());
        assertTrue(options.get(2).selectable());
    }

    private static InventoryItem item(Long id, String name, String units, Integer threshold) {
        InventoryItem item = new InventoryItem();
        item.setId(id);
        item.setName(name);
        item.setUnits(units);
        item.setLowStockThreshold(threshold);
        item.setIsActive("Y");
        return item;
    }

    private static InventoryLot lot(Long id, InventoryItem item, String lotNumber, Timestamp exp, Timestamp receipt,
            double qty, LotStatus status, QCStatus qcStatus) {
        InventoryLot lot = new InventoryLot();
        lot.setId(id);
        lot.setInventoryItem(item);
        lot.setLotNumber(lotNumber);
        lot.setExpirationDate(exp);
        lot.setReceiptDate(receipt);
        lot.setCurrentQuantity(qty);
        lot.setInitialQuantity(qty);
        lot.setStatus(status);
        lot.setQcStatus(qcStatus);
        return lot;
    }
}
