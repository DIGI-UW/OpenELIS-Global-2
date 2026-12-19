package org.openelisglobal.typeofsample.service;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.Hibernate;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.test.service.EffectiveTestStatusService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestComparator;
import org.openelisglobal.typeofsample.dao.TypeOfSampleDAO;
import org.openelisglobal.typeofsample.dao.TypeOfSampleDAO.SampleDomain;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSamplePanel;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@DependsOn({ "springContext" })
public class TypeOfSampleServiceImpl extends AuditableBaseObjectServiceImpl<TypeOfSample, String>
        implements TypeOfSampleService {

    private Map<String, List<Test>> sampleIdTestMap = new HashMap<>();
    private Map<String, String> typeOfSampleIdToNameMap;
    private Map<String, String> typeOfSampleWellKnownNameToIdMap;
    private Map<String, List<TypeOfSample>> testIdToTypeOfSampleMap = null;
    private Map<String, List<TypeOfSample>> panelIdToTypeOfSampleMap = null;
    // The purpose of this map is to make sure all the references refer to the same
    // instances of the TypeOfSample objects
    // Without this comparisons may fail
    private Map<String, TypeOfSample> typeOfSampleIdtoTypeOfSampleMap = null;

    @Autowired
    protected TypeOfSampleDAO baseObjectDAO;

    @Autowired
    private TypeOfSamplePanelService typeOfSamplePanelService;
    @Autowired
    private TestService testService;
    @Autowired
    private TypeOfSampleTestService typeOfSampleTestService;
    @Autowired
    private PanelService panelService;
    @Autowired
    private EffectiveTestStatusService effectiveTestStatusService;

    @PostConstruct
    private synchronized void initializeGlobalVariables() {
        if (typeOfSampleIdtoTypeOfSampleMap == null) {
            createTypeOfSampleIdentityMap();
        }
    }

    TypeOfSampleServiceImpl() {
        super(TypeOfSample.class);
        this.auditTrailLog = true;
    }

    @Override
    protected TypeOfSampleDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public TypeOfSample getTypeOfSampleByDescriptionAndDomain(TypeOfSample typeOfSample, boolean ignoreCase) {
        return baseObjectDAO.getTypeOfSampleByDescriptionAndDomain(typeOfSample, ignoreCase);
    }

    @Override
    @Transactional(readOnly = true)
    public synchronized List<Test> getActiveTestsBySampleTypeId(String sampleTypeId, boolean orderableOnly) {

        List<Test> testList = sampleIdTestMap.get(sampleTypeId);

        if (testList == null) {
            testList = createSampleIdTestMap(sampleTypeId);
        }

        if (orderableOnly) {
            return filterByOrderable(testList);
        } else {
            return testList;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public synchronized List<Test> getActiveTestsBySampleTypeIdAndTestUnit(String sampleType, boolean b,
            List<String> testUnitIds) {
        List<Test> testList = getActiveTestsBySampleTypeId(sampleType, b);
        // OGC-189 (M4): also drop tests whose lab unit is switched off. This
        // filter used to consider only the test's own active flag, so a
        // deactivated lab unit kept taking orders (QA LU-W-11/LU-W-12) — the
        // unit's status did not participate in orderability at all.
        return testList.stream()
                .filter(test -> test.getTestSection() == null || testUnitIds.contains(test.getTestSection().getId()))
                .filter(effectiveTestStatusService::isEffectivelyActive).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Test> getAllTestsBySampleTypeId(String sampleTypeId) {
        List<Test> testList = new ArrayList<>();

        List<TypeOfSampleTest> testLinks = typeOfSampleTestService.getTypeOfSampleTestsForSampleType(sampleTypeId);

        for (TypeOfSampleTest link : testLinks) {
            testList.add(testService.getTestById(link.getTestId()));
        }

        Collections.sort(testList, TestComparator.NAME_COMPARATOR);
        return testList;
    }

    @Override
    @Transactional(readOnly = true)
    public int countTestsBySampleTypeId(String sampleTypeId) {
        // Counts include every assignment, without loading and sorting each test's
        // localized catalog metadata just to obtain the list size.
        return typeOfSampleTestService.getTypeOfSampleTestsForSampleType(sampleTypeId).size();
    }

    @Override
    @Transactional(readOnly = true)
    public TypeOfSample getTransientTypeOfSampleById(String id) {
        return baseObjectDAO.getTypeOfSampleById(id);
    }

    private List<Test> filterByOrderable(List<Test> testList) {
        List<Test> filteredList = new ArrayList<>();

        for (Test test : testList) {
            if (test.getOrderable()) {
                filteredList.add(test);
            }
        }

        return filteredList;
    }

    @Override
    @Transactional(readOnly = true)
    public synchronized List<TypeOfSample> getTypeOfSampleForTest(String testId) {
        if (testIdToTypeOfSampleMap == null) {
            createTestIdToTypeOfSampleMap();
        }

        return testIdToTypeOfSampleMap.get(testId);
    }

    private synchronized void createTestIdToTypeOfSampleMap() {
        testIdToTypeOfSampleMap = new HashMap<>();
        if (typeOfSampleIdtoTypeOfSampleMap == null) {
            createTypeOfSampleIdentityMap();
        }

        List<TypeOfSampleTest> typeOfSampleTestList = typeOfSampleTestService.getAllTypeOfSampleTests();

        for (TypeOfSampleTest typeTest : typeOfSampleTestList) {
            String testId = typeTest.getTestId();
            TypeOfSample loaded = baseObjectDAO.getTypeOfSampleById(typeTest.getTypeOfSampleId());
            if (loaded == null) {
                // junction points at a deleted sample type — skip rather than NPE
                continue;
            }
            // The identity map is a singleton built at clearCache/startup; a type
            // created since then is absent. Fall back to the freshly-loaded row
            // (and cache it) so the lookup is order-independent, never null.
            TypeOfSample typeOfSample = typeOfSampleIdtoTypeOfSampleMap.get(loaded.getId());
            if (typeOfSample == null) {
                typeOfSample = loaded;
                typeOfSampleIdtoTypeOfSampleMap.put(loaded.getId(), loaded);
            }
            if (testIdToTypeOfSampleMap.containsKey(testId)) {
                testIdToTypeOfSampleMap.get(testId).add(typeOfSample);
            } else {
                testIdToTypeOfSampleMap.put(testId, new ArrayList<>(Arrays.asList(typeOfSample)));
            }
        }
    }

    private synchronized List<Test> createSampleIdTestMap(String sampleTypeId) {
        List<Test> testList;
        List<TypeOfSampleTest> tests = typeOfSampleTestService.getTypeOfSampleTestsForSampleType(sampleTypeId);

        testList = new ArrayList<>();

        for (TypeOfSampleTest link : tests) {
            Test test = testService.getActiveTestById(Integer.valueOf(link.getTestId()));
            if (test != null) {
                testList.add(test);
            }
        }

        Collections.sort(testList, TestComparator.NAME_COMPARATOR);

        sampleIdTestMap.put(sampleTypeId, testList);
        return testList;
    }

    /**
     * This class keeps lists of tests for each type of sample. If the DB of tests
     * changes, we need to invalidate such lists.
     */
    @Override
    public synchronized void clearCache() {
        sampleIdTestMap.clear();
        typeOfSampleIdtoTypeOfSampleMap = null;
        typeOfSampleIdToNameMap = null;
        typeOfSampleWellKnownNameToIdMap = null;
        testIdToTypeOfSampleMap = null;
        panelIdToTypeOfSampleMap = null;
        if (baseObjectDAO != null) {
            baseObjectDAO.clearMap();
        }
    }

    private synchronized void createTypeOfSampleIdentityMap() {
        typeOfSampleIdtoTypeOfSampleMap = new HashMap<>();

        List<TypeOfSample> typeOfSampleList = baseObjectDAO.getAllTypeOfSamples();

        for (TypeOfSample typeOfSample : typeOfSampleList) {
            typeOfSampleIdtoTypeOfSampleMap.put(typeOfSample.getId(), typeOfSample);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public synchronized String getTypeOfSampleNameForId(String id) {
        if (typeOfSampleIdToNameMap == null) {
            createSampleNameIDMaps();
        }

        return typeOfSampleIdToNameMap.get(id);
    }

    @Override
    @Transactional(readOnly = true)
    public synchronized String getTypeOfSampleIdForLocalAbbreviation(String name) {
        if (typeOfSampleWellKnownNameToIdMap == null) {
            createSampleNameIDMaps();
        }

        return typeOfSampleWellKnownNameToIdMap.get(name);
    }

    private synchronized void createSampleNameIDMaps() {
        typeOfSampleIdToNameMap = new HashMap<>();
        typeOfSampleWellKnownNameToIdMap = new HashMap<>();

        List<TypeOfSample> allTypes = baseObjectDAO.getAllTypeOfSamples();
        for (TypeOfSample typeOfSample : allTypes) {
            typeOfSampleIdToNameMap.put(typeOfSample.getId(), typeOfSample.getLocalizedName());
            typeOfSampleWellKnownNameToIdMap.put(typeOfSample.getLocalAbbreviation(), typeOfSample.getId());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public synchronized List<TypeOfSample> getTypeOfSampleForPanelId(String id) {
        if (panelIdToTypeOfSampleMap == null) {
            if (typeOfSampleIdtoTypeOfSampleMap == null) {
                createTypeOfSampleIdentityMap();
            }
            panelIdToTypeOfSampleMap = new HashMap<>();

            List<Panel> panels = panelService.getAllActivePanels();

            for (Panel panel : panels) {
                List<TypeOfSamplePanel> typeOfSamplePanels = typeOfSamplePanelService
                        .getTypeOfSamplePanelsForPanel(panel.getId());
                List<TypeOfSample> typeOfSampleList = new ArrayList<>();
                for (TypeOfSamplePanel typeOfSamplePanel : typeOfSamplePanels) {
                    TypeOfSample loaded = baseObjectDAO.getTypeOfSampleById(typeOfSamplePanel.getTypeOfSampleId());
                    if (loaded == null) {
                        continue;
                    }
                    TypeOfSample typeOfSample = typeOfSampleIdtoTypeOfSampleMap.get(loaded.getId());
                    if (typeOfSample == null) {
                        typeOfSample = loaded;
                        typeOfSampleIdtoTypeOfSampleMap.put(loaded.getId(), loaded);
                    }
                    typeOfSampleList.add(typeOfSample);
                }
                panelIdToTypeOfSampleMap.put(panel.getId(), typeOfSampleList);
            }
        }

        return panelIdToTypeOfSampleMap.get(id);
    }

    @Override
    @Transactional(readOnly = true)
    public void getData(TypeOfSample typeOfSample) {
        getBaseObjectDAO().getData(typeOfSample);
    }

    @Override
    @Transactional(readOnly = true)
    public String getNameForTypeOfSampleId(String id) {
        return getBaseObjectDAO().getNameForTypeOfSampleId(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getAllTypeOfSamples() {
        return baseObjectDAO.getAllTypeOfSamples();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getAllTypeOfSamplesSortOrdered() {
        return getBaseObjectDAO().getAllTypeOfSamplesSortOrdered();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getTypesForDomain(SampleDomain domain) {
        return getBaseObjectDAO().getTypesForDomain(domain);
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getTotalTypeOfSampleCount() {
        return getBaseObjectDAO().getTotalTypeOfSampleCount();
    }

    @Override
    @Transactional(readOnly = true)
    public TypeOfSample getTypeOfSampleById(String typeOfSampleId) {
        return getBaseObjectDAO().getTypeOfSampleById(typeOfSampleId);
    }

    @Override
    @Transactional(readOnly = true)
    public TypeOfSample getSampleTypeFromTest(Test test) {
        return getBaseObjectDAO().getSampleTypeFromTest(test);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getTypesForDomainBySortOrder(SampleDomain human) {
        return getBaseObjectDAO().getTypesForDomainBySortOrder(human);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getPageOfTypeOfSamples(int startingRecNo) {
        return getBaseObjectDAO().getPageOfTypeOfSamples(startingRecNo);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TypeOfSample> getTypes(String filter, String domain) {
        return getBaseObjectDAO().getTypes(filter, domain);
    }

    @Override
    @Transactional(readOnly = true)
    public TypeOfSample getTypeOfSampleByLocalAbbrevAndDomain(String localAbbrev, String domain) {
        return getBaseObjectDAO().getTypeOfSampleByLocalAbbrevAndDomain(localAbbrev, domain);
    }

    @Override
    @Transactional
    public void delete(TypeOfSample typeOfSample) {
        super.delete(typeOfSample);
        clearCache();
    }

    @Override
    @Transactional
    public String insert(TypeOfSample typeOfSample) {
        if (duplicateTypeOfSampleExists(typeOfSample)) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + typeOfSample.getDescription());
        }
        String id = super.insert(typeOfSample);
        clearCache();
        return id;
    }

    @Override
    @Transactional
    public TypeOfSample save(TypeOfSample typeOfSample) {
        if (duplicateTypeOfSampleExists(typeOfSample)) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + typeOfSample.getDescription());
        }
        TypeOfSample saved = super.save(typeOfSample);
        clearCache();
        return saved;
    }

    @Override
    @Transactional
    public TypeOfSample update(TypeOfSample typeOfSample) {
        if (duplicateTypeOfSampleExists(typeOfSample)) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + typeOfSample.getDescription());
        }
        TypeOfSample updated = super.update(typeOfSample);
        clearCache();
        return updated;
    }

    private boolean duplicateTypeOfSampleExists(TypeOfSample typeOfSample) {
        return baseObjectDAO.duplicateTypeOfSampleExists(typeOfSample);
    }

    private static final int LOCAL_ABBREVIATION_MAX_LENGTH = 10;

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    @Transactional(readOnly = true)
    public String conflictingField(TypeOfSample candidate) {
        String domain = normalized(candidate.getDomain());
        String name = normalized(candidate.getDescription());
        String abbreviation = normalized(candidate.getLocalAbbreviation());
        boolean abbreviationTaken = false;
        for (TypeOfSample other : baseObjectDAO.getAllTypeOfSamples()) {
            if (candidate.getId() != null && candidate.getId().equals(other.getId())
                    || !domain.equals(normalized(other.getDomain()))) {
                continue;
            }
            if (!name.isEmpty() && name.equals(normalized(other.getDescription()))) {
                return "name";
            }
            if (!abbreviation.isEmpty() && abbreviation.equals(normalized(other.getLocalAbbreviation()))) {
                abbreviationTaken = true;
            }
        }
        return abbreviationTaken ? "abbreviation" : null;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean nameInUse(String name) {
        String wanted = normalized(name);
        for (TypeOfSample other : baseObjectDAO.getAllTypeOfSamples()) {
            if (!wanted.isEmpty() && wanted.equals(normalized(other.getDescription()))) {
                return true;
            }
        }
        return false;
    }

    @Override
    @Transactional(readOnly = true)
    public String uniqueLocalAbbreviation(String name, String domain) {
        String base = name == null ? "" : name.trim();
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (TypeOfSample other : baseObjectDAO.getAllTypeOfSamples()) {
            if (normalized(domain).equals(normalized(other.getDomain()))) {
                taken.add(normalized(other.getLocalAbbreviation()));
            }
        }
        String first = base.length() > LOCAL_ABBREVIATION_MAX_LENGTH ? base.substring(0, LOCAL_ABBREVIATION_MAX_LENGTH)
                : base;
        if (!taken.contains(normalized(first))) {
            return first;
        }
        for (int n = 2; n < 100000; n++) {
            String suffix = String.valueOf(n);
            String stem = base.substring(0, Math.min(base.length(), LOCAL_ABBREVIATION_MAX_LENGTH - suffix.length()))
                    .trim();
            String candidate = stem + suffix;
            if (!taken.contains(normalized(candidate))) {
                return candidate;
            }
        }
        throw new LIMSRuntimeException("No free local abbreviation for sample type " + base);
    }

    @Override
    @Transactional(readOnly = true)
    public Localization getLocalizationForSampleType(String id) {
        TypeOfSample typeOfSample = getTypeOfSampleById(id);
        Localization localization = typeOfSample != null ? typeOfSample.getLocalization() : null;
        Hibernate.initialize(localization);
        return localization;
    }

    @Override
    public TypeOfSample getTypeOfSampleByLocalizedName(String typeOfSampleName, Locale locale) {
        return baseObjectDAO.getTypeOfSampleByLocalizedName(typeOfSampleName, locale);
    }

    @Override
    @Transactional
    public List<TypeOfSample> moveToSortOrderPosition(String typeOfSampleId, int position, String sysUserId) {
        List<TypeOfSample> ordered = new ArrayList<>(baseObjectDAO.getAllTypeOfSamplesSortOrdered());
        TypeOfSample target = null;
        for (TypeOfSample type : ordered) {
            if (type.getId().equals(typeOfSampleId)) {
                target = type;
                break;
            }
        }
        if (target == null) {
            throw new LIMSRuntimeException("Sample type not found: " + typeOfSampleId);
        }
        ordered.remove(target);
        int index = Math.max(0, Math.min(position - 1, ordered.size()));
        ordered.add(index, target);

        for (int i = 0; i < ordered.size(); i++) {
            TypeOfSample type = ordered.get(i);
            if (type.getSortOrder() != i + 1) {
                type.setSortOrder(i + 1);
                type.setSysUserId(sysUserId);
                baseObjectDAO.update(type);
            }
        }
        baseObjectDAO.clearMap();
        return ordered;
    }
}
