package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerActivationRecord;
import org.openelisglobal.analyzer.valueholder.AnalyzerMapping;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingConfirmation;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.TestSection;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerActivationServiceTest {

    private static final String ANALYZER_ID = "oe-analyzer-42";
    private static final String CONNECTION_ID = "bridge-connection-7f3c";
    private static final String PROFILE_ID = "fixture.synthetic-socket";
    private static final int PROFILE_REVISION = 2;
    private static final String PROFILE_FINGERPRINT = "sha256:" + "1".repeat(64);
    private static final String RECOGNITION_FINGERPRINT = "sha256:" + "6".repeat(64);
    private static final String ACTOR = "17";
    private static final Instant ACTIVATED_AT = Instant.parse("2026-08-24T19:05:05Z");
    private static final ObjectMapper JSON = new ObjectMapper();

    @Mock
    private AnalyzerService analyzerService;

    @Mock
    private BridgeProfileCatalogService profileCatalogService;

    @Mock
    private AnalyzerMappingService mappingService;

    @Mock
    private AnalyzerMappingConfirmationService confirmationService;

    @Mock
    private TestSectionService testSectionService;

    @Mock
    private BridgeAnalyzerConnectionClient bridgeClient;

    @Mock
    private AnalyzerActivationRecordService activationRecordService;

    private AnalyzerActivationService service;
    private Analyzer analyzer;
    private AnalyzerMappingSnapshot snapshot;
    private AnalyzerMappingConfirmation confirmation;
    private ObjectNode connection;
    private ObjectNode activationAcknowledgement;
    private AnalyzerActivationRecord retained;

    @Before
    public void setUp() throws Exception {
        analyzer = analyzer();
        snapshot = snapshot();
        analyzer.setMapping(snapshot.mapping());
        confirmation = confirmation(snapshot.mapping());
        connection = fixture("analyzer-connection.json");
        connection.put("clientAnalyzerId", ANALYZER_ID);
        activationAcknowledgement = fixture("connection-activate-ack.json");
        // The setup-capable Bridge adds purpose to the older base v1 fixture.
        activationAcknowledgement.put("receptionPurpose", "ROUTINE");
        retained = new AnalyzerActivationRecord();
        retained.setVerificationConfirmation(confirmation);

        when(analyzerService.findByIdForUpdate(ANALYZER_ID)).thenReturn(Optional.of(analyzer));
        when(analyzerService.getWithMapping(ANALYZER_ID)).thenReturn(Optional.of(analyzer));
        when(profileCatalogService.getProfile(PROFILE_ID, PROFILE_REVISION)).thenReturn(profileRevision());
        when(mappingService.findById(snapshot.mapping().getId())).thenReturn(Optional.of(snapshot));
        when(confirmationService.assessCurrent(snapshot))
                .thenReturn(AnalyzerMappingVerificationAssessment.current(confirmation));
        TestSection activeUnit = new TestSection();
        activeUnit.setId("4");
        activeUnit.setIsActive("Y");
        when(testSectionService.get("4")).thenReturn(activeUnit);
        when(bridgeClient.getConnection(CONNECTION_ID)).thenReturn(connection);

        service = new AnalyzerActivationServiceImpl(analyzerService, profileCatalogService, mappingService,
                confirmationService, testSectionService, bridgeClient, activationRecordService,
                Clock.fixed(ACTIVATED_AT, ZoneOffset.UTC), () -> "activate-fixture-004",
                () -> "deactivate-fixture-004");
    }

    @Test
    public void setupReceptionStartsBeforeMappingConfirmationWithoutClinicalActivation() {
        analyzer.setStatus(Analyzer.AnalyzerStatus.SETUP);
        activationAcknowledgement.put("action", "START_SETUP");
        activationAcknowledgement.put("receptionPurpose", "SETUP");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "START_SETUP", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), null, activationAcknowledgement, "SETUP",
                ACTOR)).thenReturn(retained);

        AnalyzerSetupReceptionResult result = service.startSetupReception(ANALYZER_ID, ACTOR);

        assertTrue(result.receiving());
        verify(confirmationService, never()).assessCurrent(snapshot);
        assertEquals(Analyzer.AnalyzerStatus.VALIDATION, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        assertNull(analyzer.getLastActivatedDate());
        verify(activationRecordService).retain(analyzer, snapshot.mapping(), null, activationAcknowledgement, "SETUP",
                ACTOR);
    }

    @Test
    public void routineAnalyzersCannotBeChangedToSetupReception() {
        analyzer.setLastActivatedDate(java.util.Date.from(ACTIVATED_AT));
        assertFalse(service.startSetupReception(ANALYZER_ID, ACTOR).receiving());
        verify(bridgeClient, never()).applyRuntimeCommand(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
    }

    @Test
    public void failedSetupAcknowledgementLeavesAnalyzerInactive() {
        analyzer.setStatus(Analyzer.AnalyzerStatus.SETUP);
        activationAcknowledgement.put("action", "START_SETUP");
        activationAcknowledgement.put("receptionPurpose", "SETUP");
        ObjectNode wrong = activationAcknowledgement.deepCopy();
        wrong.put("configRevision", 99);
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "START_SETUP", "activate-fixture-004"))
                .thenReturn(wrong);
        assertFalse(service.startSetupReception(ANALYZER_ID, ACTOR).receiving());
        assertEquals(Analyzer.AnalyzerStatus.SETUP, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        verify(activationRecordService, never()).retain(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void failedSetupPersistenceStopsTheNewlyStartedTransport() {
        analyzer.setStatus(Analyzer.AnalyzerStatus.SETUP);
        connection.put("actualRuntimeState", "INACTIVE");
        activationAcknowledgement.put("action", "START_SETUP");
        activationAcknowledgement.put("receptionPurpose", "SETUP");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "START_SETUP", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), null, activationAcknowledgement, "SETUP",
                ACTOR)).thenThrow(new IllegalStateException("audit unavailable"));
        assertThrows(IllegalStateException.class, () -> service.startSetupReception(ANALYZER_ID, ACTOR));
        assertEquals(Analyzer.AnalyzerStatus.SETUP, analyzer.getStatus());
        verify(bridgeClient).applyRuntimeCommand(CONNECTION_ID, 4, "DEACTIVATE", "deactivate-fixture-004");
    }

    @Test
    public void validationStateDoesNotHideNewReceptionAfterBridgeRestart() {
        assertSetupPersistenceFailureRestoresReception("INACTIVE", true);
    }

    @Test
    public void failedSetupPersistenceKeepsPreviouslyRunningReception() {
        assertSetupPersistenceFailureRestoresReception("ACTIVE", false);
    }

    private void assertSetupPersistenceFailureRestoresReception(String priorRuntimeState, boolean expectStop) {
        analyzer.setStatus(Analyzer.AnalyzerStatus.VALIDATION);
        connection.put("actualRuntimeState", priorRuntimeState);
        activationAcknowledgement.put("action", "START_SETUP");
        activationAcknowledgement.put("receptionPurpose", "SETUP");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "START_SETUP", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), null, activationAcknowledgement, "SETUP",
                ACTOR)).thenThrow(new IllegalStateException("audit unavailable"));
        assertThrows(IllegalStateException.class, () -> service.startSetupReception(ANALYZER_ID, ACTOR));
        assertUnchanged();
        verify(bridgeClient, times(expectStop ? 1 : 0)).applyRuntimeCommand(CONNECTION_ID, 4, "DEACTIVATE",
                "deactivate-fixture-004");
    }

    @Test
    public void setupCommandCannotSucceedWithRoutineReceptionAcknowledgement() {
        activationAcknowledgement.put("action", "START_SETUP");
        activationAcknowledgement.put("receptionPurpose", "ROUTINE");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "START_SETUP", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        assertFalse(service.startSetupReception(ANALYZER_ID, ACTOR).receiving());
        verify(activationRecordService, never()).retain(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void activatesOnlyTheExactSavedBridgeConnectionRevision() {
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), confirmation, activationAcknowledgement,
                "ACTIVE", ACTOR)).thenReturn(retained);

        AnalyzerActivationResult result = service.activate(ANALYZER_ID, ACTOR);

        assertTrue(result.activated());
        assertEquals(Analyzer.AnalyzerStatus.ACTIVE, analyzer.getStatus());
        assertTrue(analyzer.isActive());
        assertEquals(retained, analyzer.getLatestActivationRecord());
        assertEquals(ACTIVATED_AT, analyzer.getLastActivatedDate().toInstant());
        InOrder order = inOrder(bridgeClient, activationRecordService, analyzerService);
        order.verify(analyzerService).findByIdForUpdate(ANALYZER_ID);
        order.verify(bridgeClient).getConnection(CONNECTION_ID);
        order.verify(bridgeClient).applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004");
        order.verify(activationRecordService).retain(analyzer, snapshot.mapping(), confirmation,
                activationAcknowledgement, "ACTIVE", ACTOR);
        order.verify(analyzerService).update(analyzer);
    }

    @Test
    public void clinicalActivationRequiresAnExplicitRoutinePurpose() {
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        for (String purpose : new String[] { "", "SETUP", "routine", "UNKNOWN" }) {
            activationAcknowledgement.put("receptionPurpose", purpose);
            assertFalse(service.activate(ANALYZER_ID, ACTOR).activated());
        }
        activationAcknowledgement.remove("receptionPurpose");
        assertFalse(service.activate(ANALYZER_ID, ACTOR).activated());
        verify(activationRecordService, never()).retain(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void aRetiredAnalyzerIsRestoredBeforeItCanBeActivated() {
        analyzer.setStatus(Analyzer.AnalyzerStatus.RETIRED);

        AnalyzerActivationResult result = service.activate(ANALYZER_ID, ACTOR);

        assertFalse(result.activated());
        assertTrue(result.blockers().stream().map(AnalyzerActivationBlocker::code).toList()
                .contains("analyzer.activation.blocker.retired"));
        assertEquals(Analyzer.AnalyzerStatus.RETIRED, analyzer.getStatus());
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), any(), any());
    }

    @Test
    public void readinessReadsButDoesNotMutateTheSavedConnection() {
        AnalyzerActivationResult result = service.readiness(ANALYZER_ID);

        assertTrue(result.ready());
        assertFalse(result.activated());
        verify(bridgeClient).getConnection(CONNECTION_ID);
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), any(), any());
        verify(activationRecordService, never()).retain(any(), any(), any(), any(), any(), any());
        verify(analyzerService, never()).update(any(Analyzer.class));
        verify(analyzerService, never()).findByIdForUpdate(any());
        assertUnchanged();
    }

    @Test
    public void aTypeFileEditedUnderItsRevisionDoesNotBlockActivation() {
        BridgeProfileCatalog.ProfileRevision edited = profileRevision();
        ((ObjectNode) edited.profile().path("catalog")).put("revisionFingerprint", "sha256:" + "9".repeat(64));
        when(profileCatalogService.getProfile(PROFILE_ID, PROFILE_REVISION)).thenReturn(edited);
        connection.withObject("profileRef").put("fingerprint", "sha256:" + "9".repeat(64));

        AnalyzerActivationResult result = service.readiness(ANALYZER_ID);

        assertTrue(result.blockers().toString(), result.ready());
    }

    @Test
    public void reportsEveryBridgeReadinessBlockerWithoutInterpretingProfileFields() {
        connection.with("readiness").put("ready", false);
        connection.with("readiness").putArray("blockers").addObject().put("key", "listener-port")
                .put("messageKey", "analyzer.connection.listenerPort.unavailable").putArray("fieldKeys")
                .add("listenerPort");

        AnalyzerActivationResult result = service.readiness(ANALYZER_ID);

        assertEquals(List.of("analyzer.connection.listenerPort.unavailable"),
                result.blockers().stream().map(AnalyzerActivationBlocker::code).toList());
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), any(), any());
    }

    @Test
    public void aConnectionThatFailedToRestoreIsActivatedBecauseActivatingRestoresIt() {
        connection.with("readiness").put("ready", false);
        connection.with("readiness").putArray("blockers").addObject().put("key", "restore-failed").put("messageKey",
                "analyzer.connection.readiness.restoreFailed");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), confirmation, activationAcknowledgement,
                "ACTIVE", ACTOR)).thenReturn(retained);

        assertTrue(service.readiness(ANALYZER_ID).ready());
        AnalyzerActivationResult result = service.activate(ANALYZER_ID, ACTOR);

        assertTrue(result.activated());
        verify(bridgeClient).applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004");
    }

    @Test
    public void aFailedRestoreDoesNotHideAnotherBridgeBlocker() {
        connection.with("readiness").put("ready", false);
        var bridgeBlockers = connection.with("readiness").putArray("blockers");
        bridgeBlockers.addObject().put("key", "restore-failed").put("messageKey",
                "analyzer.connection.readiness.restoreFailed");
        bridgeBlockers.addObject().put("key", "listener-port").put("messageKey",
                "analyzer.connection.listenerPort.unavailable");

        AnalyzerActivationResult result = service.readiness(ANALYZER_ID);

        assertEquals(List.of("analyzer.connection.listenerPort.unavailable"),
                result.blockers().stream().map(AnalyzerActivationBlocker::code).toList());
    }

    @Test
    public void rejectsAConnectionOwnedByAnotherOpenElisAnalyzer() {
        connection.put("clientAnalyzerId", "another-analyzer");

        AnalyzerActivationResult result = service.readiness(ANALYZER_ID);

        assertEquals(List.of("analyzer.activation.blocker.connection"),
                result.blockers().stream().map(AnalyzerActivationBlocker::code).toList());
    }

    @Test
    public void requiresCurrentLocalMappingApproval() {
        when(confirmationService.assessCurrent(snapshot))
                .thenReturn(new AnalyzerMappingVerificationAssessment(false, confirmation));

        AnalyzerActivationResult result = service.readiness(ANALYZER_ID);

        assertEquals(List.of("analyzer.activation.blocker.mappings"),
                result.blockers().stream().map(AnalyzerActivationBlocker::code).toList());
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), any(), any());
    }

    @Test
    public void rejectedActivationAcknowledgementNeverChangesOpenElisState() {
        activationAcknowledgement.put("outcome", "REJECTED");
        activationAcknowledgement.put("actualRuntimeState", "INACTIVE");
        activationAcknowledgement.putArray("blockers").addObject().put("key", "listener-port").put("messageKey",
                "analyzer.connection.listenerPort.unavailable");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);

        AnalyzerActivationResult result = service.activate(ANALYZER_ID, ACTOR);

        assertFalse(result.activated());
        assertEquals(List.of("analyzer.connection.listenerPort.unavailable"),
                result.blockers().stream().map(AnalyzerActivationBlocker::code).toList());
        verify(activationRecordService, never()).retain(any(), any(), any(), any(), any(), any());
        verify(analyzerService, never()).update(any(Analyzer.class));
        assertUnchanged();
    }

    @Test
    public void compensatesOnlyANewlyAppliedActivationWhenLocalPersistenceFails() throws Exception {
        ObjectNode deactivationAcknowledgement = fixture("connection-deactivate-ack.json");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), confirmation, activationAcknowledgement,
                "ACTIVE", ACTOR)).thenReturn(retained);
        doThrow(new IllegalStateException("database unavailable")).when(analyzerService).update(analyzer);
        when(bridgeClient.applyRuntimeCommand(eq(CONNECTION_ID), eq(4), eq("DEACTIVATE"), any(String.class)))
                .thenReturn(deactivationAcknowledgement);

        assertThrows(IllegalStateException.class, () -> service.activate(ANALYZER_ID, ACTOR));

        verify(bridgeClient).applyRuntimeCommand(eq(CONNECTION_ID), eq(4), eq("DEACTIVATE"), any(String.class));
        assertUnchanged();
    }

    @Test
    public void failedRestoreKeepsActiveIntentWhenRetainingOrUpdatingLocalStateFails() {
        analyzer.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        analyzer.setActive(true);
        connection.with("readiness").put("ready", false);
        connection.with("readiness").putArray("blockers").addObject().put("key", "restore-failed").put("messageKey",
                "analyzer.connection.readiness.restoreFailed");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "ACTIVATE", "activate-fixture-004"))
                .thenReturn(activationAcknowledgement);
        when(activationRecordService.retain(analyzer, snapshot.mapping(), confirmation, activationAcknowledgement,
                "ACTIVE", ACTOR)).thenThrow(new IllegalStateException("retain failed"));
        assertThrows(IllegalStateException.class, () -> service.activate(ANALYZER_ID, ACTOR));
        org.mockito.Mockito.doReturn(retained).when(activationRecordService).retain(analyzer, snapshot.mapping(),
                confirmation, activationAcknowledgement, "ACTIVE", ACTOR);
        doThrow(new IllegalStateException("update failed")).when(analyzerService).update(analyzer);
        assertThrows(IllegalStateException.class, () -> service.activate(ANALYZER_ID, ACTOR));
        assertEquals(Analyzer.AnalyzerStatus.ACTIVE, analyzer.getStatus());
        assertTrue(analyzer.isActive());
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), eq("DEACTIVATE"), any());
    }

    @Test
    public void deactivatesTheExactSavedBridgeConnectionRevision() throws Exception {
        ObjectNode deactivationAcknowledgement = fixture("connection-deactivate-ack.json");
        analyzer.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        analyzer.setActive(true);
        analyzer.setLatestActivationRecord(retained);
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "DEACTIVATE", "deactivate-fixture-004"))
                .thenReturn(deactivationAcknowledgement);
        when(confirmationService.findForMapping("41")).thenReturn(Optional.of(confirmation));
        when(activationRecordService.retain(analyzer, snapshot.mapping(), confirmation, deactivationAcknowledgement,
                "INACTIVE", ACTOR)).thenReturn(retained);

        AnalyzerDeactivationResult result = service.deactivate(ANALYZER_ID, ACTOR);

        assertTrue(result.deactivated());
        assertEquals(Analyzer.AnalyzerStatus.INACTIVE, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        verify(bridgeClient).applyRuntimeCommand(CONNECTION_ID, 4, "DEACTIVATE", "deactivate-fixture-004");
        verify(activationRecordService).retain(analyzer, snapshot.mapping(), confirmation, deactivationAcknowledgement,
                "INACTIVE", ACTOR);
        verify(analyzerService).update(analyzer);
    }

    @Test
    public void deactivatingAfterANewMappingWasAppliedRecordsTheConfirmationOfTheMappingInForce() throws Exception {
        AnalyzerMapping activatedUnder = new AnalyzerMapping();
        activatedUnder.setId("40");
        AnalyzerActivationRecord activation = new AnalyzerActivationRecord();
        activation.setVerificationConfirmation(confirmation(activatedUnder));
        analyzer.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        analyzer.setActive(true);
        analyzer.setLatestActivationRecord(activation);
        ObjectNode deactivationAcknowledgement = fixture("connection-deactivate-ack.json");
        when(bridgeClient.applyRuntimeCommand(CONNECTION_ID, 4, "DEACTIVATE", "deactivate-fixture-004"))
                .thenReturn(deactivationAcknowledgement);
        when(confirmationService.findForMapping("41")).thenReturn(Optional.of(confirmation));
        when(activationRecordService.retain(analyzer, snapshot.mapping(), confirmation, deactivationAcknowledgement,
                "INACTIVE", ACTOR)).thenReturn(retained);

        AnalyzerDeactivationResult result = service.deactivate(ANALYZER_ID, ACTOR);

        assertTrue(result.deactivated());
        verify(activationRecordService).retain(analyzer, snapshot.mapping(), confirmation, deactivationAcknowledgement,
                "INACTIVE", ACTOR);
    }

    @Test
    public void resetsAnAnalyzerWhoseProfileTheBridgeNoLongerHasAsTheUpgradeMigrationDoes() {
        connection.putObject("readiness").put("ready", false).putArray("blockers").addObject()
                .put("key", "profile-unavailable")
                .put("messageKey", "analyzer.connection.readiness.profileUnavailable");
        analyzer.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        analyzer.setActive(true);
        analyzer.setLatestActivationRecord(retained);
        analyzer.setLastActivatedDate(java.util.Date.from(ACTIVATED_AT));

        service.resetUnavailableProfile(ANALYZER_ID, ACTOR);

        assertNull(analyzer.getMapping());
        assertEquals(Analyzer.AnalyzerStatus.INACTIVE, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        assertEquals(ACTOR, analyzer.getSysUserId());
        // Identity, name, lab units, connection and activation history stay.
        assertEquals("Lab analyzer", analyzer.getName());
        assertEquals(List.of("4"), analyzer.getTestUnitIds());
        assertEquals(CONNECTION_ID, analyzer.getBridgeConnectionId());
        assertEquals(retained, analyzer.getLatestActivationRecord());
        assertEquals(ACTIVATED_AT, analyzer.getLastActivatedDate().toInstant());
        verify(analyzerService).update(analyzer);
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), any(), any());
    }

    @Test
    public void resettingARetiredAnalyzerLeavesItRetired() {
        connection.putObject("readiness").put("ready", false).putArray("blockers").addObject()
                .put("key", "profile-unavailable")
                .put("messageKey", "analyzer.connection.readiness.profileUnavailable");
        analyzer.setStatus(Analyzer.AnalyzerStatus.RETIRED);
        analyzer.setActive(false);

        service.resetUnavailableProfile(ANALYZER_ID, ACTOR);

        assertNull(analyzer.getMapping());
        assertEquals(Analyzer.AnalyzerStatus.RETIRED, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        assertEquals(ACTOR, analyzer.getSysUserId());
        verify(analyzerService).update(analyzer);
    }

    @Test
    public void refusesToResetAnAnalyzerWhoseProfileIsStillAvailable() {
        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.resetUnavailableProfile(ANALYZER_ID, ACTOR));

        assertEquals("analyzer.reset.error.profileAvailable", refused.messageKey());
        assertEquals(snapshot.mapping(), analyzer.getMapping());
        verify(analyzerService, never()).update(any());
    }

    @Test
    public void refusesToResetAnAnalyzerWhileTheBridgeIsOnlyUnreachable() {
        when(bridgeClient.getConnection(CONNECTION_ID))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.connection.unreachable"));
        when(profileCatalogService.getProfile(PROFILE_ID, PROFILE_REVISION))
                .thenThrow(new BridgeProfileCatalogException("Bridge is down"));

        assertThrows(AnalyzerRequestException.class, () -> service.resetUnavailableProfile(ANALYZER_ID, ACTOR));

        assertEquals(snapshot.mapping(), analyzer.getMapping());
        verify(analyzerService, never()).update(any());
    }

    @Test
    public void resetsAnAnalyzerWhoseConnectionTheBridgeNoLongerHasAndLetsItConnectAgain() {
        when(bridgeClient.getConnection(CONNECTION_ID))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound"));
        analyzer.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        analyzer.setActive(true);
        analyzer.setLatestActivationRecord(retained);
        analyzer.setLastActivatedDate(java.util.Date.from(ACTIVATED_AT));

        service.resetUnavailableProfile(ANALYZER_ID, ACTOR);

        assertNull(analyzer.getMapping());
        assertNull("a new connection is made when a type is chosen", analyzer.getBridgeConnectionId());
        assertEquals(Analyzer.AnalyzerStatus.INACTIVE, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        assertEquals("Lab analyzer", analyzer.getName());
        assertEquals(List.of("4"), analyzer.getTestUnitIds());
        assertEquals(retained, analyzer.getLatestActivationRecord());
        verify(profileCatalogService).getCatalog();
        verify(analyzerService).update(analyzer);
        verify(bridgeClient, never()).applyRuntimeCommand(any(), any(Integer.class), any(), any());
    }

    @Test
    public void resettingARetiredAnalyzerWhoseConnectionIsGoneLeavesItRetired() {
        when(bridgeClient.getConnection(CONNECTION_ID))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound"));
        analyzer.setStatus(Analyzer.AnalyzerStatus.RETIRED);
        analyzer.setActive(false);

        service.resetUnavailableProfile(ANALYZER_ID, ACTOR);

        assertNull(analyzer.getMapping());
        assertNull(analyzer.getBridgeConnectionId());
        assertEquals(Analyzer.AnalyzerStatus.RETIRED, analyzer.getStatus());
    }

    @Test
    public void refusesToResetForAMissingConnectionUnlessTheBridgeAnswersOtherwise() {
        when(bridgeClient.getConnection(CONNECTION_ID))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound"));
        when(profileCatalogService.getCatalog()).thenThrow(new BridgeProfileCatalogException("Bridge is down"));

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.resetUnavailableProfile(ANALYZER_ID, ACTOR));

        assertEquals("analyzer.reset.error.profileAvailable", refused.messageKey());
        assertEquals(snapshot.mapping(), analyzer.getMapping());
        assertEquals(CONNECTION_ID, analyzer.getBridgeConnectionId());
        verify(analyzerService, never()).update(any());
    }

    @Test
    public void resettingAnAnalyzerThatWasAlreadyResetChangesNothing() {
        analyzer.setMapping(null);
        analyzer.setStatus(Analyzer.AnalyzerStatus.INACTIVE);

        service.resetUnavailableProfile(ANALYZER_ID, ACTOR);

        verify(analyzerService, never()).update(any());
    }

    private void assertUnchanged() {
        assertEquals(Analyzer.AnalyzerStatus.VALIDATION, analyzer.getStatus());
        assertFalse(analyzer.isActive());
        assertNull(analyzer.getLatestActivationRecord());
        assertNull(analyzer.getLastActivatedDate());
        assertNull(analyzer.getSysUserId());
    }

    private static Analyzer analyzer() {
        Analyzer analyzer = new Analyzer();
        analyzer.setId(ANALYZER_ID);
        analyzer.setName("Lab analyzer");
        analyzer.setBridgeConnectionId(CONNECTION_ID);
        analyzer.setStatus(Analyzer.AnalyzerStatus.VALIDATION);
        analyzer.setActive(false);
        analyzer.setTestUnitIds(List.of("4"));
        return analyzer;
    }

    private static AnalyzerMappingSnapshot snapshot() {
        AnalyzerMapping revision = new AnalyzerMapping();
        revision.setId("41");
        revision.setProfileId(PROFILE_ID);
        revision.setProfileRevision(PROFILE_REVISION);
        revision.setProfileFingerprint(PROFILE_FINGERPRINT);
        revision.setMappingFingerprint("sha256:" + "5".repeat(64));
        return new AnalyzerMappingSnapshot(revision, List.of(), List.of());
    }

    private static AnalyzerMappingConfirmation confirmation(AnalyzerMapping revision) {
        AnalyzerMappingConfirmation confirmation = new AnalyzerMappingConfirmation();
        confirmation.setId("51");
        confirmation.setMapping(revision);
        confirmation.setProfileId(PROFILE_ID);
        confirmation.setProfileRevision(PROFILE_REVISION);
        confirmation.setProfileRevisionFingerprint(PROFILE_FINGERPRINT);
        confirmation.setMappingFingerprint(revision.getMappingFingerprint());
        confirmation.setRecognitionFingerprint(RECOGNITION_FINGERPRINT);
        return confirmation;
    }

    private static BridgeProfileCatalog.ProfileRevision profileRevision() {
        ObjectNode profile = JSON.createObjectNode();
        profile.putObject("profileMeta").put("id", PROFILE_ID).put("displayName", "Synthetic socket analyzer");
        profile.putObject("catalog").put("revision", PROFILE_REVISION).put("revisionFingerprint", PROFILE_FINGERPRINT)
                .put("source", "TEST").put("status", "ACTIVE");
        profile.putObject("protocol").put("name", "ASTM");
        BridgeProfileCatalog.ControlRecognitionSummary recognition = new BridgeProfileCatalog.ControlRecognitionSummary(
                RECOGNITION_FINGERPRINT, "NONE", "No automated control recognition", true, List.of());
        return new BridgeProfileCatalog.ProfileRevision(profile, JSON.createObjectNode(), recognition);
    }

    private static ObjectNode fixture(String name) throws Exception {
        String json = Files.readString(
                Path.of("tools", "openelis-analyzer-bridge", "contracts", "analyzer", "v1", "fixtures", name));
        return (ObjectNode) JSON.readTree(json);
    }
}
