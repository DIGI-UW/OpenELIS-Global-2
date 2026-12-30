package org.openelisglobal.inventory.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.inventory.service.InventoryLotService;
import org.openelisglobal.inventory.service.InventoryLotUnavailableException;
import org.openelisglobal.inventory.service.ReagentConsumptionService;
import org.openelisglobal.inventory.service.ReagentConsumptionService.AnalysisUsageState;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ConsumptionEventRequest;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReconcileRequest;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReconcileResult;
import org.openelisglobal.inventory.service.ReagentConsumptionService.UsageEventSummary;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST surface for reagent consumption and compensating-credit events (#3530).
 * {@code RESULTS} holds consumption/credit authority for result entry and
 * edits; {@code ADMIN} holds administrative reconciliation authority.
 */
@RestController
@RequestMapping("/rest/inventory/reagent-consumption-events")
@PreAuthorize("hasAnyRole('RESULTS', 'ADMIN')")
public class ReagentConsumptionEventRestController extends BaseRestController {

    @Autowired
    private ReagentConsumptionService reagentConsumptionService;

    @Autowired
    private InventoryLotService inventoryLotService;

    @Autowired(required = false)
    private UserContextHolder userContextHolder;

    private String resolveSysUserId(HttpServletRequest request) {
        Object attr = request.getAttribute(USER_SESSION_DATA);
        if (attr instanceof UserSessionData usd) {
            return String.valueOf(usd.getSystemUserId());
        }
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(USER_SESSION_DATA) instanceof UserSessionData usd) {
            return String.valueOf(usd.getSystemUserId());
        }
        return userContextHolder != null ? userContextHolder.getCurrentSysUserId() : null;
    }

    @GetMapping(value = "/analysis/{analysisId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AnalysisUsageState> getByAnalysis(@PathVariable String analysisId) {
        try {
            return ResponseEntity.ok(reagentConsumptionService.getAnalysisUsageState(Long.valueOf(analysisId)));
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().build();
        } catch (Exception e) {
            LogEvent.logError(e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> recordEvent(@RequestBody ConsumptionEventRequest body, HttpServletRequest httpRequest) {
        try {
            String sysUserId = resolveSysUserId(httpRequest);
            InventoryUsage recorded = reagentConsumptionService.recordConsumptionEvent(body, sysUserId);
            Map<String, Object> response = new HashMap<>();
            response.put("id", recorded.getId());
            response.put("lotId", recorded.getLot() != null ? recorded.getLot().getId() : null);
            response.put("quantityUsed", recorded.getQuantityUsed());
            response.put("sourceType", recorded.getSourceType());
            response.put("remainingQuantity",
                    recorded.getLot() != null ? recorded.getLot().getCurrentQuantity() : null);
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (InventoryLotUnavailableException e) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", e.getMessage());
            error.put("code", e.getCode());
            error.put("lotId", body != null ? body.reagentLotId() : null);
            if (body != null && body.reagentLotId() != null) {
                InventoryLot lot = inventoryLotService.get(body.reagentLotId());
                if (lot != null) {
                    error.put("lotNumber", lot.getLotNumber());
                    error.put("remainingQuantity", lot.getCurrentQuantity());
                    error.put("reconcileUrl", "/inventory?lotId=" + lot.getId() + "&lotNumber=" + lot.getLotNumber());
                }
            }
            return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(InventoryErrorBody.error(e.getMessage()));
        } catch (Exception e) {
            LogEvent.logError(e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(InventoryErrorBody.error("Internal server error"));
        }
    }

    @PostMapping(value = "/reconcile-result", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> reconcileResult(@RequestBody ReconcileRequest body, HttpServletRequest httpRequest) {
        try {
            String sysUserId = resolveSysUserId(httpRequest);
            ReconcileResult result = reagentConsumptionService.reconcileAnalysisUsage(body, sysUserId);
            if (!result.errors().isEmpty()) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(result);
            }
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(InventoryErrorBody.error(e.getMessage()));
        } catch (Exception e) {
            LogEvent.logError(e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(InventoryErrorBody.error("Internal server error"));
        }
    }

    @PostMapping(value = "/void", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> voidResultUsage(@RequestBody VoidRequest body, HttpServletRequest httpRequest) {
        try {
            if (body == null || body.analysisId() == null) {
                return ResponseEntity.badRequest().body(InventoryErrorBody.error("analysisId is required"));
            }
            String sysUserId = resolveSysUserId(httpRequest);
            List<UsageEventSummary> credits = reagentConsumptionService.voidForAnalysis(body.analysisId(),
                    body.testResultId(), body.testId(), sysUserId);
            return ResponseEntity.ok(Map.of("credits", credits));
        } catch (Exception e) {
            LogEvent.logError(e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(InventoryErrorBody.error("Internal server error"));
        }
    }

    public record VoidRequest(Long analysisId, Long testResultId, String testId) {
    }
}
