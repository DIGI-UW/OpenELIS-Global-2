package org.openelisglobal.vector.service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.vector.valueholder.VectorTrapType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

@Component
public class VectorTrapTypeConfigurationHandler implements DomainConfigurationHandler {

    @Autowired
    private VectorTrapTypeService vectorTrapTypeService;

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private volatile CsvLoadSummary lastSummary;

    @Override
    public String getDomainName() {
        return "vector-trap-types";
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public int getLoadOrder() {
        return 450;
    }

    @Override
    public CsvLoadSummary getLastSummary() {
        return lastSummary;
    }

    /**
     * Loads each row in its own transaction, so a row the database refuses is
     * skipped with its reason and the other rows of the file are kept; the file
     * closes with a SUMMARY line (OGC-1751).
     */
    @Override
    public void processConfiguration(InputStream inputStream, String fileName) throws Exception {
        BufferedReader reader = CsvParsingUtil.openCsvReader(inputStream);

        String headerLine = null;
        String readLine;
        while ((readLine = reader.readLine()) != null) {
            if (!readLine.trim().isEmpty() && !readLine.trim().startsWith("#")) {
                headerLine = readLine;
                break;
            }
        }
        if (headerLine == null) {
            throw new IllegalArgumentException("Vector trap type file " + fileName + " is empty or has no header");
        }

        String[] headers = CsvParsingUtil.parseCsvLine(headerLine);
        int nameIdx = findColumn(headers, "name");
        int descIdx = findColumn(headers, "description");
        int activeIdx = findColumn(headers, "isActive");
        int abbrevIdx = findColumn(headers, "sampleTypeAbbrevs");

        if (nameIdx < 0 || abbrevIdx < 0) {
            throw new IllegalArgumentException(
                    "Vector trap type CSV " + fileName + " must have name and sampleTypeAbbrevs columns");
        }

        List<VectorTrapType> existing = vectorTrapTypeService.getAll();

        CsvLoadSummary summary = new CsvLoadSummary(getDomainName(), fileName);
        String line;
        int lineNum = 1;
        try (RowTransactionRunner rowTransaction = new RowTransactionRunner(transactionManager)) {
            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (line.trim().isEmpty() || line.trim().startsWith("#")) {
                    continue;
                }
                String[] values = CsvParsingUtil.parseCsvLine(line);
                LoadedRow<VectorTrapType> result;
                try {
                    result = rowTransaction
                            .run(() -> processRow(values, nameIdx, descIdx, activeIdx, abbrevIdx, existing));
                } catch (RuntimeException e) {
                    result = LoadedRow.skipped(CsvLoadSummary.reason(e));
                }
                summary.record(result, getClass().getSimpleName(), lineNum);
            }
        }

        summary.log(getClass().getSimpleName());
        lastSummary = summary;
    }

    private LoadedRow<VectorTrapType> processRow(String[] values, int nameIdx, int descIdx, int activeIdx,
            int abbrevIdx, List<VectorTrapType> existing) {

        String name = get(values, nameIdx);
        if (name.isEmpty()) {
            return LoadedRow.skipped("missing name");
        }

        String abbrevField = get(values, abbrevIdx);
        Set<String> sampleTypeIds = resolveSampleTypeIds(abbrevField);
        if (sampleTypeIds.isEmpty()) {
            return LoadedRow.skipped("no known vector sampleTypeAbbrevs for trap type '" + name + "'");
        }

        boolean isActive = !"N".equalsIgnoreCase(get(values, activeIdx));
        String description = get(values, descIdx);

        VectorTrapType match = existing.stream().filter(t -> name.equalsIgnoreCase(t.getName())).findFirst()
                .orElse(null);

        if (match != null) {
            VectorTrapType patch = new VectorTrapType();
            patch.setName(name);
            patch.setDescription(description.isEmpty() ? match.getDescription() : description);
            patch.setActive(isActive);
            VectorTrapType updated = vectorTrapTypeService.patchUpdate(match.getId(), patch, sampleTypeIds, "1");
            LogEvent.logInfo(this.getClass().getSimpleName(), "processRow", "Updated vector trap type: " + name);
            return LoadedRow.updated(updated);
        } else {
            VectorTrapType trapType = new VectorTrapType();
            trapType.setName(name);
            trapType.setDescription(description.isEmpty() ? null : description);
            trapType.setActive(isActive);
            vectorTrapTypeService.create(trapType, sampleTypeIds, "1");
            LogEvent.logInfo(this.getClass().getSimpleName(), "processRow", "Created vector trap type: " + name);
            return LoadedRow.created(trapType);
        }
    }

    private Set<String> resolveSampleTypeIds(String abbrevField) {
        Set<String> ids = new HashSet<>();
        if (abbrevField == null || abbrevField.isEmpty()) {
            return ids;
        }
        for (String abbrev : abbrevField.split(";")) {
            abbrev = abbrev.trim();
            if (abbrev.isEmpty()) {
                continue;
            }
            TypeOfSample tos = typeOfSampleService.getTypeOfSampleByLocalAbbrevAndDomain(abbrev, "V");
            if (tos == null) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "resolveSampleTypeIds",
                        "Unknown sampleTypeAbbrev '" + abbrev + "' — skipping");
            } else {
                ids.add(tos.getId());
            }
        }
        return ids;
    }

    private String get(String[] values, int idx) {
        if (idx < 0 || idx >= values.length) {
            return "";
        }
        return values[idx] != null ? values[idx] : "";
    }

    private int findColumn(String[] headers, String name) {
        for (int i = 0; i < headers.length; i++) {
            if (name.equalsIgnoreCase(headers[i].trim())) {
                return i;
            }
        }
        return -1;
    }
}
