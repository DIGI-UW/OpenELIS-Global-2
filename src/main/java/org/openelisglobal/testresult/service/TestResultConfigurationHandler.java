package org.openelisglobal.testresult.service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.configuration.service.CatalogReferenceResolver;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresult.valueholder.TestResultSignificance;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.testterminology.service.TestTerminologyMappingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Handler for loading test result configuration files. Supports CSV format for
 * defining test results (possible values/options for tests).
 *
 * Expected CSV format:
 * testName,resultType,resultValue,sortOrder,isQuantifiable,isActive,isNormal,reportingDecimalPlaces,flags,componentCode
 * HIV Rapid Test,D,Positive,1,N,Y,N,, HIV Rapid Test,D,Negative,2,N,Y,Y,, HIV
 * Rapid Test,D,Inconclusive,3,N,Y,N,, Hemoglobin,N,,1,Y,Y,N,2,
 * Glucose,N,,1,Y,Y,N,0,
 *
 * Result Types: - D = Dictionary (coded value from dictionary entry) - N =
 * Numeric (numeric result with optional reporting decimal places) - A = Alpha
 * (alphanumeric text) - R = Remark (free-form text) - T = Titer (titer ranges
 * like 1:10, 1:20) - M = Multiselect (multiple dictionary values) - C =
 * Cascading multiselect
 *
 * Notes: - First line is the header (required) - testName and resultType are
 * required fields - resultValue is required for Dictionary (D) type, optional
 * for others - For Dictionary types, resultValue should match an existing
 * dictionary entry - sortOrder is optional (auto-assigned if not provided) -
 * isQuantifiable defaults to "N" if not specified - isActive defaults to "Y" if
 * not specified - isNormal defaults to "N" if not specified - isCritical (Y/N)
 * marks a coded answer critical, "N" if not specified - reportingDecimalPlaces
 * is optional, used for numeric types - flags is optional (e.g., "H" for high,
 * "L" for low) - componentCode is optional and names the result component the
 * option belongs to (blank: the primary result) - Existing test results with
 * matching test, value and component will be updated
 */
@Component
public class TestResultConfigurationHandler implements DomainConfigurationHandler {

    @Autowired
    private TestService testService;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TestResultService testResultService;

    @Autowired
    private DictionaryService dictionaryService;

    // The config loader writes tests/test_results in the legacy shape; these bridge
    // that to the new editor's model so loaded tests appear correctly under Sample
    // &
    // Results (components), Ranges (result_limits repointed to the PRIMARY
    // component) and Terminology (LOINC mapping).
    @Autowired
    private TestResultComponentService testResultComponentService;

    @Autowired
    private TestTerminologyMappingService terminologyMappingService;

    @Autowired
    private CatalogReferenceResolver resolver;

    private volatile CsvLoadSummary lastSummary;

    @Override
    public String getDomainName() {
        return "test-results";
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public int getLoadOrder() {
        return 310; // After tests (200) and dictionaries (300)
    }

    @Override
    public CsvLoadSummary getLastSummary() {
        return lastSummary;
    }

    /**
     * Loads each row, then bridges each loaded test, in its own transaction, so a
     * row the service or the database refuses is skipped with its reason and the
     * rest of the file is kept; the file closes with a SUMMARY line (OGC-1751).
     */
    @Override
    public void processConfiguration(InputStream inputStream, String fileName) throws Exception {
        BufferedReader reader = CsvParsingUtil.openCsvReader(inputStream);

        // Read and validate header
        String headerLine = reader.readLine();
        if (headerLine == null) {
            throw new IllegalArgumentException("Test result configuration file " + fileName + " is empty");
        }

        String[] headers = parseCsvLine(headerLine);
        validateHeaders(headers, fileName);

        // Get column indices
        int testNameIndex = findColumnIndex(headers, "testName");
        int resultTypeIndex = findColumnIndex(headers, "resultType");
        int resultValueIndex = findColumnIndex(headers, "resultValue");
        int dictionaryCategoryIndex = findColumnIndex(headers, "dictionaryCategory");
        int sortOrderIndex = findColumnIndex(headers, "sortOrder");
        int isQuantifiableIndex = findColumnIndex(headers, "isQuantifiable");
        int isActiveIndex = findColumnIndex(headers, "isActive");
        int isNormalIndex = findColumnIndex(headers, "isNormal");
        int isCriticalIndex = findColumnIndex(headers, "isCritical");
        int reportingDecimalPlacesIndex = -1;
        for (String name : new String[] { "reportingDecimalPlaces", "decimalPlaces", "significantDigits" }) {
            int index = findColumnIndex(headers, name);
            if (index >= 0) {
                if (reportingDecimalPlacesIndex >= 0) {
                    throw new IllegalArgumentException("Use only one reporting decimal places column");
                }
                reportingDecimalPlacesIndex = index;
            }
        }
        int flagsIndex = findColumnIndex(headers, "flags");
        int significanceIndex = findColumnIndex(headers, "significance");
        int componentCodeIndex = findColumnIndex(headers, "componentCode");

        CsvLoadSummary summary = new CsvLoadSummary(getDomainName(), fileName);
        String line;
        int lineNumber = 1;
        // Tests whose legacy results were loaded — bridged to the new editor model
        // once, after all rows for the file are in.
        Set<String> touchedTestIds = new LinkedHashSet<>();

        try (RowTransactionRunner rowTransaction = new RowTransactionRunner(transactionManager)) {
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                // Skip empty lines and comments (lines starting with #)
                if (line.trim().isEmpty() || line.trim().startsWith("#")) {
                    continue;
                }

                int rowLine = lineNumber;
                int decimalPlacesIndex = reportingDecimalPlacesIndex;
                LoadedRow<String> result;
                try {
                    String[] values = parseCsvLine(line);
                    result = rowTransaction.run(() -> processCsvLine(values, testNameIndex, resultTypeIndex,
                            resultValueIndex, dictionaryCategoryIndex, sortOrderIndex, isQuantifiableIndex,
                            isActiveIndex, isNormalIndex, isCriticalIndex, decimalPlacesIndex, flagsIndex,
                            significanceIndex, componentCodeIndex, rowLine, fileName, touchedTestIds));
                } catch (RuntimeException e) {
                    result = LoadedRow.skipped(CsvLoadSummary.reason(e));
                }
                summary.record(result, getClass().getSimpleName(), rowLine);
            }

            // Bridge every loaded test to the new editor model: create/refresh its
            // PRIMARY result component (Sample & Results) + repoint its options and
            // ranges onto that component, and sync its LOINC into a terminology mapping.
            for (String testId : touchedTestIds) {
                try {
                    rowTransaction.run(() -> {
                        testResultComponentService.syncPrimaryComponentFromLegacy(testId, "1");
                        testResultComponentService.syncDictionaryNormals(testId, "1");
                        Test test = testService.getTestById(testId);
                        if (test != null && test.getLoinc() != null && !test.getLoinc().trim().isEmpty()) {
                            terminologyMappingService.syncLegacyLoinc(testId, test.getLoinc(), "1");
                        }
                        return null;
                    });
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processConfiguration", "Failed to bridge test "
                            + testId + " to the new editor model: " + CsvLoadSummary.reason(e));
                }
            }
        }

        // Refresh display lists
        DisplayListService.getInstance().refreshLists();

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
        boolean hasTestNameColumn = false;
        boolean hasResultTypeColumn = false;

        for (String header : headers) {
            if ("testName".equalsIgnoreCase(header)) {
                hasTestNameColumn = true;
            }
            if ("resultType".equalsIgnoreCase(header)) {
                hasResultTypeColumn = true;
            }
        }

        if (!hasTestNameColumn) {
            throw new IllegalArgumentException(
                    "Test result configuration file " + fileName + " must have a 'testName' column");
        }
        if (!hasResultTypeColumn) {
            throw new IllegalArgumentException(
                    "Test result configuration file " + fileName + " must have a 'resultType' column");
        }
    }

    private int findColumnIndex(String[] headers, String columnName) {
        for (int i = 0; i < headers.length; i++) {
            if (columnName.equalsIgnoreCase(headers[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Process a CSV line and create/update test results. If the test name matches
     * multiple tests (e.g., "Glucose" matches "Glucose(Serum)", "Glucose(Plasma)"),
     * the result configuration is applied to all matching tests.
     *
     * @return created when the row added a result to any matching test, updated
     *         when it only changed existing results, skipped with the reason
     *         otherwise
     */
    private LoadedRow<String> processCsvLine(String[] values, int testNameIndex, int resultTypeIndex,
            int resultValueIndex, int dictionaryCategoryIndex, int sortOrderIndex, int isQuantifiableIndex,
            int isActiveIndex, int isNormalIndex, int isCriticalIndex, int reportingDecimalPlacesIndex, int flagsIndex,
            int significanceIndex, int componentCodeIndex, int lineNumber, String fileName,
            Set<String> touchedTestIds) {

        String testName = getValueOrEmpty(values, testNameIndex);
        String resultType = getValueOrEmpty(values, resultTypeIndex);

        if (testName.isEmpty()) {
            return LoadedRow.skipped("missing testName");
        }

        if (resultType.isEmpty()) {
            return LoadedRow.skipped("missing resultType");
        }

        // Validate result type
        resultType = resultType.toUpperCase();
        if (!isValidResultType(resultType)) {
            return LoadedRow.skipped("invalid resultType '" + resultType + "'. Valid types: D, N, A, R, T, M, C");
        }

        // Find all tests matching the name (handles augmented names like
        // "Glucose(Serum)")
        List<Test> tests = findTestsByName(testName);
        if (tests.isEmpty()) {
            return LoadedRow.skipped("test '" + testName + "' not found");
        }

        String resultValue = getValueOrEmpty(values, resultValueIndex);
        String dictionaryCategory = getValueOrEmpty(values, dictionaryCategoryIndex);

        // For Dictionary types, resultValue is required and must be a valid dictionary
        // entry
        if ("D".equals(resultType) || "M".equals(resultType) || "C".equals(resultType)) {
            if (resultValue.isEmpty()) {
                return LoadedRow.skipped(
                        "dictionary result type '" + resultType + "' requires resultValue for test '" + testName + "'");
            }

            Dictionary dictionary = null;
            if (!dictionaryCategory.isEmpty()) {
                dictionary = dictionaryService.getDictionaryEntryByNameAndCategoryName(resultValue, dictionaryCategory);
                if (dictionary == null) {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "processCsvLine",
                            "Dictionary entry '" + resultValue + "' not found in category '" + dictionaryCategory
                                    + "' (by name). Trying legacy description match.");
                    dictionary = dictionaryService.getDictionaryEntrysByNameAndCategoryDescription(resultValue,
                            dictionaryCategory);
                }
            }
            if (dictionary == null) {
                // Last-resort fallback: name-only. Note this fails silently if duplicate
                // dict_entry rows exist (getMatch returns empty on >1 match); see
                // BaseObjectServiceImpl.getMatch.
                dictionary = dictionaryService.getDictionaryByDictEntry(resultValue);
            }
            if (dictionary == null) {
                return LoadedRow.skipped("dictionary entry '" + resultValue + "'"
                        + (dictionaryCategory.isEmpty() ? "" : " in category '" + dictionaryCategory + "'")
                        + " not found for test '" + testName + "' (result type: " + resultType + "). "
                        + "Ensure the dictionary entry exists in the 'dictionaries' domain configuration "
                        + "(loaded at order 300) before test-results (loaded at order 310)");
            }

            // For dictionary types, store the dictionary ID as the value
            resultValue = dictionary.getId();
        }

        // A named component takes the answer; without one it belongs to the primary
        // result.
        String componentCode = getValueOrEmpty(values, componentCodeIndex);

        // Apply the result configuration to all matching tests
        int resultsCreated = 0;
        int resultsUpdated = 0;
        for (Test test : tests) {
            String componentId = null;
            if (!componentCode.isEmpty()) {
                TestResultComponent component = resolver.resolveComponent(test.getId(), componentCode,
                        fileName + " line " + lineNumber);
                if (component == null) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processCsvLine",
                            "CONFIGURATION ERROR: component '" + componentCode + "' not found for test '" + testName
                                    + "' in line " + lineNumber + " of " + fileName
                                    + ". Load it in the 'result-components' domain first. Skipping.");
                    continue;
                }
                componentId = component.getId();
            }
            TestResult existingResult = findExistingTestResult(test.getId(), resultType, resultValue, componentId);

            if (existingResult != null) {
                updateTestResult(existingResult, values, sortOrderIndex, isQuantifiableIndex, isActiveIndex,
                        isNormalIndex, isCriticalIndex, reportingDecimalPlacesIndex, flagsIndex, significanceIndex);
                LogEvent.logDebug(this.getClass().getSimpleName(), "processCsvLine",
                        "Updated existing test result for test: " + test.getDescription());
                resultsUpdated++;
            } else {
                createTestResult(test, resultType, resultValue, componentId, values, sortOrderIndex,
                        isQuantifiableIndex, isActiveIndex, isNormalIndex, isCriticalIndex, reportingDecimalPlacesIndex,
                        flagsIndex, significanceIndex);
                LogEvent.logDebug(this.getClass().getSimpleName(), "processCsvLine",
                        "Created new test result for test: " + test.getDescription());
                resultsCreated++;
            }
            touchedTestIds.add(test.getId());
        }

        if (resultsCreated + resultsUpdated == 0) {
            return LoadedRow.skipped("component '" + componentCode + "' not found for test '" + testName
                    + "'. Load it in the 'result-components' domain first");
        }

        if (tests.size() > 1) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "processCsvLine",
                    "Applied result config for '" + testName + "' to " + tests.size() + " tests");
        } else {
            LogEvent.logInfo(this.getClass().getSimpleName(), "processCsvLine",
                    "Created/updated test result for test: " + testName);
        }

        return resultsCreated > 0 ? LoadedRow.created(testName) : LoadedRow.updated(testName);
    }

    /**
     * Normalizes a catalog significance cell: blank -&gt; null; a recognized value
     * (case-insensitive) -&gt; its canonical upper form; anything else is rejected
     * with a clear error and stored as null. Positivity indices match the exact
     * canonical name, so an unrecognized value (e.g. a typo or a localized
     * "POSITIF") could never be counted and must not be silently persisted.
     */
    private String normalizeSignificance(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String normalized = raw.toUpperCase();
        if (TestResultSignificance.isRecognized(normalized)) {
            return normalized;
        }
        LogEvent.logError(this.getClass().getSimpleName(), "normalizeSignificance",
                "CONFIGURATION ERROR: unrecognized test_result significance '" + raw
                        + "'. Expected one of POSITIVE, NEGATIVE, INDETERMINATE. Storing null (unclassified).");
        return null;
    }

    private String getValueOrEmpty(String[] values, int index) {
        if (index >= 0 && index < values.length) {
            String value = values[index];
            return value != null ? value : "";
        }
        return "";
    }

    private boolean isValidResultType(String resultType) {
        return "D".equals(resultType) || "N".equals(resultType) || "A".equals(resultType) || "R".equals(resultType)
                || "T".equals(resultType) || "M".equals(resultType) || "C".equals(resultType);
    }

    /**
     * Find all tests matching the given name: the test with that description, as
     * the tests file names it, then a test displayed under that name, then
     * augmented test names (e.g., "Glucose" matches "Glucose(Serum)",
     * "Glucose(Plasma)", etc.).
     *
     * <p>
     * Description comes first because display names repeat: a legacy
     * {@code Hémoglobine(Whole Blood)} is shown in English as "Hemoglobin", and the
     * display-name lookup returns an arbitrary one of the tests sharing it.
     *
     * @param testName the base test name from the CSV
     * @return list of matching tests (may be empty)
     */
    private List<Test> findTestsByName(String testName) {
        List<Test> matchingTests = new ArrayList<>();

        Test test = testService.getTestByDescription(testName);
        if (test == null) {
            test = testService.getTestByNormalizedDescription(testName);
        }
        if (test == null) {
            test = testService.getTestByLocalizedName(testName);
        }
        if (test != null) {
            matchingTests.add(test);
            return matchingTests;
        }

        // No exact match found - search for augmented test names like
        // "TestName(SampleType)"
        // This handles tests created with sample type suffixes
        List<Test> allTests = testService.getAllActiveTests(false);
        String searchPrefix = testName + "(";

        for (Test t : allTests) {
            String description = t.getDescription();
            if (description != null && description.startsWith(searchPrefix)) {
                matchingTests.add(t);
            }
        }

        return matchingTests;
    }

    /**
     * The answer this row updates: same type and value on the same component, where
     * no component means the primary result. An active link wins; otherwise the
     * oldest switched-off link is reused, so a row that switches an answer off, or
     * back on, never adds a second link for it.
     */
    private TestResult findExistingTestResult(String testId, String resultType, String resultValue,
            String componentId) {
        List<TestResult> existingResults = testResultService.getAllMatchingOrdered("test.id", testId, "id", false);
        String primaryId = componentId == null ? primaryComponentId(testId) : null;

        TestResult switchedOff = null;
        for (TestResult result : existingResults) {
            if (isSameAnswer(result, resultType, resultValue, componentId, primaryId)) {
                if (Boolean.TRUE.equals(result.getIsActive())) {
                    return result;
                }
                if (switchedOff == null) {
                    switchedOff = result;
                }
            }
        }

        return switchedOff;
    }

    /**
     * D, M, C and T links match by value (a dictionary id or a titer such as
     * "1:10"); a test has one N, A or R link per type.
     */
    private boolean isSameAnswer(TestResult result, String resultType, String resultValue, String componentId,
            String primaryId) {
        boolean sameComponent = componentId != null ? componentId.equals(result.getComponentId())
                : result.getComponentId() == null || result.getComponentId().equals(primaryId);
        if (!sameComponent || !resultType.equals(result.getTestResultType())) {
            return false;
        }
        if ("D".equals(resultType) || "M".equals(resultType) || "C".equals(resultType) || "T".equals(resultType)) {
            return resultValue != null && resultValue.equals(result.getValue());
        }
        return true;
    }

    private String primaryComponentId(String testId) {
        return testResultComponentService.getActiveComponentsByTestId(testId).stream()
                .filter(TestResultComponent::getIsPrimary).map(TestResultComponent::getId).findFirst().orElse(null);
    }

    private TestResult updateTestResult(TestResult testResult, String[] values, int sortOrderIndex,
            int isQuantifiableIndex, int isActiveIndex, int isNormalIndex, int isCriticalIndex,
            int reportingDecimalPlacesIndex, int flagsIndex, int significanceIndex) {

        // Update sort order
        String sortOrder = getValueOrEmpty(values, sortOrderIndex);
        if (!sortOrder.isEmpty()) {
            testResult.setSortOrder(sortOrder);
        }

        // Update isQuantifiable
        String isQuantifiable = getValueOrEmpty(values, isQuantifiableIndex);
        if (!isQuantifiable.isEmpty()) {
            testResult
                    .setIsQuantifiable("Y".equalsIgnoreCase(isQuantifiable) || "true".equalsIgnoreCase(isQuantifiable));
        }

        // Update isActive
        String isActive = getValueOrEmpty(values, isActiveIndex);
        if (!isActive.isEmpty()) {
            testResult.setIsActive("Y".equalsIgnoreCase(isActive) || "true".equalsIgnoreCase(isActive));
        } else if (!Boolean.TRUE.equals(testResult.getIsActive())) {
            testResult.setIsActive(true);
        }

        // Update isNormal
        String isNormal = getValueOrEmpty(values, isNormalIndex);
        if (!isNormal.isEmpty()) {
            testResult.setIsNormal("Y".equalsIgnoreCase(isNormal) || "true".equalsIgnoreCase(isNormal));
        }

        String isCritical = getValueOrEmpty(values, isCriticalIndex);
        if (!isCritical.isEmpty()) {
            testResult.setIsCritical("Y".equalsIgnoreCase(isCritical) || "true".equalsIgnoreCase(isCritical));
        }

        // Blank import cells preserve laboratory-authored reporting policy.
        String reportingDecimalPlaces = getValueOrEmpty(values, reportingDecimalPlacesIndex);
        if (!reportingDecimalPlaces.isEmpty()) {
            Integer places = org.openelisglobal.result.util.ReportingDecimalPlaces.parse(reportingDecimalPlaces);
            testResult.setReportingDecimalPlaces(places == null ? null : places.toString());
        }

        // Update flags
        String flags = getValueOrEmpty(values, flagsIndex);
        if (!flags.isEmpty()) {
            testResult.setFlags(flags);
        }

        // Significance (surveillance classification POSITIVE/NEGATIVE/INDETERMINATE).
        // A missing column (legacy catalog) leaves the prior value untouched; a
        // present-but-blank cell explicitly clears it to null.
        if (significanceIndex != -1) {
            testResult.setSignificance(normalizeSignificance(getValueOrEmpty(values, significanceIndex)));
        }

        testResultService.update(testResult);
        return testResult;
    }

    private TestResult createTestResult(Test test, String resultType, String resultValue, String componentId,
            String[] values, int sortOrderIndex, int isQuantifiableIndex, int isActiveIndex, int isNormalIndex,
            int isCriticalIndex, int reportingDecimalPlacesIndex, int flagsIndex, int significanceIndex) {

        TestResult testResult = new TestResult();
        testResult.setTest(test);
        testResult.setTestResultType(resultType);
        testResult.setValue(resultValue);
        testResult.setComponentId(componentId);

        // Set sort order
        String sortOrder = getValueOrEmpty(values, sortOrderIndex);
        if (!sortOrder.isEmpty()) {
            testResult.setSortOrder(sortOrder);
        } else {
            // Auto-assign sort order based on existing results count
            List<TestResult> existingResults = testResultService.getActiveTestResultsByTest(test.getId());
            testResult.setSortOrder(String.valueOf(existingResults.size() + 1));
        }

        // Set isQuantifiable
        String isQuantifiable = getValueOrEmpty(values, isQuantifiableIndex);
        if (!isQuantifiable.isEmpty()) {
            testResult
                    .setIsQuantifiable("Y".equalsIgnoreCase(isQuantifiable) || "true".equalsIgnoreCase(isQuantifiable));
        } else {
            testResult.setIsQuantifiable(false);
        }

        // Set isActive
        String isActive = getValueOrEmpty(values, isActiveIndex);
        if (!isActive.isEmpty()) {
            testResult.setIsActive("Y".equalsIgnoreCase(isActive) || "true".equalsIgnoreCase(isActive));
        } else {
            testResult.setIsActive(true);
        }

        // Set isNormal
        String isNormal = getValueOrEmpty(values, isNormalIndex);
        if (!isNormal.isEmpty()) {
            testResult.setIsNormal("Y".equalsIgnoreCase(isNormal) || "true".equalsIgnoreCase(isNormal));
        } else {
            testResult.setIsNormal(false);
        }

        String isCritical = getValueOrEmpty(values, isCriticalIndex);
        testResult.setIsCritical("Y".equalsIgnoreCase(isCritical) || "true".equalsIgnoreCase(isCritical));

        // Set reporting decimal places
        String reportingDecimalPlaces = getValueOrEmpty(values, reportingDecimalPlacesIndex);
        if (reportingDecimalPlacesIndex >= 0) {
            Integer places = org.openelisglobal.result.util.ReportingDecimalPlaces.parse(reportingDecimalPlaces);
            testResult.setReportingDecimalPlaces(places == null ? null : places.toString());
        }

        // Set flags
        String flags = getValueOrEmpty(values, flagsIndex);
        if (!flags.isEmpty()) {
            testResult.setFlags(flags);
        }

        // Significance (surveillance classification POSITIVE/NEGATIVE/INDETERMINATE).
        // Consistent with the update path: a present-but-blank cell sets null.
        if (significanceIndex != -1) {
            testResult.setSignificance(normalizeSignificance(getValueOrEmpty(values, significanceIndex)));
        }

        String testResultId = testResultService.insert(testResult);
        testResult.setId(testResultId);

        return testResult;
    }
}
