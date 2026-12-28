package org.openelisglobal.testmethod.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.hibernate.StaleStateException;
import org.hibernate.exception.ConstraintViolationException;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.testmethod.service.TestMethodRangeService;
import org.openelisglobal.testmethod.service.TestMethodRangeService.RangeChange;
import org.openelisglobal.testmethod.service.TestMethodRangeService.RangeDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Reporting ranges per method on a test (#3481). */
@RestController
@RequestMapping("/rest/test/{testId:\\d+}/method-ranges")
@PreAuthorize("hasRole('ADMIN')")
public class TestMethodRangeRestController extends BaseRestController {

    @Autowired
    private TestMethodRangeService testMethodRangeService;

    public static class RangeRequest {
        public BigDecimal low;
        public BigDecimal high;
        public String units;
    }

    public static class ApplyAllRequest {
        public String sourceMethodId;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<RangeDto> getRanges(@PathVariable String testId) {
        return testMethodRangeService.getRangesForTest(testId);
    }

    @PutMapping(value = "/{methodId:\\d+}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public RangeDto saveRange(@PathVariable String testId, @PathVariable String methodId, @RequestBody RangeRequest req,
            HttpServletRequest request) {
        return testMethodRangeService.upsert(testId, methodId, req.low, req.high, req.units, getSysUserId(request));
    }

    @DeleteMapping("/{methodId:\\d+}")
    public ResponseEntity<Void> clearRange(@PathVariable String testId, @PathVariable String methodId,
            HttpServletRequest request) {
        testMethodRangeService.clear(testId, methodId, getSysUserId(request));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/apply-all", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public List<RangeChange> applyToAll(@PathVariable String testId, @RequestBody ApplyAllRequest req,
            HttpServletRequest request) {
        return testMethodRangeService.applyToAll(testId, req.sourceMethodId, getSysUserId(request));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> unknownTest() {
        return ResponseEntity.notFound().build();
    }

    /** Two administrators saved the first range of the same method at once. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, String>> savedByAnother(ConstraintViolationException e) {
        if (!"uq_test_method_range".equals(e.getConstraintName())) {
            throw e;
        }
        return rangeChanged();
    }

    /** Two administrators changed the same range at once. */
    @ExceptionHandler(StaleStateException.class)
    public ResponseEntity<Map<String, String>> changedByAnother() {
        return rangeChanged();
    }

    private static ResponseEntity<Map<String, String>> rangeChanged() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("reason", "RANGE_CHANGED"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRange(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", String.valueOf(e.getMessage())));
    }
}
