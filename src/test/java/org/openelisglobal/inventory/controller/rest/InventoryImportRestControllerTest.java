package org.openelisglobal.inventory.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.inventory.imports.InventoryImportPlan;
import org.openelisglobal.inventory.imports.InventoryImportPlan.Outcome;
import org.openelisglobal.inventory.imports.InventoryImportPlan.RowPlan;
import org.openelisglobal.inventory.imports.InventoryImportService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class InventoryImportRestControllerTest {

    private static final String TEMPLATE_URL = "/rest/inventory/import/template";
    private static final String PREVIEW_URL = "/rest/inventory/import/preview";
    private static final String APPLY_URL = "/rest/inventory/import/apply";

    private static final String CSV = "name,units\nMalaria RDT,tests\n";
    private static final String BLANK_CSV = " \n\t ";
    /** Written out so that a change to the controller's limit fails a test. */
    private static final int CHARACTER_LIMIT = 1_000_000;

    private static final String BLANK_MESSAGE = "No file contents were sent";
    private static final String TOO_LARGE_MESSAGE = "That file is too large to import";

    private static final int USER_ID = 42;

    @Mock
    private InventoryImportService inventoryImportService;

    @InjectMocks
    private InventoryImportRestController controller;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;
    private MockHttpSession session;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        UserSessionData userSessionData = new UserSessionData();
        userSessionData.setSytemUserId(USER_ID);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, userSessionData);
    }

    @Test
    public void template_returnsCsvAttachment() throws Exception {
        when(inventoryImportService.template()).thenReturn(CSV);

        mockMvc.perform(get(TEMPLATE_URL)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"inventory-items-template.csv\""))
                .andExpect(content().string(CSV));
    }

    @Test
    public void preview_returnsPlanWithoutApplying_whenCsvIsValid() throws Exception {
        when(inventoryImportService.preview(CSV)).thenReturn(plan());

        mockMvc.perform(postCsv(PREVIEW_URL, CSV)).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.skipped").value(1)).andExpect(jsonPath("$.rows[0].outcome").value("CREATE"))
                .andExpect(jsonPath("$.rows[1].reason").value("Units are required"));

        verify(inventoryImportService, never()).apply(anyString(), any());
    }

    @Test
    public void preview_returnsBadRequest_whenCsvIsBlank() throws Exception {
        assertRefused(PREVIEW_URL, BLANK_CSV, BLANK_MESSAGE);
    }

    @Test
    public void preview_returnsBadRequest_whenCsvIsMissing() throws Exception {
        assertRefused(PREVIEW_URL, null, BLANK_MESSAGE);
    }

    @Test
    public void preview_acceptsCsv_whenExactlyAtCharacterLimit() throws Exception {
        String csv = csvOfLength(CHARACTER_LIMIT);

        mockMvc.perform(postCsv(PREVIEW_URL, csv)).andExpect(status().isOk());

        verify(inventoryImportService).preview(csv);
    }

    @Test
    public void preview_returnsBadRequest_whenCsvExceedsCharacterLimit() throws Exception {
        assertRefused(PREVIEW_URL, csvOfLength(CHARACTER_LIMIT + 1), TOO_LARGE_MESSAGE);
    }

    @Test
    public void preview_returnsInternalServerError_whenServiceThrows() throws Exception {
        when(inventoryImportService.preview(CSV)).thenThrow(new IllegalStateException("preview failed"));

        mockMvc.perform(postCsv(PREVIEW_URL, CSV)).andExpect(status().isInternalServerError())
                .andExpect(content().string(""));
    }

    @Test
    public void apply_returnsPlanAndPassesSessionUser_whenCsvIsValid() throws Exception {
        when(inventoryImportService.apply(CSV, String.valueOf(USER_ID))).thenReturn(plan());

        mockMvc.perform(postCsv(APPLY_URL, CSV).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1)).andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.rows[0].outcome").value("CREATE"))
                .andExpect(jsonPath("$.rows[1].reason").value("Units are required"));

        verify(inventoryImportService).apply(CSV, String.valueOf(USER_ID));
    }

    @Test
    public void apply_returnsBadRequest_whenCsvIsBlank() throws Exception {
        assertRefused(APPLY_URL, BLANK_CSV, BLANK_MESSAGE);
    }

    @Test
    public void apply_returnsBadRequest_whenCsvIsMissing() throws Exception {
        assertRefused(APPLY_URL, null, BLANK_MESSAGE);
    }

    @Test
    public void apply_acceptsCsv_whenExactlyAtCharacterLimit() throws Exception {
        String csv = csvOfLength(CHARACTER_LIMIT);

        mockMvc.perform(postCsv(APPLY_URL, csv).session(session)).andExpect(status().isOk());

        verify(inventoryImportService).apply(csv, String.valueOf(USER_ID));
    }

    @Test
    public void apply_returnsBadRequest_whenCsvExceedsCharacterLimit() throws Exception {
        assertRefused(APPLY_URL, csvOfLength(CHARACTER_LIMIT + 1), TOO_LARGE_MESSAGE);
    }

    @Test
    public void apply_returnsInternalServerError_whenServiceThrows() throws Exception {
        when(inventoryImportService.apply(CSV, String.valueOf(USER_ID)))
                .thenThrow(new IllegalStateException("apply failed"));

        mockMvc.perform(postCsv(APPLY_URL, CSV).session(session)).andExpect(status().isInternalServerError())
                .andExpect(content().string(""));
    }

    private void assertRefused(String url, String csv, String message) throws Exception {
        mockMvc.perform(postCsv(url, csv).session(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(message));

        verifyZeroInteractions(inventoryImportService);
    }

    private MockHttpServletRequestBuilder postCsv(String url, String csv) throws Exception {
        return post(url).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Collections.singletonMap("csv", csv)));
    }

    private static String csvOfLength(int length) {
        return "a".repeat(length);
    }

    private static InventoryImportPlan plan() {
        return new InventoryImportPlan(1, 0, 0, 1, List.of(new RowPlan(2, "Malaria RDT", Outcome.CREATE, ""),
                new RowPlan(3, "Gloves", Outcome.SKIP, "Units are required")));
    }
}
