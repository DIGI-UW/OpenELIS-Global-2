package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.function.Supplier;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.form.AnalyzerInstanceRequest;
import org.openelisglobal.analyzer.valueholder.Analyzer;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerInstanceServiceTest {

    private static final String PROFILE_FINGERPRINT = "sha256:" + "1".repeat(64);

    private static final String ADOPTED_FINGERPRINT = "sha256:" + "5".repeat(64);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Mock
    private AnalyzerInstanceLocalStateService localStateService;

    @Mock
    private BridgeAnalyzerConnectionClient bridgeClient;

    @Mock
    private AnalyzerActivationService activationService;

    private AnalyzerInstanceService service;
    private AnalyzerInstanceRequest request;
    private AnalyzerInstanceState localState;
    private ObjectNode bridgeConnection;

    @Before
    public void setUp() {
        request = new AnalyzerInstanceRequest();
        request.setName("Synthetic bench 1");
        request.setProfileId("fixture.synthetic-connection");
        request.setProfileRevision(3);
        request.setTestUnitIds(List.of("7"));

        localState = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"), "fixture.synthetic-connection",
                3, PROFILE_FINGERPRINT, null, Analyzer.AnalyzerStatus.SETUP, 0L, null);
        bridgeConnection = connection("bridge-connection-42");
        when(localStateService.create(request, "17")).thenReturn(localState);
        when(localStateService.get("42")).thenReturn(localState.withBridgeConnectionId("bridge-connection-42"));
        when(localStateService.update("42", request, "17"))
                .thenReturn(localState.withBridgeConnectionId("bridge-connection-42"));
        when(bridgeClient.createConnection(any(ObjectNode.class))).thenReturn(bridgeConnection);
        when(bridgeClient.getConnection("bridge-connection-42")).thenReturn(bridgeConnection);
        when(localStateService.attachBridgeConnection("42", "bridge-connection-42", "17"))
                .thenReturn(localState.withBridgeConnectionId("bridge-connection-42"));

        Supplier<String> requestIds = () -> "create-connection-42";
        service = new AnalyzerInstanceServiceImpl(localStateService, bridgeClient, activationService, requestIds);
    }

    @Test
    public void remoteCreationFailureNeverCreatesAConnectionOnTheDefaultBridge() {
        var remote = org.mockito.Mockito.mock(BridgeAnalyzerConnectionClient.class);
        when(bridgeClient.remote("2")).thenReturn(remote);
        request.setBridgeId("2");
        when(localStateService.create(request, "17")).thenReturn(
                new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"), "fixture.synthetic-connection", 3,
                        PROFILE_FINGERPRINT, null, Analyzer.AnalyzerStatus.SETUP, 0L, "2"));
        when(remote.createConnection(any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("unavailable"));
        service.create(request, "17");
        verify(remote).createConnection(any(ObjectNode.class));
        verify(bridgeClient, org.mockito.Mockito.never()).createConnection(any(ObjectNode.class));
    }

    @Test
    public void createsTheLocalIdentityBeforeRequestingAProfileDefaultedBridgeConnection() {
        AnalyzerInstanceView result = service.create(request, "17");

        ArgumentCaptor<ObjectNode> bridgeRequest = ArgumentCaptor.forClass(ObjectNode.class);
        InOrder order = inOrder(localStateService, bridgeClient);
        order.verify(localStateService).create(request, "17");
        order.verify(bridgeClient).createConnection(bridgeRequest.capture());
        order.verify(localStateService).attachBridgeConnection("42", "bridge-connection-42", "17");

        ObjectNode sent = bridgeRequest.getValue();
        assertEquals("1.0", sent.path("schemaVersion").asText());
        assertEquals("create-connection-42", sent.path("requestId").asText());
        assertEquals("42", sent.path("clientAnalyzerId").asText());
        assertEquals("Synthetic bench 1", sent.path("displayName").asText());
        assertEquals("fixture.synthetic-connection", sent.path("profileRef").path("profileId").asText());
        assertEquals(3, sent.path("profileRef").path("revision").asInt());
        assertEquals(PROFILE_FINGERPRINT, sent.path("profileRef").path("fingerprint").asText());
        assertEquals(JSON.createObjectNode(), sent.path("values"));
        assertEquals("bridge-connection-42", result.state().bridgeConnectionId());
        assertEquals(bridgeConnection, result.connection());
        assertNull(result.connectionErrorKey());
    }

    @Test
    public void forwardsSyntheticConnectionValuesWithoutInterpretingThem() {
        ObjectNode values = JSON.createObjectNode();
        values.put("futureTextField", "configured by the lab");
        values.put("futureNumberField", 4317);
        request.setConnectionValues(values);

        service.create(request, "17");

        ArgumentCaptor<ObjectNode> bridgeRequest = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridgeClient).createConnection(bridgeRequest.capture());
        assertEquals(values, bridgeRequest.getValue().path("values"));
    }

    @Test
    public void keepsTheCommittedLocalSetupAvailableWhenBridgeIsUnavailable() {
        when(bridgeClient.createConnection(any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));

        AnalyzerInstanceView result = service.create(request, "17");

        assertEquals(localState, result.state());
        assertNull(result.connection());
        assertEquals("analyzer.bridge.connection.unreachable", result.connectionErrorKey());
        verify(localStateService, never()).attachBridgeConnection(any(), any(), any());
        assertFalse(result.connected());
    }

    @Test
    public void completingARetainedDraftCreatesAndStoresItsBridgeConnection() {
        when(localStateService.update("42", request, "17")).thenReturn(localState);

        AnalyzerInstanceView result = service.update("42", request, "17");

        ArgumentCaptor<ObjectNode> bridgeRequest = ArgumentCaptor.forClass(ObjectNode.class);
        InOrder order = inOrder(localStateService, bridgeClient);
        order.verify(localStateService).update("42", request, "17");
        order.verify(bridgeClient).createConnection(bridgeRequest.capture());
        order.verify(localStateService).attachBridgeConnection("42", "bridge-connection-42", "17");
        assertEquals("42", bridgeRequest.getValue().path("clientAnalyzerId").asText());
        assertEquals("fixture.synthetic-connection",
                bridgeRequest.getValue().path("profileRef").path("profileId").asText());
        assertEquals("bridge-connection-42", result.state().bridgeConnectionId());
        assertEquals(bridgeConnection, result.connection());
    }

    @Test
    public void reloadsTheReferencedBridgeConnectionWithoutPersistingItsValuesLocally() {
        AnalyzerInstanceView result = service.get("42");

        assertTrue(result.connected());
        assertEquals(bridgeConnection, result.connection());
        verify(localStateService).get("42");
        verify(bridgeClient).getConnection("bridge-connection-42");
    }

    @Test
    public void updatesOnlyTheRequestedSyntheticFieldsWithoutReplayingBridgeState() {
        bridgeConnection.withArray("fields").addObject().put("key", "futureTextField").put("currentValue", "original");
        bridgeConnection.withArray("fields").addObject().put("key", "futureNumberField").put("currentValue", 4100);
        ObjectNode requestedValues = JSON.createObjectNode();
        requestedValues.put("futureNumberField", 4317);
        request.setConnectionValues(requestedValues);
        ObjectNode updatedConnection = bridgeConnection.deepCopy();
        updatedConnection.put("configRevision", 2);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(updatedConnection);

        AnalyzerInstanceView result = service.update("42", request, "17");

        ArgumentCaptor<ObjectNode> updateRequest = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridgeClient).updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                updateRequest.capture());
        ObjectNode sent = updateRequest.getValue();
        assertEquals(1, sent.path("expectedConfigRevision").asInt());
        assertFalse(sent.path("values").has("futureTextField"));
        assertEquals(4317, sent.path("values").path("futureNumberField").asInt());
        assertEquals(updatedConnection, result.connection());
        verify(localStateService).update("42", request, "17");
    }

    @Test
    public void settingAnInactiveAnalyzerUpOnANewTypeMovesItsConnectionWithTheValuesEntered() {
        AnalyzerInstanceState onNewType = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"),
                "fixture.new-type", 1, ADOPTED_FINGERPRINT, "bridge-connection-42", Analyzer.AnalyzerStatus.INACTIVE,
                0L, null);
        when(localStateService.update("42", request, "17")).thenReturn(onNewType);
        request.setConnectionValues(JSON.createObjectNode().put("senderId", "CPHL-GX"));
        ObjectNode moved = bridgeConnection.deepCopy();
        moved.with("profileRef").put("profileId", "fixture.new-type").put("revision", 1);
        moved.put("configRevision", 2);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(moved);

        AnalyzerInstanceView result = service.update("42", request, "17");

        ArgumentCaptor<ObjectNode> updateRequest = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridgeClient).updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                updateRequest.capture());
        ObjectNode sent = updateRequest.getValue();
        assertEquals("fixture.new-type", sent.path("profileRef").path("profileId").asText());
        assertEquals(1, sent.path("profileRef").path("revision").asInt());
        assertEquals("CPHL-GX", sent.path("values").path("senderId").asText());
        assertNull(result.connectionErrorKey());
        assertEquals(moved, result.connection());
    }

    @Test
    public void aRunningAnalyzerWhoseConnectionIsOnAnotherTypeIsNotMovedBySetup() {
        AnalyzerInstanceState running = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"),
                "fixture.new-type", 1, ADOPTED_FINGERPRINT, "bridge-connection-42", Analyzer.AnalyzerStatus.ACTIVE, 0L,
                null);
        when(localStateService.update("42", request, "17")).thenReturn(running);

        AnalyzerInstanceView result = service.update("42", request, "17");

        assertEquals("analyzer.bridge.connection.invalidEvidence", result.connectionErrorKey());
        verify(bridgeClient, never()).updateConnection(any(), any());
    }

    @Test
    public void appliesTheReviewedMappingWithoutRewritingBridgeConfiguration() {
        AnalyzerInstanceState connectedState = localState.withBridgeConnectionId("bridge-connection-42");
        when(localStateService.applyMapping("42", "12", 2, "sha256:" + "3".repeat(64), "17"))
                .thenReturn(connectedState);

        AnalyzerInstanceView result = service.applyMapping("42", "12", 2, "sha256:" + "3".repeat(64), "17");

        assertTrue(result.connected());
        assertEquals(bridgeConnection, result.connection());
        verify(bridgeClient).getConnection("bridge-connection-42");
        verify(bridgeClient, never()).updateConnection(any(), any());
    }

    @Test
    public void applyingAnAdoptedRevisionRepinsTheBridgeConnectionCarryingItsValues() {
        AnalyzerInstanceState adopted = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"),
                "fixture.synthetic-connection", 4, ADOPTED_FINGERPRINT, "bridge-connection-42",
                Analyzer.AnalyzerStatus.SETUP, 0L, null);
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17")).thenReturn(adopted);
        ObjectNode repinned = bridgeConnection.deepCopy();
        repinned.with("profileRef").put("revision", 4).put("fingerprint", ADOPTED_FINGERPRINT);
        repinned.put("configRevision", 2);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(repinned);

        AnalyzerInstanceView result = service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17");

        ArgumentCaptor<ObjectNode> updateRequest = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridgeClient).updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                updateRequest.capture());
        ObjectNode sent = updateRequest.getValue();
        assertEquals(4, sent.path("profileRef").path("revision").asInt());
        assertEquals(ADOPTED_FINGERPRINT, sent.path("profileRef").path("fingerprint").asText());
        assertEquals(1, sent.path("expectedConfigRevision").asInt());
        assertEquals("the Bridge carries the connection's values forward", List.of(), fieldNames(sent.path("values")));
        assertTrue(result.connected());
        assertEquals(repinned, result.connection());
    }

    @Test
    public void applyingAnAdoptedRevisionToARunningAnalyzerRestartsItOnThatRevision() {
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"))
                .thenReturn(adopted(Analyzer.AnalyzerStatus.ACTIVE));
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(repinned());
        when(activationService.reactivate("42", "17"))
                .thenReturn(new AnalyzerActivationResult("42", Analyzer.AnalyzerStatus.ACTIVE, true, true, List.of()));

        AnalyzerInstanceView result = service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17");

        InOrder order = inOrder(bridgeClient, activationService);
        order.verify(bridgeClient).updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class));
        order.verify(activationService).reactivate("42", "17");
        assertNull(result.connectionErrorKey());
    }

    @Test
    public void anAdoptedRevisionARunningAnalyzerCannotRestartOnIsTakenBackAndNothingIsApplied() {
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"))
                .thenReturn(adopted(Analyzer.AnalyzerStatus.ACTIVE));
        ObjectNode repinned = repinned();
        when(bridgeClient.getConnection("bridge-connection-42")).thenReturn(bridgeConnection, repinned);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(repinned, bridgeConnection);
        when(activationService.reactivate("42", "17"))
                .thenReturn(new AnalyzerActivationResult("42", Analyzer.AnalyzerStatus.ACTIVE, false, false,
                        List.of(new AnalyzerActivationBlocker("analyzer.activation.blocker.connection"))));

        BridgeAnalyzerConnectionException refused = assertThrows(BridgeAnalyzerConnectionException.class,
                () -> service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"));

        assertEquals("analyzer.activation.blocker.connection", refused.messageKey());
        List<ObjectNode> sent = sentUpdates(2);
        assertEquals(4, sent.get(0).path("profileRef").path("revision").asInt());
        assertEquals("the connection goes back to the revision it ran on", 3,
                sent.get(1).path("profileRef").path("revision").asInt());
    }

    @Test
    public void aRepinTheBridgeMadeBeforeItsAnswerWasLostIsPutBack() {
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17")).thenReturn(adopted());
        ObjectNode repinned = bridgeConnection.deepCopy();
        repinned.with("profileRef").put("revision", 4).put("fingerprint", ADOPTED_FINGERPRINT);
        when(bridgeClient.getConnection("bridge-connection-42")).thenReturn(bridgeConnection, repinned);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"))
                .thenReturn(bridgeConnection);

        BridgeAnalyzerConnectionException failed = assertThrows(BridgeAnalyzerConnectionException.class,
                () -> service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"));

        assertEquals("analyzer.bridge.connection.unreachable", failed.messageKey());
        assertEquals("pinned back to revision 3", 3,
                sentUpdates(2).get(1).path("profileRef").path("revision").asInt());
    }

    @Test
    public void aRepinTheBridgeNeverMadeIsNotPutBack() {
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17")).thenReturn(adopted());
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));

        assertThrows(BridgeAnalyzerConnectionException.class,
                () -> service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"));

        sentUpdates(1);
    }

    @Test
    public void aConnectionAnotherRequestRepinnedIsLeftAsItIsAndReportedAsNeedingReconciliation() {
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17")).thenReturn(adopted());
        ObjectNode elsewhere = bridgeConnection.deepCopy();
        elsewhere.with("profileRef").put("revision", 5).put("fingerprint", "sha256:" + "9".repeat(64));
        elsewhere.put("configRevision", 2);
        when(bridgeClient.getConnection("bridge-connection-42")).thenReturn(bridgeConnection, elsewhere);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.conflict"));

        BridgeAnalyzerConnectionException failed = assertThrows(BridgeAnalyzerConnectionException.class,
                () -> service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"));

        assertEquals("analyzer.bridge.connection.reconcileRequired", failed.messageKey());
        sentUpdates(1);
    }

    @Test
    public void aConnectionThatCannotBePutBackIsReportedAsNeedingReconciliation() {
        when(localStateService.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17")).thenReturn(adopted());
        when(bridgeClient.getConnection("bridge-connection-42")).thenReturn(bridgeConnection)
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));

        BridgeAnalyzerConnectionException failed = assertThrows(BridgeAnalyzerConnectionException.class,
                () -> service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"));

        assertEquals("analyzer.bridge.connection.reconcileRequired", failed.messageKey());
    }

    @Test
    public void savingStoppedSetupSettingsDoesNotRestartReception() {
        setupReceptionUpdate("INACTIVE");

        AnalyzerInstanceView result = service.update("42", request, "17");

        assertEquals("INACTIVE", result.connection().path("actualRuntimeState").asText());
        verify(activationService, never()).startSetupReception(any(), any());
    }

    @Test
    public void savingRunningSetupSettingsRestoresReception() {
        setupReceptionUpdate("ACTIVE");
        when(activationService.startSetupReception("42", "17")).thenReturn(
                new AnalyzerSetupReceptionResult("42", Analyzer.AnalyzerStatus.VALIDATION, true, List.of()));

        service.update("42", request, "17");

        verify(activationService).startSetupReception("42", "17");
    }

    @Test
    public void savingSettingsOfARunningAnalyzerPutsThemInUse() {
        ObjectNode applied = activeUpdate(2);
        when(activationService.reactivate("42", "17"))
                .thenReturn(new AnalyzerActivationResult("42", Analyzer.AnalyzerStatus.ACTIVE, true, true, List.of()));

        AnalyzerInstanceView result = service.update("42", request, "17");

        InOrder order = inOrder(bridgeClient, activationService);
        order.verify(bridgeClient).updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class));
        order.verify(activationService).reactivate("42", "17");
        assertNull(result.connectionErrorKey());
        assertEquals(applied, result.connection());
    }

    @Test
    public void savedSettingsARunningAnalyzerCannotStartOnAreReportedAsNotInUse() {
        activeUpdate(2);
        when(activationService.reactivate("42", "17"))
                .thenReturn(new AnalyzerActivationResult("42", Analyzer.AnalyzerStatus.ACTIVE, false, false,
                        List.of(new AnalyzerActivationBlocker("analyzer.activation.blocker.mappings"))));

        AnalyzerInstanceView result = service.update("42", request, "17");

        assertEquals("analyzer.activation.blocker.mappings", result.connectionErrorKey());
        assertEquals("the settings are saved", 2, result.connection().path("configRevision").asInt());
        assertEquals("the analyzer runs on its earlier ones", 1,
                result.connection().path("activeRuntimeRef").path("configRevision").asInt());
    }

    @Test
    public void savingUnchangedSettingsDoesNotRestartARunningAnalyzer() {
        activeUpdate(1);

        AnalyzerInstanceView result = service.update("42", request, "17");

        assertNull(result.connectionErrorKey());
        verify(activationService, never()).reactivate(any(), any());
    }

    /**
     * An active analyzer running on revision 1 whose save leaves its connection on
     * this revision; returns the connection once the Bridge runs it.
     */
    private ObjectNode activeUpdate(int savedRevision) {
        AnalyzerInstanceState active = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"),
                "fixture.synthetic-connection", 3, PROFILE_FINGERPRINT, "bridge-connection-42",
                Analyzer.AnalyzerStatus.ACTIVE, 0L, null);
        when(localStateService.update("42", request, "17")).thenReturn(active);
        bridgeConnection.put("actualRuntimeState", "ACTIVE");
        bridgeConnection.putObject("activeRuntimeRef").put("configRevision", 1);
        ObjectNode saved = bridgeConnection.deepCopy().put("configRevision", savedRevision);
        ObjectNode applied = saved.deepCopy();
        applied.putObject("activeRuntimeRef").put("configRevision", savedRevision);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(saved);
        when(bridgeClient.getConnection("bridge-connection-42")).thenReturn(bridgeConnection, applied);
        return applied;
    }

    private void setupReceptionUpdate(String runtimeState) {
        AnalyzerInstanceState setup = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"),
                "fixture.synthetic-connection", 3, PROFILE_FINGERPRINT, "bridge-connection-42",
                Analyzer.AnalyzerStatus.VALIDATION, 0L, null);
        when(localStateService.update("42", request, "17")).thenReturn(setup);
        bridgeConnection.put("actualRuntimeState", runtimeState);
        when(bridgeClient.updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"),
                any(ObjectNode.class))).thenReturn(bridgeConnection.deepCopy().put("actualRuntimeState", "INACTIVE"));
    }

    private AnalyzerInstanceState adopted() {
        return adopted(Analyzer.AnalyzerStatus.SETUP);
    }

    private AnalyzerInstanceState adopted(Analyzer.AnalyzerStatus status) {
        return new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"), "fixture.synthetic-connection", 4,
                ADOPTED_FINGERPRINT, "bridge-connection-42", status, 0L, null);
    }

    private ObjectNode repinned() {
        ObjectNode repinned = bridgeConnection.deepCopy();
        repinned.with("profileRef").put("revision", 4).put("fingerprint", ADOPTED_FINGERPRINT);
        repinned.put("configRevision", 2);
        return repinned;
    }

    private List<ObjectNode> sentUpdates(int count) {
        ArgumentCaptor<ObjectNode> updateRequest = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridgeClient, org.mockito.Mockito.times(count))
                .updateConnection(org.mockito.ArgumentMatchers.eq("bridge-connection-42"), updateRequest.capture());
        return updateRequest.getAllValues();
    }

    private static List<String> fieldNames(com.fasterxml.jackson.databind.JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static ObjectNode connection(String connectionId) {
        ObjectNode connection = JSON.createObjectNode();
        connection.put("schemaVersion", "1.0");
        connection.put("connectionId", connectionId);
        connection.put("clientAnalyzerId", "42");
        connection.put("displayName", "Synthetic bench 1");
        connection.putObject("profileRef").put("profileId", "fixture.synthetic-connection").put("revision", 3)
                .put("fingerprint", PROFILE_FINGERPRINT);
        connection.put("configRevision", 1);
        connection.put("configFingerprint", "sha256:" + "2".repeat(64));
        connection.putArray("fields");
        connection.putObject("readiness").put("ready", true).putArray("blockers");
        connection.put("desiredRuntimeState", "INACTIVE");
        connection.put("actualRuntimeState", "INACTIVE");
        connection.put("updatedAt", "2026-08-24T20:00:00Z");
        return connection;
    }
}
