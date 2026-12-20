package org.openelisglobal.common.management.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;
import org.openelisglobal.common.management.labunit.LabUnitImportExportService;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.test.service.TestSectionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * OGC-189 M5b: Lab Units Import/Export endpoints modeled on
 * {@code LocationsImportRestController}.
 *
 * <p>
 * Flow: upload a JSON or CSV file to {@code /import/preview} (writes nothing),
 * review outcomes and skipped tests, then apply via {@code /import/apply}.
 */
@RestController
@RequestMapping("/rest/lab-units-management")
@PreAuthorize("hasRole('ADMIN')")
public class LabUnitImportExportRestController extends BaseRestController {

    @Autowired
    private LabUnitImportExportService importExportService;

    @Autowired(required = false)
    private DisplayListService displayListService;

    @Autowired
    private TestSectionService testSectionService;

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = LabUnitImportExportApi.FORMAT_JSON) String format,
            @RequestParam(defaultValue = LabUnitImportExportApi.SCOPE_CONFIG) String scope) {
        if (!LabUnitImportExportApi.isValidFormat(format)) {
            throw new IllegalArgumentException("Invalid export format '" + format + "'. Allowed values: json, csv");
        }
        if (!LabUnitImportExportApi.isValidScope(scope)) {
            throw new IllegalArgumentException(
                    "Invalid export scope '" + scope + "'. Allowed values: config, with_tests, full");
        }
        String fileName = "lab-units-" + scope + "." + format;
        if (LabUnitImportExportApi.FORMAT_CSV.equals(format)) {
            String content = importExportService.exportCsv(scope);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                    .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                    .body(content.getBytes(StandardCharsets.UTF_8));
        }
        String content = importExportService.exportJson(scope);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.APPLICATION_JSON).body(content.getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping(value = "/import/preview", produces = MediaType.APPLICATION_JSON_VALUE)
    public ImportPlan preview(@RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = LabUnitImportExportApi.MODE_BOTH) String mode) throws IOException {
        return importExportService.preview(file.getInputStream(), file.getOriginalFilename(), mode);
    }

    @PostMapping(value = "/import/apply", produces = MediaType.APPLICATION_JSON_VALUE)
    public ImportPlan apply(@RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = LabUnitImportExportApi.MODE_BOTH) String mode, HttpServletRequest request)
            throws IOException {
        ImportPlan applied = importExportService.apply(file.getInputStream(), file.getOriginalFilename(), mode,
                getSysUserId(request));
        refreshLabUnitLists();
        return applied;
    }

    private void refreshLabUnitLists() {
        DisplayListService lists = displayListService != null ? displayListService : DisplayListService.getInstance();
        if (lists != null) {
            lists.refreshList(DisplayListService.ListType.TEST_SECTION_ACTIVE);
            lists.refreshList(DisplayListService.ListType.TEST_SECTION_INACTIVE);
            lists.refreshList(DisplayListService.ListType.TEST_SECTION_BY_NAME);
        }
        testSectionService.refreshNames();
    }

    @ExceptionHandler({ IllegalArgumentException.class, IllegalStateException.class })
    public ResponseEntity<Map<String, Object>> refused(RuntimeException e) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", e.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> failed(RuntimeException e) {
        LogEvent.logError(e);
        Map<String, Object> body = new HashMap<>();
        body.put("error", "");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
