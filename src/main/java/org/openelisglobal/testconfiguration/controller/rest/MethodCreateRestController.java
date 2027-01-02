package org.openelisglobal.testconfiguration.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.hibernate.ObjectNotFoundException;
import org.hibernate.exception.ConstraintViolationException;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.service.MethodCatalogService;
import org.openelisglobal.method.service.MethodCatalogService.MethodCatalogItem;
import org.openelisglobal.method.service.MethodInUseException;
import org.openelisglobal.method.service.MethodReadOnlyException;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.systemmodule.valueholder.SystemModule;
import org.openelisglobal.systemusermodule.valueholder.RoleModule;
import org.openelisglobal.testconfiguration.form.MethodCreateForm;
import org.openelisglobal.testconfiguration.service.MethodCreateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest")
@PreAuthorize("hasRole('ADMIN')")
public class MethodCreateRestController extends BaseController {
    private static final String[] ALLOWED_FIELDS = new String[] { "methodEnglishName", "methodFrenchName",
            "methodCode" };

    public static final String NAME_SEPARATOR = "$";

    @Autowired
    private MethodService methodService;
    @Autowired
    private RoleService roleService;
    @Autowired
    private MethodCreateService methodCreateService;
    @Autowired
    private MethodCatalogService methodCatalogService;

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @GetMapping(value = "/MethodCreate", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> showMethodCreate(HttpServletRequest request) {
        MethodCreateForm form = new MethodCreateForm();

        setupDisplayMethods(form);

        return ResponseEntity.ok(form);
    }

    private void setupDisplayMethods(MethodCreateForm form) {
        form.setExistingMethodList(DisplayListService.getInstance().getList(DisplayListService.ListType.METHODS));
        form.setExistingMethodList(DisplayListService.getInstance().getList(DisplayListService.ListType.METHODS));
        form.setInactiveMethodList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.METHODS_INACTIVE));

        form.setMethods(methodRows());

        form.setExistingEnglishNames(getExistingMethodNames(Locale.ENGLISH));

        form.setExistingFrenchNames(getExistingMethodNames(Locale.FRENCH));
    }

    /**
     * Every method with both of its names, so Manage Methods can list them and
     * prefill a rename.
     */
    private List<Map<String, String>> methodRows() {
        List<Map<String, String>> rows = new ArrayList<>();
        for (Method method : methodService.getAll()) {
            Map<String, String> row = new HashMap<>();
            row.put("id", method.getId());
            row.put("nameEnglish", method.getLocalization().getLocalizedValue(Locale.ENGLISH));
            row.put("nameFrench", method.getLocalization().getLocalizedValue(Locale.FRENCH));
            row.put("code", method.getCode());
            row.put("active", String.valueOf("Y".equals(method.getIsActive())));
            rows.add(row);
        }
        return rows;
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

    @PostMapping(value = "/MethodCreate", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> postMethodCreate(HttpServletRequest request, @RequestBody @Valid MethodCreateForm form,
            BindingResult result) {
        if (result.hasErrors()) {
            saveErrors(result);
            setupDisplayMethods(form);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(form);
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
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("field", "code", "message", e.getMessage()));
        } catch (LIMSRuntimeException e) {
            return isCodeTaken(e) ? codeTaken() : saveFailure(e);
        } catch (RuntimeException e) {
            if (isCodeTaken(e)) {
                return codeTaken();
            }
            throw e;
        }

        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS);
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS_INACTIVE);

        return ResponseEntity.ok(form);
    }

    // ── Method catalog (#3481) ────────────────────────────────────────────────

    public static class CatalogMethodRequest {
        public String nameEnglish;
        public String nameFrench;
        public String code;
        public Boolean active;
    }

    @GetMapping(value = "/method-catalog", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<MethodCatalogItem> getMethodCatalog(@RequestParam(required = false) String source,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(required = false) String analyzerId) {
        return methodCatalogService.getCatalog(source, q, activeOnly, analyzerId);
    }

    @PostMapping(value = "/method-catalog", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> createCatalogMethod(@RequestBody CatalogMethodRequest req, HttpServletRequest request) {
        return changeCatalog(() -> {
            Method method = methodCatalogService.createUserMethod(req.nameEnglish, req.nameFrench, req.code,
                    !Boolean.FALSE.equals(req.active), getSysUserId(request));
            return ResponseEntity.status(HttpStatus.CREATED).body(methodCatalogService.getItem(method.getId()));
        });
    }

    /** Changes the names or the status. A code in the body is ignored. */
    @PatchMapping(value = "/method-catalog/{id:\\d+}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> updateCatalogMethod(@PathVariable String id, @RequestBody CatalogMethodRequest req,
            HttpServletRequest request) {
        return changeCatalog(() -> {
            methodCatalogService.updateUserMethod(id, req.nameEnglish, req.nameFrench, req.active,
                    getSysUserId(request));
            return ResponseEntity.ok(methodCatalogService.getItem(id));
        });
    }

    @DeleteMapping("/method-catalog/{id:\\d+}")
    public ResponseEntity<?> deleteCatalogMethod(@PathVariable String id, HttpServletRequest request) {
        return changeCatalog(() -> {
            methodService.deleteUserMethod(id, getSysUserId(request));
            return ResponseEntity.noContent().build();
        });
    }

    /** The SQL state of a refused foreign key. */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private static ConstraintViolationException violationIn(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return violation;
            }
        }
        return null;
    }

    private static boolean isCodeTaken(Throwable e) {
        ConstraintViolationException violation = violationIn(e);
        return violation != null && "uq_method_code".equals(violation.getConstraintName());
    }

    private static ResponseEntity<?> codeTaken() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("field", "code", "message", "Method code already exists"));
    }

    /** Runs one catalog change and turns each refusal into its status code. */
    private ResponseEntity<?> changeCatalog(Supplier<ResponseEntity<?>> change) {
        ResponseEntity<?> response;
        try {
            response = change.get();
        } catch (ObjectNotFoundException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (MethodReadOnlyException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("reason", "METHOD_READ_ONLY"));
        } catch (MethodInUseException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("reason", "METHOD_IN_USE", "usageCount", e.getUsageCount()));
        } catch (LIMSDuplicateRecordException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("field", "name", "message", "A method with this name already exists"));
        } catch (RuntimeException e) {
            if (isCodeTaken(e)) {
                return codeTaken();
            }
            // A row countUsage does not count, or one added since, refers to the method.
            ConstraintViolationException violation = violationIn(e);
            if (violation != null && FOREIGN_KEY_VIOLATION.equals(violation.getSQLState())) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("reason", "METHOD_IN_USE"));
            }
            throw e;
        }
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS);
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS_INACTIVE);
        return response;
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
