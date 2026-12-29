package org.openelisglobal.testcalculated.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * OGC-1821: Calculated Value Tests Management saves a rule, then saves or
 * switches it again without reloading the page. The save answers with the
 * rule's id, so a rule made on the page can be switched as itself; a copy of
 * the rule read before another save or switch is refused with a reason instead
 * of a bare server error, and a switch from such a copy is refused too.
 */
public class CalculationSaveAgainIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String NAME = "CalcSaveAgainIT rule";
    private static final long SPECIMEN = 96521L;
    private static final long FINAL = 96522L;
    private static final long OPERAND = 96523L;

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    @Before
    public void seedCatalogue() {
        cleanup();
        long specimenName = localization("CalcSaveAgainIT swab");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'CalcSaveAgainIT swab', 'H', 'CSA',"
                + " true, 9652, ?, NOW())", SPECIMEN, specimenName);
        for (long test : new long[] { FINAL, OPERAND }) {
            long name = localization("CalcSaveAgainIT" + test);
            jdbcTemplate.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                    + " name_localization_id, reporting_name_localization_id) VALUES (?, ?, ?, 'Y', ?, NOW(), ?, ?)",
                    test, "CalcSaveAgainIT" + test, "calc save again it " + test, UUID.randomUUID().toString(), name,
                    name);
            jdbcTemplate.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id, is_panel)"
                    + " VALUES (nextval('clinlims.sample_type_test_seq'), ?, ?, false)", SPECIMEN, test);
        }
        typeOfSampleService.clearCache();
    }

    @After
    public void cleanup() {
        jdbcTemplate.update("DELETE FROM clinlims.calculation_operation WHERE calculation_id IN"
                + " (SELECT id FROM clinlims.calculation WHERE name = ?)", NAME);
        jdbcTemplate.update("DELETE FROM clinlims.calculation WHERE name = ?", NAME);
        jdbcTemplate.update("DELETE FROM clinlims.sampletype_test WHERE test_id IN (?, ?)", FINAL, OPERAND);
        jdbcTemplate.update("DELETE FROM clinlims.test WHERE id IN (?, ?)", FINAL, OPERAND);
        jdbcTemplate.update("DELETE FROM clinlims.type_of_sample WHERE id = ?", SPECIMEN);
        jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE localization_id IN"
                + " (SELECT id FROM clinlims.localization WHERE description = 'CalcSaveAgainIT')");
        jdbcTemplate.update("DELETE FROM clinlims.localization WHERE description = 'CalcSaveAgainIT'");
        typeOfSampleService.clearCache();
    }

    @Test
    public void aNewRuleIsAnsweredWithItsId() throws Exception {
        String answer = save(newRule()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(storedId(), json.readTree(answer).get("id").asInt());
    }

    @Test
    public void theRuleReadAgainAfterASaveSavesAgain() throws Exception {
        save(newRule()).andExpect(status().isOk());
        ObjectNode stored = (ObjectNode) read(storedId());
        stored.put("note", "second save");

        save(stored.toString()).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(storedId()));

        assertEquals("second save", jdbcTemplate.queryForObject("SELECT note FROM clinlims.calculation WHERE id = ?",
                String.class, storedId()));
        assertEquals(1, rulesNamed());
        assertEquals(3, operationsOfRule());
    }

    @Test
    public void aCopyReadBeforeTheLastSaveIsRefusedWithTheReason() throws Exception {
        save(newRule()).andExpect(status().isOk());
        ObjectNode readBefore = (ObjectNode) read(storedId());
        save(readBefore.toString()).andExpect(status().isOk());
        readBefore.put("note", "stale save");

        save(readBefore.toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"))
                .andExpect(jsonPath("$.messageArgs.name").value(NAME));

        assertEquals(1, rulesNamed());
        assertEquals("", jdbcTemplate.queryForObject("SELECT note FROM clinlims.calculation WHERE id = ?", String.class,
                storedId()));
    }

    @Test
    public void aCopyReadBeforeASwitchIsRefusedWithTheReason() throws Exception {
        save(newRule()).andExpect(status().isOk());
        String readBefore = read(storedId()).toString();
        mockMvc.perform(post("/rest/deactivate-test-calculation/" + storedId())).andExpect(status().isOk());

        save(readBefore).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"));

        assertEquals(Boolean.FALSE, active());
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

    /**
     * A copy naming one stored operation twice, as the page sent after an edit made
     * an operation read like a later one, is refused with the reason and leaves the
     * stored operations as they were; it failed with a server error.
     */
    @Test
    public void aCopyNamingOneOperationTwiceIsRefusedWithTheReason() throws Exception {
        save(newRule()).andExpect(status().isOk());
        ObjectNode copy = (ObjectNode) read(storedId());
        ArrayNode operations = (ArrayNode) copy.get("operations");
        ((ObjectNode) operations.get(2)).put("id", operations.get(1).get("id").asInt());

        save(copy.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("calculation.error.repeatedOperation"));

        assertEquals(3, operationsOfRule());
        assertEquals("2", jdbcTemplate.queryForObject(
                "SELECT value FROM clinlims.calculation_operation WHERE calculation_id = ? AND operation_order = 2",
                String.class, storedId()));
    }

    /**
     * Operations removed from a rule are deleted; they were kept as rows of no rule
     * that nothing reads.
     */
    @Test
    public void operationsRemovedFromARuleAreDeleted() throws Exception {
        save(newRule()).andExpect(status().isOk());
        ObjectNode copy = (ObjectNode) read(storedId());
        ArrayNode operations = (ArrayNode) copy.get("operations");
        int times = operations.get(1).get("id").asInt();
        int two = operations.get(2).get("id").asInt();
        operations.remove(2);
        operations.remove(1);

        save(copy.toString()).andExpect(status().isOk());

        assertEquals(1, operationsOfRule());
        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.calculation_operation WHERE id IN (?, ?)", Integer.class, times, two));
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
    public void aSwitchSentWithNoVersionIsNotChecked() throws Exception {
        save(newRule()).andExpect(status().isOk());
        save(read(storedId()).toString()).andExpect(status().isOk());

        mockMvc.perform(post("/rest/deactivate-test-calculation/" + storedId()).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isOk());

        assertEquals(Boolean.FALSE, active());
    }

    private ResultActions switchRule(String action, long readVersion) throws Exception {
        return mockMvc.perform(post("/rest/" + action + "-test-calculation/" + storedId())
                .contentType(MediaType.APPLICATION_JSON).content("{\"lastupdated\":" + readVersion + "}"));
    }

    private Boolean active() {
        return jdbcTemplate.queryForObject("SELECT active FROM clinlims.calculation WHERE id = ?", Boolean.class,
                storedId());
    }

    private int rulesNamed() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.calculation WHERE name = ?", Integer.class,
                NAME);
    }

    private int operationsOfRule() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.calculation_operation WHERE calculation_id = ?", Integer.class,
                storedId());
    }

    private ResultActions save(String rule) throws Exception {
        return mockMvc.perform(post("/rest/test-calculation").contentType(MediaType.APPLICATION_JSON).content(rule));
    }

    private JsonNode read(int id) throws Exception {
        String rules = mockMvc.perform(get("/rest/test-calculations").param("id", String.valueOf(id)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(rules).get(0);
    }

    private int storedId() {
        return jdbcTemplate.queryForObject("SELECT id FROM clinlims.calculation WHERE name = ?", Integer.class, NAME);
    }

    /**
     * OPERAND times 2 written to FINAL, as the page sends a rule made with Add
     * Rule.
     */
    private String newRule() {
        return "{\"id\":null,\"name\":\"" + NAME + "\",\"sampleId\":" + SPECIMEN + ",\"testId\":" + FINAL
                + ",\"result\":\"\",\"note\":\"\",\"toggled\":true,\"active\":true,\"componentId\":null,"
                + "\"operations\":[{\"id\":null,\"order\":0,\"type\":\"TEST_RESULT\",\"value\":\"" + OPERAND
                + "\",\"sampleId\":" + SPECIMEN + ",\"componentId\":null},{\"id\":null,\"order\":1,"
                + "\"type\":\"MATH_FUNCTION\",\"value\":\"*\",\"sampleId\":null},{\"id\":null,\"order\":2,"
                + "\"type\":\"INTEGER\",\"value\":\"2\",\"sampleId\":null}]}";
    }

    private long localization(String value) {
        long id = jdbcTemplate.queryForObject("SELECT nextval('clinlims.localization_seq')", Long.class);
        jdbcTemplate.update(
                "INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'CalcSaveAgainIT', NOW())",
                id);
        jdbcTemplate.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value, last_updated)"
                + " VALUES (nextval('clinlims.localization_value_seq'), ?, 'en', ?, NOW())", id, value);
        return id;
    }
}
