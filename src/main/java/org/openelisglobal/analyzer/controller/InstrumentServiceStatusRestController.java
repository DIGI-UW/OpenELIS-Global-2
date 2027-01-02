package org.openelisglobal.analyzer.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.openelisglobal.analyzer.form.RequiredCheckRequest;
import org.openelisglobal.analyzer.form.ServiceStatusNoteRequest;
import org.openelisglobal.analyzer.service.AnalyzerRequestException;
import org.openelisglobal.analyzer.service.InstrumentServiceStatusService;
import org.openelisglobal.analyzer.service.InstrumentStatusSummary;
import org.openelisglobal.analyzer.service.ServiceStatusView;
import org.openelisglobal.common.rest.BaseRestController;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * An instrument's service status panel (OGC-1015 FR-C1, FR-D3, FR-D4): its
 * status with the reasons, its required checks, and taking it out of and
 * returning it to service. Readable wherever the Maintenance page is. Until the
 * FRS privileges exist, Validation rights or a Global Administrator take an
 * instrument out of service and return it (analyzer:set_service_status), and a
 * Global Administrator edits the required checks (analyzer:manage). The list of
 * every instrument's summary feeds the instrument field of Results Entry
 * (FR-F2).
 */
@RestController
@RequestMapping("/rest/analyzer/service-status")
@PreAuthorize("hasAnyRole('RESULTS', 'VALIDATION', 'ADMIN')")
public class InstrumentServiceStatusRestController extends BaseRestController {

    private static final String SET_STATUS_RIGHTS = "hasAnyRole('VALIDATION', 'ADMIN')";

    private static final String MANAGE_RIGHTS = "hasRole('ADMIN')";

    private final InstrumentServiceStatusService serviceStatusService;

    @Autowired
    public InstrumentServiceStatusRestController(InstrumentServiceStatusService serviceStatusService) {
        this.serviceStatusService = serviceStatusService;
    }

    @GetMapping
    public ResponseEntity<List<InstrumentStatusSummary>> summaries() {
        return ResponseEntity.ok(List.copyOf(serviceStatusService.summaries(LocalDate.now()).values()));
    }

    @GetMapping("/{analyzerId}")
    public ResponseEntity<ServiceStatusView> status(@PathVariable String analyzerId) {
        return ResponseEntity.ok(serviceStatusService.status(analyzerId, LocalDate.now()));
    }

    @PreAuthorize(MANAGE_RIGHTS)
    @PostMapping("/{analyzerId}/checks")
    public ResponseEntity<ServiceStatusView> addCheck(@PathVariable String analyzerId,
            @RequestBody RequiredCheckRequest input, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(serviceStatusService.addCheck(analyzerId, input, getSysUserId(request)));
    }

    @PreAuthorize(MANAGE_RIGHTS)
    @PutMapping("/{analyzerId}/checks/{checkId}")
    public ResponseEntity<ServiceStatusView> updateCheck(@PathVariable String analyzerId, @PathVariable String checkId,
            @RequestBody RequiredCheckRequest input, HttpServletRequest request) {
        return ResponseEntity.ok(serviceStatusService.updateCheck(analyzerId, checkId, input, getSysUserId(request)));
    }

    @PreAuthorize(MANAGE_RIGHTS)
    @PostMapping("/{analyzerId}/checks/{checkId}/deactivate")
    public ResponseEntity<ServiceStatusView> deactivateCheck(@PathVariable String analyzerId,
            @PathVariable String checkId, HttpServletRequest request) {
        return ResponseEntity.ok(serviceStatusService.deactivateCheck(analyzerId, checkId, getSysUserId(request)));
    }

    @PreAuthorize(SET_STATUS_RIGHTS)
    @PostMapping("/{analyzerId}/take-out")
    public ResponseEntity<ServiceStatusView> takeOut(@PathVariable String analyzerId,
            @Valid @RequestBody ServiceStatusNoteRequest input, HttpServletRequest request) {
        return ResponseEntity
                .ok(serviceStatusService.takeOutOfService(analyzerId, input.getNote(), getSysUserId(request)));
    }

    @PreAuthorize(SET_STATUS_RIGHTS)
    @PostMapping("/{analyzerId}/return")
    public ResponseEntity<ServiceStatusView> returnToService(@PathVariable String analyzerId,
            @Valid @RequestBody(required = false) ServiceStatusNoteRequest input, HttpServletRequest request) {
        return ResponseEntity.ok(serviceStatusService.returnToService(analyzerId,
                input == null ? null : input.getNote(), getSysUserId(request)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest()
                .body(AnalyzerRequestException.body(exception, "Invalid service status request"));
    }
}
