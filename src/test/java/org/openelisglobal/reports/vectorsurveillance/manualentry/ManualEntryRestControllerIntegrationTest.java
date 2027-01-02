package org.openelisglobal.reports.vectorsurveillance.manualentry;

import static org.junit.Assert.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.AppTestConfig;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.IsolatedDatabase;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.reports.vectorsurveillance.VectorSurveillanceRestControllerIntegrationTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@ContextConfiguration(inheritLocations = false, classes = { AppTestConfig.class,
        VectorSurveillanceRestControllerIntegrationTest.TestConfig.class })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@IsolatedDatabase
public class ManualEntryRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String SUBMIT = "/rest/reports/vector-surveillance/manual-entry/submit";
    private static final String FIELDS = "/rest/admin/vector/manual-entry-fields";

    private Integer userId;
    private String roleName;
    private MockHttpSession session;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        userId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.system_user_seq')", Integer.class);
        String loginName = "vectorperm" + userId;
        jdbcTemplate.update(
                "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active,"
                        + " is_employee, lastupdated) VALUES (?, ?, 'Permission', 'Vector', 'Y', 'Y', now())",
                userId, loginName);
        roleName = "Vector permission test " + userId;
        ensureSystemRole(roleName);
        jdbcTemplate.update("INSERT INTO clinlims.system_user_role (system_user_id, role_id)"
                + " SELECT ?, id FROM clinlims.system_role WHERE name = ?", userId, roleName);

        // Satisfy the field-map controller's Spring role guard in both requests.
        UserDetails principal = User.withUsername(loginName).password("unused").roles("ADMIN").build();
        SecurityContextImpl context = new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        UserSessionData userSession = new UserSessionData();
        userSession.setSytemUserId(userId);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, userSession);
    }

    @Test
    public void submitRequiresTheManualEntryHelperModule() throws Exception {
        mockMvc.perform(submitRequest()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Not Authorized"));

        grantModule("VectorManualEntryHelper");

        mockMvc.perform(submitRequest()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.submittedByUserId").value(userId.toString()));
    }

    @Test
    public void fieldMapRequiresTheManualEntryFieldMapModule() throws Exception {
        mockMvc.perform(get(FIELDS).session(session)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Not Authorized"));

        grantModule("VectorManualEntryFieldMap");

        mockMvc.perform(get(FIELDS).session(session)).andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder submitRequest() {
        return post(SUBMIT).session(session).contentType(MediaType.APPLICATION_JSON).content("""
                {"periodStart":"2026-07-06","periodEnd":"2026-07-12","valueSnapshot":{"POOLS_TESTED":"2"}}
                """);
    }

    private void grantModule(String moduleName) {
        assertEquals(1,
                jdbcTemplate.update("INSERT INTO clinlims.system_role_module"
                        + " (id, has_select, has_add, has_update, has_delete, system_role_id, system_module_id)"
                        + " SELECT nextval('clinlims.system_role_module_seq'), 'Y', 'Y', 'N', 'N', r.id, m.id"
                        + " FROM clinlims.system_role r, clinlims.system_module m WHERE r.name = ? AND m.name = ?",
                        roleName, moduleName));
    }
}
