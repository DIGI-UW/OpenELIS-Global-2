package org.openelisglobal.qaevent.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Collections;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.common.provider.query.NonConformingEventSearchProvider;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.servlet.validation.AjaxServlet;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.worker.NonConformingEventWorker;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestSectionService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class NonConformingEventSearchParametersTest {

    private Object originalFactory;
    private Object originalDisplayListService;
    private NCEventService ncEventService;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalDisplayListService = ReflectionTestUtils.getField(DisplayListService.class, "instance");

        ncEventService = mock(NCEventService.class);
        when(ncEventService.getAllMatching(anyMap())).thenReturn(Collections.emptyList());

        TestSectionService testSectionService = mock(TestSectionService.class);
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        when(factory.getBean(NCEventService.class)).thenReturn(ncEventService);
        when(factory.getBean(TestSectionService.class)).thenReturn(testSectionService);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        DisplayListService displayListService = mock(DisplayListService.class);
        when(displayListService.getList(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(DisplayListService.class, "instance", displayListService);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(DisplayListService.class, "instance", originalDisplayListService);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void viewNonConformEvents_deepLinkWithNceNumberOnly_doesNotQueryNullLabOrderNumber() throws Exception {
        ViewNonConformEventsRestController controller = new ViewNonConformEventsRestController(
                mock(NonConformingEventWorker.class));
        ReflectionTestUtils.setField(controller, "ncEventService", ncEventService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        mockMvc.perform(get("/rest/viewNonConformEvents").param("nceNumber", "NCE-2026-001"))
                .andExpect(status().isOk());

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(ncEventService).getAllMatching(captor.capture());
        Map<String, Object> params = captor.getValue();
        assertEquals(Map.of("nceNumber", "NCE-2026-001"), params);
        assertFalse(params.containsKey("labOrderNumber"));
        assertFalse(params.containsKey("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void viewNonConformEvents_statusOnly_omitsBlankOrNullIdentifiers() throws Exception {
        ViewNonConformEventsRestController controller = new ViewNonConformEventsRestController(
                mock(NonConformingEventWorker.class));
        ReflectionTestUtils.setField(controller, "ncEventService", ncEventService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        mockMvc.perform(get("/rest/viewNonConformEvents").param("status", "Pending")).andExpect(status().isOk());

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(ncEventService).getAllMatching(captor.capture());
        assertEquals(Map.of("status", "Pending"), captor.getValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void correctiveActionSearch_withNceNumberOnly_omitsNullLabNumberAndNullStatus() throws Exception {
        NonConformingEventsCorrectionActionRestController controller = new NonConformingEventsCorrectionActionRestController();
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        mockMvc.perform(get("/rest/nonconformingcorrectiveaction").param("nceNumber", "NCE-2026-002"))
                .andExpect(status().isOk());

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(ncEventService).getAllMatching(captor.capture());
        Map<String, Object> params = captor.getValue();
        assertEquals(Map.of("nceNumber", "NCE-2026-002"), params);
        assertFalse(params.containsKey("labOrderNumber"));
        assertFalse(params.containsKey("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void searchProvider_withNceNumberOnly_omitsNullLabNumberAndNullStatus() throws Exception {
        NonConformingEventSearchProvider provider = new NonConformingEventSearchProvider();
        provider.setServlet(mock(AjaxServlet.class));

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getParameter("labNumber")).thenReturn(null);
        when(request.getParameter("nceNumber")).thenReturn("NCE-2026-003");
        when(request.getParameter("status")).thenReturn(null);

        provider.processRequest(request, response);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(ncEventService).getAllMatching(captor.capture());
        Map<String, Object> params = captor.getValue();
        assertEquals(Map.of("nceNumber", "NCE-2026-003"), params);
        assertFalse(params.containsKey("labOrderNumber"));
        assertFalse(params.containsKey("status"));
    }
}
