package org.openelisglobal.common.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.hibernate.LazyInitializationException;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class ResultSaveServiceDeletableSortTest {

    private static Object originalFactory;

    @BeforeClass
    public static void setUpClass() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        if (originalFactory == null) {
            ReflectionTestUtils.setField(SpringContext.class, "factory", mock(AutowireCapableBeanFactory.class));
        }
    }

    @AfterClass
    public static void tearDownClass() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
    }

    @Test
    public void sortDeletableResults_placesChildrenBeforeParentsRegardlessOfInputOrder() {
        Result parent = result("1", null);
        Result child = result("2", result("1", null));
        Result grandchild = result("3", result("2", null));

        List<Result> items = new ArrayList<>(Arrays.asList(parent, child, grandchild));
        ResultSaveService.sortDeletableResults(items);

        assertTrue(items.indexOf(grandchild) < items.indexOf(child));
        assertTrue(items.indexOf(child) < items.indexOf(parent));
    }

    @Test
    public void sortDeletableResults_handlesNullIdsWithoutNpe() {
        Result rootWithoutId = result(null, null);
        Result parent = result("10", null);
        Result child = result(null, parent);

        List<Result> items = new ArrayList<>(Arrays.asList(rootWithoutId, parent, child));
        ResultSaveService.sortDeletableResults(items);

        assertEquals(3, items.size());
        assertTrue(items.indexOf(child) < items.indexOf(parent));
    }

    @Test
    public void sortDeletableResults_satisfiesTimSortContractOnLargeInterleavedList() {
        List<Result> items = new ArrayList<>();
        List<Result> parents = new ArrayList<>();
        List<Result> children = new ArrayList<>();

        for (int i = 0; i < 40; i++) {
            Result parent = result("p-" + i, null);
            Result child = result("c-" + i, result("p-" + i, null));
            Result unrelated = result("u-" + i, null);
            parents.add(parent);
            children.add(child);
            if (i % 2 == 0) {
                items.add(parent);
                items.add(unrelated);
                items.add(child);
            } else {
                items.add(child);
                items.add(parent);
                items.add(unrelated);
            }
        }

        ResultSaveService.sortDeletableResults(items);

        for (int i = 0; i < 40; i++) {
            assertTrue("Child should be deleted before its parent for index " + i,
                    items.indexOf(children.get(i)) < items.indexOf(parents.get(i)));
        }
    }

    @Test
    public void sortDeletableResults_handlesCyclicParentReferencesSafely() {
        Result a = result("a", null);
        Result b = result("b", a);
        a.setParentResult(b);

        List<Result> items = new ArrayList<>(Arrays.asList(a, b));
        ResultSaveService.sortDeletableResults(items);

        assertEquals(2, items.size());
    }

    @Test
    public void sortDeletableResults_doesNotReadTheParentOfAResultThatIsNotBeingDeleted() {
        Result notDeleted = new Result() {
            @Override
            public Result getParentResult() {
                throw new LazyInitializationException("could not initialize proxy - no Session");
            }
        };
        notDeleted.setId("kept");
        Result parent = result("p", null);
        Result child = result("c", parent);
        Result childOfKept = result("k", notDeleted);

        List<Result> items = new ArrayList<>(Arrays.asList(parent, childOfKept, child));
        ResultSaveService.sortDeletableResults(items);

        assertEquals(3, items.size());
        assertTrue(items.indexOf(child) < items.indexOf(parent));
    }

    private Result result(String id, Result parent) {
        Result r = new Result();
        r.setId(id);
        r.setParentResult(parent);
        return r;
    }
}
