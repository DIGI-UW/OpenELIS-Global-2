package org.openelisglobal.test.service;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Vector;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.LocaleChangeListener;
import org.openelisglobal.internationalization.GlobalLocaleResolver;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.qc.dao.TestQcThresholdDAO;
import org.openelisglobal.qc.valueholder.TestQcThreshold;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.test.beanItems.TestResultItem.ResultDisplayType;
import org.openelisglobal.test.dao.TestDAO;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testanalyte.service.TestAnalyteService;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testterminology.service.TestTerminologyMappingService;
import org.openelisglobal.testterminology.valueholder.TestTerminologyMapping;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.LocaleResolver;

@Service
@DependsOn({ "springContext" })
public class TestServiceImpl extends AuditableBaseObjectServiceImpl<Test, String>
        implements TestService, LocaleChangeListener {

    public enum Entity {
        TEST_NAME, TEST_AUGMENTED_NAME, TEST_REPORTING_NAME
    }

    public static final String HIV_TYPE = "HIV_TEST_KIT";
    public static final String SYPHILIS_TYPE = "SYPHILIS_TEST_KIT";
    private static String VARIABLE_TYPE_OF_SAMPLE_ID;
    // private static String LANGUAGE_LOCALE = ConfigurationProperties.getInstance()
    // .getPropertyValue(ConfigurationProperties.Property.DEFAULT_LANG_LOCALE);
    private static Map<Entity, Map<String, String>> entityToMap;

    private PanelItemService panelItemService = SpringContext.getBean(PanelItemService.class);
    private PanelService panelService = SpringContext.getBean(PanelService.class);
    private TestAnalyteService testAnalyteService = SpringContext.getBean(TestAnalyteService.class);
    private TestSectionService testSectionService = SpringContext.getBean(TestSectionService.class);
    private LocalizationService localizationService = SpringContext.getBean(LocalizationService.class);

    @PostConstruct
    private void initialize() {
        LocaleResolver localeResolver = SpringContext.getBean(LocaleResolver.class);
        if (localeResolver instanceof GlobalLocaleResolver) {
            ((GlobalLocaleResolver) localeResolver).addLocalChangeListener(this);
        }
    }

    synchronized void initializeGlobalVariables() {
        TypeOfSample variableTypeOfSample = SpringContext.getBean(TypeOfSampleService.class)
                .getTypeOfSampleByLocalAbbrevAndDomain("Variable", "H");
        VARIABLE_TYPE_OF_SAMPLE_ID = variableTypeOfSample == null ? "-1" : variableTypeOfSample.getId();

        if (entityToMap == null) {
            createEntityMap();
        }
    }

    private synchronized void createEntityMap() {
        entityToMap = new HashMap<>();
        entityToMap.put(Entity.TEST_NAME, createTestIdToNameMap());
        entityToMap.put(Entity.TEST_AUGMENTED_NAME, createTestIdToAugmentedNameMap());
        entityToMap.put(Entity.TEST_REPORTING_NAME, createTestIdToReportingNameMap());
    }

    public TestServiceImpl() {
        super(Test.class);
        this.auditTrailLog = true;
        initializeGlobalVariables();
    }

    private static TestDAO currentTestDAO() {
        return SpringContext.getBean(TestDAO.class);
    }

    @Override
    protected TestDAO getBaseObjectDAO() {
        return currentTestDAO();
    }

    public static List<Test> getTestsInTestSectionById(String testSectionId) {
        return currentTestDAO().getTestsByTestSectionId(testSectionId);
    }

    @Override
    public void localeChanged(String locale) {
        // LANGUAGE_LOCALE = locale;
        refreshTestNames();
    }

    @Override
    public void refreshTestNames() {
        entityToMap.put(Entity.TEST_NAME, createTestIdToNameMap());
        entityToMap.put(Entity.TEST_AUGMENTED_NAME, createTestIdToAugmentedNameMap());
        entityToMap.put(Entity.TEST_REPORTING_NAME, createTestIdToReportingNameMap());
    }

    @Override
    public String getTestMethodName(Test test) {
        return (test != null && test.getMethod() != null) ? test.getMethod().getMethodName() : null;
    }

    public boolean isActive(Test test) {
        return test == null ? false : test.isActive();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestResult> getPossibleTestResults(Test test) {
        return SpringContext.getBean(TestResultService.class).getAllActiveTestResultsPerTest(test);
    }

    @Override
    public String getUOM(Test test, boolean isCD4Conclusion) {
        if (!isCD4Conclusion) {
            if (test != null && test.getUnitOfMeasure() != null) {
                return test.getUnitOfMeasure().getName();
            }
        }

        return "";
    }

    @Override
    public boolean isReportable(Test test) {
        return test != null && "Y".equals(test.getIsReportable());
    }

    @Override
    public String getSortOrder(Test test) {
        return test == null ? "0" : test.getSortOrder();
    }

    @Override
    public ResultDisplayType getDisplayTypeForTestMethod(Test test) {
        String methodName = getTestMethodName(test);

        if (HIV_TYPE.equals(methodName)) {
            return ResultDisplayType.HIV;
        } else if (SYPHILIS_TYPE.equals(methodName)) {
            return ResultDisplayType.SYPHILIS;
        }

        return TestResultItem.ResultDisplayType.TEXT;
    }

    @Override
    @Transactional(readOnly = true)
    public String getResultType(Test test) {
        // Default to ALPHA (text) when no test results are configured.
        // This is safer than NUMERIC as it accepts any input without validation errors.
        String testResultType = TypeOfTestResultServiceImpl.ResultType.ALPHA.getCharacterValue();
        List<TestResult> testResults = getPossibleTestResults(test);

        if (testResults != null && !testResults.isEmpty()) {
            testResultType = testResults.get(0).getTestResultType();
        }

        return testResultType;
    }

    @Override
    /**
     * Primary (first-linked) sample type only. A test may associate several sample
     * types (OGC-1145); callers that have a specimen in context must use
     * {@link #getActiveTestByLoincCodeAndSampleType} or
     * {@link #getTypeOfSamples(Test)} — never assume this is THE sample type.
     */
    @Transactional(readOnly = true)
    public TypeOfSample getTypeOfSample(Test test) {
        if (test == null) {
            return null;
        }

        List<TypeOfSampleTest> typeOfSampleTests = SpringContext.getBean(TypeOfSampleTestService.class)
                .getTypeOfSampleTestsForTest(test.getId());

        if (typeOfSampleTests == null || typeOfSampleTests.isEmpty()) {
            return null;
        }

        String typeOfSampleId = typeOfSampleTests.get(0).getTypeOfSampleId();

        return SpringContext.getBean(TypeOfSampleService.class).getTypeOfSampleById(typeOfSampleId);
    }

    /** All sample types associated with the test (OGC-1145 m:n model). */
    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getTypeOfSamples(Test test) {
        if (test == null) {
            return new ArrayList<>();
        }
        // the cached testId→types map holds no entry (null) for zero-link tests
        List<TypeOfSample> types = SpringContext.getBean(TypeOfSampleService.class)
                .getTypeOfSampleForTest(test.getId());
        return types == null ? new ArrayList<>() : types;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Panel> getPanels(Test test) {
        List<Panel> panelList = new ArrayList<>();
        if (test != null) {
            List<PanelItem> panelItemList = panelItemService.getPanelItemByTestId(test.getId());
            for (PanelItem panelItem : panelItemList) {
                panelList.add(panelItem.getPanel());
            }
        }

        return panelList;
    }

    @Transactional(readOnly = true)
    public List<Panel> getAllPanels() {
        return panelService.getAllPanels();
    }

    @Transactional(readOnly = true)
    public TestSection getTestSection(Test test) {
        return test == null ? null : test.getTestSection();
    }

    @Override
    @Transactional(readOnly = true)
    public String getTestSectionName(Test test) {
        return testSectionService.getUserLocalizedTesSectionName(getTestSection(test));
    }

    public static Map<String, String> getMap(Entity entiy) {
        return entityToMap.get(entiy);
    }

    /**
     * Get the localized test name for the current request's locale.
     *
     * @param test the test
     * @return the localized test name
     */
    public static String getUserLocalizedTestName(Test test) {
        if (test == null) {
            return "";
        }
        return buildTestName(test);
    }

    /**
     * Get the localized test name for the current request's locale.
     *
     * @param testId the test ID
     * @return the localized test name
     */
    public static String getUserLocalizedTestName(String testId) {
        Optional<Test> testOpt = currentTestDAO().get(testId);
        if (testOpt.isEmpty()) {
            return "";
        }
        return buildTestName(testOpt.get());
    }

    /**
     * Get the localized reporting test name for the current request's locale.
     *
     * @param test the test
     * @return the localized reporting test name
     */
    public static String getUserLocalizedReportingTestName(Test test) {
        if (test == null) {
            return "";
        }
        return buildReportingTestName(test);
    }

    /**
     * The reporting name with the specimen it was run on, "Culture (Blood)". A test
     * associated with several specimens reports under one name, which cannot be
     * told apart on a patient report carrying more than one of them.
     */
    public static String getUserLocalizedReportingTestName(Test test, String sampleTypeName) {
        String reportingName = getUserLocalizedReportingTestName(test);
        if (GenericValidator.isBlankOrNull(reportingName) || GenericValidator.isBlankOrNull(sampleTypeName)) {
            return reportingName;
        }
        return reportingName + " (" + sampleTypeName + ")";
    }

    /**
     * Get the localized reporting test name for the current request's locale.
     *
     * @param testId the test ID
     * @return the localized reporting test name
     */
    public static String getUserLocalizedReportingTestName(String testId) {
        Optional<Test> testOpt = currentTestDAO().get(testId);
        if (testOpt.isEmpty()) {
            return "";
        }
        return buildReportingTestName(testOpt.get());
    }

    /**
     * Returns the test name augmented with the sample type IF
     * ConfigurationProperties.Property.TEST_NAME_AUGMENTED is true. If it is not
     * true just the test name will be returned. The test name will be correct for
     * the current locale (per-request).
     *
     * @param test The test for which we want the name
     * @return The test name or the augmented test name
     */
    public static String getLocalizedTestNameWithType(Test test) {
        if (test == null) {
            return "";
        }
        return buildAugmentedTestNameForLocale(test);
    }

    /**
     * Returns the test name augmented with the sample type IF
     * ConfigurationProperties.Property.TEST_NAME_AUGMENTED is true. If it is not
     * true just the test name will be returned. The test name will be correct for
     * the current locale (per-request).
     *
     * @param testId The test id of the test for which we want the name
     * @return The test name or the augmented test name
     */
    public static String getLocalizedTestNameWithType(String testId) {
        Optional<Test> testOpt = currentTestDAO().get(testId);
        if (testOpt.isEmpty()) {
            return "";
        }
        return buildAugmentedTestNameForLocale(testOpt.get());
    }

    /**
     * The test name augmented with the one specimen the caller is working on, for
     * screens where the specimen is known — a results or validation row is for a
     * single sample item, and the catalog summary ("(DBS +1)") cannot tell the user
     * which specimen they are entering a result against.
     *
     * @param sampleTypeName the specimen to name; falls back to the catalog summary
     *                       when blank
     */
    public static String getLocalizedTestNameWithType(Test test, String sampleTypeName) {
        if (test == null) {
            return "";
        }
        return buildAugmentedTestNameForLocale(test, sampleTypeName);
    }

    /**
     * The test name with every associated specimen named, e.g. "Actin Smooth Muscle
     * (Immunohistochemistry specimen, Serum, Plasma)". The list view abbreviates to
     * "(first +n)" to stay readable; a screen showing one test has room for the
     * whole configuration.
     */
    public static String getLocalizedTestNameWithAllTypes(Test test) {
        if (test == null) {
            return "";
        }
        Localization localization = test.getLocalizedTestName();
        String baseName;
        try {
            baseName = localization.getLocalizedValue();
        } catch (RuntimeException e) {
            LogEvent.logInfo("TestServiceImpl", "getLocalizedTestNameWithAllTypes", "augmented caught LAZY");
            baseName = test.getDescription() != null ? test.getDescription() : "";
        }
        if (!ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.TEST_NAME_AUGMENTED, "true")) {
            return baseName;
        }
        List<TypeOfSampleTest> typeOfSampleTests = SpringContext.getBean(TypeOfSampleTestService.class)
                .getTypeOfSampleTestsForTest(test.getId());
        if (typeOfSampleTests == null || typeOfSampleTests.isEmpty()) {
            return baseName;
        }
        List<String> names = new ArrayList<>();
        for (TypeOfSampleTest typeOfSampleTest : typeOfSampleTests) {
            TypeOfSample typeOfSample = SpringContext.getBean(TypeOfSampleService.class)
                    .get(typeOfSampleTest.getTypeOfSampleId());
            if (typeOfSample == null || typeOfSample.getId().equals(VARIABLE_TYPE_OF_SAMPLE_ID)) {
                continue;
            }
            String name = typeOfSample.getLocalizedName();
            if (!GenericValidator.isBlankOrNull(name) && !names.contains(name)) {
                names.add(name);
            }
        }
        return names.isEmpty() ? baseName : baseName + "(" + String.join(", ", names) + ")";
    }

    /**
     * Build augmented test name using current request's locale. This is a static
     * helper that doesn't use instance state.
     */
    private static String buildAugmentedTestNameForLocale(Test test) {
        return buildAugmentedTestNameForLocale(test, null);
    }

    private static String buildAugmentedTestNameForLocale(Test test, String explicitSampleName) {
        Localization localization = test.getLocalizedTestName();

        String sampleName = "";

        if (ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.TEST_NAME_AUGMENTED, "true")) {
            if (!GenericValidator.isBlankOrNull(explicitSampleName)) {
                sampleName = "(" + explicitSampleName + ")";
            } else {
                List<TypeOfSampleTest> typeOfSampleTests = SpringContext.getBean(TypeOfSampleTestService.class)
                        .getTypeOfSampleTestsForTest(test.getId());
                if (typeOfSampleTests != null && !typeOfSampleTests.isEmpty()) {
                    TypeOfSampleTest typeOfSampleTest = typeOfSampleTests.get(0);
                    TypeOfSample typeOfSample = SpringContext.getBean(TypeOfSampleService.class)
                            .get(typeOfSampleTest.getTypeOfSampleId());
                    if (typeOfSample != null && !typeOfSample.getId().equals(VARIABLE_TYPE_OF_SAMPLE_ID)) {
                        // OGC-1145: a test may associate several sample types; with no
                        // specimen in hand the display name summarizes rather than
                        // implying one
                        sampleName = typeOfSampleTests.size() > 1
                                ? "(" + typeOfSample.getLocalizedName() + " +" + (typeOfSampleTests.size() - 1) + ")"
                                : "(" + typeOfSample.getLocalizedName() + ")";
                    }
                }
            }
        }

        try {
            // This reads from LocaleContextHolder.getLocale() - the current request's
            // locale
            return localization.getLocalizedValue() + sampleName;
        } catch (RuntimeException e) {
            LogEvent.logInfo("TestServiceImpl", "buildAugmentedTestNameForLocale", "augmented caught LAZY");
            return test.getDescription() != null ? test.getDescription() : "";
        }
    }

    private static Map<String, String> createTestIdToNameMap() {
        Map<String, String> testIdToNameMap = new HashMap<>();

        List<Test> tests = currentTestDAO().getAllTests(false);

        for (Test test : tests) {
            testIdToNameMap.put(test.getId(), buildTestName(test).replace("\n", " "));
        }

        return testIdToNameMap;
    }

    private static String buildTestName(Test test) {
        Localization localization = test.getLocalizedTestName();

        try {
            return localization.getLocalizedValue();
            // if
            // (LANGUAGE_LOCALE.equals(ConfigurationProperties.LOCALE.FRENCH.getRepresentation()))
            // {
            // return localization.getFrench();
            // } else {
            // return localization.getEnglish();
            // }
        } catch (RuntimeException e) {
            LogEvent.logInfo("TestServiceImpl", "buildTestName", "buildTestName caught LAZY");
            return "ts:btn:284:name";
        }
    }

    @Transactional
    private Map<String, String> createTestIdToAugmentedNameMap() {
        Map<String, String> testIdToNameMap = new HashMap<>();

        List<Test> tests = currentTestDAO().getAllTests(false);

        for (Test test : tests) {
            testIdToNameMap.put(test.getId(), buildAugmentedTestName(test).replace("\n", " "));
        }

        return testIdToNameMap;
    }

    @Transactional
    private static Map<String, String> createTestIdToReportingNameMap() {
        Map<String, String> testIdToNameMap = new HashMap<>();

        List<Test> tests = currentTestDAO().getAllActiveTests(false);

        for (Test test : tests) {
            testIdToNameMap.put(test.getId(), buildReportingTestName(test));
        }

        return testIdToNameMap;
    }

    private static String buildReportingTestName(Test test) {
        Localization localization = test.getLocalizedReportingName();

        try {
            return localization.getLocalizedValue();
            // if
            // (LANGUAGE_LOCALE.equals(ConfigurationProperties.LOCALE.FRENCH.getRepresentation()))
            // {
            // return localization.getFrench();
            // } else {
            // return localization.getEnglish();
            // }
        } catch (RuntimeException e) {
            LogEvent.logInfo("TestServiceImpl", "buildReportingTestName", "reporting caught LAZY");
            return "ts:brtn:322:name";
        }
    }

    private String buildAugmentedTestName(Test test) {
        Localization localization = test.getLocalizedTestName();

        String sampleName = "";

        if (ConfigurationProperties.getInstance()
                .isPropertyValueEqual(ConfigurationProperties.Property.TEST_NAME_AUGMENTED, "true")) {
            TypeOfSample typeOfSample = getTypeOfSample(test);
            if (typeOfSample != null && !typeOfSample.getId().equals(VARIABLE_TYPE_OF_SAMPLE_ID)) {
                sampleName = "(" + typeOfSample.getLocalizedName() + ")";
            }
        }

        try {
            return localization.getLocalizedValue() + sampleName;
            // if
            // (LANGUAGE_LOCALE.equals(ConfigurationProperties.LOCALE.FRENCH.getRepresentation()))
            // {
            // return localization.getFrench() + sampleName;
            // } else {
            // return localization.getEnglish() + sampleName;
            // // return "ts:batn:342:name:" + test.getDescription();
            // }
        } catch (RuntimeException e) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "buildAugmentedTestName", "augmented caught LAZY");
            return "ts:batn:345:name:" + test.getDescription();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void getData(Test test) {
        getBaseObjectDAO().getData(test);
    }

    @Override
    @Transactional(readOnly = true)
    public Test getActiveTestById(Integer id) {
        return getBaseObjectDAO().getActiveTestById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestByLocalizedName(String testName, Locale locale) {
        return getBaseObjectDAO().getTestByLocalizedName(testName, locale);
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getTotalTestCount() {
        return getBaseObjectDAO().getTotalTestCount();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllActiveTests(boolean onlyTestsFullySetup) {
        List<Test> tests = getBaseObjectDAO().getAllActiveTests(onlyTestsFullySetup);
        return filterOnlyFullSetup(onlyTestsFullySetup, tests);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByTestSectionAndMethod(String filter, String filter2) {
        return getBaseObjectDAO().getTestsByTestSectionAndMethod(filter, filter2);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByTestSectionId(String id) {
        return getBaseObjectDAO().getTestsByTestSectionId(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getTotalSearchedTestCount(String searchString) {
        return getBaseObjectDAO().getTotalSearchedTestCount(searchString);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByTestSection(String filter) {
        return getBaseObjectDAO().getTestsByTestSection(filter);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getPageOfSearchedTests(int startingRecNo, String searchString) {
        return getBaseObjectDAO().getPageOfSearchedTests(startingRecNo, searchString);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Method> getMethodsByTestSection(String filter) {
        return getBaseObjectDAO().getMethodsByTestSection(filter);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getActiveTestsByLoinc(String loincCode) {
        return getBaseObjectDAO().getActiveTestsByLoinc(loincCode);
    }

    @Override
    public List<Test> getActiveTestsByLoinc(String[] loincCodes) {
        return getBaseObjectDAO().getActiveTestsByLoinc(loincCodes);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getActiveTestsByAnyLoinc(String loincCode) {
        Map<String, Test> tests = new LinkedHashMap<>();
        getBaseObjectDAO().getActiveTestsByLoinc(loincCode).forEach(test -> tests.put(test.getId(), test));
        for (TestTerminologyMapping mapping : getSampleTypeLoincMappings(loincCode)) {
            Test test = get(mapping.getTestId());
            if (test != null && "Y".equals(test.getIsActive())) {
                tests.putIfAbsent(test.getId(), test);
            }
        }
        return new ArrayList<>(tests.values());
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getTypeOfSamplesForLoinc(Test test, String loincCode) {
        if (loincCode.equals(test.getLoinc())) {
            return getTypeOfSamples(test);
        }
        Set<String> sampleTypeIds = getSampleTypeLoincMappings(loincCode).stream()
                .filter(mapping -> mapping.getTestId().equals(test.getId()))
                .map(TestTerminologyMapping::getSampleTypeId).collect(Collectors.toSet());
        return getTypeOfSamples(test).stream().filter(type -> sampleTypeIds.contains(type.getId()))
                .collect(Collectors.toList());
    }

    private List<TestTerminologyMapping> getSampleTypeLoincMappings(String loincCode) {
        // resolved lazily: the mapping service already injects TestService
        return SpringContext.getBean(TestTerminologyMappingService.class).getAllMatching("code", loincCode).stream()
                .filter(mapping -> "Y".equals(mapping.getIsActive()) && "LOINC".equals(mapping.getSource())
                        && mapping.getSampleTypeId() != null)
                .collect(Collectors.toList());
    }

    @Override
    public Optional<Test> getActiveTestByLoincCodeAndSampleType(String loincCode, String sampleTypeId) {
        // OGC-1145 (FR-14): a specimen-scoped terminology mapping (e.g. CSF
        // 2342-4) routes directly to its (test, specimen); shared mappings and
        // the legacy test.loinc column resolve via the junction filter below.
        // Resolved lazily via SpringContext: the mapping service already
        // injects TestService, so field injection here would be circular.
        for (org.openelisglobal.testterminology.valueholder.TestTerminologyMapping mapping : SpringContext
                .getBean(org.openelisglobal.testterminology.service.TestTerminologyMappingService.class)
                .getActiveMappingsForCode("LOINC", loincCode, sampleTypeId)) {
            if (mapping.getSampleTypeId() != null && mapping.getSampleTypeId().equals(sampleTypeId)) {
                Test mappedTest = get(mapping.getTestId());
                if (mappedTest != null && "Y".equals(mappedTest.getIsActive())) {
                    return Optional.of(mappedTest);
                }
            }
        }
        List<Test> tests = getBaseObjectDAO().getActiveTestsByLoinc(loincCode);
        for (Test test : tests) {
            for (TypeOfSampleTest typeOfSampleTest : SpringContext.getBean(TypeOfSampleTestService.class)
                    .getTypeOfSampleTestsForTest(test.getId())) {
                if (typeOfSampleTest.getTypeOfSampleId().equals(sampleTypeId)) {
                    return Optional.of(test);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllActiveOrderableTests() {
        return getBaseObjectDAO().getAllActiveOrderableTests();
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestByDescription(String description) {
        return getBaseObjectDAO().getTestByDescription(description);
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestByNormalizedDescription(String description) {
        return getBaseObjectDAO().getTestByNormalizedDescription(description);
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestByLocalCode(String localCode) {
        return getBaseObjectDAO().getTestByLocalCode(localCode);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByLocalCode(String localCode) {
        return getBaseObjectDAO().getTestsByLocalCode(localCode);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByNormalizedDescriptionPrefix(String plainName) {
        return getBaseObjectDAO().getTestsByNormalizedDescriptionPrefix(plainName);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByLoincCode(String loincCode) {
        return getBaseObjectDAO().getTestsByLoincCode(loincCode);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllOrderBy(String columnName) {
        return getBaseObjectDAO().getAllOrderBy(columnName);
    }

    @Override
    public boolean isTestFullySetup(Test test) {
        try {
            List<TestAnalyte> testAnalytesByTest = testAnalyteService.getAllTestAnalytesPerTest(test);
            boolean result = true;
            if (testAnalytesByTest == null || testAnalytesByTest.size() == 0) {
                result = false;
            } else {
                // bugzilla 2291 make sure none of the components has a null
                // result group
                boolean atLeastOneResultGroupFound = false;
                for (int j = 0; j < testAnalytesByTest.size(); j++) {
                    TestAnalyte testAnalyte = testAnalytesByTest.get(j);
                    if (testAnalyte.getResultGroup() == null) {
                        atLeastOneResultGroupFound = true;
                        break;
                    }
                }
                if (atLeastOneResultGroupFound) {
                    result = false;
                }
            }
            return result;
        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in isTestFullySetup()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestById(Test test) {
        return getBaseObjectDAO().getTestById(test);
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestById(String testId) {
        return getBaseObjectDAO().getTestById(testId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByIds(Collection<String> testIds) {
        if (testIds == null || testIds.isEmpty()) {
            return List.of();
        }
        return getBaseObjectDAO().get(new ArrayList<>(testIds));
    }

    @Override
    @Transactional(readOnly = true)
    public String getLabelOrDefault(String testId, Function<Test, String> label, String fallback) {
        if (testId == null) {
            return fallback;
        }
        try {
            Test test = getBaseObjectDAO().getTestById(testId);
            String resolved = test == null ? null : label.apply(test);
            return resolved == null || resolved.isBlank() ? fallback : resolved;
        } catch (RuntimeException e) {
            LogEvent.logWarn(this.getClass().getName(), "getLabelOrDefault",
                    "Could not resolve test name for " + testId + ": " + e.getMessage());
            return fallback;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTestsByMethod(String filter) {
        return getBaseObjectDAO().getTestsByMethod(filter);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getPageOfTests(int startingRecNo) {
        return getBaseObjectDAO().getPageOfTests(startingRecNo);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getTests(String filter, boolean onlyTestsFullySetup) {
        List<Test> tests = getBaseObjectDAO().getTests(filter, onlyTestsFullySetup);
        return filterOnlyFullSetup(onlyTestsFullySetup, tests);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllTests(boolean onlyTestsFullySetup) {
        List<Test> tests = getBaseObjectDAO().getAllTests(onlyTestsFullySetup);
        return filterOnlyFullSetup(onlyTestsFullySetup, tests);
    }

    @Override
    @Transactional(readOnly = true)
    public Test getTestByGUID(String guid) {
        return getBaseObjectDAO().getTestByGUID(guid);
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getNextAvailableSortOrderByTestSection(Test test) {
        return getBaseObjectDAO().getNextAvailableSortOrderByTestSection(test);
    }

    @Override
    public void delete(Test test) {
        Test oldTest = get(test.getId());
        oldTest.setIsActive(IActionConstants.NO);
        oldTest.setSysUserId(test.getSysUserId());
        updateDelete(oldTest);
    }

    @Override
    public String insert(Test test) {
        if (test.getIsActive().equals(IActionConstants.YES) && getBaseObjectDAO().duplicateTestExists(test)) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + test.getDescription());
        }

        return super.insert(test);
    }

    private List<Test> filterOnlyFullSetup(boolean onlyTestsFullySetup, List<Test> list) {
        if (onlyTestsFullySetup && list != null && list.size() > 0) {
            Iterator<Test> testIterator = list.iterator();
            list = new Vector<>();
            while (testIterator.hasNext()) {
                Test test = testIterator.next();
                if (isTestFullySetup(test)) {
                    list.add(test);
                }
            }
        }
        return list;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllTestsByDictionaryResult() {
        return getBaseObjectDAO().getAllTestsByDictionaryResult();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getPageOfTestsBySysUserId(int startingRecNo, int sysUserId) {
        // TODO Auto-generated method stub
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getAllSearchedTotalTestCount(HttpServletRequest request, String searchString) {
        // TODO Auto-generated method stub
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllTestsBySysUserId(int sysUserId, boolean onlyTestsFullySetup) {
        // TODO Auto-generated method stub
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getTotalSearchedTestCountBySysUserId(int sysUserId, String searchString) {
        // TODO Auto-generated method stub
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getPageOfSearchedTestsBySysUserId(int startingRecNo, int sysUserId, String searchString) {
        // TODO Auto-generated method stub
        return null;
    }

    @Override
    public List<Test> getActiveTestsByName(String testName) throws LIMSRuntimeException {
        return getBaseObjectDAO().getActiveTestsByName(testName);
    }

    @Override
    public Test getActiveTestByLocalizedName(String testName, Locale locale) throws LIMSRuntimeException {
        return getBaseObjectDAO().getActiveTestByLocalizedName(testName, locale);
    }

    @Override
    public List<Test> getTestsByName(String testName) throws LIMSRuntimeException {
        return getBaseObjectDAO().getTestsByName(testName);
    }

    @Override
    public Test getTestByLocalizedName(String testName) {
        return getBaseObjectDAO().getTestByLocalizedName(testName, localizationService.getCurrentLocale());
    }

    @Override
    public Test getTestByName(String testName) {
        return getTestByLocalizedName(testName);
    }

    @Override
    public List<Test> getActiveTestByName(String testName) {
        return getBaseObjectDAO().getActiveTestsByName(testName);
    }

    @Override
    public List<Test> getActiveTestsByPanel(String panelName) {
        return getBaseObjectDAO().getActiveTestsByPanelName(panelName);
    }

    @Override
    @Transactional
    public void deactivateAllTests() {
        for (Test test : getBaseObjectDAO().getAll()) {
            test.setIsActive("N");
        }
    }

    @Override
    @Transactional
    public void activateTests(List<String> testNames) {
        for (Test test : getBaseObjectDAO().getAll()) {
            if (testNames.contains(test.getLocalizedTestName().getEnglish())
                    || testNames.contains(test.getLocalizedTestName().getFrench())) {
                test.setIsActive("Y");
            }
        }
    }

    @Override
    @Transactional
    public void activateTestsAndDeactivateOthers(List<String> testNames) {
        deactivateAllTests();
        activateTests(testNames);
    }

    @Override
    public List<Test> getTestsByTestSectionIds(List<String> ids) {
        return getBaseObjectDAO().getTestsByTestSectionIds(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllTestsByTestSectionIds(List<String> ids) {
        return getBaseObjectDAO().getAllTestsByTestSectionIds(ids);
    }

    @Override
    public List<Test> getTbTestByMethod(String method) {
        return getBaseObjectDAO().getTbTestByMethod(method);
    }

    @Override
    public List<Test> getTbTest() {
        return getBaseObjectDAO().getTbTest();
    }

    @Override
    public List<Panel> getTbPanelsByMethod(String method) {
        return getBaseObjectDAO().getTbPanelsByMethod(method);
    }

    @Override
    public List<Test> getTriggeringAntimicrobialResistanceTests() {
        return getAllMatching("antimicrobialResistance", Boolean.TRUE).stream()
                .filter(e -> TestReflexUtil.isTriggeringReflexTestId(e.getId())).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TestQcThreshold> getQcThreshold(String testId) {
        return SpringContext.getBean(org.openelisglobal.qc.dao.TestQcThresholdDAO.class)
                .findByTestId(Integer.valueOf(testId));
    }

    @Override
    @Transactional
    public void saveQcThreshold(String testId, BigDecimal blankThreshold, BigDecimal rpdThreshold,
            BigDecimal recoveryWindowPct, String sysUserId) {
        TestQcThresholdDAO dao = SpringContext.getBean(TestQcThresholdDAO.class);
        Optional<TestQcThreshold> existing = dao.findByTestId(Integer.valueOf(testId));
        if (blankThreshold == null && rpdThreshold == null && recoveryWindowPct == null) {
            existing.ifPresent(dao::delete);
            return;
        }
        TestQcThreshold threshold = existing.orElseGet(() -> {
            TestQcThreshold created = new TestQcThreshold();
            created.setId(UUID.randomUUID().toString());
            created.setTestId(Integer.valueOf(testId));
            return created;
        });
        threshold.setBlankThreshold(blankThreshold);
        threshold.setRpdThreshold(rpdThreshold);
        threshold.setRecoveryWindowPct(recoveryWindowPct);
        threshold.setSystemUserId(Integer.valueOf(sysUserId));
        threshold.setSysUserId(sysUserId);
        if (existing.isPresent()) {
            dao.update(threshold);
        } else {
            dao.insert(threshold);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> getNameLocalizationIds(String testId) {
        Map<String, String> ids = new HashMap<>();
        Test test = get(testId);
        if (test == null) {
            return ids;
        }
        Localization name = test.getLocalizedTestName();
        if (name != null) {
            ids.put("name", name.getId());
        }
        Localization reportingName = test.getLocalizedReportingName();
        if (reportingName != null) {
            ids.put("reportingName", reportingName.getId());
        }
        return ids;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isNameLocalization(String localizationId) {
        return getBaseObjectDAO().isNameLocalization(localizationId);
    }
}
