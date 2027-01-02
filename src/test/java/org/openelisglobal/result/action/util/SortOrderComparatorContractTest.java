package org.openelisglobal.result.action.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.resultlimit.service.ResultLimitServiceImpl;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresult.valueholder.TestResultComparator;

public class SortOrderComparatorContractTest {

    @Test
    public void sortOrderComparator_ordersNumericValuesBeforeBlankAndNull() {
        org.openelisglobal.test.valueholder.Test test = buildTest("1");
        List<TestResult> items = new ArrayList<>(
                Arrays.asList(buildTestResult(test, "10"), buildTestResult(test, null), buildTestResult(test, "2"),
                        buildTestResult(test, ""), buildTestResult(test, "0"), buildTestResult(test, "   ")));

        Collections.sort(items, TestResultComparator.SORT_ORDER_COMPARATOR);

        assertEquals(6, items.size());
        assertEquals(Arrays.asList("0", "2", "10"),
                items.subList(0, 3).stream().map(TestResult::getSortOrder).collect(Collectors.toList()));
        assertEquals(Arrays.asList(null, "", "   "),
                items.subList(3, 6).stream().map(TestResult::getSortOrder).collect(Collectors.toList()));
    }

    @Test
    public void sortOrderComparator_sortsLargeMixedListWithoutViolatingTimSort() {
        List<TestResult> items = buildMixedTestResults("1", 40);

        Collections.sort(items, TestResultComparator.SORT_ORDER_COMPARATOR);

        assertEquals(41, items.size());
        assertEquals("0", items.get(0).getSortOrder());
        assertEquals("1", items.get(1).getSortOrder());
    }

    @Test
    public void testIdAndSortOrderComparator_preservesTestIdOrderWithNullAndBlankLast() {
        org.openelisglobal.test.valueholder.Test test1 = buildTest("1");
        org.openelisglobal.test.valueholder.Test test10 = buildTest("10");
        org.openelisglobal.test.valueholder.Test test2 = buildTest("2");

        List<TestResult> items = new ArrayList<>(Arrays.asList(buildTestResult(test2, null),
                buildTestResult(test1, "5"), buildTestResult(test10, ""), buildTestResult(test2, "3"),
                buildTestResult(test1, "   "), buildTestResult(test10, "2"), buildTestResult(test1, "1"),
                buildTestResult(test2, "1"), buildTestResult(test1, null), buildTestResult(test2, "")));

        Collections.sort(items, TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR);

        assertEquals(10, items.size());
        assertEquals(Arrays.asList("1", "1", "1", "1", "10", "10", "2", "2", "2", "2"),
                items.stream().map(tr -> tr.getTest().getId()).collect(Collectors.toList()));
        assertEquals("1", items.get(0).getSortOrder());
        assertEquals("5", items.get(1).getSortOrder());
        assertEquals("   ", items.get(2).getSortOrder());
        assertEquals(null, items.get(3).getSortOrder());
        assertEquals("2", items.get(4).getSortOrder());
        assertEquals("", items.get(5).getSortOrder());
        assertEquals("1", items.get(6).getSortOrder());
        assertEquals("3", items.get(7).getSortOrder());
        assertEquals(null, items.get(8).getSortOrder());
        assertEquals("", items.get(9).getSortOrder());
    }

    @Test
    public void testIdAndSortOrderComparator_satisfiesReflexivityAntisymmetryAndTransitivity() {
        org.openelisglobal.test.valueholder.Test test = buildTest("1");
        TestResult numeric1 = buildTestResult(test, "1");
        TestResult numeric2 = buildTestResult(test, "2");
        TestResult blank = buildTestResult(test, "");
        TestResult spaces = buildTestResult(test, "   ");
        TestResult missing = buildTestResult(test, null);

        assertEquals(0, TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(missing, missing));
        assertEquals(0, TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(blank, missing));
        assertEquals(0, TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(spaces, blank));

        assertTrue(TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(numeric1, numeric2) < 0);
        assertTrue(TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(numeric2, blank) < 0);
        assertTrue(TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(numeric1, blank) < 0);
        assertTrue(TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(blank, numeric1) > 0);
        assertTrue(TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR.compare(missing, numeric2) > 0);
    }

    @Test
    public void ageRangeComparator_ordersNumericValuesBeforeDuplicateInfinityEntries() {
        List<IdValuePair> ages = new ArrayList<>(Arrays.asList(new IdValuePair("Infinity", "adult-a"),
                new IdValuePair("18", "youth"), new IdValuePair("1", "infant"), new IdValuePair("Infinity", "adult-b"),
                new IdValuePair("5", "child")));

        Collections.sort(ages, ResultLimitServiceImpl.AGE_RANGE_COMPARATOR);

        assertEquals(5, ages.size());
        assertEquals(Arrays.asList("1", "5", "18", "Infinity", "Infinity"),
                ages.stream().map(IdValuePair::getId).collect(Collectors.toList()));
        assertEquals(0, ResultLimitServiceImpl.AGE_RANGE_COMPARATOR.compare(ages.get(3), ages.get(4)));

        List<IdValuePair> largeList = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            largeList.add(new IdValuePair(i % 5 == 0 ? "Infinity" : String.valueOf(40 - i), "label-" + i));
        }
        Collections.sort(largeList, ResultLimitServiceImpl.AGE_RANGE_COMPARATOR);
        assertEquals(40, largeList.size());
        assertEquals("1", largeList.get(0).getId());
        assertEquals("Infinity", largeList.get(39).getId());
    }

    private org.openelisglobal.test.valueholder.Test buildTest(String id) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(id);
        return test;
    }

    private TestResult buildTestResult(org.openelisglobal.test.valueholder.Test test, String sortOrder) {
        TestResult tr = new TestResult();
        tr.setTest(test);
        tr.setSortOrder(sortOrder);
        return tr;
    }

    private List<TestResult> buildMixedTestResults(String testId, int count) {
        org.openelisglobal.test.valueholder.Test test = buildTest(testId);
        List<TestResult> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String sortOrder;
            if (i % 4 == 0) {
                sortOrder = null;
            } else if (i % 4 == 1) {
                sortOrder = "";
            } else {
                sortOrder = String.valueOf(count - i);
            }
            list.add(buildTestResult(test, sortOrder));
        }
        list.add(buildTestResult(test, "0"));
        return list;
    }
}
