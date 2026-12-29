package org.openelisglobal.qc.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class QCAlertRestControllerTest {

    private static final int USER_ID = 42;

    @Mock
    private QCAlertService alertService;

    @InjectMocks
    private QCAlertRestController controller;

    private MockMvc mockMvc;
    private MockHttpSession authenticatedSession;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        authenticatedSession = new MockHttpSession();
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(USER_ID);
        authenticatedSession.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
    }

    private QCAlert buildAlert(String id, String alertType, boolean readStatus) {
        QCAlert alert = new QCAlert();
        alert.setId(id);
        alert.setAlertType(alertType);
        alert.setRecipientUserId(USER_ID);
        alert.setReadStatus(readStatus);
        return alert;
    }

    @Test
    public void getAlerts_defaultUnreadOnlyFalse_returnsAllUserAlerts() throws Exception {
        QCAlert alert1 = buildAlert("alert-1", "RULE_VIOLATION", false);
        QCAlert alert2 = buildAlert("alert-2", "WARNING", true);
        when(alertService.getAlertsForUser(USER_ID)).thenReturn(List.of(alert1, alert2));

        mockMvc.perform(get("/rest/qc/alerts").session(authenticatedSession)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value("alert-1"))
                .andExpect(jsonPath("$[1].id").value("alert-2"));

        verify(alertService).getAlertsForUser(USER_ID);
    }

    @Test
    public void getAlerts_unreadOnlyTrue_returnsUnreadUserAlerts() throws Exception {
        QCAlert unreadAlert = buildAlert("alert-1", "RULE_VIOLATION", false);
        when(alertService.getUnreadAlertsForUser(USER_ID)).thenReturn(List.of(unreadAlert));

        mockMvc.perform(get("/rest/qc/alerts").param("unreadOnly", "true").session(authenticatedSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("alert-1")).andExpect(jsonPath("$[0].readStatus").value(false));

        verify(alertService).getUnreadAlertsForUser(USER_ID);
    }

    private void runWithoutUserContext(ThrowingRunnable action) throws Exception {
        Object prevFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        when(mockFactory.getBean(any(Class.class))).thenThrow(new NoSuchBeanDefinitionException("UserContextHolder"));
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);
        try {
            action.run();
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "factory", prevFactory);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    public void getAlerts_unauthenticated_returnsUnauthorized() throws Exception {
        runWithoutUserContext(() -> mockMvc.perform(get("/rest/qc/alerts")).andExpect(status().isUnauthorized())
                .andExpect(content().string("User not authenticated")));

        verifyNoMoreInteractions(alertService);
    }

    @Test
    public void getAlerts_serviceThrows_returnsInternalServerError() throws Exception {
        when(alertService.getAlertsForUser(USER_ID)).thenThrow(new RuntimeException("DB error"));

        mockMvc.perform(get("/rest/qc/alerts").session(authenticatedSession))
                .andExpect(status().isInternalServerError());
    }

    @Test
    public void getUnreadCount_authenticated_returnsCount() throws Exception {
        when(alertService.getUnreadAlertCount(USER_ID)).thenReturn(5);

        mockMvc.perform(get("/rest/qc/alerts/count/unread").session(authenticatedSession))
                .andExpect(status().isOk())
                .andExpect(content().string("5"));

        verify(alertService).getUnreadAlertCount(USER_ID);
    }

    @Test
    public void getUnreadCount_unauthenticated_returnsUnauthorized() throws Exception {
        runWithoutUserContext(() -> mockMvc.perform(get("/rest/qc/alerts/count/unread"))
                .andExpect(status().isUnauthorized()).andExpect(content().string("User not authenticated")));

        verifyNoMoreInteractions(alertService);
    }

    @Test
    public void getUnreadCount_serviceThrows_returnsInternalServerError() throws Exception {
        when(alertService.getUnreadAlertCount(USER_ID)).thenThrow(new RuntimeException("DB error"));

        mockMvc.perform(get("/rest/qc/alerts/count/unread").session(authenticatedSession))
                .andExpect(status().isInternalServerError());
    }

    @Test
    public void markAsRead_found_returnsOkWithAlert() throws Exception {
        QCAlert updated = buildAlert("alert-1", "RULE_VIOLATION", true);
        when(alertService.markAsRead("alert-1")).thenReturn(updated);

        mockMvc.perform(put("/rest/qc/alerts/alert-1/read")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("alert-1")).andExpect(jsonPath("$.readStatus").value(true));

        verify(alertService).markAsRead("alert-1");
    }

    @Test
    public void markAsRead_notFound_returnsNotFound() throws Exception {
        when(alertService.markAsRead("missing-id")).thenReturn(null);

        mockMvc.perform(put("/rest/qc/alerts/missing-id/read"))
                .andExpect(status().isNotFound());

        verify(alertService).markAsRead("missing-id");
    }

    @Test
    public void markAsRead_serviceThrows_returnsInternalServerError() throws Exception {
        when(alertService.markAsRead("alert-1")).thenThrow(new RuntimeException("DB error"));

        mockMvc.perform(put("/rest/qc/alerts/alert-1/read"))
                .andExpect(status().isInternalServerError());
    }

    @Test
    public void markMultipleAsRead_validIds_returnsUpdatedCount() throws Exception {
        List<String> ids = List.of("alert-1", "alert-2");
        when(alertService.markMultipleAsRead(ids)).thenReturn(2);

        mockMvc.perform(put("/rest/qc/alerts/read").contentType(MediaType.APPLICATION_JSON)
                .content("[\"alert-1\",\"alert-2\"]")).andExpect(status().isOk()).andExpect(content().string("2"));

        verify(alertService).markMultipleAsRead(ids);
    }

    @Test
    public void markMultipleAsRead_serviceThrows_returnsInternalServerError() throws Exception {
        List<String> ids = List.of("alert-1");
        when(alertService.markMultipleAsRead(ids)).thenThrow(new RuntimeException("DB error"));

        mockMvc.perform(put("/rest/qc/alerts/read").contentType(MediaType.APPLICATION_JSON).content("[\"alert-1\"]"))
                .andExpect(status().isInternalServerError());
    }
}
