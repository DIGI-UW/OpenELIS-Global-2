package org.openelisglobal.resultvalidation.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.action.util.ResultValidationItem;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class ResultsValidationRetroCIUtilityTest {

    private Object originalFactory;
    private Object originalConclusionId;
    private Object originalCd4AnalyteId;
    private SampleService sampleService;
    private ResultService resultService;
    private DictionaryService dictionaryService;
    private AnalyteService analyteService;
    private TestService testService;
    private ObservationHistoryTypeService ohTypeService;
    private IStatusService statusService;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalConclusionId = ReflectionTestUtils.getField(ResultsValidationRetroCIUtility.class, "CONCLUSION_ID");
        originalCd4AnalyteId = ReflectionTestUtils.getField(ResultsValidationRetroCIUtility.class,
                "ANALYTE_CD4_CT_GENERATED_ID");

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        statusService = mock(IStatusService.class);
        when(factory.getBean(IStatusService.class)).thenReturn(statusService);
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn("6");
        when(statusService.getStatusID(AnalysisStatus.TechnicalRejected)).thenReturn("7");
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        sampleService = mock(SampleService.class);
        resultService = mock(ResultService.class);
        dictionaryService = mock(DictionaryService.class);
        analyteService = mock(AnalyteService.class);
        testService = mock(TestService.class);
        ohTypeService = mock(ObservationHistoryTypeService.class);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(ResultsValidationRetroCIUtility.class, "CONCLUSION_ID", originalConclusionId);
        ReflectionTestUtils.setField(ResultsValidationRetroCIUtility.class, "ANALYTE_CD4_CT_GENERATED_ID",
                originalCd4AnalyteId);
    }

    @Test
    public void testResultListToELISAAnalysisList_retainsItemsWhoseStringStatusIdIsInStatusList() {
        ResultsValidationRetroCIUtility utility = newUtility();
        ReflectionTestUtils.setField(ResultsValidationRetroCIUtility.class, "CONCLUSION_ID", "99");

        Sample sample = new Sample();
        sample.setAccessionNumber("ACC-001");
        when(sampleService.getSampleByAccessionNumber("ACC-001")).thenReturn(sample);

        Map<String, Boolean> validMap = new HashMap<>();
        validMap.put("ACC-001", Boolean.TRUE);
        ReflectionTestUtils.setField(utility, "accessionToValidMap", validMap);

        Analysis analysis = new Analysis();
        analysis.setId("10");
        analysis.setStatusId("4");

        ResultValidationItem item = new ResultValidationItem();
        item.setAccessionNumber("ACC-001");
        item.setTestName("Murex");
        item.setResultValue("Positive");
        item.setAnalysis(analysis);

        stubFinalResult("Positive");

        List<AnalysisItem> items = utility.testResultListToELISAAnalysisList(List.of(item), List.of("4", "5"));

        assertEquals(1, items.size());
        assertEquals("ACC-001", items.get(0).getAccessionNumber());
        assertEquals("Positive", items.get(0).getFinalResult());
    }

    @Test
    public void testResultListToELISAAnalysisList_excludesItemsWhoseStatusIdIsNotInStatusList() {
        ResultsValidationRetroCIUtility utility = newUtility();
        ReflectionTestUtils.setField(ResultsValidationRetroCIUtility.class, "CONCLUSION_ID", "99");

        Sample sample = new Sample();
        sample.setAccessionNumber("ACC-002");
        when(sampleService.getSampleByAccessionNumber("ACC-002")).thenReturn(sample);

        Map<String, Boolean> validMap = new HashMap<>();
        validMap.put("ACC-002", Boolean.TRUE);
        ReflectionTestUtils.setField(utility, "accessionToValidMap", validMap);

        Analysis analysis = new Analysis();
        analysis.setId("11");
        analysis.setStatusId("9");

        ResultValidationItem item = new ResultValidationItem();
        item.setAccessionNumber("ACC-002");
        item.setTestName("Murex");
        item.setResultValue("Positive");
        item.setAnalysis(analysis);

        stubFinalResult("Positive");

        List<AnalysisItem> items = utility.testResultListToELISAAnalysisList(List.of(item), List.of("4", "5"));

        assertTrue(items.isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void initializeGlobalVariables_keepsNotValidStatusIsolatedPerRequestInstance() {
        Analyte conclusion = new Analyte();
        conclusion.setId("99");
        when(analyteService.getAnalyteByName(any(Analyte.class), any(Boolean.class))).thenReturn(conclusion, null,
                conclusion, null);

        ResultsValidationRetroCIUtility firstRequest = newUtility();
        ResultsValidationRetroCIUtility secondRequest = newUtility();

        ReflectionTestUtils.invokeMethod(firstRequest, "initializeGlobalVariables");
        ReflectionTestUtils.invokeMethod(secondRequest, "initializeGlobalVariables");

        List<String> firstStatuses = (List<String>) ReflectionTestUtils.getField(firstRequest, "notValidStatus");
        List<String> secondStatuses = (List<String>) ReflectionTestUtils.getField(secondRequest, "notValidStatus");
        assertEquals(List.of("6", "7"), firstStatuses);
        assertEquals(List.of("6", "7"), secondStatuses);
    }

    private ResultsValidationRetroCIUtility newUtility() {
        ResultsValidationRetroCIUtility utility = new ResultsValidationRetroCIUtility();
        ReflectionTestUtils.setField(utility, "sampleService", sampleService);
        ReflectionTestUtils.setField(utility, "resultService", resultService);
        ReflectionTestUtils.setField(utility, "dictionaryService", dictionaryService);
        ReflectionTestUtils.setField(utility, "analyteService", analyteService);
        ReflectionTestUtils.setField(utility, "testService", testService);
        ReflectionTestUtils.setField(utility, "ohTypeService", ohTypeService);
        return utility;
    }

    private void stubFinalResult(String dictEntry) {
        Analyte conclusionAnalyte = new Analyte();
        conclusionAnalyte.setId("99");
        Result nonConclusion = new Result();
        nonConclusion.setValue("100");
        Result conclusionResult = new Result();
        conclusionResult.setAnalyte(conclusionAnalyte);
        conclusionResult.setValue("200");
        when(resultService.getResultsByAnalysis(any(Analysis.class)))
                .thenReturn(List.of(nonConclusion, conclusionResult));
        doAnswer(invocation -> {
            Dictionary dict = invocation.getArgument(0);
            dict.setDictEntry(dictEntry);
            return null;
        }).when(dictionaryService).getData(any(Dictionary.class));
    }
}
