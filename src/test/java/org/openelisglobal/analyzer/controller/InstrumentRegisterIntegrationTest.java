package org.openelisglobal.analyzer.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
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
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
 * OGC-1015 slice 1: the instrument register. An instrument that does not send
 * results is registered, listed beside the connected analyzers, described,
 * retired and restored, through the real controllers, services, Liquibase seed
 * and database, with Spring Security's CSRF and role checks on.
 */
public class InstrumentRegisterIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String LOCALIZATION = "990101";
    private static final String LAB_UNIT = "990111";
    private static final String TEST_A = "990121";
    private static final String TEST_B = "990122";
    private static final String TEST_INACTIVE = "990123";
    private static final String CONNECTED = "990131";
    private static final String RETIRED = "990132";
    private static final long[] RUNS = { 990141L, 990142L, 990143L, 990144L };

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AnnotationConfigWebApplicationContext securityContext;
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        InstrumentRegisterRestController instrumentRegisterRestController(ApplicationContext context) {
            return context.getParent().getBean(InstrumentRegisterRestController.class);
        }

        @Bean
        AnalyzerInstanceRestController analyzerInstanceRestController(ApplicationContext context) {
            return context.getParent().getBean(AnalyzerInstanceRestController.class);
        }

        @Bean
        AnalyzerLifecycleRestController analyzerLifecycleRestController(ApplicationContext context) {
            return context.getParent().getBean(AnalyzerLifecycleRestController.class);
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
        removeFixtures();
        jdbc.update("INSERT INTO clinlims.localization (id, description) VALUES (" + LOCALIZATION + ", 'IR lab unit')");
        jdbc.update("INSERT INTO clinlims.test_section (id, name, description, name_localization_id, is_active,"
                + " domain) VALUES (" + LAB_UNIT + ", 'IR Environmental', 'IR Environmental', " + LOCALIZATION
                + ", 'Y', 'CLINICAL')");
        insertTest(TEST_A, "IR Lead", "Y");
        insertTest(TEST_B, "IR Cadmium", "Y");
        insertTest(TEST_INACTIVE, "IR Retired test", "N");
        jdbc.update("INSERT INTO clinlims.analyzer (id, name, is_active, status, bridge_connection_id, test_unit_ids,"
                + " last_updated) VALUES (" + CONNECTED + ", 'IR Sysmex XN-550', true, 'ACTIVE', 'ir-connection', '"
                + LAB_UNIT + "', now())");
        jdbc.update("INSERT INTO clinlims.analyzer (id, name, is_active, status, sends_results, kind_id, serial_number,"
                + " used_for_test_ids, last_updated) VALUES (" + RETIRED + ", 'IR Balance B-01', false, 'RETIRED',"
                + " false, CAST(? AS numeric), 'IR-SER-1', '" + TEST_A + "', now())", kindId("BALANCE"));
    }

    @After
    public void tearDown() throws Exception {
        removeFixtures();
        if (securityContext != null) {
            securityContext.close();
        }
    }

    @Test
    public void theKindsAreTheSeededDictionaryCategoryInSortOrder() throws Exception {
        JsonNode kinds = json(mockMvc.perform(get("/rest/analyzer/instruments/kinds").with(admin()))
                .andExpect(status().isOk()).andReturn());

        List<String> codes = new ArrayList<>();
        kinds.forEach(kind -> codes.add(kind.path("code").asText()));
        assertEquals(List.of("ANALYZER", "BALANCE", "PIPETTE", "SPECTROPHOTOMETER", "INCUBATOR", "CENTRIFUGE",
                "MICROSCOPE", "THERMOMETER", "WATER_BATH", "BIOSAFETY_CABINET", "REFRIGERATOR_FREEZER", "OTHER"),
                codes);
        assertEquals("Analytical balance", kinds.get(1).path("label").asText());
        assertTrue(kinds.get(1).path("active").asBoolean());
    }

    @Test
    public void anInstrumentThatDoesNotSendResultsIsRegisteredAndListedBesideTheAnalyzers() throws Exception {
        JsonNode created = json(mockMvc
                .perform(globalAdmin(post("/rest/analyzer/instruments"))
                        .content(body("IR Balance B-03", "BALANCE", "Mettler Toledo XPR205", "IR-SER-3", "ENV-0091",
                                "Weighing room", List.of(LAB_UNIT), List.of(TEST_A, TEST_B))))
                .andExpect(status().isCreated()).andReturn());
        String id = created.path("id").asText();

        Map<String, Object> row = jdbc.queryForMap("SELECT a.name, a.sends_results, a.status, a.is_active,"
                + " a.bridge_connection_id, a.mapping_id, d.local_abbrev AS kind, a.make_model, a.serial_number,"
                + " a.asset_tag, a.location, a.test_unit_ids, a.used_for_test_ids FROM clinlims.analyzer a"
                + " JOIN clinlims.dictionary d ON d.id = a.kind_id WHERE a.id = " + id);
        assertEquals("IR Balance B-03", row.get("name"));
        assertEquals(false, row.get("sends_results"));
        assertEquals("INACTIVE", row.get("status"));
        assertEquals(false, row.get("is_active"));
        assertNull(row.get("bridge_connection_id"));
        assertNull(row.get("mapping_id"));
        assertEquals("BALANCE", row.get("kind"));
        assertEquals("Mettler Toledo XPR205", row.get("make_model"));
        assertEquals("IR-SER-3", row.get("serial_number"));
        assertEquals("ENV-0091", row.get("asset_tag"));
        assertEquals("Weighing room", row.get("location"));
        assertEquals(LAB_UNIT, row.get("test_unit_ids"));
        assertEquals(TEST_A + "," + TEST_B, row.get("used_for_test_ids"));

        JsonNode listed = rowNamed(list(""), "IR Balance B-03");
        assertFalse(listed.path("sendsResults").asBoolean());
        assertEquals("BALANCE", listed.path("kindCode").asText());
        assertEquals("Analytical balance", listed.path("kindLabel").asText());
        assertEquals("Weighing room", listed.path("location").asText());
        assertEquals("IN_SERVICE", listed.path("serviceStatus").asText());
        assertEquals(List.of(TEST_A, TEST_B), texts(listed.path("usedForTestIds")));

        JsonNode analyzer = rowNamed(list(""), "IR Sysmex XN-550");
        assertTrue(analyzer.path("sendsResults").asBoolean());
        assertEquals("ANALYZER", analyzer.path("kindCode").asText());
        assertEquals("IN_SERVICE", analyzer.path("serviceStatus").asText());
    }

    @Test
    public void theListFiltersByConnectionKindAndLabUnitAndSearchesSerialAndAssetTag() throws Exception {
        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments")).content(
                body("IR Pipette P-7", "PIPETTE", null, "IR-PIP-77", "ENV-0777", null, List.of(), List.of(TEST_A))))
                .andExpect(status().isCreated());

        assertEquals(List.of("IR Pipette P-7"), irNames(list("sendsResults=false")));
        assertEquals(List.of("IR Sysmex XN-550"), irNames(list("sendsResults=true")));
        assertEquals(List.of("IR Pipette P-7"), irNames(list("kind=" + kindId("PIPETTE"))));
        assertEquals(List.of("IR Sysmex XN-550"), irNames(list("labUnit=" + LAB_UNIT)));
        assertEquals(List.of("IR Pipette P-7"), irNames(list("search=ir-pip-77")));
        assertEquals(List.of("IR Pipette P-7"), irNames(list("search=env-0777")));
        assertEquals(List.of("IR Balance B-01", "IR Pipette P-7", "IR Sysmex XN-550"),
                irNames(list("includeRetired=true")));
    }

    @Test
    public void nameKindAndTestsAreRequiredAndMustBeValid() throws Exception {
        expectRefused(body(" ", "BALANCE", null, null, null, null, List.of(), List.of(TEST_A)),
                "analyzer.instrument.error.nameRequired");
        expectRefused(body("IR New", null, null, null, null, null, List.of(), List.of(TEST_A)),
                "analyzer.instrument.error.kindRequired");
        expectRefused(body("IR New", "BALANCE", null, null, null, null, List.of(), List.of()),
                "analyzer.instrument.error.usedForRequired");
        expectRefused(body("IR New", "BALANCE", null, null, null, null, List.of(), List.of(TEST_INACTIVE)),
                "analyzer.instrument.error.testUnknown");
        expectRefused(body("IR New", "BALANCE", null, null, null, null, List.of("990999"), List.of(TEST_A)),
                "analyzer.instrument.error.labUnitUnknown");
        String notAKind = jdbc.queryForObject("SELECT COALESCE((SELECT min(d.id) FROM clinlims.dictionary d JOIN"
                + " clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
                + " WHERE c.name <> 'INSTRUMENT_KIND'), (SELECT COALESCE(max(id), 0) + 1 FROM clinlims.dictionary))::text",
                String.class);
        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments")).content(objectMapper
                .writeValueAsString(Map.of("name", "IR New", "kindId", notAKind, "usedForTestIds", List.of(TEST_A)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.instrument.error.kindUnknown"));
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.analyzer WHERE name = 'IR New'", Integer.class));
    }

    @Test
    public void aNameInUseOrASerialNumberOfTheSameKindIsRefusedButARetiredInstrumentsAreFree() throws Exception {
        expectRefused(body("ir sysmex xn-550", "BALANCE", null, null, null, null, List.of(), List.of(TEST_A)),
                "analyzer.instrument.error.nameTaken");

        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments"))
                .content(body("IR Balance B-01", "BALANCE", null, "IR-SER-1", null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isCreated());
        expectRefused(body("IR Balance B-04", "BALANCE", null, "ir-ser-1", null, null, List.of(), List.of(TEST_A)),
                "analyzer.instrument.error.serialTaken");
        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments"))
                .content(body("IR Pipette P-1", "PIPETTE", null, "IR-SER-1", null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isCreated());
    }

    @Test
    public void aRetiredInstrumentIsNotRestoredWhileItsNameOrSerialNumberIsInUse() throws Exception {
        String id = json(mockMvc
                .perform(globalAdmin(post("/rest/analyzer/instruments")).content(
                        body("ir balance b-01", "BALANCE", null, null, null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();
        expectRestoreRefused("analyzer.instrument.error.nameTaken");

        mockMvc.perform(globalAdmin(put("/rest/analyzer/instruments/" + id))
                .content(body("IR Balance B-05", "BALANCE", null, "ir-ser-1", null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isOk());
        expectRestoreRefused("analyzer.instrument.error.serialTaken");

        mockMvc.perform(globalAdmin(put("/rest/analyzer/instruments/" + id))
                .content(body("IR Balance B-05", "BALANCE", null, "IR-SER-5", null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isOk());
        mockMvc.perform(globalAdmin(post("/rest/analyzer/analyzers/" + RETIRED + "/restore")))
                .andExpect(status().isNoContent());
        assertEquals("INACTIVE",
                jdbc.queryForObject("SELECT status FROM clinlims.analyzer WHERE id = " + RETIRED, String.class));
    }

    @Test
    public void anAnalyzerIsNotRenamedInItsSetupToANameAnotherInstrumentInUseHas() throws Exception {
        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments"))
                .content(body("IR Balance B-03", "BALANCE", null, null, null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isCreated());

        mockMvc.perform(globalAdmin(put("/rest/analyzer/analyzers/" + CONNECTED)).content(rename("ir balance b-03")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.instrument.error.nameTaken"));
        assertEquals("IR Sysmex XN-550",
                jdbc.queryForObject("SELECT name FROM clinlims.analyzer WHERE id = " + CONNECTED, String.class));

        mockMvc.perform(globalAdmin(put("/rest/analyzer/analyzers/" + CONNECTED)).content(rename("IR Balance B-01")))
                .andExpect(status().isOk());
        assertEquals("IR Balance B-01",
                jdbc.queryForObject("SELECT name FROM clinlims.analyzer WHERE id = " + CONNECTED, String.class));
    }

    @Test
    public void aNewAnalyzerIsNotAddedUnderANameAnotherInstrumentInUseHas() throws Exception {
        mockMvc.perform(globalAdmin(post("/rest/analyzer/analyzers")).content(
                "{\"name\":\"ir sysmex xn-550\",\"profileId\":\"any\",\"profileRevision\":1,\"testUnitIds\":[\""
                        + LAB_UNIT + "\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.instrument.error.nameTaken"));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.analyzer WHERE lower(name) = 'ir sysmex xn-550'", Integer.class));
    }

    @Test
    public void identicalCreatesSentTogetherSaveOneInstrument() throws Exception {
        String content = body("IR Twin", "BALANCE", null, null, null, null, List.of(), List.of(TEST_A));
        int requests = 4;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> codes = new ArrayList<>();
        try {
            List<Future<Integer>> sent = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                sent.add(pool.submit(() -> {
                    start.await();
                    return mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments")).content(content)).andReturn()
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

        codes.sort(null);
        assertEquals(List.of(201, 400, 400, 400), codes);
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.analyzer WHERE name = 'IR Twin'", Integer.class));
    }

    @Test
    public void aConnectedAnalyzerGetsItsDescriptionButKeepsTheNameItWasSetUpWith() throws Exception {
        JsonNode updated = json(mockMvc
                .perform(globalAdmin(put("/rest/analyzer/instruments/" + CONNECTED)).content(body("IR Renamed", "OTHER",
                        "Sysmex XN-550", "XN-1", "CHEM-01", "Haematology bench", List.of("990999"), List.of(TEST_A))))
                .andExpect(status().isOk()).andReturn());

        assertEquals("IR Sysmex XN-550", updated.path("name").asText());
        assertEquals("OTHER", updated.path("kindCode").asText());
        Map<String, Object> row = jdbc.queryForMap("SELECT name, location, serial_number, test_unit_ids,"
                + " used_for_test_ids, sends_results FROM clinlims.analyzer WHERE id = " + CONNECTED);
        assertEquals("IR Sysmex XN-550", row.get("name"));
        assertEquals("Haematology bench", row.get("location"));
        assertEquals("XN-1", row.get("serial_number"));
        assertEquals(LAB_UNIT, row.get("test_unit_ids"));
        assertNull(row.get("used_for_test_ids"));
        assertEquals(true, row.get("sends_results"));
    }

    @Test
    public void anInstrumentThatDoesNotSendResultsIsEditedRetiredAndRestoredButNeverSetUpOrDeleted() throws Exception {
        String id = json(mockMvc
                .perform(globalAdmin(post("/rest/analyzer/instruments")).content(body("IR Spectro S-1",
                        "SPECTROPHOTOMETER", null, null, null, null, List.of(), List.of(TEST_A))))
                .andExpect(status().isCreated()).andReturn()).path("id").asText();

        mockMvc.perform(globalAdmin(put("/rest/analyzer/instruments/" + id)).content(body("IR Spectro S-2",
                "SPECTROPHOTOMETER", "Hach DR6000", null, null, "Water lab", List.of(LAB_UNIT), List.of(TEST_B))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("IR Spectro S-2"))
                .andExpect(jsonPath("$.usedForTestIds[0]").value(TEST_B));

        mockMvc.perform(globalAdmin(put("/rest/analyzer/analyzers/" + id))
                .content("{\"name\":\"IR Spectro S-2\",\"profileId\":\"any\",\"profileRevision\":1,\"testUnitIds\":[\""
                        + LAB_UNIT + "\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.instrument.error.notConnected"));

        mockMvc.perform(globalAdmin(post("/rest/analyzer/analyzers/" + id + "/retire")))
                .andExpect(status().isNoContent());
        assertEquals("RETIRED",
                jdbc.queryForObject("SELECT status FROM clinlims.analyzer WHERE id = " + id, String.class));
        assertFalse(irNames(list("")).contains("IR Spectro S-2"));
        assertFalse(rowNamed(list("includeRetired=true"), "IR Spectro S-2").hasNonNull("serviceStatus"));

        mockMvc.perform(globalAdmin(post("/rest/analyzer/analyzers/" + id + "/restore")))
                .andExpect(status().isNoContent());
        assertEquals("IN_SERVICE", rowNamed(list(""), "IR Spectro S-2").path("serviceStatus").asText());

        mockMvc.perform(globalAdmin(delete("/rest/analyzer/analyzers/" + id))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("analyzer.instrument.error.neverDeleted"));
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.analyzer WHERE id = " + id, Integer.class));
    }

    @Test
    public void theRunsStillBeingWorkedOfAnInstrumentAreCountedForItsRetirement() throws Exception {
        insertRun(RUNS[0], "OPEN", CONNECTED);
        insertRun(RUNS[1], "HELD", CONNECTED);
        insertRun(RUNS[2], "COMPLETE", CONNECTED);
        insertRun(RUNS[3], "OPEN", RETIRED);

        mockMvc.perform(globalAdmin(get("/rest/analyzer/instruments/" + CONNECTED + "/open-runs")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.openRuns").value(2));
        mockMvc.perform(get("/rest/analyzer/instruments/" + CONNECTED + "/open-runs").with(admin()))
                .andExpect(status().isForbidden());
    }

    @Test
    public void onlyAnalyzerAdministrationRegistersAnInstrumentAndCsrfIsRequired() throws Exception {
        String content = body("IR Guarded", "BALANCE", null, null, null, null, List.of(), List.of(TEST_A));
        mockMvc.perform(post("/rest/analyzer/instruments").with(admin()).with(csrf())
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON)
                .content(content)).andExpect(status().isForbidden());
        mockMvc.perform(post("/rest/analyzer/instruments").with(user("admin").roles("GLOBAL_ADMIN", "ADMIN"))
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON)
                .content(content)).andExpect(status().isForbidden());
        mockMvc.perform(put("/rest/analyzer/instruments/" + CONNECTED).with(admin()).with(csrf())
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON)
                .content(content)).andExpect(status().isForbidden());
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.analyzer WHERE name = 'IR Guarded'", Integer.class));
        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments")).content(content))
                .andExpect(status().isCreated());
    }

    private void expectRefused(String content, String messageKey) throws Exception {
        mockMvc.perform(globalAdmin(post("/rest/analyzer/instruments")).content(content))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.messageKey").value(messageKey));
    }

    private void expectRestoreRefused(String messageKey) throws Exception {
        mockMvc.perform(globalAdmin(post("/rest/analyzer/analyzers/" + RETIRED + "/restore")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.messageKey").value(messageKey));
        assertEquals("RETIRED",
                jdbc.queryForObject("SELECT status FROM clinlims.analyzer WHERE id = " + RETIRED, String.class));
    }

    private static String rename(String name) {
        return "{\"name\":\"" + name + "\",\"testUnitIds\":[\"" + LAB_UNIT + "\"]}";
    }

    private JsonNode list(String query) throws Exception {
        return json(
                mockMvc.perform(get("/rest/analyzer/analyzers" + (query.isEmpty() ? "" : "?" + query)).with(admin()))
                        .andExpect(status().isOk()).andReturn())
                .path("analyzers");
    }

    private static List<String> irNames(JsonNode analyzers) {
        List<String> names = new ArrayList<>();
        analyzers.forEach(analyzer -> {
            if (analyzer.path("name").asText().startsWith("IR ")) {
                names.add(analyzer.path("name").asText());
            }
        });
        names.sort(null);
        return names;
    }

    private static JsonNode rowNamed(JsonNode analyzers, String name) {
        for (JsonNode analyzer : analyzers) {
            if (name.equals(analyzer.path("name").asText())) {
                return analyzer;
            }
        }
        throw new AssertionError("Not listed: " + name);
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private String body(String name, String kindCode, String makeModel, String serialNumber, String assetTag,
            String location, List<String> labUnitIds, List<String> usedForTestIds) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("name", name);
        body.put("kindId", kindCode == null ? null : kindId(kindCode));
        body.put("makeModel", makeModel);
        body.put("serialNumber", serialNumber);
        body.put("assetTag", assetTag);
        body.put("location", location);
        body.put("labUnitIds", labUnitIds);
        body.put("usedForTestIds", usedForTestIds);
        return objectMapper.writeValueAsString(body);
    }

    private String kindId(String code) {
        return jdbc.queryForObject(
                "SELECT d.id::text FROM clinlims.dictionary d JOIN clinlims.dictionary_category c"
                        + " ON c.id = d.dictionary_category_id WHERE c.name = 'INSTRUMENT_KIND' AND d.local_abbrev = ?",
                String.class, code);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }

    private static MockHttpServletRequestBuilder globalAdmin(MockHttpServletRequestBuilder request) {
        return request.with(user("admin").roles("GLOBAL_ADMIN", "ADMIN")).with(csrf())
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON);
    }

    private static UserSessionData sessionUser() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));
        return sessionData;
    }

    private void insertTest(String id, String name, String active) {
        jdbc.update("INSERT INTO clinlims.test (id, name, description, is_active, test_section_id, guid) VALUES (" + id
                + ", ?, ?, ?, " + LAB_UNIT + ", ?)", name, name, active, "ir-" + id);
    }

    private void insertRun(long id, String state, String analyzerId) {
        jdbc.update(
                "INSERT INTO clinlims.result_run (id, source, state, analyzer_id, row_count, opened_at,"
                        + " last_activity_at) VALUES (?, 'ANALYZER', ?, CAST(? AS numeric), 0, now(), now())",
                id, state, analyzerId);
    }

    private void removeFixtures() {
        jdbc.update("DELETE FROM clinlims.result_run WHERE id IN (" + RUNS[0] + ", " + RUNS[1] + ", " + RUNS[2] + ", "
                + RUNS[3] + ")");
        jdbc.update(
                "DELETE FROM clinlims.analyzer WHERE name LIKE 'IR %' OR id IN (" + CONNECTED + ", " + RETIRED + ")");
        jdbc.update("DELETE FROM clinlims.test WHERE id IN (" + TEST_A + ", " + TEST_B + ", " + TEST_INACTIVE + ")");
        jdbc.update("DELETE FROM clinlims.test_section WHERE id = " + LAB_UNIT);
        jdbc.update("DELETE FROM clinlims.localization WHERE id = " + LOCALIZATION);
    }
}
