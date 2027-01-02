package org.openelisglobal.resultrun.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.resultrun.dao.QcLayoutDAO;
import org.openelisglobal.resultrun.form.QcLayoutForm;
import org.openelisglobal.resultrun.form.QcLayoutOption;
import org.openelisglobal.resultrun.valueholder.QcLayout;
import org.openelisglobal.resultrun.valueholder.QcLayoutSlot;
import org.openelisglobal.resultrun.valueholder.QcLayoutTest;
import org.openelisglobal.resultrun.valueholder.RunPositionKind;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testcatalog.service.TestQcPolicyService;
import org.openelisglobal.testcatalog.valueholder.TestQcPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QcLayoutServiceImpl implements QcLayoutService {

    static final int MAX_CAPACITY = 384;
    private static final int MAX_NAME = 100;
    private static final Set<String> LEVELS = Set.of("LOW", "NORMAL", "HIGH");

    @Autowired
    private QcLayoutDAO qcLayoutDAO;
    @Lazy
    @Autowired
    private TestService testService;
    @Lazy
    @Autowired
    private TestSectionService testSectionService;
    @Lazy
    @Autowired
    private TestQcPolicyService testQcPolicyService;

    @Override
    @Transactional(readOnly = true)
    public List<QcLayoutForm> getAll() {
        Map<String, String> unitNames = new HashMap<>();
        return qcLayoutDAO.getAllWithDetails().stream().map(layout -> formOf(layout, unitNames)).toList();
    }

    @Override
    @Transactional
    public QcLayoutForm save(QcLayoutForm form, String sysUserId) {
        if (form == null) {
            throw refusal("qc.layout.refusal.name");
        }
        String name = StringUtils.trimToNull(form.name());
        if (name == null || name.length() > MAX_NAME) {
            throw refusal("qc.layout.refusal.name");
        }
        String unitId = numericId(form.testSectionId());
        TestSection unit = unitId == null ? null : testSectionService.getTestSectionById(unitId);
        if (unit == null) {
            throw refusal("qc.layout.refusal.labUnit");
        }
        int capacity = form.capacity() == null ? 0 : form.capacity();
        if (capacity < 1 || capacity > MAX_CAPACITY) {
            throw refusal("qc.layout.refusal.capacity", MAX_CAPACITY);
        }
        List<QcLayoutForm.Slot> slots = checkedSlots(form.slots(), capacity);
        Map<String, Boolean> tests = checkedTests(form.tests(), unit);

        QcLayout layout;
        if (form.id() == null) {
            layout = new QcLayout();
        } else {
            layout = qcLayoutDAO.getWithDetails(form.id()).orElseThrow(() -> refusal("qc.layout.refusal.notFound"));
        }
        for (QcLayout other : qcLayoutDAO.getAllWithDetails()) {
            if (!Objects.equals(other.getId(), layout.getId()) && other.getName().equalsIgnoreCase(name)
                    && Objects.equals(other.getTestSectionId(), unit.getId())) {
                throw refusal("qc.layout.refusal.duplicateName", name);
            }
        }
        if (form.id() == null || layout.isActive()) {
            checkDefaults(tests, layout.getId());
        }

        layout.setName(name);
        layout.setTestSectionId(unit.getId());
        layout.setCapacity(capacity);
        layout.setSysUserId(sysUserId);
        mergeSlots(layout, slots);
        mergeTests(layout, tests);
        if (layout.getId() == null) {
            layout.setActive(true);
            Long id = qcLayoutDAO.insert(layout);
            layout = qcLayoutDAO.getWithDetails(id).orElse(layout);
        } else {
            layout = qcLayoutDAO.update(layout);
        }
        return formOf(layout, new HashMap<>());
    }

    @Override
    @Transactional
    public QcLayoutForm setActive(Long id, boolean active, String sysUserId) {
        QcLayout layout = qcLayoutDAO.getWithDetails(id).orElseThrow(() -> refusal("qc.layout.refusal.notFound"));
        if (layout.isActive() != active) {
            if (active) {
                Map<String, Boolean> tests = new LinkedHashMap<>();
                layout.getTests().forEach(test -> tests.put(test.getTestId(), test.isDefaultForTest()));
                checkDefaults(tests, layout.getId());
            }
            layout.setActive(active);
            layout.setSysUserId(sysUserId);
            layout = qcLayoutDAO.update(layout);
        }
        return formOf(layout, new HashMap<>());
    }

    @Override
    @Transactional(readOnly = true)
    public List<QcLayoutOption> optionsFor(String testIdParam, String testSectionIdParam) {
        String testId = numericId(testIdParam);
        String unitId = numericId(testSectionIdParam);
        if (testId == null || unitId == null) {
            return List.of();
        }
        TestQcPolicy policy = testQcPolicyService.policiesOf(List.of(testId)).get(testId);
        return qcLayoutDAO.getActiveForTest(testId, unitId).stream().map(layout -> {
            boolean isDefault = layout.getTests().stream()
                    .anyMatch(test -> testId.equals(test.getTestId()) && test.isDefaultForTest());
            return new QcLayoutOption(layout.getId(), layout.getName(), layout.getCapacity(), layout.getSamplePlaces(),
                    isDefault, missingRequired(layout, policy));
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public int samplePlacesForBatch(Long layoutId, List<String> testIds, String testSectionId) {
        QcLayout layout = qcLayoutDAO.getWithDetails(layoutId).filter(QcLayout::isActive)
                .orElseThrow(() -> refusal("qc.layout.refusal.notFound"));
        Set<String> distinct = new HashSet<>(testIds == null ? List.of() : testIds);
        if (distinct.size() != 1 || distinct.contains(null)) {
            throw refusal("qc.layout.refusal.oneTest");
        }
        String testId = distinct.iterator().next();
        if (!Objects.equals(layout.getTestSectionId(), testSectionId)
                || layout.getTests().stream().noneMatch(test -> testId.equals(test.getTestId()))) {
            throw refusal("qc.layout.refusal.notForTest", layout.getName());
        }
        return layout.getSamplePlaces();
    }

    @Override
    @Transactional(readOnly = true)
    public int samplePlaces(Long layoutId) {
        return qcLayoutDAO.getWithDetails(layoutId).map(QcLayout::getSamplePlaces)
                .orElseThrow(() -> refusal("qc.layout.refusal.notFound"));
    }

    @Override
    @Transactional(readOnly = true)
    public String nameOf(Long layoutId) {
        return qcLayoutDAO.getWithDetails(layoutId).map(QcLayout::getName).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdValuePair> testsOf(String testSectionId) {
        String unitId = numericId(testSectionId);
        if (unitId == null) {
            return List.of();
        }
        List<Test> tests = testService.getTestsByTestSectionId(unitId);
        return (tests == null ? List.<Test>of() : tests).stream().filter(Test::isActive)
                .map(test -> new IdValuePair(test.getId(), TestServiceImpl.getUserLocalizedTestName(test)))
                .sorted(Comparator.comparing(IdValuePair::getValue, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** The kinds the policy requires per run that the layout places none of. */
    static List<String> missingRequired(QcLayout layout, TestQcPolicy policy) {
        if (policy == null) {
            return List.of();
        }
        Set<RunPositionKind> placed = new HashSet<>();
        layout.getSlots().forEach(slot -> placed.add(slot.getKind()));
        List<String> missing = new ArrayList<>();
        if (policy.isBlankRequired() && !placed.contains(RunPositionKind.BLANK)) {
            missing.add(RunPositionKind.BLANK.name());
        }
        if (policy.isControlRequired() && !placed.contains(RunPositionKind.CONTROL)) {
            missing.add(RunPositionKind.CONTROL.name());
        }
        if (policy.isDuplicateRequired() && !placed.contains(RunPositionKind.DUPLICATE)) {
            missing.add(RunPositionKind.DUPLICATE.name());
        }
        return missing;
    }

    private List<QcLayoutForm.Slot> checkedSlots(List<QcLayoutForm.Slot> slots, int capacity) {
        List<QcLayoutForm.Slot> checked = new ArrayList<>();
        Set<Integer> listed = new HashSet<>();
        for (QcLayoutForm.Slot slot : slots == null ? List.<QcLayoutForm.Slot>of() : slots) {
            if (slot == null || slot.slot() == null || slot.slot() < 1 || slot.slot() > capacity) {
                throw refusal("qc.layout.refusal.slotOutside", capacity);
            }
            if (!listed.add(slot.slot())) {
                throw refusal("qc.layout.refusal.slotTwice", slot.slot());
            }
            RunPositionKind kind = kindOf(slot.kind());
            String level = StringUtils.upperCase(StringUtils.trimToNull(slot.controlLevel()));
            if (kind == RunPositionKind.CONTROL && (level == null || !LEVELS.contains(level))) {
                throw refusal("qc.layout.refusal.level", slot.slot());
            }
            checked.add(new QcLayoutForm.Slot(slot.slot(), kind.name(), kind == RunPositionKind.CONTROL ? level : null,
                    kind == RunPositionKind.DUPLICATE ? slot.duplicateOfSlot() : null));
        }
        if (listed.size() >= capacity) {
            throw refusal("qc.layout.refusal.noSample");
        }
        for (QcLayoutForm.Slot slot : checked) {
            Integer of = slot.duplicateOfSlot();
            if (of != null && (of < 1 || of > capacity || listed.contains(of))) {
                throw refusal("qc.layout.refusal.duplicateOf", slot.slot());
            }
        }
        return checked;
    }

    private static RunPositionKind kindOf(String kind) {
        String name = StringUtils.upperCase(StringUtils.trimToEmpty(kind));
        for (RunPositionKind candidate : RunPositionKind.values()) {
            if (candidate.isQc() && candidate.name().equals(name)) {
                return candidate;
            }
        }
        throw refusal("qc.layout.refusal.kind");
    }

    private Map<String, Boolean> checkedTests(List<QcLayoutForm.LayoutTest> tests, TestSection unit) {
        Map<String, Boolean> checked = new LinkedHashMap<>();
        for (QcLayoutForm.LayoutTest test : tests == null ? List.<QcLayoutForm.LayoutTest>of() : tests) {
            String testId = test == null ? null : numericId(test.testId());
            Test found = testId == null ? null : testService.getTestById(testId);
            if (found == null) {
                throw refusal("qc.layout.refusal.testUnknown");
            }
            if (found.getTestSection() == null || !Objects.equals(found.getTestSection().getId(), unit.getId())) {
                throw refusal("qc.layout.refusal.testOutsideUnit", TestServiceImpl.getUserLocalizedTestName(found),
                        unitName(unit));
            }
            checked.merge(found.getId(), Boolean.TRUE.equals(test.isDefault()), Boolean::logicalOr);
        }
        if (checked.isEmpty()) {
            throw refusal("qc.layout.refusal.noTest");
        }
        return checked;
    }

    private void checkDefaults(Map<String, Boolean> tests, Long layoutId) {
        List<String> defaults = tests.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).toList();
        for (QcLayout other : qcLayoutDAO.getActiveDefaultsOf(defaults, layoutId)) {
            for (QcLayoutTest test : other.getTests()) {
                if (test.isDefaultForTest() && defaults.contains(test.getTestId())) {
                    throw refusal("qc.layout.refusal.defaultTaken",
                            TestServiceImpl.getUserLocalizedTestName(test.getTestId()), other.getName());
                }
            }
        }
    }

    private static void mergeSlots(QcLayout layout, List<QcLayoutForm.Slot> slots) {
        Map<Integer, QcLayoutForm.Slot> wanted = new HashMap<>();
        slots.forEach(slot -> wanted.put(slot.slot(), slot));
        layout.getSlots().removeIf(slot -> !wanted.containsKey(slot.getSlot()));
        Map<Integer, QcLayoutSlot> kept = new HashMap<>();
        layout.getSlots().forEach(slot -> kept.put(slot.getSlot(), slot));
        for (QcLayoutForm.Slot slot : slots) {
            QcLayoutSlot row = kept.get(slot.slot());
            if (row == null) {
                row = new QcLayoutSlot();
                row.setLayout(layout);
                row.setSlot(slot.slot());
                layout.getSlots().add(row);
            }
            row.setKind(RunPositionKind.valueOf(slot.kind()));
            row.setControlLevel(slot.controlLevel());
            row.setDuplicateOfSlot(slot.duplicateOfSlot());
        }
        layout.getSlots().sort((a, b) -> Integer.compare(a.getSlot(), b.getSlot()));
    }

    private static void mergeTests(QcLayout layout, Map<String, Boolean> tests) {
        layout.getTests().removeIf(test -> !tests.containsKey(test.getTestId()));
        Map<String, QcLayoutTest> kept = new HashMap<>();
        layout.getTests().forEach(test -> kept.put(test.getTestId(), test));
        for (Map.Entry<String, Boolean> test : tests.entrySet()) {
            QcLayoutTest row = kept.get(test.getKey());
            if (row == null) {
                row = new QcLayoutTest();
                row.setLayout(layout);
                row.setTestId(test.getKey());
                layout.getTests().add(row);
            }
            row.setDefaultForTest(test.getValue());
        }
    }

    private QcLayoutForm formOf(QcLayout layout, Map<String, String> unitNames) {
        List<QcLayoutForm.Slot> slots = layout.getSlots().stream().map(slot -> new QcLayoutForm.Slot(slot.getSlot(),
                slot.getKind().name(), slot.getControlLevel(), slot.getDuplicateOfSlot())).toList();
        List<QcLayoutForm.LayoutTest> tests = layout.getTests().stream()
                .map(test -> new QcLayoutForm.LayoutTest(test.getTestId(),
                        TestServiceImpl.getUserLocalizedTestName(test.getTestId()), test.isDefaultForTest()))
                .toList();
        String unitName = unitNames.computeIfAbsent(layout.getTestSectionId(),
                id -> unitName(testSectionService.getTestSectionById(id)));
        return new QcLayoutForm(layout.getId(), layout.getName(), layout.getTestSectionId(), unitName,
                layout.getCapacity(), layout.isActive(), slots, tests, layout.getSamplePlaces());
    }

    private String unitName(TestSection unit) {
        if (unit == null) {
            return null;
        }
        String localized = testSectionService.getUserLocalizedTesSectionName(unit);
        return StringUtils.isNotBlank(localized) ? localized : unit.getTestSectionName();
    }

    private static IllegalArgumentException refusal(String key, Object... args) {
        return new IllegalArgumentException(MessageUtil.getMessage(key, args));
    }

    /**
     * The id trimmed, or null when it is not a number: test and lab unit ids are
     * numeric, so any other value names nothing and must not reach a query that
     * parses it.
     */
    private static String numericId(String raw) {
        String id = StringUtils.trimToNull(raw);
        return StringUtils.isNumeric(id) ? id : null;
    }
}
