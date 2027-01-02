package org.openelisglobal.inventory.controller.rest;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LocalizedValidationException;
import org.openelisglobal.inventory.service.InventoryTagService;
import org.openelisglobal.inventory.service.InventoryTagService.TagSummary;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class InventoryTagRestControllerTest {

    @Mock
    private InventoryTagService inventoryTagService;

    @InjectMocks
    private InventoryTagRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getDirectory_returnsOkWithTagDirectory() throws Exception {
        List<TagSummary> directory = List.of(new TagSummary("Cartridge", 3L, true),
                new TagSummary("Retired", 1L, false));
        when(inventoryTagService.getDirectory()).thenReturn(directory);

        mockMvc.perform(get("/rest/inventory/tags")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].name").value("Cartridge"))
                .andExpect(jsonPath("$[0].itemCount").value(3)).andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[1].name").value("Retired")).andExpect(jsonPath("$[1].itemCount").value(1))
                .andExpect(jsonPath("$[1].active").value(false));

        verify(inventoryTagService).getDirectory();
    }

    @Test
    public void getDirectory_returnsOkWithEmptyList() throws Exception {
        when(inventoryTagService.getDirectory()).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/rest/inventory/tags")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        verify(inventoryTagService).getDirectory();
    }

    @Test
    public void getDirectory_returnsInternalServerError_whenServiceThrows() throws Exception {
        when(inventoryTagService.getDirectory()).thenThrow(new RuntimeException("boom"));

        mockMvc.perform(get("/rest/inventory/tags")).andExpect(status().isInternalServerError())
                .andExpect(content().string(""));

        verify(inventoryTagService).getDirectory();
    }

    @Test
    public void create_returnsCreatedWithTagSummary() throws Exception {
        when(inventoryTagService.createTag("Cartridge", "7")).thenReturn(new TagSummary("Cartridge", 0L, true));

        mockMvc.perform(post("/rest/inventory/tags").session(sessionWithUser(7)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Cartridge\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Cartridge")).andExpect(jsonPath("$.itemCount").value(0))
                .andExpect(jsonPath("$.active").value(true));

        verify(inventoryTagService).createTag("Cartridge", "7");
    }

    @Test
    public void create_returnsBadRequestWithErrorBody_whenValidationFails() throws Exception {
        when(inventoryTagService.createTag("   ", "7"))
                .thenThrow(new LocalizedValidationException("inventory.tag.error.blank", "Tag name is required"));

        mockMvc.perform(post("/rest/inventory/tags").session(sessionWithUser(7)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"   \"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Tag name is required"))
                .andExpect(jsonPath("$.errorCode").value("inventory.tag.error.blank"));

        verify(inventoryTagService).createTag("   ", "7");
    }

    @Test
    public void create_returnsInternalServerError_whenServiceThrows() throws Exception {
        when(inventoryTagService.createTag("Cartridge", "7")).thenThrow(new RuntimeException("boom"));

        mockMvc.perform(post("/rest/inventory/tags").session(sessionWithUser(7)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Cartridge\"}")).andExpect(status().isInternalServerError())
                .andExpect(content().string(""));

        verify(inventoryTagService).createTag("Cartridge", "7");
    }

    @Test
    public void deactivate_returnsOkWithUpdatedDirectory() throws Exception {
        List<TagSummary> directory = List.of(new TagSummary("Cartridge", 2L, false));
        when(inventoryTagService.getDirectory()).thenReturn(directory);

        mockMvc.perform(post("/rest/inventory/tags/deactivate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cartridge\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Cartridge"))
                .andExpect(jsonPath("$[0].itemCount").value(2)).andExpect(jsonPath("$[0].active").value(false));

        verify(inventoryTagService).setActive("Cartridge", false, "7");
        verify(inventoryTagService).getDirectory();
    }

    @Test
    public void deactivate_returnsBadRequest_whenNameIsBlank() throws Exception {
        mockMvc.perform(post("/rest/inventory/tags/deactivate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest()).andExpect(content().string(""));

        verifyZeroInteractions(inventoryTagService);
    }

    @Test
    public void deactivate_returnsBadRequest_whenNameIsNull() throws Exception {
        mockMvc.perform(post("/rest/inventory/tags/deactivate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":null}")).andExpect(status().isBadRequest())
                .andExpect(content().string(""));

        verifyZeroInteractions(inventoryTagService);
    }

    @Test
    public void deactivate_returnsInternalServerError_whenServiceThrows() throws Exception {
        doThrow(new RuntimeException("boom")).when(inventoryTagService).setActive("Cartridge", false, "7");

        mockMvc.perform(post("/rest/inventory/tags/deactivate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cartridge\"}"))
                .andExpect(status().isInternalServerError()).andExpect(content().string(""));

        verify(inventoryTagService).setActive("Cartridge", false, "7");
        verify(inventoryTagService, never()).getDirectory();
    }

    @Test
    public void activate_returnsOkWithUpdatedDirectory() throws Exception {
        List<TagSummary> directory = List.of(new TagSummary("Cartridge", 2L, true));
        when(inventoryTagService.getDirectory()).thenReturn(directory);

        mockMvc.perform(post("/rest/inventory/tags/activate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cartridge\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Cartridge"))
                .andExpect(jsonPath("$[0].itemCount").value(2)).andExpect(jsonPath("$[0].active").value(true));

        verify(inventoryTagService).setActive("Cartridge", true, "7");
        verify(inventoryTagService).getDirectory();
    }

    @Test
    public void activate_returnsBadRequest_whenNameIsBlank() throws Exception {
        mockMvc.perform(post("/rest/inventory/tags/activate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest()).andExpect(content().string(""));

        verifyZeroInteractions(inventoryTagService);
    }

    @Test
    public void activate_returnsBadRequest_whenNameIsNull() throws Exception {
        mockMvc.perform(post("/rest/inventory/tags/activate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":null}")).andExpect(status().isBadRequest())
                .andExpect(content().string(""));

        verifyZeroInteractions(inventoryTagService);
    }

    @Test
    public void activate_returnsInternalServerError_whenServiceThrows() throws Exception {
        doThrow(new RuntimeException("boom")).when(inventoryTagService).setActive("Cartridge", true, "7");

        mockMvc.perform(post("/rest/inventory/tags/activate").session(sessionWithUser(7))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cartridge\"}"))
                .andExpect(status().isInternalServerError()).andExpect(content().string(""));

        verify(inventoryTagService).setActive("Cartridge", true, "7");
        verify(inventoryTagService, never()).getDirectory();
    }

    private static MockHttpSession sessionWithUser(int userId) {
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(userId);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return session;
    }
}
