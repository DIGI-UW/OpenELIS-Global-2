package org.openelisglobal.common.management.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.PlanRow;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.SkippedTest;
import org.openelisglobal.common.management.labunit.LabUnitImportExportService;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.test.service.TestSectionService;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class LabUnitImportExportRestControllerTest {

    @Mock
    private LabUnitImportExportService importExportService;
    @Mock
    private DisplayListService displayListService;
    @Mock
    private TestSectionService testSectionService;

    @InjectMocks
    private LabUnitImportExportRestController controller;

    private MockMvc mockMvc;
    private MockHttpSession session;

    @Before
    public void setUp() {
        // Mirror AppConfig.extendMessageConverters: Jackson is registered ahead of
        // ByteArrayHttpMessageConverter so any ResponseEntity<byte[]> JSON response
        // would be serialized as a quoted base64 string.
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(new MappingJackson2HttpMessageConverter(), new ByteArrayHttpMessageConverter())
                .build();
        session = new MockHttpSession();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(7);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
    }

    @Test
    public void export_jsonWithTests_returnsAttachment() throws Exception {
        when(importExportService.exportJson("with_tests"))
                .thenReturn("{\"format\":\"openelis-lab-units\",\"labUnits\":[]}");

        MvcResult result = mockMvc
                .perform(get("/rest/lab-units-management/export").param("format", "json").param("scope", "with_tests"))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"lab-units-with_tests.json\""))
                .andExpect(jsonPath("$.format").value("openelis-lab-units")).andReturn();

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue("Expected raw JSON object rather than quoted base64 string, got: " + body,
                body.stripLeading().startsWith("{"));
        JsonNode root = new ObjectMapper().readTree(body);
        assertTrue(root.isObject());
        assertEquals("openelis-lab-units", root.get("format").asText());
        assertTrue(root.get("labUnits").isArray());
    }

    @Test
    public void export_csvConfig_returnsCsvAttachment() throws Exception {
        when(importExportService.exportCsv("config")).thenReturn("name,description,domain\nHematology,Blood,CLINICAL\n");

        mockMvc.perform(get("/rest/lab-units-management/export").param("format", "csv").param("scope", "config"))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"lab-units-config.csv\""));
    }

    @Test
    public void export_invalidFormatOrScope_returns422() throws Exception {
        mockMvc.perform(get("/rest/lab-units-management/export").param("format", "xml").param("scope", "config"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.error").isString());

        mockMvc.perform(get("/rest/lab-units-management/export").param("format", "json").param("scope", "invalid"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.error").isString());
    }

    @Test
    public void preview_returnsNonAppliedPlanWithSkippedTests() throws Exception {
        ImportPlan plan = new ImportPlan("both", false, Map.of("new", 1, "skippedTests", 1),
                List.of(new PlanRow(1, "Chemistry", "CLINICAL", "new", null, null, List.of(), List.of("Glucose"),
                        List.of(new SkippedTest("Ghost", "Test not found")))),
                List.of());
        when(importExportService.preview(any(), eq("units.json"), eq("both"))).thenReturn(plan);

        MockMultipartFile file = new MockMultipartFile("file", "units.json", MediaType.APPLICATION_JSON_VALUE,
                "{}".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/rest/lab-units-management/import/preview").file(file).param("mode", "both"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.applied").value(false))
                .andExpect(jsonPath("$.mode").value("both")).andExpect(jsonPath("$.counts.new").value(1))
                .andExpect(jsonPath("$.counts.skippedTests").value(1))
                .andExpect(jsonPath("$.rows[0].skippedTests[0].name").value("Ghost"));
    }

    @Test
    public void apply_invokesServiceAndRefreshesDisplayLists() throws Exception {
        ImportPlan plan = new ImportPlan("create_only", true, Map.of("new", 1),
                List.of(new PlanRow(1, "Chemistry", "CLINICAL", "new", "55", null, List.of(), List.of(), List.of())),
                List.of());
        when(importExportService.apply(any(), eq("units.json"), eq("create_only"), eq("7"))).thenReturn(plan);

        MockMultipartFile file = new MockMultipartFile("file", "units.json", MediaType.APPLICATION_JSON_VALUE,
                "{}".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/rest/lab-units-management/import/apply").file(file).param("mode", "create_only")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.applied").value(true))
                .andExpect(jsonPath("$.mode").value("create_only")).andExpect(jsonPath("$.counts.new").value(1));

        verify(displayListService).refreshList(DisplayListService.ListType.TEST_SECTION_ACTIVE);
        verify(displayListService).refreshList(DisplayListService.ListType.TEST_SECTION_INACTIVE);
        verify(displayListService).refreshList(DisplayListService.ListType.TEST_SECTION_BY_NAME);
        verify(testSectionService).refreshNames();
    }
}
