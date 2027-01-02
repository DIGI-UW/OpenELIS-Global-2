package org.openelisglobal.microbiology.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.openelisglobal.microbiology.form.MicroAntibioticAdminForm;
import org.openelisglobal.microbiology.form.MicroAstPanelAdminForm;
import org.openelisglobal.microbiology.form.MicroCulturePurposeAdminForm;
import org.openelisglobal.microbiology.form.MicroOrganismAdminForm;
import org.openelisglobal.microbiology.form.MicroPanelCoverageForm;
import org.openelisglobal.microbiology.form.MicroPatientOriginAdminForm;
import org.openelisglobal.microbiology.form.MicroReferenceAdminPageForm;
import org.openelisglobal.microbiology.form.MicroReferenceAdminQueryForm;
import org.openelisglobal.microbiology.form.MicroReferenceOptionForm;
import org.openelisglobal.microbiology.service.MicrobiologyReferenceAdminService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest/microbiology/admin/reference")
@PreAuthorize("hasRole('ADMIN')")
public class MicrobiologyReferenceAdminRestController extends MicrobiologyRestControllerSupport {

    private final MicrobiologyReferenceAdminService service;

    public MicrobiologyReferenceAdminRestController(MicrobiologyReferenceAdminService service) {
        this.service = service;
    }

    @GetMapping("/organisms")
    public ResponseEntity<MicroReferenceAdminPageForm<MicroOrganismAdminForm>> getOrganisms(
            @ModelAttribute MicroReferenceAdminQueryForm query) {
        return ResponseEntity.ok(service.getOrganisms(query));
    }

    @GetMapping("/organisms/{id}")
    public ResponseEntity<MicroOrganismAdminForm> getOrganism(@PathVariable String id) {
        return ResponseEntity.ok(service.getOrganism(id));
    }

    @PostMapping("/organisms")
    public ResponseEntity<MicroOrganismAdminForm> createOrganism(HttpServletRequest request,
            @RequestBody MicroOrganismAdminForm organism) {
        return ResponseEntity.ok(service.saveOrganism(null, organism, authenticatedUserId(request)));
    }

    @PutMapping("/organisms/{id}")
    public ResponseEntity<MicroOrganismAdminForm> updateOrganism(@PathVariable String id, HttpServletRequest request,
            @RequestBody MicroOrganismAdminForm organism) {
        return ResponseEntity.ok(service.saveOrganism(id, organism, authenticatedUserId(request)));
    }

    @PatchMapping("/organisms/{id}/active")
    public ResponseEntity<MicroOrganismAdminForm> setOrganismActive(@PathVariable String id,
            @RequestParam boolean active, HttpServletRequest request) {
        return ResponseEntity.ok(service.setOrganismActive(id, active, authenticatedUserId(request)));
    }

    @GetMapping("/antibiotics")
    public ResponseEntity<MicroReferenceAdminPageForm<MicroAntibioticAdminForm>> getAntibiotics(
            @ModelAttribute MicroReferenceAdminQueryForm query) {
        return ResponseEntity.ok(service.getAntibiotics(query));
    }

    @GetMapping("/antibiotics/{id}")
    public ResponseEntity<MicroAntibioticAdminForm> getAntibiotic(@PathVariable String id) {
        return ResponseEntity.ok(service.getAntibiotic(id));
    }

    @PostMapping("/antibiotics")
    public ResponseEntity<MicroAntibioticAdminForm> createAntibiotic(HttpServletRequest request,
            @RequestBody MicroAntibioticAdminForm antibiotic) {
        return ResponseEntity.ok(service.saveAntibiotic(null, antibiotic, authenticatedUserId(request)));
    }

    @PutMapping("/antibiotics/{id}")
    public ResponseEntity<MicroAntibioticAdminForm> updateAntibiotic(@PathVariable String id,
            HttpServletRequest request, @RequestBody MicroAntibioticAdminForm antibiotic) {
        return ResponseEntity.ok(service.saveAntibiotic(id, antibiotic, authenticatedUserId(request)));
    }

    @PatchMapping("/antibiotics/{id}/active")
    public ResponseEntity<MicroAntibioticAdminForm> setAntibioticActive(@PathVariable String id,
            @RequestParam boolean active, HttpServletRequest request) {
        return ResponseEntity.ok(service.setAntibioticActive(id, active, authenticatedUserId(request)));
    }

    @GetMapping("/ast-panels")
    public ResponseEntity<MicroReferenceAdminPageForm<MicroAstPanelAdminForm>> getAstPanels(
            @ModelAttribute MicroReferenceAdminQueryForm query) {
        return ResponseEntity.ok(service.getAstPanels(query));
    }

    @GetMapping("/ast-panels/organism-coverage")
    public ResponseEntity<List<MicroPanelCoverageForm>> getPanelOrganismCoverage(
            @RequestParam(name = "antibioticId", required = false) List<String> antibioticIds,
            @RequestParam(defaultValue = "GENERAL") String protocol) {
        return ResponseEntity
                .ok(service.getPanelOrganismCoverage(antibioticIds == null ? List.of() : antibioticIds, protocol));
    }

    @GetMapping("/ast-panels/{id}")
    public ResponseEntity<MicroAstPanelAdminForm> getAstPanel(@PathVariable String id) {
        return ResponseEntity.ok(service.getAstPanel(id));
    }

    @PostMapping("/ast-panels")
    public ResponseEntity<MicroAstPanelAdminForm> createAstPanel(HttpServletRequest request,
            @RequestBody MicroAstPanelAdminForm panel) {
        return ResponseEntity.ok(service.createPanel(panel, authenticatedUserId(request)));
    }

    @PostMapping("/ast-panels/{id}/versions")
    public ResponseEntity<MicroAstPanelAdminForm> publishAstPanelVersion(@PathVariable String id,
            HttpServletRequest request, @RequestBody MicroAstPanelAdminForm panel) {
        return ResponseEntity.ok(service.publishPanelVersion(id, panel, authenticatedUserId(request)));
    }

    @GetMapping("/patient-origins")
    public ResponseEntity<MicroReferenceAdminPageForm<MicroPatientOriginAdminForm>> getPatientOrigins(
            @ModelAttribute MicroReferenceAdminQueryForm query) {
        return ResponseEntity.ok(service.getPatientOrigins(query));
    }

    @GetMapping("/culture-purposes")
    public ResponseEntity<MicroReferenceAdminPageForm<MicroCulturePurposeAdminForm>> getCulturePurposes(
            @ModelAttribute MicroReferenceAdminQueryForm query) {
        return ResponseEntity.ok(service.getCulturePurposes(query));
    }

    @GetMapping("/culture-purposes/{id}")
    public ResponseEntity<MicroCulturePurposeAdminForm> getCulturePurpose(@PathVariable String id) {
        return ResponseEntity.ok(service.getCulturePurpose(id));
    }

    @PostMapping("/culture-purposes")
    public ResponseEntity<MicroCulturePurposeAdminForm> createCulturePurpose(HttpServletRequest request,
            @RequestBody MicroCulturePurposeAdminForm purpose) {
        return ResponseEntity.ok(service.saveCulturePurpose(null, purpose, authenticatedUserId(request)));
    }

    @PutMapping("/culture-purposes/{id}")
    public ResponseEntity<MicroCulturePurposeAdminForm> updateCulturePurpose(@PathVariable String id,
            HttpServletRequest request, @RequestBody MicroCulturePurposeAdminForm purpose) {
        return ResponseEntity.ok(service.saveCulturePurpose(id, purpose, authenticatedUserId(request)));
    }

    @PatchMapping("/culture-purposes/{id}/active")
    public ResponseEntity<MicroCulturePurposeAdminForm> setCulturePurposeActive(@PathVariable String id,
            @RequestParam boolean active, HttpServletRequest request) {
        return ResponseEntity.ok(service.setCulturePurposeActive(id, active, authenticatedUserId(request)));
    }

    @GetMapping("/options/{resource}")
    public ResponseEntity<List<MicroReferenceOptionForm>> getOptions(@PathVariable String resource) {
        return ResponseEntity.ok(service.getOptions(resource));
    }
}
