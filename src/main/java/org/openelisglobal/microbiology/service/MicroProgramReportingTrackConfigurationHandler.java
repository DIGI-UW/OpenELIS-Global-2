package org.openelisglobal.microbiology.service;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.openelisglobal.common.domain.Domain;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class MicroProgramReportingTrackConfigurationHandler implements DomainConfigurationHandler {
    private final ProgramService programs;
    private final DictionaryService dictionary;

    public MicroProgramReportingTrackConfigurationHandler(ProgramService programs, DictionaryService dictionary) {
        this.programs = programs;
        this.dictionary = dictionary;
    }

    public String getDomainName() {
        return "program-reporting-tracks";
    }

    public String getFileExtension() {
        return "csv";
    }

    public int getLoadOrder() {
        return 450;
    }

    @Transactional
    public void processConfiguration(InputStream input, String fileName) throws Exception {
        try (var rows = CSVFormat.DEFAULT.withFirstRecordAsHeader().withTrim()
                .parse(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            if (!rows.getHeaderMap().keySet().containsAll(java.util.Set.of("programCode", "reportingTrack")))
                throw new IllegalArgumentException("programCode and reportingTrack are required");
            var existing = new ArrayList<>(programs.getAll());
            boolean created = false;
            for (var row : rows) {
                String trackName = row.get("reportingTrack");
                var track = trackName.isEmpty() ? null
                        : dictionary.getDictionaryEntryByNameAndCategoryName(trackName, "Reporting track");
                if (!trackName.isEmpty() && (track == null || !"Y".equals(track.getIsActive())))
                    throw new IllegalArgumentException("Unknown or inactive reporting track: " + trackName);
                String mark = optional(row, "showOnMicroCase");
                if (!mark.isEmpty() && !"true".equalsIgnoreCase(mark) && !"false".equalsIgnoreCase(mark))
                    throw new IllegalArgumentException("showOnMicroCase must be true, false or blank: " + mark);
                String domain = optional(row, "domain");
                if (!domain.isEmpty() && Domain.fromRaw(domain) == null)
                    throw new IllegalArgumentException("domain must be CLINICAL, ENVIRONMENTAL or VECTOR: " + domain);
                String code = row.get("programCode");
                String name = optional(row, "programName");
                if (!name.isEmpty() && code.isEmpty())
                    throw new IllegalArgumentException("programCode is required when programName is set");
                if (!name.isEmpty() && existing.stream().noneMatch(p -> code.equalsIgnoreCase(p.getCode()))) {
                    var program = new Program();
                    program.setCode(code);
                    program.setProgramName(name);
                    program.setDomain(Domain.normalize(domain));
                    program.setManuallyChanged(false);
                    program.setShowOnMicroCase(Boolean.parseBoolean(mark));
                    program.setReportingTrackId(track == null ? null : track.getId());
                    program.setSysUserId("1");
                    programs.insert(program);
                    existing.add(program);
                    created = true;
                    continue;
                }
                for (var program : existing) {
                    if (!code.equalsIgnoreCase(program.getCode()))
                        continue;
                    boolean newTrack = track != null
                            && !java.util.Objects.equals(track.getId(), program.getReportingTrackId());
                    boolean newMark = !mark.isEmpty() && Boolean.parseBoolean(mark) != program.isShowOnMicroCase();
                    if (!newTrack && !newMark)
                        continue;
                    if (newTrack)
                        program.setReportingTrackId(track.getId());
                    if (newMark)
                        program.setShowOnMicroCase(Boolean.parseBoolean(mark));
                    program.setSysUserId("1");
                    programs.update(program);
                }
            }
            if (created)
                DisplayListService.getInstance().refreshList(DisplayListService.ListType.PROGRAM);
        }
    }

    private static String optional(CSVRecord row, String column) {
        return row.isSet(column) ? row.get(column) : "";
    }
}
