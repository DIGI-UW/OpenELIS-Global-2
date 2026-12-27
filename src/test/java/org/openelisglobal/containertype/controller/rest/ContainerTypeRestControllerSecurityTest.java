package org.openelisglobal.containertype.controller.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.containertype.service.ContainerTypeService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.beans.factory.annotation.Autowired;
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

/** Every /rest/container-types endpoint is for administrators only. */
@WebAppConfiguration
@ContextConfiguration(classes = { ContainerTypeRestControllerSecurityTest.TestConfig.class })
public class ContainerTypeRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String URL = "/rest/container-types";

    @Autowired
    private ContainerTypeService containerTypeService;

    @Before
    public void resetService() {
        org.mockito.Mockito.reset(containerTypeService);
    }

    @Test
    public void callersWhoAreNotSignedInAreRefused() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
        }
        verifyZeroInteractions(containerTypeService);
    }

    @Test
    public void callersWithoutTheAdminRoleAreForbidden() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request.with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
        }
        verifyZeroInteractions(containerTypeService);
    }

    @Test
    public void postingWithoutACsrfTokenIsRefused() throws Exception {
        mockMvc.perform(post(URL + "/1/activate").with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        verifyZeroInteractions(containerTypeService);
    }

    @Test
    public void anAdministratorReachesTheService() throws Exception {
        mockMvc.perform(get(URL).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());

        verify(containerTypeService).list(null, null, null, false);
    }

    private static List<MockHttpServletRequestBuilder> everyEndpoint() {
        return List.of(get(URL), post(URL).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"),
                put(URL + "/1").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"),
                get(URL + "/1/usage"), post(URL + "/1/activate").with(csrf()),
                post(URL + "/1/deactivate").with(csrf()));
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
        ContainerTypeService containerTypeService() {
            return mock(ContainerTypeService.class);
        }

        @Bean
        ContainerTypeRestController containerTypeRestController() {
            return new ContainerTypeRestController();
        }
    }
}
