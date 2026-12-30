package org.openelisglobal.qc.controller;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.qc.service.QCAlertService;
import org.openelisglobal.qc.valueholder.QCAlert;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Controller-layer unit tests for {@link QCAlertRestController}.
 *
 * <p>
 * Verifies all 4 endpoints under {@code /rest/qc/alerts}: authenticated access,
 * unauthenticated {@code 401} responses, {@code unreadOnly} branching,
 * {@code 404} mapping, and {@code 500} error handling. Standalone MockMvc — no
 * Spring context, no DB.
 */
@RunWith(MockitoJUnitRunner.class)
public class QCAlertRestControllerTest {

    private static final int TEST_USER_ID = 42;

    @Mock
    private QCAlertService alertService;

    @InjectMocks
    private QCAlertRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    // ==================== GET /rest/qc/alerts ====================

    @Test
    public void getAlerts_unreadOnlyFalse_callsGetAlertsForUser() throws Exception {
        when(alertService.getAlertsForUser(TEST_USER_ID))
                .thenReturn(Arrays.asList(alert("alert-1", true), alert("alert-2", false)));

        mockMvc.perform(get("/rest/qc/alerts").param("unreadOnly", "false").session(sessionForUser(TEST_USER_ID)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("alert-1")).andExpect(jsonPath("$[1].id").value("alert-2"));

        verify(alertService).getAlertsForUser(TEST_USER_ID);
        verify(alertService, never()).getUnreadAlertsForUser(anyInt());
    }

    @Test
    public void getAlerts_unreadOnlyTrue_callsGetUnreadAlertsForUser() throws Exception {
        when(alertService.getUnreadAlertsForUser(TEST_USER_ID))
                .thenReturn(Collections.singletonList(alert("alert-2", false)));

        mockMvc.perform(get("/rest/qc/alerts").param("unreadOnly", "true").session(sessionForUser(TEST_USER_ID)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("alert-2")).andExpect(jsonPath("$[0].readStatus").value(false));

        verify(alertService).getUnreadAlertsForUser(TEST_USER_ID);
        verify(alertService, never()).getAlertsForUser(anyInt());
    }

    @Test
    public void getAlerts_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/rest/qc/alerts")).andExpect(status().isUnauthorized())
                .andExpect(content().string("User not authenticated"));

        verifyZeroInteractions(alertService);
    }

    @Test
    public void getAlerts_serviceException_returns500() throws Exception {
        when(alertService.getAlertsForUser(TEST_USER_ID)).thenThrow(new RuntimeException("boom"));

        mockMvc.perform(get("/rest/qc/alerts").session(sessionForUser(TEST_USER_ID)))
                .andExpect(status().isInternalServerError());
    }

    // ==================== GET /rest/qc/alerts/count/unread ====================

    @Test
    public void getUnreadCount_authenticated_returns200WithCount() throws Exception {
        when(alertService.getUnreadAlertCount(TEST_USER_ID)).thenReturn(5);

        mockMvc.perform(get("/rest/qc/alerts/count/unread").session(sessionForUser(TEST_USER_ID)))
                .andExpect(status().isOk()).andExpect(content().string("5"));

        verify(alertService).getUnreadAlertCount(TEST_USER_ID);
    }

    @Test
    public void getUnreadCount_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/rest/qc/alerts/count/unread")).andExpect(status().isUnauthorized())
                .andExpect(content().string("User not authenticated"));

        verifyZeroInteractions(alertService);
    }

    @Test
    public void getUnreadCount_serviceException_returns500() throws Exception {
        when(alertService.getUnreadAlertCount(TEST_USER_ID)).thenThrow(new RuntimeException("boom"));

        mockMvc.perform(get("/rest/qc/alerts/count/unread").session(sessionForUser(TEST_USER_ID)))
                .andExpect(status().isInternalServerError());
    }

    // ==================== PUT /rest/qc/alerts/{id}/read ====================

    @Test
    public void markAsRead_whenFound_returns200() throws Exception {
        when(alertService.markAsRead("alert-1")).thenReturn(alert("alert-1", true));

        mockMvc.perform(put("/rest/qc/alerts/alert-1/read")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("alert-1")).andExpect(jsonPath("$.readStatus").value(true));

        verify(alertService).markAsRead("alert-1");
    }

    @Test
    public void markAsRead_whenNull_returns404() throws Exception {
        when(alertService.markAsRead("missing")).thenReturn(null);

        mockMvc.perform(put("/rest/qc/alerts/missing/read")).andExpect(status().isNotFound());
    }

    @Test
    public void markAsRead_serviceException_returns500() throws Exception {
        when(alertService.markAsRead("alert-1")).thenThrow(new RuntimeException("boom"));

        mockMvc.perform(put("/rest/qc/alerts/alert-1/read")).andExpect(status().isInternalServerError());
    }

    // ==================== PUT /rest/qc/alerts/read ====================

    @Test
    public void markMultipleAsRead_returns200WithUpdatedCount() throws Exception {
        List<String> ids = Arrays.asList("alert-1", "alert-2");
        when(alertService.markMultipleAsRead(ids)).thenReturn(2);

        mockMvc.perform(put("/rest/qc/alerts/read").contentType(MediaType.APPLICATION_JSON)
                .content("[\"alert-1\",\"alert-2\"]")).andExpect(status().isOk()).andExpect(content().string("2"));

        verify(alertService).markMultipleAsRead(ids);
    }

    @Test
    public void markMultipleAsRead_serviceException_returns500() throws Exception {
        when(alertService.markMultipleAsRead(Arrays.asList("alert-1", "alert-2")))
                .thenThrow(new RuntimeException("boom"));

        mockMvc.perform(put("/rest/qc/alerts/read").contentType(MediaType.APPLICATION_JSON)
                .content("[\"alert-1\",\"alert-2\"]")).andExpect(status().isInternalServerError());
    }

    // ==================== helpers ====================

    private MockHttpSession sessionForUser(int userId) {
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(userId);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return session;
    }

    private QCAlert alert(String id, boolean readStatus) {
        QCAlert alert = new QCAlert();
        alert.setId(id);
        alert.setReadStatus(readStatus);
        return alert;
    }
}
