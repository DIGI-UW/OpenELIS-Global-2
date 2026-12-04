package org.openelisglobal.compliance.controller.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

/** A threshold id that does not exist answers 404, not 500. */
@Rollback
@Transactional
public class ComplianceThresholdRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UNKNOWN_ID = "99997";

    private static final String THRESHOLD_JSON = "{\"parameterCode\":\"TEST_PARAM\",\"displayName\":\"Test Parameter\","
            + "\"thresholdType\":\"RANGE\",\"minValue\":5.0,\"maxValue\":10.0,\"units\":\"mg/L\"}";

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        // Updates and deletes need GLOBAL_ADMIN; the base fixture is ADMIN/RESULTS.
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken("admin", "N/A",
                        List.of(new SimpleGrantedAuthority("ROLE_GLOBAL_ADMIN"),
                                new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_RESULTS"))));
        executeDataSetWithStateManagement("testdata/compliance_standards.xml");
    }

    @Test
    public void getThreshold_existing_returns200() throws Exception {
        mockMvc.perform(get("/rest/compliance/thresholds/30001").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.parameterCode").value("TEST_PARAM"));
    }

    @Test
    public void getThreshold_unknownId_returns404() throws Exception {
        mockMvc.perform(get("/rest/compliance/thresholds/" + UNKNOWN_ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    public void updateThreshold_unknownId_returns404() throws Exception {
        mockMvc.perform(put("/rest/compliance/thresholds/" + UNKNOWN_ID).contentType(MediaType.APPLICATION_JSON)
                .content(THRESHOLD_JSON)).andExpect(status().isNotFound());
    }

    @Test
    public void deleteThreshold_unknownId_returns404() throws Exception {
        mockMvc.perform(delete("/rest/compliance/thresholds/" + UNKNOWN_ID)).andExpect(status().isNotFound());
    }

    @Test
    public void getTestThreshold_unknownId_returns404() throws Exception {
        mockMvc.perform(get("/rest/tests/1/compliance-thresholds/" + UNKNOWN_ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    public void updateTestThreshold_unknownId_returns404() throws Exception {
        mockMvc.perform(put("/rest/tests/1/compliance-thresholds/" + UNKNOWN_ID).contentType(MediaType.APPLICATION_JSON)
                .content(THRESHOLD_JSON)).andExpect(status().isNotFound());
    }

    @Test
    public void deleteTestThreshold_unknownId_returns404() throws Exception {
        mockMvc.perform(delete("/rest/tests/1/compliance-thresholds/" + UNKNOWN_ID)).andExpect(status().isNotFound());
    }
}
