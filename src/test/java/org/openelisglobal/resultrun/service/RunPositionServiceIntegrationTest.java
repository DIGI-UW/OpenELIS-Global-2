package org.openelisglobal.resultrun.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.qc.form.BenchQCCaptureForm;
import org.openelisglobal.qc.valueholder.QCQualitativeOutcome;
import org.openelisglobal.qc.valueholder.QCSource;
import org.openelisglobal.resultrun.dao.ResultRunEventDAO;
import org.openelisglobal.resultrun.form.ResultRunRow;
import org.openelisglobal.resultrun.form.RunAliquotForm;
import org.openelisglobal.resultrun.form.RunPositionForm;
import org.openelisglobal.resultrun.form.RunPositionLine;
import org.openelisglobal.resultrun.form.RunQcItemForm;
import org.openelisglobal.resultrun.form.RunViewer;
import org.openelisglobal.resultrun.valueholder.ResultRun;
import org.openelisglobal.resultrun.valueholder.ResultRunEvent;
import org.openelisglobal.resultrun.valueholder.ResultRunQcItem;
import org.openelisglobal.resultrun.valueholder.RunQcItemKind;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1200 slice 11 (FR-I1, FR-I2, FR-I4, FR-I7): a workplan run lays out its
 * batch by each test's placement rules, keeps that layout once it is worked,
 * lets the technician move, add and remove QC positions, and fills a planned
 * position when its blank, duplicate or control is recorded. A planned
 * duplicate gets its aliquot, numbered from its sample's tube, so the bench can
 * tube and label it (FR-I3).
 */
@Transactional
public class RunPositionServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UNIT = "97890";
    private static final String RULED = "97891";
    private static final String PLAIN = "97892";
    private static final String ELSEWHERE = "97893";

    @Autowired
    private RunPositionService runPositionService;
    @Autowired
    private ResultRunService resultRunService;
    @Autowired
    private RunQcService runQcService;
    @Autowired
    private ResultRunEventDAO resultRunEventDAO;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private TestService testService;
    @Autowired
    private javax.sql.DataSource dataSource;
    @PersistenceContext
    private EntityManager entityManager;

    private JdbcTemplate jdbc;
    private Long batchId;
    private String ruled1;
    private String ruled2;
    private String ruled3;
    private String plain1;
    private String plain2;

    /**
     * The orders are created in an order unlike the batch's, so neither the
     * accession order nor the batch order can pass for the planned one: batch order
     * is R1, P1, R2, R3, P2; planned order is R1, R2, R3, P1, P2.
     */
    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?::numeric, ?, NOW())",
                UNIT, "Placement unit");
        jdbc.update("INSERT INTO clinlims.test_section (id, name, description, name_localization_id, is_active,"
                + " domain, lastupdated) VALUES (?::numeric, 'Placement unit', 'Placement unit', ?::numeric, 'Y',"
                + " 'CLINICAL', NOW())", UNIT, UNIT);
        for (String test : List.of(RULED, PLAIN, ELSEWHERE)) {
            jdbc.update(
                    "INSERT INTO clinlims.test (id, name, description, is_active, guid, domain, orderable,"
                            + " test_section_id, lastupdated) VALUES (?::numeric, ?, ?, 'Y', ?, 'CLINICAL', true,"
                            + " ?::numeric, NOW())",
                    test, "Placement " + test, "Placement " + test, UUID.randomUUID().toString(), UNIT);
        }
        rules(1, "NORMAL", "NORMAL", 2);
        plain2 = analysisOf(PLAIN);
        ruled3 = analysisOf(RULED);
        plain1 = analysisOf(PLAIN);
        ruled2 = analysisOf(RULED);
        ruled1 = analysisOf(RULED);
        batchId = jdbc.queryForObject("SELECT nextval('clinlims.batch_workplan_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.batch_workplan (id, name, status, test_section_id) VALUES (?, ?, 'ACTIVE',"
                + " ?::numeric)", batchId, "Placement batch", UNIT);
        int order = 1;
        for (String analysis : List.of(ruled1, plain1, ruled2, ruled3, plain2)) {
            inBatch(analysis, order++);
        }
    }

    private void rules(int blanksAtStart, String controlsAtStart, String controlsAtEnd, Integer duplicateEvery) {
        jdbc.update("DELETE FROM clinlims.test_qc_policy WHERE test_id = ?::numeric", RULED);
        jdbc.update("INSERT INTO clinlims.test_qc_policy (test_id, control_required, control_when_missing,"
                + " blank_required, place_blanks_start, place_controls_start, place_controls_end,"
                + " place_duplicate_every, last_updated) VALUES (?::numeric, true, 'WARN', true, ?, ?, ?, ?, NOW())",
                RULED, blanksAtStart, controlsAtStart, controlsAtEnd, duplicateEvery);
        entityManager.flush();
        entityManager.clear();
    }

    private String analysisOf(String testId) {
        SampleItem item = fixtures.createSampleWithSampleItem("RPS");
        Analysis analysis = fixtures.createAnalysis(item, testService.get(testId));
        entityManager.flush();
        return analysis.getId();
    }

    private void inBatch(String analysisId, int sortOrder) {
        jdbc.update(
                "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                        + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), ?)",
                batchId, analysisId, sortOrder);
    }

    private ResultRun open() {
        ResultRun run = resultRunService.openWorkplanRun(batchId, UNIT, null, null, null, "1");
        entityManager.flush();
        return run;
    }

    /** Each position as KIND[:analysis][:level][:parent], in order. */
    private List<String> layout(Long runId) {
        List<String> layout = new ArrayList<>();
        List<RunPositionLine> lines = runPositionService.positionsOf(runId);
        for (int i = 0; i < lines.size(); i++) {
            RunPositionLine line = lines.get(i);
            assertEquals("positions are numbered from 1 without gaps", i + 1, line.position());
            StringBuilder each = new StringBuilder(line.kind());
            if (line.analysisId() != null) {
                each.append(':').append(name(line.analysisId()));
            }
            if (line.controlLevel() != null) {
                each.append(':').append(line.controlLevel());
            }
            if (line.parentAnalysisId() != null) {
                each.append(":of ").append(name(line.parentAnalysisId()));
            }
            layout.add(each.toString());
        }
        return layout;
    }

    private String name(String analysisId) {
        if (analysisId.equals(ruled1)) {
            return "R1";
        }
        if (analysisId.equals(ruled2)) {
            return "R2";
        }
        if (analysisId.equals(ruled3)) {
            return "R3";
        }
        if (analysisId.equals(plain1)) {
            return "P1";
        }
        if (analysisId.equals(plain2)) {
            return "P2";
        }
        return analysisId;
    }

    private List<String> rowOrder(Long runId) {
        List<String> order = new ArrayList<>();
        for (ResultRunRow row : resultRunService
                .getRows(runId, new RunViewer(Set.of(RULED, PLAIN), Set.of(UNIT)), 0, 50).orElseThrow().rows()) {
            order.add(name(row.id().substring(1)));
        }
        return order;
    }

    private RunPositionLine line(Long runId, String kind, int nth) {
        return runPositionService.positionsOf(runId).stream().filter(line -> line.kind().equals(kind)).skip(nth)
                .findFirst().orElseThrow();
    }

    private List<String> events(Long runId) {
        return resultRunEventDAO.getEvents(runId).stream().map(e -> e.getEvent() + " " + e.getDetail()).toList();
    }

    @Test
    public void aBatchIsLaidOutByEachTestsRulesAndItsRowsFollowThePositions() {
        ResultRun run = open();

        assertEquals(List.of("BLANK", "CONTROL:NORMAL", "SAMPLE:R1", "SAMPLE:R2", "DUPLICATE:of R2", "SAMPLE:R3",
                "CONTROL:NORMAL", "SAMPLE:P1", "SAMPLE:P2"), layout(run.getId()));
        assertEquals(List.of("R1", "R2", "R3", "P1", "P2"), rowOrder(run.getId()));
        RunPositionLine blank = line(run.getId(), "BLANK", 0);
        assertTrue("the ruled test requires a blank", blank.required());
        assertFalse(blank.filled());
    }

    @Test
    public void aBatchWhoseTestsHaveNoRulesIsNotPlannedAndKeepsTheBatchOrder() {
        jdbc.update("DELETE FROM clinlims.test_qc_policy WHERE test_id = ?::numeric", RULED);

        ResultRun run = open();

        assertTrue(runPositionService.positionsOf(run.getId()).isEmpty());
        assertEquals(List.of("R1", "P1", "R2", "R3", "P2"), rowOrder(run.getId()));
    }

    @Test
    public void anUnworkedRunIsPlannedAgainButAWorkedOneIsOnlyReconciled() {
        ResultRun run = open();
        rules(0, null, "NORMAL", null);
        open();
        assertEquals("rules changed before any work: the run is laid out again",
                List.of("SAMPLE:R1", "SAMPLE:R2", "SAMPLE:R3", "CONTROL:NORMAL", "SAMPLE:P1", "SAMPLE:P2"),
                layout(run.getId()));

        RunPositionLine control = line(run.getId(), "CONTROL", 0);
        runPositionService.move(run.getId(), control.id(), 1, "1");
        entityManager.flush();
        rules(2, "LOW", "HIGH", 1);
        jdbc.update("DELETE FROM clinlims.batch_workplan_item WHERE analysis_id = CAST(? AS numeric)", ruled2);
        String added = analysisOf(RULED);
        inBatch(added, 9);
        open();

        List<String> layout = layout(run.getId());
        assertEquals("a worked run keeps its layout: the sample that left goes, the new one is placed last",
                List.of("CONTROL:NORMAL", "SAMPLE:R1", "SAMPLE:R3", "SAMPLE:P1", "SAMPLE:P2", "SAMPLE:" + added),
                layout);
    }

    @Test
    public void positionsAreMovedAddedAndRemovedAndEachChangeIsLogged() {
        Long runId = open().getId();
        RunPositionLine endControl = line(runId, "CONTROL", 1);

        runPositionService.move(runId, endControl.id(), 3, "1");
        runPositionService.add(runId, new RunPositionForm("CONTROL", RULED, "HIGH", null, 1), "1");
        runPositionService.add(runId, new RunPositionForm("DUPLICATE", RULED, null, ruled1, 6), "1");
        runPositionService.remove(runId, line(runId, "BLANK", 0).id(), "1");
        entityManager.flush();

        assertEquals(List.of("CONTROL:HIGH", "CONTROL:NORMAL", "CONTROL:NORMAL", "SAMPLE:R1", "DUPLICATE:of R1",
                "SAMPLE:R2", "DUPLICATE:of R2", "SAMPLE:R3", "SAMPLE:P1", "SAMPLE:P2"), layout(runId));
        assertEquals(
                List.of(ResultRunEvent.POSITION_MOVED + " CONTROL NORMAL 7 to 3",
                        ResultRunEvent.POSITION_ADDED + " CONTROL HIGH at 1",
                        ResultRunEvent.POSITION_ADDED + " DUPLICATE of " + ruled1 + " at 6",
                        ResultRunEvent.POSITION_REMOVED + " BLANK from 2"),
                events(runId).stream().filter(e -> e.startsWith("position")).toList());
    }

    @Test
    public void positionChangesThatCannotHoldAreRefusedInWords() {
        Long runId = open().getId();
        RunPositionLine sample = line(runId, "SAMPLE", 0);

        assertRefused("run.refusal.positionTest",
                () -> runPositionService.add(runId, new RunPositionForm("BLANK", ELSEWHERE, null, null, null), "1"));
        assertRefused("run.refusal.positionKind",
                () -> runPositionService.add(runId, new RunPositionForm("SAMPLE", RULED, null, null, null), "1"));
        assertRefused("run.refusal.positionLevel",
                () -> runPositionService.add(runId, new RunPositionForm("CONTROL", RULED, "L3", null, null), "1"));
        assertRefused("run.refusal.positionParent",
                () -> runPositionService.add(runId, new RunPositionForm("DUPLICATE", RULED, null, plain1, null), "1"));
        assertRefused("run.refusal.positionSample", () -> runPositionService.remove(runId, sample.id(), "1"));
        assertRefused("run.refusal.positionNotFound", () -> runPositionService.move(runId, -1L, 1, "1"));
        jdbc.update("UPDATE clinlims.result_run SET state = 'COMPLETE' WHERE id = ?", runId);
        entityManager.clear();
        assertRefused("run.refusal.positionClosed",
                () -> runPositionService.move(runId, line(runId, "BLANK", 0).id(), 3, "1"));
        assertEquals(9, runPositionService.positionsOf(runId).size());
    }

    private static void assertRefused(String key, org.junit.function.ThrowingRunnable change) {
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class, change);
        assertEquals(MessageUtil.getMessage(key), refusal.getMessage());
        assertFalse("the refusal is a sentence, not the key", refusal.getMessage().equals(key));
    }

    @Test
    public void recordedQcFillsThePositionPlannedForIt() {
        Long runId = open().getId();

        ResultRunQcItem blank = runQcService.recordQcItem(runId,
                new RunQcItemForm(RULED, RunQcItemKind.BLANK, "0.01", null, null), "1");
        runQcService.recordQcItem(runId, new RunQcItemForm(RULED, RunQcItemKind.DUPLICATE, "5", null, ruled1), "1");
        entityManager.flush();
        assertEquals("the recorded blank fills the planned one", blank.getId(), blankItemOf(runId));
        assertTrue(line(runId, "BLANK", 0).filled());
        assertFalse("a duplicate of another sample does not take R2's planned duplicate",
                line(runId, "DUPLICATE", 0).filled());

        runQcService.recordQcItem(runId, new RunQcItemForm(RULED, RunQcItemKind.DUPLICATE, "5", null, ruled2), "1");
        runQcService.recordControl(runId, new BenchQCCaptureForm(QCSource.RDT, RULED, UNIT, null, "Kit A", null, null,
                QCQualitativeOutcome.VALID, null, null, null, null), 1);
        entityManager.flush();
        assertTrue(line(runId, "DUPLICATE", 0).filled());
        assertFalse("a control whose level is unknown fills nothing", line(runId, "CONTROL", 0).filled());

        runQcService.recordControl(runId, new BenchQCCaptureForm(QCSource.RDT, RULED, UNIT, null, "normal", null, null,
                QCQualitativeOutcome.VALID, null, null, null, null), 1);
        entityManager.flush();
        assertTrue("the first open control of that level is filled", line(runId, "CONTROL", 0).filled());
        assertFalse(line(runId, "CONTROL", 1).filled());
        assertEquals("PASS", line(runId, "CONTROL", 0).outcome());

        assertRefused("run.refusal.positionFilled",
                () -> runPositionService.remove(runId, line(runId, "BLANK", 0).id(), "1"));
    }

    private Long blankItemOf(Long runId) {
        return jdbc.queryForObject(
                "SELECT qc_item_id FROM clinlims.result_run_position WHERE run_id = ? AND" + " kind = 'BLANK'",
                Long.class, runId);
    }

    @Test
    public void aTechnicianPickedDuplicateIsFilledByTheFirstDuplicateRecorded() {
        jdbc.update("UPDATE clinlims.test_qc_policy SET place_duplicate_pick = 'TECHNICIAN' WHERE test_id ="
                + " ?::numeric", RULED);
        Long runId = open().getId();
        assertNull("the technician picks which sample", line(runId, "DUPLICATE", 0).parentAnalysisId());

        runQcService.recordQcItem(runId, new RunQcItemForm(RULED, RunQcItemKind.DUPLICATE, "5", null, ruled3), "1");
        entityManager.flush();

        RunPositionLine duplicate = line(runId, "DUPLICATE", 0);
        assertTrue(duplicate.filled());
        assertEquals(ruled3, duplicate.parentAnalysisId());
    }

    /**
     * Gives the analysis's tube the number order entry gives it, {@code {labNo}-1},
     * and the volume given (none when null); answers the lab number.
     */
    private String tube(String analysisId, String volume) {
        String accession = jdbc.queryForObject("SELECT s.accession_number FROM clinlims.analysis a JOIN"
                + " clinlims.sample_item si ON si.id = a.sampitem_id JOIN clinlims.sample s ON s.id = si.samp_id"
                + " WHERE a.id = CAST(? AS numeric)", String.class, analysisId);
        jdbc.update("UPDATE clinlims.sample_item SET external_id = ?, quantity = CAST(? AS numeric),"
                + " remaining_quantity = CAST(? AS numeric) WHERE id = (SELECT sampitem_id FROM clinlims.analysis"
                + " WHERE id = CAST(? AS numeric))", accession + "-1", volume, volume, analysisId);
        entityManager.flush();
        entityManager.clear();
        return accession;
    }

    private java.util.Map<String, Object> aliquotRow(String externalId) {
        return jdbc.queryForMap("SELECT c.parent_sample_item_id, c.quantity, c.remaining_quantity,"
                + " p.remaining_quantity AS parent_left, (SELECT count(*) FROM clinlims.analysis a WHERE a.sampitem_id"
                + " = c.id) AS tests FROM clinlims.sample_item c JOIN clinlims.sample_item p ON"
                + " p.id = c.parent_sample_item_id WHERE c.external_id = ?", externalId);
    }

    @Test
    public void aPlannedDuplicateGetsItsAliquotNumberedFromItsSampleAndKeepsTheRunAsWorked() {
        Long runId = open().getId();
        String accession = tube(ruled2, null);
        RunPositionLine duplicate = line(runId, "DUPLICATE", 0);
        assertEquals(ruled2, duplicate.parentAnalysisId());
        assertNull(duplicate.aliquotNumber());

        runPositionService.makeAliquot(runId, duplicate.id(), new RunAliquotForm(null, null), "1");
        entityManager.flush();

        RunPositionLine made = line(runId, "DUPLICATE", 0);
        assertEquals(accession + "-1.1", made.aliquotNumber());
        assertEquals("the label is addressed as the aliquot of the first tube", accession + ".1.1",
                made.aliquotLabel());
        assertFalse("making the tube records no value", made.filled());
        java.util.Map<String, Object> row = aliquotRow(accession + "-1.1");
        assertEquals(jdbc.queryForObject("SELECT sampitem_id FROM clinlims.analysis WHERE id = CAST(? AS numeric)",
                BigDecimal.class, ruled2), row.get("parent_sample_item_id"));
        assertNull("a tube with no volume recorded gives none", row.get("quantity"));
        assertNull("and keeps none", row.get("parent_left"));
        assertEquals("the aliquot carries no test, so it never reaches a report", 0L,
                ((Number) row.get("tests")).longValue());
        assertEquals(List.of(ResultRunEvent.ALIQUOT_MADE + " DUPLICATE of " + ruled2 + ": " + accession + "-1.1"),
                events(runId).stream().filter(e -> e.startsWith(ResultRunEvent.ALIQUOT_MADE)).toList());

        assertRefused("run.refusal.aliquotMade",
                () -> runPositionService.makeAliquot(runId, made.id(), new RunAliquotForm(null, null), "1"));
        assertRefused("run.refusal.positionAliquoted", () -> runPositionService.remove(runId, made.id(), "1"));

        rules(0, null, "NORMAL", null);
        open();
        assertEquals("a run with a tube made is worked: its places stay", accession + "-1.1",
                line(runId, "DUPLICATE", 0).aliquotNumber());
    }

    /**
     * Resamples, vector pool members, TB and project entry save their items with no
     * external ID: the aliquot is then numbered from the order and the tube's sort
     * order, so it never reads "null.1" or prints the tube's own label.
     */
    @Test
    public void aDuplicateOfATubeWithNoExternalIdIsNumberedFromItsOrderAndSortOrder() {
        Long runId = open().getId();
        String accession = tube(ruled2, null);
        jdbc.update("UPDATE clinlims.sample_item SET external_id = NULL WHERE id = (SELECT sampitem_id FROM"
                + " clinlims.analysis WHERE id = CAST(? AS numeric))", ruled2);
        Integer sortOrder = jdbc.queryForObject(
                "SELECT CAST(si.sort_order AS integer) FROM clinlims.sample_item si"
                        + " JOIN clinlims.analysis a ON a.sampitem_id = si.id WHERE a.id = CAST(? AS numeric)",
                Integer.class, ruled2);
        entityManager.flush();
        entityManager.clear();

        runPositionService.makeAliquot(runId, line(runId, "DUPLICATE", 0).id(), new RunAliquotForm(null, null), "1");
        entityManager.flush();

        RunPositionLine made = line(runId, "DUPLICATE", 0);
        assertEquals(accession + "-" + sortOrder + ".1", made.aliquotNumber());
        assertEquals(accession + "." + sortOrder + ".1", made.aliquotLabel());
    }

    @Test
    public void aDuplicateLeftForTheTechnicianTakesTheChosenSampleAndAVolumeOnlyWhenGiven() {
        jdbc.update("UPDATE clinlims.test_qc_policy SET place_duplicate_pick = 'TECHNICIAN' WHERE test_id ="
                + " ?::numeric", RULED);
        Long runId = open().getId();
        String accession = tube(ruled3, "2");
        Long duplicate = line(runId, "DUPLICATE", 0).id();

        assertRefused("run.refusal.aliquotParent",
                () -> runPositionService.makeAliquot(runId, duplicate, new RunAliquotForm(null, null), "1"));
        assertRefused("run.refusal.aliquotParent",
                () -> runPositionService.makeAliquot(runId, duplicate, new RunAliquotForm(plain1, null), "1"));
        assertRefused("run.refusal.aliquotVolume",
                () -> runPositionService.makeAliquot(runId, duplicate, new RunAliquotForm(ruled3, "a lot"), "1"));
        assertRefused("run.refusal.aliquotVolume",
                () -> runPositionService.makeAliquot(runId, duplicate, new RunAliquotForm(ruled3, "0"), "1"));
        IllegalArgumentException tooMuch = assertThrows(IllegalArgumentException.class,
                () -> runPositionService.makeAliquot(runId, duplicate, new RunAliquotForm(ruled3, "5"), "1"));
        assertEquals(MessageUtil.getMessage("run.refusal.aliquotTooMuch", new String[] { "2" }), tooMuch.getMessage());
        assertNull("nothing was made by a refusal", line(runId, "DUPLICATE", 0).aliquotNumber());

        runPositionService.makeAliquot(runId, duplicate, new RunAliquotForm(ruled3, "0.5"), "1");
        entityManager.flush();

        RunPositionLine made = line(runId, "DUPLICATE", 0);
        assertEquals("the chosen sample becomes the duplicate's", ruled3, made.parentAnalysisId());
        assertEquals(accession + "-1.1", made.aliquotNumber());
        java.util.Map<String, Object> row = aliquotRow(accession + "-1.1");
        assertEquals(0, new BigDecimal("0.5").compareTo((BigDecimal) row.get("remaining_quantity")));
        assertEquals("the volume given is taken from the tube", 0,
                new BigDecimal("1.5").compareTo((BigDecimal) row.get("parent_left")));

        runQcService.recordQcItem(runId, new RunQcItemForm(RULED, RunQcItemKind.DUPLICATE, "5", null, ruled3), "1");
        entityManager.flush();
        RunPositionLine recorded = line(runId, "DUPLICATE", 0);
        assertTrue("the duplicate recorded for that sample fills the tubed place", recorded.filled());
        assertEquals(accession + "-1.1", recorded.aliquotNumber());
    }

    @Test
    public void onlyAnOpenRunsDuplicateTakesAnAliquotAndAVolumeNeedsOneRecorded() {
        Long runId = open().getId();
        tube(ruled1, null);
        runPositionService.add(runId, new RunPositionForm("DUPLICATE", RULED, null, ruled1, null), "1");
        entityManager.flush();
        Long ofR1 = line(runId, "DUPLICATE", 1).id();

        assertRefused("run.refusal.aliquotNoVolume",
                () -> runPositionService.makeAliquot(runId, ofR1, new RunAliquotForm(null, "1"), "1"));
        assertRefused("run.refusal.aliquotKind", () -> runPositionService.makeAliquot(runId,
                line(runId, "BLANK", 0).id(), new RunAliquotForm(null, null), "1"));
        jdbc.update("UPDATE clinlims.result_run SET state = 'COMPLETE' WHERE id = ?", runId);
        entityManager.clear();
        assertRefused("run.refusal.positionClosed",
                () -> runPositionService.makeAliquot(runId, ofR1, new RunAliquotForm(null, null), "1"));
        assertEquals(0L, (long) jdbc.queryForObject("SELECT count(*) FROM clinlims.result_run_position WHERE run_id"
                + " = ? AND aliquot_sample_item_id IS NOT NULL", Long.class, runId));
    }
}
