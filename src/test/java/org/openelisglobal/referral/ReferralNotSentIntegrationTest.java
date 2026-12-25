package org.openelisglobal.referral;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.client.exceptions.FhirClientConnectionException;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Specimen;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.referral.dto.ReferenceLabReferralDTO;
import org.openelisglobal.referral.fhir.service.FhirReferralService;
import org.openelisglobal.referral.service.ReferenceLabResultsService;
import org.openelisglobal.referral.service.ReferenceLabResultsService.DashboardView;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralStatus;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1802: a referral dispatched while the FHIR store cannot be reached is
 * saved, kept as not sent and listed on Reference Lab Results as not sent,
 * rather than as sent and awaiting the reference laboratory; sending it again
 * once the store answers lists it as sent. Driven through the real referral
 * dispatch and the real FHIR referral sender, with only the store itself
 * stubbed.
 */
public class ReferralNotSentIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String DRAFT_REFERRAL = "1";
    private static final String REQUESTED_REFERRAL = "2";
    private static final String ACTOR = "1";
    private static final Timestamp HANDOFF = Timestamp.valueOf("2026-12-20 08:06:00");

    @Autowired
    private ReferralService referralService;

    @Autowired
    private ReferenceLabResultsService referenceLabResultsService;

    @Autowired
    @Qualifier("fhirReferralServiceImpl")
    private FhirReferralService realFhirReferralService;

    private final Map<String, Object> originals = new HashMap<>();
    private Object sender;
    private FhirPersistanceService store;
    private FhirConfig fhirConfig;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/referral.xml");
        sender = AopTestUtils.getTargetObject(realFhirReferralService);
        store = mock(FhirPersistanceService.class);
        fhirConfig = mock(FhirConfig.class);
        FhirTransformService transform = mock(FhirTransformService.class);
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("http://fhirdown1802:8080/fhir/");
        when(fhirConfig.getOeFhirSystem()).thenReturn("https://fhir.example/oe");
        when(transform.transformProviderToPractitioner(any())).thenReturn(new Practitioner());
        when(transform.transformToFhirOrganization(any())).thenReturn(new org.hl7.fhir.r4.model.Organization());
        when(transform.createReferenceFor(any(org.hl7.fhir.r4.model.Resource.class)))
                .thenReturn(new Reference("Organization/1"));
        when(transform.transformToSpecimen(any(SampleItem.class))).thenAnswer(invocation -> {
            Specimen specimen = new Specimen();
            specimen.setId("specimen-1802");
            return specimen;
        });
        swap(sender, "fhirPersistanceService", store);
        swap(sender, "fhirConfig", fhirConfig);
        swap(sender, "fhirTransformService", transform);
        swap(referralService, "fhirReferralService", realFhirReferralService);
    }

    @After
    public void restore() {
        originals.forEach((key, value) -> {
            String[] owner = key.split("#");
            ReflectionTestUtils.setField("sender".equals(owner[0]) ? sender : referralService, owner[1], value);
        });
        originals.clear();
    }

    @Test
    public void aReferralDispatchedWhileTheStoreCannotBeReachedIsListedAsNotSent() throws Exception {
        storeUnreachable();

        referralService.dispatchReferral(DRAFT_REFERRAL, HANDOFF, ACTOR, null);

        Referral saved = referralService.getReferralById(DRAFT_REFERRAL);
        assertEquals(ReferralStatus.REQUESTED, saved.getStatus());
        assertTrue(Boolean.TRUE.equals(saved.getFhirSendPending()));
        ReferenceLabReferralDTO row = outstanding(DRAFT_REFERRAL);
        assertEquals("requested", row.getStatus());
        assertTrue(row.isNotSent());
        assertTrue(referralService.getReferralIdsAwaitingFhirSend(100).contains(DRAFT_REFERRAL));
    }

    @Test
    public void aReferralDispatchedWithNoStoreConfiguredIsListedAsSent() throws Exception {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("");

        referralService.dispatchReferral(DRAFT_REFERRAL, HANDOFF, ACTOR, null);

        assertFalse(Boolean.TRUE.equals(referralService.getReferralById(DRAFT_REFERRAL).getFhirSendPending()));
        assertFalse(outstanding(DRAFT_REFERRAL).isNotSent());
        assertFalse(referralService.getReferralIdsAwaitingFhirSend(100).contains(DRAFT_REFERRAL));
    }

    @Test
    public void sendingAgainOnceTheStoreAnswersListsItAsSent() throws Exception {
        storeUnreachable();
        referralService.dispatchReferral(DRAFT_REFERRAL, HANDOFF, ACTOR, null);
        assertTrue(outstanding(DRAFT_REFERRAL).isNotSent());

        storeAnswers();
        assertTrue(realFhirReferralService.resendReferral(DRAFT_REFERRAL));

        assertFalse(Boolean.TRUE.equals(referralService.getReferralById(DRAFT_REFERRAL).getFhirSendPending()));
        assertFalse(outstanding(DRAFT_REFERRAL).isNotSent());
        assertFalse(referralService.getReferralIdsAwaitingFhirSend(100).contains(DRAFT_REFERRAL));
    }

    @Test
    public void keepingAReferralAsNotSentLeavesItsVersionAndItsOtherFieldsAlone() {
        Referral before = referralService.getReferralById(REQUESTED_REFERRAL);

        referralService.markFhirSendPending(REQUESTED_REFERRAL, true);

        Referral after = referralService.getReferralById(REQUESTED_REFERRAL);
        assertTrue(Boolean.TRUE.equals(after.getFhirSendPending()));
        assertEquals(before.getLastupdated(), after.getLastupdated());
        assertEquals(before.getStatus(), after.getStatus());
        assertEquals(before.getSentDate(), after.getSentDate());
    }

    @Test
    public void onlyReferralsStillAwaitingTheLabAreSentAgain() {
        referralService.markFhirSendPending(REQUESTED_REFERRAL, true);
        referralService.markFhirSendPending(DRAFT_REFERRAL, true);

        assertTrue(referralService.getReferralIdsAwaitingFhirSend(100).contains(REQUESTED_REFERRAL));
        assertFalse(referralService.getReferralIdsAwaitingFhirSend(100).contains(DRAFT_REFERRAL));

        referralService.markFhirSendPending(REQUESTED_REFERRAL, false);

        assertFalse(referralService.getReferralIdsAwaitingFhirSend(100).contains(REQUESTED_REFERRAL));
    }

    private void storeUnreachable() throws Exception {
        when(store.getFhirOrganizationByUuid(any())).thenReturn(Optional.empty());
        when(store.getFhirOrganizationByName(any())).thenReturn(Optional.empty());
        when(store.createFhirResourceInFhirStore(any())).thenThrow(
                new FhirLocalPersistingException(new FhirClientConnectionException("UnknownHostException")));
    }

    private void storeAnswers() throws Exception {
        org.hl7.fhir.r4.model.Organization lab = new org.hl7.fhir.r4.model.Organization();
        lab.setId("Organization/1802");
        when(store.getFhirOrganizationByName(any())).thenReturn(Optional.of(lab));
        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId("service-request-1802");
        when(store.getServiceRequestByAnalysisUuid(any())).thenReturn(Optional.of(serviceRequest));
        when(store.updateFhirResourcesInFhirStore(any())).thenReturn(new Bundle());
    }

    private ReferenceLabReferralDTO outstanding(String referralId) {
        ReferenceLabReferralDTO row = referenceLabResultsService.getDashboardReferrals(DashboardView.OUTSTANDING)
                .stream().filter(r -> referralId.equals(r.getId())).findFirst().orElse(null);
        assertNotNull("referral " + referralId + " must be outstanding", row);
        return row;
    }

    private void swap(Object target, String field, Object replacement) {
        String owner = target == sender ? "sender" : "referralService";
        originals.putIfAbsent(owner + "#" + field, ReflectionTestUtils.getField(target, field));
        ReflectionTestUtils.setField(target, field, replacement);
    }
}
