package org.openelisglobal.microbiology.controller.rest;

import java.time.LocalDate;
import java.util.List;
import org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MicroReferralDiscrepancyRestController extends MicrobiologyRestControllerSupport {

    private final MicroReferralDiscrepancyService service;

    public MicroReferralDiscrepancyRestController(MicroReferralDiscrepancyService service) {
        this.service = service;
    }

    @GetMapping("/rest/microbiology/referral-discrepancies")
    @PreAuthorize("hasAnyRole('ADMIN', 'RESULTS', 'REPORTS')")
    public ResponseEntity<List<MicroReferralDiscrepancyService.Count>> counts(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.counts(from, to));
    }
}
