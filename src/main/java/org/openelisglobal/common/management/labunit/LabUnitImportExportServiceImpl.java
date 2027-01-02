package org.openelisglobal.common.management.labunit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.domain.Domain;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ExportDocument;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ExportLabUnit;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ExportTestRef;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.FieldDiff;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.PlanRow;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.SkippedTest;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.SupportedLocaleService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.localization.valueholder.SupportedLocale;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.systemmodule.valueholder.SystemModule;
import org.openelisglobal.systemusermodule.valueholder.RoleModule;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testconfiguration.service.TestSectionCreateService;
import org.openelisglobal.testconfiguration.service.TestSectionTestAssignService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-189 M5b: Lab Units (test sections) export, non-mutating preview, and
 * apply implementation.
 */
@Service
public class LabUnitImportExportServiceImpl implements LabUnitImportExportService {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private static final Pattern FORMULA_TEXT = Pattern.compile("'*[=+\\-@\\t\\r]");
    private static final String CSV_HEADER = "name,description,domain,isActive,sortOrder,isExternal,requireTrackedMedia,testCount,tests";

    @Autowired
    private TestSectionService testSectionService;

    @Autowired
    private TestService testService;

    @Autowired
    private LocalizationService localizationService;

    @Autowired
    private SupportedLocaleService supportedLocaleService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private TestSectionCreateService testSectionCreateService;

    @Autowired
    private TestSectionTestAssignService testSectionTestAssignService;

    /**
     * One unit of the file. {@code clearGramStain} is true only when the file gives
     * an empty gram stain test: a missing field or a JSON null (what a Config
     * export writes) leaves the unit's gram stain test as it is.
     */
    private record ParsedUnit(int line, String name, Map<String, String> names, String description, String domain,
            Boolean isActive, Boolean isExternal, Boolean requireTrackedMedia, Integer sortOrder,
            String gramStainTestName, boolean clearGramStain, List<String> testRefs, List<String> validationErrors) {
    }

    private record EvaluatedRow(PlanRow planRow, ParsedUnit parsed, TestSection existingSection, Domain parsedDomain,
            Map<String, String> resolvedNames, List<Test> matchedTestsToAssign, Test gramStainTest) {
    }

    private enum MatchStatus {
        FOUND, NOT_FOUND, AMBIGUOUS
    }

    private record TestLookupResult(MatchStatus status, Test test) {
        static TestLookupResult found(Test test) {
            return new TestLookupResult(MatchStatus.FOUND, test);
        }

        static TestLookupResult notFound() {
            return new TestLookupResult(MatchStatus.NOT_FOUND, null);
        }

        static TestLookupResult ambiguous() {
            return new TestLookupResult(MatchStatus.AMBIGUOUS, null);
        }
    }

    /**
     * Tiered test lookup index that searches descriptions first, then internal
     * names, then localized display names. Keys that match more than one distinct
     * test within the winning tier are flagged as ambiguous rather than picking an
     * arbitrary test.
     */
    private static final class TestLookupIndex {
        private final Map<String, Test> byDescription = new HashMap<>();
        private final Set<String> ambiguousDescriptions = new HashSet<>();
        private final Map<String, Test> byName = new HashMap<>();
        private final Set<String> ambiguousNames = new HashSet<>();
        private final Map<String, Test> byLocalizedName = new HashMap<>();
        private final Set<String> ambiguousLocalizedNames = new HashSet<>();

        void index(List<Test> allTests) {
            if (allTests == null) {
                return;
            }
            for (Test test : allTests) {
                put(byDescription, ambiguousDescriptions, test.getDescription(), test);
            }
            for (Test test : allTests) {
                put(byName, ambiguousNames, test.getName(), test);
            }
            for (Test test : allTests) {
                put(byLocalizedName, ambiguousLocalizedNames, safeLocalizedTestName(test), test);
            }
        }

        private static void put(Map<String, Test> map, Set<String> ambiguous, String rawKey, Test test) {
            String clean = trimToNull(rawKey);
            if (clean == null) {
                return;
            }
            String key = clean.toLowerCase(Locale.ROOT);
            if (ambiguous.contains(key)) {
                return;
            }
            Test existing = map.get(key);
            if (existing == null) {
                map.put(key, test);
            } else if (!sameTest(existing, test)) {
                map.remove(key);
                ambiguous.add(key);
            }
        }

        private static boolean sameTest(Test a, Test b) {
            if (a == b) {
                return true;
            }
            return a.getId() != null && a.getId().equals(b.getId());
        }

        TestLookupResult resolve(String rawRef) {
            String clean = trimToNull(rawRef);
            if (clean == null) {
                return TestLookupResult.notFound();
            }
            String key = clean.toLowerCase(Locale.ROOT);
            TestLookupResult result = resolveTier(byDescription, ambiguousDescriptions, key);
            if (result != null) {
                return result;
            }
            result = resolveTier(byName, ambiguousNames, key);
            if (result != null) {
                return result;
            }
            result = resolveTier(byLocalizedName, ambiguousLocalizedNames, key);
            return result != null ? result : TestLookupResult.notFound();
        }

        private static TestLookupResult resolveTier(Map<String, Test> map, Set<String> ambiguous, String key) {
            if (ambiguous.contains(key)) {
                return TestLookupResult.ambiguous();
            }
            Test found = map.get(key);
            return found != null ? TestLookupResult.found(found) : null;
        }
    }

    private record EvaluationContext(Map<String, TestSection> existingByName, List<TestSection> allSections,
            String fallbackLocale, Set<String> activeLocales, TestLookupIndex testIndex,
            Map<String, Set<String>> assignedTestIdsBySectionId) {
    }

    @Override
    @Transactional(readOnly = true)
    public String exportJson(String scope) {
        String normalizedScope = requireValidScope(scope);
        List<ExportLabUnit> units = buildExportUnits(normalizedScope);
        ExportDocument document = new ExportDocument(LabUnitImportExportApi.EXPORT_FORMAT_NAME,
                LabUnitImportExportApi.EXPORT_FORMAT_VERSION, normalizedScope, Instant.now().toString(), units);
        try {
            return JSON.writeValueAsString(document);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize lab units export JSON", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public String exportCsv(String scope) {
        String normalizedScope = requireValidScope(scope);
        boolean includeTests = !LabUnitImportExportApi.SCOPE_CONFIG.equals(normalizedScope);
        boolean isFull = LabUnitImportExportApi.SCOPE_FULL.equals(normalizedScope);
        List<TestSection> sections = managedSectionsSorted();
        String fallback = fallbackLocaleCode();
        List<String> locales = isFull
                ? activeLocaleCodes().stream().filter(code -> !code.equals(fallback)).sorted().toList()
                : List.of();
        Map<String, String> testLabelById = isFull ? testLabelsById() : Map.of();

        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER);
        for (String locale : locales) {
            sb.append(",name_").append(locale);
        }
        if (isFull) {
            sb.append(",gramStainTestName");
        }
        sb.append('\n');
        for (TestSection section : sections) {
            String name = sectionIdentifyingName(section, fallback);
            List<Test> tests = safeTestsInSection(section.getId());
            String testNames = "";
            if (includeTests) {
                List<String> names = new ArrayList<>();
                for (Test test : tests) {
                    names.add(escapeListItem(exportTestLabel(test)));
                }
                names.sort(String::compareToIgnoreCase);
                testNames = String.join(";", names);
            }
            sb.append(csvCell(name)).append(',').append(csvCell(nullToEmpty(section.getDescription()))).append(',')
                    .append(csvCell(Domain.normalize(section.getDomain()))).append(',')
                    .append(csvCell("Y".equals(section.getIsActive()))).append(',')
                    .append(csvCell(section.getSortOrderInt())).append(',')
                    .append(csvCell("Y".equals(section.getIsExternal()))).append(',')
                    .append(csvCell(section.isRequireTrackedMedia())).append(',').append(csvCell(tests.size()))
                    .append(',').append(csvCell(testNames));
            Map<String, String> localizedNames = section.getLocalization() == null ? Map.of()
                    : section.getLocalization().getValuesAsMap();
            for (String locale : locales) {
                sb.append(',').append(csvCell(nullToEmpty(localizedNames.get(locale))));
            }
            if (isFull) {
                sb.append(',').append(csvCell(section.getGramStainTestId() == null ? ""
                        : nullToEmpty(testLabelById.get(section.getGramStainTestId()))));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    @Override
    @Transactional(readOnly = true)
    public ImportPlan preview(InputStream in, String fileName, String mode) {
        String normalizedMode = requireValidMode(mode);
        List<String> errors = new ArrayList<>();
        List<ParsedUnit> parsedUnits = parseInput(in, fileName, errors);
        if (!errors.isEmpty()) {
            return new ImportPlan(normalizedMode, false, emptyCounts(), List.of(), errors);
        }
        List<EvaluatedRow> evaluated = evaluateAll(parsedUnits, normalizedMode);
        return buildPlan(normalizedMode, false, evaluated, List.of());
    }

    @Override
    @Transactional
    public ImportPlan apply(InputStream in, String fileName, String mode, String sysUserId) {
        String normalizedMode = requireValidMode(mode);
        List<String> errors = new ArrayList<>();
        List<ParsedUnit> parsedUnits = parseInput(in, fileName, errors);
        if (!errors.isEmpty()) {
            return new ImportPlan(normalizedMode, false, emptyCounts(), List.of(), errors);
        }
        List<EvaluatedRow> evaluated = evaluateAll(parsedUnits, normalizedMode);
        for (EvaluatedRow row : evaluated) {
            String outcome = row.planRow().outcome();
            if (LabUnitImportExportApi.OUTCOME_NEW.equals(outcome)) {
                applyCreate(row, sysUserId);
            } else if (LabUnitImportExportApi.OUTCOME_UPDATED.equals(outcome)) {
                applyUpdate(row, sysUserId);
            }
        }
        return buildPlan(normalizedMode, true, evaluated, List.of());
    }

    private void applyCreate(EvaluatedRow row, String sysUserId) {
        ParsedUnit parsed = row.parsed();
        String identifyingName = row.planRow().name();

        Localization localization = new Localization();
        localization.setDescription("test unit name");
        localization.setSysUserId(sysUserId);
        for (Map.Entry<String, String> entry : row.resolvedNames().entrySet()) {
            String val = trimToNull(entry.getValue());
            if (val != null) {
                localization.setLocalizedValue(entry.getKey(), val);
            }
        }

        TestSection section = new TestSection();
        section.setTestSectionName(identifyingName);
        section.setDescription(parsed.description().trim());
        section.setDomain(row.parsedDomain().name());
        section.setIsActive(Boolean.TRUE.equals(parsed.isActive()) ? "Y" : "N");
        section.setIsExternal(Boolean.TRUE.equals(parsed.isExternal()) ? "Y" : "N");
        section.setNameKey("testSection." + identifyingName.replaceAll(" ", "_"));
        section.setSortOrderInt(parsed.sortOrder() != null ? parsed.sortOrder() : Integer.MAX_VALUE);
        section.setRequireTrackedMedia(Boolean.TRUE.equals(parsed.requireTrackedMedia()));
        section.setSysUserId(sysUserId);

        SystemModule workplanModule = createSystemModule("Workplan", identifyingName, sysUserId);
        SystemModule resultModule = createSystemModule("LogbookResults", identifyingName, sysUserId);
        SystemModule validationModule = createSystemModule("ResultValidation", identifyingName, sysUserId);

        Role resultsRole = roleService.getRoleByName(Constants.ROLE_RESULTS);
        Role validationRole = roleService.getRoleByName(Constants.ROLE_VALIDATION);

        testSectionCreateService.insertTestSection(localization, section, workplanModule, resultModule,
                validationModule, createRoleModule(sysUserId, workplanModule, resultsRole),
                createRoleModule(sysUserId, resultModule, resultsRole),
                createRoleModule(sysUserId, validationModule, validationRole));

        if (!row.matchedTestsToAssign().isEmpty() && section.getId() != null) {
            List<String> testIds = new ArrayList<>();
            for (Test test : row.matchedTestsToAssign()) {
                testIds.add(test.getId());
            }
            testSectionTestAssignService.assignTestsToSection(testIds, section.getId(), sysUserId);
        }

        if (row.gramStainTest() != null && section.getId() != null) {
            section.setGramStainTestId(row.gramStainTest().getId());
            section.setSysUserId(sysUserId);
            testSectionService.update(section);
        }

        LogEvent.logInfo(getClass().getSimpleName(), "applyCreate",
                "Imported new lab unit '" + identifyingName + "' by " + sysUserId);
    }

    private void applyUpdate(EvaluatedRow row, String sysUserId) {
        TestSection section = row.existingSection();
        ParsedUnit parsed = row.parsed();

        if (!row.resolvedNames().isEmpty()) {
            Localization localization = section.getLocalization();
            boolean isNew = localization == null;
            if (isNew) {
                localization = new Localization();
                localization.setDescription("test unit name");
                section.setLocalization(localization);
            }
            for (Map.Entry<String, String> entry : row.resolvedNames().entrySet()) {
                String value = entry.getValue() == null ? "" : entry.getValue().trim();
                localization.setLocalizedValue(entry.getKey(), value);
            }
            localization.setSysUserId(sysUserId);
            if (isNew) {
                localizationService.insert(localization);
            } else {
                localizationService.update(localization);
            }
        }

        section.setDescription(parsed.description().trim());
        section.setDomain(row.parsedDomain().name());
        if (parsed.isActive() != null) {
            section.setIsActive(parsed.isActive() ? "Y" : "N");
        }
        if (parsed.isExternal() != null) {
            section.setIsExternal(parsed.isExternal() ? "Y" : "N");
        }
        if (parsed.requireTrackedMedia() != null) {
            section.setRequireTrackedMedia(parsed.requireTrackedMedia());
        }
        if (parsed.sortOrder() != null) {
            section.setSortOrderInt(parsed.sortOrder());
        }
        if (row.gramStainTest() != null) {
            section.setGramStainTestId(row.gramStainTest().getId());
        } else if (parsed.clearGramStain()) {
            section.setGramStainTestId(null);
        }
        section.setSysUserId(sysUserId);
        testSectionService.update(section);

        if (!row.matchedTestsToAssign().isEmpty()) {
            List<String> testIds = new ArrayList<>();
            for (Test test : row.matchedTestsToAssign()) {
                testIds.add(test.getId());
            }
            testSectionTestAssignService.assignTestsToSection(testIds, section.getId(), sysUserId);
        }

        LogEvent.logInfo(getClass().getSimpleName(), "applyUpdate",
                "Updated lab unit '" + section.getTestSectionName() + "' via import by " + sysUserId);
    }

    private List<EvaluatedRow> evaluateAll(List<ParsedUnit> parsedUnits, String mode) {
        EvaluationContext ctx = buildContext();
        List<EvaluatedRow> results = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        Set<String> seenLocalizedNames = new HashSet<>();

        for (ParsedUnit unit : parsedUnits) {
            results.add(evaluateOne(unit, mode, ctx, seenNames, seenLocalizedNames));
        }
        return results;
    }

    private EvaluatedRow evaluateOne(ParsedUnit unit, String mode, EvaluationContext ctx, Set<String> seenNames,
            Set<String> seenLocalizedNames) {
        Map<String, String> resolvedNames = new LinkedHashMap<>();
        if (unit.names() != null) {
            for (Map.Entry<String, String> entry : unit.names().entrySet()) {
                String code = trimToNull(entry.getKey());
                if (code != null) {
                    resolvedNames.put(code, entry.getValue() == null ? "" : entry.getValue().trim());
                }
            }
        }
        String identifyingName = trimToNull(unit.name());
        if (identifyingName == null) {
            identifyingName = trimToNull(resolvedNames.get(ctx.fallbackLocale()));
        }
        boolean fallbackNameFromIdentifier = identifyingName != null
                && !resolvedNames.containsKey(ctx.fallbackLocale());
        if (fallbackNameFromIdentifier) {
            resolvedNames.put(ctx.fallbackLocale(), identifyingName);
        }

        // Reject malformed metadata values collected during parsing
        if (!unit.validationErrors().isEmpty()) {
            return rejected(unit, nullToEmpty(identifyingName), unit.domain(), null,
                    String.join("; ", unit.validationErrors()));
        }

        // Validate identifying name presence
        if (identifyingName == null) {
            return rejected(unit, "", unit.domain(), null, "name (or names." + ctx.fallbackLocale() + ") is required");
        }

        // Reserved "user" sentinel section cannot be imported or modified
        if (TestSectionService.USER_SENTINEL_SECTION_NAME.equalsIgnoreCase(identifyingName)) {
            return rejected(unit, identifyingName, unit.domain(), null,
                    "'" + TestSectionService.USER_SENTINEL_SECTION_NAME + "' is a reserved system section");
        }

        // Reject duplicate unit names within the same file
        String normalizedKey = identifyingName.toLowerCase(Locale.ROOT);
        if (!seenNames.add(normalizedKey)) {
            return rejected(unit, identifyingName, unit.domain(), null,
                    "Duplicate lab unit name '" + identifyingName + "' in import file");
        }

        // Match existing unit by name (case-insensitive) before applying name-length
        // checks so unchanged legacy names > 20 chars are accepted as unchanged.
        TestSection existing = ctx.existingByName().get(normalizedKey);
        if (existing != null && fallbackNameFromIdentifier
                && !identifyingName.equalsIgnoreCase(sectionIdentifyingName(existing, ctx.fallbackLocale()))) {
            resolvedNames.remove(ctx.fallbackLocale());
        }
        Map<String, String> existingNames = existing == null || existing.getLocalization() == null ? Map.of()
                : existing.getLocalization().getValuesAsMap();

        // Validate supported locales & 20-char name cap (for new or renamed units)
        for (Map.Entry<String, String> entry : resolvedNames.entrySet()) {
            String localeCode = entry.getKey();
            if (!ctx.activeLocales().isEmpty() && !ctx.activeLocales().contains(localeCode)) {
                return rejected(unit, identifyingName, unit.domain(), existing == null ? null : existing.getId(),
                        "Unsupported locale code: " + localeCode);
            }
            String value = trimToNull(entry.getValue());
            String existingValue = existing == null ? null : trimToNull(existingNames.get(localeCode));
            boolean isUnchanged = existing != null && value != null && value.equals(existingValue);
            if (value != null && !isUnchanged && value.length() > LabUnitImportExportApi.NAME_MAX_LENGTH) {
                return rejected(unit, identifyingName, unit.domain(), existing == null ? null : existing.getId(),
                        "names." + localeCode + " must be at most " + LabUnitImportExportApi.NAME_MAX_LENGTH
                                + " characters");
            }
        }
        boolean identifyingNameUnchanged = existing != null
                && (identifyingName.equals(sectionIdentifyingName(existing, ctx.fallbackLocale()))
                        || identifyingName.equals(trimToNull(existing.getTestSectionName())));
        if (!identifyingNameUnchanged && identifyingName.length() > LabUnitImportExportApi.NAME_MAX_LENGTH) {
            return rejected(unit, identifyingName, unit.domain(), existing == null ? null : existing.getId(),
                    "name must be at most " + LabUnitImportExportApi.NAME_MAX_LENGTH + " characters");
        }

        // Description is required and max 60 characters (matching editor rules)
        String description = trimToNull(unit.description());
        if (description == null) {
            return rejected(unit, identifyingName, unit.domain(), null, "description is required");
        }
        if (description.length() > LabUnitImportExportApi.DESCRIPTION_MAX_LENGTH) {
            return rejected(unit, identifyingName, unit.domain(), null,
                    "description must be at most " + LabUnitImportExportApi.DESCRIPTION_MAX_LENGTH + " characters");
        }

        // Domain MUST be validated via Domain.fromRaw (NOT Domain.normalize, which
        // silently converts blank/typos into CLINICAL).
        String rawDomain = trimToNull(unit.domain());
        if (rawDomain == null) {
            return rejected(unit, identifyingName, null, null,
                    "domain is required (CLINICAL, ENVIRONMENTAL, or VECTOR)");
        }
        Domain parsedDomain = Domain.fromRaw(rawDomain);
        if (parsedDomain == null) {
            return rejected(unit, identifyingName, rawDomain, null,
                    "Invalid domain '" + rawDomain + "'. Allowed values: CLINICAL, ENVIRONMENTAL, VECTOR");
        }

        // Check localized-name collisions for both new and updated units.
        String collision = nameUsedByAnotherUnit(resolvedNames, existing, ctx.allSections());
        if (collision != null) {
            return rejected(unit, identifyingName, parsedDomain.name(), existing == null ? null : existing.getId(),
                    "A lab unit with localized name '" + collision + "' already exists");
        }
        for (Map.Entry<String, String> entry : resolvedNames.entrySet()) {
            String localizedVal = trimToNull(entry.getValue());
            if (localizedVal != null) {
                String localeKey = entry.getKey() + ":" + localizedVal.toLowerCase(Locale.ROOT);
                if (!seenLocalizedNames.add(localeKey)) {
                    return rejected(unit, identifyingName, parsedDomain.name(),
                            existing == null ? null : existing.getId(), "Duplicate localized name '" + localizedVal
                                    + "' for locale '" + entry.getKey() + "' in import file");
                }
            }
        }

        // Resolve tests (missing tests are recorded as skipped, never failing the file)
        List<Test> matchedTests = new ArrayList<>();
        List<String> testsToAssignNames = new ArrayList<>();
        List<SkippedTest> skippedTests = new ArrayList<>();
        Set<String> alreadyAssignedIds = existing == null ? Set.of()
                : ctx.assignedTestIdsBySectionId().getOrDefault(existing.getId(), Set.of());
        Set<String> seenTestIds = new LinkedHashSet<>();

        for (String ref : unit.testRefs()) {
            String cleanRef = trimToNull(ref);
            if (cleanRef == null) {
                continue;
            }
            TestLookupResult lookup = ctx.testIndex().resolve(cleanRef);
            if (lookup.status() == MatchStatus.AMBIGUOUS) {
                skippedTests.add(new SkippedTest(cleanRef, "Ambiguous test reference (matches multiple tests)"));
                continue;
            }
            if (lookup.status() == MatchStatus.NOT_FOUND) {
                skippedTests.add(new SkippedTest(cleanRef, "Test not found"));
                continue;
            }
            Test found = lookup.test();
            if (!seenTestIds.add(found.getId())) {
                continue;
            }
            if (!alreadyAssignedIds.contains(found.getId())) {
                matchedTests.add(found);
                testsToAssignNames.add(exportTestLabel(found));
            }
        }

        // Resolve optional gramStainTestName: missing or ambiguous test is skipped,
        // while a uniquely matched test must satisfy editor rules (active, orderable,
        // and assigned to this lab unit).
        Test gramStainTest = null;
        String gramRef = trimToNull(unit.gramStainTestName());
        if (gramRef != null) {
            TestLookupResult gramLookup = ctx.testIndex().resolve(gramRef);
            if (gramLookup.status() == MatchStatus.AMBIGUOUS) {
                skippedTests
                        .add(new SkippedTest(gramRef, "Ambiguous gram stain test reference (matches multiple tests)"));
            } else if (gramLookup.status() == MatchStatus.NOT_FOUND) {
                skippedTests.add(new SkippedTest(gramRef, "Gram stain test not found"));
            } else {
                gramStainTest = gramLookup.test();
                String gramTestId = gramStainTest.getId();
                boolean inUnit = alreadyAssignedIds.contains(gramTestId)
                        || matchedTests.stream().anyMatch(t -> gramTestId.equals(t.getId()));
                boolean isActive = "Y".equals(gramStainTest.getIsActive());
                boolean isOrderable = Boolean.TRUE.equals(gramStainTest.getOrderable());
                if (!inUnit || !isActive || !isOrderable) {
                    return rejected(unit, identifyingName, parsedDomain.name(),
                            existing == null ? null : existing.getId(), "gramStainTestName '" + gramRef
                                    + "' must reference an active, orderable test assigned to this lab unit");
                }
            }
        }

        if (existing == null) {
            if (LabUnitImportExportApi.MODE_UPDATE_ONLY.equals(mode)) {
                return new EvaluatedRow(
                        new PlanRow(unit.line(), identifyingName, parsedDomain.name(),
                                LabUnitImportExportApi.OUTCOME_SKIPPED, null, "Does not exist (update_only mode)",
                                List.of(), List.of(), skippedTests),
                        unit, null, parsedDomain, resolvedNames, List.of(), null);
            }
            return new EvaluatedRow(
                    new PlanRow(unit.line(), identifyingName, parsedDomain.name(), LabUnitImportExportApi.OUTCOME_NEW,
                            null, null, List.of(), testsToAssignNames, skippedTests),
                    unit, null, parsedDomain, resolvedNames, matchedTests, gramStainTest);
        }

        if (LabUnitImportExportApi.MODE_CREATE_ONLY.equals(mode)) {
            return new EvaluatedRow(
                    new PlanRow(unit.line(), identifyingName, parsedDomain.name(),
                            LabUnitImportExportApi.OUTCOME_SKIPPED, existing.getId(),
                            "Already exists (create_only mode)", List.of(), List.of(), skippedTests),
                    unit, existing, parsedDomain, resolvedNames, List.of(), null);
        }

        List<FieldDiff> diffs = computeDiffs(existing, unit, parsedDomain, resolvedNames, gramStainTest);
        if (diffs.isEmpty() && matchedTests.isEmpty()) {
            return new EvaluatedRow(new PlanRow(unit.line(), identifyingName, parsedDomain.name(),
                    LabUnitImportExportApi.OUTCOME_UNCHANGED, existing.getId(), null, List.of(), List.of(),
                    skippedTests), unit, existing, parsedDomain, resolvedNames, List.of(), null);
        }

        return new EvaluatedRow(
                new PlanRow(unit.line(), identifyingName, parsedDomain.name(), LabUnitImportExportApi.OUTCOME_UPDATED,
                        existing.getId(), null, diffs, testsToAssignNames, skippedTests),
                unit, existing, parsedDomain, resolvedNames, matchedTests, gramStainTest);
    }

    private List<FieldDiff> computeDiffs(TestSection existing, ParsedUnit unit, Domain parsedDomain,
            Map<String, String> resolvedNames, Test gramStainTest) {
        List<FieldDiff> diffs = new ArrayList<>();

        String oldDesc = nullToEmpty(existing.getDescription()).trim();
        String newDesc = nullToEmpty(unit.description()).trim();
        if (!oldDesc.equals(newDesc)) {
            diffs.add(new FieldDiff("description", oldDesc, newDesc));
        }

        String oldDomain = Domain.normalize(existing.getDomain());
        String newDomain = parsedDomain.name();
        if (!oldDomain.equals(newDomain)) {
            diffs.add(new FieldDiff("domain", oldDomain, newDomain));
        }

        if (unit.isActive() != null) {
            boolean oldActive = "Y".equals(existing.getIsActive());
            if (oldActive != unit.isActive()) {
                diffs.add(new FieldDiff("isActive", String.valueOf(oldActive), String.valueOf(unit.isActive())));
            }
        }

        if (unit.isExternal() != null) {
            boolean oldExternal = "Y".equals(existing.getIsExternal());
            if (oldExternal != unit.isExternal()) {
                diffs.add(new FieldDiff("isExternal", String.valueOf(oldExternal), String.valueOf(unit.isExternal())));
            }
        }

        if (unit.requireTrackedMedia() != null && existing.isRequireTrackedMedia() != unit.requireTrackedMedia()) {
            diffs.add(new FieldDiff("requireTrackedMedia", String.valueOf(existing.isRequireTrackedMedia()),
                    String.valueOf(unit.requireTrackedMedia())));
        }

        if (unit.sortOrder() != null && existing.getSortOrderInt() != unit.sortOrder()) {
            diffs.add(new FieldDiff("sortOrder", String.valueOf(existing.getSortOrderInt()),
                    String.valueOf(unit.sortOrder())));
        }

        Map<String, String> currentNames = existing.getLocalization() == null ? Map.of()
                : existing.getLocalization().getValuesAsMap();
        for (Map.Entry<String, String> entry : resolvedNames.entrySet()) {
            String oldVal = nullToEmpty(currentNames.get(entry.getKey())).trim();
            String newVal = nullToEmpty(entry.getValue()).trim();
            if (!oldVal.equals(newVal)) {
                diffs.add(new FieldDiff("names." + entry.getKey(), oldVal, newVal));
            }
        }

        if (gramStainTest != null && !gramStainTest.getId().equals(existing.getGramStainTestId())) {
            diffs.add(new FieldDiff("gramStainTestId", nullToEmpty(existing.getGramStainTestId()),
                    gramStainTest.getId()));
        } else if (unit.clearGramStain() && trimToNull(existing.getGramStainTestId()) != null) {
            diffs.add(new FieldDiff("gramStainTestId", existing.getGramStainTestId(), ""));
        }

        return diffs;
    }

    private EvaluatedRow rejected(ParsedUnit unit, String name, String domain, String existingId, String reason) {
        return new EvaluatedRow(new PlanRow(unit.line(), name, domain, LabUnitImportExportApi.OUTCOME_REJECTED,
                existingId, reason, List.of(), List.of(), List.of()), unit, null, null, Map.of(), List.of(), null);
    }

    private ImportPlan buildPlan(String mode, boolean applied, List<EvaluatedRow> evaluated, List<String> errors) {
        Map<String, Integer> counts = emptyCounts();
        List<PlanRow> rows = new ArrayList<>();
        for (EvaluatedRow row : evaluated) {
            PlanRow planRow = row.planRow();
            rows.add(planRow);
            counts.merge(planRow.outcome(), 1, Integer::sum);
            if (!planRow.skippedTests().isEmpty()) {
                counts.merge(LabUnitImportExportApi.COUNT_SKIPPED_TESTS, planRow.skippedTests().size(), Integer::sum);
            }
        }
        return new ImportPlan(mode, applied, counts, rows, errors);
    }

    private static Map<String, Integer> emptyCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put(LabUnitImportExportApi.OUTCOME_NEW, 0);
        counts.put(LabUnitImportExportApi.OUTCOME_UPDATED, 0);
        counts.put(LabUnitImportExportApi.OUTCOME_UNCHANGED, 0);
        counts.put(LabUnitImportExportApi.OUTCOME_SKIPPED, 0);
        counts.put(LabUnitImportExportApi.OUTCOME_REJECTED, 0);
        counts.put(LabUnitImportExportApi.COUNT_SKIPPED_TESTS, 0);
        return counts;
    }

    private EvaluationContext buildContext() {
        String fallback = fallbackLocaleCode();
        Set<String> activeLocales = activeLocaleCodes();

        List<TestSection> allSections = new ArrayList<>(testSectionService.getAllTestSections());
        Map<String, TestSection> existingByName = new HashMap<>();
        Map<String, Set<String>> assignedTestIds = new HashMap<>();
        for (TestSection section : allSections) {
            if (TestSectionService.USER_SENTINEL_SECTION_NAME.equals(section.getTestSectionName())) {
                continue;
            }
            String key = sectionIdentifyingName(section, fallback).toLowerCase(Locale.ROOT);
            existingByName.put(key, section);
            if (section.getTestSectionName() != null) {
                existingByName.putIfAbsent(section.getTestSectionName().trim().toLowerCase(Locale.ROOT), section);
            }
            Set<String> testIds = new HashSet<>();
            for (Test test : safeTestsInSection(section.getId())) {
                testIds.add(test.getId());
            }
            assignedTestIds.put(section.getId(), testIds);
        }

        TestLookupIndex testIndex = new TestLookupIndex();
        testIndex.index(testService.getAllTests(false));

        return new EvaluationContext(existingByName, allSections, fallback, activeLocales, testIndex, assignedTestIds);
    }

    private List<ExportLabUnit> buildExportUnits(String scope) {
        boolean includeTests = !LabUnitImportExportApi.SCOPE_CONFIG.equals(scope);
        boolean isFull = LabUnitImportExportApi.SCOPE_FULL.equals(scope);
        String fallback = fallbackLocaleCode();
        Set<String> activeLocales = activeLocaleCodes();

        Map<String, String> testNameById = isFull ? testLabelsById() : Map.of();

        List<ExportLabUnit> result = new ArrayList<>();
        for (TestSection section : managedSectionsSorted()) {
            String name = sectionIdentifyingName(section, fallback);
            Map<String, String> names = section.getLocalization() == null ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(section.getLocalization().getValuesAsMap());
            if (!activeLocales.isEmpty()) {
                names.keySet().removeIf(code -> !code.equals(fallback) && !activeLocales.contains(code));
            }
            if (!names.containsKey(fallback) && !name.isEmpty()) {
                names.put(fallback, name);
            }

            List<ExportTestRef> testRefs = null;
            if (includeTests) {
                testRefs = new ArrayList<>();
                for (Test test : safeTestsInSection(section.getId())) {
                    testRefs.add(new ExportTestRef(test.getId(), exportTestLabel(test), test.getDescription(),
                            isFull ? Domain.normalize(test.getDomain()) : null,
                            isFull ? "Y".equals(test.getIsActive()) : null, isFull ? test.getOrderable() : null));
                }
                testRefs.sort(Comparator.comparing(t -> nullToEmpty(t.name()), String.CASE_INSENSITIVE_ORDER));
            }

            result.add(new ExportLabUnit(name, names, section.getDescription(), Domain.normalize(section.getDomain()),
                    "Y".equals(section.getIsActive()), isFull ? "Y".equals(section.getIsExternal()) : null,
                    isFull ? section.getSortOrderInt() : null, isFull ? section.isRequireTrackedMedia() : null,
                    isFull ? gramStainExportName(section, testNameById) : null, testRefs));
        }
        return result;
    }

    /** The gram stain test's name; empty when the unit has none. */
    private static String gramStainExportName(TestSection section, Map<String, String> testNameById) {
        return trimToNull(section.getGramStainTestId()) == null ? "" : testNameById.get(section.getGramStainTestId());
    }

    private Map<String, String> testLabelsById() {
        Map<String, String> labels = new HashMap<>();
        List<Test> allTests = testService.getAllTests(false);
        if (allTests != null) {
            for (Test test : allTests) {
                labels.put(test.getId(), exportTestLabel(test));
            }
        }
        return labels;
    }

    private List<TestSection> managedSectionsSorted() {
        List<TestSection> sections = new ArrayList<>(testSectionService.getAllTestSections());
        sections.removeIf(s -> TestSectionService.USER_SENTINEL_SECTION_NAME.equals(s.getTestSectionName()));
        sections.sort(Comparator.comparingInt(TestSection::getSortOrderInt).thenComparing(TestSection::getId,
                Comparator.comparing(id -> {
                    try {
                        return Integer.parseInt(id);
                    } catch (NumberFormatException e) {
                        return Integer.MAX_VALUE;
                    }
                })));
        return sections;
    }

    private List<Test> safeTestsInSection(String sectionId) {
        List<Test> tests = testSectionService.getTestsInSection(sectionId);
        return tests == null ? List.of() : tests;
    }

    private List<ParsedUnit> parseInput(InputStream in, String fileName, List<String> errors) {
        if (in == null) {
            errors.add("Import file is required");
            return List.of();
        }
        String lowerName = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        try {
            byte[] bytes = in.readAllBytes();
            if (bytes.length == 0) {
                errors.add("The uploaded file is empty");
                return List.of();
            }
            String trimmedStart = new String(bytes, StandardCharsets.UTF_8).stripLeading();
            if (lowerName.endsWith(".json") || (!lowerName.endsWith(".csv")
                    && (trimmedStart.startsWith("{") || trimmedStart.startsWith("[")))) {
                return parseJson(bytes, errors);
            }
            if (lowerName.endsWith(".csv")) {
                return parseCsv(bytes, errors);
            }
            errors.add("Unsupported file format. Please upload a .json or .csv file.");
            return List.of();
        } catch (IOException e) {
            errors.add("Failed to read import file: " + e.getMessage());
            return List.of();
        }
    }

    private List<ParsedUnit> parseJson(byte[] bytes, List<String> errors) {
        JsonNode root;
        try {
            root = JSON.readTree(bytes);
        } catch (IOException e) {
            errors.add("Invalid JSON file: " + e.getMessage());
            return List.of();
        }
        JsonNode array;
        if (root.isArray()) {
            array = root;
        } else if (root.isObject() && root.has("labUnits") && root.get("labUnits").isArray()) {
            array = root.get("labUnits");
        } else {
            errors.add("JSON must be an array of lab units or an object containing a 'labUnits' array");
            return List.of();
        }

        List<ParsedUnit> units = new ArrayList<>();
        int index = 0;
        for (JsonNode node : array) {
            index++;
            if (!node.isObject()) {
                errors.add("Entry " + index + " must be a JSON object");
                continue;
            }
            String name = textOrNull(node, "name");
            Map<String, String> names = new LinkedHashMap<>();
            JsonNode namesNode = node.get("names");
            if (namesNode != null && namesNode.isObject()) {
                namesNode.fields().forEachRemaining(entry -> {
                    if (!entry.getValue().isNull()) {
                        names.put(entry.getKey(), entry.getValue().asText());
                    }
                });
            }
            String description = textOrNull(node, "description");
            String domain = textOrNull(node, "domain");
            List<String> validationErrors = new ArrayList<>();
            Boolean isActive = boolOrNull(node, "isActive", validationErrors);
            Boolean isExternal = boolOrNull(node, "isExternal", validationErrors);
            Boolean requireTrackedMedia = boolOrNull(node, "requireTrackedMedia", validationErrors);
            Integer sortOrder = intOrNull(node, "sortOrder", validationErrors);
            String gramStainTestName = textOrNull(node, "gramStainTestName");
            JsonNode gramStainNode = node.get("gramStainTestName");
            boolean clearGramStain = gramStainNode != null && gramStainNode.isTextual()
                    && gramStainNode.asText().isBlank();

            List<String> testRefs = new ArrayList<>();
            JsonNode testsNode = node.get("tests");
            if (testsNode != null && testsNode.isArray()) {
                for (JsonNode testItem : testsNode) {
                    if (testItem.isTextual()) {
                        testRefs.add(testItem.asText());
                    } else if (testItem.isObject()) {
                        // Prefer description or name when matching across instances
                        String desc = textOrNull(testItem, "description");
                        String testName = textOrNull(testItem, "name");
                        String ref = desc != null ? desc : testName;
                        if (ref != null) {
                            testRefs.add(ref);
                        }
                    }
                }
            }

            units.add(new ParsedUnit(index, name, names, description, domain, isActive, isExternal, requireTrackedMedia,
                    sortOrder, gramStainTestName, clearGramStain, testRefs, validationErrors));
        }
        return units;
    }

    private List<ParsedUnit> parseCsv(byte[] bytes, List<String> errors) throws IOException {
        BufferedReader reader = CsvParsingUtil.openCsvReader(new java.io.ByteArrayInputStream(bytes));
        String headerLine = CsvParsingUtil.readCsvRecord(reader);
        if (headerLine == null) {
            errors.add("The CSV file is empty");
            return List.of();
        }
        String[] headers = CsvParsingUtil.parseCsvLine(headerLine);
        Map<String, Integer> indices = CsvParsingUtil.createColumnMap(headers);
        if (!indices.containsKey("name")) {
            errors.add("CSV is missing required 'name' column");
            return List.of();
        }

        List<String> localeColumns = new ArrayList<>();
        for (String header : headers) {
            String lower = header == null ? "" : header.trim().toLowerCase(Locale.ROOT);
            if (lower.startsWith("name_") && lower.length() > 5) {
                localeColumns.add(header.trim());
            }
        }

        List<ParsedUnit> units = new ArrayList<>();
        int lineNumber = 1;
        String record;
        while ((record = CsvParsingUtil.readCsvRecord(reader)) != null) {
            lineNumber++;
            if (CsvParsingUtil.isSkippableLine(record)) {
                continue;
            }
            String[] values = CsvParsingUtil.parseCsvLine(record);
            String name = cell(values, indices, "name");
            Map<String, String> names = new LinkedHashMap<>();
            for (String col : localeColumns) {
                String localeCode = col.substring(5);
                String val = cell(values, indices, col.toLowerCase(Locale.ROOT));
                if (val != null) {
                    names.put(localeCode, val);
                }
            }
            String description = cell(values, indices, "description");
            String domain = cell(values, indices, "domain");
            List<String> validationErrors = new ArrayList<>();
            Boolean isActive = parseBoolean(cell(values, indices, "isactive"), "isActive", validationErrors);
            Boolean isExternal = parseBoolean(cell(values, indices, "isexternal"), "isExternal", validationErrors);
            Boolean requireTrackedMedia = parseBoolean(cell(values, indices, "requiretrackedmedia"),
                    "requireTrackedMedia", validationErrors);
            Integer sortOrder = parseInt(cell(values, indices, "sortorder"), "sortOrder", validationErrors);
            String gramStainTestName = cell(values, indices, "gramstaintestname");
            Integer gramStainColumn = indices.get("gramstaintestname");
            boolean clearGramStain = gramStainColumn != null && gramStainColumn < values.length
                    && trimToNull(gramStainTestName) == null;

            List<String> testRefs = new ArrayList<>();
            String testsCell = cell(values, indices, "tests");
            if (testsCell != null) {
                for (String token : splitList(testsCell)) {
                    String clean = trimToNull(token);
                    if (clean != null) {
                        testRefs.add(clean);
                    }
                }
            }

            units.add(new ParsedUnit(lineNumber, name, names, description, domain, isActive, isExternal,
                    requireTrackedMedia, sortOrder, gramStainTestName, clearGramStain, testRefs, validationErrors));
        }
        return units;
    }

    private String nameUsedByAnotherUnit(Map<String, String> names, TestSection section,
            List<TestSection> allSections) {
        if (names == null || names.isEmpty()) {
            return null;
        }
        Map<String, String> current = section == null || section.getLocalization() == null ? Map.of()
                : section.getLocalization().getValuesAsMap();
        for (TestSection other : allSections) {
            if ((section != null && other.getId().equals(section.getId())) || other.getLocalization() == null) {
                continue;
            }
            Map<String, String> otherNames = other.getLocalization().getValuesAsMap();
            for (Map.Entry<String, String> entry : names.entrySet()) {
                String wanted = entry.getValue() == null ? "" : entry.getValue().trim();
                String theirs = otherNames.get(entry.getKey());
                String mine = current.get(entry.getKey());
                if (!wanted.isEmpty() && !(mine != null && wanted.equalsIgnoreCase(mine.trim())) && theirs != null
                        && wanted.equalsIgnoreCase(theirs.trim())) {
                    return wanted;
                }
            }
        }
        return null;
    }

    private String sectionIdentifyingName(TestSection section, String fallback) {
        Localization loc = section.getLocalization();
        if (loc != null) {
            String val = trimToNull(loc.getValuesAsMap().get(fallback));
            if (val != null) {
                return val;
            }
            String localized = trimToNull(loc.getLocalizedValue());
            if (localized != null) {
                return localized;
            }
        }
        return nullToEmpty(section.getTestSectionName()).trim();
    }

    private static String exportTestLabel(Test test) {
        String desc = trimToNull(test.getDescription());
        if (desc != null) {
            return desc;
        }
        String localized = safeLocalizedTestName(test);
        return localized != null ? localized : nullToEmpty(test.getName());
    }

    private static String safeLocalizedTestName(Test test) {
        try {
            return trimToNull(TestServiceImpl.getLocalizedTestNameWithType(test));
        } catch (RuntimeException e) {
            return trimToNull(test.getName());
        }
    }

    private Set<String> activeLocaleCodes() {
        Set<String> codes = new HashSet<>();
        for (SupportedLocale locale : supportedLocaleService.getAllActive()) {
            codes.add(locale.getLocaleCode());
        }
        return codes;
    }

    private String fallbackLocaleCode() {
        String code = supportedLocaleService.getFallbackLocaleCode();
        return trimToNull(code) == null ? "en" : code;
    }

    private static String requireValidMode(String mode) {
        String clean = trimToNull(mode);
        if (clean == null) {
            return LabUnitImportExportApi.MODE_BOTH;
        }
        if (!LabUnitImportExportApi.isValidMode(clean)) {
            throw new IllegalArgumentException(
                    "Invalid import mode '" + clean + "'. Allowed values: create_only, update_only, both");
        }
        return clean;
    }

    private static String requireValidScope(String scope) {
        String clean = trimToNull(scope);
        if (clean == null) {
            return LabUnitImportExportApi.SCOPE_CONFIG;
        }
        if (!LabUnitImportExportApi.isValidScope(clean)) {
            throw new IllegalArgumentException(
                    "Invalid export scope '" + clean + "'. Allowed values: config, with_tests, full");
        }
        return clean;
    }

    private static SystemModule createSystemModule(String menuItem, String identifyingName, String userId) {
        SystemModule module = new SystemModule();
        module.setSystemModuleName(menuItem + ":" + identifyingName);
        module.setDescription(menuItem + "=>" + identifyingName);
        module.setSysUserId(userId);
        module.setHasAddFlag("Y");
        module.setHasDeleteFlag("Y");
        module.setHasSelectFlag("Y");
        module.setHasUpdateFlag("Y");
        return module;
    }

    private static RoleModule createRoleModule(String userId, SystemModule module, Role role) {
        RoleModule roleModule = new RoleModule();
        roleModule.setRole(role);
        roleModule.setSystemModule(module);
        roleModule.setSysUserId(userId);
        roleModule.setHasAdd("Y");
        roleModule.setHasDelete("Y");
        roleModule.setHasSelect("Y");
        roleModule.setHasUpdate("Y");
        return roleModule;
    }

    /** Escapes the list separator, so a test name that holds one stays one name. */
    private static String escapeListItem(String item) {
        return item.replace("\\", "\\\\").replace(";", "\\;");
    }

    /**
     * Splits a semicolon-separated cell, reading {@code \;} and {@code \\} as the
     * literal characters. Any other backslash is kept, so hand-written files need
     * no escaping.
     */
    private static List<String> splitList(String cell) {
        List<String> items = new ArrayList<>();
        StringBuilder item = new StringBuilder();
        for (int i = 0; i < cell.length(); i++) {
            char c = cell.charAt(i);
            char next = i + 1 < cell.length() ? cell.charAt(i + 1) : 0;
            if (c == '\\' && (next == ';' || next == '\\')) {
                item.append(next);
                i++;
            } else if (c == ';') {
                items.add(item.toString());
                item.setLength(0);
            } else {
                item.append(c);
            }
        }
        items.add(item.toString());
        return items;
    }

    /**
     * Writes one cell. Text a spreadsheet would run as a formula gets one leading
     * apostrophe; {@link #cell} takes that one off again. Text that already starts
     * with apostrophes before a formula character gets one more, so both directions
     * agree on every value.
     */
    private static String csvCell(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        if (value instanceof String && FORMULA_TEXT.matcher(text).lookingAt()) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private static String cell(String[] values, Map<String, Integer> indices, String key) {
        Integer idx = indices.get(key);
        if (idx == null || idx < 0 || idx >= values.length) {
            return null;
        }
        String text = trimToNull(values[idx]);
        return text != null && text.startsWith("'") && FORMULA_TEXT.matcher(text).lookingAt() ? text.substring(1)
                : text;
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        return child.asText();
    }

    private static Boolean boolOrNull(JsonNode node, String field, List<String> validationErrors) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        if (child.isBoolean()) {
            return child.booleanValue();
        }
        if (!child.isTextual()) {
            validationErrors.add("Invalid boolean value for '" + field + "': '" + child.asText() + "'");
            return null;
        }
        return parseBoolean(child.asText(), field, validationErrors);
    }

    private static Integer intOrNull(JsonNode node, String field, List<String> validationErrors) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        if (child.isIntegralNumber() && child.canConvertToInt()) {
            return child.intValue();
        }
        if (!child.isTextual()) {
            validationErrors.add("Invalid integer value for '" + field + "': '" + child.asText() + "'");
            return null;
        }
        return parseInt(child.asText(), field, validationErrors);
    }

    private static Boolean parseBoolean(String value, String field, List<String> validationErrors) {
        String clean = trimToNull(value);
        if (clean == null) {
            return null;
        }
        if ("true".equalsIgnoreCase(clean) || "Y".equalsIgnoreCase(clean) || "1".equals(clean)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(clean) || "N".equalsIgnoreCase(clean) || "0".equals(clean)) {
            return Boolean.FALSE;
        }
        validationErrors.add("Invalid boolean value for '" + field + "': '" + clean + "'");
        return null;
    }

    private static Integer parseInt(String value, String field, List<String> validationErrors) {
        String clean = trimToNull(value);
        if (clean == null) {
            return null;
        }
        try {
            return Integer.valueOf(clean);
        } catch (NumberFormatException e) {
            validationErrors.add("Invalid integer value for '" + field + "': '" + clean + "'");
            return null;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
