package org.openelisglobal.program.controller.pathology;

import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PessimisticLockException;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.StaleStateException;
import org.hibernate.exception.LockAcquisitionException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.rest.util.DashboardPage;
import org.openelisglobal.common.rest.util.DashboardPaging;
import org.openelisglobal.program.bean.PathologyDashBoardCount;
import org.openelisglobal.program.service.PathologyCaseRuleException;
import org.openelisglobal.program.service.PathologyDisplayService;
import org.openelisglobal.program.service.PathologyReportService;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.service.PathologySampleService.LabelVerification;
import org.openelisglobal.program.service.ProgramSampleLabUnitScope;
import org.openelisglobal.program.service.ReportPaths;
import org.openelisglobal.program.util.PathologyStages;
import org.openelisglobal.program.valueholder.pathology.PathologyBlock;
import org.openelisglobal.program.valueholder.pathology.PathologyCaseViewDisplayItem;
import org.openelisglobal.program.valueholder.pathology.PathologyDisplayItem;
import org.openelisglobal.program.valueholder.pathology.PathologyReport.PathologyReportType;
import org.openelisglobal.program.valueholder.pathology.PathologyRequest;
import org.openelisglobal.program.valueholder.pathology.PathologySample;
import org.openelisglobal.program.valueholder.pathology.PathologySample.PathologyStatus;
import org.openelisglobal.program.valueholder.pathology.PathologySlide;
import org.openelisglobal.program.valueholder.pathology.ReportView;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PathologyController extends PathologyRestController {

    @Autowired
    private PathologySampleService pathologySampleService;
    @Autowired
    private PathologyDisplayService pathologyDisplayService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private ProgramSampleLabUnitScope programSampleLabUnitScope;
    @Autowired
    private PathologyReportService pathologyReportService;
    @Autowired
    private ServletContext servletContext;

    /**
     * Ids of the cases the last search found, in pages of paging.results.pageSize.
     */
    private final DashboardPaging<Integer> dashboardPaging = new DashboardPaging<>("pathologyDashboard");

    /**
     * One page of the dashboard. A request with {@code page} re-slices the list the
     * session already holds; any other request runs the search again and answers
     * with its first page. Only the page's rows are built.
     */
    @GetMapping(value = "/rest/pathology/dashboard", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public DashboardPage<PathologyDisplayItem> getFilteredPathologyEntries(
            @RequestParam(required = false) String searchTerm,
            @RequestParam(required = false) PathologyStatus[] statuses, @RequestParam(required = false) Integer page,
            HttpServletRequest request) {
        HttpSession session = request.getSession();
        List<Integer> pageIds;
        int pageNumber;
        if (page != null) {
            pageNumber = Math.max(page, 1);
            pageIds = dashboardPaging.page(session, pageNumber);
        } else {
            pageNumber = 1;
            List<PathologyStatus> requested = statuses == null ? List.of() : Arrays.asList(statuses);
            pageIds = dashboardPaging.cache(session,
                    programSampleLabUnitScope
                            .visible(getSysUserId(request),
                                    pathologySampleService.searchWithStatusAndTerm(requested, searchTerm))
                            .stream().map(e -> e.getId()).toList());
        }
        List<PathologyDisplayItem> items = pageIds.stream().map(pathologyDisplayService::convertToDisplayItem)
                .collect(Collectors.toList());
        return new DashboardPage<>(items, dashboardPaging.pagingBean(session, pageNumber),
                dashboardPaging.totalItems(session));
    }

    @GetMapping(value = "/rest/pathology/dashboard/count", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<PathologyDashBoardCount> getFilteredPathologyEntries(HttpServletRequest request) {
        String user = getSysUserId(request);
        if (programSampleLabUnitScope.isRestricted(user)) {
            return ResponseEntity.ok(visibleCount(user));
        }
        PathologyDashBoardCount count = new PathologyDashBoardCount();
        count.setInProgress(pathologySampleService.getCountWithStatus(PathologyStages.inProgress()));
        count.setAwaitingReview(
                pathologySampleService.getCountWithStatus(Arrays.asList(PathologyStatus.READY_PATHOLOGIST)));
        count.setAdditionalRequests(pathologySampleService.getCountWithOpenRequests());

        Timestamp currentTimestamp = new Timestamp(System.currentTimeMillis());
        Instant weekAgoInstant = Instant.now().minus(7, ChronoUnit.DAYS);
        Timestamp weekAgoTimestamp = Timestamp.from(weekAgoInstant);

        count.setComplete(pathologySampleService.getCountWithStatusBetweenDates(
                Arrays.asList(PathologyStatus.COMPLETED), weekAgoTimestamp, currentTimestamp));
        return ResponseEntity.ok(count);
    }

    /** The dashboard tiles counted over the cases the user may read. */
    private PathologyDashBoardCount visibleCount(String user) {
        PathologyDashBoardCount count = new PathologyDashBoardCount();
        count.setInProgress(programSampleLabUnitScope.count(user,
                () -> pathologySampleService.getWithStatus(PathologyStages.inProgress()), c -> true));
        count.setAwaitingReview(programSampleLabUnitScope.count(user,
                () -> pathologySampleService.getWithStatus(Arrays.asList(PathologyStatus.READY_PATHOLOGIST)),
                c -> true));
        count.setAdditionalRequests(
                programSampleLabUnitScope.count(user, pathologySampleService::getAll, c -> c.getRequests() != null && c
                        .getRequests().stream().anyMatch(r -> r.getStatus() == PathologyRequest.RequestStatus.OPENED)));
        Timestamp weekAgo = Timestamp.from(Instant.now().minus(7, ChronoUnit.DAYS));
        count.setComplete(programSampleLabUnitScope.count(user,
                () -> pathologySampleService.getWithStatus(Arrays.asList(PathologyStatus.COMPLETED)),
                c -> c.getLastupdated() != null && !c.getLastupdated().before(weekAgo)));
        return count;
    }

    @PostMapping(value = "/rest/pathology/assignTechnician", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<String> assignTechnician(@RequestParam Integer pathologySampleId,
            HttpServletRequest request) {
        String currentUserId = getSysUserId(request);
        programSampleLabUnitScope.requireVisible(currentUserId, pathologySampleService.get(pathologySampleId));
        pathologySampleService.assignTechnician(pathologySampleId, systemUserService.get(currentUserId), currentUserId);
        return ResponseEntity.ok("ok");
    }

    @PostMapping(value = "/rest/pathology/assignPathologist", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<String> assignPathologist(@RequestParam Integer pathologySampleId,
            HttpServletRequest request) {
        String currentUserId = getSysUserId(request);
        programSampleLabUnitScope.requireVisible(currentUserId, pathologySampleService.get(pathologySampleId));
        pathologySampleService.assignPathologist(pathologySampleId, systemUserService.get(currentUserId),
                currentUserId);
        return ResponseEntity.ok("ok");
    }

    @GetMapping(value = "/rest/pathology/caseView/{pathologySampleId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public PathologyCaseViewDisplayItem getFilteredPathologyEntries(
            @PathVariable("pathologySampleId") Integer pathologySampleId, HttpServletRequest request) {
        programSampleLabUnitScope.requireVisible(getSysUserId(request), pathologySampleService.get(pathologySampleId));
        return pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId);
    }

    /**
     * A post naming a row the case cannot hold is answered with the sentence the
     * service raised, and a designation two saves claimed at once is a conflict.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> getFilteredPathologyEntries(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @RequestBody PathologySampleForm form, HttpServletRequest request) {
        programSampleLabUnitScope.requireVisible(getSysUserId(request), pathologySampleService.get(pathologySampleId));
        form.setSystemUserId(this.getSysUserId(request));
        try {
            pathologySampleService.updateWithFormValues(pathologySampleId, form);
        } catch (PathologyCaseRuleException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            // Designations are worked out in memory, so the case's version check
            // and the unique indexes are the last guards and the save that loses
            // the race has to say so.
            if (concurrentSaveConflict(e)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("conflict", "designation", "error",
                        "another save changed this case at the same moment; reload the case and try again"));
            }
            throw e;
        }
        if (Boolean.TRUE.equals(form.getRelease())) {
            issueFinalReport(pathologySampleId, form);
        }

        return ResponseEntity.ok(form);
    }

    /**
     * The sign-out has committed; its final report is a second step, so a template
     * failure is reported in the answer and never undoes the sign-out. A report
     * that is not the final, as when the case was reopened before this step ran, is
     * a failed step too: the answer names only a final.
     */
    private void issueFinalReport(Integer pathologySampleId, PathologySampleForm form) {
        try {
            ReportView report = pathologyReportService.generate(pathologySampleId, form.getSystemUserId(),
                    ReportPaths.of(servletContext));
            if (PathologyReportType.FINAL.name().equals(report.type())) {
                form.setFinalReport(report);
            } else {
                form.setFinalReportFailed(true);
            }
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            form.setFinalReportFailed(true);
        }
    }

    /**
     * Postgres states for a lock it would not grant: a deadlock it broke, and a
     * lock it gave up waiting on.
     */
    private static final Set<String> LOST_LOCK_STATES = Set.of("40P01", "55P03");

    /**
     * Walks the cause chain for a designation unique index by name, for the version
     * check a save loses when another save of the same case committed first, which
     * is how that race usually ends, or for a lock the database gave up waiting on
     * or broke to end a deadlock between two writes to one case; package-private
     * for its test.
     */
    static boolean concurrentSaveConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException || cause instanceof StaleStateException
                    || cause instanceof OptimisticLockingFailureException || cause instanceof PessimisticLockException
                    || cause instanceof LockTimeoutException || cause instanceof PessimisticLockingFailureException
                    || cause instanceof LockAcquisitionException) {
                return true;
            }
            if (cause instanceof SQLException sqlFailure && LOST_LOCK_STATES.contains(sqlFailure.getSQLState())) {
                return true;
            }
            if (cause.getMessage() != null && (cause.getMessage().contains("pathology_block_designation_uk")
                    || cause.getMessage().contains("pathology_slide_designation_uk")
                    || cause.getMessage().contains("pathology_consultation_awaited_uk"))) {
                return true;
            }
        }
        return false;
    }

    @PostMapping(value = "/rest/pathology/block/{blockId}/deactivate", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> deactivateBlock(@PathVariable("blockId") Integer blockId,
            @RequestBody(required = false) DeactivationRequest body, HttpServletRequest request) {
        PathologySample owner = pathologySampleService.getCaseOfBlock(blockId);
        if (owner != null) {
            programSampleLabUnitScope.requireVisible(getSysUserId(request), owner);
        }
        return pathologySampleService.deactivateBlock(blockId, reasonFrom(body), getSysUserId(request))
                .<ResponseEntity<?>>map(block -> ResponseEntity.ok(toMap(block))).orElseGet(() -> ResponseEntity
                        .status(HttpStatus.NOT_FOUND).body(Map.of("error", "No pathology block with id " + blockId)));
    }

    /**
     * Embeds a cassette; a retired one is refused with the sentence the service
     * raised, and a row another change reached first is a conflict.
     */
    @PostMapping(value = "/rest/pathology/block/{blockId}/embed", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> embedBlock(@PathVariable("blockId") Integer blockId, HttpServletRequest request) {
        PathologySample owner = pathologySampleService.getCaseOfBlock(blockId);
        if (owner != null) {
            programSampleLabUnitScope.requireVisible(getSysUserId(request), owner);
        }
        try {
            return pathologySampleService.embedBlock(blockId, getSysUserId(request))
                    .<ResponseEntity<?>>map(block -> ResponseEntity.ok(toMap(block)))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                            .body(Map.of("error", "No pathology block with id " + blockId)));
        } catch (PathologyCaseRuleException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            // Two embeds of one cassette race on its version check, and the one
            // that loses has to say so rather than fail.
            if (concurrentSaveConflict(e)) {
                return versionConflict("cassette");
            }
            throw e;
        }
    }

    /**
     * Checks a slide's printed label against its block (FR-7.3 to FR-7.5). A match
     * answers 200 with the slide and who verified it when; a mismatch answers 409
     * {@code conflict: "label"} naming both identifiers as they were given, and is
     * recorded all the same; a blank field, a retired or blockless slide and a
     * signed-out case answer 400 with the message id; an unknown slide, or one on a
     * case outside the user's units, 404; and a verification that lost the slide's
     * version check to another 409 {@code conflict: "version"}.
     */
    @PostMapping(value = "/rest/pathology/slide/{slideId}/verify-label", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> verifySlideLabel(@PathVariable("slideId") Integer slideId,
            @RequestBody(required = false) LabelVerificationRequest body, HttpServletRequest request) {
        PathologySample owner = pathologySampleService.getCaseOfSlide(slideId);
        if (owner != null) {
            programSampleLabUnitScope.requireVisible(getSysUserId(request), owner);
        }
        String block = body == null ? null : StringUtils.trimToNull(body.block);
        String slide = body == null ? null : StringUtils.trimToNull(body.slide);
        Optional<LabelVerification> outcome;
        try {
            outcome = pathologySampleService.verifySlideLabel(slideId, block, slide, getSysUserId(request));
        } catch (RuntimeException e) {
            // Two checks of one slide race on its version check, and the one that
            // loses has to say so rather than fail.
            if (concurrentSaveConflict(e)) {
                return versionConflict("slide");
            }
            throw e;
        }
        if (outcome.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "No pathology slide with id " + slideId));
        }
        LabelVerification verification = outcome.get();
        if (!verification.match()) {
            // No status key: the screen's request helper overwrites one with the HTTP
            // status.
            Map<String, Object> mismatch = new LinkedHashMap<>();
            mismatch.put("conflict", "label");
            mismatch.put("messageKey", "pathology.banner.labelMismatch");
            mismatch.put("messageArgs", Map.of("slideBarcode", slide, "blockBarcode", block));
            mismatch.put("error",
                    "Slide label " + slide + " does not match block " + block + ". The slide stays unverified.");
            return ResponseEntity.status(HttpStatus.CONFLICT).body(mismatch);
        }
        Map<String, Object> row = toMap(verification.slide());
        row.put("labelVerification", pathologyDisplayService.labelVerificationOf(verification.slide()));
        return ResponseEntity.ok(row);
    }

    @PostMapping(value = "/rest/pathology/slide/{slideId}/deactivate", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> deactivateSlide(@PathVariable("slideId") Integer slideId,
            @RequestBody(required = false) DeactivationRequest body, HttpServletRequest request) {
        PathologySample owner = pathologySampleService.getCaseOfSlide(slideId);
        if (owner != null) {
            programSampleLabUnitScope.requireVisible(getSysUserId(request), owner);
        }
        return pathologySampleService.deactivateSlide(slideId, reasonFrom(body), getSysUserId(request))
                .<ResponseEntity<?>>map(slide -> ResponseEntity.ok(toMap(slide))).orElseGet(() -> ResponseEntity
                        .status(HttpStatus.NOT_FOUND).body(Map.of("error", "No pathology slide with id " + slideId)));
    }

    private String reasonFrom(DeactivationRequest body) {
        return body == null ? null : body.reason;
    }

    private Map<String, Object> toMap(PathologyBlock block) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", block.getId());
        row.put("designation", block.getDesignation());
        row.put("barcode", block.getBarcode());
        row.put("cassetteState", block.getCassetteState() == null ? null : block.getCassetteState().name());
        row.put("active", block.isActive());
        return row;
    }

    private Map<String, Object> toMap(PathologySlide slide) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", slide.getId());
        row.put("designation", slide.getDesignation());
        row.put("barcode", slide.getBarcode());
        row.put("blockId", slide.getBlockId());
        row.put("active", slide.isActive());
        return row;
    }

    /**
     * The block and the slide label as scanned, or typed where there is no scanner.
     */
    public static class LabelVerificationRequest {
        public String block;
        public String slide;
    }

    /**
     * Why the block or slide is being taken out of use; the bench may give none.
     */
    public static class DeactivationRequest {
        public String reason;
    }
}
