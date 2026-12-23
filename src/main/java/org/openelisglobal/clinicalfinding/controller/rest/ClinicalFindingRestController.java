package org.openelisglobal.clinicalfinding.controller.rest;

import org.openelisglobal.clinicalfinding.bean.ClinicalFindingPage;
import org.openelisglobal.clinicalfinding.service.ClinicalFindingService;
import org.openelisglobal.common.rest.BaseRestController;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OGC-1686: searches the clinical findings list for the order form. Any signed
 * in user may search it; it holds no patient data.
 */
@RestController
@RequestMapping("/rest/clinical-findings")
@PreAuthorize("isAuthenticated()")
public class ClinicalFindingRestController extends BaseRestController {

    private final ClinicalFindingService service;

    public ClinicalFindingRestController(ClinicalFindingService service) {
        this.service = service;
    }

    /**
     * The list entries matching the text, best first, one page at a time, named in
     * the user's language.
     */
    @GetMapping("/search")
    public ResponseEntity<ClinicalFindingPage> search(@RequestParam(defaultValue = "") String text,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(defaultValue = "false") boolean includeInactive,
            @RequestParam(defaultValue = "false") boolean seenOnly) {
        return ResponseEntity
                .ok(service.search(text, LocaleContextHolder.getLocale(), page, pageSize, includeInactive, seenOnly));
    }
}
