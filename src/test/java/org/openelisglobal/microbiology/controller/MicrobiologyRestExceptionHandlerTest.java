package org.openelisglobal.microbiology.controller;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.config.ControllerSetup;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.microbiology.controller.rest.MicroIsolateRestController;
import org.openelisglobal.microbiology.controller.rest.MicrobiologyRestExceptionHandler;
import org.openelisglobal.microbiology.service.MicroAmendmentConflictException;
import org.openelisglobal.microbiology.service.MicroAstConflictException;
import org.openelisglobal.microbiology.service.MicroCaseLockedException;
import org.openelisglobal.test.service.TestNotOrderableException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class MicrobiologyRestExceptionHandlerTest {

    @Test
    public void finalCaseMutationReturnsNamedConflict() {
        ResponseEntity<Map<String, Object>> response = new MicrobiologyRestExceptionHandler()
                .handleLockedCase(new MicroCaseLockedException("Final-released microbiology cases cannot be changed"));

        assertEquals(409, response.getStatusCode().value());
        assertEquals("MICROBIOLOGY_CASE_LOCKED", response.getBody().get("error"));
        assertEquals("Final-released microbiology cases cannot be changed", response.getBody().get("message"));
    }

    @Test
    public void amendmentConflictAndValidationReturnStableErrorCodes() {
        MicrobiologyRestExceptionHandler handler = new MicrobiologyRestExceptionHandler();

        ResponseEntity<Map<String, Object>> conflict = handler
                .handleAmendmentConflict(new MicroAmendmentConflictException("AMENDMENT_ALREADY_OPEN"));
        ResponseEntity<Map<String, Object>> validation = handler
                .handleValidation(new IllegalArgumentException("AMENDMENT_REASON_REQUIRED"));

        assertEquals(409, conflict.getStatusCode().value());
        assertEquals("MICROBIOLOGY_AMENDMENT_CONFLICT", conflict.getBody().get("error"));
        assertEquals(400, validation.getStatusCode().value());
        assertEquals("MICROBIOLOGY_VALIDATION_ERROR", validation.getBody().get("error"));
    }

    @Test
    public void aTestThatCanNoLongerBeOrderedReturnsItsOwnCodeAndReason() {
        ResponseEntity<Map<String, Object>> response = new MicrobiologyRestExceptionHandler()
                .handleNotOrderable(new TestNotOrderableException(
                        "Culture can no longer be ordered because the test is inactive. Take it off the order to save."));

        assertEquals(400, response.getStatusCode().value());
        assertEquals("TEST_NOT_ORDERABLE", response.getBody().get("error"));
        assertEquals("Culture can no longer be ordered because the test is inactive. Take it off the order to save.",
                response.getBody().get("message"));
    }

    @Test
    public void astConflictReturnsNamedConflict() {
        ResponseEntity<Map<String, Object>> response = new MicrobiologyRestExceptionHandler()
                .handleAstConflict(new MicroAstConflictException("AST_SOURCE_RUN_REVIEW_REQUIRED"));

        assertEquals(409, response.getStatusCode().value());
        assertEquals("MICROBIOLOGY_AST_CONFLICT", response.getBody().get("error"));
        assertEquals("AST_SOURCE_RUN_REVIEW_REQUIRED", response.getBody().get("message"));
    }

    @Test
    public void moduleSpecificLockHandlerWinsOverGlobalRuntimeHandler() throws Exception {
        var isolateService = org.mockito.Mockito
                .mock(org.openelisglobal.microbiology.service.MicroIsolateWorkspaceService.class);
        when(isolateService.pick(any(), any(), any()))
                .thenThrow(new MicroCaseLockedException("Final-released microbiology cases cannot be changed"));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new MicroIsolateRestController(isolateService))
                .setControllerAdvice(new MicrobiologyRestExceptionHandler(), new ControllerSetup()).build();
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(42);

        mockMvc.perform(post("/rest/microbiology/cases/case-1/isolates")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "caseId": "case-1",
                          "isolateLabel": "ISO-LOCKED",
                          "preliminaryOrganismText": "Must not persist",
                          "significance": "UNKNOWN"
                        }
                        """)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("MICROBIOLOGY_CASE_LOCKED"));
    }
}
