package org.openelisglobal.testconfiguration.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import javax.validation.Valid;
import org.hibernate.HibernateException;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testconfiguration.form.TestRenameEntryForm;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@RestController
@RequestMapping("/rest")
@PreAuthorize("hasRole('ADMIN')")
public class TestRenameEntryRestController extends BaseController {

    private static final String[] ALLOWED_FIELDS = new String[] { "testId", "nameEnglish", "nameFrench",
            "reportNameEnglish", "reportNameFrench" };

    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private TestService testService;

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @GetMapping(value = "/TestRenameEntry")
    public TestRenameEntryForm showTestRenameEntry(HttpServletRequest request) {
        LogEvent.logInfo(this.getClass().getSimpleName(), "method unkown",
                "Hibernate Version: " + org.hibernate.Version.getVersionString());
        // String forward = FWD_SUCCESS;
        TestRenameEntryForm form = new TestRenameEntryForm();

        form.setTestList(DisplayListService.getInstance().getList(DisplayListService.ListType.ALL_TESTS));

        // return findForward(forward, form);
        return form;
    }

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "testRenameDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/TestRenameEntry";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "testRenameDefinition";
        } else {
            return "PageNotFound";
        }
    }

    @PostMapping(value = "/TestRenameEntry")
    public ResponseEntity<?> updateTestRenameEntry(HttpServletRequest request,
            @RequestBody @Valid TestRenameEntryForm form, BindingResult result, RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            // saveErrors(result);
            // return findForward(FWD_FAIL_INSERT, form);
            return validationRefusal(result);
        }

        form.setCancelAction("CancelDictionary");

        String testId = form.getTestId();
        String nameEnglish = form.getNameEnglish();
        String nameFrench = form.getNameFrench();
        String reportNameEnglish = form.getReportNameEnglish();
        String reportNameFrench = form.getReportNameFrench();
        String userId = getSysUserId(request);

        Test test;
        try {
            test = testService.get(testId);
        } catch (ObjectNotFoundException e) {
            test = null;
        }
        if (test == null) {
            return refusal(HttpStatus.NOT_FOUND, "notFound", "No test with this id.");
        }

        Localization name = test.getLocalizedTestName();
        Localization reportingName = test.getLocalizedReportingName();
        name.setEnglish(nameEnglish.trim());
        name.setFrench(nameFrench.trim());
        name.setSysUserId(userId);
        reportingName.setEnglish(reportNameEnglish.trim());
        reportingName.setFrench(reportNameFrench.trim());
        reportingName.setSysUserId(userId);

        try {
            localizationService.updateTestNames(name, reportingName);
        } catch (LIMSRuntimeException | HibernateException e) {
            return saveFailure(e);
        }

        // Refresh test names
        DisplayListService.getInstance().getFreshList(DisplayListService.ListType.ALL_TESTS);
        DisplayListService.getInstance().getFreshList(DisplayListService.ListType.ORDERABLE_TESTS);

        // return findForward(FWD_SUCCESS_INSERT, form);
        return ResponseEntity.ok(form);
    }

    private static ResponseEntity<Map<String, Object>> refusal(HttpStatus status, String error, String message) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", error);
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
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
