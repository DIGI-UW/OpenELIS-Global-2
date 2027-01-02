package org.openelisglobal.resultrun.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.batchworkplan.dao.BatchWorkplanDAO;
import org.openelisglobal.batchworkplan.form.BatchWorkplanRequest;
import org.openelisglobal.batchworkplan.service.BatchWorkplanService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.resultrun.dao.ResultRunDAO;
import org.openelisglobal.resultrun.dao.ResultRunEventDAO;
import org.openelisglobal.resultrun.form.QcLayoutForm;
import org.openelisglobal.resultrun.form.RunPositionLine;
import org.openelisglobal.resultrun.valueholder.ResultRun;
import org.openelisglobal.resultrun.valueholder.ResultRunEvent;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1200 FR-I6: the run of a batch created with a QC layout is laid out by
 * the layout, not by its test's placement rules, and the batch keeps to the
 * layout's sample places.
 */
@Transactional
public class RunLayoutIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UNIT = "97970";
    private static final String TEST = "97971";
    private static final String OTHER_TEST = "97972";

    @Autowired
    private QcLayoutService qcLayoutService;
    @Autowired
    private RunPositionService runPositionService;
    @Autowired
    private ResultRunService resultRunService;
    @Autowired
    private BatchWorkplanService batchWorkplanService;
    @Autowired
    private BatchWorkplanDAO batchWorkplanDAO;
    @Autowired
    private ResultRunEventDAO resultRunEventDAO;
    @Autowired
    private ResultRunDAO resultRunDAO;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private TestService testService;
    @Autowired
    private javax.sql.DataSource dataSource;
    @PersistenceContext
    private EntityManager entityManager;

    private JdbcTemplate jdbc;
    private Long layoutId;
    private Long batchId;
    private final List<String> samples = new ArrayList<>();

    /**
     * The test's placement rules (two blanks first, a duplicate every sample) would
     * lay the batch out unlike the layout, so a run that follows the layout can
     * only have been laid out by it.
     */
    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?::numeric, ?, NOW())",
                UNIT, "Run layout unit");
        jdbc.update("INSERT INTO clinlims.test_section (id, name, description, name_localization_id, is_active,"
                + " domain, lastupdated) VALUES (?::numeric, 'Run layout unit', 'Run layout unit', ?::numeric, 'Y',"
                + " 'CLINICAL', NOW())", UNIT, UNIT);
        for (String test : List.of(TEST, OTHER_TEST)) {
            jdbc.update(
                    "INSERT INTO clinlims.test (id, name, description, is_active, guid, domain, orderable,"
                            + " test_section_id, lastupdated) VALUES (?::numeric, ?, ?, 'Y', ?, 'CLINICAL', true,"
                            + " ?::numeric, NOW())",
                    test, "Run layout " + test, "Run layout " + test, UUID.randomUUID().toString(), UNIT);
        }
        jdbc.update("INSERT INTO clinlims.test_qc_policy (test_id, control_required, control_when_missing,"
                + " blank_required, place_blanks_start, place_duplicate_every, last_updated) VALUES (?::numeric,"
                + " true, 'WARN', true, 2, 1, NOW())", TEST);
        layoutId = qcLayoutService.save(new QcLayoutForm(null, "Run of 7", UNIT, null, 7, null, List.of(
                new QcLayoutForm.Slot(1, "BLANK", null, null), new QcLayoutForm.Slot(2, "CONTROL", "NORMAL", null),
                new QcLayoutForm.Slot(4, "DUPLICATE", null, null), new QcLayoutForm.Slot(7, "CONTROL", "HIGH", null)),
                List.of(new QcLayoutForm.LayoutTest(TEST, null, true)), null), "1").id();
        for (int i = 0; i < 3; i++) {
            samples.add(analysisOf(TEST));
        }
        batchId = jdbc.queryForObject("SELECT nextval('clinlims.batch_workplan_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.batch_workplan (id, name, status, test_section_id, created_by_user_id,"
                        + " qc_layout_id) VALUES (?, 'Layout batch', 'ACTIVE', ?::numeric, 1, ?)",
                batchId, UNIT, layoutId);
        int order = 1;
        for (String analysis : samples) {
            jdbc.update(
                    "INSERT INTO clinlims.batch_workplan_item (id, batch_workplan_id, analysis_id, sort_order)"
                            + " VALUES (nextval('clinlims.batch_workplan_item_seq'), ?, CAST(? AS numeric), ?)",
                    batchId, analysis, order++);
        }
        entityManager.flush();
        entityManager.clear();
    }

    private String analysisOf(String testId) {
        SampleItem item = fixtures.createSampleWithSampleItem("RLI");
        Analysis analysis = fixtures.createAnalysis(item, testService.get(testId));
        entityManager.flush();
        return analysis.getId();
    }

    private ResultRun open() {
        ResultRun run = resultRunService.openWorkplanRun(batchId, UNIT, null, null, null, "1");
        entityManager.flush();
        return run;
    }

    private List<String> layout(Long runId) {
        List<String> layout = new ArrayList<>();
        for (RunPositionLine line : runPositionService.positionsOf(runId)) {
            StringBuilder each = new StringBuilder(line.kind());
            if (line.analysisId() != null) {
                each.append(":S").append(samples.indexOf(line.analysisId()) + 1);
            }
            if (line.controlLevel() != null) {
                each.append(':').append(line.controlLevel());
            }
            if (line.parentAnalysisId() != null) {
                each.append(":of S").append(samples.indexOf(line.parentAnalysisId()) + 1);
            }
            layout.add(each.toString());
        }
        return layout;
    }

    private List<String> layoutEvents(Long runId) {
        return resultRunEventDAO.getEvents(runId).stream()
                .filter(event -> ResultRunEvent.LAYOUT_APPLIED.equals(event.getEvent())).map(event -> event.getDetail())
                .toList();
    }

    @Test
    public void theBatchKeepsItsLayout() {
        assertEquals(layoutId, batchWorkplanDAO.get(batchId).orElseThrow().getQcLayoutId());
    }

    @Test
    public void theRunOfABatchWithALayoutIsLaidOutByTheLayoutAndSaysSoOnce() {
        ResultRun run = open();

        assertEquals(List.of("BLANK", "CONTROL:NORMAL", "SAMPLE:S1", "DUPLICATE:of S2", "SAMPLE:S2", "SAMPLE:S3",
                "CONTROL:HIGH"), layout(run.getId()));
        assertEquals(List.of(TEST),
                runPositionService.positionsOf(run.getId()).stream().map(RunPositionLine::testId).distinct().toList());
        assertEquals(List.of("Run of 7: 7 positions"), layoutEvents(run.getId()));

        runPositionService.planWorkplanRun(resultRunDAO.get(run.getId()).orElseThrow(), "1");
        entityManager.flush();

        assertEquals(7, runPositionService.positionsOf(run.getId()).size());
        assertEquals("an unworked run laid out again says nothing new", 1, layoutEvents(run.getId()).size());
    }

    @Test
    public void aBatchWithoutALayoutStillFollowsItsTestsPlacementRules() {
        jdbc.update("UPDATE clinlims.batch_workplan SET qc_layout_id = NULL WHERE id = ?", batchId);
        entityManager.flush();
        entityManager.clear();

        ResultRun run = open();

        assertEquals(List.of("BLANK", "BLANK", "SAMPLE:S1", "DUPLICATE:of S1", "SAMPLE:S2", "DUPLICATE:of S2",
                "SAMPLE:S3", "DUPLICATE:of S3"), layout(run.getId()));
        assertEquals(List.of(), layoutEvents(run.getId()));
    }

    @Test
    public void aDraftBatchWithALayoutTakesNoMoreSamplesThanItsPlacesAndOneTest() {
        jdbc.update("UPDATE clinlims.batch_workplan SET status = 'DRAFT' WHERE id = ?", batchId);
        String fourth = analysisOf(TEST);
        String otherTest = analysisOf(OTHER_TEST);
        entityManager.flush();
        entityManager.clear();

        BatchWorkplanRequest tooMany = new BatchWorkplanRequest();
        tooMany.setAnalysisIds(List.of(samples.get(0), samples.get(1), samples.get(2), fourth));
        IllegalArgumentException full = assertThrows(IllegalArgumentException.class,
                () -> batchWorkplanService.updateBatch(batchId, tooMany, "1"));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.full", new Object[] { "Run of 7", 3 }),
                full.getMessage());

        BatchWorkplanRequest mixed = new BatchWorkplanRequest();
        mixed.setAnalysisIds(List.of(samples.get(0), otherTest));
        IllegalArgumentException oneTest = assertThrows(IllegalArgumentException.class,
                () -> batchWorkplanService.updateBatch(batchId, mixed, "1"));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.oneTest"), oneTest.getMessage());
        assertEquals(Integer.valueOf(3), items());
    }

    private Integer items() {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.batch_workplan_item WHERE batch_workplan_id = ?",
                Integer.class, batchId);
    }

    /**
     * After an administrator shrinks the layout to one sample place, the draft of
     * three can be cut down a test at a time but takes no new one, and it is not
     * released while it is still over the layout's places.
     */
    @Test
    public void aDraftOverAShrunkLayoutIsCutDownButNeitherGrowsNorIsReleased() {
        jdbc.update("UPDATE clinlims.batch_workplan SET status = 'DRAFT' WHERE id = ?", batchId);
        String fourth = analysisOf(TEST);
        qcLayoutService.save(new QcLayoutForm(layoutId, "Run of 7", UNIT, null, 4, true,
                List.of(new QcLayoutForm.Slot(1, "BLANK", null, null),
                        new QcLayoutForm.Slot(2, "CONTROL", "NORMAL", null),
                        new QcLayoutForm.Slot(4, "CONTROL", "HIGH", null)),
                List.of(new QcLayoutForm.LayoutTest(TEST, null, true)), null), "1");
        entityManager.flush();
        entityManager.clear();

        BatchWorkplanRequest smaller = new BatchWorkplanRequest();
        smaller.setAnalysisIds(List.of(samples.get(0), samples.get(1)));
        batchWorkplanService.updateBatch(batchId, smaller, "1");
        entityManager.flush();
        entityManager.clear();
        assertEquals(Integer.valueOf(2), items());

        BatchWorkplanRequest swapped = new BatchWorkplanRequest();
        swapped.setAnalysisIds(List.of(samples.get(0), fourth));
        IllegalArgumentException full = assertThrows(IllegalArgumentException.class,
                () -> batchWorkplanService.updateBatch(batchId, swapped, "1"));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.full", new Object[] { "Run of 7", 1 }),
                full.getMessage());

        IllegalArgumentException release = assertThrows(IllegalArgumentException.class,
                () -> batchWorkplanService.generate(batchId, false, null, false, "1"));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.overRelease", new Object[] { "Run of 7", 1 }),
                release.getMessage());
        assertEquals("DRAFT",
                jdbc.queryForObject("SELECT status FROM clinlims.batch_workplan WHERE id = ?", String.class, batchId));
    }

    /**
     * A draft laid out by a layout cannot be turned into a batch of a test the
     * layout does not serve, even through the API that sends the whole list.
     */
    @Test
    public void aDraftOfALayoutTakesNoTestTheLayoutDoesNotServe() {
        jdbc.update("UPDATE clinlims.batch_workplan SET status = 'DRAFT' WHERE id = ?", batchId);
        String otherTest = analysisOf(OTHER_TEST);
        entityManager.flush();
        entityManager.clear();

        BatchWorkplanRequest swapped = new BatchWorkplanRequest();
        swapped.setAnalysisIds(List.of(otherTest));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> batchWorkplanService.updateBatch(batchId, swapped, "1"));

        assertEquals(MessageUtil.getMessage("qc.layout.refusal.notForTest", new Object[] { "Run of 7" }),
                refused.getMessage());
        assertEquals(Integer.valueOf(3), items());
    }

    /**
     * A batch of three on a layout whose only normal control sits after the third
     * sample place still runs that control.
     */
    @Test
    public void aShortBatchStillRunsTheLayoutsOnlyControlOfALevel() {
        qcLayoutService.save(new QcLayoutForm(layoutId, "Run of 7", UNIT, null, 6, true,
                List.of(new QcLayoutForm.Slot(1, "BLANK", null, null),
                        new QcLayoutForm.Slot(5, "CONTROL", "NORMAL", null)),
                List.of(new QcLayoutForm.LayoutTest(TEST, null, true)), null), "1");
        entityManager.flush();
        entityManager.clear();

        ResultRun run = open();

        assertEquals(List.of("BLANK", "SAMPLE:S1", "SAMPLE:S2", "SAMPLE:S3", "CONTROL:NORMAL"), layout(run.getId()));
    }

    /**
     * A batch of three on a layout whose only duplicate repeats its sixth sample
     * place still runs a duplicate: of the last sample placed.
     */
    @Test
    public void aShortBatchWhoseOnlyDuplicateNamesAnEmptyPlaceDuplicatesTheLastSample() {
        qcLayoutService.save(new QcLayoutForm(layoutId, "Run of 7", UNIT, null, 7, true,
                List.of(new QcLayoutForm.Slot(7, "DUPLICATE", null, 6)),
                List.of(new QcLayoutForm.LayoutTest(TEST, null, true)), null), "1");
        entityManager.flush();
        entityManager.clear();

        ResultRun run = open();

        assertEquals(List.of("SAMPLE:S1", "SAMPLE:S2", "SAMPLE:S3", "DUPLICATE:of S3"), layout(run.getId()));
    }
}
