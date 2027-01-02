package org.openelisglobal.analyzer.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.form.AnalyzerInstanceRequest;
import org.openelisglobal.analyzer.form.AnalyzerMappingSelectionRequest;
import org.openelisglobal.analyzer.service.AnalyzerInstanceService;
import org.openelisglobal.analyzer.service.AnalyzerInstanceState;
import org.openelisglobal.analyzer.service.AnalyzerInstanceView;
import org.openelisglobal.analyzer.service.BridgeAnalyzerConnectionException;
import org.openelisglobal.analyzer.service.InstrumentRegisterService;
import org.openelisglobal.analyzer.service.InstrumentServiceStatusService;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.config.ControllerSetup;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerInstanceRestControllerTest {

    private static final String FINGERPRINT = "sha256:" + "1".repeat(64);

    @Mock
    private AnalyzerInstanceService service;

    @Mock
    private org.openelisglobal.analyzer.service.AnalyzerAdoptionService adoptionService;

    @Mock
    private org.openelisglobal.analyzer.service.AnalyzerMappingEditorService editorService;

    private AnalyzerInstanceRestController controller;
    private MockMvc mockMvc;
    private AnalyzerInstanceRequest input;
    private MockHttpServletRequest request;

    @Before
    public void setUp() {
        controller = new AnalyzerInstanceRestController(service, adoptionService, editorService,
                mock(InstrumentRegisterService.class), mock(InstrumentServiceStatusService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ControllerSetup()).build();
        input = new AnalyzerInstanceRequest();
        input.setName("Synthetic bench 1");
        input.setProfileId("fixture.synthetic-connection");
        input.setProfileRevision(3);
        input.setTestUnitIds(List.of("7"));
        request = new MockHttpServletRequest();
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(17);
        request.getSession().setAttribute(IActionConstants.USER_SESSION_DATA, user);
    }

    @Test
    public void returnsTheOpenElisReferenceAndTransientBridgeConnectionView() {
        AnalyzerInstanceView view = connectedView();
        when(service.create(input, "17")).thenReturn(view);

        ResponseEntity<Map<String, Object>> response = controller.create(input, request);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals("42", body.get("id"));
        assertEquals("Synthetic bench 1", body.get("name"));
        assertEquals(List.of("7"), body.get("testUnitIds"));
        assertEquals("fixture.synthetic-connection", body.get("profileId"));
        assertEquals(3, body.get("profileRevision"));
        assertEquals("bridge-connection-42", body.get("bridgeConnectionId"));
        assertEquals(view.connection(), body.get("connection"));
        assertFalse(body.containsKey("connectionValues"));
        verify(service).create(input, "17");
    }

    @Test
    public void reloadsTheComposedReferenceAndBridgeView() {
        when(service.get("42")).thenReturn(connectedView());

        ResponseEntity<Map<String, Object>> response = controller.get("42");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("bridge-connection-42", response.getBody().get("bridgeConnectionId"));
        verify(service).get("42");
    }

    @Test
    public void updatesThroughTheSameGenericInstanceBoundary() {
        when(service.update("42", input, "17")).thenReturn(connectedView());

        ResponseEntity<Map<String, Object>> response = controller.update("42", input, request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("42", response.getBody().get("id"));
        verify(service).update("42", input, "17");
    }

    @Test
    public void adoptionIsPlannedForTheRequestedRevisionWithTheMappingItWouldSave() throws Exception {
        org.openelisglobal.analyzer.service.AnalyzerAdoptionService.AdoptionPlan plan = new org.openelisglobal.analyzer.service.AnalyzerAdoptionService.AdoptionPlan(
                "42", "fixture.synthetic-connection", 3, 4, FINGERPRINT, List.of());
        when(adoptionService.prepareAdoption("42", 4)).thenReturn(plan);
        when(editorService.preview("42", 4, plan.proposals())).thenReturn(
                new org.openelisglobal.analyzer.service.AnalyzerMappingView("42", "fixture.synthetic-connection", 4,
                        FINGERPRINT, "Synthetic", "ASTM", null, 0, null, List.of(), null, null));

        mockMvc.perform(get("/rest/analyzer/analyzers/42/adoption").param("revision", "4")).andExpect(status().isOk())
                .andExpect(jsonPath("$.fromRevision").value(3)).andExpect(jsonPath("$.toRevision").value(4))
                .andExpect(jsonPath("$.baseMappingFingerprint").value(FINGERPRINT))
                .andExpect(jsonPath("$.proposal.profileRevision").value(4));
    }

    @Test
    public void adoptionSavesTheReviewedDecisionsAndNamesTheRevisionToConfirm() {
        org.openelisglobal.analyzer.service.AnalyzerMappingUpdate decisions = new org.openelisglobal.analyzer.service.AnalyzerMappingUpdate(
                "sha256:" + "1".repeat(64),
                List.of(new org.openelisglobal.analyzer.service.AnalyzerMappingTestDraft("RAW-A",
                        org.openelisglobal.analyzer.valueholder.AnalyzerMappingState.BOUND, "t1")),
                List.of());
        org.openelisglobal.analyzer.valueholder.AnalyzerMapping adopted = new org.openelisglobal.analyzer.valueholder.AnalyzerMapping();
        adopted.setId("13");
        adopted.setRevisionNumber(3);
        adopted.setMappingFingerprint("sha256:" + "4".repeat(64));
        when(adoptionService.adopt(org.mockito.ArgumentMatchers.eq("42"), org.mockito.ArgumentMatchers.eq(4),
                org.mockito.ArgumentMatchers.eq("sha256:" + "1".repeat(64)), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("17"))).thenReturn(
                        new org.openelisglobal.analyzer.service.AnalyzerMappingSnapshot(adopted, List.of(), List.of()));

        ResponseEntity<Map<String, Object>> response = controller.adopt("42", 4, decisions, request);

        org.mockito.ArgumentCaptor<org.openelisglobal.analyzer.service.AnalyzerMappingDraft> sent = org.mockito.ArgumentCaptor
                .forClass(org.openelisglobal.analyzer.service.AnalyzerMappingDraft.class);
        verify(adoptionService).adopt(org.mockito.ArgumentMatchers.eq("42"), org.mockito.ArgumentMatchers.eq(4),
                org.mockito.ArgumentMatchers.eq("sha256:" + "1".repeat(64)), sent.capture(),
                org.mockito.ArgumentMatchers.eq("17"));
        assertEquals("t1", sent.getValue().tests().get(0).testId());
        assertEquals("13", response.getBody().get("mappingId"));
        assertEquals(3, response.getBody().get("mappingRevision"));
        assertEquals("sha256:" + "4".repeat(64), response.getBody().get("mappingFingerprint"));
    }

    @Test
    public void selectsTheExactReviewedMappingRevision() {
        AnalyzerMappingSelectionRequest selection = new AnalyzerMappingSelectionRequest();
        selection.setMappingId("12");
        selection.setRevision(2);
        selection.setMappingFingerprint("sha256:" + "3".repeat(64));
        when(service.applyMapping("42", "12", 2, "sha256:" + "3".repeat(64), "17")).thenReturn(connectedView());

        ResponseEntity<Map<String, Object>> response = controller.applyMapping("42", selection, request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("42", response.getBody().get("id"));
        verify(service).applyMapping("42", "12", 2, "sha256:" + "3".repeat(64), "17");
    }

    @Test
    public void anApplyTheBridgeCannotFollowIsReportedAsNothingApplied() throws Exception {
        when(service.applyMapping("42", "13", 3, "sha256:" + "4".repeat(64), "17"))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));

        mockMvc.perform(put("/rest/analyzer/analyzers/42/mapping/apply").session(
                (org.springframework.mock.web.MockHttpSession) request.getSession()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mappingId\":\"13\",\"revision\":3,\"mappingFingerprint\":\"sha256:" + "4".repeat(64)
                        + "\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value(
                        "The Analyzer Bridge could not switch with this mapping, so nothing was applied. Try again when it is reachable."))
                .andExpect(jsonPath("$.messageKey").value("analyzer.bridge.connection.unreachable"));
    }

    @Test
    public void retiredAnalyzersAreHiddenUnlessAskedForAndAnAnalyzerWithNoTypeCanBeSearched() {
        AnalyzerInstanceState retired = new AnalyzerInstanceState("43", "Old bench", List.of(), "fixture.old", 1,
                "sha256:" + "1".repeat(64), null, Analyzer.AnalyzerStatus.RETIRED, 0L, null);
        AnalyzerInstanceState untyped = new AnalyzerInstanceState("44", "Migrated bench", List.of(), null, 0, null,
                null, Analyzer.AnalyzerStatus.INACTIVE, 0L, null);
        when(service.list()).thenReturn(List.of(retired, untyped));

        assertEquals(List.of("44"), ids(controller.list(null, null, false, null, null, null, null)));
        assertEquals(List.of("43", "44"), ids(controller.list(null, null, true, null, null, null, null)));
        assertEquals(List.of("43"), ids(controller.list(null, "RETIRED", false, null, null, null, null)));
        assertEquals(List.of("44"), ids(controller.list("migrated", null, false, null, null, null, null)));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> ids(ResponseEntity<Map<String, Object>> response) {
        return ((List<Map<String, Object>>) response.getBody().get("analyzers")).stream().map(row -> row.get("id"))
                .toList();
    }

    @Test
    public void listsReferenceOnlyAnalyzerSummaries() {
        when(service.list()).thenReturn(List.of(connectedView().state()));

        ResponseEntity<Map<String, Object>> response = controller.list("synthetic", "SETUP", false, null, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> analyzers = (List<Map<String, Object>>) response.getBody().get("analyzers");
        assertEquals(1, analyzers.size());
        assertEquals("42", analyzers.get(0).get("id"));
        assertEquals("fixture.synthetic-connection", analyzers.get(0).get("profileId"));
        assertEquals(2L, analyzers.get(0).get("heldResultCount"));
        assertEquals(true, analyzers.get(0).get("connected"));
        assertFalse(analyzers.get(0).containsKey("connection"));
        verify(service).list();
    }

    @Test
    public void reportsServiceValidationAsBadRequest() throws Exception {
        when(service.get("missing")).thenThrow(new IllegalArgumentException("Analyzer not found"));

        mockMvc.perform(get("/rest/analyzer/analyzers/missing"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Analyzer not found"));
    }

    @Test
    public void aRefusalTheOperatorCanActOnCarriesItsMessageKey() throws Exception {
        when(service.get("42")).thenThrow(new org.openelisglobal.analyzer.service.AnalyzerRequestException(
                "analyzer.mapping.error.confirmBeforeApply", "Confirm the analyzer's current mapping before applying it"));

        mockMvc.perform(get("/rest/analyzer/analyzers/42")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.mapping.error.confirmBeforeApply"));
    }

    private static AnalyzerInstanceView connectedView() {
        AnalyzerInstanceState state = new AnalyzerInstanceState("42", "Synthetic bench 1", List.of("7"),
                "fixture.synthetic-connection", 3, FINGERPRINT, "bridge-connection-42", Analyzer.AnalyzerStatus.SETUP,
                2L, null);
        ObjectNode connection = new ObjectMapper().createObjectNode();
        connection.put("connectionId", "bridge-connection-42");
        connection.putArray("fields").addObject().put("key", "futureTextField");
        return new AnalyzerInstanceView(state, connection, null);
    }
}
