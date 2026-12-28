package org.openelisglobal.testconfiguration.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Locale;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.systemmodule.valueholder.SystemModule;
import org.openelisglobal.systemusermodule.valueholder.RoleModule;
import org.openelisglobal.testconfiguration.form.MethodCreateForm;
import org.openelisglobal.testconfiguration.service.MethodCreateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class MethodCreateController extends BaseController {
    private static final String[] ALLOWED_FIELDS = new String[] { "methodEnglishName", "methodFrenchName",
            "methodCode" };

    public static final String NAME_SEPARATOR = "$";

    @Autowired
    private MethodService methodService;
    @Autowired
    private RoleService roleService;
    @Autowired
    private MethodCreateService methodCreateService;

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @RequestMapping(value = "/MethodCreate", method = RequestMethod.GET)
    public ModelAndView showMethodCreate(HttpServletRequest request) {
        MethodCreateForm form = new MethodCreateForm();

        setupDisplayMethods(form);

        return findForward(FWD_SUCCESS, form);
    }

    private void setupDisplayMethods(MethodCreateForm form) {
        form.setExistingMethodList(DisplayListService.getInstance().getList(DisplayListService.ListType.METHODS));
        form.setExistingMethodList(DisplayListService.getInstance().getList(DisplayListService.ListType.METHODS));
        form.setInactiveMethodList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.METHODS_INACTIVE));

        form.setExistingEnglishNames(getExistingMethodNames(Locale.ENGLISH));

        form.setExistingFrenchNames(getExistingMethodNames(Locale.FRENCH));
    }

    private String getExistingMethodNames(Locale locale) {
        StringBuilder builder = new StringBuilder(NAME_SEPARATOR);
        List<Method> methods = methodService.getAll();

        for (Method method : methods) {
            builder.append(method.getLocalization().getLocalizedValue(locale));

            builder.append(NAME_SEPARATOR);
        }
        return builder.toString();
    }

    @RequestMapping(value = "/MethodCreate", method = RequestMethod.POST)
    public ModelAndView postMethodCreate(HttpServletRequest request,
            @ModelAttribute("form") @Valid MethodCreateForm form, BindingResult result) {
        if (!result.hasFieldErrors("methodCode") && isCodeTaken(form.getMethodCode())) {
            result.rejectValue("methodCode", "errors.DuplicateRecord", new Object[] { form.getMethodCode() }, null);
        }
        if (result.hasErrors()) {
            saveErrors(result);
            setupDisplayMethods(form);
            return findForward(FWD_FAIL_INSERT, form);
        }

        String identifyingName = form.getMethodEnglishName();
        String userId = getSysUserId(request);

        Localization localization = createLocalization(form.getMethodFrenchName(), identifyingName, userId);

        Method method = createMethod(identifyingName, form.getMethodCode(), userId);

        SystemModule workplanModule = createSystemModule("Workplan", identifyingName, userId);
        SystemModule resultModule = createSystemModule("LogbookResults", identifyingName, userId);
        SystemModule validationModule = createSystemModule("ResultValidation", identifyingName, userId);

        Role resultsEntryRole = roleService.getRoleByName(Constants.ROLE_RESULTS);
        Role validationRole = roleService.getRoleByName(Constants.ROLE_VALIDATION);

        RoleModule workplanResultModule = createRoleModule(userId, workplanModule, resultsEntryRole);
        RoleModule resultResultModule = createRoleModule(userId, resultModule, resultsEntryRole);
        RoleModule validationValidationModule = createRoleModule(userId, validationModule, validationRole);

        try {
            methodCreateService.insertMethod(localization, method, workplanModule, resultModule, validationModule,
                    workplanResultModule, resultResultModule, validationValidationModule);
        } catch (LIMSRuntimeException e) {
            LogEvent.logDebug(e);
        }

        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS);
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS_INACTIVE);

        return findForward(FWD_SUCCESS_INSERT, form);
    }

    private boolean isCodeTaken(String code) {
        return methodService.getAll().stream().anyMatch(method -> code.trim().equalsIgnoreCase(method.getCode()));
    }

    private Localization createLocalization(String french, String english, String currentUserId) {
        Localization localization = new Localization();
        localization.setEnglish(english);
        localization.setFrench(french);
        localization.setDescription("method name");
        localization.setSysUserId(currentUserId);
        return localization;
    }

    private RoleModule createRoleModule(String userId, SystemModule workplanModule, Role role) {
        RoleModule roleModule = new RoleModule();
        roleModule.setRole(role);
        roleModule.setSystemModule(workplanModule);
        roleModule.setSysUserId(userId);
        roleModule.setHasAdd("Y");
        roleModule.setHasDelete("Y");
        roleModule.setHasSelect("Y");
        roleModule.setHasUpdate("Y");
        return roleModule;
    }

    private Method createMethod(String identifyingName, String code, String userId) {
        Method method = new Method();
        method.setDescription(identifyingName);
        method.setMethodName(identifyingName);
        method.setIsActive("N");
        String identifyingNameKey = identifyingName.replaceAll(" ", "_");
        method.setNameKey("method." + identifyingNameKey);
        method.setCode(code);
        method.setSysUserId(userId);
        return method;
    }

    private SystemModule createSystemModule(String menuItem, String identifyingName, String userId) {
        SystemModule module = new SystemModule();
        module.setSystemModuleName(menuItem + ":" + identifyingName);
        module.setDescription(menuItem + "=>" + identifyingName);
        module.setSysUserId(userId);
        module.setHasAddFlag("Y");
        module.setHasDeleteFlag("Y");
        module.setHasSelectFlag("Y");
        module.setHasUpdateFlag("Y");
        return module;
    }

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "methodCreateDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/MethodCreate";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "methodCreateDefinition";
        } else {
            return "PageNotFound";
        }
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
