package org.openelisglobal.testmethod.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.analyzer.service.AnalyzerMethodCoverageService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.method.service.MethodCatalogService;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.testmethod.dao.TestMethodDAO;
import org.openelisglobal.testmethod.service.TestMethodLinkRefusedException.Reason;
import org.openelisglobal.testmethod.service.TestMethodService.InlineCreateData;
import org.openelisglobal.testmethod.service.TestMethodService.TestMethodDto;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TestMethodServiceImpl extends AuditableBaseObjectServiceImpl<TestMethod, String>
        implements TestMethodService {

    @Autowired
    protected TestMethodDAO baseObjectDAO;

    @Autowired
    private MethodService methodService;

    @Autowired
    private MethodCatalogService methodCatalogService;

    @Autowired
    private TestMethodRangeService testMethodRangeService;

    @Autowired
    private AnalyzerMethodCoverageService coverageService;

    TestMethodServiceImpl() {
        super(TestMethod.class);
        this.auditTrailLog = true;
    }

    @Override
    protected TestMethodDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public TestMethod findLinkById(String id) {
        return baseObjectDAO.get(id).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestMethod> getActiveTestMethodsByTestId(String testId) {
        return baseObjectDAO.getActiveTestMethodsByTestId(testId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean testMethodLinkExists(String testId, String methodId) {
        return baseObjectDAO.testMethodLinkExists(testId, methodId);
    }

    @Override
    @Transactional
    public TestMethod linkMethod(TestMethod testMethod) {
        fillSysUserIdIfMissing(testMethod);
        Method method = methodService.findById(testMethod.getMethodId());
        if (isPlugin(method)) {
            testMethod.setSource(TestMethod.SOURCE_ANALYZER_AUTO);
            testMethod.setAnalyzerId(coverageService.findAnalyzerFor(testMethod.getTestId(), method.getPluginId(), null)
                    .orElseThrow(() -> new TestMethodLinkRefusedException(Reason.ANALYZER_NOT_MAPPED,
                            "No analyzer of this method's model is mapped to the test")));
        }
        if (testMethod.getIsDefaultMethod()) {
            auditClearedDefaults(testMethod);
            baseObjectDAO.clearDefaultsForTest(testMethod.getTestId(), testMethod.getSysUserId());
        }
        insert(testMethod);
        activateMethod(testMethod.getMethodId(), testMethod.getSysUserId());
        return testMethod;
    }

    private static boolean isPlugin(Method method) {
        return method != null && Method.SOURCE_PLUGIN.equals(method.getSource());
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestMethod> getAnalyzerLinks(String analyzerId) {
        return baseObjectDAO.getActiveLinksOfAnalyzer(analyzerId);
    }

    @Override
    @Transactional
    public void addAnalyzerLink(String testId, String methodId, String analyzerId, String sysUserId) {
        TestMethod link = new TestMethod();
        link.setTestId(testId);
        link.setMethodId(methodId);
        link.setSource(TestMethod.SOURCE_ANALYZER_AUTO);
        link.setAnalyzerId(analyzerId);
        link.setEffectiveDate(DateUtil.getNowAsSqlDate());
        link.setSysUserId(sysUserId);
        insert(link);
        if (isPlugin(methodService.get(methodId))) {
            methodService.setPluginMethodActive(methodId, true, sysUserId);
        }
    }

    @Override
    @Transactional
    public void moveAnalyzerLink(String testMethodId, String analyzerId, String sysUserId) {
        TestMethod stored = get(testMethodId);
        TestMethod changed = copyOf(stored);
        changed.setAnalyzerId(analyzerId);
        saveHistoryAgainst(changed, stored, sysUserId);
        baseObjectDAO.updateAnalyzer(testMethodId, analyzerId);
    }

    /**
     * A method added on Manage Methods starts inactive and becomes active once a
     * test uses it, which is when it is linked to one.
     */
    private void activateMethod(String methodId, String sysUserId) {
        Method method = methodService.get(methodId);
        if (!IActionConstants.YES.equals(method.getIsActive())) {
            method.setIsActive(IActionConstants.YES);
            method.setSysUserId(sysUserId);
            methodService.update(method);
        }
    }

    @Override
    @Transactional
    public TestMethod updateLink(TestMethod testMethod) {
        fillSysUserIdIfMissing(testMethod);
        baseObjectDAO.get(testMethod.getId()).ifPresent(stored -> {
            TestMethod changed = copyOf(stored);
            changed.setIsDefaultMethod(testMethod.getIsDefaultMethod());
            changed.setEffectiveDate(testMethod.getEffectiveDate());
            saveHistoryAgainst(changed, stored, testMethod.getSysUserId());
            testMethod.setSource(stored.getSource());
            testMethod.setAnalyzerId(stored.getAnalyzerId());
        });
        if (testMethod.getIsDefaultMethod()) {
            auditClearedDefaults(testMethod);
            baseObjectDAO.clearDefaultsForTest(testMethod.getTestId(), testMethod.getSysUserId());
        }
        baseObjectDAO.updateIsDefaultAndEffectiveDate(testMethod.getId(), testMethod.getIsDefaultMethod(),
                testMethod.getEffectiveDate());
        return testMethod;
    }

    @Override
    @Transactional
    public void removeLink(String testMethodId, String sysUserId) {
        TestMethod stored = baseObjectDAO.get(testMethodId).orElse(null);
        if (stored == null) {
            return;
        }
        if (TestMethod.SOURCE_ANALYZER_AUTO.equals(stored.getSource()) && coverageService
                .needsMethod(stored.getTestId(), methodService.get(stored.getMethodId()).getPluginId())) {
            throw new TestMethodLinkRefusedException(Reason.ANALYZER_MAPPING_REQUIRED,
                    "An analyzer in use covers this test with this method");
        }
        deactivate(stored, sysUserId);
    }

    @Override
    @Transactional
    public void removeAnalyzerLink(String testMethodId, String sysUserId) {
        deactivate(get(testMethodId), sysUserId);
    }

    private void deactivate(TestMethod stored, String sysUserId) {
        TestMethod changed = copyOf(stored);
        changed.setIsActive(IActionConstants.NO);
        saveHistoryAgainst(changed, stored, sysUserId);
        baseObjectDAO.deactivateLink(stored.getId());
        Method manual = methodService.getManualMethod();
        if (manual == null || !manual.getId().equals(stored.getMethodId())) {
            testMethodRangeService.clear(stored.getTestId(), stored.getMethodId(), sysUserId);
        }
        // Results point at a PLUGIN method, so it is kept without links, but off.
        if (isPlugin(methodService.findById(stored.getMethodId()))
                && !baseObjectDAO.hasActiveLinks(stored.getMethodId())) {
            methodService.setPluginMethodActive(stored.getMethodId(), false, sysUserId);
        }
    }

    /**
     * The DAO changes links with bulk updates, which skip the audit trail, so each
     * change is recorded here against a copy of the stored link.
     */
    private static TestMethod copyOf(TestMethod stored) {
        TestMethod copy = new TestMethod();
        copy.setId(stored.getId());
        copy.setTestId(stored.getTestId());
        copy.setMethodId(stored.getMethodId());
        copy.setIsDefaultMethod(stored.getIsDefaultMethod());
        copy.setEffectiveDate(stored.getEffectiveDate());
        copy.setIsActive(stored.getIsActive());
        copy.setSource(stored.getSource());
        copy.setAnalyzerId(stored.getAnalyzerId());
        copy.setLastupdated(stored.getLastupdated());
        return copy;
    }

    /** Records every other default of the test that newDefault replaces. */
    private void auditClearedDefaults(TestMethod newDefault) {
        for (TestMethod stored : baseObjectDAO.getActiveTestMethodsByTestId(newDefault.getTestId())) {
            if (stored.getIsDefaultMethod() && !stored.getId().equals(newDefault.getId())) {
                TestMethod changed = copyOf(stored);
                changed.setIsDefaultMethod(false);
                saveHistoryAgainst(changed, stored, newDefault.getSysUserId());
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public String getDefaultMethodId(String testId) {
        return baseObjectDAO.getActiveTestMethodsByTestId(testId).stream().filter(TestMethod::getIsDefaultMethod)
                .map(TestMethod::getMethodId).filter(methodId -> isActive(methodService.findById(methodId))).findFirst()
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdValuePair> getMethodDisplayListForTest(String testId) {
        List<TestMethod> links = baseObjectDAO.getActiveTestMethodsByTestId(testId).stream()
                .filter(link -> isActive(methodService.findById(link.getMethodId()))).toList();
        if (links.stream().allMatch(link -> TestMethod.SOURCE_ANALYZER_AUTO.equals(link.getSource()))) {
            return null;
        }
        List<IdValuePair> active = links.stream().map(link -> methodService.findById(link.getMethodId()))
                .map(m -> new IdValuePair(m.getId(), m.getLocalizedValue())).collect(Collectors.toList());
        Method manual = methodService.getManualMethod();
        if (isActive(manual) && active.stream().noneMatch(pair -> pair.getId().equals(manual.getId()))) {
            active.add(new IdValuePair(manual.getId(), manual.getLocalizedValue()));
        }
        active.sort(BY_NAME);
        return active;
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdValuePair> getMethodChoicesForTest(String testId) {
        List<IdValuePair> linked = getMethodDisplayListForTest(testId);
        if (linked != null && !linked.isEmpty()) {
            return linked;
        }
        Set<String> linkedIds = baseObjectDAO.getActiveTestMethodsByTestId(testId).stream().map(TestMethod::getMethodId)
                .collect(Collectors.toSet());
        return methodService.getAllActiveMethods().stream().filter(m -> !isPlugin(m) || linkedIds.contains(m.getId()))
                .map(m -> new IdValuePair(m.getId(), m.getLocalizedValue())).sorted(BY_NAME)
                .collect(Collectors.toList());
    }

    private static final java.util.Comparator<IdValuePair> BY_NAME = java.util.Comparator
            .comparing(pair -> pair.getValue() == null ? "" : pair.getValue(), String.CASE_INSENSITIVE_ORDER);

    /** A turned-off method is neither offered for results nor given a range. */
    static boolean isActive(Method method) {
        return method != null && !"N".equals(method.getIsActive());
    }

    @Override
    @Transactional
    public TestMethodDto linkMethodDto(TestMethod testMethod) {
        return toDto(linkMethod(testMethod));
    }

    @Override
    @Transactional
    public TestMethodDto updateLinkDto(TestMethod testMethod) {
        return toDto(updateLink(testMethod));
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestMethodDto> getLinkedMethodDtos(String testId) {
        return baseObjectDAO.getActiveTestMethodsByTestId(testId).stream().map(this::toDto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public TestMethodDto createAndLinkMethod(String testId, InlineCreateData data) {
        Method method = methodCatalogService.createUserMethod(data.nameEnglish, data.nameFrench, data.code, true,
                data.sysUserId);

        TestMethod tm = new TestMethod();
        tm.setTestId(testId);
        tm.setMethodId(method.getId());
        tm.setIsDefaultMethod(data.isDefault);
        tm.setEffectiveDate(data.effectiveDate);
        tm.setIsActive(IActionConstants.YES);
        tm.setSysUserId(data.sysUserId);
        return toDto(linkMethod(tm));
    }

    private TestMethodDto toDto(TestMethod tm) {
        TestMethodDto dto = new TestMethodDto();
        dto.id = tm.getId();
        dto.methodId = tm.getMethodId();
        dto.isDefault = tm.getIsDefaultMethod();
        dto.source = tm.getSource();
        dto.effectiveDate = tm.getEffectiveDate() != null ? tm.getEffectiveDate().toString() : null;
        Method m = methodService.findById(tm.getMethodId());
        if (m != null) {
            dto.methodName = m.getLocalizedValue();
            dto.methodCode = m.getCode();
            if (m.getPluginId() != null) {
                dto.analyzers = coverageService.analyzersFor(tm.getTestId(), m.getPluginId());
            }
        }
        return dto;
    }

    @Override
    @Transactional
    public void copyMethodsFromTest(String sourceTestId, String targetTestId, String sysUserId) {
        List<TestMethod> sourceLinks = baseObjectDAO.getActiveTestMethodsByTestId(sourceTestId);
        for (TestMethod source : sourceLinks) {
            if (!baseObjectDAO.testMethodLinkExists(targetTestId, source.getMethodId())
                    && !isPlugin(methodService.findById(source.getMethodId()))) {
                TestMethod copy = new TestMethod();
                copy.setTestId(targetTestId);
                copy.setMethodId(source.getMethodId());
                copy.setEffectiveDate(source.getEffectiveDate());
                copy.setIsDefaultMethod(false);
                copy.setIsActive(IActionConstants.YES);
                copy.setSysUserId(sysUserId);
                insert(copy);
                activateMethod(source.getMethodId(), sysUserId);
            }
        }
    }
}
