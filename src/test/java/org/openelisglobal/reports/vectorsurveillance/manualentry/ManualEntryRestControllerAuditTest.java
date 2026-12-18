package org.openelisglobal.reports.vectorsurveillance.manualentry;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.reports.vectorsurveillance.manualentry.controller.rest.ManualEntryRestController;
import org.openelisglobal.reports.vectorsurveillance.manualentry.service.ManualEntrySubmissionService;
import org.openelisglobal.reports.vectorsurveillance.manualentry.valueholder.ManualEntrySubmissionAudit;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class ManualEntryRestControllerAuditTest {

    private static final String AUDIT_URL = "/rest/reports/vector-surveillance/manual-entry/audit";

    @Mock
    private ManualEntrySubmissionService submissionService;
    @InjectMocks
    private ManualEntryRestController controller;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getAudit_returnsRowsForRequestedPeriod() throws Exception {
        LocalDate start = LocalDate.of(2026, 1, 5);
        LocalDate end = start.plusDays(6);
        ManualEntrySubmissionAudit audit = new ManualEntrySubmissionAudit();
        audit.setId(42);
        when(submissionService.getAudit(start, end)).thenReturn(List.of(audit));

        mockMvc.perform(get(AUDIT_URL).param("periodStart", start.toString()).param("periodEnd", end.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(42));
        verify(submissionService).getAudit(start, end);
    }

    @Test
    public void getAudit_passesNullForOmittedDates() throws Exception {
        when(submissionService.getAudit(null, null)).thenReturn(List.of());

        mockMvc.perform(get(AUDIT_URL)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        verify(submissionService).getAudit(null, null);
    }

    @Test
    public void getAudit_rejectsReversedPeriodBeforeCallingService() throws Exception {
        mockMvc.perform(get(AUDIT_URL).param("periodStart", "2026-01-11").param("periodEnd", "2026-01-05"))
                .andExpect(status().isBadRequest());
        verifyZeroInteractions(submissionService);
    }

    @Test
    public void getAudit_returnsInternalServerErrorOnServiceFailure() throws Exception {
        when(submissionService.getAudit(null, null)).thenThrow(new IllegalStateException("Audit lookup failed"));

        mockMvc.perform(get(AUDIT_URL)).andExpect(status().isInternalServerError());
    }
}
