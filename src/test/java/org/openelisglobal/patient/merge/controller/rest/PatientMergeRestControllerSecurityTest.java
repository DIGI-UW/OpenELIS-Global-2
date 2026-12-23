package org.openelisglobal.patient.merge.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.After;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.patient.merge.dto.PatientMergeDetailsDTO;
import org.openelisglobal.patient.merge.dto.PatientMergeExecutionResultDTO;
import org.openelisglobal.patient.merge.dto.PatientMergeRequestDTO;
import org.openelisglobal.patient.merge.dto.PatientMergeValidationResultDTO;
import org.openelisglobal.patient.merge.service.PatientMergeService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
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
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Security slice tests for {@link PatientMergeRestController}. Patient merge
 * endpoints require the RECEPTION role (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { PatientMergeRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class PatientMergeRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String MERGE_BODY = "{\"patient1Id\":\"1\",\"patient2Id\":\"2\",\"primaryPatientId\":\"1\",\"reason\":\"Duplicate\",\"confirmed\":true}";

    @Autowired
    private PatientMergeService patientMergeService;

    @Autowired
    private UserRoleService userRoleService;

    @After
    public void resetMocks() {
        reset(patientMergeService, userRoleService);
    }

    private MockHttpSession receptionSession() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        when(userRoleService.userInRole("1", Constants.ROLE_RECEPTION)).thenReturn(true);
        return session;
    }

    @Test
    public void getMergeDetails_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/patient/merge/details/1")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getMergeDetails_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/patient/merge/details/1").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
        verify(patientMergeService, never()).getMergeDetails(anyString());
    }

    @Test
    public void getMergeDetails_adminWithoutReceptionReturns403() throws Exception {
        mockMvc.perform(get("/rest/patient/merge/details/1").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());
        verify(patientMergeService, never()).getMergeDetails(anyString());
    }

    @Test
    public void getMergeDetails_receptionReturns200() throws Exception {
        when(patientMergeService.getMergeDetails("1")).thenReturn(new PatientMergeDetailsDTO());
        mockMvc.perform(get("/rest/patient/merge/details/1").session(receptionSession())
                .with(user("reception").roles("RECEPTION"))).andExpect(status().isOk());
    }

    @Test
    public void validateMerge_resultsReturns403() throws Exception {
        mockMvc.perform(post("/rest/patient/merge/validate").with(user("results").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(MERGE_BODY)).andExpect(status().isForbidden());
        verify(patientMergeService, never()).validateMerge(any(PatientMergeRequestDTO.class));
    }

    @Test
    public void validateMerge_receptionReturns200() throws Exception {
        when(patientMergeService.validateMerge(any(PatientMergeRequestDTO.class)))
                .thenReturn(new PatientMergeValidationResultDTO());
        mockMvc.perform(post("/rest/patient/merge/validate").session(receptionSession())
                .with(user("reception").roles("RECEPTION")).contentType(MediaType.APPLICATION_JSON).content(MERGE_BODY))
                .andExpect(status().isOk());
    }

    @Test
    public void executeMerge_resultsReturns403() throws Exception {
        mockMvc.perform(post("/rest/patient/merge/execute").with(user("results").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(MERGE_BODY)).andExpect(status().isForbidden());
        verify(patientMergeService, never()).executeMerge(any(PatientMergeRequestDTO.class), anyString());
    }

    @Test
    public void executeMerge_receptionReturns200() throws Exception {
        PatientMergeExecutionResultDTO result = new PatientMergeExecutionResultDTO();
        result.setSuccess(true);
        when(patientMergeService.executeMerge(any(PatientMergeRequestDTO.class), anyString())).thenReturn(result);
        mockMvc.perform(post("/rest/patient/merge/execute").session(receptionSession())
                .with(user("reception").roles("RECEPTION")).contentType(MediaType.APPLICATION_JSON).content(MERGE_BODY))
                .andExpect(status().isOk());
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
        PatientMergeService patientMergeService() {
            return mock(PatientMergeService.class);
        }

        @Bean
        UserRoleService userRoleService() {
            return mock(UserRoleService.class);
        }

        @Bean
        PatientMergeRestController patientMergeRestController() {
            return new PatientMergeRestController();
        }
    }
}
