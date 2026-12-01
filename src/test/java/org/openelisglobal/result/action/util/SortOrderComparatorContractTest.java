package org.openelisglobal.result.action.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.resultlimit.service.ResultLimitServiceImpl;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresult.valueholder.TestResultComparator;

public class SortOrderComparatorContractTest {

    @Test
    public void testResultSortOrderComparator_satisfiesContractAndSortsNullSortOrderLast() {
        List<TestResult> items = buildMixedTestResults("1", 40);

        assertComparatorContract(items, TestResultComparator.SORT_ORDER_COMPARATOR);
        Collections.sort(items, TestResultComparator.SORT_ORDER_COMPARATOR);

        assertEquals("0", items.get(0).getSortOrder());
        assertNull(items.get(items.size() - 1).getSortOrder());
    }

    @Test
    public void testResultTestIdAndSortOrderComparator_satisfiesContractWithMixedNullSortOrders() {
        List<TestResult> items = buildMixedTestResults("1", 40);
        items.addAll(buildMixedTestResults("2", 10));

        assertComparatorContract(items, TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR);
        Collections.sort(items, TestResultComparator.TEST_ID_AND_SORT_ORDER_COMPARATOR);

        assertEquals("1", items.get(0).getTest().getId());
        assertEquals("0", items.get(0).getSortOrder());
        assertEquals("2", items.get(items.size() - 1).getTest().getId());
        assertNull(items.get(items.size() - 1).getSortOrder());
    }

    @Test
    public void resultLimitAgeRangeComparator_satisfiesContractWithMultipleInfinityEntries() {
        List<IdValuePair> ages = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            ages.add(new IdValuePair(i % 5 == 0 ? "Infinity" : String.valueOf(40 - i), "label-" + i));
        }

        assertComparatorContract(ages, ResultLimitServiceImpl.AGE_RANGE_COMPARATOR);
        Collections.sort(ages, ResultLimitServiceImpl.AGE_RANGE_COMPARATOR);

        assertEquals("1", ages.get(0).getId());
        assertEquals("Infinity", ages.get(ages.size() - 1).getId());
    }

    private List<TestResult> buildMixedTestResults(String testId, int count) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(testId);
        List<TestResult> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            TestResult tr = new TestResult();
            tr.setTest(test);
            tr.setSortOrder(i % 3 == 0 ? null : String.valueOf(count - i));
            list.add(tr);
        }
        TestResult first = new TestResult();
        first.setTest(test);
        first.setSortOrder("0");
        list.add(first);
        return list;
    }

    private <T> void assertComparatorContract(List<T> items, Comparator<T> comparator) {
        int sampleSize = Math.min(items.size(), 15);
        for (int i = 0; i < sampleSize; i++) {
            T a = items.get(i);
            assertEquals(0, comparator.compare(a, a));
            for (int j = 0; j < sampleSize; j++) {
                T b = items.get(j);
                int ab = Integer.signum(comparator.compare(a, b));
                int ba = Integer.signum(comparator.compare(b, a));
                assertEquals(-ba, ab);
                for (int k = 0; k < sampleSize; k++) {
                    T c = items.get(k);
                    int bc = Integer.signum(comparator.compare(b, c));
                    int ac = Integer.signum(comparator.compare(a, c));
                    if (ab == 0 && bc == 0) {
                        assertEquals(0, ac);
                    }
                    if (ab > 0 && bc > 0) {
                        assertTrue(ac > 0);
                    }
                    if (ab < 0 && bc < 0) {
                        assertTrue(ac < 0);
                    }
                }
            }
        }
    }
}
