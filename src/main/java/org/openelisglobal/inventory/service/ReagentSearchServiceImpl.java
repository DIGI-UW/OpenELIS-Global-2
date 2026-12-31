package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReagentSearchServiceImpl implements ReagentSearchService {

    @Autowired
    private InventoryItemService inventoryItemService;

    @Autowired
    private InventoryLotService inventoryLotService;

    @Override
    @Transactional(readOnly = true)
    public List<ReagentSearchMatch> search(String query) {
        if (query == null || query.trim().isEmpty()) {
            return List.of();
        }
        String trimmed = query.trim();
        Timestamp now = new Timestamp(System.currentTimeMillis());
        Timestamp expiringCutoff = Timestamp.from(Instant.now().plus(EXPIRING_SOON_DAYS, ChronoUnit.DAYS));

        List<ReagentSearchMatch> results = new ArrayList<>();
        Set<Long> lotMatchedReagentIds = new HashSet<>();

        List<InventoryLot> lotMatches = inventoryLotService.searchLotsByLotNumber(trimmed, MAX_SEARCH_RESULTS);
        for (InventoryLot lot : lotMatches) {
            if (results.size() >= MAX_SEARCH_RESULTS) {
                break;
            }
            InventoryItem item = lot.getInventoryItem();
            if (item == null || item.getId() == null) {
                continue;
            }
            lotMatchedReagentIds.add(item.getId());
            Timestamp effectiveExpiry = lot.getEffectiveExpirationDate();
            boolean expired = isExpired(effectiveExpiry, now);
            boolean expiringSoon = isExpiringSoon(effectiveExpiry, now, expiringCutoff);
            boolean selectable = !expired && lot.isAvailableForUse();
            results.add(new ReagentSearchMatch("LOT", item.getId(), item.getName(), item.getUnits(),
                    item.getLowStockThreshold(), 1, lot.getId(), lot.getLotNumber(), effectiveExpiry,
                    lot.getReceiptDate(), lot.getCurrentQuantity(), expired, expiringSoon, selectable, false));
        }

        if (results.size() < MAX_SEARCH_RESULTS) {
            List<InventoryItem> itemMatches = inventoryItemService.searchByName(trimmed);
            for (InventoryItem item : itemMatches) {
                if (results.size() >= MAX_SEARCH_RESULTS) {
                    break;
                }
                if (item.getId() == null || lotMatchedReagentIds.contains(item.getId())) {
                    // Lot match wins precedence when both lot number and reagent name match.
                    continue;
                }
                int activeLots = countSelectableLots(item.getId());
                results.add(new ReagentSearchMatch("REAGENT", item.getId(), item.getName(), item.getUnits(),
                        item.getLowStockThreshold(), activeLots, null, null, null, null, null, false, false, true,
                        false));
            }
        }

        return results;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReagentLotOption> getFifoLotsForReagent(Long reagentId) {
        if (reagentId == null) {
            return List.of();
        }
        List<InventoryLot> lots = inventoryLotService.getLotsByItemFIFO(reagentId);
        Timestamp now = new Timestamp(System.currentTimeMillis());
        Timestamp expiringCutoff = Timestamp.from(Instant.now().plus(EXPIRING_SOON_DAYS, ChronoUnit.DAYS));

        List<ReagentLotOption> options = new ArrayList<>(lots.size());
        boolean fifoAssigned = false;
        for (InventoryLot lot : lots) {
            InventoryItem item = lot.getInventoryItem();
            Timestamp effectiveExpiry = lot.getEffectiveExpirationDate();
            boolean expired = isExpired(effectiveExpiry, now);
            boolean expiringSoon = isExpiringSoon(effectiveExpiry, now, expiringCutoff);
            boolean selectable = !expired && lot.isAvailableForUse();
            boolean fifoSuggested = selectable && !fifoAssigned;
            if (fifoSuggested) {
                fifoAssigned = true;
            }
            options.add(new ReagentLotOption(lot.getId(), lot.getLotNumber(), item != null ? item.getId() : reagentId,
                    item != null ? item.getName() : null, item != null ? item.getUnits() : null,
                    item != null ? item.getLowStockThreshold() : null, effectiveExpiry, lot.getReceiptDate(),
                    lot.getCurrentQuantity(), expired, expiringSoon, selectable, fifoSuggested,
                    lot.getStatus() != null ? lot.getStatus().name() : null,
                    lot.getQcStatus() != null ? lot.getQcStatus().name() : null));
        }
        return options;
    }

    private int countSelectableLots(Long itemId) {
        int count = 0;
        for (InventoryLot lot : inventoryLotService.getLotsByItemFIFO(itemId)) {
            if (lot.isAvailableForUse()) {
                count++;
            }
        }
        return count;
    }

    private static boolean isExpired(Timestamp effectiveExpiry, Timestamp now) {
        return effectiveExpiry != null && effectiveExpiry.before(now);
    }

    private static boolean isExpiringSoon(Timestamp effectiveExpiry, Timestamp now, Timestamp cutoff) {
        return effectiveExpiry != null && !effectiveExpiry.before(now) && !effectiveExpiry.after(cutoff);
    }
}
