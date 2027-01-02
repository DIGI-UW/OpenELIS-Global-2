package org.openelisglobal.microbiology.service;

import java.util.List;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.form.MicroPatientReportForm;
import org.openpdf.text.*;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

/**
 * Renders a microbiology case's released snapshots inside the environmental
 * test results report, one table per lab unit drawn in the report's own style.
 */
public final class MicroEnvironmentalCertificateRows {
    private static final int COLUMNS = 4;

    /** How the report around these rows draws a table and its cells (OGC-1757). */
    public interface Style {
        PdfPTable table(int columns) throws DocumentException;

        /** A line across the table naming what follows: a lab unit or an isolate. */
        PdfPCell heading(String text, int columns);

        PdfPCell column(String header);

        PdfPCell cell(String text);
    }

    private MicroEnvironmentalCertificateRows() {
    }

    public static void append(Document document, List<MicroPatientReportForm> reports, Style style)
            throws DocumentException {
        for (var report : reports) {
            boolean manual = false;
            PdfPTable table = style.table(COLUMNS);
            table.addCell(style.heading(safe(report.labUnitName), COLUMNS));
            for (String key : List.of("parameter", "result", "threshold", "status"))
                table.addCell(style.column(message(key)));
            for (var test : java.util.stream.Stream.concat(report.initial.stream(), report.additional.stream())
                    .toList()) {
                String name = test.performingLab() == null ? test.name()
                        : test.name() + " ("
                                + MessageUtil.getMessage("microbiology.m6.performedAt", test.performingLab()) + ")";
                for (var value : test.values())
                    row(table, style, name + " / " + value.component(), value.value(), "\u2014", message("released"));
                notes(table, style, report, "RESULT", test.analysisId());
            }
            for (var culture : report.cultures) {
                row(table, style, culture.label(),
                        MessageUtil.getMessage("microbiology.m6.outcome." + culture.outcome())
                                + (culture.colonyCount() == null ? ""
                                        : "\n" + MessageUtil.getMessage("microbiology.m6.colonyCount") + ": "
                                                + culture.colonyCount()),
                        "\u2014", message("released"));
                performedAt(table, style, culture.lab());
                notes(table, style, report, "CULTURE", culture.id());
            }
            for (var isolate : report.isolates) {
                table.addCell(style.heading(isolate.label() + ": " + isolate.organism(), COLUMNS));
                performedAt(table, style, isolate.identificationLab());
                notes(table, style, report, "ISOLATE", isolate.id());
                if (isolate.astLabs() != null)
                    isolate.astLabs().forEach(lab -> performedAt(table, style, lab));
                for (String key : List.of("agent", "raw", "interpretation", "breakpoint"))
                    table.addCell(style.column(MessageUtil.getMessage("microbiology.m6." + key)));
                for (var reading : isolate.susceptibilities()) {
                    manual |= reading.manualInterpretation();
                    row(table, style, reading.agent(), reading.raw() + " " + safe(reading.units()),
                            MessageUtil.getMessage("microbiology.m6.interpretation." + reading.interpretation())
                                    + (reading.manualInterpretation() ? " \u2020" : ""),
                            reading.manualInterpretation() ? "" : reading.standard() + " " + reading.version());
                    notes(table, style, report, "DRUG", reading.readingId());
                }
            }
            if (manual)
                across(table, style, "\u2020 " + MessageUtil.getMessage("microbiology.m6.manualInterpretation"));
            notes(table, style, report, null, null);
            document.add(table);
        }
    }

    /**
     * The notes on one target, or with a null type the notes on the whole report,
     * across the table.
     */
    private static void notes(PdfPTable table, Style style, MicroPatientReportForm report, String type, String id) {
        for (var note : report.notes)
            if (java.util.Objects.equals(type, note.targetType())
                    && (type == null || java.util.Objects.equals(id, note.targetId())))
                across(table, style, note.text());
    }

    private static void performedAt(PdfPTable table, Style style, MicroPatientReportForm.Lab lab) {
        if (lab != null)
            across(table, style, MicroPatientReportRows.performedAt(lab));
    }

    private static void across(PdfPTable table, Style style, String text) {
        PdfPCell cell = style.cell(text);
        cell.setColspan(COLUMNS);
        table.addCell(cell);
    }

    private static void row(PdfPTable table, Style style, String... values) {
        for (var value : values)
            table.addCell(style.cell(safe(value)));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String message(String key) {
        return MessageUtil.getMessage("microbiology.environmental.certificate." + key);
    }
}
