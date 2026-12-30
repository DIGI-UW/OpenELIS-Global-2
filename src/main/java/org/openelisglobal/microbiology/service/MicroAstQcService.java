package org.openelisglobal.microbiology.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.inventory.service.InventoryLotService;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstQcLotDAO;
import org.openelisglobal.microbiology.dao.MicroAstQcResultDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroInventoryUsageLinkDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.form.MicroAstQcRequestForm;
import org.openelisglobal.microbiology.form.MicroAstQcResultForm;
import org.openelisglobal.microbiology.form.MicroAstQcViewForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroAstQcLot;
import org.openelisglobal.microbiology.valueholder.MicroAstQcResult;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroQcRange;
import org.openelisglobal.qc.form.BenchQCCaptureForm;
import org.openelisglobal.qc.service.QCControlLotService;
import org.openelisglobal.qc.service.QCResultService;
import org.openelisglobal.qc.service.QcHoldService;
import org.openelisglobal.qc.valueholder.QCControlLot;
import org.openelisglobal.qc.valueholder.QCQualitativeOutcome;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.QCSource;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroAstQcService {
    private final MicroAstRunDAO runs;
    private final MicroIsolateDAO isolates;
    private final QCControlLotService controlLots;
    private final MicroAstRunAntibioticDAO runAntibiotics;
    private final MicroAntibioticDAO antibiotics;
    private final MicroQcRangeService qcRanges;
    private final QCResultService qcResults;
    private final MicroAstQcResultDAO astQcResults;
    private final MicroAstQcLotDAO astQcLots;
    private final MicroInventoryUsageLinkDAO usageLinks;
    private final InventoryLotService inventoryLots;
    private final QcHoldService qcHold;
    private final MicroCaseAuthorizationService authorization;
    private final MicroCaseDAO cases;
    private final MicrobiologyCaseAccessService access;

    public MicroAstQcService(MicroAstRunDAO runs, MicroIsolateDAO isolates, QCControlLotService controlLots,
            MicroAstRunAntibioticDAO runAntibiotics, MicroAntibioticDAO antibiotics, MicroQcRangeService qcRanges,
            QCResultService qcResults, MicroAstQcResultDAO astQcResults, MicroAstQcLotDAO astQcLots,
            MicroInventoryUsageLinkDAO usageLinks, InventoryLotService inventoryLots, QcHoldService qcHold,
            MicroCaseAuthorizationService authorization, MicroCaseDAO cases, MicrobiologyCaseAccessService access) {
        this.runs = runs;
        this.isolates = isolates;
        this.controlLots = controlLots;
        this.runAntibiotics = runAntibiotics;
        this.antibiotics = antibiotics;
        this.qcRanges = qcRanges;
        this.qcResults = qcResults;
        this.astQcResults = astQcResults;
        this.astQcLots = astQcLots;
        this.usageLinks = usageLinks;
        this.inventoryLots = inventoryLots;
        this.qcHold = qcHold;
        this.authorization = authorization;
        this.cases = cases;
        this.access = access;
    }

    @Transactional
    public MicroAstQcResultForm recordControl(String runId, MicroAstQcRequestForm request, String actor) {
        MicroAstRun run = runs.get(runId).orElseThrow(() -> new IllegalArgumentException("AST run not found"));
        MicroIsolate isolate = isolates.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("Isolate not found"));
        authorization.requireWrite(isolate.getCaseId(), actor, Constants.ROLE_RESULTS);
        if (cancelled(run)) {
            throw new MicroAstConflictException("AST_RUN_NOT_EDITABLE");
        }
        if (request == null || request.controlLotId == null || request.controlLotId.isBlank()) {
            throw new IllegalArgumentException("AST control lot is required");
        }

        MicroAstMethod method = MicroAstTechnique.valueOf(run.getTechnique()).measurementType();
        String standardId = run.getBreakpointStandardId();
        QCControlLot controlLot = offeredControlLots(qcRanges.strains(method, standardId)).stream()
                .filter(lot -> lot.getId().equals(request.controlLotId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "AST control lot is not an active bench lot of a QC strain for this run"));
        Test qcTest = sectionedTest(controlLot.getTestId());
        String qcTestId = qcTest.getId();
        String testSectionId = qcTest.getTestSection().getId();
        String strain = controlLot.getProductName();

        List<MicroAstRunAntibiotic> ordered = runAntibiotics.getByRunId(runId);
        Map<String, BigDecimal> measured = new HashMap<>();
        if (request.results != null) {
            for (MicroAstQcRequestForm.Measurement measurement : request.results) {
                if (measurement == null || measurement.antibioticId == null || measurement.antibioticId.isBlank()
                        || measurement.measuredValue == null) {
                    throw new IllegalArgumentException("AST QC needs one value per antibiotic");
                }
                if (measured.put(measurement.antibioticId, measurement.measuredValue) != null) {
                    throw new IllegalArgumentException("AST QC needs one value per antibiotic");
                }
            }
        }
        Set<String> orderedIds = new HashSet<>();
        for (MicroAstRunAntibiotic runAntibiotic : ordered) {
            orderedIds.add(runAntibiotic.getAntibioticId());
        }
        if (!orderedIds.equals(measured.keySet())) {
            throw new IllegalArgumentException("AST QC needs one value per antibiotic");
        }

        List<PlannedRow> planned = new ArrayList<>();
        for (MicroAstRunAntibiotic runAntibiotic : ordered) {
            Optional<MicroQcRange> range = qcRanges.find(strain, runAntibiotic.getAntibioticId(), method,
                    runAntibiotic.getDiskContent(), standardId);
            if (range.isEmpty()) {
                throw new MicroAstConflictException("AST_QC_RANGE_MISSING");
            }
            planned.add(new PlannedRow(runAntibiotic.getAntibioticId(), measured.get(runAntibiotic.getAntibioticId()),
                    range.get()));
        }
        List<Long> lotIds = request.lotIds == null ? List.of() : request.lotIds;
        Set<Long> lotsUnderTest = new HashSet<>(usageLinks.getAstRunLotIds(runId));
        candidateLots(lotsUnderTest).forEach(lot -> lotsUnderTest.add(lot.getId()));
        if (!lotsUnderTest.containsAll(lotIds)) {
            throw new IllegalArgumentException(
                    "A lot under test must be one of the run's lots or a QC pending lot of the same reagent");
        }

        String controlId = UUID.randomUUID().toString();
        List<MicroAstQcResultForm.Row> rows = new ArrayList<>();
        boolean passed = true;
        int sysUserId = Integer.parseInt(actor);
        LocalDateTime runDateTime = LocalDateTime.now();
        for (PlannedRow row : planned) {
            MicroQcRange range = row.range();
            BigDecimal value = row.measuredValue();
            boolean rowPassed = value.compareTo(range.getLow()) >= 0 && value.compareTo(range.getHigh()) <= 0;
            QCQualitativeOutcome outcome = rowPassed ? QCQualitativeOutcome.PASS : QCQualitativeOutcome.FAIL;
            String displayName = antibiotics.get(row.antibioticId()).map(MicroAntibiotic::getDisplayName)
                    .orElse(row.antibioticId());
            BigDecimal expectedValue = range.getLow().add(range.getHigh()).divide(BigDecimal.valueOf(2));
            BigDecimal uncertainty = range.getHigh().subtract(range.getLow()).divide(BigDecimal.valueOf(2));
            QCResult qcResult = qcResults
                    .createRangeJudgedBenchQCResult(new BenchQCCaptureForm(QCSource.MANUAL, qcTestId, testSectionId,
                            request.controlLotId, displayName, value, method == MicroAstMethod.MIC ? "mg/L" : "mm",
                            outcome, expectedValue, uncertainty, runDateTime, "AST run " + runId), sysUserId);
            MicroAstQcResult stored = new MicroAstQcResult();
            stored.setControlId(controlId);
            stored.setAstRunId(runId);
            stored.setAntibioticId(row.antibioticId());
            stored.setQcResultId(qcResult.getId());
            astQcResults.insert(stored);

            MicroAstQcResultForm.Row resultRow = new MicroAstQcResultForm.Row();
            resultRow.antibioticId = row.antibioticId();
            resultRow.low = range.getLow();
            resultRow.high = range.getHigh();
            resultRow.measuredValue = value;
            resultRow.outcome = outcome.name();
            resultRow.qcResultId = qcResult.getId();
            rows.add(resultRow);
            passed = passed && rowPassed;
        }

        for (Long lotId : lotIds) {
            MicroAstQcLot astQcLot = new MicroAstQcLot();
            astQcLot.setControlId(controlId);
            astQcLot.setInventoryLotId(lotId);
            astQcLots.insert(astQcLot);
        }
        if (passed) {
            for (Long lotId : lotIds) {
                InventoryLot lot = inventoryLots.get(lotId);
                if (lot != null && QCStatus.PENDING.equals(lot.getQcStatus())) {
                    inventoryLots.updateQCStatus(lotId, QCStatus.PASSED, "AST control passed", actor);
                }
            }
        }

        MicroAstQcResultForm form = new MicroAstQcResultForm();
        form.passed = passed;
        form.rows = rows;
        return form;
    }

    public MicroAstRun requireRunInCase(String caseId, String runId) {
        MicroAstRun run = runs.get(runId).orElseThrow(() -> new IllegalArgumentException("AST run not found"));
        MicroIsolate isolate = isolates.get(run.getIsolateId())
                .orElseThrow(() -> new IllegalArgumentException("AST run not found"));
        if (!caseId.equals(isolate.getCaseId())) {
            throw new IllegalArgumentException("AST run not found");
        }
        return run;
    }

    public MicroAstQcViewForm getView(String caseId, String runId, String actor) {
        MicroAstRun run = requireRunInCase(caseId, runId);
        MicroCase microCase = cases.get(caseId).orElseThrow();
        MicroAstQcViewForm form = new MicroAstQcViewForm();
        MicroAstMethod method = MicroAstTechnique.valueOf(run.getTechnique()).measurementType();
        String standardId = run.getBreakpointStandardId();
        form.qcStrains = qcRanges.strains(method, standardId);
        List<QCControlLot> offered = offeredControlLots(form.qcStrains);
        form.configured = !offered.isEmpty();
        if (form.configured) {
            boolean mutable = true;
            try {
                MicroCaseMutationGuard.requireMutable(microCase);
            } catch (MicroCaseLockedException e) {
                mutable = false;
            }
            form.canRecord = mutable && !cancelled(run)
                    && access.hasLabUnitRole(actor, microCase.getLabUnitId(), Constants.ROLE_RESULTS);
        }
        form.held = !Set.of("REVIEWED", "INVALIDATED", "RERUN_REQUIRED", "CANCELLED").contains(run.getStatus())
                && blocksValidation(runId);

        List<MicroAstRunAntibiotic> ordered = runAntibiotics.getByRunId(runId);
        for (MicroAstRunAntibiotic runAntibiotic : ordered) {
            MicroAstQcViewForm.Antibiotic antibiotic = new MicroAstQcViewForm.Antibiotic();
            antibiotic.id = runAntibiotic.getAntibioticId();
            antibiotic.name = antibiotics.get(antibiotic.id).map(MicroAntibiotic::getDisplayName).orElse(antibiotic.id);
            form.antibiotics.add(antibiotic);
        }

        for (QCControlLot controlLot : offered) {
            MicroAstQcViewForm.ControlLot lot = new MicroAstQcViewForm.ControlLot();
            lot.id = controlLot.getId();
            lot.label = controlLot.getProductName() + " \u00b7 " + controlLot.getLotNumber();
            for (MicroAstRunAntibiotic runAntibiotic : ordered) {
                qcRanges.find(controlLot.getProductName(), runAntibiotic.getAntibioticId(), method,
                        runAntibiotic.getDiskContent(), standardId).ifPresent(range -> {
                            MicroAstQcViewForm.Range viewRange = new MicroAstQcViewForm.Range();
                            viewRange.low = range.getLow();
                            viewRange.high = range.getHigh();
                            lot.ranges.put(runAntibiotic.getAntibioticId(), viewRange);
                        });
            }
            form.controlLots.add(lot);
        }

        Set<Long> lotIds = new LinkedHashSet<>(usageLinks.getAstRunLotIds(runId));
        for (Long lotId : lotIds) {
            form.lots.add(viewLot(inventoryLots.get(lotId)));
        }
        for (InventoryLot inventoryLot : candidateLots(lotIds)) {
            form.candidateLots.add(viewLot(inventoryLot));
        }

        Map<String, List<MicroAstQcResult>> byControl = new LinkedHashMap<>();
        for (MicroAstQcResult result : astQcResults.getByRunId(runId)) {
            byControl.computeIfAbsent(result.getControlId(), key -> new ArrayList<>()).add(result);
        }
        for (Map.Entry<String, List<MicroAstQcResult>> entry : byControl.entrySet()) {
            MicroAstQcViewForm.Control control = new MicroAstQcViewForm.Control();
            control.controlId = entry.getKey();
            control.passed = true;
            for (MicroAstQcResult stored : entry.getValue()) {
                QCResult qcResult = qcResults.getMatch("id", stored.getQcResultId()).orElse(null);
                if (qcResult == null) {
                    control.passed = false;
                    continue;
                }
                MicroAstQcResultForm.Row row = new MicroAstQcResultForm.Row();
                row.antibioticId = stored.getAntibioticId();
                row.low = qcResult.getExpectedValue().subtract(qcResult.getUncertainty());
                row.high = qcResult.getExpectedValue().add(qcResult.getUncertainty());
                row.measuredValue = qcResult.getResultValue();
                row.outcome = "REJECTED".equals(qcResult.getResultStatus()) ? "FAIL" : "PASS";
                row.qcResultId = stored.getQcResultId();
                control.rows.add(row);
                control.passed = control.passed && "PASS".equals(row.outcome);
                if (control.recordedAt == null) {
                    control.recordedAt = qcResult.getRunDateTime();
                    QCControlLot controlLot = controlLots.get(qcResult.getControlLotId());
                    if (controlLot != null) {
                        control.controlLotLabel = controlLot.getProductName() + " \u00b7 " + controlLot.getLotNumber();
                    }
                }
            }
            form.controls.add(control);
        }
        form.controls.sort(Comparator.comparing((MicroAstQcViewForm.Control control) -> control.recordedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return form;
    }

    private List<InventoryLot> candidateLots(Set<Long> runLotIds) {
        Set<Long> itemIds = new LinkedHashSet<>();
        for (Long lotId : runLotIds) {
            itemIds.add(inventoryLots.get(lotId).getInventoryItem().getId());
        }
        List<InventoryLot> candidates = new ArrayList<>();
        for (Long itemId : itemIds) {
            for (InventoryLot inventoryLot : inventoryLots.getByInventoryItemId(itemId)) {
                if (QCStatus.PENDING.equals(inventoryLot.getQcStatus()) && !runLotIds.contains(inventoryLot.getId())) {
                    candidates.add(inventoryLot);
                }
            }
        }
        return candidates;
    }

    private MicroAstQcViewForm.Lot viewLot(InventoryLot inventoryLot) {
        MicroAstQcViewForm.Lot lot = new MicroAstQcViewForm.Lot();
        lot.id = inventoryLot.getId();
        lot.lotNumber = inventoryLot.getLotNumber();
        lot.itemName = inventoryLot.getInventoryItem().getName();
        lot.qcStatus = inventoryLot.getQcStatus().name();
        return lot;
    }

    private List<QCControlLot> offeredControlLots(List<String> strains) {
        List<QCControlLot> lots = controlLots.getActiveBenchControlLotsByProductNames(
                strains.stream().map(strain -> strain.trim().toLowerCase(Locale.ROOT)).toList());
        Set<String> sectioned = new HashSet<>();
        for (Test test : SpringContext.getBean(TestService.class).getTestsByIds(
                lots.stream().map(QCControlLot::getTestId).filter(java.util.Objects::nonNull).distinct().toList())) {
            if (test.getTestSection() != null) {
                sectioned.add(test.getId());
            }
        }
        return lots.stream().filter(lot -> sectioned.contains(lot.getTestId())).toList();
    }

    private Test sectionedTest(String testId) {
        if (testId == null) {
            return null;
        }
        Test test;
        try {
            test = SpringContext.getBean(TestService.class).get(testId);
        } catch (ObjectNotFoundException e) {
            return null;
        }
        return test == null || test.getTestSection() == null ? null : test;
    }

    private static boolean cancelled(MicroAstRun run) {
        return MicroAstRunStatus.CANCELLED.name().equals(run.getStatus());
    }

    public boolean blocksValidation(String runId) {
        return qcHold.blocksRelease() && isHeld(runId);
    }

    public boolean isHeld(String runId) {
        Set<String> controlIds = new HashSet<>();
        for (MicroAstQcResult result : astQcResults.getByRunId(runId)) {
            controlIds.add(result.getControlId());
        }
        controlIds.addAll(astQcLots.getControlIdsByLotIds(usageLinks.getAstRunLotIds(runId)));
        return !controlIds.isEmpty() && astQcResults.hasUnresolvedRejection(controlIds);
    }

    private record PlannedRow(String antibioticId, BigDecimal measuredValue, MicroQcRange range) {
    }
}
