package org.openelisglobal.compliance.controller.rest;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.PdfExportSupport;
import org.openelisglobal.compliance.service.ComplianceEvaluationResult;
import org.openelisglobal.compliance.service.EnvironmentalReportRow;
import org.openelisglobal.compliance.service.EnvironmentalReportSample;
import org.openelisglobal.compliance.valueholder.ComplianceStatus;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.service.MicroEnvironmentalCertificateRows;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Image;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;

/**
 * The environmental test results report an order prints from the Compliance
 * Report page (OGC-552, OGC-1617). Every report lists every validated result.
 * When a compliance standard is linked it is a certificate: it adds the
 * guideline value and status of each result, the compliance summary, the
 * conclusion for the assessed parameters and the decision rule. Without one it
 * is a results report and says it is not a statement of conformity. Every label
 * comes from a message key, so a site prints in its own language.
 * <p>
 * One report serves every site (OGC-1757). It opens with the site's logos and
 * lab name, and prints only the order information and collection conditions
 * that have a value. A result carries its unit; a Sample column, or in the List
 * a heading per sample, appears only for an order with several samples. The
 * site's {@link Layout} decides how the sections are drawn: the Table keeps the
 * boxed grids, the List prints label and value lines under ruled headings, as
 * the clinical patient report does.
 */
final class EnvironmentalReportPdf {

    /** The site's "Environmental report results layout". */
    enum Layout {
        TABLE, LIST;

        /** The List when the setting names it, otherwise the Table every site had. */
        static Layout of(String setting) {
            return setting != null && "List".equalsIgnoreCase(setting.trim()) ? LIST : TABLE;
        }
    }

    /** What the site prints on every report. */
    record Settings(String labName, byte[] leftLogo, byte[] rightLogo, Layout layout) {
    }

    /** What an amended report states about the report it replaces. */
    record Amendment(String certificateNumber, Integer number, String supersedes, String reason) {
    }

    private static final Color HEADER = new Color(33, 82, 149);
    private static final Color GRAY = new Color(0x59, 0x59, 0x59);
    private static final float LOGO = 48;
    private static final String CELSIUS = "°C";

    /** A result that reads as a number, possibly behind a comparison sign. */
    private static final Pattern NUMERIC = Pattern.compile("^[<>≤≥=~]?\\s*[-+]?\\.?\\d");

    /** How the report DTO carries its times (ComplianceReportRestController). */
    private static final DateTimeFormatter STORED_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Font labNameFont = CertificateFonts.bold(13);
    private final Font titleFont = CertificateFonts.bold(10, GRAY);
    private final Font sectionFont = CertificateFonts.bold(11);
    private final Font ruledHeadingFont = CertificateFonts.bold(8, GRAY);
    private final Font headerFont = CertificateFonts.bold(9, Color.WHITE);
    private final Font columnFont = CertificateFonts.bold(8.5f, GRAY);
    private final Font cellFont = CertificateFonts.regular(9);
    private final Font labelFont = CertificateFonts.bold(9);
    private final Font listLabelFont = CertificateFonts.regular(8.5f, GRAY);

    private final Settings settings;
    private final boolean list;
    private float width;

    private EnvironmentalReportPdf(Settings settings) {
        this.settings = settings;
        this.list = settings.layout() == Layout.LIST;
    }

    static byte[] build(ComplianceReportOrderDTO dto, Amendment amendment, Settings settings) throws DocumentException {
        return new EnvironmentalReportPdf(settings).render(dto, amendment);
    }

    private byte[] render(ComplianceReportOrderDTO dto, Amendment amendment) throws DocumentException {
        boolean certificate = ComplianceReportOrderDTO.KIND_COMPLIANCE.equals(dto.getReportKind());
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Document document = new Document(PdfExportSupport.pageSize());
        PdfWriter.getInstance(document, buf);
        document.open();
        width = document.right() - document.left();

        addHeader(document, dto, amendment, certificate);
        if (amendment != null && amendment.number() != null && amendment.number() >= 1) {
            addAmendmentNotice(document, amendment);
        }
        addLabelledSection(document, text("envReport.section.order"), orderInformation(dto, certificate));
        addLabelledSection(document, text("envReport.section.conditions"), collectionConditions(dto));
        boolean microbiology = dto.getMicrobiology() != null && !dto.getMicrobiology().isEmpty();
        addResults(document, dto.getReportRows(), certificate, microbiology);
        if (microbiology) {
            MicroEnvironmentalCertificateRows.append(document, dto.getMicrobiology(), microbiologyStyle());
        }
        if (certificate) {
            addComplianceSummary(document, dto);
        } else {
            document.add(new Phrase("\n" + text("envReport.notConformity") + "\n", cellFont));
        }
        addSignatures(document, dto);

        document.close();
        return buf.toByteArray();
    }

    private void addHeader(Document document, ComplianceReportOrderDTO dto, Amendment amendment, boolean certificate)
            throws DocumentException {
        Image left = image(settings.leftLogo());
        Image right = image(settings.rightLogo());
        List<Float> widths = new ArrayList<>();
        if (left != null) {
            widths.add(LOGO + 8);
        }
        widths.add(width - (left != null ? LOGO + 8 : 0) - (right != null ? LOGO + 8 : 0));
        if (right != null) {
            widths.add(LOGO + 8);
        }
        PdfPTable header = fixedTable(widths);
        if (left != null) {
            header.addCell(imageCell(left, Element.ALIGN_LEFT));
        }
        Paragraph lines = new Paragraph();
        lines.setLeading(14);
        if (!isBlank(settings.labName())) {
            lines.add(new Phrase(settings.labName() + "\n", labNameFont));
        }
        String title = "envReport.title." + (certificate ? "certificate" : "results")
                + (amendment != null ? ".amendment" : "");
        lines.add(new Phrase(text(title), titleFont));
        PdfPCell centre = new PdfPCell();
        centre.addElement(lines);
        centre.setBorder(Rectangle.NO_BORDER);
        centre.setVerticalAlignment(Element.ALIGN_MIDDLE);
        centre.setPaddingTop(0);
        header.addCell(centre);
        if (right != null) {
            header.addCell(imageCell(right, Element.ALIGN_RIGHT));
        }
        PdfPCell rule = new PdfPCell();
        rule.setColspan(widths.size());
        rule.setBorder(Rectangle.BOTTOM);
        rule.setBorderWidthBottom(0.75f);
        rule.setFixedHeight(4);
        header.addCell(rule);
        document.add(header);

        Paragraph identity = new Paragraph();
        identity.setSpacingBefore(4);
        if (amendment != null) {
            identity.add(
                    new Phrase(text("envReport.certificateNumber", amendment.certificateNumber()) + "\n", labelFont));
        }
        identity.add(new Phrase(text("envReport.labNumber", dto.getLabNumber()) + "\n", cellFont));
        identity.add(new Phrase(
                text("envReport.reportStatus",
                        text(amendment != null ? "envReport.reportStatus.amended" : "envReport.reportStatus.final")),
                cellFont));
        document.add(identity);
    }

    /**
     * The amendment's number, what it supersedes and why, headed like every other
     * section.
     */
    private void addAmendmentNotice(Document document, Amendment amendment) throws DocumentException {
        List<String> lines = List.of(text("envReport.amendment.number", String.valueOf(amendment.number())),
                text("envReport.amendment.supersedes", safe(amendment.supersedes())),
                text("envReport.amendment.reason", safe(amendment.reason())));
        if (!list) {
            document.add(new Phrase("\n" + text("envReport.amendment.notice") + "\n\n", sectionFont));
            for (String line : lines) {
                document.add(new Phrase(line + "\n", cellFont));
            }
            return;
        }
        PdfPTable table = fixedTable(List.of(width));
        table.addCell(ruledHeading(text("envReport.amendment.notice"), 1));
        lines.forEach(line -> table.addCell(cell(line, cellFont)));
        document.add(table);
    }

    /**
     * The order's lines in the order a client reads them, each only with a value.
     */
    private List<String[]> orderInformation(ComplianceReportOrderDTO dto, boolean certificate) {
        List<String[]> lines = new ArrayList<>();
        line(lines, "envReport.order.submitter", dto.getSubmitter());
        line(lines, "envReport.order.site", dto.getSiteName());
        line(lines, "envReport.site.gps", dto.getGpsCoordinates());
        line(lines, "envReport.site.collectedAt", shownDateTime(dto.getCollectionDate()));
        line(lines, "envReport.site.collectionMethod", dto.getCollectionMethod());
        line(lines, "envReport.order.samples", requestedSamples(dto.getRequestedSamples()));
        line(lines, "envReport.order.received", shownDateTime(dto.getReceivedDate()));
        line(lines, "envReport.order.requester", dto.getRequester());
        if (certificate) {
            line(lines, "envReport.site.standard", dto.getStandardName());
            line(lines, "envReport.site.regulation", dto.getRegulationNumber());
        }
        return lines;
    }

    /**
     * The collection conditions filled in on the order, with the unit of each
     * measurement. Which conditions a site records, and in what order, becomes
     * configurable with OGC-1756; until then every condition with a value prints.
     */
    private List<String[]> collectionConditions(ComplianceReportOrderDTO dto) {
        List<String[]> lines = new ArrayList<>();
        line(lines, "envReport.conditions.waterTemp", withUnit(dto.getWaterTemp(), CELSIUS));
        line(lines, "envReport.conditions.ambientTemp", withUnit(dto.getAmbientTemp(), CELSIUS));
        line(lines, "envReport.conditions.weather", dto.getWeather());
        line(lines, "envReport.conditions.preservation", dto.getPreservation());
        line(lines, "envReport.conditions.fieldNotes", dto.getFieldNotes());
        return lines;
    }

    private static void line(List<String[]> lines, String labelKey, String value) {
        if (!isBlank(value)) {
            lines.add(new String[] { text(labelKey), value.trim() });
        }
    }

    /**
     * One sample as its type and tests; several samples each on a line of their
     * own, numbered as on the order.
     */
    private static String requestedSamples(List<EnvironmentalReportSample> samples) {
        if (samples == null || samples.isEmpty()) {
            return null;
        }
        boolean numbered = samples.size() > 1;
        return samples.stream().map(sample -> {
            String tests = String.join(", ", sample.tests());
            String named = isBlank(sample.sampleType()) ? tests
                    : text("envReport.sampleTests", sample.sampleType(), tests);
            return numbered ? text("envReport.sample", safe(sample.sampleNumber()), named) : named;
        }).collect(Collectors.joining("\n"));
    }

    private void addLabelledSection(Document document, String title, List<String[]> rows) throws DocumentException {
        if (rows.isEmpty()) {
            return;
        }
        PdfPTable table = fixedTable(List.of(width * 0.38f, width * 0.62f));
        if (list) {
            table.addCell(ruledHeading(title, 2));
        } else {
            document.add(new Phrase("\n" + title + "\n\n", sectionFont));
        }
        for (String[] row : rows) {
            table.addCell(cell(row[0], list ? listLabelFont : labelFont));
            table.addCell(cell(row[1], cellFont));
        }
        document.add(table);
    }

    /**
     * The results table. An order whose only results are a microbiology case's,
     * printed next, gets the section heading alone rather than a table saying it
     * has no results.
     */
    private void addResults(Document document, List<EnvironmentalReportRow> rows, boolean withStandard,
            boolean microbiologyFollows) throws DocumentException {
        List<EnvironmentalReportRow> shown = rows == null ? List.of() : rows;
        if (shown.isEmpty() && microbiologyFollows) {
            if (list) {
                PdfPTable heading = fixedTable(List.of(width));
                heading.addCell(ruledHeading(text("envReport.section.results"), 1));
                document.add(heading);
            } else {
                document.add(new Phrase("\n" + text("envReport.section.results") + "\n\n", sectionFont));
            }
            return;
        }
        boolean severalSamples = shown.stream().map(EnvironmentalReportRow::sampleNumber).filter(Objects::nonNull)
                .distinct().count() > 1;
        boolean sampleColumn = severalSamples && !list;
        List<String> headers = new ArrayList<>();
        List<Float> widths = new ArrayList<>();
        if (sampleColumn) {
            column(headers, widths, text("envReport.col.sample"), 2f);
        }
        column(headers, widths, text("envReport.col.parameter"), 2.6f);
        column(headers, widths, text("envReport.col.method"), 2f);
        column(headers, widths, text("envReport.col.result"), 2f);
        if (withStandard) {
            column(headers, widths, text("envReport.col.guideline"), 2.2f);
            column(headers, widths, text("envReport.col.status"), 1.5f);
        }
        float total = (float) widths.stream().mapToDouble(Float::doubleValue).sum();
        PdfPTable table = fixedTable(widths.stream().map(share -> share / total * width).toList());
        if (list) {
            table.addCell(ruledHeading(text("envReport.section.results"), headers.size()));
        } else {
            document.add(new Phrase("\n" + text("envReport.section.results") + "\n\n", sectionFont));
        }
        headers.forEach(header -> table.addCell(columnHeader(header)));
        table.setHeaderRows(list ? 2 : 1);
        if (shown.isEmpty()) {
            PdfPCell none = cell(text("envReport.results.none"), cellFont);
            none.setColspan(headers.size());
            table.addCell(none);
        }
        String sample = null;
        for (EnvironmentalReportRow row : shown) {
            String sampleName = text("envReport.sample", safe(row.sampleNumber()), safe(row.sampleType()));
            if (severalSamples && list && !sampleName.equals(sample)) {
                PdfPCell heading = cell(sampleName, labelFont);
                heading.setColspan(headers.size());
                heading.setPaddingTop(4);
                table.addCell(heading);
            }
            sample = sampleName;
            if (sampleColumn) {
                table.addCell(cell(sampleName, cellFont));
            }
            table.addCell(cell(safe(row.parameter()), cellFont));
            table.addCell(cell(blank(row.method()), cellFont));
            table.addCell(cell(resultWithUnit(row.result(), row.unit()), cellFont));
            if (withStandard) {
                table.addCell(cell(blank(row.guideline()), cellFont));
                table.addCell(cell(row.status() == null ? "" : status(row.status()), cellFont));
            }
        }
        document.add(table);
    }

    private static void column(List<String> headers, List<Float> widths, String header, float share) {
        headers.add(header);
        widths.add(share);
    }

    private void addComplianceSummary(Document document, ComplianceReportOrderDTO dto) throws DocumentException {
        String[] headers = { text("envReport.col.parameter"), text("envReport.col.result"),
                text("envReport.col.guideline"), text("envReport.col.status") };
        PdfPTable table = fixedTable(List.of(width * 0.3f, width * 0.2f, width * 0.33f, width * 0.17f));
        if (list) {
            table.addCell(ruledHeading(text("envReport.section.compliance"), headers.length));
        } else {
            document.add(new Phrase("\n" + text("envReport.section.compliance") + "\n\n", sectionFont));
        }
        for (String header : headers) {
            table.addCell(columnHeader(header));
        }
        List<ComplianceEvaluationResult.ParameterResult> assessed = dto.getParameterResults() == null ? List.of()
                : dto.getParameterResults();
        for (ComplianceEvaluationResult.ParameterResult parameter : assessed) {
            table.addCell(cell(safe(parameter.getDisplayName()), cellFont));
            String value = safe(parameter.getResultValue());
            if (parameter.getUnits() != null && !parameter.getUnits().isEmpty()) {
                value += " " + parameter.getUnits();
            }
            table.addCell(cell(value, cellFont));
            table.addCell(cell(safe(parameter.getThresholdDisplay()), cellFont));
            table.addCell(cell(parameter.getStatus() == null ? "–" : status(parameter.getStatus()), cellFont));
        }
        document.add(table);
        if (!assessed.isEmpty() && dto.getComplianceStatus() != null) {
            String overall;
            try {
                overall = status(ComplianceStatus.valueOf(dto.getComplianceStatus()));
            } catch (IllegalArgumentException e) {
                overall = dto.getComplianceStatus();
            }
            document.add(new Phrase(
                    "\n" + MessageUtil.getMessage("envReport.conclusion",
                            new Object[] { overall, assessedResults(assessed), safe(dto.getStandardName()) }) + "\n",
                    labelFont));
        }
        document.add(new Phrase(text("envReport.decisionRule") + "\n", cellFont));
    }

    /**
     * A result judged against several standards has a line per standard and counts
     * once.
     */
    private static long assessedResults(List<ComplianceEvaluationResult.ParameterResult> assessed) {
        return assessed.stream()
                .map(parameter -> parameter.getAnalysisId() == null ? parameter : parameter.getAnalysisId()).distinct()
                .count();
    }

    /**
     * The heading and both signatures as one block that is never split across
     * pages, so the signatures print on the first page whenever they fit there.
     */
    private void addSignatures(Document document, ComplianceReportOrderDTO dto) throws DocumentException {
        PdfPTable table = fixedTable(List.of(width / 2, width / 2));
        if (list) {
            table.addCell(ruledHeading(text("envReport.section.signatures"), 2));
        } else {
            PdfPCell heading = new PdfPCell(new Phrase(text("envReport.section.signatures"), sectionFont));
            heading.setColspan(2);
            heading.setBorder(Rectangle.NO_BORDER);
            heading.setPaddingLeft(0);
            heading.setPaddingTop(14);
            heading.setPaddingBottom(8);
            table.addCell(heading);
        }
        table.addCell(signatureCell(dto.getAnalystSignature(), text("envReport.signature.analyst")));
        table.addCell(signatureCell(dto.getManagerSignature(), text("envReport.signature.manager")));
        table.setKeepTogether(true);
        table.setSpacingBefore(list ? 10 : 0);
        document.add(table);
    }

    private PdfPCell signatureCell(ComplianceReportOrderDTO.SignatureDTO signature, String role) {
        PdfPCell cell = new PdfPCell();
        cell.setPadding(8);
        if (list) {
            cell.setBorder(Rectangle.NO_BORDER);
            cell.setPaddingLeft(0);
        }
        if (signature != null) {
            cell.addElement(new Phrase(safe(signature.getSignerName()), labelFont));
            cell.addElement(new Phrase(safe(signature.getSignerRole()), cellFont));
            cell.addElement(new Phrase(safe(shownDateTime(signature.getSignedAt())), cellFont));
        } else {
            cell.addElement(new Phrase(role + "\n–", cellFont));
        }
        return cell;
    }

    /**
     * A microbiology case's results drawn like the report's own results (OGC-1757).
     */
    private MicroEnvironmentalCertificateRows.Style microbiologyStyle() {
        return new MicroEnvironmentalCertificateRows.Style() {
            @Override
            public PdfPTable table(int columns) throws DocumentException {
                PdfPTable table = fixedTable(java.util.Collections.nCopies(columns, width / columns));
                table.setSpacingBefore(6);
                return table;
            }

            @Override
            public PdfPCell heading(String text, int columns) {
                PdfPCell heading = EnvironmentalReportPdf.this.cell(text, labelFont);
                heading.setColspan(columns);
                heading.setPaddingTop(4);
                return heading;
            }

            @Override
            public PdfPCell column(String header) {
                return columnHeader(header);
            }

            @Override
            public PdfPCell cell(String text) {
                return EnvironmentalReportPdf.this.cell(text, cellFont);
            }
        };
    }

    /** A section heading in capitals over a thin rule, the List's only line. */
    private PdfPCell ruledHeading(String heading, int columns) {
        PdfPCell cell = new PdfPCell(new Phrase(heading, ruledHeadingFont));
        cell.setColspan(columns);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderWidthBottom(0.5f);
        cell.setBorderColorBottom(GRAY);
        cell.setPaddingTop(12);
        cell.setPaddingBottom(3);
        cell.setPaddingLeft(0);
        return cell;
    }

    private PdfPCell columnHeader(String header) {
        if (list) {
            PdfPCell cell = cell(header, columnFont);
            cell.setPaddingTop(3);
            return cell;
        }
        PdfPCell cell = new PdfPCell(new Phrase(header, headerFont));
        cell.setBackgroundColor(HEADER);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        cell.setPadding(4);
        return cell;
    }

    /** A boxed cell in the Table, a plain line in the List. */
    private PdfPCell cell(String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        if (list) {
            cell.setBorder(Rectangle.NO_BORDER);
            cell.setPaddingLeft(0);
            cell.setPaddingTop(1);
            cell.setPaddingBottom(2);
        }
        return cell;
    }

    private PdfPTable fixedTable(List<Float> widths) throws DocumentException {
        PdfPTable table = new PdfPTable(widths.size());
        float[] values = new float[widths.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = widths.get(i);
        }
        table.setTotalWidth(values);
        table.setLockedWidth(true);
        return table;
    }

    private static PdfPCell imageCell(Image image, int alignment) {
        image.scaleToFit(LOGO, LOGO);
        PdfPCell cell = new PdfPCell(image, false);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(0);
        cell.setFixedHeight(LOGO);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setHorizontalAlignment(alignment);
        return cell;
    }

    /** The site's logo, or none when it is missing or cannot be read. */
    private static Image image(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            return Image.getInstance(bytes);
        } catch (Exception e) {
            LogEvent.logError(EnvironmentalReportPdf.class.getSimpleName(), "image",
                    "The site logo could not be read and is left off the report: " + e);
            return null;
        }
    }

    /**
     * A measurement with its unit; a value that already carries it, or that is not
     * a number, is printed as it was entered.
     */
    private static String withUnit(String value, String unit) {
        if (isBlank(value)) {
            return null;
        }
        String trimmed = value.trim();
        return NUMERIC.matcher(trimmed).find() && !trimmed.contains("°") ? trimmed + " " + unit : trimmed;
    }

    /**
     * The result with its unit (5 CFU/100 mL). A result that is not a number, such
     * as a select-list answer, has no unit to carry.
     */
    static String resultWithUnit(String result, String unit) {
        String value = safe(result);
        if (isBlank(unit) || result == null || !NUMERIC.matcher(result.trim()).find()
                || result.trim().endsWith(unit.trim())) {
            return value;
        }
        return value + " " + unit.trim();
    }

    private static String status(ComplianceStatus status) {
        return text("envReport.status." + status.name());
    }

    private static String text(String key, String... args) {
        return args.length == 0 ? MessageUtil.getMessage(key) : MessageUtil.getMessage(key, (Object[]) args);
    }

    private static String shownDateTime(String stored) {
        return isBlank(stored) ? null : shownDateTime(stored, DateUtil.getDateTimeFormat());
    }

    /**
     * A time the DTO carries as yyyy-MM-dd HH:mm, in the site's date format;
     * anything else is printed as it came.
     */
    static String shownDateTime(String stored, String sitePattern) {
        if (stored == null || stored.isBlank()) {
            return safe(null);
        }
        try {
            return LocalDateTime.parse(stored, STORED_DATE_TIME).format(DateTimeFormatter.ofPattern(sitePattern));
        } catch (DateTimeParseException e) {
            return stored;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String safe(String value) {
        return value != null ? value : "–";
    }

    private static String blank(String value) {
        return value != null ? value : "";
    }
}
