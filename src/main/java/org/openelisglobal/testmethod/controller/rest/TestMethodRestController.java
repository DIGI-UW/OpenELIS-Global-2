package org.openelisglobal.testmethod.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.testmethod.service.TestMethodLinkRefusedException;
import org.openelisglobal.testmethod.service.TestMethodService;
import org.openelisglobal.testmethod.service.TestMethodService.InlineCreateData;
import org.openelisglobal.testmethod.service.TestMethodService.TestMethodDto;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest/test/{testId}/methods")
@PreAuthorize("hasRole('ADMIN')")
public class TestMethodRestController extends BaseController {

    @Autowired
    private TestMethodService testMethodService;

    // ── Request bodies ────────────────────────────────────────────────────────

    public static class LinkMethodRequest {
        @NotBlank
        public String methodId;
        public boolean isDefault;
        @NotBlank
        public String effectiveDate;
    }

    public static class InlineCreateRequest {
        @NotBlank
        public String nameEnglish;
        @NotBlank
        public String nameFrench;
        @NotBlank
        @Pattern(regexp = MethodService.CODE_PATTERN, flags = Pattern.Flag.CASE_INSENSITIVE, message = "Code must be 2-16 letters, digits or hyphens")
        public String code;
        public boolean isDefault;
        @NotBlank
        public String effectiveDate;
    }

    public static class UpdateLinkRequest {
        public Boolean isDefault;
        public String effectiveDate;
    }

    // ── Endpoints ─────────────────────────────────────────────────────────────

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<TestMethodDto>> getLinkedMethods(@PathVariable String testId) {
        return ResponseEntity.ok(testMethodService.getLinkedMethodDtos(testId));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> linkMethod(@PathVariable String testId, @RequestBody @Valid LinkMethodRequest req,
            HttpServletRequest request) {
        java.sql.Date effectiveDate;
        try {
            effectiveDate = Date.valueOf(LocalDate.parse(req.effectiveDate));
        } catch (DateTimeParseException | IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body("effectiveDate must be yyyy-MM-dd");
        }
        // testId/methodId map to numeric(10) columns via LIMSStringNumberUserType,
        // so a non-numeric value throws NumberFormatException at flush (500).
        if (!testId.matches("\\d+") || !req.methodId.matches("\\d+")) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body("testId and methodId must be numeric");
        }
        if (testMethodService.testMethodLinkExists(testId, req.methodId)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("Method already linked to this test");
        }
        TestMethod tm = new TestMethod();
        tm.setTestId(testId);
        tm.setMethodId(req.methodId);
        tm.setIsDefaultMethod(req.isDefault);
        tm.setEffectiveDate(effectiveDate);
        tm.setSysUserId(getSysUserId(request));
        try {
            TestMethodDto linked = testMethodService.linkMethodDto(tm);
            refreshMethodLists();
            return ResponseEntity.status(HttpStatus.CREATED).body(linked);
        } catch (TestMethodLinkRefusedException e) {
            return refused(HttpStatus.BAD_REQUEST, e);
        } catch (RuntimeException e) {
            // The check-then-insert above can lose a race to a concurrent link;
            // the duplicate then surfaces either as the service's app-level
            // LIMSDuplicateRecordException or the uq_test_method_active (044)
            // Hibernate ConstraintViolationException. Surface as 409, not 500.
            if (hasCause(e, org.openelisglobal.common.exception.LIMSDuplicateRecordException.class)
                    || hasCause(e, org.hibernate.exception.ConstraintViolationException.class)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body("Method already linked to this test");
            }
            LogEvent.logError(e);
            throw e;
        }
    }

    /**
     * {@code method.name} is VARCHAR(20); a longer English name failed the insert
     * with a 500 (OGC-1234).
     */
    private static final int METHOD_NAME_MAX_LENGTH = 20;

    @PostMapping(value = "/inline-create", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> inlineCreateAndLink(@PathVariable String testId,
            @RequestBody @Valid InlineCreateRequest req, HttpServletRequest request) {
        if (req.nameEnglish != null && req.nameEnglish.trim().length() > METHOD_NAME_MAX_LENGTH) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body("nameEnglish must be at most " + METHOD_NAME_MAX_LENGTH + " characters");
        }
        InlineCreateData data = new InlineCreateData();
        data.nameEnglish = req.nameEnglish;
        data.nameFrench = req.nameFrench;
        data.code = req.code;
        data.isDefault = req.isDefault;
        try {
            data.effectiveDate = Date.valueOf(LocalDate.parse(req.effectiveDate));
        } catch (DateTimeParseException | IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body("effectiveDate must be yyyy-MM-dd");
        }
        data.sysUserId = getSysUserId(request);
        TestMethodDto dto;
        try {
            dto = testMethodService.createAndLinkMethod(testId, data);
        } catch (RuntimeException e) {
            // The service's app-level check (LIMSDuplicateRecordException) is the
            // method NAME check; a taken code reaches the database's unique index
            // (ConstraintViolationException). Each 409 names its field (OGC-1464);
            // anything else is a real server error, not masked as a conflict.
            if (hasCause(e, org.openelisglobal.common.exception.LIMSDuplicateRecordException.class)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(java.util.Map.of("field", "name", "message", "A method with this name already exists"));
            }
            if (hasCause(e, org.hibernate.exception.ConstraintViolationException.class)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(java.util.Map.of("field", "code", "message", "Method code already exists"));
            }
            LogEvent.logError(e);
            throw e;
        }
        refreshMethodLists();
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    /**
     * Linking can turn a method on, and removing a link can turn one off. Refresh
     * the cached method display lists AFTER the transaction commits: refreshing
     * inside the service @Transactional would poison the process-wide static cache
     * if the transaction later rolled back.
     */
    private static void refreshMethodLists() {
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS);
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS_INACTIVE);
    }

    private static ResponseEntity<?> refused(HttpStatus status, TestMethodLinkRefusedException e) {
        return ResponseEntity.status(status)
                .body(java.util.Map.of("reason", e.getReason().name(), "message", e.getMessage()));
    }

    /**
     * A removed link is gone for its test: making it the default from an old page
     * used to clear the real default (OGC-1465).
     */
    private static boolean isActiveLinkOf(TestMethod link, String testId) {
        return link != null && link.getTestId().equals(testId)
                && org.openelisglobal.common.action.IActionConstants.YES.equals(link.getIsActive());
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (type.isInstance(c)) {
                return true;
            }
        }
        return false;
    }

    @PatchMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> updateLink(@PathVariable String testId, @PathVariable String id,
            @RequestBody UpdateLinkRequest req, HttpServletRequest request) {
        TestMethod existing = testMethodService.findLinkById(id);
        if (!isActiveLinkOf(existing, testId)) {
            return ResponseEntity.notFound().build();
        }
        java.sql.Date effectiveDate = existing.getEffectiveDate();
        if (req.effectiveDate != null && !req.effectiveDate.isBlank()) {
            try {
                effectiveDate = Date.valueOf(LocalDate.parse(req.effectiveDate));
            } catch (DateTimeParseException | IllegalArgumentException e) {
                return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body("effectiveDate must be yyyy-MM-dd");
            }
        }
        // Carry the new values on a fresh, unmanaged instance — never mutate the
        // request-managed entity, or OSIV auto-flushes it and collides with the
        // bulk @Version update (StaleObjectStateException -> 500).
        TestMethod update = new TestMethod();
        update.setId(existing.getId());
        update.setTestId(existing.getTestId());
        update.setMethodId(existing.getMethodId());
        update.setIsActive(existing.getIsActive());
        update.setIsDefaultMethod(req.isDefault != null ? req.isDefault : existing.getIsDefaultMethod());
        update.setEffectiveDate(effectiveDate);
        update.setSysUserId(getSysUserId(request));
        return ResponseEntity.ok(testMethodService.updateLinkDto(update));
    }

    @DeleteMapping(value = "/{id}")
    public ResponseEntity<?> removeLink(@PathVariable String testId, @PathVariable String id,
            HttpServletRequest request) {
        TestMethod tm = testMethodService.findLinkById(id);
        if (!isActiveLinkOf(tm, testId)) {
            return ResponseEntity.notFound().build();
        }
        try {
            testMethodService.removeLink(id, getSysUserId(request));
        } catch (TestMethodLinkRefusedException e) {
            return refused(HttpStatus.CONFLICT, e);
        }
        refreshMethodLists();
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/copyFrom/{sourceTestId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> copyFromTest(@PathVariable String testId, @PathVariable String sourceTestId,
            HttpServletRequest request) {
        testMethodService.copyMethodsFromTest(sourceTestId, testId, getSysUserId(request));
        return ResponseEntity.ok(testMethodService.getLinkedMethodDtos(testId));
    }

    // ─────────────────────────────────────────────────────────────────────────

    @Override
    protected String findLocalForward(String forward) {
        return "PageNotFound";
    }

    @Override
    protected String getPageTitleKey() {
        return null;
    }

    @Override
    protected String getPageSubtitleKey() {
        return null;
    }
}
