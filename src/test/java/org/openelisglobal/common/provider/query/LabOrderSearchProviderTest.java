package org.openelisglobal.common.provider.query;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Specimen;
import org.hl7.fhir.r4.model.Task;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.common.servlet.validation.AjaxServlet;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.order.ElectronicOrderRequests;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

public class LabOrderSearchProviderTest extends BaseWebContextSensitiveTest {

    @Autowired
    private ElectronicOrderService electronicOrderService;

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    @Autowired
    private FhirConfig fhirConfig;

    @Autowired
    private FhirUtil fhirUtil;

    private LabOrderSearchProvider provider;

    private static final String LOINC_MERCURY = "5685-3";
    private static final String LOINC_LEAD = "7439-92";
    private static final String LOINC_ARSENIC = "7440-38";
    private static final String OE_FHIR_SYSTEM = "http://openelis-global.org";

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/lab-order-search.xml");
        typeOfSampleService.clearCache();

        org.mockito.Mockito.when(fhirConfig.getOeFhirSystem()).thenReturn(OE_FHIR_SYSTEM);

        provider = new LabOrderSearchProvider();
    }

    @Test
    public void singleTestMultipleSampleTypes_specimenDisambiguates() {
        String orderNumber = "ORD-MULTI-SAMPLE";
        List<ElectronicOrder> eOrders = electronicOrderService.getElectronicOrdersByExternalId(orderNumber);
        assertFalse("eOrders should not be empty", eOrders.isEmpty());
        ElectronicOrder eOrder = eOrders.get(eOrders.size() - 1);

        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(UUID.randomUUID().toString());
        serviceRequest.setCode(
                new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_MERCURY)));

        Specimen specimen = new Specimen();
        specimen.setId(UUID.randomUUID().toString());
        specimen.setType(
                new CodeableConcept().addCoding(new Coding().setSystem(OE_FHIR_SYSTEM + "/sampleType").setCode("DW9")));

        Patient patient = new Patient();
        patient.setId(UUID.randomUUID().toString());
        patient.addIdentifier(new Identifier().setSystem(OE_FHIR_SYSTEM + "/pat_guid").setValue("test-guid-9001"));

        Task task = buildMinimalTask();

        ReflectionTestUtils.setField(provider, "serviceRequest", serviceRequest);
        ReflectionTestUtils.setField(provider, "specimen", specimen);
        ReflectionTestUtils.setField(provider, "eOrders", eOrders);
        ReflectionTestUtils.setField(provider, "eOrder", eOrder);
        ReflectionTestUtils.setField(provider, "eOrderStatus", ExternalOrderStatus.Entered);
        ReflectionTestUtils.setField(provider, "patient", patient);
        ReflectionTestUtils.setField(provider, "task", task);

        StringBuilder xml = new StringBuilder();
        String result = ReflectionTestUtils.invokeMethod(provider, "createSearchResultXML", orderNumber, xml);

        String xmlStr = xml.toString();
        assertTrue("Result should be valid, was: " + result, "valid".equalsIgnoreCase(result));
        assertTrue(
                "XML should contain sampleType entries between <sampleTypes> tags (bug: single test with "
                        + "multiple sample types not disambiguated). XML was: " + xmlStr,
                xmlStr.contains("<sampleType>") && xmlStr.contains("<sampleTypes>"));
        assertTrue("XML should contain the Drinking Water sample type id",
                xmlStr.contains("Drinking Water") || xmlStr.contains("9003"));
    }

    @Test
    public void singleTestSingleSampleType_resolves() {
        String orderNumber = "ORD-SINGLE-SAMPLE";
        List<ElectronicOrder> eOrders = electronicOrderService.getElectronicOrdersByExternalId(orderNumber);
        assertFalse("eOrders should not be empty", eOrders.isEmpty());
        ElectronicOrder eOrder = eOrders.get(eOrders.size() - 1);

        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(UUID.randomUUID().toString());
        serviceRequest.setCode(
                new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_LEAD)));

        Patient patient = new Patient();
        patient.setId(UUID.randomUUID().toString());
        patient.addIdentifier(new Identifier().setSystem(OE_FHIR_SYSTEM + "/pat_guid").setValue("test-guid-9001"));

        Task task = buildMinimalTask();

        ReflectionTestUtils.setField(provider, "serviceRequest", serviceRequest);
        ReflectionTestUtils.setField(provider, "specimen", (Specimen) null);
        ReflectionTestUtils.setField(provider, "eOrders", eOrders);
        ReflectionTestUtils.setField(provider, "eOrder", eOrder);
        ReflectionTestUtils.setField(provider, "eOrderStatus", ExternalOrderStatus.Entered);
        ReflectionTestUtils.setField(provider, "patient", patient);
        ReflectionTestUtils.setField(provider, "task", task);

        StringBuilder xml = new StringBuilder();
        String result = ReflectionTestUtils.invokeMethod(provider, "createSearchResultXML", orderNumber, xml);

        String xmlStr = xml.toString();
        assertTrue("Result should be valid, was: " + result, "valid".equalsIgnoreCase(result));
        assertTrue("XML should contain sampleType entries for single-sample-type test. XML was: " + xmlStr,
                xmlStr.contains("<sampleType>") && xmlStr.contains("<sampleTypes>"));
    }

    @Test
    public void theOrdersReasonsComeBackAsClinicalFindingsAsSentWhenTheListDoesNotHoldThem() {
        String orderNumber = "ORD-SINGLE-SAMPLE";
        List<ElectronicOrder> eOrders = electronicOrderService.getElectronicOrdersByExternalId(orderNumber);
        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(UUID.randomUUID().toString());
        serviceRequest.setCode(
                new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_LEAD)));
        serviceRequest.addReasonCode(
                new CodeableConcept().addCoding(new Coding("http://snomed.info/sct", "29857009", "Chest pain")));
        serviceRequest.addReasonCode(new CodeableConcept().setText("Fever <3 days & chills"));
        Patient patient = new Patient();
        patient.setId(UUID.randomUUID().toString());
        patient.addIdentifier(new Identifier().setSystem(OE_FHIR_SYSTEM + "/pat_guid").setValue("test-guid-9001"));

        ReflectionTestUtils.setField(provider, "serviceRequest", serviceRequest);
        ReflectionTestUtils.setField(provider, "specimen", (Specimen) null);
        ReflectionTestUtils.setField(provider, "eOrders", eOrders);
        ReflectionTestUtils.setField(provider, "eOrder", eOrders.get(eOrders.size() - 1));
        ReflectionTestUtils.setField(provider, "eOrderStatus", ExternalOrderStatus.Entered);
        ReflectionTestUtils.setField(provider, "patient", patient);
        ReflectionTestUtils.setField(provider, "task", buildMinimalTask());

        StringBuilder xml = new StringBuilder();
        ReflectionTestUtils.invokeMethod(provider, "createSearchResultXML", orderNumber, xml);

        assertTrue(xml.toString(),
                xml.toString().contains("<clinicalFindings><finding><code>29857009</code>"
                        + "<system>http://snomed.info/sct</system><display>Chest pain</display></finding>"
                        + "<finding><display>Fever &lt;3 days &amp; chills</display></finding></clinicalFindings>"));
    }

    /**
     * Specimen has an abbreviation ("AIMI") that doesn't exist locally, but its
     * display ("Drinking Water") matches a configured sample type description. The
     * provider should fall back to display matching and select the correct type.
     *
     * FAILS until addToTestOrPanel uses the display as a fallback.
     */
    @Test
    public void unknownAbbreviation_multiTypeTest_routesToSpecimenChooser() {
        String orderNumber = "ORD-MULTI-SAMPLE";
        List<ElectronicOrder> eOrders = electronicOrderService.getElectronicOrdersByExternalId(orderNumber);
        assertFalse("eOrders should not be empty", eOrders.isEmpty());
        ElectronicOrder eOrder = eOrders.get(eOrders.size() - 1);

        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(UUID.randomUUID().toString());
        serviceRequest.setCode(
                new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_MERCURY)));

        // "AIMI" doesn't exist locally. OGC-1145: because the Mercury test has
        // several candidate sample types, the specimen can't be bound to one
        // deterministically, so it is routed to the accessioner's sample-type
        // chooser (crosstests) rather than auto-resolved by display-name match.
        Specimen specimen = new Specimen();
        specimen.setId(UUID.randomUUID().toString());
        specimen.setType(new CodeableConcept().addCoding(
                new Coding().setSystem(OE_FHIR_SYSTEM + "/sampleType").setCode("AIMI").setDisplay("Drinking Water")));

        Patient patient = new Patient();
        patient.setId(UUID.randomUUID().toString());
        patient.addIdentifier(new Identifier().setSystem(OE_FHIR_SYSTEM + "/pat_guid").setValue("test-guid-9001"));

        Task task = buildMinimalTask();

        ReflectionTestUtils.setField(provider, "serviceRequest", serviceRequest);
        ReflectionTestUtils.setField(provider, "specimen", specimen);
        ReflectionTestUtils.setField(provider, "eOrders", eOrders);
        ReflectionTestUtils.setField(provider, "eOrder", eOrder);
        ReflectionTestUtils.setField(provider, "eOrderStatus", ExternalOrderStatus.Entered);
        ReflectionTestUtils.setField(provider, "patient", patient);
        ReflectionTestUtils.setField(provider, "task", task);

        StringBuilder xml = new StringBuilder();
        String result = ReflectionTestUtils.invokeMethod(provider, "createSearchResultXML", orderNumber, xml);

        String xmlStr = xml.toString();
        assertTrue("Result should be valid, was: " + result, "valid".equalsIgnoreCase(result));
        // The multi-type test is not bound to a single specimen, so sampleTypes
        // stays empty and the candidate pairs are offered under crosstests.
        assertTrue("sampleTypes must be empty (routed to chooser). XML was: " + xmlStr,
                xmlStr.contains("<sampleTypes></sampleTypes>"));
        assertTrue("XML should offer the specimen via the crosstest chooser. XML was: " + xmlStr,
                xmlStr.contains("<crosstest>"));
        assertTrue("Drinking Water must be among the chooser options. XML was: " + xmlStr,
                xmlStr.contains("Drinking Water"));
    }

    /**
     * The specimen abbreviation ("RW9") deterministically identifies the Rain Water
     * sample type, whose localized name ("Precipitation Water") differs from its
     * description ("Rain Water"). addToTestOrPanel hands the localized name to
     * createMapsForTests, so the candidate filter there must match on localized
     * name as well as description — otherwise the already-resolved order is wrongly
     * routed to the sample-type chooser.
     */
    @Test
    public void knownAbbreviation_localizedNameDiffersFromDescription_resolvesWithoutChooser() {
        String orderNumber = "ORD-LOCALIZED-SAMPLE";
        List<ElectronicOrder> eOrders = electronicOrderService.getElectronicOrdersByExternalId(orderNumber);
        assertFalse("eOrders should not be empty", eOrders.isEmpty());
        ElectronicOrder eOrder = eOrders.get(eOrders.size() - 1);

        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(UUID.randomUUID().toString());
        serviceRequest.setCode(
                new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode(LOINC_ARSENIC)));

        Specimen specimen = new Specimen();
        specimen.setId(UUID.randomUUID().toString());
        specimen.setType(
                new CodeableConcept().addCoding(new Coding().setSystem(OE_FHIR_SYSTEM + "/sampleType").setCode("RW9")));

        Patient patient = new Patient();
        patient.setId(UUID.randomUUID().toString());
        patient.addIdentifier(new Identifier().setSystem(OE_FHIR_SYSTEM + "/pat_guid").setValue("test-guid-9001"));

        Task task = buildMinimalTask();

        ReflectionTestUtils.setField(provider, "serviceRequest", serviceRequest);
        ReflectionTestUtils.setField(provider, "specimen", specimen);
        ReflectionTestUtils.setField(provider, "eOrders", eOrders);
        ReflectionTestUtils.setField(provider, "eOrder", eOrder);
        ReflectionTestUtils.setField(provider, "eOrderStatus", ExternalOrderStatus.Entered);
        ReflectionTestUtils.setField(provider, "patient", patient);
        ReflectionTestUtils.setField(provider, "task", task);

        StringBuilder xml = new StringBuilder();
        String result = ReflectionTestUtils.invokeMethod(provider, "createSearchResultXML", orderNumber, xml);

        String xmlStr = xml.toString();
        assertTrue("Result should be valid, was: " + result, "valid".equalsIgnoreCase(result));
        assertTrue(
                "Deterministic specimen must resolve to its sample type even when the localized name"
                        + " differs from the description. XML was: " + xmlStr,
                xmlStr.contains("Precipitation Water") || xmlStr.contains("9005"));
        assertFalse("Resolved order must not be routed to the sample-type chooser. XML was: " + xmlStr,
                xmlStr.contains("<crosstest>"));
        assertFalse("sampleTypes must not be empty for a resolved order. XML was: " + xmlStr,
                xmlStr.contains("<sampleTypes></sampleTypes>"));
    }

    private static final String EMR_ORDERS = "http://example-emr.org/lab-order";
    private static final String ORDER = "QA1239-R88B";

    private static ServiceRequest request(String id, String orderNumber, String specimenId) {
        ServiceRequest request = new ServiceRequest();
        request.setId(id);
        request.addIdentifier(new Identifier().setSystem(EMR_ORDERS).setValue(orderNumber));
        if (specimenId != null) {
            request.addSpecimen(new Reference("Specimen/" + specimenId));
        }
        return request;
    }

    private static Specimen specimen(String id) {
        Specimen specimen = new Specimen();
        specimen.setId(id);
        return specimen;
    }

    private static Bundle bundle(org.hl7.fhir.r4.model.Resource... resources) {
        Bundle bundle = new Bundle();
        for (org.hl7.fhir.r4.model.Resource resource : resources) {
            bundle.addEntry().setResource(resource);
        }
        return bundle;
    }

    private static ElectronicOrder importedFrom(String... requestIds) {
        Task task = new Task();
        task.setId("d441d11f");
        for (String requestId : requestIds) {
            task.addBasedOn(new Reference("ServiceRequest/" + requestId));
        }
        ElectronicOrder order = new ElectronicOrder();
        order.setExternalId(ORDER);
        order.setType(ElectronicOrderType.FHIR);
        order.setData(FhirContext.forR4Cached().newJsonParser().encodeResourceToString(task));
        return order;
    }

    private LabOrderSearchProvider storeAnswering(Map<String, Bundle> byIdentifier, Map<String, Bundle> byId) {
        LabOrderSearchProvider store = new LabOrderSearchProvider();
        store.orderRequests = new ElectronicOrderRequests() {
            @Override
            protected Bundle requestsWithIdentifier(IGenericClient client, String orderNumber) {
                return byIdentifier.getOrDefault(orderNumber, new Bundle());
            }

            @Override
            protected Bundle requestsWithId(IGenericClient client, String requestId) {
                return byId.getOrDefault(requestId, new Bundle());
            }
        };
        return store;
    }

    private static String requestId(LabOrderSearchProvider provider) {
        ServiceRequest found = (ServiceRequest) ReflectionTestUtils.getField(provider, "serviceRequest");
        return found == null ? null : found.getIdElement().getIdPart();
    }

    private static String specimenId(LabOrderSearchProvider provider) {
        Specimen found = (Specimen) ReflectionTestUtils.getField(provider, "specimen");
        return found == null ? null : found.getIdElement().getIdPart();
    }

    @Test
    public void anOrderNumberThatIsNotTheRequestIdOpensWithItsRequestAndSpecimen() {
        LabOrderSearchProvider store = storeAnswering(
                Map.of(ORDER, bundle(request("83b064f2", ORDER, "ca98d3e7"), specimen("ca98d3e7"))), Map.of());

        store.resolveRequest(null, ORDER, importedFrom("83b064f2"));

        assertEquals("83b064f2", requestId(store));
        assertEquals("ca98d3e7", specimenId(store));
    }

    @Test
    public void anOrderWhoseRequestCannotBeReadAnswersAMessageInsteadOfFailing() {
        List<ElectronicOrder> eOrders = List.of(importedFrom("gone"));
        LabOrderSearchProvider store = storeAnswering(Map.of(), Map.of());
        store.resolveRequest(null, ORDER, eOrders.get(0));
        assertNull(requestId(store));
        ReflectionTestUtils.setField(store, "eOrders", eOrders);
        ReflectionTestUtils.setField(store, "eOrder", eOrders.get(0));
        ReflectionTestUtils.setField(store, "eOrderStatus", ExternalOrderStatus.Entered);

        String result = ReflectionTestUtils.invokeMethod(store, "createSearchResultXML", ORDER, new StringBuilder());

        assertEquals("Request Not Found", result);
    }

    @Test
    public void anUnreadableRequestIsExplainedInTheReadersLanguage() {
        LocaleContextHolder.setLocale(Locale.FRENCH);
        try {
            assertEquals("La demande de cette ordonnance n'a pas pu être lue depuis l'entrepôt FHIR.",
                    MessageUtil.getMessage("electronic.order.message.requestNotFound"));
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    /**
     * The test installation, like a light one, has no FHIR store. Opening a listed
     * electronic order there used to build a FHIR client from the empty store
     * address and answer 500. It now answers that the order's request cannot be
     * read, without asking for a client.
     */
    @Test
    public void withoutAFhirStoreTheLookupSaysTheRequestCannotBeRead() throws Exception {
        clearInvocations(fhirUtil);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getParameter("orderNumber")).thenReturn("ORD-SINGLE-SAMPLE");
        AjaxServlet servlet = mock(AjaxServlet.class);
        provider.setServlet(servlet);

        provider.processRequest(request, response);

        verify(servlet).sendXmlData(eq("empty"),
                startsWith(MessageUtil.getMessage("electronic.order.message.requestNotFound")), eq(request),
                eq(response));
        verify(fhirUtil, never()).getFhirClient(any());
    }

    private Task buildMinimalTask() {
        Task task = new Task();
        task.setId(UUID.randomUUID().toString());
        String practitionerId = UUID.randomUUID().toString();
        task.setOwner(new Reference("Practitioner/" + practitionerId));
        task.getRestriction().addRecipient(new Reference("Organization/" + UUID.randomUUID().toString()));
        task.setLocation(new Reference("Location/" + UUID.randomUUID().toString()));
        return task;
    }
}
