package org.openelisglobal.inventory.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReagentConsumptionServiceImpl implements ReagentConsumptionService {

    private static final double EPSILON = 1e-6;

    @Autowired
    private ReagentConsumptionLedgerService ledgerService;

    @Autowired
    private InventoryUsageService usageService;

    @Autowired
    private InventoryLotService inventoryLotService;

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public InventoryUsage recordConsumptionEvent(ConsumptionEventRequest request, String sysUserId) {
        if (request == null) {
            throw new IllegalArgumentException("Consumption event payload is required");
        }
        return ledgerService.applyConsumption(request.reagentLotId(), request.quantityUsed(), request.sourceResultId(),
                request.sourceAnalysisId(), request.sourceType(), request.sourceTestId(), request.unit(), sysUserId);
    }

    @Override
    @Transactional(noRollbackFor = { InventoryLotUnavailableException.class, IllegalArgumentException.class })
    public ReconcileResult reconcileAnalysisUsage(ReconcileRequest request, String sysUserId) {
        if (request == null || request.analysisId() == null) {
            throw new IllegalArgumentException("analysisId is required");
        }
        acquireAnalysisLock(request.analysisId());
        List<ReagentEntryInput> rawEntries = request.entries() == null ? List.of() : request.entries();
        if (rawEntries.size() > MAX_ENTRIES_PER_RESULT) {
            throw new IllegalArgumentException(
                    "Maximum of " + MAX_ENTRIES_PER_RESULT + " reagent entries per result exceeded");
        }

        // Aggregate positive entries by lotId preserving order.
        Map<Long, DesiredLot> desiredByLot = new LinkedHashMap<>();
        for (ReagentEntryInput entry : rawEntries) {
            if (entry == null || entry.reagentLotId() == null || entry.quantityUsed() == null
                    || entry.quantityUsed() <= 0) {
                continue;
            }
            DesiredLot existing = desiredByLot.get(entry.reagentLotId());
            if (existing == null) {
                desiredByLot.put(entry.reagentLotId(),
                        new DesiredLot(entry.reagentLotId(), entry.quantityUsed(), entry.unit()));
            } else {
                desiredByLot.put(entry.reagentLotId(),
                        new DesiredLot(entry.reagentLotId(), roundTwo(existing.quantity() + entry.quantityUsed()),
                                entry.unit() != null ? entry.unit() : existing.unit()));
            }
        }

        UsageSnapshot snapshot = buildSnapshot(request.analysisId());
        List<UsageEventSummary> recorded = new ArrayList<>();
        List<EntryFailure> failures = new ArrayList<>();

        // 1. Issue compensating credits first for removed lots, swapped lots, or
        // reduced quantities.
        for (Map.Entry<Long, Double> prior : snapshot.netByLot().entrySet()) {
            Long lotId = prior.getKey();
            double priorQty = prior.getValue();
            if (priorQty <= EPSILON) {
                continue;
            }
            DesiredLot desired = desiredByLot.get(lotId);
            double desiredQty = desired == null ? 0.0 : desired.quantity();
            if (desiredQty + EPSILON < priorQty) {
                double credit = roundTwo(priorQty - desiredQty);
                String voidedIds = joinIds(snapshot.unvoidedEventIdsByLot().get(lotId));
                String unit = desired != null ? desired.unit() : snapshot.unitByLot().get(lotId);
                InventoryUsage creditUsage = ledgerService.applyCredit(lotId, credit, request.testResultId(),
                        request.analysisId(), "RESULT_EDIT", request.testId(), unit, voidedIds, sysUserId);
                recorded.add(toSummary(creditUsage));
            }
        }

        // 2. Issue new or increased consumption events; failures never roll back result
        // save or credits.
        for (DesiredLot desired : desiredByLot.values()) {
            double priorQty = snapshot.netByLot().getOrDefault(desired.lotId(), 0.0);
            if (desired.quantity() > priorQty + EPSILON) {
                double delta = roundTwo(desired.quantity() - priorQty);
                String sourceType = priorQty <= EPSILON ? "RESULT_ENTRY" : "RESULT_EDIT";
                try {
                    InventoryUsage consumeUsage = ledgerService.applyConsumption(desired.lotId(), delta,
                            request.testResultId(), request.analysisId(), sourceType, request.testId(), desired.unit(),
                            sysUserId);
                    recorded.add(toSummary(consumeUsage));
                } catch (InventoryLotUnavailableException | IllegalArgumentException e) {
                    failures.add(buildFailure(desired.lotId(), e));
                }
            }
        }

        List<ActiveReagentEntry> active = getAnalysisUsageState(request.analysisId()).activeEntries();
        return new ReconcileResult(recorded, failures, active);
    }

    @Override
    @Transactional
    public List<UsageEventSummary> voidForAnalysis(Long analysisId, Long testResultId, String sourceTestId,
            String sysUserId) {
        if (analysisId == null) {
            return List.of();
        }
        acquireAnalysisLock(analysisId);
        UsageSnapshot snapshot = buildSnapshot(analysisId);
        List<UsageEventSummary> credits = new ArrayList<>();
        for (Map.Entry<Long, Double> prior : snapshot.netByLot().entrySet()) {
            Long lotId = prior.getKey();
            double net = roundTwo(prior.getValue());
            if (net <= EPSILON) {
                continue;
            }
            String voidedIds = joinIds(snapshot.unvoidedEventIdsByLot().get(lotId));
            InventoryUsage creditUsage = ledgerService.applyCredit(lotId, net, testResultId, analysisId, "RESULT_VOID",
                    sourceTestId, snapshot.unitByLot().get(lotId), voidedIds, sysUserId);
            credits.add(toSummary(creditUsage));
        }
        return credits;
    }

    private void acquireAnalysisLock(Long analysisId) {
        if (analysisId == null || entityManager == null) {
            return;
        }
        entityManager.createNativeQuery("SELECT 1 FROM (SELECT pg_advisory_xact_lock(:analysisId)) AS analysis_lock")
                .setParameter("analysisId", analysisId).getSingleResult();
    }

    @Override
    public AnalysisUsageState getAnalysisUsageState(Long analysisId) {
        if (analysisId == null) {
            return new AnalysisUsageState(List.of(), List.of());
        }
        List<InventoryUsage> chronological = usageService.getByAnalysisIdChronological(analysisId);
        Map<Long, Double> netByLot = new LinkedHashMap<>();
        Map<Long, InventoryUsage> latestByLot = new HashMap<>();
        List<UsageEventSummary> events = new ArrayList<>(chronological.size());

        for (InventoryUsage usage : chronological) {
            events.add(toSummary(usage));
            if (usage.getLot() == null || usage.getLot().getId() == null) {
                continue;
            }
            Long lotId = usage.getLot().getId();
            double delta = usage.getQuantityUsed() == null ? 0.0 : usage.getQuantityUsed();
            netByLot.merge(lotId, delta, (a, b) -> roundTwo(a + b));
            latestByLot.put(lotId, usage);
        }

        List<ActiveReagentEntry> activeEntries = new ArrayList<>();
        for (Map.Entry<Long, Double> entry : netByLot.entrySet()) {
            if (entry.getValue() <= EPSILON) {
                continue;
            }
            InventoryUsage latest = latestByLot.get(entry.getKey());
            InventoryLot lot = latest.getLot();
            InventoryItem item = latest.getInventoryItem();
            activeEntries
                    .add(new ActiveReagentEntry(lot.getId(), lot.getLotNumber(), item != null ? item.getId() : null,
                            item != null ? item.getName() : null, roundTwo(entry.getValue()),
                            latest.getUnit() != null ? latest.getUnit() : (item != null ? item.getUnits() : null),
                            lot.getCurrentQuantity(), item != null ? item.getLowStockThreshold() : null,
                            lot.getEffectiveExpirationDate()));
        }

        return new AnalysisUsageState(activeEntries, events);
    }

    private UsageSnapshot buildSnapshot(Long analysisId) {
        List<InventoryUsage> chronological = usageService.getByAnalysisIdChronological(analysisId);
        Map<Long, Double> netByLot = new LinkedHashMap<>();
        Map<Long, List<Long>> positiveIdsByLot = new HashMap<>();
        Map<Long, String> unitByLot = new HashMap<>();
        Set<Long> alreadyVoidedIds = new HashSet<>();

        for (InventoryUsage usage : chronological) {
            if (usage.getVoidedEventIds() != null && !usage.getVoidedEventIds().isBlank()) {
                for (String token : usage.getVoidedEventIds().split(",")) {
                    String trimmed = token.trim();
                    if (!trimmed.isEmpty()) {
                        try {
                            alreadyVoidedIds.add(Long.valueOf(trimmed));
                        } catch (NumberFormatException ignored) {
                            // Ignore malformed historical tokens.
                        }
                    }
                }
            }
            if (usage.getLot() == null || usage.getLot().getId() == null) {
                continue;
            }
            Long lotId = usage.getLot().getId();
            double qty = usage.getQuantityUsed() == null ? 0.0 : usage.getQuantityUsed();
            netByLot.merge(lotId, qty, (a, b) -> roundTwo(a + b));
            if (qty > 0 && usage.getId() != null) {
                positiveIdsByLot.computeIfAbsent(lotId, ignored -> new ArrayList<>()).add(usage.getId());
            }
            if (usage.getUnit() != null) {
                unitByLot.put(lotId, usage.getUnit());
            } else if (usage.getInventoryItem() != null && usage.getInventoryItem().getUnits() != null) {
                unitByLot.putIfAbsent(lotId, usage.getInventoryItem().getUnits());
            }
        }

        Map<Long, List<Long>> unvoidedByLot = new HashMap<>();
        for (Map.Entry<Long, List<Long>> entry : positiveIdsByLot.entrySet()) {
            List<Long> activeIds = entry.getValue().stream().filter(id -> !alreadyVoidedIds.contains(id))
                    .collect(Collectors.toList());
            unvoidedByLot.put(entry.getKey(), activeIds.isEmpty() ? entry.getValue() : activeIds);
        }
        return new UsageSnapshot(netByLot, unvoidedByLot, unitByLot);
    }

    private EntryFailure buildFailure(Long lotId, RuntimeException ex) {
        InventoryLot lot = lotId == null ? null : inventoryLotService.get(lotId);
        String lotNumber = lot != null ? lot.getLotNumber() : String.valueOf(lotId);
        Double remaining = lot != null ? lot.getCurrentQuantity() : null;
        String code = ex instanceof InventoryLotUnavailableException unavailable ? unavailable.getCode()
                : "INVENTORY_CONSTRAINT_FAILURE";
        String reconcileUrl = "/inventory?lotId=" + (lotId != null ? lotId : "") + "&lotNumber="
                + (lotNumber != null ? lotNumber : "");
        return new EntryFailure(lotId, lotNumber, code, ex.getMessage(), remaining, reconcileUrl);
    }

    private static UsageEventSummary toSummary(InventoryUsage usage) {
        InventoryLot lot = usage.getLot();
        InventoryItem item = usage.getInventoryItem();
        return new UsageEventSummary(usage.getId(), lot != null ? lot.getId() : null,
                lot != null ? lot.getLotNumber() : null, item != null ? item.getId() : null,
                item != null ? item.getName() : null, usage.getQuantityUsed(),
                usage.getUnit() != null ? usage.getUnit() : (item != null ? item.getUnits() : null),
                usage.getSourceType(), usage.getVoidedEventIds(), usage.getUsageDate(), usage.getPerformedByUser());
    }

    private static String joinIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static double roundTwo(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record DesiredLot(Long lotId, double quantity, String unit) {
    }

    private record UsageSnapshot(Map<Long, Double> netByLot, Map<Long, List<Long>> unvoidedEventIdsByLot,
            Map<Long, String> unitByLot) {
    }
}
