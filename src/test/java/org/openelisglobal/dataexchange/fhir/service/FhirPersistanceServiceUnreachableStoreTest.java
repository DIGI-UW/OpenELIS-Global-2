package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertFalse;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * A FHIR store that is configured but cannot be reached (its container stopped
 * or restarting) answers an organization lookup as "not found", by name as well
 * as by id. Sending a referral resolves the reference laboratory this way and
 * goes on without the store; the name search threw instead, and the Results
 * Entry save that carried the referral answered 500 and was rolled back
 * (OGC-1750).
 */
public class FhirPersistanceServiceUnreachableStoreTest {

    private static final String UNREACHABLE_STORE = "http://127.0.0.1:1/fhir/";

    private FhirPersistanceServiceImpl service;

    @Before
    public void setUp() {
        FhirContext context = FhirContext.forR4();
        context.getRestfulClientFactory().setServerValidationMode(ServerValidationModeEnum.NEVER);
        IGenericClient client = context.newRestfulGenericClient(UNREACHABLE_STORE);
        service = new FhirPersistanceServiceImpl();
        ReflectionTestUtils.setField(service, "localFhirClient", client);
    }

    @Test
    public void anOrganizationLookedUpByNameIsNotFound() {
        assertFalse(service.getFhirOrganizationByName("Queen Mary Reference Lab").isPresent());
    }

    @Test
    public void anOrganizationLookedUpByIdIsNotFound() {
        assertFalse(service.getFhirOrganizationByUuid("5f0e8d1c-2b1f-4b58-9a43-0f3b1c7d2e11").isPresent());
    }
}
