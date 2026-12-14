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
import org.openelisglobal.compliance.service.ComplianceMessages;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

/**
 * A threshold id that does not exist answers 404 with the reason the screens
 * show, not 500 (#5301), on the compliance threshold endpoint and on the
 * per-test threshold endpoints. Updates and deletes need GLOBAL_ADMIN, so the
 * fixture signs in with it.
 */
@Rollback
@Transactional
public class ComplianceThresholdRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UNKNOWN_ID = "99997";

    private static final String RANGE_IN_THE_TEST_GROUP = "{\"group\":{\"id\":\"30001\"},\"parameterCode\":\"PROBE\","
            + "\"displayName\":\"Probe\",\"thresholdType\":\"RANGE\",\"minValue\":1,\"maxValue\":2}";

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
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
    public void getThreshold_unknownId_answersNotFoundWithAReason() throws Exception {
        mockMvc.perform(get("/rest/compliance/thresholds/" + UNKNOWN_ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }

    @Test
    public void getTestThreshold_unknownId_answersNotFoundWithAReason() throws Exception {
        mockMvc.perform(get("/rest/tests/1/compliance-thresholds/" + UNKNOWN_ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }

    @Test
    public void updateTestThreshold_unknownId_answersNotFoundWithAReason() throws Exception {
        mockMvc.perform(put("/rest/tests/1/compliance-thresholds/" + UNKNOWN_ID).contentType(MediaType.APPLICATION_JSON)
                .content(RANGE_IN_THE_TEST_GROUP)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }

    @Test
    public void deleteTestThreshold_unknownId_answersNotFoundWithAReason() throws Exception {
        mockMvc.perform(delete("/rest/tests/1/compliance-thresholds/" + UNKNOWN_ID)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }
}
