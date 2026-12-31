package org.openelisglobal.resultrun.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.resultrun.form.QcLayoutForm;
import org.openelisglobal.resultrun.form.QcLayoutOption;
import org.openelisglobal.test.service.TestServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1200 FR-I5, FR-I6: named QC layouts saved against the real schema, the
 * refusals that keep a layout usable, one default per test, and what a batch of
 * a test is offered and holds.
 */
@Transactional
public class QcLayoutServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UNIT = "97960";
    private static final String OTHER_UNIT = "97961";
    private static final String GLUCOSE = "97962";
    private static final String UREA = "97963";
    private static final String ELSEWHERE = "97964";

    @Autowired
    private QcLayoutService qcLayoutService;
    @Autowired
    private javax.sql.DataSource dataSource;
    @PersistenceContext
    private EntityManager entityManager;

    private JdbcTemplate jdbc;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        unit(UNIT, "Layout unit");
        unit(OTHER_UNIT, "Other layout unit");
        test(GLUCOSE, "Layout glucose", UNIT);
        test(UREA, "Layout urea", UNIT);
        test(ELSEWHERE, "Layout elsewhere", OTHER_UNIT);
    }

    private void unit(String id, String name) {
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?::numeric, ?, NOW())",
                id, name);
        jdbc.update(
                "INSERT INTO clinlims.test_section (id, name, description, name_localization_id, is_active,"
                        + " domain, lastupdated) VALUES (?::numeric, ?, ?, ?::numeric, 'Y', 'CLINICAL', NOW())",
                id, name, name, id);
    }

    private void test(String id, String name, String unitId) {
        jdbc.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, domain, orderable,"
                + " test_section_id, lastupdated) VALUES (?::numeric, ?, ?, 'Y', ?, 'CLINICAL', true,"
                + " ?::numeric, NOW())", id, name, name, UUID.randomUUID().toString(), unitId);
    }

    private static QcLayoutForm.Slot blank(int slot) {
        return new QcLayoutForm.Slot(slot, "BLANK", null, null);
    }

    private static QcLayoutForm.Slot control(int slot, String level) {
        return new QcLayoutForm.Slot(slot, "CONTROL", level, null);
    }

    private static QcLayoutForm.Slot duplicate(int slot, Integer of) {
        return new QcLayoutForm.Slot(slot, "DUPLICATE", null, of);
    }

    private static QcLayoutForm.LayoutTest uses(String testId, boolean isDefault) {
        return new QcLayoutForm.LayoutTest(testId, null, isDefault);
    }

    private static QcLayoutForm form(Long id, String name, String unitId, int capacity, List<QcLayoutForm.Slot> slots,
            List<QcLayoutForm.LayoutTest> tests) {
        return new QcLayoutForm(id, name, unitId, null, capacity, null, slots, tests, null);
    }

    private QcLayoutForm plate() {
        return qcLayoutService.save(form(null, "Plate 8", UNIT, 8,
                List.of(control(8, "high"), blank(1), control(2, "LOW"), duplicate(4, 3)),
                List.of(uses(GLUCOSE, true), uses(UREA, false))), "1");
    }

    private QcLayoutForm reread(Long id) {
        entityManager.flush();
        entityManager.clear();
        return qcLayoutService.getAll().stream().filter(layout -> layout.id().equals(id)).findFirst().orElseThrow();
    }

    private void assertRefused(String expected, QcLayoutForm form) {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> qcLayoutService.save(form, "1"));
        assertEquals(expected, refused.getMessage());
    }

    private Integer count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    public void aLayoutIsSavedWithItsQcSlotsInOrderItsTestsAndItsSamplePlaces() {
        QcLayoutForm saved = plate();

        QcLayoutForm layout = reread(saved.id());
        assertEquals("Plate 8", layout.name());
        assertEquals(UNIT, layout.testSectionId());
        assertEquals("Layout unit", layout.testSectionName());
        assertEquals(Integer.valueOf(8), layout.capacity());
        assertTrue(layout.active());
        assertEquals(Integer.valueOf(4), layout.samplePlaces());
        assertEquals(List.of(blank(1), control(2, "LOW"), duplicate(4, 3), control(8, "HIGH")), layout.slots());
        assertEquals(List.of(GLUCOSE, UREA), layout.tests().stream().map(QcLayoutForm.LayoutTest::testId).toList());
        assertEquals(List.of(true, false), layout.tests().stream().map(QcLayoutForm.LayoutTest::isDefault).toList());
        assertEquals(Integer.valueOf(4),
                count("SELECT count(*) FROM clinlims.qc_layout_slot WHERE layout_id = ?", saved.id()));
    }

    @Test
    public void editingALayoutKeepsTheRowsOfUnchangedSlotsAndTests() {
        QcLayoutForm saved = plate();
        entityManager.flush();
        Long blankRow = jdbc.queryForObject("SELECT id FROM clinlims.qc_layout_slot WHERE layout_id = ? AND slot = 1",
                Long.class, saved.id());
        Long glucoseRow = jdbc.queryForObject(
                "SELECT id FROM clinlims.qc_layout_test WHERE layout_id = ? AND test_id = ?::numeric", Long.class,
                saved.id(), GLUCOSE);

        qcLayoutService.save(form(saved.id(), "Plate 10", UNIT, 10,
                List.of(blank(1), control(2, "NORMAL"), control(10, "HIGH")), List.of(uses(GLUCOSE, false))), "1");

        QcLayoutForm layout = reread(saved.id());
        assertEquals("Plate 10", layout.name());
        assertEquals(Integer.valueOf(7), layout.samplePlaces());
        assertEquals(List.of(blank(1), control(2, "NORMAL"), control(10, "HIGH")), layout.slots());
        assertEquals(List.of(uses(GLUCOSE, false).testId()),
                layout.tests().stream().map(QcLayoutForm.LayoutTest::testId).toList());
        assertFalse(layout.tests().get(0).isDefault());
        assertEquals(blankRow, jdbc.queryForObject(
                "SELECT id FROM clinlims.qc_layout_slot WHERE layout_id = ? AND slot = 1", Long.class, saved.id()));
        assertEquals(glucoseRow,
                jdbc.queryForObject(
                        "SELECT id FROM clinlims.qc_layout_test WHERE layout_id = ? AND test_id = ?::numeric",
                        Long.class, saved.id(), GLUCOSE));
    }

    @Test
    public void aLayoutThatCouldNotLayOutARunIsRefusedWithWhatToChange() {
        List<QcLayoutForm.LayoutTest> glucose = List.of(uses(GLUCOSE, false));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.name"), form(null, "  ", UNIT, 8, List.of(), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.labUnit"),
                form(null, "Run", null, 8, List.of(), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.capacity", new Object[] { 384 }),
                form(null, "Run", UNIT, 0, List.of(), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.capacity", new Object[] { 384 }),
                form(null, "Run", UNIT, 385, List.of(), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.slotOutside", new Object[] { 8 }),
                form(null, "Run", UNIT, 8, List.of(blank(9)), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.slotTwice", new Object[] { 2 }),
                form(null, "Run", UNIT, 8, List.of(blank(2), control(2, "LOW")), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.kind"),
                form(null, "Run", UNIT, 8, List.of(new QcLayoutForm.Slot(2, "SAMPLE", null, null)), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.level", new Object[] { 3 }),
                form(null, "Run", UNIT, 8, List.of(control(3, "MEDIUM")), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.level", new Object[] { 5 }),
                form(null, "Run", UNIT, 8, List.of(control(5, null)), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.labUnit"),
                form(null, "Run", "unit", 8, List.of(), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.noSample"),
                form(null, "Run", UNIT, 2, List.of(blank(1), control(2, "LOW")), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.duplicateOf", new Object[] { 4 }),
                form(null, "Run", UNIT, 8, List.of(blank(1), duplicate(4, 1)), glucose));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.noTest"),
                form(null, "Run", UNIT, 8, List.of(), List.of()));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.testUnknown"),
                form(null, "Run", UNIT, 8, List.of(), List.of(uses("97969", false))));
        assertRefused(MessageUtil.getMessage("qc.layout.refusal.testUnknown"),
                form(null, "Run", UNIT, 8, List.of(), List.of(uses("glucose", false))));
        assertRefused(
                MessageUtil.getMessage("qc.layout.refusal.testOutsideUnit",
                        new Object[] { TestServiceImpl.getUserLocalizedTestName(ELSEWHERE), "Layout unit" }),
                form(null, "Run", UNIT, 8, List.of(), List.of(uses(ELSEWHERE, false))));
        assertEquals(Integer.valueOf(0),
                count("SELECT count(*) FROM clinlims.qc_layout WHERE test_section_id IN" + " (?::numeric, ?::numeric)",
                        UNIT, OTHER_UNIT));
    }

    @Test
    public void aLabUnitHoldsOneLayoutOfAName() {
        plate();

        assertRefused(MessageUtil.getMessage("qc.layout.refusal.duplicateName", new Object[] { "plate 8" }),
                form(null, "plate 8", UNIT, 4, List.of(), List.of(uses(UREA, false))));
        QcLayoutForm elsewhere = qcLayoutService
                .save(form(null, "Plate 8", OTHER_UNIT, 4, List.of(), List.of(uses(ELSEWHERE, false))), "1");
        assertEquals(OTHER_UNIT, elsewhere.testSectionId());
    }

    @Test
    public void aTestHasOneActiveDefaultLayoutAndADeactivatedOneComesBackOnlyWhenItIsFree() {
        QcLayoutForm first = plate();

        assertRefused(
                MessageUtil.getMessage("qc.layout.refusal.defaultTaken",
                        new Object[] { TestServiceImpl.getUserLocalizedTestName(GLUCOSE), "Plate 8" }),
                form(null, "Strip 4", UNIT, 4, List.of(), List.of(uses(GLUCOSE, true))));

        qcLayoutService.setActive(first.id(), false, "1");
        QcLayoutForm second = qcLayoutService
                .save(form(null, "Strip 4", UNIT, 4, List.of(blank(1)), List.of(uses(GLUCOSE, true))), "1");
        entityManager.flush();
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> qcLayoutService.setActive(first.id(), true, "1"));
        assertEquals(
                MessageUtil.getMessage("qc.layout.refusal.defaultTaken",
                        new Object[] { TestServiceImpl.getUserLocalizedTestName(GLUCOSE), "Strip 4" }),
                refused.getMessage());
        assertFalse(reread(first.id()).active());

        qcLayoutService.setActive(second.id(), false, "1");
        entityManager.flush();
        assertTrue(qcLayoutService.setActive(first.id(), true, "1").active());
        assertTrue(reread(first.id()).active());
    }

    @Test
    public void aBatchOfATestIsOfferedTheActiveLayoutsOfItsUnitWithItsDefaultAndWhatItsPolicyMisses() {
        plate();
        QcLayoutForm strip = qcLayoutService
                .save(form(null, "Strip 4", UNIT, 4, List.of(control(4, "LOW")), List.of(uses(GLUCOSE, false))), "1");
        QcLayoutForm retired = qcLayoutService
                .save(form(null, "Retired", UNIT, 4, List.of(), List.of(uses(GLUCOSE, false))), "1");
        qcLayoutService.setActive(retired.id(), false, "1");
        jdbc.update("INSERT INTO clinlims.test_qc_policy (test_id, control_required, control_when_missing,"
                + " blank_required, last_updated) VALUES (?::numeric, true, 'WARN', true, NOW())", GLUCOSE);
        entityManager.flush();
        entityManager.clear();

        List<QcLayoutOption> options = qcLayoutService.optionsFor(GLUCOSE, UNIT);

        assertEquals(List.of("Plate 8", "Strip 4"), options.stream().map(QcLayoutOption::name).toList());
        assertEquals(List.of(true, false), options.stream().map(QcLayoutOption::isDefault).toList());
        assertEquals(List.of(4, 3), options.stream().map(QcLayoutOption::samplePlaces).toList());
        assertEquals(List.of(), options.get(0).missingRequired());
        assertEquals(List.of("BLANK"), options.get(1).missingRequired());
        assertEquals(strip.id(), options.get(1).id());
        assertTrue(qcLayoutService.optionsFor(GLUCOSE, OTHER_UNIT).isEmpty());
        assertTrue(qcLayoutService.optionsFor(ELSEWHERE, OTHER_UNIT).isEmpty());
        assertTrue(qcLayoutService.optionsFor(GLUCOSE, "unit").isEmpty());
        assertTrue(qcLayoutService.optionsFor("glucose", UNIT).isEmpty());
    }

    @Test
    public void aBatchHoldsTheLayoutsSamplePlacesOnlyForOneOfItsTestsInItsUnit() {
        QcLayoutForm layout = plate();

        assertEquals(4, qcLayoutService.samplePlacesForBatch(layout.id(), List.of(UREA, UREA), UNIT));
        IllegalArgumentException twoTests = assertThrows(IllegalArgumentException.class,
                () -> qcLayoutService.samplePlacesForBatch(layout.id(), List.of(GLUCOSE, UREA), UNIT));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.oneTest"), twoTests.getMessage());
        IllegalArgumentException otherUnit = assertThrows(IllegalArgumentException.class,
                () -> qcLayoutService.samplePlacesForBatch(layout.id(), List.of(GLUCOSE), OTHER_UNIT));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.notForTest", new Object[] { "Plate 8" }),
                otherUnit.getMessage());
        IllegalArgumentException otherTest = assertThrows(IllegalArgumentException.class,
                () -> qcLayoutService.samplePlacesForBatch(layout.id(), List.of(ELSEWHERE), UNIT));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.notForTest", new Object[] { "Plate 8" }),
                otherTest.getMessage());

        qcLayoutService.setActive(layout.id(), false, "1");
        IllegalArgumentException inactive = assertThrows(IllegalArgumentException.class,
                () -> qcLayoutService.samplePlacesForBatch(layout.id(), List.of(GLUCOSE), UNIT));
        assertEquals(MessageUtil.getMessage("qc.layout.refusal.notFound"), inactive.getMessage());
    }

    @Test
    public void theEditorListsTheActiveTestsOfALabUnitByName() {
        jdbc.update("UPDATE clinlims.test SET is_active = 'N' WHERE id = ?::numeric", UREA);
        entityManager.flush();
        entityManager.clear();

        assertEquals(List.of(GLUCOSE), qcLayoutService.testsOf(UNIT).stream().map(pair -> pair.getId()).toList());
        assertTrue(qcLayoutService.testsOf(" ").isEmpty());
        assertTrue(qcLayoutService.testsOf("unit").isEmpty());
    }
}
