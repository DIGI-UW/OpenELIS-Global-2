package org.openelisglobal.microbiology.controller.rest;

import java.util.ArrayList;
import java.util.List;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.microbiology.form.MicroPatientOriginOptionForm;
import org.openelisglobal.microbiology.form.MicroPatientOriginOptionsForm;
import org.openelisglobal.microbiology.form.MicroReferenceOptionForm;
import org.openelisglobal.microbiology.service.MicroBreakpointService;
import org.openelisglobal.microbiology.service.MicroQcRangeService;
import org.openelisglobal.microbiology.service.MicrobiologyReferenceService;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstPanel;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.microbiology.valueholder.MicroPatientOrigin;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest/microbiology/reference")
@PreAuthorize(MicrobiologyRestControllerSupport.BENCH_ACCESS)
public class MicrobiologyReferenceRestController extends BaseRestController {
    private static final int ORGANISM_PAGE = 20;
    private static final int MAX_ORGANISMS = 50;

    private final MicrobiologyReferenceService referenceService;
    private final MicroBreakpointService breakpointService;
    private final MicroQcRangeService qcRangeService;

    public MicrobiologyReferenceRestController(MicrobiologyReferenceService referenceService,
            MicroBreakpointService breakpointService, MicroQcRangeService qcRangeService) {
        this.referenceService = referenceService;
        this.breakpointService = breakpointService;
        this.qcRangeService = qcRangeService;
    }

    @GetMapping("/ast-panels")
    public ResponseEntity<List<MicroReferenceOptionForm>> getAstPanels(
            @RequestParam(required = false) String organismGroup) {
        List<MicroReferenceOptionForm> forms = new ArrayList<>();
        for (MicroAstPanel panel : referenceService.getActiveAstPanels(organismGroup)) {
            forms.add(toPanelForm(panel));
        }
        return ResponseEntity.ok(forms);
    }

    @GetMapping("/qc-strains")
    public ResponseEntity<List<String>> getQcStrains() {
        return ResponseEntity.ok(qcRangeService.strains());
    }

    @GetMapping("/antibiotics")
    public ResponseEntity<List<MicroReferenceOptionForm>> getAntibiotics() {
        List<MicroReferenceOptionForm> forms = new ArrayList<>();
        for (MicroAntibiotic antibiotic : referenceService.getActiveAntibiotics()) {
            forms.add(toAntibioticForm(antibiotic));
        }
        return ResponseEntity.ok(forms);
    }

    /**
     * The organism list is too long to send whole: a picker asks for the matches to
     * what was typed, or for the organisms it already holds by id.
     */
    @GetMapping("/organisms")
    public ResponseEntity<List<MicroReferenceOptionForm>> getOrganisms(@RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> id,
            @RequestParam(defaultValue = "" + ORGANISM_PAGE) int limit) {
        if (id != null && !id.isEmpty()) {
            return ResponseEntity.ok(referenceService.getOrganisms(id.stream().limit(MAX_ORGANISMS).toList()).stream()
                    .map(organism -> toOrganismForm(organism, null)).toList());
        }
        return ResponseEntity.ok(referenceService.searchOrganisms(q, Math.max(1, Math.min(limit, MAX_ORGANISMS)))
                .stream().map(match -> toOrganismForm(match.organism(), match.formerName())).toList());
    }

    @GetMapping("/breakpoint-standards")
    public ResponseEntity<List<MicroReferenceOptionForm>> getBreakpointStandards() {
        List<MicroReferenceOptionForm> forms = new ArrayList<>();
        for (MicroBreakpointStandard standard : breakpointService.getActiveStandards()) {
            forms.add(toStandardForm(standard));
        }
        return ResponseEntity.ok(forms);
    }

    @GetMapping("/patient-origins")
    public ResponseEntity<MicroPatientOriginOptionsForm> getPatientOrigins(
            @RequestParam(required = false) String organizationId) {
        var origins = referenceService.getPatientOrigins(organizationId);
        MicroPatientOriginOptionsForm response = new MicroPatientOriginOptionsForm();
        response.defaultCode = origins.getDefaultCode();
        for (MicroPatientOrigin origin : origins.getOptions()) {
            MicroPatientOriginOptionForm option = new MicroPatientOriginOptionForm();
            option.id = origin.getId();
            option.code = origin.getCode();
            option.label = origin.getDisplayName();
            option.whonetCode = origin.getWhonetCode();
            response.options.add(option);
        }
        return ResponseEntity.ok(response);
    }

    private MicroReferenceOptionForm toStandardForm(MicroBreakpointStandard standard) {
        MicroReferenceOptionForm form = new MicroReferenceOptionForm();
        form.id = standard.getId();
        form.label = standard.getAuthority() + " " + standard.getVersion();
        form.code = standard.getAuthority();
        return form;
    }

    private MicroReferenceOptionForm toPanelForm(MicroAstPanel panel) {
        MicroReferenceOptionForm form = new MicroReferenceOptionForm();
        form.id = panel.getId();
        form.label = panel.getName();
        form.code = panel.getOrganismGroup();
        return form;
    }

    private MicroReferenceOptionForm toAntibioticForm(MicroAntibiotic antibiotic) {
        MicroReferenceOptionForm form = new MicroReferenceOptionForm();
        form.id = antibiotic.getId();
        form.label = antibiotic.getDisplayName();
        form.code = antibiotic.getWhonetCode();
        return form;
    }

    private MicroReferenceOptionForm toOrganismForm(MicroOrganism organism, String formerName) {
        MicroReferenceOptionForm form = new MicroReferenceOptionForm();
        form.id = organism.getId();
        form.label = organism.getDisplayName();
        form.code = organism.getWhonetCode();
        form.formerName = formerName;
        return form;
    }
}
