package org.openelisglobal.dataexchange.resultreporting;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.hl7v2.model.v251.group.ORU_R01_ORDER_OBSERVATION;
import ca.uhn.hl7v2.model.v251.message.ORU_R01;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.http.HttpStatus;
import org.apache.http.HttpVersion;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.message.BasicStatusLine;
import org.apache.http.util.EntityUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.AppTestConfig;
import org.openelisglobal.BaseTestConfig;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.IsolatedDatabase;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.dataexchange.aggregatereporting.valueholder.ReportExternalExport;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.orderresult.OrderResponseWorker.Event;
import org.openelisglobal.dataexchange.orderresult.valueholder.HL7MessageOut;
import org.openelisglobal.dataexchange.resultreporting.beans.CodedValueXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.ResultReportXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.ResultXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.TestRangeXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.TestResultsXmit;
import org.openelisglobal.dataexchange.service.aggregatereporting.ReportExternalExportService;
import org.openelisglobal.dataexchange.service.aggregatereporting.ReportQueueTypeService;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.dataexchange.service.orderresult.HL7MessageOutService;
import org.openelisglobal.referencetables.service.ReferenceTablesService;
import org.openelisglobal.reports.service.DocumentTrackService;
import org.openelisglobal.reports.service.DocumentTypeService;
import org.openelisglobal.reports.valueholder.DocumentTrack;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * ResultReportingTransfer resolves the Results queue and resultExport document
 * type once at class initialization. Legacy service fixtures replace both
 * catalogs in the shared database. Use the installed catalogs and a private
 * HTTP mock.
 */
@ContextConfiguration(inheritLocations = false, classes = { AppTestConfig.class,
        ResultReportingTransferIntegrationTest.TestConfig.class })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@IsolatedDatabase
@Transactional
public class ResultReportingTransferIntegrationTest extends BaseWebContextSensitiveTest {
    private static final class ReportingDatabase extends PostgreSQLContainer<ReportingDatabase> {
        private ReportingDatabase() {
            super("postgres:14.4");
        }

        @Override
        protected void waitUntilContainerStarted() {
            super.waitUntilContainerStarted();
            // PostgreSQL can log readiness before the host port accepts Liquibase
            // connections.
            Wait.forListeningPort().waitUntilReady(this);
        }
    }

    @Configuration
    public static class TestConfig extends BaseTestConfig {
        private final ReportingDatabase database = new ReportingDatabase();
        private final Map<String, String> previousProperties = new HashMap<>();

        @Override
        protected PostgreSQLContainer<?> databaseContainer() {
            // BaseTestConfig publishes this container's connection details to the JVM.
            for (String key : List.of("db.url", "db.user", "db.pass")) {
                previousProperties.put(key, System.getProperty(key));
            }
            return database;
        }

        @PreDestroy
        public void stopDatabase() {
            previousProperties.forEach((key, value) -> {
                if (value == null) {
                    System.clearProperty(key);
                } else {
                    System.setProperty(key, value);
                }
            });
            database.stop();
        }
    }

    private static final String DESTINATION = "https://receiver.invalid/results";
    private static final String ORDER = "ORDER-3943";

    @Autowired
    private CloseableHttpClient httpClient;
    @Autowired
    private ElectronicOrderService orders;
    @Autowired
    private IStatusService statuses;
    @Autowired
    private ResultService results;
    @Autowired
    private HL7MessageOutService messages;
    @Autowired
    private DocumentTrackService tracks;
    @Autowired
    private DocumentTypeService documentTypes;
    @Autowired
    private ReferenceTablesService referenceTables;
    @Autowired
    private ReportExternalExportService exports;
    @Autowired
    private ReportQueueTypeService queues;
    @PersistenceContext
    private EntityManager entityManager;

    @Before
    public void loadOrderAndResults() throws Exception {
        executeDataSetWithStateManagement("testdata/result-reporting-transfer.xml");
        ElectronicOrder order = new ElectronicOrder();
        order.setExternalId(ORDER);
        order.setType(ElectronicOrderType.HL7_V2);
        order.setStatusId(statuses.getStatusID(ExternalOrderStatus.Realized));
        order.setOrderTimestamp(Timestamp.valueOf("2025-04-15 09:00:00"));
        order.setData("MSH|^~\\&|EMR|CLINIC|LIS|LAB|20250415090000||OML^O21^OML_O21|MSG-1|P|2.5.1\r"
                + "PID|1||PAT-42^^^CLINIC^MR||Example^Pat\r" + "ORC|NW|PLACER-42\rOBR|1|PLACER-42||HGB^Hemoglobin^L\r");
        orders.insert(order);
        entityManager.flush();
        entityManager.clear();
    }

    @After
    public void clearHttpHistory() {
        reset(httpClient);
    }

    @Test
    public void acceptedFinalResultLinksObservationToOriginalOrderAndTracksDelivery() throws Exception {
        Result result = results.get("8101");

        var order = send(result, Event.FINAL_RESULT, HttpStatus.SC_OK);

        assertEquals("F", order.getOBR().getResultStatus().getValue());
        assertHemoglobin(order, "13.6");
        assertDelivered(result);
    }

    @Test
    public void acceptedCorrectionTracksTheCorrectedResult() throws Exception {
        Result correction = results.get("8102");

        var order = send(correction, Event.CORRECTION, HttpStatus.SC_OK);

        assertEquals("C", order.getOBR().getResultStatus().getValue());
        assertHemoglobin(order, "12.4");
        assertDelivered(correction);
    }

    @Test
    public void acceptedPreliminaryResultLogsTheMessageWithoutMarkingItFinal() throws Exception {
        Result result = results.get("8101");

        var order = send(result, Event.PRELIMINARY_RESULT, HttpStatus.SC_OK);

        assertEquals("P", order.getOBR().getResultStatus().getValue());
        assertHemoglobin(order, "13.6");
        assertEquals(0, tracks.getAll().size());
        assertEquals(0, exports.getAll().size());
    }

    @Test
    public void testingNotDoneSendsCancellationWithoutAnObservationOrDeliveryMark() throws Exception {
        Result result = results.get("8101");

        var order = send(result, Event.TESTING_NOT_DONE, HttpStatus.SC_OK);

        assertEquals("X", order.getOBR().getResultStatus().getValue());
        assertEquals(0, order.getOBSERVATIONReps());
        assertEquals(0, tracks.getAll().size());
        assertEquals(0, exports.getAll().size());
    }

    @Test
    public void unavailableReceiverQueuesTheExactFailedMessageAndResultForRetry() throws Exception {
        Result result = results.get("8101");

        var order = send(result, Event.FINAL_RESULT, HttpStatus.SC_SERVICE_UNAVAILABLE);

        assertEquals("F", order.getOBR().getResultStatus().getValue());
        assertHemoglobin(order, "13.6");
        assertEquals(0, tracks.getAll().size());
        assertEquals(1, exports.getAll().size());
        String queueId = queues.getReportQueueTypeByName("Results").getId();
        List<ReportExternalExport> pending = exports.getUnsentReportExports(queueId);
        assertEquals(1, pending.size());
        ReportExternalExport retry = pending.get(0);
        assertEquals(queueId, retry.getTypeId());
        assertEquals(result.getId(), retry.getBookkeepingData());
        assertEquals(messages.getAll().get(0).getData(), retry.getData());
        assertTrue(retry.isSend());
        assertNull(retry.getSentDate());
    }

    private ORU_R01_ORDER_OBSERVATION send(Result result, Event event, int status) throws Exception {
        result.setResultEvent(event);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        when(response.getStatusLine()).thenReturn(new BasicStatusLine(HttpVersion.HTTP_1_1, status, ""));
        when(httpClient.execute(isA(HttpPost.class))).thenReturn(response);

        // Without AsyncConfig the real callback runs in the test transaction.
        new ResultReportingTransfer().sendResults(report(result), List.of(result), DESTINATION);
        entityManager.flush();
        entityManager.clear();

        ArgumentCaptor<HttpPost> request = ArgumentCaptor.forClass(HttpPost.class);
        verify(httpClient, only()).execute(request.capture());
        HttpPost post = request.getValue();
        assertEquals("POST", post.getMethod());
        assertEquals(DESTINATION, post.getURI().toString());
        String body = EntityUtils.toString(post.getEntity());
        List<HL7MessageOut> logged = messages.getAll();
        assertEquals(1, logged.size());
        assertEquals(body, logged.get(0).getData());
        assertEquals(status == HttpStatus.SC_OK ? HL7MessageOut.SUCCESS : HL7MessageOut.FAIL,
                logged.get(0).getStatus());

        ORU_R01 message = new ORU_R01();
        message.parse(body);
        assertEquals("ORU", message.getMSH().getMessageType().getMessageCode().getValue());
        assertEquals("R01", message.getMSH().getMessageType().getTriggerEvent().getValue());
        assertEquals(1, message.getPATIENT_RESULTReps());
        assertEquals(1, message.getPATIENT_RESULT().getORDER_OBSERVATIONReps());
        assertEquals("PAT-42",
                message.getPATIENT_RESULT().getPATIENT().getPID().getPatientIdentifierList(0).getIDNumber().getValue());
        var order = message.getPATIENT_RESULT().getORDER_OBSERVATION();
        assertEquals("RE", order.getORC().getOrderControl().getValue());
        assertEquals("PLACER-42", order.getORC().getPlacerOrderNumber().getEntityIdentifier().getValue());
        assertEquals("LAB-100-2", order.getORC().getFillerOrderNumber().getEntityIdentifier().getValue());
        assertEquals("HGB^Hemoglobin^L", order.getOBR().getUniversalServiceIdentifier().encode());
        return order;
    }

    private void assertHemoglobin(ORU_R01_ORDER_OBSERVATION order, String expectedValue) throws Exception {
        assertEquals(1, order.getOBSERVATIONReps());
        var observation = order.getOBSERVATION().getOBX();
        assertEquals("NM", observation.getValueType().getValue());
        assertEquals("718-7^Hemoglobin^LN", observation.getObservationIdentifier().encode());
        assertEquals(1, observation.getObservationValueReps());
        assertEquals(expectedValue, observation.getObservationValue(0).encode());
        assertEquals("g/dL", observation.getUnits().getIdentifier().getValue());
    }

    private void assertDelivered(Result result) {
        List<DocumentTrack> documents = tracks.getAll();
        assertEquals(1, documents.size());
        DocumentTrack document = documents.get(0);
        assertEquals(result.getId(), document.getRecordId());
        assertEquals(documentTypes.getDocumentTypeByName("resultExport").getId(), document.getDocumentTypeId());
        assertEquals(referenceTables.getReferenceTableByName("RESULT").getId(), document.getTableId());
        assertEquals(0, exports.getAll().size());
    }

    private ResultReportXmit report(Result result) {
        CodedValueXmit hemoglobin = new CodedValueXmit();
        hemoglobin.setText("Hemoglobin");
        CodedValueXmit value = new CodedValueXmit();
        value.setText(result.getValue());
        ResultXmit observation = new ResultXmit();
        observation.setLoinc("718-7");
        observation.setTypeResult("NM");
        observation.setResult(value);
        TestRangeXmit range = new TestRangeXmit();
        range.setUnits("g/dL");
        TestResultsXmit test = new TestResultsXmit();
        test.setTest(hemoglobin);
        test.setValidRange(range);
        test.setAccessionNumber("LAB-100-2");
        test.setReferringOrderNumber(ORDER);
        test.setResultsEvent(result.getResultEvent());
        test.setResults(List.of(observation));
        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(List.of(test));
        return report;
    }
}
