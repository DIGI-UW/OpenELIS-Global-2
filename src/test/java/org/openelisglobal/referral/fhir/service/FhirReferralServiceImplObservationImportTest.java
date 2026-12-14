package org.openelisglobal.referral.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.Task;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.service.FhirApiWorkFlowServiceImpl;
import org.openelisglobal.dataexchange.fhir.service.FhirApiWorkFlowServiceImpl.ReferralResultsImportObjects;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.referral.service.ReferralResultService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.service.ReferralSetService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

public class FhirReferralServiceImplObservationImportTest {

    private Object originalFactory;
    private Object originalMessageUtil;
    private FhirReferralServiceImpl service;
    private AnalysisService analysisService;
    private ResultService resultService;
    private ReferralService referralService;
    private ReferralResultService referralResultService;
    private ReferralSetService referralSetService;
    private ResultValidationService resultValidationService;
    private FhirTransformService fhirTransformService;
    private FhirPersistanceService fhirPersistanceService;
    private TestService testService;
    private TestResultService testResultService;
    private DictionaryService dictionaryService;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        IStatusService statusService = mock(IStatusService.class);
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn("6");
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(any(org.openelisglobal.common.util.ConfigurationProperties.Property.class)))
                .thenReturn("en");
        doReturn(statusService).when(factory).getBean(IStatusService.class);
        doReturn(configProps).when(factory).getBean(DefaultConfigurationProperties.class);
        doReturn(mock(NoteService.class)).when(factory).getBean(NoteService.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        ReloadableResourceBundleMessageSource messageSource = new ReloadableResourceBundleMessageSource();
        messageSource.setBasename("classpath:languages/message");
        messageSource.setDefaultEncoding("UTF-8");
        messageSource.setUseCodeAsDefaultMessage(true);
        MessageUtil.setMessageSource(messageSource);

        service = new FhirReferralServiceImpl();
        analysisService = mock(AnalysisService.class);
        resultService = mock(ResultService.class);
        referralService = mock(ReferralService.class);
        referralResultService = mock(ReferralResultService.class);
        referralSetService = mock(ReferralSetService.class);
        resultValidationService = mock(ResultValidationService.class);
        fhirTransformService = mock(FhirTransformService.class);
        fhirPersistanceService = mock(FhirPersistanceService.class);
        testService = mock(TestService.class);
        testResultService = mock(TestResultService.class);
        dictionaryService = mock(DictionaryService.class);

        ReflectionTestUtils.setField(service, "analysisService", analysisService);
        ReflectionTestUtils.setField(service, "resultService", resultService);
        ReflectionTestUtils.setField(service, "referralService", referralService);
        ReflectionTestUtils.setField(service, "referralResultService", referralResultService);
        ReflectionTestUtils.setField(service, "referralSetService", referralSetService);
        ReflectionTestUtils.setField(service, "resultValidationService", resultValidationService);
        ReflectionTestUtils.setField(service, "fhirTransformService", fhirTransformService);
        ReflectionTestUtils.setField(service, "fhirPersistanceService", fhirPersistanceService);
        ReflectionTestUtils.setField(service, "testService", testService);
        ReflectionTestUtils.setField(service, "testResultService", testResultService);
        ReflectionTestUtils.setField(service, "dictionaryService", dictionaryService);
        ReflectionTestUtils.setField(service, "resultLimitService", mock(ResultLimitService.class));
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessageUtil);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void setReferralResult_multipleObservationsWithSingleExistingResult_createsDistinctResultsAndDeletesOldOnce() {
        UUID srUuid = UUID.randomUUID();
        Analysis analysis = buildAnalysis("10", "ACC-500");
        Result existingResult = new Result();
        existingResult.setId("100");
        existingResult.setResultType("M");

        when(analysisService.getMatch("fhirUuid", srUuid)).thenReturn(Optional.of(analysis));
        when(analysisService.getTest(analysis)).thenReturn(analysis.getTest());
        Referral referral = new Referral();
        referral.setId("R1");
        when(referralService.getReferralByAnalysisId("10")).thenReturn(referral);
        when(referralResultService.getReferralResultsForReferral("R1")).thenReturn(Collections.emptyList());
        when(resultService.getResultsByAnalysis(analysis))
                .thenReturn(new ArrayList<>(Collections.singletonList(existingResult)));
        when(testService.getResultType(analysis.getTest())).thenReturn("M");

        TestResult trA = new TestResult();
        trA.setValue("1");
        TestResult trB = new TestResult();
        trB.setValue("2");
        when(testResultService.getAllActiveTestResultsPerTest(analysis.getTest())).thenReturn(Arrays.asList(trA, trB));

        Dictionary dictA = dictionary("1", "OptionA");
        Dictionary dictB = dictionary("2", "OptionB");
        when(dictionaryService.get("1")).thenReturn(dictA);
        when(dictionaryService.get("2")).thenReturn(dictB);

        ReferralResultsImportObjects importObjects = new FhirApiWorkFlowServiceImpl().new ReferralResultsImportObjects();
        ServiceRequest sr = new ServiceRequest();
        sr.setId(srUuid.toString());
        importObjects.originalReferralObjects.serviceRequests = Collections.singletonList(sr);
        importObjects.originalReferralObjects.task = new Task();
        importObjects.observations = Arrays.asList(codeableObservation("OptionA"), codeableObservation("OptionB"));

        service.setReferralResult(importObjects);

        verify(resultService, times(1)).delete(existingResult);

        ArgumentCaptor<ArrayList<Result>> resultCaptor = ArgumentCaptor.forClass(ArrayList.class);
        verify(resultValidationService).persistdata(anyList(), anyList(), resultCaptor.capture(), anyList(), any(),
                any(), any(), anyList(), eq("1"));
        List<Result> persisted = resultCaptor.getValue();
        assertEquals(2, persisted.size());
        assertNotSame(persisted.get(0), persisted.get(1));
        assertEquals("1", persisted.get(0).getValue());
        assertEquals("2", persisted.get(1).getValue());
    }

    @Test
    public void getResultFromObservation_dictionaryResultAcceptsStringTypeAndNullValueWithoutCrash() {
        Analysis analysis = buildAnalysis("20", "ACC-600");
        when(analysisService.getTest(analysis)).thenReturn(analysis.getTest());
        when(testService.getResultType(analysis.getTest())).thenReturn("D");

        TestResult tr = new TestResult();
        tr.setValue("5");
        when(testResultService.getAllActiveTestResultsPerTest(analysis.getTest()))
                .thenReturn(Collections.singletonList(tr));
        when(dictionaryService.get("5")).thenReturn(dictionary("5", "Positive"));

        Observation stringObs = new Observation();
        stringObs.setValue(new StringType("Positive"));
        Result fromString = service.getResultFromObservation(stringObs, null, analysis);
        assertEquals("5", fromString.getValue());

        Observation nullObs = new Observation();
        Result fromNull = service.getResultFromObservation(nullObs, null, analysis);
        assertNull(fromNull.getValue());
    }

    private Analysis buildAnalysis(String id, String accession) {
        Sample sample = new Sample();
        sample.setAccessionNumber(accession);
        SampleItem item = new SampleItem();
        item.setSample(sample);
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId("T1");
        Analysis analysis = new Analysis();
        analysis.setId(id);
        analysis.setSampleItem(item);
        analysis.setTest(test);
        return analysis;
    }

    private Dictionary dictionary(String id, String entry) {
        Dictionary d = new Dictionary();
        d.setId(id);
        d.setDictEntry(entry);
        return d;
    }

    private Observation codeableObservation(String code) {
        Observation obs = new Observation();
        obs.setValue(new CodeableConcept().addCoding(new Coding().setCode(code)));
        return obs;
    }
}
