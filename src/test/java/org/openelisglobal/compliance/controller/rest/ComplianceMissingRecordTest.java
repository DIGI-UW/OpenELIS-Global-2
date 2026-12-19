package org.openelisglobal.compliance.controller.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/**
 * OGC-1682: a request for a threshold or parameter group that no longer exists
 * answers 404 with a reason, and a group that still has thresholds is refused
 * with the reason the screens show.
 */
public class ComplianceMissingRecordTest extends BaseWebContextSensitiveTest {

    private static final String RANGE_IN_THE_TEST_GROUP = "{\"group\":{\"id\":\"30001\"},\"parameterCode\":\"PROBE\","
            + "\"displayName\":\"Probe\",\"thresholdType\":\"RANGE\",\"minValue\":1,\"maxValue\":2}";

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/compliance_standards.xml");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "N/A",
                List.of(new SimpleGrantedAuthority("ROLE_GLOBAL_ADMIN"))));
    }

    @Test
    public void deletingAThresholdThatIsGoneAnswersNotFoundWithAReason() throws Exception {
        mockMvc.perform(delete("/rest/compliance/thresholds/{id}", "99992")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }

    @Test
    public void updatingAThresholdThatIsGoneAnswersNotFound() throws Exception {
        mockMvc.perform(put("/rest/compliance/thresholds/{id}", "99993").contentType(MediaType.APPLICATION_JSON)
                .content(RANGE_IN_THE_TEST_GROUP)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }

    @Test
    public void deletingAParameterGroupThatIsGoneAnswersNotFound() throws Exception {
        mockMvc.perform(delete("/rest/compliance/standards/{id}/parameter-groups/{groupId}", "30001", "99991"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.recordNotFound()));
    }

    @Test
    public void deletingAParameterGroupThatHasThresholdsIsRefusedWithTheReason() throws Exception {
        mockMvc.perform(delete("/rest/compliance/standards/{id}/parameter-groups/{groupId}", "30001", "30001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.parameterGroupCannotDeleteWithThresholds()));
    }
}
