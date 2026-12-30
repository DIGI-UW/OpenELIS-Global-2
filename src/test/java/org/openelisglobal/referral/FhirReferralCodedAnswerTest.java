package org.openelisglobal.referral;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.lang.reflect.Constructor;
import java.util.List;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Type;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.dataexchange.fhir.service.FhirApiWorkFlowServiceImpl;
import org.openelisglobal.dataexchange.fhir.service.FhirApiWorkFlowServiceImpl.ReferralResultsImportObjects;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.referral.fhir.service.FhirReferralService;
import org.openelisglobal.referral.fhir.service.FhirReferralService.UnmatchedAnswerException;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

public class FhirReferralCodedAnswerTest extends BaseWebContextSensitiveTest {

    private static final String ANALYSIS_ID = "9800";
    private static final String ANALYSIS_FHIR_UUID = "5b1d0c55-2b8e-4d3e-9f0b-7f3c2a1e9800";
    private static final String DETECTED = "9901";
    private static final String NOT_DETECTED = "9902";
    private static final String TRACE = "9903";
    private static final String TRACE_ANALYSIS_ID = "9801";
    private static final String TRACE_ANALYSIS_FHIR_UUID = "5b1d0c55-2b8e-4d3e-9f0b-7f3c2a1e9801";
    private static final String LOINC = "http://loinc.org";

    @Autowired
    @Qualifier("fhirReferralServiceImpl")
    private FhirReferralService fhirReferralService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private IStatusService statusService;

    private Object target;
    private Object transformService;
    private Object persistanceService;

    @Before
    public void init() throws Exception {
        target = AopTestUtils.getTargetObject(fhirReferralService);
        transformService = ReflectionTestUtils.getField(target, "fhirTransformService");
        persistanceService = ReflectionTestUtils.getField(target, "fhirPersistanceService");
        ReflectionTestUtils.setField(target, "fhirTransformService", Mockito.mock(FhirTransformService.class));
        ReflectionTestUtils.setField(target, "fhirPersistanceService", Mockito.mock(FhirPersistanceService.class));
        executeDataSetWithStateManagement("testdata/referral-coded-return.xml");
    }

    @After
    public void restore() {
        ReflectionTestUtils.setField(target, "fhirTransformService", transformService);
        ReflectionTestUtils.setField(target, "fhirPersistanceService", persistanceService);
    }

    @Test
    public void aLoincFirstAnswerIsStoredByItsLocalCoding() throws Exception {
        accept(answer("MTB not detected", new Coding(LOINC, "LA11883-8", "Not detected"),
                new Coding("http://openelis-global.org/dictionary", "NOT DETECTED", "NOT DETECTED")));

        assertStored(NOT_DETECTED);
    }

    @Test
    public void aLocalCodingMatchesWhateverItsCase() throws Exception {
        accept(answer(null, new Coding("http://openelis-global.org/dictionary", "Not Detected", null)));

        assertStored(NOT_DETECTED);
    }

    @Test
    public void anAnswerIsMatchedByItsLoincAnswerCode() throws Exception {
        accept(answer(null, new Coding(LOINC, "LA11882-0", "Detected")));

        assertStored(DETECTED);
    }

    @Test
    public void anAnswerIsMatchedByAConfiguredAnswerMapping() throws Exception {
        accept(answer(null, new Coding("http://snomed.info/sct", "260373001", "Detected")));

        assertStored(DETECTED);
    }

    @Test
    public void anUnmatchedAnswerIsRefusedByNameAndTheTestIsNotFinalized() {
        UnmatchedAnswerException refusal = assertThrows(UnmatchedAnswerException.class,
                () -> accept(answer("MTB indeterminate", new Coding(LOINC, "LA11884-6", "Indeterminate"),
                        new Coding("http://openelis-global.org/dictionary", "INDETERMINATE", null))));

        assertEquals("MTB indeterminate (LA11884-6, INDETERMINATE)", refusal.getAnswer());
        Analysis analysis = analysisService.get(ANALYSIS_ID);
        assertEquals(statusService.getStatusID(AnalysisStatus.NotStarted), analysis.getStatusId());
        assertEquals(List.of(), resultService.getResultsByAnalysis(analysis));
    }

    @Test
    public void aLoincTwoAnswersShareDoesNotHideTheAnswerTheLocalCodingNames() throws Exception {
        accept(TRACE_ANALYSIS_FHIR_UUID, answer("MTB detected, trace", new Coding(LOINC, "LA11882-0", "Detected"),
                new Coding("http://openelis-global.org/dictionary", "MTB DETECTED, TRACE", null)));

        assertStored(TRACE_ANALYSIS_ID, TRACE);
    }

    @Test
    public void aLoincTwoAnswersShareIsRefusedWhenNothingElseTellsThemApart() {
        assertThrows(UnmatchedAnswerException.class,
                () -> accept(TRACE_ANALYSIS_FHIR_UUID, answer(null, new Coding(LOINC, "LA11882-0", "Detected"))));

        assertEquals(List.of(), resultService.getResultsByAnalysis(analysisService.get(TRACE_ANALYSIS_ID)));
    }

    @Test
    public void aBroaderMappingDoesNotClaimTheAnswer() throws Exception {
        accept(TRACE_ANALYSIS_FHIR_UUID, answer(null, new Coding("http://snomed.info/sct", "trace-detected", null)));

        assertStored(TRACE_ANALYSIS_ID, TRACE);
    }

    @Test
    public void aReturnWithNoValueIsRefusedAndTheTestIsNotFinalized() {
        UnmatchedAnswerException refusal = assertThrows(UnmatchedAnswerException.class,
                () -> accept(ANALYSIS_FHIR_UUID, null));

        assertEquals("", refusal.getAnswer());
        Analysis analysis = analysisService.get(ANALYSIS_ID);
        assertEquals(statusService.getStatusID(AnalysisStatus.NotStarted), analysis.getStatusId());
        assertEquals(List.of(), resultService.getResultsByAnalysis(analysis));
    }

    @Test
    public void aQuantityReturnedForACodedTestIsNamedInTheRefusal() {
        UnmatchedAnswerException refusal = assertThrows(UnmatchedAnswerException.class,
                () -> accept(ANALYSIS_FHIR_UUID, new Quantity().setValue(12.5).setUnit("mg/L")));

        assertEquals("12.5 mg/L", refusal.getAnswer());
    }

    private static CodeableConcept answer(String text, Coding... codings) {
        return new CodeableConcept().setText(text).setCoding(List.of(codings));
    }

    private void accept(CodeableConcept value) throws Exception {
        accept(ANALYSIS_FHIR_UUID, value);
    }

    private void accept(String analysisFhirUuid, Type value) throws Exception {
        Constructor<ReferralResultsImportObjects> constructor = ReferralResultsImportObjects.class
                .getDeclaredConstructor(FhirApiWorkFlowServiceImpl.class);
        constructor.setAccessible(true);
        ReferralResultsImportObjects returned = constructor.newInstance(new FhirApiWorkFlowServiceImpl());
        returned.originalReferralObjects.serviceRequests = List
                .of((ServiceRequest) new ServiceRequest().setId(analysisFhirUuid));
        returned.originalReferralObjects.task = new Task();
        returned.observations.add(new Observation().setValue(value));
        fhirReferralService.setReferralResult(returned);
    }

    private void assertStored(String dictionaryId) {
        assertStored(ANALYSIS_ID, dictionaryId);
    }

    private void assertStored(String analysisId, String dictionaryId) {
        Analysis analysis = analysisService.get(analysisId);
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), analysis.getStatusId());
        List<Result> results = resultService.getResultsByAnalysis(analysis);
        assertEquals(1, results.size());
        assertEquals(dictionaryId, results.get(0).getValue());
    }
}
