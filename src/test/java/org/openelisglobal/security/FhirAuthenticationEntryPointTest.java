package org.openelisglobal.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * An unauthenticated FHIR request gets 401 with an OperationOutcome, while a
 * browser page keeps the login redirect. The chain is built with the production
 * helper {@link SecurityConfig#configureFhirAuthenticationEntryPoint}, so the
 * path matching under test is the one that ships (FHIR guide Known Issue 32,
 * OGC-1405).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { FhirAuthenticationEntryPointTest.TestConfig.class })
public class FhirAuthenticationEntryPointTest extends SecuritySliceMockMvcTest {

    @Test
    public void fhirRequestWithoutASession_returnsA401WithOperationOutcome() throws Exception {
        mockMvc.perform(get("/fhir/metadata")).andExpect(status().isUnauthorized())
                .andExpect(header().string("Content-Type", "application/fhir+json;charset=UTF-8"))
                .andExpect(jsonPath("$.resourceType").value("OperationOutcome"))
                .andExpect(jsonPath("$.issue[0].severity").value("error"))
                .andExpect(jsonPath("$.issue[0].code").value("login"));
    }

    @Test
    public void fhirRequestWithASession_isServed() throws Exception {
        mockMvc.perform(get("/fhir/metadata").with(user("tech").roles("RESULTS"))).andExpect(status().isOk());
    }

    @Test
    public void webPageWithoutASession_stillRedirectsToTheLoginPage() throws Exception {
        mockMvc.perform(get("/pages/report")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/LoginPage"));
    }

    @Test
    public void webPageWithASession_isServed() throws Exception {
        mockMvc.perform(get("/pages/report").with(user("tech").roles("RESULTS"))).andExpect(status().isOk());
    }

    @RestController
    static class EchoController {

        @GetMapping("/fhir/metadata")
        String metadata() {
            return "{\"resourceType\":\"CapabilityStatement\"}";
        }

        @GetMapping("/pages/report")
        String report() {
            return "report";
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class TestConfig {

        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .formLogin(formLogin -> formLogin.loginPage("/LoginPage"))
                    .csrf(csrf -> csrf.disable());
            SecurityConfig.configureFhirAuthenticationEntryPoint(http);
            return http.build();
        }

        @Bean
        EchoController echoController() {
            return new EchoController();
        }
    }
}
