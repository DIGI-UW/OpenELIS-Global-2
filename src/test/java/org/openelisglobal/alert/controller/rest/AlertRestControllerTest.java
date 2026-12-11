package org.openelisglobal.alert.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.alert.valueholder.Alert;
import org.openelisglobal.alert.valueholder.AlertSeverity;
import org.openelisglobal.alert.valueholder.AlertType;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

public class AlertRestControllerTest extends BaseWebContextSensitiveTest {

    @Autowired
    private AlertService alertService;

    @PersistenceContext
    private EntityManager entityManager;

    private MockHttpSession session;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/alert_flow_integration.xml");
        session = buildAuthenticatedSession();
    }

    private MockHttpSession buildAuthenticatedSession() {
        UserDetails userDetails = User.withUsername("admin").password("N/A").authorities("ROLE_ADMIN").build();
        SecurityContext sc = new SecurityContextImpl();
        sc.setAuthentication(new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));

        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);

        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, sc);
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return httpSession;
    }

    @Test
    @Transactional
    @Rollback
    public void getAlertById_shouldReturnPersistedAlert() throws Exception {
        String message = "Temperature threshold violated";
        Alert alert = alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 101L, AlertSeverity.CRITICAL,
                message, "{}");
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/alerts/{id}", alert.getId()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alert.getId()))
                .andExpect(jsonPath("$.alertType").value("FREEZER_TEMPERATURE"))
                .andExpect(jsonPath("$.alertEntityType").value("Freezer"))
                .andExpect(jsonPath("$.alertEntityId").value(101)).andExpect(jsonPath("$.severity").value("CRITICAL"))
                .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.message").value(message));
    }

    @Test
    @Transactional
    @Rollback
    public void getAlertById_withUnknownId_shouldReturn404() throws Exception {
        mockMvc.perform(get("/rest/alerts/{id}", -1).session(session)).andExpect(status().isNotFound());
    }

    @Test
    @Transactional
    @Rollback
    public void countActiveAlerts_shouldCountOnlyOpenAndAcknowledgedAlertsForTheEntity() throws Exception {
        alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 101L, AlertSeverity.CRITICAL,
                "Temperature threshold violated", "{}");
        Alert acknowledged = alertService.createAlert(AlertType.FREEZER_HUMIDITY, "Freezer", 101L,
                AlertSeverity.CRITICAL, "Humidity threshold violated", "{}");
        alertService.acknowledgeAlert(acknowledged.getId(), 1, "Humidity is being checked");
        Alert resolved = alertService.createAlert(AlertType.FREEZER_OFFLINE, "Freezer", 101L, AlertSeverity.CRITICAL,
                "Freezer offline", "{}");
        alertService.resolveAlert(resolved.getId(), 1, "Connection restored");
        alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 102L, AlertSeverity.CRITICAL,
                "Another freezer exceeded its threshold", "{}");
        alertService.createAlert(AlertType.CRITICAL_RESULT, "ANALYSIS", 101L, AlertSeverity.CRITICAL,
                "Critical result awaiting notification", "{}");
        entityManager.flush();

        mockMvc.perform(
                get("/rest/alerts/count").param("entityType", "Freezer").param("entityId", "101").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(2));
    }

    @Test
    public void acknowledgeAlert_shouldPersistTheNotesFromTheRequestBody() throws Exception {
        Alert alert = alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 100L, AlertSeverity.CRITICAL,
                "Temperature threshold violated", "{}");
        String notes = "Door was left ajar during restock; monitoring for the next hour";

        mockMvc.perform(put("/rest/alerts/" + alert.getId() + "/acknowledge").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"" + notes + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.acknowledgmentNotes").value(notes));

        assertEquals("Acknowledgment notes must survive on the alert row", notes,
                alertService.get(alert.getId()).getAcknowledgmentNotes());
    }

    @Test
    public void acknowledgeAlert_onAnAcknowledgedAlert_shouldBeRefusedAndKeepTheFirstNote() throws Exception {
        Alert alert = alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 100L, AlertSeverity.CRITICAL,
                "Temperature threshold violated", "{}");
        mockMvc.perform(put("/rest/alerts/" + alert.getId() + "/acknowledge").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"first note\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/rest/alerts/" + alert.getId() + "/acknowledge").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isConflict());

        assertEquals("first note", alertService.get(alert.getId()).getAcknowledgmentNotes());
    }

    @Test
    public void getAlerts_withEntityTypeAndNoEntityId_shouldNotLeakOtherEntityTypes() throws Exception {
        Alert freezerAlert = alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 100L,
                AlertSeverity.CRITICAL, "Temperature threshold violated", "{}");
        Alert analysisAlert = alertService.createAlert(AlertType.CRITICAL_RESULT, "ANALYSIS", 777L,
                AlertSeverity.CRITICAL, "Critical result awaiting notification", "{}");

        mockMvc.perform(get("/rest/alerts").param("entityType", "Freezer").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + freezerAlert.getId() + ")]").exists())
                .andExpect(jsonPath("$[?(@.id == " + analysisAlert.getId() + ")]").doesNotExist());
    }

    @Test
    public void deleteAlert_withUnknownId_shouldReturn404() throws Exception {
        mockMvc.perform(delete("/rest/alerts/99999").session(session)).andExpect(status().isNotFound());
    }

    /**
     * The 204 is not the assertion: Clear has to leave the alert out of the list
     * the dashboard reloads from.
     */
    @Test
    public void deleteAlert_shouldRemoveTheAlertFromTheListTheDashboardReloads() throws Exception {
        Alert alert = alertService.createAlert(AlertType.FREEZER_TEMPERATURE, "Freezer", 100L, AlertSeverity.CRITICAL,
                "Temperature threshold violated", "{}");

        mockMvc.perform(delete("/rest/alerts/" + alert.getId()).session(session)).andExpect(status().isNoContent());

        mockMvc.perform(get("/rest/alerts").param("entityType", "Freezer").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + alert.getId() + ")]").doesNotExist());
    }
}
