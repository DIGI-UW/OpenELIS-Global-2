package org.openelisglobal.qaevent.service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.localization.ShippedLabels;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.qaevent.valueholder.NceCategory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Configuration handler for NCE (Non-Conforming Event) categories. Loads NCE
 * categories from CSV into the nce_category table with localization support.
 *
 * Expected CSV format: name,displayKey,active,localization:en,localization:fr
 * General,nce.category.general,Y,General,Général
 *
 * This handler runs after dictionaries (loadOrder 310 > 300).
 */
@Component
public class NceCategoryConfigurationHandler implements DomainConfigurationHandler {

    @Autowired
    private NceCategoryService nceCategoryService;

    @Autowired
    private LocalizationService localizationService;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private volatile CsvLoadSummary lastSummary;

    @Override
    public String getDomainName() {
        return "nce-categories";
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public int getLoadOrder() {
        return 310;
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

        String headerLine = reader.readLine();
        if (headerLine == null) {
            throw new IllegalArgumentException("NCE category configuration file " + fileName + " is empty");
        }

        String[] headers = parseCsvLine(headerLine);
        validateHeaders(headers, fileName);

        int nameIndex = findColumnIndex(headers, "name");
        int displayKeyIndex = findColumnIndex(headers, "displayKey");
        int activeIndex = findColumnIndex(headers, "active");

        // Find localization columns (localization:en, localization:fr, etc.)
        Map<String, Integer> localeColumnIndexes = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            String header = headers[i].trim();
            if (header.startsWith("localization:")) {
                String locale = header.substring("localization:".length());
                localeColumnIndexes.put(locale, i);
            }
        }

        // Load all existing categories into a map for O(1) lookups
        Map<String, NceCategory> existingByName = new HashMap<>();
        for (NceCategory cat : nceCategoryService.getAllNceCategories()) {
            if (cat.getName() != null) {
                existingByName.put(cat.getName(), cat);
            }
        }

        CsvLoadSummary summary = new CsvLoadSummary(getDomainName(), fileName);
        String line;
        int lineNumber = 1;

        try (RowTransactionRunner rowTransaction = new RowTransactionRunner(transactionManager)) {
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().isEmpty() || line.trim().startsWith("#")) {
                    continue;
                }

                String[] values = parseCsvLine(line);
                LoadedRow<NceCategory> result;
                try {
                    result = rowTransaction.run(() -> processCsvLine(values, nameIndex, displayKeyIndex, activeIndex,
                            localeColumnIndexes, existingByName));
                } catch (RuntimeException e) {
                    result = LoadedRow.skipped(CsvLoadSummary.reason(e));
                }
                if (result.outcome() == CsvLoadSummary.Outcome.CREATED) {
                    existingByName.put(result.value().getName(), result.value());
                }
                summary.record(result, getClass().getSimpleName(), lineNumber);
            }
        }

        summary.log(getClass().getSimpleName());
        lastSummary = summary;
    }

    private String[] parseCsvLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder currentValue = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                values.add(currentValue.toString().trim());
                currentValue = new StringBuilder();
            } else {
                currentValue.append(c);
            }
        }
        values.add(currentValue.toString().trim());

        return values.toArray(new String[0]);
    }

    private void validateHeaders(String[] headers, String fileName) {
        if (findColumnIndex(headers, "name") < 0) {
            throw new IllegalArgumentException(
                    "NCE category configuration file " + fileName + " must have a 'name' column");
        }
    }

    private int findColumnIndex(String[] headers, String columnName) {
        for (int i = 0; i < headers.length; i++) {
            if (columnName.equalsIgnoreCase(headers[i].trim())) {
                return i;
            }
        }
        return -1;
    }

    private LoadedRow<NceCategory> processCsvLine(String[] values, int nameIndex, int displayKeyIndex, int activeIndex,
            Map<String, Integer> localeColumnIndexes, Map<String, NceCategory> existingByName) {
        String name = getValueOrEmpty(values, nameIndex);
        String displayKey = getValueOrEmpty(values, displayKeyIndex);
        String active = getValueOrEmpty(values, activeIndex);

        if (name.isEmpty()) {
            return LoadedRow.skipped("missing name");
        }

        // Check if category already exists by name (O(1) lookup)
        NceCategory cached = existingByName.get(name);
        NceCategory existing = cached == null ? null : nceCategoryService.get(cached.getId());

        if (existing != null) {
            // Update existing category
            updateCategory(existing, displayKey, active, values, localeColumnIndexes);
            nceCategoryService.update(existing);
            return LoadedRow.updated(existing);
        } else {
            // Create new NCE category with localization
            Localization localization = createLocalization(name, values, localeColumnIndexes);

            NceCategory category = new NceCategory();
            category.setName(name);
            category.setDisplayKey(displayKey.isEmpty() ? null : displayKey);
            category.setActive(active.isEmpty() || "Y".equalsIgnoreCase(active));
            category.setNameLocalization(localization);

            nceCategoryService.insert(category);
            return LoadedRow.created(category);
        }
    }

    private void updateCategory(NceCategory category, String displayKey, String active, String[] values,
            Map<String, Integer> localeColumnIndexes) {
        if (!displayKey.isEmpty()) {
            category.setDisplayKey(displayKey);
        }
        if (!active.isEmpty()) {
            category.setActive("Y".equalsIgnoreCase(active));
        }

        // Update or create localization
        Localization localization = category.getNameLocalization();
        if (localization == null) {
            localization = createLocalization(category.getName(), values, localeColumnIndexes);
            category.setNameLocalization(localization);
        } else {
            updateLocalization(localization, values, localeColumnIndexes,
                    ShippedLabels.isShipped(category.getDisplayKey()));
            localizationService.update(localization);
        }

    }

    private Localization createLocalization(String description, String[] values,
            Map<String, Integer> localeColumnIndexes) {
        Localization localization = new Localization();
        localization.setDescription("NCE Category: " + description);

        for (Map.Entry<String, Integer> entry : localeColumnIndexes.entrySet()) {
            String locale = entry.getKey();
            String value = getValueOrEmpty(values, entry.getValue());
            if (!value.isEmpty()) {
                localization.setSystemValue(locale, value, false);
            }
        }

        localizationService.insert(localization);
        return localization;
    }

    private void updateLocalization(Localization localization, String[] values,
            Map<String, Integer> localeColumnIndexes, boolean keepSiteLabels) {
        for (Map.Entry<String, Integer> entry : localeColumnIndexes.entrySet()) {
            String locale = entry.getKey();
            String value = getValueOrEmpty(values, entry.getValue());
            if (!value.isEmpty()) {
                localization.setSystemValue(locale, value, keepSiteLabels);
            }
        }
    }

    private String getValueOrEmpty(String[] values, int index) {
        if (index >= 0 && index < values.length) {
            String value = values[index];
            return value != null ? value.trim() : "";
        }
        return "";
    }
}
