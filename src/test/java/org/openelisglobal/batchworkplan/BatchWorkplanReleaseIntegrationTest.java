package org.openelisglobal.batchworkplan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.batchworkplan.dao.BatchWorkplanDAO;
import org.openelisglobal.batchworkplan.form.BatchQcStatusResponse;
import org.openelisglobal.batchworkplan.form.BatchWorkplanResponse;
import org.openelisglobal.batchworkplan.service.BatchReleaseRefusedException;
import org.openelisglobal.batchworkplan.service.BatchWorkplanService;
import org.openelisglobal.batchworkplan.valueholder.BatchQcStatus;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplan;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplanItem;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplanStatus;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.inventory.service.InventoryLotService;
import org.openelisglobal.inventory.valueholder.InventoryEnums.LotStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.qc.dao.QCRuleViolationDAO;
import org.openelisglobal.qc.form.BenchQCCaptureForm;
import org.openelisglobal.qc.service.QCControlLotService;
import org.openelisglobal.qc.service.QCResultService;
import org.openelisglobal.qc.valueholder.QCControlLot;
import org.openelisglobal.qc.valueholder.QCFrequencyType;
import org.openelisglobal.qc.valueholder.QCQualitativeOutcome;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.QCRuleViolation;
import org.openelisglobal.qc.valueholder.QCSource;
import org.openelisglobal.resultrun.form.RunOrderState;
import org.openelisglobal.resultrun.service.ResultRunRowClassifier;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleacceptance.service.ResampleService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.openelisglobal.testreagentlink.valueholder.TestReagentLink;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * OGC-427 batch release against a real database: the changelog's columns and
 * permission key, the QC reads behind a batch's status (a bench lot, an open
 * rejection joined through its run), the bench QC capture the inline form posts
 * to, and a release that overrides QC and raises an NCE.
 */
public class BatchWorkplanReleaseIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String ACTOR = "1";

    @Autowired
    private BatchWorkplanService batchWorkplanService;
    @Autowired
    private org.openelisglobal.resultrun.service.ResultRunService resultRunService;
    @Autowired
    private org.openelisglobal.resultrun.service.RunQcService runQcService;
    @Autowired
    private BatchWorkplanDAO batchWorkplanDAO;
    @Autowired
    private QCControlLotService controlLotService;
    @Autowired
    private QCResultService qcResultService;
    @Autowired
    private QCRuleViolationDAO violationDAO;
    @Autowired
    private InventoryItemService inventoryItemService;
    @Autowired
    private InventoryLotService inventoryLotService;
    @Autowired
    private TestReagentLinkService testReagentLinkService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private TestService testService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private ResampleService resampleService;
    @Autowired
    private ResultRunRowClassifier rowClassifier;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private org.openelisglobal.inventory.service.InventoryManagementService inventoryManagementService;
    @Autowired
    private org.openelisglobal.result.service.ResultService resultService;
    @Autowired
    private org.springframework.transaction.PlatformTransactionManager txManager;

    private String testId;
    private String testSectionId;
    private QCControlLot benchLot;
    private Long reagentId;
    private Long reagentLotId;
    private Long batchId;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/panel-item.xml");
        org.openelisglobal.test.valueholder.Test test = testService.getAllActiveTests(false).stream()
                .filter(candidate -> candidate.getTestSection() != null).findFirst().orElseThrow();
        testId = test.getId();
        testSectionId = test.getTestSection().getId();

        benchLot = new QCControlLot();
        benchLot.setId(UUID.randomUUID().toString());
        benchLot.setLotNumber("OGC427-" + UUID.randomUUID());
        benchLot.setProductName("Batch release control");
        benchLot.setControlLevel("NORMAL");
        benchLot.setTestId(testId);
        benchLot.setCalculationMethod("MANUFACTURER_FIXED");
        benchLot.setManufacturerMean(100.0);
        benchLot.setManufacturerStdDev(5.0);
        benchLot.setActivationDate(new Timestamp(System.currentTimeMillis()));
        benchLot.setSystemUserId(Integer.valueOf(ACTOR));
        benchLot = controlLotService.createControlLot(benchLot);

        InventoryItem reagent = new InventoryItem();
        reagent.setFhirUuid(UUID.randomUUID());
        reagent.setCode("OGC427-" + UUID.randomUUID().toString().substring(0, 8));
        reagent.setName("OGC427 reagent " + UUID.randomUUID());
        reagent.setUnits("mL");
        reagent.setSysUserId(ACTOR);
        reagentId = inventoryItemService.insert(reagent);

        InventoryLot lot = new InventoryLot();
        lot.setFhirUuid(UUID.randomUUID());
        lot.setInventoryItem(inventoryItemService.get(reagentId));
        lot.setLotNumber("R-" + UUID.randomUUID().toString().substring(0, 8));
        lot.setInitialQuantity(10.0);
        lot.setCurrentQuantity(10.0);
        lot.setQcStatus(QCStatus.PASSED);
        lot.setStatus(LotStatus.ACTIVE);
        lot.setExpirationDate(Timestamp.valueOf(LocalDateTime.now().plusYears(1)));
        lot.setSysUserId(ACTOR);
        reagentLotId = inventoryLotService.insert(lot);

        TestReagentLink link = new TestReagentLink();
        link.setId(UUID.randomUUID().toString());
        link.setTestId(testId);
        link.setReagentId(reagentId);
        link.setUsageType("PRIMARY");
        link.setSysUserId(ACTOR);
        testReagentLinkService.insert(link);

        batchId = createDraftBatch(createAnalysis());
    }

    @Test
    public void theChangelogAddsTheFrequencyRuleAndTheOverridePermission() {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT qc_frequency_type, qc_required, shift_definition_hours FROM clinlims.qc_control_lot WHERE id = ?",
                benchLot.getId());
        assertEquals("DAILY", row.get("qc_frequency_type"));
        assertEquals(Boolean.TRUE, row.get("qc_required"));
        assertEquals(8, ((Number) row.get("shift_definition_hours")).intValue());
        assertEquals(Integer.valueOf(1), jdbcTemplate.queryForObject(
                "SELECT count(*)::int FROM clinlims.system_module WHERE name = 'qa.qc.override'", Integer.class));
    }

    @Test
    public void aBenchBatchWithNoQcRunIsNotRunAndOnlyAnOverrideReleasesIt() {
        BatchQcStatusResponse qc = batchWorkplanService.getQcStatus(batchId, ACTOR);
        assertEquals(BatchQcStatus.NOT_RUN, qc.status());
        assertEquals(benchLot.getId(), qc.lots().get(0).controlLotId());
        assertTrue(qc.lots().get(0).canRecordInline());

        assertRefused(BatchReleaseRefusedException.Reason.OVERRIDE_REQUIRED, false, true);
        assertRefused(BatchReleaseRefusedException.Reason.OVERRIDE_NOT_PERMITTED, true, false);
        assertEquals("DRAFT", batchStatus());

        BatchWorkplanResponse released = batchWorkplanService.generate(batchId, true, "Control repeat booked", true,
                ACTOR);

        assertEquals(BatchWorkplanStatus.ACTIVE, released.getStatus());
        assertEquals(1, released.getReleases().size());
        assertTrue(released.getReleases().get(0).overridden());
        assertNotNull(released.getReleases().get(0).nceNumber());
        Map<String, Object> nce = jdbcTemplate.queryForMap(
                "SELECT trigger_source_type, severity, auto_generated FROM clinlims.nc_event WHERE id = ?",
                released.getReleases().get(0).nceId());
        assertEquals("WORKPLAN_BATCH", nce.get("trigger_source_type"));
        assertEquals("MAJOR", nce.get("severity"));
        assertEquals(Boolean.TRUE, nce.get("auto_generated"));
        assertEquals(Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "SELECT count(*)::int FROM clinlims.batch_workplan_qc_release WHERE batch_workplan_id = ?"
                                + " AND nce_id IS NOT NULL AND overridden AND qc_status = 'NOT_RUN'",
                        Integer.class, batchId));
        assertEquals("OGC-1588: the reason is kept with the release", "Control repeat booked",
                jdbcTemplate.queryForObject(
                        "SELECT override_reason FROM clinlims.batch_workplan_qc_release WHERE batch_workplan_id = ?",
                        String.class, batchId));
        assertEquals("Control repeat booked", released.getReleases().get(0).overrideReason());
        assertTrue(jdbcTemplate
                .queryForObject("SELECT description FROM clinlims.nc_event WHERE id = ?", String.class,
                        released.getReleases().get(0).nceId())
                .contains("Reason given for the override: Control repeat booked"));
    }

    @Test
    public void aPassingBenchRunTodayReleasesWithoutAnNce() {
        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(5));

        assertEquals(BatchQcStatus.PASS, batchWorkplanService.getQcStatus(batchId, ACTOR).status());
        BatchWorkplanResponse released = batchWorkplanService.generate(batchId, false, null, false, ACTOR);

        assertEquals(BatchWorkplanStatus.ACTIVE, released.getStatus());
        assertFalse(released.getReleases().get(0).overridden());
        assertEquals(Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "SELECT count(*)::int FROM clinlims.nc_event WHERE trigger_source_type = 'WORKPLAN_BATCH'"
                                + " AND trigger_source_id LIKE ?",
                        Integer.class, batchId + ":%"));
    }

    /**
     * OGC-1200 FR-B2, FR-D5, FR-G4: a released batch is a run of the batch's lab
     * unit, lot and analyses. A control recorded on it holds the batch's test, and
     * once the test is decided, marking the batch complete completes the run.
     */
    @Test
    public void aReleasedBatchIsARunThatHoldsItsTestOnAFailedControlAndCompletesWithIt() {
        jdbcTemplate.update("UPDATE clinlims.batch_workplan SET test_section_id = CAST(? AS numeric) WHERE id = ?",
                testSectionId, batchId);
        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(5));
        BatchWorkplanResponse released = batchWorkplanService.generate(batchId, false, null, false, ACTOR);

        Long runId = released.getRunId();
        assertNotNull("the released batch names its run", runId);
        java.util.Map<String, Object> run = jdbcTemplate.queryForMap(
                "SELECT source, state, CAST(test_section_id AS VARCHAR) AS unit, reagent_lot_id, batch_workplan_id,"
                        + " row_count FROM clinlims.result_run WHERE id = ?",
                runId);
        assertEquals("WORKPLAN", run.get("source"));
        assertEquals("OPEN", run.get("state"));
        assertEquals(testSectionId, run.get("unit"));
        assertEquals((Object) batchId, ((Number) run.get("batch_workplan_id")).longValue());
        assertNotNull(run.get("reagent_lot_id"));
        assertEquals(1, ((Number) run.get("row_count")).intValue());

        String analysisId = jdbcTemplate.queryForObject(
                "SELECT CAST(analysis_id AS VARCHAR) FROM clinlims.batch_workplan_item WHERE batch_workplan_id = ?",
                String.class, batchId);
        assertEquals(java.util.Map.of(analysisId, runId), resultRunService.activeBatchRunsOf(List.of(analysisId)));
        org.openelisglobal.resultrun.form.RunViewer unitViewer = new org.openelisglobal.resultrun.form.RunViewer(
                java.util.Set.of(testId), java.util.Set.of(testSectionId));
        org.openelisglobal.resultrun.form.ResultRunHeader header = resultRunService.getHeader(runId, unitViewer)
                .orElseThrow();
        assertEquals("WORKPLAN", header.source());
        assertEquals(1, header.total());
        assertEquals(0, header.dispositioned());
        assertNotNull("the run reads its reagent lot", header.reagentLot());
        assertEquals(1,
                resultRunService.getRows(runId, unitViewer, org.openelisglobal.resultrun.form.ResultRunChip.ALL, 1, 25)
                        .orElseThrow().totalRows());
        assertTrue("another lab unit does not see the run",
                resultRunService.getHeader(runId,
                        new org.openelisglobal.resultrun.form.RunViewer(java.util.Set.of(), java.util.Set.of("-1")))
                        .isEmpty());

        org.openelisglobal.result.valueholder.Result entered = new org.openelisglobal.result.valueholder.Result();
        entered.setAnalysis(analysisService.get(analysisId));
        resultRunService.recordIntoWorkplanRuns(List.of(entered), ACTOR);
        assertEquals("a result entered for the batched analysis records into its run", runId, entered.getRunId());

        runQcService.recordControl(runId,
                new BenchQCCaptureForm(QCSource.MANUAL, testId, testSectionId, benchLot.getId(), null,
                        new BigDecimal("140"), null, QCQualitativeOutcome.FAIL, null, null,
                        LocalDateTime.now().minusMinutes(1), "OGC-1200 batch control"),
                Integer.parseInt(ACTOR));
        assertEquals("a failed control on the batch's run holds its analyses at entry",
                java.util.Map.of(analysisId, runId), runQcService.entryHoldingRuns(List.of(analysisId)));
        assertEquals("HELD",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));

        runQcService.decide(runId, testId, org.openelisglobal.resultrun.valueholder.RunTestAction.ACCEPT_DESPITE,
                "Control repeated and passed", true, ACTOR);
        batchWorkplanService.transitionBatch(batchId, BatchWorkplanStatus.COMPLETED, ACTOR);
        assertEquals("COMPLETE",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
        assertTrue(resultRunService.activeBatchRunsOf(List.of(analysisId)).isEmpty());
    }

    /**
     * OGC-1200 FR-C5 on a batch run: accepting a held test despite its failed
     * control names the batch's analyses in the NCE before any value is entered;
     * taking the batch back to setup closes the decided run, and the re-release
     * opens a fresh one whose controls cover the batch again.
     */
    @Test
    public void aDecisionOnABatchRunCoversTheBatchAndARereleaseOpensAFreshRun() {
        Long runId = releaseIntoRun();
        String analysisId = batchAnalysisId();
        recordInvalidControl(runId);

        org.openelisglobal.resultrun.valueholder.ResultRunTestDisposition decision = runQcService.decide(runId, testId,
                org.openelisglobal.resultrun.valueholder.RunTestAction.ACCEPT_DESPITE, "Control repeated and passed",
                true, ACTOR);
        assertTrue("the NCE names the batch's analysis",
                jdbcTemplate.queryForObject("SELECT description FROM clinlims.nc_event WHERE id = ?", String.class,
                        decision.getNceId()).contains("1 affected result(s)"));

        batchWorkplanService.transitionBatch(batchId, BatchWorkplanStatus.DRAFT, ACTOR);
        assertEquals("the decided run is closed with the edit", "COMPLETE",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
        BatchWorkplanResponse draft = batchWorkplanService.getBatch(batchId, ACTOR);
        assertEquals(runId, draft.getRunId());
        assertFalse("the tile records a plain bench control while no run is open", draft.isRunOpen());
        assertTrue(resultRunService.activeBatchRunsOf(List.of(analysisId)).isEmpty());

        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(1));
        BatchWorkplanResponse rereleased = batchWorkplanService.generate(batchId, false, null, false, ACTOR);

        Long freshRunId = rereleased.getRunId();
        assertNotNull(freshRunId);
        assertFalse("a re-release after a decision opens a fresh run", runId.equals(freshRunId));
        assertTrue(rereleased.isRunOpen());
        assertEquals(java.util.Map.of(analysisId, freshRunId), resultRunService.activeBatchRunsOf(List.of(analysisId)));
        assertFalse("the fresh run's QC is open to a new control", runQcService.hasDecisions(freshRunId));
        assertEquals("the closed run lists no waiting rows", 0,
                resultRunService.getHeader(runId, unitViewer()).orElseThrow().chipCounts().all());
        assertEquals(1, resultRunService.getHeader(freshRunId, unitViewer()).orElseThrow().chipCounts().all());
    }

    /**
     * OGC-1200 FR-C5, FR-A3 on a batch run: a Retest decision sets the batch's
     * analyses aside, and the fresh run the re-release opens retests them, which
     * supersedes the first run.
     */
    @Test
    public void aRetestedBatchRunIsSupersededByTheFreshRunOfItsRerelease() {
        Long runId = releaseIntoRun();
        String analysisId = batchAnalysisId();
        recordInvalidControl(runId);

        runQcService.decide(runId, testId, org.openelisglobal.resultrun.valueholder.RunTestAction.RETEST, null, false,
                ACTOR);
        assertEquals("the batch's analysis is set aside for retest", List.of(analysisId),
                jdbcTemplate.queryForList("SELECT CAST(rr.analysis_id AS VARCHAR) FROM clinlims.result_run_retest rr"
                        + " JOIN clinlims.result_run_test_disposition d ON d.id = rr.disposition_id"
                        + " WHERE d.run_id = ?", String.class, runId));

        batchWorkplanService.transitionBatch(batchId, BatchWorkplanStatus.DRAFT, ACTOR);
        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(1));
        Long freshRunId = batchWorkplanService.generate(batchId, false, null, false, ACTOR).getRunId();

        runQcService.confirmRetest(freshRunId, testId, runId, ACTOR);
        assertEquals("SUPERSEDED",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
    }

    /**
     * OGC-1200 FR-B2 with a batch released more than once: each run owns the
     * analyses resulted in it and, while it is the batch's open run, those it still
     * waits for. A value recorded in the first run is neither counted nor set aside
     * by the run that follows it.
     */
    @Test
    public void eachRunOfABatchCountsAndDecidesOnlyItsOwnAnalyses() {
        jdbcTemplate.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?," + " CAST(? AS numeric), 2)",
                batchId, createAnalysis());
        Long firstRunId = releaseIntoRun();
        String resulted = batchAnalysisIds().get(0);
        String waiting = batchAnalysisIds().get(1);
        recordInvalidControl(firstRunId);
        runQcService.decide(firstRunId, testId, org.openelisglobal.resultrun.valueholder.RunTestAction.ACCEPT_DESPITE,
                "Control repeated and passed", true, ACTOR);
        jdbcTemplate.update(
                "INSERT INTO clinlims.result (id, analysis_id, value, result_type, run_id, lastupdated)"
                        + " VALUES (nextval('clinlims.result_seq'), CAST(? AS numeric), '81'," + " 'N', ?, now())",
                resulted, firstRunId);

        batchWorkplanService.transitionBatch(batchId, BatchWorkplanStatus.DRAFT, ACTOR);
        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(1));
        Long laterRunId = batchWorkplanService.generate(batchId, false, null, false, ACTOR).getRunId();

        org.openelisglobal.resultrun.form.ResultRunHeader first = resultRunService.getHeader(firstRunId, unitViewer())
                .orElseThrow();
        assertEquals("the first run counts the value recorded in it", 1, first.dispositioned());
        assertEquals(2, first.total());
        org.openelisglobal.resultrun.form.ResultRunHeader later = resultRunService.getHeader(laterRunId, unitViewer())
                .orElseThrow();
        assertEquals("the later run holds only the analysis still waiting", 1, later.total());
        assertEquals(0, later.dispositioned());

        recordInvalidControl(laterRunId);
        runQcService.decide(laterRunId, testId, org.openelisglobal.resultrun.valueholder.RunTestAction.RETEST, null,
                false, ACTOR);
        assertEquals("the later run sets aside only its own analysis", List.of(waiting),
                jdbcTemplate.queryForList("SELECT CAST(rr.analysis_id AS VARCHAR) FROM clinlims.result_run_retest rr"
                        + " JOIN clinlims.result_run_test_disposition d ON d.id = rr.disposition_id"
                        + " WHERE d.run_id = ?", String.class, laterRunId));
    }

    /**
     * OGC-1200 FR-E3 on a batch run: the run lists the usable lots of its tests'
     * reagents, records the one chosen on it for itself and its batch, offers it as
     * the last-used lot on the next run, refuses a lot that is not usable, and is
     * marked complete with its batch.
     */
    @Test
    public void aBatchRunRecordsTheLotChosenOnItAndIsMarkedCompleteThere() {
        Long runId = releaseIntoRun();
        org.openelisglobal.resultrun.form.RunLotOptions options = resultRunService.lotOptions(runId, unitViewer())
                .orElseThrow();
        assertEquals(reagentLotId, options.currentLotId());
        InventoryLot second = new InventoryLot();
        second.setFhirUuid(UUID.randomUUID());
        second.setInventoryItem(inventoryItemService.get(reagentId));
        second.setLotNumber("R2-" + UUID.randomUUID().toString().substring(0, 8));
        second.setInitialQuantity(10.0);
        second.setCurrentQuantity(10.0);
        second.setQcStatus(QCStatus.PASSED);
        second.setStatus(LotStatus.ACTIVE);
        second.setExpirationDate(Timestamp.valueOf(LocalDateTime.now().plusYears(2)));
        second.setSysUserId(ACTOR);
        Long secondLotId = inventoryLotService.insert(second);
        assertTrue("the run offers its reagent's usable lots",
                resultRunService.lotOptions(runId, unitViewer()).orElseThrow().reagents().stream()
                        .filter(reagent -> reagent.id().equals(reagentId)).flatMap(reagent -> reagent.lots().stream())
                        .anyMatch(lot -> lot.id().equals(secondLotId)));

        assertEquals(second.getLotNumber(), resultRunService
                .setReagentLot(runId, reagentId, secondLotId, unitViewer(), ACTOR).orElseThrow().reagentLot());
        assertEquals("the batch records the lot chosen on its run", secondLotId, jdbcTemplate.queryForObject(
                "SELECT reagent_lot_id FROM clinlims.batch_workplan WHERE id = ?", Long.class, batchId));
        try {
            resultRunService.setReagentLot(runId, reagentId, -1L, unitViewer(), ACTOR);
            fail("a lot that is not usable is refused");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("expired, used up"));
        }

        batchId = createDraftBatch(createAnalysis());
        Long nextRunId = releaseIntoRun();
        assertEquals("the next run offers the lot last used", secondLotId,
                resultRunService.lotOptions(nextRunId, unitViewer()).orElseThrow().lastUsedLotId());

        assertEquals("COMPLETE", resultRunService.markComplete(nextRunId, unitViewer(), ACTOR).orElseThrow().state());
        assertEquals("COMPLETED", jdbcTemplate.queryForObject("SELECT status FROM clinlims.batch_workplan WHERE id = ?",
                String.class, batchId));
        try {
            resultRunService.markComplete(nextRunId, unitViewer(), ACTOR);
            fail("a closed run is not marked complete again");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("no longer open"));
        }
    }

    /**
     * OGC-1200 FR-C4, FR-C5, FR-E5: a run holding a test for QC is not completed,
     * from the run or from its batch, until the test's control is recorded or the
     * test is decided; completing it would free the held rows.
     */
    @Test
    public void aHeldBatchRunIsNotCompletedUntilItsTestIsDecided() {
        Long runId = releaseIntoRun();
        recordInvalidControl(runId);

        try {
            resultRunService.markComplete(runId, unitViewer(), ACTOR);
            fail("a held run is not marked complete");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("holds a test for QC"));
        }
        for (BatchWorkplanStatus closing : List.of(BatchWorkplanStatus.COMPLETED, BatchWorkplanStatus.ARCHIVED)) {
            try {
                batchWorkplanService.transitionBatch(batchId, closing, ACTOR);
                fail("a batch whose run holds a test is not " + closing);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("holds a test of this batch for QC"));
            }
        }
        assertEquals("HELD",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
        assertEquals("ACTIVE", jdbcTemplate.queryForObject("SELECT status FROM clinlims.batch_workplan WHERE id = ?",
                String.class, batchId));

        runQcService.decide(runId, testId, org.openelisglobal.resultrun.valueholder.RunTestAction.ACCEPT_DESPITE,
                "Control repeated and passed", true, ACTOR);
        assertEquals("COMPLETE", resultRunService.markComplete(runId, unitViewer(), ACTOR).orElseThrow().state());
    }

    /**
     * OGC-1200 FR-E5: a batch taken back to setup keeps its undecided run open, and
     * the run is not marked complete until the batch is released again.
     */
    @Test
    public void aBatchBackInSetupIsNotCompletedFromItsRun() {
        Long runId = releaseIntoRun();
        batchWorkplanService.transitionBatch(batchId, BatchWorkplanStatus.DRAFT, ACTOR);

        try {
            resultRunService.markComplete(runId, unitViewer(), ACTOR);
            fail("the run of a batch back in setup is not marked complete");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("back in setup"));
        }
        assertEquals("OPEN",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
    }

    /**
     * OGC-1200 FR-G5: each result recorded in a batch run uses the run's lot once,
     * by the quantity the Test Catalog links the reagent to the test with. A second
     * save on the analysis, and an analysis whose reagent use was already recorded
     * on its row, use nothing more.
     */
    @Test
    public void eachResultRecordedInABatchRunUsesTheRunsLotOnce() {
        jdbcTemplate.update("UPDATE clinlims.test_reagent_link SET quantity_per_test = 0.5 WHERE reagent_id = ?",
                reagentId);
        jdbcTemplate.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), 2)",
                batchId, createAnalysis());
        Long runId = releaseIntoRun();
        String first = batchAnalysisIds().get(0);
        String usedOnRow = batchAnalysisIds().get(1);

        assertEquals("the lot picker knows what one test uses", 0, new java.math.BigDecimal("0.5").compareTo(
                resultRunService.lotOptions(runId, unitViewer()).orElseThrow().reagents().get(0).quantityPerTest()));

        recordInRun(first);
        assertEquals("the result uses half a unit of the run's lot", List.of(0.5), usesOf(first, reagentLotId));
        assertEquals(Double.valueOf(9.5), lotQuantity(reagentLotId));

        recordInRun(first);
        assertEquals("a second save on the analysis uses nothing more", List.of(0.5), usesOf(first, reagentLotId));

        inventoryManagementService.consumeSelectedLot(reagentLotId, 1.0, null, Long.valueOf(usedOnRow), ACTOR);
        recordInRun(usedOnRow);
        assertEquals("the use recorded on the row is the analysis's only use", List.of(1.0),
                usesOf(usedOnRow, reagentLotId));
        assertEquals(Double.valueOf(8.5), lotQuantity(reagentLotId));
        assertEquals("COMPLETE",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
    }

    /**
     * OGC-1200 FR-G5: a lot that cannot give the quantity any more is not used and
     * never stops the result; a lot chosen on the run afterwards is used for the
     * results already recorded in it.
     */
    @Test
    public void aLotChosenOnARunIsUsedForTheResultsAlreadyRecordedInItAndAnEmptyLotStopsNoResult() {
        jdbcTemplate.update("UPDATE clinlims.test_reagent_link SET quantity_per_test = 0.5 WHERE reagent_id = ?",
                reagentId);
        jdbcTemplate.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), 2)",
                batchId, createAnalysis());
        Long runId = releaseIntoRun();
        String analysisId = batchAnalysisIds().get(0);
        jdbcTemplate.update("UPDATE clinlims.inventory_lot SET current_quantity = 0.2 WHERE id = ?", reagentLotId);
        assertFalse("a lot short of one test is not the suggested one", resultRunService.lotOptions(runId, unitViewer())
                .orElseThrow().reagents().get(0).lots().get(0).suggested());

        recordInRun(analysisId);
        assertTrue("an empty lot gives nothing", usesOf(analysisId, reagentLotId).isEmpty());
        assertEquals(Double.valueOf(0.2), lotQuantity(reagentLotId));
        assertEquals("the result is recorded in the run all the same", 1,
                resultRunService.getHeader(runId, unitViewer()).orElseThrow().dispositioned());

        InventoryLot fresh = new InventoryLot();
        fresh.setFhirUuid(UUID.randomUUID());
        fresh.setInventoryItem(inventoryItemService.get(reagentId));
        fresh.setLotNumber("R3-" + UUID.randomUUID().toString().substring(0, 8));
        fresh.setInitialQuantity(5.0);
        fresh.setCurrentQuantity(5.0);
        fresh.setQcStatus(QCStatus.PASSED);
        fresh.setStatus(LotStatus.ACTIVE);
        fresh.setExpirationDate(Timestamp.valueOf(LocalDateTime.now().plusYears(1)));
        fresh.setSysUserId(ACTOR);
        Long freshLotId = inventoryLotService.insert(fresh);

        assertEquals("the lot that holds a test is the suggested one", List.of(freshLotId),
                resultRunService.lotOptions(runId, unitViewer()).orElseThrow().reagents().get(0).lots().stream()
                        .filter(org.openelisglobal.batchworkplan.form.ReagentLotOptionResponse::suggested)
                        .map(org.openelisglobal.batchworkplan.form.ReagentLotOptionResponse::id).toList());

        resultRunService.setReagentLot(runId, reagentId, freshLotId, unitViewer(), ACTOR);
        assertEquals("the lot chosen afterwards is used for the recorded result", List.of(0.5),
                usesOf(analysisId, freshLotId));
        assertEquals(Double.valueOf(4.5), lotQuantity(freshLotId));
    }

    @Test
    public void aBatchCompletesWhenItsOnlySpecimenIsRejectedAtSampleCheck() {
        Long runId = releaseIntoRun();

        rejectAtSampleCheck(batchAnalysisId());

        assertEquals("the run lists no row for the rejected specimen", 0,
                resultRunService
                        .getRows(runId, unitViewer(), org.openelisglobal.resultrun.form.ResultRunChip.ALL, 1, 25)
                        .orElseThrow().totalRows());
        batchWorkplanService.refreshLifecycle(ACTOR);
        assertEquals("COMPLETED", batchStatus());
        assertEquals("COMPLETE", runState(runId));
    }

    @Test
    public void aSpecimenRejectedAtSampleCheckGetsNoPlaceWhenItsBatchIsReleasedAgain() {
        addSecondSpecimenToTheBatch();
        jdbcTemplate.update("INSERT INTO clinlims.test_qc_policy (test_id, control_required, control_when_missing,"
                + " blank_required, place_blanks_start, last_updated) VALUES (CAST(? AS numeric), true, 'WARN', true,"
                + " 1, now())", testId);
        try {
            Long runId = releaseIntoRun();
            assertEquals(batchAnalysisIds(), placedAnalysisIds(runId));

            rejectAtSampleCheck(batchAnalysisIds().get(1));
            batchWorkplanService.transitionBatch(batchId, BatchWorkplanStatus.DRAFT, ACTOR);
            Long laterRunId = batchWorkplanService.generate(batchId, false, null, false, ACTOR).getRunId();

            assertEquals(List.of(batchAnalysisIds().get(0)), placedAnalysisIds(laterRunId));
        } finally {
            jdbcTemplate.update("DELETE FROM clinlims.test_qc_policy WHERE test_id = CAST(? AS numeric)", testId);
        }
    }

    private List<String> placedAnalysisIds(Long runId) {
        return jdbcTemplate.queryForList("SELECT CAST(analysis_id AS VARCHAR) FROM clinlims.result_run_position"
                + " WHERE run_id = ? AND kind = 'SAMPLE' ORDER BY position", String.class, runId);
    }

    private void addSecondSpecimenToTheBatch() {
        jdbcTemplate.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), 2)",
                batchId, createAnalysis());
    }

    @Test
    public void aBatchRunCompletesOnItsLastResultWhenTheOtherSpecimenIsRejectedAtSampleCheck() {
        addSecondSpecimenToTheBatch();
        Long runId = releaseIntoRun();
        rejectAtSampleCheck(batchAnalysisIds().get(1));

        recordInRun(batchAnalysisIds().get(0));

        assertEquals("COMPLETE", runState(runId));
    }

    @Test
    public void anAnalyzerValueForASpecimenRejectedAtSampleCheckHasNoOrderToFill() {
        String analysisId = batchAnalysisId();
        String accession = jdbcTemplate.queryForObject("SELECT s.accession_number FROM clinlims.analysis a"
                + " JOIN clinlims.sample_item si ON si.id = a.sampitem_id JOIN clinlims.sample s ON s.id = si.samp_id"
                + " WHERE a.id = CAST(? AS numeric)", String.class, analysisId);
        Sample order = sampleService.getSampleByAccessionNumber(accession);
        assertEquals(RunOrderState.AWAITING, rowClassifier.orderStateOf(order, testId, null));

        rejectAtSampleCheck(analysisId);

        assertEquals(RunOrderState.NOT_ORDERED, rowClassifier.orderStateOf(order, testId, null));
    }

    private void rejectAtSampleCheck(String analysisId) {
        jdbcTemplate
                .update("INSERT INTO clinlims.status_of_sample (id, description, code, status_type, name, is_active,"
                        + " lastupdated) SELECT (SELECT MAX(id) + 1 FROM clinlims.status_of_sample), 'Sample Rejected', '1',"
                        + " 'ANALYSIS', 'Sample Rejected', 'Y', now() WHERE NOT EXISTS (SELECT 1 FROM"
                        + " clinlims.status_of_sample WHERE status_type = 'ANALYSIS' AND name = 'Sample Rejected')");
        statusService.refreshCache();
        String sampleItemId = jdbcTemplate.queryForObject(
                "SELECT CAST(sampitem_id AS VARCHAR) FROM clinlims.analysis WHERE id = CAST(? AS numeric)",
                String.class, analysisId);
        resampleService.reject(sampleItemId, "Tube cracked in transit", Integer.valueOf(ACTOR));
    }

    private String runState(Long runId) {
        return jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId);
    }

    private void recordInRun(String analysisId) {
        String resultId = jdbcTemplate
                .queryForObject("INSERT INTO clinlims.result (id, analysis_id, value, result_type, lastupdated)"
                        + " VALUES (nextval('clinlims.result_seq'), CAST(? AS numeric), '81', 'N', now())"
                        + " RETURNING CAST(id AS VARCHAR)", String.class, analysisId);
        org.openelisglobal.result.valueholder.Result result = resultService.get(resultId);
        org.openelisglobal.common.services.registration.interfaces.IResultUpdate update = resultRunService
                .recordIntoWorkplanRuns(List.of(result), ACTOR);
        jdbcTemplate.update("UPDATE clinlims.result SET run_id = ? WHERE id = CAST(? AS numeric)", result.getRunId(),
                resultId);
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> update.transactionalUpdate(null));
        update.postTransactionalCommitUpdate(null);
    }

    /**
     * OGC-1200 FR-G5: two results saved into one run that carries a lot at the same
     * moment both save, and each uses the lot once. Each save has stored its result
     * in the run, which holds the run's row through its foreign key, before either
     * updates the run; the second updates it while the first is still open.
     */
    @Test
    public void twoResultsSavedIntoOneRunAtOnceBothSaveAndEachUsesTheLot() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.test_reagent_link SET quantity_per_test = 0.5 WHERE reagent_id = ?",
                reagentId);
        jdbcTemplate.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), 2)",
                batchId, createAnalysis());
        Long runId = releaseIntoRun();
        List<String> analyses = batchAnalysisIds();
        org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(
                txManager);
        java.util.concurrent.CountDownLatch firstStored = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch secondStored = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch firstUpdated = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService benches = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.Future<Object> first = benches.submit(() -> {
            saveInRun(tx, analyses.get(0), () -> {
                firstStored.countDown();
                awaitQuietly(secondStored);
            }, () -> {
                firstUpdated.countDown();
                pauseQuietly(1000);
            });
            return null;
        });
        java.util.concurrent.Future<Object> second = benches.submit(() -> {
            firstStored.await();
            saveInRun(tx, analyses.get(1), () -> {
                secondStored.countDown();
                awaitQuietly(firstUpdated);
            }, () -> {
            });
            return null;
        });
        first.get(90, java.util.concurrent.TimeUnit.SECONDS);
        second.get(90, java.util.concurrent.TimeUnit.SECONDS);
        benches.shutdown();

        assertEquals(List.of(0.5), usesOf(analyses.get(0), reagentLotId));
        assertEquals(List.of(0.5), usesOf(analyses.get(1), reagentLotId));
        assertEquals(Double.valueOf(9.0), lotQuantity(reagentLotId));
        assertEquals("COMPLETE",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
    }

    /**
     * OGC-1200 FR-G5: a result whose lot use runs while the run's lot is being
     * changed is charged once: the change uses the new lot for it, and the use
     * waits for the change and then finds that use.
     */
    @Test
    public void aResultUsedWhileTheRunsLotChangesIsChargedOnce() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.test_reagent_link SET quantity_per_test = 0.5 WHERE reagent_id = ?",
                reagentId);
        jdbcTemplate.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), 2)",
                batchId, createAnalysis());
        Long runId = releaseIntoRun();
        resultRunService.setReagentLot(runId, reagentId, reagentLotId, unitViewer(), ACTOR);
        String analysisId = batchAnalysisIds().get(0);
        String resultId = jdbcTemplate
                .queryForObject("INSERT INTO clinlims.result (id, analysis_id, value, result_type, run_id, lastupdated)"
                        + " VALUES (nextval('clinlims.result_seq'), CAST(? AS numeric), '81', 'N', ?, now())"
                        + " RETURNING CAST(id AS VARCHAR)", String.class, analysisId, runId);
        InventoryLot other = new InventoryLot();
        other.setFhirUuid(UUID.randomUUID());
        other.setInventoryItem(inventoryItemService.get(reagentId));
        other.setLotNumber("R4-" + UUID.randomUUID().toString().substring(0, 8));
        other.setInitialQuantity(5.0);
        other.setCurrentQuantity(5.0);
        other.setQcStatus(QCStatus.PASSED);
        other.setStatus(LotStatus.ACTIVE);
        other.setExpirationDate(Timestamp.valueOf(LocalDateTime.now().plusYears(1)));
        other.setSysUserId(ACTOR);
        Long otherLotId = inventoryLotService.insert(other);

        org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(
                txManager);
        java.util.concurrent.CountDownLatch changed = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService benches = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.Future<Object> change = benches.submit(() -> {
            tx.executeWithoutResult(status -> {
                resultRunService.setReagentLot(runId, reagentId, otherLotId, unitViewer(), ACTOR);
                changed.countDown();
                pauseQuietly(1500);
            });
            return null;
        });
        java.util.concurrent.Future<Object> use = benches.submit(() -> {
            changed.await();
            resultRunService.useRunLot(runId, resultId, ACTOR);
            return null;
        });
        change.get(90, java.util.concurrent.TimeUnit.SECONDS);
        use.get(90, java.util.concurrent.TimeUnit.SECONDS);
        benches.shutdown();

        assertEquals(List.of(0.5), usesOf(analysisId, otherLotId));
        assertTrue("nothing is charged on the lot the run had before", usesOf(analysisId, reagentLotId).isEmpty());
    }

    private void saveInRun(org.springframework.transaction.support.TransactionTemplate tx, String analysisId,
            Runnable stored, Runnable updated) {
        List<org.openelisglobal.common.services.registration.interfaces.IResultUpdate> update = new ArrayList<>();
        tx.executeWithoutResult(status -> {
            String resultId = jdbcTemplate
                    .queryForObject("INSERT INTO clinlims.result (id, analysis_id, value, result_type, lastupdated)"
                            + " VALUES (nextval('clinlims.result_seq'), CAST(? AS numeric), '81', 'N', now())"
                            + " RETURNING CAST(id AS VARCHAR)", String.class, analysisId);
            org.openelisglobal.result.valueholder.Result result = resultService.get(resultId);
            update.add(resultRunService.recordIntoWorkplanRuns(List.of(result), ACTOR));
            jdbcTemplate.update("UPDATE clinlims.result SET run_id = ? WHERE id = CAST(? AS numeric)",
                    result.getRunId(), resultId);
            stored.run();
            update.get(0).transactionalUpdate(null);
            updated.run();
        });
        update.get(0).postTransactionalCommitUpdate(null);
    }

    private static void awaitQuietly(java.util.concurrent.CountDownLatch latch) {
        try {
            latch.await(15, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void pauseQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private List<Double> usesOf(String analysisId, Long lotId) {
        return jdbcTemplate.queryForList(
                "SELECT CAST(quantity_used AS double precision) FROM clinlims.inventory_usage"
                        + " WHERE analysis_id = CAST(? AS bigint) AND lot_id = ? ORDER BY id",
                Double.class, analysisId, lotId);
    }

    private Double lotQuantity(Long lotId) {
        return jdbcTemplate.queryForObject(
                "SELECT CAST(current_quantity AS double precision) FROM clinlims.inventory_lot WHERE id = ?",
                Double.class, lotId);
    }

    private List<String> batchAnalysisIds() {
        return jdbcTemplate.queryForList("SELECT CAST(analysis_id AS VARCHAR) FROM clinlims.batch_workplan_item"
                + " WHERE batch_workplan_id = ? ORDER BY sort_order", String.class, batchId);
    }

    private Long releaseIntoRun() {
        jdbcTemplate.update("UPDATE clinlims.batch_workplan SET test_section_id = CAST(? AS numeric) WHERE id = ?",
                testSectionId, batchId);
        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(5));
        return batchWorkplanService.generate(batchId, false, null, false, ACTOR).getRunId();
    }

    private String batchAnalysisId() {
        return jdbcTemplate.queryForObject(
                "SELECT CAST(analysis_id AS VARCHAR) FROM clinlims.batch_workplan_item WHERE batch_workplan_id = ?",
                String.class, batchId);
    }

    private void recordInvalidControl(Long runId) {
        runQcService.recordControl(runId,
                new BenchQCCaptureForm(QCSource.RDT, testId, testSectionId, null, "KIT-OGC1200", null, null,
                        QCQualitativeOutcome.INVALID, null, null, LocalDateTime.now().minusMinutes(2),
                        "OGC-1200 batch control"),
                Integer.parseInt(ACTOR));
        assertEquals("HELD",
                jdbcTemplate.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, runId));
    }

    private org.openelisglobal.resultrun.form.RunViewer unitViewer() {
        return new org.openelisglobal.resultrun.form.RunViewer(java.util.Set.of(testId),
                java.util.Set.of(testSectionId));
    }

    @Test
    public void yesterdaysRunLeavesADailyLotOverdue() {
        recordBenchRun(QCQualitativeOutcome.PASS, LocalDateTime.now().minusDays(1));
        assertEquals(BatchQcStatus.OVERDUE, batchWorkplanService.getQcStatus(batchId, ACTOR).status());
    }

    @Test
    public void anOpenRejectionOnTheLotsRunIsAViolationUntilItIsAcknowledged() {
        QCResult run = recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(5));
        QCRuleViolation warning = violation(run, "1-2s", "WARNING");
        QCRuleViolation rejection = violation(run, "1-3s", "REJECTION");

        BatchQcStatusResponse qc = batchWorkplanService.getQcStatus(batchId, ACTOR);
        assertEquals(BatchQcStatus.VIOLATION, qc.status());
        assertEquals(List.of("1-3s"), qc.lots().get(0).ruleCodes());

        setResolution(rejection, "ACKNOWLEDGED");
        assertEquals("acknowledging is how the QC dashboard clears a violation, and a warning never holds a batch",
                BatchQcStatus.PASS, batchWorkplanService.getQcStatus(batchId, ACTOR).status());

        setResolution(rejection, "RESOLVED");
        assertEquals(BatchQcStatus.PASS, batchWorkplanService.getQcStatus(batchId, ACTOR).status());
        assertNotNull(warning.getId());
    }

    /**
     * A failing manual control is REJECTED at capture and, once the bench-failure
     * listener has run, also carries a MANUAL_FAIL rejection violation. Either way
     * the batch is held and can only be released by an override.
     */
    @Test
    public void aFailedBenchRunHoldsTheBatch() {
        recordBenchRun(QCQualitativeOutcome.FAIL, earlierToday(5));
        BatchQcStatusResponse qc = batchWorkplanService.getQcStatus(batchId, ACTOR);
        assertTrue("was " + qc.status(), qc.status() == BatchQcStatus.FAILED || qc.status() == BatchQcStatus.VIOLATION);
        assertTrue(qc.overridable());
        assertEquals("REJECTED", qc.lots().get(0).lastRun().resultStatus());
    }

    @Test
    public void aPerRunLotNeedsAFreshRunAfterEachRelease() {
        benchLot.setQcFrequencyType(QCFrequencyType.PER_RUN);
        controlLotService.update(benchLot);
        recordBenchRun(QCQualitativeOutcome.PASS, earlierToday(5));
        batchWorkplanService.generate(batchId, false, null, false, ACTOR);

        Long second = createDraftBatch(createAnalysis());

        assertEquals(BatchQcStatus.OVERDUE, batchWorkplanService.getQcStatus(second, ACTOR).status());
        recordBenchRun(QCQualitativeOutcome.PASS, LocalDateTime.now());
        assertEquals(BatchQcStatus.PASS, batchWorkplanService.getQcStatus(second, ACTOR).status());
    }

    @Test
    public void anExpiredControlLotBlocksTheRelease() {
        controlLotService.deactivateControlLot(benchLot.getId());
        assertEquals(BatchQcStatus.LOT_EXPIRED, batchWorkplanService.getQcStatus(batchId, ACTOR).status());
        assertRefused(BatchReleaseRefusedException.Reason.BLOCKED, true, true);
    }

    private void assertRefused(BatchReleaseRefusedException.Reason reason, boolean override, boolean mayOverride) {
        try {
            batchWorkplanService.generate(batchId, override, override ? "Control repeat booked" : null, mayOverride,
                    ACTOR);
            fail("Expected the release to be refused with " + reason);
        } catch (BatchReleaseRefusedException refused) {
            assertEquals(reason, refused.getReason());
        }
    }

    private String batchStatus() {
        return jdbcTemplate.queryForObject("SELECT status FROM clinlims.batch_workplan WHERE id = ?", String.class,
                batchId);
    }

    /**
     * A moment {@code minutes} ago that is still today. A daily lot's run covers
     * only releases on the day it ran, so in the first minutes after midnight a
     * plain {@code now().minusMinutes(5)} is yesterday's run and the batch reads
     * OVERDUE.
     */
    private static LocalDateTime earlierToday(long minutes) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime startOfToday = now.toLocalDate().atStartOfDay();
        LocalDateTime earlier = now.minusMinutes(minutes);
        return earlier.isBefore(startOfToday) ? startOfToday : earlier;
    }

    private QCResult recordBenchRun(QCQualitativeOutcome outcome, LocalDateTime at) {
        BenchQCCaptureForm capture = new BenchQCCaptureForm(QCSource.MANUAL, testId, testSectionId, benchLot.getId(),
                null, new BigDecimal("100"), null, outcome, null, null, at, "OGC-427 integration run");
        return qcResultService.createBenchQCResult(capture, Integer.parseInt(ACTOR));
    }

    private QCRuleViolation violation(QCResult run, String ruleCode, String severity) {
        QCRuleViolation violation = new QCRuleViolation();
        violation.setId(UUID.randomUUID().toString());
        violation.setTriggeringResultId(run.getId());
        violation.setRuleCode(ruleCode);
        violation.setSeverity(severity);
        violation.setTestId(testId);
        violation.setViolationDateTime(new Timestamp(System.currentTimeMillis()));
        violation.setSystemUserId(Integer.valueOf(ACTOR));
        violation.setSysUserId(ACTOR);
        violationDAO.insert(violation);
        return violation;
    }

    private void setResolution(QCRuleViolation violation, String resolutionStatus) {
        jdbcTemplate.update("UPDATE clinlims.qc_rule_violation SET resolution_status = ? WHERE id = ?",
                resolutionStatus, violation.getId());
    }

    private Long createDraftBatch(String analysisId) {
        BatchWorkplan batch = new BatchWorkplan();
        batch.setName("OGC-427 integration");
        batch.setStatus(BatchWorkplanStatus.DRAFT);
        batch.setCreatedAt(new Timestamp(System.currentTimeMillis()));
        batch.setCreatedByUserId(Integer.valueOf(ACTOR));
        batch.setUpdatedByUserId(Integer.valueOf(ACTOR));
        batch.setSysUserId(ACTOR);
        batch.setReagentId(reagentId);
        batch.setReagentLotId(reagentLotId);
        BatchWorkplanItem item = new BatchWorkplanItem();
        item.setAnalysisId(analysisId);
        item.setSortOrder(1);
        batch.addItem(item);
        return batchWorkplanDAO.insert(batch);
    }

    private String createAnalysis() {
        String statusId = jdbcTemplate.queryForObject("SELECT id FROM clinlims.status_of_sample ORDER BY id LIMIT 1",
                String.class);
        java.sql.Date today = new java.sql.Date(System.currentTimeMillis());

        Sample sample = new Sample();
        sample.setAccessionNumber("OGC427" + UUID.randomUUID().toString().substring(0, 6));
        sample.setDomain("H");
        sample.setEnteredDate(today);
        sample.setReceivedDate(today);
        sample.setSysUserId(ACTOR);
        String sampleId = sampleService.insert(sample);

        SampleItem sampleItem = new SampleItem();
        sampleItem.setSample(sampleService.get(sampleId));
        sampleItem.setSortOrder("1");
        sampleItem.setStatusId(statusId);
        sampleItem.setSysUserId(ACTOR);
        String sampleItemId = sampleItemService.insert(sampleItem);

        Analysis analysis = new Analysis();
        analysis.setSampleItem(sampleItemService.get(sampleItemId));
        analysis.setTest(testService.get(testId));
        analysis.setStatusId(statusId);
        analysis.setAnalysisType("MANUAL");
        analysis.setRevision("1");
        analysis.setIsReportable("Y");
        analysis.setStartedDate(today);
        analysis.setSysUserId(ACTOR);
        return analysisService.insert(analysis);
    }
}
