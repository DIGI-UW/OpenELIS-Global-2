package org.openelisglobal.eqa.controller.rest;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.eqa.service.EQALabPerformanceService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class EQALabPerformanceRestControllerTest {

    @Mock
    private EQALabPerformanceService labPerformanceService;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        EQALabPerformanceRestController controller = new EQALabPerformanceRestController(labPerformanceService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void labPerformance_returnsServicePayloadAsJson() throws Exception {
        Map<String, Object> payload = Map.of("coverage", Map.of("activeSchemes", 2), "recentCycles", List.of());
        when(labPerformanceService.getLabPerformance()).thenReturn(payload);

        mockMvc.perform(get("/rest/eqa/lab-performance")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.coverage.activeSchemes").value(2))
                .andExpect(jsonPath("$.recentCycles").isArray()).andExpect(jsonPath("$.recentCycles").isEmpty());

        verify(labPerformanceService, times(1)).getLabPerformance();
    }

    @Test
    public void openNceCount_returnsWrappedOpenCountAsJson() throws Exception {
        when(labPerformanceService.countOpenEqaNces()).thenReturn(3);

        mockMvc.perform(get("/rest/eqa/lab-performance/open-nce-count")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.open").value(3));

        verify(labPerformanceService, times(1)).countOpenEqaNces();
    }

    @Test
    public void openNceCount_whenZero_returnsZero() throws Exception {
        when(labPerformanceService.countOpenEqaNces()).thenReturn(0);

        mockMvc.perform(get("/rest/eqa/lab-performance/open-nce-count")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.open").value(0));

        verify(labPerformanceService, times(1)).countOpenEqaNces();
    }
}
