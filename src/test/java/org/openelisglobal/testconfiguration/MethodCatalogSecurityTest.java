package org.openelisglobal.testconfiguration;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.method.service.MethodCatalogService;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testconfiguration.controller.rest.MethodCreateRestController;
import org.openelisglobal.testconfiguration.service.MethodCreateService;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** #3481: every method catalog endpoint is for administrators only. */
@WebAppConfiguration
@ContextConfiguration(classes = { MethodCatalogSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class MethodCatalogSecurityTest extends SecuritySliceMockMvcTest {

    private static final String[][] ENDPOINTS = { { "GET", "/rest/method-catalog" }, { "POST", "/rest/method-catalog" },
            { "PATCH", "/rest/method-catalog/1" }, { "DELETE", "/rest/method-catalog/1" } };

    private MockHttpServletRequestBuilder call(String[] endpoint) {
        return request(HttpMethod.valueOf(endpoint[0]), endpoint[1]).contentType(MediaType.APPLICATION_JSON)
                .content("{}").with(csrf());
    }

    @Test
    public void everyEndpointRefusesAnyoneButAnAdmin() throws Exception {
        for (String[] endpoint : ENDPOINTS) {
            mockMvc.perform(call(endpoint)).andExpect(status().isUnauthorized());
            mockMvc.perform(call(endpoint).with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
        }
    }

    @Test
    public void anAdminReachesTheController() throws Exception {
        mockMvc.perform(call(ENDPOINTS[0]).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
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
        MethodService methodService() {
            return mock(MethodService.class);
        }

        @Bean
        MethodCatalogService methodCatalogService() {
            return mock(MethodCatalogService.class);
        }

        @Bean
        MethodCreateService methodCreateService() {
            return mock(MethodCreateService.class);
        }

        @Bean
        RoleService roleService() {
            return mock(RoleService.class);
        }

        @Bean
        MethodCreateRestController methodCreateRestController() {
            return new MethodCreateRestController();
        }

        @Bean
        UserModuleService userModuleService() {
            return mock(UserModuleService.class);
        }

        @Bean
        PageBuilderService pageBuilderService() {
            return mock(PageBuilderService.class);
        }
    }
}
