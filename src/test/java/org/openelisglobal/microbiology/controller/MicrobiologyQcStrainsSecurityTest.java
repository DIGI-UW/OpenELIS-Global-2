package org.openelisglobal.microbiology.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.microbiology.controller.rest.MicrobiologyReferenceRestController;
import org.openelisglobal.microbiology.service.MicroQcRangeService;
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

@WebAppConfiguration
@ContextConfiguration(classes = { MicrobiologyQcStrainsSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class MicrobiologyQcStrainsSecurityTest extends SecuritySliceMockMvcTest {
    private static final String URL = "/rest/microbiology/reference/qc-strains";

    @Test
    public void withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    public void aRoleOutsideTheBenchReturns403() throws Exception {
        mockMvc.perform(get(URL).with(user("reports").roles("REPORTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void benchAndAdminRolesReadTheStrains() throws Exception {
        for (String role : List.of("ADMIN", "RESULTS", "VALIDATION")) {
            mockMvc.perform(get(URL).with(user(role.toLowerCase()).roles(role))).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0]").value("atcc25922"));
        }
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
        MicroQcRangeService qcRanges() {
            return new MicroQcRangeService(null) {
                @Override
                public List<String> strains() {
                    return List.of("atcc25922");
                }
            };
        }

        @Bean
        MicrobiologyReferenceRestController microbiologyReferenceRestController(MicroQcRangeService qcRanges) {
            return new MicrobiologyReferenceRestController(null, null, qcRanges);
        }
    }
}
