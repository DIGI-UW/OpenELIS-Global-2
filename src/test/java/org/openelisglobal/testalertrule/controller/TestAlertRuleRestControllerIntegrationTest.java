package org.openelisglobal.testalertrule.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testalertrule.controller.rest.TestAlertRuleRestController;
import org.openelisglobal.testalertrule.controller.rest.TestAlertRuleRestController.AlertRuleDto;
import org.openelisglobal.testalertrule.controller.rest.TestAlertRuleRestController.AlertRuleRequest;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.server.ResponseStatusException;

/**
 * OGC-949 / OGC-763 — per-test alert rule REST endpoints, round-tripped against
 * a real DB. Covers create + list, the 400 validation guards, the 404 guards,
 * update, turn off (rules are never deleted) — AND the full HTTP/JSON layer via
 * MockMvc: the original direct-invocation tests bypassed Jackson entirely,
 * which is how the un-PUT-able GET representation (raw entity leaking
 * id/testId/lastupdated against a strict-whitelist request DTO) shipped
 * unnoticed.
 *
 * <p>
 * Contract under test: GET returns a plain DTO (id, testId + the 13 editable
 * fields — never lastupdated/sysUserId); PUT/POST accept the editable fields
 * and tolerate-but-ignore the server-managed id/testId/lastupdated so a client
 * may round-trip the GET representation; truly unknown fields still 400.
 */
public class TestAlertRuleRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long TEST_ID = 95421L;

    /**
     * Sample types the test does not run on, inserted by the test that needs them.
     */
    private static final long[] OTHER_SPECIMENS = { 95431L, 95432L };

    /**
     * A grouping role, which no rule may notify, inserted by the test that needs
     * it.
     */
    private static final long GROUPING_ROLE = 95433L;

    private static final String LIST_PREFIX = "AlertRuleIT list ";

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Autowired
    private TestService testService;

    @Autowired
    private org.openelisglobal.role.service.RoleService roleService;

    @Autowired
    private org.openelisglobal.testresultcomponent.service.TestResultComponentService testResultComponentService;

    @Autowired
    private org.openelisglobal.typeofsample.service.TypeOfSampleService typeOfSampleService;

    @Autowired
    private org.openelisglobal.distributionlist.service.DistributionListService distributionListService;

    @Autowired
    private javax.sql.DataSource dataSource;

    private TestAlertRuleRestController controller;
    private JdbcTemplate jdbc;
    private MockHttpSession session;
    private final ObjectMapper json = new ObjectMapper();

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        controller = new TestAlertRuleRestController(alertRuleService, testService, roleService,
                testResultComponentService, typeOfSampleService, distributionListService);
        cleanup();
        jdbc.update(
                "INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated)"
                        + " VALUES (?, ?, ?, 'Y', ?, NOW())",
                TEST_ID, "AlertRuleIT", "AlertRuleIT desc", UUID.randomUUID().toString());
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
    }

    @After
    public void tearDown() {
        cleanup();
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.test_alert_rule_distribution_list WHERE rule_id IN"
                + " (SELECT id FROM clinlims.test_alert_rule WHERE test_id = ?)", TEST_ID);
        jdbc.update("DELETE FROM clinlims.test_alert_rule WHERE test_id = ?", TEST_ID);
        jdbc.update("DELETE FROM clinlims.distribution_list WHERE name LIKE ?", LIST_PREFIX + "%");
        jdbc.update("DELETE FROM clinlims.test_result_component WHERE test_id = ?", TEST_ID);
        jdbc.update("DELETE FROM clinlims.test WHERE id = ?", TEST_ID);
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE id IN (?, ?)", OTHER_SPECIMENS[0], OTHER_SPECIMENS[1]);
        jdbc.update("DELETE FROM clinlims.localization WHERE id IN (?, ?)", OTHER_SPECIMENS[0], OTHER_SPECIMENS[1]);
        jdbc.update("DELETE FROM clinlims.system_role WHERE id = ?", GROUPING_ROLE);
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

    private String testId() {
        return String.valueOf(TEST_ID);
    }

    private String alertsPath() {
        return "/rest/test-catalog/" + testId() + "/alerts";
    }

    private AlertRuleRequest req(String name, String triggerType, String triggerValue) {
        AlertRuleRequest body = new AlertRuleRequest();
        body.name = name;
        body.triggerType = triggerType;
        body.triggerValue = triggerValue;
        body.notifyEmail = true;
        body.notifyOrderingPhysician = true;
        body.acknowledgmentRequired = true;
        return body;
    }

    private ObjectNode jsonRule(String name, String triggerType) {
        ObjectNode node = json.createObjectNode();
        node.put("name", name);
        node.put("triggerType", triggerType);
        node.put("enabled", true);
        node.put("notifyEmail", true);
        node.put("acknowledgmentRequired", false);
        return node;
    }

    // ---------- direct-invocation coverage (validation + 404 guards) ----------

    @Test
    public void create_thenList_returnsRule() {
        AlertRuleDto created = controller.create(testId(), req("Critical SMS", "CRITICAL", null), authedRequest())
                .getBody();
        assertEquals("Critical SMS", created.name);
        assertEquals("CRITICAL", created.triggerType);
        assertTrue(created.acknowledgmentRequired);

        List<AlertRuleDto> rules = controller.list(testId());
        assertEquals(1, rules.size());
        assertEquals("Critical SMS", rules.get(0).name);
    }

    @Test
    public void create_invalidTriggerType_throwsBadRequest() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create(testId(), req("Bad", "SOMETIMES", null), authedRequest()));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    public void create_specificValueWithoutValue_throwsBadRequest() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create(testId(), req("Positive", "SPECIFIC_VALUE", null), authedRequest()));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    public void create_missingName_throwsBadRequest() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create(testId(), req("  ", "ALL", null), authedRequest()));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    /**
     * OGC-1467: values the columns cannot hold, and a role nobody can be notified
     * through, are refused instead of failing the insert with a 500.
     */
    @Test
    public void create_anOverLongValue_isRefusedNamingItsField() {
        AlertRuleRequest body = req("Bounds", "ALL", null);
        body.notifyCustomPhone = "1".repeat(21);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create(testId(), body, authedRequest()));
        assertEquals("notifyCustomPhone holds at most 20 characters", ex.getReason());
    }

    @Test
    public void create_valuesTheColumnsCannotHold_orAnUnknownRole_areRefused() {
        List<java.util.function.Consumer<AlertRuleRequest>> refused = List.of(b -> b.name = "n".repeat(101),
                b -> b.notifyCustomPhone = "1".repeat(21), b -> b.notifyCustomEmail = "e".repeat(95) + "@x.org",
                b -> b.notifyRoleId = "abc", b -> b.notifyRoleId = "999999");
        for (java.util.function.Consumer<AlertRuleRequest> change : refused) {
            AlertRuleRequest body = req("Bounds", "ALL", null);
            change.accept(body);
            ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                    () -> controller.create(testId(), body, authedRequest()));
            assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        }
        assertTrue(controller.list(testId()).isEmpty());

        AlertRuleRequest fits = req("n".repeat(100), "ALL", null);
        fits.notifyCustomPhone = "1".repeat(20);
        fits.notifyRoleId = controller.roles(testId()).get(0).getId();
        assertEquals(fits.notifyRoleId, controller.create(testId(), fits, authedRequest()).getBody().notifyRoleId);
    }

    /**
     * OGC-1506 FR-E2: the patient is sent the rule's instruction, so a rule that is
     * on and messages the patient on a channel needs one. A rule turned off, or one
     * with no channel ticked, sends the patient nothing and may be saved without.
     */
    @Test
    public void create_aRuleThatMessagesThePatient_needsAnInstruction() {
        AlertRuleRequest missing = req("Patient", "ALL", null);
        missing.notifyPatient = true;
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create(testId(), missing, authedRequest()));
        assertEquals("patientInstruction is required when the rule messages the patient", ex.getReason());
        missing.patientInstruction = "   ";
        assertThrows(ResponseStatusException.class, () -> controller.create(testId(), missing, authedRequest()));
        assertTrue(controller.list(testId()).isEmpty());

        AlertRuleRequest off = req("Patient off", "ALL", null);
        off.notifyPatient = true;
        off.enabled = false;
        AlertRuleRequest noChannel = req("Patient no channel", "ALL", null);
        noChannel.notifyPatient = true;
        noChannel.notifyEmail = false;
        controller.create(testId(), off, authedRequest());
        controller.create(testId(), noChannel, authedRequest());

        AlertRuleRequest given = req("Patient told", "ALL", null);
        given.notifyPatient = true;
        given.patientInstruction = "  Please stay at home for 7 days and call 1800 200 for advice. ";
        assertEquals("Please stay at home for 7 days and call 1800 200 for advice.",
                controller.create(testId(), given, authedRequest()).getBody().patientInstruction);
        assertEquals(3, controller.list(testId()).size());
    }

    @Test
    public void create_anInstructionLongerThan500Characters_isRefused() {
        AlertRuleRequest body = req("Long", "ALL", null);
        body.notifyPatient = true;
        body.patientInstruction = "a".repeat(501);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create(testId(), body, authedRequest()));
        assertEquals("patientInstruction holds at most 500 characters", ex.getReason());

        body.patientInstruction = "a".repeat(500);
        assertEquals(500, controller.create(testId(), body, authedRequest()).getBody().patientInstruction.length());
    }

    /**
     * A save that leaves the instruction out, such as the list's on/off switch on a
     * page loaded before the field existed, keeps it; an empty one clears it.
     */
    @Test
    public void update_keepsTheInstructionWhenTheRequestLeavesItOut_andAnEmptyOneClearsIt() {
        AlertRuleRequest body = req("Kept", "ALL", null);
        body.notifyPatient = true;
        body.patientInstruction = "Call 1800 200.";
        AlertRuleDto created = controller.create(testId(), body, authedRequest()).getBody();

        AlertRuleRequest leftOut = req("Kept", "ALL", null);
        leftOut.notifyPatient = true;
        leftOut.version = created.version;
        AlertRuleDto kept = (AlertRuleDto) controller.update(testId(), created.id, leftOut, authedRequest()).getBody();
        assertEquals("Call 1800 200.", kept.patientInstruction);

        AlertRuleRequest cleared = req("Kept", "ALL", null);
        cleared.patientInstruction = "";
        cleared.version = kept.version;
        AlertRuleDto after = (AlertRuleDto) controller.update(testId(), created.id, cleared, authedRequest()).getBody();
        assertEquals(null, after.patientInstruction);
    }

    @Test
    public void create_unknownTest_throwsNotFound() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.create("99999999", req("X", "ALL", null), authedRequest()));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    public void update_changesFields() {
        AlertRuleDto created = controller.create(testId(), req("R1", "ALL", null), authedRequest()).getBody();
        AlertRuleRequest upd = req("R1 renamed", "SPECIFIC_VALUE", "Positive");
        AlertRuleDto updated = (AlertRuleDto) controller.update(testId(), created.id, upd, authedRequest()).getBody();
        assertEquals("R1 renamed", updated.name);
        assertEquals("SPECIFIC_VALUE", updated.triggerType);
        assertEquals("Positive", updated.triggerValue);
    }

    @Test
    public void update_unknownRule_throwsNotFound() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.update(testId(), "no-such-rule", req("X", "ALL", null), authedRequest()));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    // ---------- HTTP/JSON layer (MockMvc — exercises Jackson binding) ----------

    @Test
    public void http_create_thenGet_leaksNoServerFields() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Json Rule", "ALL").toString()).session(session)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Json Rule")).andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.lastupdated").doesNotExist()).andExpect(jsonPath("$.sysUserId").doesNotExist());

        mockMvc.perform(get(alertsPath()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].lastupdated").doesNotExist())
                .andExpect(jsonPath("$[0].sysUserId").doesNotExist());
    }

    /**
     * THE regression: GET the rule, PUT the returned representation back verbatim
     * (no field changed). This is what the editor's edit modal and enable/disable
     * toggle effectively do.
     */
    @Test
    public void http_editWithoutChanges_roundTripsGetRepresentation() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Round Trip", "ABNORMAL").toString()).session(session))
                .andExpect(status().isCreated());

        MvcResult listResult = mockMvc.perform(get(alertsPath()).session(session)).andExpect(status().isOk())
                .andReturn();
        JsonNode rule = json.readTree(listResult.getResponse().getContentAsString()).get(0);

        mockMvc.perform(put(alertsPath() + "/" + rule.get("id").asText()).contentType(MediaType.APPLICATION_JSON)
                .content(rule.toString()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Round Trip"));
    }

    /**
     * A legacy consumer that stored the OLD entity representation (which carried
     * lastupdated) must still be able to PUT it — the server-managed fields are
     * declared on the contract and ignored.
     */
    @Test
    public void http_editPayloadCarryingLastupdated_isAcceptedAndIgnored() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Legacy Shape", "ALL").toString()).session(session)).andExpect(status().isCreated());
        MvcResult listResult = mockMvc.perform(get(alertsPath()).session(session)).andReturn();
        ObjectNode rule = (ObjectNode) json.readTree(listResult.getResponse().getContentAsString()).get(0);

        rule.put("lastupdated", 1754899200000L);
        rule.put("name", "Legacy Shape renamed");
        mockMvc.perform(put(alertsPath() + "/" + rule.get("id").asText()).contentType(MediaType.APPLICATION_JSON)
                .content(rule.toString()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Legacy Shape renamed"));
    }

    /** Every editable field survives an edit round-trip through JSON. */
    @Test
    public void http_editEachEditableField_persists() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Fields", "ALL").toString()).session(session)).andExpect(status().isCreated());
        MvcResult listResult = mockMvc.perform(get(alertsPath()).session(session)).andReturn();
        ObjectNode rule = (ObjectNode) json.readTree(listResult.getResponse().getContentAsString()).get(0);
        String id = rule.get("id").asText();

        rule.put("name", "Fields v2");
        rule.put("triggerType", "SPECIFIC_VALUE");
        rule.put("triggerValue", "Positive");
        rule.put("enabled", false);
        rule.put("notifySms", true);
        rule.put("notifyEmail", false);
        rule.put("notifyOrderingPhysician", true);
        rule.put("notifyPatient", true);
        rule.put("notifyReferringFacility", true);
        rule.put("notifyCustomPhone", "+256700000000");
        rule.put("notifyCustomEmail", "lab@example.org");
        rule.put("acknowledgmentRequired", true);
        rule.put("patientInstruction", "Call 1800 200 for advice.");

        mockMvc.perform(put(alertsPath() + "/" + id).contentType(MediaType.APPLICATION_JSON).content(rule.toString())
                .session(session)).andExpect(status().isOk());

        mockMvc.perform(get(alertsPath()).session(session)).andExpect(jsonPath("$[0].name").value("Fields v2"))
                .andExpect(jsonPath("$[0].patientInstruction").value("Call 1800 200 for advice."))
                .andExpect(jsonPath("$[0].triggerType").value("SPECIFIC_VALUE"))
                .andExpect(jsonPath("$[0].triggerValue").value("Positive"))
                .andExpect(jsonPath("$[0].enabled").value(false)).andExpect(jsonPath("$[0].notifySms").value(true))
                .andExpect(jsonPath("$[0].notifyEmail").value(false))
                .andExpect(jsonPath("$[0].notifyCustomPhone").value("+256700000000"))
                .andExpect(jsonPath("$[0].notifyCustomEmail").value("lab@example.org"))
                .andExpect(jsonPath("$[0].acknowledgmentRequired").value(true));
    }

    /** The inline enable/disable toggle — full representation, flag flipped. */
    @Test
    public void http_enableDisableToggle_roundTrips() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Toggle", "CRITICAL").toString()).session(session)).andExpect(status().isCreated());
        MvcResult listResult = mockMvc.perform(get(alertsPath()).session(session)).andReturn();
        ObjectNode rule = (ObjectNode) json.readTree(listResult.getResponse().getContentAsString()).get(0);
        String id = rule.get("id").asText();

        rule.put("enabled", false);
        MvcResult off = mockMvc
                .perform(put(alertsPath() + "/" + id).contentType(MediaType.APPLICATION_JSON).content(rule.toString())
                        .session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andReturn();
        rule.put("version", json.readTree(off.getResponse().getContentAsString()).get("version").asText());
        rule.put("enabled", true);
        mockMvc.perform(put(alertsPath() + "/" + id).contentType(MediaType.APPLICATION_JSON).content(rule.toString())
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
    }

    /** Multiple rules coexist on one test; editing one leaves the other alone. */
    @Test
    public void http_multipleRulesOnOneTest_editIsolated() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Rule A", "ALL").toString()).session(session)).andExpect(status().isCreated());
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Rule B", "CRITICAL").toString()).session(session)).andExpect(status().isCreated());

        MvcResult listResult = mockMvc.perform(get(alertsPath()).session(session))
                .andExpect(jsonPath("$.length()").value(2)).andReturn();
        JsonNode rules = json.readTree(listResult.getResponse().getContentAsString());
        ObjectNode ruleA = (ObjectNode) (rules.get(0).get("name").asText().equals("Rule A") ? rules.get(0)
                : rules.get(1));
        ruleA.put("name", "Rule A v2");
        mockMvc.perform(put(alertsPath() + "/" + ruleA.get("id").asText()).contentType(MediaType.APPLICATION_JSON)
                .content(ruleA.toString()).session(session)).andExpect(status().isOk());

        mockMvc.perform(get(alertsPath()).session(session)).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.name == 'Rule B')].triggerType").value("CRITICAL"));
    }

    /** A legacy rule inserted before this contract existed edits fine. */
    @Test
    public void http_legacyRowFromOldWorkflow_editable() throws Exception {
        String legacyId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO clinlims.test_alert_rule (id, test_id, name, is_enabled, trigger_type, notify_sms,"
                + " notify_email, notify_ordering_physician, notify_patient, notify_referring_facility,"
                + " acknowledgment_required, last_updated) VALUES (?, ?, 'Legacy rule', true, 'ALL', false, true,"
                + " false, false, false, false, NOW())", legacyId, TEST_ID);

        MvcResult listResult = mockMvc.perform(get(alertsPath()).session(session)).andExpect(status().isOk())
                .andReturn();
        ObjectNode rule = (ObjectNode) json.readTree(listResult.getResponse().getContentAsString()).get(0);
        assertEquals("Legacy rule", rule.get("name").asText());
        assertNull(rule.get("lastupdated"));

        rule.put("name", "Legacy rule renamed");
        mockMvc.perform(put(alertsPath() + "/" + legacyId).contentType(MediaType.APPLICATION_JSON)
                .content(rule.toString()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Legacy rule renamed"));
    }

    /** Validation still speaks JSON: bad trigger type 400s over HTTP too. */
    @Test
    public void http_validationErrors_are400() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Bad", "SOMETIMES").toString()).session(session)).andExpect(status().isBadRequest());
        ObjectNode noValue = jsonRule("NoVal", "SPECIFIC_VALUE");
        mockMvc.perform(
                post(alertsPath()).contentType(MediaType.APPLICATION_JSON).content(noValue.toString()).session(session))
                .andExpect(status().isBadRequest());
    }

    /** The contract stays explicit — a truly unknown field is still rejected. */
    @Test
    public void http_trulyUnknownField_isStillRejected() throws Exception {
        ObjectNode bogus = jsonRule("Bogus", "ALL");
        bogus.put("bogusField", "nope");
        mockMvc.perform(
                post(alertsPath()).contentType(MediaType.APPLICATION_JSON).content(bogus.toString()).session(session))
                .andExpect(status().isBadRequest());
    }

    /**
     * OGC-1506 FR-E9: alert rules are turned off, never deleted. A DELETE is not a
     * method this resource offers, and the rule stays on, unchanged.
     */
    @Test
    public void http_aRuleCannotBeDeleted_andStaysOn() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Kept", "ALL").toString()).session(session)).andExpect(status().isCreated());
        JsonNode rule = json.readTree(
                mockMvc.perform(get(alertsPath()).session(session)).andReturn().getResponse().getContentAsString())
                .get(0);
        String path = alertsPath() + "/" + rule.get("id").asText();

        mockMvc.perform(delete(path).session(session)).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(delete(path).param("version", rule.get("version").asText()).session(session))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(get(alertsPath()).session(session)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Kept")).andExpect(jsonPath("$[0].enabled").value(true));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT COUNT(*) FROM clinlims.test_alert_rule WHERE id = ?", Integer.class, rule.get("id").asText()));
    }

    /**
     * OGC-1463: an edit from a page loaded before another admin switched the rule
     * off.
     */
    @Test
    public void http_anEditFromAnOldPageIsRefusedAsStale_andTheRuleStaysOff() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Two Editors", "ALL").toString()).session(session)).andExpect(status().isCreated());
        ObjectNode pageA = (ObjectNode) json.readTree(
                mockMvc.perform(get(alertsPath()).session(session)).andReturn().getResponse().getContentAsString())
                .get(0);
        String path = alertsPath() + "/" + pageA.get("id").asText();
        ObjectNode pageB = pageA.deepCopy();
        pageB.put("enabled", false);
        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(pageB.toString()).session(session))
                .andExpect(status().isOk());

        pageA.put("name", "Two Editors renamed");
        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(pageA.toString()).session(session))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.conflict").value("stale"));

        mockMvc.perform(get(alertsPath()).session(session)).andExpect(jsonPath("$[0].enabled").value(false))
                .andExpect(jsonPath("$[0].name").value("Two Editors"));
    }

    /**
     * OGC-1506 FR-E9: "Turn off rule" from a page loaded before another admin
     * edited the rule is refused as stale and the rule stays on; with the current
     * version it turns off and is still listed, so "Show inactive rules" can show
     * it and turn it back on.
     */
    @Test
    public void http_aTurnOffFromAnOldPageIsRefusedAsStale_andATurnedOffRuleIsStillListed() throws Exception {
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonRule("Turn Off Race", "ALL").toString()).session(session)).andExpect(status().isCreated());
        ObjectNode pageA = (ObjectNode) json.readTree(
                mockMvc.perform(get(alertsPath()).session(session)).andReturn().getResponse().getContentAsString())
                .get(0);
        String path = alertsPath() + "/" + pageA.get("id").asText();
        ObjectNode pageB = pageA.deepCopy();
        pageB.put("name", "Turn Off Race edited");
        String current = json.readTree(mockMvc
                .perform(put(path).contentType(MediaType.APPLICATION_JSON).content(pageB.toString()).session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asText();

        ObjectNode staleOff = pageA.deepCopy();
        staleOff.put("enabled", false);
        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(staleOff.toString()).session(session))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.conflict").value("stale"));
        mockMvc.perform(get(alertsPath()).session(session)).andExpect(jsonPath("$[0].enabled").value(true))
                .andExpect(jsonPath("$[0].name").value("Turn Off Race edited"));

        ObjectNode off = pageB.deepCopy();
        off.put("enabled", false);
        off.put("version", current);
        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(off.toString()).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        mockMvc.perform(get(alertsPath()).session(session)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Turn Off Race edited"))
                .andExpect(jsonPath("$[0].enabled").value(false));
    }

    /**
     * OGC-1506 FR-E9: with Delete gone, a rule whose specimen, component and role
     * stopped fitting the test (specimen unlinked, component retired, role made a
     * grouping role) can still be turned off and edited while off. It turns back on
     * only once its scope fits again, and a new reference is checked as before.
     */
    @Test
    public void http_aRuleWhoseScopeNoLongerFits_canBeTurnedOff_andTurnsBackOnOnlyOnceItFits() throws Exception {
        String componentId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, is_active)"
                + " VALUES (?, ?, 'RETIRED', 'Retired component', 'N')", componentId, TEST_ID);
        for (long specimen : OTHER_SPECIMENS) {
            jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, ?, NOW())",
                    specimen, "AlertRuleIT specimen " + specimen);
            jdbc.update(
                    "INSERT INTO clinlims.type_of_sample (id, description, domain, is_active, sort_order,"
                            + " name_localization_id, lastupdated) VALUES (?, ?, 'H', true, 990, ?, NOW())",
                    specimen, "AlertRuleIT " + specimen, specimen);
        }
        List<Long> specimens = List.of(OTHER_SPECIMENS[0], OTHER_SPECIMENS[1]);
        jdbc.update(
                "INSERT INTO clinlims.system_role (id, name, description, is_grouping_role, active, editable)"
                        + " VALUES (?, 'AlertRuleIT grouping', 'AlertRuleIT grouping role', true, true, false)",
                GROUPING_ROLE);
        List<Long> groupingRoles = List.of(GROUPING_ROLE);
        String ruleId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO clinlims.test_alert_rule (id, test_id, name, is_enabled, trigger_type, notify_sms,"
                + " notify_email, notify_ordering_physician, notify_patient, notify_referring_facility,"
                + " acknowledgment_required, component_id, sample_type_id, notify_role_id, last_updated)"
                + " VALUES (?, ?, 'Orphaned scope', true, 'ALL', false, true, false, false, false, false, ?, ?, ?,"
                + " NOW())", ruleId, TEST_ID, componentId, specimens.get(0), groupingRoles.get(0));
        String path = alertsPath() + "/" + ruleId;

        mockMvc.perform(get(alertsPath() + "/sample-types").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        ObjectNode rule = (ObjectNode) json.readTree(
                mockMvc.perform(get(alertsPath()).session(session)).andReturn().getResponse().getContentAsString())
                .get(0);

        rule.put("enabled", false);
        rule = (ObjectNode) json.readTree(mockMvc
                .perform(put(path).contentType(MediaType.APPLICATION_JSON).content(rule.toString()).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andReturn().getResponse()
                .getContentAsString());
        assertEquals(Boolean.FALSE, jdbc.queryForObject("SELECT is_enabled FROM clinlims.test_alert_rule WHERE id = ?",
                Boolean.class, ruleId));
        assertEquals(componentId, rule.get("componentId").asText());
        assertEquals(String.valueOf(specimens.get(0)), rule.get("sampleTypeId").asText());
        assertEquals(String.valueOf(groupingRoles.get(0)), rule.get("notifyRoleId").asText());

        rule.put("name", "Orphaned scope renamed");
        rule = (ObjectNode) json.readTree(mockMvc
                .perform(put(path).contentType(MediaType.APPLICATION_JSON).content(rule.toString()).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Orphaned scope renamed")).andReturn()
                .getResponse().getContentAsString());

        ObjectNode turnOn = rule.deepCopy();
        turnOn.put("enabled", true);
        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(turnOn.toString()).session(session))
                .andExpect(status().isBadRequest());
        ObjectNode newSpecimen = rule.deepCopy();
        newSpecimen.put("sampleTypeId", String.valueOf(specimens.get(1)));
        mockMvc.perform(
                put(path).contentType(MediaType.APPLICATION_JSON).content(newSpecimen.toString()).session(session))
                .andExpect(status().isBadRequest());
        assertEquals(Boolean.FALSE, jdbc.queryForObject("SELECT is_enabled FROM clinlims.test_alert_rule WHERE id = ?",
                Boolean.class, ruleId));

        ObjectNode rescoped = rule.deepCopy();
        rescoped.put("enabled", true);
        rescoped.putNull("componentId");
        rescoped.putNull("sampleTypeId");
        rescoped.putNull("notifyRoleId");
        mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(rescoped.toString()).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.sampleTypeId").doesNotExist());
    }

    private String insertList(String name, boolean active) {
        String id = UUID.randomUUID().toString();
        jdbc.update(
                "INSERT INTO clinlims.distribution_list (id, name, may_receive_identifiers, is_active, last_updated)"
                        + " VALUES (?, ?, false, ?, NOW())",
                id, LIST_PREFIX + name, active);
        return id;
    }

    private ObjectNode ruleWithLists(String name, String... listIds) {
        ObjectNode rule = json.createObjectNode();
        rule.put("name", name);
        rule.put("triggerType", "ALL");
        rule.put("notifyEmail", true);
        com.fasterxml.jackson.databind.node.ArrayNode ids = rule.putArray("distributionListIds");
        for (String id : listIds) {
            ids.add(id);
        }
        return rule;
    }

    private List<String> storedLists(String ruleId) {
        return jdbc.queryForList("SELECT list_id FROM clinlims.test_alert_rule_distribution_list WHERE rule_id = ?"
                + " ORDER BY list_id", String.class, ruleId);
    }

    /**
     * OGC-1506 FR-E2: a rule alerts the distribution lists it names; GET returns
     * them, an update without them keeps them and an empty set removes them.
     */
    @Test
    public void http_aRuleAlertsTheListsItNames_andAnUpdateWithoutListsKeepsThem() throws Exception {
        String officials = insertList("Officials", true);
        String clinicians = insertList("Clinicians", true);
        MvcResult created = mockMvc
                .perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleWithLists("Lists", officials, clinicians).toString()).session(session))
                .andExpect(status().isCreated()).andReturn();
        JsonNode rule = json.readTree(created.getResponse().getContentAsString());
        String id = rule.get("id").asText();
        List<String> both = new java.util.ArrayList<>(List.of(officials, clinicians));
        java.util.Collections.sort(both);
        assertEquals(both, storedLists(id));
        mockMvc.perform(get(alertsPath()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].distributionListIds.length()").value(2))
                .andExpect(jsonPath("$[0].distributionListIds[0]").value(both.get(0)));

        ObjectNode withoutLists = ruleWithLists("Lists renamed");
        withoutLists.remove("distributionListIds");
        withoutLists.put("version", rule.get("version").asText());
        MvcResult renamed = mockMvc.perform(put(alertsPath() + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(withoutLists.toString()).session(session)).andExpect(status().isOk()).andReturn();
        assertEquals(both, storedLists(id));

        ObjectNode onlyOfficials = ruleWithLists("Lists renamed", officials);
        onlyOfficials.put("version", json.readTree(renamed.getResponse().getContentAsString()).get("version").asText());
        MvcResult narrowed = mockMvc.perform(put(alertsPath() + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(onlyOfficials.toString()).session(session)).andExpect(status().isOk()).andReturn();
        assertEquals(List.of(officials), storedLists(id));

        ObjectNode none = ruleWithLists("Lists renamed");
        none.put("version", json.readTree(narrowed.getResponse().getContentAsString()).get("version").asText());
        mockMvc.perform(put(alertsPath() + "/" + id).contentType(MediaType.APPLICATION_JSON).content(none.toString())
                .session(session)).andExpect(status().isOk());
        assertEquals(List.of(), storedLists(id));
    }

    /**
     * A rule names only lists that exist and are active; a list it already alerts
     * stays after the list is deactivated, so the rule can still be edited.
     */
    @Test
    public void http_aRuleNamesOnlyActiveLists_butKeepsAListDeactivatedLater() throws Exception {
        String officials = insertList("Officials", true);
        String retired = insertList("Retired", false);

        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(ruleWithLists("Unknown", UUID.randomUUID().toString()).toString()).session(session))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                .content(ruleWithLists("Inactive", retired).toString()).session(session))
                .andExpect(status().isBadRequest());
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT COUNT(*) FROM clinlims.test_alert_rule WHERE test_id = ?", Integer.class, TEST_ID));

        MvcResult created = mockMvc
                .perform(post(alertsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(ruleWithLists("Kept", officials).toString()).session(session))
                .andExpect(status().isCreated()).andReturn();
        JsonNode rule = json.readTree(created.getResponse().getContentAsString());
        jdbc.update("UPDATE clinlims.distribution_list SET is_active = false WHERE id = ?", officials);

        ObjectNode keep = ruleWithLists("Kept, renamed", officials);
        keep.put("version", rule.get("version").asText());
        MvcResult kept = mockMvc.perform(put(alertsPath() + "/" + rule.get("id").asText())
                .contentType(MediaType.APPLICATION_JSON).content(keep.toString()).session(session))
                .andExpect(status().isOk()).andReturn();
        assertEquals(List.of(officials), storedLists(rule.get("id").asText()));

        ObjectNode add = ruleWithLists("Kept, renamed", officials, retired);
        add.put("version", json.readTree(kept.getResponse().getContentAsString()).get("version").asText());
        mockMvc.perform(put(alertsPath() + "/" + rule.get("id").asText()).contentType(MediaType.APPLICATION_JSON)
                .content(add.toString()).session(session)).andExpect(status().isBadRequest());
        assertEquals(List.of(officials), storedLists(rule.get("id").asText()));
    }

    /**
     * The rule editor offers every list with its state, so it can name an inactive
     * list a rule still has.
     */
    @Test
    public void http_theEditorReadsEveryListWithItsState() throws Exception {
        String officials = insertList("Officials", true);
        String retired = insertList("Retired", false);

        MvcResult result = mockMvc.perform(get(alertsPath() + "/distribution-lists").session(session))
                .andExpect(status().isOk()).andReturn();

        JsonNode lists = json.readTree(result.getResponse().getContentAsString());
        java.util.Map<String, Boolean> states = new java.util.HashMap<>();
        lists.forEach(list -> states.put(list.get("id").asText(), list.get("active").asBoolean()));
        assertEquals(Boolean.TRUE, states.get(officials));
        assertEquals(Boolean.FALSE, states.get(retired));
    }
}
