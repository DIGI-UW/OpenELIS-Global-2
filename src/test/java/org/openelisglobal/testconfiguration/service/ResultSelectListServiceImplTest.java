package org.openelisglobal.testconfiguration.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;

@RunWith(MockitoJUnitRunner.class)
public class ResultSelectListServiceImplTest {

    @Mock
    private DictionaryService dictionaryService;

    @Mock
    private TestResultService resultService;

    @InjectMocks
    private ResultSelectListServiceImpl service;

    @Before
    public void setUp() {
        // Dependencies are injected by MockitoJUnitRunner.
    }

    @Test
    public void getTestSelectDictionary_includesSingleDictionaryTest() {
        TestResult tr = testResult("10", "D", "201");
        when(resultService.getAllSortedTestResults()).thenReturn(Collections.singletonList(tr));
        when(dictionaryService.getDictionaryById("201")).thenReturn(dictionary("201", "Positive"));

        Map<String, List<IdValuePair>> result = service.getTestSelectDictionary();

        assertEquals(1, result.size());
        assertTrue(result.containsKey("10"));
        assertEquals(1, result.get("10").size());
        assertEquals("201", result.get("10").get(0).getId());
        assertEquals("Positive", result.get("10").get(0).getValue());
    }

    @Test
    public void getTestSelectDictionary_includesFinalTestAndPreservesOptionOrder() {
        List<TestResult> rows = Arrays.asList(testResult("1", "D", "201"), testResult("1", "D", "202"),
                testResult("2", "N", "100"), testResult("3", "M", "203"), testResult("3", "C", "204"));
        when(resultService.getAllSortedTestResults()).thenReturn(rows);
        when(dictionaryService.getDictionaryById("201")).thenReturn(dictionary("201", "Negative"));
        when(dictionaryService.getDictionaryById("202")).thenReturn(dictionary("202", "Positive"));
        when(dictionaryService.getDictionaryById("203")).thenReturn(dictionary("203", "Trace"));
        when(dictionaryService.getDictionaryById("204")).thenReturn(dictionary("204", "Strong"));

        Map<String, List<IdValuePair>> result = service.getTestSelectDictionary();

        assertEquals(2, result.size());
        assertFalse(result.containsKey("2"));

        List<IdValuePair> test1Options = result.get("1");
        assertEquals(2, test1Options.size());
        assertEquals("201", test1Options.get(0).getId());
        assertEquals("Negative", test1Options.get(0).getValue());
        assertEquals("202", test1Options.get(1).getId());
        assertEquals("Positive", test1Options.get(1).getValue());

        List<IdValuePair> test3Options = result.get("3");
        assertEquals(2, test3Options.size());
        assertEquals("203", test3Options.get(0).getId());
        assertEquals("Trace", test3Options.get(0).getValue());
        assertEquals("204", test3Options.get(1).getId());
        assertEquals("Strong", test3Options.get(1).getValue());
    }

    @Test
    public void getTestSelectDictionary_skipsBlankAndMissingDictionaryIds() {
        List<TestResult> rows = Arrays.asList(testResult("5", "D", null), testResult("5", "D", ""),
                testResult("5", "D", "999"), testResult("5", "D", "205"));
        when(resultService.getAllSortedTestResults()).thenReturn(rows);
        when(dictionaryService.getDictionaryById("999")).thenReturn(null);
        when(dictionaryService.getDictionaryById("205")).thenReturn(dictionary("205", "Indeterminate"));

        Map<String, List<IdValuePair>> result = service.getTestSelectDictionary();

        assertEquals(1, result.size());
        assertEquals(1, result.get("5").size());
        assertEquals("205", result.get("5").get(0).getId());
        assertEquals("Indeterminate", result.get("5").get(0).getValue());
        verify(dictionaryService, never()).getDictionaryById("");
        verify(dictionaryService, never()).getDictionaryById(null);
    }

    private static TestResult testResult(String testId, String resultType, String value) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(testId);
        TestResult tr = new TestResult();
        tr.setTest(test);
        tr.setTestResultType(resultType);
        tr.setValue(value);
        return tr;
    }

    private static Dictionary dictionary(String id, String entry) {
        Dictionary dict = new Dictionary();
        dict.setId(id);
        dict.setDictEntry(entry);
        return dict;
    }
}
