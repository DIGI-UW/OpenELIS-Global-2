package org.openelisglobal.notification.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.test.service.TestService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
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
 * OGC-1506 FR-F4: a test's Patient messages setting is test configuration, so
 * only those who edit tests, as for its alert rules, may read or change it.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { TestPatientMessagesRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class TestPatientMessagesRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String PATH = "/rest/test-catalog/1/patient-messages";

    private static final String BODY = "{\"patientMessages\":\"BY_DEFAULT\"}";

    @Test
    public void read_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    public void read_resultsRole_returns403() throws Exception {
        mockMvc.perform(get(PATH).with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void read_admin_returns200() throws Exception {
        mockMvc.perform(get(PATH).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    public void save_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(put(PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void save_receptionRole_returns403() throws Exception {
        mockMvc.perform(put(PATH).with(user("reception").roles("RECEPTION")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
    }

    @Test
    public void save_admin_returns200() throws Exception {
        mockMvc.perform(
                put(PATH).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).sessionAttr(IActionConstants.USER_SESSION_DATA, adminSessionData()))
                .andExpect(status().isOk());
    }

    private static UserSessionData adminSessionData() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        return sessionData;
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults());
            return http.build();
        }

        @Bean
        TestService testService() {
            TestService service = mock(TestService.class);
            when(service.getTestById("1")).thenReturn(new org.openelisglobal.test.valueholder.Test());
            return service;
        }

        @Bean
        TestNotificationConfigService testNotificationConfigService() {
            TestNotificationConfigService service = mock(TestNotificationConfigService.class);
            when(service.getPatientMessages("1")).thenReturn(PatientMessages.ON_REQUEST);
            when(service.savePatientMessages(anyString(), any(), any())).thenReturn(PatientMessages.BY_DEFAULT);
            return service;
        }

        @Bean
        TestPatientMessagesRestController testPatientMessagesRestController(TestNotificationConfigService service,
                TestService testService) {
            return new TestPatientMessagesRestController(service, testService);
        }
    }
}
