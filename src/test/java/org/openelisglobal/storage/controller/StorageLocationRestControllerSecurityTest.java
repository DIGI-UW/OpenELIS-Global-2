package org.openelisglobal.storage.controller;

import static org.mockito.Mockito.mock;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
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
import org.openelisglobal.storage.dao.SampleStorageAssignmentDAO;
import org.openelisglobal.storage.service.CodeGenerationService;
import org.openelisglobal.storage.service.CodeValidationService;
import org.openelisglobal.storage.service.StorageDashboardService;
import org.openelisglobal.storage.service.StorageDeviceService;
import org.openelisglobal.storage.service.StorageLocationService;
import org.openelisglobal.storage.service.StorageRoomService;
import org.openelisglobal.storage.service.StorageSearchService;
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
@ContextConfiguration(classes = StorageLocationRestControllerSecurityTest.TestConfig.class)
public class StorageLocationRestControllerSecurityTest extends SecuritySliceMockMvcTest {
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

    public StorageLocationRestControllerSecurityTest(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Parameterized.Parameters(name = "{0}")
    public static List<Endpoint> endpoints() {
        List<Endpoint> endpoints = new ArrayList<>();
        // Empty storage mocks return missing parents/records and a room name conflict.
        addLocation(endpoints, "rooms", "{\"name\":\"Cold room\"}", 409, 409);
        addLocation(endpoints, "devices", "{\"name\":\"Freezer\",\"type\":\"freezer\",\"parentRoomId\":\"1\"}", 400,
                404);
        addLocation(endpoints, "shelves", "{\"label\":\"Shelf\",\"parentDeviceId\":\"1\"}", 400, 404);
        addLocation(endpoints, "racks", "{\"label\":\"Rack\",\"code\":\"R1\",\"parentShelfId\":\"1\"}", 400, 404);
        addLocation(endpoints, "boxes",
                "{\"label\":\"Box\",\"code\":\"B1\",\"rows\":1,\"columns\":1,\"parentRackId\":\"1\"}", 400, 404);

        for (String type : List.of("rooms", "devices", "shelves", "racks")) {
            endpoints.add(new Endpoint(GET, type + "/1/cascade-delete-summary", null, 404));
        }
        for (String type : List.of("devices", "shelves", "racks")) {
            endpoints.add(new Endpoint(GET, type + "/1/can-move", null, 404));
        }
        for (String path : List.of("devices/types", "sample-items/search", "samples/search", "locations/search",
                "dashboard/location-counts")) {
            endpoints.add(new Endpoint(GET, path, null, 200));
        }
        return endpoints;
    }

    private static void addLocation(List<Endpoint> endpoints, String path, String form, int createStatus,
            int updateStatus) {
        endpoints.add(new Endpoint(GET, path, null, 200));
        endpoints.add(new Endpoint(GET, path + "/search", null, 200));
        endpoints.add(new Endpoint(POST, path, form, createStatus));
        endpoints.add(new Endpoint(GET, path + "/1", null, 404));
        endpoints.add(new Endpoint(PUT, path + "/1", form, updateStatus));
        endpoints.add(new Endpoint(DELETE, path + "/1", null, 404));
        endpoints.add(new Endpoint(GET, path + "/1/can-delete", null, 404));
    }

    private MockHttpServletRequestBuilder storageRequest() {
        MockHttpServletRequestBuilder builder = request(endpoint.method(), "/rest/storage/" + endpoint.path());
        if (endpoint.body() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
        }
        return builder;
    }

    @Test
    public void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(storageRequest()).andExpect(status().isUnauthorized());
    }

    @Test
    public void validationRoleReturns403() throws Exception {
        mockMvc.perform(storageRequest().with(user("validator").roles("VALIDATION"))).andExpect(status().isForbidden());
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
        mockMvc.perform(
                storageRequest().sessionAttr(IActionConstants.USER_SESSION_DATA, session).with(user(role).roles(role)))
                .andExpect(handler().handlerType(StorageLocationRestController.class))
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
        StorageLocationService storageLocationService() {
            return mock(StorageLocationService.class);
        }

        @Bean
        StorageDashboardService storageDashboardService() {
            return mock(StorageDashboardService.class);
        }

        @Bean
        StorageSearchService storageSearchService() {
            return mock(StorageSearchService.class);
        }

        @Bean
        IStatusService statusService() {
            return mock(IStatusService.class);
        }

        @Bean
        StorageRoomService storageRoomService() {
            return mock(StorageRoomService.class);
        }

        @Bean
        StorageDeviceService storageDeviceService() {
            return mock(StorageDeviceService.class);
        }

        @Bean
        CodeGenerationService codeGenerationService() {
            return mock(CodeGenerationService.class);
        }

        @Bean
        CodeValidationService codeValidationService() {
            return mock(CodeValidationService.class);
        }

        @Bean
        SampleStorageAssignmentDAO sampleStorageAssignmentDAO() {
            return mock(SampleStorageAssignmentDAO.class);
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
        StorageLocationRestController storageLocationRestController() {
            return new StorageLocationRestController();
        }
    }
}
