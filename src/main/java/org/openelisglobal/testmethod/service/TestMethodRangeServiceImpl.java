package org.openelisglobal.testmethod.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testmethod.dao.TestMethodDAO;
import org.openelisglobal.testmethod.dao.TestMethodRangeDAO;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.openelisglobal.testmethod.valueholder.TestMethodRange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TestMethodRangeServiceImpl extends AuditableBaseObjectServiceImpl<TestMethodRange, String>
        implements TestMethodRangeService {

    private static final int UNITS_MAX_LENGTH = 50;

    @Autowired
    protected TestMethodRangeDAO baseObjectDAO;

    @Autowired
    private TestMethodDAO testMethodDAO;

    @Autowired
    private MethodService methodService;

    @Autowired
    private TestService testService;

    TestMethodRangeServiceImpl() {
        super(TestMethodRange.class);
        this.auditTrailLog = true;
    }

    @Override
    protected TestMethodRangeDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RangeDto> getRangesForTest(String testId) {
        String testUnits = unitsOf(requireTest(testId));
        return baseObjectDAO.getByTestId(testId).stream().map(range -> toDto(range, testUnits)).toList();
    }

    @Override
    @Transactional
    public RangeDto upsert(String testId, String methodId, BigDecimal low, BigDecimal high, String units,
            String sysUserId) {
        Test test = requireTest(testId);
        if (!allowedMethodIds(testId).contains(methodId)) {
            throw new IllegalArgumentException("The method is not allowed on this test");
        }
        if ((low == null) != (high == null)) {
            throw new IllegalArgumentException("Set both low and high, or neither");
        }
        if (low != null && low.compareTo(high) > 0) {
            throw new IllegalArgumentException("low must not be above high");
        }
        String newUnits = units == null || units.isBlank() ? null : units.trim();
        if (newUnits != null && newUnits.length() > UNITS_MAX_LENGTH) {
            throw new IllegalArgumentException("units must be at most " + UNITS_MAX_LENGTH + " characters");
        }
        return toDto(store(testId, methodId, low, high, newUnits, sysUserId), unitsOf(test));
    }

    private TestMethodRange store(String testId, String methodId, BigDecimal low, BigDecimal high, String units,
            String sysUserId) {
        TestMethodRange stored = baseObjectDAO.getByTestAndMethod(testId, methodId).orElse(null);
        if (stored != null && sameValues(stored, low, high, units)) {
            return stored;
        }
        // A separate object, so the audit trail can compare it with the stored row.
        TestMethodRange range = new TestMethodRange();
        range.setTestId(testId);
        range.setMethodId(methodId);
        range.setLowValue(low);
        range.setHighValue(high);
        range.setUnits(units);
        range.setSysUserId(sysUserId);
        if (stored == null) {
            insert(range);
            return range;
        }
        range.setId(stored.getId());
        range.setLastupdated(stored.getLastupdated());
        return update(range);
    }

    private static boolean sameValues(TestMethodRange range, BigDecimal low, BigDecimal high, String units) {
        return sameNumber(range.getLowValue(), low) && sameNumber(range.getHighValue(), high)
                && Objects.equals(range.getUnits(), units);
    }

    /** 5 and 5.0 are the same limit. */
    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? a == b : a.compareTo(b) == 0;
    }

    @Override
    @Transactional
    public void clear(String testId, String methodId, String sysUserId) {
        baseObjectDAO.getByTestAndMethod(testId, methodId).ifPresent(range -> {
            range.setSysUserId(sysUserId);
            delete(range);
        });
    }

    @Override
    @Transactional
    public List<RangeChange> applyToAll(String testId, String sourceMethodId, String sysUserId) {
        String testUnits = unitsOf(requireTest(testId));
        Set<String> allowed = allowedMethodIds(testId);
        TestMethodRange source = allowed.contains(sourceMethodId)
                ? baseObjectDAO.getByTestAndMethod(testId, sourceMethodId).orElse(null)
                : null;
        if (source == null || source.getLowValue() == null) {
            throw new IllegalArgumentException("The source method has no range on this test");
        }
        BigDecimal low = source.getLowValue();
        BigDecimal high = source.getHighValue();
        String units = source.getUnits();

        List<RangeChange> changes = new ArrayList<>();
        for (String methodId : allowed) {
            if (methodId.equals(sourceMethodId)) {
                continue;
            }
            TestMethodRange stored = baseObjectDAO.getByTestAndMethod(testId, methodId).orElse(null);
            if (stored != null && sameValues(stored, low, high, units)) {
                continue;
            }
            RangeChange change = new RangeChange();
            change.before = stored == null ? null : toDto(stored, testUnits);
            RangeDto after = toDto(store(testId, methodId, low, high, units, sysUserId), testUnits);
            change.after = after;
            change.methodId = methodId;
            change.methodCode = after.methodCode;
            change.methodName = after.methodName;
            changes.add(change);
        }
        return changes;
    }

    /** The active methods linked to the test, plus the manual method if active. */
    private Set<String> allowedMethodIds(String testId) {
        Set<String> ids = new LinkedHashSet<>();
        for (TestMethod link : testMethodDAO.getActiveTestMethodsByTestId(testId)) {
            if (TestMethodServiceImpl.isActive(methodService.findById(link.getMethodId()))) {
                ids.add(link.getMethodId());
            }
        }
        Method manual = methodService.getManualMethod();
        if (TestMethodServiceImpl.isActive(manual)) {
            ids.add(manual.getId());
        }
        return ids;
    }

    private Test requireTest(String testId) {
        Test test = testId != null && testId.matches("\\d{1,10}") ? testService.getTestById(testId) : null;
        if (test == null) {
            throw new NoSuchElementException("No test with this id");
        }
        return test;
    }

    private static String unitsOf(Test test) {
        return test.getUnitOfMeasure() == null ? null : test.getUnitOfMeasure().getUnitOfMeasureName();
    }

    private RangeDto toDto(TestMethodRange range, String testUnits) {
        RangeDto dto = new RangeDto();
        dto.methodId = range.getMethodId();
        dto.low = range.getLowValue();
        dto.high = range.getHighValue();
        dto.units = range.getUnits() == null ? testUnits : range.getUnits();
        Method method = methodService.findById(range.getMethodId());
        if (method != null) {
            dto.methodCode = method.getCode();
            dto.methodName = method.getLocalizedValue();
        }
        return dto;
    }
}
