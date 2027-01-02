package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.microbiology.dao.MicroPatientOriginDAO;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.workplan.dao.WorkplanPrintRecordDAO;
import org.openelisglobal.workplan.valueholder.WorkplanPrintRecord;
import org.openpdf.text.*;
import org.openpdf.text.pdf.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroBenchPrintServiceImpl implements MicroBenchPrintService {
    private final MicroBenchService bench;
    private final WorkplanPrintRecordDAO records;
    private final MicrobiologyCaseAccessService access;
    private final MicroPatientOriginDAO patientOrigins;
    private final ObjectMapper json = new ObjectMapper();

    public MicroBenchPrintServiceImpl(MicroBenchService bench, WorkplanPrintRecordDAO records,
            MicrobiologyCaseAccessService access, MicroPatientOriginDAO patientOrigins) {
        this.bench = bench;
        this.records = records;
        this.access = access;
        this.patientOrigins = patientOrigins;
    }

    @Transactional
    public MicroBenchPrintForm.SavedSheet print(MicroBenchPrintForm request, String actor) {
        requireUnit(request.labUnitId, actor);
        if (request.caseIds == null || request.caseIds.isEmpty() || request.caseIds.size() > 100)
            throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
        java.util.List<MicroBenchPageForm.Row> selected = request.awaitingInoculation
                ? bench.selectedCases(request.labUnitId, request.caseIds, actor, true)
                : bench.selectedCases(request.labUnitId, request.caseIds, actor);
        if (selected.stream().map(r -> r.caseId).distinct().count() != new HashSet<>(request.caseIds).size())
            throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
        if (request.cultureIds != null && !request.cultureIds.isEmpty()) {
            selected = selected.stream().filter(r -> request.cultureIds.contains(r.cultureId)).toList();
            if (selected.stream().map(r -> r.cultureId).distinct().count() != new HashSet<>(request.cultureIds).size())
                throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
        }
        var record = new WorkplanPrintRecord();
        record.setLayout("MICROBIOLOGY_BENCH");
        record.setLabUnitId(request.labUnitId);
        record.setPrintedBy(actor);
        record.setPrintedAt(Timestamp.from(Instant.now()));
        record.setSysUserId(actor);
        try {
            // Retain both semantic rows and the rendered bytes. Open sheet never consults
            // live cases.
            byte[] pdf = render(record, selected);
            record.setSnapshot(
                    json.writeValueAsString(Map.of("rows", selected, "pdf", Base64.getEncoder().encodeToString(pdf))));
            records.insert(record);
            return new MicroBenchPrintForm.SavedSheet(record.getId(), record.getLabUnitId(), record.getPrintedAt());
        } catch (Exception error) {
            throw new IllegalStateException("MICROBIOLOGY_BENCH_PRINT", error);
        }
    }

    public byte[] open(String id, String actor) {
        var record = records.get(id).orElseThrow();
        requireUnit(record.getLabUnitId(), actor);
        try {
            return Base64.getDecoder().decode(json.readTree(record.getSnapshot()).get("pdf").asText());
        } catch (Exception error) {
            throw new IllegalStateException("Stored bench sheet cannot be read", error);
        }
    }

    private void requireUnit(String unit, String actor) {
        if (unit == null || !access.canReadLabUnit(actor, unit))
            throw new AccessDeniedException("Lab unit rights required");
    }

    private byte[] render(WorkplanPrintRecord record, java.util.List<MicroBenchPageForm.Row> rows) throws Exception {
        var out = new ByteArrayOutputStream();
        var doc = new Document(PageSize.A4.rotate());
        PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new Paragraph(MessageUtil.getMessage("microbiology.bench.sheet")));
        var header = new Paragraph(
                rows.get(0).labUnit + " | " + DateUtil.convertTimestampToStringDateAndTime(record.getPrintedAt()));
        header.setSpacingAfter(8f);
        doc.add(header);
        var table = new PdfPTable(5);
        table.setWidthPercentage(100);
        for (String key : java.util.List.of("microbiology.bench.accession", "microbiology.bench.patient",
                "microbiology.bench.specimen", "microbiology.bench.medium", "microbiology.bench.incubation"))
            table.addCell(MessageUtil.getMessage(key));
        Map<String, String> origins = new HashMap<>();
        patientOrigins.getByCodes(rows.stream().map(r -> r.origin).filter(Objects::nonNull).distinct().toList())
                .forEach(o -> origins.put(o.getCode(), o.getDisplayName()));
        for (var row : rows) {
            table.addCell(safe(row.accessionNumber));
            table.addCell(safe(row.patientName) + "\n"
                    + (row.origin == null ? "" : Objects.requireNonNullElse(origins.get(row.origin), row.origin)));
            table.addCell(safe(row.specimenType) + (row.specimenLabel == null ? "" : "\n" + row.specimenLabel) + "\n"
                    + row.cultureTests.stream().map(t -> t.getValue())
                            .collect(java.util.stream.Collectors.joining(", ")));
            table.addCell(row.culture == null ? ""
                    : safe(row.culture.mediumName)
                            + (row.culture.lotNumber == null || row.culture.lotNumber.isBlank() ? ""
                                    : " / " + row.culture.lotNumber));
            table.addCell(row.culture == null ? ""
                    : safe(DateUtil.convertTimestampToStringDateAndTime(row.culture.inoculatedAt)) + "\n"
                            + (row.culture.checkIntervalHours == null ? ""
                                    : row.culture.checkIntervalHours.stripTrailingZeros().toPlainString() + " "
                                            + MessageUtil.getMessage("microbiology.m6.hours")));
        }
        doc.add(table);
        doc.close();
        return out.toByteArray();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
