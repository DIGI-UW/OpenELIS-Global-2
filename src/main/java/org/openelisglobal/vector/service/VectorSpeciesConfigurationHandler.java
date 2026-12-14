package org.openelisglobal.vector.service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.util.List;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.dictionarycategory.service.DictionaryCategoryService;
import org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.vector.valueholder.VectorSpecies;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Loads vector species from vector-species.csv at startup.
 *
 * CSV format (first line is header, leading # lines are skipped):
 * genus,species,subspecies,sampleTypeAbbrev,isActive,pathogenCategory,lifecycleCategory
 *
 * pathogenCategory — name of a dictionary_category (from
 * vector-dictionaries.csv) stored as an FK on
 * vector_species.pathogen_category_id lifecycleCategory — same, stored as an FK
 * on vector_species.lifecycle_category_id
 *
 * Runs at load order 400: after dictionaries (300) and sample-types (100).
 * Existing records matched by (genus, species, subspecies, sampleTypeId) are
 * updated; new ones are inserted.
 */
@Component
public class VectorSpeciesConfigurationHandler implements DomainConfigurationHandler {

    @Autowired
    private VectorSpeciesService vectorSpeciesService;

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    @Autowired
    private DictionaryCategoryService dictionaryCategoryService;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private volatile CsvLoadSummary lastSummary;

    @Override
    public String getDomainName() {
        return "vector-species";
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public int getLoadOrder() {
        return 400;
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

        // Skip leading comment/blank lines to find the actual header
        String headerLine = null;
        String readLine;
        while ((readLine = reader.readLine()) != null) {
            if (!readLine.trim().isEmpty() && !readLine.trim().startsWith("#")) {
                headerLine = readLine;
                break;
            }
        }
        if (headerLine == null) {
            throw new IllegalArgumentException("Vector species file " + fileName + " is empty or has no header");
        }

        String[] headers = CsvParsingUtil.parseCsvLine(headerLine);
        int genusIdx = findColumn(headers, "genus");
        int speciesIdx = findColumn(headers, "species");
        int subspeciesIdx = findColumn(headers, "subspecies");
        int sampleTypeIdx = findColumn(headers, "sampleTypeAbbrev");
        int isActiveIdx = findColumn(headers, "isActive");
        int pathogenCatIdx = findColumn(headers, "pathogenCategory");
        int lifecycleCatIdx = findColumn(headers, "lifecycleCategory");

        if (genusIdx < 0 || speciesIdx < 0 || sampleTypeIdx < 0) {
            throw new IllegalArgumentException(
                    "Vector species CSV " + fileName + " must have genus, species, sampleTypeAbbrev columns");
        }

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
                LoadedRow<VectorSpecies> result;
                try {
                    result = rowTransaction.run(() -> processRow(values, genusIdx, speciesIdx, subspeciesIdx,
                            sampleTypeIdx, isActiveIdx, pathogenCatIdx, lifecycleCatIdx));
                } catch (RuntimeException e) {
                    result = LoadedRow.skipped(CsvLoadSummary.reason(e));
                }
                summary.record(result, getClass().getSimpleName(), lineNum);
            }
        }

        summary.log(getClass().getSimpleName());
        lastSummary = summary;
    }

    private LoadedRow<VectorSpecies> processRow(String[] values, int genusIdx, int speciesIdx, int subspeciesIdx,
            int sampleTypeIdx, int isActiveIdx, int pathogenCatIdx, int lifecycleCatIdx) {

        String genus = get(values, genusIdx);
        String species = get(values, speciesIdx);
        String subspecies = get(values, subspeciesIdx);
        String sampleTypeAbbrev = get(values, sampleTypeIdx);

        if (genus.isEmpty() || species.isEmpty() || sampleTypeAbbrev.isEmpty()) {
            return LoadedRow.skipped("missing genus, species or sampleTypeAbbrev");
        }

        TypeOfSample sampleType = typeOfSampleService.getTypeOfSampleByLocalAbbrevAndDomain(sampleTypeAbbrev, "V");
        if (sampleType == null) {
            return LoadedRow.skipped("unknown vector sampleTypeAbbrev '" + sampleTypeAbbrev + "'");
        }

        boolean isActive = !"N".equalsIgnoreCase(get(values, isActiveIdx));
        DictionaryCategory pathogenCategory = resolveCategory(get(values, pathogenCatIdx));
        DictionaryCategory lifecycleCategory = resolveCategory(get(values, lifecycleCatIdx));

        VectorSpecies existing = findExisting(genus, species, subspecies, sampleType.getId());

        if (existing != null) {
            existing.setActive(isActive);
            if (pathogenCategory != null) {
                existing.setPathogenCategoryId(Long.valueOf(pathogenCategory.getId()));
            }
            if (lifecycleCategory != null) {
                existing.setLifecycleCategoryId(Long.valueOf(lifecycleCategory.getId()));
            }
            existing.setSysUserId("1");
            vectorSpeciesService.update(existing);
            LogEvent.logInfo(this.getClass().getSimpleName(), "processRow",
                    "Updated vector species: " + genus + " " + species);
            return LoadedRow.updated(existing);
        } else {
            VectorSpecies newSpecies = new VectorSpecies();
            newSpecies.setGenus(genus);
            newSpecies.setSpecies(species);
            newSpecies.setSubspecies(subspecies.isEmpty() ? null : subspecies);
            newSpecies.setActive(isActive);
            if (pathogenCategory != null) {
                newSpecies.setPathogenCategoryId(Long.valueOf(pathogenCategory.getId()));
            }
            if (lifecycleCategory != null) {
                newSpecies.setLifecycleCategoryId(Long.valueOf(lifecycleCategory.getId()));
            }
            vectorSpeciesService.create(newSpecies, sampleType.getId(), "1");
            LogEvent.logInfo(this.getClass().getSimpleName(), "processRow",
                    "Created vector species: " + genus + " " + species);
            return LoadedRow.created(newSpecies);
        }
    }

    private DictionaryCategory resolveCategory(String categoryName) {
        if (categoryName == null || categoryName.isEmpty()) {
            return null;
        }
        DictionaryCategory category = dictionaryCategoryService.getDictionaryCategoryByName(categoryName);
        if (category == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "resolveCategory", "Dictionary category '" + categoryName
                    + "' not found — check vector-dictionaries.csv loaded first");
        }
        return category;
    }

    private VectorSpecies findExisting(String genus, String species, String subspecies, String sampleTypeId) {
        List<VectorSpecies> bySampleType = vectorSpeciesService.getBySampleTypeId(sampleTypeId);
        for (VectorSpecies s : bySampleType) {
            if (genus.equalsIgnoreCase(s.getGenus()) && species.equalsIgnoreCase(s.getSpecies())
                    && nullSafeEquals(subspecies.isEmpty() ? null : subspecies, s.getSubspecies())) {
                return s;
            }
        }
        return null;
    }

    private boolean nullSafeEquals(String a, String b) {
        if (a == null && b == null)
            return true;
        if (a == null || b == null)
            return false;
        return a.equalsIgnoreCase(b);
    }

    private String get(String[] values, int idx) {
        if (idx < 0 || idx >= values.length)
            return "";
        return values[idx] != null ? values[idx] : "";
    }

    private int findColumn(String[] headers, String name) {
        for (int i = 0; i < headers.length; i++) {
            if (name.equalsIgnoreCase(headers[i].trim()))
                return i;
        }
        return -1;
    }
}
