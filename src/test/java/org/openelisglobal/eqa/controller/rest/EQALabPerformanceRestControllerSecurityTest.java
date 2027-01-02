package org.openelisglobal.eqa.controller.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.openelisglobal.eqa.service.EQALabPerformanceService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@WebAppConfiguration
@ContextConfiguration(classes = { EQALabPerformanceRestControllerSecurityTest.TestConfig.class })
public class EQALabPerformanceRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Test
    public void labPerformance_withViewAuthority_isAllowed() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance").with(user("qa").authorities(() -> "qa.view.eqa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.coverage.activeSchemes").value(1));
    }

    @Test
    public void labPerformance_withGlobalAdmin_isAllowed() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance").with(user("ga").roles("GLOBAL_ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.coverage.activeSchemes").value(1));
    }

    @Test
    public void labPerformance_withoutAuthorityOrAdmin_isForbidden() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance").with(user("rep").roles("REPORTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void labPerformance_unauthenticated_isUnauthorized() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance")).andExpect(status().isUnauthorized());
    }

    @Test
    public void openNceCount_withViewAuthority_isAllowed() throws Exception {
        mockMvc.perform(
                get("/rest/eqa/lab-performance/open-nce-count").with(user("qa").authorities(() -> "qa.view.eqa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.open").value(2));
    }

    @Test
    public void openNceCount_withGlobalAdmin_isAllowed() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance/open-nce-count").with(user("ga").roles("GLOBAL_ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.open").value(2));
    }

    @Test
    public void openNceCount_withoutAuthorityOrAdmin_isForbidden() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance/open-nce-count").with(user("r").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void openNceCount_unauthenticated_isUnauthorized() throws Exception {
        mockMvc.perform(get("/rest/eqa/lab-performance/open-nce-count")).andExpect(status().isUnauthorized());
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
        EQALabPerformanceService labPerformanceService() {
            EQALabPerformanceService service = mock(EQALabPerformanceService.class);
            when(service.getLabPerformance())
                    .thenReturn(Map.of("coverage", Map.of("activeSchemes", 1), "recentCycles", List.of()));
            when(service.countOpenEqaNces()).thenReturn(2);
            return service;
        }

        @Bean
        EQALabPerformanceRestController eqaLabPerformanceRestController(EQALabPerformanceService service) {
            return new EQALabPerformanceRestController(service);
        }
    }
}
