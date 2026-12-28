package org.openelisglobal.labelpreset.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.labelpreset.dao.LabelPresetDAO;
import org.openelisglobal.labelpreset.dao.OrderLabelRequestDAO;
import org.openelisglobal.labelpreset.dto.OrderLabelPersistRequest;
import org.openelisglobal.labelpreset.valueholder.BarcodeType;
import org.openelisglobal.labelpreset.valueholder.LabelPreset;
import org.openelisglobal.labelpreset.valueholder.LabelPresetField;
import org.openelisglobal.labelpreset.valueholder.OrderLabelRequest;
import org.openelisglobal.labelpreset.valueholder.PresetSnapshotDto;
import org.openelisglobal.labelpreset.valueholder.TestLabelPresetLink;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Persistence test for {@link OrderLabelRequestServiceImpl#persistRequest}
 * (OGC-285 M5). Saves a candidate order's chosen quantities and asserts
 * {@code order_label_request} rows are created with a non-null
 * {@code preset_snapshot} matching the FRS §7.3.1 shape, serialized for real
 * (typed JSONB binding via {@code JsonbObjectType} — NOT mocked Jackson).
 *
 * <p>
 * Real DB ({@link BaseWebContextSensitiveTest}, {@code NOT_SUPPORTED} — writes
 * commit, so {@code @After} cleanup in FK order is mandatory). Legacy
 * {@code sample} / {@code sample_item} FK parents are seeded via
 * {@link JdbcTemplate} (numeric PKs), mirroring
 * {@code OrderLabelRequestDAOImplTest}. The custom {@link LabelPreset} is
 * persisted via its real DAO.
 */
public class OrderLabelRequestSnapshotPersistenceTest extends BaseWebContextSensitiveTest {

    private static final String ACCESSION = "OLR-T134-A";
    private static final String SPECIMEN_PRESET = "T134-PersistSpecimen";
    private static final String ORDER_PRESET = "T134-PersistOrder";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private OrderLabelRequestService orderLabelRequestService;

    @Autowired
    private OrderLabelRequestDAO orderLabelRequestDAO;

    @Autowired
    private LabelPresetDAO labelPresetDAO;

    @Autowired
    private TestLabelPresetLinkService testLabelPresetLinkService;

    @Autowired
    private TestService testService;

    private JdbcTemplate jdbc;

    private String sampleId;
    private String sampleItemId;
    private LabelPreset specimenPreset;
    private LabelPreset orderPreset;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        executeDataSetWithStateManagement("testdata/test.xml");
        executeDataSetWithStateManagement("testdata/system-user.xml");
        cleanTestData();

        sampleId = String.valueOf(jdbc.queryForObject("SELECT nextval('sample_seq')", Long.class));
        jdbc.update(
                "INSERT INTO sample (id, accession_number, entered_date, received_date, lastupdated, sys_user_id) "
                        + "VALUES (?, ?, CURRENT_DATE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 1)",
                Long.valueOf(sampleId), ACCESSION);

        sampleItemId = String.valueOf(jdbc.queryForObject("SELECT nextval('sample_item_seq')", Long.class));
        jdbc.update(
                "INSERT INTO sample_item (id, samp_id, sort_order, status_id, lastupdated) "
                        + "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                Long.valueOf(sampleItemId), Long.valueOf(sampleId), 1, 1);

        // Per-sample preset linked to CBC (test id=1); per-order preset (unlinked).
        specimenPreset = savePreset(SPECIMEN_PRESET, true, false, 1, 5);
        orderPreset = savePreset(ORDER_PRESET, false, true, 0, 10);

        TestLabelPresetLink link = new TestLabelPresetLink();
        link.setTest(testService.getTestById("1"));
        link.setPreset(specimenPreset);
        link.setDefaultQty(1);
        link.setMaxQty(5);
        link.setAllowOverride(true);
        link.setSysUserId(TEST_SYS_USER_ID);
        testLabelPresetLinkService.insert(link);
    }

    @After
    public void tearDown() {
        cleanTestData();
    }

    @Test
    public void validateQuantities_checksSampleCellsAndAggregateBeforeWrites() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow("S1");
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 101));
        payload.getSampleRows().add(row);
        assertThrows(LabelQuantityRefusedException.class, () -> orderLabelRequestService.validateQuantities(payload));
        row.getCells().clear();
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 0));
        orderLabelRequestService.validateQuantities(payload);
        for (int i = 0; i < 11; i++) {
            row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 100));
        }
        assertThrows(LabelQuantityRefusedException.class, () -> orderLabelRequestService.validateQuantities(payload));
    }

    @Test
    public void persistRequest_rejectedReplacementPreservesExistingRows() {
        OrderLabelPersistRequest initial = new OrderLabelPersistRequest();
        initial.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 2));
        Integer savedId = orderLabelRequestService
                .persistRequest(sampleId, Map.of(), initial, TEST_SYS_USER_ID, Map.of()).get(0).getId();
        for (int quantity : new int[] { -1, 101, Integer.MAX_VALUE }) {
            OrderLabelPersistRequest replacement = new OrderLabelPersistRequest();
            replacement.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), quantity));
            assertThrows(LabelQuantityRefusedException.class, () -> orderLabelRequestService.persistRequest(sampleId,
                    Map.of(), replacement, TEST_SYS_USER_ID, Map.of()));
            List<OrderLabelRequest> rows = orderLabelRequestDAO.listByParentSampleId(sampleId);
            assertEquals(1, rows.size());
            assertEquals(savedId, rows.get(0).getId());
            assertEquals(Integer.valueOf(2), rows.get(0).getQty());
        }
    }

    @Test
    public void persistRequest_writesRowsWithNonNullSnapshotMatchingFrsShape() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        // one per-order cell (qty 2) + one per-sample cell (qty 3)
        payload.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 2));
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow("S1");
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 3));
        payload.getSampleRows().add(row);

        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId,
                Map.of("S1", sampleItemId), payload, TEST_SYS_USER_ID, Map.of("S1", List.of("1")));

        assertEquals("one per-order row + one per-sample row", 2, persisted.size());

        // Re-read from the DB (not the in-memory objects) to prove the JSONB
        // round-tripped through the typed binding.
        List<OrderLabelRequest> rows = orderLabelRequestDAO.listByParentSampleId(sampleId);
        assertEquals(2, rows.size());

        OrderLabelRequest perOrder = rows.stream().filter(r -> orderPreset.getId().equals(r.getPreset().getId()))
                .findFirst().orElseThrow(() -> new AssertionError("missing per-order row"));
        OrderLabelRequest perSample = rows.stream().filter(r -> specimenPreset.getId().equals(r.getPreset().getId()))
                .findFirst().orElseThrow(() -> new AssertionError("missing per-sample row"));

        // ── per-order row: sampleItem null, qty 2, snapshot present, NO test_link ──
        assertNull("per-order row has no sample item", perOrder.getSampleItem());
        assertEquals(Integer.valueOf(2), perOrder.getQty());
        PresetSnapshotDto orderSnap = perOrder.getPresetSnapshot();
        assertNotNull("per-order preset_snapshot must be non-null", orderSnap);
        assertNotNull(orderSnap.getPreset());
        assertEquals(orderPreset.getId(), orderSnap.getPreset().getId());
        assertEquals(ORDER_PRESET, orderSnap.getPreset().getName());
        assertEquals(BarcodeType.CODE_128.name(), orderSnap.getPreset().getBarcodeType());
        assertNull("per-order cell has no driving test link", orderSnap.getTestLink());

        // ── per-sample row: bound to the sample item, qty 3, snapshot + test_link ──
        assertNotNull("per-sample row carries its sample item", perSample.getSampleItem());
        assertEquals(sampleItemId, perSample.getSampleItem().getId());
        assertEquals(Integer.valueOf(3), perSample.getQty());
        PresetSnapshotDto sampleSnap = perSample.getPresetSnapshot();
        assertNotNull("per-sample preset_snapshot must be non-null", sampleSnap);
        assertNotNull(sampleSnap.getPreset());
        assertEquals(specimenPreset.getId(), sampleSnap.getPreset().getId());
        assertEquals(SPECIMEN_PRESET, sampleSnap.getPreset().getName());
        // test_link captured from the linking test (CBC id=1)
        assertNotNull("per-sample snapshot must capture the driving test link", sampleSnap.getTestLink());
        assertEquals(Integer.valueOf(1), sampleSnap.getTestLink().getTestId());
        assertEquals(Integer.valueOf(1), sampleSnap.getTestLink().getDefaultQty());
        assertEquals(Integer.valueOf(5), sampleSnap.getTestLink().getMaxQty());
        assertTrue(sampleSnap.getTestLink().getAllowOverride());
    }

    @Test
    public void persistRequest_skipsZeroQtyCells() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        payload.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 0));
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow("S1");
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 0));
        payload.getSampleRows().add(row);

        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId,
                Map.of("S1", sampleItemId), payload, TEST_SYS_USER_ID, Map.of());

        assertTrue("zero-qty cells are not persisted", persisted.isEmpty());
        assertTrue("no rows in DB for an all-zero payload",
                orderLabelRequestDAO.listByParentSampleId(sampleId).isEmpty());
    }

    @Test
    public void persistRequest_skipsSampleRowWithUnmappedLocalId() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow("UNKNOWN");
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 3));
        payload.getSampleRows().add(row);

        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId,
                Map.of("S1", sampleItemId), payload, TEST_SYS_USER_ID, Map.of());

        assertTrue("a sample row whose local id is not in the id map is skipped", persisted.isEmpty());
        assertTrue("no order_label_request rows written for an unmapped-only payload",
                orderLabelRequestDAO.listByParentSampleId(sampleId).isEmpty());
    }

    // ── OGC-1422: a save replaces the order's earlier rows; a saved sample item
    // may be addressed by its own id ──────────────────────────────────────────

    @Test
    public void persistRequest_replacesTheOrdersEarlierRows() {
        OrderLabelPersistRequest first = new OrderLabelPersistRequest();
        first.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 2));
        orderLabelRequestService.persistRequest(sampleId, Map.of(), first, TEST_SYS_USER_ID, Map.of());

        OrderLabelPersistRequest second = new OrderLabelPersistRequest();
        second.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 3));
        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId, Map.of(), second,
                TEST_SYS_USER_ID, Map.of());

        List<OrderLabelRequest> rows = orderLabelRequestDAO.listByParentSampleId(sampleId);
        assertEquals("the latest save's choices are the order's only label requests", 1, rows.size());
        assertEquals(Integer.valueOf(3), rows.get(0).getQty());
        assertEquals(persisted.get(0).getId(), rows.get(0).getId());
    }

    @Test
    public void persistRequest_acceptsASavedSampleItemIdAsLocalId() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow(
                "item-" + sampleItemId);
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 2));
        payload.getSampleRows().add(row);

        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId, Map.of(), payload,
                TEST_SYS_USER_ID, Map.of());

        assertEquals(1, persisted.size());
        assertEquals(sampleItemId, persisted.get(0).getSampleItem().getId());
        assertEquals(Integer.valueOf(2), persisted.get(0).getQty());
    }

    @Test
    public void persistRequest_capturesTheTestLinkForAnItemKeyedRow() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow(
                "item-" + sampleItemId);
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 2));
        payload.getSampleRows().add(row);

        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId, Map.of(), payload,
                TEST_SYS_USER_ID, Map.of("item-" + sampleItemId, List.of("1")));

        assertEquals(1, persisted.size());
        PresetSnapshotDto snapshot = persisted.get(0).getPresetSnapshot();
        assertNotNull("an item-keyed row keeps the driving test link in its snapshot", snapshot.getTestLink());
        assertEquals(Integer.valueOf(1), snapshot.getTestLink().getTestId());
    }

    @Test
    public void persistRequest_ignoresASampleItemIdThatIsNotOnTheOrder() {
        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow("item-999999999");
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 2));
        payload.getSampleRows().add(row);

        List<OrderLabelRequest> persisted = orderLabelRequestService.persistRequest(sampleId, Map.of(), payload,
                TEST_SYS_USER_ID, Map.of());

        assertTrue("an unknown sample item id anchors nothing", persisted.isEmpty());
    }

    // ── OGC-1445: a re-save keeps the snapshot of every label saved before ────

    @Test
    public void persistRequest_keepsTheSnapshotOfALabelSavedBeforeItsPresetWasEdited() {
        LabelPreset addedLater = savePreset("T134-AddedLater", true, false, 1, 5);
        OrderLabelPersistRequest first = new OrderLabelPersistRequest();
        first.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 2));
        OrderLabelPersistRequest.PersistSampleRow row = new OrderLabelPersistRequest.PersistSampleRow("S1");
        row.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 1));
        first.getSampleRows().add(row);
        orderLabelRequestService.persistRequest(sampleId, Map.of("S1", sampleItemId), first, TEST_SYS_USER_ID,
                Map.of("S1", List.of("1")));

        jdbc.update("UPDATE label_preset SET width_mm = 40, barcode_type = 'QR' WHERE id IN (?, ?, ?)",
                orderPreset.getId(), specimenPreset.getId(), addedLater.getId());

        OrderLabelPersistRequest second = new OrderLabelPersistRequest();
        second.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(orderPreset.getId(), 2));
        OrderLabelPersistRequest.PersistSampleRow again = new OrderLabelPersistRequest.PersistSampleRow(
                "item-" + sampleItemId);
        again.getCells().add(new OrderLabelPersistRequest.PersistCell(specimenPreset.getId(), 3));
        again.getCells().add(new OrderLabelPersistRequest.PersistCell(addedLater.getId(), 1));
        second.getSampleRows().add(again);
        orderLabelRequestService.persistRequest(sampleId, Map.of(), second, TEST_SYS_USER_ID, Map.of());

        List<OrderLabelRequest> rows = orderLabelRequestDAO.listByParentSampleId(sampleId);
        assertEquals(3, rows.size());
        PresetSnapshotDto orderLabel = snapshotOf(rows, orderPreset);
        assertEquals("an order label keeps the size it was saved with", Integer.valueOf(60),
                orderLabel.getPreset().getWidthMm());
        assertEquals(BarcodeType.CODE_128.name(), orderLabel.getPreset().getBarcodeType());
        OrderLabelRequest specimen = rows.stream().filter(r -> specimenPreset.getId().equals(r.getPreset().getId()))
                .findFirst().orElseThrow(() -> new AssertionError("missing specimen row"));
        assertEquals("the re-save's quantity applies", Integer.valueOf(3), specimen.getQty());
        assertEquals("a sample label keeps the size it was saved with", Integer.valueOf(60),
                specimen.getPresetSnapshot().getPreset().getWidthMm());
        assertEquals(BarcodeType.CODE_128.name(), specimen.getPresetSnapshot().getPreset().getBarcodeType());
        assertEquals("and the test link it was saved with", Integer.valueOf(1),
                specimen.getPresetSnapshot().getTestLink().getTestId());
        PresetSnapshotDto newLabel = snapshotOf(rows, addedLater);
        assertEquals("a label new to the order takes the preset as it is now", Integer.valueOf(40),
                newLabel.getPreset().getWidthMm());
        assertEquals(BarcodeType.QR.name(), newLabel.getPreset().getBarcodeType());
    }

    private static PresetSnapshotDto snapshotOf(List<OrderLabelRequest> rows, LabelPreset preset) {
        return rows.stream().filter(r -> preset.getId().equals(r.getPreset().getId())).findFirst()
                .orElseThrow(() -> new AssertionError("missing row of " + preset.getName())).getPresetSnapshot();
    }

    // ── OGC-1218: the snapshot freezes the field names a label prints ─────────

    @Test
    public void persistRequest_freezesHumanFieldLabelsIntoTheSnapshot() {
        LabelPreset withFields = new LabelPreset();
        withFields.setName("T134-FieldLabels");
        withFields.setHeightMm(30);
        withFields.setWidthMm(60);
        withFields.setBarcodeType(BarcodeType.CODE_128);
        withFields.setPrintsPerSample(false);
        withFields.setPrintsPerOrder(true);
        withFields.setDefaultPerSample(0);
        withFields.setMaxPerSample(10);
        withFields.setDefaultPerOrder(1);
        withFields.setMaxPerOrder(10);
        withFields.setIsSystem(false);
        withFields.setIsActive(true);
        withFields.getFields().add(fieldOf(withFields, "LAB_NUMBER", true, 1));
        withFields.getFields().add(fieldOf(withFields, "PATIENT_NAME", false, 2));
        labelPresetDAO.insert(withFields);

        OrderLabelPersistRequest payload = new OrderLabelPersistRequest();
        payload.getOrderCells().add(new OrderLabelPersistRequest.PersistCell(withFields.getId(), 1));
        orderLabelRequestService.persistRequest(sampleId, Map.of(), payload, TEST_SYS_USER_ID, Map.of());

        OrderLabelRequest row = orderLabelRequestDAO.listByParentSampleId(sampleId).stream()
                .filter(r -> withFields.getId().equals(r.getPreset().getId())).findFirst()
                .orElseThrow(() -> new AssertionError("missing row"));
        List<PresetSnapshotDto.PresetSnapshotField> fields = row.getPresetSnapshot().getFields();
        assertEquals(2, fields.size());
        assertEquals("LAB_NUMBER", fields.get(0).getFieldKey());
        assertEquals(MessageUtil.getMessage("barcode.label.info.labNumber"), fields.get(0).getFieldLabel());
        assertEquals("PATIENT_NAME", fields.get(1).getFieldKey());
        assertEquals(MessageUtil.getMessage("barcode.label.info.patientName"), fields.get(1).getFieldLabel());
        assertNotEquals("the label is a name, not the key", "PATIENT_NAME", fields.get(1).getFieldLabel());
    }

    private static LabelPresetField fieldOf(LabelPreset preset, String key, boolean required, int order) {
        LabelPresetField field = new LabelPresetField();
        field.setPreset(preset);
        field.setFieldKey(key);
        field.setIsRequired(required);
        field.setDisplayOrder(order);
        return field;
    }

    private LabelPreset savePreset(String name, boolean perSample, boolean perOrder, int defaultPerSample,
            int maxPerSample) {
        LabelPreset preset = new LabelPreset();
        preset.setName(name);
        preset.setHeightMm(30);
        preset.setWidthMm(60);
        preset.setBarcodeType(BarcodeType.CODE_128);
        preset.setPrintsPerSample(perSample);
        preset.setPrintsPerOrder(perOrder);
        preset.setDefaultPerSample(defaultPerSample);
        preset.setMaxPerSample(maxPerSample);
        preset.setDefaultPerOrder(perOrder ? 1 : 0);
        preset.setMaxPerOrder(10);
        preset.setIsSystem(false);
        preset.setIsActive(true);
        labelPresetDAO.insert(preset);
        return preset;
    }

    private void cleanTestData() {
        try {
            jdbc.update("DELETE FROM order_label_request WHERE parent_sample_id IN "
                    + "(SELECT id FROM sample WHERE accession_number = ?)", ACCESSION);
            jdbc.update("DELETE FROM order_label_request WHERE preset_id IN "
                    + "(SELECT id FROM label_preset WHERE name LIKE 'T134-%')");
            jdbc.update("DELETE FROM test_label_preset_link WHERE preset_id IN "
                    + "(SELECT id FROM label_preset WHERE name LIKE 'T134-%')");
            jdbc.update(
                    "DELETE FROM sample_item WHERE samp_id IN " + "(SELECT id FROM sample WHERE accession_number = ?)",
                    ACCESSION);
            jdbc.update("DELETE FROM sample WHERE accession_number = ?", ACCESSION);
            jdbc.update("DELETE FROM label_preset WHERE name LIKE 'T134-%'");
        } catch (Exception e) {
            // ignored — next run retries
        }
    }
}
