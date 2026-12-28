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
import org.openelisglobal.inventory.service.InventoryTransactionService;
import org.openelisglobal.inventory.valueholder.InventoryTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class InventoryTransactionRestControllerTest {

    @Mock
    private InventoryTransactionService transactionService;

    @InjectMocks
    private InventoryTransactionRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getById_returnsOk_whenTransactionExists() throws Exception {
        InventoryTransaction transaction = new InventoryTransaction();
        transaction.setId(15L);
        when(transactionService.get(15L)).thenReturn(transaction);

        mockMvc.perform(get("/rest/inventory/transactions/15")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(15));
    }

    @Test
    public void getById_returnsNotFound_whenTransactionDoesNotExist() throws Exception {
        when(transactionService.get(999L))
                .thenThrow(new ObjectNotFoundException(999L, InventoryTransaction.class.getName()));

        mockMvc.perform(get("/rest/inventory/transactions/999")).andExpect(status().isNotFound());
    }

    @Test
    public void getById_returnsBadRequest_whenIdIsNotNumeric() throws Exception {
        mockMvc.perform(get("/rest/inventory/transactions/not-a-number")).andExpect(status().isBadRequest());

        verify(transactionService, never()).get(anyLong());
    }
}
