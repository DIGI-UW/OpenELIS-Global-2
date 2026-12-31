package org.openelisglobal.analyzerimport.action;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportException;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportService;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportSummary;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.security.AnalyzerBridgeAuthenticationToken;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives the versioned normalized result contract emitted by Analyzer Bridge.
 */
@RestController
public class AnalyzerFhirImportController extends BaseRestController {

    private static final String CLASS_NAME = "AnalyzerFhirImportController";

    /**
     * The largest body read, the same as {@code SecurityFilter}'s limit. That
     * filter leaves this path out, so without this check a body of any size is held
     * in memory.
     */
    static final int MAX_BODY_BYTES = 50 * 1024 * 1024;

    @Autowired
    private FhirContext fhirContext;

    @Autowired
    private AnalyzerNormalizedResultImportService importService;

    @PostMapping(value = "/analyzer/fhir", consumes = { "application/fhir+json", MediaType.APPLICATION_JSON_VALUE })
    public ResponseEntity<Map<String, Object>> importFhirBundle(HttpServletRequest request) {
        return importFhirBundle(request, MAX_BODY_BYTES);
    }

    /** Takes the limit as a parameter so that tests can use a small one. */
    ResponseEntity<Map<String, Object>> importFhirBundle(HttpServletRequest request, int maxBodyBytes) {
        if (!(SecurityContextHolder.getContext()
                .getAuthentication() instanceof AnalyzerBridgeAuthenticationToken bridge)
                || !bridge.isAuthenticated()) {
            return error(HttpStatus.UNAUTHORIZED, "analyzer.fhirImport.error.unknownConnection",
                    "Bridge certificate required");
        }
        if (request.getContentLengthLong() > maxBodyBytes) {
            return payloadTooLarge(maxBodyBytes);
        }
        try {
            // A chunked request declares no length, so the read stops one byte past the
            // limit.
            byte[] content = request.getInputStream().readNBytes(maxBodyBytes + 1);
            if (content.length > maxBodyBytes) {
                return payloadTooLarge(maxBodyBytes);
            }
            String body = new String(content, StandardCharsets.UTF_8);
            Bundle bundle = fhirContext.newJsonParser().parseResource(Bundle.class, body);
            String actor = getSysUserId(request);
            AnalyzerNormalizedResultImportSummary summary = importService.importBundle(bundle,
                    actor == null || actor.isBlank() ? "1" : actor, bridge.getCertificateSha256());

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", true);
            // The sender's proof of delivery. Identical on a repeat of a delivery already
            // accepted, so a sender that never saw the first answer can confirm against
            // OpenELIS rather than guess whether its retry created a second result.
            response.put("receiptId", summary.receiptId());
            response.put("analyzerId", summary.analyzerId());
            response.put("resultsStaged", summary.resultsStaged());
            response.put("resultsHeld", summary.resultsHeld());
            response.put("controlResultsProcessed", summary.controlResultsProcessed());
            return ResponseEntity.ok(response);
        } catch (AnalyzerNormalizedResultImportException exception) {
            return error(HttpStatus.UNPROCESSABLE_ENTITY, exception.getErrorKey(), exception.getMessage());
        } catch (DataFormatException exception) {
            return error(HttpStatus.BAD_REQUEST, "analyzer.fhirImport.error.invalidPayload",
                    "Request body is not valid FHIR JSON");
        } catch (IllegalArgumentException exception) {
            return error(HttpStatus.BAD_REQUEST, "analyzer.fhirImport.error.invalidContract", exception.getMessage());
        } catch (Exception exception) {
            LogEvent.logError(exception);
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "analyzer.fhirImport.error.importFailed",
                    "Analyzer result import failed");
        }
    }

    private ResponseEntity<Map<String, Object>> payloadTooLarge(int maxBodyBytes) {
        return error(HttpStatus.PAYLOAD_TOO_LARGE, "analyzer.fhirImport.error.payloadTooLarge",
                "Request body is larger than " + maxBodyBytes + " bytes");
    }

    private ResponseEntity<Map<String, Object>> error(HttpStatus status, String errorKey, String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", false);
        response.put("error", message);
        response.put("errorKey", errorKey);
        LogEvent.logWarn(CLASS_NAME, "importFhirBundle", errorKey + ": " + message);
        return ResponseEntity.status(status).body(response);
    }
}
