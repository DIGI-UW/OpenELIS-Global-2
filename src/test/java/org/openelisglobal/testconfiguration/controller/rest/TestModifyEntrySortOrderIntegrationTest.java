package org.openelisglobal.testconfiguration.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;

/**
 * The Test Modify page offers each test's dictionary results in their stored
 * sort order. The fixture stores them as 3, blank, 1: a comparator that treats
 * a blank as equal to everything leaves that order untouched.
 */
public class TestModifyEntrySortOrderIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String POSITIVE_SORT_1 = "201";
    private static final String NEGATIVE_SORT_BLANK = "202";
    private static final String INVALID_SORT_3 = "203";

    @Override
    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/test-modify-sort-order.xml");
    }

    @Test
    public void showTestModifyEntry_shouldListDictionaryResultsBySortOrderWithBlanksLast() throws Exception {
        String response = performGet("/rest/TestModifyEntry?testSection=1").andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString();

        List<String> dictionaryIds = JsonPath.read(response, "$.groupedDictionaryList[0][*].id");
        assertEquals(List.of(POSITIVE_SORT_1, INVALID_SORT_3, NEGATIVE_SORT_BLANK), dictionaryIds);
    }
}
