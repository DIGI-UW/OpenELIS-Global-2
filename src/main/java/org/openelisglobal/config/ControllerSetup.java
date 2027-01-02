package org.openelisglobal.config;

import java.net.URI;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.propertyeditor.CaseInsensitiveEnumPropertyEditor;
import org.openelisglobal.common.rest.InvalidRequestFieldException;
import org.openelisglobal.externalconnections.valueholder.ExternalConnection.AuthType;
import org.openelisglobal.externalconnections.valueholder.ExternalConnection.ProgrammedConnection;
import org.openelisglobal.microbiology.service.MicroCaseLockedException;
import org.openelisglobal.program.service.InvalidClinicalAttachmentException;
import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.beans.propertyeditors.URIEditor;
import org.springframework.context.MessageSource;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

// Leaves HIGHEST_PRECEDENCE free for a package-scoped @ControllerAdvice.
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@ControllerAdvice
public class ControllerSetup extends ResponseEntityExceptionHandler {

    /**
     * Keeps the reason a ResponseStatusException or other ErrorResponse carries in
     * its problem detail. The site's message source answers an unknown code with
     * the code itself, so resolving the "problemDetail.*" codes through it replaced
     * every reason with a message code, and no such keys exist to translate.
     */
    @Override
    public void setMessageSource(MessageSource messageSource) {
    }

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAutoGrowCollectionLimit(2048);
        StringTrimmerEditor stringTrimmer = new StringTrimmerEditor(false);
        binder.registerCustomEditor(String.class, stringTrimmer);
        binder.registerCustomEditor(URI.class, new URIEditor(false));
        binder.registerCustomEditor(AuthType.class, new CaseInsensitiveEnumPropertyEditor<>(AuthType.class));
        binder.registerCustomEditor(ProgrammedConnection.class,
                new CaseInsensitiveEnumPropertyEditor<>(ProgrammedConnection.class));
    }

    /**
     * Keeps @PreAuthorize denials on 403: handleRuntimeException would otherwise
     * claim them, since AccessDeniedException is a RuntimeException. Debug-level,
     * because a refusal is the authorization layer working.
     */
    @ExceptionHandler(value = { AccessDeniedException.class })
    protected ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        LogEvent.logDebug(this.getClass().getName(), "handleAccessDenied", ex.getMessage());
        return new ResponseEntity<>(buildGenericErrorBody(HttpStatus.FORBIDDEN), new HttpHeaders(),
                HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(InvalidClinicalAttachmentException.class)
    protected ResponseEntity<Object> handleInvalidClinicalAttachment(InvalidClinicalAttachmentException ex) {
        Map<String, Object> body = buildGenericErrorBody(HttpStatus.BAD_REQUEST);
        body.put("messageKey", "clinicalAttachment.uploadHint");
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(MicroCaseLockedException.class)
    protected ResponseEntity<Map<String, Object>> handleLockedMicrobiologyCase(MicroCaseLockedException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", HttpStatus.CONFLICT.value(), "error",
                "MICROBIOLOGY_CASE_LOCKED", "message", ex.getMessage()));
    }

    /**
     * Keeps request-field parsing failures on 400: {@code handleRuntimeException}
     * would otherwise claim them, since {@link InvalidRequestFieldException}
     * extends {@link IllegalArgumentException}. Plain
     * {@link IllegalArgumentException}s from server code stay on 500.
     */
    @ExceptionHandler(value = { InvalidRequestFieldException.class })
    protected ResponseEntity<Object> handleInvalidRequestFieldException(InvalidRequestFieldException ex,
            WebRequest request) {
        String origin = Arrays.stream(ex.getStackTrace())
                .filter(frame -> frame.getClassName().startsWith("org.openelisglobal.")).findFirst()
                .map(StackTraceElement::toString).orElse("outside OpenELIS code");
        LogEvent.logWarn(this.getClass().getName(), "handleInvalidRequestFieldException", ex + " at " + origin);
        Map<String, Object> body = buildGenericErrorBody(HttpStatus.BAD_REQUEST);
        body.put("message", ex.getMessage());
        return new ResponseEntity<>(body, new HttpHeaders(), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(value = { RuntimeException.class })
    protected ResponseEntity<Object> handleRuntimeException(RuntimeException ex, WebRequest request) {
        LogEvent.logError(ex);
        return new ResponseEntity<>(buildGenericErrorBody(HttpStatus.INTERNAL_SERVER_ERROR), new HttpHeaders(),
                HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(value = { LIMSRuntimeException.class })
    protected ResponseEntity<Object> handleLIMSRuntimeException(RuntimeException ex, WebRequest request) {
        LogEvent.logError(ex);
        return new ResponseEntity<>(buildGenericErrorBody(HttpStatus.INTERNAL_SERVER_ERROR), new HttpHeaders(),
                HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private Map<String, Object> buildGenericErrorBody(HttpStatus status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", new Date());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        return body;
    }

    /**
     * A body Jackson cannot map (a value outside an enum, a malformed date) is the
     * caller's error, so it stays a 400, with a messageKey the UI can translate
     * instead of a bare "Failed to read request".
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        LogEvent.logError(ex);
        Map<String, Object> body = buildGenericErrorBody(HttpStatus.BAD_REQUEST);
        body.put("messageKey", "error.request.unreadable");
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(MissingServletRequestParameterException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        LogEvent.logError(ex);
        return super.handleMissingServletRequestParameter(ex, headers, status, request);
    }

    // error handle for @Valid
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        // Log validation errors for debugging
        LogEvent.logWarn(this.getClass().getName(), "handleMethodArgumentNotValid",
                "Validation failed for " + ex.getObjectName() + ": " + ex.getMessage());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", new Date());
        body.put("status", status.value());

        // Get all errors
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            String message = fieldError.getDefaultMessage() != null ? fieldError.getDefaultMessage() : "";
            errors.merge(fieldError.getField(), message, (existing, replacement) -> {
                if (existing.isEmpty()) {
                    return replacement;
                }
                if (replacement.isEmpty() || existing.equals(replacement)) {
                    return existing;
                }
                return existing + "; " + replacement;
            });
        }

        // Get all errors
        List<String> globalErrors = ex.getBindingResult().getGlobalErrors().stream().map(x -> x.getDefaultMessage())
                .collect(Collectors.toList());
        if (!errors.isEmpty()) {
            body.put("errors", errors);
        }
        if (!globalErrors.isEmpty()) {
            body.put("globalErrors", globalErrors);
        }

        return new ResponseEntity<>(body, headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        LogEvent.logError(ex);
        return super.handleHttpMediaTypeNotSupported(ex, headers, status, request);
    }
}
