package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.dao.AnalyzerMappingDAO;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerActivationRecord;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.audittrail.dao.AuditTrailService;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerLifecycleServiceTest {

    @Mock
    private AnalyzerService analyzerService;
    @Mock
    private AnalyzerMappingDAO mappingDAO;
    @Mock
    private AnalyzerResultsService analyzerResultsService;
    @Mock
    private AnalyzerActivationRecordService activationRecordService;
    @Mock
    private AuditTrailService auditTrailService;
    @Mock
    private BridgeAnalyzerConnectionClient bridgeClient;
    @Mock
    private BridgeProfileCatalogService profileCatalogService;
    @Mock
    private InstrumentRegisterService instrumentRegisterService;
    @Mock
    private InstrumentServiceStatusService serviceStatusService;

    @Mock
    private AnalyzerMethodLinkService methodLinkService;

    private AnalyzerLifecycleService service;

    @Before
    public void setUp() {
        service = new AnalyzerLifecycleServiceImpl(analyzerService, mappingDAO, analyzerResultsService,
                activationRecordService, auditTrailService, bridgeClient, profileCatalogService,
                instrumentRegisterService, serviceStatusService, methodLinkService);
    }

    @Test
    public void anAnalyzerThatIsNotRunningIsRetiredWithItsHistory() {
        given(analyzer(Analyzer.AnalyzerStatus.INACTIVE));

        service.retire("42", "17");

        ArgumentCaptor<Analyzer> saved = ArgumentCaptor.forClass(Analyzer.class);
        InOrder order = inOrder(analyzerService);
        order.verify(analyzerService).findByIdForUpdate("42");
        order.verify(analyzerService).update(saved.capture());
        assertEquals(Analyzer.AnalyzerStatus.RETIRED, saved.getValue().getStatus());
        assertFalse(saved.getValue().isActive());
        assertEquals("17", saved.getValue().getSysUserId());
        InOrder afterSave = inOrder(analyzerService, serviceStatusService);
        afterSave.verify(analyzerService).update(any(Analyzer.class));
        afterSave.verify(serviceStatusService).refresh(eq(Set.of("42")), any(LocalDate.class), eq("17"), eq("Retired"));
    }

    @Test
    public void setupRuntimeMustBeStoppedBeforeRetiringOrDeletingAnInactiveLocalRecord() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.SETUP);
        setup.setBridgeConnectionId("conn-42");
        given(setup);
        when(bridgeClient.getConnection("conn-42")).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper()
                .createObjectNode().put("actualRuntimeState", "ACTIVE"));
        assertThrows(AnalyzerRequestException.class, () -> service.retire("42", "17"));
        assertThrows(AnalyzerRequestException.class, () -> service.delete("42", "17"));
        verify(analyzerService, never()).update(any());
        verify(mappingDAO, never()).deleteAnalyzerWithItsMappings(any());
    }

    @Test
    public void stoppedPairedSetupCanBeRetired() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.SETUP);
        setup.setBridgeConnectionId("conn-42");
        given(setup);
        when(bridgeClient.getConnection("conn-42")).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper()
                .createObjectNode().put("actualRuntimeState", "INACTIVE"));
        service.retire("42", "17");
        verify(analyzerService).update(any());
    }

    @Test
    public void anAnalyzerWhoseConnectionTheBridgeNoLongerHasCanBeRetired() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.SETUP);
        setup.setBridgeConnectionId("conn-42");
        given(setup);
        when(bridgeClient.getConnection("conn-42"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound"));

        service.retire("42", "17");

        ArgumentCaptor<Analyzer> saved = ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).update(saved.capture());
        assertEquals(Analyzer.AnalyzerStatus.RETIRED, saved.getValue().getStatus());
        verify(profileCatalogService).getCatalog();
    }

    @Test
    public void missingConnectionIsConfirmedOnTheOwningBridge() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.SETUP);
        setup.setBridgeId("9");
        setup.setBridgeConnectionId("conn-42");
        given(setup);
        var remote = org.mockito.Mockito.mock(BridgeAnalyzerConnectionClient.class);
        var catalog = org.mockito.Mockito.mock(BridgeProfileCatalogService.class);
        when(bridgeClient.remote("9")).thenReturn(remote);
        when(profileCatalogService.remote("9")).thenReturn(catalog);
        when(remote.getConnection("conn-42"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound"));

        service.retire("42", "17");

        verify(catalog).getCatalog();
        verify(profileCatalogService, never()).getCatalog();
        verify(bridgeClient, never()).getConnection(any());
        verify(analyzerService).update(any());
    }

    @Test
    public void aNamedBridgeWhoseKeyCannotBeReadIsReportedAsUnreachable() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.SETUP);
        setup.setBridgeId("9");
        setup.setBridgeConnectionId("conn-42");
        given(setup);
        when(bridgeClient.remote("9"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));
        org.mockito.Mockito.lenient().when(profileCatalogService.remote("9"))
                .thenThrow(BridgeProfileCatalogException.notPaired(null));

        assertEquals("analyzer.bridge.connection.unreachable",
                assertThrows(BridgeAnalyzerConnectionException.class, () -> service.retire("42", "17")).messageKey());

        verify(analyzerService, never()).update(any());
    }

    @Test
    public void aConnectionTheBridgeCannotReadDoesNotCountAsStopped() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.SETUP);
        setup.setBridgeConnectionId("conn-42");
        given(setup);
        when(bridgeClient.getConnection("conn-42"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));
        assertEquals("analyzer.bridge.connection.unreachable",
                assertThrows(BridgeAnalyzerConnectionException.class, () -> service.retire("42", "17")).messageKey());

        doThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound")).when(bridgeClient)
                .getConnection("conn-42");
        when(profileCatalogService.getCatalog()).thenThrow(new BridgeProfileCatalogException("Bridge is down"));
        assertEquals("a 404 from an address that is not the Bridge proves nothing",
                "analyzer.bridge.connection.notFound",
                assertThrows(BridgeAnalyzerConnectionException.class, () -> service.delete("42", "17")).messageKey());

        verify(analyzerService, never()).update(any());
        verify(mappingDAO, never()).deleteAnalyzerWithItsMappings(any());
    }

    @Test
    public void aRunningAnalyzerIsDeactivatedBeforeItCanBeRetired() {
        given(analyzer(Analyzer.AnalyzerStatus.ACTIVE));

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.retire("42", "17"));

        assertEquals("analyzer.lifecycle.error.running", refused.messageKey());
        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void setupReceptionMustStopBeforeRetirementEvenThoughTheAnalyzerIsInactive() {
        Analyzer setup = analyzer(Analyzer.AnalyzerStatus.VALIDATION);
        setup.setActive(false);
        given(setup);

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.retire("42", "17"));

        assertEquals("analyzer.lifecycle.error.running", refused.messageKey());
        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void aRetiredAnalyzerIsRestoredInactive() {
        given(analyzer(Analyzer.AnalyzerStatus.RETIRED));

        service.restore("42", "17");

        ArgumentCaptor<Analyzer> saved = ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).update(saved.capture());
        assertEquals(Analyzer.AnalyzerStatus.INACTIVE, saved.getValue().getStatus());
        InOrder order = inOrder(instrumentRegisterService, analyzerService);
        order.verify(instrumentRegisterService).requireFreeInRegister(eq("42"), any(), any(), any());
        order.verify(analyzerService).update(any(Analyzer.class));
        verify(serviceStatusService).refresh(eq(Set.of("42")), any(LocalDate.class), eq("17"), eq("Restored"));
    }

    @Test
    public void aRetiredAnalyzerWhoseNameIsNowTakenIsNotRestored() {
        given(analyzer(Analyzer.AnalyzerStatus.RETIRED));
        doThrow(new AnalyzerRequestException("analyzer.instrument.error.nameTaken", "Name taken"))
                .when(instrumentRegisterService).requireFreeInRegister(eq("42"), any(), any(), any());

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.restore("42", "17"));

        assertEquals("analyzer.instrument.error.nameTaken", refused.messageKey());
        verify(analyzerService, never()).update(any(Analyzer.class));
        verify(serviceStatusService, never()).refresh(any(), any(), any(), any());
    }

    @Test
    public void anAnalyzerNeverUsedIsDeletedWithItsMappings() {
        given(analyzer(Analyzer.AnalyzerStatus.SETUP));
        when(analyzerResultsService.getResultsbyAnalyzer("42")).thenReturn(List.of());
        when(activationRecordService.findByAnalyzerId("42")).thenReturn(List.of());

        service.delete("42", "17");

        InOrder order = inOrder(auditTrailService, mappingDAO);
        order.verify(auditTrailService).saveHistory(isNull(), any(Analyzer.class), eq("17"), eq("D"), eq("analyzer"));
        order.verify(mappingDAO).deleteAnalyzerWithItsMappings("42");
    }

    @Test
    public void anAnalyzerWithResultsOrActivationsIsNotDeleted() {
        given(analyzer(Analyzer.AnalyzerStatus.INACTIVE));
        when(analyzerResultsService.getResultsbyAnalyzer("42")).thenReturn(List.of(new AnalyzerResults()));

        AnalyzerRequestException withResults = assertThrows(AnalyzerRequestException.class,
                () -> service.delete("42", "17"));

        when(analyzerResultsService.getResultsbyAnalyzer("42")).thenReturn(List.of());
        when(activationRecordService.findByAnalyzerId("42")).thenReturn(List.of(new AnalyzerActivationRecord()));
        AnalyzerRequestException activated = assertThrows(AnalyzerRequestException.class,
                () -> service.delete("42", "17"));

        assertEquals("analyzer.lifecycle.error.inUse", withResults.messageKey());
        assertEquals("analyzer.lifecycle.error.inUse", activated.messageKey());
        verify(mappingDAO, never()).deleteAnalyzerWithItsMappings(any());
    }

    @Test
    public void anAnalyzerSomethingElseStillRefersToIsNotDeleted() {
        given(analyzer(Analyzer.AnalyzerStatus.INACTIVE));
        when(analyzerResultsService.getResultsbyAnalyzer("42")).thenReturn(List.of());
        when(activationRecordService.findByAnalyzerId("42")).thenReturn(List.of());
        doThrow(new jakarta.persistence.PersistenceException("violates foreign key constraint")).when(mappingDAO)
                .deleteAnalyzerWithItsMappings("42");

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.delete("42", "17"));

        assertEquals("analyzer.lifecycle.error.inUse", refused.messageKey());
    }

    @Test
    public void migratedActivationDatePreventsDeletionWithoutNewActivationRecords() {
        Analyzer migrated = analyzer(Analyzer.AnalyzerStatus.INACTIVE);
        migrated.setLastActivatedDate(new java.util.Date(1234));
        given(migrated);
        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.delete("42", "17"));
        assertEquals("analyzer.lifecycle.error.inUse", refused.messageKey());
        verify(mappingDAO, never()).deleteAnalyzerWithItsMappings(any());
        verify(auditTrailService, never()).saveHistory(any(), any(), any(), any(), any());
    }

    @Test
    public void anInstrumentThatDoesNotSendResultsIsRetiredNeverDeleted() {
        Analyzer balance = analyzer(Analyzer.AnalyzerStatus.INACTIVE);
        balance.setSendsResults(false);
        given(balance);

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.delete("42", "17"));

        assertEquals("analyzer.instrument.error.neverDeleted", refused.messageKey());
        verify(mappingDAO, never()).deleteAnalyzerWithItsMappings(any());
        verify(auditTrailService, never()).saveHistory(any(), any(), any(), any(), any());
    }

    private void given(Analyzer analyzer) {
        when(analyzerService.findByIdForUpdate("42")).thenReturn(Optional.of(analyzer));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
    }

    private static Analyzer analyzer(Analyzer.AnalyzerStatus status) {
        Analyzer analyzer = new Analyzer();
        analyzer.setId("42");
        analyzer.setName("Bench 1");
        analyzer.setStatus(status);
        analyzer.setActive(status == Analyzer.AnalyzerStatus.ACTIVE);
        return analyzer;
    }
}
