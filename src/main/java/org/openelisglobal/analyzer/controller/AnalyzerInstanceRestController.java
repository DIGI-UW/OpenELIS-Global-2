package org.openelisglobal.analyzer.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openelisglobal.analyzer.form.AnalyzerInstanceRequest;
import org.openelisglobal.analyzer.form.AnalyzerMappingSelectionRequest;
import org.openelisglobal.analyzer.service.AnalyzerAdoptionService;
import org.openelisglobal.analyzer.service.AnalyzerInstanceService;
import org.openelisglobal.analyzer.service.AnalyzerInstanceState;
import org.openelisglobal.analyzer.service.AnalyzerInstanceView;
import org.openelisglobal.analyzer.service.AnalyzerMappingAdoption;
import org.openelisglobal.analyzer.service.AnalyzerMappingEditorService;
import org.openelisglobal.analyzer.service.AnalyzerMappingSnapshot;
import org.openelisglobal.analyzer.service.AnalyzerMappingUpdate;
import org.openelisglobal.analyzer.service.AnalyzerMappingView;
import org.openelisglobal.analyzer.service.AnalyzerRequestException;
import org.openelisglobal.analyzer.service.BridgeAnalyzerConnectionException;
import org.openelisglobal.analyzer.service.InstrumentDetails;
import org.openelisglobal.analyzer.service.InstrumentRegisterService;
import org.openelisglobal.analyzer.service.InstrumentServiceStatusService;
import org.openelisglobal.analyzer.service.InstrumentStatusSummary;
import org.openelisglobal.analyzer.valueholder.Analyzer;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest/analyzer/analyzers")
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
public class AnalyzerInstanceRestController extends BaseRestController {

    private final AnalyzerInstanceService analyzerInstanceService;
    private final AnalyzerAdoptionService adoptionService;
    private final AnalyzerMappingEditorService editorService;
    private final InstrumentRegisterService instrumentRegisterService;
    private final InstrumentServiceStatusService serviceStatusService;

    @Autowired
    public AnalyzerInstanceRestController(AnalyzerInstanceService analyzerInstanceService,
            AnalyzerAdoptionService adoptionService, AnalyzerMappingEditorService editorService,
            InstrumentRegisterService instrumentRegisterService, InstrumentServiceStatusService serviceStatusService) {
        this.analyzerInstanceService = analyzerInstanceService;
        this.adoptionService = adoptionService;
        this.editorService = editorService;
        this.instrumentRegisterService = instrumentRegisterService;
        this.serviceStatusService = serviceStatusService;
    }

    /**
     * An adoption plan with the mapping it would save if the operator changes
     * nothing, as the editor shows it.
     */
    public record AdoptionReview(String analyzerId, String profileId, int fromRevision, int toRevision,
            String baseMappingFingerprint, List<AnalyzerMappingAdoption.Row> rows, AnalyzerMappingView proposal) {
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody AnalyzerInstanceRequest input,
            HttpServletRequest request) {
        AnalyzerInstanceView created = analyzerInstanceService.create(input, getSysUserId(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(toMap(created));
    }

    /**
     * Every instrument in the register, connected or not (OGC-1015 FR-A4). QC and
     * microbiology pages list analyzers for the import role too. The search reads
     * the name, the analyzer type, the serial number and the asset tag. Each row
     * carries its service status, first reason and next due check as
     * InstrumentServiceStatusService works them out.
     */
    @PreAuthorize("hasAnyRole('ANALYSER_IMPORT', 'ADMIN')")
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, defaultValue = "false") boolean includeRetired,
            @RequestParam(required = false) Boolean sendsResults, @RequestParam(required = false) String kind,
            @RequestParam(required = false) String labUnit, @RequestParam(required = false) String serviceStatus) {
        String normalizedSearch = search == null ? null : search.trim().toLowerCase(Locale.ROOT);
        boolean askingForRetired = Analyzer.AnalyzerStatus.RETIRED.name().equalsIgnoreCase(status);
        Map<String, InstrumentDetails> details = instrumentRegisterService.detailsByAnalyzerId();
        Map<String, InstrumentStatusSummary> summaries = serviceStatusService.summaries(LocalDate.now());
        List<Map<String, Object>> analyzers = analyzerInstanceService.list().stream()
                .filter(state -> includeRetired || askingForRetired
                        || state.status() != Analyzer.AnalyzerStatus.RETIRED)
                .filter(state -> normalizedSearch == null || normalizedSearch.isEmpty()
                        || matches(normalizedSearch, state, details.get(state.analyzerId())))
                .filter(state -> status == null || status.isBlank() || state.status().name().equalsIgnoreCase(status))
                .filter(state -> sendsResults == null || sendsResults == sendsResults(details.get(state.analyzerId())))
                .filter(state -> kind == null || kind.isBlank()
                        || (details.get(state.analyzerId()) != null
                                && kind.trim().equals(details.get(state.analyzerId()).kindId())))
                .filter(state -> labUnit == null || labUnit.isBlank() || state.labUnitIds().contains(labUnit.trim()))
                .filter(state -> serviceStatus == null || serviceStatus.isBlank()
                        || (summaries.get(state.analyzerId()) != null
                                && serviceStatus.trim().equalsIgnoreCase(summaries.get(state.analyzerId()).status())))
                .map(state -> withDetails(toStateMap(state), details.get(state.analyzerId()),
                        summaries.get(state.analyzerId())))
                .toList();
        return ResponseEntity.ok(Map.of("analyzers", analyzers));
    }

    private static boolean matches(String search, AnalyzerInstanceState state, InstrumentDetails details) {
        return contains(state.name(), search) || contains(state.profileId(), search) || (details != null
                && (contains(details.serialNumber(), search) || contains(details.assetTag(), search)));
    }

    private static boolean contains(String value, String search) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(search);
    }

    private static boolean sendsResults(InstrumentDetails details) {
        return details == null || details.sendsResults();
    }

    private static Map<String, Object> withDetails(Map<String, Object> row, InstrumentDetails details,
            InstrumentStatusSummary summary) {
        row.put("sendsResults", sendsResults(details));
        row.put("serviceStatus", summary == null ? null : summary.status());
        row.put("serviceReasonCount", summary == null ? 0 : summary.reasonCount());
        row.put("serviceReason", summary == null ? null : summary.firstReason());
        row.put("nextDueDate", summary == null ? null : summary.nextDueDate());
        row.put("nextDueState", summary == null ? null : summary.nextDueState());
        row.put("nextDueEventType", summary == null ? null : summary.nextDueEventType());
        if (details == null) {
            return row;
        }
        row.put("kindId", details.kindId());
        row.put("kindCode", details.kindCode());
        row.put("kindLabel", details.kindLabel());
        row.put("makeModel", details.makeModel());
        row.put("serialNumber", details.serialNumber());
        row.put("assetTag", details.assetTag());
        row.put("location", details.location());
        row.put("usedForTestIds", details.usedForTestIds());
        return row;
    }

    @PreAuthorize("hasAnyRole('ANALYSER_IMPORT', 'ADMIN')")
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String id) {
        return ResponseEntity.ok(toMap(analyzerInstanceService.get(id)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable String id,
            @Valid @RequestBody AnalyzerInstanceRequest input, HttpServletRequest request) {
        return ResponseEntity.ok(toMap(analyzerInstanceService.update(id, input, getSysUserId(request))));
    }

    @PutMapping("/{id}/mapping/apply")
    public ResponseEntity<Map<String, Object>> applyMapping(@PathVariable String id,
            @Valid @RequestBody AnalyzerMappingSelectionRequest input, HttpServletRequest request) {
        return ResponseEntity.ok(toMap(analyzerInstanceService.applyMapping(id, input.getMappingId(),
                input.getRevision(), input.getMappingFingerprint(), getSysUserId(request))));
    }

    /**
     * What adopting a newer revision of the analyzer's profile does to each record.
     */
    @GetMapping("/{id}/adoption")
    public ResponseEntity<AdoptionReview> prepareAdoption(@PathVariable String id, @RequestParam int revision) {
        AnalyzerAdoptionService.AdoptionPlan plan = adoptionService.prepareAdoption(id, revision);
        return ResponseEntity.ok(new AdoptionReview(plan.analyzerId(), plan.profileId(), plan.fromRevision(),
                plan.toRevision(), plan.baseMappingFingerprint(), plan.rows(),
                editorService.preview(id, revision, plan.proposals())));
    }

    /**
     * Saves the reviewed decisions as the analyzer's next mapping revision on the
     * newer profile revision; the existing Confirm and Apply put it in force.
     */
    @PostMapping("/{id}/adoption")
    public ResponseEntity<Map<String, Object>> adopt(@PathVariable String id, @RequestParam int revision,
            @RequestBody AnalyzerMappingUpdate decisions, HttpServletRequest request) {
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(id, revision, decisions.baseMappingFingerprint(),
                decisions.toDraft(), getSysUserId(request));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("mappingId", adopted.mapping().getId());
        response.put("mappingRevision", adopted.mapping().getRevisionNumber());
        response.put("mappingFingerprint", adopted.mapping().getMappingFingerprint());
        return ResponseEntity.ok(response);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(AnalyzerRequestException.body(exception, "Invalid analyzer request"));
    }

    /**
     * Apply switches OE2 and the Bridge together, so a Bridge failure there means
     * nothing was applied, unless the Bridge could not be put back.
     */
    @ExceptionHandler(BridgeAnalyzerConnectionException.class)
    public ResponseEntity<Map<String, Object>> handleBridgeFailure(BridgeAnalyzerConnectionException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error",
                "analyzer.bridge.connection.reconcileRequired".equals(exception.messageKey())
                        ? "OpenELIS kept the previous mapping, but the Analyzer Bridge may still be on the new one."
                                + " Apply the mapping again when the Bridge is reachable."
                        : "The Analyzer Bridge could not switch with this mapping, so nothing was applied."
                                + " Try again when it is reachable.");
        body.put("messageKey", exception.messageKey());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
    }

    private static Map<String, Object> toMap(AnalyzerInstanceView view) {
        Map<String, Object> response = toStateMap(view.state());
        response.put("connected", view.connected());
        if (view.connection() != null) {
            response.put("connection", view.connection());
        }
        if (view.connectionErrorKey() != null) {
            response.put("connectionErrorKey", view.connectionErrorKey());
        }
        return response;
    }

    private static Map<String, Object> toStateMap(AnalyzerInstanceState state) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", state.analyzerId());
        response.put("name", state.name());
        response.put("testUnitIds", state.labUnitIds());
        response.put("profileId", state.profileId());
        response.put("profileRevision", state.profileRevision());
        response.put("profileFingerprint", state.profileFingerprint());
        response.put("bridgeId", state.bridgeId());
        response.put("bridgeConnectionId", state.bridgeConnectionId());
        response.put("status", state.status().name());
        response.put("heldResultCount", state.heldResultCount());
        response.put("connected", state.bridgeConnectionId() != null);
        return response;
    }
}
