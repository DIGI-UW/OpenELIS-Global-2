package org.openelisglobal.storage.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.storage.service.BarcodeValidationResponse;
import org.openelisglobal.storage.service.BarcodeValidationService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@WebAppConfiguration
@ContextConfiguration(classes = BarcodeValidationRestControllerSecurityTest.TestConfig.class)
public class BarcodeValidationRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private MockHttpServletRequestBuilder validateBarcode() {
        return post("/rest/storage/barcode/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"barcode\":\"ROOM1\"}");
    }

    @Test
    public void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(validateBarcode()).andExpect(status().isUnauthorized());
    }

    @Test
    public void validationRoleReturns403() throws Exception {
        mockMvc.perform(validateBarcode().with(user("validator").roles("VALIDATION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void receptionCanValidateBarcode() throws Exception {
        assertPassesSecurity("RECEPTION");
    }

    @Test
    public void resultsCanValidateBarcode() throws Exception {
        assertPassesSecurity("RESULTS");
    }

    @Test
    public void adminCanValidateBarcode() throws Exception {
        assertPassesSecurity("ADMIN");
    }

    private void assertPassesSecurity(String role) throws Exception {
        mockMvc.perform(validateBarcode().with(user(role).roles(role))).andExpect(status().isOk())
                .andExpect(jsonPath("$.barcode").value("ROOM1"));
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
        BarcodeValidationService barcodeValidationService() {
            BarcodeValidationService service = mock(BarcodeValidationService.class);
            BarcodeValidationResponse response = new BarcodeValidationResponse();
            response.setBarcode("ROOM1");
            when(service.validateBarcode("ROOM1")).thenReturn(response);
            return service;
        }

        @Bean
        BarcodeValidationRestController barcodeValidationRestController() {
            return new BarcodeValidationRestController();
        }
    }
}
