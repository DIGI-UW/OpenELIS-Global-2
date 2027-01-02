package org.openelisglobal.analyzer.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.service.AnalyzerControlRecognitionUpdate;
import org.openelisglobal.analyzer.service.AnalyzerMappingCatalogService;
import org.openelisglobal.analyzer.service.AnalyzerMappingConfirmationView;
import org.openelisglobal.analyzer.service.AnalyzerMappingEditorService;
import org.openelisglobal.analyzer.service.AnalyzerMappingView;
import org.openelisglobal.analyzer.service.AnalyzerTypeCatalogService;
import org.openelisglobal.analyzer.service.AnalyzerTypeCatalogView;
import org.openelisglobal.analyzer.service.BridgeProfileCatalog;
import org.openelisglobal.analyzer.service.BridgeProfileManagementException;
import org.openelisglobal.analyzer.service.BridgeProfileManagementService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.terminology.Coding;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.bind.annotation.DeleteMapping;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerTypeRestControllerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private AnalyzerTypeCatalogService catalogService;

    @Mock
    private BridgeProfileManagementService managementService;

    @Mock
    private AnalyzerMappingCatalogService mappingCatalogService;

    @Mock
    private AnalyzerMappingEditorService mappingService;

    private AnalyzerTypeRestController controller;

    @Before
    public void setUp() {
        controller = new AnalyzerTypeRestController(catalogService, managementService, mappingCatalogService,
                mappingService);
    }

    @Test
    public void getAnalyzerTypesReturnsComposedLabFacingCatalog() {
        AnalyzerTypeCatalogView expected = new AnalyzerTypeCatalogView("1.0", "sha256:test",
                new AnalyzerTypeCatalogView.CatalogSummary(0, 0, 0, 0), List.of(), List.of());
        when(catalogService.getCatalog()).thenReturn(expected);

        assertSame(expected, controller.getAnalyzerTypes(null).getBody());
    }

    @Test
    public void getAnalyzerTypeReturnsTheExactComposedRevision() {
        AnalyzerTypeCatalogView.TypeSummary expected = new AnalyzerTypeCatalogView.TypeSummary("site.mock", 2,
                "sha256:test", "Mock revision 2", "OpenELIS", "Mock", "SITE", "ACTIVE", "ASTM", "LIS2-A2", "BOTH", null,
                null, new AnalyzerTypeCatalogView.MappingSummary(0, 0, 1, "NOT_STARTED"),
                new AnalyzerTypeCatalogView.MappingSummary(0, 0, 0, "NOT_APPLICABLE"), 1, "NEEDS_LOCAL_MAPPING",
                "PUBLISHED", "17", "2026-08-18T12:00:00Z");
        when(catalogService.getType("site.mock", 2, null)).thenReturn(expected);

        assertSame(expected, controller.getAnalyzerType("site.mock", 2, null).getBody());
    }

    @Test
    public void aLabBridgesTypesAreReadAndEditedOnThatBridge() throws Exception {
        BridgeProfileManagementService lab = org.mockito.Mockito.mock(BridgeProfileManagementService.class);
        when(managementService.remote("2")).thenReturn(lab);
        MockHttpServletRequest request = authenticatedRequest(17);

        controller.getAnalyzerType("site.mock", 2, "2");
        controller.getDefaults("site.mock", 2, "2");
        controller.getDraft("draft-7", "2");
        controller.publishDraft("draft-7", "2", request);
        controller.duplicate("site.mock", "2", new AnalyzerTypeRestController.DuplicateProfileRequest(2, "Copy"),
                request);

        verify(catalogService).getType("site.mock", 2, "2");
        verify(mappingService).getDefaults("site.mock", 2, "2");
        verify(lab).getDraft("draft-7");
        verify(lab).publishDraft("draft-7", "17");
        verify(lab).duplicate("site.mock", 2, "Copy", "17");
        org.mockito.Mockito.verify(managementService, org.mockito.Mockito.never())
                .getDraft(org.mockito.ArgumentMatchers.any());
    }

    @Test
    public void aLabBridgesDraftsAreListedAndDiscardedOnThatBridge() throws Exception {
        BridgeProfileManagementService lab = org.mockito.Mockito.mock(BridgeProfileManagementService.class);
        when(managementService.remote("2")).thenReturn(lab);
        when(lab.listDrafts()).thenReturn(drafts(draft("lab-draft", "Lab Type", "2026-08-01T10:00:00Z")));

        List<AnalyzerTypeRestController.DraftSummary> page = controller.listDrafts(null, "2").getBody();
        controller.discardDraft("lab-draft", "2");

        assertEquals("lab-draft", page.get(0).draftId());
        verify(lab).deleteDraft("lab-draft");
        org.mockito.Mockito.verify(managementService, org.mockito.Mockito.never()).listDrafts();
        org.mockito.Mockito.verify(managementService, org.mockito.Mockito.never())
                .deleteDraft(org.mockito.ArgumentMatchers.any());
    }

    @Test
    public void searchMappingTestsReturnsCompleteActiveCatalogMatches() {
        List<AnalyzerMappingCatalogService.TestOption> expected = List.of(new AnalyzerMappingCatalogService.TestOption(
                "1", "HIV Viral Load", "HIVVL", List.of(Coding.loinc("25836-8"))));
        when(mappingCatalogService.searchActiveTests("viral")).thenReturn(expected);

        assertSame(expected, controller.searchMappingTests("viral").getBody());
        verify(mappingCatalogService).searchActiveTests("viral");
    }

    @Test
    public void getMappingResultOptionsScopesChoicesToTheMappedTest() {
        List<AnalyzerMappingCatalogService.ResultOption> expected = List
                .of(new AnalyzerMappingCatalogService.ResultOption("11", "501", "Detected", List.of()));
        when(mappingCatalogService.getActiveResultOptions("1")).thenReturn(expected);

        assertSame(expected, controller.getMappingResultOptions("1").getBody());
        verify(mappingCatalogService).getActiveResultOptions("1");
    }

    @Test
    public void getDefaultsReturnsThePreviewForTheExactRevisionWithoutAnAnalyzer() {
        BridgeProfileCatalog.ControlRecognitionSummary recognition = new BridgeProfileCatalog.ControlRecognitionSummary(
                "NONE", "This analyzer interface transports no control results.", true, List.of());
        AnalyzerMappingView expected = new AnalyzerMappingView(null, "site.mock", 2, "sha256:test", "Mock Analyzer",
                "FILE", null, 0, null, List.of(), recognition, null);
        when(mappingService.getDefaults("site.mock", 2, null)).thenReturn(expected);

        assertSame(expected, controller.getDefaults("site.mock", 2, null).getBody());
        verify(mappingService).getDefaults("site.mock", 2, null);
    }

    @Test
    public void typeControllerOffersNoWayToSaveOrConfirmAMapping() {
        for (Method method : AnalyzerTypeRestController.class.getDeclaredMethods()) {
            String name = method.getName().toLowerCase();
            assertFalse(name, name.contains("savemapping") || name.contains("confirmmapping"));
        }
    }

    @Test
    public void confirmationTimestampSerializesAsIso8601Text() throws Exception {
        Instant confirmedAt = Instant.parse("2026-08-22T12:00:00Z");
        AnalyzerMappingConfirmationView confirmation = new AnalyzerMappingConfirmationView(
                AnalyzerMappingConfirmationView.State.CURRENT, "site.mock", 2, "sha256:binding", "sha256:recognition",
                "17", "Lab Admin", confirmedAt, List.of(), List.of());
        ObjectMapper productionMapper = new ObjectMapper().registerModule(new JavaTimeModule());

        JsonNode response = productionMapper.valueToTree(confirmation);

        assertTrue(response.path("confirmedAt").isTextual());
        assertEquals(confirmedAt.toString(), response.path("confirmedAt").asText());
    }

    @Test
    public void invalidMappingCommandsReturnAVisibleBadRequest() {
        ResponseEntity<AnalyzerTypeRestController.ErrorResponse> response = controller
                .handleInvalidMapping(new IllegalArgumentException("Every source row must be resolved"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Every source row must be resolved", response.getBody().error());
    }

    @Test
    public void duplicateUsesAuthenticatedUserAsBridgeActor() throws Exception {
        JsonNode response = objectMapper.readTree("{\"draftId\":\"draft-1\",\"kind\":\"DUPLICATE\"}");
        when(managementService.duplicate("site.mock", 3, "Mock Analyzer -1", "17")).thenReturn(response);
        AnalyzerTypeRestController.DuplicateProfileRequest request = new AnalyzerTypeRestController.DuplicateProfileRequest(
                3, "Mock Analyzer -1");

        ResponseEntity<JsonNode> result = controller.duplicate("site.mock", null, request, authenticatedRequest(17));

        assertEquals(HttpStatus.CREATED, result.getStatusCode());
        assertSame(response, result.getBody());
        verify(managementService).duplicate("site.mock", 3, "Mock Analyzer -1", "17");
    }

    @Test
    public void createDraftUsesAuthenticatedUserAndBridgeGeneratedIdentity() throws Exception {
        JsonNode response = objectMapper.readTree("{\"draftId\":\"draft-1\",\"kind\":\"CREATE\"}");
        when(managementService.createDraft("Site Mock Analyzer", "17")).thenReturn(response);

        ResponseEntity<JsonNode> result = controller.createDraft(null,
                new AnalyzerTypeRestController.CreateDraftRequest("Site Mock Analyzer"), authenticatedRequest(17));

        assertEquals(HttpStatus.CREATED, result.getStatusCode());
        assertSame(response, result.getBody());
        verify(managementService).createDraft("Site Mock Analyzer", "17");
    }

    @Test
    public void updateSharedStartsFromAnExplicitSourceRevision() throws Exception {
        JsonNode response = objectMapper.readTree("{\"draftId\":\"draft-2\",\"kind\":\"UPDATE\"}");
        when(managementService.updateShared("site.mock", 3, "17")).thenReturn(response);

        ResponseEntity<JsonNode> result = controller.updateShared("site.mock", null,
                new AnalyzerTypeRestController.SourceRevisionRequest(3), authenticatedRequest(17));

        assertEquals(HttpStatus.CREATED, result.getStatusCode());
        assertSame(response, result.getBody());
        verify(managementService).updateShared("site.mock", 3, "17");
    }

    @Test
    public void theStarterProfileOfAProtocolComesFromTheChosenBridge() throws Exception {
        JsonNode response = objectMapper.readTree("{\"protocol\":{\"name\":\"HL7\"}}");
        when(managementService.getTemplate("HL7")).thenReturn(response);

        ResponseEntity<JsonNode> result = controller.getTemplate("HL7", null);

        assertEquals(HttpStatus.OK, result.getStatusCode());
        assertSame(response, result.getBody());
    }

    @Test
    public void getDraftReturnsTheExactBridgeOwnedDraft() throws Exception {
        JsonNode response = objectMapper.readTree("{\"draftId\":\"draft-1\",\"kind\":\"DUPLICATE\"}");
        when(managementService.getDraft("draft-1")).thenReturn(response);

        ResponseEntity<JsonNode> result = controller.getDraft("draft-1", null);

        assertEquals(HttpStatus.OK, result.getStatusCode());
        assertSame(response, result.getBody());
        verify(managementService).getDraft("draft-1");
    }

    @Test
    public void controlRecognitionDraftCommandsUseTheAuthenticatedOpenElisActor() throws Exception {
        JsonNode current = objectMapper.readTree("{\"draftId\":\"draft-1\",\"recognition\":{\"mode\":\"RULES\"}}");
        JsonNode changed = objectMapper.readTree("{\"draftId\":\"draft-1\",\"recognition\":{\"mode\":\"NONE\"}}");
        AnalyzerControlRecognitionUpdate update = new AnalyzerControlRecognitionUpdate("NONE", true, List.of());
        when(managementService.getControlRecognition("draft-1")).thenReturn(current);
        when(managementService.updateControlRecognition("draft-1", update, "17")).thenReturn(changed);

        assertSame(current, controller.getControlRecognition("draft-1", null).getBody());
        assertSame(changed,
                controller.updateControlRecognition("draft-1", null, update, authenticatedRequest(17)).getBody());

        verify(managementService).getControlRecognition("draft-1");
        verify(managementService).updateControlRecognition("draft-1", update, "17");
    }

    @Test
    public void controllerDeletesOnlyDraftsAndExposesNoLegacyInstanceCrud() {
        for (Method method : AnalyzerTypeRestController.class.getDeclaredMethods()) {
            DeleteMapping delete = method.getAnnotation(DeleteMapping.class);
            if (delete != null) {
                assertEquals("/drafts/{draftId}", delete.value()[0]);
            }
            assertFalse(method.getName().toLowerCase().contains("instance"));
        }
    }

    @Test
    public void listDraftsReturnsSummariesNewestFirstWithoutTheProfileBodies() throws Exception {
        when(managementService.listDrafts()).thenReturn(drafts(draft("old", "Alpha", "2026-08-01T10:00:00Z"),
                draft("new", "Beta", "2026-08-03T10:00:00Z"), draft("mid", "Gamma", "2026-08-02T10:00:00Z")));

        List<AnalyzerTypeRestController.DraftSummary> page = controller.listDrafts(null, null).getBody();

        assertEquals(List.of("new", "mid", "old"),
                page.stream().map(AnalyzerTypeRestController.DraftSummary::draftId).toList());
        AnalyzerTypeRestController.DraftSummary first = page.get(0);
        assertEquals("Beta", first.displayName());
        assertEquals("CREATE", first.kind());
        assertEquals("17", first.updatedBy());
        assertEquals("2026-08-03T10:00:00Z", first.updatedAt());
    }

    @Test
    public void listDraftsSearchMatchesTheDraftNameIgnoringCase() throws Exception {
        when(managementService.listDrafts()).thenReturn(drafts(draft("a", "Site Mindray", "2026-08-01T10:00:00Z"),
                draft("b", "GeneXpert", "2026-08-02T10:00:00Z")));

        List<AnalyzerTypeRestController.DraftSummary> page = controller.listDrafts("  mindRAY ", null).getBody();

        assertEquals(1, page.size());
        assertEquals("a", page.get(0).draftId());
    }

    @Test
    public void discardDraftForwardsTheIdAndAnswersNoContent() {
        ResponseEntity<Void> result = controller.discardDraft("draft-1", null);

        assertEquals(HttpStatus.NO_CONTENT, result.getStatusCode());
        verify(managementService).deleteDraft("draft-1");
    }

    @Test
    public void discardDraftPassesABridgeNotFoundThrough() {
        org.mockito.Mockito.doThrow(new BridgeProfileManagementException(404, "Unknown profile draft: gone"))
                .when(managementService).deleteDraft("gone");

        BridgeProfileManagementException thrown = org.junit.Assert.assertThrows(BridgeProfileManagementException.class,
                () -> controller.discardDraft("gone", null));
        ResponseEntity<AnalyzerTypeRestController.ErrorResponse> result = controller
                .handleProfileManagementError(thrown);

        assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());
        assertEquals("Unknown profile draft: gone", result.getBody().error());
    }

    @Test
    public void managementFailuresPreserveDeterministicStatusAndMessage() {
        ResponseEntity<AnalyzerTypeRestController.ErrorResponse> result = controller
                .handleProfileManagementError(new BridgeProfileManagementException(502, "Bridge unavailable"));

        assertEquals(HttpStatus.BAD_GATEWAY, result.getStatusCode());
        assertEquals("Bridge unavailable", result.getBody().error());
    }

    private JsonNode draft(String draftId, String displayName, String updatedAt) throws Exception {
        return objectMapper.readTree(("{\"draftId\":\"%s\",\"kind\":\"CREATE\",\"updatedBy\":\"17\","
                + "\"updatedAt\":\"%s\",\"profile\":{\"profileMeta\":{\"displayName\":\"%s\"}}}")
                .formatted(draftId, updatedAt, displayName));
    }

    private JsonNode drafts(JsonNode... drafts) {
        return objectMapper.valueToTree(drafts);
    }

    private static MockHttpServletRequest authenticatedRequest(int systemUserId) {
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(systemUserId);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, user);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        return request;
    }
}
