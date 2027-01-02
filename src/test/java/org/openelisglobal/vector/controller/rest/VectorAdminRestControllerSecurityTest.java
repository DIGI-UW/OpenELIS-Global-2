package org.openelisglobal.vector.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.reports.vectorsurveillance.manualentry.controller.rest.ManualEntryFieldMapRestController;
import org.openelisglobal.reports.vectorsurveillance.manualentry.service.ManualEntryFieldMapService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.vector.service.VectorSpeciesService;
import org.openelisglobal.vector.service.VectorTrapTypeService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Only an administrator may change the Vector Surveillance reference lists.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { VectorAdminRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class VectorAdminRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String SPECIES = "/rest/admin/vector/species";
    private static final String TRAPS = "/rest/admin/vector/trap-types";
    private static final String FIELDS = "/rest/admin/vector/manual-entry-fields";

    @Test
    public void nonAdminIsRefused() throws Exception {
        for (MockHttpServletRequestBuilder request : adminOnlyRequests()) {
            MvcResult result = mockMvc.perform(request.with(user("results").roles("RESULTS"))).andReturn();
            assertEquals(describe(result), 403, result.getResponse().getStatus());
        }
    }

    @Test
    public void adminIsAllowed() throws Exception {
        for (MockHttpServletRequestBuilder request : adminOnlyRequests()) {
            MvcResult result = mockMvc.perform(request.with(user("admin").roles("ADMIN"))).andReturn();
            int status = result.getResponse().getStatus();
            assertTrue(describe(result), status != 401 && status != 403);
        }
    }

    private static List<MockHttpServletRequestBuilder> adminOnlyRequests() {
        return List.of(json(post(SPECIES)), json(put(SPECIES + "/1")), json(post(TRAPS)), json(put(TRAPS + "/1")),
                get(FIELDS), json(post(FIELDS)), json(put(FIELDS + "/1")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request) {
        return request.contentType(MediaType.APPLICATION_JSON).content("{}").with(csrf());
    }

    private static String describe(MvcResult result) {
        return result.getRequest().getMethod() + " " + result.getRequest().getRequestURI();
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
        VectorSpeciesService vectorSpeciesService() {
            return mock(VectorSpeciesService.class);
        }

        @Bean
        VectorTrapTypeService vectorTrapTypeService() {
            return mock(VectorTrapTypeService.class);
        }

        @Bean
        ManualEntryFieldMapService manualEntryFieldMapService() {
            return mock(ManualEntryFieldMapService.class);
        }

        @Bean
        VectorSpeciesRestController vectorSpeciesRestController() {
            return new VectorSpeciesRestController();
        }

        @Bean
        VectorTrapTypeRestController vectorTrapTypeRestController() {
            return new VectorTrapTypeRestController();
        }

        @Bean
        ManualEntryFieldMapRestController manualEntryFieldMapRestController() {
            return new ManualEntryFieldMapRestController();
        }
    }
}
