package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.compliance.service.ComplianceTestCatalogService;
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
 * Who may read the compliance test catalog.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { ComplianceTestCatalogRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class ComplianceTestCatalogRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final List<String> PATHS = List.of("/rest/compliance/test-catalog",
            "/rest/compliance/test-catalog/with-compliance", "/rest/compliance/sample-type-categories");

    @Test
    public void complianceRolesAreAllowed() throws Exception {
        for (String role : List.of("GLOBAL_ADMIN", "RECEPTION", "RESULTS")) {
            for (String path : PATHS) {
                int status = mockMvc.perform(get(path).with(user("user").roles(role))).andReturn().getResponse()
                        .getStatus();
                assertEquals(role + " " + path, 200, status);
            }
        }
    }

    @Test
    public void otherRolesAreRefused() throws Exception {
        for (String path : PATHS) {
            int status = mockMvc.perform(get(path).with(user("user").roles("VALIDATION"))).andReturn().getResponse()
                    .getStatus();
            assertEquals(path, 403, status);
        }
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
        ComplianceTestCatalogService complianceTestCatalogService() {
            return mock(ComplianceTestCatalogService.class);
        }

        @Bean
        ComplianceTestCatalogRestController complianceTestCatalogRestController() {
            return new ComplianceTestCatalogRestController();
        }
    }
}
