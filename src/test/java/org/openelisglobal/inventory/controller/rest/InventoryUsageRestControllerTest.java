package org.openelisglobal.inventory.controller.rest;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.ObjectNotFoundException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.inventory.service.InventoryUsageService;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class InventoryUsageRestControllerTest {

    @Mock
    private InventoryUsageService usageService;

    @InjectMocks
    private InventoryUsageRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getById_returnsOk_whenUsageExists() throws Exception {
        InventoryUsage usage = new InventoryUsage();
        usage.setId(27L);
        when(usageService.get(27L)).thenReturn(usage);

        mockMvc.perform(get("/rest/inventory/usage/27")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(27));
    }

    @Test
    public void getById_returnsNotFound_whenUsageDoesNotExist() throws Exception {
        when(usageService.get(999L))
                .thenThrow(new ObjectNotFoundException(999L, InventoryUsage.class.getName()));

        mockMvc.perform(get("/rest/inventory/usage/999")).andExpect(status().isNotFound());
    }

    @Test
    public void getById_returnsBadRequest_whenIdIsNotNumeric() throws Exception {
        mockMvc.perform(get("/rest/inventory/usage/not-a-number")).andExpect(status().isBadRequest());

        verify(usageService, never()).get(anyLong());
    }
}
