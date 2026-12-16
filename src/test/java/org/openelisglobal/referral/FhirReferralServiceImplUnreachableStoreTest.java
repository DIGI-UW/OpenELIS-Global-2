package org.openelisglobal.referral;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.referral.fhir.service.FhirReferralServiceImpl;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1750: a referral to a laboratory the FHIR store cannot reach is saved and
 * not sent. The sender looks the laboratory up by id and by name, tries once to
 * create it, and stops there: a lookup after a failed create can only fail the
 * same way, and with a store that does not answer each one waits for its
 * timeout. Driven against the implementation with stubbed collaborators, as
 * AppTestConfig replaces the real bean in Spring-context tests.
 */
public class FhirReferralServiceImplUnreachableStoreTest {

    private static final String LAB_NAME = "Queen Mary Reference Lab";

    private FhirReferralServiceImpl service;
    private FhirPersistanceService fhirPersistanceService;
    private FhirTransformService fhirTransformService;
    private OrganizationService organizationService;

    @Before
    public void setUp() {
        service = new FhirReferralServiceImpl();
        fhirPersistanceService = mock(FhirPersistanceService.class);
        fhirTransformService = mock(FhirTransformService.class);
        organizationService = mock(OrganizationService.class);
        ReflectionTestUtils.setField(service, "fhirPersistanceService", fhirPersistanceService);
        ReflectionTestUtils.setField(service, "fhirTransformService", fhirTransformService);
        ReflectionTestUtils.setField(service, "organizationService", organizationService);
    }

    @Test
    public void aLabTheStoreCannotReachIsLookedUpOnceEachWayAndTheReferralIsNotSent() throws Exception {
        Organization lab = new Organization();
        lab.setId("9000102");
        lab.setOrganizationName(LAB_NAME);
        lab.setFhirUuid(UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc"));
        when(organizationService.get("9000102")).thenReturn(lab);
        when(fhirPersistanceService.getFhirOrganizationByUuid(anyString())).thenReturn(Optional.empty());
        when(fhirPersistanceService.getFhirOrganizationByName(anyString())).thenReturn(Optional.empty());
        when(fhirTransformService.transformToFhirOrganization(lab))
                .thenReturn(new org.hl7.fhir.r4.model.Organization());
        when(fhirPersistanceService.createFhirResourceInFhirStore(any()))
                .thenThrow(new FhirLocalPersistingException(new IllegalStateException("Connection refused")));

        Bundle sent = service.referAnalysisesToOrganization(referralTo(lab));

        assertTrue(sent.getEntry().isEmpty());
        verify(fhirPersistanceService, times(1)).getFhirOrganizationByUuid(lab.getFhirUuidAsString());
        verify(fhirPersistanceService, times(1)).getFhirOrganizationByName(LAB_NAME);
        verify(fhirPersistanceService, times(1)).createFhirResourceInFhirStore(any());
        verify(fhirPersistanceService, never()).updateFhirResourcesInFhirStore(any());
    }

    private static Referral referralTo(Organization lab) {
        Sample sample = new Sample();
        sample.setId("8801");
        SampleItem tube = new SampleItem();
        tube.setSample(sample);
        Analysis analysis = new Analysis();
        analysis.setId("8802");
        analysis.setSampleItem(tube);
        Referral referral = new Referral();
        referral.setId("8803");
        referral.setOrganization(lab);
        referral.setAnalysis(analysis);
        return referral;
    }
}
