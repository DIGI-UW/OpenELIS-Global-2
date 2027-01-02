package org.openelisglobal.referral;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.client.exceptions.FhirClientConnectionException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.referral.fhir.service.FhirReferralServiceImpl;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralStatus;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1802: a referral whose electronic hand-off did not reach a configured
 * FHIR store is kept as not sent, so that it is listed as such and sent again;
 * one that reached the store, or a site with no store at all, is not. Driven
 * against the implementation with stubbed collaborators, as AppTestConfig
 * replaces the real bean in Spring-context tests.
 */
public class FhirReferralServiceImplSendStateTest {

    private static final String STORE = "https://fhir.openelis.org:8443/fhir/";

    private FhirReferralServiceImpl service;
    private FhirPersistanceService fhirPersistanceService;
    private FhirTransformService fhirTransformService;
    private ReferralService referralService;
    private FhirConfig fhirConfig;
    private SampleHumanService sampleHumanService;
    private Organization lab;
    private Sample sample;
    private Analysis analysis;

    @Before
    public void setUp() throws Exception {
        service = new FhirReferralServiceImpl();
        fhirPersistanceService = mock(FhirPersistanceService.class);
        fhirTransformService = mock(FhirTransformService.class);
        referralService = mock(ReferralService.class);
        fhirConfig = mock(FhirConfig.class);
        OrganizationService organizationService = mock(OrganizationService.class);
        SampleService sampleService = mock(SampleService.class);
        sampleHumanService = mock(SampleHumanService.class);
        AnalysisService analysisService = mock(AnalysisService.class);
        ReflectionTestUtils.setField(service, "fhirPersistanceService", fhirPersistanceService);
        ReflectionTestUtils.setField(service, "fhirTransformService", fhirTransformService);
        ReflectionTestUtils.setField(service, "organizationService", organizationService);
        ReflectionTestUtils.setField(service, "sampleService", sampleService);
        ReflectionTestUtils.setField(service, "sampleHumanService", sampleHumanService);
        ReflectionTestUtils.setField(service, "analysisService", analysisService);
        ReflectionTestUtils.setField(service, "referralService", referralService);
        ReflectionTestUtils.setField(service, "fhirConfig", fhirConfig);

        when(fhirConfig.getLocalFhirStorePath()).thenReturn(STORE);
        when(fhirConfig.getOeFhirSystem()).thenReturn("https://fhir.example/oe");
        when(fhirConfig.getRemoteStoreIdentifier()).thenReturn(Collections.<String>emptyList());
        when(fhirTransformService.createReferenceFor(any(org.hl7.fhir.r4.model.Organization.class)))
                .thenReturn(new Reference("Organization/1"));
        when(fhirTransformService.createReferenceFor(any(ServiceRequest.class)))
                .thenReturn(new Reference("ServiceRequest/1"));

        lab = new Organization();
        lab.setId("9000201");
        lab.setOrganizationName("Queen Mary Reference Lab");
        lab.setFhirUuid(UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd"));
        when(organizationService.get(lab.getId())).thenReturn(lab);

        sample = new Sample();
        sample.setId("8901");
        sample.setAccessionNumber("DEV01260000000008901");
        sample.setDomain("E");
        when(sampleService.get(sample.getId())).thenReturn(sample);

        analysis = new Analysis();
        analysis.setId("8902");
        analysis.setFhirUuid(UUID.randomUUID());
        SampleItem tube = new SampleItem();
        tube.setSample(sample);
        analysis.setSampleItem(tube);
        Analysis stored = new Analysis();
        stored.setId(analysis.getId());
        stored.setFhirUuid(analysis.getFhirUuid());
        when(analysisService.get(analysis.getId())).thenReturn(stored);
        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(analysis.getFhirUuidAsString());
        when(fhirPersistanceService.getServiceRequestByAnalysisUuid(anyString()))
                .thenReturn(Optional.of(serviceRequest));
        when(fhirTransformService.transformToServiceRequest(anyString())).thenReturn(serviceRequest);
    }

    @Test
    public void aReferralTheStoreCannotReachIsKeptAsNotSent() throws Exception {
        storeUnreachable();
        Referral referral = referral(false);

        boolean sent = service.sendReferral(referral);

        assertFalse(sent);
        verify(referralService).markFhirSendPending(referral.getId(), true);
        verify(fhirPersistanceService, never()).updateFhirResourcesInFhirStore(any());
    }

    @Test
    public void aReferralWhoseTaskTheStoreDidNotTakeIsKeptAsNotSent() throws Exception {
        storeHoldsTheLab();
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any()))
                .thenThrow(new FhirLocalPersistingException(new FhirClientConnectionException("Connection refused")));
        Referral referral = referral(false);

        boolean sent = service.sendReferral(referral);

        assertFalse(sent);
        verify(referralService).markFhirSendPending(referral.getId(), true);
    }

    /**
     * The outcome is recorded whatever the referral in hand says: the Referred Out
     * edit path sends a copy of the referral that may not carry the stored flag.
     */
    @Test
    public void aReferralTheStoreTookIsRecordedAsSent() throws Exception {
        storeHoldsTheLab();
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());
        Referral referral = referral(false);

        boolean sent = service.sendReferral(referral);

        assertTrue(sent);
        verify(fhirPersistanceService).updateFhirResourcesInFhirStore(any());
        verify(referralService).markFhirSendPending(referral.getId(), false);
    }

    @Test
    public void aReferralKeptAsNotSentIsClearedOnceTheStoreTakesIt() throws Exception {
        storeHoldsTheLab();
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());
        Referral referral = referral(true);

        boolean sent = service.sendReferral(referral);

        assertTrue(sent);
        verify(referralService).markFhirSendPending(referral.getId(), false);
    }

    @Test
    public void aSiteWithNoStoreHasNothingToSendAndKeepsNothingAsNotSent() throws Exception {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("");
        Referral referral = referral(false);

        boolean sent = service.sendReferral(referral);

        assertTrue(sent);
        verify(referralService, never()).markFhirSendPending(anyString(), anyBoolean());
    }

    @Test
    public void sendingAgainSendsAReferralKeptAsNotSent() throws Exception {
        storeHoldsTheLab();
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());
        Referral referral = referral(true);
        when(referralService.getReferralById(referral.getId())).thenReturn(referral);

        assertTrue(service.resendReferral(referral.getId()));

        verify(fhirPersistanceService).updateFhirResourcesInFhirStore(any());
        verify(referralService).markFhirSendPending(referral.getId(), false);
        verify(fhirTransformService, never()).transformPersistObjectsUnderSamples(any());
    }

    /**
     * An order entered while the store could not be reached never got there, and
     * the store refuses a referral pointing at its patient and requests: the order
     * is written again before the referral is sent again.
     */
    @Test
    public void sendingAgainFirstWritesAgainAnOrderTheStoreNeverReceived() throws Exception {
        storeHoldsTheLab();
        storeLacksTheOrder();
        when(fhirTransformService.transformPersistObjectsUnderSamples(List.of(sample.getId())))
                .thenReturn(CompletableFuture.completedFuture(new Bundle()));
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());
        Referral referral = referral(true);
        when(referralService.getReferralById(referral.getId())).thenReturn(referral);

        assertTrue(service.resendReferral(referral.getId()));

        InOrder order = inOrder(fhirTransformService, fhirPersistanceService);
        order.verify(fhirTransformService).transformPersistObjectsUnderSamples(List.of(sample.getId()));
        order.verify(fhirPersistanceService).updateFhirResourcesInFhirStore(any());
        verify(referralService).markFhirSendPending(referral.getId(), false);
    }

    @Test
    public void anOrderThatCouldNotBeWrittenAgainStillLetsTheReferralBeSent() throws Exception {
        storeHoldsTheLab();
        storeLacksTheOrder();
        when(fhirTransformService.transformPersistObjectsUnderSamples(List.of(sample.getId())))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("HTTP 400")));
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());
        Referral referral = referral(true);
        when(referralService.getReferralById(referral.getId())).thenReturn(referral);

        assertTrue(service.resendReferral(referral.getId()));

        verify(referralService).markFhirSendPending(referral.getId(), false);
    }

    /**
     * A store may answer a patient search from a cache made before the patient was
     * written (HAPI keeps identical searches for a minute), so a clinical
     * referral's Task names the order's patient by its own id when the search finds
     * none; a patient the store truly lacks makes it refuse the bundle.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void aClinicalReferralNamesItsPatientWhenTheStoreSearchFindsNone() throws Exception {
        storeHoldsTheLab();
        sample.setDomain("H");
        Patient patient = new Patient();
        patient.setId("8905");
        patient.setFhirUuid(UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee"));
        when(sampleHumanService.getPatientForSample(sample)).thenReturn(patient);
        when(fhirPersistanceService.getPatientByUuid(anyString())).thenReturn(Optional.empty());
        Reference toPatient = new Reference("Patient/" + patient.getFhirUuidAsString());
        when(fhirTransformService.createReferenceFor(ResourceType.Patient, patient.getFhirUuidAsString()))
                .thenReturn(toPatient);
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(anyMap())).thenReturn(new Bundle());

        assertTrue(service.sendReferral(referral(false)));

        ArgumentCaptor<Map<String, Resource>> sent = ArgumentCaptor.forClass(Map.class);
        verify(fhirPersistanceService).updateFhirResourcesInFhirStore(sent.capture());
        Task task = sent.getValue().values().stream().filter(Task.class::isInstance).map(Task.class::cast).findFirst()
                .orElse(null);
        assertNotNull(task);
        assertEquals("Patient/eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee", task.getFor().getReference());
    }

    @Test
    public void aFirstSendLeavesTheOrderToOrderEntry() throws Exception {
        storeHoldsTheLab();
        storeLacksTheOrder();
        when(fhirPersistanceService.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());

        assertTrue(service.sendReferral(referral(false)));

        verify(fhirTransformService, never()).transformPersistObjectsUnderSamples(any());
    }

    @Test
    public void sendingAgainWhileTheStoreIsStillDownKeepsItAsNotSent() throws Exception {
        storeUnreachable();
        Referral referral = referral(true);
        when(referralService.getReferralById(referral.getId())).thenReturn(referral);

        assertFalse(service.resendReferral(referral.getId()));

        verify(referralService).markFhirSendPending(referral.getId(), true);
        verify(fhirTransformService, never()).transformPersistObjectsUnderSamples(any());
    }

    @Test
    public void onlyAReferralKeptAsNotSentAndStillAwaitingTheLabIsSentAgain() throws Exception {
        Referral sentAlready = referral(false);
        when(referralService.getReferralById(sentAlready.getId())).thenReturn(sentAlready);
        Referral cancelled = referral(true);
        cancelled.setId("8904");
        cancelled.setStatus(ReferralStatus.CANCELLED);
        when(referralService.getReferralById(cancelled.getId())).thenReturn(cancelled);

        IllegalStateException notWaiting = assertThrows(IllegalStateException.class,
                () -> service.resendReferral(sentAlready.getId()));
        assertThrows(IllegalStateException.class, () -> service.resendReferral(cancelled.getId()));
        assertThrows(IllegalArgumentException.class, () -> service.resendReferral("404"));

        assertEquals("Referral 8903 is not waiting to be sent", notWaiting.getMessage());
        verify(fhirPersistanceService, never()).updateFhirResourcesInFhirStore(any());
    }

    private void storeUnreachable() throws Exception {
        when(fhirPersistanceService.getFhirOrganizationByUuid(anyString())).thenReturn(Optional.empty());
        when(fhirPersistanceService.getFhirOrganizationByName(anyString())).thenReturn(Optional.empty());
        when(fhirTransformService.transformToFhirOrganization(lab))
                .thenReturn(new org.hl7.fhir.r4.model.Organization());
        when(fhirPersistanceService.createFhirResourceInFhirStore(any())).thenThrow(
                new FhirLocalPersistingException(new FhirClientConnectionException("Connection refused")));
        when(fhirPersistanceService.getServiceRequestByAnalysisUuid(anyString()))
                .thenThrow(new FhirClientConnectionException("Connection refused"));
    }

    private void storeLacksTheOrder() {
        when(fhirPersistanceService.getServiceRequestByAnalysisUuid(anyString())).thenReturn(Optional.empty());
    }

    private void storeHoldsTheLab() {
        org.hl7.fhir.r4.model.Organization fhirLab = new org.hl7.fhir.r4.model.Organization();
        fhirLab.setId(lab.getFhirUuidAsString());
        when(fhirPersistanceService.getFhirOrganizationByUuid(lab.getFhirUuidAsString()))
                .thenReturn(Optional.of(fhirLab));
    }

    private Referral referral(boolean keptAsNotSent) {
        Referral referral = new Referral();
        referral.setId("8903");
        referral.setStatus(ReferralStatus.REQUESTED);
        referral.setOrganization(lab);
        referral.setAnalysis(analysis);
        referral.setFhirUuid(UUID.randomUUID());
        referral.setFhirSendPending(keptAsNotSent);
        return referral;
    }
}
