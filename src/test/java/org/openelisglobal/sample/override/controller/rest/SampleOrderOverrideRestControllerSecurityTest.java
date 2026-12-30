package org.openelisglobal.sample.override.controller.rest;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideReasonCode;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.override.valueholder.SampleOrderOverride;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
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
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@WebAppConfiguration
@ContextConfiguration(classes = { SampleOrderOverrideRestControllerSecurityTest.TestConfig.class })
public class SampleOrderOverrideRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private MockHttpSession sessionWithUser(int userId) {
        MockHttpSession session = new MockHttpSession();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(userId);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return session;
    }

    @Test
    public void getOverrides_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/rest/order-override/LAB-001")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getOverrides_unrelatedRole_returns403() throws Exception {
        mockMvc.perform(get("/rest/order-override/LAB-001").with(user("rep").roles("REPORTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getOverrides_receptionRole_returns200() throws Exception {
        mockMvc.perform(get("/rest/order-override/LAB-001").with(user("rec").roles("RECEPTION")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    public void recordOverride_unauthenticated_returns401() throws Exception {
        mockMvc.perform(post("/rest/order-override/LAB-001").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"overrideType\":\"NO_PATIENT\",\"reason\":\"Emergency\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void recordOverride_unrelatedRole_returns403() throws Exception {
        mockMvc.perform(post("/rest/order-override/LAB-001").with(csrf()).with(user("rep").roles("REPORTS"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"overrideType\":\"NO_PATIENT\",\"reason\":\"Emergency\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    public void recordOverride_receptionRole_returns200() throws Exception {
        mockMvc.perform(post("/rest/order-override/LAB-001").with(csrf()).with(user("rec").roles("RECEPTION"))
                .session(sessionWithUser(7)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"overrideType\":\"NO_PATIENT\",\"reason\":\"Emergency\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.overrideUserId").value(7));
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
        SampleService sampleService() {
            Sample sample = new Sample();
            sample.setId("100");
            SampleService service = mock(SampleService.class);
            when(service.getSampleByAccessionNumber("LAB-001")).thenReturn(sample);
            return service;
        }

        @Bean
        SampleOrderOverrideService sampleOrderOverrideService() {
            SampleOrderOverride saved = new SampleOrderOverride();
            saved.setId(1L);
            saved.setOverrideType(OverrideType.NO_PATIENT);
            saved.setReasonCode(OverrideReasonCode.MANUAL);
            saved.setReason("Emergency");
            saved.setOverrideUserId(7L);

            SampleOrderOverrideService service = mock(SampleOrderOverrideService.class);
            when(service.findBySampleId(100L)).thenReturn(List.of());
            when(service.record(eq(100L), eq(OverrideType.NO_PATIENT), eq(OverrideReasonCode.MANUAL), eq("Emergency"),
                    eq(7L))).thenReturn(saved);
            return service;
        }

        @Bean
        SampleOrderOverrideRestController sampleOrderOverrideRestController() {
            return new SampleOrderOverrideRestController();
        }
    }
}
