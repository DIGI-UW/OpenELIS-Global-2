package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.valueholder.Analyzer;

/**
 * Covers the join of Bridge outbox rows to OpenELIS analyzers. The Bridge HTTP
 * contract is covered by BridgeOutboxClientTest and the assembled path by the
 * analyzer harness delivery-issues story.
 */
@RunWith(MockitoJUnitRunner.class)
public class AnalyzerDeliveryIssueServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Mock
    private BridgeOutboxClient outboxClient;

    @Mock
    private AnalyzerService analyzerService;

    @Mock
    private AnalyzerDeliveryActionService deliveryActionService;

    @Mock
    private AnalyzerBridgePairingService pairingService;

    private AnalyzerDeliveryIssueService service;

    @Before
    public void setUp() {
        service = new AnalyzerDeliveryIssueServiceImpl(outboxClient, analyzerService, deliveryActionService,
                pairingService);
    }

    @Test
    public void theSameReceiptOnTwoBridgesCanOnlyBeRetriedOnItsOwnBridge() throws Exception {
        var remote = org.mockito.Mockito.mock(BridgeOutboxClient.class);
        when(pairingService.remotes())
                .thenReturn(List.of(new AnalyzerBridgePairingService.Remote("2", "Lab", "https://lab", "pin")));
        when(outboxClient.remote("2")).thenReturn(remote);
        var local = analyzer("12", "Local", "conn-7");
        when(analyzerService.getAllWithMapping()).thenReturn(List.of(local));
        var entry = row("""
                {"id":"ob-1","state":"DMQ","connectionId":"conn-7"}
                """);
        when(outboxClient.list("DMQ")).thenReturn(List.of(entry));
        when(remote.list("DMQ")).thenReturn(List.of(entry));
        when(remote.get("ob-1")).thenReturn(entry);
        when(analyzerService.findByBridgeConnectionId("conn-7")).thenReturn(Optional.of(local));
        var issues = service.getOpenIssues().rows();
        assertEquals(2, issues.size());
        assertEquals("ob-1", issues.get(0).id());
        assertEquals("2~ob-1", issues.get(1).id());
        assertNull(issues.get(1).analyzerId());
        service.retry(issues.get(1).id(), "17");
        verify(remote).retry("ob-1");
        verify(outboxClient, never()).retry("ob-1");
        verify(deliveryActionService).retain("2~ob-1", AnalyzerDeliveryActionService.RETRY, null, "17");
        when(remote.list("DMQ")).thenThrow(new BridgeAnalyzerConnectionException("offline"));
        var partial = service.getOpenIssues();
        assertEquals(1, partial.rows().size());
        assertEquals(List.of("2"), partial.unavailableBridgeIds());
    }

    @Test
    public void anInstallationWithOnlyNamedBridgesHasACompleteList() throws Exception {
        var remote = org.mockito.Mockito.mock(BridgeOutboxClient.class);
        when(pairingService.remotes())
                .thenReturn(List.of(new AnalyzerBridgePairingService.Remote("2", "Lab", "https://lab", "pin")));
        when(outboxClient.remote("2")).thenReturn(remote);
        when(remote.list("DMQ")).thenReturn(List.of(row("""
                {"id":"ob-1","state":"DMQ"}
                """)));
        when(outboxClient.list("DMQ"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.deliveryIssues.error.bridgeNotConfigured"));

        var inbox = service.getOpenIssues();

        assertEquals("2~ob-1", inbox.rows().get(0).id());
        assertEquals("no default Bridge exists to be unavailable", List.of(), inbox.unavailableBridgeIds());
    }

    @Test
    public void namesTheOpenElisAnalyzerAndOffersActionsOnlyForDeadLetteredRows() throws Exception {
        Analyzer genexpert = analyzer("12", "GeneXpert bench 1", "conn-7");
        when(analyzerService.getAllWithMapping()).thenReturn(List.of(genexpert));
        when(outboxClient.list("DMQ")).thenReturn(List.of(row("""
                {"id":"ob-1","state":"DMQ","connectionId":"conn-7","sourceId":"10.1.2.3","protocol":"ASTM",
                "accession":"DEV0126100001","attempts":5,"receivedAt":"2026-09-24T01:00:00Z",
                "failureReason":"OE_REJECTED","lastHttpStatus":422,"lastError":"Unknown test code"}""")));
        when(outboxClient.list("RETRYING")).thenReturn(List.of(row("""
                {"id":"ob-2","state":"RETRYING","connectionId":"conn-7","attempts":2,
                "receivedAt":"2026-09-24T02:00:00Z","lastHttpStatus":503}""")));

        List<AnalyzerDeliveryIssue> issues = service.getOpenIssues().rows();

        assertEquals(2, issues.size());
        AnalyzerDeliveryIssue deadLettered = issues.get(0);
        assertEquals("ob-1", deadLettered.id());
        assertEquals("12", deadLettered.analyzerId());
        assertEquals("GeneXpert bench 1", deadLettered.analyzerName());
        assertEquals("OE_REJECTED", deadLettered.failureReason());
        assertEquals(Integer.valueOf(422), deadLettered.lastHttpStatus());
        assertEquals("Unknown test code", deadLettered.lastError());
        assertTrue(deadLettered.actionable());
        AnalyzerDeliveryIssue retrying = issues.get(1);
        assertEquals("RETRYING", retrying.state());
        assertEquals("GeneXpert bench 1", retrying.analyzerName());
        assertFalse(retrying.actionable());
    }

    @Test
    public void keepsRowsFromUnrecognizedSendersWithoutAnAnalyzer() throws Exception {
        when(analyzerService.getAllWithMapping()).thenReturn(List.of(analyzer("12", "GeneXpert bench 1", "conn-7")));
        when(outboxClient.list("DMQ")).thenReturn(List.of(row("""
                {"id":"ob-9","state":"DMQ","sourceId":"10.9.9.9","sender":"CPHL^GeneXpert^6.2","failureReason":"UNREGISTERED_SOURCE",
                "attempts":0,"receivedAt":"2026-09-24T03:00:00Z"}""")));
        when(outboxClient.list("RETRYING")).thenReturn(List.of());

        List<AnalyzerDeliveryIssue> issues = service.getOpenIssues().rows();

        assertEquals(1, issues.size());
        assertNull(issues.get(0).analyzerId());
        assertNull(issues.get(0).analyzerName());
        assertEquals("10.9.9.9", issues.get(0).sourceId());
        assertEquals("the header's sender tells instruments behind one address apart", "CPHL^GeneXpert^6.2",
                issues.get(0).sender());
        assertEquals("UNREGISTERED_SOURCE", issues.get(0).failureReason());
    }

    @Test
    public void retriesAndDismissesThroughTheBridge() throws Exception {
        when(outboxClient.get(anyString())).thenReturn(row("{}"));

        service.retry("ob-1", "17");
        service.dismiss("ob-2", "17");

        verify(outboxClient).retry("ob-1");
        verify(outboxClient).dismiss("ob-2");
    }

    @Test
    public void retainsTheActingUserAndTheNamedAnalyzerForEachAction() throws Exception {
        when(outboxClient.get("ob-1")).thenReturn(row("""
                {"id":"ob-1","state":"PENDING","connectionId":"conn-7","attempts":5}"""));
        when(analyzerService.findByBridgeConnectionId("conn-7"))
                .thenReturn(Optional.of(analyzer("12", "GeneXpert bench 1", "conn-7")));

        service.retry("ob-1", "17");
        service.dismiss("ob-1", "17");

        verify(deliveryActionService).retain("ob-1", AnalyzerDeliveryActionService.RETRY, "12", "17");
        verify(deliveryActionService).retain("ob-1", AnalyzerDeliveryActionService.DISMISS, "12", "17");
        verify(outboxClient, never()).list(anyString());
    }

    @Test
    public void looksUpTheEntryOnlyAfterTheBridgeAcceptsTheAction() throws Exception {
        when(outboxClient.get("ob-1")).thenReturn(row("""
                {"id":"ob-1","state":"PENDING","connectionId":"conn-7"}"""));
        when(analyzerService.findByBridgeConnectionId("conn-7"))
                .thenReturn(Optional.of(analyzer("12", "GeneXpert bench 1", "conn-7")));

        service.retry("ob-1", "17");

        InOrder order = inOrder(outboxClient, deliveryActionService);
        order.verify(outboxClient).retry("ob-1");
        order.verify(outboxClient).get("ob-1");
        order.verify(deliveryActionService).retain("ob-1", AnalyzerDeliveryActionService.RETRY, "12", "17");
    }

    @Test
    public void recordsNothingWhenTheBridgeRefusesARetry() {
        doThrow(new BridgeAnalyzerConnectionException("analyzer.deliveryIssues.error.bridgeRefused")).when(outboxClient)
                .retry("ob-1");

        assertThrows(BridgeAnalyzerConnectionException.class, () -> service.retry("ob-1", "17"));

        verify(deliveryActionService, never()).retain(anyString(), anyString(), any(), anyString());
    }

    @Test
    public void recordsNothingWhenTheBridgeRefusesADismiss() {
        doThrow(new BridgeAnalyzerConnectionException("analyzer.deliveryIssues.error.bridgeRefused")).when(outboxClient)
                .dismiss("ob-1");

        assertThrows(BridgeAnalyzerConnectionException.class, () -> service.dismiss("ob-1", "17"));

        verify(deliveryActionService, never()).retain(anyString(), anyString(), any(), anyString());
    }

    @Test
    public void retainsTheActionWithoutAnAnalyzerWhenTheSenderIsUnrecognized() throws Exception {
        when(outboxClient.get("ob-9")).thenReturn(row("""
                {"id":"ob-9","state":"DMQ","sourceId":"10.9.9.9","attempts":0,"dismissedAt":"2026-09-30T12:00:00Z"}"""));

        service.dismiss("ob-9", "17");

        verify(deliveryActionService).retain("ob-9", AnalyzerDeliveryActionService.DISMISS, null, "17");
        verify(analyzerService, never()).findByBridgeConnectionId(anyString());
    }

    @Test
    public void stillAttributesTheActionWhenTheEntryCannotBeRead() {
        when(outboxClient.get("ob-1"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.deliveryIssues.error.bridgeUnreachable"));

        service.retry("ob-1", "17");

        verify(outboxClient).retry("ob-1");
        verify(deliveryActionService).retain("ob-1", AnalyzerDeliveryActionService.RETRY, null, "17");
    }

    private static Analyzer analyzer(String id, String name, String connectionId) {
        Analyzer analyzer = new Analyzer();
        analyzer.setId(id);
        analyzer.setName(name);
        analyzer.setBridgeConnectionId(connectionId);
        return analyzer;
    }

    private static JsonNode row(String json) throws Exception {
        return JSON.readTree(json);
    }
}
