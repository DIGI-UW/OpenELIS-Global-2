package org.openelisglobal.common.rest.provider;

import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.organization.service.OrganizationService;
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
 * Security slice tests for {@link HealthDistrictsForRegionRestController}. Used
 * by patient registration in Reception and Patient Management (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { HealthDistrictsForRegionRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class HealthDistrictsForRegionRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Test
    public void getHealthDistricts_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/health-districts-for-region").param("regionId", ""))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void getHealthDistricts_resultsReturns403() throws Exception {
        mockMvc.perform(
                get("/rest/health-districts-for-region").param("regionId", "").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getHealthDistricts_reportsReturns403() throws Exception {
        mockMvc.perform(
                get("/rest/health-districts-for-region").param("regionId", "").with(user("reports").roles("REPORTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getHealthDistricts_receptionPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/health-districts-for-region").param("regionId", "")
                .with(user("reception").roles("RECEPTION")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void getHealthDistricts_adminPassesAuthorization() throws Exception {
        mockMvc.perform(
                get("/rest/health-districts-for-region").param("regionId", "").with(user("admin").roles("ADMIN")))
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
        OrganizationService organizationService() {
            return mock(OrganizationService.class);
        }

        @Bean
        HealthDistrictsForRegionRestController healthDistrictsForRegionRestController() {
            return new HealthDistrictsForRegionRestController();
        }
    }
}
