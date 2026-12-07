package org.openelisglobal.compliance.controller.rest;

import java.util.Map;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.compliance.service.ComplianceMessages;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * A compliance record looked up by an id that no longer exists (deleted in
 * another tab, or a repeated delete) answers 404 with a reason the screens can
 * show, instead of a server error (OGC-1682).
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "org.openelisglobal.compliance.controller.rest")
public class ComplianceRestExceptionHandler {

    @ExceptionHandler(ObjectNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleMissingRecord(ObjectNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("status", HttpStatus.NOT_FOUND.value(), "error", ComplianceMessages.recordNotFound()));
    }
}
