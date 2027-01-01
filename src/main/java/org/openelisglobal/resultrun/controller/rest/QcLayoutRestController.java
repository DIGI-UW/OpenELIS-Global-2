package org.openelisglobal.resultrun.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.resultrun.form.QcLayoutForm;
import org.openelisglobal.resultrun.service.QcLayoutService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OGC-1200 FR-I5: the named QC layouts kept on Workplan Configuration. Same
 * ROLE_ADMIN gate as the other Workplan Configuration sections; a layout is
 * deactivated, never deleted, because batches keep the layout they were laid
 * out by.
 */
@RestController
@RequestMapping(value = "/rest/qc-layouts", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasRole('ADMIN')")
public class QcLayoutRestController extends BaseRestController {

    private final QcLayoutService qcLayoutService;

    public QcLayoutRestController(QcLayoutService qcLayoutService) {
        this.qcLayoutService = qcLayoutService;
    }

    @GetMapping
    public List<QcLayoutForm> list() {
        return qcLayoutService.getAll();
    }

    @GetMapping("/tests")
    public List<IdValuePair> tests(@RequestParam String testSectionId) {
        return qcLayoutService.testsOf(testSectionId);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> create(@RequestBody QcLayoutForm form, HttpServletRequest request) {
        return save(withId(form, null), request);
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody QcLayoutForm form, HttpServletRequest request) {
        return save(withId(form, id), request);
    }

    @PutMapping("/{id}/active")
    public ResponseEntity<?> setActive(@PathVariable Long id, @RequestParam boolean active,
            HttpServletRequest request) {
        try {
            return ResponseEntity.ok(qcLayoutService.setActive(id, active, getSysUserId(request)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", messageOf(e)));
        }
    }

    private ResponseEntity<?> save(QcLayoutForm form, HttpServletRequest request) {
        try {
            return ResponseEntity.ok(qcLayoutService.save(form, getSysUserId(request)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", messageOf(e)));
        }
    }

    private static QcLayoutForm withId(QcLayoutForm form, Long id) {
        return new QcLayoutForm(id, form.name(), form.testSectionId(), form.testSectionName(), form.capacity(),
                form.active(), form.slots(), form.tests(), form.samplePlaces());
    }

    private static String messageOf(IllegalArgumentException e) {
        return e.getMessage() == null ? "Invalid QC layout" : e.getMessage();
    }
}
