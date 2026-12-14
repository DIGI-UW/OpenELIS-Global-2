package org.openelisglobal.eqa.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ITransaction;
import ca.uhn.fhir.rest.gclient.ITransactionTyped;
import ca.uhn.fhir.rest.server.exceptions.ResourceVersionConflictException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Resource;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;

/**
 * A cycle submission reaches the provider's hub before this laboratory's own
 * store. The local store forwards new Observations and DiagnosticReports to the
 * consolidated server, which in an SHR deployment is that same hub: written
 * locally first, the forward and the direct push created the same resources at
 * once, the hub refused one of them (HTTP 409), and the reviewer was told the
 * provider could not be reached although it held the results (OGC-1239).
 */
@RunWith(MockitoJUnitRunner.class)
public class EQAFhirSubmissionRemotePushTest {

    private static final String LOCAL_STORE = "https://fhir.openelis.org:8443/fhir/";
    private static final String HUB = "http://shr.example.org/fhir/";

    @Mock
    private FhirPersistanceService fhirPersistanceService;

    @Mock
    private FhirConfig fhirConfig;

    @Mock
    private FhirUtil fhirUtil;

    @InjectMocks
    private EQAFhirSubmissionServiceImpl submissionService;

    private EQAFhirSubmissionServiceImpl service;
    private ITransactionTyped<Bundle> hubTransaction;
    private final List<String> writes = new ArrayList<>();

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() throws FhirLocalPersistingException {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn(LOCAL_STORE);
        when(fhirConfig.getRemoteStorePaths()).thenReturn(new String[] { LOCAL_STORE, HUB });

        IGenericClient hub = mock(IGenericClient.class);
        ITransaction transaction = mock(ITransaction.class);
        hubTransaction = mock(ITransactionTyped.class);
        lenient().when(fhirUtil.getFhirClient(HUB)).thenReturn(hub);
        lenient().when(hub.transaction()).thenReturn(transaction);
        lenient().when(transaction.withBundle(any(Bundle.class))).thenReturn(hubTransaction);
        lenient().when(hubTransaction.execute()).thenAnswer(call -> {
            writes.add("hub");
            return new Bundle();
        });
        when(fhirPersistanceService.createFhirResourcesInFhirStore(anyMap())).thenAnswer(call -> {
            writes.add("local");
            return new Bundle();
        });

        Observation observation = new Observation();
        observation.setId("eqa-observation-1");
        Map<String, Resource> resources = Map.of(observation.getId(), observation);
        service = spy(submissionService);
        doReturn(resources).when(service).participantSubmissionResources(8L, 11L);
    }

    @Test
    public void theHubHoldsTheSubmissionBeforeTheLocalStoreForwardsIt() {
        assertTrue(service.submitCycleViaFhir(8L, 11L));

        assertEquals(List.of("hub", "local"), writes);
    }

    @Test
    public void aHubThatRefusesFailsTheAttemptAndTheLocalStoreStillHoldsIt() {
        doAnswer(call -> {
            writes.add("hub refused");
            throw new ResourceVersionConflictException("HTTP 409");
        }).when(hubTransaction).execute();

        assertFalse(service.submitCycleViaFhir(8L, 11L));

        assertEquals(List.of("hub refused", "local"), writes);
    }

    @Test
    public void aLabWithNoHubKeepsTheSubmissionInItsOwnStore() {
        when(fhirConfig.getRemoteStorePaths()).thenReturn(null);

        assertTrue(service.submitCycleViaFhir(8L, 11L));

        assertEquals(List.of("local"), writes);
    }

    @Test
    public void aRemoteListNamingOnlyThisLabsStoreSendsNothingElsewhere() {
        when(fhirConfig.getRemoteStorePaths()).thenReturn(new String[] { LOCAL_STORE, " " });

        assertTrue(service.submitCycleViaFhir(8L, 11L));

        assertEquals(List.of("local"), writes);
    }

    @Test
    public void aLocalStoreThatFailsFailsTheAttempt() throws FhirLocalPersistingException {
        doThrow(new FhirLocalPersistingException(new RuntimeException("store down"))).when(fhirPersistanceService)
                .createFhirResourcesInFhirStore(anyMap());

        assertFalse(service.submitCycleViaFhir(8L, 11L));
    }
}
