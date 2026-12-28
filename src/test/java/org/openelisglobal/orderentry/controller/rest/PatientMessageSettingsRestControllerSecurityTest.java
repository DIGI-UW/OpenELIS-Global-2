package org.openelisglobal.orderentry.controller.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
 * OGC-1506 FR-F3, FR-F4: whoever enters orders reads the Patient messages
 * setting of the order's tests; the Test Catalog endpoint that changes it stays
 * with those who configure tests.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { PatientMessageSettingsRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class PatientMessageSettingsRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String PATH = "/rest/order/patient-message-settings?testIds=1,x,2,1";

    @Test
    public void read_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    public void read_resultsRole_returns403() throws Exception {
        mockMvc.perform(get(PATH).with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void read_receptionRole_returnsEachTestOnce() throws Exception {
        mockMvc.perform(get(PATH).with(user("reception").roles("RECEPTION"))).andExpect(status().isOk())
                .andExpect(content().string("{\"1\":\"NOTICE_ONLY\",\"2\":\"ON_REQUEST\"}"));
    }

    @Test
    public void read_admin_returns200() throws Exception {
        mockMvc.perform(get(PATH).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    public void read_withNoTests_returnsNothing() throws Exception {
        mockMvc.perform(get("/rest/order/patient-message-settings").with(user("reception").roles("RECEPTION")))
                .andExpect(status().isOk()).andExpect(content().string("{}"));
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
        TestNotificationConfigService testNotificationConfigService() {
            TestNotificationConfigService service = mock(TestNotificationConfigService.class);
            when(service.getPatientMessages("1")).thenReturn(PatientMessages.NOTICE_ONLY);
            return service;
        }

        @Bean
        PatientMessageSettingsRestController patientMessageSettingsRestController(
                TestNotificationConfigService service) {
            return new PatientMessageSettingsRestController(service);
        }
    }
}
