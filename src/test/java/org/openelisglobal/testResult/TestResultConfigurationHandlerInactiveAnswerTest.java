package org.openelisglobal.testResult;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A test results file that switches an answer off keeps one link for it. The
 * loader looked for the existing link among active links only, so every later
 * load of the file added another inactive copy, and switching the answer back
 * on added a second link beside the inactive one.
 */
public class TestResultConfigurationHandlerInactiveAnswerTest extends BaseWebContextSensitiveTest {

    private static final String ANSWER = "Inactive Link Answer";
    private static final String HEADER = "testName,resultType,resultValue,isActive\n";

    @Autowired
    @Qualifier("testResultConfigurationHandler")
    private DomainConfigurationHandler handler;

    private String answerId;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/test-result.xml");
        jdbcTemplate.update("DELETE FROM clinlims.dictionary WHERE dict_entry = ?", ANSWER);
        jdbcTemplate.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated)"
                + " VALUES (98701, ?, 'Y', now())", ANSWER);
        answerId = "98701";
    }

    @After
    public void tearDown() {
        jdbcTemplate.update("DELETE FROM clinlims.test_result WHERE value = ?", answerId);
        jdbcTemplate.update("DELETE FROM clinlims.dictionary WHERE id = 98701");
    }

    @Test
    public void aSwitchedOffAnswerKeepsOneLinkOverLaterLoads() throws Exception {
        load("Blood Test,D," + ANSWER + ",Y\n");
        load("Blood Test,D," + ANSWER + ",N\n");
        load("Blood Test,D," + ANSWER + ",N\n");
        load("Blood Test,D," + ANSWER + ",N\n");

        assertEquals(List.of(false), answerLinksOf(1));
    }

    @Test
    public void aLaterLoadOfASwitchedOffAnswerUpdatesTheLinkAndCreatesNone() throws Exception {
        load("Blood Test,D," + ANSWER + ",N\n");
        load("Blood Test,D," + ANSWER + ",N\n");

        assertEquals("SUMMARY file=inactive-answer-test-results.csv domain=test-results created=0 updated=1 skipped=0",
                handler.getLastSummary().toLine());
    }

    @Test
    public void switchingAnAnswerBackOnReusesItsLink() throws Exception {
        load("Blood Test,D," + ANSWER + ",Y\n");
        load("Blood Test,D," + ANSWER + ",N\n");
        load("Blood Test,D," + ANSWER + ",Y\n");

        assertEquals(List.of(true), answerLinksOf(1));
    }

    @Test
    public void aBlankIsActiveOffersASwitchedOffAnswerAgain() throws Exception {
        load("Blood Test,D," + ANSWER + ",N\n");
        load("Blood Test,D," + ANSWER + ",\n");

        assertEquals(List.of(true), answerLinksOf(1));
    }

    @Test
    public void anActiveLinkIsUpdatedBeforeAnInactiveCopy() throws Exception {
        insertLink(91001, 1, false);
        insertLink(91002, 1, true);

        load("Blood Test,D," + ANSWER + ",N\n");

        assertEquals(List.of(false, false), answerLinksOf(1));
        assertEquals(Integer.valueOf(2), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.test_result WHERE value = ? AND test_id = 1", Integer.class, answerId));
    }

    @Test
    public void anotherTestKeepsItsOwnLinkForTheSameAnswer() throws Exception {
        load("Blood Test,D," + ANSWER + ",N\n" + "Urine Test,D," + ANSWER + ",Y\n");
        load("Blood Test,D," + ANSWER + ",N\n" + "Urine Test,D," + ANSWER + ",Y\n");

        assertEquals(List.of(false), answerLinksOf(1));
        assertEquals(List.of(true), answerLinksOf(2));
    }

    private void load(String rows) throws Exception {
        handler.processConfiguration(new ByteArrayInputStream((HEADER + rows).getBytes(StandardCharsets.UTF_8)),
                "inactive-answer-test-results.csv");
    }

    private List<Boolean> answerLinksOf(int testId) {
        return jdbcTemplate.queryForList(
                "SELECT is_active FROM clinlims.test_result WHERE test_id = ? AND value = ? ORDER BY id", Boolean.class,
                testId, answerId);
    }

    private void insertLink(int id, int testId, boolean active) {
        jdbcTemplate.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, is_active,"
                + " lastupdated) VALUES (?, ?, 'D', ?, ?, now())", id, testId, answerId, active);
    }
}
