package org.openelisglobal.testReflex;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.testreflex.action.util.TestReflexBean;
import org.openelisglobal.testreflex.action.util.TestReflexUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A reflex rule set to ALL adds its test when every condition holds on the same
 * order. Results of other orders saved together with it do not count, and the
 * order's own results count whether they were saved now or earlier. A rule set
 * to ANY fires on a condition of its own that holds. Each tube gets a test
 * added by a reflex once, on its own tube, however many rules or conditions
 * send it there.
 */
public class ReflexRuleAllConditionsIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long FIRST = 96411L;
    private static final long SECOND = 96412L;
    private static final long ADDED = 96413L;
    private static final long SPECIMEN = 96414L;
    private static final long ANALYTE = 96415L;
    private static final int RULE = 96416;
    private static final long NO_TEST = 96417L;
    private static final long OTHER_SPECIMEN = 96418L;
    private static final long OTHER_RULE = 96419L;
    private static final long ADDED_TOO = 96420L;
    private static final long SECOND_ACTION = 96421L;

    @Autowired
    private ResultService resultService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private javax.sql.DataSource dataSource;

    private JdbcTemplate jdbc;
    private String userId;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        userId = jdbc.queryForObject("SELECT min(id)::text FROM clinlims.system_user", String.class);
        ensureAnalysisStatuses();
        seedCatalogue();
        seedRule();
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void conditionsMetByTwoDifferentOrdersDoNotAddTheTest() {
        long firstOrder = newOrder();
        long secondOrder = newOrder();
        save(result(firstOrder, FIRST, "20"), result(firstOrder, SECOND, "35"), result(secondOrder, FIRST, "35"),
                result(secondOrder, SECOND, "20"));

        assertEquals("only the first condition holds on this order", 0, addedTests(firstOrder));
        assertEquals("only the second condition holds on this order", 0, addedTests(secondOrder));
    }

    @Test
    public void conditionsMetByOneOrderSavedTogetherAddTheTestOnce() {
        long order = newOrder();
        save(result(order, FIRST, "20"), result(order, SECOND, "20"));

        assertEquals(1, addedTests(order));
    }

    @Test
    public void conditionsMetByOneOrderSavedOneAfterTheOtherAddTheTestOnce() {
        long order = newOrder();
        save(result(order, FIRST, "20"));
        assertEquals("the second condition is not known yet", 0, addedTests(order));

        save(result(order, SECOND, "20"));
        assertEquals(1, addedTests(order));
    }

    @Test
    public void oneConditionOutOfTwoDoesNotAddTheTest() {
        long order = newOrder();
        save(result(order, FIRST, "20"), result(order, SECOND, "35"));

        assertEquals(0, addedTests(order));
    }

    @Test
    public void twoConditionsOnTheSameTestMustBothHold() {
        clearConditions();
        condition(FIRST, FIRST, "GREATER_THAN", "10");
        condition(SECOND, FIRST, "LESS_THAN", "20");

        long below = newOrder();
        save(result(below, FIRST, "5"));
        assertEquals("5 is below 20 but not above 10", 0, addedTests(below));

        long between = newOrder();
        save(result(between, FIRST, "15"));
        assertEquals(1, addedTests(between));
    }

    @Test
    public void anEarlierResultThatIsNotANumberMeetsNoConditionAndDoesNotStopTheSave() {
        long order = newOrder();
        result(order, FIRST, "<5");
        save(result(order, SECOND, "20"));

        assertEquals(0, addedTests(order));
    }

    @Test
    public void aRejectedResultDoesNotMeetACondition() {
        for (AnalysisStatus rejected : new AnalysisStatus[] { AnalysisStatus.TechnicalRejected,
                AnalysisStatus.BiologistRejected, AnalysisStatus.SampleRejected, AnalysisStatus.Canceled }) {
            long order = newOrder();
            String first = result(order, FIRST, "20");
            jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = (SELECT analysis_id FROM"
                    + " clinlims.result WHERE id = ?::numeric)", statusService.getStatusID(rejected), first);
            save(result(order, SECOND, "20"));

            assertEquals(rejected.name(), 0, addedTests(order));
        }
    }

    /**
     * OGC-1821: a rule saved with an action naming no test left a reflex row that
     * adds nothing. Every result entered for the test it watches then failed with a
     * server error, and the other rules on that test never ran.
     */
    @Test
    public void aReflexRowThatAddsNoTestDoesNotStopTheSaveOrTheOtherRules() {
        jdbc.update("INSERT INTO clinlims.analyte (id, name, is_active, lastupdated) VALUES (?, 'AllRuleIT no test',"
                + " 'Y', NOW())", NO_TEST);
        jdbc.update("INSERT INTO clinlims.reflex_rule (id, rule_name, overall, toggled, active, analyte_id)"
                + " VALUES (?, 'AllRuleIT no test', 'ANY', true, true, ?)", (int) NO_TEST, (int) NO_TEST);
        jdbc.update("INSERT INTO clinlims.test_analyte (id, test_id, analyte_id, result_group, testalyt_type,"
                + " lastupdated) VALUES (?, ?, ?, '30', 'R', NOW())", NO_TEST, FIRST, NO_TEST);
        jdbc.update("INSERT INTO clinlims.test_reflex (id, test_id, tst_rslt_id, add_test_id, relation,"
                + " non_dictionary_value, sample_type_id, test_analyte_id, lastupdated) SELECT ?, ?, tr.id, NULL,"
                + " 'LESS_THAN', '25', ?, ?, NOW() FROM clinlims.test_result tr WHERE tr.test_id = ?", NO_TEST, FIRST,
                SPECIMEN, NO_TEST, FIRST);

        long order = newOrder();
        save(result(order, FIRST, "20"), result(order, SECOND, "20"));

        assertEquals(1, addedTests(order));
    }

    /**
     * OGC-1821: a row fired when any row adding the same test held, so "above 100
     * on this specimen or above 10 on another" ordered its test for 50 here.
     */
    @Test
    public void aRowFiresOnlyOnItsOwnCondition() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        condition(SECOND, FIRST, "GREATER_THAN", "10", OTHER_SPECIMEN);

        long fifty = newOrder();
        save(result(fifty, FIRST, "50"));
        assertEquals("50 is above 10 only on the other specimen", 0, addedTests(fifty));

        long hundredFifty = newOrder();
        save(result(hundredFifty, FIRST, "150"));
        assertEquals(1, addedTests(hundredFifty));
    }

    /**
     * OGC-1821: another rule's row adding the same test, here of a rule switched
     * off, made this rule fire on a value its own condition does not take.
     */
    @Test
    public void anotherRuleAddingTheSameTestDoesNotFireThisOne() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        otherRule(false, "GREATER_THAN", "10", ADDED);

        long order = newOrder();
        save(result(order, FIRST, "50"));

        assertEquals(0, addedTests(order));
    }

    /**
     * OGC-1821: each condition met added the rule's test again, so an order meeting
     * two conditions of one ANY rule got the test twice.
     */
    @Test
    public void anAnyRuleMetTwiceOnOneOrderAddsTheTestOnce() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "10", SPECIMEN);
        condition(SECOND, SECOND, "GREATER_THAN", "10", SPECIMEN);

        long order = newOrder();
        save(result(order, FIRST, "20"), result(order, SECOND, "20"));

        assertEquals(1, addedTests(order));
    }

    /**
     * OGC-1821: each tube's reflexed test goes on that tube. The generated test
     * went on the order's first tube of the type, so two Serum tubes put both tests
     * on tube 1, and once a rule with several conditions added its test once per
     * order, tube 2 got nothing.
     */
    @Test
    public void twoTubesOfOneTypeEachGetTheTestOnTheirOwnTube() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        long single = newOrder(2);
        List<Long> singleTubes = tubes(single);
        save(resultOnTube(singleTubes.get(0), FIRST, "150"), resultOnTube(singleTubes.get(1), FIRST, "150"));
        assertEquals("one condition", singleTubes, tubesWithAddedTest(single));

        condition(SECOND, FIRST, "LESS_THAN", "3", SPECIMEN);
        long several = newOrder(2);
        List<Long> severalTubes = tubes(several);
        save(resultOnTube(severalTubes.get(0), FIRST, "150"), resultOnTube(severalTubes.get(1), FIRST, "150"));
        assertEquals("two conditions", severalTubes, tubesWithAddedTest(several));
    }

    /**
     * OGC-1821: a cancelled test on the tube, as a reflex leaves it, does not stop
     * a rule with several conditions from ordering it again.
     */
    @Test
    public void aCancelledTestIsOrderedAgain() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "10", SPECIMEN);
        condition(SECOND, SECOND, "GREATER_THAN", "10", SPECIMEN);
        long order = newOrder();
        jdbc.update(
                "INSERT INTO clinlims.analysis (id, sampitem_id, test_id, status_id, revision, analysis_type,"
                        + " started_date, is_reportable, type_of_sample_name, lastupdated) VALUES (?, ?, ?, ?::numeric,"
                        + " 1, 'ROUTINE', NOW(), 'Y', 'AllRuleIT swab', NOW())",
                next("analysis_seq"), tubes(order).get(0), ADDED, statusService.getStatusID(AnalysisStatus.Canceled));

        save(result(order, FIRST, "20"));

        assertEquals("the cancelled one and the one ordered again", 2, addedTests(order));
        assertEquals(tubes(order), tubesWithAddedTest(order));
    }

    /**
     * OGC-1821: once a tube's first reflex row had fired, its next rows looked for
     * their test on the whole order, so with two tubes out of range a rule adding
     * two tests gave the second tube only one of them.
     */
    @Test
    public void aRuleAddingTwoTestsGivesEachTubeBoth() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        secondAction(FIRST, ADDED_TOO);
        long order = newOrder(2);
        List<Long> tubes = tubes(order);
        save(resultOnTube(tubes.get(0), FIRST, "150"), resultOnTube(tubes.get(1), FIRST, "150"));

        assertEquals(tubes, tubesWith(order, ADDED));
        assertEquals(tubes, tubesWith(order, ADDED_TOO));
    }

    /** OGC-1821: the same with two rules on the test, each adding its own test. */
    @Test
    public void twoRulesOnOneTestEachGiveEveryTubeTheirTest() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        otherRule(true, "GREATER_THAN", "10", ADDED_TOO);
        long order = newOrder(2);
        List<Long> tubes = tubes(order);
        save(resultOnTube(tubes.get(0), FIRST, "150"), resultOnTube(tubes.get(1), FIRST, "150"));

        assertEquals(tubes, tubesWith(order, ADDED));
        assertEquals(tubes, tubesWith(order, ADDED_TOO));
    }

    @Test
    public void twoRulesAddingOneTestGiveEachTubeItOnce() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        otherRule(true, "GREATER_THAN", "10", ADDED);
        long order = newOrder(2);
        List<Long> tubes = tubes(order);
        save(resultOnTube(tubes.get(0), FIRST, "150"), resultOnTube(tubes.get(1), FIRST, "150"));

        assertEquals(tubes, tubesWith(order, ADDED));
    }

    /**
     * OGC-1821: a switched-off rule's row that held marked the result as having
     * fired though it added nothing, so the active rule then looked over the whole
     * order and the second tube went without. The results are stored on the
     * switched-off rule's analyte so its row comes first.
     */
    @Test
    public void aSwitchedOffRuleDoesNotHoldBackTheSecondTube() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        otherRule(false, "GREATER_THAN", "10", ADDED_TOO);
        long order = newOrder(2);
        List<Long> tubes = tubes(order);
        save(resultOnTube(tubes.get(0), FIRST, "150", OTHER_RULE),
                resultOnTube(tubes.get(1), FIRST, "150", OTHER_RULE));

        assertEquals(tubes, tubesWith(order, ADDED));
        assertEquals("the rule is off", List.of(), tubesWith(order, ADDED_TOO));
    }

    /**
     * OGC-1821: a corrected result that now meets another rule gets that rule's
     * test on its own tube, though the order's other tube has it already. Saved
     * again, it adds nothing more.
     */
    @Test
    public void aCorrectedTubeGetsTheTestTheOtherTubeHas() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        otherRule(true, "LESS_THAN", "3", ADDED_TOO);
        long order = newOrder(2);
        List<Long> tubes = tubes(order);
        String first = resultOnTube(tubes.get(0), FIRST, "150");
        save(first, resultOnTube(tubes.get(1), FIRST, "1"));
        assertEquals(List.of(tubes.get(0)), tubesWith(order, ADDED));
        assertEquals(List.of(tubes.get(1)), tubesWith(order, ADDED_TOO));

        jdbc.update("UPDATE clinlims.result SET value = '1' WHERE id = ?::numeric", first);
        save(first);
        assertEquals(tubes, tubesWith(order, ADDED_TOO));

        save(first);
        assertEquals("saved again", tubes, tubesWith(order, ADDED_TOO));
        assertEquals(List.of(tubes.get(0)), tubesWith(order, ADDED));
    }

    /**
     * OGC-1821: a test already on the tube, here ordered with the trigger, is not
     * ordered a second time by a reflex.
     */
    @Test
    public void aTestAlreadyOnTheTubeIsNotAddedAgain() {
        anyOf();
        condition(FIRST, FIRST, "GREATER_THAN", "100", SPECIMEN);
        long order = newOrder();
        resultOnTube(tubes(order).get(0), ADDED, "5");

        save(result(order, FIRST, "150"));

        assertEquals(1, addedTests(order));
    }

    /** The rule becomes ANY, with no conditions yet. */
    private void anyOf() {
        clearConditions();
        jdbc.update("UPDATE clinlims.reflex_rule SET overall = 'ANY' WHERE id = ?", RULE);
    }

    private void save(String... resultIds) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            List<TestReflexBean> beans = new ArrayList<>();
            for (String id : resultIds) {
                TestReflexBean bean = new TestReflexBean();
                bean.setResult(resultService.get(id));
                bean.setSample(bean.getResult().getAnalysis().getSampleItem().getSample());
                bean.setTriggersToSelectedReflexesMap(new HashMap<>());
                beans.add(bean);
            }
            new TestReflexUtil().addNewTestsToDBForReflexTests(beans, userId);
        });
    }

    private int addedTests(long order) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.analysis a JOIN clinlims.sample_item si"
                        + " ON si.id = a.sampitem_id WHERE si.samp_id = ? AND a.test_id = ?",
                Integer.class, order, ADDED);
    }

    private long newOrder() {
        return newOrder(1);
    }

    /** An order with this many tubes of SPECIMEN. */
    private long newOrder(int tubes) {
        long sample = next("sample_seq");
        jdbc.update("INSERT INTO clinlims.sample (id, accession_number, entered_date, received_date, is_confirmation,"
                + " domain) VALUES (?, ?, NOW(), NOW(), false, 'H')", sample, "ALLRULE" + sample);
        for (int tube = 1; tube <= tubes; tube++) {
            jdbc.update(
                    "INSERT INTO clinlims.sample_item (id, sort_order, status_id, samp_id, typeosamp_id)"
                            + " VALUES (?, ?, ?::numeric, ?, ?::numeric)",
                    next("sample_item_seq"), tube, statusService.getStatusID(AnalysisStatus.NotStarted), sample,
                    SPECIMEN);
        }
        return sample;
    }

    private List<Long> tubes(long order) {
        return jdbc.queryForList("SELECT id FROM clinlims.sample_item WHERE samp_id = ? ORDER BY sort_order",
                Long.class, order);
    }

    private List<Long> tubesWithAddedTest(long order) {
        return tubesWith(order, ADDED);
    }

    /** The tubes holding the test not cancelled, in tube order, once per test. */
    private List<Long> tubesWith(long order, long test) {
        return jdbc.queryForList(
                "SELECT si.id FROM clinlims.analysis a JOIN clinlims.sample_item si ON si.id = a.sampitem_id"
                        + " WHERE si.samp_id = ? AND a.test_id = ? AND a.status_id <> ?::numeric ORDER BY si.sort_order",
                Long.class, order, test, statusService.getStatusID(AnalysisStatus.Canceled));
    }

    private String result(long order, long test, String value) {
        return resultOnTube(tubes(order).get(0), test, value);
    }

    private String resultOnTube(long tube, long test, String value) {
        return resultOnTube(tube, test, value, ANALYTE);
    }

    private String resultOnTube(long tube, long test, String value, long analyte) {
        long analysis = next("analysis_seq");
        jdbc.update(
                "INSERT INTO clinlims.analysis (id, sampitem_id, test_id, status_id, revision, analysis_type,"
                        + " started_date, is_reportable, lastupdated) VALUES (?, ?, ?, ?::numeric, 1, 'ROUTINE',"
                        + " NOW(), 'Y', NOW())",
                analysis, tube, test, statusService.getStatusID(AnalysisStatus.TechnicalAcceptance));
        long result = next("result_seq");
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, analyte_id,"
                + " sort_order, lastupdated) SELECT ?, ?, tr.id, 'N', ?, ?, 0, NOW() FROM clinlims.test_result tr"
                + " WHERE tr.test_id = ?", result, analysis, value, analyte, test);
        return String.valueOf(result);
    }

    private void seedCatalogue() {
        long specimenName = localization("AllRuleIT swab");
        jdbc.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'AllRuleIT swab', 'H', 'ARI', true,"
                + " 9641, ?, NOW())", SPECIMEN, specimenName);
        long otherName = localization("AllRuleIT blood");
        jdbc.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'AllRuleIT blood', 'H', 'ARB', true,"
                + " 9642, ?, NOW())", OTHER_SPECIMEN, otherName);
        for (long test : new long[] { FIRST, SECOND, ADDED, ADDED_TOO }) {
            long name = localization("AllRuleIT" + test);
            jdbc.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                    + " name_localization_id, reporting_name_localization_id) VALUES (?, ?, ?, 'Y', ?, NOW(), ?, ?)",
                    test, "AllRuleIT" + test, "all rule it " + test, UUID.randomUUID().toString(), name, name);
            jdbc.update("INSERT INTO clinlims.sampletype_test (id, sample_type_id, test_id, is_panel)"
                    + " VALUES (nextval('clinlims.sample_type_test_seq'), ?, ?, false)", SPECIMEN, test);
            jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, sort_order, is_active,"
                    + " lastupdated) VALUES (?, ?, 'N', 1, true, NOW())", next("test_result_seq"), test);
        }
    }

    /** ALL of: FIRST below 25, SECOND below 25. Then add ADDED. */
    private void seedRule() {
        jdbc.update("INSERT INTO clinlims.analyte (id, name, is_active, lastupdated) VALUES (?, 'AllRuleIT', 'Y',"
                + " NOW())", ANALYTE);
        jdbc.update("INSERT INTO clinlims.reflex_rule (id, rule_name, overall, toggled, active, analyte_id)"
                + " VALUES (?, 'AllRuleIT', 'ALL', true, true, ?)", RULE, (int) ANALYTE);
        condition(FIRST, FIRST, "LESS_THAN", "25");
        condition(SECOND, SECOND, "LESS_THAN", "25");
    }

    private void condition(long id, long test, String relation, String value) {
        condition(id, test, relation, value, SPECIMEN);
    }

    /**
     * The condition, its test analyte and its reflex row share one id; the rule
     * adds ADDED on SPECIMEN.
     */
    private void condition(long id, long test, String relation, String value, long specimen) {
        jdbc.update("INSERT INTO clinlims.test_analyte (id, test_id, analyte_id, result_group, testalyt_type,"
                + " lastupdated) VALUES (?, ?, ?, '30', 'R', NOW())", id, test, ANALYTE);
        jdbc.update(
                "INSERT INTO clinlims.reflex_rule_condition (id, sample_id, test_name, test_id, relation, value,"
                        + " reflex_rule_id, test_analyte_id) VALUES (?, ?, 'AllRuleIT', ?, ?, ?, ?, ?)",
                (int) id, String.valueOf(specimen), String.valueOf(test), relation, value, RULE, (int) id);
        jdbc.update("INSERT INTO clinlims.test_reflex (id, test_id, tst_rslt_id, add_test_id, relation,"
                + " non_dictionary_value, sample_type_id, add_sample_type_id, test_analyte_id, lastupdated)"
                + " SELECT ?, ?, tr.id, ?, ?, ?, ?, ?, ?, NOW() FROM clinlims.test_result tr WHERE tr.test_id = ?", id,
                test, ADDED, relation, value, specimen, SPECIMEN, id, test);
    }

    /** A second action on the condition's row: one more row adding the test. */
    private void secondAction(long condition, long added) {
        jdbc.update(
                "INSERT INTO clinlims.test_reflex (id, test_id, tst_rslt_id, add_test_id, relation,"
                        + " non_dictionary_value, sample_type_id, add_sample_type_id, test_analyte_id, lastupdated)"
                        + " SELECT ?, test_id, tst_rslt_id, ?, relation, non_dictionary_value, sample_type_id,"
                        + " add_sample_type_id, test_analyte_id, NOW() FROM clinlims.test_reflex WHERE id = ?",
                SECOND_ACTION, added, condition);
    }

    /**
     * Another ANY rule on FIRST over SPECIMEN, adding the test on SPECIMEN; its
     * analyte, test analyte and row share the id OTHER_RULE.
     */
    private void otherRule(boolean active, String relation, String value, long added) {
        jdbc.update("INSERT INTO clinlims.analyte (id, name, is_active, lastupdated) VALUES (?, 'AllRuleIT other',"
                + " 'Y', NOW())", OTHER_RULE);
        jdbc.update(
                "INSERT INTO clinlims.reflex_rule (id, rule_name, overall, toggled, active, analyte_id)"
                        + " VALUES (?, 'AllRuleIT other', 'ANY', ?, ?, ?)",
                (int) OTHER_RULE, active, active, (int) OTHER_RULE);
        jdbc.update("INSERT INTO clinlims.test_analyte (id, test_id, analyte_id, result_group, testalyt_type,"
                + " lastupdated) VALUES (?, ?, ?, '30', 'R', NOW())", OTHER_RULE, FIRST, OTHER_RULE);
        jdbc.update("INSERT INTO clinlims.test_reflex (id, test_id, tst_rslt_id, add_test_id, relation,"
                + " non_dictionary_value, sample_type_id, add_sample_type_id, test_analyte_id, lastupdated)"
                + " SELECT ?, ?, tr.id, ?, ?, ?, ?, ?, ?, NOW() FROM clinlims.test_result tr WHERE tr.test_id = ?",
                OTHER_RULE, FIRST, added, relation, value, SPECIMEN, SPECIMEN, OTHER_RULE, FIRST);
    }

    private void clearConditions() {
        jdbc.update("DELETE FROM clinlims.test_reflex WHERE id IN (?, ?, ?)", FIRST, SECOND, SECOND_ACTION);
        jdbc.update("DELETE FROM clinlims.reflex_rule_condition WHERE reflex_rule_id = ?", RULE);
        jdbc.update("DELETE FROM clinlims.test_analyte WHERE id IN (?, ?)", FIRST, SECOND);
    }

    private long localization(String value) {
        long id = next("localization_seq");
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'AllRuleIT', NOW())",
                id);
        jdbc.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value, last_updated)"
                + " VALUES (nextval('clinlims.localization_value_seq'), ?, 'en', ?, NOW())", id, value);
        return id;
    }

    private void ensureAnalysisStatuses() {
        for (String name : Arrays.asList("Not Tested", "Test Canceled", "Technical Acceptance", "Technical Rejected",
                "Biologist Rejection", "Sample Rejected", "Finalized")) {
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
        String samples = "(SELECT id FROM clinlims.sample WHERE accession_number LIKE 'ALLRULE%')";
        String analyses = "(SELECT a.id FROM clinlims.analysis a JOIN clinlims.sample_item si ON si.id = a.sampitem_id"
                + " WHERE si.samp_id IN " + samples + ")";
        jdbc.update("DELETE FROM clinlims.note WHERE reference_id IN " + analyses);
        jdbc.update("UPDATE clinlims.analysis SET parent_analysis_id = NULL, parent_result_id = NULL WHERE id IN "
                + analyses);
        jdbc.update("DELETE FROM clinlims.result WHERE analysis_id IN " + analyses);
        jdbc.update("DELETE FROM clinlims.analysis WHERE id IN " + analyses);
        jdbc.update("DELETE FROM clinlims.sample_item WHERE samp_id IN " + samples);
        jdbc.update("DELETE FROM clinlims.sample WHERE id IN " + samples);
        clearConditions();
        jdbc.update("DELETE FROM clinlims.test_reflex WHERE id IN (?, ?)", NO_TEST, OTHER_RULE);
        jdbc.update("DELETE FROM clinlims.test_analyte WHERE id IN (?, ?)", NO_TEST, OTHER_RULE);
        jdbc.update("DELETE FROM clinlims.reflex_rule WHERE id IN (?, ?, ?)", RULE, (int) NO_TEST, (int) OTHER_RULE);
        jdbc.update("DELETE FROM clinlims.analyte WHERE id IN (?, ?, ?)", ANALYTE, NO_TEST, OTHER_RULE);
        jdbc.update("DELETE FROM clinlims.test_result WHERE test_id IN (?, ?, ?, ?)", FIRST, SECOND, ADDED, ADDED_TOO);
        jdbc.update("DELETE FROM clinlims.sampletype_test WHERE test_id IN (?, ?, ?, ?)", FIRST, SECOND, ADDED,
                ADDED_TOO);
        jdbc.update("DELETE FROM clinlims.test WHERE id IN (?, ?, ?, ?)", FIRST, SECOND, ADDED, ADDED_TOO);
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE id IN (?, ?)", SPECIMEN, OTHER_SPECIMEN);
        jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id IN (SELECT id FROM"
                + " clinlims.localization WHERE description = 'AllRuleIT')");
        jdbc.update("DELETE FROM clinlims.localization WHERE description = 'AllRuleIT'");
    }
}
