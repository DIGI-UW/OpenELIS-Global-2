package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.form.AnalyzerInstanceRequest;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMapping;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerInstanceLocalStateServiceTest {

    private static final String FINGERPRINT = "sha256:" + "1".repeat(64);

    @Mock
    private AnalyzerService analyzerService;

    @Mock
    private AnalyzerMappingService mappingService;

    @Mock
    private AnalyzerMappingEditorService typeMappingService;

    @Mock
    private AnalyzerResultsService analyzerResultsService;

    @Mock
    private InstrumentRegisterService instrumentRegisterService;

    @Mock
    private AnalyzerMethodLinkService methodLinkService;

    private AnalyzerInstanceLocalStateService service;
    private AnalyzerInstanceRequest request;

    @Before
    public void setUp() {
        request = new AnalyzerInstanceRequest();
        request.setName("  Synthetic bench 1  ");
        request.setProfileId("fixture.synthetic-connection");
        request.setProfileRevision(3);
        request.setTestUnitIds(List.of("7", " 8 "));
        service = new AnalyzerInstanceLocalStateServiceImpl(analyzerService, mappingService, typeMappingService,
                analyzerResultsService,
                org.mockito.Mockito
                        .mock(org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportService.class),
                instrumentRegisterService, methodLinkService);
    }

    @Test
    public void persistsOnlyOpenElisOwnedIdentityProfileBindingAndLabUnits() {
        request.setBridgeId("2");
        when(analyzerService.insert(any(Analyzer.class))).thenAnswer(invocation -> {
            Analyzer analyzer = invocation.getArgument(0);
            analyzer.setId("42");
            return "42";
        });
        when(mappingService.assignProfile(any(Analyzer.class), eq("fixture.synthetic-connection"), eq(3), eq("17")))
                .thenReturn(new AnalyzerMappingSnapshot(pinnedMapping(), List.of(), List.of()));

        AnalyzerInstanceState result = service.create(request, "17");

        assertEquals("42", result.analyzerId());
        assertEquals("Synthetic bench 1", result.name());
        assertEquals("2", result.bridgeId());
        assertEquals(List.of("7", "8"), result.labUnitIds());
        assertEquals("fixture.synthetic-connection", result.profileId());
        assertEquals(3, result.profileRevision());
        assertEquals(FINGERPRINT, result.profileFingerprint());
        assertNull(result.bridgeConnectionId());
        assertEquals(Analyzer.AnalyzerStatus.SETUP, result.status());

        org.mockito.ArgumentCaptor<Analyzer> inserted = org.mockito.ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).insert(inserted.capture());
        Analyzer analyzer = inserted.getValue();
        assertFalse(analyzer.isActive());
        assertEquals(Analyzer.AnalyzerStatus.SETUP, analyzer.getStatus());
        assertEquals("17", analyzer.getSysUserId());
        assertNull(analyzer.getBridgeConnectionId());
        verify(instrumentRegisterService).requireFreeInRegister(isNull(), eq("Synthetic bench 1"), isNull(), isNull());
    }

    @Test
    public void aNewAnalyzerNamedLikeAnInstrumentInUseIsRefusedBeforeItIsSaved() {
        org.mockito.Mockito.doThrow(new AnalyzerRequestException("analyzer.instrument.error.nameTaken", "Name taken"))
                .when(instrumentRegisterService)
                .requireFreeInRegister(isNull(), eq("Synthetic bench 1"), isNull(), isNull());

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.create(request, "17"));

        assertEquals("analyzer.instrument.error.nameTaken", refused.messageKey());
        verify(analyzerService, never()).insert(any(Analyzer.class));
    }

    @Test
    public void attachesTheBridgeReferenceWithoutCopyingTheConnectionDocument() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));

        AnalyzerInstanceState result = service.attachBridgeConnection("42", "bridge-connection-42", "17");

        assertEquals("bridge-connection-42", result.bridgeConnectionId());
        ArgumentCaptor<Analyzer> updated = ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).update(updated.capture());
        assertEquals("bridge-connection-42", updated.getValue().getBridgeConnectionId());
        assertNull("Preserve the previous value for auditing", analyzer.getBridgeConnectionId());
    }

    @Test
    public void rejectsReplacingAnExistingBridgeReference() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        analyzer.setBridgeConnectionId("bridge-connection-original");
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));

        assertThrows(IllegalStateException.class,
                () -> service.attachBridgeConnection("42", "bridge-connection-different", "17"));

        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void appliesOnlyTheExactMappingRevisionReviewedByTheUser() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        AnalyzerMapping reviewed = mappingRevision("12", 2, "sha256:" + "2".repeat(64));
        AnalyzerMapping previous = analyzer.getMapping();
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(mappingService.findLatestByAnalyzerId("42"))
                .thenReturn(Optional.of(new AnalyzerMappingSnapshot(reviewed, List.of(), List.of())));
        when(typeMappingService.getMapping("42"))
                .thenReturn(mapping(reviewed, AnalyzerMappingConfirmationView.State.CURRENT));

        AnalyzerInstanceState result = service.applyMapping("42", "12", 2, reviewed.getMappingFingerprint(), "17");

        ArgumentCaptor<Analyzer> updated = ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).update(updated.capture());
        assertEquals(reviewed, updated.getValue().getMapping());
        assertSame("Preserve the previous selection for auditing", previous, analyzer.getMapping());
        assertEquals("fixture.synthetic-connection", result.profileId());
    }

    @Test
    public void rejectsApplyingAnUnconfirmedMappingRevision() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        AnalyzerMapping revision = mappingRevision("12", 2, "sha256:" + "2".repeat(64));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(mappingService.findLatestByAnalyzerId("42"))
                .thenReturn(Optional.of(new AnalyzerMappingSnapshot(revision, List.of(), List.of())));
        when(typeMappingService.getMapping("42"))
                .thenReturn(mapping(revision, AnalyzerMappingConfirmationView.State.UNCONFIRMED));

        assertThrows(IllegalArgumentException.class,
                () -> service.applyMapping("42", "12", 2, revision.getMappingFingerprint(), "17"));

        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void rejectsAReviewedMappingRevisionThatIsNoLongerTheNewest() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        AnalyzerMapping newest = mappingRevision("12", 3, "sha256:" + "3".repeat(64));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(mappingService.findLatestByAnalyzerId("42"))
                .thenReturn(Optional.of(new AnalyzerMappingSnapshot(newest, List.of(), List.of())));

        assertThrows(IllegalArgumentException.class,
                () -> service.applyMapping("42", "12", 2, "sha256:" + "2".repeat(64), "17"));

        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void listsHeldResultAttentionWithEachAnalyzer() {
        Analyzer first = analyzer("42");
        Analyzer second = analyzer("43");
        bind(first);
        bind(second);
        when(analyzerService.getAllWithMapping()).thenReturn(List.of(first, second));
        when(analyzerResultsService.countHeldResultsByAnalyzerIds(List.of("42", "43"))).thenReturn(Map.of("42", 2L));

        List<AnalyzerInstanceState> states = service.list();

        assertEquals(2L, states.get(0).heldResultCount());
        assertEquals(0L, states.get(1).heldResultCount());
    }

    @Test
    public void listsAndReadsUpgradedDraftsWithoutInventingAProfile() {
        Analyzer draft = analyzer("42");
        draft.setActive(true);
        draft.setTestUnitIds(List.of());
        Analyzer excluded = analyzer("43");
        excluded.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        when(analyzerService.getAllWithMapping()).thenReturn(List.of(draft, excluded));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(draft));

        List<AnalyzerInstanceState> states = service.list();

        assertEquals(2, states.size());
        assertEquals("42", states.get(0).analyzerId());
        assertEquals("", states.get(0).profileId());
        assertEquals(0, states.get(0).profileRevision());
        assertEquals(Analyzer.AnalyzerStatus.SETUP, states.get(0).status());
        assertEquals(Analyzer.AnalyzerStatus.INACTIVE, states.get(1).status());
        assertEquals(states.get(0), service.get("42"));
        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void anAnalyzerWithNoTypeYetCanBeRenamed() {
        Analyzer migrated = analyzer("42");
        migrated.setActive(false);
        migrated.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(migrated));
        AnalyzerInstanceRequest rename = new AnalyzerInstanceRequest();
        rename.setName("CPHL GeneXpert (retired)");
        rename.setTestUnitIds(List.of("7"));

        AnalyzerInstanceState result = service.update("42", rename, "17");

        assertEquals("CPHL GeneXpert (retired)", result.name());
        verify(mappingService, never()).assignProfile(any(), any(), any(Integer.class), any());
        ArgumentCaptor<Analyzer> updated = ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).update(updated.capture());
        assertEquals("CPHL GeneXpert (retired)", updated.getValue().getName());
        verify(instrumentRegisterService).requireFreeInRegister("42", "CPHL GeneXpert (retired)", null,
                migrated.getKindId());
    }

    @Test
    public void aNameTakenByAnotherInstrumentInUseIsRefusedBeforeTheRename() {
        Analyzer migrated = analyzer("42");
        migrated.setActive(false);
        migrated.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(migrated));
        org.mockito.Mockito.doThrow(new AnalyzerRequestException("analyzer.instrument.error.nameTaken", "Name taken"))
                .when(instrumentRegisterService).requireFreeInRegister(eq("42"), eq("Balance B-03"), isNull(), any());
        AnalyzerInstanceRequest rename = new AnalyzerInstanceRequest();
        rename.setName("Balance B-03");
        rename.setTestUnitIds(List.of("7"));

        AnalyzerRequestException refused = assertThrows(AnalyzerRequestException.class,
                () -> service.update("42", rename, "17"));

        assertEquals("analyzer.instrument.error.nameTaken", refused.messageKey());
        verify(analyzerService, never()).update(any());
    }

    @Test
    public void keepingTheSameNameSkipsTheRegisterCheck() {
        Analyzer migrated = analyzer("42");
        migrated.setActive(false);
        migrated.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(migrated));
        AnalyzerInstanceRequest same = new AnalyzerInstanceRequest();
        same.setName(" " + migrated.getName().toUpperCase() + " ");
        same.setTestUnitIds(List.of("7"));

        service.update("42", same, "17");

        verify(instrumentRegisterService, never()).requireFreeInRegister(any(), any(), any(), any());
    }

    @Test
    public void completesAnUpgradedDraftUsingTheExplicitlySelectedProfile() {
        Analyzer draft = analyzer("42");
        draft.setActive(true);
        draft.setBridgeConnectionId(" ");
        draft.setTestUnitIds(List.of());
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(draft));
        when(mappingService.assignProfile(any(Analyzer.class), eq("fixture.synthetic-connection"), eq(3), eq("17")))
                .thenReturn(new AnalyzerMappingSnapshot(pinnedMapping(), List.of(), List.of()));

        AnalyzerInstanceState result = service.update("42", request, "17");

        assertEquals("42", result.analyzerId());
        assertEquals("fixture.synthetic-connection", result.profileId());
        assertEquals(3, result.profileRevision());
        assertEquals(List.of("7", "8"), result.labUnitIds());
        assertEquals(Analyzer.AnalyzerStatus.SETUP, result.status());
        assertNull(result.bridgeConnectionId());
        ArgumentCaptor<Analyzer> updated = ArgumentCaptor.forClass(Analyzer.class);
        verify(analyzerService).update(updated.capture());
        assertFalse(updated.getValue().isActive());
        assertTrue("Preserve the previous state for auditing", draft.isActive());
        verify(analyzerService, never()).insert(any(Analyzer.class));
    }

    @Test
    public void anAnalyzerLeftWithoutAMappingByTheBaselineIsSetUpAgainKeepingItsConnection() {
        Analyzer migrated = analyzer("42");
        migrated.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        migrated.setBridgeConnectionId("bridge-connection-42");
        migrated.setLastActivatedDate(new java.sql.Timestamp(1L));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(migrated));
        when(mappingService.assignProfile(any(Analyzer.class), eq("fixture.synthetic-connection"), eq(3), eq("17")))
                .thenReturn(new AnalyzerMappingSnapshot(pinnedMapping(), List.of(), List.of()));

        AnalyzerInstanceState result = service.update("42", request, "17");

        assertEquals("fixture.synthetic-connection", result.profileId());
        assertEquals(3, result.profileRevision());
        assertEquals("the Bridge connection is kept", "bridge-connection-42", result.bridgeConnectionId());
        assertEquals("it stays inactive until verified and activated", Analyzer.AnalyzerStatus.INACTIVE,
                result.status());
    }

    @Test
    public void aRetiredAnalyzerWhoseTypeWasResetTakesANewTypeAndStaysRetired() {
        Analyzer retired = analyzer("42");
        retired.setStatus(Analyzer.AnalyzerStatus.RETIRED);
        retired.setBridgeConnectionId("bridge-connection-42");
        retired.setLastActivatedDate(new java.sql.Timestamp(1L));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(retired));
        when(mappingService.assignProfile(any(Analyzer.class), eq("fixture.synthetic-connection"), eq(3), eq("17")))
                .thenReturn(new AnalyzerMappingSnapshot(pinnedMapping(), List.of(), List.of()));

        AnalyzerInstanceState result = service.update("42", request, "17");

        assertEquals("fixture.synthetic-connection", result.profileId());
        assertEquals(3, result.profileRevision());
        assertEquals("the Bridge connection is kept", "bridge-connection-42", result.bridgeConnectionId());
        assertEquals("it returns to service only through Restore", Analyzer.AnalyzerStatus.RETIRED, result.status());
    }

    @Test
    public void cannotAssignAProfileToAPreviouslyActivatedUnboundAnalyzer() {
        Analyzer analyzer = analyzer("42");
        analyzer.setLastActivatedDate(new java.sql.Timestamp(1L));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));

        assertThrows(IllegalArgumentException.class, () -> service.update("42", request, "17"));

        verify(mappingService, never()).assignProfile(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any());
        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void aConfiguredAnalyzerMovesToANewerRevisionOnlyByAdoption() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        request.setProfileRevision(4);

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> service.update("42", request, "17"));

        assertTrue(refused.getMessage(), refused.getMessage().contains("Adopt revision 4"));
        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    @Test
    public void aConfiguredAnalyzerKeepsItsProfile() {
        Analyzer analyzer = analyzer("42");
        bind(analyzer);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        request.setProfileId("another-profile");

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> service.update("42", request, "17"));

        assertTrue(refused.getMessage(), refused.getMessage().contains("keeps its profile"));
        verify(analyzerService, never()).update(any(Analyzer.class));
    }

    private static AnalyzerMapping pinnedMapping() {
        AnalyzerMapping revision = new AnalyzerMapping();
        revision.setId("11");
        revision.setRevisionNumber(1);
        revision.setProfileId("fixture.synthetic-connection");
        revision.setProfileRevision(3);
        revision.setProfileFingerprint(FINGERPRINT);
        revision.setMappingFingerprint(FINGERPRINT);
        return revision;
    }

    private static void bind(Analyzer analyzer) {
        analyzer.setMapping(pinnedMapping());
    }

    private static Analyzer analyzer(String id) {
        Analyzer analyzer = new Analyzer();
        analyzer.setId(id);
        analyzer.setName("Synthetic bench 1");
        analyzer.setTestUnitIds(List.of("7", "8"));
        analyzer.setStatus(Analyzer.AnalyzerStatus.SETUP);
        analyzer.setActive(false);
        return analyzer;
    }

    private static AnalyzerMapping mappingRevision(String id, int revisionNumber, String fingerprint) {
        AnalyzerMapping revision = pinnedMapping();
        revision.setId(id);
        revision.setRevisionNumber(revisionNumber);
        revision.setMappingFingerprint(fingerprint);
        return revision;
    }

    private static AnalyzerMappingView mapping(AnalyzerMapping revision,
            AnalyzerMappingConfirmationView.State confirmationState) {
        return new AnalyzerMappingView("42", "fixture.synthetic-connection", 3, FINGERPRINT, "Fixture", "ASTM",
                revision.getId(), revision.getRevisionNumber(), revision.getMappingFingerprint(), List.of(), null,
                new AnalyzerMappingConfirmationView(confirmationState, "fixture.synthetic-connection", 3,
                        revision.getMappingFingerprint(), null, null, null, null, List.of(), List.of()));
    }
}
