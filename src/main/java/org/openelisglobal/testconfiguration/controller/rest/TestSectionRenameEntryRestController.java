package org.openelisglobal.testconfiguration.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import javax.validation.Valid;
import org.hibernate.HibernateException;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testconfiguration.form.TestSectionRenameEntryForm;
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

@RestController
@RequestMapping("/rest")
@PreAuthorize("hasRole('ADMIN')")
public class TestSectionRenameEntryRestController extends BaseController {

    private static final String[] ALLOWED_FIELDS = new String[] { "testSectionId", "nameEnglish", "nameFrench" };

    @Autowired
    LocalizationService localizationService;
    @Autowired
    TestSectionService testSectionService;

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @GetMapping(value = "/TestSectionRenameEntry")
    public TestSectionRenameEntryForm showTestSectionRenameEntry(HttpServletRequest request) {
        TestSectionRenameEntryForm form = new TestSectionRenameEntryForm();

        form.setTestSectionList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.TEST_SECTION_ACTIVE));

        // return findForward(FWD_SUCCESS, form);
        return form;
    }

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "testSectionRenameDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/TestSectionRenameEntry";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "testSectionRenameDefinition";
        } else {
            return "PageNotFound";
        }
    }

    @PostMapping(value = "/TestSectionRenameEntry")
    public ResponseEntity<?> updateTestSectionRenameEntry(HttpServletRequest request,
            @RequestBody @Valid TestSectionRenameEntryForm form, BindingResult result) {
        if (result.hasErrors()) {
            saveErrors(result);
            form.setTestSectionList(
                    DisplayListService.getInstance().getList(DisplayListService.ListType.TEST_SECTION_ACTIVE));
            // return findForward(FWD_FAIL_INSERT, form);
            return validationRefusal(result);
        }

        String testSectionId = form.getTestSectionId();
        String nameEnglish = form.getNameEnglish();
        String nameFrench = form.getNameFrench();
        String userId = getSysUserId(request);

        TestSection testSection;
        try {
            testSection = testSectionService.getTestSectionById(testSectionId);
        } catch (ObjectNotFoundException e) {
            testSection = null;
        }
        if (testSection == null) {
            return refusal(HttpStatus.NOT_FOUND, "notFound", "No test section with this id.");
        }

        Localization name = testSection.getLocalization();
        name.setEnglish(nameEnglish.trim());
        name.setFrench(nameFrench.trim());
        name.setSysUserId(userId);

        try {
            localizationService.update(name);
        } catch (LIMSRuntimeException | HibernateException e) {
            return saveFailure(e);
        }

        // Refresh Test Section names
        DisplayListService.getInstance().getFreshList(DisplayListService.ListType.TEST_SECTION_ACTIVE);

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
