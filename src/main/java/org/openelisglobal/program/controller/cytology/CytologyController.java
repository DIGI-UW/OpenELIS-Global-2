package org.openelisglobal.program.controller.cytology;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.rest.util.DashboardPage;
import org.openelisglobal.common.rest.util.DashboardPaging;
import org.openelisglobal.program.bean.CytologyDashBoardCount;
import org.openelisglobal.program.service.ProgramSampleLabUnitScope;
import org.openelisglobal.program.service.cytology.CytologyDisplayService;
import org.openelisglobal.program.service.cytology.CytologySampleService;
import org.openelisglobal.program.valueholder.cytology.CytologyCaseViewDisplayItem;
import org.openelisglobal.program.valueholder.cytology.CytologyDisplayItem;
import org.openelisglobal.program.valueholder.cytology.CytologySample;
import org.openelisglobal.program.valueholder.cytology.CytologySample.CytologyStatus;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasAnyRole('RESULTS', 'CYTOPATHOLOGIST', 'ADMIN')")
public class CytologyController extends BaseRestController {

    @Autowired
    private CytologySampleService cytologySampleService;

    @Autowired
    private CytologyDisplayService cytologyDisplayService;

    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private ProgramSampleLabUnitScope programSampleLabUnitScope;

    /**
     * Ids of the cases the last search found, in pages of paging.results.pageSize.
     */
    private final DashboardPaging<Integer> dashboardPaging = new DashboardPaging<>("cytologyDashboard");

    /**
     * One page of the dashboard. A request with {@code page} re-slices the list the
     * session already holds; any other request runs the search again and answers
     * with its first page. Only the page's rows are built.
     */
    @GetMapping(value = "/rest/cytology/dashboard", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public DashboardPage<CytologyDisplayItem> getFilteredCytologyEntries(
            @RequestParam(required = false) String searchTerm,
            @RequestParam(required = false) CytologyStatus[] statuses, @RequestParam(required = false) Integer page,
            HttpServletRequest request) {
        HttpSession session = request.getSession();
        List<Integer> pageIds;
        int pageNumber;
        if (page != null) {
            pageNumber = Math.max(page, 1);
            pageIds = dashboardPaging.page(session, pageNumber);
        } else {
            pageNumber = 1;
            List<CytologyStatus> requested = statuses == null ? List.of() : Arrays.asList(statuses);
            pageIds = dashboardPaging.cache(session,
                    programSampleLabUnitScope
                            .visible(getSysUserId(request),
                                    cytologySampleService.searchWithStatusAndTerm(requested, searchTerm))
                            .stream().map(e -> e.getId()).toList());
        }
        List<CytologyDisplayItem> items = pageIds.stream().map(cytologyDisplayService::convertToDisplayItem)
                .collect(Collectors.toList());
        return new DashboardPage<>(items, dashboardPaging.pagingBean(session, pageNumber),
                dashboardPaging.totalItems(session));
    }

    @GetMapping(value = "/rest/cytology/dashboard/count", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<CytologyDashBoardCount> getCytologyDashBoardMetrics(HttpServletRequest request) {
        String user = getSysUserId(request);
        if (programSampleLabUnitScope.isRestricted(user)) {
            return ResponseEntity.ok(visibleCount(user));
        }
        CytologyDashBoardCount count = new CytologyDashBoardCount();
        count.setInProgress(cytologySampleService
                .getCountWithStatus(Arrays.asList(CytologyStatus.PREPARING_SLIDES, CytologyStatus.SCREENING)));
        count.setAwaitingReview(
                cytologySampleService.getCountWithStatus(Arrays.asList(CytologyStatus.READY_FOR_CYTOPATHOLOGIST)));

        Timestamp currentTimestamp = new Timestamp(System.currentTimeMillis());
        Instant weekAgoInstant = Instant.now().minus(7, ChronoUnit.DAYS);
        Timestamp weekAgoTimestamp = Timestamp.from(weekAgoInstant);
        count.setComplete(cytologySampleService.getCountWithStatusBetweenDates(Arrays.asList(CytologyStatus.COMPLETED),
                weekAgoTimestamp, currentTimestamp));
        return ResponseEntity.ok(count);
    }

    /** The dashboard tiles counted over the cases the user may read. */
    private CytologyDashBoardCount visibleCount(String user) {
        CytologyDashBoardCount count = new CytologyDashBoardCount();
        count.setInProgress(programSampleLabUnitScope.count(user,
                () -> cytologySampleService
                        .getWithStatus(Arrays.asList(CytologyStatus.PREPARING_SLIDES, CytologyStatus.SCREENING)),
                c -> true));
        count.setAwaitingReview(programSampleLabUnitScope.count(user,
                () -> cytologySampleService.getWithStatus(Arrays.asList(CytologyStatus.READY_FOR_CYTOPATHOLOGIST)),
                c -> true));
        Timestamp weekAgo = Timestamp.from(Instant.now().minus(7, ChronoUnit.DAYS));
        count.setComplete(programSampleLabUnitScope.count(user,
                () -> cytologySampleService.getWithStatus(Arrays.asList(CytologyStatus.COMPLETED)),
                c -> c.getLastupdated() != null && !c.getLastupdated().before(weekAgo)));
        return count;
    }

    @PostMapping(value = "/rest/cytology/assignTechnician", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<String> assignTechnician(@RequestParam Integer cytologySampleId, HttpServletRequest request) {
        String currentUserId = getSysUserId(request);
        programSampleLabUnitScope.requireVisible(currentUserId, cytologySampleService.get(cytologySampleId));
        cytologySampleService.assignTechnician(cytologySampleId, systemUserService.get(currentUserId));
        return ResponseEntity.ok("ok");
    }

    @PostMapping(value = "/rest/cytology/assignCytoPathologist", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('CYTOPATHOLOGIST', 'ADMIN')")
    @ResponseBody
    public ResponseEntity<String> assignPathologist(@RequestParam Integer cytologySampleId,
            HttpServletRequest request) {
        String currentUserId = getSysUserId(request);
        programSampleLabUnitScope.requireVisible(currentUserId, cytologySampleService.get(cytologySampleId));
        cytologySampleService.assignCytoPathologist(cytologySampleId, systemUserService.get(currentUserId));
        return ResponseEntity.ok("ok");
    }

    @GetMapping(value = "/rest/cytology/caseView/{cytologySampleId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public CytologyCaseViewDisplayItem getCytologyEntry(@PathVariable("cytologySampleId") Integer cytologySampleId,
            HttpServletRequest request) {
        programSampleLabUnitScope.requireVisible(getSysUserId(request), cytologySampleService.get(cytologySampleId));
        return cytologyDisplayService.convertToCaseDisplayItem(cytologySampleId);
    }

    @PostMapping(value = "/rest/cytology/caseView/{cytologySampleId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public CytologySampleForm createCytologyEntry(@PathVariable("cytologySampleId") Integer cytologySampleId,
            @RequestBody CytologySampleForm form, HttpServletRequest request) {
        programSampleLabUnitScope.requireVisible(getSysUserId(request), cytologySampleService.get(cytologySampleId));
        form.setSystemUserId(this.getSysUserId(request));
        cytologySampleService.updateWithFormValues(cytologySampleId, form);

        return form;
    }

    /**
     * A cytology case id nothing carries is not found, not a server error. Any
     * other missing row (a user id posted with a save, for one) says nothing about
     * the case, so it stays the server error the application answers for any
     * unexpected failure; a handler declared here is the only one Spring tries, so
     * it is answered here rather than rethrown.
     */
    @ExceptionHandler(ObjectNotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(ObjectNotFoundException e) {
        if (CytologySample.class.getName().equals(e.getEntityName())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "No cytology case with id " + e.getIdentifier()));
        }
        LogEvent.logError(e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("status",
                HttpStatus.INTERNAL_SERVER_ERROR.value(), "error", HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase()));
    }
}
