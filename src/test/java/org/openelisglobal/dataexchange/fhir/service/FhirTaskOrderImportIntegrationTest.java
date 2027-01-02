package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.EncodingEnum;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.http.HttpEntityEnclosingRequest;
import org.apache.http.HttpVersion;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.message.BasicHttpResponse;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.util.EntityUtils;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.dataexchange.fhir.FhirClientFactory;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class FhirTaskOrderImportIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String SOURCE = "https://sender.invalid/fhir";
    private static final String LOCAL = "https://lab.invalid/fhir";
    private static final String OWNER = "Organization/lab";
    private static final String ASSAY = "39430-1";
    private static final String UNSUPPORTED_ASSAY = "39431-9";

    @Autowired
    private IStatusService statuses;
    @Autowired
    private ElectronicOrderService orders;
    @Autowired
    private FhirContext fhir;
    @PersistenceContext
    private EntityManager entityManager;

    private final Task task = new Task();
    private final List<Bundle> imports = new ArrayList<>();
    private final List<Task> localUpdates = new ArrayList<>();
    private final List<Task> senderUpdates = new ArrayList<>();

    @Before
    public void prepareImport() throws Exception {
        executeDataSetWithStateManagement("testdata/fhir-specimen-order.xml");
        // Some preceding datasets omit external order statuses. The base refreshes the
        // cache after rollback.
        for (ExternalOrderStatus status : List.of(ExternalOrderStatus.Entered, ExternalOrderStatus.NonConforming)) {
            if ("-1".equals(statuses.getStatusID(status))) {
                StatusOfSample row = new StatusOfSample();
                row.setStatusType("EXTERNAL_ORDER");
                row.setStatusOfSampleName(status.name());
                row.setDescription(status.name());
                row.setCode("1");
                row.setIsActive("Y");
                entityManager.persist(row);
            }
        }
        entityManager.flush();
        statuses.refreshCache();
        task.setId("Task/water");
        task.setStatus(TaskStatus.REQUESTED);
        task.setIntent(Task.TaskIntent.ORDER);
        task.setOwner(new Reference(OWNER));
        task.addBasedOn(new Reference("ServiceRequest/first"));
        task.addBasedOn(new Reference("ServiceRequest/second"));
    }

    @Test
    public void acceptedRequestFollowedByRefusal_keepsBothOrdersAndAcceptsTask() throws Exception {
        var assay = new org.openelisglobal.test.valueholder.Test();
        assay.setDescription("FHIR batch water assay");
        assay.setGuid("fhir-batch-water-assay");
        assay.setDomain("ENVIRONMENTAL");
        assay.setIsActive("Y");
        assay.setIsReportable("Y");
        assay.setLoinc(ASSAY);
        entityManager.persist(assay);
        entityManager.flush();
        entityManager.clear();

        importTask();

        assertOrders(ExternalOrderStatus.Entered, ExternalOrderStatus.NonConforming);
        assertDecision(TaskStatus.ACCEPTED, null);
    }

    @Test
    public void bothRequestsRefused_rejectsTaskWithBothReasonsInRequestOrder() throws Exception {
        importTask();

        assertOrders(ExternalOrderStatus.NonConforming, ExternalOrderStatus.NonConforming);
        assertDecision(TaskStatus.REJECTED, "The order was refused: this laboratory offers no test for LOINC " + ASSAY
                + "; The order was refused: this laboratory offers no test for LOINC " + UNSUPPORTED_ASSAY);
    }

    private void assertOrders(ExternalOrderStatus first, ExternalOrderStatus second) {
        assertEquals(1, imports.size());
        Bundle imported = imports.get(0);
        assertEquals(Bundle.BundleType.TRANSACTION, imported.getType());
        assertEquals(3, imported.getEntry().size());
        assertEquals(Set.of("Task/water", "ServiceRequest/first", "ServiceRequest/second"),
                imported.getEntry().stream().map(entry -> entry.getRequest().getUrl()).collect(Collectors.toSet()));
        for (var entry : imported.getEntry()) {
            assertEquals(Bundle.HTTPVerb.PUT, entry.getRequest().getMethod());
            var resource = entry.getResource();
            assertEquals(entry.getRequest().getUrl(), resource.fhirType() + "/" + resource.getIdElement().getIdPart());
        }

        entityManager.flush();
        entityManager.clear();
        List<ElectronicOrder> rows = orders.getAll();
        assertEquals(2, rows.size());
        assertEquals(Map.of("WATER-A", statuses.getStatusID(first), "WATER-B", statuses.getStatusID(second)),
                rows.stream().collect(Collectors.toMap(ElectronicOrder::getExternalId, ElectronicOrder::getStatusId)));
        for (ElectronicOrder row : rows) {
            assertEquals("water",
                    fhir.newJsonParser().parseResource(Task.class, row.getData()).getIdElement().getIdPart());
        }
    }

    private void assertDecision(TaskStatus status, String reason) {
        for (List<Task> updates : List.of(localUpdates, senderUpdates)) {
            assertEquals(1, updates.size());
            Task written = updates.get(0);
            assertEquals("water", written.getIdElement().getIdPart());
            assertEquals(status, written.getStatus());
            if (reason == null) {
                assertFalse(written.hasStatusReason());
            } else {
                assertEquals(reason, written.getStatusReason().getText());
            }
        }
    }

    private void importTask() throws IOException {
        // Keep the shared Spring context and its FHIR clients untouched.
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getBeanFactory().setParentBeanFactory(webApplicationContext);
            TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                    "org.openelisglobal.fhirstore.uri=" + LOCAL, "org.openelisglobal.remote.source.updateStatus=true");
            CloseableHttpClient http = mock(CloseableHttpClient.class);
            when(http.execute(any(HttpUriRequest.class))).thenAnswer(call -> respond(call.getArgument(0)));
            context.registerBean("localFhirHttpClient", CloseableHttpClient.class, () -> http);
            context.registerAlias("localFhirHttpClient", "partnerFhirHttpClient");
            context.register(FhirConfig.class, FhirClientFactory.class, FhirUtil.class,
                    FhirPersistanceServiceImpl.class);
            context.registerBean(FhirApiWorkFlowServiceImpl.class, () -> new FhirApiWorkFlowServiceImpl() {
                @Override
                boolean acceptsExternalOrders() {
                    return true;
                }

                @Override
                List<String> taskOwnersToImport() {
                    return List.of(OWNER);
                }
            });
            context.refresh();
            context.getBean(FhirApiWorkFlowServiceImpl.class).beginTaskImportOrderPath(SOURCE);
        }
    }

    private CloseableHttpResponse respond(HttpUriRequest request) throws IOException {
        URIBuilder uri = new URIBuilder(request.getURI());
        var parameters = uri.getQueryParams();
        String url = uri.removeQuery().toString();
        String body = switch (request.getMethod() + " " + url) {
        case "GET " + LOCAL + "/metadata", "GET " + SOURCE + "/metadata" ->
            "{\"resourceType\":\"CapabilityStatement\",\"fhirVersion\":\"4.0.1\",\"format\":[\"json\"]}";
        case "GET " + SOURCE + "/Task" -> {
            assertTrue(parameters.toString(), parameters.contains(new BasicNameValuePair("status", "requested")));
            assertTrue(parameters.toString(), parameters.contains(new BasicNameValuePair("owner", OWNER)));
            Bundle bundle = new Bundle().setType(Bundle.BundleType.SEARCHSET);
            bundle.addEntry().setResource(task);
            yield fhir.newJsonParser().encodeResourceToString(bundle);
        }
        case "GET " + SOURCE + "/Task/water" -> fhir.newJsonParser().encodeResourceToString(task);
        case "GET " + SOURCE + "/ServiceRequest/first" -> serviceRequest("first", "WATER-A", ASSAY);
        case "GET " + SOURCE + "/ServiceRequest/second" -> serviceRequest("second", "WATER-B", UNSUPPORTED_ASSAY);
        case "GET " + SOURCE + "/QuestionnaireResponse", "GET " + LOCAL + "/Task", "GET " + LOCAL + "/ServiceRequest" ->
            "{\"resourceType\":\"Bundle\",\"type\":\"searchset\"}";
        case "POST " + LOCAL, "POST " + LOCAL + "/" -> {
            String data = EntityUtils.toString(((HttpEntityEnclosingRequest) request).getEntity());
            imports.add(EncodingEnum.detectEncoding(data).newParser(fhir).parseResource(Bundle.class, data));
            yield "{\"resourceType\":\"Bundle\",\"type\":\"transaction-response\"}";
        }
        case "PUT " + LOCAL + "/Task/water", "PUT " + SOURCE + "/Task/water" -> {
            String data = EntityUtils.toString(((HttpEntityEnclosingRequest) request).getEntity());
            Task written = EncodingEnum.detectEncoding(data).newParser(fhir).parseResource(Task.class, data);
            (url.startsWith(LOCAL) ? localUpdates : senderUpdates).add(written);
            yield fhir.newJsonParser().encodeResourceToString(written);
        }
        default -> throw new AssertionError("Unexpected FHIR request: " + request);
        };
        return new FhirResponse(body);
    }

    private static class FhirResponse extends BasicHttpResponse implements CloseableHttpResponse {
        FhirResponse(String body) {
            super(HttpVersion.HTTP_1_1, 200, "OK");
            setEntity(new StringEntity(body, ContentType.create("application/fhir+json", "UTF-8")));
            setHeader(getEntity().getContentType());
        }

        @Override
        public void close() throws IOException {
            EntityUtils.consume(getEntity());
        }
    }

    private String serviceRequest(String id, String number, String loinc) {
        ServiceRequest request = new ServiceRequest();
        request.setId("ServiceRequest/" + id);
        request.setStatus(ServiceRequest.ServiceRequestStatus.ACTIVE);
        request.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
        request.setSubject(new Reference("Location/water-site"));
        request.addIdentifier().setValue(number);
        request.getCode().addCoding().setSystem("http://loinc.org").setCode(loinc);
        return fhir.newJsonParser().encodeResourceToString(request);
    }
}
