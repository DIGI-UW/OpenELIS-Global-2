package org.openelisglobal.analyzer.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.openelisglobal.analyzer.form.MaintenanceEventRequest;
import org.openelisglobal.analyzer.service.AnalyzerMaintenanceService;
import org.openelisglobal.analyzer.service.AnalyzerRequestException;
import org.openelisglobal.analyzer.service.InstrumentKindOption;
import org.openelisglobal.analyzer.service.MaintenanceCertificateFile;
import org.openelisglobal.analyzer.service.MaintenanceEventView;
import org.openelisglobal.analyzer.service.MaintenanceInstrumentOption;
import org.openelisglobal.analyzer.service.MaintenanceLog;
import org.openelisglobal.common.rest.BaseRestController;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The instruments' maintenance log (OGC-1015 FR-B1 to FR-B8). Until the FRS
 * privileges exist, Results rights log, edit and archive events and attach
 * certificates, Validation rights verify them; a Global Administrator holds
 * both. Readable by either.
 */
@RestController
@RequestMapping("/rest/analyzer/maintenance")
@PreAuthorize("hasAnyRole('RESULTS', 'VALIDATION', 'ADMIN')")
public class AnalyzerMaintenanceRestController extends BaseRestController {

    private static final String LOG_RIGHTS = "hasAnyRole('RESULTS', 'ADMIN')";

    private static final String VERIFY_RIGHTS = "hasAnyRole('VALIDATION', 'ADMIN')";

    private final AnalyzerMaintenanceService maintenanceService;

    @Autowired
    public AnalyzerMaintenanceRestController(AnalyzerMaintenanceService maintenanceService) {
        this.maintenanceService = maintenanceService;
    }

    @GetMapping("/event-types")
    public ResponseEntity<List<InstrumentKindOption>> eventTypes() {
        return ResponseEntity.ok(maintenanceService.eventTypes());
    }

    @GetMapping("/instruments")
    public ResponseEntity<List<MaintenanceInstrumentOption>> instruments() {
        return ResponseEntity.ok(maintenanceService.instruments());
    }

    @GetMapping("/events")
    public ResponseEntity<MaintenanceLog> events(@RequestParam(required = false) List<String> analyzerIds,
            @RequestParam(defaultValue = "false") boolean showArchived) {
        return ResponseEntity.ok(maintenanceService.log(analyzerIds, showArchived, LocalDate.now()));
    }

    @PreAuthorize(LOG_RIGHTS)
    @PostMapping("/events")
    public ResponseEntity<MaintenanceEventView> create(@Valid @RequestBody MaintenanceEventRequest input,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(maintenanceService.create(input, getSysUserId(request)));
    }

    @PreAuthorize(LOG_RIGHTS)
    @PutMapping("/events/{id}")
    public ResponseEntity<MaintenanceEventView> update(@PathVariable String id,
            @Valid @RequestBody MaintenanceEventRequest input, HttpServletRequest request) {
        return ResponseEntity.ok(maintenanceService.update(id, input, getSysUserId(request)));
    }

    @PreAuthorize(VERIFY_RIGHTS)
    @PostMapping("/events/{id}/verify")
    public ResponseEntity<MaintenanceEventView> verify(@PathVariable String id,
            @RequestBody(required = false) Map<String, String> body, HttpServletRequest request) {
        return ResponseEntity
                .ok(maintenanceService.verify(id, body == null ? null : body.get("version"), getSysUserId(request)));
    }

    @PreAuthorize(LOG_RIGHTS)
    @PostMapping("/events/{id}/archive")
    public ResponseEntity<MaintenanceEventView> archive(@PathVariable String id, HttpServletRequest request) {
        return ResponseEntity.ok(maintenanceService.archive(id, getSysUserId(request)));
    }

    @PreAuthorize(LOG_RIGHTS)
    @PostMapping("/events/{id}/unarchive")
    public ResponseEntity<MaintenanceEventView> unarchive(@PathVariable String id, HttpServletRequest request) {
        return ResponseEntity.ok(maintenanceService.unarchive(id, getSysUserId(request)));
    }

    @PreAuthorize(LOG_RIGHTS)
    @PostMapping(value = "/events/{id}/certificate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MaintenanceEventView> attachCertificate(@PathVariable String id,
            @RequestPart("file") MultipartFile file, HttpServletRequest request) throws IOException {
        return ResponseEntity.ok(maintenanceService.attachCertificate(id, file.getOriginalFilename(),
                file.getContentType(), file.getBytes(), getSysUserId(request)));
    }

    /**
     * The certificate PDF, shown in the browser, or saved when download is true.
     */
    @GetMapping("/events/{id}/certificate")
    public ResponseEntity<Resource> certificate(@PathVariable String id,
            @RequestParam(defaultValue = "false") boolean download) {
        MaintenanceCertificateFile file = maintenanceService.certificate(id);
        if (file == null) {
            return ResponseEntity.notFound().build();
        }
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(file.fileName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff").contentLength(file.content().length)
                .body(new ByteArrayResource(file.content()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest()
                .body(AnalyzerRequestException.body(exception, "Invalid maintenance request"));
    }
}
