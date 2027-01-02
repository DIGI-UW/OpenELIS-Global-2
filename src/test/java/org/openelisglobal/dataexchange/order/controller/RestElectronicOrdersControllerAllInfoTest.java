package org.openelisglobal.dataexchange.order.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import java.util.ArrayList;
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
import org.openelisglobal.dataexchange.order.form.ElectronicOrderPaging;
import org.openelisglobal.dataexchange.order.form.ElectronicOrderViewForm;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BindingResult;

/**
 * Incoming Orders (/rest/ElectronicOrders), with all information asked for,
 * reads the request behind each order. An order from an EMR is numbered in the
 * EMR's own system, so its number is not the request's id: the row read "error
 * in data collection - FHIR resource not found" and showed no test (OGC-1239,
 * the R87 lookup, seen on QA1239-PH17).
 */
public class RestElectronicOrdersControllerAllInfoTest extends BaseWebContextSensitiveTest {

    private static final String ORDER = "QA1239-PH17";
    private static final String REQUEST_ID = "0ac5eaf1";
    private static final String LOINC_HIV_VL = "20447-9";

    private RestElectronicOrdersController controller;

    @Before
    public void setUp() {
        controller = new RestElectronicOrdersController();

        StatusOfSampleService statusService = mock(StatusOfSampleService.class);
        StatusOfSample entered = mock(StatusOfSample.class);
        when(entered.getDefaultLocalizedName()).thenReturn("Entered");
        when(statusService.get(any())).thenReturn(entered);

        org.openelisglobal.test.valueholder.Test viralLoad = mock(org.openelisglobal.test.valueholder.Test.class);
        Localization name = mock(Localization.class);
        when(name.getLocalizedValue()).thenReturn("HIV-1 Viral Load");
        when(viralLoad.getLocalizedTestName()).thenReturn(name);
        TestService testService = mock(TestService.class);
        when(testService.getActiveTestsByLoinc(LOINC_HIV_VL)).thenReturn(List.of(viralLoad));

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
        assertEquals("HIV-1 Viral Load", row.getTestName());
        assertEquals("REQ-17", row.getReferringLabNumber());
    }

    @Test
    public void anOrderWhoseRequestIsNowhereStillSaysSo() {
        storeHolding(Map.of(), Map.of());

        ElectronicOrderDisplayItem row = displayed(importedOrder());

        assertEquals(List.of("error in data collection - FHIR resource not found"), row.getWarnings());
        assertNull(row.getTestName());
    }

    @Test
    public void showElectronicOrdersHandlesNonNumericPageGracefully() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("page", "invalid-page");
        ElectronicOrderViewForm form = new ElectronicOrderViewForm();
        BindingResult bindingResult = mock(BindingResult.class);

        List<ElectronicOrderDisplayItem> orders = new ArrayList<>();
        orders.add(new ElectronicOrderDisplayItem());
        new ElectronicOrderPaging().setDatabaseResults(request, form, orders);

        ElectronicOrderViewForm result = controller.showElectronicOrders(request, form, bindingResult);

        assertNotNull(result);
        assertEquals(true, result.isSearchFinished());
        assertNotNull(result.getPaging());
        assertEquals("1", result.getPaging().getCurrentPage());
        assertEquals(1, result.geteOrders().size());

    }

    private void storeHolding(Map<String, Bundle> byIdentifier, Map<String, Bundle> byId) {
        ReflectionTestUtils.setField(controller, "orderRequests", new ElectronicOrderRequests() {
            @Override
            protected Bundle requestsWithIdentifier(IGenericClient client, String orderNumber) {
                return byIdentifier.getOrDefault(orderNumber, new Bundle());
            }

            @Override
            protected Bundle requestsWithId(IGenericClient client, String requestId) {
                return byId.getOrDefault(requestId, new Bundle());
            }
        });
    }

    private ElectronicOrderDisplayItem displayed(ElectronicOrder order) {
        return ReflectionTestUtils.invokeMethod(controller, "convertToDisplayItem", order, true);
    }

    private static Bundle requestNumbered(String orderNumber) {
        ServiceRequest request = new ServiceRequest();
        request.setId(REQUEST_ID);
        request.addIdentifier(new Identifier().setSystem("http://example-emr.org/lab-order").setValue(orderNumber));
        request.setRequisition(new Identifier().setValue("REQ-17"));
        request.setCode(
                new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_HIV_VL)));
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
        person.setLastName("Eorderphbh");
        Patient patient = new Patient();
        patient.setPerson(person);
        ElectronicOrder order = new ElectronicOrder();
        order.setId("102");
        order.setStatusId("1");
        order.setExternalId(ORDER);
        order.setType(ElectronicOrderType.FHIR);
        order.setPatient(patient);
        order.setData(FhirContext.forR4Cached().newJsonParser().encodeResourceToString(task));
        return order;
    }
}
