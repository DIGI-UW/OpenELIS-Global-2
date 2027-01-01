package org.openelisglobal.analyzer.controller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import org.openelisglobal.analyzer.service.AnalyzerMaintenanceService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
 * OGC-1015 slice 2: the maintenance log. A tech logs a calibration with its
 * certificate, a second person verifies it, the verified event is locked,
 * events are archived and never deleted, and next due dates raise and resolve
 * the EQUIPMENT_MAINTENANCE_DUE alerts, through the real controller, service,
 * Liquibase seed and database, with Spring Security's CSRF and role checks on.
 */
public class AnalyzerMaintenanceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String BALANCE = "990161";
    private static final String RETIRED = "990162";
    private static final String TECH = "990171";
    private static final String VERIFIER = "990172";
    private static final String INACTIVE_USER = "990173";
    private static final String ADMIN_USER = TEST_SYS_USER_ID;
    private static final String BASE = "/rest/analyzer/maintenance";
    private static final byte[] PDF = "%PDF-1.4\n% OGC-1015 certificate\n".getBytes(StandardCharsets.US_ASCII);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AnnotationConfigWebApplicationContext securityContext;
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private AnalyzerMaintenanceService maintenanceService;

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        AnalyzerMaintenanceRestController analyzerMaintenanceRestController(ApplicationContext context) {
            return context.getParent().getBean(AnalyzerMaintenanceRestController.class);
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
        insertUser(TECH, "mt.tech", "Tech", "Maina", "Y");
        insertUser(VERIFIER, "mt.verifier", "Verifier", "Kiptoo", "Y");
        insertUser(INACTIVE_USER, "mt.gone", "Gone", "Former", "N");
        jdbc.update("INSERT INTO clinlims.analyzer (id, name, is_active, status, sends_results, kind_id, last_updated)"
                + " VALUES (" + BALANCE + ", 'MT Balance B-07', true, 'ACTIVE', false, CAST(? AS numeric), now())",
                kindId("BALANCE"));
        jdbc.update("INSERT INTO clinlims.analyzer (id, name, is_active, status, sends_results, kind_id, last_updated)"
                + " VALUES (" + RETIRED + ", 'MT Pipette P-09', false, 'RETIRED', false, CAST(? AS numeric), now())",
                kindId("PIPETTE"));
    }

    @After
    public void tearDown() throws Exception {
        removeFixtures();
        if (securityContext != null) {
            securityContext.close();
        }
    }

    @Test
    public void theEventTypesAreTheSeededDictionaryCategoryInSortOrder() throws Exception {
        JsonNode types = json(mockMvc.perform(get(BASE + "/event-types").with(user("tech").roles("RESULTS")))
                .andExpect(status().isOk()).andReturn());

        List<String> codes = new ArrayList<>();
        types.forEach(type -> codes.add(type.path("code").asText()));
        assertEquals(List.of("SERVICE", "CALIBRATION", "VERIFICATION", "PERFORMANCE_CHECK", "REPAIR", "INSPECTION",
                "CLEANING"), codes);
        mockMvc.perform(get(BASE + "/event-types").with(user("clerk").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void aCalibrationWithItsCertificateIsVerifiedByASecondPersonAndThenLocked() throws Exception {
        String nextYear = LocalDate.now().plusYears(1).toString();
        Map<String, Object> calibration = event(BALANCE, "CALIBRATION", LocalDate.now().minusDays(1), "COMPLETED");
        calibration.put("performedByUserId", TECH);
        calibration.put("vendor", "Kenya Bureau of Standards");
        calibration.put("certificateNumber", "KEBS-MC-27-0001");
        calibration.put("certificateIssuer", "Kenya Bureau of Standards");
        calibration.put("nextDueDate", nextYear);
        calibration.put("cost", 4800);
        calibration.put("downtimeHours", 1.5);
        JsonNode logged = json(mockMvc.perform(as(post(BASE + "/events"), TECH, "RESULTS").content(write(calibration)))
                .andExpect(status().isCreated()).andReturn());
        String id = logged.path("id").asText();

        assertEquals("MT Balance B-07", logged.path("analyzerName").asText());
        assertEquals("CALIBRATION", logged.path("eventTypeCode").asText());
        assertEquals("Tech Maina", logged.path("performedByName").asText());
        assertEquals("Tech Maina", logged.path("loggedByName").asText());
        assertFalse(logged.hasNonNull("verifiedByUserId"));
        assertEquals(1,
                count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                        + " AND logged_by_user_id = " + TECH + " AND certificate_number = 'KEBS-MC-27-0001'"
                        + " AND next_due_date = CAST(? AS date) AND cost = 4800", id, nextYear));
        assertEquals(1, auditRows(id, "I"));

        JsonNode attached = json(mockMvc.perform(upload(id, "KEBS-MC-27-0001.pdf", "application/pdf", PDF, TECH))
                .andExpect(status().isOk()).andReturn());
        assertEquals("KEBS-MC-27-0001.pdf", attached.path("certificateFileName").asText());
        MvcResult inline = mockMvc
                .perform(get(BASE + "/events/{id}/certificate", id).with(user("v").roles("VALIDATION")))
                .andExpect(status().isOk()).andReturn();
        assertArrayEquals(PDF, inline.getResponse().getContentAsByteArray());
        assertEquals("application/pdf", inline.getResponse().getContentType());
        assertTrue(inline.getResponse().getHeader("Content-Disposition").startsWith("inline"));
        MvcResult saved = mockMvc.perform(get(BASE + "/events/{id}/certificate", id).param("download", "true")
                .with(user("v").roles("VALIDATION"))).andExpect(status().isOk()).andReturn();
        assertTrue(saved.getResponse().getHeader("Content-Disposition").startsWith("attachment"));

        mockMvc.perform(verify(id, TECH, "VALIDATION")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("validation.analyzer.maintenance.selfVerify"));
        mockMvc.perform(verify(id, VERIFIER, "RESULTS")).andExpect(status().isForbidden());
        JsonNode verified = json(
                mockMvc.perform(verify(id, VERIFIER, "VALIDATION")).andExpect(status().isOk()).andReturn());
        assertEquals(VERIFIER, verified.path("verifiedByUserId").asText());
        assertEquals("Verifier Kiptoo", verified.path("verifiedByName").asText());
        assertTrue(verified.hasNonNull("verifiedAt"));
        assertTrue(auditRows(id, "U") >= 2);

        calibration.put("notes", "changed after verification");
        expectRefused(as(put(BASE + "/events/{id}", id), TECH, "RESULTS").content(write(calibration)),
                "analyzer.maintenance.error.lockedVerified");
        expectRefused(upload(id, "other.pdf", "application/pdf", PDF, TECH),
                "analyzer.maintenance.error.certificateLocked");
        expectRefused(verify(id, ADMIN_USER, "ADMIN"), "analyzer.maintenance.error.alreadyVerified");

        Map<String, Object> correction = event(BALANCE, "CALIBRATION", LocalDate.now().minusDays(1), "COMPLETED");
        correction.put("certificateNumber", "KEBS-MC-27-0001A");
        correction.put("correctsEventId", id);
        JsonNode corrected = json(
                mockMvc.perform(as(post(BASE + "/events"), TECH, "RESULTS").content(write(correction)))
                        .andExpect(status().isCreated()).andReturn());
        assertEquals(id, corrected.path("correctsEventId").asText());
    }

    @Test
    public void neitherThePerformerNorTheLoggerVerifiesAnEvent() throws Exception {
        Map<String, Object> repair = event(BALANCE, "REPAIR", LocalDate.now(), "COMPLETED");
        repair.put("performedByUserId", VERIFIER);
        String id = json(mockMvc.perform(as(post(BASE + "/events"), TECH, "RESULTS").content(write(repair)))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();

        expectRefused(verify(id, VERIFIER, "VALIDATION"), "validation.analyzer.maintenance.selfVerify");
        expectRefused(verify(id, TECH, "VALIDATION"), "validation.analyzer.maintenance.selfVerify");
        mockMvc.perform(verify(id, ADMIN_USER, "GLOBAL_ADMIN", "ADMIN")).andExpect(status().isOk())
                .andExpect(jsonPath("$.verifiedByUserId").value(ADMIN_USER));

        Map<String, Object> inProgress = event(BALANCE, "SERVICE", LocalDate.now(), "IN_PROGRESS");
        String pending = json(mockMvc.perform(as(post(BASE + "/events"), TECH, "RESULTS").content(write(inProgress)))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();
        expectRefused(verify(pending, VERIFIER, "VALIDATION"), "analyzer.maintenance.error.verifyNotCompleted");
        mockMvc.perform(as(post(BASE + "/events"), VERIFIER, "VALIDATION").content(write(inProgress)))
                .andExpect(status().isForbidden());
    }

    @Test
    public void anEventIsRefusedWithAMessageKeyForEachRuleItBreaks() throws Exception {
        Map<String, Object> noInstrument = event(null, "SERVICE", LocalDate.now(), "COMPLETED");
        expectRefused(logAsTech(noInstrument), "analyzer.maintenance.error.instrumentRequired");
        Map<String, Object> retired = event(RETIRED, "SERVICE", LocalDate.now(), "COMPLETED");
        expectRefused(logAsTech(retired), "analyzer.maintenance.error.instrumentRetired");
        Map<String, Object> noType = event(BALANCE, null, LocalDate.now(), "COMPLETED");
        expectRefused(logAsTech(noType), "analyzer.maintenance.error.typeRequired");
        Map<String, Object> badType = event(BALANCE, null, LocalDate.now(), "COMPLETED");
        badType.put("eventTypeId", kindId("BALANCE"));
        expectRefused(logAsTech(badType), "analyzer.maintenance.error.typeUnknown");
        Map<String, Object> noDate = event(BALANCE, "SERVICE", null, "COMPLETED");
        expectRefused(logAsTech(noDate), "analyzer.maintenance.error.dateRequired");
        Map<String, Object> future = event(BALANCE, "SERVICE", LocalDate.now().plusDays(1), "COMPLETED");
        expectRefused(logAsTech(future), "analyzer.maintenance.error.dateFuture");
        Map<String, Object> noOutcome = event(BALANCE, "SERVICE", LocalDate.now(), null);
        expectRefused(logAsTech(noOutcome), "analyzer.maintenance.error.outcomeRequired");
        Map<String, Object> negativeCost = event(BALANCE, "SERVICE", LocalDate.now(), "COMPLETED");
        negativeCost.put("cost", -1);
        expectRefused(logAsTech(negativeCost), "validation.analyzer.maintenance.negativeAmount");
        Map<String, Object> negativeDowntime = event(BALANCE, "SERVICE", LocalDate.now(), "COMPLETED");
        negativeDowntime.put("downtimeHours", -0.5);
        expectRefused(logAsTech(negativeDowntime), "validation.analyzer.maintenance.negativeAmount");
        Map<String, Object> inactivePerformer = event(BALANCE, "SERVICE", LocalDate.now(), "COMPLETED");
        inactivePerformer.put("performedByUserId", INACTIVE_USER);
        expectRefused(logAsTech(inactivePerformer), "analyzer.maintenance.error.userUnknown");
        assertEquals(0, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE analyzer_id IN ("
                + BALANCE + ", " + RETIRED + ")"));

        Map<String, Object> earlyDue = event(BALANCE, "SERVICE", LocalDate.now(), "COMPLETED");
        earlyDue.put("nextDueDate", LocalDate.now().minusDays(3).toString());
        mockMvc.perform(logAsTech(earlyDue)).andExpect(status().isCreated());
    }

    @Test
    public void onlyAPdfOfAtMostTenMegabytesIsACertificate() throws Exception {
        String id = json(mockMvc.perform(logAsTech(event(BALANCE, "CALIBRATION", LocalDate.now(), "COMPLETED")))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();
        byte[] png = { (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a };

        expectRefused(upload(id, "photo.pdf", "application/pdf", png, TECH),
                "analyzer.maintenance.error.certificateNotPdf");
        expectRefused(upload(id, "cert.txt", "text/plain", PDF, TECH), "analyzer.maintenance.error.certificateNotPdf");
        byte[] tooLarge = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy(PDF, 0, tooLarge, 0, PDF.length);
        expectRefused(upload(id, "big.pdf", "application/pdf", tooLarge, TECH),
                "analyzer.maintenance.error.certificateTooLarge");
        mockMvc.perform(get(BASE + "/events/{id}/certificate", id).with(user("tech").roles("RESULTS")))
                .andExpect(status().isNotFound());

        mockMvc.perform(upload(id, "first.pdf", "application/pdf", PDF, TECH)).andExpect(status().isOk());
        byte[] replacement = "%PDF-1.7\n% replaced\n".getBytes(StandardCharsets.US_ASCII);
        mockMvc.perform(upload(id, "C:\\scans\\second.pdf", "application/pdf", replacement, TECH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.certificateFileName").value("second.pdf"));
        assertArrayEquals(replacement,
                mockMvc.perform(get(BASE + "/events/{id}/certificate", id).with(user("tech").roles("RESULTS")))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    @Test
    public void anArchivedEventIsHiddenUntilAskedForAndCanBeUnarchivedButNotChanged() throws Exception {
        Map<String, Object> cleaning = event(BALANCE, "CLEANING", LocalDate.now(), "COMPLETED");
        String id = json(mockMvc.perform(logAsTech(cleaning)).andExpect(status().isCreated()).andReturn()).path("id")
                .asText();

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", id), TECH, "RESULTS")).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true))
                .andExpect(jsonPath("$.archivedByName").value("Tech Maina"));
        assertFalse(eventIds(BALANCE, false).contains(id));
        assertTrue(eventIds(BALANCE, true).contains(id));
        expectRefused(as(put(BASE + "/events/{id}", id), TECH, "RESULTS").content(write(cleaning)),
                "analyzer.maintenance.error.archived");
        expectRefused(as(post(BASE + "/events/{id}/archive", id), TECH, "RESULTS"),
                "analyzer.maintenance.error.alreadyArchived");

        mockMvc.perform(as(post(BASE + "/events/{id}/unarchive", id), TECH, "RESULTS")).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false));
        assertTrue(eventIds(BALANCE, false).contains(id));
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                + " AND archived = false AND archived_by_user_id IS NULL", id));

        cleaning.put("notes", "Cleaned the draft shield");
        cleaning.put("version", versionOf(id));
        mockMvc.perform(as(put(BASE + "/events/{id}", id), TECH, "RESULTS").content(write(cleaning)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.notes").value("Cleaned the draft shield"));
    }

    @Test
    public void nextDueDatesRaiseAndResolveTheDueAlertsAndFeedTheSummary() throws Exception {
        LocalDate today = LocalDate.now();
        Map<String, Object> lapsed = event(BALANCE, "CALIBRATION", today.minusYears(1), "COMPLETED");
        lapsed.put("nextDueDate", today.minusDays(1).toString());
        String lapsedId = idOf(mockMvc.perform(logAsTech(lapsed)).andExpect(status().isCreated()).andReturn());
        Map<String, Object> service = event(BALANCE, "SERVICE", today.minusMonths(6), "COMPLETED");
        service.put("nextDueDate", today.plusDays(3).toString());
        String serviceId = idOf(mockMvc.perform(logAsTech(service)).andExpect(status().isCreated()).andReturn());
        Map<String, Object> cleaning = event(BALANCE, "CLEANING", today.minusMonths(1), "COMPLETED");
        cleaning.put("nextDueDate", today.plusDays(20).toString());
        String cleaningId = idOf(mockMvc.perform(logAsTech(cleaning)).andExpect(status().isCreated()).andReturn());
        jdbc.update(
                "INSERT INTO clinlims.analyzer_maintenance_event (id, analyzer_id, event_type_id, performed_date,"
                        + " outcome, next_due_date, logged_by_user_id, logged_at, archived) VALUES"
                        + " (nextval('clinlims.analyzer_maintenance_event_seq'), " + RETIRED + ", CAST(? AS numeric),"
                        + " CURRENT_DATE - 400, 'COMPLETED', CURRENT_DATE - 30, " + TECH + ", now(), false)",
                typeId("CALIBRATION"));

        assertEquals("CRITICAL", openAlertSeverity(BALANCE, "CALIBRATION"));
        assertEquals("WARNING", openAlertSeverity(BALANCE, "SERVICE"));
        assertEquals(null, openAlertSeverity(BALANCE, "CLEANING"));
        assertEquals(null, openAlertSeverity(RETIRED, "CALIBRATION"));
        JsonNode log = scopedLog(BALANCE, false);
        assertEquals(1, log.path("overdue").asInt());
        assertEquals(1, log.path("dueSoon").asInt());
        assertEquals(2, log.path("dueIn30Days").asInt());
        assertEquals("OVERDUE", row(log, lapsedId).path("dueState").asText());
        assertEquals("DUE_SOON", row(log, serviceId).path("dueState").asText());
        assertFalse(row(log, cleaningId).hasNonNull("dueState"));
        assertEquals(0, scopedLog(RETIRED, false).path("overdue").asInt());

        Map<String, Object> sentAway = event(BALANCE, "CALIBRATION", today, "IN_PROGRESS");
        mockMvc.perform(logAsTech(sentAway)).andExpect(status().isCreated());
        assertEquals("CRITICAL", openAlertSeverity(BALANCE, "CALIBRATION"));

        Map<String, Object> renewed = event(BALANCE, "CALIBRATION", today, "COMPLETED");
        renewed.put("nextDueDate", today.plusYears(1).toString());
        String renewedId = idOf(mockMvc.perform(logAsTech(renewed)).andExpect(status().isCreated()).andReturn());
        assertEquals(null, openAlertSeverity(BALANCE, "CALIBRATION"));
        assertEquals(1, count("SELECT count(*) FROM clinlims.alert WHERE alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND alert_entity_ref = ? AND status = 'RESOLVED'", alertRef(BALANCE, "CALIBRATION")));
        assertEquals(0, scopedLog(BALANCE, false).path("overdue").asInt());

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", renewedId), TECH, "RESULTS")).andExpect(status().isOk());
        assertEquals("CRITICAL", openAlertSeverity(BALANCE, "CALIBRATION"));

        service.put("nextDueDate", today.plusDays(60).toString());
        service.put("version", versionOf(serviceId));
        mockMvc.perform(as(put(BASE + "/events/{id}", serviceId), TECH, "RESULTS").content(write(service)))
                .andExpect(status().isOk());
        assertEquals(null, openAlertSeverity(BALANCE, "SERVICE"));
    }

    @Test
    public void aDueAlertIsResolvedWithTheCauseThatEndedIt() throws Exception {
        LocalDate today = LocalDate.now();
        Map<String, Object> service = event(BALANCE, "SERVICE", today.minusMonths(6), "COMPLETED");
        service.put("nextDueDate", today.plusDays(3).toString());
        String serviceId = idOf(mockMvc.perform(logAsTech(service)).andExpect(status().isCreated()).andReturn());
        Map<String, Object> cleaning = event(BALANCE, "CLEANING", today.minusMonths(1), "COMPLETED");
        cleaning.put("nextDueDate", today.plusDays(2).toString());
        String cleaningId = idOf(mockMvc.perform(logAsTech(cleaning)).andExpect(status().isCreated()).andReturn());
        Map<String, Object> calibration = event(BALANCE, "CALIBRATION", today.minusYears(1), "COMPLETED");
        calibration.put("nextDueDate", today.plusDays(4).toString());
        mockMvc.perform(logAsTech(calibration)).andExpect(status().isCreated());
        assertEquals("WARNING", openAlertSeverity(BALANCE, "SERVICE"));
        assertEquals("WARNING", openAlertSeverity(BALANCE, "CLEANING"));
        assertEquals("WARNING", openAlertSeverity(BALANCE, "CALIBRATION"));

        service.put("nextDueDate", today.plusDays(60).toString());
        service.put("version", versionOf(serviceId));
        mockMvc.perform(as(put(BASE + "/events/{id}", serviceId), TECH, "RESULTS").content(write(service)))
                .andExpect(status().isOk());
        assertEquals("Resolved automatically: no longer due within 7 days", resolutionNote(BALANCE, "SERVICE"));

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", cleaningId), TECH, "RESULTS"))
                .andExpect(status().isOk());
        assertEquals("Resolved automatically: no longer scheduled", resolutionNote(BALANCE, "CLEANING"));

        jdbc.update("UPDATE clinlims.analyzer SET status = 'RETIRED', is_active = false WHERE id = " + BALANCE);
        maintenanceService.refreshDueAlerts(today, TECH);
        assertEquals(null, openAlertSeverity(BALANCE, "CALIBRATION"));
        assertEquals("Resolved automatically: the instrument is retired", resolutionNote(BALANCE, "CALIBRATION"));
    }

    @Test
    public void aCorrectionOrAnArchiveThatLeavesACheckDueKeepsItsOneAlertAndTheAcknowledgement() throws Exception {
        LocalDate today = LocalDate.now();
        Map<String, Object> calibration = event(BALANCE, "CALIBRATION", today.minusYears(1), "COMPLETED");
        calibration.put("nextDueDate", today.plusDays(3).toString());
        String originalId = idOf(mockMvc.perform(logAsTech(calibration)).andExpect(status().isCreated()).andReturn());
        Map<String, Object> alert = openAlert(BALANCE, "CALIBRATION");
        Object alertId = alert.get("id");
        assertEquals(originalId, alert.get("event_id"));
        jdbc.update("UPDATE clinlims.alert SET status = 'ACKNOWLEDGED', acknowledged_by = " + TECH
                + ", acknowledged_at = now() WHERE id = ?", alertId);
        mockMvc.perform(verify(originalId, VERIFIER, "VALIDATION")).andExpect(status().isOk());

        Map<String, Object> correction = new LinkedHashMap<>(calibration);
        correction.put("nextDueDate", today.plusDays(5).toString());
        correction.put("correctsEventId", originalId);
        String correctionId = idOf(mockMvc.perform(logAsTech(correction)).andExpect(status().isCreated()).andReturn());
        alert = openAlert(BALANCE, "CALIBRATION");
        assertEquals("A correction keeps the alert", alertId, alert.get("id"));
        assertEquals("ACKNOWLEDGED", alert.get("status"));
        assertEquals(correctionId, alert.get("event_id"));
        assertTrue(alert.get("message").toString().endsWith(today.plusDays(5).toString()));

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", correctionId), TECH, "RESULTS"))
                .andExpect(status().isOk());
        alert = openAlert(BALANCE, "CALIBRATION");
        assertEquals("Archiving the correction keeps the alert", alertId, alert.get("id"));
        assertEquals("ACKNOWLEDGED", alert.get("status"));
        assertEquals(originalId, alert.get("event_id"));
        assertTrue(alert.get("message").toString().endsWith(today.plusDays(3).toString()));

        maintenanceService.refreshDueAlerts(today.plusDays(3), TECH);
        alert = openAlert(BALANCE, "CALIBRATION");
        assertEquals("The due date escalates the same alert", alertId, alert.get("id"));
        assertEquals("CRITICAL", alert.get("severity"));
        assertEquals(1, count("SELECT count(*) FROM clinlims.alert WHERE alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND alert_entity_ref = ?", alertRef(BALANCE, "CALIBRATION")));
    }

    @Test
    public void verifyingSignsOnlyTheVersionTheVerifierOpenedAndNeverBySomeoneWhoEditedIt() throws Exception {
        Map<String, Object> service = event(BALANCE, "SERVICE", LocalDate.now().minusDays(2), "COMPLETED");
        service.put("performedByUserId", TECH);
        String id = idOf(mockMvc.perform(logAsTech(service)).andExpect(status().isCreated()).andReturn());
        String opened = versionOf(id);

        service.put("notes", "Replaced the fan filter");
        service.put("version", opened);
        mockMvc.perform(as(put(BASE + "/events/{id}", id), ADMIN_USER, "RESULTS").content(write(service)))
                .andExpect(status().isOk());
        assertFalse(opened.equals(versionOf(id)));

        expectRefused(verifyAt(id, opened, VERIFIER, "VALIDATION"), "analyzer.maintenance.error.changedSinceOpened");
        expectRefused(as(post(BASE + "/events/{id}/verify", id), VERIFIER, "VALIDATION"),
                "analyzer.maintenance.error.changedSinceOpened");
        expectRefused(verify(id, ADMIN_USER, "GLOBAL_ADMIN", "ADMIN"), "validation.analyzer.maintenance.editorVerify");
        assertEquals(0, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                + " AND verified_by_user_id IS NOT NULL", id));

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", id), VERIFIER, "RESULTS")).andExpect(status().isOk());
        mockMvc.perform(as(post(BASE + "/events/{id}/unarchive", id), VERIFIER, "RESULTS")).andExpect(status().isOk());
        mockMvc.perform(verify(id, VERIFIER, "VALIDATION")).andExpect(status().isOk())
                .andExpect(jsonPath("$.verifiedByUserId").value(VERIFIER));
    }

    @Test
    public void anEditSavedFromAVersionSomeoneElseHasSinceChangedIsRefusedAndKeepsTheirChange() throws Exception {
        Map<String, Object> service = event(BALANCE, "SERVICE", LocalDate.now().minusDays(2), "COMPLETED");
        String id = idOf(mockMvc.perform(logAsTech(service)).andExpect(status().isCreated()).andReturn());
        String opened = versionOf(id);

        service.put("version", opened);
        service.put("notes", "First editor");
        mockMvc.perform(as(put(BASE + "/events/{id}", id), TECH, "RESULTS").content(write(service)))
                .andExpect(status().isOk());
        service.put("notes", "Second editor, from the page opened before");
        expectRefused(as(put(BASE + "/events/{id}", id), VERIFIER, "RESULTS").content(write(service)),
                "analyzer.maintenance.error.changedBeforeSave");
        service.remove("version");
        expectRefused(as(put(BASE + "/events/{id}", id), VERIFIER, "RESULTS").content(write(service)),
                "analyzer.maintenance.error.changedBeforeSave");

        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                + " AND notes = 'First editor'", id));
        service.put("version", versionOf(id));
        mockMvc.perform(as(put(BASE + "/events/{id}", id), VERIFIER, "RESULTS").content(write(service)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notes").value("Second editor, from the page opened before"));
    }

    @Test
    public void aSaveThatLosesARaceWithAnotherSaveFromTheSameVersionIsRefusedAsChangedAndKeepsTheOther()
            throws Exception {
        Map<String, Object> service = event(BALANCE, "SERVICE", LocalDate.now().minusDays(2), "COMPLETED");
        String edited = idOf(mockMvc.perform(logAsTech(service)).andExpect(status().isCreated()).andReturn());
        service.put("version", versionOf(edited));
        service.put("notes", "Saved a moment too late");
        MockHttpServletRequestBuilder edit = as(put(BASE + "/events/{id}", edited), VERIFIER, "RESULTS")
                .content(write(service));
        raceAgainstOtherSave(edited, SAVED_FIRST, () -> mockMvc.perform(edit).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.maintenance.error.changedBeforeSave")));
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                + " AND notes = 'Saved first'", edited));

        Map<String, Object> repair = event(BALANCE, "REPAIR", LocalDate.now().minusDays(1), "COMPLETED");
        String verified = idOf(mockMvc.perform(logAsTech(repair)).andExpect(status().isCreated()).andReturn());
        MockHttpServletRequestBuilder verifying = verifyAt(verified, versionOf(verified), VERIFIER, "VALIDATION");
        raceAgainstOtherSave(verified, SAVED_FIRST, () -> mockMvc.perform(verifying).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.maintenance.error.changedSinceOpened")));
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                + " AND notes = 'Saved first' AND verified_by_user_id IS NULL", verified));
    }

    @Test
    public void aFirstCertificateThatLosesARaceWithAnotherUploadIsRefusedAsChangedAndKeepsTheOther() throws Exception {
        Map<String, Object> calibration = event(BALANCE, "CALIBRATION", LocalDate.now().minusDays(1), "COMPLETED");
        calibration.put("performedByUserId", TECH);
        String id = idOf(mockMvc.perform(logAsTech(calibration)).andExpect(status().isCreated()).andReturn());

        raceAgainstOtherSave(id, ATTACHED_FIRST,
                () -> mockMvc.perform(upload(id, "late.pdf", "application/pdf", PDF, VERIFIER))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.messageKey").value("analyzer.maintenance.error.changedBeforeSave")));

        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_maintenance_certificate"
                + " WHERE event_id = CAST(? AS numeric) AND content_type = 'application/x-first'", id));
        mockMvc.perform(upload(id, "retried.pdf", "application/pdf", PDF, VERIFIER)).andExpect(status().isOk())
                .andExpect(jsonPath("$.certificateFileName").value("retried.pdf"));
    }

    @Test
    public void aCertificateReplacedByAFileOfTheSameNameChangesTheVersionAndCountsAsAnEdit() throws Exception {
        Map<String, Object> calibration = event(BALANCE, "CALIBRATION", LocalDate.now().minusDays(1), "COMPLETED");
        calibration.put("performedByUserId", TECH);
        String id = idOf(mockMvc.perform(logAsTech(calibration)).andExpect(status().isCreated()).andReturn());
        mockMvc.perform(upload(id, "cert.pdf", "application/pdf", PDF, TECH)).andExpect(status().isOk());
        String opened = versionOf(id);
        int edits = auditRows(id, "U");

        byte[] swapped = "%PDF-1.7\n% a different certificate\n".getBytes(StandardCharsets.US_ASCII);
        mockMvc.perform(upload(id, "cert.pdf", "application/pdf", swapped, ADMIN_USER)).andExpect(status().isOk())
                .andExpect(jsonPath("$.certificateFileName").value("cert.pdf"));

        assertFalse("A replaced certificate changes the event's version", opened.equals(versionOf(id)));
        assertEquals(edits + 1, auditRows(id, "U"));
        expectRefused(verifyAt(id, opened, VERIFIER, "VALIDATION"), "analyzer.maintenance.error.changedSinceOpened");
        expectRefused(verify(id, ADMIN_USER, "GLOBAL_ADMIN", "ADMIN"), "validation.analyzer.maintenance.editorVerify");
        mockMvc.perform(verify(id, VERIFIER, "VALIDATION")).andExpect(status().isOk())
                .andExpect(jsonPath("$.verifiedByUserId").value(VERIFIER));
    }

    @Test
    public void aCostOrDowntimeTooLargeToStoreIsRefusedByNameAndCentsAreRounded() throws Exception {
        Map<String, Object> costly = event(BALANCE, "REPAIR", LocalDate.now(), "COMPLETED");
        costly.put("cost", 99999999999L);
        expectRefused(logAsTech(costly), "validation.analyzer.maintenance.amountTooLarge");
        Map<String, Object> longDown = event(BALANCE, "REPAIR", LocalDate.now(), "COMPLETED");
        longDown.put("downtimeHours", 1234567);
        expectRefused(logAsTech(longDown), "validation.analyzer.maintenance.amountTooLarge");
        Map<String, Object> roundsOver = event(BALANCE, "REPAIR", LocalDate.now(), "COMPLETED");
        roundsOver.put("downtimeHours", new BigDecimal("999999.995"));
        expectRefused(logAsTech(roundsOver), "validation.analyzer.maintenance.amountTooLarge");
        assertEquals(0,
                count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE analyzer_id = " + BALANCE));

        Map<String, Object> atTheLimit = event(BALANCE, "REPAIR", LocalDate.now(), "COMPLETED");
        atTheLimit.put("cost", new BigDecimal("9999999999.994"));
        atTheLimit.put("downtimeHours", new BigDecimal("999999.99"));
        String id = idOf(mockMvc.perform(logAsTech(atTheLimit)).andExpect(status().isCreated()).andReturn());
        assertEquals(1, count("SELECT count(*) FROM clinlims.analyzer_maintenance_event WHERE id = CAST(? AS numeric)"
                + " AND cost = 9999999999.99 AND downtime_hours = 999999.99", id));
    }

    @Test
    public void aCorrectionReplacesTheEventItCorrectsWhateverDateEitherCarries() throws Exception {
        LocalDate today = LocalDate.now();
        Map<String, Object> mistyped = event(BALANCE, "CALIBRATION", today, "COMPLETED");
        mistyped.put("nextDueDate", today.plusYears(1).toString());
        String mistypedId = idOf(mockMvc.perform(logAsTech(mistyped)).andExpect(status().isCreated()).andReturn());
        assertEquals(null, openAlertSeverity(BALANCE, "CALIBRATION"));

        Map<String, Object> correction = event(BALANCE, "CALIBRATION", today.minusDays(400), "COMPLETED");
        correction.put("nextDueDate", today.minusDays(35).toString());
        correction.put("correctsEventId", mistypedId);
        String correctionId = idOf(mockMvc.perform(logAsTech(correction)).andExpect(status().isCreated()).andReturn());

        assertEquals("CRITICAL", openAlertSeverity(BALANCE, "CALIBRATION"));
        JsonNode log = scopedLog(BALANCE, false);
        assertEquals(1, log.path("overdue").asInt());
        assertEquals("OVERDUE", row(log, correctionId).path("dueState").asText());
        assertFalse(row(log, mistypedId).hasNonNull("dueState"));

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", correctionId), TECH, "RESULTS"))
                .andExpect(status().isOk());
        assertEquals(null, openAlertSeverity(BALANCE, "CALIBRATION"));
        assertEquals(0, scopedLog(BALANCE, false).path("overdue").asInt());
    }

    @Test
    public void aCorrectionOfACorrectionKeepsReplacingTheFirstEventWhenTheOneBetweenIsArchived() throws Exception {
        LocalDate today = LocalDate.now();
        Map<String, Object> first = event(BALANCE, "CALIBRATION", today.minusDays(40), "COMPLETED");
        first.put("nextDueDate", today.minusDays(5).toString());
        String firstId = idOf(mockMvc.perform(logAsTech(first)).andExpect(status().isCreated()).andReturn());
        assertEquals("CRITICAL", openAlertSeverity(BALANCE, "CALIBRATION"));

        Map<String, Object> between = event(BALANCE, "CALIBRATION", today.minusDays(400), "COMPLETED");
        between.put("nextDueDate", today.plusYears(1).toString());
        between.put("correctsEventId", firstId);
        String betweenId = idOf(mockMvc.perform(logAsTech(between)).andExpect(status().isCreated()).andReturn());
        Map<String, Object> last = event(BALANCE, "CALIBRATION", today.minusDays(400), "COMPLETED");
        last.put("nextDueDate", today.plusDays(3).toString());
        last.put("correctsEventId", betweenId);
        String lastId = idOf(mockMvc.perform(logAsTech(last)).andExpect(status().isCreated()).andReturn());
        assertEquals("WARNING", openAlertSeverity(BALANCE, "CALIBRATION"));

        mockMvc.perform(as(post(BASE + "/events/{id}/archive", betweenId), TECH, "RESULTS")).andExpect(status().isOk());

        assertEquals("WARNING", openAlertSeverity(BALANCE, "CALIBRATION"));
        JsonNode log = scopedLog(BALANCE, false);
        assertEquals(0, log.path("overdue").asInt());
        assertEquals("DUE_SOON", row(log, lastId).path("dueState").asText());
        assertFalse(row(log, firstId).hasNonNull("dueState"));
    }

    @Test
    public void eventsSavedAtTheSameMomentOpenOneDueAlert() throws Exception {
        String content = write(dueSoonCalibration());
        int requests = 4;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> codes = new ArrayList<>();
        try {
            List<Future<Integer>> sent = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                sent.add(pool.submit(() -> {
                    start.await();
                    return mockMvc.perform(as(post(BASE + "/events"), TECH, "RESULTS").content(content)).andReturn()
                            .getResponse().getStatus();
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
        assertEquals(1, count("SELECT count(*) FROM clinlims.alert WHERE alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND alert_entity_ref = ? AND status = 'OPEN'", alertRef(BALANCE, "CALIBRATION")));
    }

    private Map<String, Object> dueSoonCalibration() {
        Map<String, Object> calibration = event(BALANCE, "CALIBRATION", LocalDate.now().minusYears(1), "COMPLETED");
        calibration.put("nextDueDate", LocalDate.now().plusDays(3).toString());
        return calibration;
    }

    private MockHttpServletRequestBuilder verify(String id, String userId, String... roles) throws Exception {
        return verifyAt(id, versionOf(id), userId, roles);
    }

    private MockHttpServletRequestBuilder verifyAt(String id, String version, String userId, String... roles)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", version);
        return as(post(BASE + "/events/{id}/verify", id), userId, roles).content(write(body));
    }

    /** A request that must not throw, for the racing save. */
    private interface Request {
        void perform() throws Exception;
    }

    /** Another save of the event's notes and version. */
    private static final String SAVED_FIRST = "UPDATE clinlims.analyzer_maintenance_event SET notes = 'Saved first',"
            + " last_updated = now() + interval '1 second' WHERE id = CAST(? AS numeric)";

    /** Another upload of the event's first certificate. */
    private static final String ATTACHED_FIRST = "INSERT INTO clinlims.analyzer_maintenance_certificate (event_id,"
            + " content_type, file_size_bytes, file_content, uploaded_by_user_id, uploaded_at) VALUES"
            + " (CAST(? AS numeric), 'application/x-first', 4, decode('25504446', 'hex'), " + TECH + ", now())";

    /**
     * Another save runs the given statement on the event and holds it while the
     * request runs from the version read before, then commits first: the request's
     * own write then finds the version gone, or the row already there.
     */
    private void raceAgainstOtherSave(String eventId, String otherSaveSql, Request request) throws Exception {
        CountDownLatch holding = new CountDownLatch(1);
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            Future<?> otherSave = other.submit(() -> {
                try (Connection connection = dataSource.getConnection()) {
                    connection.setAutoCommit(false);
                    try (PreparedStatement update = connection.prepareStatement(otherSaveSql)) {
                        update.setString(1, eventId);
                        update.executeUpdate();
                    }
                    holding.countDown();
                    Thread.sleep(3000);
                    connection.commit();
                }
                return null;
            });
            assertTrue("The other save holds the event", holding.await(30, TimeUnit.SECONDS));
            request.perform();
            otherSave.get(30, TimeUnit.SECONDS);
        } finally {
            other.shutdownNow();
        }
    }

    private String versionOf(String id) throws Exception {
        String version = row(scopedLog(BALANCE, true), id).path("version").asText();
        assertFalse("The log gives each event its version", version.isBlank());
        return version;
    }

    private MockHttpServletRequestBuilder logAsTech(Map<String, Object> body) throws Exception {
        return as(post(BASE + "/events"), TECH, "RESULTS").content(write(body));
    }

    private MockHttpServletRequestBuilder upload(String id, String name, String type, byte[] content, String userId) {
        return multipart(BASE + "/events/{id}/certificate", id).file(new MockMultipartFile("file", name, type, content))
                .with(user("u" + userId).roles("RESULTS")).with(csrf())
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionUser(userId));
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

    private Map<String, Object> event(String analyzerId, String typeCode, LocalDate performed, String outcome) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("analyzerId", analyzerId);
        body.put("eventTypeId", typeCode == null ? null : typeId(typeCode));
        body.put("performedDate", performed == null ? null : performed.toString());
        body.put("outcome", outcome);
        return body;
    }

    private JsonNode scopedLog(String analyzerId, boolean showArchived) throws Exception {
        return json(mockMvc
                .perform(get(BASE + "/events").param("analyzerIds", analyzerId)
                        .param("showArchived", String.valueOf(showArchived)).with(user("v").roles("VALIDATION")))
                .andExpect(status().isOk()).andReturn());
    }

    private List<String> eventIds(String analyzerId, boolean showArchived) throws Exception {
        List<String> ids = new ArrayList<>();
        scopedLog(analyzerId, showArchived).path("events").forEach(event -> ids.add(event.path("id").asText()));
        return ids;
    }

    private static JsonNode row(JsonNode log, String id) {
        for (JsonNode event : log.path("events")) {
            if (id.equals(event.path("id").asText())) {
                return event;
            }
        }
        throw new AssertionError("No event " + id + " in " + log);
    }

    private String openAlertSeverity(String analyzerId, String typeCode) {
        Map<String, Object> alert = openAlert(analyzerId, typeCode);
        return alert == null ? null : (String) alert.get("severity");
    }

    private String resolutionNote(String analyzerId, String typeCode) {
        List<String> notes = jdbc.queryForList("SELECT resolution_notes FROM clinlims.alert"
                + " WHERE alert_type = 'EQUIPMENT_MAINTENANCE_DUE' AND alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND alert_entity_ref = ? AND status = 'RESOLVED' ORDER BY id DESC", String.class,
                alertRef(analyzerId, typeCode));
        return notes.isEmpty() ? null : notes.get(0);
    }

    private Map<String, Object> openAlert(String analyzerId, String typeCode) {
        List<Map<String, Object>> alerts = jdbc.queryForList(
                "SELECT id, severity, status, message, context_data ->> 'eventId' AS event_id FROM clinlims.alert"
                        + " WHERE alert_type = 'EQUIPMENT_MAINTENANCE_DUE' AND alert_entity_type = 'AnalyzerMaintenanceDue'"
                        + " AND alert_entity_ref = ? AND status IN ('OPEN', 'ACKNOWLEDGED')",
                alertRef(analyzerId, typeCode));
        assertTrue("At most one outstanding alert per instrument and check: " + alerts, alerts.size() <= 1);
        return alerts.isEmpty() ? null : alerts.get(0);
    }

    private String alertRef(String analyzerId, String typeCode) {
        return AnalyzerMaintenanceService.alertRef(analyzerId, typeId(typeCode));
    }

    private int auditRows(String eventId, String activity) {
        return count("SELECT count(*) FROM clinlims.history h JOIN clinlims.reference_tables r"
                + " ON r.id = h.reference_table WHERE lower(r.name) = 'analyzer_maintenance_event'"
                + " AND h.reference_id = CAST(? AS numeric) AND h.activity = ?", eventId, activity);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String idOf(MvcResult result) throws Exception {
        return json(result).path("id").asText();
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

    private void insertUser(String id, String login, String firstName, String lastName, String active) {
        jdbc.update(
                "INSERT INTO clinlims.system_user (id, external_id, login_name, last_name, first_name, initials,"
                        + " is_active, is_employee, lastupdated) VALUES (" + id + ", ?, ?, ?, ?, 'MT', ?, 'Y', now())",
                id, login, lastName, firstName, active);
    }

    private void removeFixtures() {
        String events = "SELECT id FROM clinlims.analyzer_maintenance_event WHERE analyzer_id IN (" + BALANCE + ", "
                + RETIRED + ")";
        jdbc.update("DELETE FROM clinlims.alert WHERE alert_entity_type = 'AnalyzerMaintenanceDue'"
                + " AND (alert_entity_ref LIKE '" + BALANCE + "/%' OR alert_entity_ref LIKE '" + RETIRED + "/%')");
        jdbc.update("DELETE FROM clinlims.history WHERE reference_id IN (" + events + ") AND reference_table IN"
                + " (SELECT id FROM clinlims.reference_tables WHERE lower(name) = 'analyzer_maintenance_event')");
        jdbc.update("DELETE FROM clinlims.analyzer_maintenance_certificate WHERE event_id IN (" + events + ")");
        jdbc.update("UPDATE clinlims.analyzer_maintenance_event SET corrects_event_id = NULL WHERE analyzer_id IN ("
                + BALANCE + ", " + RETIRED + ")");
        jdbc.update("DELETE FROM clinlims.analyzer_maintenance_event WHERE analyzer_id IN (" + BALANCE + ", " + RETIRED
                + ")");
        jdbc.update("DELETE FROM clinlims.analyzer WHERE id IN (" + BALANCE + ", " + RETIRED + ")");
        String users = TECH + ", " + VERIFIER + ", " + INACTIVE_USER;
        jdbc.update("DELETE FROM clinlims.history WHERE sys_user_id IN (" + users + ")");
        jdbc.update("UPDATE clinlims.alert SET resolved_by = NULL WHERE resolved_by IN (" + users + ")");
        jdbc.update("UPDATE clinlims.alert SET acknowledged_by = NULL WHERE acknowledged_by IN (" + users + ")");
        jdbc.update("DELETE FROM clinlims.system_user WHERE id IN (" + users + ")");
    }
}
