package org.openelisglobal.analyzer.controller;

import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.service.AnalyzerLifecycleService;
import org.openelisglobal.analyzer.service.AnalyzerRequestException;
import org.openelisglobal.analyzer.service.BridgeAnalyzerConnectionException;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerLifecycleRestControllerTest {

    @Mock
    private AnalyzerLifecycleService lifecycleService;

    private MockMvc mockMvc;
    private MockHttpSession session;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new AnalyzerLifecycleRestController(lifecycleService)).build();
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(17);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, user);
    }

    @Test
    public void saysWhyTheBridgeCouldNotConfirmARetirement() throws Exception {
        doThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable")).when(lifecycleService)
                .retire("42", "17");

        mockMvc.perform(post("/rest/analyzer/analyzers/42/retire").session(session)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.messageKey").value("analyzer.bridge.connection.unreachable"));
    }

    @Test
    public void saysWhyTheBridgeCouldNotConfirmADeletion() throws Exception {
        doThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.notFound")).when(lifecycleService)
                .delete("42", "17");

        mockMvc.perform(delete("/rest/analyzer/analyzers/42").session(session)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.messageKey").value("analyzer.bridge.connection.notFound"));
    }

    @Test
    public void aRefusedRetirementStaysABadRequest() throws Exception {
        doThrow(new AnalyzerRequestException("analyzer.lifecycle.error.running",
                "Deactivate the analyzer before retiring it")).when(lifecycleService).retire("42", "17");

        mockMvc.perform(post("/rest/analyzer/analyzers/42/retire").session(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.lifecycle.error.running"));
    }
}
