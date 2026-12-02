package org.openelisglobal.storage.service;

import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.openelisglobal.storage.service.StorageLocationImportResult.RowError;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/** Validates a complete import before saving any locations. */
@Service
public class StorageLocationImportServiceImpl implements StorageLocationImportService {
    private static final int MAX_ROWS = 5000;
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder().setHeader().setTrim(true)
            .setIgnoreEmptyLines(false).setIgnoreHeaderCase(true).setAllowMissingColumnNames(true).build();

    private final StorageLocationService locations;
    private final CodeGenerationService generator;
    private final CodeValidationService validator;

    public StorageLocationImportServiceImpl(StorageLocationService locations, CodeGenerationService generator,
            CodeValidationService validator) {
        this.locations = locations;
        this.generator = generator;
        this.validator = validator;
    }

    @Override
    @Transactional
    public StorageLocationImportResult importLocations(Reader csv, boolean dryRun, String sysUserId) {
        var plan = new StorageLocationImportPlan(locations, generator, validator, sysUserId);
        List<RowError> errors = new ArrayList<>();
        int rowsRead = readCsv(csv, plan, errors);
        boolean applied = !dryRun && errors.isEmpty();
        if (applied) {
            plan.save();
        } else {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        return new StorageLocationImportResult(dryRun, applied, rowsRead, plan.counts(), plan.reused(), errors,
                plan.monitoringOmitted ? List.of("Freezer and refrigerator monitoring must be configured separately.")
                        : List.of());
    }

    private int readCsv(Reader csv, StorageLocationImportPlan plan, List<RowError> errors) {
        try (PushbackReader reader = new PushbackReader(csv)) {
            int first = reader.read();
            if (first != -1 && first != '\uFEFF') {
                reader.unread(first);
            }
            try (CSVParser parser = FORMAT.parse(reader)) {
                if (parser.getHeaderNames().size() != COLUMNS.size()
                        || !parser.getHeaderMap().keySet().containsAll(COLUMNS)) {
                    errors.add(new RowError(1, "header", "Expected columns: " + String.join(", ", COLUMNS)));
                    return 0;
                }
                return readRows(parser, plan, errors);
            }
        } catch (IOException e) {
            errors.add(new RowError(1, "header", "Invalid CSV"));
            return 0;
        }
    }

    private int readRows(CSVParser parser, StorageLocationImportPlan plan, List<RowError> errors) {
        int count = 0;
        try {
            for (CSVRecord record : parser) {
                count++;
                if (count > MAX_ROWS) {
                    errors.add(new RowError(count + 1, "file", "A file may contain at most 5000 data rows"));
                    break;
                }
                if (!record.isConsistent()) {
                    errors.add(new RowError(count + 1, "row", "Column count differs from the header"));
                    continue;
                }
                try {
                    plan.add(record);
                } catch (StorageLocationImportPlan.InvalidCell e) {
                    errors.add(new RowError(count + 1, e.column, e.getMessage()));
                }
            }
            if (count == 0) {
                errors.add(new RowError(1, "file", "Expected at least one data row"));
            }
        } catch (UncheckedIOException e) {
            errors.add(new RowError(count + 2, "row", "Invalid CSV"));
        }
        return count;
    }
}
