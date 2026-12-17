package org.openelisglobal.dataexchange.order.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.order.ElectronicOrderRequests;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderDisplayItem;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.openelisglobal.test.service.TestService;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Incoming Orders, with all information asked for, reads the request behind
 * each order. An order from an EMR is numbered in the EMR's own system, so its
 * number is not the request's id: the row read "error in data collection - FHIR
 * resource not found" and showed no test (OGC-1239, the R87 lookup).
 */
public class ElectronicOrdersControllerAllInfoTest extends BaseWebContextSensitiveTest {

    private static final String ORDER = "ORD-EMR-1239";
    private static final String REQUEST_ID = "83b064f2";
    private static final String LOINC_WBC = "6690-2";

    private ElectronicOrdersController controller;

    @Before
    public void setUp() {
        controller = new ElectronicOrdersController();

        StatusOfSampleService statusService = mock(StatusOfSampleService.class);
        StatusOfSample entered = mock(StatusOfSample.class);
        when(entered.getDefaultLocalizedName()).thenReturn("Entered");
        when(statusService.get(any())).thenReturn(entered);

        org.openelisglobal.test.valueholder.Test wbc = mock(org.openelisglobal.test.valueholder.Test.class);
        Localization wbcName = mock(Localization.class);
        when(wbcName.getLocalizedValue()).thenReturn("White Blood Cells Count (WBC)");
        when(wbc.getLocalizedTestName()).thenReturn(wbcName);
        TestService testService = mock(TestService.class);
        when(testService.getActiveTestsByLoinc(LOINC_WBC)).thenReturn(List.of(wbc));

        FhirUtil fhirUtil = mock(FhirUtil.class);
        when(fhirUtil.getFhirParser()).thenReturn(FhirContext.forR4Cached().newJsonParser());
        when(fhirUtil.getFhirClient(any())).thenReturn(mock(IGenericClient.class));
        FhirConfig fhirConfig = mock(FhirConfig.class);
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("https://fhir.openelis.org:8443/fhir/");

        ReflectionTestUtils.setField(controller, "statusOfSampleService", statusService);
        ReflectionTestUtils.setField(controller, "patientService", mock(PatientService.class));
        ReflectionTestUtils.setField(controller, "testService", testService);
        ReflectionTestUtils.setField(controller, "organizationService", mock(OrganizationService.class));
        ReflectionTestUtils.setField(controller, "sampleService", mock(SampleService.class));
        ReflectionTestUtils.setField(controller, "fhirUtil", fhirUtil);
        ReflectionTestUtils.setField(controller, "fhirConfig", fhirConfig);
    }

    @Test
    public void anOrderNumberedByTheEmrListsItsTestWithoutAWarning() {
        storeHolding(Map.of(ORDER, requestNumbered(ORDER)), Map.of());

        ElectronicOrderDisplayItem row = displayed(importedOrder());

        assertNull("the request was found by the order number", row.getWarnings());
        assertEquals("White Blood Cells Count (WBC)", row.getTestName());
        assertEquals("REQ-77", row.getReferringLabNumber());
    }

    @Test
    public void anOrderWhoseRequestIsNowhereStillSaysSo() {
        storeHolding(Map.of(), Map.of());

        ElectronicOrderDisplayItem row = displayed(importedOrder());

        assertEquals(List.of("error in data collection - FHIR resource not found"), row.getWarnings());
        assertNull(row.getTestName());
    }

    private void storeHolding(Map<String, Bundle> byIdentifier, Map<String, Bundle> byId) {
        controller.orderRequests = new ElectronicOrderRequests() {
            @Override
            protected Bundle requestsWithIdentifier(IGenericClient client, String orderNumber) {
                return byIdentifier.getOrDefault(orderNumber, new Bundle());
            }

            @Override
            protected Bundle requestsWithId(IGenericClient client, String requestId) {
                return byId.getOrDefault(requestId, new Bundle());
            }
        };
    }

    private ElectronicOrderDisplayItem displayed(ElectronicOrder order) {
        return ReflectionTestUtils.invokeMethod(controller, "convertToDisplayItem", order, true);
    }

    private static Bundle requestNumbered(String orderNumber) {
        ServiceRequest request = new ServiceRequest();
        request.setId(REQUEST_ID);
        request.addIdentifier(new Identifier().setSystem("http://example-emr.org/lab-order").setValue(orderNumber));
        request.setRequisition(new Identifier().setValue("REQ-77"));
        request.setCode(new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_WBC)));
        Bundle bundle = new Bundle();
        bundle.addEntry().setResource(request);
        return bundle;
    }

    private static ElectronicOrder importedOrder() {
        Task task = new Task();
        task.setId("d441d11f");
        task.setAuthoredOn(new Date());
        task.addBasedOn(new Reference("ServiceRequest/" + REQUEST_ID));
        Person person = new Person();
        person.setFirstName("Ada");
        person.setLastName("Okello");
        Patient patient = new Patient();
        patient.setPerson(person);
        ElectronicOrder order = new ElectronicOrder();
        order.setId("1");
        order.setStatusId("1");
        order.setExternalId(ORDER);
        order.setType(ElectronicOrderType.FHIR);
        order.setPatient(patient);
        order.setData(FhirContext.forR4Cached().newJsonParser().encodeResourceToString(task));
        return order;
    }
}
