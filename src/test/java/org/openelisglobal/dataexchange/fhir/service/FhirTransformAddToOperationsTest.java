package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl.FhirOperations;
import org.openelisglobal.fhir.service.FhirCommonTransformService;
import org.openelisglobal.fhir.service.FhirCommonTransformServiceImpl;
import org.openelisglobal.fhir.service.ObservationTransformService;
import org.openelisglobal.fhir.service.ServiceRequestTransformService;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.result.valueholder.Result;

@RunWith(MockitoJUnitRunner.Silent.class)
public class FhirTransformAddToOperationsTest {

    @Mock
    private AnalysisService analysisService;
    @Mock
    private ServiceRequestTransformService serviceRequestTransformService;
    @Mock
    private ObservationTransformService observationTransformService;
    @Mock
    private IStatusService statusService;
    @Mock
    private FhirPersistanceService fhirPersistanceService;

    @Spy
    private FhirCommonTransformService common = new FhirCommonTransformServiceImpl();

    @InjectMocks
    private FhirTransformServiceImpl fhirTransformService;

    @Before
    public void setUp() {
        when(statusService.matches(any(), any(AnalysisStatus.class))).thenReturn(false);
    }

    @Test
    public void multipleNewServiceRequestsWithoutIdsAreAllRetainedInCreateResources() throws Exception {
        Analysis analysis1 = analysis("101");
        Analysis analysis2 = analysis("102");
        ServiceRequest sr1 = new ServiceRequest();
        ServiceRequest sr2 = new ServiceRequest();
        when(serviceRequestTransformService.transformToServiceRequest(analysis1)).thenReturn(sr1);
        when(serviceRequestTransformService.transformToServiceRequest(analysis2)).thenReturn(sr2);

        fhirTransformService.transformAnalysisByIds(List.of("101", "102"));

        FhirOperations operations = captureOperations();
        assertEquals(2, operations.createResources.size());
        assertFalse(operations.createResources.containsKey("ServiceRequest/null"));
        assertEquals(Set.of("ServiceRequest/1", "ServiceRequest/2"), operations.createResources.keySet());
        assertSame(sr1, operations.createResources.get("ServiceRequest/1"));
        assertSame(sr2, operations.createResources.get("ServiceRequest/2"));
        assertTrue(operations.updateResources.isEmpty());
    }

    @Test
    public void multipleNewObservationsWithoutIdsAreAllRetainedInCreateResources() throws Exception {
        Result result1 = new Result();
        result1.setId("201");
        Result result2 = new Result();
        result2.setId("202");
        Observation obs1 = new Observation();
        Observation obs2 = new Observation();
        when(observationTransformService.transformResultToObservation("201")).thenReturn(obs1);
        when(observationTransformService.transformResultToObservation("202")).thenReturn(obs2);

        ResultsUpdateDataSet dataSet = mock(ResultsUpdateDataSet.class);
        when(dataSet.getNewResults()).thenReturn(List.of(new ResultSet(result1, null, null, null, null, null, false),
                new ResultSet(result2, null, null, null, null, null, false)));
        when(dataSet.getModifiedResults()).thenReturn(Collections.emptyList());
        when(dataSet.getModifiedAnalysis()).thenReturn(Collections.emptyList());

        fhirTransformService.transformPersistResultsEntryFhirObjects(dataSet, Collections.emptyList());

        FhirOperations operations = captureOperations();
        assertEquals(2, operations.createResources.size());
        assertFalse(operations.createResources.containsKey("Observation/null"));
        assertEquals(Set.of("Observation/1", "Observation/2"), operations.createResources.keySet());
        assertSame(obs1, operations.createResources.get("Observation/1"));
        assertSame(obs2, operations.createResources.get("Observation/2"));
        assertTrue(operations.updateResources.isEmpty());
    }

    @Test
    public void mixedNewAndExistingResourcesGoToCreateAndUpdateWithoutCollision() throws Exception {
        String existingId = "0d6c2a41-1399-4a7e-8f0b-3c5d9e1a2b47";
        Analysis analysis1 = analysis("101");
        Analysis analysis2 = analysis("102");
        Analysis analysis3 = analysis("103");
        ServiceRequest sr1 = new ServiceRequest();
        ServiceRequest sr2 = new ServiceRequest();
        ServiceRequest existingSr = new ServiceRequest();
        existingSr.setId(existingId);
        when(serviceRequestTransformService.transformToServiceRequest(analysis1)).thenReturn(sr1);
        when(serviceRequestTransformService.transformToServiceRequest(analysis2)).thenReturn(sr2);
        when(serviceRequestTransformService.transformToServiceRequest(analysis3)).thenReturn(existingSr);

        fhirTransformService.transformAnalysisByIds(List.of("101", "102", "103"));

        FhirOperations operations = captureOperations();
        assertEquals(Set.of("ServiceRequest/1", "ServiceRequest/2"), operations.createResources.keySet());
        assertSame(sr1, operations.createResources.get("ServiceRequest/1"));
        assertSame(sr2, operations.createResources.get("ServiceRequest/2"));
        assertEquals(Set.of("ServiceRequest/" + existingId), operations.updateResources.keySet());
        assertSame(existingSr, operations.updateResources.get("ServiceRequest/" + existingId));
    }

    private Analysis analysis(String id) {
        Analysis analysis = new Analysis();
        analysis.setId(id);
        when(analysisService.get(id)).thenReturn(analysis);
        return analysis;
    }

    private FhirOperations captureOperations() throws Exception {
        ArgumentCaptor<FhirOperations> operations = ArgumentCaptor.forClass(FhirOperations.class);
        verify(fhirPersistanceService).createUpdateFhirResourcesInFhirStore(operations.capture());
        return operations.getValue();
    }
}
