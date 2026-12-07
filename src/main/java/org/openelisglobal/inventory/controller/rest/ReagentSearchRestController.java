package org.openelisglobal.inventory.controller.rest;

import java.util.List;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.inventory.service.ReagentSearchService;
import org.openelisglobal.inventory.service.ReagentSearchService.ReagentLotOption;
import org.openelisglobal.inventory.service.ReagentSearchService.ReagentSearchMatch;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Combined reagent name + lot number typeahead and FIFO lot picker for Result
 * Entry reagent usage capture (#3530).
 */
@RestController
@RequestMapping("/rest/inventory/reagents")
@PreAuthorize("hasAnyRole('RESULTS', 'ADMIN')")
public class ReagentSearchRestController extends BaseRestController {

    @Autowired
    private ReagentSearchService reagentSearchService;

    @GetMapping(value = "/search", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ReagentSearchMatch>> search(@RequestParam(value = "q", required = false) String query) {
        try {
            return ResponseEntity.ok(reagentSearchService.search(query));
        } catch (Exception e) {
            LogEvent.logError(e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @GetMapping(value = "/{reagentId}/lots/fifo", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ReagentLotOption>> getFifoLots(@PathVariable String reagentId) {
        try {
            return ResponseEntity.ok(reagentSearchService.getFifoLotsForReagent(Long.valueOf(reagentId)));
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().build();
        } catch (Exception e) {
            LogEvent.logError(e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}
