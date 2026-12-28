package org.openelisglobal.testReflex.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * OGC-1821: Reflex Tests Management saves a rule, then saves it again without
 * reloading the page. The save answers with the rule's id, so a rule made on
 * the page can be switched and saved again as itself; a copy of the rule read
 * before another save is refused with a reason instead of a bare server error.
 * A switch from such a copy is refused too, and a save names a stored rule at
 * its stored version or makes none.
 */
public class TestReflexRuleSaveAgainIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String NAME = "SaveAgainIT rule";
    private static final long SPECIMEN = 96511L;
    private static final long TRIGGER = 96512L;
    private static final long ADDED = 96513L;

    private final ObjectMapper json = new ObjectMapper();

    @Before
    public void seedCatalogue() {
        cleanup();
        long specimenName = localization("SaveAgainIT swab");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'SaveAgainIT swab', 'H', 'SAI', true,"
                + " 9651, ?, NOW())", SPECIMEN, specimenName);
        for (long test : new long[] { TRIGGER, ADDED }) {
            long name = localization("SaveAgainIT" + test);
            jdbcTemplate.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                    + " name_localization_id, reporting_name_localization_id) VALUES (?, ?, ?, 'Y', ?, NOW(), ?, ?)",
                    test, "SaveAgainIT" + test, "save again it " + test, UUID.randomUUID().toString(), name, name);
            jdbcTemplate.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id, is_panel)"
                    + " VALUES (nextval('clinlims.sample_type_test_seq'), ?, ?, false)", SPECIMEN, test);
            jdbcTemplate.update(
                    "INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, sort_order, is_active,"
                            + " lastupdated) VALUES (nextval('clinlims.test_result_seq'), ?, 'N', 1, true, NOW())",
                    test);
        }
    }

    @After
    public void cleanup() {
        jdbcTemplate.update("DELETE FROM clinlims.test_reflex WHERE test_id IN (?, ?) OR add_test_id IN (?, ?)",
                TRIGGER, ADDED, TRIGGER, ADDED);
        jdbcTemplate.update(
                "DELETE FROM clinlims.reflex_rule_condition WHERE reflex_rule_id IN"
                        + " (SELECT id FROM clinlims.reflex_rule WHERE rule_name = ?) OR test_id = ?",
                NAME, String.valueOf(TRIGGER));
        jdbcTemplate.update("DELETE FROM clinlims.reflex_rule_action WHERE reflex_rule_id IN"
                + " (SELECT id FROM clinlims.reflex_rule WHERE rule_name = ?)", NAME);
        jdbcTemplate.update("DELETE FROM clinlims.reflex_rule WHERE rule_name = ?", NAME);
        jdbcTemplate.update("DELETE FROM clinlims.test_analyte WHERE test_id IN (?, ?)", TRIGGER, ADDED);
        jdbcTemplate.update("DELETE FROM clinlims.analyte WHERE name = ?", NAME);
        jdbcTemplate.update("DELETE FROM clinlims.test_result WHERE test_id IN (?, ?)", TRIGGER, ADDED);
        jdbcTemplate.update("DELETE FROM clinlims.sampletype_test WHERE test_id IN (?, ?)", TRIGGER, ADDED);
        jdbcTemplate.update("DELETE FROM clinlims.test WHERE id IN (?, ?)", TRIGGER, ADDED);
        jdbcTemplate.update("DELETE FROM clinlims.type_of_sample WHERE id = ?", SPECIMEN);
        jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE localization_id IN"
                + " (SELECT id FROM clinlims.localization WHERE description = 'SaveAgainIT')");
        jdbcTemplate.update("DELETE FROM clinlims.localization WHERE description = 'SaveAgainIT'");
    }

    @Test
    public void aNewRuleIsAnsweredWithItsId() throws Exception {
        String answer = save(newRule()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(storedId(), json.readTree(answer).get("id").asInt());
    }

    @Test
    public void theRuleReadAgainAfterASaveSavesAgain() throws Exception {
        save(newRule()).andExpect(status().isOk());
        JsonNode stored = read(storedId());
        ((ObjectNode) stored.get("actions").get(0)).put("internalNote", "second save");

        save(stored.toString()).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(storedId()));

        assertEquals("second save",
                jdbcTemplate.queryForObject(
                        "SELECT internal_note FROM clinlims.reflex_rule_action WHERE reflex_rule_id = ?", String.class,
                        storedId()));
    }

    @Test
    public void aCopyReadBeforeTheLastSaveIsRefusedWithTheReason() throws Exception {
        save(newRule()).andExpect(status().isOk());
        String readBefore = read(storedId()).toString();
        save(readBefore).andExpect(status().isOk());

        save(readBefore).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"))
                .andExpect(jsonPath("$.messageArgs.name").value(NAME));
    }

    @Test
    public void aCopyReadBeforeASwitchIsRefusedWithTheReason() throws Exception {
        save(newRule()).andExpect(status().isOk());
        String readBefore = read(storedId()).toString();
        mockMvc.perform(post("/rest/deactivate-reflexrule/" + storedId())).andExpect(status().isOk());

        save(readBefore).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"));
    }

    @Test
    public void aSwitchFromACopyReadBeforeASaveIsRefusedAndLeavesTheRuleOn() throws Exception {
        save(newRule()).andExpect(status().isOk());
        JsonNode readBefore = read(storedId());
        save(readBefore.toString()).andExpect(status().isOk());

        switchRule("deactivate", readBefore.get("lastupdated").asLong()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"))
                .andExpect(jsonPath("$.messageArgs.name").value(NAME));

        assertEquals(Boolean.TRUE, active());
    }

    @Test
    public void aSwitchFromTheStoredVersionGoesThroughAndItsCopySavesAgain() throws Exception {
        save(newRule()).andExpect(status().isOk());

        switchRule("deactivate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());
        assertEquals(Boolean.FALSE, active());
        switchRule("activate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());
        assertEquals(Boolean.TRUE, active());

        save(read(storedId()).toString()).andExpect(status().isOk());
    }

    @Test
    public void aSaveWithAnIdButNoVersionIsRefusedAndMakesNoSecondRule() throws Exception {
        save(newRule()).andExpect(status().isOk());
        ObjectNode copy = (ObjectNode) read(storedId());
        copy.remove("lastupdated");

        save(copy.toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"));

        assertEquals(1, rulesNamed());
    }

    @Test
    public void aSaveNamingNoStoredRuleIsRefusedAndMakesNoRule() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        rule.put("id", 965999);
        rule.put("lastupdated", 1798447626532L);

        save(rule.toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"));

        assertEquals(0, rulesNamed());
    }

    /**
     * A condition taken off a rule leaves no reflex row behind: "above 5" removed
     * from a rule that keeps "above 800000" no longer adds the test for 500.
     */
    @Test
    public void aConditionTakenOffTheRuleStopsFiring() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ObjectNode second = ((ObjectNode) rule.get("conditions").get(0)).deepCopy();
        second.put("value", "800000");
        ((ArrayNode) rule.get("conditions")).add(second);
        save(rule.toString()).andExpect(status().isOk());
        assertEquals(List.of("5.0", "800000.0"), reflexValues());

        ObjectNode stored = (ObjectNode) read(storedId());
        ArrayNode kept = json.createArrayNode();
        stored.get("conditions").forEach(condition -> {
            if (!condition.get("value").asText().startsWith("5")) {
                kept.add(condition);
            }
        });
        assertEquals(1, kept.size());
        stored.set("conditions", kept);
        save(stored.toString()).andExpect(status().isOk());

        assertEquals(List.of("800000.0"), reflexValues());
    }

    private ResultActions switchRule(String action, long readVersion) throws Exception {
        return mockMvc.perform(post("/rest/" + action + "-reflexrule/" + storedId())
                .contentType(MediaType.APPLICATION_JSON).content("{\"lastupdated\":" + readVersion + "}"));
    }

    private Boolean active() {
        return jdbcTemplate.queryForObject("SELECT active FROM clinlims.reflex_rule WHERE id = ?", Boolean.class,
                storedId());
    }

    private int rulesNamed() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.reflex_rule WHERE rule_name = ?",
                Integer.class, NAME);
    }

    /** The values the rule's reflex rows fire on, lowest first. */
    private List<String> reflexValues() {
        return jdbcTemplate.queryForList(
                "SELECT non_dictionary_value FROM clinlims.test_reflex WHERE test_id = ?"
                        + " AND add_test_id = ? ORDER BY CAST(non_dictionary_value AS numeric)",
                String.class, TRIGGER, ADDED);
    }

    private ResultActions save(String rule) throws Exception {
        return mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON).content(rule));
    }

    private JsonNode read(int id) throws Exception {
        String rules = mockMvc.perform(get("/rest/reflexrules").param("id", String.valueOf(id)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(rules).get(0);
    }

    private int storedId() {
        return jdbcTemplate.queryForObject("SELECT id FROM clinlims.reflex_rule WHERE rule_name = ?", Integer.class,
                NAME);
    }

    /** TRIGGER above 5 adds ADDED, as the page sends a rule made with Add Rule. */
    private String newRule() {
        return "{\"id\":null,\"ruleName\":\"" + NAME + "\",\"overall\":\"ANY\",\"toggled\":true,\"active\":true,"
                + "\"analyteId\":null,\"conditions\":[{\"id\":null,\"sampleId\":\"" + SPECIMEN + "\",\"testName\":\"\","
                + "\"testId\":\"" + TRIGGER + "\",\"relation\":\"GREATER_THAN\",\"value\":\"5\",\"value2\":\"0\","
                + "\"testAnalyteId\":null,\"componentId\":null}],\"actions\":[{\"id\":null,\"sampleId\":\"" + SPECIMEN
                + "\",\"reflexTestName\":\"\",\"reflexTestId\":\"" + ADDED + "\",\"internalNote\":\"\","
                + "\"externalNote\":\"\",\"addNotification\":\"Y\",\"testReflexId\":null}]}";
    }

    private long localization(String value) {
        long id = jdbcTemplate.queryForObject("SELECT nextval('clinlims.localization_seq')", Long.class);
        jdbcTemplate.update(
                "INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'SaveAgainIT', NOW())",
                id);
        jdbcTemplate.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value, last_updated)"
                + " VALUES (nextval('clinlims.localization_value_seq'), ?, 'en', ?, NOW())", id, value);
        return id;
    }
}
