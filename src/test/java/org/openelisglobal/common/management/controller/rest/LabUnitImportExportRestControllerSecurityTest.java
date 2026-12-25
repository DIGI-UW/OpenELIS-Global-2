package org.openelisglobal.common.management.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Test;
import org.mockito.Mockito;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;
import org.openelisglobal.common.management.labunit.LabUnitImportExportService;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@WebAppConfiguration
@ContextConfiguration(classes = { LabUnitImportExportRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class LabUnitImportExportRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Autowired
    private LabUnitImportExportService importExportService;

    @Autowired
    private TestSectionService testSectionService;

    @Autowired
    private LabUnitImportExportRestController controller;

    @After
    public void resetMocks() {
        Mockito.reset(importExportService, testSectionService);
        DisplayListService displayListService = (DisplayListService) ReflectionTestUtils.getField(controller,
                "displayListService");
        if (displayListService != null) {
            Mockito.reset(displayListService);
        }
    }

    private static MockMultipartFile sampleFile() {
        return new MockMultipartFile("file", "units.json", MediaType.APPLICATION_JSON_VALUE,
                "{\"labUnits\":[]}".getBytes(StandardCharsets.UTF_8));
    }

    private static UserSessionData adminSession() {
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        return usd;
    }

    @Test
    public void export_WithoutAuthentication_Returns401() throws Exception {
        mockMvc.perform(get("/rest/lab-units-management/export")).andExpect(status().isUnauthorized());
    }

    @Test
    public void export_NonAdminRole_Returns403() throws Exception {
        mockMvc.perform(get("/rest/lab-units-management/export").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void export_AdminRole_Returns200() throws Exception {
        when(importExportService.exportJson("config")).thenReturn("{}");
        mockMvc.perform(get("/rest/lab-units-management/export").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    public void preview_WithoutAuthentication_Returns401() throws Exception {
        mockMvc.perform(multipart("/rest/lab-units-management/import/preview").file(sampleFile()).with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void preview_NonAdminRole_Returns403() throws Exception {
        mockMvc.perform(multipart("/rest/lab-units-management/import/preview").file(sampleFile()).with(csrf())
                .with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void preview_AdminRole_Returns200() throws Exception {
        when(importExportService.preview(any(), eq("units.json"), eq("both")))
                .thenReturn(new ImportPlan("both", false, Map.of(), List.of(), List.of()));
        mockMvc.perform(multipart("/rest/lab-units-management/import/preview").file(sampleFile()).with(csrf())
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    public void apply_WithoutAuthentication_Returns401() throws Exception {
        mockMvc.perform(multipart("/rest/lab-units-management/import/apply").file(sampleFile()).with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void apply_NonAdminRole_Returns403() throws Exception {
        mockMvc.perform(multipart("/rest/lab-units-management/import/apply").file(sampleFile()).with(csrf())
                .with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void apply_AdminRole_Returns200() throws Exception {
        when(importExportService.apply(any(), eq("units.json"), eq("both"), eq("1")))
                .thenReturn(new ImportPlan("both", true, Map.of(), List.of(), List.of()));
        mockMvc.perform(multipart("/rest/lab-units-management/import/apply").file(sampleFile()).with(csrf())
                .sessionAttr(IActionConstants.USER_SESSION_DATA, adminSession()).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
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
        public LabUnitImportExportRestController labUnitImportExportRestController(
                LabUnitImportExportService importExportService, TestSectionService testSectionService) {
            LabUnitImportExportRestController controller = new LabUnitImportExportRestController();
            ReflectionTestUtils.setField(controller, "importExportService", importExportService);
            ReflectionTestUtils.setField(controller, "displayListService", mock(DisplayListService.class));
            ReflectionTestUtils.setField(controller, "testSectionService", testSectionService);
            return controller;
        }

        @Bean
        public LabUnitImportExportService labUnitImportExportService() {
            return mock(LabUnitImportExportService.class);
        }

        @Bean
        public TestSectionService testSectionService() {
            return mock(TestSectionService.class);
        }

        @Bean
        public UserModuleService userModuleService() {
            return mock(UserModuleService.class);
        }

        @Bean
        public PageBuilderService pageBuilderService() {
            return mock(PageBuilderService.class);
        }
    }
}
