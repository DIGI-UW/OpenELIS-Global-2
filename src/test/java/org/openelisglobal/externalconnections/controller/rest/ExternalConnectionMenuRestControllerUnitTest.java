package org.openelisglobal.externalconnections.controller.rest;

import static org.mockito.Mockito.verifyZeroInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.externalconnections.service.ExternalConnectionService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class ExternalConnectionMenuRestControllerUnitTest {

    @Mock
    private ExternalConnectionService externalConnectionService;

    @InjectMocks
    private ExternalConnectionMenuRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void deactivateWithoutId_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/rest/DeactivateExternalConnection"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("No ID provided."));

        verifyZeroInteractions(externalConnectionService);
    }

    @Test
    public void deactivateWithEmptyOrBlankId_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/rest/DeactivateExternalConnection").param("ID", ""))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("No ID provided."));
        mockMvc.perform(post("/rest/DeactivateExternalConnection").param("ID", "  "))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("No ID provided."));

        verifyZeroInteractions(externalConnectionService);
    }

    @Test
    public void deactivateWithInvalidOrBlankId_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/rest/DeactivateExternalConnection").param("ID", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid ID provided."));
        mockMvc.perform(post("/rest/DeactivateExternalConnection").param("ID", "1, "))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid ID provided."));
        mockMvc.perform(post("/rest/DeactivateExternalConnection").param("ID", "1,"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid ID provided."));

        verifyZeroInteractions(externalConnectionService);
    }

    @Test
    public void showMenuWithInvalidPaging_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/rest/ExternalConnectionMenu").param("paging", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid menu parameter."));

        verifyZeroInteractions(externalConnectionService);
    }

    @Test
    public void showMenuWithBlankStartingRecord_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/rest/ExternalConnectionMenu").param("startingRecNo", "  "))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid menu parameter."));
        mockMvc.perform(get("/rest/ExternalConnectionMenu").param("startingRecNo", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid menu parameter."));

        verifyZeroInteractions(externalConnectionService);
    }
}
