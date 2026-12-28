package org.openelisglobal.testmethod.controller;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testmethod.controller.rest.TestMethodRangeRestController;
import org.openelisglobal.testmethod.service.TestMethodRangeService;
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

/** #3481: every per-method range endpoint is for administrators only. */
@WebAppConfiguration
@ContextConfiguration(classes = { TestMethodRangeRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class TestMethodRangeRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String[][] ENDPOINTS = { { "GET", "/rest/test/1/method-ranges" },
            { "PUT", "/rest/test/1/method-ranges/2" }, { "DELETE", "/rest/test/1/method-ranges/2" },
            { "POST", "/rest/test/1/method-ranges/apply-all" } };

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
        TestMethodRangeService testMethodRangeService() {
            return mock(TestMethodRangeService.class);
        }

        @Bean
        TestMethodRangeRestController testMethodRangeRestController() {
            return new TestMethodRangeRestController();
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
