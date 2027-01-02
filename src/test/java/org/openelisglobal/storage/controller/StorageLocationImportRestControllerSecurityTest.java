package org.openelisglobal.storage.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.storage.service.StorageLocationImportResult;
import org.openelisglobal.storage.service.StorageLocationImportService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockMultipartFile;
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
@ContextConfiguration(classes = StorageLocationImportRestControllerSecurityTest.TestConfig.class)
public class StorageLocationImportRestControllerSecurityTest extends SecuritySliceMockMvcTest {
    private static final String URL = "/rest/storage/locations/import";

    private List<MockHttpServletRequestBuilder> requests() {
        var session = new UserSessionData();
        session.setSytemUserId(1);
        return List.of(multipart(URL).file(new MockMultipartFile("file", new byte[] { 'a' }))
                .sessionAttr("userSessionData", session), get(URL + "/template"));
    }

    @Test
    public void anonymousCannotImportOrDownload() throws Exception {
        for (var request : requests()) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
        }
    }

    @Test
    public void receptionAndResultsCannotImportOrDownload() throws Exception {
        for (String role : List.of("RECEPTION", "RESULTS")) {
            for (var request : requests()) {
                mockMvc.perform(request.with(user("tech").roles(role))).andExpect(status().isForbidden());
            }
        }
    }

    @Test
    public void adminCanImportAndDownload() throws Exception {
        for (var request : requests()) {
            mockMvc.perform(request.with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .httpBasic(Customizer.withDefaults()).csrf(csrf -> csrf.disable()).build();
        }

        @Bean
        StorageLocationImportRestController importController() {
            StorageLocationImportService service = (csv, dryRun, actor) -> new StorageLocationImportResult(dryRun,
                    false, 0, new StorageLocationImportResult.Counts(0, 0, 0, 0, 0), 0, List.of(), List.of());
            return new StorageLocationImportRestController(service);
        }
    }
}
