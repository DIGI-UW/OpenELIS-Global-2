package org.openelisglobal.microbiology.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.openelisglobal.microbiology.form.MicroInterpretationRuleForm;
import org.openelisglobal.microbiology.form.MicroInterpretationRuleHistoryForm;
import org.openelisglobal.microbiology.service.MicroInterpretationRuleService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/rest/microbiology/admin/interpretation-rules")
@PreAuthorize("hasRole('ADMIN')")
public class MicroInterpretationRuleRestController extends MicrobiologyRestControllerSupport {
    private final MicroInterpretationRuleService service;

    public MicroInterpretationRuleRestController(MicroInterpretationRuleService service) {
        this.service = service;
    }

    @GetMapping
    public List<MicroInterpretationRuleForm> get() {
        return service.getRules();
    }

    @GetMapping("/{id}/history")
    public List<MicroInterpretationRuleHistoryForm> history(@PathVariable String id) {
        return service.getHistory(id);
    }

    @PostMapping
    public MicroInterpretationRuleForm save(@RequestBody MicroInterpretationRuleForm form, HttpServletRequest request) {
        return service.toForm(service.save(form, authenticatedUserId(request)));
    }
}
