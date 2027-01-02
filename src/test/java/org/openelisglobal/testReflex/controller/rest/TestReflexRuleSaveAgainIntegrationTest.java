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
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.w3c.dom.Document;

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
    private static final long NOT_ON_SWAB = 96514L;
    private static final long BLOOD = 96515L;
    private static final String LEGACY_ANALYTE = "SaveAgainIT legacy";
    private static final String CHANGESET = "liquibase/3.6.x.x/changes/20261230T2100-OGC-1821-reflex-rows-of-removed-conditions.xml";

    private final ObjectMapper json = new ObjectMapper();

    @Before
    public void seedCatalogue() {
        cleanup();
        long specimenName = localization("SaveAgainIT swab");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'SaveAgainIT swab', 'H', 'SAI', true,"
                + " 9651, ?, NOW())", SPECIMEN, specimenName);
        long bloodName = localization("SaveAgainIT blood");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'SaveAgainIT blood', 'H', 'SAB', true,"
                + " 9652, ?, NOW())", BLOOD, bloodName);
        for (long test : new long[] { TRIGGER, ADDED }) {
            long name = localization("SaveAgainIT" + test);
            jdbcTemplate.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                    + " name_localization_id, reporting_name_localization_id) VALUES (?, ?, ?, 'Y', ?, NOW(), ?, ?)",
                    test, "SaveAgainIT" + test, "save again it " + test, UUID.randomUUID().toString(), name, name);
            for (long specimen : new long[] { SPECIMEN, BLOOD }) {
                jdbcTemplate.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id, is_panel)"
                        + " VALUES (nextval('clinlims.sample_type_test_seq'), ?, ?, false)", specimen, test);
            }
            jdbcTemplate.update(
                    "INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, sort_order, is_active,"
                            + " lastupdated) VALUES (nextval('clinlims.test_result_seq'), ?, 'N', 1, true, NOW())",
                    test);
        }
        long notOnSwabName = localization("SaveAgainIT not on swab");
        jdbcTemplate.update(
                "INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                        + " name_localization_id, reporting_name_localization_id) VALUES (?, 'SaveAgainIT not on swab',"
                        + " 'save again it not on swab', 'Y', ?, NOW(), ?, ?)",
                NOT_ON_SWAB, UUID.randomUUID().toString(), notOnSwabName, notOnSwabName);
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
        jdbcTemplate.update("DELETE FROM clinlims.analyte WHERE name IN (?, ?)", NAME, LEGACY_ANALYTE);
        jdbcTemplate.update("DELETE FROM clinlims.test_result WHERE test_id IN (?, ?)", TRIGGER, ADDED);
        jdbcTemplate.update("DELETE FROM clinlims.sampletype_test WHERE test_id IN (?, ?)", TRIGGER, ADDED);
        jdbcTemplate.update("DELETE FROM clinlims.test WHERE id IN (?, ?, ?)", TRIGGER, ADDED, NOT_ON_SWAB);
        jdbcTemplate.update("DELETE FROM clinlims.type_of_sample WHERE id IN (?, ?)", SPECIMEN, BLOOD);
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

    /**
     * A copy naming one stored condition or action twice is refused with the reason
     * and leaves the stored rule as it was; it failed with a server error.
     */
    @Test
    public void aCopyNamingOneConditionOrActionTwiceIsRefusedWithTheReason() throws Exception {
        saveWithTwoConditions();
        ObjectNode conditionsRepeated = (ObjectNode) read(storedId());
        ArrayNode conditions = (ArrayNode) conditionsRepeated.get("conditions");
        ((ObjectNode) conditions.get(1)).put("id", conditions.get(0).get("id").asInt());
        ObjectNode actionsRepeated = (ObjectNode) read(storedId());
        ArrayNode actions = (ArrayNode) actionsRepeated.get("actions");
        actions.add(((ObjectNode) actions.get(0)).deepCopy().put("internalNote", "copy"));

        save(conditionsRepeated.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.repeatedRow"));
        save(actionsRepeated.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.repeatedRow"));

        assertEquals(List.of("5.0", "800000.0"), reflexValues());
        assertEquals(1,
                (int) jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM clinlims.reflex_rule_action WHERE reflex_rule_id = ?", Integer.class,
                        storedId()));
    }

    /**
     * A condition and an action removed from a rule are deleted; they were kept as
     * rows of no rule that nothing reads.
     */
    @Test
    public void aConditionAndAnActionRemovedFromARuleAreDeleted() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ArrayNode conditions = (ArrayNode) rule.get("conditions");
        conditions.add(((ObjectNode) conditions.get(0)).deepCopy().put("value", "800000"));
        ArrayNode actions = (ArrayNode) rule.get("actions");
        actions.add(((ObjectNode) actions.get(0)).deepCopy().put("reflexTestId", String.valueOf(TRIGGER))
                .put("internalNote", "second"));
        save(rule.toString()).andExpect(status().isOk());

        ObjectNode stored = (ObjectNode) read(storedId());
        ArrayNode keptConditions = json.createArrayNode();
        List<Integer> removed = new ArrayList<>();
        stored.get("conditions").forEach(condition -> {
            if (condition.get("value").asText().startsWith("5")) {
                removed.add(condition.get("id").asInt());
            } else {
                keptConditions.add(condition);
            }
        });
        ArrayNode keptActions = json.createArrayNode();
        stored.get("actions").forEach(action -> {
            if ("second".equals(action.get("internalNote").asText())) {
                removed.add(action.get("id").asInt());
            } else {
                keptActions.add(action);
            }
        });
        assertEquals(2, removed.size());
        stored.set("conditions", keptConditions);
        stored.set("actions", keptActions);

        save(stored.toString()).andExpect(status().isOk());

        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.reflex_rule_condition WHERE id = ?", Integer.class, removed.get(0)));
        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.reflex_rule_action WHERE id = ?", Integer.class, removed.get(1)));
        assertEquals(List.of("800000.0"), reflexValues());
    }

    /**
     * Two conditions checking one test for the same value write the same reflex
     * row; the rule is refused with the reason instead of a server error, whether
     * made so or edited so, and 5 and 5.0 are the same value.
     */
    @Test
    public void twoConditionsCheckingTheSameValueAreRefusedWithTheReason() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ArrayNode conditions = (ArrayNode) rule.get("conditions");
        conditions.add(((ObjectNode) conditions.get(0)).deepCopy().put("value", "5.0"));

        save(rule.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.repeatedCondition"));
        assertEquals(0, rulesNamed());

        saveWithTwoConditions();
        ObjectNode edited = (ObjectNode) read(storedId());
        edited.get("conditions").forEach(condition -> ((ObjectNode) condition).put("value", "5"));

        save(edited.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.repeatedCondition"));
        assertEquals(List.of("5.0", "800000.0"), reflexValues());
    }

    /**
     * Two actions adding one test write the same reflex row for each condition; the
     * rule is refused with the reason instead of a server error.
     */
    @Test
    public void twoActionsAddingTheSameTestAreRefusedWithTheReason() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ArrayNode actions = (ArrayNode) rule.get("actions");
        actions.add(((ObjectNode) actions.get(0)).deepCopy().put("internalNote", "second"));

        save(rule.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.repeatedAction"));

        assertEquals(0, rulesNamed());
    }

    /**
     * One value on two sample types of a test is two reflex rows, since a result
     * fires only the rows of its own sample type: the rule saves, and saves again,
     * with a row for each (seen in the tenth review; refused on develop as a
     * duplicate).
     */
    @Test
    public void theSameValueOnTwoSampleTypesSavesWithARowForEach() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ArrayNode conditions = (ArrayNode) rule.get("conditions");
        conditions.add(((ObjectNode) conditions.get(0)).deepCopy().put("sampleId", String.valueOf(BLOOD)));

        save(rule.toString()).andExpect(status().isOk());
        assertEquals(List.of(String.valueOf(SPECIMEN), String.valueOf(BLOOD)), reflexSampleTypes("sample_type_id"));

        save(read(storedId()).toString()).andExpect(status().isOk());
        assertEquals(List.of(String.valueOf(SPECIMEN), String.valueOf(BLOOD)), reflexSampleTypes("sample_type_id"));
    }

    /**
     * One test added on two sample types is two reflex rows: the rule saves with a
     * row for each (refused on develop as a duplicate).
     */
    @Test
    public void oneTestAddedOnTwoSampleTypesSavesWithARowForEach() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ArrayNode actions = (ArrayNode) rule.get("actions");
        actions.add(((ObjectNode) actions.get(0)).deepCopy().put("sampleId", String.valueOf(BLOOD)));

        save(rule.toString()).andExpect(status().isOk());

        assertEquals(List.of(String.valueOf(SPECIMEN), String.valueOf(BLOOD)), reflexSampleTypes("add_sample_type_id"));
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
        saveWithTwoConditions();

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

    /**
     * A reflex row a removed condition left behind, as saves before this change
     * left them, goes at the rule's next save: the rule's rows are found by the
     * rule's analyte, not only by the conditions it still has.
     */
    @Test
    public void aRowARemovedConditionLeftBehindGoesAtTheRulesNextSave() throws Exception {
        saveWithTwoConditions();
        detachTheConditionAbove5();
        assertEquals(List.of("5.0", "800000.0"), reflexValues());

        save(read(storedId()).toString()).andExpect(status().isOk());

        assertEquals(List.of("800000.0"), reflexValues());
    }

    @Test
    public void aRowARemovedConditionLeftBehindGoesWhenTheRuleIsSwitchedOff() throws Exception {
        saveWithTwoConditions();
        detachTheConditionAbove5();

        switchRule("deactivate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());

        assertEquals(List.of(), reflexValues());
    }

    /** A rule saved while switched off writes no rows; switching it on does. */
    @Test
    public void aRuleSavedWhileSwitchedOffKeepsNoRows() throws Exception {
        saveWithTwoConditions();
        switchRule("deactivate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());

        save(read(storedId()).toString()).andExpect(status().isOk());

        assertEquals(List.of(), reflexValues());
        switchRule("activate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());
        assertEquals(List.of("5.0", "800000.0"), reflexValues());
    }

    /**
     * A rule switched off on an earlier version could keep its rows, so a condition
     * removed then left one behind; switching the rule on writes only the
     * conditions it has.
     */
    @Test
    public void aRowARemovedConditionLeftBehindGoesWhenTheRuleIsSwitchedOn() throws Exception {
        saveWithTwoConditions();
        jdbcTemplate.update("UPDATE clinlims.reflex_rule SET active = false WHERE id = ?", storedId());
        detachTheConditionAbove5();
        assertEquals(List.of("5.0", "800000.0"), reflexValues());

        switchRule("activate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());

        assertEquals(List.of("800000.0"), reflexValues());
    }

    /**
     * The upgrade clears the rows removed conditions left behind on a site. It
     * keeps the rows of every condition still on a rule, and a reflex row written
     * outside the rule builder, whose analyte is no rule's.
     */
    @Test
    public void theUpgradeClearsOnlyTheRowsRemovedConditionsLeftBehind() throws Exception {
        saveWithTwoConditions();
        detachTheConditionAbove5();
        insertReflexRowOutsideTheRuleBuilder("42");

        jdbcTemplate.update(changesetSql());

        assertEquals(List.of("42", "800000.0"), reflexValues());
    }

    /**
     * An action with no test saved a reflex row that adds nothing, and every result
     * then entered for the trigger test failed with a server error (OGC-1821).
     */
    @Test
    public void anActionWithNoTestIsRefusedAndNothingIsSaved() throws Exception {
        save(newRule().replace("\"reflexTestId\":\"" + ADDED + "\"", "\"reflexTestId\":\"\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.actionIncomplete"))
                .andExpect(jsonPath("$.messageArgs.missing").value("test"));

        assertEquals(0, rulesNamed());
        assertEquals(0, reflexRowsOnTrigger());
    }

    @Test
    public void anActionWithATestItsSampleTypeDoesNotOfferIsRefusedNamingTheTest() throws Exception {
        save(newRule().replace("\"reflexTestId\":\"" + ADDED + "\"", "\"reflexTestId\":\"" + NOT_ON_SWAB + "\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.testNotOnSampleType"))
                .andExpect(jsonPath("$.messageArgs.test").value("SaveAgainIT not on swab"));

        assertEquals(0, rulesNamed());
        assertEquals(0, reflexRowsOnTrigger());
    }

    /** Such a condition saved no reflex row, so the rule never checked it. */
    @Test
    public void aConditionWithATestItsSampleTypeDoesNotOfferIsRefusedNamingTheTest() throws Exception {
        save(newRule().replace("\"testId\":\"" + TRIGGER + "\"", "\"testId\":\"" + NOT_ON_SWAB + "\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.testNotOnSampleType"))
                .andExpect(jsonPath("$.messageArgs.test").value("SaveAgainIT not on swab"));

        assertEquals(0, rulesNamed());
    }

    /**
     * A rule stored before the save refused it, with an action that names no test,
     * is refused when switched on rather than writing a reflex row that adds
     * nothing.
     */
    @Test
    public void aStoredRuleWhoseActionNamesNoTestIsRefusedWhenSwitchedOnAndStaysOff() throws Exception {
        save(newRule()).andExpect(status().isOk());
        switchRule("deactivate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());
        jdbcTemplate.update("UPDATE clinlims.reflex_rule_action SET reflex_test_id = '' WHERE reflex_rule_id = ?",
                storedId());

        switchRule("activate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.actionIncomplete"))
                .andExpect(jsonPath("$.messageArgs.missing").value("test"));

        assertEquals(Boolean.FALSE, active());
        assertEquals(0, reflexRowsOnTrigger());
    }

    /**
     * A condition whose test its sample type stopped offering while the rule was
     * off wrote no reflex row, so switching the rule on showed it as on while it
     * never fired.
     */
    @Test
    public void aStoredRuleWhoseConditionTestItsSampleTypeNoLongerOffersIsRefusedWhenSwitchedOnAndStaysOff()
            throws Exception {
        save(newRule()).andExpect(status().isOk());
        switchRule("deactivate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isOk());
        jdbcTemplate.update("UPDATE clinlims.reflex_rule_condition SET test_id = ? WHERE reflex_rule_id = ?",
                String.valueOf(NOT_ON_SWAB), storedId());

        switchRule("activate", read(storedId()).get("lastupdated").asLong()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.testNotOnSampleType"))
                .andExpect(jsonPath("$.messageArgs.test").value("SaveAgainIT not on swab"));

        assertEquals(Boolean.FALSE, active());
        assertEquals(0,
                (int) jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.test_reflex WHERE test_id IN (?, ?)",
                        Integer.class, TRIGGER, NOT_ON_SWAB));
    }

    /**
     * The page sends the test names as ""; a request that left them out passed
     * every check and then failed with a server error on the NOT NULL columns.
     */
    @Test
    public void aRuleSentWithoutTheTestNamesSaves() throws Exception {
        save(newRule().replace("\"testName\":\"\",", "").replace("\"reflexTestName\":\"\",", ""))
                .andExpect(status().isOk());

        assertEquals("",
                jdbcTemplate.queryForObject(
                        "SELECT test_name FROM clinlims.reflex_rule_condition WHERE reflex_rule_id = ?", String.class,
                        storedId()));
        assertEquals("",
                jdbcTemplate.queryForObject(
                        "SELECT reflex_test_name FROM clinlims.reflex_rule_action WHERE reflex_rule_id = ?",
                        String.class, storedId()));
        assertEquals(1, reflexRowsOnTrigger());
    }

    /** A sample type id that is no number was a server error, not a reason. */
    @Test
    public void aSampleTypeIdThatIsNoNumberIsRefusedWithTheReason() throws Exception {
        save(newRule().replaceFirst("\"sampleId\":\"" + SPECIMEN + "\"", "\"sampleId\":\"swab\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.testNotOnSampleType"))
                .andExpect(jsonPath("$.messageArgs.test").value("SaveAgainIT" + TRIGGER));
        save(newRule().replace("\"sampleId\":\"" + SPECIMEN + "\",\"reflexTestName\"",
                "\"sampleId\":\"swab\",\"reflexTestName\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.testNotOnSampleType"))
                .andExpect(jsonPath("$.messageArgs.test").value("SaveAgainIT" + ADDED));

        assertEquals(0, rulesNamed());
    }

    private int reflexRowsOnTrigger() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.test_reflex WHERE test_id = ?", Integer.class,
                TRIGGER);
    }

    /** Saves TRIGGER above 5 or above 800000 adds ADDED, one reflex row each. */
    private void saveWithTwoConditions() throws Exception {
        ObjectNode rule = (ObjectNode) json.readTree(newRule());
        ObjectNode second = ((ObjectNode) rule.get("conditions").get(0)).deepCopy();
        second.put("value", "800000");
        ((ArrayNode) rule.get("conditions")).add(second);
        save(rule.toString()).andExpect(status().isOk());
        assertEquals(List.of("5.0", "800000.0"), reflexValues());
    }

    /**
     * Takes "above 5" off the rule as saves before this change did: the condition
     * is detached from the rule and its reflex row stays.
     */
    private void detachTheConditionAbove5() {
        assertEquals(1, jdbcTemplate.update("UPDATE clinlims.reflex_rule_condition SET reflex_rule_id = NULL"
                + " WHERE reflex_rule_id = ? AND CAST(value AS numeric) < 100", storedId()));
    }

    /** A reflex row on TRIGGER whose test analyte belongs to no rule. */
    private void insertReflexRowOutsideTheRuleBuilder(String value) {
        long analyte = jdbcTemplate.queryForObject("SELECT nextval('clinlims.analyte_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.analyte (id, name, is_active, lastupdated) VALUES (?, ?, 'Y', NOW())",
                analyte, LEGACY_ANALYTE);
        long testAnalyte = jdbcTemplate.queryForObject("SELECT nextval('clinlims.test_analyte_seq')", Long.class);
        jdbcTemplate.update(
                "INSERT INTO clinlims.test_analyte (id, test_id, analyte_id, result_group, sort_order,"
                        + " testalyt_type, lastupdated) VALUES (?, ?, ?, 1, '1', 'R', NOW())",
                testAnalyte, TRIGGER, analyte);
        jdbcTemplate.update("INSERT INTO clinlims.test_reflex (id, tst_rslt_id, test_analyte_id, test_id, add_test_id,"
                + " non_dictionary_value, relation, lastupdated) VALUES (nextval('clinlims.test_reflex_seq'),"
                + " (SELECT min(id) FROM clinlims.test_result WHERE test_id = ?), ?, ?, ?, ?, 'GREATER_THAN', NOW())",
                TRIGGER, testAnalyte, TRIGGER, ADDED, value);
    }

    /** The statement the changeset ships, so the test runs what a site runs. */
    private static String changesetSql() throws Exception {
        try (InputStream xml = TestReflexRuleSaveAgainIntegrationTest.class.getClassLoader()
                .getResourceAsStream(CHANGESET)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document changeset = factory.newDocumentBuilder().parse(xml);
            return changeset.getElementsByTagName("sql").item(0).getTextContent();
        }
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

    /** The given sample type column of the rule's reflex rows, as text, sorted. */
    private List<String> reflexSampleTypes(String column) {
        return jdbcTemplate.queryForList("SELECT CAST(" + column + " AS varchar) FROM clinlims.test_reflex"
                + " WHERE test_id = ? AND add_test_id = ? ORDER BY 1", String.class, TRIGGER, ADDED);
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
