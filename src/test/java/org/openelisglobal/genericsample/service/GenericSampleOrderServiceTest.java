package org.openelisglobal.genericsample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.barcode.form.LabelsSectionForm;
import org.openelisglobal.barcode.form.PostSavePrintDialogForm;
import org.openelisglobal.barcode.service.SampleBarcodeInfoService;
import org.openelisglobal.barcode.service.SampleItemBarcodeInfoService;
import org.openelisglobal.barcode.valueholder.SampleBarcodeInfo;
import org.openelisglobal.barcode.valueholder.SampleItemBarcodeInfo;
import org.openelisglobal.common.provider.validation.IAccessionNumberGenerator;
import org.openelisglobal.genericsample.form.GenericSampleImportResult;
import org.openelisglobal.genericsample.form.GenericSampleImportResult.ImportRowError;
import org.openelisglobal.genericsample.form.GenericSampleOrderForm;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

public class GenericSampleOrderServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private GenericSampleOrderService genericSampleOrderService;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private SampleBarcodeInfoService sampleBarcodeInfoService;

    @Autowired
    private SampleItemBarcodeInfoService sampleItemBarcodeInfoService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/test-generic-sample-order.xml");
        resyncSequence("sample_seq", "sample");
        resyncSequence("sample_item_seq", "sample_item");

        AtomicInteger counter = new AtomicInteger(1);
        String twoDigitYear = String.valueOf(java.time.Year.now().getValue() % 100);
        IAccessionNumberGenerator generator = mock(IAccessionNumberGenerator.class);
        when(generator.getNextAccessionNumber(any(), anyBoolean()))
                .thenAnswer(inv -> twoDigitYear + String.format("%06d", counter.getAndIncrement()));
        when(generator.getNextAvailableAccessionNumber(any(), anyBoolean()))
                .thenAnswer(inv -> twoDigitYear + String.format("%06d", counter.getAndIncrement()));
        ReflectionTestUtils.setField(genericSampleOrderService, "accessionNumberGenerator", generator);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(genericSampleOrderService, "accessionNumberGenerator", null);
    }

    @Test
    public void saveGenericSampleOrder_withProvidedAccessionNumber_persistsSampleWithCorrectAccessionNumber()
            throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-TEST-001", "1", "5.0", "1", "Nurse Smith", "11/01/2023", "08:30");

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        assertEquals("ACC-TEST-001", result.get("accessionNumber"));

        Sample saved = sampleService.getSampleByAccessionNumber("ACC-TEST-001");
        assertEquals("ACC-TEST-001", saved.getAccessionNumber());
        assertEquals("H", saved.getDomain());
    }

    @Test
    public void saveGenericSampleOrder_setsReferringIdFromFromField() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-REF-001", "1", null, "1", null, null, null);

        genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        Sample saved = sampleService.getSampleByAccessionNumber("ACC-REF-001");
        assertEquals("1", saved.getReferringId());
    }

    @Test
    public void saveGenericSampleOrder_createsSampleItemLinkedToSample() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-ITEM-001", "1", "10.0", null, "Dr. House", "11/01/2023", "09:00");

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        String sampleId = (String) result.get("sampleId");
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sampleId);

        assertEquals(1, items.size());
        SampleItem item = items.get(0);
        assertEquals("1", item.getTypeOfSample().getId());
        assertEquals("Dr. House", item.getCollector());
        assertEquals("ACC-ITEM-001-1", item.getExternalId());
        assertEquals(Double.valueOf(10.0), item.getQuantity());
    }

    @Test
    public void saveGenericSampleOrder_withUnitOfMeasure_persistsUomOnSampleItem() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-UOM-001", "1", "3.5", null, null, null, null);
        form.getDefaultFields().setSampleUnitOfMeasure("1");

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        String sampleId = (String) result.get("sampleId");
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sampleId);
        SampleItem item = items.get(0);
        assertEquals("1", item.getUnitOfMeasure().getId());
        assertEquals("mL", item.getUnitOfMeasure().getUnitOfMeasureName());
    }

    @Test
    public void saveGenericSampleOrder_withCollectionDateAndTime_setsTimestampOnSample() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-DATE-001", "1", null, null, null, "11/01/2023", "14:30");

        genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        Sample saved = sampleService.getSampleByAccessionNumber("ACC-DATE-001");
        String collectionDate = saved.getCollectionDateForDisplay();
        assertTrue("Collection date should be set on sample", collectionDate != null && !collectionDate.isBlank());
    }

    @Test
    public void saveGenericSampleOrder_withNoSampleTypeId_createsNoSampleItem() throws Exception {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setLabNo("ACC-NOITEM-001");
        fields.setNumOrderLabels(1);
        fields.setNumSpecimenLabels(1);
        form.setDefaultFields(fields);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        String sampleId = (String) result.get("sampleId");
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sampleId);
        assertEquals(0, items.size());
    }

    @Test
    public void saveGenericSampleOrder_withNullLabNo_autoGeneratesAccessionNumber() throws Exception {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setNumOrderLabels(1);
        fields.setNumSpecimenLabels(1);
        form.setDefaultFields(fields);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        String accessionNumber = (String) result.get("accessionNumber");
        assertFalse("Auto-generated accession number must not be blank",
                accessionNumber == null || accessionNumber.isBlank());

        Sample persisted = sampleService.getSampleByAccessionNumber(accessionNumber);
        assertEquals(accessionNumber, persisted.getAccessionNumber());
        assertEquals(Integer.valueOf(1), orderLabelCount(persisted));
    }

    @Test
    public void saveGenericSampleOrder_withInvalidQuantity_doesNotThrowAndSetsNoQuantity() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-QTY-ERR-001", "1", "not-a-number", null, null, null, null);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        String sampleId = (String) result.get("sampleId");
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sampleId);
        assertEquals(1, items.size());
        assertEquals(null, items.get(0).getQuantity());
    }

    @Test
    public void getGenericSampleOrderByAccessionNumber_withExistingSample_returnsPopulatedForm() {
        GenericSampleOrderForm form = genericSampleOrderService.getGenericSampleOrderByAccessionNumber("EXIST-001");

        assertEquals("EXIST-001", form.getDefaultFields().getLabNo());
        assertEquals("1", form.getDefaultFields().getSampleTypeId());
        assertEquals("Original Collector", form.getDefaultFields().getCollector());
    }

    @Test
    public void getGenericSampleOrderByAccessionNumber_withUnknownAccessionNumber_returnsFormWithNullFields() {
        GenericSampleOrderForm form = genericSampleOrderService
                .getGenericSampleOrderByAccessionNumber("DOES-NOT-EXIST-999");

        assertEquals(null, form.getDefaultFields());
    }

    @Test
    public void getGenericSampleOrderByAccessionNumber_withBlankAccessionNumber_returnsFormWithNullFields() {
        GenericSampleOrderForm form = genericSampleOrderService.getGenericSampleOrderByAccessionNumber("");

        assertEquals(null, form.getDefaultFields());
    }

    @Test
    public void getGenericSampleOrderByAccessionNumber_withNullAccessionNumber_returnsFormWithNullFields() {
        GenericSampleOrderForm form = genericSampleOrderService.getGenericSampleOrderByAccessionNumber(null);

        assertEquals(null, form.getDefaultFields());
    }

    @Test
    public void updateGenericSampleOrder_updatesReferringIdAndCollectorInDatabase() {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setFrom("99");
        fields.setCollector("Updated Collector");
        fields.setSampleTypeId("2");
        form.setDefaultFields(fields);

        Map<String, Object> result = genericSampleOrderService.updateGenericSampleOrder("EXIST-001", form,
                TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        assertEquals("EXIST-001", result.get("accessionNumber"));

        Sample updated = sampleService.getSampleByAccessionNumber("EXIST-001");
        assertEquals("99", updated.getReferringId());

        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(updated.getId());
        assertEquals("Updated Collector", items.get(0).getCollector());
        assertEquals("2", items.get(0).getTypeOfSample().getId());
    }

    @Test
    public void updateGenericSampleOrder_recordsTheSampleAndItemChangesInTheAuditTrail() {
        clearUpdateHistory("SAMPLE", "100");
        clearUpdateHistory("SAMPLE_ITEM", "100");
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setFrom("99");
        fields.setCollector("Updated Collector");
        fields.setSampleTypeId("2");
        form.setDefaultFields(fields);

        Map<String, Object> result = genericSampleOrderService.updateGenericSampleOrder("EXIST-001", form,
                TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        assertTrue("the sample's referring id change is in the audit trail",
                updateHistory("SAMPLE", "100").contains("<referringId>"));
        String itemHistory = updateHistory("SAMPLE_ITEM", "100");
        assertTrue("the item's previous collector is in the audit trail",
                itemHistory.contains("<collector>Original Collector</collector>"));
        assertTrue("the item's previous sample type is in the audit trail", itemHistory.contains("<typeOfSample"));
    }

    @Test
    public void updateGenericSampleOrder_withNothingChanged_writesNoItemHistory() {
        clearUpdateHistory("SAMPLE_ITEM", "100");
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setCollector("Original Collector");
        form.setDefaultFields(fields);

        genericSampleOrderService.updateGenericSampleOrder("EXIST-001", form, TEST_SYS_USER_ID);

        assertEquals("an unchanged item writes no history row", "", updateHistory("SAMPLE_ITEM", "100"));
    }

    @Test
    public void updateGenericSampleOrder_withCollectionDateAndTime_updatesTimestampOnSampleAndItem() {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setCollectionDate("12/15/2023");
        fields.setCollectionTime("10:00");
        form.setDefaultFields(fields);

        Map<String, Object> result = genericSampleOrderService.updateGenericSampleOrder("EXIST-001", form,
                TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));

        Sample updated = sampleService.getSampleByAccessionNumber("EXIST-001");
        assertTrue("Collection date should be set", updated.getCollectionDate() != null);

        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(updated.getId());
        assertTrue("Item collection date should propagate from sample", items.get(0).getCollectionDate() != null);
    }

    @Test
    public void updateGenericSampleOrder_withNonExistentAccessionNumber_returnsFalseSuccessWithErrorMessage() {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setFrom("1");
        form.setDefaultFields(fields);

        Map<String, Object> result = genericSampleOrderService.updateGenericSampleOrder("DOES-NOT-EXIST-999", form,
                TEST_SYS_USER_ID);

        assertEquals(Boolean.FALSE, result.get("success"));
        assertTrue("Error message should mention the accession number",
                result.get("error").toString().contains("DOES-NOT-EXIST-999"));
    }

    @Test
    public void updateGenericSampleOrder_withQuantity_updatesQuantityOnSampleItem() {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setQuantity("25.5");
        form.setDefaultFields(fields);

        genericSampleOrderService.updateGenericSampleOrder("EXIST-001", form, TEST_SYS_USER_ID);

        Sample updated = sampleService.getSampleByAccessionNumber("EXIST-001");
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(updated.getId());
        assertEquals(Double.valueOf(25.5), items.get(0).getQuantity());
    }

    @Test
    public void validateImportFile_withValidCsvContent_returnsExpectedRowCount() throws Exception {
        String csv = "SampleType,Collector,CollectionDate\n" + "Serum,Dr. Smith,11/01/2023\n"
                + "Serum,Dr. Jones,11/02/2023\n";
        InputStream stream = new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));

        GenericSampleImportResult result = genericSampleOrderService.validateImportFile(stream, "test.csv", "text/csv");

        assertEquals(2, result.getTotalRows());
    }

    @Test
    public void validateImportFile_withEmptyFile_returnsInvalidResultWithError() throws Exception {
        InputStream stream = new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8));

        GenericSampleImportResult result = genericSampleOrderService.validateImportFile(stream, "empty.csv",
                "text/csv");

        assertFalse("Empty file should be invalid", result.isValid());
        assertFalse("Should have at least one error describing the problem", result.getErrors().isEmpty());
    }

    @Test
    public void validateImportFile_withHeadersOnlyNoDataRows_returnsZeroTotalRows() throws Exception {
        String csv = "SampleType,Collector,CollectionDate\n";
        InputStream stream = new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));

        GenericSampleImportResult result = genericSampleOrderService.validateImportFile(stream, "headers-only.csv",
                "text/csv");

        assertEquals(0, result.getTotalRows());
        assertEquals(0, result.getInvalidRows());
        assertEquals(0, result.getValidRows());
    }

    @Test
    public void importSamplesFromFile_withAQuantityBeyondTheCap_refusesTheRowAndCreatesNothing() throws Exception {
        int samplesBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.sample", Integer.class);
        String csv = "SampleType,Collector,CollectionDate,SampleQuantity\n" + "Serum,Dr. Smith,11/01/2023,1000000000\n";
        InputStream stream = new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));

        Map<String, Object> result = genericSampleOrderService.importSamplesFromFile(stream, "huge.csv", "text/csv",
                TEST_SYS_USER_ID);

        assertEquals(0, result.get("totalCreated"));
        java.util.List<?> errors = (java.util.List<?>) result.get("errors");
        assertEquals(1, errors.size());
        ImportRowError error = (ImportRowError) errors.get(0);
        assertEquals("import.error.sampleQuantityLimit", error.getMessageKey());
        assertEquals(Map.of("row", 2, "quantity", 1000000000, "maximum", 500), error.getMessageValues());
        assertEquals(samplesBefore,
                (int) jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.sample", Integer.class));
    }

    @Test
    public void preview_excludesOverLimitRowsFromTheSampleCount() {
        String csv = "SampleType,Collector,CollectionDate,SampleQuantity\n" + "Serum,Dr. Smith,11/01/2023,500\n"
                + "Serum,Dr. Smith,11/01/2023,501\n";
        GenericSampleImportResult result = genericSampleOrderService.validateImportFile(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "limits.csv", "text/csv");
        assertEquals(false, result.isValid());
        assertEquals(2, result.getTotalRows());
        assertEquals(1, result.getValidRows());
        assertEquals(1, result.getInvalidRows());
        assertEquals(500, result.getTotalSamplesToCreate());
        assertEquals(1, result.getPreviewRows().size());
        assertEquals(500, result.getPreviewRows().get(0).getSampleQuantity());
        assertEquals(1, result.getErrors().size());
        assertEquals("import.error.sampleQuantityLimit", result.getErrors().get(0).getMessageKey());
        assertEquals(Map.of("row", 3, "quantity", 501, "maximum", 500), result.getErrors().get(0).getMessageValues());
    }

    @Test
    public void importSamplesFromFile_withEmptyFile_returnsFalseSuccess() throws Exception {
        InputStream stream = new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8));

        Map<String, Object> result = genericSampleOrderService.importSamplesFromFile(stream, "empty.csv", "text/csv",
                TEST_SYS_USER_ID);

        assertEquals(Boolean.FALSE, result.get("success"));
    }

    @Test
    public void saveGenericSampleOrder_delegatesToInternalAndPersistsSample() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-DELEGATE-001", "1", "5.0", "1", "Nurse Smith", "11/01/2023",
                "08:30");

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrder(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        assertEquals("ACC-DELEGATE-001", result.get("accessionNumber"));
        Sample saved = sampleService.getSampleByAccessionNumber("ACC-DELEGATE-001");
        assertNotNull("saveGenericSampleOrder must persist the sample", saved);
        assertEquals(saved.getId(), result.get("sampleId"));
    }

    @Test
    public void saveGenericSampleOrderInternal_withNoLabelCounts_defaultsOrderAndSpecimenLabelsToOne()
            throws Exception {
        GenericSampleOrderForm form = buildFormWithLabelCounts("ACC-LBL-DEFAULT-001", null, null);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        Sample saved = sampleService.getSampleByAccessionNumber("ACC-LBL-DEFAULT-001");
        assertEquals(Integer.valueOf(1), orderLabelCount(saved));
        assertEquals(Integer.valueOf(1), specimenLabelCount(saved));
    }

    @Test
    public void saveGenericSampleOrderInternal_withExplicitLabelCounts_persistsThoseCounts() throws Exception {
        GenericSampleOrderForm form = buildFormWithLabelCounts("ACC-LBL-EXPLICIT-001", 3, 4);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        Sample saved = sampleService.getSampleByAccessionNumber("ACC-LBL-EXPLICIT-001");
        assertEquals(Integer.valueOf(3), orderLabelCount(saved));
        assertEquals(Integer.valueOf(4), specimenLabelCount(saved));
    }

    @Test
    public void saveGenericSampleOrderInternal_returnsLabelsSectionAndPostSavePrintDialog() throws Exception {
        GenericSampleOrderForm form = buildFormWithLabelCounts("ACC-LBL-DIALOG-001", 2, 3);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        LabelsSectionForm labelsSection = (LabelsSectionForm) result.get("labelsSection");
        PostSavePrintDialogForm dialog = (PostSavePrintDialogForm) result.get("postSavePrintDialog");
        assertNotNull("labelsSection should be returned", labelsSection);
        assertNotNull("postSavePrintDialog should be returned", dialog);
        assertEquals("ACC-LBL-DIALOG-001", dialog.getAccessionNumber());
    }

    private Integer orderLabelCount(Sample sample) {
        List<SampleBarcodeInfo> infos = sampleBarcodeInfoService.getAllMatching("sample", sample);
        assertEquals("Exactly one barcode info row expected for the sample", 1, infos.size());
        return infos.get(0).getPrintOrderNum();
    }

    private Integer specimenLabelCount(Sample sample) {
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sample.getId());
        assertEquals("Exactly one sample item expected", 1, items.size());
        List<SampleItemBarcodeInfo> infos = sampleItemBarcodeInfoService.getAllMatching("sampleItem", items.get(0));
        assertEquals("Exactly one item barcode info row expected", 1, infos.size());
        return infos.get(0).getPrintSpecimenNum();
    }

    private GenericSampleOrderForm buildFormWithLabelCounts(String labNo, Integer orderLabels, Integer specimenLabels) {
        GenericSampleOrderForm form = buildForm(labNo, "1", null, null, null, null, null);
        form.getDefaultFields().setNumOrderLabels(orderLabels);
        form.getDefaultFields().setNumSpecimenLabels(specimenLabels);
        return form;
    }

    @Test
    public void validateImportFile_withValidXlsxContent_returnsExpectedRowCount() throws Exception {
        byte[] bytes = createWorkbookBytes(new XSSFWorkbook());
        GenericSampleImportResult result = genericSampleOrderService.validateImportFile(new ByteArrayInputStream(bytes),
                "test.xlsx", "application/octet-stream");

        assertEquals(2, result.getTotalRows());
    }

    @Test
    public void validateImportFile_withValidXlsContent_returnsExpectedRowCount() throws Exception {
        byte[] bytes = createWorkbookBytes(new HSSFWorkbook());
        GenericSampleImportResult result = genericSampleOrderService.validateImportFile(new ByteArrayInputStream(bytes),
                "test.xls", "application/vnd.ms-excel");

        assertEquals(2, result.getTotalRows());
    }

    private byte[] createWorkbookBytes(Workbook workbook) throws Exception {
        try (Workbook wb = workbook; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Samples");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("SampleType");
            header.createCell(1).setCellValue("Collector");
            header.createCell(2).setCellValue("CollectionDate");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("Serum");
            row1.createCell(1).setCellValue("Dr. Smith");
            row1.createCell(2).setCellValue("11/01/2023");

            Row row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("Serum");
            row2.createCell(1).setCellValue("Dr. Jones");
            row2.createCell(2).setCellValue("11/02/2023");

            wb.write(out);
            return out.toByteArray();
        }
    }

    private void clearUpdateHistory(String table, String referenceId) {
        jdbcTemplate.update(
                "DELETE FROM clinlims.history WHERE reference_id = ? AND reference_table ="
                        + " (SELECT id FROM clinlims.reference_tables WHERE upper(name) = ?)",
                Integer.valueOf(referenceId), table);
    }

    private String updateHistory(String table, String referenceId) {
        return String.join("\n", jdbcTemplate.queryForList(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h JOIN clinlims.reference_tables r"
                        + " ON r.id = h.reference_table WHERE upper(r.name) = ? AND h.reference_id = ?"
                        + " AND h.activity = 'U'",
                String.class, table, Integer.valueOf(referenceId)));
    }

    private GenericSampleOrderForm buildForm(String labNo, String sampleTypeId, String quantity, String from,
            String collector, String collectionDate, String collectionTime) {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setLabNo(labNo);
        fields.setSampleTypeId(sampleTypeId);
        fields.setQuantity(quantity);
        fields.setFrom(from);
        fields.setCollector(collector);
        fields.setCollectionDate(collectionDate);
        fields.setCollectionTime(collectionTime);
        fields.setNumOrderLabels(1);
        fields.setNumSpecimenLabels(1);
        form.setDefaultFields(fields);
        return form;
    }
}
