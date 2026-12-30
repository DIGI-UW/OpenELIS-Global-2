package org.openelisglobal.analyzerimport.action;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.uhn.fhir.context.FhirContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportException;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportService;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportSummary;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Request parsing and response mapping only; this standalone suite does not
 * claim authentication or authorization coverage.
 */
@RunWith(MockitoJUnitRunner.class)
public class AnalyzerFhirImportControllerTest {

    private static final Path FIXTURE = Path.of("tools", "openelis-analyzer-bridge", "contracts", "analyzer", "v1",
            "fixtures", "normalized-known-test.fhir.json");

    @Mock
    private AnalyzerNormalizedResultImportService importService;

    private AnalyzerFhirImportController controller;
    private MockMvc mockMvc;
    private UserSessionData actor;

    @Before
    public void setUp() {
        controller = new AnalyzerFhirImportController();
        ReflectionTestUtils.setField(controller, "importService", importService);
        ReflectionTestUtils.setField(controller, "fhirContext", FhirContext.forR4());
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        actor = new UserSessionData();
        actor.setSytemUserId(47);
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .setAuthentication(new org.openelisglobal.security.AnalyzerBridgeAuthenticationToken("verified-pin"));
    }

    @org.junit.After
    public void clearAuthentication() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    public void noCertificateCannotSubmit() throws Exception {
        clearAuthentication();
        mockMvc.perform(
                post("/analyzer/fhir").contentType(MediaType.APPLICATION_JSON).content(Files.readString(FIXTURE)))
                .andExpect(status().isUnauthorized());
        verifyZeroInteractions(importService);
    }

    @Test
    public void normalizedBundleDelegatesToTheOwningService() throws Exception {
        // Parsing creates a new Bundle; its contents are checked after delegation below.
        when(importService.importBundle(any(Bundle.class), eq("47"), eq("verified-pin")))
                .thenReturn(new AnalyzerNormalizedResultImportSummary("receipt-7", "42", 1, 0, 0));

        mockMvc.perform(post("/analyzer/fhir").requestAttr(IActionConstants.USER_SESSION_DATA, actor).contentType("application/fhir+json")
                .content(Files.readString(FIXTURE))).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.receiptId").value("receipt-7"))
                .andExpect(jsonPath("$.analyzerId").value("42"))
                .andExpect(jsonPath("$.resultsStaged").value(1)).andExpect(jsonPath("$.resultsHeld").value(0));

        ArgumentCaptor<Bundle> received = ArgumentCaptor.forClass(Bundle.class);
        verify(importService).importBundle(received.capture(), eq("47"), eq("verified-pin"));
        Bundle bundle = received.getValue();
        assertEquals("known-astm-001", bundle.getIdentifier().getValue());
        org.hl7.fhir.r4.model.Observation observation = (org.hl7.fhir.r4.model.Observation) bundle.getEntry().get(2).getResource();
        assertEquals("WBC", observation.getCode().getCodingFirstRep().getCode());
        assertEquals("7.5", observation.getValueQuantity().getValue().toPlainString());
    }

    @Test
    public void unknownConnectionReturnsVisibleUnprocessableContractError() throws Exception {
        // Any parsed Bundle triggers this domain error; this test covers HTTP error translation.
        when(importService.importBundle(any(Bundle.class), eq("47"), eq("verified-pin")))
                .thenThrow(new AnalyzerNormalizedResultImportException(
                        "analyzer.fhirImport.error.unknownConnection", "Connection is not configured"));

        mockMvc.perform(post("/analyzer/fhir").requestAttr(IActionConstants.USER_SESSION_DATA, actor).contentType(MediaType.APPLICATION_JSON)
                .content(Files.readString(FIXTURE))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorKey").value("analyzer.fhirImport.error.unknownConnection"));
    }

    @Test
    public void emptyPayloadDoesNotCallTheDomainService() throws Exception {
        mockMvc.perform(post("/analyzer/fhir").contentType(MediaType.APPLICATION_JSON).content(""))
                .andExpect(status().isBadRequest());
        verifyZeroInteractions(importService);
    }

    @Test
    public void malformedFhirReturnsBadRequestWithoutCallingTheDomainService() throws Exception {
        mockMvc.perform(post("/analyzer/fhir").requestAttr(IActionConstants.USER_SESSION_DATA, actor)
                .contentType(MediaType.APPLICATION_JSON).content("{not-fhir")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorKey").value("analyzer.fhirImport.error.invalidPayload"));

        verifyZeroInteractions(importService);
    }

    @Test
    public void bodyAtTheLimitIsImported() throws Exception {
        byte[] fixture = Files.readAllBytes(FIXTURE);
        when(importService.importBundle(any(Bundle.class), eq("47"), eq("verified-pin")))
                .thenReturn(new AnalyzerNormalizedResultImportSummary("receipt-8", "42", 1, 0, 0));

        ResponseEntity<Map<String, Object>> response = controller.importFhirBundle(requestWith(fixture),
                fixture.length);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("receipt-8", response.getBody().get("receiptId"));
    }

    @Test
    public void bodyOverTheLimitIsRefusedWithoutCallingTheDomainService() throws Exception {
        byte[] fixture = Files.readAllBytes(FIXTURE);

        ResponseEntity<Map<String, Object>> response = controller.importFhirBundle(requestWith(fixture),
                fixture.length - 1);

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, response.getStatusCode());
        assertEquals(false, response.getBody().get("success"));
        assertEquals("analyzer.fhirImport.error.payloadTooLarge", response.getBody().get("errorKey"));
        verifyZeroInteractions(importService);
    }

    @Test
    public void bodyWithoutContentLengthIsStillLimitedWhileReading() throws Exception {
        byte[] fixture = Files.readAllBytes(FIXTURE);
        // A chunked request declares no length, so only the read itself can stop it.
        MockHttpServletRequest chunked = new MockHttpServletRequest("POST", "/analyzer/fhir") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        chunked.setContent(fixture);

        ResponseEntity<Map<String, Object>> response = controller.importFhirBundle(chunked, fixture.length - 1);

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, response.getStatusCode());
        assertEquals("analyzer.fhirImport.error.payloadTooLarge", response.getBody().get("errorKey"));
        verifyZeroInteractions(importService);
    }

    @Test
    public void declaredLengthOverTheLimitIsRefusedBeforeReading() throws Exception {
        MockHttpServletRequest declared = new MockHttpServletRequest("POST", "/analyzer/fhir") {
            @Override
            public long getContentLengthLong() {
                return AnalyzerFhirImportController.MAX_BODY_BYTES + 1L;
            }

            @Override
            public jakarta.servlet.ServletInputStream getInputStream() {
                throw new AssertionError("the body must not be read");
            }
        };

        ResponseEntity<Map<String, Object>> response = controller.importFhirBundle(declared);

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, response.getStatusCode());
        verifyZeroInteractions(importService);
    }

    private MockHttpServletRequest requestWith(byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/analyzer/fhir");
        request.setAttribute(IActionConstants.USER_SESSION_DATA, actor);
        request.setContent(body);
        return request;
    }
}
