package org.openelisglobal.inventory.controller.rest;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.ObjectNotFoundException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class InventoryItemRestControllerNotFoundTest {

    @Mock
    private InventoryItemService inventoryItemService;

    @InjectMocks
    private InventoryItemRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getById_returnsOk_whenItemExists() throws Exception {
        InventoryItem item = new InventoryItem();
        item.setId(42L);
        item.setName("Reagent A");
        when(inventoryItemService.get(42L)).thenReturn(item);

        mockMvc.perform(get("/rest/inventory/items/42")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42)).andExpect(jsonPath("$.name").value("Reagent A"));
    }

    @Test
    public void getById_returnsNotFound_whenItemDoesNotExist() throws Exception {
        when(inventoryItemService.get(999L))
                .thenThrow(new ObjectNotFoundException(999L, InventoryItem.class.getName()));

        mockMvc.perform(get("/rest/inventory/items/999")).andExpect(status().isNotFound());
    }

    @Test
    public void getById_returnsBadRequest_whenIdIsNotNumeric() throws Exception {
        mockMvc.perform(get("/rest/inventory/items/not-a-number")).andExpect(status().isBadRequest());

        verify(inventoryItemService, never()).get(anyLong());
    }

    @Test
    public void update_returnsNotFound_whenItemDoesNotExist() throws Exception {
        when(inventoryItemService.get(999L))
                .thenThrow(new ObjectNotFoundException(999L, InventoryItem.class.getName()));

        mockMvc.perform(put("/rest/inventory/items/999").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Updated Item\"}")).andExpect(status().isNotFound());
    }

    @Test
    public void update_returnsBadRequest_whenIdIsNotNumeric() throws Exception {
        mockMvc.perform(put("/rest/inventory/items/not-a-number").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Updated Item\"}")).andExpect(status().isBadRequest());

        verify(inventoryItemService, never()).get(anyLong());
    }
}
