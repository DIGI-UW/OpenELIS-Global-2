package org.openelisglobal.reportdefinition.controller;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.reportdefinition.service.ReportDefinitionService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, ReportDefinitionRestController.class,
        ReportDefinitionRestControllerSecurityTest.TestConfig.class })
public class ReportDefinitionRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    @Parameterized.Parameters(name = "{0}")
    public static List<String> principals() {
        return List.of("anonymous", "no roles", "ADMIN", "REPORTS", "RECEPTION", "RESULTS", "VALIDATION");
    }

    @Parameterized.Parameter
    public String principal;

    private void assertRoleAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus,
            String... allowedRoles) throws Exception {
        assertAccess(request, handlerStatus, List.of(allowedRoles).contains(principal));
    }

    private void assertAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus, boolean allowed)
            throws Exception {
        if ("anonymous".equals(principal)) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
            return;
        }
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        String[] roles = "no roles".equals(principal) ? new String[0] : new String[] { principal };
        mockMvc.perform(
                request.with(user("staff").roles(roles)).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData))
                .andExpect(status().is(allowed ? handlerStatus.value() : HttpStatus.FORBIDDEN.value()));
    }

    @Test
    public void definitions() throws Exception {
        assertRoleAccess(get("/rest/reports/definitions"), HttpStatus.OK, "REPORTS", "ADMIN");
    }

    @Test
    public void activeDefinitions() throws Exception {
        assertRoleAccess(get("/rest/reports/definitions/active"), HttpStatus.OK, "REPORTS", "ADMIN");
    }

    @Test
    public void definitionsByCategory() throws Exception {
        assertRoleAccess(get("/rest/reports/definitions/category/patient"), HttpStatus.OK, "REPORTS", "ADMIN");
    }

    @Test
    public void definitionById() throws Exception {
        assertRoleAccess(get("/rest/reports/definitions/1"), HttpStatus.NOT_FOUND, "REPORTS", "ADMIN");
    }

    @Configuration
    static class TestConfig {
        @Bean
        ReportDefinitionService reportDefinitionService() {
            return mock(ReportDefinitionService.class);
        }
    }
}
