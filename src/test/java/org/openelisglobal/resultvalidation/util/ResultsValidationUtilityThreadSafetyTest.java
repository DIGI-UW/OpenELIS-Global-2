package org.openelisglobal.resultvalidation.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analysis.service.AnalysisAnchor;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.RecordStatus;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class ResultsValidationUtilityThreadSafetyTest {

    private Object originalFactory;
    private Object originalFormFields;
    private IStatusService statusService;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalFormFields = ReflectionTestUtils.getField(FormFields.class, "instance");
        statusService = mock(IStatusService.class);
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        doReturn(statusService).when(factory).getBean(IStatusService.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);
        ReflectionTestUtils.setField(FormFields.class, "instance", mock(FormFields.class));
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(FormFields.class, "instance", originalFormFields);
    }

    @Test
    public void sampleReadyForValidation_doesNotThrowNpeAndReflectsUpdatedStatusAcrossCalls() {
        ResultsValidationUtility utility = new ResultsValidationUtility();
        ObservationHistoryService ohService = mock(ObservationHistoryService.class);
        utility.observationHistoryService = ohService;
        utility.SAMPLE_STATUS_OBSERVATION_HISTORY_TYPE_ID = "1";

        Sample sample = new Sample();
        sample.setAccessionNumber("ACC-100");
        ObservationHistory notRegistered = new ObservationHistory();
        notRegistered.setValue("10");
        ObservationHistory registered = new ObservationHistory();
        registered.setValue("20");

        when(statusService.getRecordStatusForID("10")).thenReturn(RecordStatus.NotRegistered);
        when(statusService.getRecordStatusForID("20")).thenReturn(RecordStatus.InitialRegistration);
        when(ohService.getAll(null, sample, "1")).thenReturn(Collections.singletonList(notRegistered),
                Collections.singletonList(registered));

        assertFalse(utility.sampleReadyForValidation(sample));
        assertTrue(utility.sampleReadyForValidation(sample));
    }

    @Test
    public void getGroupedTestsForAnalysisList_deduplicatesRecordStatusWithinSingleCallWithoutNpe() {
        ResultsValidationUtility utility = new ResultsValidationUtility();
        ObservationHistoryService ohService = mock(ObservationHistoryService.class);
        AnalysisAnchorService anchorService = mock(AnalysisAnchorService.class);
        utility.observationHistoryService = ohService;
        utility.analysisAnchorService = anchorService;
        ReflectionTestUtils.setField(utility, "selfValidationPolicy", mock(ResultSelfValidationPolicy.class));
        utility.SAMPLE_STATUS_OBSERVATION_HISTORY_TYPE_ID = "1";

        Sample sample = new Sample();
        sample.setAccessionNumber("ACC-200");
        AnalysisAnchor anchor = new AnalysisAnchor(sample, null);

        Analysis a1 = new Analysis();
        Analysis a2 = new Analysis();
        when(anchorService.resolveAnchor(a1)).thenReturn(anchor);
        when(anchorService.resolveAnchor(a2)).thenReturn(anchor);

        ObservationHistory notRegistered = new ObservationHistory();
        notRegistered.setValue("10");
        when(ohService.getAll(null, sample, "1")).thenReturn(Collections.singletonList(notRegistered));
        when(statusService.getRecordStatusForID("10")).thenReturn(RecordStatus.NotRegistered);

        assertTrue(utility.getGroupedTestsForAnalysisList(Arrays.asList(a1, a2), false).isEmpty());
        verify(ohService, times(1)).getAll(null, sample, "1");
    }

    @Test
    public void getUnitsByTestId_usesConcurrentMapAndHandlesNullUnitOfMeasure() {
        ResultsValidationUtility utility = new ResultsValidationUtility();
        assertTrue(utility.testIdToUnits instanceof ConcurrentHashMap);

        TestService testService = mock(TestService.class);
        utility.testService = testService;

        org.openelisglobal.test.valueholder.Test testWithUom = new org.openelisglobal.test.valueholder.Test();
        UnitOfMeasure uom = new UnitOfMeasure();
        uom.setName("mg/dL");
        testWithUom.setUnitOfMeasure(uom);

        org.openelisglobal.test.valueholder.Test testWithoutUom = new org.openelisglobal.test.valueholder.Test();

        when(testService.getTestById(any(org.openelisglobal.test.valueholder.Test.class))).thenAnswer(inv -> {
            org.openelisglobal.test.valueholder.Test arg = inv.getArgument(0);
            return "1".equals(arg.getId()) ? testWithUom : testWithoutUom;
        });

        assertEquals("mg/dL", utility.getUnitsByTestId("1"));
        assertEquals("", utility.getUnitsByTestId("2"));
        assertEquals("mg/dL", utility.getUnitsByTestId("1"));
        verify(testService, times(2)).getTestById(any(org.openelisglobal.test.valueholder.Test.class));
    }

    @Test
    public void resultsValidationUtility_doesNotStorePerRequestCurrentPatientOrAccessionMapFields() {
        boolean hasCurrentPatientField = Arrays.stream(ResultsValidationUtility.class.getDeclaredFields())
                .anyMatch(f -> "currentPatient".equals(f.getName()));
        boolean hasAccessionMapField = Arrays.stream(ResultsValidationUtility.class.getDeclaredFields())
                .anyMatch(f -> "accessionToValidMap".equals(f.getName()));
        assertFalse("Singleton @Service must not store per-request currentPatient field", hasCurrentPatientField);
        assertFalse("Singleton @Service must not store uninitialized/stale accessionToValidMap field",
                hasAccessionMapField);
    }
}
