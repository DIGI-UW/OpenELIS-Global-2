package org.openelisglobal.barcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.Result;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.barcode.labeltype.BlankLabel;
import org.openelisglobal.barcode.labeltype.Label;
import org.openelisglobal.barcode.labeltype.SnapshotLabel;
import org.openelisglobal.barcode.service.BarcodeLabelInfoService;
import org.openelisglobal.barcode.valueholder.BarcodeLabelInfo;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.IAccessionNumberGenerator;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.labelpreset.service.LabelQuantityRefusedException;
import org.openelisglobal.labelpreset.valueholder.PresetSnapshotDto;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.valueholder.pathology.PathologyBlock;
import org.openelisglobal.program.valueholder.pathology.PathologySample;
import org.openelisglobal.program.valueholder.pathology.PathologySlide;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testsupport.PdfBarcodes;
import org.openelisglobal.testsupport.PdfText;
import org.openpdf.text.pdf.Barcode128;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class BarcodeLabelMakerTest {

    @Mock
    private AutowireCapableBeanFactory beanFactory;

    @Mock
    private DefaultConfigurationProperties configurationProperties;

    @Mock
    private MessageSource messageSource;

    @Mock
    private SampleService sampleService;

    @Mock
    private SampleItemService sampleItemService;

    @Mock
    private PathologySampleService pathologySampleService;

    @Mock
    private BarcodeLabelInfoService barcodeLabelInfoService;

    @Mock
    private PatientService patientService;

    @Mock
    private DictionaryService dictionaryService;

    @Mock
    private ObservationHistoryService observationHistoryService;

    private AutowireCapableBeanFactory previousFactory;
    private Object previousMessageUtilInstance;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessageUtilInstance = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);

        when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);
        when(beanFactory.getBean(SampleService.class)).thenReturn(sampleService);
        when(beanFactory.getBean(SampleItemService.class)).thenReturn(sampleItemService);
        when(beanFactory.getBean(PathologySampleService.class)).thenReturn(pathologySampleService);
        when(beanFactory.getBean(BarcodeLabelInfoService.class)).thenReturn(barcodeLabelInfoService);
        when(beanFactory.getBean(PatientService.class)).thenReturn(patientService);
        when(barcodeLabelInfoService.getDataByCode(anyString())).thenReturn(null);

        when(configurationProperties.getPropertyValue(any(Property.class))).thenAnswer(invocation -> {
            Property property = invocation.getArgument(0);
            switch (property) {
            case BAR_CODE_TYPE:
                return "BARCODE";
            case BLOCK_LABEL_BARCODE_WIDTH:
            case BLOCK_LABEL_BARCODE_HEIGHT:
                return "2";
            case BLOCK_LABEL_FIELD_PATIENT_ID:
            case BLOCK_LABEL_FIELD_SPECIMEN_TYPE:
            case BLOCK_LABEL_FIELD_CASE_NUMBER:
                return "false";
            case BLOCK_LABEL_FIELD_BLOCK_ID:
                return "true";
            case MAX_BLOCK_LABEL_PRINTED:
                return "10";
            case FREEZER_LABEL_BARCODE_WIDTH:
            case FREEZER_LABEL_BARCODE_HEIGHT:
                return "2";
            case FREEZER_LABEL_FIELD_PATIENT_ID:
                return "true";
            case FREEZER_LABEL_FIELD_STORAGE_LOCATION:
            case FREEZER_LABEL_FIELD_SPECIMEN_TYPE:
            case FREEZER_LABEL_FIELD_COLLECTION_DATE:
            case FREEZER_LABEL_FIELD_EXPIRY_DATE:
                return "false";
            case MAX_FREEZER_LABEL_PRINTED:
            case MAX_SPECIMEN_LABEL_PRINTED:
                return "10";
            default:
                return "";
            }
        });

        when(messageSource.getMessage(anyString(), any(), anyString(), any())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            if ("date.format".equals(key) || "date.format.formatKey".equals(key)) {
                return "MM/dd/yyyy";
            }
            if ("dateTime.format".equals(key) || "timestamp.format.formatKey".equals(key)) {
                return "MM/dd/yyyy HH:mm";
            }
            if ("time.format".equals(key) || "time.format.formatKey".equals(key)) {
                return "HH:mm";
            }
            if ("timestamp.format.formatKey.12".equals(key)) {
                return "MM/dd/yyyy hh:mm a";
            }
            return invocation.getArgument(2);
        });
        MessageUtil.setMessageSource(messageSource);

        Sample sample = new Sample();
        sample.setId("S-1");
        sample.setAccessionNumber("ACC-1");
        when(sampleService.getSampleByAccessionNumber(anyString())).thenAnswer(
                invocation -> "ACC-1".equals(((String) invocation.getArgument(0)).split("\\.")[0]) ? sample : null);
        Patient patient = new Patient();
        patient.setId("P-123");
        when(sampleService.getPatient(sample)).thenReturn(patient);
        when(patientService.getSubjectNumber(patient)).thenReturn("SUB-42");

        PathologyBlock block = new PathologyBlock();
        block.setId(10);
        block.setBlockNumber(1);
        PathologySample pathologySample = new PathologySample();
        pathologySample.setId(99);
        pathologySample.setBlocks(new java.util.ArrayList<>());
        pathologySample.getBlocks().add(block);
        when(pathologySampleService.getAllMatching("sample.id", "S-1"))
                .thenReturn(java.util.Collections.singletonList(pathologySample));

        SampleItem sampleItem = new SampleItem();
        sampleItem.setSortOrder("1");
        when(sampleItemService.getSampleItemsBySampleId("S-1"))
                .thenReturn(java.util.Collections.singletonList(sampleItem));
        when(sampleItemService.getSampleItemsBySampleIdAndStatus(anyString(), any()))
                .thenReturn(java.util.Collections.singletonList(sampleItem));
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtilInstance);
    }

    @Test
    public void generateLabels_blocksOverMaxWhenOverrideIsFalse() {
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "blockOrder", "11", "false");

        assertEquals(0, getQueuedLabels(labelMaker).size());
    }

    @Test
    public void generateLabels_allowsOverMaxWhenOverrideIsTrue() {
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "blockOrder", "11", "true");

        assertEquals(1, getQueuedLabels(labelMaker).size());
    }

    @Test
    public void generateLabels_allowsOverMaxWhenOverrideIsUppercaseTrue() {
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "blockOrder", "11", "TRUE");

        assertEquals(1, getQueuedLabels(labelMaker).size());
    }

    @Test
    public void generateLabels_freezerOrder_usesSubjectNumberForPatientId() {
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "freezerOrder", "1", "false");

        Label label = getQueuedLabels(labelMaker).get(0);
        List<LabelField> fields = collectFields(label.getAboveFields());
        assertTrue(fields.stream().anyMatch(field -> "SUB-42".equals(field.getValue())));
    }

    @Test
    public void generateLabels_unhandledType_queuesNoLabels() {
        // The dispatcher's terminal else logs an error and emits no labels —
        // pins the invariant that LabelMakerServlet's whitelist must stay in
        // sync with the if/else chain in generateLabels.
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "totallyUnknownType", "1", "false");

        assertEquals(0, getQueuedLabels(labelMaker).size());
    }

    @Test
    public void blockOrder_skipsARetiredBlock() {
        PathologySample pathologySample = pathologySampleService.getAllMatching("sample.id", "S-1").get(0);
        PathologyBlock retiredBlock = new PathologyBlock();
        retiredBlock.setId(11);
        retiredBlock.setBlockNumber(2);
        retiredBlock.setActive(false);
        pathologySample.getBlocks().add(retiredBlock);

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "blockOrder", "1", "false");

        assertEquals(1, getQueuedLabels(labelMaker).size());
    }

    @Test
    public void slideOrder_namesTheSlidesOwnBlock() {
        when(configurationProperties.getPropertyValue(any(Property.class))).thenAnswer(invocation -> {
            Property property = invocation.getArgument(0);
            switch (property) {
            case SLIDE_LABEL_BARCODE_WIDTH:
            case SLIDE_LABEL_BARCODE_HEIGHT:
                return "2";
            case SLIDE_LABEL_FIELD_BLOCK_ID:
                return "true";
            case SLIDE_LABEL_FIELD_PATIENT_ID:
            case SLIDE_LABEL_FIELD_SLIDE_ID:
            case SLIDE_LABEL_FIELD_STAIN_TYPE:
            case SLIDE_LABEL_FIELD_CASE_NUMBER:
                return "false";
            case MAX_SLIDE_LABEL_PRINTED:
                return "10";
            default:
                return "";
            }
        });

        // the fixture's own block, number 1, is the fallback this test must NOT see
        PathologySample pathologySample = pathologySampleService.getAllMatching("sample.id", "S-1").get(0);
        PathologyBlock secondBlock = new PathologyBlock();
        secondBlock.setId(20);
        secondBlock.setBlockNumber(5);
        pathologySample.getBlocks().add(secondBlock);

        PathologySlide slide = new PathologySlide();
        slide.setId(30);
        slide.setSlideNumber(1);
        slide.setBlockId(20);
        when(pathologySampleService.getSlides(99)).thenReturn(java.util.Collections.singletonList(slide));

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "slideOrder", "1", "false");

        Label label = getQueuedLabels(labelMaker).get(0);
        List<LabelField> fields = collectFields(label.getAboveFields());
        assertTrue("the slide's own block names the context", fields.stream().anyMatch(field -> "5".equals(field.getValue())));
        assertTrue("the first-block fallback must not win when the slide records its own block",
                fields.stream().noneMatch(field -> "1".equals(field.getValue())));
    }

    @Test
    public void slideOrder_withNoBlockRecorded_namesTheFirstBlockInUse() {
        when(configurationProperties.getPropertyValue(any(Property.class))).thenAnswer(invocation -> {
            Property property = invocation.getArgument(0);
            switch (property) {
            case SLIDE_LABEL_BARCODE_WIDTH:
            case SLIDE_LABEL_BARCODE_HEIGHT:
                return "2";
            case SLIDE_LABEL_FIELD_BLOCK_ID:
                return "true";
            case SLIDE_LABEL_FIELD_PATIENT_ID:
            case SLIDE_LABEL_FIELD_SLIDE_ID:
            case SLIDE_LABEL_FIELD_STAIN_TYPE:
            case SLIDE_LABEL_FIELD_CASE_NUMBER:
                return "false";
            case MAX_SLIDE_LABEL_PRINTED:
                return "10";
            default:
                return "";
            }
        });

        // a block retired before the slide was printed cannot be what its label points
        // at, so it is passed over for the next one in use
        PathologySample pathologySample = pathologySampleService.getAllMatching("sample.id", "S-1").get(0);
        pathologySample.getBlocks().get(0).setActive(false);
        PathologyBlock blockInUse = new PathologyBlock();
        blockInUse.setId(20);
        blockInUse.setBlockNumber(5);
        pathologySample.getBlocks().add(blockInUse);

        PathologySlide slide = new PathologySlide();
        slide.setId(30);
        slide.setSlideNumber(1);
        when(pathologySampleService.getSlides(99)).thenReturn(java.util.Collections.singletonList(slide));

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "slideOrder", "1", "false");

        Label label = getQueuedLabels(labelMaker).get(0);
        List<LabelField> fields = collectFields(label.getAboveFields());
        assertTrue("a slide that recorded no block is labelled with the case's first block in use, named as"
                + " the bench names it", fields.stream().anyMatch(field -> "5".equals(field.getValue())));
        assertTrue("never with a row id, which is printed on nothing and resolves for nobody",
                fields.stream().noneMatch(field -> "20".equals(field.getValue())));
    }

    /**
     * The stain field printed blank on every slide label, because no stain was
     * passed to it; it now names the slide's stain, and stays blank for a slide
     * with none or with an entry that is gone. Slides sharing a stain look it up
     * once per print.
     */
    @Test
    public void slideOrder_printsTheStainsNameAndBlankForNone() {
        when(configurationProperties.getPropertyValue(any(Property.class))).thenAnswer(invocation -> {
            Property property = invocation.getArgument(0);
            switch (property) {
            case SLIDE_LABEL_BARCODE_WIDTH:
            case SLIDE_LABEL_BARCODE_HEIGHT:
                return "2";
            case SLIDE_LABEL_FIELD_STAIN_TYPE:
                return "true";
            case SLIDE_LABEL_FIELD_PATIENT_ID:
            case SLIDE_LABEL_FIELD_SLIDE_ID:
            case SLIDE_LABEL_FIELD_BLOCK_ID:
            case SLIDE_LABEL_FIELD_CASE_NUMBER:
                return "false";
            case MAX_SLIDE_LABEL_PRINTED:
                return "10";
            default:
                return "";
            }
        });
        when(beanFactory.getBean(DictionaryService.class)).thenReturn(dictionaryService);
        Dictionary stain = new Dictionary();
        stain.setId("77");
        stain.setDictEntry("Haematoxylin and eosin");
        when(dictionaryService.getDataForId("77")).thenReturn(stain);

        PathologySlide stained = slideWithStain(30, "77");
        PathologySlide unstained = slideWithStain(31, null);
        PathologySlide stainGone = slideWithStain(32, "78");
        PathologySlide sameStain = slideWithStain(33, "77");
        when(pathologySampleService.getSlides(99)).thenReturn(List.of(stained, unstained, stainGone, sameStain));

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "slideOrder", "1", "false");

        List<Label> labels = getQueuedLabels(labelMaker);
        assertEquals("one label per slide", 4, labels.size());
        assertEquals("a stained slide's label names its stain", List.of("Haematoxylin and eosin"),
                fieldValues(labels.get(0)));
        assertEquals("a slide with no stain prints the field blank", List.of(""), fieldValues(labels.get(1)));
        assertEquals("and so does one whose stain entry no longer exists", List.of(""), fieldValues(labels.get(2)));
        assertEquals("a second slide of the same stain names it too", List.of("Haematoxylin and eosin"),
                fieldValues(labels.get(3)));
        verify(dictionaryService, times(1)).getDataForId("77");
    }

    /**
     * A slide label scanned to the bare lab number, the same as its block and its
     * order, so the label could not be checked against the block it was cut from.
     * The printed symbol is now the slide's own barcode, while the print count is
     * still kept against the order.
     */
    @Test
    public void slideOrder_printsTheSlidesOwnBarcodeAndCountsPrintsPerOrder() throws Exception {
        when(configurationProperties.getPropertyValue(any(Property.class))).thenAnswer(invocation -> {
            Property property = invocation.getArgument(0);
            switch (property) {
            case BAR_CODE_TYPE:
                return "BARCODE";
            case SLIDE_LABEL_BARCODE_WIDTH:
            case SLIDE_LABEL_BARCODE_HEIGHT:
                return "2";
            case SLIDE_LABEL_FIELD_SLIDE_ID:
                return "true";
            case MAX_SLIDE_LABEL_PRINTED:
                return "10";
            default:
                return "false";
            }
        });
        PathologySlide slide = new PathologySlide();
        slide.setId(30);
        slide.setDesignation("1");
        slide.setBarcode("ACC-1.A1.1");
        slide.setBlockId(10);
        when(pathologySampleService.getSlides(99)).thenReturn(List.of(slide));

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();
        labelMaker.generateLabels("ACC-1", "slideOrder", "1", "false");

        assertEquals("the label carries the slide's own barcode", "ACC-1.A1.1",
                getQueuedLabels(labelMaker).get(0).getCode());
        verify(barcodeLabelInfoService).getDataByCode("ACC-1-S");
        Result decoded = decodeFirstPage(labelMaker.createLabelsAsStream().toByteArray());
        assertEquals("and a scanner reads that barcode off the printed label", "ACC-1.A1.1", decoded.getText());
    }

    @Test
    public void generateLabels_freezerOrder_fallsBackToNationalIdWhenSubjectNumberMissing() {
        Sample sample = sampleService.getSampleByAccessionNumber("ACC-1");
        Patient patient = sampleService.getPatient(sample);
        when(patientService.getSubjectNumber(patient)).thenReturn("");
        when(patientService.getNationalId(patient)).thenReturn("NAT-77");

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();

        labelMaker.generateLabels("ACC-1", "freezerOrder", "1", "false");

        Label label = getQueuedLabels(labelMaker).get(0);
        List<LabelField> fields = collectFields(label.getAboveFields());
        assertTrue(fields.stream().anyMatch(field -> "NAT-77".equals(field.getValue())));
    }

    @Test
    public void createLabelsAsStream_barcodeDecodesToTheLabelCode() throws Exception {
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();
        labelMaker.generateLabels("ACC-1", "freezerOrder", "1", "false");
        String code = getQueuedLabels(labelMaker).get(0).getCode();

        Result decoded = decodeFirstPage(labelMaker.createLabelsAsStream().toByteArray());

        assertEquals(BarcodeFormat.CODE_128, decoded.getBarcodeFormat());
        assertEquals(code, decoded.getText());
    }

    @Test
    public void createLabelsAsStream_qrCodeDecodesToTheLabelCode() throws Exception {
        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();
        labelMaker.setBarcodeType(BarcodeLabelMaker.BarcodeType.QR);
        labelMaker.generateLabels("ACC-1", "freezerOrder", "1", "false");
        String code = getQueuedLabels(labelMaker).get(0).getCode();

        Result decoded = decodeFirstPage(labelMaker.createLabelsAsStream().toByteArray());

        assertEquals(BarcodeFormat.QR_CODE, decoded.getBarcodeFormat());
        assertEquals(code, decoded.getText());
    }

    private Result decodeFirstPage(byte[] pdf) throws Exception {
        return decodeFirstPage(pdf, 300, ImageType.GRAY);
    }

    private Result decodeFirstPage(byte[] pdf, float dpi, ImageType imageType) throws Exception {
        return decodeFirstPage(pdf, dpi, imageType, 1f);
    }

    private Result decodeFirstPage(byte[] pdf, float dpi, ImageType imageType, float widthShare) throws Exception {
        return PdfBarcodes.decode(pdf, 0, dpi, imageType, widthShare);
    }

    private Result decodePage(byte[] pdf, int pageIndex, float dpi, ImageType imageType, float widthShare)
            throws Exception {
        return PdfBarcodes.decode(pdf, pageIndex, dpi, imageType, widthShare);
    }

    private PathologySlide slideWithStain(int id, String stainId) {
        PathologySlide slide = new PathologySlide();
        slide.setId(id);
        slide.setSlideNumber(id);
        slide.setBlockId(10);
        slide.setStainId(stainId);
        return slide;
    }

    private List<String> fieldValues(Label label) {
        List<String> values = new ArrayList<>();
        for (LabelField field : label.getAboveFields()) {
            values.add(field.getValue());
        }
        return values;
    }

    @SuppressWarnings("unchecked")
    /**
     * OGC-1200 FR-I3: an aliquot shares its item's sort order, so {@code labNo.1}
     * printed the item and every aliquot taken from it under one barcode. The item
     * now prints alone, and the aliquot prints its own code.
     */
    @Test
    public void specimen_aSortOrderPrintsTheItemAloneAndAnAliquotItsOwnCode() {
        SampleItem tube = new SampleItem();
        tube.setSortOrder("1");
        tube.setExternalId("ACC-1-1");
        SampleItem aliquot = new SampleItem();
        aliquot.setSortOrder("1");
        aliquot.setExternalId("ACC-1-1.1");
        aliquot.setParentSampleItem(tube);
        org.mockito.Mockito.lenient().when(sampleItemService.getSampleItemsBySampleIdAndStatus(anyString(), any()))
                .thenReturn(List.of(tube, aliquot));
        when(beanFactory.getBean(ObservationHistoryService.class)).thenReturn(observationHistoryService);

        BarcodeLabelMaker itemLabel = new BarcodeLabelMaker();
        itemLabel.generateLabels("ACC-1.1", "specimen", "1", "false");
        BarcodeLabelMaker aliquotLabel = new BarcodeLabelMaker();
        aliquotLabel.generateLabels("ACC-1.1.1", "specimen", "1", "false");

        assertEquals(List.of("ACC-1.1"), getQueuedLabels(itemLabel).stream().map(Label::getCode).toList());
        assertEquals(List.of("ACC-1.1.1"), getQueuedLabels(aliquotLabel).stream().map(Label::getCode).toList());
        assertEquals("the sample lookup ignores what follows a dot, so the address is split at its first", aliquot,
                ReflectionTestUtils.getField(getQueuedLabels(aliquotLabel).get(0), "sampleItem"));
        assertEquals(tube, ReflectionTestUtils.getField(getQueuedLabels(itemLabel).get(0), "sampleItem"));
    }

    /**
     * OGC-1200 FR-I3: an aliquot's freezer label carries the aliquot's own code,
     * not its tube's.
     */
    @Test
    public void freezerOrder_anAliquotCarriesItsOwnCode() {
        SampleItem tube = new SampleItem();
        tube.setSortOrder("1");
        tube.setExternalId("ACC-1-1");
        SampleItem aliquot = new SampleItem();
        aliquot.setSortOrder("1");
        aliquot.setExternalId("ACC-1-1.1");
        aliquot.setParentSampleItem(tube);
        when(sampleItemService.getSampleItemsBySampleIdAndStatus(anyString(), any()))
                .thenReturn(List.of(tube, aliquot));

        BarcodeLabelMaker labelMaker = new BarcodeLabelMaker();
        labelMaker.generateLabels("ACC-1", "freezerOrder", "1", "false");

        assertEquals(List.of("ACC-1.1", "ACC-1.1.1"),
                getQueuedLabels(labelMaker).stream().map(Label::getCode).toList());
    }

    /**
     * OGC-1200 FR-I3: an address of no item or aliquot is told apart from an item
     * whose label is at its print limit, which still gets the override.
     */
    @Test
    public void specimen_anAddressOfNoItemIsMissingButALabelAtItsLimitIsNot() {
        SampleItem tube = new SampleItem();
        tube.setSortOrder("1");
        tube.setExternalId("ACC-1-1");
        org.mockito.Mockito.lenient().when(sampleItemService.getSampleItemsBySampleIdAndStatus(anyString(), any()))
                .thenReturn(List.of(tube));
        when(beanFactory.getBean(ObservationHistoryService.class)).thenReturn(observationHistoryService);
        BarcodeLabelInfo printed = new BarcodeLabelInfo("ACC-1.1");
        for (int i = 0; i < 10; i++) {
            printed.incrementNumPrinted();
        }
        when(barcodeLabelInfoService.getDataByCode("ACC-1.1")).thenReturn(printed);

        BarcodeLabelMaker atLimit = new BarcodeLabelMaker();
        atLimit.generateLabels("ACC-1.1", "specimen", "1", "false");
        BarcodeLabelMaker none = new BarcodeLabelMaker();
        none.generateLabels("ACC-1.5", "specimen", "1", "false");

        assertTrue(getQueuedLabels(atLimit).isEmpty());
        assertFalse(atLimit.specimenItemMissing());
        assertTrue(none.specimenItemMissing());
    }

    private ArrayList<Label> getQueuedLabels(BarcodeLabelMaker labelMaker) {
        return (ArrayList<Label>) ReflectionTestUtils.getField(labelMaker, "labels");
    }

    private List<LabelField> collectFields(Iterable<LabelField> fields) {
        List<LabelField> collectedFields = new ArrayList<>();
        for (LabelField field : fields) {
            collectedFields.add(field);
        }
        return collectedFields;
    }

    @Test
    public void renderer_rejectsExcessiveQuantityBeforeProducingPartialPdf() {
        Label valid = new BlankLabel("VALID");
        Label invalid = new BlankLabel("INVALID");
        invalid.setNumLabels(101);
        BarcodeLabelMaker maker = new BarcodeLabelMaker(new ArrayList<>(List.of(valid, invalid)));
        maker.setOverride("TRUE");
        assertThrows(LabelQuantityRefusedException.class, maker::createLabelsAsStream);
        assertThrows(LabelQuantityRefusedException.class, maker::createLabelsAsStreamWithMaximumPrints);
    }

    @Test
    public void preprint_rejectsEmptyOrExcessiveJobsBeforeAllocatingAccessionNumbers() {
        BarcodeLabelMaker maker = new BarcodeLabelMaker();
        assertThrows(LabelQuantityRefusedException.class,
                () -> maker.generatePrePrintLabels(0, 1, 1, "Test", List.of(), ""));
        assertThrows(LabelQuantityRefusedException.class,
                () -> maker.generatePrePrintLabels(1, 0, 0, "Test", List.of(), ""));
        assertThrows(LabelQuantityRefusedException.class,
                () -> maker.generatePrePrintLabels(Integer.MAX_VALUE, 1, 1, "Test", List.of(), ""));
        assertTrue(maker.getLabels().isEmpty());
    }

    @Test
    public void renderer_printsConfiguredMaximumWithCorrectContent() throws Exception {
        when(configurationProperties.getPropertyValue(Property.MAX_REQUEST_LABEL_QUANTITY)).thenReturn("12");
        Label label = new BlankLabel("CAP-12");
        label.setNumLabels(12);
        BarcodeLabelMaker maker = new BarcodeLabelMaker(new ArrayList<>(List.of(label)));
        byte[] pdf = maker.createLabelsAsStream().toByteArray();
        assertEquals(12, PdfText.pageCount(pdf));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(doc).contains("CAP-12"));
        }
    }

    @Test
    public void renderer_enforcesTotalAcrossLabelDefinitions() throws Exception {
        when(configurationProperties.getPropertyValue(Property.MAX_REQUEST_LABEL_TOTAL)).thenReturn("12");
        Label first = new BlankLabel("FIRST");
        first.setNumLabels(6);
        Label second = new BlankLabel("SECOND");
        second.setNumLabels(6);
        BarcodeLabelMaker maker = new BarcodeLabelMaker(new ArrayList<>(List.of(first, second)));
        assertEquals(12, PdfText.pageCount(maker.createLabelsAsStream().toByteArray()));
        second.setNumLabels(7);
        assertThrows(LabelQuantityRefusedException.class, maker::createLabelsAsStream);
        assertThrows(LabelQuantityRefusedException.class, maker::createLabelsAsStreamWithMaximumPrints);
    }

    @Test
    public void renderer_printsAPresetLabelOnAPageOfThePresetsSize() throws Exception {
        assertPageIsMillimetres(presetLabel(76, 25, "DEV01260000000000001"), 76, 25);
        assertPageIsMillimetres(presetLabel(40, 15, "DEV01260000000000001"), 40, 15);
    }

    @Test
    public void renderer_aShortLabNumberScansOnASmallLabelOnA203DpiPrinter() throws Exception {
        BarcodeLabelMaker maker = new BarcodeLabelMaker(
                new ArrayList<>(List.of(presetLabel(40, 15, "26CPHL000024.1"))));

        Result decoded = decodeFirstPage(maker.createLabelsAsStream().toByteArray(), 203, ImageType.BINARY);

        assertEquals(BarcodeFormat.CODE_128, decoded.getBarcodeFormat());
        assertEquals("26CPHL000024.1", decoded.getText());
    }

    @Test
    public void renderer_printsEachPresetLabelInItsOwnSymbologyInOnePdf() throws Exception {
        BarcodeLabelMaker maker = new BarcodeLabelMaker(
                new ArrayList<>(List.of(presetLabel(76, 25, "DEV01260000000000010", "CODE_128"),
                        presetLabel(40, 15, "DEV01260000000000010.1", "QR"),
                        presetLabel(40, 15, "DEV01260000000000010.1", "DATAMATRIX"))));

        byte[] pdf = maker.createLabelsAsStream().toByteArray();

        assertEquals(BarcodeFormat.CODE_128, decodePage(pdf, 0, 300, ImageType.GRAY, 1f).getBarcodeFormat());
        assertEquals(BarcodeFormat.QR_CODE, decodePage(pdf, 1, 300, ImageType.GRAY, 0.4f).getBarcodeFormat());
        assertEquals(BarcodeFormat.DATA_MATRIX, decodePage(pdf, 2, 300, ImageType.GRAY, 0.4f).getBarcodeFormat());
    }

    @Test
    public void renderer_aDataMatrixLabelPrintsADataMatrixCode() throws Exception {
        BarcodeLabelMaker maker = new BarcodeLabelMaker(
                new ArrayList<>(List.of(presetLabel(76, 25, "DEV01260000000000001.1", "DATAMATRIX"))));

        byte[] pdf = maker.createLabelsAsStream().toByteArray();
        Result decoded = decodeFirstPage(pdf, 300, ImageType.GRAY, 0.4f);

        assertEquals(BarcodeFormat.DATA_MATRIX, decoded.getBarcodeFormat());
        assertEquals("DEV01260000000000001.1", decoded.getText());
        assertTrue("the symbol keeps a white border from the label's top edge", firstDarkRowMm(pdf, 0.4f) > 1f);
    }

    private static float firstDarkRowMm(byte[] pdf, float widthShare) throws Exception {
        float dpi = 300;
        BufferedImage page;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            page = new PDFRenderer(document).renderImageWithDPI(0, dpi, ImageType.BINARY);
        }
        for (int y = 0; y < page.getHeight(); y++) {
            for (int x = 0; x < page.getWidth() * widthShare; x++) {
                if (isDark(page, x, y)) {
                    return y * 25.4f / dpi;
                }
            }
        }
        return Float.MAX_VALUE;
    }

    @Test
    public void renderer_aLongLabNumberScansOnASmallLabelAsA2DCodeOnA203DpiPrinter() throws Exception {
        for (String type : List.of("QR", "DATAMATRIX")) {
            BarcodeLabelMaker maker = new BarcodeLabelMaker(
                    new ArrayList<>(List.of(presetLabel(40, 15, "DEV01260000000000001.1", type))));

            Result decoded = decodeFirstPage(maker.createLabelsAsStream().toByteArray(), 203, ImageType.BINARY, 0.4f);

            assertEquals(type + " on a 40 x 15 mm label", "DEV01260000000000001.1", decoded.getText());
        }
    }

    @Test
    public void narrowestCode128Bar_isTheBarWidthOnThePrintedLabel() throws Exception {
        SnapshotLabel label = presetLabel(40, 15, "DEV01260000000000001.1");
        byte[] pdf = new BarcodeLabelMaker(new ArrayList<>(List.of(label))).createLabelsAsStream().toByteArray();

        float measured = PdfBarcodes.barSpanMm(pdf) / code128Modules("DEV01260000000000001.1");

        assertEquals(measured, BarcodeLabelMaker.narrowestCode128BarMm(label), measured * 0.02f);
        assertTrue("a 22-character lab number on 40 mm prints bars under 0.2 mm",
                BarcodeLabelMaker.narrowestCode128BarMm(label) < 0.2f);
        assertEquals(BarcodeLabelMaker.narrowestCode128BarMm(label) * 76 / 40,
                BarcodeLabelMaker.narrowestCode128BarMm(presetLabel(76, 25, "DEV01260000000000001.1")), 0.001f);
    }

    @Test
    public void narrowestCode128Bar_isUnknownForALabelWithoutAPrintSize() {
        assertEquals(null, BarcodeLabelMaker.narrowestCode128BarMm(new BlankLabel("PLAIN")));
    }

    private static int code128Modules(String code) {
        Barcode128 barcode = new Barcode128();
        barcode.setCode(code);
        barcode.setFont(null);
        barcode.setX(1);
        return Math.round(barcode.getBarcodeSize().getWidth());
    }

    private static boolean isDark(BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) & 0xFF) < 128;
    }

    @Test
    public void renderer_aLabelWithoutAPrintSizeKeepsItsLayoutPage() throws Exception {
        BarcodeLabelMaker maker = new BarcodeLabelMaker(new ArrayList<>(List.of(new BlankLabel("PLAIN"))));

        byte[] pdf = maker.createLabelsAsStream().toByteArray();

        assertEquals(350f, PdfText.pageWidth(pdf, 1), 0.5f);
    }

    private static SnapshotLabel presetLabel(int widthMm, int heightMm, String labNo) {
        return presetLabel(widthMm, heightMm, labNo, "CODE_128");
    }

    private static SnapshotLabel presetLabel(int widthMm, int heightMm, String labNo, String barcodeType) {
        PresetSnapshotDto snapshot = new PresetSnapshotDto();
        PresetSnapshotDto.PresetSnapshotPreset preset = new PresetSnapshotDto.PresetSnapshotPreset();
        preset.setWidthMm(widthMm);
        preset.setHeightMm(heightMm);
        preset.setBarcodeType(barcodeType);
        snapshot.setPreset(preset);
        snapshot.setFields(List.of());
        return new SnapshotLabel(snapshot, labNo);
    }

    private static void assertPageIsMillimetres(Label label, float widthMm, float heightMm) throws Exception {
        byte[] pdf = new BarcodeLabelMaker(new ArrayList<>(List.of(label))).createLabelsAsStream().toByteArray();
        assertEquals("page width of a " + widthMm + " mm label", widthMm * 72f / 25.4f, PdfText.pageWidth(pdf, 1),
                0.5f);
        assertEquals("page height of a " + heightMm + " mm label", heightMm * 72f / 25.4f, PdfText.pageHeight(pdf, 1),
                0.5f);
    }

    @Test
    public void preprint_rejectsMultipliedTotalWithoutIntegerOverflow() {
        when(configurationProperties.getPropertyValue(Property.MAX_REQUEST_LABEL_QUANTITY))
                .thenReturn(Integer.toString(Integer.MAX_VALUE));
        BarcodeLabelMaker maker = new BarcodeLabelMaker();
        LabelQuantityRefusedException ex = assertThrows(LabelQuantityRefusedException.class,
                () -> maker.generatePrePrintLabels(65536, 65536, 0, "Test", List.of(), ""));
        assertEquals(LabelQuantityRefusedException.JOB_TOO_LARGE, ex.getMessageKey());
        assertTrue(maker.getLabels().isEmpty());
    }

    @Test
    public void preprint_allowsOneUnusedLabelKindAndPreservesAccessionPerSet() throws Exception {
        AccessionNumberValidatorFactory factory = org.mockito.Mockito.mock(AccessionNumberValidatorFactory.class);
        IAccessionNumberGenerator generator = org.mockito.Mockito.mock(IAccessionNumberGenerator.class);
        when(beanFactory.getBean(AccessionNumberValidatorFactory.class)).thenReturn(factory);
        when(factory.getGenerator(AccessionFormat.MAIN)).thenReturn(generator);
        when(generator.getNextAvailableAccessionNumber("", true)).thenReturn("PRE-001", "PRE-002");
        BarcodeLabelMaker maker = new BarcodeLabelMaker();
        maker.generatePrePrintLabels(2, 2, 0, "Test facility", List.of(), "");
        byte[] pdf = maker.createLabelsAsStream().toByteArray();
        assertEquals(4, PdfText.pageCount(pdf));
        String text = PdfText.of(pdf);
        assertTrue(text.contains("PRE-001"));
        assertTrue(text.contains("PRE-002"));
        org.mockito.Mockito.verify(generator, org.mockito.Mockito.times(2)).getNextAvailableAccessionNumber("", true);
    }

}
