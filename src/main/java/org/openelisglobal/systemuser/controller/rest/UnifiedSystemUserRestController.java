package org.openelisglobal.systemuser.controller.rest;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.ObjectNotFoundException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.PasswordValidationFactory;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.common.validator.BaseErrors;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.service.LoginUserService;
import org.openelisglobal.login.valueholder.LoginUser;
import org.openelisglobal.role.action.bean.DisplayRole;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.systemuser.form.UnifiedSystemUserForm;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.systemuser.validator.UnifiedSystemUserFormValidator;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.systemuser.valueholder.UnifiedSystemUser;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.userrole.service.UserRoleService;
import org.openelisglobal.userrole.valueholder.LabUnitRoleMap;
import org.openelisglobal.userrole.valueholder.UserLabUnitRoles;
import org.openelisglobal.validation.constraintvalidator.NameValidator;
import org.openelisglobal.validation.constraintvalidator.NameValidator.NameType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Errors;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rest")
public class UnifiedSystemUserRestController extends BaseController {

    private static final String YES = "Y";
    private static final String NO = "N";
    public static final String ALL_LAB_UNITS = "AllLabUnits";
    static final String ERROR_GLOBAL_ADMIN_GRANT = "errors.user.globalAdmin.grant";
    static final String ERROR_GLOBAL_ADMIN_EDIT = "errors.user.globalAdmin.edit";
    static final String ERROR_ACCOUNT_IDENTITY = "errors.user.identityMismatch";
    public static final String ERROR_ALL_LAB_UNITS_EXCLUSIVE = "labUnitRoles.allLabUnitsExclusive";
    private static final String RESERVED_ADMIN_NAME = "admin";
    private static final int NAME_MAX_LENGTH = UnifiedSystemUserForm.NAME_MAX_LENGTH;
    // private static final String GLOBAL_ADMIN_ID = "globalAdminId";
    // private static final String ID = "id";
    public static final char DEFAULT_OBFUSCATED_CHARACTER = '@';

    private static final String[] ALLOWED_FIELDS = new String[] { "systemUserId", "loginUserId", "userLoginName",
            "userPassword", "confirmPassword", "userFirstName", "userLastName", "expirationDate", "timeout",
            "accountLocked", "accountDisabled", "accountActive", "selectedRoles*", "selectedLabUnitRoles",
            "testSectionId", "systemUsers", "systemUserIdToCopy", "allowCopyUserRoles" };

    @Autowired
    private UnifiedSystemUserFormValidator formValidator;

    @Autowired
    private LoginUserService loginService;
    @Autowired
    private RoleService roleService;
    @Autowired
    private UserRoleService userRoleService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private UserModuleService userModuleService;
    @Autowired
    private UserService userService;
    @Autowired
    private org.openelisglobal.systemuser.service.UnifiedSystemUserService accountAdministration;
    @Autowired
    private TestSectionService testSectionService;
    // private static final String RESERVED_ADMIN_NAME = "admin";

    private static String GLOBAL_ADMIN_ID;
    private static String ID;
    // public static final char DEFAULT_OBFUSCATED_CHARACTER = '@';
    // public static final String ALL_LAB_UNITS = "AllLabUnits";

    @PostConstruct
    private void initialize() {
        Role globalAdmin = roleService.getRoleByName(Constants.ROLE_GLOBAL_ADMIN);
        if (globalAdmin == null) {
            // Some DB seeds use "Admin" instead of "Global Administrator".
            LogEvent.logWarn(this.getClass().getSimpleName(), "initialize",
                    "Role '" + Constants.ROLE_GLOBAL_ADMIN + "' not found; falling back to 'Admin'");
            globalAdmin = roleService.getRoleByName("Admin");
        }

        if (globalAdmin == null) {
            LogEvent.logError(this.getClass().getSimpleName(), "initialize",
                    "No suitable global admin role found (expected '" + Constants.ROLE_GLOBAL_ADMIN + "' or 'Admin')");
            GLOBAL_ADMIN_ID = null;
            return;
        }

        GLOBAL_ADMIN_ID = globalAdmin.getId();
    }

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping(value = "/users/{roleName}")
    @ResponseBody
    public List<IdValuePair> getUsersWithRole(@PathVariable String roleName) {
        List<SystemUser> users = systemUserService.getAll();
        return users.stream().filter(e -> userRoleService.userInRole(e.getId(), roleName))
                .map(e -> new IdValuePair(e.getId(), e.getDisplayName())).collect(Collectors.toList());
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping(value = "/users")
    @ResponseBody
    public List<IdValuePair> getUsersWithRole() {
        List<SystemUser> users = systemUserService.getAll();
        List<IdValuePair> idValues = users.stream().map(e -> new IdValuePair(e.getId(), e.getDisplayName()))
                .collect(Collectors.toList());
        return idValues;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'ADMIN')")
    @GetMapping(value = "/UnifiedSystemUser")
    public ResponseEntity<UnifiedSystemUserForm> showUnifiedSystemUser(HttpServletRequest request,
            @RequestParam(name = "ID", defaultValue = "") String id)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
        UnifiedSystemUserForm form = new UnifiedSystemUserForm();
        form.setFormAction("UnifiedSystemUser");
        form.setCancelAction("UnifiedSystemUserMenu");

        boolean doFiltering = true;
        request.setAttribute(ALLOW_EDITS_KEY, "true");
        request.setAttribute(PREVIOUS_DISABLED, "true");
        request.setAttribute(NEXT_DISABLED, "true");
        request.setAttribute(DISPLAY_PREV_NEXT, false);

        boolean isNew = GenericValidator.isBlankOrNull(id) || "0".equals(id);

        setDefaultProperties(form);
        if (!isNew) {
            try {
                setPropertiesForExistingUser(form, id, doFiltering);
            } catch (ObjectNotFoundException | IllegalArgumentException | StringIndexOutOfBoundsException e) {
                // A user id that names no user (a stale or edited link) used to answer
                // 500 and leave the page an empty form.
                return ResponseEntity.notFound().build();
            }
        }
        setupRoles(form, request, doFiltering);

        // load testSections for drop down
        List<IdValuePair> testSections = DisplayListService.getInstance().getList(ListType.TEST_SECTION_ACTIVE);
        form.setTestSections(testSections);
        form.setSystemUsers(getDisplaySystemUsersJsonArray());
        addFlashMsgsToRequest(request);
        // return findForward(FWD_SUCCESS, form);
        return ResponseEntity.ok(form);
    }

    private void setupRoles(UnifiedSystemUserForm form, HttpServletRequest request, boolean doFiltering) {
        List<Role> roles = getAllRoles();
        doFiltering &= !userModuleService.isUserAdmin(request);

        if (doFiltering) {
            roles = doRoleFiltering(roles, getSysUserId(request));
        }

        List<DisplayRole> displayRoles = convertToDisplayRoles(roles);
        displayRoles = sortAndGroupRoles(displayRoles);
        String globalParentRoleId = roleService.getRoleByName(Constants.GLOBAL_ROLES_GROUP).getId();
        String labUnitRoleId = roleService.getRoleByName(Constants.LAB_ROLES_GROUP).getId();

        List<DisplayRole> globalRoles = displayRoles.stream().filter(role -> role.getParentRole() != null)
                .filter(role -> role.getParentRole().equals(globalParentRoleId)).collect(Collectors.toList());
        List<DisplayRole> labUnitRoles = displayRoles.stream().filter(role -> role.getParentRole() != null)
                .filter(role -> role.getParentRole().equals(labUnitRoleId)).collect(Collectors.toList());
        form.setGlobalRoles(globalRoles);
        form.setLabUnitRoles(labUnitRoles);
    }

    private List<DisplayRole> convertToDisplayRoles(List<Role> roles) {
        int elementCount = 0;

        List<DisplayRole> displayRoles = new ArrayList<>();

        for (Role role : roles) {
            elementCount++;
            displayRoles.add(convertToDisplayRole(role, elementCount));
        }

        return displayRoles;
    }

    private DisplayRole convertToDisplayRole(Role role, int count) {
        DisplayRole displayRole = new DisplayRole();

        displayRole.setRoleName(role.getLocalizedName());
        displayRole.setElementID(String.valueOf(count));
        displayRole.setRoleId(role.getId());
        displayRole.setGroupingRole(role.getGroupingRole());
        displayRole.setParentRole(role.getGroupingParent());

        return displayRole;
    }

    private List<DisplayRole> sortAndGroupRoles(List<DisplayRole> roles) {
        /*
         * The sorting we want to end up with is first alphabetical and then by groups
         * What makes things a little more difficult is that we may have roles which
         * have parents which don't exist, we shouldn't but we might. So... First sweep
         * is to find all the orphaned roles and set their parents to null Then move all
         * the first generation groups to a new list. Then scan for all for all groups
         * and move their members, repeat until the first list is empty, which is why we
         * didn't want orphans. Lastly we will add the role ID as a child to all of it's
         * parents
         */

        Collections.sort(roles, new Comparator() {
            @Override
            public int compare(Object obj1, Object obj2) {
                DisplayRole role1 = (DisplayRole) obj1;
                DisplayRole role2 = (DisplayRole) obj2;
                return role1.getRoleName().toUpperCase().compareTo(role2.getRoleName().toUpperCase());
            }
        });

        /*
         * The reason we're not making a map is that we want to preserve the order
         * during this whole process
         */
        List<String> groupIds = new ArrayList<>();

        for (DisplayRole role : roles) {
            if (role.isGroupingRole()) {
                groupIds.add(role.getRoleId());
            }
        }

        for (DisplayRole role : roles) {
            if (!GenericValidator.isBlankOrNull(role.getParentRole()) && !groupIds.contains(role.getParentRole())) {
                role.setParentRole(null);
            }
        }

        List<DisplayRole> mergeList = new ArrayList<>();
        List<DisplayRole> currentWorkingList = new ArrayList<>();
        List<DisplayRole> unplacedList = new ArrayList<>();

        for (DisplayRole role : roles) {
            if (GenericValidator.isBlankOrNull(role.getParentRole())) {
                role.setNestingLevel(0);
                currentWorkingList.add(role);
            } else {
                unplacedList.add(role);
            }
        }

        int indentCount = 0;
        while (unplacedList.size() > 0) {
            indentCount++;
            for (DisplayRole placedRole : currentWorkingList) {
                mergeList.add(placedRole);

                if (placedRole.isGroupingRole()) {
                    List<DisplayRole> removeList = new ArrayList<>();
                    for (DisplayRole unplacedRole : unplacedList) {
                        if (unplacedRole.getParentRole().equals(placedRole.getRoleId())) {
                            unplacedRole.setNestingLevel(indentCount);
                            mergeList.add(unplacedRole);
                            removeList.add(unplacedRole);
                            placedRole.addChildID(unplacedRole.getRoleId());
                        }
                    }
                    unplacedList.removeAll(removeList);
                }
            }

            currentWorkingList = mergeList;
            mergeList = new ArrayList<>();
        }

        /*
         * For finding all parents we are going to iterate backwards since all parents
         * are in front of children role
         */
        for (int i = currentWorkingList.size() - 1; i > 0; i--) {
            DisplayRole role = currentWorkingList.get(i);

            if (!GenericValidator.isBlankOrNull(role.getParentRole())) {
                String roleID = role.getRoleId();
                String currentParentID = role.getParentRole();

                for (int parent = i - 1; parent >= 0; parent--) {
                    if (currentWorkingList.get(parent).getRoleId().equals(currentParentID)) {
                        DisplayRole parentRole = currentWorkingList.get(parent);

                        parentRole.addChildID(roleID);

                        if (GenericValidator.isBlankOrNull(parentRole.getParentRole())) {
                            break;
                        } else {
                            currentParentID = parentRole.getParentRole();
                        }
                    }
                }
            }
        }

        return currentWorkingList;
    }

    /**
     * The GET form hides the Global Administrator role from an administrator who
     * does not hold it, but the save used to store whatever role list arrived and
     * to rewrite any account, so a User Account Administrator could make anyone a
     * Global Administrator or lock, rename or reset one. The caller's own roles
     * decide what a save may grant and which accounts it may touch; the reserved
     * admin login is protected whatever roles it carries.
     */
    private Errors privilegeRefusal(UnifiedSystemUserForm form, String callerId) {
        Errors refusal = new BaseErrors();
        if (!loginMatchesSystemUser(form)) {
            refusal.reject(ERROR_ACCOUNT_IDENTITY);
            return refusal;
        }
        if (GLOBAL_ADMIN_ID == null) {
            refusal.reject("errors.UpdateException");
            return refusal;
        }
        if (userRoleService.getRoleIdsForUser(callerId).contains(GLOBAL_ADMIN_ID)) {
            return refusal;
        }
        if (grantsGlobalAdministrator(form)) {
            refusal.reject(ERROR_GLOBAL_ADMIN_GRANT);
        }
        if (targetsProtectedAccount(form, callerId)) {
            refusal.reject(ERROR_GLOBAL_ADMIN_EDIT);
        }
        return refusal;
    }

    private boolean grantsGlobalAdministrator(UnifiedSystemUserForm form) {
        if (form.getSelectedRoles() != null
                && form.getSelectedRoles().stream().anyMatch(this::isGlobalAdministratorRole)) {
            return true;
        }
        Map<String, Set<String>> labUnitRoles = form.getSelectedTestSectionLabUnits();
        if (labUnitRoles != null && labUnitRoles.values().stream()
                .anyMatch(roles -> roles != null && roles.stream().anyMatch(this::isGlobalAdministratorRole))) {
            return true;
        }
        String copiedFrom = form.getSystemUserIdToCopy() == null ? "" : form.getSystemUserIdToCopy().trim();
        return YES.equals(form.getAllowCopyUserRoles()) && !copiedFrom.isEmpty()
                && userRoleService.getRoleIdsForUser(copiedFrom).contains(GLOBAL_ADMIN_ID);
    }

    private boolean loginMatchesSystemUser(UnifiedSystemUserForm form) {
        if (GenericValidator.isBlankOrNull(form.getLoginUserId())) {
            return true;
        }
        try {
            LoginUser login = loginService.get(Integer.parseInt(form.getLoginUserId()));
            if (login == null) {
                return false;
            }
            // Login and profile are linked by the stored login name, not by the submitted
            // name.
            SystemUser owner = systemUserService.getDataForLoginUser(login.getLoginName());
            return owner != null && owner.getId().equals(form.getSystemUserId());
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean isGlobalAdministratorRole(String roleId) {
        if (roleId == null) {
            return false;
        }
        try {
            return new BigInteger(roleId).equals(new BigInteger(GLOBAL_ADMIN_ID));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean targetsProtectedAccount(UnifiedSystemUserForm form, String callerId) {
        String loginName = form.getUserLoginName() == null ? "" : form.getUserLoginName().trim();
        return RESERVED_ADMIN_NAME.equals(loginName) || !accountAdministration.canManageAccount(callerId,
                form.getSystemUserId(),
                GenericValidator.isBlankOrNull(form.getLoginUserId()) ? null : Integer.valueOf(form.getLoginUserId()));
    }

    private List<Role> doRoleFiltering(List<Role> roles, String loggedInUserId) {

        List<String> rolesForLoggedInUser = userRoleService.getRoleIdsForUser(loggedInUserId);

        if (!rolesForLoggedInUser.contains(GLOBAL_ADMIN_ID)) {
            List<Role> tmpRoles = new ArrayList<>();

            for (Role role : roles) {
                if (!GLOBAL_ADMIN_ID.equals(role.getId())) {
                    tmpRoles.add(role);
                }
            }

            roles = tmpRoles;
        }

        return roles;
    }

    private void setDefaultProperties(UnifiedSystemUserForm form)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
        String expireDate = getYearsFromNow(10);
        form.setExpirationDate(expireDate);
        form.setTimeout("480");
        form.setSystemUserLastupdated(new Timestamp(System.currentTimeMillis()));
    }

    private void setPropertiesForExistingUser(UnifiedSystemUserForm form, String id, boolean doFiltering)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        LoginUser login = getLoginFromCombinedId(id);
        SystemUser systemUser = getSystemUserFromCombinedId(id);

        if (login != null) {
            String proxyPassword = getProxyPassword(login);
            form.setLoginUserId(Integer.toString(login.getId()));
            form.setAccountDisabled(login.getAccountDisabled());
            form.setAccountLocked(login.getAccountLocked());
            form.setUserLoginName(login.getLoginName());
            form.setUserPassword(proxyPassword);
            form.setConfirmPassword(proxyPassword);
            form.setExpirationDate(login.getPasswordExpiredDateForDisplay());
            form.setTimeout(login.getUserTimeOut());
        }

        if (systemUser != null) {
            form.setSystemUserId(systemUser.getId());
            form.setUserFirstName(systemUser.getFirstName());
            form.setUserLastName(systemUser.getLastName());
            form.setAccountActive(systemUser.getIsActive());
            form.setSystemUserLastupdated(systemUser.getLastupdated());

            List<String> roleIds = userRoleService.getRoleIdsForUser(systemUser.getId());
            String globalParentRoleId = roleService.getRoleByName(Constants.GLOBAL_ROLES_GROUP).getId();
            List<String> globalRoleIds = getAllRoles().stream().filter(role -> role.getGroupingParent() != null)
                    .filter(role -> role.getGroupingParent().equals(globalParentRoleId)).map(role -> role.getId())
                    .collect(Collectors.toList());
            List<String> globalSelectedRoleIds = roleIds.stream().filter(role -> globalRoleIds.contains(role))
                    .collect(Collectors.toList());
            setLabunitRolesForExistingUser(form);
            form.setSelectedRoles(globalSelectedRoleIds);
            // is this meant to be returned?
//            doFiltering = !roleIds.contains(MAINTENANCE_ADMIN_ID);
        }

    }

    private String getProxyPassword(LoginUser login) {
        char[] chars = new char[9];
        Arrays.fill(chars, DEFAULT_OBFUSCATED_CHARACTER);
        return new String(chars);
        // return StringUtil.replaceAllChars(login.getPassword(),
        // DEFAULT_PASSWORD_FILLER);
    }

    private LoginUser getLoginFromCombinedId(String id) {
        LoginUser login = null;
        Integer loginId = UnifiedSystemUser.getLoginUserIDFromCombinedID(id);

        if (null != loginId) {
            login = loginService.get(loginId);
        }

        return login;
    }

    private SystemUser getSystemUserFromCombinedId(String id) {
        SystemUser systemUser = null;
        String systemUserId = UnifiedSystemUser.getSystemUserIDFromCombinedID(id);

        if (!GenericValidator.isBlankOrNull(systemUserId)) {
            systemUser = systemUserService.get(systemUserId);
        }

        return systemUser;
    }

    private String getYearsFromNow(int years) {
        Calendar today = Calendar.getInstance();

        today.add(Calendar.YEAR, years);

        return DateUtil.formatDateAsText(today.getTime());
    }

    private List<Role> getAllRoles() {
        return roleService.getAllActiveRoles();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'ADMIN')")
    @PostMapping(value = "/UnifiedSystemUser")
    public ResponseEntity<Map<String, String>> showUpdateUnifiedSystemUser(HttpServletRequest request,
            @RequestBody @Valid UnifiedSystemUserForm form, BindingResult result) {
        boolean doFiltering = true;
        formValidator.validate(form, result);
        Map<String, String> response = new HashMap<>();

        Errors fieldRefusal = fieldRefusal(form, result);
        if (fieldRefusal.hasErrors()) {
            return ResponseEntity.badRequest().body(refusalBody(findForward(FWD_FAIL_INSERT), fieldRefusal));
        }

        Errors privilegeRefusal = privilegeRefusal(form, getSysUserId(request));
        if (privilegeRefusal.hasErrors()) {
            return ResponseEntity.badRequest().body(refusalBody(findForward(FWD_FAIL_INSERT), privilegeRefusal));
        }

        if (result.hasErrors()) {
            saveErrors(result);
            setupRoles(form, request, doFiltering);
            // return findForward(FWD_FAIL_INSERT, form);
            response.put("forward", findForward(FWD_FAIL_INSERT));
            // return response;
            // return findForward(FWD_FAIL_INSERT);
        }

        if (NO.equals(form.getAllowCopyUserRoles()) && combinesAllLabUnitsWithSpecificLabUnits(form)) {
            return ResponseEntity.badRequest().body(Map.of("error", ERROR_ALL_LAB_UNITS_EXCLUSIVE));
        }

        request.setAttribute(ALLOW_EDITS_KEY, "true");
        request.setAttribute(PREVIOUS_DISABLED, "false");
        request.setAttribute(NEXT_DISABLED, "false");

        if (form.getUserLoginName() != null) {
            form.setUserLoginName(form.getUserLoginName().trim());
        } else {
            form.setUserLoginName("");
        }

        Errors refusal = new BaseErrors();
        String forward = validateAndUpdateSystemUser(request, form, refusal);

        if (forward.equals(FWD_SUCCESS_INSERT)) {
            // redirectAttributes.addFlashAttribute(FWD_SUCCESS, true);
            Map<String, String> params = new HashMap<>();
            params.put("forward", FWD_SUCCESS);
            params.put("ID", ID);
            // return getForwardWithParameters(findForward(forward, form), params);
            // redirectAttributes.addFlashAttribute("ID", ID);
            // return "redirect:/UnifiedSystemUser";
            response.put("forward", "redirect:/UnifiedSystemUser");
        } else {
            setupRoles(form, request, doFiltering);
            return ResponseEntity.badRequest().body(refusalBody(findForward(forward), refusal));
        }

        return ResponseEntity.ok(response);
    }

    /**
     * The form's field constraints failed (a pattern or a charset the bean
     * declares). Such a form used to go on to the insert, fail there and answer a
     * bare 500 with nothing saved (OGC-1593); it is refused here with the reason
     * the name checks give (characters, a missing login or name, a length), or a
     * generic one.
     */
    private Errors fieldRefusal(UnifiedSystemUserForm form, BindingResult result) {
        Errors refusal = new BaseErrors();
        if (result.hasFieldErrors()) {
            rejectDisallowedCharacters(form, refusal);
            rejectMissingNames(form, refusal);
            rejectWhenTooLong(refusal, form.getUserLoginName(), "login.login.name");
            rejectWhenTooLong(refusal, form.getUserFirstName(), "systemuser.firstName");
            rejectWhenTooLong(refusal, form.getUserLastName(), "systemuser.lastName");
            if (!refusal.hasErrors()) {
                refusal.reject("errors.UpdateException", "errors.UpdateException");
            }
        }
        return refusal;
    }

    /**
     * A login or name holding a character outside what the site allows (site
     * information userNameCharset, firstNameCharset, lastNameCharset) is refused
     * naming the allowed characters.
     */
    private void rejectDisallowedCharacters(UnifiedSystemUserForm form, Errors errors) {
        if (!NameValidator.usesAllowedCharacters(NameType.USERNAME, form.getUserLoginName())) {
            errors.reject("errors.loginName.charset",
                    new Object[] { NameValidator.allowedCharacters(NameType.USERNAME) }, null);
        }
        if (!NameValidator.usesAllowedCharacters(NameType.FIRST_NAME, form.getUserFirstName())) {
            errors.reject("errors.userName.charset",
                    new Object[] { NameValidator.allowedCharacters(NameType.FIRST_NAME) }, null);
        } else if (!NameValidator.usesAllowedCharacters(NameType.LAST_NAME, form.getUserLastName())) {
            errors.reject("errors.userName.charset",
                    new Object[] { NameValidator.allowedCharacters(NameType.LAST_NAME) }, null);
        }
    }

    private void rejectMissingNames(UnifiedSystemUserForm form, Errors errors) {
        if (GenericValidator.isBlankOrNull(form.getUserLoginName())) {
            errors.reject("errors.loginName.required", "errors.loginName.required");
        }
        if (GenericValidator.isBlankOrNull(form.getUserFirstName())
                || GenericValidator.isBlankOrNull(form.getUserLastName())) {
            errors.reject("errors.userName.required", "errors.userName.required");
        }
    }

    /**
     * A save that wrote nothing answers 400 naming why (OGC-1545): it used to
     * answer 200 with a failure forward, so an API client took a refused user for a
     * created one. The reason is its message key and that message in the user's
     * language.
     */
    private Map<String, String> refusalBody(String forward, Errors refusal) {
        Map<String, String> body = new HashMap<>();
        body.put("forward", forward);
        ObjectError first = refusal.getAllErrors().stream().filter(error -> error.getCode() != null).findFirst()
                .orElse(null);
        String code = first == null ? "errors.UpdateException" : first.getCode();
        body.put("errorKey", code);
        body.put("error", MessageUtil.getMessage(code, first == null ? null : first.getArguments()));
        return body;
    }

    /**
     * "All Lab Units" is exclusive with per-lab-unit grants: whichever wins, the
     * other is dead data, because every authorization check treats an
     * {@value #ALL_LAB_UNITS} entry as superseding the lab-unit-specific ones. A
     * submission holding both is therefore refused outright rather than written and
     * quietly normalized, which used to strip the scoped grants while still
     * reporting success.
     */
    private boolean combinesAllLabUnitsWithSpecificLabUnits(UnifiedSystemUserForm form) {
        Map<String, Set<String>> selectedLabUnitRoles = form.getSelectedTestSectionLabUnits();
        if (selectedLabUnitRoles == null || !selectedLabUnitRoles.containsKey(ALL_LAB_UNITS)) {
            return false;
        }
        return selectedLabUnitRoles.keySet().stream()
                .anyMatch(labUnit -> StringUtils.isNotBlank(labUnit) && !ALL_LAB_UNITS.equals(labUnit));
    }

    private String validateAndUpdateSystemUser(HttpServletRequest request, UnifiedSystemUserForm form, Errors errors) {
        String loginUserId = form.getLoginUserId();
        String systemUserId = form.getSystemUserId();

        boolean loginUserNew = GenericValidator.isBlankOrNull(loginUserId);
        boolean systemUserNew = GenericValidator.isBlankOrNull(systemUserId);
        boolean passwordUpdated = false;

        passwordUpdated = passwordHasBeenUpdated(loginUserNew, form);
        validateUser(form, errors, loginUserNew, passwordUpdated, loginUserId);

        if (errors.hasErrors()) {
            saveErrors(errors);
            return FWD_FAIL_INSERT;
        }

        String loggedOnUserId = getSysUserId(request);

        LoginUser loginUser = createLoginUser(form, loginUserId, loginUserNew, passwordUpdated, loggedOnUserId);
        SystemUser systemUser = createSystemUser(form, systemUserId, systemUserNew, loggedOnUserId);
        try {
            if (form.getAllowCopyUserRoles().equals(NO)) {
                userService.updateLoginUser(loginUser, loginUserNew, systemUser, systemUserNew, form.getSelectedRoles(),
                        loggedOnUserId);
                saveUserLabUnitRoles(systemUser, form, loggedOnUserId);
            } else if (form.getAllowCopyUserRoles().equals(YES)) {
                if (StringUtils.isNotBlank(form.getSystemUserIdToCopy().trim())) {
                    String globalParentRoleId = roleService.getRoleByName(Constants.GLOBAL_ROLES_GROUP).getId();
                    List<String> globaRolesIds = getAllRoles().stream().filter(role -> role.getGroupingParent() != null)
                            .filter(role -> role.getGroupingParent().equals(globalParentRoleId))
                            .map(role -> role.getId()).collect(Collectors.toList());
                    List<String> copiedRoleIds = userRoleService.getRoleIdsForUser(form.getSystemUserIdToCopy().trim());
                    List<String> globalCopiedRoleIds = copiedRoleIds.stream()
                            .filter(role -> globaRolesIds.contains(role)).collect(Collectors.toList());

                    userService.updateLoginUser(loginUser, loginUserNew, systemUser, systemUserNew, globalCopiedRoleIds,
                            loggedOnUserId);

                    UserLabUnitRoles labRoles = userService.getUserLabUnitRoles(form.getSystemUserIdToCopy().trim());
                    Map<String, Set<String>> copiedLabUnitRolesMap = new HashMap<>();
                    labRoles.getLabUnitRoleMap().forEach(roleMap -> copiedLabUnitRolesMap
                            .put(new String(roleMap.getLabUnit()), new HashSet<>(roleMap.getRoles())));
                    userService.saveUserLabUnitRoles(systemUser, copiedLabUnitRolesMap, loggedOnUserId);
                }
            }
            ID = systemUser.getId() + "-" + loginUser.getId();
        } catch (LIMSDuplicateRecordException e) {
            errors.reject("errors.loginName.duplicated", new Object[] { form.getUserLoginName() },
                    "errors.loginName.duplicated");
            saveErrors(errors);
            disableNavigationButtons(request);
            return FWD_FAIL_INSERT;
        } catch (LIMSRuntimeException e) {
            if (e.getCause() instanceof org.hibernate.StaleObjectStateException) {
                errors.reject("errors.OptimisticLockException", "errors.OptimisticLockException");
            } else if (e.getCause() instanceof LIMSDuplicateRecordException) {
                errors.reject("errors.DuplicateRecordException", "errors.DuplicateRecordException");
            } else {
                errors.reject("errors.UpdateException", "errors.UpdateException");
            }

            saveErrors(errors);
            disableNavigationButtons(request);
            return FWD_FAIL_INSERT;
        }

        return FWD_SUCCESS_INSERT;
    }

    private boolean passwordHasBeenUpdated(boolean loginUserNew, UnifiedSystemUserForm form) {
        if (loginUserNew) {
            return true;
        }

        String password = form.getUserPassword();

        return !StringUtil.containsOnly(password, DEFAULT_OBFUSCATED_CHARACTER);
    }

    private void validateUser(UnifiedSystemUserForm form, Errors errors, boolean loginUserIsNew,
            boolean passwordUpdated, String loginUserId) {
        boolean checkForDuplicateName = loginUserIsNew || userNameChanged(loginUserId, form.getUserLoginName());
        // check login name

        rejectDisallowedCharacters(form, errors);
        rejectMissingNames(form, errors);
        if (!GenericValidator.isBlankOrNull(form.getUserLoginName()) && checkForDuplicateName) {
            LoginUser login = loginService.getMatch("loginName", form.getUserLoginName()).orElse(null);
            if (login != null) {
                errors.reject("errors.loginName.duplicated", new Object[] { form.getUserLoginName() },
                        "errors.loginName.duplicated");
            }
        }

        rejectWhenTooLong(errors, form.getUserLoginName(), "login.login.name");
        rejectWhenTooLong(errors, form.getUserFirstName(), "systemuser.firstName");
        rejectWhenTooLong(errors, form.getUserLastName(), "systemuser.lastName");

        if (passwordUpdated) {
            // check passwords match
            if (GenericValidator.isBlankOrNull(form.getUserPassword())
                    || !form.getUserPassword().equals(form.getConfirmPassword())) {
                errors.reject("errors.password.match", "errors.password.match");
            } else if (!passwordValid(form.getUserPassword())) { // validity
                errors.reject("login.error.password.requirement");
            }
        }

        // check timeout
        if (!timeoutValidAndInRange(form.getTimeout())) {
            errors.reject("errors.timeout.range", "errors.timeout.range");
        }
    }

    /**
     * The login and the names are stored in 30-character columns; a longer value
     * used to fail at insert and answer a bare 500.
     */
    private void rejectWhenTooLong(Errors errors, String value, String labelKey) {
        if (value != null && value.length() > NAME_MAX_LENGTH) {
            errors.reject("errors.maxlength", new Object[] { MessageUtil.getMessage(labelKey), NAME_MAX_LENGTH },
                    "errors.maxlength");
        }
    }

    private boolean userNameChanged(String loginUserId, String newName) {
        if (GenericValidator.isBlankOrNull(loginUserId)) {
            return false;
        }

        LoginUser login = loginService.get(Integer.parseInt(loginUserId));

        return !newName.equals(login.getLoginName());
    }

    private boolean timeoutValidAndInRange(String timeout) {
        try {
            int timeInMin = Integer.parseInt(timeout);
            return timeInMin > 0 && timeInMin < 601;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean passwordValid(String password) {
        return PasswordValidationFactory.getPasswordValidator().passwordValid(password);
    }

    private LoginUser createLoginUser(UnifiedSystemUserForm form, String loginUserId, boolean loginUserNew,
            boolean passwordUpdated, String loggedOnUserId) {

        LoginUser login = new LoginUser();

        if (!loginUserNew) {
            login = loginService.get(Integer.parseInt(form.getLoginUserId()));
        }
        login.setAccountDisabled(form.getAccountDisabled());
        login.setAccountLocked(form.getAccountLocked());
        login.setLoginName(form.getUserLoginName());
        if (passwordUpdated) {
            login.setPassword(form.getUserPassword());
            loginService.hashPassword(login, login.getPassword());
        }
        login.setPasswordExpiredDateForDisplay(form.getExpirationDate());
        if (RESERVED_ADMIN_NAME.equals(form.getUserLoginName())) {
            login.setIsAdmin("Y");
        } else {
            login.setIsAdmin("N");
        }
        login.setUserTimeOut(form.getTimeout());
        login.setSysUserId(loggedOnUserId);

        return login;
    }

    private SystemUser createSystemUser(UnifiedSystemUserForm form, String systemUserId, boolean systemUserNew,
            String loggedOnUserId) {

        SystemUser systemUser = new SystemUser();

        if (!systemUserNew) {
            systemUser = systemUserService.get(systemUserId);
        }

        systemUser.setFirstName(form.getUserFirstName());
        systemUser.setLastName(form.getUserLastName());
        systemUser.setLoginName(form.getUserLoginName());
        systemUser.setIsActive(form.getAccountActive());
        systemUser.setIsEmployee("Y");
        systemUser.setExternalId("1");
        String initial = systemUser.getFirstName().substring(0, 1) + systemUser.getLastName().substring(0, 1);
        systemUser.setInitials(initial);
        systemUser.setSysUserId(loggedOnUserId);

        return systemUser;
    }

    private void disableNavigationButtons(HttpServletRequest request) {
        request.setAttribute(PREVIOUS_DISABLED, TRUE);
        request.setAttribute(NEXT_DISABLED, TRUE);
    }

    private void saveUserLabUnitRoles(SystemUser user, UnifiedSystemUserForm form, String loggedOnUserId) {
        Map<String, Set<String>> selectedLabUnitRolesMap = form.getSelectedTestSectionLabUnits();

        userService.saveUserLabUnitRoles(user, selectedLabUnitRolesMap, loggedOnUserId);
    }

    private void setLabunitRolesForExistingUser(UnifiedSystemUserForm form) {
        UserLabUnitRoles roles = userService.getUserLabUnitRoles(form.getSystemUserId());
        if (roles != null) {
            Set<LabUnitRoleMap> roleMaps = roles.getLabUnitRoleMap();
            List<String> userLabUnits = new ArrayList<>();
            roleMaps.forEach(map -> userLabUnits.add(map.getLabUnit()));
            JSONObject userLabData = new JSONObject();
            if (userLabUnits.contains(ALL_LAB_UNITS)) {
                roleMaps.stream().filter(map -> map.getLabUnit().equals(ALL_LAB_UNITS)).forEach(
                        map -> userLabData.put(map.getLabUnit(), map.getRoles().stream().collect(Collectors.toList())));
            } else {
                for (LabUnitRoleMap map : roleMaps) {
                    userLabData.put(map.getLabUnit(), map.getRoles().stream().collect(Collectors.toList()));
                }
            }
            form.setUserLabRoleData(userLabData);

            Map<String, Set<String>> userTestSectionLabUnits = new HashMap<>();
            if (userLabUnits.contains(ALL_LAB_UNITS)) {
                roleMaps.stream().filter(map -> map.getLabUnit().equals(ALL_LAB_UNITS))
                        .forEach(map -> userTestSectionLabUnits.put(map.getLabUnit(), new HashSet<>(map.getRoles())));
            } else {
                for (LabUnitRoleMap map : roleMaps) {
                    userTestSectionLabUnits.put(testSectionService.get(map.getLabUnit()).getId(),
                            new HashSet<>(map.getRoles().stream().map(r -> roleService.getRoleById(r).getId().trim())
                                    .collect(Collectors.toList())));
                }
            }

            form.setSelectedTestSectionLabUnits(userTestSectionLabUnits);
        }
    }

    private JSONArray getDisplaySystemUsersJsonArray() {
        JSONArray displayUsers = new JSONArray();
        systemUserService.getAll().stream().filter(user -> user.getIsActive().equals(YES))
                .map(user -> new JSONObject()
                        .put("label", user.getLoginName() + " | " + user.getFirstName() + " " + user.getLastName())
                        .put("value", user.getId()))
                .forEach(userJson -> displayUsers.put(userJson));
        return displayUsers;
    }

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "unifiedSystemUserDefinition";
        } else if (FWD_FAIL.equals(forward)) {
            return "redirect:/MasterListsPage";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/UnifiedSystemUser";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "unifiedSystemUserDefinition";
        } else {
            return "PageNotFound";
        }
    }

    @Override
    protected String getPageTitleKey() {
        String id = request.getParameter(ID);
        boolean isNew = GenericValidator.isBlankOrNull(id) || "0".equals(id);
        return isNew ? "unifiedSystemUser.add.title" : "unifiedSystemUser.edit.title";
    }

    @Override
    protected String getPageSubtitleKey() {
        String id = request.getParameter(ID);
        boolean isNew = GenericValidator.isBlankOrNull(id) || "0".equals(id);
        return isNew ? "unifiedSystemUser.add.title" : "unifiedSystemUser.edit.title";
    }
}
