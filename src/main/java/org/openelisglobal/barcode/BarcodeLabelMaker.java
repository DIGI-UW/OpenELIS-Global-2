package org.openelisglobal.barcode;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.datamatrix.DataMatrixWriter;
import com.google.zxing.datamatrix.encoder.SymbolShapeHint;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.barcode.labeltype.BlankLabel;
import org.openelisglobal.barcode.labeltype.BlockLabel;
import org.openelisglobal.barcode.labeltype.FreezerLabel;
import org.openelisglobal.barcode.labeltype.Label;
import org.openelisglobal.barcode.labeltype.OrderLabel;
import org.openelisglobal.barcode.labeltype.SlideLabel;
import org.openelisglobal.barcode.labeltype.SpecimenLabel;
import org.openelisglobal.barcode.service.BarcodeLabelInfoService;
import org.openelisglobal.barcode.util.BarcodeConfigUtil;
import org.openelisglobal.barcode.util.LabelQuantityPolicy;
import org.openelisglobal.barcode.valueholder.BarcodeLabelInfo;
import org.openelisglobal.common.exception.LIMSInvalidConfigurationException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.AltYearAccessionValidator;
import org.openelisglobal.common.provider.validation.IAccessionNumberGenerator;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.util.DictionaryEntryNames;
import org.openelisglobal.program.valueholder.pathology.PathologyBlock;
import org.openelisglobal.program.valueholder.pathology.PathologySample;
import org.openelisglobal.program.valueholder.pathology.PathologySlide;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.util.AccessionNumberUtil;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.valueholder.Test;
import org.openpdf.text.BadElementException;
import org.openpdf.text.Chunk;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Image;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.Barcode;
import org.openpdf.text.pdf.Barcode128;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.draw.LineSeparator;

/**
 * Class for taking lists of Label objects and turning them into a printable
 * format
 *
 * @author Caleb
 */
public class BarcodeLabelMaker {

    public enum BarcodeType {
        BARCODE, QR, DATAMATRIX;

        public static BarcodeType fromString(String value) {
            for (BarcodeType type : BarcodeType.values()) {
                if (type.name().equalsIgnoreCase(value)) {
                    return type;
                }
            }
            return BARCODE;
        }
    }

    private BarcodeType barcodeType = BarcodeType.BARCODE;

    public BarcodeType getBarcodeType() {
        return barcodeType;
    }

    public void setBarcodeType(BarcodeType barcodeType) {
        this.barcodeType = barcodeType;
    }

    // number of columns for label layout grid
    private static int NUM_COLUMNS = 20;

    /**
     * Width of the canvas every label is laid out on; the fonts and the barcode are
     * sized for it before the label is scaled to its page.
     */
    public static final float LAYOUT_WIDTH = 350;

    private static final float BARCODE_CELL_PADDING = 1;

    private static final int DATAMATRIX_QUIET_ZONE_MODULES = 2;

    // stores labels between generation and creating pdf
    private ArrayList<Label> labels;

    // whether max print numbers should be ignored
    private String override;

    private boolean specimenItemMissing;

    // for audit trail when incrementing num printed
    private String sysUserId;

    private BarcodeLabelInfoService barcodeLabelService;

    /**
     * Lazy initialization of barcodeLabelService. Initializes on first use to
     * ensure SpringContext is ready.
     * 
     * @return BarcodeLabelInfoService instance
     */
    private BarcodeLabelInfoService getBarcodeLabelService() {
        if (barcodeLabelService == null) {
            try {
                barcodeLabelService = SpringContext.getBean(BarcodeLabelInfoService.class);
            } catch (Exception e) {
                LogEvent.logError("BarcodeLabelMaker", "getBarcodeLabelService",
                        "Failed to get BarcodeLabelInfoService from SpringContext: " + e.getMessage());
                throw new RuntimeException("BarcodeLabelInfoService not available", e);
            }
        }
        return barcodeLabelService;
    }

    private static final Set<String> ENTERED_STATUS_SAMPLE_LIST = new HashSet<>();
    private static volatile boolean initialized = false;

    /**
     * Lazy initialization of ENTERED_STATUS_SAMPLE_LIST. Initializes on first use
     * to ensure SpringContext is ready. Thread-safe using double-checked locking
     * pattern.
     * 
     * @return Set containing the status ID for SampleStatus.Entered, or empty set
     *         if initialization fails
     */
    private static Set<String> getEnteredStatusSampleList() {
        if (!initialized) {
            synchronized (ENTERED_STATUS_SAMPLE_LIST) {
                if (!initialized) {
                    try {
                        IStatusService statusService = SpringContext.getBean(IStatusService.class);
                        if (statusService != null) {
                            String statusId = statusService.getStatusID(SampleStatus.Entered);

                            if (statusId != null && !statusId.equals("-1") && !statusId.trim().isEmpty()) {
                                ENTERED_STATUS_SAMPLE_LIST.add(statusId);
                            } else {
                                LogEvent.logError("BarcodeLabelMaker", "getEnteredStatusSampleList",
                                        "SampleStatus.Entered not found in database. Status ID: " + statusId);
                            }
                        } else {
                            LogEvent.logError("BarcodeLabelMaker", "getEnteredStatusSampleList",
                                    "IStatusService bean not available from SpringContext");
                        }
                    } catch (NumberFormatException e) {
                        LogEvent.logError("BarcodeLabelMaker", "getEnteredStatusSampleList",
                                "Failed to parse status ID: " + e.getMessage());
                    } catch (Exception e) {
                        LogEvent.logError("BarcodeLabelMaker", "getEnteredStatusSampleList",
                                "Failed to initialize ENTERED_STATUS_SAMPLE_LIST: " + e.getMessage());
                    } finally {
                        // Mark as initialized to prevent repeated attempts, even if initialization
                        // failed
                        // This prevents performance issues from repeated synchronization attempts
                        initialized = true;
                    }
                }
            }
        }
        return ENTERED_STATUS_SAMPLE_LIST;
    }

    public BarcodeLabelMaker() {
        labels = new ArrayList<>();
        this.barcodeType = BarcodeType
                .fromString(ConfigurationProperties.getInstance().getPropertyValue(Property.BAR_CODE_TYPE));
    }

    public BarcodeLabelMaker(Label label) {
        labels = new ArrayList<>();
        labels.add(label);
        // Initialize barcodeType from configuration (same as no-arg constructor)
        this.barcodeType = BarcodeType
                .fromString(ConfigurationProperties.getInstance().getPropertyValue(Property.BAR_CODE_TYPE));
    }

    public BarcodeLabelMaker(ArrayList<Label> labels) {
        this.labels = labels;
        // Initialize barcodeType from configuration (same as no-arg constructor)
        this.barcodeType = BarcodeType
                .fromString(ConfigurationProperties.getInstance().getPropertyValue(Property.BAR_CODE_TYPE));
    }

    public ArrayList<Label> getLabels() {
        return labels;
    }

    /**
     * Whether a specimen label was asked for an address that names no sample item
     * or aliquot of the order. A label left out only because it reached its print
     * limit does not count: its item is there.
     */
    public boolean specimenItemMissing() {
        return specimenItemMissing;
    }

    public void generatePrePrintLabels(Integer numSetsOfLabels, Integer numOrderLabelsPerSet,
            Integer numSpecimenLabelsPerSet, String facilityName, List<Test> tests, String startingAt)
            throws LIMSInvalidConfigurationException {
        LabelQuantityPolicy.require(numSetsOfLabels, 1);
        LabelQuantityPolicy.require(numOrderLabelsPerSet, 0);
        LabelQuantityPolicy.require(numSpecimenLabelsPerSet, 0);
        if (numOrderLabelsPerSet == 0 && numSpecimenLabelsPerSet == 0) {
            LabelQuantityPolicy.require(0, 1);
        }
        LabelQuantityPolicy
                .requireTotal((long) numSetsOfLabels * ((long) numOrderLabelsPerSet + numSpecimenLabelsPerSet));
        IAccessionNumberGenerator accessionValidator = null;
        if (Boolean
                .valueOf(ConfigurationProperties.getInstance().getPropertyValue(Property.USE_ALT_ACCESSION_PREFIX))) {
            accessionValidator = AccessionNumberUtil.getAltAccessionNumberGenerator();
            ((AltYearAccessionValidator) accessionValidator).setOverrideStartingAt(startingAt);
        }
        for (int i = 0; i < numSetsOfLabels; ++i) {
            String accessionNumber = genNextPrePrintedAccessionNumber(accessionValidator, startingAt);
            if (numOrderLabelsPerSet > 0) {
                OrderLabel orderLabel = new OrderLabel(accessionNumber, facilityName);
                orderLabel.setNumLabels(numOrderLabelsPerSet);
                labels.add(orderLabel);
            }
            if (numSpecimenLabelsPerSet > 0) {
                SpecimenLabel specimenLabel = new SpecimenLabel(accessionNumber, facilityName, tests);
                specimenLabel.setNumLabels(numSpecimenLabelsPerSet);
                labels.add(specimenLabel);
            }
        }
    }

    private String genNextPrePrintedAccessionNumber(IAccessionNumberGenerator accessionValidator, String startingAt)
            throws LIMSInvalidConfigurationException {
        if (accessionValidator == null) {
            accessionValidator = AccessionNumberUtil.getMainAccessionNumberGenerator();
        }
        // if (GenericValidator.isBlankOrNull(startingAt)) {
        return accessionValidator.getNextAvailableAccessionNumber("", true);
        // } else {
        // return accessionValidator.getNextAccessionNumber("", true);
        // }
    }

    /**
     * Create all labels that were requested and place them into the provided list
     * of labels
     *
     * @param labels    A list that the generated labels should be placed into
     * @param labNo     The labNo that should appear on the bar codes
     * @param patientId The id belonging to the patient that should appear on the
     *                  label
     * @param type      The type of bar code that should be created
     * @param quantity  The number of labels that should be printed
     * @param request   This is used to attribute this action to a user
     */
    public void generateLabels(String labNo, String type, String quantity, String override) {

        SampleService sampleService = SpringContext.getBean(SampleService.class);
        SampleItemService sampleItemService = SpringContext.getBean(SampleItemService.class);
        PathologySampleService pathologySampleService = SpringContext.getBean(PathologySampleService.class);
        if ("default".equals(type)) {
            // add 2 order label per default
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            OrderLabel orderLabel = new OrderLabel(sampleService.getPatient(sample), sample, labNo);
            int orderQuantity = BarcodeConfigUtil.parseIntSafe(
                    ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_ORDER_LABEL_PRINTED), 1);
            orderLabel.setNumLabels(orderQuantity);
            orderLabel.linkBarcodeLabelInfo();
            // get sysUserId from login module
            orderLabel.setSysUserId(sysUserId);
            if (shouldQueueLabel(orderLabel, orderQuantity, override)) {
                labels.add(orderLabel);
            }

            // 1 specimen label per sampleitem — use getSampleItemsBySampleId (no status
            // filter) for all workflows. The status filter was meant to exclude drafts but
            // at the label step the order is already submitted, and clinical items may not
            // be in Entered status depending on the save path.
            List<SampleItem> sampleItemList = sampleItemService.getSampleItemsBySampleId(sample.getId());
            boolean isEnvOrVector = isEnvOrVectorSample(sample);
            for (SampleItem sampleItem : sampleItemList) {
                SpecimenLabel specLabel = isEnvOrVector ? buildEnvSpecimenLabel(sample, sampleItem, labNo)
                        : new SpecimenLabel(sampleService.getPatient(sample), sample, sampleItem, labNo);
                int specimenQuantity = BarcodeConfigUtil.parseIntSafe(
                        ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_SPECIMEN_LABEL_PRINTED),
                        1);
                specLabel.setNumLabels(specimenQuantity);
                specLabel.linkBarcodeLabelInfo();
                specLabel.setSysUserId(sysUserId);
                if (shouldQueueLabel(specLabel, specimenQuantity, override)) {
                    labels.add(specLabel);
                }
            }
            // order case
        } else if ("order".equals(type)) {
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            OrderLabel orderLabel = new OrderLabel(sampleService.getPatient(sample), sample, labNo);
            int requestedQuantity = BarcodeConfigUtil.parseIntSafe(quantity, 1);
            orderLabel.setNumLabels(requestedQuantity);
            orderLabel.linkBarcodeLabelInfo();
            // get sysUserId from login module
            orderLabel.setSysUserId(sysUserId);
            if (shouldQueueLabel(orderLabel, requestedQuantity, override)) {
                labels.add(orderLabel);
            }

            // individual specimen case
        } else if ("specimen".equals(type)) {
            int separatorIndex = labNo.lastIndexOf(".");
            SpecimenAddress.Parts parts = SpecimenAddress
                    .split(labNo, accession -> sampleService.getSampleByAccessionNumber(accession) != null)
                    .orElse(new SpecimenAddress.Parts(separatorIndex >= 0 ? labNo.substring(0, separatorIndex) : labNo,
                            separatorIndex >= 0 ? labNo.substring(separatorIndex + 1) : null));
            labNo = parts.accession();
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            boolean isEnvOrVectorSpec = isEnvOrVectorSample(sample);
            List<SampleItem> sampleItemList = isEnvOrVectorSpec
                    ? sampleItemService.getSampleItemsBySampleId(sample.getId())
                    : sampleItemService.getSampleItemsBySampleIdAndStatus(sample.getId(), getEnteredStatusSampleList());
            specimenItemMissing = sampleItemList.stream().noneMatch(item -> SpecimenAddress.addresses(item, parts));
            for (SampleItem sampleItem : sampleItemList) {
                if (SpecimenAddress.addresses(sampleItem, parts)) {
                    SpecimenLabel specLabel = isEnvOrVectorSpec ? buildEnvSpecimenLabel(sample, sampleItem, labNo)
                            : new SpecimenLabel(sampleService.getPatient(sample), sample, sampleItem, labNo);
                    int requestedQuantity = BarcodeConfigUtil.parseIntSafe(quantity, 1);
                    specLabel.setNumLabels(requestedQuantity);
                    specLabel.linkBarcodeLabelInfo();
                    specLabel.setSysUserId(sysUserId);
                    if (shouldQueueLabel(specLabel, requestedQuantity, override)) {
                        labels.add(specLabel);
                    }
                }
            }
            // all specimen for an order case
        } else if ("specimenOrder".equals(type)) {
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            boolean isEnvOrVectorSpecOrder = isEnvOrVectorSample(sample);
            List<SampleItem> sampleItemList = isEnvOrVectorSpecOrder
                    ? sampleItemService.getSampleItemsBySampleId(sample.getId())
                    : sampleItemService.getSampleItemsBySampleIdAndStatus(sample.getId(), getEnteredStatusSampleList());
            for (SampleItem sampleItem : sampleItemList) {
                SpecimenLabel specLabel = isEnvOrVectorSpecOrder ? buildEnvSpecimenLabel(sample, sampleItem, labNo)
                        : new SpecimenLabel(sampleService.getPatient(sample), sample, sampleItem, labNo);
                int requestedQuantity = BarcodeConfigUtil.parseIntSafe(quantity, 1);
                specLabel.setNumLabels(requestedQuantity);
                specLabel.linkBarcodeLabelInfo();
                specLabel.setSysUserId(sysUserId);
                if (shouldQueueLabel(specLabel, requestedQuantity, override)) {
                    labels.add(specLabel);
                }
            }
            // all blocks for an order case
        } else if ("blockOrder".equals(type)) {
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            List<PathologySample> pathologySamples = pathologySampleService.getAllMatching("sample.id", sample.getId());
            List<SampleItem> sampleItems = sampleItemService.getSampleItemsBySampleId(sample.getId());
            String specimenType = resolveSpecimenTypeContext(sampleItems);
            for (PathologySample pathologySample : pathologySamples) {
                for (PathologyBlock block : pathologySample.getBlocks()) {
                    if (!block.isActive()) {
                        continue;
                    }
                    BlockLabel label = new BlockLabel(sampleService.getPatient(sample), sample, pathologySample, block,
                            labNo, specimenType);
                    int requestedQuantity = BarcodeConfigUtil.parseIntSafe(quantity, 1);
                    label.setNumLabels(requestedQuantity);
                    label.linkBarcodeLabelInfo();
                    // get sysUserId from login module
                    label.setSysUserId(sysUserId);
                    if (shouldQueueLabel(label, requestedQuantity, override)) {
                        labels.add(label);
                    }
                }
            }
            // all slide for an order case
        } else if ("slideOrder".equals(type)) {
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            List<PathologySample> pathologySamples = pathologySampleService.getAllMatching("sample.id", sample.getId());
            // slides on one order mostly share a few stains, so each is looked up once
            Map<String, String> stainNames = new HashMap<>();
            for (PathologySample pathologySample : pathologySamples) {
                String caseNumber = pathologySample.getId() != null ? String.valueOf(pathologySample.getId()) : "";
                // slides are lazy and this case was loaded in a transaction that has closed
                for (PathologySlide slide : pathologySampleService.getSlides(pathologySample.getId())) {
                    if (!slide.isActive()) {
                        continue;
                    }
                    String blockId = blockContextFor(slide, pathologySample);
                    SlideLabel label = new SlideLabel(sampleService.getPatient(sample), sample, pathologySample, slide,
                            labNo, stainNameOf(slide, stainNames), blockId, caseNumber);
                    int requestedQuantity = BarcodeConfigUtil.parseIntSafe(quantity, 1);
                    label.setNumLabels(requestedQuantity);
                    label.linkBarcodeLabelInfo();
                    // get sysUserId from login module
                    label.setSysUserId(sysUserId);
                    if (shouldQueueLabel(label, requestedQuantity, override)) {
                        labels.add(label);
                    }
                }
            }
            // all freezer for an order case (one label per sample item, barcode =
            // the item's specimen code)
        } else if ("freezerOrder".equals(type)) {
            Sample sample = sampleService.getSampleByAccessionNumber(labNo);
            List<SampleItem> sampleItemList = sampleItemService.getSampleItemsBySampleIdAndStatus(sample.getId(),
                    getEnteredStatusSampleList());
            for (SampleItem sampleItem : sampleItemList) {
                String itemCode = SpecimenAddress.codeOf(sampleItem, labNo);
                FreezerLabel label = new FreezerLabel(itemCode,
                        resolvePatientIdentifier(sampleService.getPatient(sample)), "",
                        resolveSpecimenTypeForItem(sampleItem), "", "");
                int requestedQuantity = BarcodeConfigUtil.parseIntSafe(quantity, 1);
                label.setNumLabels(requestedQuantity);
                label.linkBarcodeLabelInfo();
                label.setSysUserId(sysUserId);
                if (shouldQueueLabel(label, requestedQuantity, override)) {
                    labels.add(label);
                }
            }
            // blank case
        } else if ("blank".equals(type)) {
            BlankLabel blankLabel = new BlankLabel(labNo);
            blankLabel.linkBarcodeLabelInfo();
            // get sysUserId from login module
            blankLabel.setSysUserId(sysUserId);
            if (shouldQueueLabel(blankLabel, blankLabel.getNumLabels(), override)) {
                labels.add(blankLabel);
            }
        } else {
            // No matching branch — keep LabelMakerServlet's whitelist and this
            // dispatcher in sync. Without this trace, an unhandled type yields
            // an empty PDF that the servlet renders as a misleading
            // "max reached / Override?" page.
            LogEvent.logError("BarcodeLabelMaker", "generateLabels",
                    "Unhandled label type '" + type + "' for labNo " + labNo + " — no labels generated");
        }

    }

    private boolean shouldQueueLabel(Label label, int requestedQuantity, String override) {
        boolean overrideEnabled = "true".equalsIgnoreCase(override);
        if (!overrideEnabled && requestedQuantity > label.getMaxNumLabels()) {
            LogEvent.logError("BarcodeLabelMaker", "generateLabels",
                    "Requested quantity exceeds configured max for label code " + label.getCode());
            return false;
        }
        return label.checkIfPrintable() || overrideEnabled;
    }

    private String resolveSpecimenTypeContext(List<SampleItem> sampleItems) {
        if (sampleItems == null) {
            return "";
        }
        for (SampleItem item : sampleItems) {
            String specimenType = resolveSpecimenTypeForItem(item);
            if (StringUtils.isNotBlank(specimenType)) {
                return specimenType;
            }
        }
        return "";
    }

    private String resolveSpecimenTypeForItem(SampleItem sampleItem) {
        if (sampleItem == null || sampleItem.getTypeOfSample() == null) {
            return "";
        }
        return StringUtils.defaultString(sampleItem.getTypeOfSample().getLocalizedName());
    }

    private boolean isEnvOrVectorSample(Sample sample) {
        ObservationHistoryService observationHistoryService = SpringContext.getBean(ObservationHistoryService.class);
        String workflowType = observationHistoryService.getRawValueForSample(ObservationType.ENV_WORKFLOW_TYPE,
                sample.getId());
        return "environmental".equals(workflowType) || "vector".equals(workflowType);
    }

    private SpecimenLabel buildEnvSpecimenLabel(Sample sample, SampleItem sampleItem, String labNo) {
        SampleService sampleService = SpringContext.getBean(SampleService.class);
        return new SpecimenLabel(sampleService.getPatient(sample), sample, sampleItem, labNo);
    }

    /**
     * The stain a slide carries, by its dictionary name; a slide with no stain, or
     * one whose entry is gone, prints a blank stain. Names already looked up for
     * this request are reused from {@code stainNames}.
     */
    private String stainNameOf(PathologySlide slide, Map<String, String> stainNames) {
        return stainNames.computeIfAbsent(slide.getStainId(), stainId -> DictionaryEntryNames
                .localizedNameOf(SpringContext.getBean(DictionaryService.class), stainId).orElse(""));
    }

    /**
     * Names the block a slide's label points to: the slide's own recorded block, or
     * the case's first block in use for a slide that never recorded one.
     */
    private String blockContextFor(PathologySlide slide, PathologySample pathologySample) {
        if (pathologySample == null || pathologySample.getBlocks() == null) {
            return "";
        }
        Integer blockId = slide.getBlockId();
        if (blockId != null) {
            for (PathologyBlock block : pathologySample.getBlocks()) {
                if (block != null && blockId.equals(block.getId())) {
                    return block.displayIdentifier();
                }
            }
        }
        for (PathologyBlock block : pathologySample.getBlocks()) {
            if (block != null && block.isActive()) {
                return block.displayIdentifier();
            }
        }
        return "";
    }

    private String resolvePatientIdentifier(Patient patient) {
        if (patient == null || patient.getId() == null) {
            return "";
        }
        PatientService patientService = SpringContext.getBean(PatientService.class);
        String patientIdentifier = patientService.getSubjectNumber(patient);
        if (StringUtils.isNotBlank(patientIdentifier)) {
            return patientIdentifier;
        }
        patientIdentifier = patientService.getNationalId(patient);
        return StringUtils.defaultString(patientIdentifier);
    }

    private void validateRenderQuantities() {
        long total = 0;
        for (Label label : labels) {
            LabelQuantityPolicy.require(label.getNumLabels(), 0);
            total += label.getNumLabels();
            LabelQuantityPolicy.requireTotal(total);
        }
    }

    /**
     * Creates a PDF as a stream of all the stored labels
     *
     * @return Stream of all labels that have been generated
     */
    public ByteArrayOutputStream createLabelsAsStream() {
        validateRenderQuantities();
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        if (labels.isEmpty()) {
            LogEvent.logError("BarcodeLabelMaker", "createLabelsAsStream", "Labels list is empty!");
            return stream;
        }
        try {
            Document document = new Document();
            PdfWriter writer = PdfWriter.getInstance(document, stream);
            document.open();

            for (Label label : labels) {
                for (int i = 0; i < label.getNumLabels(); ++i) {
                    // a ratio is used with set width so that font size
                    // does not need to be adjusted
                    float ratio = label.getHeight() / label.getWidth();
                    label.pdfWidth = LAYOUT_WIDTH;
                    label.pdfHeight = label.pdfWidth * ratio;
                    drawLabel(label, writer, document);
                    // label.incrementNumPrinted();
                }
            }
            document.close();
            writer.close();
        } catch (Exception e) {
            LogEvent.logError(e);
        }

        return stream;
    }

    /**
     * Creates a PDF as a stream of all the stored labels
     *
     * @return Stream of all labels that have been generated
     */
    public ByteArrayOutputStream createLabelsAsStreamWithMaximumPrints() {
        validateRenderQuantities();
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        if (labels.isEmpty()) {
            return stream;
        }
        try {
            Document document = new Document();
            PdfWriter writer = PdfWriter.getInstance(document, stream);
            document.open();
            for (Label label : labels) {
                for (int i = 0; i < label.getNumLabels(); ++i) {
                    if (label.checkIfPrintable() || "true".equalsIgnoreCase(override)) {
                        // a ratio is used with set width so that font size
                        // does not need to be adjusted
                        float ratio = label.getHeight() / label.getWidth();
                        label.pdfWidth = LAYOUT_WIDTH;
                        label.pdfHeight = label.pdfWidth * ratio;
                        drawLabel(label, writer, document);
                        label.incrementNumPrinted();
                    }
                }
                try {
                    upsertLabelInfo(label);
                } catch (jakarta.persistence.OptimisticLockException | org.hibernate.StaleObjectStateException e) {
                    // Tolerate concurrent print requests racing to update the same label row
                    LogEvent.logWarn("BarcodeLabelMaker", "createLabelsAsStreamWithMaximumPrints",
                            "Optimistic lock on label print count (concurrent request): " + e.getMessage());
                } catch (jakarta.persistence.PersistenceException e) {
                    // Unique-constraint violation — a concurrent request inserted the same code
                    // between our getDataByCode check and our insert. Recover by merging into
                    // the winning row instead of failing the whole print request.
                    mergePrintIncrementAfterRace(label, e);
                } catch (RuntimeException e) {
                    throw e;
                }
            }
            document.close();
            writer.close();
        } catch (DocumentException | IOException e) {
            LogEvent.logDebug(e);
        }

        return stream;
    }

    private void upsertLabelInfo(Label label) {
        BarcodeLabelInfo info = label != null ? label.getLabelInfo() : null;
        if (info == null) {
            return;
        }
        // If the info object has no DB id, a row for this code may already exist from a
        // previous print. Load it and merge our increment rather than blindly
        // inserting.
        if (info.getId() == null || (info.getId() instanceof String && ((String) info.getId()).isBlank())) {
            String code = info.getCode();
            if (code != null && !code.isBlank()) {
                BarcodeLabelInfo existing = getBarcodeLabelService().getDataByCode(code);
                if (existing != null) {
                    existing.setNumPrinted(existing.getNumPrinted() + info.getNumPrinted());
                    existing.setSysUserId(sysUserId);
                    label.setLabelInfo(existing);
                    info = existing;
                }
            }
        }
        getBarcodeLabelService().save(info);
    }

    private void mergePrintIncrementAfterRace(Label label, RuntimeException originalError) {
        BarcodeLabelInfo losingInfo = label != null ? label.getLabelInfo() : null;
        String code = losingInfo != null ? losingInfo.getCode() : null;
        int delta = losingInfo != null ? losingInfo.getNumPrinted() : 0;
        if (code == null || delta <= 0) {
            LogEvent.logWarn("BarcodeLabelMaker", "mergePrintIncrementAfterRace",
                    "Unique-constraint conflict on label code " + code + " with no recoverable delta: "
                            + originalError.getMessage());
            return;
        }
        try {
            BarcodeLabelInfo persisted = getBarcodeLabelService().getDataByCode(code);
            if (persisted == null) {
                LogEvent.logWarn("BarcodeLabelMaker", "mergePrintIncrementAfterRace", "Constraint conflict on " + code
                        + " but no persisted row resolvable; " + "print count for this request not recorded.");
                return;
            }
            persisted.setNumPrinted(persisted.getNumPrinted() + delta);
            persisted.setSysUserId(sysUserId);
            getBarcodeLabelService().save(persisted);
            label.setLabelInfo(persisted);
        } catch (RuntimeException retryEx) {
            LogEvent.logError("BarcodeLabelMaker", "mergePrintIncrementAfterRace",
                    "Failed to merge label print count after constraint conflict for code " + code + ": "
                            + retryEx.getMessage());
        }
    }

    // parse label info to draw label and add to document
    /**
     * Draws a label as a PDF page and adds the page to the document
     *
     * @param label    The label to draw as a pdf "page"
     * @param writer   The writer for the pdf stream
     * @param document The document to add the label "page" to
     * @throws DocumentException
     * @throws IOException
     */
    private void drawLabel(Label label, PdfWriter writer, Document document) throws DocumentException, IOException {
        // set up document and grid
        float pageScale = pageScale(label);
        Rectangle rec = new Rectangle(label.pdfWidth * pageScale, label.pdfHeight * pageScale);
        document.setPageSize(rec);
        document.newPage();

        BarcodeType symbology = label.getBarcodeType() != null ? label.getBarcodeType() : barcodeType;
        if (symbology == BarcodeType.BARCODE) {
            PdfPTable table = new PdfPTable(NUM_COLUMNS);
            table.getDefaultCell().setBorder(Rectangle.NO_BORDER);
            table.setTotalWidth(label.pdfWidth - (2 * label.getMargin()));
            table.setLockedWidth(true);

            // add above fields into table
            Iterable<LabelField> fields = label.getAboveFields();
            if (fields != null) {
                for (LabelField field : fields) {
                    if (field.isStartNewline()) {
                        table.completeRow();
                    }
                    table.addCell(createFieldAsPDFField(label, field));
                }
                table.completeRow();
            }

            // add bar code
            if (label.getScaledBarcodeSpace() != NUM_COLUMNS) {
                table.addCell(createSpacerCell((NUM_COLUMNS - label.getScaledBarcodeSpace()) / 2));
                table.addCell(create128Barcode(label, writer, label.getScaledBarcodeSpace()));
                table.addCell(createSpacerCell((NUM_COLUMNS - label.getScaledBarcodeSpace()) / 2));
            } else {
                table.addCell(create128Barcode(label, writer, label.getScaledBarcodeSpace()));
            }

            // add below fields into table
            Iterable<LabelField> belowFields = label.getBelowFields();
            if (belowFields != null) {
                for (LabelField field : belowFields) {
                    if (field.isStartNewline()) {
                        table.completeRow();
                    }
                    table.addCell(createFieldAsPDFField(label, field));
                }
                table.completeRow();
            }

            // convert table to image, scale image, and center it on document
            document.add(scaleCentreTableAsImage(label, writer, table, false));
        } else {
            // QR code layout with QR on left, fields on right
            PdfPTable mainTable = new PdfPTable(2); // 2 columns for QR and fields
            mainTable.getDefaultCell().setBorder(Rectangle.NO_BORDER);
            mainTable.setTotalWidth(label.pdfWidth - (2 * label.getMargin()));
            mainTable.setLockedWidth(true);
            float[] columnWidths = { 0.4f, 0.6f }; // 40% for QR, 60% for fields
            mainTable.setWidths(columnWidths);

            // Left column - QR or DataMatrix code
            PdfPCell qrCell = createMatrixCode(label, symbology, 1);
            qrCell.setHorizontalAlignment(PdfPCell.ALIGN_CENTER);
            qrCell.setVerticalAlignment(PdfPCell.ALIGN_MIDDLE);
            mainTable.addCell(qrCell);

            // Right column - Fields Table
            PdfPTable fieldsTable = new PdfPTable(1);
            fieldsTable.getDefaultCell().setBorder(Rectangle.NO_BORDER);
            fieldsTable.setWidthPercentage(100);

            // Add code text in larger font and bold
            org.openpdf.text.Font boldFont = new org.openpdf.text.Font(label.getValueFont());
            boldFont.setSize(15); // Larger font size
            boldFont.setStyle(org.openpdf.text.Font.BOLD);

            String codeForText = label.getCode();
            if (codeForText == null) {
                codeForText = "";
            }
            Paragraph codeText = new Paragraph(codeForText, boldFont);
            codeText.setAlignment(Paragraph.ALIGN_CENTER);
            PdfPCell codeCell = new PdfPCell(codeText);
            codeCell.setBorder(Rectangle.NO_BORDER);
            codeCell.setPadding(1);
            fieldsTable.addCell(codeCell);

            // Add above fields
            Iterable<LabelField> fields = label.getAboveFields();
            if (fields != null) {
                for (LabelField field : fields) {
                    fieldsTable.addCell(createFieldAsPDFField(label, field));
                }
            }

            // Add below fields
            Iterable<LabelField> belowFields = label.getBelowFields();
            if (belowFields != null) {
                for (LabelField field : belowFields) {
                    fieldsTable.addCell(createFieldAsPDFField(label, field));
                }
            }

            PdfPCell fieldsCell = new PdfPCell(fieldsTable);
            fieldsCell.setBorder(Rectangle.NO_BORDER);
            fieldsCell.setPadding(5);
            mainTable.addCell(fieldsCell);

            document.add(scaleCentreTableAsImage(label, writer, mainTable, true));
        }
    }

    /**
     * Converts table to a scaled, centered image
     *
     * @param label           The label to specify the dimensions
     * @param writer          For the stream
     * @param table           The table to convert and scale
     * @param keepProportions Scale width and height together instead of only
     *                        stretching the height to the label
     * @return An image representation of the table
     * @throws BadElementException
     */
    private Image scaleCentreTableAsImage(Label label, PdfWriter writer, PdfPTable table, boolean keepProportions)
            throws BadElementException {
        PdfContentByte cb = writer.getDirectContent();
        PdfTemplate template = cb.createTemplate(table.getTotalWidth(), table.getTotalHeight());
        table.writeSelectedRows(0, -1, 0, table.getTotalHeight(), template);
        Image labelAsImage = Image.getInstance(template);
        if (keepProportions) {
            // Scaling only the height stretches the content; a QR code with
            // non-square modules does not scan.
            labelAsImage.scaleToFit(label.pdfWidth - (2 * label.getMargin()),
                    label.pdfHeight - (2 * label.getMargin()));
        } else {
            labelAsImage.scaleAbsoluteHeight(label.pdfHeight - (2 * label.getMargin()));
        }
        float pageScale = pageScale(label);
        float width = labelAsImage.getScaledWidth() * pageScale;
        float height = labelAsImage.getScaledHeight() * pageScale;
        labelAsImage.scaleAbsolute(width, height);
        labelAsImage.setAbsolutePosition((label.pdfWidth * pageScale - width) / 2,
                (label.pdfHeight * pageScale - height) / 2);
        return labelAsImage;
    }

    /**
     * Points per layout unit. Every label is laid out on a canvas 350 wide, which
     * the fonts and barcode are sized for; a label that knows its print size is
     * then drawn on a page of that size, the whole layout scaled to it (OGC-1445).
     */
    private static float pageScale(Label label) {
        Float widthMm = label.getPrintWidthMm();
        if (widthMm == null || widthMm <= 0 || label.pdfWidth <= 0) {
            return 1f;
        }
        return widthMm * 72f / 25.4f / label.pdfWidth;
    }

    /**
     * Create code 128 bar code with bar code as text below bar code
     *
     * @param label   The label containing the bar code
     * @param writer  For the stream
     * @param colspan The number of columns the bar code will span
     * @return Cell containing bar code with bar code text
     * @throws DocumentException
     * @throws IOException
     */
    private PdfPCell create128Barcode(Label label, PdfWriter writer, int colspan)
            throws DocumentException, IOException {
        Barcode128 barcode = code128(label);
        PdfPCell cell = new PdfPCell(barcode.createImageWithBarcode(writer.getDirectContent(), null, null), true);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setColspan(colspan);
        cell.setPadding(BARCODE_CELL_PADDING);
        return cell;
    }

    private static Barcode128 code128(Label label) {
        Barcode128 barcode = new Barcode128();
        barcode.setCodeType(Barcode.CODE128);
        String code = label.getCode();
        if (code == null || code.trim().isEmpty()) {
            code = ""; // Use empty string if code is null
        }
        barcode.setCode(code);
        String codeLabel = label.getCodeLabel();
        if (codeLabel == null) {
            codeLabel = code;
        }
        barcode.setAltText(codeLabel);
        // shrink bar code height inversely with number of text rows
        barcode.setBarHeight((10 - (label.getNumTextRowsBefore() + label.getNumTextRowsAfter())) * 30 / 10);
        return barcode;
    }

    /**
     * The width in millimetres of the narrowest bar of this label's Code 128
     * barcode as printed (OGC-1445): the barcode is stretched across its cell on
     * the layout canvas, and the canvas is scaled to the label's print width.
     *
     * @return the bar width, or null when the label has no print width
     */
    public static Float narrowestCode128BarMm(Label label) {
        Float widthMm = label.getPrintWidthMm();
        if (widthMm == null || widthMm <= 0) {
            return null;
        }
        Barcode128 barcode = code128(label);
        float cellWidth = (LAYOUT_WIDTH - 2 * label.getMargin()) * label.getScaledBarcodeSpace() / NUM_COLUMNS
                - 2 * BARCODE_CELL_PADDING;
        return barcode.getX() * cellWidth / barcode.getBarcodeSize().getWidth() * widthMm / LAYOUT_WIDTH;
    }

    /**
     * Create code 128 bar code without bar code as text below bar code Recommended
     * for large fonts
     *
     * @param label   The label containing the bar code
     * @param writer  For the stream
     * @param colspan The number of columns the bar code will span
     * @return Cell containing bar code
     * @throws DocumentException
     * @throws IOException
     */
    @SuppressWarnings("unused")
    private PdfPCell create128BarcodeNoText(Label label, PdfWriter writer, int colspan)
            throws DocumentException, IOException {
        Barcode128 barcode = new Barcode128();
        barcode.setCodeType(Barcode.CODE128);
        String code = label.getCode();
        if (code == null || code.trim().isEmpty()) {
            code = ""; // Use empty string if code is null
        }
        barcode.setCode(code);
        barcode.setFont(null);
        // shrink bar code height inversely with number of text rows
        barcode.setBarHeight((10 - (label.getNumTextRowsBefore() + label.getNumTextRowsAfter())) * 30 / 10);
        PdfPCell cell = new PdfPCell(barcode.createImageWithBarcode(writer.getDirectContent(), null, null), true);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setColspan(colspan);
        cell.setPadding(1);
        return cell;
    }

    /**
     * Create a cell from a Field object
     *
     * @param label Contains font to use
     * @param field To base values, and formats on
     * @return Cell containing field
     */
    private PdfPCell createFieldAsPDFField(Label label, LabelField field) {
        Paragraph fieldPDF = new Paragraph();
        // add field name if applicable
        if (field.isDisplayFieldName()) {
            Chunk name = new Chunk(field.getName() + ": ");
            name.setFont(label.getValueFont());
            fieldPDF.add(name);
        }
        // add value
        Chunk value = new Chunk(field.getValue());
        value.setFont(label.getValueFont());
        // add underline to value if applicable
        if (field.isUnderline()) {
            Chunk underline = new Chunk(new LineSeparator(0.5f, 100, null, 0, -1));
            value.setUnderline(0.5f, -1);
            fieldPDF.add(value);
            fieldPDF.add(underline);
        } else {
            fieldPDF.add(value);
        }
        // construct and configure cell
        PdfPCell cell = new PdfPCell(fieldPDF);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setColspan(field.getColspan());
        cell.setPadding(1);

        return cell;
    }

    /**
     * Creates a blank cell to fill space
     *
     * @param colspan The number of columns cell should take up
     * @return Cell containing nothing
     */
    private PdfPCell createSpacerCell(int colspan) {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setColspan(colspan);
        return cell;
    }

    /**
     * Get patient by id
     *
     * @param personKey The PK for the patient
     * @return The corresponding patient
     */
    private Patient getPatientForID(String personKey) {
        Patient patient = new Patient();
        patient.setId(personKey);
        PatientService patientService = SpringContext.getBean(PatientService.class);
        patientService.getData(patient);
        if (patient.getId() == null) {
            return null;
        } else {
            return patient;
        }
    }

    private PdfPCell createMatrixCode(Label label, BarcodeType symbology, int colspan)
            throws DocumentException, IOException {
        try {
            int qrSize = 1000;

            String code = label.getCode();
            if (code == null || code.trim().isEmpty()) {
                code = ""; // Use empty string if code is null
            }

            BitMatrix bitMatrix = symbology == BarcodeType.DATAMATRIX
                    ? withQuietZone(
                            new DataMatrixWriter().encode(code, BarcodeFormat.DATA_MATRIX, 0, 0,
                                    Map.of(EncodeHintType.DATA_MATRIX_SHAPE, SymbolShapeHint.FORCE_SQUARE)),
                            DATAMATRIX_QUIET_ZONE_MODULES, qrSize)
                    : new QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, qrSize, qrSize);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(MatrixToImageWriter.toBufferedImage(bitMatrix), "png", baos);
            Image qrCodeImage = Image.getInstance(baos.toByteArray());

            // Adjust cell to take up more space with minimal margins
            float availableWidth = (label.pdfWidth * 0.4f) - 4; // Reduced margin from 20 to 4
            float availableHeight = label.pdfHeight - 4; // Reduced margin from 20 to 4

            // Scale QR code to fill more space
            qrCodeImage.scaleToFit(availableWidth, availableHeight);

            PdfPCell cell = new PdfPCell(qrCodeImage, true);
            cell.setBorder(Rectangle.NO_BORDER);
            cell.setColspan(colspan);
            cell.setPadding(1); // Reduced padding from 5 to 2
            cell.setVerticalAlignment(PdfPCell.ALIGN_MIDDLE);
            cell.setHorizontalAlignment(PdfPCell.ALIGN_CENTER);

            if (label.getCodeLabel() != null && !label.getCodeLabel().isEmpty()) {
                Paragraph textPara = new Paragraph(label.getCodeLabel(), label.getValueFont());
                cell.addElement(textPara);
            }

            return cell;

        } catch (Exception e) {
            LogEvent.logError(e);
            throw new DocumentException("Failed to create " + symbology + " code: " + e.getMessage());
        }
    }

    /**
     * A DataMatrix symbol, which ZXing draws edge to edge, with a white border of
     * {@code quietModules} modules on every side, drawn at a whole number of pixels
     * per module so no module comes out wider than the others.
     */
    private static BitMatrix withQuietZone(BitMatrix symbol, int quietModules, int targetSize) {
        int modules = Math.max(symbol.getWidth(), symbol.getHeight()) + 2 * quietModules;
        int scale = Math.max(1, targetSize / modules);
        BitMatrix padded = new BitMatrix(modules * scale, modules * scale);
        for (int y = 0; y < symbol.getHeight(); y++) {
            for (int x = 0; x < symbol.getWidth(); x++) {
                if (symbol.get(x, y)) {
                    padded.setRegion((x + quietModules) * scale, (y + quietModules) * scale, scale, scale);
                }
            }
        }
        return padded;
    }

    public String getOverride() {
        return override;
    }

    public void setOverride(String override) {
        this.override = override;
    }

    public String getSysUserId() {
        return sysUserId;
    }

    public void setSysUserId(String sysUserId) {
        this.sysUserId = sysUserId;
    }

    public void generateBlockLabel(Integer blockNumber) {
        // TODO Auto-generated method stub

    }
}