package org.openelisglobal.testmethod.service;

import java.sql.Date;
import java.util.List;
import org.openelisglobal.analyzer.service.AnalyzerMethodCoverageService.MethodAnalyzer;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.testmethod.valueholder.TestMethod;

public interface TestMethodService extends BaseObjectService<TestMethod, String> {

    // ── DTOs ─────────────────────────────────────────────────────────────────

    class TestMethodDto {
        public String id;
        public String methodId;
        public String methodName;
        public String methodCode;
        public boolean isDefault;
        public String effectiveDate;
        public String source;
        /** The analyzers that cover the test with an analyzer model's method. */
        public List<MethodAnalyzer> analyzers = List.of();
    }

    class InlineCreateData {
        public String nameEnglish;
        public String nameFrench;
        public String code;
        public boolean isDefault;
        public Date effectiveDate;
        public String sysUserId;
    }

    // ── Queries ───────────────────────────────────────────────────────────────

    TestMethod get(String id);

    /**
     * Nullable lookup of a test-method link by id — returns null instead of
     * throwing ObjectNotFoundException when the link does not exist, so callers can
     * return 404 rather than surfacing a 500.
     */
    TestMethod findLinkById(String id);

    List<TestMethod> getActiveTestMethodsByTestId(String testId);

    boolean testMethodLinkExists(String testId, String methodId);

    /**
     * Links an existing method to a test. If isDefault is true, clears any existing
     * default for the test first to enforce the single-default invariant. A PLUGIN
     * method becomes an ANALYZER_AUTO link; throws TestMethodLinkRefusedException
     * when no analyzer of its model covers the test.
     */
    TestMethod linkMethod(TestMethod testMethod);

    /**
     * Updates default flag and/or effective date. Enforces single-default invariant
     * if isDefault is being set to true.
     */
    TestMethod updateLink(TestMethod testMethod);

    /**
     * Takes a method off a test, with its reporting range there. The manual
     * method's range stays, since every test still allows that method. Throws
     * TestMethodLinkRefusedException for an ANALYZER_AUTO link while an analyzer in
     * use covers the test.
     */
    void removeLink(String testMethodId, String sysUserId);

    /** The active ANALYZER_AUTO links that name the analyzer, by test. */
    List<TestMethod> getAnalyzerLinks(String analyzerId);

    /**
     * Links the method of the analyzer's model to a test, never as the default. A
     * PLUGIN method that had no links is turned on; a lab's own method that is off
     * stays off.
     */
    void addAnalyzerLink(String testId, String methodId, String analyzerId, String sysUserId);

    /** Names another analyzer that covers the link's test. */
    void moveAnalyzerLink(String testMethodId, String analyzerId, String sysUserId);

    /** {@link #removeLink} for a link that its analyzer no longer covers. */
    void removeAnalyzerLink(String testMethodId, String sysUserId);

    /** Copies the links the target lacks, except those to PLUGIN methods. */
    void copyMethodsFromTest(String sourceTestId, String targetTestId, String sysUserId);

    String getDefaultMethodId(String testId);

    /**
     * The active methods linked to a test plus the manual method, which every test
     * allows (#3481), A to Z; or null when a user has linked no active method.
     * Links that analyzers made do not limit a test to their methods.
     */
    List<IdValuePair> getMethodDisplayListForTest(String testId);

    /**
     * OGC-1614: what a result's Method list offers for a test:
     * {@link #getMethodDisplayListForTest}, or, when that is null, every active
     * method, A to Z, except the PLUGIN methods not linked to the test.
     */
    List<IdValuePair> getMethodChoicesForTest(String testId);

    List<TestMethodDto> getLinkedMethodDtos(String testId);

    TestMethodDto linkMethodDto(TestMethod testMethod);

    TestMethodDto createAndLinkMethod(String testId, InlineCreateData data);

    TestMethodDto updateLinkDto(TestMethod testMethod);
}
