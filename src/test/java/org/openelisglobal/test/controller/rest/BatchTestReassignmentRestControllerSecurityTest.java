package org.openelisglobal.test.controller.rest;

import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.validator.BatchTestReassignmentFormValidator;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Security slice tests for {@link BatchTestReassignmentRestController}. Batch
 * test reassignment and cancellation lives in the Admin area and requires the
 * ADMIN role (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { BatchTestReassignmentRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class BatchTestReassignmentRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String EMPTY_REASSIGNMENT_JSON = "{\"jsonWad\":\"{}\"}";

    private DisplayListService previousDisplayListService;

    @Before
    public void setUpDisplayList() {
        previousDisplayListService = (DisplayListService) ReflectionTestUtils.getField(DisplayListService.class,
                "instance");
        DisplayListService mockDisplayListService = mock(DisplayListService.class);
        when(mockDisplayListService.getList(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(DisplayListService.class, "instance", mockDisplayListService);
    }

    @After
    public void restoreDisplayList() {
        ReflectionTestUtils.setField(DisplayListService.class, "instance", previousDisplayListService);
    }

    private static MockHttpSession adminSession() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return session;
    }

    @Test
    public void getBatchTestReassignment_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/BatchTestReassignment")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getBatchTestReassignment_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/BatchTestReassignment").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getBatchTestReassignment_receptionReturns403() throws Exception {
        mockMvc.perform(get("/rest/BatchTestReassignment").with(user("reception").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getBatchTestReassignment_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/BatchTestReassignment").with(user("admin").roles("ADMIN")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void postBatchTestReassignment_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(post("/rest/BatchTestReassignment").contentType(MediaType.APPLICATION_JSON)
                .content(EMPTY_REASSIGNMENT_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    public void postBatchTestReassignment_resultsReturns403() throws Exception {
        mockMvc.perform(post("/rest/BatchTestReassignment").with(user("results").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(EMPTY_REASSIGNMENT_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    public void postBatchTestReassignment_receptionReturns403() throws Exception {
        mockMvc.perform(post("/rest/BatchTestReassignment").with(user("reception").roles("RECEPTION"))
                .contentType(MediaType.APPLICATION_JSON).content(EMPTY_REASSIGNMENT_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    public void postBatchTestReassignment_adminPassesAuthorization() throws Exception {
        mockMvc.perform(post("/rest/BatchTestReassignment").session(adminSession()).with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(EMPTY_REASSIGNMENT_JSON))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        @Bean
        BatchTestReassignmentFormValidator formValidator() {
            return mock(BatchTestReassignmentFormValidator.class);
        }

        @Bean
        AnalysisService analysisService() {
            return mock(AnalysisService.class);
        }

        @Bean
        FhirTransformService fhirTransformService() {
            return mock(FhirTransformService.class);
        }

        @Bean
        IStatusService statusService() {
            IStatusService mock = mock(IStatusService.class);
            when(mock.getStatusID(any(StatusService.AnalysisStatus.class))).thenReturn("1");
            return mock;
        }

        @Bean
        TestService testService() {
            return mock(TestService.class);
        }

        @Bean
        UserModuleService userModuleService() {
            return mock(UserModuleService.class);
        }

        @Bean
        PageBuilderService pageBuilderService() {
            return mock(PageBuilderService.class);
        }

        @Bean
        BatchTestReassignmentRestController batchTestReassignmentRestController() {
            return new BatchTestReassignmentRestController();
        }
    }
}
