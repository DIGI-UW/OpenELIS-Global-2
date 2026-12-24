package org.openelisglobal.systemuser.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.login.service.LoginUserService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.login.CustomUserDetailsService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

/**
 * A User Account Administrator administers accounts but may neither grant the
 * Global Administrator role nor change an account that holds it or the reserved
 * admin login (SCAN-020, SCAN-021). Fixture
 * {@code testdata/unified-system-user-privilege.xml}: jdoe (3-6) is a User
 * Account Administrator, asmith (4-7) and admin (1-1) are Global
 * Administrators, bwhite (5-8) holds no global role. Every session carries the
 * authorities a real sign-in of that user gets.
 */
public class UnifiedSystemUserPrivilegeBoundaryTest extends BaseWebContextSensitiveTest {

    private static final String GLOBAL_ADMINISTRATOR = "1";
    private static final String USER_ACCOUNT_ADMINISTRATOR = "2";
    private static final String BWHITE = "5";
    private static final String BWHITE_FORM = "5-8";

    @Autowired
    private UserRoleService userRoleService;
    @Autowired
    private LoginUserService loginService;
    private CustomUserDetailsService userDetailsService;
    private AnnotationConfigWebApplicationContext securityContext;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockHttpSession userAccountAdmin;
    private MockHttpSession globalAdmin;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        userDetailsService = applicationContext.getAutowireCapableBeanFactory()
                .createBean(CustomUserDetailsService.class);
        executeDataSetWithStateManagement("testdata/unified-system-user-privilege.xml");
        // The shared context leaves security out and runs every request as an
        // administrator, so the controllers get their interceptors from a child.
        securityContext = new AnnotationConfigWebApplicationContext();
        securityContext.setParent(webApplicationContext);
        securityContext.setServletContext(webApplicationContext.getServletContext());
        securityContext.register(SliceSecurityConfig.class, Controllers.class);
        securityContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(securityContext).apply(springSecurity()).build();
        // Spring Security's test support prefers this thread's user to the session's.
        TestSecurityContextHolder.clearContext();
        userAccountAdmin = sessionFor("jdoe", 3);
        globalAdmin = sessionFor("asmith", 4);
    }

    @After
    public void closeSecurityContext() {
        if (securityContext != null) {
            securityContext.close();
        }
    }

    static class Controllers {
        @Bean
        UnifiedSystemUserRestController accountController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory()
                    .createBean(UnifiedSystemUserRestController.class);
        }

        @Bean
        UnifiedSystemUserMenuRestController accountMenuController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory()
                    .createBean(UnifiedSystemUserMenuRestController.class);
        }
    }

    @Test
    public void zeroPaddedGlobalRoleCannotBeGrantedDirectlyOrThroughLabUnits() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, BWHITE_FORM);
        form.put("selectedRoles", List.of("01"));
        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_GRANT));
        form.put("selectedRoles", List.of());
        form.put("selectedTestSectionLabUnits", Map.of("AllLabUnits", List.of("001")));
        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_GRANT));
        assertEquals(List.of(), userRoleService.getRoleIdsForUser(BWHITE));
    }

    @Test
    public void accountAdministratorCannotDeactivateGlobalAdministratorOrMixedBatch() throws Exception {
        deactivate(userAccountAdmin, List.of("4-7")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorKey").value("errors.user.globalAdmin.edit"))
                .andExpect(jsonPath("$.error").isNotEmpty());
        deactivate(userAccountAdmin, List.of(BWHITE_FORM, "4-7")).andExpect(status().isForbidden());
        assertEquals(IActionConstants.YES, readForm(globalAdmin, "4-7").get("accountActive"));
        assertEquals(IActionConstants.YES, readForm(globalAdmin, BWHITE_FORM).get("accountActive"));
        assertTrue(userRoleService.getRoleIdsForUser("4").contains(GLOBAL_ADMINISTRATOR));
    }

    @Test
    public void deletionCannotCombineAnOrdinaryProfileWithAnAdministratorLogin() throws Exception {
        deactivate(userAccountAdmin, List.of("5-7")).andExpect(status().isForbidden());
        deactivate(globalAdmin, List.of("5-7")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorKey").value("errors.user.identityMismatch"));
        assertEquals("asmith", loginService.get(7).getLoginName());
        assertEquals(IActionConstants.YES, readForm(globalAdmin, BWHITE_FORM).get("accountActive"));
    }

    @Test
    public void accountAdministratorStillDeactivatesOrdinaryAccounts() throws Exception {
        deactivate(userAccountAdmin, List.of(BWHITE_FORM)).andExpect(status().isOk())
                .andExpect(jsonPath("$.errorKey").doesNotExist());
        var profiles = webApplicationContext.getBean(org.openelisglobal.systemuser.service.SystemUserService.class);
        assertEquals(IActionConstants.NO, profiles.get(BWHITE).getIsActive());
        assertFalse(loginService.getMatch("id", 8).isPresent());
    }

    private org.springframework.test.web.servlet.ResultActions deactivate(MockHttpSession session, List<String> ids)
            throws Exception {
        return mockMvc
                .perform(post("/rest/DeleteUnifiedSystemUser").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("selectedIDs", ids))));
    }

    @Test
    public void malformedCopiedUserIdIsRejectedBeforeRoleLookup() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, BWHITE_FORM);
        form.put("allowCopyUserRoles", IActionConstants.YES);
        form.put("systemUserIdToCopy", "abc");
        List<String> before = userRoleService.getRoleIdsForUser(BWHITE);

        // This test exercises Jakarta field validation. Supply its interpolator
        // explicitly because the test JVM does not provide Tomcat's EL runtime.
        try (var validator = new org.springframework.validation.beanvalidation.LocalValidatorFactoryBean()) {
            validator.setMessageInterpolator(
                    new org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator());
            validator.setApplicationContext(webApplicationContext);
            validator.afterPropertiesSet();
            var controller = webApplicationContext.getBean(UnifiedSystemUserRestController.class);
            var mvc = MockMvcBuilders.standaloneSetup(controller).setValidator(validator).build();
            mvc.perform(post("/rest/UnifiedSystemUser").session(userAccountAdmin)
                    .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(form)))
                    .andExpect(status().isBadRequest());
        }

        assertEquals(before, userRoleService.getRoleIdsForUser(BWHITE));
    }

    @Test
    public void userAccountAdministrator_cannotGrantGlobalAdministrator() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, BWHITE_FORM);
        form.put("selectedRoles", List.of(GLOBAL_ADMINISTRATOR));

        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_GRANT));

        assertFalse(userRoleService.getRoleIdsForUser(BWHITE).contains(GLOBAL_ADMINISTRATOR));
    }

    @Test
    public void userAccountAdministrator_cannotCopyTheRolesOfAGlobalAdministrator() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, BWHITE_FORM);
        form.put("allowCopyUserRoles", IActionConstants.YES);
        form.put("systemUserIdToCopy", "4");

        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_GRANT));

        assertFalse(userRoleService.getRoleIdsForUser(BWHITE).contains(GLOBAL_ADMINISTRATOR));
    }

    @Test
    public void userAccountAdministrator_cannotLockAGlobalAdministrator() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, "4-7");
        form.put("selectedRoles", List.of(GLOBAL_ADMINISTRATOR));
        form.put("accountLocked", IActionConstants.YES);

        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_EDIT));

        assertEquals(IActionConstants.NO, loginService.get(7).getAccountLocked());
        assertTrue(userRoleService.getRoleIdsForUser("4").contains(GLOBAL_ADMINISTRATOR));
    }

    @Test
    public void userAccountAdministrator_cannotResetTheAdminAccount() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, "1-1");
        form.put("selectedRoles", List.of());
        form.put("userPassword", "Boundary1!pass");
        form.put("confirmPassword", "Boundary1!pass");

        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_EDIT));

        assertTrue(loginService.getValidatedLogin("admin", "adminADMIN!").isPresent());
    }

    @Test
    public void userAccountAdministrator_stillAdministersOrdinaryAccounts() throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, BWHITE_FORM);
        form.put("selectedRoles", List.of(USER_ACCOUNT_ADMINISTRATOR));
        form.put("accountLocked", IActionConstants.YES);

        save(userAccountAdmin, form).andExpect(status().isOk());

        assertTrue(userRoleService.getRoleIdsForUser(BWHITE).contains(USER_ACCOUNT_ADMINISTRATOR));
        assertEquals(IActionConstants.YES, loginService.get(8).getAccountLocked());
    }

    @Test
    public void userAccountAdministrator_listsAndCreatesOrdinaryAccounts() throws Exception {
        mockMvc.perform(get("/rest/SearchUnifiedSystemUserMenu").param("search", IActionConstants.NO)
                .param("startingRecNo", "1").session(userAccountAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.menuList[?(@.loginName == 'bwhite')]").exists());

        Map<String, Object> form = readForm(userAccountAdmin, "0");
        String password = "Boundary1!pass";
        form.putAll(Map.of("userLoginName", "newtech", "userFirstName", "New", "userLastName", "Tech", "userPassword",
                password, "confirmPassword", password, "timeout", "30", "allowCopyUserRoles", IActionConstants.NO));
        save(userAccountAdmin, form).andExpect(status().isOk());

        assertTrue(loginService.getValidatedLogin("newtech", password).isPresent());
    }

    @Test
    public void userWithoutAnAdministratorRole_isRefusedEveryAccountRoute() throws Exception {
        MockHttpSession ordinary = sessionFor("bwhite", 5);
        mockMvc.perform(get("/rest/SearchUnifiedSystemUserMenu").session(ordinary)).andExpect(status().isForbidden());
        mockMvc.perform(get("/rest/UnifiedSystemUser").param("ID", BWHITE_FORM).session(ordinary))
                .andExpect(status().isForbidden());
        save(ordinary, readForm(globalAdmin, BWHITE_FORM)).andExpect(status().isForbidden());
        deactivate(ordinary, List.of("3-6")).andExpect(status().isForbidden());
    }

    @Test
    public void builtInAdminWithoutARoleRow_isStillAGlobalAdministrator() throws Exception {
        jdbcTemplate.update("DELETE FROM clinlims.system_user_role WHERE system_user_id = 1");
        assertEquals(List.of(), userRoleService.getRoleIdsForUser("1"));

        assertMayEditGlobalAdministrator(sessionFor("admin", 1));
    }

    @Test
    public void globalAdministratorGrantedBySingleSignOn_isStillAGlobalAdministrator() throws Exception {
        Set<String> authorities = new LinkedHashSet<>();
        CustomUserDetailsService.addAuthoritiesForRole(Constants.ROLE_GLOBAL_ADMIN, authorities);
        UserDetails signedOn = User.withUsername("bwhite").password("N/A")
                .authorities(authorities.toArray(new String[0])).build();
        assertEquals(List.of(), userRoleService.getRoleIdsForUser(BWHITE));

        assertMayEditGlobalAdministrator(sessionFor(signedOn, 5));
    }

    private void assertMayEditGlobalAdministrator(MockHttpSession caller) throws Exception {
        Map<String, Object> form = readForm(caller, "4-7");
        form.put("userFirstName", "Alicia");
        save(caller, form).andExpect(status().isOk());
        assertEquals("Alicia", readForm(globalAdmin, "4-7").get("userFirstName"));
        assertTrue(userRoleService.getRoleIdsForUser("4").contains(GLOBAL_ADMINISTRATOR));
    }

    @Test
    public void globalAdministrator_grantsGlobalAdministrator() throws Exception {
        Map<String, Object> form = readForm(globalAdmin, BWHITE_FORM);
        form.put("selectedRoles", List.of(GLOBAL_ADMINISTRATOR));

        save(globalAdmin, form).andExpect(status().isOk());

        assertTrue(userRoleService.getRoleIdsForUser(BWHITE).contains(GLOBAL_ADMINISTRATOR));
    }

    @Test
    public void userAccountAdministrator_cannotGrantGlobalAdministratorThroughAllLabUnits() throws Exception {
        assertLabUnitGrantRefused("AllLabUnits");
    }

    @Test
    public void userAccountAdministrator_cannotGrantGlobalAdministratorThroughOneLabUnit() throws Exception {
        assertLabUnitGrantRefused("1");
    }

    private void assertLabUnitGrantRefused(String labUnit) throws Exception {
        Map<String, Object> form = readForm(userAccountAdmin, BWHITE_FORM);
        form.put("selectedRoles", List.of());
        form.put("selectedTestSectionLabUnits", Map.of(labUnit, List.of(GLOBAL_ADMINISTRATOR)));
        save(userAccountAdmin, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_GLOBAL_ADMIN_GRANT));
        assertEquals(List.of(), userRoleService.getRoleIdsForUser(BWHITE));
    }

    @Test
    public void userAccountAdministrator_cannotUseAnOrdinaryProfileToEditAnAdminLogin() throws Exception {
        assertMismatchedAccountsRefused(userAccountAdmin);
    }

    @Test
    public void globalAdministrator_cannotCombineDifferentAccountsEither() throws Exception {
        assertMismatchedAccountsRefused(globalAdmin);
    }

    @Test
    public void userAccountAdministrator_cannotReachTheAdminProfileByOmittingItsLogin() throws Exception {
        jdbcTemplate.update("DELETE FROM clinlims.system_user_role WHERE system_user_id = 1");

        assertProfileWithoutItsLoginRefused(userAccountAdmin, "1-1", "admin");
        deactivate(userAccountAdmin, List.of("1-")).andExpect(status().isForbidden());

        assertEquals(IActionConstants.YES, readForm(globalAdmin, "1-1").get("accountActive"));
    }

    @Test
    public void userAccountAdministrator_cannotDeactivateAnAdminProfileThatHasNoLogin() throws Exception {
        jdbcTemplate.update("DELETE FROM clinlims.system_user_role WHERE system_user_id = 1");
        jdbcTemplate.update("DELETE FROM clinlims.login_user WHERE id = 1");

        deactivate(userAccountAdmin, List.of("1-")).andExpect(status().isForbidden());
    }

    @Test
    public void globalAdministrator_cannotSaveAProfileWithoutItsLoginEither() throws Exception {
        assertProfileWithoutItsLoginRefused(globalAdmin, BWHITE_FORM, "bwhite");
    }

    private void assertProfileWithoutItsLoginRefused(MockHttpSession caller, String account, String loginName)
            throws Exception {
        Map<String, Object> form = readForm(caller, account);
        String replacement = "Boundary1!pass";
        form.putAll(Map.of("loginUserId", "", "userLoginName", "renamed", "userPassword", replacement,
                "confirmPassword", replacement, "selectedRoles", List.of()));

        save(caller, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_ACCOUNT_IDENTITY));

        assertEquals(loginName, readForm(globalAdmin, account).get("userLoginName"));
        assertEquals(List.of(loginName), jdbcTemplate.queryForList(
                "SELECT login_name FROM clinlims.system_user WHERE id = " + account.split("-")[0], String.class));
        assertFalse(loginService.getMatch("loginName", "renamed").isPresent());
    }

    private void assertMismatchedAccountsRefused(MockHttpSession caller) throws Exception {
        Map<String, Object> form = readForm(caller, BWHITE_FORM);
        String storedHashBefore = loginService.get(7).getPassword();
        form.put("loginUserId", "7");
        form.put("userLoginName", "renamed");
        form.put("accountLocked", IActionConstants.YES);
        String replacement = java.util.UUID.randomUUID().toString() + "aA1!";
        form.put("userPassword", replacement);
        form.put("confirmPassword", replacement);
        save(caller, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value(UnifiedSystemUserRestController.ERROR_ACCOUNT_IDENTITY));
        assertEquals("asmith", loginService.get(7).getLoginName());
        assertEquals(IActionConstants.NO, loginService.get(7).getAccountLocked());
        assertEquals(storedHashBefore, loginService.get(7).getPassword());
        assertEquals("bwhite", loginService.get(8).getLoginName());
        assertEquals(List.of(), userRoleService.getRoleIdsForUser(BWHITE));
    }

    private org.springframework.test.web.servlet.ResultActions save(MockHttpSession session, Map<String, Object> form)
            throws Exception {
        return mockMvc.perform(post("/rest/UnifiedSystemUser").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(form)));
    }

    private Map<String, Object> readForm(MockHttpSession session, String combinedId) throws Exception {
        String json = mockMvc
                .perform(get("/rest/UnifiedSystemUser").param("ID", combinedId).session(session)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, Object> form = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
        });
        form.keySet().removeIf(key -> List.of("globalRoles", "labUnitRoles", "testSections").contains(key));
        return form;
    }

    private MockHttpSession sessionFor(String loginName, int systemUserId) {
        return sessionFor(userDetailsService.loadUserByUsername(loginName), systemUserId);
    }

    private MockHttpSession sessionFor(UserDetails userDetails, int systemUserId) {
        SecurityContext securityContext = new SecurityContextImpl();
        securityContext.setAuthentication(
                new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(systemUserId);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return session;
    }
}
