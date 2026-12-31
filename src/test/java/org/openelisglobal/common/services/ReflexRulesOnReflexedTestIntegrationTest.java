package org.openelisglobal.common.services;

import static org.junit.Assert.assertEquals;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testreflex.action.util.TestReflexBean;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * OGC-1810. A test with several reflex rules has one reflex analyte per rule,
 * and a saved result is stored on the analyte at its analysis's depth in the
 * reflex chain. Every rule on the test is evaluated against the result, whether
 * the test was ordered directly or added by another test's reflex, as in the
 * PNG HIV algorithm: the HIV/Syphilis Duo adds Bioline 3.0, and each of
 * Bioline's three results adds the test its own rule names. Only a test that
 * repeats itself in its chain is limited to the rule at its depth, which keeps
 * a repeat from adding the same test again on every positive result. A rule
 * whose conditions must all hold ("ALL") is judged by its own conditions, not
 * by the rule of the analyte the result is stored on, and adds its test once.
 */
public class ReflexRulesOnReflexedTestIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long DUO = 96811L;
    private static final long BIOLINE = 96812L;
    private static final long ABON = 96813L;
    private static final long HIV2_CONFIRM = 96814L;
    private static final long DUAL_CONFIRM = 96815L;
    private static final long SCREEN = 96816L;
    private static final long CONFIRM = 96817L;
    private static final long MIDDLE = 96818L;
    private static final long SPECIES = 96821L;
    private static final long GAMETOCYTE = 96822L;
    private static final long DENSITY = 96823L;
    private static final long[] TESTS = { DUO, BIOLINE, ABON, HIV2_CONFIRM, DUAL_CONFIRM, SCREEN, CONFIRM, MIDDLE,
            SPECIES, GAMETOCYTE, DENSITY };
    private static final long SPECIMEN = 96819L;
    private static final long REACTIVE = 968110L;
    private static final long HIV1 = 968111L;
    private static final long HIV2 = 968112L;
    private static final long HIV1_AND_2 = 968113L;
    private static final long POSITIVE = 968114L;
    private static final long PF = 968115L;
    private static final long PV = 968116L;
    private static final long NON_REACTIVE = 968117L;
    private static final long[] ANSWERS = { REACTIVE, HIV1, HIV2, HIV1_AND_2, POSITIVE, PF, PV, NON_REACTIVE };
    private static final long RULE_BASE = 968120L;

    @Autowired
    private ResultService resultService;
    @Autowired
    private PatientService patientService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private javax.sql.DataSource dataSource;

    private JdbcTemplate jdbc;
    private String userId;
    private long patientId;
    private long sampleId;
    private long itemId;
    private int ids;
    private final java.util.Map<String, Long> answerRows = new HashMap<>();
    private final List<Long> ruleTestAnalytes = new ArrayList<>();

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        userId = jdbc.queryForObject("SELECT min(id)::text FROM clinlims.system_user", String.class);
        ensureAnalysisStatuses();
        seedCatalogue();
        rule(DUO, REACTIVE, BIOLINE);
        rule(BIOLINE, HIV1, ABON);
        rule(BIOLINE, HIV2, HIV2_CONFIRM);
        rule(BIOLINE, HIV1_AND_2, DUAL_CONFIRM);
        rule(SCREEN, POSITIVE, SCREEN);
        rule(SCREEN, POSITIVE, CONFIRM);
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void everyRuleOfATestAddedByAnotherTestsReflexIsEvaluated() {
        newOrder();
        long duo = analysis(DUO, null);
        long bioline = analysis(BIOLINE, duo);
        long result = result(bioline, BIOLINE, HIV1);
        assertEquals("the result keeps the analyte of the rule at its depth, as before",
                String.valueOf(ruleTestAnalytes.get(1)), storedTestAnalyteId(result));

        assertEquals(List.of(ABON), addedTests(runReflexes(result)));
    }

    @Test
    public void eachResultOfAReflexedTestAddsTheTestItsOwnRuleNames() {
        long[][] answerToAdded = { { HIV1, ABON }, { HIV2, HIV2_CONFIRM }, { HIV1_AND_2, DUAL_CONFIRM } };
        for (long[] pair : answerToAdded) {
            newOrder();
            long duo = analysis(DUO, null);
            long bioline = analysis(BIOLINE, duo);
            long result = result(bioline, BIOLINE, pair[0]);
            assertEquals("answer " + pair[0], List.of(pair[1]), addedTests(runReflexes(result)));
        }
    }

    @Test
    public void aTestOrderedDirectlyEvaluatesEveryRule() {
        newOrder();
        long bioline = analysis(BIOLINE, null);
        long result = result(bioline, BIOLINE, HIV1);

        assertEquals(List.of(ABON), addedTests(runReflexes(result)));
    }

    /**
     * OGC-1821: a reflex does not add a test its tube already holds, but the result
     * that triggers it does not count, so a test whose rule orders it again still
     * gets its repeat.
     */
    @Test
    public void aDirectlyOrderedTestThatOrdersItselfAgainGetsTheRepeat() {
        newOrder();
        long screen = analysis(SCREEN, null);

        assertEquals(List.of(SCREEN, CONFIRM), addedTests(runReflexes(result(screen, SCREEN, POSITIVE))));
    }

    /**
     * OGC-1821: only the triggering analysis was left out of the check for a test
     * already on the tube, so a confirmation that orders the screen again found the
     * screen it was reflexed from and added nothing.
     */
    @Test
    public void aConfirmationThatOrdersTheScreenAgainGetsTheRepeat() {
        rule(MIDDLE, POSITIVE, SCREEN);
        newOrder();
        long screen = analysis(SCREEN, null);
        long confirmation = analysis(MIDDLE, screen);

        assertEquals(List.of(SCREEN), addedTests(runReflexes(result(confirmation, MIDDLE, POSITIVE))));
    }

    /**
     * A test already twice in the line of analyses the trigger was reflexed from is
     * not added a third time, so the repeat stops after one.
     */
    @Test
    public void aScreenRepeatedOnceByItsConfirmationIsNotRepeatedAgain() {
        rule(MIDDLE, POSITIVE, SCREEN);
        newOrder();
        long screen = analysis(SCREEN, null);
        long confirmation = analysis(MIDDLE, screen);
        long repeat = analysis(SCREEN, confirmation);
        long secondConfirmation = analysis(MIDDLE, repeat);

        assertEquals(List.of(), addedTests(runReflexes(result(secondConfirmation, MIDDLE, POSITIVE))));
    }

    @Test
    public void aRepeatOfItsOwnTestIsLimitedToTheRuleAtItsDepth() {
        newOrder();
        long screen = analysis(SCREEN, null);
        long repeat = analysis(SCREEN, screen);
        long result = result(repeat, SCREEN, POSITIVE);

        assertEquals("the repeat confirms and never repeats again", List.of(CONFIRM), addedTests(runReflexes(result)));
    }

    @Test
    public void aRepeatKeepsTheRuleAtItsDepthAfterAnEarlierRuleIsEdited() {
        jdbc.update("UPDATE clinlims.test_analyte SET lastupdated = NOW() WHERE test_id = ? AND id = (SELECT min(id)"
                + " FROM clinlims.test_analyte WHERE test_id = ?)", SCREEN, SCREEN);
        newOrder();
        long screen = analysis(SCREEN, null);
        long repeat = analysis(SCREEN, screen);
        long result = result(repeat, SCREEN, POSITIVE);

        assertEquals("the rules keep the order they were written in", List.of(CONFIRM),
                addedTests(runReflexes(result)));
    }

    @Test
    public void aRepeatFurtherDownTheChainIsStillLimitedToTheRuleAtItsDepth() {
        newOrder();
        long screen = analysis(SCREEN, null);
        long middle = analysis(MIDDLE, screen);
        long repeat = analysis(SCREEN, middle);
        long result = result(repeat, SCREEN, POSITIVE);

        assertEquals("an earlier run of the same test anywhere up the chain makes this a repeat", List.of(CONFIRM),
                addedTests(runReflexes(result)));
    }

    @Test
    public void aReflexedTestFiresEveryMatchingRuleWhenTheRuleAtItsDepthNeedsAllItsConditions() {
        allRule(GAMETOCYTE, SPECIES, PF);
        allRule(DENSITY, SPECIES, PF);
        newOrder();
        long duo = analysis(DUO, null);
        long species = analysis(SPECIES, duo);

        assertEquals(List.of(GAMETOCYTE, DENSITY), addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void aDirectlyOrderedTestFiresEveryMatchingRuleWhenItsFirstRuleNeedsAllItsConditions() {
        allRule(GAMETOCYTE, SPECIES, PF);
        allRule(DENSITY, SPECIES, PF);
        newOrder();
        long species = analysis(SPECIES, null);

        assertEquals(List.of(GAMETOCYTE, DENSITY), addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleWhoseOtherConditionHasNoResultHoldsBackOnlyItsOwnAction() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        rule(SPECIES, PF, DENSITY);
        newOrder();
        long species = analysis(SPECIES, null);

        assertEquals("the ALL rule waits for the Duo; the other rule on the species test still fires", List.of(DENSITY),
                addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleFiresWhenItsOtherConditionWasMetByAResultSavedEarlier() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        newOrder();
        result(analysis(DUO, null), DUO, REACTIVE);
        long species = analysis(SPECIES, null);

        assertEquals("Results Entry saves one test at a time", List.of(GAMETOCYTE),
                addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleIgnoresAnEarlierResultThatDoesNotMeetItsCondition() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        newOrder();
        result(analysis(DUO, null), DUO, NON_REACTIVE);
        long species = analysis(SPECIES, null);

        assertEquals(List.of(), addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleIgnoresAnEarlierResultOfACanceledAnalysis() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        newOrder();
        result(analysis(DUO, null, AnalysisStatus.Canceled), DUO, REACTIVE);
        long species = analysis(SPECIES, null);

        assertEquals(List.of(), addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleAddsItsTestOnceWhenEveryConditionIsInTheSameSave() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        newOrder();
        long duo = analysis(DUO, null);
        long species = analysis(SPECIES, null);

        assertEquals(List.of(BIOLINE, GAMETOCYTE),
                addedTests(runReflexes(result(duo, DUO, REACTIVE), result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleIgnoresAResultOfAnotherSampleInTheSameSave() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        newOrder();
        long duoResult = result(analysis(DUO, null), DUO, REACTIVE);
        newOrder();
        long species = analysis(SPECIES, null);

        assertEquals("only the first sample's own rule fires", List.of(BIOLINE),
                addedTests(runReflexes(duoResult, result(species, SPECIES, PF))));
    }

    @Test
    public void anAllRuleIsNotMetByTheConditionOfAnotherRuleThatAddsTheSameTest() {
        allRule(GAMETOCYTE, DUO, REACTIVE, SPECIES, PV);
        allRule(GAMETOCYTE, DUO, NON_REACTIVE, SPECIES, PF);
        newOrder();
        result(analysis(DUO, null), DUO, REACTIVE);
        long species = analysis(SPECIES, null);

        assertEquals("Reactive and Pf meet neither rule", List.of(),
                addedTests(runReflexes(result(species, SPECIES, PF))));
    }

    @Test
    public void savingAConditionAgainDoesNotAddTheTestOfItsAllRuleAgain() {
        allRule(GAMETOCYTE, SPECIES, PF, DUO, REACTIVE);
        newOrder();
        long speciesResult = result(analysis(SPECIES, null), SPECIES, PF);
        long duo = analysis(DUO, null);
        assertEquals(List.of(BIOLINE, GAMETOCYTE), addedTests(runReflexes(result(duo, DUO, REACTIVE))));

        assertEquals("the species saved again, say with a note, adds nothing", List.of(),
                addedTests(runReflexes(speciesResult)));
    }

    /** Runs the reflexes of one save, each result with the sample it belongs to. */
    private List<Long> runReflexes(long... resultIds) {
        return inTransaction(() -> {
            List<TestReflexBean> beans = new ArrayList<>();
            for (long resultId : resultIds) {
                TestReflexBean bean = new TestReflexBean();
                Result result = resultService.get(String.valueOf(resultId));
                bean.setResult(result);
                bean.setSample(result.getAnalysis().getSampleItem().getSample());
                bean.setPatient(patientService.get(String.valueOf(patientId)));
                bean.setTriggersToSelectedReflexesMap(new HashMap<>());
                beans.add(bean);
            }
            List<Long> tests = new ArrayList<>();
            new TestReflexUtil().addNewTestsToDBForReflexTests(beans, userId)
                    .forEach(a -> tests.add(Long.valueOf(a.getTest().getId())));
            return tests;
        });
    }

    private List<Long> addedTests(List<Long> tests) {
        tests.sort(Long::compare);
        return tests;
    }

    private String storedTestAnalyteId(long resultId) {
        return jdbc.queryForObject(
                "SELECT ta.id::text FROM clinlims.result r JOIN clinlims.test_analyte ta"
                        + " ON ta.analyte_id = r.analyte_id AND ta.test_id = ? WHERE r.id = ?",
                String.class, BIOLINE, resultId);
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private void seedCatalogue() {
        long specimenName = next("localization_seq");
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'ReflexChainIT',"
                + " NOW())", specimenName);
        jdbc.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'ReflexChainIT blood', 'H', 'RCB',"
                + " true, 9681, ?, NOW())", SPECIMEN, specimenName);
        for (long answer : ANSWERS) {
            jdbc.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated)"
                    + " VALUES (?, ?, 'Y', NOW())", answer, "ReflexChainIT " + answer);
        }
        for (long test : TESTS) {
            long name = next("localization_seq");
            jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'ReflexChainIT',"
                    + " NOW())", name);
            jdbc.update(
                    "INSERT INTO clinlims.localization_value (id, localization_id, locale, value, last_updated)"
                            + " VALUES (nextval('clinlims.localization_value_seq'), ?, 'en', ?, NOW())",
                    name, "ReflexChainIT" + test);
            jdbc.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                    + " name_localization_id, reporting_name_localization_id) VALUES (?, ?, ?, 'Y', ?, NOW(), ?, ?)",
                    test, "ReflexChainIT" + test, "reflex chain it " + test, UUID.randomUUID().toString(), name, name);
            jdbc.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id, is_panel)"
                    + " VALUES (nextval('clinlims.sample_type_test_seq'), ?, ?, false)", SPECIMEN, test);
        }
        answers(DUO, REACTIVE, NON_REACTIVE);
        answers(BIOLINE, HIV1, HIV2, HIV1_AND_2);
        answers(SCREEN, POSITIVE);
        answers(MIDDLE, POSITIVE);
        answers(SPECIES, PF, PV);
    }

    private void answers(long test, long... values) {
        for (long value : values) {
            long id = next("test_result_seq");
            jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, sort_order, is_active,"
                    + " lastupdated) VALUES (?, ?, 'D', ?, 1, true, NOW())", id, test, String.valueOf(value));
            answerRows.put(test + ":" + value, id);
        }
    }

    /**
     * One rule as the Reflex Tests Management page saves it: its own analyte, a
     * reflex test analyte on the trigger test with no sort order, and the reflex
     * row. Ids rise in the order the rules are written, as the sequences give them.
     */
    private void rule(long trigger, long answer, long added) {
        int rule = (int) RULE_BASE + ids++;
        jdbc.update("INSERT INTO clinlims.analyte (id, name, is_active, lastupdated) VALUES (?, ?, 'Y', NOW())", rule,
                "ReflexChainIT rule " + rule);
        jdbc.update("INSERT INTO clinlims.test_analyte (id, test_id, analyte_id, result_group, testalyt_type,"
                + " lastupdated) VALUES (?, ?, ?, '30', 'R', NOW())", rule, trigger, rule);
        if (trigger == BIOLINE) {
            ruleTestAnalytes.add((long) rule);
        }
        jdbc.update("INSERT INTO clinlims.reflex_rule (id, rule_name, overall, toggled, active, analyte_id)"
                + " VALUES (?, ?, 'ANY', true, true, ?)", rule, "ReflexChainIT rule " + rule, rule);
        jdbc.update(
                "INSERT INTO clinlims.test_reflex (id, test_id, tst_rslt_id, add_test_id, relation,"
                        + " sample_type_id, add_sample_type_id, internal_note, test_analyte_id, lastupdated)"
                        + " VALUES (?, ?, ?, ?, 'EQUALS', ?, ?, 'reflex chain it', ?, NOW())",
                rule, trigger, answerRows.get(trigger + ":" + answer), added, SPECIMEN, SPECIMEN, rule);
    }

    /**
     * A rule whose conditions must all hold, as the Reflex Tests Management page
     * saves it: its own analyte, and for each condition (a trigger test and its
     * answer, in pairs) a reflex test analyte on the trigger test, the condition
     * row and the reflex row that adds {@code added}.
     */
    private void allRule(long added, long... triggerAnswerPairs) {
        int rule = (int) RULE_BASE + ids++;
        jdbc.update("INSERT INTO clinlims.analyte (id, name, is_active, lastupdated) VALUES (?, ?, 'Y', NOW())", rule,
                "ReflexChainIT rule " + rule);
        jdbc.update("INSERT INTO clinlims.reflex_rule (id, rule_name, overall, toggled, active, analyte_id)"
                + " VALUES (?, ?, 'ALL', true, true, ?)", rule, "ReflexChainIT rule " + rule, rule);
        for (int i = 0; i < triggerAnswerPairs.length; i += 2) {
            long trigger = triggerAnswerPairs[i];
            long answer = triggerAnswerPairs[i + 1];
            int condition = (int) RULE_BASE + ids++;
            jdbc.update("INSERT INTO clinlims.test_analyte (id, test_id, analyte_id, result_group, testalyt_type,"
                    + " lastupdated) VALUES (?, ?, ?, '30', 'R', NOW())", condition, trigger, rule);
            jdbc.update(
                    "INSERT INTO clinlims.reflex_rule_condition (id, sample_id, test_name, test_id, relation, value,"
                            + " reflex_rule_id, test_analyte_id) VALUES (?, ?, ?, ?, 'EQUALS', ?, ?, ?)",
                    condition, String.valueOf(SPECIMEN), "ReflexChainIT" + trigger, String.valueOf(trigger),
                    String.valueOf(answer), rule, condition);
            jdbc.update(
                    "INSERT INTO clinlims.test_reflex (id, test_id, tst_rslt_id, add_test_id, relation,"
                            + " sample_type_id, add_sample_type_id, internal_note, test_analyte_id, lastupdated)"
                            + " VALUES (?, ?, ?, ?, 'EQUALS', ?, ?, 'reflex chain it', ?, NOW())",
                    condition, trigger, answerRows.get(trigger + ":" + answer), added, SPECIMEN, SPECIMEN, condition);
        }
    }

    private void newOrder() {
        if (patientId == 0) {
            long personId = next("person_seq");
            patientId = next("patient_seq");
            jdbc.update("INSERT INTO clinlims.person (id, last_name, first_name, lastupdated)"
                    + " VALUES (?, 'REFLEXCHAINIT', 'Test', NOW())", personId);
            LocalDate birthDate = LocalDate.now().minusYears(30);
            jdbc.update(
                    "INSERT INTO clinlims.patient (id, person_id, gender, birth_date, entered_birth_date,"
                            + " is_merged, lastupdated) VALUES (?, ?, 'F', ?, ?, false, NOW())",
                    patientId, personId, Timestamp.valueOf(birthDate.atStartOfDay()),
                    DateUtil.formatDateAsText(java.sql.Date.valueOf(birthDate)));
        }
        sampleId = next("sample_seq");
        jdbc.update("INSERT INTO clinlims.sample (id, accession_number, entered_date, received_date, is_confirmation,"
                + " domain) VALUES (?, ?, NOW(), NOW(), false, 'H')", sampleId, "REFLEXCHAINIT" + sampleId);
        jdbc.update("INSERT INTO clinlims.sample_human (id, samp_id, patient_id) VALUES (?, ?, ?)",
                next("sample_human_seq"), sampleId, patientId);
        itemId = next("sample_item_seq");
        jdbc.update(
                "INSERT INTO clinlims.sample_item (id, sort_order, status_id, samp_id, typeosamp_id)"
                        + " VALUES (?, 1, ?::numeric, ?, ?::numeric)",
                itemId, statusService.getStatusID(AnalysisStatus.NotStarted), sampleId, SPECIMEN);
    }

    private long analysis(long test, Long parent) {
        return analysis(test, parent, AnalysisStatus.TechnicalAcceptance);
    }

    private long analysis(long test, Long parent, AnalysisStatus status) {
        long id = next("analysis_seq");
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, status_id, revision, analysis_type,"
                + " started_date, is_reportable, parent_analysis_id, type_of_sample_name, lastupdated) VALUES (?, ?, ?,"
                + " ?::numeric, 1, 'ROUTINE', NOW(), 'Y', ?, 'ReflexChainIT blood', NOW())", id, itemId, test,
                statusService.getStatusID(status), parent);
        return id;
    }

    /**
     * Saves the answer on the analysis and stores the analyte the result save picks
     * for it ({@link ResultUtil#getTestAnalyteForResult}).
     */
    private long result(long analysis, long test, long answer) {
        long id = next("result_seq");
        jdbc.update(
                "INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, sort_order,"
                        + " lastupdated) VALUES (?, ?, ?, 'D', ?, 0, NOW())",
                id, analysis, answerRows.get(test + ":" + answer), String.valueOf(answer));
        String analyte = inTransaction(() -> {
            Result result = resultService.get(String.valueOf(id));
            TestAnalyte testAnalyte = ResultUtil.getTestAnalyteForResult(result);
            return testAnalyte == null ? null : testAnalyte.getAnalyte().getId();
        });
        jdbc.update("UPDATE clinlims.result SET analyte_id = ?::numeric WHERE id = ?", analyte, id);
        return id;
    }

    private void ensureAnalysisStatuses() {
        for (String name : new String[] { "Not Tested", "Test Canceled", "Technical Acceptance", "Technical Rejected",
                "Biologist Rejection", "Finalized" }) {
            jdbc.update("INSERT INTO clinlims.status_of_sample (id, description, code, status_type, name, is_active,"
                    + " lastupdated) SELECT (SELECT COALESCE(MAX(id), 0) + 1 FROM clinlims.status_of_sample), ?, '1',"
                    + " 'ANALYSIS', ?, 'Y', NOW() WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample WHERE"
                    + " status_type = 'ANALYSIS' AND name = ?)", name, name, name);
        }
        statusService.refreshCache();
    }

    private long next(String sequence) {
        return jdbc.queryForObject("SELECT nextval('clinlims." + sequence + "')", Long.class);
    }

    private void cleanup() {
        String ourAnalyses = "SELECT a.id FROM clinlims.analysis a JOIN clinlims.sample_item si ON si.id ="
                + " a.sampitem_id JOIN clinlims.sample s ON s.id = si.samp_id WHERE s.accession_number LIKE"
                + " 'REFLEXCHAINIT%'";
        jdbc.update("DELETE FROM clinlims.note WHERE reference_id IN (" + ourAnalyses + ")");
        jdbc.update("DELETE FROM clinlims.result WHERE analysis_id IN (" + ourAnalyses + ")");
        jdbc.update("UPDATE clinlims.analysis SET parent_analysis_id = NULL, parent_result_id = NULL WHERE id IN ("
                + ourAnalyses + ")");
        jdbc.update("DELETE FROM clinlims.analysis WHERE id IN (" + ourAnalyses + ")");
        jdbc.update("DELETE FROM clinlims.sample_item WHERE samp_id IN (SELECT id FROM clinlims.sample WHERE"
                + " accession_number LIKE 'REFLEXCHAINIT%')");
        jdbc.update("DELETE FROM clinlims.sample_human WHERE samp_id IN (SELECT id FROM clinlims.sample WHERE"
                + " accession_number LIKE 'REFLEXCHAINIT%')");
        jdbc.update("DELETE FROM clinlims.sample WHERE accession_number LIKE 'REFLEXCHAINIT%'");
        jdbc.update("DELETE FROM clinlims.patient WHERE person_id IN (SELECT id FROM clinlims.person WHERE"
                + " last_name = 'REFLEXCHAINIT')");
        jdbc.update("DELETE FROM clinlims.person WHERE last_name = 'REFLEXCHAINIT'");
        long last = RULE_BASE + 49;
        jdbc.update("DELETE FROM clinlims.test_reflex WHERE id BETWEEN ? AND ?", RULE_BASE, last);
        jdbc.update("DELETE FROM clinlims.reflex_rule_condition WHERE id BETWEEN ? AND ?", RULE_BASE, last);
        jdbc.update("DELETE FROM clinlims.reflex_rule WHERE id BETWEEN ? AND ?", RULE_BASE, last);
        jdbc.update("DELETE FROM clinlims.test_analyte WHERE id BETWEEN ? AND ?", RULE_BASE, last);
        jdbc.update("DELETE FROM clinlims.analyte WHERE id BETWEEN ? AND ?", RULE_BASE, last);
        for (long test : TESTS) {
            jdbc.update("DELETE FROM clinlims.test_result WHERE test_id = ?", test);
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE test_id = ?", test);
            jdbc.update("DELETE FROM clinlims.test WHERE id = ?", test);
        }
        for (long answer : ANSWERS) {
            jdbc.update("DELETE FROM clinlims.dictionary WHERE id = ?", answer);
        }
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE id = ?", SPECIMEN);
        jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id IN (SELECT id FROM"
                + " clinlims.localization WHERE description = 'ReflexChainIT')");
        jdbc.update("DELETE FROM clinlims.localization WHERE description = 'ReflexChainIT'");
        patientId = 0;
        ids = 0;
        answerRows.clear();
        ruleTestAnalytes.clear();
    }
}
