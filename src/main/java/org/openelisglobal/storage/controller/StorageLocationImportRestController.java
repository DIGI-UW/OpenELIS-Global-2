package org.openelisglobal.storage.controller;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.storage.service.StorageLocationImportResult;
import org.openelisglobal.storage.service.StorageLocationImportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Administrative import of storage locations. */
@RestController
@RequestMapping("/rest/storage/locations/import")
@PreAuthorize("hasRole('ADMIN')")
public class StorageLocationImportRestController extends BaseRestController {
    private final StorageLocationImportService service;

    public StorageLocationImportRestController(StorageLocationImportService service) {
        this.service = service;
    }

    /** Preview a UTF-8 CSV upload or apply it when requested. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<StorageLocationImportResult> importLocations(@RequestParam("file") MultipartFile file,
            @RequestParam(name = "dryRun", defaultValue = "true") boolean dryRun) throws IOException {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        String csv;
        try {
            csv = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString();
        } catch (CharacterCodingException e) {
            return ResponseEntity.badRequest().build();
        }
        if (csv.indexOf('\0') >= 0) {
            return ResponseEntity.badRequest().build();
        }
        StorageLocationImportResult result = service.importLocations(new StringReader(csv), dryRun, getSysUserId());
        return ResponseEntity.status(result.errors().isEmpty() ? HttpStatus.OK : HttpStatus.UNPROCESSABLE_ENTITY)
                .body(result);
    }

    /** Download a CSV with the supported columns and two example paths. */
    @GetMapping(value = "/template", produces = "text/csv")
    public ResponseEntity<String> template() {
        String csv = String.join(",", StorageLocationImportService.COLUMNS) + "\r\n"
                + "Main Lab,LAB,Freezer 1,FRZ1,freezer,Top,Rack A,RA,Box 1,B1,8,12\r\n"
                + "Main Lab,,Freezer 1,,,Bottom,,,,,,\r\n";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"storage-locations-template.csv\"")
                .body(csv);
    }
}
