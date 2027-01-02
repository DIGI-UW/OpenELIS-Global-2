package org.openelisglobal.compliance.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.compliance.controller.rest.dto.DashboardSummaryDTO;
import org.openelisglobal.compliance.controller.rest.dto.PagedExceedanceDTO;
import org.openelisglobal.compliance.service.ComplianceDashboardQueryService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class ComplianceDashboardRestControllerTest {

    @Mock
    private ComplianceDashboardQueryService dashboardService;

    @InjectMocks
    private ComplianceDashboardRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getExceedances_negativePage_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/rest/compliance/dashboard/exceedances").param("page", "-1"))
                .andExpect(status().isBadRequest());
        verifyZeroInteractions(dashboardService);
    }

    @Test
    public void getExceedances_zeroOrNegativeSize_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/rest/compliance/dashboard/exceedances").param("size", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/rest/compliance/dashboard/exceedances").param("size", "-5"))
                .andExpect(status().isBadRequest());
        verifyZeroInteractions(dashboardService);
    }

    @Test
    public void getExceedances_sizeAboveMax_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/rest/compliance/dashboard/exceedances").param("size",
                String.valueOf(ComplianceDashboardRestController.MAX_PAGE_SIZE + 1)))
                .andExpect(status().isBadRequest());
        verifyZeroInteractions(dashboardService);
    }

    @Test
    public void getExceedances_validParams_delegatesWithDefaults() throws Exception {
        when(dashboardService.getExceedances(isNull(), isNull(), any(LocalDate.class), any(LocalDate.class), eq(0),
                eq(20), eq("date"), eq("desc"))).thenReturn(new PagedExceedanceDTO());

        mockMvc.perform(get("/rest/compliance/dashboard/exceedances")).andExpect(status().isOk());

        verify(dashboardService).getExceedances(isNull(), isNull(), any(LocalDate.class), any(LocalDate.class), eq(0),
                eq(20), eq("date"), eq("desc"));
    }

    @Test
    public void getSummary_invertedDateRange_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/rest/compliance/dashboard/summary").param("startDate", "2027-02-01").param("endDate",
                "2027-01-01")).andExpect(status().isBadRequest());
        verifyZeroInteractions(dashboardService);
    }

    @Test
    public void getSummary_trimsAndFiltersBlankSiteIds() throws Exception {
        when(dashboardService.getSummary(eq(List.of("1", "2")), isNull(), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new DashboardSummaryDTO());

        mockMvc.perform(get("/rest/compliance/dashboard/summary").param("siteIds", " 1 , , 2 "))
                .andExpect(status().isOk());

        verify(dashboardService).getSummary(eq(List.of("1", "2")), isNull(), any(LocalDate.class),
                any(LocalDate.class));
    }

    @Test
    public void getSummary_onlyBlankSiteIds_passesNull() throws Exception {
        when(dashboardService.getSummary(isNull(), isNull(), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new DashboardSummaryDTO());

        mockMvc.perform(get("/rest/compliance/dashboard/summary").param("siteIds", " , , "))
                .andExpect(status().isOk());

        verify(dashboardService).getSummary(isNull(), isNull(), any(LocalDate.class), any(LocalDate.class));
    }

    @Test
    public void otherEndpoints_invertedDateRange_returnBadRequest() throws Exception {
        mockMvc.perform(
                get("/rest/compliance/dashboard/trend").param("startDate", "2027-02-01").param("endDate", "2027-01-01"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/rest/compliance/dashboard/sites/site-1/parameters").param("startDate", "2027-02-01")
                .param("endDate", "2027-01-01")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/rest/compliance/dashboard/sites/comparison").param("startDate", "2027-02-01")
                .param("endDate", "2027-01-01")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/rest/compliance/dashboard/exceedances").param("startDate", "2027-02-01").param("endDate",
                "2027-01-01")).andExpect(status().isBadRequest());
        verifyZeroInteractions(dashboardService);
    }
}
