package org.openelisglobal.common.rest.provider;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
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
import org.openelisglobal.common.rest.provider.bean.patientHistory.PanelDisplay;
import org.openelisglobal.common.services.PatientResultTreeService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.beans.factory.FactoryBean;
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
@ContextConfiguration(classes = { SliceSecurityConfig.class, ResultsTreeProviderRestController.class,
        ResultsTreeProviderRestControllerSecurityTest.TestConfig.class })
public class ResultsTreeProviderRestControllerSecurityTest extends SecuritySliceMockMvcTest {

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
    public void getResultTreeArray() throws Exception {
        assertRoleAccess(get("/rest/result-tree").param("patientId", "1"), HttpStatus.OK, "RECEPTION", "RESULTS",
                "VALIDATION", "ADMIN");
    }

    @Test
    public void getTestResultTree() throws Exception {
        assertRoleAccess(get("/rest/test-result-tree").param("patientId", "1").param("testId", "2"), HttpStatus.OK,
                "RECEPTION", "RESULTS", "VALIDATION", "ADMIN");
    }

    @Configuration
    static class TestConfig {
        @Bean
        FactoryBean<PatientResultTreeService> patientResultTreeService() {
            PatientResultTreeService service = mock(PatientResultTreeService.class);
            when(service.getResultTree(anyString(), anyString())).thenReturn(List.of());
            when(service.getTestResultTree(anyString(), anyString(), any(), any(), anyString()))
                    .thenReturn(new PanelDisplay());
            return new FactoryBean<>() {
                @Override
                public PatientResultTreeService getObject() {
                    return service;
                }

                @Override
                public Class<?> getObjectType() {
                    return PatientResultTreeService.class;
                }
            };
        }
    }
}
