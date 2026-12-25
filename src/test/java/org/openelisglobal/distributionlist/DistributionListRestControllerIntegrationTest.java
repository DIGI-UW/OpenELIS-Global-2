package org.openelisglobal.distributionlist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * OGC-1506 FR-B7: the Distribution Lists page's endpoints against a real
 * database, through the HTTP and JSON layers. Lists and members are created,
 * edited and deactivated, never deleted; a refused save names its field and
 * message key; an old version or a name another list has is refused with 409; a
 * list shows the rules that are on and alert it.
 */
public class DistributionListRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String LISTS = "/rest/notification/distribution-lists";
    private static final String PREFIX = "DistListIT ";
    private static final long TEST_ID = 95441L;
    private static final long TEST_NAME_LOCALIZATION = 95442L;

    private MockHttpSession session;
    private final ObjectMapper json = new ObjectMapper();

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        cleanup();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
    }

    @After
    public void cleanup() {
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule_distribution_list WHERE rule_id IN"
                + " (SELECT id FROM clinlims.test_alert_rule WHERE test_id = ?)", TEST_ID);
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule WHERE test_id = ?", TEST_ID);
        jdbcTemplate.update("DELETE FROM clinlims.test WHERE id = ?", TEST_ID);
        jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE localization_id = ?",
                TEST_NAME_LOCALIZATION);
        jdbcTemplate.update("DELETE FROM clinlims.localization WHERE id = ?", TEST_NAME_LOCALIZATION);
        jdbcTemplate.update("DELETE FROM clinlims.distribution_list_member WHERE list_id IN"
                + " (SELECT id FROM clinlims.distribution_list WHERE name ILIKE ?)", PREFIX + "%");
        jdbcTemplate.update("DELETE FROM clinlims.distribution_list WHERE name ILIKE ?", PREFIX + "%");
    }

    private ResultActions postJson(String path, Object body) throws Exception {
        return mockMvc
                .perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body.toString()).session(session));
    }

    private ResultActions putJson(String path, Object body) throws Exception {
        return mockMvc
                .perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body.toString()).session(session));
    }

    private JsonNode read(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private ObjectNode listBody(String name) {
        ObjectNode body = json.createObjectNode();
        body.put("name", name);
        return body;
    }

    private JsonNode createList(String name) throws Exception {
        return read(postJson(LISTS, listBody(name)).andExpect(status().isCreated()).andReturn());
    }

    private ObjectNode memberBody(String name, String email, String phone) {
        ObjectNode body = json.createObjectNode();
        body.put("name", name);
        if (email != null) {
            body.put("email", email);
        }
        if (phone != null) {
            body.put("phone", phone);
        }
        return body;
    }

    private JsonNode listRow(String id) throws Exception {
        JsonNode rows = read(mockMvc.perform(get(LISTS).session(session)).andExpect(status().isOk()).andReturn());
        for (JsonNode row : rows) {
            if (id.equals(row.get("id").asText())) {
                return row;
            }
        }
        throw new AssertionError("list " + id + " is not in " + rows);
    }

    private int count(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Integer.class, args);
    }

    @Test
    public void aNewList_isActive_mayNotReceiveIdentifiers_andHasNoMembersOrRules() throws Exception {
        ObjectNode body = listBody("  " + PREFIX + "Duty officers  ");
        body.put("description", "District surveillance officers");

        JsonNode created = read(postJson(LISTS, body).andExpect(status().isCreated()).andReturn());

        JsonNode row = listRow(created.get("id").asText());
        assertEquals(PREFIX + "Duty officers", row.get("name").asText());
        assertEquals("District surveillance officers", row.get("description").asText());
        assertEquals(true, row.get("active").asBoolean());
        assertEquals(false, row.get("mayReceiveIdentifiers").asBoolean());
        assertEquals(0, row.get("activeMemberCount").asInt());
        assertEquals(0, row.get("usedBy").size());
        assertEquals(1, count("SELECT COUNT(*) FROM clinlims.distribution_list WHERE id = ? AND name = ?",
                created.get("id").asText(), PREFIX + "Duty officers"));
    }

    @Test
    public void aListWithoutAName_orWithAnOverlongValue_isRefusedNamingTheField() throws Exception {
        postJson(LISTS, listBody("   ")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("name"))
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.nameRequired"));
        postJson(LISTS, listBody(PREFIX + "x".repeat(100))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("name"))
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.tooLong"))
                .andExpect(jsonPath("$.messageArgs.max").value(100));
        ObjectNode longDescription = listBody(PREFIX + "Long description");
        longDescription.put("description", "d".repeat(501));
        postJson(LISTS, longDescription).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("description"));

        assertEquals(0, count("SELECT COUNT(*) FROM clinlims.distribution_list WHERE name ILIKE ?", PREFIX + "%"));
    }

    @Test
    public void aNameAnotherListHas_inAnyCase_isRefused_butAListKeepsItsOwnName() throws Exception {
        JsonNode first = createList(PREFIX + "Officials");
        JsonNode second = createList(PREFIX + "Clinicians");

        postJson(LISTS, listBody(PREFIX.toUpperCase() + "OFFICIALS")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.conflict").value("nameTaken"))
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.nameTaken"))
                .andExpect(jsonPath("$.messageArgs.name").value(PREFIX.toUpperCase() + "OFFICIALS"));
        ObjectNode rename = listBody(PREFIX + "officials");
        rename.put("version", second.get("version").asText());
        putJson(LISTS + "/" + second.get("id").asText(), rename).andExpect(status().isConflict())
                .andExpect(jsonPath("$.conflict").value("nameTaken"));
        ObjectNode recase = listBody(PREFIX + "OFFICIALS");
        recase.put("version", first.get("version").asText());
        putJson(LISTS + "/" + first.get("id").asText(), recase).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(PREFIX + "OFFICIALS"));

        assertEquals(2, count("SELECT COUNT(*) FROM clinlims.distribution_list WHERE name ILIKE ?", PREFIX + "%"));
        assertEquals(PREFIX + "Clinicians", jdbcTemplate.queryForObject(
                "SELECT name FROM clinlims.distribution_list WHERE id = ?", String.class, second.get("id").asText()));
    }

    @Test
    public void aListIsEdited_deactivated_andReactivated_withItsVersion_andAnOldVersionIsRefused() throws Exception {
        JsonNode created = createList(PREFIX + "Contact tracers");
        String path = LISTS + "/" + created.get("id").asText();
        ObjectNode edit = listBody(PREFIX + "Contact tracers");
        edit.put("description", "Province team");
        edit.put("mayReceiveIdentifiers", true);
        edit.put("version", created.get("version").asText());
        JsonNode edited = read(putJson(path, edit).andExpect(status().isOk()).andReturn());
        assertEquals(true, edited.get("mayReceiveIdentifiers").asBoolean());
        assertNotEquals(created.get("version").asText(), edited.get("version").asText());

        ObjectNode staleEdit = listBody(PREFIX + "Stale name");
        staleEdit.put("version", created.get("version").asText());
        putJson(path, staleEdit).andExpect(status().isConflict()).andExpect(jsonPath("$.conflict").value("stale"))
                .andExpect(jsonPath("$.version").value(edited.get("version").asText()));

        ObjectNode off = listBody(PREFIX + "Contact tracers");
        off.put("description", "Province team");
        off.put("mayReceiveIdentifiers", true);
        off.put("active", false);
        off.put("version", edited.get("version").asText());
        JsonNode deactivated = read(putJson(path, off).andExpect(status().isOk()).andReturn());
        assertEquals(false, deactivated.get("active").asBoolean());
        assertEquals(
                1, count(
                        "SELECT COUNT(*) FROM clinlims.distribution_list WHERE id = ? AND name = ? AND NOT is_active"
                                + " AND may_receive_identifiers",
                        created.get("id").asText(), PREFIX + "Contact tracers"));

        off.put("active", true);
        off.put("version", deactivated.get("version").asText());
        putJson(path, off).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
    }

    @Test
    public void membersNeedANameAndAnAddress_andAWellFormedEmailOrPhone() throws Exception {
        String members = LISTS + "/" + createList(PREFIX + "Validation").get("id").asText() + "/members";

        postJson(members, memberBody(" ", "a@example.org", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.member.nameRequired"));
        postJson(members, memberBody("No Address", " ", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("address"))
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.member.needAddress"));
        postJson(members, memberBody("Bad Email", "not-an-email", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.member.emailInvalid"));
        postJson(members, memberBody("Letters", null, "+256 70O 123456")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.member.phoneInvalid"));
        postJson(members, memberBody("Short", null, "12345")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.member.phoneInvalid"));
        postJson(members, memberBody("Too Long", null, "+1234567890123456")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("admin.notifications.lists.member.phoneInvalid"));

        assertEquals(0, count("SELECT COUNT(*) FROM clinlims.distribution_list_member m"
                + " JOIN clinlims.distribution_list l ON l.id = m.list_id WHERE l.name ILIKE ?", PREFIX + "%"));

        postJson(members, memberBody("Email Only", " a@example.org ", null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("a@example.org")).andExpect(jsonPath("$.active").value(true));
        postJson(members, memberBody("Phone Only", null, "+256 (700) 123-456")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.phone").value("+256 (700) 123-456"));
    }

    @Test
    public void aDeactivatedMember_isKept_shownAsInactive_andNotCounted() throws Exception {
        JsonNode list = createList(PREFIX + "Members");
        String path = LISTS + "/" + list.get("id").asText();
        JsonNode stays = read(postJson(path + "/members", memberBody("Ann Stays", "ann@example.org", null))
                .andExpect(status().isCreated()).andReturn());
        JsonNode leaves = read(postJson(path + "/members", memberBody("Ben Leaves", null, "+256700111222"))
                .andExpect(status().isCreated()).andReturn());
        assertEquals(2, listRow(list.get("id").asText()).get("activeMemberCount").asInt());

        ObjectNode off = memberBody("Ben Leaves", null, "+256700111222");
        off.put("active", false);
        off.put("version", leaves.get("version").asText());
        JsonNode deactivated = read(
                putJson(path + "/members/" + leaves.get("id").asText(), off).andExpect(status().isOk()).andReturn());
        assertEquals(false, deactivated.get("active").asBoolean());

        putJson(path + "/members/" + leaves.get("id").asText(), off).andExpect(status().isConflict())
                .andExpect(jsonPath("$.conflict").value("stale"));
        assertEquals(1, listRow(list.get("id").asText()).get("activeMemberCount").asInt());
        mockMvc.perform(get(path).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(2))
                .andExpect(jsonPath("$.members[0].name").value("Ann Stays"))
                .andExpect(jsonPath("$.members[0].active").value(true))
                .andExpect(jsonPath("$.members[1].name").value("Ben Leaves"))
                .andExpect(jsonPath("$.members[1].active").value(false));

        ObjectNode edit = memberBody("Ann Stays", "ann.new@example.org", "+256700333444");
        edit.put("version", stays.get("version").asText());
        putJson(path + "/members/" + stays.get("id").asText(), edit).andExpect(status().isOk());
        assertEquals(1,
                count("SELECT COUNT(*) FROM clinlims.distribution_list_member WHERE id = ? AND email = ?"
                        + " AND phone = ? AND is_active", stays.get("id").asText(), "ann.new@example.org",
                        "+256700333444"));
    }

    @Test
    public void aMemberOfAnotherList_orAnUnknownList_isNotFound() throws Exception {
        String first = createList(PREFIX + "First").get("id").asText();
        String second = createList(PREFIX + "Second").get("id").asText();
        JsonNode member = read(postJson(LISTS + "/" + first + "/members", memberBody("Cara", "c@example.org", null))
                .andExpect(status().isCreated()).andReturn());

        putJson(LISTS + "/" + second + "/members/" + member.get("id").asText(),
                memberBody("Cara", "c@example.org", null)).andExpect(status().isNotFound());
        mockMvc.perform(get(LISTS + "/" + UUID.randomUUID()).session(session)).andExpect(status().isNotFound());
        postJson(LISTS + "/" + UUID.randomUUID() + "/members", memberBody("Dan", "d@example.org", null))
                .andExpect(status().isNotFound());
    }

    @Test
    public void listsAndMembersAreNeverDeleted() throws Exception {
        String id = createList(PREFIX + "Kept").get("id").asText();
        String memberId = read(postJson(LISTS + "/" + id + "/members", memberBody("Kept", "k@example.org", null))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();

        mockMvc.perform(delete(LISTS + "/" + id).session(session)).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(delete(LISTS + "/" + id + "/members/" + memberId).session(session))
                .andExpect(status().isMethodNotAllowed());

        assertEquals(1, count("SELECT COUNT(*) FROM clinlims.distribution_list WHERE id = ?", id));
        assertEquals(1, count("SELECT COUNT(*) FROM clinlims.distribution_list_member WHERE id = ?", memberId));
    }

    @Test
    public void aListNamesTheRulesThatAreOnAndAlertIt_withTheirTest() throws Exception {
        jdbcTemplate.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, ?, NOW())",
                TEST_NAME_LOCALIZATION, "DistListIT test name");
        jdbcTemplate.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value)"
                + " VALUES (?, ?, 'en', ?)", TEST_NAME_LOCALIZATION, TEST_NAME_LOCALIZATION, "DistListIT Test");
        jdbcTemplate.update(
                "INSERT INTO clinlims.test (id, name, description, is_active, guid, name_localization_id, lastupdated)"
                        + " VALUES (?, ?, ?, 'Y', ?, ?, NOW())",
                TEST_ID, "DistListIT Test", "DistListIT Test desc", UUID.randomUUID().toString(),
                TEST_NAME_LOCALIZATION);
        String listId = createList(PREFIX + "Officials").get("id").asText();
        String alerts = "/rest/test-catalog/" + TEST_ID + "/alerts";
        ObjectNode rule = json.createObjectNode();
        rule.put("name", "Positive result");
        rule.put("triggerType", "ALL");
        rule.put("notifyEmail", true);
        rule.putArray("distributionListIds").add(listId);
        JsonNode created = read(postJson(alerts, rule).andExpect(status().isCreated()).andReturn());

        JsonNode usedBy = listRow(listId).get("usedBy");
        assertEquals(1, usedBy.size());
        assertEquals(created.get("id").asText(), usedBy.get(0).get("ruleId").asText());
        assertEquals("Positive result", usedBy.get(0).get("ruleName").asText());
        assertEquals("DistListIT Test", usedBy.get(0).get("testName").asText());

        rule.put("enabled", false);
        rule.put("version", created.get("version").asText());
        putJson(alerts + "/" + created.get("id").asText(), rule).andExpect(status().isOk());

        assertEquals(0, listRow(listId).get("usedBy").size());
        assertEquals(1,
                count("SELECT COUNT(*) FROM clinlims.test_alert_rule_distribution_list WHERE list_id = ?", listId));
    }
}
