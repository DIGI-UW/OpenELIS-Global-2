package org.openelisglobal.microbiology.controller.rest;

import static org.junit.Assert.assertEquals;

import java.util.Map;
import org.junit.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;

public class MicrobiologyRestExceptionHandlerTest {

    private final MicrobiologyRestExceptionHandler handler = new MicrobiologyRestExceptionHandler();

    @Test
    public void blockedSelfValidationKeepsItsOwnCode() {
        ResponseEntity<Map<String, Object>> response = handler
                .handleAccessDenied(new AccessDeniedException("MICROBIOLOGY_SELF_VALIDATION_BLOCKED"));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("MICROBIOLOGY_SELF_VALIDATION_BLOCKED", response.getBody().get("error"));
        assertEquals("MICROBIOLOGY_SELF_VALIDATION_BLOCKED", response.getBody().get("message"));
    }

    @Test
    public void modifyResultsRoleDenialKeepsItsCode() {
        ResponseEntity<Map<String, Object>> response = handler
                .handleAccessDenied(new AccessDeniedException("MICROBIOLOGY_MODIFY_RESULTS_ROLE_REQUIRED"));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("MICROBIOLOGY_MODIFY_RESULTS_ROLE_REQUIRED", response.getBody().get("error"));
        assertEquals("MICROBIOLOGY_MODIFY_RESULTS_ROLE_REQUIRED", response.getBody().get("message"));
    }

    @Test
    public void everyOtherDenialStaysGeneric() {
        ResponseEntity<Map<String, Object>> response = handler
                .handleAccessDenied(new AccessDeniedException("Access Denied"));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("MICROBIOLOGY_ACCESS_DENIED", response.getBody().get("error"));
        assertEquals(2, response.getBody().size());
    }
}
