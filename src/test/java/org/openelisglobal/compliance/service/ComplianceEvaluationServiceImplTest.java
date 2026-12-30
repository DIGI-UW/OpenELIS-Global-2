package org.openelisglobal.compliance.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.compliance.service.ComplianceEvaluationResult.ParameterResult;
import org.openelisglobal.compliance.valueholder.ComplianceStandard;
import org.openelisglobal.compliance.valueholder.ComplianceStatus;
import org.openelisglobal.compliance.valueholder.ComplianceThreshold;
import org.openelisglobal.compliance.valueholder.ComplianceThresholdValueMap;
import org.openelisglobal.compliance.valueholder.ThresholdType;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO;
import org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.dao.SampleComplianceStandardDAO;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sample.valueholder.SampleComplianceStandard;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.valueholder.TestSection;

@RunWith(MockitoJUnitRunner.class)
public class ComplianceEvaluationServiceImplTest {

    @Mock
    private SampleComplianceStandardDAO sampleComplianceStandardDAO;
    @Mock
    private ComplianceThresholdService complianceThresholdService;
    @Mock
    private SampleItemService sampleItemService;
    @Mock
    private AnalysisService analysisService;
    @Mock
    private ResultService resultService;
    @Mock
    private DictionaryService dictionaryService;
    @Mock
    private IStatusService statusService;
    @Mock
    private MicroCaseAnalysisDAO microCaseAnalysisDAO;
    @Mock
    private PanelItemService panelItemService;

    @InjectMocks
    private ComplianceEvaluationServiceImpl service;

    private static final String FINALIZED = "6";

    private Sample sample;
    private SampleItem sampleItem;
    private Analysis analysis;
    private ComplianceStandard standard;
    private SampleComplianceStandard link;

    @Before
    public void setUp() {
        sample = new Sample();
        sample.setId("1");

        standard = new ComplianceStandard();
        standard.setId("10");

        link = new SampleComplianceStandard();
        link.setSample(sample);
        link.setComplianceStandard(standard);

        sampleItem = new SampleItem();
        sampleItem.setId("100");

        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId("5");

        analysis = new Analysis();
        analysis.setTest(test);
        analysis.setStatusId(FINALIZED);
        lenient().when(statusService.matches(anyString(), eq(AnalysisStatus.Finalized)))
                .thenAnswer(invocation -> FINALIZED.equals(invocation.getArgument(0)));
    }

    private ComplianceThreshold rangeThreshold(String min, String max) {
        ComplianceThreshold t = new ComplianceThreshold();
        t.setParameterCode("pH");
        t.setDisplayName("pH");
        t.setThresholdType(ThresholdType.RANGE);
        t.setMinValue(new BigDecimal(min));
        t.setMaxValue(new BigDecimal(max));
        t.setUnits("");
        return t;
    }

    private ComplianceThreshold threshold(ThresholdType type, String min, String max) {
        ComplianceThreshold t = new ComplianceThreshold();
        t.setParameterCode("Free chlorine");
        t.setDisplayName("Free chlorine");
        t.setThresholdType(type);
        t.setMinValue(min == null ? null : new BigDecimal(min));
        t.setMaxValue(max == null ? null : new BigDecimal(max));
        return t;
    }

    private void givenOneTest(List<ComplianceThreshold> thresholds, String value) {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10")).thenReturn(thresholds);
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue(value)));
    }

    private Result resultWithValue(String value) {
        Result r = new Result();
        r.setValue(value);
        return r;
    }

    // ---- RANGE threshold tests ----

    @Test
    public void rangeThreshold_valueInRange_isCompliant() {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(rangeThreshold("4.5", "8.5")));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("7.0")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNotNull(result);
        assertEquals(ComplianceStatus.COMPLIANT, result.getOverallStatus());
        assertEquals(ComplianceStatus.COMPLIANT, result.getParameterResults().get(0).getStatus());
    }

    @Test
    public void rangeThreshold_valueAtBoundary_isCompliant() {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(rangeThreshold("4.5", "8.5")));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("4.5")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNotNull(result);
        assertEquals(ComplianceStatus.COMPLIANT, result.getOverallStatus());
    }

    @Test
    public void rangeThreshold_valueJustOutside_isNonCompliant() {
        givenOneTest(List.of(rangeThreshold("4.5", "8.5")), "8.8");

        assertEquals("no implicit margin outside a limit", ComplianceStatus.NON_COMPLIANT,
                service.evaluate(sample).getOverallStatus());
    }

    @Test
    public void rangeThreshold_valueBelowMinimum_isNonCompliant() {
        ComplianceThreshold chlorine = rangeThreshold("0.2", "5");
        chlorine.setUnits("mg/L");
        givenOneTest(List.of(chlorine), "0.1");

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertEquals(ComplianceStatus.NON_COMPLIANT, result.getOverallStatus());
        assertEquals("0.2 - 5 mg/L", result.getParameterResults().get(0).getThresholdDisplay());
    }

    @Test
    public void everyLimitOfTheTestIsApplied() {
        givenOneTest(
                List.of(threshold(ThresholdType.MINIMUM, "0.2", null), threshold(ThresholdType.MAXIMUM, null, "5")),
                "7.0");

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertEquals("7.0 meets the minimum but not the maximum", ComplianceStatus.NON_COMPLIANT,
                result.getOverallStatus());
        assertEquals(1, result.getParameterResults().size());
        assertEquals("≥ 0.2; ≤ 5", result.getParameterResults().get(0).getThresholdDisplay());
    }

    @Test
    public void aConfiguredAdvisoryZoneMakesAMissBorderline() {
        List<ComplianceThreshold> withZone = List.of(rangeThreshold("4.5", "8.5"),
                threshold(ThresholdType.BORDERLINE, "8.5", "9.0"));
        givenOneTest(withZone, "8.8");
        assertEquals(ComplianceStatus.BORDERLINE, service.evaluate(sample).getOverallStatus());

        givenOneTest(withZone, "9.5");
        assertEquals(ComplianceStatus.NON_COMPLIANT, service.evaluate(sample).getOverallStatus());

        givenOneTest(withZone, "7.0");
        assertEquals("inside the limits stays compliant", ComplianceStatus.COMPLIANT,
                service.evaluate(sample).getOverallStatus());
    }

    @Test
    public void aDeactivatedThresholdIsNotApplied() {
        ComplianceThreshold retired = threshold(ThresholdType.MAXIMUM, null, "1");
        retired.setIsActive(false);
        givenOneTest(List.of(rangeThreshold("0.2", "5"), retired), "3");

        assertEquals(ComplianceStatus.COMPLIANT, service.evaluate(sample).getOverallStatus());
    }

    @Test
    public void everyLinkedStandardIsEvaluated() {
        ComplianceStandard second = new ComplianceStandard();
        second.setId("11");
        second.setRegulationNumber("PP-2");
        standard.setRegulationNumber("PP-1");
        SampleComplianceStandard secondLink = new SampleComplianceStandard();
        secondLink.setSample(sample);
        secondLink.setComplianceStandard(second);
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link, secondLink));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(rangeThreshold("0.2", "5")));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "11"))
                .thenReturn(List.of(threshold(ThresholdType.MAXIMUM, null, "2")));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("3")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertEquals("compliant with PP-1, not with PP-2", ComplianceStatus.NON_COMPLIANT, result.getOverallStatus());
        assertEquals(List.of("PP-1: 0.2 - 5", "PP-2: ≤ 2"), result.getParameterResults().stream()
                .map(ComplianceEvaluationResult.ParameterResult::getThresholdDisplay).toList());
    }

    @Test
    public void aSelectListResultTakesItsOptionsMappedStatus() {
        ComplianceThreshold selectMap = threshold(ThresholdType.SELECT_MAP, null, null);
        ComplianceThresholdValueMap absent = new ComplianceThresholdValueMap();
        absent.setOptionValue("Absent");
        absent.setComplianceStatus(ComplianceStatus.COMPLIANT);
        ComplianceThresholdValueMap present = new ComplianceThresholdValueMap();
        present.setOptionValue("Present");
        present.setComplianceStatus(ComplianceStatus.NON_COMPLIANT);
        selectMap.setValueMappings(List.of(absent, present));
        Dictionary absentEntry = new Dictionary();
        absentEntry.setDictEntry("Absent");
        Dictionary presentEntry = new Dictionary();
        presentEntry.setDictEntry("Present");
        Dictionary unmappedEntry = new Dictionary();
        unmappedEntry.setDictEntry("Not tested");
        when(dictionaryService.getDictionaryById("301")).thenReturn(absentEntry);
        when(dictionaryService.getDictionaryById("302")).thenReturn(presentEntry);
        when(dictionaryService.getDictionaryById("303")).thenReturn(unmappedEntry);

        givenOneTest(List.of(selectMap), "301");
        assertEquals(ComplianceStatus.COMPLIANT, service.evaluate(sample).getOverallStatus());
        givenOneTest(List.of(selectMap), "302");
        assertEquals(ComplianceStatus.NON_COMPLIANT, service.evaluate(sample).getOverallStatus());
        givenOneTest(List.of(selectMap), "303");
        assertEquals("an unmapped option is left for review", ComplianceStatus.BORDERLINE,
                service.evaluate(sample).getOverallStatus());
    }

    @Test
    public void rangeThreshold_valueFarOutside_isNonCompliant() {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(rangeThreshold("4.5", "8.5")));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("12.0")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNotNull(result);
        assertEquals(ComplianceStatus.NON_COMPLIANT, result.getOverallStatus());
    }

    // ---- MAXIMUM threshold tests ----

    @Test
    public void maximumThreshold_valueBelowMax_isCompliant() {
        ComplianceThreshold t = new ComplianceThreshold();
        t.setParameterCode("Lead");
        t.setDisplayName("Lead (Pb)");
        t.setThresholdType(ThresholdType.MAXIMUM);
        t.setMaxValue(new BigDecimal("0.03"));
        t.setUnits("mg/L");

        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10")).thenReturn(List.of(t));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("0.01")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNotNull(result);
        assertEquals(ComplianceStatus.COMPLIANT, result.getOverallStatus());
    }

    // ---- No standard linked ----

    @Test
    public void noLinkedStandard_returnsNull() {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(Collections.emptyList());

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNull(result);
    }

    // ---- No matching threshold ----

    @Test
    public void noMatchingThreshold_testExcludedFromResults() {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(Collections.emptyList());

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNull(result);
    }

    // ---- Roll-up tests ----

    @Test
    public void rollUp_oneNonCompliantRestCompliant_overallNonCompliant() {
        Analysis analysis2 = new Analysis();
        org.openelisglobal.test.valueholder.Test test2 = new org.openelisglobal.test.valueholder.Test();
        test2.setId("6");
        analysis2.setTest(test2);
        analysis2.setStatusId(FINALIZED);

        ComplianceThreshold t1 = rangeThreshold("4.5", "8.5");
        t1.setParameterCode("pH");

        ComplianceThreshold t2 = new ComplianceThreshold();
        t2.setParameterCode("Lead");
        t2.setDisplayName("Lead");
        t2.setThresholdType(ThresholdType.MAXIMUM);
        t2.setMaxValue(new BigDecimal("0.03"));

        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis, analysis2));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10")).thenReturn(List.of(t1));
        when(complianceThresholdService.getThresholdsByTestAndStandard("6", "10")).thenReturn(List.of(t2));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("7.0")));
        when(resultService.getResultsByAnalysis(analysis2)).thenReturn(List.of(resultWithValue("0.10")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNotNull(result);
        assertEquals(ComplianceStatus.NON_COMPLIANT, result.getOverallStatus());
        assertEquals(2, result.getParameterResults().size());
    }

    @Test
    public void rollUp_oneBorderlineRestCompliant_overallBorderline() {
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(rangeThreshold("4.5", "8.5"), threshold(ThresholdType.BORDERLINE, "8.5", "9.0")));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("8.8")));

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertNotNull(result);
        assertEquals(ComplianceStatus.BORDERLINE, result.getOverallStatus());
    }

    @Test
    public void aResultNotYetValidatedIsNotGraded() {
        analysis.setStatusId("15");
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        lenient().when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(threshold(ThresholdType.RANGE, "0.2", "5")));
        lenient().when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("5.3")));

        assertNull("an edited result waiting for validation is not on the report", service.evaluate(sample));
        verify(resultService, never()).getResultsByAnalysis(analysis);
    }

    @Test
    public void anOrderAwaitsValidationUntilEveryTestThatWasNotCancelledIsFinalized() {
        Analysis validated = analysisWithStatus("6");
        Analysis cancelled = analysisWithStatus("14");
        Analysis notStarted = analysisWithStatus("4");
        when(statusService.matches(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(AnalysisStatus.Finalized)))
                .thenAnswer(invocation -> "6".equals(invocation.getArgument(0)));
        when(statusService.matches(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(AnalysisStatus.Canceled)))
                .thenAnswer(invocation -> "14".equals(invocation.getArgument(0)));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));

        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(validated, cancelled));
        assertFalse("validated, and the cancelled test does not count", service.awaitsValidation(sample));

        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(validated, cancelled, notStarted));
        assertTrue("a test with no result yet holds the order back", service.awaitsValidation(sample));
        assertEquals("the cancelled test is not counted", 2, service.orderedTestCount(sample));
    }

    @Test
    public void aMicrobiologyCaseTestFollowsItsCaseReleaseNotResultValidation() {
        Analysis validated = analysisWithStatus("6");
        Analysis culture = analysisWithStatus("4");
        culture.setId("77");
        when(microCaseAnalysisDAO.getActiveByAnalysisId("77")).thenReturn(new MicroCaseAnalysis());
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(validated, culture));

        assertFalse("a culture is released with its case report, which the certificate checks",
                service.awaitsValidation(sample));
        assertEquals(2, service.orderedTestCount(sample));
    }

    @Test
    public void aMultiSelectResultIsJudgedOnEveryOptionChosen() {
        ComplianceThreshold selectMap = threshold(ThresholdType.SELECT_MAP, null, null);
        ComplianceThresholdValueMap absent = new ComplianceThresholdValueMap();
        absent.setOptionValue("Absent");
        absent.setComplianceStatus(ComplianceStatus.COMPLIANT);
        ComplianceThresholdValueMap present = new ComplianceThresholdValueMap();
        present.setOptionValue("Present");
        present.setComplianceStatus(ComplianceStatus.NON_COMPLIANT);
        selectMap.setValueMappings(List.of(absent, present));
        Dictionary absentEntry = new Dictionary();
        absentEntry.setDictEntry("Absent");
        Dictionary presentEntry = new Dictionary();
        presentEntry.setDictEntry("Present");
        when(dictionaryService.getDictionaryById("301")).thenReturn(absentEntry);
        when(dictionaryService.getDictionaryById("302")).thenReturn(presentEntry);
        givenOneTest(List.of(selectMap), "301");
        Result first = resultWithValue("301");
        first.setResultType("M");
        Result second = resultWithValue("302");
        second.setResultType("M");
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(first, second));
        analysis.getTest().setDescription("Coliforms");

        ComplianceEvaluationResult evaluated = service.evaluate(sample);
        assertEquals(ComplianceStatus.NON_COMPLIANT, evaluated.getOverallStatus());
        assertEquals("Absent, Present", evaluated.getParameterResults().get(0).getResultValue());
        List<EnvironmentalReportRow> rows = service.reportRows(sample);
        assertEquals(1, rows.size());
        assertEquals("Absent, Present", rows.get(0).result());
        assertEquals(ComplianceStatus.NON_COMPLIANT, rows.get(0).status());
    }

    @Test
    public void theQuantityEnteredForAChosenOptionIsNotJudgedAsAnOption() {
        ComplianceThreshold selectMap = threshold(ThresholdType.SELECT_MAP, null, null);
        ComplianceThresholdValueMap absent = new ComplianceThresholdValueMap();
        absent.setOptionValue("Absent");
        absent.setComplianceStatus(ComplianceStatus.COMPLIANT);
        selectMap.setValueMappings(List.of(absent));
        Dictionary absentEntry = new Dictionary();
        absentEntry.setDictEntry("Absent");
        when(dictionaryService.getDictionaryById("301")).thenReturn(absentEntry);
        givenOneTest(List.of(selectMap), "301");
        Result option = resultWithValue("301");
        option.setResultType("M");
        Result quantity = resultWithValue("12");
        quantity.setResultType("A");
        quantity.setParentResult(option);
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(option, quantity));

        ParameterResult judged = service.evaluate(sample).getParameterResults().get(0);
        assertEquals(ComplianceStatus.COMPLIANT, judged.getStatus());
        assertEquals("Absent", judged.getResultValue());
    }

    @Test
    public void aTestRemovedAndAddedBackIsJudgedByTheCopyAddedBack() {
        when(statusService.matches(anyString(), eq(AnalysisStatus.Canceled)))
                .thenAnswer(invocation -> "14".equals(invocation.getArgument(0)));
        Analysis removed = analysisOfTest("5", "14", "1");
        Analysis addedBack = analysisOfTest("5", "4", "0");
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(removed, addedBack));

        assertTrue("the copy added back has no result yet", service.awaitsValidation(sample));
        assertEquals(1, service.orderedTestCount(sample));

        addedBack.setStatusId(FINALIZED);
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(threshold(ThresholdType.RANGE, "0.2", "5")));
        when(resultService.getResultsByAnalysis(addedBack)).thenReturn(List.of(resultWithValue("7")));

        assertFalse(service.awaitsValidation(sample));
        assertEquals(ComplianceStatus.NON_COMPLIANT, service.evaluate(sample).getOverallStatus());
    }

    /**
     * OGC-1757: the report names each sample's tests once, in order, whether or not
     * they have a result yet; a test removed from the order is not named.
     */
    @Test
    public void theRequestedTestsOfEachSampleAreItsLiveTestsNamedOnce() {
        when(statusService.matches(anyString(), eq(AnalysisStatus.Canceled)))
                .thenAnswer(invocation -> "14".equals(invocation.getArgument(0)));
        Analysis ph = analysisOfTest("5", FINALIZED, "0");
        ph.getTest().setDescription("pH");
        Analysis phRepeat = analysisOfTest("5", FINALIZED, "0");
        phRepeat.setTest(ph.getTest());
        Analysis colour = analysisOfTest("6", "15", "0");
        colour.getTest().setDescription("Colour");
        Analysis removed = analysisOfTest("7", "14", "0");
        removed.getTest().setDescription("Odour");
        Analysis lead = analysisOfTest("8", "15", "0");
        lead.getTest().setDescription("Lead");
        sampleItem.setSortOrder("1");
        SampleItem second = new SampleItem();
        second.setId("101");
        second.setSortOrder("2");
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(second, sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(ph, colour, phRepeat, removed));
        when(analysisService.getAnalysesBySampleItem(second)).thenReturn(List.of(lead));

        assertEquals(List.of(new EnvironmentalReportSample("1", null, List.of("pH", "Colour")),
                new EnvironmentalReportSample("2", null, List.of("Lead"))), service.requestedSamples(sample));
    }

    @Test
    public void theOrderIsReceivedWhenItsFirstSampleReachedTheLab() {
        sample.setReceivedTimestamp(java.sql.Timestamp.valueOf("2026-06-10 11:04:00"));
        sampleItem.setReceivedDate(java.sql.Timestamp.valueOf("2026-06-10 11:30:00"));
        SampleItem second = new SampleItem();
        second.setReceivedDate(java.sql.Timestamp.valueOf("2026-06-10 11:05:00"));
        SampleItem notReceived = new SampleItem();
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem, notReceived, second));

        assertEquals(java.sql.Timestamp.valueOf("2026-06-10 11:05:00"), service.receivedAt(sample));
    }

    @Test
    public void withoutASampleReceivedTimeTheOrdersOwnTimeIsUsed() {
        sample.setReceivedTimestamp(java.sql.Timestamp.valueOf("2026-06-10 11:04:00"));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));

        assertEquals(java.sql.Timestamp.valueOf("2026-06-10 11:04:00"), service.receivedAt(sample));
    }

    @Test
    public void aStoredConditionReadsAsItsEntrysLabel() {
        org.openelisglobal.dictionary.valueholder.Dictionary cloudy = org.mockito.Mockito
                .mock(org.openelisglobal.dictionary.valueholder.Dictionary.class);
        when(cloudy.getDictEntry()).thenReturn("Partly Cloudy");
        when(cloudy.getDisplayValue()).thenReturn("Partiellement nuageux");
        org.openelisglobal.dictionary.valueholder.Dictionary sunny = org.mockito.Mockito
                .mock(org.openelisglobal.dictionary.valueholder.Dictionary.class);
        when(sunny.getDictEntry()).thenReturn("Sunny");
        when(dictionaryService.getDictionaryEntrysByCategoryAbbreviation("categoryName", "Env Weather", true))
                .thenReturn(List.of(sunny, cloudy));

        assertEquals("Partiellement nuageux", service.dictionaryLabel("Env Weather", "Partly Cloudy"));
        assertEquals("a value no entry matches prints as stored", "Hail",
                service.dictionaryLabel("Env Weather", "Hail"));
        assertNull(service.dictionaryLabel("Env Weather", null));
    }

    private int nextTestId = 100;

    private Analysis analysisWithStatus(String statusId) {
        return analysisOfTest(String.valueOf(nextTestId++), statusId, "0");
    }

    private Analysis analysisOfTest(String testId, String statusId, String revision) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(testId);
        Analysis a = new Analysis();
        a.setTest(test);
        a.setStatusId(statusId);
        a.setRevision(revision);
        return a;
    }

    @Test
    public void theReportListsEveryValidatedResultAndJudgesOnlyWhatAStandardCovers() {
        standard.setRegulationNumber("PP-1");
        org.openelisglobal.test.valueholder.Test turbidity = new org.openelisglobal.test.valueholder.Test();
        turbidity.setId("6");
        turbidity.setDescription("Turbidity");
        analysis.getTest().setDescription("Free chlorine");
        Analysis chlorine = analysis;
        chlorine.setStatusId("6");
        Analysis turbidityAnalysis = analysisWithStatus("6");
        turbidityAnalysis.setTest(turbidity);
        Analysis pending = analysisWithStatus("15");
        sampleItem.setSortOrder("1");
        when(statusService.matches(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(AnalysisStatus.Finalized)))
                .thenAnswer(invocation -> "6".equals(invocation.getArgument(0)));
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem))
                .thenReturn(List.of(chlorine, turbidityAnalysis, pending));
        ComplianceThreshold limit = rangeThreshold("0.2", "5");
        limit.setUnits("mg/L");
        when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10")).thenReturn(List.of(limit));
        when(complianceThresholdService.getThresholdsByTestAndStandard("6", "10")).thenReturn(List.of());
        when(resultService.getResultsByAnalysis(chlorine)).thenReturn(List.of(resultWithValue("0.1")));
        when(resultService.getResultsByAnalysis(turbidityAnalysis)).thenReturn(List.of(resultWithValue("3")));

        List<EnvironmentalReportRow> rows = service.reportRows(sample);

        assertEquals("the result still waiting for validation is left out", 2, rows.size());
        assertEquals(new EnvironmentalReportRow("1", null, "Free chlorine", "0.1", "mg/L", null, "0.2 - 5 mg/L",
                ComplianceStatus.NON_COMPLIANT), rows.get(0));
        assertEquals("no standard covers it: listed with an empty guideline",
                new EnvironmentalReportRow("1", null, "Turbidity", "3", null, null, null, null), rows.get(1));
    }

    @Test
    public void withoutAStandardTheReportStillListsEveryValidatedResult() {
        analysis.getTest().setDescription("Free chlorine");
        analysis.setStatusId("6");
        when(statusService.matches(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(AnalysisStatus.Finalized))).thenReturn(true);
        when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of());
        when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("0.4")));

        assertEquals(List.of(new EnvironmentalReportRow(null, null, "Free chlorine", "0.4", null, null, null, null)),
                service.reportRows(sample));
    }

    @Test
    public void aQcSampleIsNotJudgedAgainstTheClientsStandard() {
        Analysis control = givenAFieldSampleAndASpikedControl();

        ComplianceEvaluationResult result = service.evaluate(sample);

        assertEquals("the control's spike above the limit does not fail the client's water", ComplianceStatus.COMPLIANT,
                result.getOverallStatus());
        assertEquals(1, result.getParameterResults().size());
        verify(resultService, never()).getResultsByAnalysis(control);
    }

    @Test
    public void aQcSampleIsNotPrintedAmongTheClientsSamples() {
        givenAFieldSampleAndASpikedControl();

        List<EnvironmentalReportRow> rows = service.reportRows(sample);

        assertEquals(1, rows.size());
        assertEquals("7.0", rows.get(0).result());
        assertEquals(List.of("1"),
                service.requestedSamples(sample).stream().map(EnvironmentalReportSample::sampleNumber).toList());
        assertEquals(1, service.orderedTestCount(sample));
    }

    @Test
    public void aQcTestWithoutAResultDoesNotHoldTheClientReportBack() {
        Analysis control = givenAFieldSampleAndASpikedControl();
        control.setStatusId("4");

        assertFalse("QC is not validated on its own; the client's tests are", service.awaitsValidation(sample));
    }

    private Analysis givenAFieldSampleAndASpikedControl() {
        sampleItem.setSortOrder("1");
        SampleItem controlItem = new SampleItem();
        controlItem.setId("101");
        controlItem.setSortOrder("2");
        Analysis control = analysisOfTest("5", FINALIZED, "0");
        org.openelisglobal.qc.valueholder.SampleItemQcProfile profile = new org.openelisglobal.qc.valueholder.SampleItemQcProfile();
        profile.setQcType("CONTROL");
        lenient().when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        lenient().when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem, controlItem));
        lenient().when(sampleItemService.getQcProfile("101")).thenReturn(java.util.Optional.of(profile));
        lenient().when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(List.of(analysis));
        lenient().when(analysisService.getAnalysesBySampleItem(controlItem)).thenReturn(List.of(control));
        lenient().when(complianceThresholdService.getThresholdsByTestAndStandard("5", "10"))
                .thenReturn(List.of(rangeThreshold("4.5", "8.5")));
        lenient().when(resultService.getResultsByAnalysis(analysis)).thenReturn(List.of(resultWithValue("7.0")));
        lenient().when(resultService.getResultsByAnalysis(control)).thenReturn(List.of(resultWithValue("50")));
        return control;
    }

    private static TestSection labUnit(int sortOrder) {
        TestSection section = new TestSection();
        section.setSortOrderInt(sortOrder);
        return section;
    }

    private Analysis placed(String id, String testId, String name, TestSection labUnit, String testSortOrder,
            Panel panel) {
        Analysis placed = analysisOfTest(testId, FINALIZED, "0");
        placed.setId(id);
        placed.getTest().setDescription(name);
        placed.getTest().setSortOrder(testSortOrder);
        placed.setTestSection(labUnit);
        placed.setPanel(panel);
        return placed;
    }

    private void givenTheDatabaseReturns(List<Analysis> analyses) {
        lenient().when(sampleComplianceStandardDAO.getAllForSample("1")).thenReturn(List.of(link));
        lenient().when(sampleItemService.getSampleItemsBySampleId("1")).thenReturn(List.of(sampleItem));
        lenient().when(analysisService.getAnalysesBySampleItem(sampleItem)).thenReturn(analyses);
        lenient().when(complianceThresholdService.getThresholdsByTestAndStandard(anyString(), eq("10")))
                .thenReturn(List.of(rangeThreshold("0", "100")));
        lenient().when(resultService.getResultsByAnalysis(any(Analysis.class)))
                .thenReturn(List.of(resultWithValue("1")));
    }

    private List<String> reportedTests() {
        return service.reportRows(sample).stream().map(EnvironmentalReportRow::parameter).toList();
    }

    private List<String> summaryAnalyses() {
        return service.evaluate(sample).getParameterResults().stream()
                .map(ComplianceEvaluationResult.ParameterResult::getAnalysisId).toList();
    }

    /**
     * OGC-1794: an order's tests are listed by lab unit, then test, whatever order
     * the database returns them in, so 260002CR reads pH, Turbidity, Free residual
     * chlorine, E. coli, and a result saved again does not move its row.
     */
    @Test
    public void theTestsFollowTheLabUnitThenTheTestOrderNotTheDatabaseOrder() {
        TestSection chemistry = labUnit(1);
        TestSection microbiology = labUnit(2);
        Analysis eColi = placed("4738", "8", "E. coli", microbiology, "1", null);
        Analysis ph = placed("4735", "5", "pH", chemistry, "1", null);
        Analysis turbidity = placed("4736", "6", "Turbidity", chemistry, "2", null);
        Analysis chlorine = placed("4737", "7", "Free residual chlorine", chemistry, "3", null);
        List<String> expected = List.of("pH", "Turbidity", "Free residual chlorine", "E. coli");

        givenTheDatabaseReturns(List.of(eColi, ph, turbidity, chlorine));
        assertEquals(expected, reportedTests());
        assertEquals(List.of(new EnvironmentalReportSample(null, null, expected)), service.requestedSamples(sample));
        assertEquals(List.of("4735", "4736", "4737", "4738"), summaryAnalyses());

        givenTheDatabaseReturns(List.of(turbidity, eColi, chlorine, ph));
        assertEquals("a result saved again keeps its row", expected, reportedTests());
        assertEquals(List.of("4735", "4736", "4737", "4738"), summaryAnalyses());
    }

    /**
     * OGC-1794: a panel's tests follow the panel's own order, then the test order
     * where the panel gives none, and come before the lab unit's tests ordered on
     * their own, as on the patient report.
     */
    @Test
    public void aPanelsTestsFollowThePanelsOrder() {
        TestSection waterMicrobiology = labUnit(1);
        Panel coliforms = new Panel();
        coliforms.setId("30");
        coliforms.setSortOrderInt(1);
        Analysis faecal = placed("13", "12", "Faecal coliforms", waterMicrobiology, "1", coliforms);
        Analysis eColi = placed("12", "11", "E. coli", waterMicrobiology, "2", coliforms);
        Analysis total = placed("11", "10", "Total coliforms", waterMicrobiology, "3", coliforms);
        Analysis enterococci = placed("14", "15", "Enterococci", waterMicrobiology, "0", coliforms);
        Analysis ph = placed("10", "5", "pH", waterMicrobiology, "0", null);
        PanelItem first = new PanelItem();
        first.setTest(total.getTest());
        first.setSortOrder("1");
        PanelItem second = new PanelItem();
        second.setTest(eColi.getTest());
        second.setSortOrder("2");
        PanelItem third = new PanelItem();
        third.setTest(faecal.getTest());
        third.setSortOrder("3");
        PanelItem unplaced = new PanelItem();
        unplaced.setTest(enterococci.getTest());
        when(panelItemService.getPanelItemsForPanel("30")).thenReturn(List.of(third, unplaced, first, second));
        givenTheDatabaseReturns(List.of(faecal, ph, enterococci, eColi, total));

        assertEquals(List.of("Total coliforms", "E. coli", "Faecal coliforms", "Enterococci", "pH"), reportedTests());
    }

    /**
     * OGC-1794: two live analyses of one test keep the order they were ordered in.
     */
    @Test
    public void analysesOfTheSameTestFollowTheirIds() {
        TestSection chemistry = labUnit(1);
        Analysis later = placed("21", "5", "pH", chemistry, "1", null);
        Analysis earlier = placed("9", "5", "pH", chemistry, "1", null);
        earlier.setTest(later.getTest());
        givenTheDatabaseReturns(List.of(later, earlier));

        assertEquals(List.of("9", "21"), summaryAnalyses());
    }
}
