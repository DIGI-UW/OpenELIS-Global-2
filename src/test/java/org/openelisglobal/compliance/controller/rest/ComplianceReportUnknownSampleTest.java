package org.openelisglobal.compliance.controller.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;

/**
 * Exporting or reissuing the report of a sample that does not exist answers
 * 404, not 500.
 */
public class ComplianceReportUnknownSampleTest extends BaseWebContextSensitiveTest {

    @Test
    public void exportPdf_unknownSample_returns404() throws Exception {
        mockMvc.perform(post("/rest/complianceReport/exportPdf").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleId\":99997}")).andExpect(status().isNotFound());
    }

    @Test
    public void reissue_unknownSample_returns404() throws Exception {
        mockMvc.perform(post("/rest/complianceReport/reissue").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleId\":99997,\"reason\":\"Corrected units\"}")).andExpect(status().isNotFound());
    }
}
