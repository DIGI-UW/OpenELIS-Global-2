package org.openelisglobal.storage.controller;

import static org.mockito.Mockito.mock;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.storage.service.SampleStorageService;
import org.openelisglobal.storage.service.StorageDashboardService;
import org.openelisglobal.storage.service.StorageLocationService;
import org.openelisglobal.userrole.service.UserRoleService;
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
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = SampleStorageRestControllerSecurityTest.TestConfig.class)
public class SampleStorageRestControllerSecurityTest extends SecuritySliceMockMvcTest {
    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private record Endpoint(HttpMethod method, String path, String body, int handlerStatus) {
        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    private final Endpoint endpoint;

    public SampleStorageRestControllerSecurityTest(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Parameterized.Parameters(name = "{0}")
    public static List<Endpoint> endpoints() {
        // Empty storage mocks answer as if the sample item and location were missing.
        return List.of(new Endpoint(GET, "", null, 200), new Endpoint(GET, "/1", null, 200),
                new Endpoint(GET, "/1/movements", null, 200),
                new Endpoint(POST, "/assign", "{\"sampleItemId\":\"1\",\"locationId\":\"1\",\"locationType\":\"rack\"}",
                        201),
                new Endpoint(
                        POST, "/move", "{\"sampleItemId\":\"1\",\"locationId\":\"1\",\"locationType\":\"rack\"}", 200),
                new Endpoint(PATCH, "/1", "{\"notes\":\"n\"}", 200),
                new Endpoint(POST, "/dispose",
                        "{\"sampleItemId\":\"1\",\"reason\":\"expired\",\"method\":\"autoclave\"}", 200),
                new Endpoint(POST, "/record-usage", "{\"sampleItemId\":\"1\",\"amountUsed\":\"1\"}", 200));
    }

    private MockHttpServletRequestBuilder sampleItemRequest() {
        MockHttpServletRequestBuilder builder = request(endpoint.method(),
                "/rest/storage/sample-items" + endpoint.path());
        if (endpoint.body() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
        }
        return builder;
    }

    @Test
    public void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(sampleItemRequest()).andExpect(status().isUnauthorized());
    }

    @Test
    public void validationRoleReturns403() throws Exception {
        mockMvc.perform(sampleItemRequest().with(user("validator").roles("VALIDATION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void receptionPassesSecurity() throws Exception {
        assertPassesSecurity("RECEPTION");
    }

    @Test
    public void resultsPassesSecurity() throws Exception {
        assertPassesSecurity("RESULTS");
    }

    @Test
    public void adminPassesSecurity() throws Exception {
        assertPassesSecurity("ADMIN");
    }

    private void assertPassesSecurity(String role) throws Exception {
        UserSessionData session = new UserSessionData();
        session.setSytemUserId(1);
        mockMvc.perform(sampleItemRequest().sessionAttr(IActionConstants.USER_SESSION_DATA, session)
                .with(user(role).roles(role))).andExpect(handler().handlerType(SampleStorageRestController.class))
                .andExpect(status().is(endpoint.handlerStatus()));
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
        SampleStorageService sampleStorageService() {
            return mock(SampleStorageService.class);
        }

        @Bean
        StorageLocationService storageLocationService() {
            return mock(StorageLocationService.class);
        }

        @Bean
        StorageDashboardService storageDashboardService() {
            return mock(StorageDashboardService.class);
        }

        @Bean
        IStatusService statusService() {
            return mock(IStatusService.class);
        }

        @Bean
        UserModuleService userModuleService() {
            return mock(UserModuleService.class);
        }

        @Bean
        UserRoleService userRoleService() {
            return mock(UserRoleService.class);
        }

        @Bean
        SampleStorageRestController sampleStorageRestController() {
            return new SampleStorageRestController();
        }
    }
}
