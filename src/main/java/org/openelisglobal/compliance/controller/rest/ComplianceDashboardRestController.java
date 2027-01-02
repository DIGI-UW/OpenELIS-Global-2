package org.openelisglobal.compliance.controller.rest;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.openelisglobal.compliance.controller.rest.dto.DashboardSummaryDTO;
import org.openelisglobal.compliance.controller.rest.dto.DashboardTrendDTO;
import org.openelisglobal.compliance.controller.rest.dto.PagedExceedanceDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteComparisonDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteParameterTrendDTO;
import org.openelisglobal.compliance.service.ComplianceDashboardQueryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/rest/compliance/dashboard")
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'RECEPTION', 'RESULTS', 'VALIDATION')")
public class ComplianceDashboardRestController {

    static final int MAX_PAGE_SIZE = 100;

    @Autowired
    private ComplianceDashboardQueryService dashboardService;

    @GetMapping("/summary")
    public ResponseEntity<DashboardSummaryDTO> getSummary(@RequestParam(required = false) String siteIds,
            @RequestParam(required = false) String standardId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        LocalDate start = startDate != null ? startDate : end.minusMonths(12);
        validateDateRange(start, end);
        return ResponseEntity.ok(dashboardService.getSummary(parseSiteIds(siteIds), standardId, start, end));
    }

    @GetMapping("/trend")
    public ResponseEntity<DashboardTrendDTO> getTrend(@RequestParam(required = false) String siteIds,
            @RequestParam(required = false) String standardId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        LocalDate start = startDate != null ? startDate : end.minusMonths(12);
        validateDateRange(start, end);
        return ResponseEntity.ok(dashboardService.getTrend(parseSiteIds(siteIds), standardId, start, end));
    }

    @GetMapping("/sites/{siteId}/parameters")
    public ResponseEntity<SiteParameterTrendDTO> getSiteParameters(@PathVariable String siteId,
            @RequestParam(required = false) String standardId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        LocalDate start = startDate != null ? startDate : end.minusMonths(12);
        validateDateRange(start, end);
        return ResponseEntity.ok(dashboardService.getSiteParameters(siteId, standardId, start, end));
    }

    @GetMapping("/sites/comparison")
    public ResponseEntity<List<SiteComparisonDTO>> getSiteComparison(@RequestParam(required = false) String standardId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        LocalDate start = startDate != null ? startDate : end.minusMonths(12);
        validateDateRange(start, end);
        return ResponseEntity.ok(dashboardService.getSiteComparison(standardId, start, end));
    }

    @GetMapping("/exceedances")
    public ResponseEntity<PagedExceedanceDTO> getExceedances(@RequestParam(required = false) String siteIds,
            @RequestParam(required = false) String standardId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "date") String sortBy, @RequestParam(defaultValue = "desc") String sortDir) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size must be between 1 and " + MAX_PAGE_SIZE);
        }
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        LocalDate start = startDate != null ? startDate : end.minusMonths(12);
        validateDateRange(start, end);
        return ResponseEntity.ok(dashboardService.getExceedances(parseSiteIds(siteIds), standardId, start, end, page,
                size, sortBy, sortDir));
    }

    private void validateDateRange(LocalDate start, LocalDate end) {
        if (start.isAfter(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate must not be after endDate");
        }
    }

    private List<String> parseSiteIds(String siteIds) {
        if (siteIds == null || siteIds.isBlank()) {
            return null;
        }
        List<String> parsed = Arrays.stream(siteIds.split(",")).map(String::trim).filter(id -> !id.isEmpty())
                .collect(Collectors.toList());
        return parsed.isEmpty() ? null : parsed;
    }
}
