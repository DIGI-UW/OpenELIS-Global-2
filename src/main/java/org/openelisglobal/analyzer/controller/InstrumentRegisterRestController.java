package org.openelisglobal.analyzer.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.analyzer.form.InstrumentDetailsRequest;
import org.openelisglobal.analyzer.service.AnalyzerRequestException;
import org.openelisglobal.analyzer.service.InstrumentDetails;
import org.openelisglobal.analyzer.service.InstrumentKindOption;
import org.openelisglobal.analyzer.service.InstrumentRegisterService;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.resultrun.service.ResultRunService;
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
 * The instrument register (OGC-1015): registers an instrument that does not
 * send results and describes any instrument. Analyzer administration, as for
 * setting up a connected analyzer.
 */
@RestController
@RequestMapping("/rest/analyzer/instruments")
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
public class InstrumentRegisterRestController extends BaseRestController {

    private final InstrumentRegisterService instrumentRegisterService;

    private final ResultRunService resultRunService;

    @Autowired
    public InstrumentRegisterRestController(InstrumentRegisterService instrumentRegisterService,
            ResultRunService resultRunService) {
        this.instrumentRegisterService = instrumentRegisterService;
        this.resultRunService = resultRunService;
    }

    /** The kinds an instrument can be; readable wherever the list is. */
    @PreAuthorize("hasAnyRole('ANALYSER_IMPORT', 'ADMIN')")
    @GetMapping("/kinds")
    public ResponseEntity<List<InstrumentKindOption>> kinds() {
        return ResponseEntity.ok(instrumentRegisterService.kinds());
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody InstrumentDetailsRequest input,
            HttpServletRequest request) {
        InstrumentDetails created = instrumentRegisterService.createNotConnected(input, getSysUserId(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(toMap(created));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable String id,
            @Valid @RequestBody InstrumentDetailsRequest input, HttpServletRequest request) {
        return ResponseEntity.ok(toMap(instrumentRegisterService.updateDetails(id, input, getSysUserId(request))));
    }

    /**
     * How many runs still being worked (Open or Held) came from the instrument; the
     * retire confirmation states it, and retiring is still allowed (FR-A5).
     */
    @GetMapping("/{id}/open-runs")
    public ResponseEntity<Map<String, Object>> openRuns(@PathVariable String id) {
        return ResponseEntity.ok(Map.of("analyzerId", id, "openRuns", resultRunService.countActiveRunsOfAnalyzer(id)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(AnalyzerRequestException.body(exception, "Invalid instrument request"));
    }

    private static Map<String, Object> toMap(InstrumentDetails details) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", details.analyzerId());
        body.put("name", details.name());
        body.put("sendsResults", details.sendsResults());
        body.put("kindId", details.kindId());
        body.put("kindCode", details.kindCode());
        body.put("kindLabel", details.kindLabel());
        body.put("makeModel", details.makeModel());
        body.put("serialNumber", details.serialNumber());
        body.put("assetTag", details.assetTag());
        body.put("location", details.location());
        body.put("testUnitIds", details.labUnitIds());
        body.put("usedForTestIds", details.usedForTestIds());
        body.put("status", details.status());
        body.put("serviceStatus", details.serviceStatus() == null ? null : details.serviceStatus().name());
        return body;
    }
}
