package org.openelisglobal.common.domain.controller.rest;

import static org.junit.Assert.assertNotEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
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
 * Security slice tests for {@link DomainRestController}. Only Admin catalog
 * pages read /rest/domains, so ADMIN role is required (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { DomainRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class DomainRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Test
    public void listDomains_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/domains")).andExpect(status().isUnauthorized());
    }

    @Test
    public void listDomains_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/domains").with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void listDomains_receptionReturns403() throws Exception {
        mockMvc.perform(get("/rest/domains").with(user("reception").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void listDomains_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/domains").with(user("admin").roles("ADMIN")))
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
        DomainRestController domainRestController() {
            return new DomainRestController();
        }
    }
}
