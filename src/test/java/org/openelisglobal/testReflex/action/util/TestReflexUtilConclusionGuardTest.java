package org.openelisglobal.testReflex.action.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.scriptlet.service.ScriptletService;
import org.openelisglobal.scriptlet.valueholder.Scriptlet;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testreflex.action.util.TestReflexBean;
import org.openelisglobal.testreflex.action.util.TestReflexResolver;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.openelisglobal.testreflex.service.TestReflexService;
import org.openelisglobal.testreflex.valueholder.TestReflex;
import org.openelisglobal.testresult.service.TestResultService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class TestReflexUtilConclusionGuardTest {

    private static final String CONCLUSION_ANALYTE_ID = "101";
    private static final String CD4_ANALYTE_ID = "102";
    private static final String CD4_SCRIPTLET_ID = "201";

    private static AutowireCapableBeanFactory previousFactory;
    private static Object previousConclusionAnalyteId;
    private static Object previousCd4Analyte;
    private static Object previousCd4ScriptletId;
    private static Object previousResultService;

    private static ResultService resultService;
    private static TestReflexResolver reflexResolver;
    private static TestReflexUtil testReflexUtil;

    @BeforeClass
    public static void setUpClass() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);

        resultService = mock(ResultService.class);
        reflexResolver = mock(TestReflexResolver.class);
        AnalyteService analyteService = mock(AnalyteService.class);
        ScriptletService scriptletService = mock(ScriptletService.class);
        TestReflexService testReflexService = mock(TestReflexService.class);

        Analyte conclusionAnalyte = new Analyte();
        conclusionAnalyte.setId(CONCLUSION_ANALYTE_ID);
        conclusionAnalyte.setAnalyteName("Conclusion");

        Analyte cd4Analyte = new Analyte();
        cd4Analyte.setId(CD4_ANALYTE_ID);
        cd4Analyte.setAnalyteName("generated CD4 Count");

        when(analyteService.getAnalyteByName(any(Analyte.class), eq(false))).thenAnswer(inv -> {
            Analyte query = inv.getArgument(0);
            return "Conclusion".equals(query.getAnalyteName()) ? conclusionAnalyte : cd4Analyte;
        });

        Scriptlet cd4Scriptlet = new Scriptlet();
        cd4Scriptlet.setId(CD4_SCRIPTLET_ID);
        cd4Scriptlet.setScriptletName("Calculate CD4");
        when(scriptletService.getScriptletByName(any(Scriptlet.class))).thenReturn(cd4Scriptlet);
        when(testReflexService.getAllTestReflexs()).thenReturn(Collections.emptyList());

        when(mockFactory.getBean(ObservationHistoryService.class)).thenReturn(mock(ObservationHistoryService.class));
        when(mockFactory.getBean(ResultService.class)).thenReturn(resultService);
        when(mockFactory.getBean(TestResultService.class)).thenReturn(mock(TestResultService.class));
        when(mockFactory.getBean(AnalysisService.class)).thenReturn(mock(AnalysisService.class));
        when(mockFactory.getBean(TestReflexService.class)).thenReturn(testReflexService);
        when(mockFactory.getBean(RuleResultScope.class)).thenReturn(mock(RuleResultScope.class));
        when(mockFactory.getBean(AnalyteService.class)).thenReturn(analyteService);
        when(mockFactory.getBean(ScriptletService.class)).thenReturn(scriptletService);
        when(mockFactory.getBean(NoteService.class)).thenReturn(mock(NoteService.class));
        when(mockFactory.getBean(TestService.class)).thenReturn(mock(TestService.class));
        when(mockFactory.getBean(TestReflexResolver.class)).thenReturn(reflexResolver);

        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);
        testReflexUtil = new TestReflexUtil();

        // Save and explicitly pin static fields in case TestReflexUtil was already
        // initialized by an earlier test in the same Surefire JVM.
        previousConclusionAnalyteId = ReflectionTestUtils.getField(TestReflexUtil.class, "CONCLUSION_ANAYLETE_ID");
        previousCd4Analyte = ReflectionTestUtils.getField(TestReflexUtil.class, "CD4_ANAYLETE");
        previousCd4ScriptletId = ReflectionTestUtils.getField(TestReflexUtil.class, "CD4_SCRIPTLET_ID");
        previousResultService = ReflectionTestUtils.getField(TestReflexUtil.class, "resultService");

        ReflectionTestUtils.setField(TestReflexUtil.class, "CONCLUSION_ANAYLETE_ID", CONCLUSION_ANALYTE_ID);
        ReflectionTestUtils.setField(TestReflexUtil.class, "CD4_ANAYLETE", cd4Analyte);
        ReflectionTestUtils.setField(TestReflexUtil.class, "CD4_SCRIPTLET_ID", CD4_SCRIPTLET_ID);
        ReflectionTestUtils.setField(TestReflexUtil.class, "resultService", resultService);
        ReflectionTestUtils.setField(testReflexUtil, "reflexResolver", reflexResolver);
    }

    @AfterClass
    public static void tearDownClass() {
        ReflectionTestUtils.setField(TestReflexUtil.class, "CONCLUSION_ANAYLETE_ID", previousConclusionAnalyteId);
        ReflectionTestUtils.setField(TestReflexUtil.class, "CD4_ANAYLETE", previousCd4Analyte);
        ReflectionTestUtils.setField(TestReflexUtil.class, "CD4_SCRIPTLET_ID", previousCd4ScriptletId);
        ReflectionTestUtils.setField(TestReflexUtil.class, "resultService", previousResultService);
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Before
    public void resetMocks() {
        reset(resultService, reflexResolver);
    }

    private static TestReflexBean beanWithAnalyte(Sample sample, String analyteId) {
        Analyte analyte = new Analyte();
        analyte.setId(analyteId);
        Result result = new Result();
        result.setAnalyte(analyte);
        TestReflexBean bean = new TestReflexBean();
        bean.setSample(sample);
        bean.setResult(result);
        return bean;
    }

    @Test
    public void noConclusionInModifiedResult_returnsFalseWhenConclusionPresent() {
        Sample sample = new Sample();
        sample.setId("1");
        TestReflexBean normal = beanWithAnalyte(sample, "999");
        TestReflexBean conclusion = beanWithAnalyte(sample, CONCLUSION_ANALYTE_ID);

        assertFalse(testReflexUtil.noConclusionInModifiedResult(List.of(normal, conclusion)));
    }

    @Test
    public void noConclusionInModifiedResult_returnsFalseWhenCd4ConclusionPresent() {
        Sample sample = new Sample();
        sample.setId("1");
        TestReflexBean cd4 = beanWithAnalyte(sample, CD4_ANALYTE_ID);

        assertFalse(testReflexUtil.noConclusionInModifiedResult(List.of(cd4)));
    }

    @Test
    public void noConclusionInModifiedResult_returnsTrueWhenNoConclusionPresent() {
        Sample sample = new Sample();
        sample.setId("1");
        TestReflexBean normal = beanWithAnalyte(sample, "999");

        assertTrue(testReflexUtil.noConclusionInModifiedResult(List.of(normal)));
    }

    @Test
    public void updateModifiedReflexes_skipsRecalculationWhenModifiedResultsIncludeConclusion() {
        Sample sample = new Sample();
        sample.setId("1");
        TestReflexBean trigger = beanWithAnalyte(sample, "999");
        TestReflexBean userEditedCd4 = beanWithAnalyte(sample, CD4_ANALYTE_ID);

        Scriptlet scriptlet = new Scriptlet();
        scriptlet.setId(CD4_SCRIPTLET_ID);
        TestReflex scriptletReflex = new TestReflex();
        scriptletReflex.setActionScriptlet(scriptlet);

        when(reflexResolver.getTestReflexesForResult(trigger.getResult())).thenReturn(List.of(scriptletReflex));
        when(reflexResolver.getTestReflexesForResult(userEditedCd4.getResult())).thenReturn(Collections.emptyList());

        testReflexUtil.updateModifiedReflexes(List.of(trigger, userEditedCd4), "1");

        verify(resultService, never()).getResultsForSample(any(Sample.class));
        verify(resultService, never()).update(any(Result.class));
        verify(resultService, never()).insert(any(Result.class));
    }
}
