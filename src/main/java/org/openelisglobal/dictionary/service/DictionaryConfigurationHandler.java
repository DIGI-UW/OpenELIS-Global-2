package org.openelisglobal.dictionary.service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.configuration.service.ImportRunContext;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.dictionarycategory.service.DictionaryCategoryService;
import org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory;
import org.openelisglobal.dictionaryterminology.service.DictionaryTerminologyMappingService;
import org.openelisglobal.localization.ShippedLabels;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.LocalizationValueService;
import org.openelisglobal.localization.service.SupportedLocaleService;
import org.openelisglobal.localization.valueholder.Localization;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Handler for loading dictionary configuration files. Supports CSV format with
 * dictionary entries and their categories.
 *
 * Expected CSV format:
 * category,dictEntry,localAbbreviation,isActive,sortOrder,loincCode,displayKey,localization:en,localization:fr
 * Sample Types,Blood,BLD,Y,1,26881-3,dictionary.sampleTypes.blood,Blood,Sang
 * Sample Types,Serum,SER,Y,2,26882-1,dictionary.sampleTypes.serum,Serum,Sérum
 *
 * Notes: - First line is the header (required) - category and dictEntry are
 * required fields - localAbbreviation, isActive, sortOrder, loincCode are
 * optional - isActive defaults to "Y" if not specified - localization:xx
 * columns (where xx is a locale code like en, fr, es) provide translations - If
 * no localization columns are provided, dictEntry is used as the default value
 * for the fallback locale - displayKey (optional) names the entry's key in the
 * interface catalogue; an entry OpenELIS ships carries one so its label is
 * translated in Transifex (OGC-1507), and the localization columns are then
 * written as shipped labels that never replace a lab's own label
 */
@Component
public class DictionaryConfigurationHandler implements DomainConfigurationHandler {

    private static final String LOCALIZATION_COLUMN_PREFIX = "localization:";

    @Autowired
    private DictionaryService dictionaryService;

    @Autowired
    private DictionaryCategoryService dictionaryCategoryService;

    @Autowired
    private LocalizationService localizationService;

    @Autowired
    private LocalizationValueService localizationValueService;

    @Autowired
    private SupportedLocaleService supportedLocaleService;

    @Autowired
    private DictionaryTerminologyMappingService answerTerminology;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private volatile CsvLoadSummary lastSummary;

    @Override
    public String getDomainName() {
        return "dictionaries";
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public int getLoadOrder() {
        return 300; // Independent higher-level configuration
    }

    @Override
    public CsvLoadSummary getLastSummary() {
        return lastSummary;
    }

    /**
     * Rows load one at a time, so Catalog Import can preview a dictionaries file,
     * and a lab can load a list such as its clinical findings from the Admin page
     * (OGC-1686).
     */
    @Override
    public boolean supportsDryRun() {
        return true;
    }

    @Override
    public void processConfiguration(InputStream inputStream, String fileName) throws Exception {
        processConfiguration(inputStream, fileName, false);
    }

    /**
     * Loads each row in its own transaction, so a row the service or the database
     * refuses (an entry repeating another's name or local abbreviation in its
     * category, an over-long value) is skipped with its reason and the other rows
     * of the file are kept. The file closes with a SUMMARY line of the rows
     * created, updated and skipped (OGC-1751). A dry run evaluates the same rows
     * and keeps none of them.
     */
    @Override
    public void processConfiguration(InputStream inputStream, String fileName, boolean dryRun) throws Exception {
        BufferedReader reader = CsvParsingUtil.openCsvReader(inputStream);

        String headerLine = reader.readLine();
        if (headerLine == null) {
            throw new IllegalArgumentException("Dictionary configuration file " + fileName + " is empty");
        }

        String[] headers = CsvParsingUtil.parseCsvLine(headerLine);
        validateHeaders(headers, fileName);

        int categoryIndex = findColumnIndex(headers, "category");
        int dictEntryIndex = findColumnIndex(headers, "dictEntry");
        int localAbbreviationIndex = findColumnIndex(headers, "localAbbreviation");
        int isActiveIndex = findColumnIndex(headers, "isActive");
        int sortOrderIndex = findColumnIndex(headers, "sortOrder");
        int loincCodeIndex = findColumnIndex(headers, "loincCode");
        int displayKeyIndex = findColumnIndex(headers, "displayKey");

        // Detect localization columns (localization:en, localization:fr, etc.)
        Map<String, Integer> localizationColumns = detectLocalizationColumns(headers);

        CsvLoadSummary summary = new CsvLoadSummary(getDomainName(), fileName);
        String line;
        int lineNumber = 1; // Start at 1 since we already read the header

        try (RowTransactionRunner rowTransaction = new RowTransactionRunner(transactionManager, dryRun)) {
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                // Skip empty lines and comments (lines starting with #)
                if (line.trim().isEmpty() || line.trim().startsWith("#")) {
                    continue;
                }

                String[] values = CsvParsingUtil.parseCsvLine(line);
                LoadedRow<Dictionary> result;
                try {
                    result = rowTransaction.run(() -> processCsvLine(values, categoryIndex, dictEntryIndex,
                            localAbbreviationIndex, isActiveIndex, sortOrderIndex, loincCodeIndex, displayKeyIndex,
                            localizationColumns));
                } catch (RuntimeException e) {
                    result = LoadedRow.skipped(CsvLoadSummary.reason(e));
                }
                summary.record(result, getClass().getSimpleName(), lineNumber);
                if (dryRun && ImportRunContext.isPreview() && result.outcome() == CsvLoadSummary.Outcome.CREATED) {
                    notePreviewed(result.value());
                }
            }
        }

        // Refresh display lists if service is available (may be null in unit tests)
        DisplayListService displayListService = DisplayListService.getInstance();
        if (displayListService != null) {
            displayListService.refreshLists();
        }

        summary.log(getClass().getSimpleName());
        lastSummary = summary;
    }

    /**
     * Notes an entry a Catalog Import preview adds, under the name and category it
     * would be stored with, so an answer-terminology file of the same upload finds
     * it as the apply does (OGC-1686). An entry the file updates keeps its stored
     * name, under which the answer-terminology file finds it already.
     */
    private static void notePreviewed(Dictionary entry) {
        ImportRunContext.notePreviewedAnswer(entry.getDictionaryCategory().getCategoryName(), entry.getDictEntry());
    }

    /**
     * Detects localization columns from headers. Columns must be in the format
     * "localization:xx" where xx is a locale code (e.g., en, fr, es).
     *
     * @param headers the CSV header row
     * @return map of locale code to column index
     */
    private Map<String, Integer> detectLocalizationColumns(String[] headers) {
        Map<String, Integer> localizationColumns = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            String header = headers[i].trim().toLowerCase();
            if (header.startsWith(LOCALIZATION_COLUMN_PREFIX)) {
                String locale = header.substring(LOCALIZATION_COLUMN_PREFIX.length());
                if (!locale.isEmpty()) {
                    localizationColumns.put(locale, i);
                }
            }
        }
        return localizationColumns;
    }

    private void validateHeaders(String[] headers, String fileName) {
        boolean hasCategoryColumn = false;
        boolean hasDictEntryColumn = false;

        for (String header : headers) {
            if ("category".equalsIgnoreCase(header)) {
                hasCategoryColumn = true;
            }
            if ("dictEntry".equalsIgnoreCase(header)) {
                hasDictEntryColumn = true;
            }
        }

        if (!hasCategoryColumn) {
            throw new IllegalArgumentException(
                    "Dictionary configuration file " + fileName + " must have a 'category' column");
        }
        if (!hasDictEntryColumn) {
            throw new IllegalArgumentException(
                    "Dictionary configuration file " + fileName + " must have a 'dictEntry' column");
        }
    }

    /**
     * The row a file line updates: a shipped entry by its display key, which a
     * rename in Test Management leaves alone (it rewrites dictEntry), else the
     * entry of that name in the category.
     */
    private Dictionary findExisting(String dictEntry, String categoryName, String displayKey) {
        if (!displayKey.isEmpty()) {
            for (Dictionary keyed : dictionaryService.getAllMatching("nameKey", displayKey)) {
                if (keyed.getDictionaryCategory() != null
                        && categoryName.equals(keyed.getDictionaryCategory().getCategoryName())) {
                    return keyed;
                }
            }
        }
        return dictionaryService.getDictionaryEntryByNameAndCategoryName(dictEntry, categoryName);
    }

    private int findColumnIndex(String[] headers, String columnName) {
        for (int i = 0; i < headers.length; i++) {
            if (columnName.equalsIgnoreCase(headers[i])) {
                return i;
            }
        }
        return -1;
    }

    private LoadedRow<Dictionary> processCsvLine(String[] values, int categoryIndex, int dictEntryIndex,
            int localAbbreviationIndex, int isActiveIndex, int sortOrderIndex, int loincCodeIndex, int displayKeyIndex,
            Map<String, Integer> localizationColumns) {

        String categoryName = getValueOrEmpty(values, categoryIndex);
        String dictEntry = getValueOrEmpty(values, dictEntryIndex);

        if (categoryName.isEmpty()) {
            return LoadedRow.skipped("missing category");
        }

        if (dictEntry.isEmpty()) {
            return LoadedRow.skipped("missing dictEntry");
        }

        DictionaryCategory category = getOrCreateCategory(categoryName);

        // CSV `category` column matches dictionary_category.name, consistent with
        // getOrCreateCategory(categoryName) above. Looking up an existing row by
        // description would silently fail for legacy categories where name and
        // description diverge (e.g. id=218: name="Marital Status Demographic
        // Information", description="Possible marriage status").
        Dictionary existingDict = findExisting(dictEntry, categoryName,
                getValueOrEmpty(values, displayKeyIndex).trim());
        Dictionary saved;
        boolean created = existingDict == null;
        if (!created) {
            updateDictionaryFromCsv(existingDict, values, category, localAbbreviationIndex, isActiveIndex,
                    sortOrderIndex, loincCodeIndex, displayKeyIndex, dictEntry, localizationColumns);
            refuseDuplicate(existingDict, categoryName);
            dictionaryService.update(existingDict);
            saved = existingDict;
        } else {
            Dictionary newDict = new Dictionary();
            newDict.setDictEntry(dictEntry);
            updateDictionaryFromCsv(newDict, values, category, localAbbreviationIndex, isActiveIndex, sortOrderIndex,
                    loincCodeIndex, displayKeyIndex, dictEntry, localizationColumns);
            refuseDuplicate(newDict, categoryName);
            String dictId = dictionaryService.insert(newDict);
            newDict.setId(dictId);
            saved = newDict;
        }
        // A row without a loincCode leaves the answer's LOINC mappings as they are,
        // so they may come from the answer-terminology import instead.
        String loincCode = getValueOrEmpty(values, loincCodeIndex);
        if (!loincCode.isEmpty()) {
            answerTerminology.syncLegacyLoinc(saved.getId(), loincCode, "1");
        }
        return created ? LoadedRow.created(saved) : LoadedRow.updated(saved);
    }

    /**
     * Refuses an entry that repeats another entry's name (ignoring case) or local
     * abbreviation in its category, naming that entry, so the skipped row tells the
     * file's author what to correct. Thrown inside the row's transaction, it rolls
     * back what the row had written (its category, its labels).
     */
    private void refuseDuplicate(Dictionary dictionary, String categoryName) {
        for (Dictionary other : dictionaryService.findDuplicates(dictionary)) {
            String otherName = other.getDictEntry() == null ? "" : other.getDictEntry().trim();
            if (otherName.equalsIgnoreCase(dictionary.getDictEntry().trim())) {
                throw new LIMSDuplicateRecordException(
                        "'" + otherName + "' is already an entry of category '" + categoryName + "'");
            }
            throw new LIMSDuplicateRecordException("local abbreviation '" + dictionary.getLocalAbbreviation()
                    + "' is already used by '" + otherName + "' in category '" + categoryName + "'");
        }
    }

    private String getValueOrEmpty(String[] values, int index) {
        if (index >= 0 && index < values.length) {
            String value = values[index];
            return value != null ? value : "";
        }
        return "";
    }

    private DictionaryCategory getOrCreateCategory(String categoryName) {
        DictionaryCategory category = dictionaryCategoryService.getDictionaryCategoryByName(categoryName);

        if (category == null) {
            category = tryCreateCategoryWithUniqueAbbreviation(categoryName);
        }

        return category;
    }

    private DictionaryCategory tryCreateCategoryWithUniqueAbbreviation(String categoryName) {
        String baseAbbreviation = categoryName.replaceAll("\\s+", "").toUpperCase();
        if (baseAbbreviation.length() > 5) {
            baseAbbreviation = baseAbbreviation.substring(0, 5);
        }

        String abbreviation = baseAbbreviation;
        int suffix = 1;

        while (suffix <= 99) {
            DictionaryCategory candidate = new DictionaryCategory();
            candidate.setCategoryName(categoryName);
            candidate.setDescription(categoryName);
            candidate.setLocalAbbreviation(abbreviation);

            // Check for duplicates before inserting to avoid poisoning the JPA session
            // with a constraint-violation flush (which marks the transaction
            // rollback-only).
            if (!dictionaryCategoryService.duplicateDictionaryCategoryExists(candidate)) {
                String categoryId = dictionaryCategoryService.insert(candidate);
                DictionaryCategory created = dictionaryCategoryService.get(categoryId);
                LogEvent.logInfo(this.getClass().getSimpleName(), "tryCreateCategoryWithUniqueAbbreviation",
                        "Created new dictionary category: " + categoryName + " with abbreviation: " + abbreviation);
                return created;
            }

            LogEvent.logDebug(this.getClass().getSimpleName(), "tryCreateCategoryWithUniqueAbbreviation",
                    "Abbreviation " + abbreviation + " already exists, trying with suffix " + suffix);
            int maxBaseLength = 5 - String.valueOf(suffix).length();
            if (maxBaseLength < 1) {
                maxBaseLength = 1;
            }
            String truncatedBase = baseAbbreviation.length() > maxBaseLength
                    ? baseAbbreviation.substring(0, maxBaseLength)
                    : baseAbbreviation;
            abbreviation = truncatedBase + suffix;
            suffix++;
        }

        throw new IllegalStateException(
                "Could not create dictionary category '" + categoryName + "' - exhausted all abbreviation attempts");
    }

    private void updateDictionaryFromCsv(Dictionary dictionary, String[] values, DictionaryCategory category,
            int localAbbreviationIndex, int isActiveIndex, int sortOrderIndex, int loincCodeIndex, int displayKeyIndex,
            String dictEntry, Map<String, Integer> localizationColumns) {

        dictionary.setDictionaryCategory(category);

        String localAbbreviation = getValueOrEmpty(values, localAbbreviationIndex);
        if (!localAbbreviation.isEmpty() && !localAbbreviation.equals(dictionary.getLocalAbbreviation())) {
            dictionary.setLocalAbbreviation(localAbbreviation);
        }

        String isActive = getValueOrEmpty(values, isActiveIndex);
        if (!isActive.isEmpty()) {
            dictionary.setIsActive(isActive);
        } else {
            dictionary.setIsActive("Y"); // Default to active
        }

        String sortOrderStr = getValueOrEmpty(values, sortOrderIndex);
        if (!sortOrderStr.isEmpty()) {
            try {
                dictionary.setSortOrder(Integer.parseInt(sortOrderStr));
            } catch (NumberFormatException e) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "updateDictionaryFromCsv",
                        "Invalid sortOrder value: " + sortOrderStr);
            }
        }

        String loincCode = getValueOrEmpty(values, loincCodeIndex);
        if (!loincCode.isEmpty()) {
            dictionary.setLoincCode(loincCode);
        }

        String displayKey = getValueOrEmpty(values, displayKeyIndex).trim();
        if (!displayKey.isEmpty()) {
            dictionary.setNameKey(displayKey);
        }

        // Handle localization
        processLocalization(dictionary, values, dictEntry, localizationColumns);
    }

    /**
     * Processes localization columns and sets up translations for the dictionary
     * entry. If no localization columns are provided, uses dictEntry as the default
     * value for the fallback locale (en).
     *
     * @param dictionary          the Dictionary entity to update
     * @param values              the CSV row values
     * @param dictEntry           the dictionary entry name (used as default if no
     *                            translations)
     * @param localizationColumns map of locale code to column index
     */
    private void processLocalization(Dictionary dictionary, String[] values, String dictEntry,
            Map<String, Integer> localizationColumns) {

        // Get or create localization for this dictionary
        Localization localization = dictionary.getLocalizedDictionaryName();
        boolean isNewLocalization = false;

        if (localization == null) {
            localization = new Localization();
            localization.setDescription("dictionary entry: " + dictEntry);
            isNewLocalization = true;
        }

        // Determine what translations to set
        Map<String, String> translations = new HashMap<>();

        if (localizationColumns.isEmpty()) {
            // No localization columns provided - use dictEntry as the fallback (en) value
            translations.put("en", dictEntry);
        } else {
            // Process each localization column
            for (Map.Entry<String, Integer> entry : localizationColumns.entrySet()) {
                String locale = entry.getKey();
                String translationValue = getValueOrEmpty(values, entry.getValue());
                if (!translationValue.isEmpty()) {
                    translations.put(locale, translationValue);
                }
            }

            // If no valid translations found, use dictEntry as fallback
            if (translations.isEmpty()) {
                translations.put("en", dictEntry);
            }
        }

        if (isNewLocalization) {
            // For new localization, set initial values using the deprecated setters
            // which handle both legacy and new systems
            for (Map.Entry<String, String> entry : translations.entrySet()) {
                if ("en".equals(entry.getKey())) {
                    localization.setEnglish(entry.getValue());
                } else if ("fr".equals(entry.getKey())) {
                    localization.setFrench(entry.getValue());
                }
            }

            // Insert the localization to get an ID
            String localizationId = localizationService.insert(localization);
            localization.setId(localizationId);
            dictionary.setLocalizedDictionaryName(localization);

            // Now set all translations using the service (including any beyond en/fr)
            for (Map.Entry<String, String> entry : translations.entrySet()) {
                localizationValueService.setSystemTranslation(localizationId, entry.getKey(), entry.getValue(), "1",
                        false);
            }
        } else {
            // Update existing localization translations
            String localizationId = localization.getId();
            boolean keepSiteLabels = ShippedLabels.isShipped(dictionary.getNameKey());
            for (Map.Entry<String, String> entry : translations.entrySet()) {
                localizationValueService.setSystemTranslation(localizationId, entry.getKey(), entry.getValue(), "1",
                        keepSiteLabels);
            }
        }
    }
}
