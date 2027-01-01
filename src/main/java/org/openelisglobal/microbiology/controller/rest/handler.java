package org.openelisglobal.microbiology.controller.rest;

import java.util.Map;
import java.util.Set;
import org.openelisglobal.inventory.service.InventoryLotUnavailableException;
import org.openelisglobal.microbiology.service.MicroAmendmentConflictException;
import org.openelisglobal.microbiology.service.MicroAstConflictException;
import org.openelisglobal.microbiology.service.MicroReferenceConflictException;
import org.openelisglobal.microbiology.service.MicroReleaseBlockedException;
import org.openelisglobal.microbiology.service.MicroWhonetExportBlockedException;
import org.openelisglobal.test.service.TestNotOrderableException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "org.openelisglobal.microbiology.controller.rest")
public class MicrobiologyRestExceptionHandler {

    /**
     * Denials that are a rule rather than a missing permission: the user has the
     * right role, they simply cannot do this to this record. Answering with the
     * generic denial sends them looking for a role problem that does not exist, so
     * these codes are passed through and the screen can say what actually happened.
     */
    private static final Set<String> EXPLAINED_DENIALS = Set.of("MICROBIOLOGY_SELF_VALIDATION_BLOCKED",
            "MICROBIOLOGY_MODIFY_RESULTS_ROLE_REQUIRED");

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(
            org.springframework.security.access.AccessDeniedException exception) {
        String reason = exception.getMessage();
        if (reason != null && EXPLAINED_DENIALS.contains(reason)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("status", 403, "error", reason, "message", reason));
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("status", 403, "error", "MICROBIOLOGY_ACCESS_DENIED"));
    }

    /**
     * A test that can no longer be ordered: the reason is written for the user, so
     * the order screens show it (OGC-1415).
     */
    @ExceptionHandler(TestNotOrderableException.class)
    public ResponseEntity<Map<String, Object>> handleNotOrderable(TestNotOrderableException exception) {
        return ResponseEntity.badRequest().body(Map.of("status", HttpStatus.BAD_REQUEST.value(), "error",
                "TEST_NOT_ORDERABLE", "message", exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("status", HttpStatus.BAD_REQUEST.value(), "error",
                "MICROBIOLOGY_VALIDATION_ERROR", "message", exception.getMessage()));
    }

    @ExceptionHandler(MicroAmendmentConflictException.class)
    public ResponseEntity<Map<String, Object>> handleAmendmentConflict(MicroAmendmentConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", HttpStatus.CONFLICT.value(), "error",
                "MICROBIOLOGY_AMENDMENT_CONFLICT", "message", exception.getMessage()));
    }

    @ExceptionHandler(MicroAstConflictException.class)
    public ResponseEntity<Map<String, Object>> handleAstConflict(MicroAstConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", HttpStatus.CONFLICT.value(), "error",
                "MICROBIOLOGY_AST_CONFLICT", "message", exception.getMessage()));
    }

    @ExceptionHandler(MicroReleaseBlockedException.class)
    public ResponseEntity<Map<String, Object>> handleReleaseBlocked(MicroReleaseBlockedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("status", HttpStatus.CONFLICT.value(), "error", "MICROBIOLOGY_RELEASE_BLOCKED", "message",
                        exception.getMessage(), "blockers", exception.getBlockers()));
    }

    @ExceptionHandler(MicroReferenceConflictException.class)
    public ResponseEntity<Map<String, Object>> handleReferenceConflict(MicroReferenceConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", HttpStatus.CONFLICT.value(), "error",
                "MICROBIOLOGY_REFERENCE_CONFLICT", "message", exception.getMessage()));
    }

    @ExceptionHandler(MicroWhonetExportBlockedException.class)
    public ResponseEntity<Map<String, Object>> handleWhonetExportBlocked(MicroWhonetExportBlockedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", HttpStatus.CONFLICT.value(), "error",
                "MICROBIOLOGY_WHONET_EXPORT_BLOCKED", "message", exception.getMessage()));
    }

    @ExceptionHandler(InventoryLotUnavailableException.class)
    public ResponseEntity<Map<String, Object>> handleUnavailableLot(InventoryLotUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", HttpStatus.CONFLICT.value(), "error",
                "MICROBIOLOGY_LOT_CONFLICT", "message", exception.getCode(), "lotNumber", exception.getLotNumber()));
    }
}
