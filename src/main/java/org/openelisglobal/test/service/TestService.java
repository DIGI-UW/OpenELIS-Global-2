package org.openelisglobal.test.service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.qc.valueholder.TestQcThreshold;
import org.openelisglobal.test.beanItems.TestResultItem.ResultDisplayType;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;

public interface TestService extends BaseObjectService<Test, String> {

    void getData(Test test);

    Test getActiveTestById(Integer id);

    Integer getTotalTestCount();

    List<Test> getAllActiveTests(boolean onlyTestsFullySetup);

    List<Test> getTestsByTestSectionAndMethod(String filter, String filter2);

    List<Test> getTestsByTestSectionId(String id);

    List<Test> getTestsByTestSectionIds(List<String> ids);

    /** OGC-189: unfiltered by active status, for viewer paths. See TestDAO. */
    List<Test> getAllTestsByTestSectionIds(List<String> ids);

    List<Test> getPageOfTestsBySysUserId(int startingRecNo, int sysUserId);

    Integer getTotalSearchedTestCount(String searchString);

    Integer getAllSearchedTotalTestCount(HttpServletRequest request, String searchString);

    List<Test> getTestsByTestSection(String filter);

    List<Test> getPageOfSearchedTests(int startingRecNo, String searchString);

    List<Test> getAllTestsBySysUserId(int sysUserId, boolean onlyTestsFullySetup);

    List<Method> getMethodsByTestSection(String filter);

    List<Test> getActiveTestsByLoinc(String loincCode);

    /**
     * Active tests an order can name with this LOINC: by the test's own code or by
     * a code set for one of its sample types. Each test appears once.
     */
    List<Test> getActiveTestsByAnyLoinc(String loincCode);

    /**
     * The sample types this LOINC stands for on the test: all of them for the
     * test's own code, otherwise only those the code was set for.
     */
    List<TypeOfSample> getTypeOfSamplesForLoinc(Test test, String loincCode);

    List<Test> getAllActiveOrderableTests();

    Test getTestByDescription(String description);

    Test getTestByNormalizedDescription(String description);

    Test getTestByLocalCode(String localCode);

    List<Test> getTestsByLocalCode(String localCode);

    List<Test> getTestsByNormalizedDescriptionPrefix(String plainName);

    List<Test> getTestsByLoincCode(String loincCode);

    List<Test> getActiveTestsByLoinc(String[] loincCodes);

    List<Test> getAllOrderBy(String columnName);

    boolean isTestFullySetup(Test test);

    Test getTestById(Test test);

    Test getTestById(String testId);

    List<Test> getTestsByMethod(String filter);

    List<Test> getPageOfTests(int startingRecNo);

    List<Test> getTests(String filter, boolean onlyTestsFullySetup);

    List<Test> getAllTests(boolean onlyTestsFullySetup);

    Test getTestByGUID(String guid);

    Integer getTotalSearchedTestCountBySysUserId(int sysUserId, String searchString);

    Integer getNextAvailableSortOrderByTestSection(Test test);

    List<Test> getPageOfSearchedTestsBySysUserId(int startingRecNo, int sysUserId, String searchString);

    void localeChanged(String locale);

    void refreshTestNames();

    String getTestMethodName(Test test);

    List<TestResult> getPossibleTestResults(Test test);

    String getUOM(Test test, boolean isCD4Conclusion);

    boolean isReportable(Test test);

    String getSortOrder(Test test);

    /**
     * Primary (first-linked) sample type only — a test may associate several
     * (OGC-1145); use {@link #getTypeOfSamples(Test)} or the specimen-aware lookups
     * when a specimen is in context.
     */
    TypeOfSample getTypeOfSample(Test test);

    /** All sample types associated with the test (OGC-1145 m:n model). */
    List<TypeOfSample> getTypeOfSamples(Test test);

    List<Panel> getPanels(Test test);

    String getTestSectionName(Test test);

    ResultDisplayType getDisplayTypeForTestMethod(Test test);

    String getResultType(Test test);

    List<Test> getAllTestsByDictionaryResult();

    Test getTestByLocalizedName(String testName, Locale locale);

    List<Test> getActiveTestsByName(String testName) throws LIMSRuntimeException;

    List<Test> getActiveTestsByPanel(String panelName);

    Test getActiveTestByLocalizedName(String testName, Locale locale) throws LIMSRuntimeException;

    List<Test> getTestsByName(String testName) throws LIMSRuntimeException;

    Test getTestByLocalizedName(String testName);

    Test getTestByName(String testName);

    List<Test> getActiveTestByName(String testName);

    List<Test> getTbTestByMethod(String method);

    List<Test> getTbTest();

    List<Panel> getTbPanelsByMethod(String method);

    Optional<Test> getActiveTestByLoincCodeAndSampleType(String loincCode, String sampleTypeId);

    void deactivateAllTests();

    void activateTests(List<String> testNames);

    void activateTestsAndDeactivateOthers(List<String> asList);

    List<Test> getTriggeringAntimicrobialResistanceTests();

    Optional<TestQcThreshold> getQcThreshold(String testId);

    /**
     * Stores the test's environmental QC thresholds, removing its threshold row
     * when all three are null so the test no longer counts as QC-configured.
     */
    void saveQcThreshold(String testId, java.math.BigDecimal blankThreshold, java.math.BigDecimal rpdThreshold,
            java.math.BigDecimal recoveryWindowPct, String sysUserId);

    /**
     * The tests carrying these ids, in one query. For views that decorate many rows
     * with a test name and would otherwise look one up per row.
     */
    List<Test> getTestsByIds(Collection<String> testIds);

    /**
     * The chosen label of a test, or {@code fallback} when the id is null, no test
     * carries it, the label is blank, or the lookup fails. For the many listings
     * that decorate a row with a test name: a name is context there, never a reason
     * to fail the listing.
     *
     * <p>
     * The caller picks the field because the listings genuinely differ. A localized
     * name reads best on screen but falls back to a placeholder when a test has no
     * localization row, so a listing that must never show one asks for the plain
     * name or the description instead.
     */
    String getLabelOrDefault(String testId, Function<Test, String> label, String fallback);

    /**
     * Resolves the {@code localization} ids backing a test's localizable name
     * fields, so the editor can read/write per-locale values through the existing
     * {@code /rest/localizations/{id}} endpoints (no per-test translation store).
     * Keys are field names ("name", "reportingName"); a field is omitted when the
     * test has no localization link for it.
     */
    Map<String, String> getNameLocalizationIds(String testId);

    /**
     * True when the localization is some test's name or reporting name, so a change
     * to its translations must refresh the cached test-name lists.
     */
    boolean isNameLocalization(String localizationId);
}
