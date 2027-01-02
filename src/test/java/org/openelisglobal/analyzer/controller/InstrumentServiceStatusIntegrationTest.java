package org.openelisglobal.analyzer.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analyzer.InstrumentSeedRows;
import org.openelisglobal.analyzer.service.AnalyzerLifecycleService;
import org.openelisglobal.analyzer.service.AnalyzerMaintenanceService;
import org.openelisglobal.analyzer.service.InstrumentServiceStatusService;
import org.openelisglobal.analyzer.service.InstrumentStatusSummary;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1015 slice 3: required checks and service status. A Global Administrator
 * requires checks of an instrument, an overdue or never-done check that takes
 * it out of service does so with its reason, a person with Validation rights
 * takes it out by hand with a note and returns it, every change of status is
 * logged, and the out-of-service alert follows the status, through the real
 * controllers, services, Liquibase tables and database, with Spring Security's
 * CSRF and role checks on.
 */
public class InstrumentServiceStatusIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String BALANCE = "990261";
    private static final String PIPETTE = "990262";
    private static final String RETIRED = "990263";
    private static final String TECH = "990271";
    private static final String VALIDATOR = "990272";
    private static final String ADMIN_USER = TEST_SYS_USER_ID;
    private static final String BASE = "/rest/analyzer/service-status";
    private static final String MAINTENANCE = "/rest/analyzer/maintenance";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AnnotationConfigWebApplicationContext securityContext;
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private InstrumentServiceStatusService serviceStatusService;

    @Autowired
    private AnalyzerLifecycleService lifecycleService;

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        InstrumentServiceStatusRestController instrumentServiceStatusRestController(ApplicationContext context) {
            return context.getParent().getBean(InstrumentServiceStatusRestController.class);
        }

        @Bean
        AnalyzerMaintenanceRestController analyzerMaintenanceRestController(ApplicationContext context) {
            return context.getParent().getBean(AnalyzerMaintenanceRestController.class);
        }

        @Bean
        AnalyzerInstanceRestController analyzerInstanceRestController(ApplicationContext context) {
            return context.getParent().getBean(AnalyzerInstanceRestController.class);
        }

        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
            return http.build();
        }
    }

    @Before
    public void setUp() throws Exception {
        super.setUp();
        securityContext = new AnnotationConfigWebApplicationContext();
        securityContext.setParent(webApplicationContext);
        securityContext.setServletContext(webApplicationContext.getServletContext());
        securityContext.register(TestConfig.class);
        securityContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(securityContext).apply(springSecurity()).build();
        jdbc = new JdbcTemplate(dataSource);
        ensureAuditSystemUser();
        InstrumentSeedRows.ensureInstrumentKinds(jdbc);
        InstrumentSeedRows.ensureMaintenanceTypes(jdbc);
        removeFixtures();
        insertUser(TECH, "ss.tech", "Tech", "Maina");
        insertUser(VALIDATOR, "ss.validator", "Valentine", "Kiptoo");
        insertInstrument(BALANCE, "SS Balance B-21", "INACTIVE", "BALANCE");
        insertInstrument(PIPETTE, "SS Pipette P-31", "INACTIVE", "PIPETTE");
        insertInstrument(RETIRED, "SS Old centrifuge", "RETIRED", "CENTRIFUGE");
    }

    @After
    public void tearDown() throws Exception {
        removeFixtures();
        if (securityContext != null) {
            securityContext.close();
        }
    }

    @Test
    public void anInstrumentWithoutChecksIsInServiceAndARetiredOneHasNoStatus() throws Exception {
        JsonNode balance = readStatus(BALANCE, "RESULTS");
        assertEquals("SS Balance B-21", balance.path("name").asText());
        assertEquals("IN_SERVICE", balance.path("status").asText());
        assertEquals(0, balance.path("reasons").size());
        assertEquals(0, balance.path("checks").size());
        assertTrue(absent(balance.path("manualRemoval")));

        JsonNode retired = readStatus(RETIRED, "VALIDATION");
        assertTrue(retired.path("retired").asBoolean());
        assertTrue(absent(retired.path("status")));

        mockMvc.perform(get(BASE + "/{id}", BALANCE).with(user("clerk").roles("RECEPTION")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/{id}", "999999").with(user("v").roles("VALIDATION")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.service.error.instrumentUnknown"));
    }

    @Test
    public void aRequiredCertificateCheckNeverDoneTakesItOutUntilACertifiedCalibrationIsLogged() throws Exception {
        Map<String, Object> check = check("CALIBRATION", "CERTIFICATE", null, null, true);
        mockMvc.perform(as(post(BASE + "/{id}/checks", BALANCE), TECH, "RESULTS").content(write(check)))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(post(BASE + "/{id}/checks", BALANCE), VALIDATOR, "VALIDATION").content(write(check)))
                .andExpect(status().isForbidden());
        assertEquals(0, count("SELECT count(*) FROM clinlims.analyzer_required_check WHERE analyzer_id = " + BALANCE));

        JsonNode added = json(
                mockMvc.perform(as(post(BASE + "/{id}/checks", BALANCE), ADMIN_USER, "ADMIN").content(write(check)))
                        .andExpect(status().isCreated()).andReturn());
        assertEquals("OUT_OF_SERVICE", added.path("status").asText());
        JsonNode reason = added.path("reasons").get(0);
        assertEquals("neverDone", reason.path("code").asText());
        assertEquals(LocalDate.now().toString(), reason.path("date").asText());
        assertEquals("Calibration", reason.path("eventTypeLabel").asText());
        JsonNode checkRow = added.path("checks").get(0);
        String checkId = checkRow.path("id").asText();
        assertEquals("NEVER_DONE", checkRow.path("state").asText());
        assertEquals("CERTIFICATE", checkRow.path("dueBy").asText());
        assertTrue(checkRow.path("outOfServiceWhenOverdue").asBoolean());
        assertEquals(1, auditRows("analyzer_required_check", checkId, "I"));

        List<Map<String, Object>> changes = changes(BALANCE);
        assertEquals(1, changes.size());
        assertEquals("IN_SERVICE", changes.get(0).get("previous_status"));
        assertEquals("OUT_OF_SERVICE", changes.get(0).get("status"));
        assertEquals("Required check added: Calibration", changes.get(0).get("cause"));
        assertEquals("Calibration has never been done (required since " + LocalDate.now() + ")",
                changes.get(0).get("reasons"));
        assertEquals(ADMIN_USER, String.valueOf(changes.get(0).get("changed_by_user_id")));

        Map<String, Object> alert = outOfServiceAlert(BALANCE);
        assertEquals("CRITICAL", alert.get("severity"));
        assertEquals("SS Balance B-21 is out of service: Calibration has never been done (required since "
                + LocalDate.now() + ")", alert.get("message"));
        assertEquals("CRITICAL", dueAlertSeverity(BALANCE, "CALIBRATION"));

        expectRefused(as(post(BASE + "/{id}/checks", BALANCE), ADMIN_USER, "ADMIN").content(write(check)),
                "analyzer.check.error.duplicate");

        Map<String, Object> noCertificate = event(BALANCE, "CALIBRATION", LocalDate.now(), "COMPLETED");
        expectRefused(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(write(noCertificate)),
                "validation.analyzer.maintenance.certificateRequired");
        Map<String, Object> inProgress = event(BALANCE, "CALIBRATION", LocalDate.now(), "IN_PROGRESS");
        mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(write(inProgress)))
                .andExpect(status().isCreated());
        JsonNode sentAway = readStatus(BALANCE, "RESULTS");
        assertEquals("checkInProgress", sentAway.path("reasons").get(0).path("code").asText());
        assertEquals("neverDone", sentAway.path("reasons").get(1).path("code").asText());
        assertEquals(1, changes(BALANCE).size());
        Map<String, Object> updated = outOfServiceAlert(BALANCE);
        assertEquals("The alert is updated in place", alert.get("id"), updated.get("id"));
        assertTrue(updated.get("message").toString().contains("Calibration in progress since " + LocalDate.now()));

        Map<String, Object> certified = event(BALANCE, "CALIBRATION", LocalDate.now(), "COMPLETED");
        certified.put("certificateNumber", "KEBS-SS-0001");
        certified.put("nextDueDate", LocalDate.now().plusYears(1).toString());
        mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(write(certified)))
                .andExpect(status().isCreated());

        JsonNode back = readStatus(BALANCE, "RESULTS");
        assertEquals("IN_SERVICE", back.path("status").asText());
        assertEquals("CURRENT", back.path("checks").get(0).path("state").asText());
        assertEquals(LocalDate.now().plusYears(1).toString(), back.path("checks").get(0).path("nextDueDate").asText());
        changes = changes(BALANCE);
        assertEquals(2, changes.size());
        assertEquals("OUT_OF_SERVICE", changes.get(1).get("previous_status"));
        assertEquals("IN_SERVICE", changes.get(1).get("status"));
        assertTrue(changes.get(1).get("cause").toString().startsWith("Maintenance event"));
        assertNull(outOfServiceAlert(BALANCE));
        assertEquals("Resolved automatically: back in service", jdbc.queryForObject(
                "SELECT resolution_notes FROM clinlims.alert WHERE id = ?", String.class, alert.get("id")));
        assertNull(dueAlertSeverity(BALANCE, "CALIBRATION"));

        InstrumentStatusSummary summary = serviceStatusService.summaries(LocalDate.now()).get(BALANCE);
        assertEquals("IN_SERVICE", summary.status());
        assertEquals(LocalDate.now().plusYears(1).toString(), summary.nextDueDate());
        assertEquals("Calibration", summary.lastMaintenanceEventType());

        serviceStatusService.refresh(Set.of(), LocalDate.now().plusYears(1).plusDays(1), ADMIN_USER,
                "Scheduled recalculation");
        changes = changes(BALANCE);
        assertEquals(3, changes.size());
        assertEquals("Scheduled recalculation", changes.get(2).get("cause"));
        assertEquals("Calibration certificate KEBS-SS-0001 expired " + LocalDate.now().plusYears(1).plusDays(1),
                changes.get(2).get("reasons"));

        JsonNode deactivated = json(mockMvc
                .perform(as(post(BASE + "/{id}/checks/{checkId}/deactivate", BALANCE, checkId), ADMIN_USER, "ADMIN"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, deactivated.path("checks").size());
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_required_check WHERE id = CAST(? AS numeric)"
                + " AND NOT active AND deactivated_by_user_id = " + ADMIN_USER, checkId));
        assertTrue(auditRows("analyzer_required_check", checkId, "U") >= 1);
        expectRefused(as(post(BASE + "/{id}/checks/{checkId}/deactivate", BALANCE, checkId), ADMIN_USER, "ADMIN"),
                "analyzer.check.error.inactive");
    }

    @Test
    public void anIntervalCheckIsValidatedEditedAndDueFromItsFirstDueDate() throws Exception {
        expectRefused(
                as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN")
                        .content(write(check("SERVICE", "INTERVAL", null, "MONTHS", false))),
                "analyzer.check.error.intervalRequired");
        expectRefused(
                as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN")
                        .content(write(check("SERVICE", "INTERVAL", 0, "MONTHS", false))),
                "analyzer.check.error.intervalRequired");
        expectRefused(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN")
                .content(write(check(null, "INTERVAL", 6, "MONTHS", false))), "analyzer.check.error.typeRequired");
        Map<String, Object> badDate = check("SERVICE", "INTERVAL", 6, "MONTHS", false);
        badDate.put("firstDueDate", "01/02/2027");
        expectRefused(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(write(badDate)),
                "analyzer.check.error.dateInvalid");
        expectRefused(as(post(BASE + "/{id}/checks", RETIRED), ADMIN_USER, "ADMIN")
                .content(write(check("SERVICE", "INTERVAL", 6, "MONTHS", false))), "analyzer.service.error.retired");

        Map<String, Object> service = check("SERVICE", "INTERVAL", 6, "MONTHS", true);
        service.put("firstDueDate", LocalDate.now().plusDays(20).toString());
        JsonNode added = json(
                mockMvc.perform(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(write(service)))
                        .andExpect(status().isCreated()).andReturn());
        assertEquals("IN_SERVICE", added.path("status").asText());
        JsonNode row = added.path("checks").get(0);
        String checkId = row.path("id").asText();
        assertEquals("CURRENT", row.path("state").asText());
        assertEquals(LocalDate.now().plusDays(20).toString(), row.path("nextDueDate").asText());
        assertTrue(changes(PIPETTE).isEmpty());
        assertNull(dueAlertSeverity(PIPETTE, "SERVICE"));

        service.put("firstDueDate", LocalDate.now().plusDays(3).toString());
        service.put("intervalValue", 30);
        service.put("intervalUnit", "DAYS");
        mockMvc.perform(
                as(put(BASE + "/{id}/checks/{checkId}", PIPETTE, checkId), TECH, "RESULTS").content(write(service)))
                .andExpect(status().isForbidden());
        JsonNode edited = json(mockMvc.perform(
                as(put(BASE + "/{id}/checks/{checkId}", PIPETTE, checkId), ADMIN_USER, "ADMIN").content(write(service)))
                .andExpect(status().isOk()).andReturn());
        assertEquals("DUE_SOON", edited.path("checks").get(0).path("state").asText());
        assertEquals(30, edited.path("checks").get(0).path("intervalValue").asInt());
        assertEquals("WARNING", dueAlertSeverity(PIPETTE, "SERVICE"));
        assertTrue(auditRows("analyzer_required_check", checkId, "U") >= 1);

        service.put("firstDueDate", LocalDate.now().minusDays(1).toString());
        JsonNode overdue = json(mockMvc.perform(
                as(put(BASE + "/{id}/checks/{checkId}", PIPETTE, checkId), ADMIN_USER, "ADMIN").content(write(service)))
                .andExpect(status().isOk()).andReturn());
        assertEquals("OUT_OF_SERVICE", overdue.path("status").asText());
        assertEquals("checkOverdue", overdue.path("reasons").get(0).path("code").asText());
        assertEquals(LocalDate.now().toString(), overdue.path("reasons").get(0).path("date").asText());
        assertEquals("CRITICAL", dueAlertSeverity(PIPETTE, "SERVICE"));

        mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS")
                .content(write(event(PIPETTE, "SERVICE", LocalDate.now().minusDays(10), "COMPLETED"))))
                .andExpect(status().isCreated());
        JsonNode serviced = readStatus(PIPETTE, "VALIDATION");
        assertEquals("IN_SERVICE", serviced.path("status").asText());
        assertEquals(LocalDate.now().plusDays(20).toString(),
                serviced.path("checks").get(0).path("nextDueDate").asText());
        assertNull(dueAlertSeverity(PIPETTE, "SERVICE"));
    }

    @Test
    public void everyInstrumentsStatusIsListedForTheResultsEntryInstrumentField() throws Exception {
        mockMvc.perform(as(post(BASE + "/{id}/take-out", PIPETTE), VALIDATOR, "VALIDATION").content(note("Leaking")))
                .andExpect(status().isOk());

        JsonNode list = json(
                mockMvc.perform(get(BASE).with(user("u").roles("RESULTS"))).andExpect(status().isOk()).andReturn());
        JsonNode balance = summaryOf(list, BALANCE);
        assertEquals("IN_SERVICE", balance.path("status").asText());
        assertEquals(0, balance.path("reasonCount").asInt());
        JsonNode pipette = summaryOf(list, PIPETTE);
        assertEquals("OUT_OF_SERVICE", pipette.path("status").asText());
        assertEquals(1, pipette.path("reasonCount").asInt());
        assertEquals("manual", pipette.path("firstReason").path("code").asText());
        assertEquals("Leaking", pipette.path("firstReason").path("note").asText());
        assertTrue(absent(summaryOf(list, RETIRED).path("status")));

        mockMvc.perform(get(BASE).with(user("v").roles("VALIDATION"))).andExpect(status().isOk());
        mockMvc.perform(get(BASE).with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());
    }

    @Test
    public void takenOutByHandWithANoteAndReturnedWhileAChecksKeepsItOut() throws Exception {
        mockMvc.perform(as(post(BASE + "/{id}/take-out", BALANCE), TECH, "RESULTS").content(note("Display cracked")))
                .andExpect(status().isForbidden());
        expectRefused(as(post(BASE + "/{id}/take-out", BALANCE), VALIDATOR, "VALIDATION").content(note("   ")),
                "analyzer.service.error.noteRequired");
        mockMvc.perform(
                as(post(BASE + "/{id}/take-out", BALANCE), VALIDATOR, "VALIDATION").content(note("x".repeat(1001))))
                .andExpect(status().isBadRequest());
        assertEquals(0, count("SELECT count(*) FROM clinlims.analyzer_service_removal WHERE analyzer_id = " + BALANCE));

        JsonNode out = json(mockMvc.perform(as(post(BASE + "/{id}/take-out", BALANCE), VALIDATOR, "VALIDATION")
                .content(note("  Display cracked  "))).andExpect(status().isOk()).andReturn());
        assertEquals("OUT_OF_SERVICE", out.path("status").asText());
        JsonNode reason = out.path("reasons").get(0);
        assertEquals("manual", reason.path("code").asText());
        assertEquals("Valentine Kiptoo", reason.path("userName").asText());
        assertEquals("Display cracked", reason.path("note").asText());
        assertEquals("Display cracked", out.path("manualRemoval").path("note").asText());
        assertEquals(1, count(
                "SELECT count(*) FROM clinlims.note n JOIN clinlims.reference_tables r ON r.id = n.reference_table"
                        + " WHERE lower(r.name) = 'analyzer' AND n.reference_id = " + BALANCE
                        + " AND n.subject = 'Out of service' AND n.text = 'Display cracked' AND n.sys_user_id = "
                        + VALIDATOR));
        String removalId = jdbc.queryForObject("SELECT CAST(id AS varchar) FROM clinlims.analyzer_service_removal"
                + " WHERE analyzer_id = " + BALANCE + " AND returned_at IS NULL AND taken_out_by_user_id = " + VALIDATOR
                + " AND note_id IS NOT NULL", String.class);
        assertEquals(1, auditRows("analyzer_service_removal", removalId, "I"));
        List<Map<String, Object>> changes = changes(BALANCE);
        assertEquals(1, changes.size());
        assertEquals("Taken out of service by Valentine Kiptoo", changes.get(0).get("cause"));
        Map<String, Object> alert = outOfServiceAlert(BALANCE);
        assertTrue(alert.get("message").toString().endsWith(": Display cracked"));

        expectRefused(as(post(BASE + "/{id}/take-out", BALANCE), ADMIN_USER, "ADMIN").content(note("Again")),
                "analyzer.service.error.alreadyOut");
        expectRefused(as(post(BASE + "/{id}/take-out", RETIRED), ADMIN_USER, "ADMIN").content(note("Old")),
                "analyzer.service.error.retired");

        mockMvc.perform(as(post(BASE + "/{id}/checks", BALANCE), ADMIN_USER, "ADMIN")
                .content(write(check("INSPECTION", "INTERVAL", 1, "MONTHS", true)))).andExpect(status().isCreated());
        assertEquals("The status did not change", 1, changes(BALANCE).size());
        assertEquals(alert.get("id"), outOfServiceAlert(BALANCE).get("id"));

        mockMvc.perform(as(post(BASE + "/{id}/return", BALANCE), TECH, "RESULTS")).andExpect(status().isForbidden());
        JsonNode stillOut = json(
                mockMvc.perform(as(post(BASE + "/{id}/return", BALANCE), VALIDATOR, "VALIDATION").content("{}"))
                        .andExpect(status().isOk()).andReturn());
        assertEquals("OUT_OF_SERVICE", stillOut.path("status").asText());
        assertTrue(absent(stillOut.path("manualRemoval")));
        assertEquals(1, stillOut.path("reasons").size());
        assertEquals("neverDone", stillOut.path("reasons").get(0).path("code").asText());
        assertEquals(1,
                count("SELECT count(*) FROM clinlims.analyzer_service_removal WHERE id = CAST(? AS numeric)"
                        + " AND returned_by_user_id = " + VALIDATOR
                        + " AND returned_at IS NOT NULL AND return_note_id IS NULL", removalId));
        assertEquals(1, auditRows("analyzer_service_removal", removalId, "U"));
        assertEquals(1, changes(BALANCE).size());
        assertFalse(outOfServiceAlert(BALANCE).get("message").toString().contains("Display cracked"));

        expectRefused(as(post(BASE + "/{id}/return", BALANCE), VALIDATOR, "VALIDATION").content("{}"),
                "analyzer.service.error.notOut");

        mockMvc.perform(as(post(BASE + "/{id}/take-out", PIPETTE), ADMIN_USER, "ADMIN").content(note("Leaking")))
                .andExpect(status().isOk());
        JsonNode returned = json(mockMvc
                .perform(as(post(BASE + "/{id}/return", PIPETTE), ADMIN_USER, "ADMIN").content(note("Seal replaced")))
                .andExpect(status().isOk()).andReturn());
        assertEquals("IN_SERVICE", returned.path("status").asText());
        assertEquals(1, count("SELECT count(*) FROM clinlims.note WHERE reference_id = " + PIPETTE
                + " AND subject = 'Returned to service' AND text = 'Seal replaced'"));
        changes = changes(PIPETTE);
        assertEquals(2, changes.size());
        assertEquals("Returned to service by " + userName(ADMIN_USER), changes.get(1).get("cause"));
        assertNull(outOfServiceAlert(PIPETTE));
    }

    @Test
    public void retiringAnInstrumentResolvesItsOutOfServiceAlert() throws Exception {
        mockMvc.perform(as(post(BASE + "/{id}/take-out", PIPETTE), VALIDATOR, "VALIDATION").content(note("Leaking")))
                .andExpect(status().isOk());
        Map<String, Object> alert = outOfServiceAlert(PIPETTE);
        assertNotNull(alert);

        lifecycleService.retire(PIPETTE, ADMIN_USER);

        assertNull(outOfServiceAlert(PIPETTE));
        assertEquals("Resolved automatically: the instrument is retired", jdbc.queryForObject(
                "SELECT resolution_notes FROM clinlims.alert WHERE id = ?", String.class, alert.get("id")));
        assertTrue(absent(readStatus(PIPETTE, "RESULTS").path("status")));

        lifecycleService.restore(PIPETTE, ADMIN_USER);

        assertEquals("OUT_OF_SERVICE", readStatus(PIPETTE, "RESULTS").path("status").asText());
        assertNotNull(outOfServiceAlert(PIPETTE));
    }

    @Test
    public void aDueAlertEndedByDeactivatingItsCheckOrRetiringTheInstrumentSaysSo() throws Exception {
        Map<String, Object> service = check("SERVICE", "INTERVAL", 6, "MONTHS", false);
        service.put("firstDueDate", LocalDate.now().plusDays(3).toString());
        String serviceId = json(
                mockMvc.perform(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(write(service)))
                        .andExpect(status().isCreated()).andReturn())
                .path("checks").get(0).path("id").asText();
        Map<String, Object> inspection = check("INSPECTION", "INTERVAL", 6, "MONTHS", false);
        inspection.put("firstDueDate", LocalDate.now().plusDays(4).toString());
        mockMvc.perform(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(write(inspection)))
                .andExpect(status().isCreated());
        assertEquals("WARNING", dueAlertSeverity(PIPETTE, "SERVICE"));
        assertEquals("WARNING", dueAlertSeverity(PIPETTE, "INSPECTION"));

        mockMvc.perform(as(post(BASE + "/{id}/checks/{checkId}/deactivate", PIPETTE, serviceId), ADMIN_USER, "ADMIN"))
                .andExpect(status().isOk());
        assertNull(dueAlertSeverity(PIPETTE, "SERVICE"));
        assertEquals("Resolved automatically: no longer scheduled", dueAlertResolution(PIPETTE, "SERVICE"));
        assertEquals("WARNING", dueAlertSeverity(PIPETTE, "INSPECTION"));

        lifecycleService.retire(PIPETTE, ADMIN_USER);

        assertNull(dueAlertSeverity(PIPETTE, "INSPECTION"));
        assertEquals("Resolved automatically: the instrument is retired", dueAlertResolution(PIPETTE, "INSPECTION"));
    }

    @Test
    public void theInstrumentsListCarriesTheComputedStatusAndFiltersByIt() throws Exception {
        mockMvc.perform(as(post(BASE + "/{id}/take-out", BALANCE), VALIDATOR, "VALIDATION").content(note("Drifting")))
                .andExpect(status().isOk());

        JsonNode out = json(mockMvc.perform(
                get("/rest/analyzer/analyzers").param("serviceStatus", "OUT_OF_SERVICE").with(user("a").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn()).path("analyzers");
        List<String> outIds = ids(out);
        assertTrue(outIds.contains(BALANCE));
        assertFalse(outIds.contains(PIPETTE));
        JsonNode balance = byId(out, BALANCE);
        assertEquals("OUT_OF_SERVICE", balance.path("serviceStatus").asText());
        assertEquals(1, balance.path("serviceReasonCount").asInt());
        assertEquals("manual", balance.path("serviceReason").path("code").asText());

        List<String> inIds = ids(json(mockMvc.perform(
                get("/rest/analyzer/analyzers").param("serviceStatus", "IN_SERVICE").with(user("a").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn()).path("analyzers"));
        assertTrue(inIds.contains(PIPETTE));
        assertFalse(inIds.contains(BALANCE));
    }

    @Test
    public void aCorrectionOfACorrectionKeepsReplacingTheFirstEventWhenTheOneBetweenIsArchived() throws Exception {
        LocalDate today = LocalDate.now();
        Map<String, Object> service = check("SERVICE", "INTERVAL", 6, "MONTHS", true);
        service.put("firstDueDate", today.minusDays(1).toString());
        mockMvc.perform(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(write(service)))
                .andExpect(status().isCreated());
        String firstId = json(mockMvc
                .perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS")
                        .content(write(event(PIPETTE, "SERVICE", today.minusDays(10), "COMPLETED"))))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();
        assertEquals("IN_SERVICE", readStatus(PIPETTE, "VALIDATION").path("status").asText());

        Map<String, Object> between = event(PIPETTE, "SERVICE", today.minusDays(400), "COMPLETED");
        between.put("correctsEventId", firstId);
        String betweenId = json(
                mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(write(between)))
                        .andExpect(status().isCreated()).andReturn())
                .path("id").asText();
        Map<String, Object> last = event(PIPETTE, "SERVICE", today.minusDays(300), "COMPLETED");
        last.put("correctsEventId", betweenId);
        mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(write(last)))
                .andExpect(status().isCreated());
        assertEquals("OUT_OF_SERVICE", readStatus(PIPETTE, "VALIDATION").path("status").asText());

        mockMvc.perform(as(post(MAINTENANCE + "/events/{id}/archive", betweenId), TECH, "RESULTS"))
                .andExpect(status().isOk());

        JsonNode status = readStatus(PIPETTE, "VALIDATION");
        assertEquals("OUT_OF_SERVICE", status.path("status").asText());
        assertEquals("checkOverdue", status.path("reasons").get(0).path("code").asText());
        assertEquals(today.minusDays(300).plusMonths(6).toString(),
                status.path("checks").get(0).path("nextDueDate").asText());
        assertEquals("CRITICAL", dueAlertSeverity(PIPETTE, "SERVICE"));
    }

    @Test
    public void eventsSavedAtTheSameMomentRecordOneStatusChangeAndOpenOneAlert() throws Exception {
        Map<String, Object> inspection = check("INSPECTION", "INTERVAL", 6, "MONTHS", true);
        inspection.put("firstDueDate", LocalDate.now().plusMonths(2).toString());
        mockMvc.perform(as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(write(inspection)))
                .andExpect(status().isCreated());
        assertEquals(0, changes(PIPETTE).size());

        String content = write(event(PIPETTE, "INSPECTION", LocalDate.now(), "IN_PROGRESS"));
        int requests = 4;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> codes = new ArrayList<>();
        try {
            List<Future<Integer>> sent = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                sent.add(pool.submit(() -> {
                    start.await();
                    return mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(content))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> response : sent) {
                codes.add(response.get(120, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(List.of(201, 201, 201, 201), codes);
        assertEquals(1, changes(PIPETTE).size());
        assertEquals(1, count("SELECT count(*) FROM clinlims.alert WHERE alert_type = 'INSTRUMENT_OUT_OF_SERVICE'"
                + " AND alert_entity_ref = ? AND status = 'OPEN'", PIPETTE));
    }

    @Test
    public void theLastMaintenanceIsTheCorrectionNotTheEventItReplaced() throws Exception {
        LocalDate today = LocalDate.now();
        String firstId = json(mockMvc
                .perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS")
                        .content(write(event(PIPETTE, "SERVICE", today.minusDays(2), "COMPLETED"))))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();
        assertEquals(today.minusDays(2).toString(),
                serviceStatusService.summaries(today).get(PIPETTE).lastMaintenanceDate());

        Map<String, Object> correction = event(PIPETTE, "SERVICE", today.minusDays(25), "COMPLETED");
        correction.put("correctsEventId", firstId);
        mockMvc.perform(as(post(MAINTENANCE + "/events"), TECH, "RESULTS").content(write(correction)))
                .andExpect(status().isCreated());

        InstrumentStatusSummary summary = serviceStatusService.summaries(today).get(PIPETTE);
        assertEquals(today.minusDays(25).toString(), summary.lastMaintenanceDate());
    }

    @Test
    public void simultaneousTakeOutsReturnsAndNewChecksGetOneSuccessAndARefusalByName() throws Exception {
        List<String> takeOuts = race(4,
                () -> as(post(BASE + "/{id}/take-out", PIPETTE), VALIDATOR, "VALIDATION").content(note("Leaking")));
        assertEquals(List.of("200", "400 analyzer.service.error.alreadyOut", "400 analyzer.service.error.alreadyOut",
                "400 analyzer.service.error.alreadyOut"), takeOuts);
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_service_removal WHERE analyzer_id = " + PIPETTE));

        List<String> returns = race(4,
                () -> as(post(BASE + "/{id}/return", PIPETTE), VALIDATOR, "VALIDATION").content("{}"));
        assertEquals(List.of("200", "400 analyzer.service.error.notOut", "400 analyzer.service.error.notOut",
                "400 analyzer.service.error.notOut"), returns);
        assertEquals(2, changes(PIPETTE).size());

        String check = write(check("INSPECTION", "INTERVAL", 6, "MONTHS", false));
        List<String> added = race(4,
                () -> as(post(BASE + "/{id}/checks", PIPETTE), ADMIN_USER, "ADMIN").content(check));
        assertEquals(List.of("201", "400 analyzer.check.error.duplicate", "400 analyzer.check.error.duplicate",
                "400 analyzer.check.error.duplicate"), added);
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_required_check WHERE analyzer_id = " + PIPETTE));
    }

    /**
     * Sends the same request from several threads at once and answers each response
     * as its status, followed by the message key of a refusal, sorted.
     */
    private List<String> race(int requests, Callable<MockHttpServletRequestBuilder> request) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<String> answers = new ArrayList<>();
        try {
            List<Future<String>> sent = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                sent.add(pool.submit(() -> {
                    MockHttpServletRequestBuilder builder = request.call();
                    start.await();
                    MockHttpServletResponse response = mockMvc.perform(builder).andReturn().getResponse();
                    String key = response.getStatus() == 400
                            ? objectMapper.readTree(response.getContentAsString()).path("messageKey").asText()
                            : "";
                    return key.isEmpty() ? String.valueOf(response.getStatus()) : response.getStatus() + " " + key;
                }));
            }
            start.countDown();
            for (Future<String> answer : sent) {
                answers.add(answer.get(120, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        Collections.sort(answers);
        return answers;
    }

    private JsonNode readStatus(String analyzerId, String role) throws Exception {
        return json(mockMvc.perform(get(BASE + "/{id}", analyzerId).with(user("u").roles(role)))
                .andExpect(status().isOk()).andReturn());
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String userId,
            String... roles) {
        return request.with(user("u" + userId).roles(roles)).with(csrf())
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionUser(userId))
                .contentType(MediaType.APPLICATION_JSON);
    }

    private void expectRefused(MockHttpServletRequestBuilder request, String messageKey) throws Exception {
        mockMvc.perform(request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value(messageKey));
    }

    private Map<String, Object> check(String typeCode, String dueBy, Integer interval, String unit,
            boolean outOfServiceWhenOverdue) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventTypeId", typeCode == null ? null : typeId(typeCode));
        body.put("dueBy", dueBy);
        body.put("intervalValue", interval);
        body.put("intervalUnit", unit);
        body.put("outOfServiceWhenOverdue", outOfServiceWhenOverdue);
        body.put("verificationRequired", false);
        return body;
    }

    private Map<String, Object> event(String analyzerId, String typeCode, LocalDate performed, String outcome) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("analyzerId", analyzerId);
        body.put("eventTypeId", typeId(typeCode));
        body.put("performedDate", performed.toString());
        body.put("outcome", outcome);
        return body;
    }

    private String note(String text) throws Exception {
        return write(Map.of("note", text));
    }

    private List<Map<String, Object>> changes(String analyzerId) {
        return jdbc.queryForList("SELECT previous_status, status, reasons, cause, changed_by_user_id"
                + " FROM clinlims.analyzer_service_status_change WHERE analyzer_id = " + analyzerId + " ORDER BY id");
    }

    private Map<String, Object> outOfServiceAlert(String analyzerId) {
        List<Map<String, Object>> alerts = jdbc.queryForList(
                "SELECT id, severity, status, message FROM clinlims.alert"
                        + " WHERE alert_type = 'INSTRUMENT_OUT_OF_SERVICE' AND alert_entity_type = ?"
                        + " AND alert_entity_ref = ? AND status IN ('OPEN', 'ACKNOWLEDGED')",
                InstrumentServiceStatusService.OUT_OF_SERVICE_ALERT_ENTITY_TYPE, analyzerId);
        assertTrue("At most one outstanding out-of-service alert per instrument: " + alerts, alerts.size() <= 1);
        return alerts.isEmpty() ? null : alerts.get(0);
    }

    private String dueAlertSeverity(String analyzerId, String typeCode) {
        List<String> severities = jdbc.queryForList("SELECT severity FROM clinlims.alert"
                + " WHERE alert_type = 'EQUIPMENT_MAINTENANCE_DUE' AND alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND alert_entity_ref = ? AND status IN ('OPEN', 'ACKNOWLEDGED')", String.class,
                AnalyzerMaintenanceService.alertRef(analyzerId, typeId(typeCode)));
        assertTrue("At most one outstanding due alert: " + severities, severities.size() <= 1);
        return severities.isEmpty() ? null : severities.get(0);
    }

    private String dueAlertResolution(String analyzerId, String typeCode) {
        List<String> notes = jdbc.queryForList("SELECT resolution_notes FROM clinlims.alert"
                + " WHERE alert_type = 'EQUIPMENT_MAINTENANCE_DUE' AND alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND alert_entity_ref = ? AND status = 'RESOLVED' ORDER BY id DESC", String.class,
                AnalyzerMaintenanceService.alertRef(analyzerId, typeId(typeCode)));
        return notes.isEmpty() ? null : notes.get(0);
    }

    private int auditRows(String table, String id, String activity) {
        return count("SELECT count(*) FROM clinlims.history h JOIN clinlims.reference_tables r"
                + " ON r.id = h.reference_table WHERE lower(r.name) = ? AND h.reference_id = CAST(? AS numeric)"
                + " AND h.activity = ?", table, id, activity);
    }

    private static boolean absent(JsonNode node) {
        return node.isMissingNode() || node.isNull();
    }

    private static List<String> ids(JsonNode rows) {
        List<String> ids = new ArrayList<>();
        rows.forEach(row -> ids.add(row.path("id").asText()));
        return ids;
    }

    private static JsonNode summaryOf(JsonNode summaries, String analyzerId) {
        for (JsonNode summary : summaries) {
            if (analyzerId.equals(summary.path("analyzerId").asText())) {
                return summary;
            }
        }
        throw new AssertionError("No summary for " + analyzerId + " in " + summaries);
    }

    private static JsonNode byId(JsonNode rows, String id) {
        for (JsonNode row : rows) {
            if (id.equals(row.path("id").asText())) {
                return row;
            }
        }
        throw new AssertionError("No row " + id + " in " + rows);
    }

    private String userName(String id) {
        return jdbc.queryForObject("SELECT COALESCE(NULLIF(trim(concat(first_name, ' ', last_name)), ''), login_name)"
                + " FROM clinlims.system_user" + " WHERE id = " + id, String.class);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String write(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String typeId(String code) {
        return jdbc.queryForObject("SELECT CAST(d.id AS varchar) FROM clinlims.dictionary d"
                + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
                + " WHERE c.name = 'EQUIPMENT_MAINTENANCE_TYPE' AND d.local_abbrev = ?", String.class, code);
    }

    private String kindId(String code) {
        return jdbc.queryForObject("SELECT CAST(d.id AS varchar) FROM clinlims.dictionary d"
                + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
                + " WHERE c.name = 'INSTRUMENT_KIND' AND d.local_abbrev = ?", String.class, code);
    }

    private static UserSessionData sessionUser(String userId) {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(Integer.parseInt(userId));
        return sessionData;
    }

    private void insertUser(String id, String login, String firstName, String lastName) {
        jdbc.update("INSERT INTO clinlims.system_user (id, external_id, login_name, last_name, first_name, initials,"
                + " is_active, is_employee, lastupdated) VALUES (" + id + ", ?, ?, ?, ?, 'SS', 'Y', 'Y', now())", id,
                login, lastName, firstName);
    }

    private void insertInstrument(String id, String name, String status, String kind) {
        jdbc.update(
                "INSERT INTO clinlims.analyzer (id, name, is_active, status, sends_results, kind_id, last_updated)"
                        + " VALUES (" + id + ", ?, false, ?, false, CAST(? AS numeric), now())",
                name, status, kindId(kind));
    }

    private void removeFixtures() {
        String instruments = BALANCE + ", " + PIPETTE + ", " + RETIRED;
        jdbc.update("DELETE FROM clinlims.alert WHERE alert_entity_type = 'AnalyzerServiceStatus'"
                + " AND alert_entity_ref IN ('" + BALANCE + "', '" + PIPETTE + "', '" + RETIRED + "')");
        jdbc.update("DELETE FROM clinlims.alert WHERE alert_entity_type = 'AnalyzerMaintenanceDue' AND ("
                + "alert_entity_ref LIKE '" + BALANCE + "/%' OR alert_entity_ref LIKE '" + PIPETTE
                + "/%' OR alert_entity_ref LIKE '" + RETIRED + "/%')");
        jdbc.update("DELETE FROM clinlims.history WHERE reference_table IN (SELECT id FROM clinlims.reference_tables"
                + " WHERE lower(name) IN ('analyzer_required_check', 'analyzer_service_removal',"
                + " 'analyzer_service_status_change'))");
        jdbc.update("DELETE FROM clinlims.note WHERE reference_id IN (" + instruments
                + ") AND reference_table IN (SELECT id FROM clinlims.reference_tables WHERE lower(name) = 'analyzer')");
        jdbc.update("DELETE FROM clinlims.analyzer_service_status_change WHERE analyzer_id IN (" + instruments + ")");
        jdbc.update("DELETE FROM clinlims.analyzer_service_removal WHERE analyzer_id IN (" + instruments + ")");
        jdbc.update("DELETE FROM clinlims.analyzer_required_check WHERE analyzer_id IN (" + instruments + ")");
        jdbc.update("DELETE FROM clinlims.analyzer_maintenance_certificate WHERE event_id IN (SELECT id FROM"
                + " clinlims.analyzer_maintenance_event WHERE analyzer_id IN (" + instruments + "))");
        jdbc.update("UPDATE clinlims.analyzer_maintenance_event SET corrects_event_id = NULL WHERE analyzer_id IN ("
                + instruments + ")");
        jdbc.update("DELETE FROM clinlims.analyzer_maintenance_event WHERE analyzer_id IN (" + instruments + ")");
        jdbc.update("DELETE FROM clinlims.analyzer WHERE id IN (" + instruments + ")");
        String users = TECH + ", " + VALIDATOR;
        jdbc.update("DELETE FROM clinlims.history WHERE sys_user_id IN (" + users + ")");
        jdbc.update("UPDATE clinlims.alert SET resolved_by = NULL WHERE resolved_by IN (" + users + ")");
        jdbc.update("UPDATE clinlims.alert SET acknowledged_by = NULL WHERE acknowledged_by IN (" + users + ")");
        jdbc.update("DELETE FROM clinlims.system_user WHERE id IN (" + users + ")");
    }
}
