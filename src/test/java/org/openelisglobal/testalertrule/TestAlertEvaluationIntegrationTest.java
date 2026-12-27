package org.openelisglobal.testalertrule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.result.service.LogbookResultsPersistService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.resultvalidation.util.ResultValidationSaveService;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.springframework.beans.factory.annotation.Autowired;

public class TestAlertEvaluationIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String RULE = "AlertEvalIT Rule";
    private static final String USER = "1";
    private static final String DICTIONARY_ID = "990001";
    private static final String LIST_PREFIX = "AlertEvalIT list";

    @Autowired
    private TestAlertEvaluationService alertEvaluationService;

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Autowired
    private ResultValidationService resultValidationService;

    @Autowired
    private LogbookResultsPersistService logbookPersistService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private DistributionListService distributionListService;

    @Autowired
    private DistributionListMemberService distributionListMemberService;

    @Before
    public void loadFixture() throws Exception {
        executeDataSetWithStateManagement("testdata/result-validation-service.xml");
        cleanup();
        jdbcTemplate.update("INSERT INTO clinlims.status_of_sample (id, description, code, status_type, lastupdated,"
                + " name, display_key, is_active) VALUES (7, 'Biologist Rejection', 7, 'ANALYSIS', NOW(),"
                + " 'Biologist Rejection', 'status.analysis.biologist.rejected', 'Y')");
        statusService.refreshCache();

        TestAlertRule rule = new TestAlertRule();
        rule.setTestId("1");
        rule.setName(RULE);
        rule.setTriggerType("SPECIFIC_VALUE");
        rule.setTriggerValue("90");
        rule.setEnabled(true);
        rule.setNotifyEmail(true);
        rule.setNotifyCustomEmail("officer@example.org");
        rule.setSysUserId(USER);
        alertRuleService.insert(rule);
    }

    @After
    public void cleanup() {
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_attempt WHERE notification_log_id IN"
                + " (SELECT id FROM clinlims.notification_log WHERE rule_name = ?)", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_channel WHERE notification_log_id IN"
                + " (SELECT id FROM clinlims.notification_log WHERE rule_name = ?)", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.notification_log WHERE rule_name = ?", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule_distribution_list WHERE rule_id IN"
                + " (SELECT id FROM clinlims.test_alert_rule WHERE name = ?)", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.distribution_list_member WHERE list_id IN"
                + " (SELECT id FROM clinlims.distribution_list WHERE name LIKE ?)", LIST_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM clinlims.distribution_list WHERE name LIKE ?", LIST_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule WHERE name = ?", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.dictionary WHERE id = ?", Integer.valueOf(DICTIONARY_ID));
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 5 WHERE status_id = 7");
        jdbcTemplate.update("DELETE FROM clinlims.status_of_sample WHERE id = 7");
        statusService.refreshCache();
    }

    @Test
    public void resultEntry_queuesNothingOutsideTheLab() {
        Result result = resultService.getResultById("1");
        result.setValue("90.0");

        alertEvaluationService.evaluateAndDispatch(result, USER);

        assertEquals(0, externalAlerts().size());
    }

    @Test
    public void finalValidation_queuesTheMessageOnceWithTheValidatedValueInTranslatedText() {
        validate("90.0", AnalysisStatus.Finalized);

        List<Map<String, Object>> alerts = externalAlerts();
        assertEquals(1, alerts.size());
        assertEquals("Test alert: TB", alerts.get(0).get("rendered_subject"));
        assertTrue(String.valueOf(alerts.get(0).get("rendered_message")).contains("90.0"));
        assertEquals("officer@example.org", alerts.get(0).get("recipient_email"));
        assertEquals("12345", alerts.get(0).get("reference_accession"));
    }

    /**
     * OGC-1506 FR-B7: a rule's distribution lists receive its alert on each channel
     * it ticks, but only their active members of the lists that are active, and an
     * address the rule already reaches gets one copy: an email in any case, a phone
     * number however it is spaced or punctuated.
     */
    @Test
    public void finalValidation_alertsTheActiveMembersOfTheRulesActiveLists_oncePerAddress() {
        DistributionList officials = list(LIST_PREFIX + " officials", true);
        member(officials, "Officer One", "one@example.org", "+256 700 000001", true);
        member(officials, "Officer Gone", "gone@example.org", "+256700000002", false);
        member(officials, "Officer Typed", "OFFICER@example.org", null, true);
        member(officials, "Officer Same Phone", null, "+256 (700) 000-001", true);
        DistributionList retired = list(LIST_PREFIX + " retired", false);
        member(retired, "Retired List Member", "retired@example.org", "+256700000003", true);
        TestAlertRule rule = alertRuleService.getByTestId("1").stream().filter(r -> RULE.equals(r.getName()))
                .findFirst().orElseThrow();
        rule.setNotifySms(true);
        rule.setDistributionListIds(new LinkedHashSet<>(List.of(officials.getId(), retired.getId())));
        rule.setSysUserId(USER);
        alertRuleService.update(rule);

        validate("90.0", AnalysisStatus.Finalized);

        List<Map<String, Object>> sent = jdbcTemplate.queryForList("SELECT recipient_email, recipient_phone,"
                + " recipient_type, recipient_display_name FROM clinlims.notification_log"
                + " WHERE product = 'ALERT' AND rule_name = ?", RULE);
        Set<String> rows = sent.stream()
                .map(row -> row.get("recipient_type") + "|" + row.get("recipient_email") + "|"
                        + row.get("recipient_phone") + "|" + row.get("recipient_display_name"))
                .collect(Collectors.toSet());
        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org",
                "DISTRIBUTION_LIST|one@example.org|null|Officer One",
                "DISTRIBUTION_LIST|null|+256 700 000001|Officer One"), rows);
        assertEquals(3, sent.size());
    }

    private DistributionList list(String name, boolean active) {
        DistributionList list = new DistributionList();
        list.setName(name);
        list.setActive(active);
        list.setSysUserId(USER);
        distributionListService.insert(list);
        return list;
    }

    private void member(DistributionList list, String name, String email, String phone, boolean active) {
        DistributionListMember member = new DistributionListMember();
        member.setListId(list.getId());
        member.setName(name);
        member.setEmail(email);
        member.setPhone(phone);
        member.setActive(active);
        member.setSysUserId(USER);
        distributionListMemberService.insert(member);
    }

    @Test
    public void selectListResult_queuesTheMessageWithTheEntryLabelNotItsId() {
        jdbcTemplate.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated)"
                + " VALUES (?, 'Négatif', 'Y', NOW())", Integer.valueOf(DICTIONARY_ID));
        jdbcTemplate.update("UPDATE clinlims.test_alert_rule SET trigger_value = ? WHERE name = ?", DICTIONARY_ID,
                RULE);
        jdbcTemplate.update("UPDATE clinlims.result SET result_type = 'D' WHERE id = 1");

        validate(DICTIONARY_ID, AnalysisStatus.Finalized);

        List<Map<String, Object>> alerts = externalAlerts();
        assertEquals(1, alerts.size());
        String message = String.valueOf(alerts.get(0).get("rendered_message"));
        assertTrue(message, message.contains("Négatif"));
        assertFalse(message, message.contains(DICTIONARY_ID));
    }

    @Test
    public void resultCorrectedBeforeValidation_queuesNothing() {
        Result entered = resultService.getResultById("1");
        entered.setValue("90.0");
        alertEvaluationService.evaluateAndDispatch(entered, USER);

        validate("85.0", AnalysisStatus.Finalized);

        assertEquals(0, externalAlerts().size());
    }

    @Test
    public void rejectedResult_queuesNothing() {
        validate("90.0", AnalysisStatus.BiologistRejected);

        assertEquals(0, externalAlerts().size());
    }

    @Test
    public void returnedResult_queuesNothing() {
        validate("90.0", AnalysisStatus.NotStarted);

        assertEquals(0, externalAlerts().size());
    }

    @Test
    public void resultClearedAtEntry_queuesTheMessage() {
        Result result = resultService.getResultById("1");
        result.setValue("90.0");
        result.setSysUserId(USER);
        resultService.update(result);
        ResultsUpdateDataSet dataSet = new ResultsUpdateDataSet(USER);
        Analysis analysis = ResultUtil.resolveModifiedAnalysis(dataSet, "1");
        analysis.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
        analysis.setSysUserId(USER);

        logbookPersistService.persistDataSet(dataSet, new ArrayList<>(), USER);

        assertEquals(1, externalAlerts().size());
    }

    @Test
    public void finalizedResultSavedAgain_queuesNothing() {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '90.0' WHERE id = 1");
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = ? WHERE id = 1",
                Integer.valueOf(statusService.getStatusID(AnalysisStatus.Finalized)));
        ResultsUpdateDataSet dataSet = new ResultsUpdateDataSet(USER);
        ResultUtil.resolveModifiedAnalysis(dataSet, "1").setSysUserId(USER);

        logbookPersistService.persistDataSet(dataSet, new ArrayList<>(), USER);

        assertEquals(0, externalAlerts().size());
    }

    private void validate(String value, AnalysisStatus status) {
        Analysis analysis = analysisService.get("1");
        analysis.setStatusId(statusService.getStatusID(status));
        List<Analysis> analyses = new ArrayList<>(List.of(analysis));
        Result result = resultService.getResultById("1");
        result.setValue(value);
        ArrayList<Result> results = new ArrayList<>(List.of(result));
        AnalysisItem item = new AnalysisItem();
        item.setAccessionNumber("12345");

        resultValidationService.persistdata(new ArrayList<>(), analyses, results, new ArrayList<>(List.of(item)),
                new ArrayList<>(), new ArrayList<>(), new ResultValidationSaveService(), new ArrayList<>(), USER);
    }

    private List<Map<String, Object>> externalAlerts() {
        return jdbcTemplate.queryForList("SELECT rendered_subject, rendered_message, recipient_email,"
                + " reference_accession FROM clinlims.notification_log WHERE product = 'ALERT' AND rule_name = ?",
                RULE);
    }
}
