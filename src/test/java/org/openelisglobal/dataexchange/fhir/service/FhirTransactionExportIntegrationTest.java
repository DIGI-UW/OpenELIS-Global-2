package org.openelisglobal.dataexchange.fhir.service;

import static java.util.stream.Collectors.toMap;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.client.exceptions.FhirClientConnectionException;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.http.HttpEntityEnclosingRequest;
import org.apache.http.HttpVersion;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.message.BasicHttpResponse;
import org.apache.http.util.EntityUtils;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.After;
import org.junit.Test;
import org.openelisglobal.dataexchange.fhir.FhirClientFactory;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl.FhirOperations;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;

public class FhirTransactionExportIntegrationTest {

    private static final String STORE = "https://store.example.org/lab/fhir";
    private static final String SYSTEM = "https://lab.example.org";
    private static final String PATIENT_ID = "6ff1fdec-a7b7-44e5-88a2-6ee98699da7c";
    private static final String PATIENT_URL = "Patient/" + PATIENT_ID;
    private static final String ORDER_URL = "ServiceRequest/order-42";

    // The shared web test context mocks FhirConfig and FhirUtil. Exercise both
    // here.
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final CloseableHttpClient partner = mock(CloseableHttpClient.class);
    private final List<String> submissions = new ArrayList<>();
    private boolean metadataRequested;

    @After
    public void closeStore() {
        context.close();
    }

    @Test
    public void exportsPatientCreateAndLinkedOrderUpdateInOneTransaction() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response","entry":[
                  {"response":{"status":"201 Created","location":"%s/_history/1"}},
                  {"response":{"status":"200 OK","location":"%s/_history/7"}}
                ]}
                """.formatted(PATIENT_URL, ORDER_URL));
        FhirOperations operations = new FhirOperations();
        operations.createResources.put(PATIENT_URL, patientWithMedicalRecordNumber());
        operations.updateResources.put(ORDER_URL, labOrder());

        Bundle response = service.createUpdateFhirResourcesInFhirStore(operations);

        Map<String, Resource> sent = submittedPuts(PATIENT_URL, ORDER_URL);
        Patient created = (Patient) sent.get(PATIENT_URL);
        assertEquals(Map.of(SYSTEM + "/mrn", "MRN-17", SYSTEM + "/pat_uuid", PATIENT_ID),
                created.getIdentifier().stream().collect(toMap(Identifier::getSystem, Identifier::getValue)));
        ServiceRequest updated = (ServiceRequest) sent.get(ORDER_URL);
        assertEquals(PATIENT_URL, updated.getSubject().getReference());
        assertEquals(1, updated.getIdentifier().size());
        assertEquals("LAB-42", updated.getIdentifierFirstRep().getValue());
        assertEquals(ServiceRequest.ServiceRequestStatus.ACTIVE, updated.getStatus());
        assertEquals(ServiceRequest.ServiceRequestIntent.ORDER, updated.getIntent());

        assertEquals(Bundle.BundleType.TRANSACTIONRESPONSE, response.getType());
        assertEquals(Map.of(PATIENT_URL + "/_history/1", "201 Created", ORDER_URL + "/_history/7", "200 OK"),
                response.getEntry().stream()
                        .collect(toMap(e -> e.getResponse().getLocation(), e -> e.getResponse().getStatus())));
    }

    @Test
    public void rejectedPatientUpdatePreservesStoreStatusAndOperationOutcome() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.UNPROCESSABLE_ENTITY, """
                {"resourceType":"OperationOutcome","issue":[{"severity":"error","code":"duplicate",
                  "diagnostics":"MRN-17 is already assigned to another patient"}]}
                """);
        FhirOperations operations = new FhirOperations();
        operations.updateResources.put(PATIENT_URL, patientWithMedicalRecordNumber());

        FhirLocalPersistingException failure = assertThrows(FhirLocalPersistingException.class,
                () -> service.createUpdateFhirResourcesInFhirStore(operations));

        Map<String, Resource> sent = submittedPuts(PATIENT_URL);
        Patient updated = (Patient) sent.get(PATIENT_URL);
        assertEquals(Map.of(SYSTEM + "/mrn", "MRN-17"),
                updated.getIdentifier().stream().collect(toMap(Identifier::getSystem, Identifier::getValue)));
        assertTrue(failure.getCause() instanceof BaseServerResponseException);
        BaseServerResponseException rejection = (BaseServerResponseException) failure.getCause();
        assertEquals(422, rejection.getStatusCode());
        OperationOutcome outcome = (OperationOutcome) rejection.getOperationOutcome();
        assertEquals(1, outcome.getIssue().size());
        assertEquals(OperationOutcome.IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
        assertEquals(OperationOutcome.IssueType.DUPLICATE, outcome.getIssueFirstRep().getCode());
        assertEquals("MRN-17 is already assigned to another patient", outcome.getIssueFirstRep().getDiagnostics());
    }

    @Test
    public void batchCreateEnrichesOnlyPatientsMissingTheLocalUuid() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response","id":"patient-batch",
                 "entry":[{"response":{"status":"201 Created"}},{"response":{"status":"201 Created"}}]}
                """);
        Patient local = new Patient();
        local.setId(PATIENT_URL);
        local.addIdentifier().setSystem(SYSTEM + "/pat_uuid").setValue(PATIENT_ID)
                .setUse(Identifier.IdentifierUse.OFFICIAL);
        String otherId = "75c071d3-25a1-45f7-b3b2-8b2d4a39285c";
        String foreignSystem = "https://sender.example.org/pat_uuid";
        Patient other = new Patient();
        other.setId(otherId);
        other.addIdentifier().setSystem(foreignSystem).setValue("external-31");

        Bundle response = service.createFhirResourcesInFhirStore(Map.of(PATIENT_ID, local, otherId, other));

        Map<String, Resource> sent = submittedPuts(PATIENT_URL, "Patient/" + otherId);
        Patient first = (Patient) sent.get(PATIENT_URL);
        assertEquals(1, first.getIdentifier().size());
        assertEquals(SYSTEM + "/pat_uuid", first.getIdentifierFirstRep().getSystem());
        assertEquals(PATIENT_ID, first.getIdentifierFirstRep().getValue());
        assertEquals(Identifier.IdentifierUse.OFFICIAL, first.getIdentifierFirstRep().getUse());
        Patient second = (Patient) sent.get("Patient/" + otherId);
        assertEquals(Map.of(foreignSystem, "external-31", SYSTEM + "/pat_uuid", otherId),
                second.getIdentifier().stream().collect(toMap(Identifier::getSystem, Identifier::getValue)));
        assertEquals("patient-batch", response.getIdElement().getIdPart());
    }

    @Test
    public void generatedPatientUuidMatchesThePutTargetAndLocalIdentifier() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response","entry":[{"response":{"status":"201 Created"}}]}
                """);
        Patient patient = new Patient();
        patient.addIdentifier().setSystem(SYSTEM + "/mrn").setValue("MRN-32");

        Bundle response = service.createFhirResourceInFhirStore(patient);

        Bundle transaction = submittedTransaction();
        assertEquals(1, transaction.getEntry().size());
        var entry = transaction.getEntryFirstRep();
        Patient sent = (Patient) entry.getResource();
        Map<String, String> identifiers = sent.getIdentifier().stream()
                .collect(toMap(Identifier::getSystem, Identifier::getValue));
        assertEquals(Set.of(SYSTEM + "/mrn", SYSTEM + "/pat_uuid"), identifiers.keySet());
        UUID assigned = UUID.fromString(identifiers.get(SYSTEM + "/pat_uuid"));
        assertEquals("MRN-32", identifiers.get(SYSTEM + "/mrn"));
        assertEquals(assigned.toString(), identifiers.get(SYSTEM + "/pat_uuid"));
        assertEquals("Patient/" + assigned, entry.getRequest().getUrl());
        if (sent.hasId()) {
            assertEquals(assigned.toString(), sent.getIdElement().getIdPart());
        }
        assertEquals(1, response.getEntry().size());
        assertEquals("201 Created", response.getEntryFirstRep().getResponse().getStatus());
    }

    @Test
    public void updatesReferralTasksWithTheirOwnStatusesAndOrderReferences() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response",
                 "entry":[{"response":{"status":"200 OK"}},{"response":{"status":"200 OK"}}]}
                """);
        Task accepted = referralTask("referral-a", Task.TaskStatus.ACCEPTED, ORDER_URL);
        Task rejected = referralTask("referral-b", Task.TaskStatus.REJECTED, "ServiceRequest/order-43");

        Bundle response = service
                .updateFhirResourcesInFhirStore(Map.of("referral-a", accepted, "referral-b", rejected));

        Map<String, Resource> sent = submittedPuts("Task/referral-a", "Task/referral-b");
        Task first = (Task) sent.get("Task/referral-a");
        assertEquals(Task.TaskStatus.ACCEPTED, first.getStatus());
        assertEquals(ORDER_URL, first.getFocus().getReference());
        Task second = (Task) sent.get("Task/referral-b");
        assertEquals(Task.TaskStatus.REJECTED, second.getStatus());
        assertEquals("ServiceRequest/order-43", second.getFocus().getReference());
        assertEquals(List.of("200 OK", "200 OK"),
                response.getEntry().stream().map(e -> e.getResponse().getStatus()).toList());
    }

    @Test
    public void combinesGroupsKeepingLinkedOrganizationAndLocationWithTheSameId() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response","entry":[
                  {"response":{"status":"201 Created"}},
                  {"response":{"status":"200 OK"}},
                  {"response":{"status":"200 OK"}}
                ]}
                """);
        Organization lab = new Organization().setName("District Laboratory");
        lab.setId("Organization/district");
        FhirOperations organizations = new FhirOperations();
        organizations.createResources.put("Organization/district", lab);

        Location site = new Location().setManagingOrganization(new Reference("Organization/district"));
        site.setId("Location/district");
        ServiceRequest order = labOrder();
        order.addLocationReference(new Reference("Location/district"));
        FhirOperations orders = new FhirOperations();
        orders.updateResources.put("Location/district", site);
        orders.updateResources.put(ORDER_URL, order);

        Bundle response = service
                .createUpdateFhirResourcesInFhirStore(List.of(organizations, new FhirOperations(), orders));

        Map<String, Resource> sent = submittedPuts("Organization/district", "Location/district", ORDER_URL);
        assertEquals("District Laboratory", ((Organization) sent.get("Organization/district")).getName());
        assertEquals("Organization/district",
                ((Location) sent.get("Location/district")).getManagingOrganization().getReference());
        ServiceRequest sentOrder = (ServiceRequest) sent.get(ORDER_URL);
        assertEquals(1, sentOrder.getLocationReference().size());
        assertEquals("Location/district", sentOrder.getLocationReferenceFirstRep().getReference());
        assertEquals(3, response.getEntry().size());
    }

    @Test
    public void truncatedSuccessResponseFailsTheUpdateWithTheParsingCause() throws Exception {
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response","entry":[
                """);
        Task task = referralTask("referral-a", Task.TaskStatus.RECEIVED, ORDER_URL);

        FhirLocalPersistingException failure = assertThrows(FhirLocalPersistingException.class,
                () -> service.updateFhirResourceInFhirStore(task));

        Task sent = (Task) submittedPuts("Task/referral-a").get("Task/referral-a");
        assertEquals(Task.TaskStatus.RECEIVED, sent.getStatus());
        assertEquals(ORDER_URL, sent.getFocus().getReference());
        assertTrue(failure.getCause() instanceof FhirClientConnectionException);
        assertTrue(failure.getCause().getCause() instanceof DataFormatException);
    }

    @Test
    public void preservesFailedEntryAndDiagnosticDespiteHttpSuccess() throws Exception {
        // Replay checks individual statuses even if the store unexpectedly returns HTTP
        // 200.
        FhirPersistanceService service = configuredStore(HttpStatus.OK, """
                {"resourceType":"Bundle","type":"transaction-response","entry":[
                  {"response":{"status":"201 Created"}},
                  {"response":{"status":"422 Unprocessable Entity","outcome":{"resourceType":"OperationOutcome",
                    "issue":[{"severity":"error","code":"required","diagnostics":"Missing test code for LAB-42"}]}}}
                ]}
                """);
        FhirOperations operations = new FhirOperations();
        operations.createResources.put(PATIENT_URL, patientWithMedicalRecordNumber());
        operations.updateResources.put(ORDER_URL, labOrder());

        Bundle response = service.createUpdateFhirResourcesInFhirStore(operations);

        ServiceRequest sent = (ServiceRequest) submittedPuts(PATIENT_URL, ORDER_URL).get(ORDER_URL);
        assertEquals("LAB-42", sent.getIdentifierFirstRep().getValue());
        assertEquals(Bundle.BundleType.TRANSACTIONRESPONSE, response.getType());
        assertEquals(List.of("201 Created", "422 Unprocessable Entity"),
                response.getEntry().stream().map(e -> e.getResponse().getStatus()).toList());
        OperationOutcome outcome = (OperationOutcome) response.getEntry().get(1).getResponse().getOutcome();
        assertEquals(1, outcome.getIssue().size());
        assertEquals(OperationOutcome.IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
        assertEquals(OperationOutcome.IssueType.REQUIRED, outcome.getIssueFirstRep().getCode());
        assertEquals("Missing test code for LAB-42", outcome.getIssueFirstRep().getDiagnostics());
    }

    private Task referralTask(String id, Task.TaskStatus status, String orderUrl) {
        Task task = new Task();
        task.setId(STORE + "/Task/" + id);
        task.setStatus(status);
        task.setIntent(Task.TaskIntent.ORDER);
        task.setFocus(new Reference(orderUrl));
        return task;
    }

    private ServiceRequest labOrder() {
        ServiceRequest order = new ServiceRequest();
        order.setId(ORDER_URL);
        order.setStatus(ServiceRequest.ServiceRequestStatus.ACTIVE);
        order.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
        order.setSubject(new Reference(PATIENT_URL));
        order.addIdentifier().setValue("LAB-42");
        return order;
    }

    private Patient patientWithMedicalRecordNumber() {
        Patient patient = new Patient();
        patient.setId(PATIENT_URL);
        patient.addIdentifier().setSystem(SYSTEM + "/mrn").setValue("MRN-17");
        return patient;
    }

    private FhirPersistanceService configuredStore(HttpStatus status, String body) throws IOException {
        context.setEnvironment(new MockEnvironment().withProperty("org.openelisglobal.fhirstore.uri", STORE)
                .withProperty("org.openelisglobal.oe.fhir.system", SYSTEM)
                .withProperty("org.openelisglobal.remote.source.uri", "https://sender.example.org/fhir"));
        CloseableHttpClient local = mock(CloseableHttpClient.class);
        // Inspect every HAPI request, including the optional server version check.
        when(local.execute(any(HttpUriRequest.class))).thenAnswer(call -> {
            HttpUriRequest request = call.getArgument(0);
            return switch (request.getMethod() + " " + request.getURI()) {
            case "GET " + STORE + "/metadata" -> {
                assertFalse("Unexpected repeated metadata request", metadataRequested);
                metadataRequested = true;
                yield new FhirResponse(HttpStatus.OK, """
                        {"resourceType":"CapabilityStatement","status":"active","kind":"instance",
                         "date":"2025-01-01","fhirVersion":"4.0.1","format":["json"]}
                        """);
            }
            case "POST " + STORE, "POST " + STORE + "/" -> {
                submissions.add(EntityUtils.toString(((HttpEntityEnclosingRequest) request).getEntity()));
                yield new FhirResponse(status, body);
            }
            default -> throw new AssertionError("Unexpected FHIR request: " + request);
            };
        });
        context.registerBean("localFhirHttpClient", CloseableHttpClient.class, () -> local);
        context.registerBean("partnerFhirHttpClient", CloseableHttpClient.class, () -> partner);
        context.register(FhirConfig.class, FhirClientFactory.class, FhirUtil.class, FhirPersistanceServiceImpl.class);
        context.refresh();
        return context.getBean(FhirPersistanceService.class);
    }

    private Bundle submittedTransaction() {
        verifyZeroInteractions(partner);
        assertEquals("Expected a single transaction POST to " + STORE, 1, submissions.size());
        String body = submissions.getFirst();
        // A missing resource.id must not be filled in from entry.fullUrl during
        // parsing.
        Bundle bundle = EncodingEnum.detectEncoding(body).newParser(context.getBean(FhirContext.class))
                .setOverrideResourceIdWithBundleEntryFullUrl(false).parseResource(Bundle.class, body);
        assertEquals(Bundle.BundleType.TRANSACTION, bundle.getType());
        for (var entry : bundle.getEntry()) {
            assertEquals(Bundle.HTTPVerb.PUT, entry.getRequest().getMethod());
        }
        return bundle;
    }

    private Map<String, Resource> submittedPuts(String... expectedUrls) {
        Bundle bundle = submittedTransaction();
        assertEquals(expectedUrls.length, bundle.getEntry().size());
        Map<String, Resource> sent = bundle.getEntry().stream()
                .collect(toMap(e -> e.getRequest().getUrl(), Bundle.BundleEntryComponent::getResource));
        assertEquals(Set.of(expectedUrls), sent.keySet());
        sent.forEach(
                (url, resource) -> assertEquals(url, resource.fhirType() + "/" + resource.getIdElement().getIdPart()));
        return sent;
    }

    private static class FhirResponse extends BasicHttpResponse implements CloseableHttpResponse {
        FhirResponse(HttpStatus status, String body) {
            super(HttpVersion.HTTP_1_1, status.value(), status.getReasonPhrase());
            setEntity(new StringEntity(body, ContentType.create("application/fhir+json", "UTF-8")));
            setHeader(getEntity().getContentType());
        }

        @Override
        public void close() throws IOException {
            EntityUtils.consume(getEntity());
        }
    }
}
