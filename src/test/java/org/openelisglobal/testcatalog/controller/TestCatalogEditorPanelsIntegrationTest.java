package org.openelisglobal.testcatalog.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.LocalizationServiceImpl;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testcatalog.controller.rest.TestCatalogEditorRestController;
import org.openelisglobal.testcatalog.controller.rest.TestCatalogEditorRestController.MembershipItem;
import org.openelisglobal.testcatalog.controller.rest.TestCatalogEditorRestController.PanelMembership;
import org.openelisglobal.testcatalog.controller.rest.TestCatalogEditorRestController.PanelMembershipUpdate;
import org.openelisglobal.testcatalog.controller.rest.TestCatalogEditorRestController.PanelOption;
import org.openelisglobal.testcatalog.controller.rest.TestCatalogEditorRestController.TestPanelsResponse;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultinterpretation.service.TestResultInterpretationService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

/**
 * OGC-949 M9 / OGC-980..982 — Panels section API, round-tripped against a real
 * DB. Verifies a test's panel memberships read, the add/reposition/remove
 * reconcile (persisted to panel_item), the panel list + preview, and the 404
 * guards. Uses existing (Liquibase-seeded) panels — seeding a new panel needs
 * the full orderable-panel scaffolding (localization + modules + roles).
 */
public class TestCatalogEditorPanelsIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long TEST_ID = 95451L;

    /**
     * The two panels these tests operate on are seeded here rather than taken from
     * whatever Liquibase left behind: under a full-suite run earlier classes can
     * leave fewer than two active panels, which used to skip this class entirely.
     */
    private static final long PANEL_A_ID = 95452L;

    private static final long PANEL_B_ID = 95453L;

    private static final long SAMPLE_TYPE_ID = 95454L;

    @Autowired
    private TestService testService;
    @Autowired
    private TestResultComponentService componentService;
    @Autowired
    private TestResultInterpretationService interpretationService;
    @Autowired
    private TestResultService testResultService;
    @Autowired
    private org.openelisglobal.resultlimit.service.ResultLimitService resultLimitService;
    @Autowired
    private org.openelisglobal.testcatalog.service.RangeCoverageValidationService coverageService;
    @Autowired
    private org.openelisglobal.testsamplehandling.service.TestSampleHandlingService handlingService;
    @Autowired
    private org.openelisglobal.analyzer.service.AnalyzerService analyzerService;
    @Autowired
    private org.openelisglobal.typeofsample.service.TypeOfSampleService typeOfSampleService;
    @Autowired
    private org.openelisglobal.typeofsample.service.TypeOfSampleTestService typeOfSampleTestService;
    @Autowired
    private org.openelisglobal.testterminology.service.TestTerminologyMappingService terminologyService;
    @Autowired
    private org.openelisglobal.panel.service.PanelService panelService;
    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private org.openelisglobal.panelitem.service.PanelItemService panelItemService;
    @Autowired
    private javax.sql.DataSource dataSource;

    private TestCatalogEditorRestController controller;
    private JdbcTemplate jdbc;
    private String panelAId;
    private String panelBId;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        controller = new TestCatalogEditorRestController(testService, componentService, interpretationService,
                testResultService, resultLimitService, coverageService, handlingService, analyzerService,
                typeOfSampleService, typeOfSampleTestService, terminologyService, panelService, panelItemService);
        cleanup();
        panelAId = seedPanel(PANEL_A_ID, "PanelsITAlpha");
        panelBId = seedPanel(PANEL_B_ID, "PanelsITBeta");
        jdbc.update(
                "INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated)"
                        + " VALUES (?, ?, ?, 'Y', ?, NOW())",
                TEST_ID, "PanelsIT", "PanelsIT desc", UUID.randomUUID().toString());
    }

    @After
    public void tearDown() {
        cleanup();
    }

    /**
     * Sample types are ambient data here — the derived-sample-type assertions only
     * need one to exist. Other classes' DBUnit datasets empty the table, so seed
     * one when it is missing rather than reading whatever happens to be there.
     */
    private Long ensureSampleType() {
        java.util.List<Long> existing = jdbc.queryForList("SELECT id FROM clinlims.type_of_sample ORDER BY id LIMIT 1",
                Long.class);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        Localization nameLocalization = LocalizationServiceImpl.createNewLocalization("PanelsITSampleType",
                "PanelsITSampleType", LocalizationServiceImpl.LocalizationType.TEST_NAME);
        nameLocalization.setSysUserId("1");
        String localizationId = localizationService.insert(nameLocalization);
        jdbc.update(
                "INSERT INTO clinlims.type_of_sample (id, description, name_localization_id, is_active, lastupdated)"
                        + " VALUES (?, ?, ?, true, NOW())",
                SAMPLE_TYPE_ID, "PanelsITSampleType", Long.parseLong(localizationId));
        typeOfSampleService.clearCache();
        return SAMPLE_TYPE_ID;
    }

    private void refreshPanelLists() {
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.PANELS);
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.PANELS_ACTIVE);
        DisplayListService.getInstance().refreshList(DisplayListService.ListType.PANELS_INACTIVE);
    }

    private String seedPanel(long id, String name) {
        Localization nameLocalization = LocalizationServiceImpl.createNewLocalization(name, name,
                LocalizationServiceImpl.LocalizationType.PANEL_NAME);
        nameLocalization.setSysUserId("1");
        String localizationId = localizationService.insert(nameLocalization);
        jdbc.update(
                "INSERT INTO clinlims.panel (id, name, description, is_active, sort_order, domain,"
                        + " name_localization_id, lastupdated) VALUES (?, ?, ?, 'Y', 1, 'CLINICAL', ?, NOW())",
                id, name, name, Long.parseLong(localizationId));
        refreshPanelLists();
        return String.valueOf(id);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.panel_item WHERE test_id = ?", TEST_ID);
        jdbc.update("DELETE FROM clinlims.test WHERE id = ?", TEST_ID);
        java.util.List<Long> seededSampleTypeLocalizations = jdbc.queryForList(
                "SELECT name_localization_id FROM clinlims.type_of_sample WHERE id = ?", Long.class, SAMPLE_TYPE_ID);
        jdbc.update("DELETE FROM clinlims.sampletype_test WHERE sample_type_id = ?", SAMPLE_TYPE_ID);
        jdbc.update("DELETE FROM clinlims.sampletype_panel WHERE sample_type_id = ?", SAMPLE_TYPE_ID);
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE id = ?", SAMPLE_TYPE_ID);
        for (Long localizationId : seededSampleTypeLocalizations) {
            if (localizationId != null) {
                jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id = ?", localizationId);
                jdbc.update("DELETE FROM clinlims.localization WHERE id = ?", localizationId);
            }
        }
        typeOfSampleService.clearCache();
        for (long panelId : new long[] { PANEL_A_ID, PANEL_B_ID }) {
            java.util.List<Long> localizationIds = jdbc
                    .queryForList("SELECT name_localization_id FROM clinlims.panel WHERE id = ?", Long.class, panelId);
            jdbc.update("DELETE FROM clinlims.panel_item WHERE panel_id = ?", panelId);
            jdbc.update("DELETE FROM clinlims.sampletype_panel WHERE panel_id = ?", panelId);
            jdbc.update("DELETE FROM clinlims.panel_terminology_mapping WHERE panel_id = ?", panelId);
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", panelId);
            for (Long localizationId : localizationIds) {
                if (localizationId != null) {
                    jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id = ?", localizationId);
                    jdbc.update("DELETE FROM clinlims.localization WHERE id = ?", localizationId);
                }
            }
        }
        refreshPanelLists();
    }

    private String testId() {
        return String.valueOf(TEST_ID);
    }

    private static MockHttpServletRequest authedRequest() {
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        return request;
    }

    private TestPanelsResponse put(MembershipItem... items) {
        PanelMembershipUpdate body = new PanelMembershipUpdate();
        body.memberships = new java.util.ArrayList<>();
        for (MembershipItem i : items) {
            body.memberships.add(i);
        }
        return controller.saveTestPanels(testId(), body, authedRequest()).getBody();
    }

    private static MembershipItem membership(String panelId, Integer position) {
        MembershipItem item = new MembershipItem();
        item.panelId = panelId;
        item.position = position;
        return item;
    }

    private PanelMembership find(TestPanelsResponse resp, String panelId) {
        return resp.memberships.stream().filter(m -> panelId.equals(m.panelId)).findFirst().orElse(null);
    }

    private Long membershipRowCount(String panelId) {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.panel_item WHERE test_id = ? AND panel_id = ?",
                Long.class, TEST_ID, Long.parseLong(panelId));
    }

    @org.junit.Test
    public void getTestPanels_emptyWhenNoMemberships() {
        ResponseEntity<TestPanelsResponse> resp = controller.getTestPanels(testId());
        assertEquals(200, resp.getStatusCode().value());
        assertTrue(resp.getBody().memberships.isEmpty());
    }

    @org.junit.Test
    public void saveAndGet_addsTestToPanelsWithPositions() {
        put(membership(panelAId, 5), membership(panelBId, 3));
        TestPanelsResponse loaded = controller.getTestPanels(testId()).getBody();
        assertEquals(2, loaded.memberships.size());
        assertEquals(Integer.valueOf(5), find(loaded, panelAId).position);
        assertEquals(Integer.valueOf(3), find(loaded, panelBId).position);
    }

    @org.junit.Test
    public void reposition_andRemove_persists() {
        put(membership(panelAId, 5), membership(panelBId, 3));
        // Keep only panel A, at a new position → B is removed. B would be left
        // with no tests, so it is inactive first (OGC-1456).
        jdbc.update("UPDATE clinlims.panel SET is_active = 'N' WHERE id = ?", PANEL_B_ID);
        put(membership(panelAId, 9));
        TestPanelsResponse loaded = controller.getTestPanels(testId()).getBody();
        assertEquals(1, loaded.memberships.size());
        assertEquals(Integer.valueOf(9), find(loaded, panelAId).position);
        assertEquals(Long.valueOf(1L), membershipRowCount(panelAId));
        assertEquals(Long.valueOf(0L), membershipRowCount(panelBId));
    }

    /**
     * OGC-1798: the Panels section sends no position for a row the user did not
     * touch. Saving leaves this test where it stands in that panel, and a panel
     * joined without a position takes the test after its positioned tests, never at
     * the panel's row number in this test's list.
     */
    @org.junit.Test
    public void aMembershipSavedWithoutAPositionKeepsItsPlace() {
        put(membership(panelAId, 5));
        put(membership(panelAId, null), membership(panelBId, null));
        TestPanelsResponse loaded = controller.getTestPanels(testId()).getBody();
        assertEquals("the untouched panel", Integer.valueOf(5), find(loaded, panelAId).position);
        assertNull("the panel joined without a position", find(loaded, panelBId).position);
    }

    @org.junit.Test
    public void listPanels_includesSeededPanels() {
        boolean found = false;
        for (PanelOption o : controller.listPanels(false)) {
            if (panelAId.equals(o.id)) {
                found = true;
            }
        }
        assertTrue("the seeded panel should appear in the typeahead list", found);
    }

    /**
     * OGC-224 — the list endpoint carries the management fields the Panels list
     * renders: domain (backfilled CLINICAL by liquibase 074), test count, derived
     * sample types (from member tests — panels store none), and the active flag.
     * The picker contract ({id, name}) stays untouched.
     */
    @org.junit.Test
    public void listPanels_managementFields_domainTestCountAndDerivedSampleTypes() {
        Long sampleTypeId = ensureSampleType();
        jdbc.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id) VALUES (952224, ?, ?)",
                sampleTypeId, TEST_ID);
        // the test->sample-type map is a lazy singleton cache; the jdbc seed
        // above is invisible to it until cleared
        typeOfSampleService.clearCache();
        try {
            put(membership(panelAId, 1));

            PanelOption row = controller.listPanels(true).stream().filter(o -> panelAId.equals(o.id)).findFirst()
                    .orElse(null);
            assertTrue("the panel must appear in the management list", row != null);
            assertEquals("existing panels backfill to CLINICAL", "CLINICAL", row.domain);
            assertTrue("the member test must be counted", row.testCount >= 1);
            assertTrue("sample types derive from the member tests", !row.sampleTypes.isEmpty());
            assertTrue("the panel is active", row.active);
        } finally {
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE id = 952224");
            typeOfSampleService.clearCache();
        }
    }

    /**
     * OGC-224 — the management list includes inactive panels only when asked
     * (includeInactive=true); the default stays active-only so the test editor's
     * add-to-panel typeahead never offers an inactive panel.
     */
    @org.junit.Test
    public void listPanels_includeInactiveGatesInactivePanels() {
        jdbc.update("UPDATE clinlims.panel SET is_active = 'N' WHERE id = ?", Long.parseLong(panelBId));
        try {
            boolean inDefault = controller.listPanels(false).stream().anyMatch(o -> panelBId.equals(o.id));
            boolean inManagement = controller.listPanels(true).stream().anyMatch(o -> panelBId.equals(o.id));
            assertTrue("default list must exclude the inactive panel", !inDefault);
            assertTrue("management list must include the inactive panel", inManagement);
        } finally {
            jdbc.update("UPDATE clinlims.panel SET is_active = 'Y' WHERE id = ?", Long.parseLong(panelBId));
        }
    }

    @org.junit.Test
    public void getPanelTestOrder_includesTheAddedTest() {
        put(membership(panelAId, 7));
        ResponseEntity<TestCatalogEditorRestController.PanelTestOrderResponse> resp = controller
                .getPanelTestOrder(panelAId);
        assertEquals(200, resp.getStatusCode().value());
        boolean found = resp.getBody().tests.stream().anyMatch(r -> testId().equals(r.testId));
        assertTrue("the added test should appear in the panel's test order", found);
    }

    @org.junit.Test
    public void panels_unknownTestOrPanelReturns404() {
        assertEquals(404, controller.getTestPanels("99999999").getStatusCode().value());
        assertEquals(404, controller.getPanelTestOrder("99999999").getStatusCode().value());
    }

    @org.junit.Test
    public void saveTestPanels_unknownPanelReturns422() {
        PanelMembershipUpdate body = new PanelMembershipUpdate();
        body.memberships = new java.util.ArrayList<>();
        body.memberships.add(membership(panelAId, 1));
        body.memberships.add(membership("99999999", 2));
        ResponseEntity<TestPanelsResponse> resp = controller.saveTestPanels(testId(), body, authedRequest());
        assertEquals(422, resp.getStatusCode().value());
        // The whole request is rejected — no partial write for the valid panel.
        assertEquals(Long.valueOf(0L), membershipRowCount(panelAId));
    }

    /**
     * Free-text panel creation (OGC-1112 FR-43) — create-if-not-exists, over HTTP
     * so the real bean (with its field-injected localization service) and Jackson
     * binding are exercised. A new name creates the panel (201); the SAME name
     * again returns the existing panel (200, same id) instead of a duplicate or the
     * previous blank 500 (uncaught LIMSDuplicateRecordException). The created panel
     * is immediately assignable and the membership round-trips.
     */
    @org.junit.Test
    public void createPanel_isCreateIfNotExists_andAssignable() throws Exception {
        org.openelisglobal.login.valueholder.UserSessionData usd = new org.openelisglobal.login.valueholder.UserSessionData();
        usd.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        try {
            org.springframework.test.web.servlet.MvcResult created = mockMvc
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/rest/test-catalog/panels")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"PanelsIT Freetext\"}").session(session))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                    .andReturn();
            String panelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();

            // same name again — the existing panel, not a duplicate, not a 500
            org.springframework.test.web.servlet.MvcResult again = mockMvc
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/rest/test-catalog/panels")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"PanelsIT Freetext\"}").session(session))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andReturn();
            org.junit.Assert.assertEquals(panelId,
                    json.readTree(again.getResponse().getContentAsString()).get("id").asText());
            Integer rows = jdbc.queryForObject("SELECT count(*) FROM clinlims.panel WHERE name = 'PanelsIT Freetext'",
                    Integer.class);
            org.junit.Assert.assertEquals(Integer.valueOf(1), rows);

            // the created panel is assignable and the membership persists
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/tests/" + testId() + "/panels")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"memberships\":[{\"panelId\":\"" + panelId + "\",\"position\":4}]}").session(session))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.memberships[0].panelId").value(panelId));
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .get("/rest/test-catalog/tests/" + testId() + "/panels").session(session))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.memberships[0].panelId").value(panelId));
        } finally {
            jdbc.update("DELETE FROM clinlims.panel_item WHERE test_id = ?", TEST_ID);
            jdbc.update("DELETE FROM clinlims.panel WHERE name = 'PanelsIT Freetext'");
        }
    }

    private static MockHttpSession authedSession() {
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return session;
    }

    /**
     * OGC-224 C2 — the panel envelope reads back the management fields; unknown and
     * non-numeric ids are 404s.
     */
    @org.junit.Test
    public void getPanel_envelope_and404Guards() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/rest/test-catalog/panels/" + panelAId).session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.id")
                        .value(panelAId))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.domain")
                        .value("CLINICAL"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.name")
                        .isNotEmpty());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/rest/test-catalog/panels/99999999").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/rest/test-catalog/panels/notanumber").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
    }

    /**
     * OGC-224 C2 — Basic Info rename updates BOTH name sources (PANEL.NAME and the
     * display localization order entry reads), and the response carries the saved
     * row.
     */
    @org.junit.Test
    public void savePanelBasicInfo_renameUpdatesNameAndLocalization() throws Exception {
        String originalName = jdbc.queryForObject("SELECT name FROM clinlims.panel WHERE id = ?", String.class,
                Long.parseLong(panelAId));
        try {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"PanelsIT Renamed\",\"description\":\"renamed by IT\"}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.name")
                            .value("PanelsIT Renamed"));
            assertEquals("PanelsIT Renamed", jdbc.queryForObject("SELECT name FROM clinlims.panel WHERE id = ?",
                    String.class, Long.parseLong(panelAId)));
            assertEquals("PanelsIT Renamed",
                    jdbc.queryForObject("SELECT lv.value FROM clinlims.localization_value lv"
                            + " JOIN clinlims.panel p ON p.name_localization_id = lv.localization_id"
                            + " WHERE p.id = ? AND lv.locale = 'en'", String.class, Long.parseLong(panelAId)));
            assertEquals("renamed by IT", jdbc.queryForObject("SELECT description FROM clinlims.panel WHERE id = ?",
                    String.class, Long.parseLong(panelAId)));
        } finally {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"" + originalName + "\",\"description\":\"" + originalName + "\"}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        }
    }

    /**
     * OGC-224 C2 — the FRS activation rules: a zero-test panel can never be
     * activated (422); once it has a member it can; deactivating is always allowed;
     * a create with active=false starts inactive.
     */
    @org.junit.Test
    public void savePanelBasicInfo_activationRules() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        org.springframework.test.web.servlet.MvcResult created = mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/test-catalog/panels")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PanelsIT Act\",\"active\":false}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn();
        String panelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        try {
            assertEquals("N", jdbc.queryForObject("SELECT is_active FROM clinlims.panel WHERE id = ?", String.class,
                    Long.parseLong(panelId)));

            // zero tests → activation is rejected, and the refusal says why
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"active\":true}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                            .value("activation.needsTest"));

            // give it a member test → activation succeeds
            put(membership(panelId, 1));
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"active\":true}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.active")
                            .value(true));

            // deactivating is always allowed
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"active\":false}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.active")
                            .value(false));
        } finally {
            jdbc.update("DELETE FROM clinlims.panel_item WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(panelId));
        }
    }

    /**
     * OGC-224 C3 — the panel-side Tests write: ordered membership round-trip (add,
     * reorder, remove), SAMPLETYPE_PANEL kept in sync with the derived sample-type
     * set on every write, and auto-activate honored only for the create flow's
     * first test.
     */
    @org.junit.Test
    public void savePanelTests_roundTrip_syncsSampleTypePanel_andAutoActivates() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        Long sampleTypeId = ensureSampleType();
        jdbc.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id) VALUES (952225, ?, ?)",
                sampleTypeId, TEST_ID);
        org.springframework.test.web.servlet.MvcResult created = mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/test-catalog/panels")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PanelsIT Tests\",\"active\":false}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn();
        String panelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        try {
            // create flow: first test + autoActivate → membership, sync, ACTIVE
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/tests")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"tests\":[{\"testId\":\"" + testId() + "\",\"position\":1}],\"autoActivate\":true}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.tests[0].testId").value(testId()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.panel.active").value(true));
            assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                    "SELECT count(*) FROM clinlims.sampletype_panel WHERE panel_id = ?" + " AND sample_type_id = ?",
                    Integer.class, Long.parseLong(panelId), sampleTypeId));

            // an active panel keeps at least one test (OGC-1456); once it is
            // deactivated, removing every test empties membership AND the junction,
            // and the active state is untouched (editing never auto-flips)
            jdbc.update("UPDATE clinlims.panel SET is_active = 'N' WHERE id = ?", Long.parseLong(panelId));
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/tests")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"tests\":[]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.panel.testCount").value(0))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.panel.active").value(false));
            assertEquals(Integer.valueOf(0),
                    jdbc.queryForObject("SELECT count(*) FROM clinlims.sampletype_panel WHERE panel_id = ?",
                            Integer.class, Long.parseLong(panelId)));
        } finally {
            jdbc.update("DELETE FROM clinlims.sampletype_panel WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.panel_item WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE id = 952225");
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(panelId));
        }
    }

    /**
     * OGC-224 C3 — the domain guard on BOTH sides of the one model: a test whose
     * domain differs from the panel's is rejected (422) by the panel-side Tests
     * write and by the test-side memberships write. OGC-1232: each refusal names
     * the panel's domain and the test that does not belong to it.
     */
    @org.junit.Test
    public void membershipWrites_rejectCrossDomainTests() throws Exception {
        jdbc.update("UPDATE clinlims.test SET domain = 'ENVIRONMENTAL' WHERE id = ?", TEST_ID);
        try {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/tests")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"tests\":[{\"testId\":\"" + testId() + "\",\"position\":1}]}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.domain").value("CLINICAL"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.tests[0].testId").value(testId()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.tests[0].domain").value("ENVIRONMENTAL"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.tests[0].name").isNotEmpty());
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/tests/" + testId() + "/panels")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"memberships\":[{\"panelId\":\"" + panelAId + "\",\"position\":1}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.domain").value("CLINICAL"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.panelId").value(panelAId))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.panelName").value("PanelsITAlpha"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.domainConflict.tests[0].testId").value(testId()));
            assertEquals(Long.valueOf(0L), membershipRowCount(panelAId));
        } finally {
            jdbc.update("UPDATE clinlims.test SET domain = 'CLINICAL' WHERE id = ?", TEST_ID);
        }
    }

    /**
     * OGC-224 C3 — the test-side memberships write (the other view of the one
     * model) also keeps SAMPLETYPE_PANEL in sync, including on removal.
     */
    @org.junit.Test
    public void saveTestPanels_syncsSampleTypePanel() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        Long sampleTypeId = ensureSampleType();
        jdbc.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id) VALUES (952226, ?, ?)",
                sampleTypeId, TEST_ID);
        org.springframework.test.web.servlet.MvcResult created = mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/test-catalog/panels")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PanelsIT SyncTS\",\"active\":false}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn();
        String panelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        try {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/tests/" + testId() + "/panels")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"memberships\":[{\"panelId\":\"" + panelId + "\",\"position\":1}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                    "SELECT count(*) FROM clinlims.sampletype_panel WHERE panel_id = ?" + " AND sample_type_id = ?",
                    Integer.class, Long.parseLong(panelId), sampleTypeId));

            // dropping the membership from the test side clears the junction too
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/tests/" + testId() + "/panels")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"memberships\":[]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertEquals(Integer.valueOf(0),
                    jdbc.queryForObject("SELECT count(*) FROM clinlims.sampletype_panel WHERE panel_id = ?",
                            Integer.class, Long.parseLong(panelId)));
        } finally {
            jdbc.update("DELETE FROM clinlims.sampletype_panel WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.panel_item WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE id = 952226");
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(panelId));
        }
    }

    /**
     * OGC-1798: the lab-order search reads a panel's sample types through the
     * sample-type cache, which holds active panels only. A panel that gains a test
     * from either side of the one model, and a new panel that its first test
     * activates, are seen through a cache that was built before the write.
     */
    @Test
    public void panelWritesAreSeenThroughTheSampleTypeCacheAtOnce() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        String sampleTypeId = String.valueOf(ensureSampleType());
        jdbc.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id) VALUES (952227, ?, ?)",
                Long.parseLong(sampleTypeId), TEST_ID);
        String createdPanelId = null;
        try {
            typeOfSampleService.getTypeOfSampleForPanelId(panelAId);
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/tests")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"tests\":[{\"testId\":\"" + testId() + "\",\"position\":1}]}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertEquals("the panel given a test", List.of(sampleTypeId), cachedSampleTypeIds(panelAId));

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/tests/" + testId() + "/panels")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"memberships\":[{\"panelId\":\"" + panelAId + "\",\"position\":1},{\"panelId\":\""
                            + panelBId + "\",\"position\":2}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertEquals("the panel the test joins", List.of(sampleTypeId), cachedSampleTypeIds(panelBId));

            org.springframework.test.web.servlet.MvcResult created = mockMvc
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/rest/test-catalog/panels")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"PanelsIT Cached\",\"active\":false}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                    .andReturn();
            createdPanelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
            typeOfSampleService.getTypeOfSampleForPanelId(panelAId);
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + createdPanelId + "/tests")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"tests\":[{\"testId\":\"" + testId() + "\",\"position\":1}],\"autoActivate\":true}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertEquals("the new panel its first test activates", List.of(sampleTypeId),
                    cachedSampleTypeIds(createdPanelId));
        } finally {
            if (createdPanelId != null) {
                jdbc.update("DELETE FROM clinlims.sampletype_panel WHERE panel_id = ?", Long.parseLong(createdPanelId));
                jdbc.update("DELETE FROM clinlims.panel_item WHERE panel_id = ?", Long.parseLong(createdPanelId));
                jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(createdPanelId));
            }
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE id = 952227");
        }
    }

    private List<String> cachedSampleTypeIds(String panelId) {
        List<TypeOfSample> types = typeOfSampleService.getTypeOfSampleForPanelId(panelId);
        return types == null ? List.of() : types.stream().map(TypeOfSample::getId).toList();
    }

    /**
     * OGC-224 C3 — without the create-flow flag a first test never auto-flips the
     * active state (editing an existing panel preserves it as-is).
     */
    @org.junit.Test
    public void savePanelTests_noAutoActivateOutsideCreateFlow() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        org.springframework.test.web.servlet.MvcResult created = mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/test-catalog/panels")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PanelsIT NoAuto\",\"active\":false}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn();
        String panelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        try {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/tests")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"tests\":[{\"testId\":\"" + testId() + "\",\"position\":1}]}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.panel.active").value(false));
        } finally {
            jdbc.update("DELETE FROM clinlims.panel_item WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(panelId));
        }
    }

    /**
     * OGC-224 C2 — domain writes are validated: an unknown domain is 422, and the
     * domain can never move away from existing member tests (a panel never mixes
     * domains). OGC-1232: the refusal names the requested domain and every member
     * test that stands in the way, and leaves the stored domain alone.
     */
    @org.junit.Test
    public void savePanelBasicInfo_domainValidationAndMemberGuard() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"domain\":\"BOGUS\"}")
                .session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isUnprocessableEntity());

        // TEST_ID's test.domain defaults to CLINICAL — with it as a member,
        // moving the panel to ENVIRONMENTAL would mix domains → 422 whose body
        // names that test and its domain
        put(membership(panelAId, 1));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"domain\":\"ENVIRONMENTAL\"}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isUnprocessableEntity())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.domainConflict.domain").value("ENVIRONMENTAL"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.domainConflict.tests.length()").value(1))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.domainConflict.tests[0].testId").value(testId()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.domainConflict.tests[0].domain").value("CLINICAL"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.domainConflict.tests[0].name").isNotEmpty());
        assertEquals("a refused move leaves the stored domain alone", "CLINICAL", jdbc.queryForObject(
                "SELECT domain FROM clinlims.panel WHERE id = ?", String.class, Long.parseLong(panelAId)));

        // the editor sends every field on each save: a rename that travels with a
        // refused domain change must not be written either (it used to reach the
        // display localization before the guard refused)
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(
                        "{\"name\":\"PanelsIT Moved\",\"description\":\"moved\",\"domain\":\"ENVIRONMENTAL\",\"active\":false}")
                .session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isUnprocessableEntity())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                        .value("domain.conflict"));
        assertEquals("PanelsITAlpha", jdbc.queryForObject("SELECT name FROM clinlims.panel WHERE id = ?", String.class,
                Long.parseLong(panelAId)));
        assertEquals("PanelsITAlpha",
                jdbc.queryForObject("SELECT lv.value FROM clinlims.localization_value lv"
                        + " JOIN clinlims.panel p ON p.name_localization_id = lv.localization_id"
                        + " WHERE p.id = ? AND lv.locale = 'en'", String.class, Long.parseLong(panelAId)));
        assertEquals("PanelsITAlpha", jdbc.queryForObject("SELECT description FROM clinlims.panel WHERE id = ?",
                String.class, Long.parseLong(panelAId)));

        // the members' own domain is always acceptable
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"domain\":\"CLINICAL\"}")
                .session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.domain")
                        .value("CLINICAL"));
    }

    /**
     * OGC-1232 — every Basic Info refusal names its rule, and a name the panel
     * already carries is never one: a panel created elsewhere with a name longer
     * than the editor's 20-character limit stays editable, while an actual rename
     * to such a name is refused with the reason and writes nothing.
     */
    @org.junit.Test
    public void savePanelBasicInfo_namesEveryRefusal_andKeepsLongExistingNamesEditable() throws Exception {
        long longNamedId = 95455L;
        String longName = "PanelsITLongName12345";
        assertEquals(21, longName.length());
        seedPanel(longNamedId, longName);
        String longNamedPanel = String.valueOf(longNamedId);
        try {
            // unchanged 21-character name + a domain change on a zero-member panel → 200
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + longNamedPanel + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"" + longName + "\",\"description\":\"" + longName
                            + "\",\"domain\":\"VECTOR\",\"active\":false}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.domain")
                            .value("VECTOR"));
            assertEquals("VECTOR",
                    jdbc.queryForObject("SELECT domain FROM clinlims.panel WHERE id = ?", String.class, longNamedId));

            // an actual rename to 21 characters is refused, by name, and writes nothing
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"PanelsITAlphaRenamed1\",\"description\":\"kept\"}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                            .value("name.tooLong"));
            assertEquals("PanelsITAlpha", jdbc.queryForObject("SELECT name FROM clinlims.panel WHERE id = ?",
                    String.class, Long.parseLong(panelAId)));
            assertEquals("PanelsITAlpha", jdbc.queryForObject("SELECT description FROM clinlims.panel WHERE id = ?",
                    String.class, Long.parseLong(panelAId)));

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"name\":\"  \"}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                            .value("name.required"));

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"description\":\"" + "d".repeat(61) + "\"}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                            .value("description.tooLong"));

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"domain\":\"MARINE\"}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                            .value("domain.unknown"));
        } finally {
            java.util.List<Long> localizationIds = jdbc.queryForList(
                    "SELECT name_localization_id FROM clinlims.panel WHERE id = ?", Long.class, longNamedId);
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", longNamedId);
            for (Long localizationId : localizationIds) {
                jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id = ?", localizationId);
                jdbc.update("DELETE FROM clinlims.localization WHERE id = ?", localizationId);
            }
            refreshPanelLists();
        }
    }

    /**
     * OGC-1234: a description may repeat another panel's (it used to fail the save
     * with a blank 500), while a rename onto another panel's name, in any letter
     * case, is refused as name.duplicate and writes nothing, the display
     * localization included.
     */
    @org.junit.Test
    public void savePanelBasicInfo_sharedDescriptionSaves_andRenameOntoAnotherPanelsNameIsRefused() throws Exception {
        long panelA = Long.parseLong(panelAId);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"name\":\"PanelsITAlpha\",\"description\":\"PanelsITBeta\"}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.description")
                        .value("PanelsITBeta"));
        assertEquals("PanelsITBeta",
                jdbc.queryForObject("SELECT description FROM clinlims.panel WHERE id = ?", String.class, panelA));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/rest/test-catalog/panels/" + panelAId + "/basic-info")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"name\":\"panelsitbeta\",\"description\":\"changed\"}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isUnprocessableEntity())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refusal")
                        .value("name.duplicate"));
        assertEquals("PanelsITAlpha",
                jdbc.queryForObject("SELECT name FROM clinlims.panel WHERE id = ?", String.class, panelA));
        assertEquals("PanelsITBeta",
                jdbc.queryForObject("SELECT description FROM clinlims.panel WHERE id = ?", String.class, panelA));
        assertEquals("PanelsITAlpha",
                jdbc.queryForObject("SELECT lv.value FROM clinlims.localization_value lv"
                        + " JOIN clinlims.panel p ON p.name_localization_id = lv.localization_id"
                        + " WHERE p.id = ? AND lv.locale = 'en'", String.class, panelA));
    }

    /**
     * OGC-224 C4 — the panel terminology mapper: reconcile keyed (source, code)
     * with reactivation, WHONET accepted, validation 422s, and panel.loinc kept
     * denormalized to the SAME_AS LOINC mapping (the FHIR routing key) — cleared
     * when the mapping is removed, restored on re-add without a unique violation.
     */
    @org.junit.Test
    public void panelTerminology_reconcile_andLoincDenormalization() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        org.springframework.test.web.servlet.MvcResult created = mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/test-catalog/panels")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PanelsIT Terms\",\"active\":false}").session(authedSession()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn();
        String panelId = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        try {
            // LOINC (primary) + WHONET both accepted; loinc denormalizes
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/terminology")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"mappings\":[{\"source\":\"LOINC\",\"code\":\"24331-1\","
                            + "\"relationship\":\"SAME_AS\"},{\"source\":\"WHONET\",\"code\":\"WN-1\"}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.mappings.length()").value(2));
            assertEquals("24331-1", jdbc.queryForObject("SELECT loinc FROM clinlims.panel WHERE id = ?", String.class,
                    Long.parseLong(panelId)));

            // dropping the LOINC mapping soft-deletes it and clears panel.loinc
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/terminology")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"mappings\":[{\"source\":\"WHONET\",\"code\":\"WN-1\"}]}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.mappings.length()").value(1));
            assertEquals(null, jdbc.queryForObject("SELECT loinc FROM clinlims.panel WHERE id = ?", String.class,
                    Long.parseLong(panelId)));
            assertEquals("N",
                    jdbc.queryForObject(
                            "SELECT is_active FROM clinlims.panel_terminology_mapping"
                                    + " WHERE panel_id = ? AND source = 'LOINC' AND code = '24331-1'",
                            String.class, Long.parseLong(panelId)));

            // re-adding the same (source, code) reactivates — no unique collision
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/terminology")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"mappings\":[{\"source\":\"LOINC\",\"code\":\"24331-1\","
                            + "\"relationship\":\"SAME_AS\"}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertEquals(Integer.valueOf(1),
                    jdbc.queryForObject(
                            "SELECT count(*) FROM clinlims.panel_terminology_mapping"
                                    + " WHERE panel_id = ? AND source = 'LOINC' AND code = '24331-1'",
                            Integer.class, Long.parseLong(panelId)));
            assertEquals("24331-1", jdbc.queryForObject("SELECT loinc FROM clinlims.panel WHERE id = ?", String.class,
                    Long.parseLong(panelId)));

            // validation: a source longer than its column and in-request duplicates are
            // 422s
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/terminology")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"mappings\":[{\"source\":\"ABCDEFGHIJKLMNOPQRSTU\",\"code\":\"1\"}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity());
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/rest/test-catalog/panels/" + panelId + "/terminology")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content("{\"mappings\":[{\"source\":\"LOINC\",\"code\":\"1\"},"
                            + "{\"source\":\"LOINC\",\"code\":\"1\"}]}")
                    .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                            .isUnprocessableEntity());
        } finally {
            jdbc.update("DELETE FROM clinlims.panel_terminology_mapping WHERE panel_id = ?", Long.parseLong(panelId));
            jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(panelId));
        }
    }

    /**
     * OGC-224 C4 — the liquibase backfill seeded a SAME_AS LOINC mapping for every
     * panel that already carried a PANEL.LOINC (deprecate-in-place).
     */
    @org.junit.Test
    public void panelTerminology_backfillCoversExistingLoincs() {
        assertEquals("the backfill changeset must have run", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.databasechangelog WHERE id = ?", Integer.class,
                        "OGC-224-panel-loinc-mapping-backfill"));
        // The backfill only promises coverage for panels that existed when it ran, so
        // exclude anything written afterwards — other tests in the suite create
        // panels of their own, and counting those made this assertion depend on run
        // order rather than on the migration.
        Integer unmapped = jdbc
                .queryForObject(
                        "SELECT count(*) FROM clinlims.panel p WHERE p.loinc IS NOT NULL AND length(trim(p.loinc)) > 0"
                                + " AND p.lastupdated < (SELECT dateexecuted FROM clinlims.databasechangelog"
                                + " WHERE id = 'OGC-224-panel-loinc-mapping-backfill')"
                                + " AND NOT EXISTS (SELECT 1 FROM clinlims.panel_terminology_mapping m"
                                + " WHERE m.panel_id = p.id AND m.source = 'LOINC' AND m.code = trim(p.loinc))",
                        Integer.class);
        assertEquals(Integer.valueOf(0), unmapped);
    }

    /**
     * OGC-224 C5 / OGC-1140 — a panel created inline from a test inherits that
     * test's domain and is Active on creation (the test becomes its first member).
     * An absent or unknown domain falls back to CLINICAL, the launch scope, so the
     * historic name-only contract keeps working.
     */
    @org.junit.Test
    public void createPanel_inheritsDomain_andDefaultsClinical() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        String inherited = null;
        String legacy = null;
        try {
            org.springframework.test.web.servlet.MvcResult envCreated = mockMvc
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/rest/test-catalog/panels")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"PanelsIT Env\",\"domain\":\"ENVIRONMENTAL\"}")
                            .session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                    .andReturn();
            inherited = json.readTree(envCreated.getResponse().getContentAsString()).get("id").asText();
            assertEquals("ENVIRONMENTAL", jdbc.queryForObject("SELECT domain FROM clinlims.panel WHERE id = ?",
                    String.class, Long.parseLong(inherited)));
            // Active on creation (OGC-1140) — the caller adds the test right after
            assertEquals("Y", jdbc.queryForObject("SELECT is_active FROM clinlims.panel WHERE id = ?", String.class,
                    Long.parseLong(inherited)));

            // the historic name-only payload still works and lands CLINICAL
            org.springframework.test.web.servlet.MvcResult legacyCreated = mockMvc
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/rest/test-catalog/panels")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"PanelsIT NoDom\"}").session(authedSession()))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                    .andReturn();
            legacy = json.readTree(legacyCreated.getResponse().getContentAsString()).get("id").asText();
            assertEquals("CLINICAL", jdbc.queryForObject("SELECT domain FROM clinlims.panel WHERE id = ?", String.class,
                    Long.parseLong(legacy)));
        } finally {
            for (String id : new String[] { inherited, legacy }) {
                if (id != null) {
                    jdbc.update("DELETE FROM clinlims.panel WHERE id = ?", Long.parseLong(id));
                }
            }
        }
    }

    /**
     * Renaming a panel on Basic Info changes its English name only; the French
     * name, set on Localization, is kept. It used to be overwritten with the
     * English one.
     */
    @Test
    public void renamingAPanelKeepsItsFrenchName() {
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "localizationService",
                localizationService);
        jdbc.update(
                "UPDATE clinlims.localization_value SET value = 'PanelsITAlpha FR' WHERE locale = 'fr'"
                        + " AND localization_id = (SELECT name_localization_id FROM clinlims.panel WHERE id = ?)",
                PANEL_A_ID);

        TestCatalogEditorRestController.PanelBasicInfoRequest body = new TestCatalogEditorRestController.PanelBasicInfoRequest();
        body.name = "PanelsITAlphaRenamed";
        assertEquals(200, controller.savePanelBasicInfo(panelAId, body, authedRequest()).getStatusCode().value());

        assertEquals("PanelsITAlphaRenamed", panelName(PANEL_A_ID, "en"));
        assertEquals("PanelsITAlpha FR", panelName(PANEL_A_ID, "fr"));
    }

    private String panelName(long panelId, String locale) {
        return jdbc.queryForObject(
                "SELECT lv.value FROM clinlims.panel p JOIN clinlims.localization_value lv"
                        + " ON lv.localization_id = p.name_localization_id WHERE p.id = ? AND lv.locale = ?",
                String.class, panelId, locale);
    }

    private org.springframework.test.web.servlet.MvcResult send(String method, String url, String body)
            throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .request(org.springframework.http.HttpMethod.valueOf(method), url)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body)
                .session(authedSession())).andReturn();
    }

    private com.fasterxml.jackson.databind.JsonNode json(org.springframework.test.web.servlet.MvcResult result)
            throws Exception {
        String content = result.getResponse().getContentAsString();
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(content.isEmpty() ? "{}" : content);
    }

    private String testsBody(String... testIds) {
        StringBuilder body = new StringBuilder("{\"tests\":[");
        for (int i = 0; i < testIds.length; i++) {
            body.append(i == 0 ? "" : ",").append("{\"testId\":\"").append(testIds[i]).append("\",\"position\":")
                    .append(i + 1).append("}");
        }
        return body.append("]}").toString();
    }

    /** OGC-1456: an active panel never ends up with zero tests. */
    @org.junit.Test
    public void savePanelTests_refusesToEmptyAnActivePanel() throws Exception {
        String url = "/rest/test-catalog/panels/" + panelAId + "/tests";
        assertEquals(200, send("PUT", url, testsBody(testId())).getResponse().getStatus());

        org.springframework.test.web.servlet.MvcResult refused = send("PUT", url, "{\"tests\":[]}");

        assertEquals(422, refused.getResponse().getStatus());
        assertEquals("tests.activeNeedsTest", json(refused).path("refusal").asText());
        assertEquals(Long.valueOf(1L), membershipRowCount(panelAId));
    }

    @org.junit.Test
    public void savePanelTests_emptiesAnInactivePanel() throws Exception {
        String url = "/rest/test-catalog/panels/" + panelAId + "/tests";
        assertEquals(200, send("PUT", url, testsBody(testId())).getResponse().getStatus());
        jdbc.update("UPDATE clinlims.panel SET is_active = 'N' WHERE id = ?", PANEL_A_ID);

        assertEquals(200, send("PUT", url, "{\"tests\":[]}").getResponse().getStatus());
        assertEquals(Long.valueOf(0L), membershipRowCount(panelAId));
    }

    /**
     * OGC-1456: the picker hides inactive tests and the server agrees; a member
     * that was deactivated after it joined stays and does not block the save.
     */
    @org.junit.Test
    public void savePanelTests_refusesToAddAnInactiveTest_butKeepsAnInactiveMember() throws Exception {
        String url = "/rest/test-catalog/panels/" + panelAId + "/tests";
        jdbc.update("UPDATE clinlims.test SET is_active = 'N' WHERE id = ?", TEST_ID);

        org.springframework.test.web.servlet.MvcResult refused = send("PUT", url, testsBody(testId()));
        assertEquals(422, refused.getResponse().getStatus());
        assertEquals("tests.inactive", json(refused).path("refusal").asText());
        assertEquals(testId(), json(refused).path("refusedTests").path(0).path("testId").asText());
        assertEquals(Long.valueOf(0L), membershipRowCount(panelAId));

        jdbc.update("UPDATE clinlims.test SET is_active = 'Y' WHERE id = ?", TEST_ID);
        assertEquals(200, send("PUT", url, testsBody(testId())).getResponse().getStatus());
        jdbc.update("UPDATE clinlims.test SET is_active = 'N' WHERE id = ?", TEST_ID);
        assertEquals(200, send("PUT", url, testsBody(testId())).getResponse().getStatus());
        assertEquals(Long.valueOf(1L), membershipRowCount(panelAId));
    }

    @org.junit.Test
    public void savePanelTests_refusesMalformedMembersWithoutA500() throws Exception {
        String url = "/rest/test-catalog/panels/" + panelAId + "/tests";

        assertEquals(422, send("PUT", url, testsBody("abc")).getResponse().getStatus());
        assertEquals(400, send("PUT", url, "{\"tests\":null}").getResponse().getStatus());
        assertEquals(400, send("PUT", url, "{\"tests\":[null]}").getResponse().getStatus());
        assertEquals(Long.valueOf(0L), membershipRowCount(panelAId));
    }

    /** OGC-1456: the test-side Panels write cannot empty an active panel either. */
    @org.junit.Test
    public void saveTestPanels_refusesToTakeTheLastTestOutOfAnActivePanel() throws Exception {
        String url = "/rest/test-catalog/tests/" + testId() + "/panels";
        assertEquals(200, send("PUT", url, "{\"memberships\":[{\"panelId\":\"" + panelAId + "\",\"position\":1}]}")
                .getResponse().getStatus());

        org.springframework.test.web.servlet.MvcResult refused = send("PUT", url, "{\"memberships\":[]}");

        assertEquals(422, refused.getResponse().getStatus());
        assertEquals("panel.activeNeedsTest", json(refused).path("refusal").asText());
        assertEquals("PanelsITAlpha", json(refused).path("refusedPanels").path(0).path("panelName").asText());
        assertEquals(Long.valueOf(1L), membershipRowCount(panelAId));
    }

    /** OGC-1456: a create obeys the same 20-character limit as a rename. */
    @org.junit.Test
    public void createPanel_refusesANameOverTwentyCharacters() throws Exception {
        String name = "PanelsIT21CharsLong!x";
        assertEquals(21, name.length());

        org.springframework.test.web.servlet.MvcResult refused = send("POST", "/rest/test-catalog/panels",
                "{\"name\":\"" + name + "\",\"active\":false}");

        assertEquals(422, refused.getResponse().getStatus());
        assertEquals("name.tooLong", json(refused).path("refusal").asText());
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.panel WHERE name = ?", Integer.class, name));
    }

    /**
     * OGC-1456: a code that does not fit is refused by name, and a LOINC longer
     * than a LOINC can be leaves the panel's routing LOINC and mappings alone.
     */
    @org.junit.Test
    public void panelTerminology_refusesCodesThatDoNotFit_andChangesNothing() throws Exception {
        String url = "/rest/test-catalog/panels/" + panelAId + "/terminology";
        assertEquals(200, send("PUT", url,
                "{\"mappings\":[{\"source\":\"LOINC\",\"code\":\"24331-1\"," + "\"relationship\":\"SAME_AS\"}]}")
                .getResponse().getStatus());

        org.springframework.test.web.servlet.MvcResult longLoinc = send("PUT", url,
                "{\"mappings\":[{\"source\":\"LOINC\",\"code\":\"12345678-90\",\"relationship\":\"SAME_AS\"}]}");
        assertEquals(422, longLoinc.getResponse().getStatus());
        assertEquals("loinc.tooLong", json(longLoinc).path("refusal").asText());
        assertEquals("12345678-90", json(longLoinc).path("refusedCode").asText());

        String longCode = "W".repeat(81);
        org.springframework.test.web.servlet.MvcResult tooLong = send("PUT", url,
                "{\"mappings\":[{\"source\":\"WHONET\",\"code\":\"" + longCode + "\"}]}");
        assertEquals(422, tooLong.getResponse().getStatus());
        assertEquals("code.tooLong", json(tooLong).path("refusal").asText());

        assertEquals("24331-1",
                jdbc.queryForObject("SELECT loinc FROM clinlims.panel WHERE id = ?", String.class, PANEL_A_ID));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.panel_terminology_mapping WHERE panel_id = ? AND is_active = 'Y'",
                Integer.class, PANEL_A_ID));
    }

    /**
     * OGC-1456 review: a save that leaves its list out is refused, never read as an
     * empty list that clears what is stored.
     */
    @org.junit.Test
    public void saves_thatLeaveTheirListOutAreRefused() throws Exception {
        String members = "/rest/test-catalog/panels/" + panelAId + "/tests";
        assertEquals(200, send("PUT", members, testsBody(testId())).getResponse().getStatus());

        assertEquals(400, send("PUT", members, "{}").getResponse().getStatus());
        assertEquals(400,
                send("PUT", "/rest/test-catalog/tests/" + testId() + "/panels", "{}").getResponse().getStatus());
        assertEquals(400,
                send("PUT", "/rest/test-catalog/panels/" + panelAId + "/terminology", "{}").getResponse().getStatus());
        assertEquals("the member stays", Long.valueOf(1L), membershipRowCount(panelAId));
    }

    /**
     * OGC-1463: a member list saved from a page loaded before another editor's
     * save.
     */
    @org.junit.Test
    public void savePanelTests_fromAnOldPageIsRefusedAsStale() throws Exception {
        String url = "/rest/test-catalog/panels/" + panelAId + "/tests";
        String loadedVersion = json(send("GET", "/rest/test-catalog/panels/" + panelAId + "/test-order", ""))
                .path("version").asText();
        assertEquals(200, send("PUT", url, testsBody(testId())).getResponse().getStatus());

        org.springframework.test.web.servlet.MvcResult stale = send("PUT", url,
                "{\"tests\":[],\"version\":\"" + loadedVersion + "\"}");

        assertEquals(409, stale.getResponse().getStatus());
        assertEquals("stale", json(stale).path("conflict").asText());
        assertEquals("the other editor's member stands", Long.valueOf(1L), membershipRowCount(panelAId));
        String current = json(send("GET", "/rest/test-catalog/panels/" + panelAId + "/test-order", "")).path("version")
                .asText();
        assertEquals(200, send("PUT", url,
                "{\"tests\":[{\"testId\":\"" + testId() + "\",\"position\":1}],\"version\":\"" + current + "\"}")
                .getResponse().getStatus());
    }
}
