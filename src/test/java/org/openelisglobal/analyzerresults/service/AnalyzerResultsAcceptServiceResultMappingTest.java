package org.openelisglobal.analyzerresults.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analyzerresults.action.beanitems.AnalyzerResultItem;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.test.util.ReflectionTestUtils;

public class AnalyzerResultsAcceptServiceResultMappingTest {

    private TestResultService testResultService;
    private AnalyzerResultsAcceptServiceImpl service;

    @Before
    public void setUp() {
        testResultService = mock(TestResultService.class);
        service = new AnalyzerResultsAcceptServiceImpl(mock(TypeOfSampleService.class));
        ReflectionTestUtils.setField(service, "testResultService", testResultService);
    }

    @Test
    public void resolvesTheDictionaryOptionThatCarriesTheAnswer() {
        TestResult detected = option("638", "1378", "component-mtb");
        TestResult notDetected = option("639", "1379", "component-mtb");

        when(testResultService.getActiveTestResultsByTest("395")).thenReturn(List.of(detected, notDetected));

        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("395");
        item.setComponentId("component-mtb");
        item.setTestResultType("D");
        item.setResult("1379");

        assertEquals("639", service.getTestResultForResult(item).getId());
    }

    @Test
    public void absentTestResultsRemainUnresolved() {
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("missing");
        when(testResultService.getActiveTestResultsByTest("missing")).thenReturn(null);
        assertNull(service.getTestResultForResult(item));
    }

    @Test
    public void emptyTestResultsRemainUnresolved() {
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("empty");
        when(testResultService.getActiveTestResultsByTest("empty")).thenReturn(List.of());
        assertNull(service.getTestResultForResult(item));
    }

    @Test
    public void anAnswerOfAnotherComponentIsNoAnswerOfTheSelectedOne() {
        TestResult selected = option("638", "1378", "component-mtb");
        TestResult otherComponent = option("639", "1379", "component-rif");
        when(testResultService.getActiveTestResultsByTest("395")).thenReturn(List.of(otherComponent, selected));
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("395");
        item.setComponentId("component-mtb");
        item.setTestResultType("D");
        item.setResult("1379");
        assertNull(service.getTestResultForResult(item));
    }

    @Test
    public void textOnATestThatTakesAnswersResolvesToNoAnswer() {
        when(testResultService.getActiveTestResultsByTest("380"))
                .thenReturn(List.of(option("638", "1378", null), option("639", "1379", null)));
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("380");
        item.setTestResultType("A");
        item.setResult("MTB NOT DETECTED");

        assertNull(service.getTestResultForResult(item));
    }

    @Test
    public void aRejectedResultKeepsAnOptionOfItsComponent() {
        when(testResultService.getActiveTestResultsByTest("395")).thenReturn(
                List.of(option("639", "1379", "component-rif"), option("638", "1378", "component-mtb")));
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("395");
        item.setComponentId("component-mtb");
        item.setResult("MTB NOT DETECTED");
        item.setIsRejected(true);

        assertEquals("component-mtb", service.getTestResultForResult(item).getComponentId());
    }

    @Test
    public void aNumberIsNeverReadAsTheIdOfAnAnswer() {
        TestResult number = option("640", "", null);
        number.setTestResultType("N");
        when(testResultService.getActiveTestResultsByTest("395"))
                .thenReturn(List.of(option("638", "1378", null), number));
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("395");
        item.setTestResultType("N");
        item.setResult("1378");

        assertEquals("640", service.getTestResultForResult(item).getId());
    }

    @Test
    public void aNumberOnATestThatTakesOnlyAnswersResolvesToNoOption() {
        when(testResultService.getActiveTestResultsByTest("380")).thenReturn(List.of(option("638", "1378", null)));
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setTestId("380");
        item.setTestResultType("N");
        item.setResult("1378");

        assertNull(service.getTestResultForResult(item));
    }

    private static TestResult option(String id, String value, String componentId) {
        TestResult option = new TestResult();
        option.setId(id);
        option.setValue(value);
        option.setTestResultType("D");
        option.setComponentId(componentId);
        return option;
    }
}
