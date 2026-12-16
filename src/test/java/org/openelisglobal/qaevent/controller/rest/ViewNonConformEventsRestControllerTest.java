package org.openelisglobal.qaevent.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.worker.NonConformingEventWorker;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class ViewNonConformEventsRestControllerTest {

    @Mock
    private NCEventService ncEventService;

    @Mock
    private NonConformingEventWorker nonConformingEventWorker;

    private ViewNonConformEventsRestController controller;

    @Captor
    private ArgumentCaptor<Map<String, Object>> searchParamsCaptor;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        controller = new ViewNonConformEventsRestController(nonConformingEventWorker);
        ReflectionTestUtils.setField(controller, "ncEventService", ncEventService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(ncEventService.getAllMatching(anyMap())).thenReturn(List.of());
    }

    @Test
    public void getNceNumber_withOnlyNceNumber_queriesByNceNumberWithoutLabOrderNumber() throws Exception {
        mockMvc.perform(get("/rest/viewNonConformEvents").param("nceNumber", "NCE-123")).andExpect(status().isOk())
                .andExpect(content().string("No results found for search criteria."));

        verify(ncEventService).getAllMatching(searchParamsCaptor.capture());
        assertEquals(Map.of("nceNumber", "NCE-123"), searchParamsCaptor.getValue());
    }

    @Test
    public void getNceNumber_withBlankLabNumberAndNceNumber_queriesByNceNumber() throws Exception {
        mockMvc.perform(get("/rest/viewNonConformEvents").param("labNumber", "   ").param("nceNumber", "NCE-456"))
                .andExpect(status().isOk()).andExpect(content().string("No results found for search criteria."));

        verify(ncEventService).getAllMatching(searchParamsCaptor.capture());
        assertEquals(Map.of("nceNumber", "NCE-456"), searchParamsCaptor.getValue());
    }

    @Test
    public void getNceNumber_withOnlyStatus_doesNotIncludeNullLabOrderNumber() throws Exception {
        mockMvc.perform(get("/rest/viewNonConformEvents").param("status", "Pending")).andExpect(status().isOk())
                .andExpect(content().string("No results found for search criteria."));

        verify(ncEventService).getAllMatching(searchParamsCaptor.capture());
        assertEquals(Map.of("status", "Pending"), searchParamsCaptor.getValue());
    }

    @Test
    public void getNceNumber_withLabNumberAndStatus_queriesByLabOrderNumberAndStatus() throws Exception {
        mockMvc.perform(get("/rest/viewNonConformEvents").param("labNumber", "LAB-789").param("status", "Pending"))
                .andExpect(status().isOk()).andExpect(content().string("No results found for search criteria."));

        verify(ncEventService).getAllMatching(searchParamsCaptor.capture());
        assertEquals(Map.of("labOrderNumber", "LAB-789", "status", "Pending"), searchParamsCaptor.getValue());
    }
}
