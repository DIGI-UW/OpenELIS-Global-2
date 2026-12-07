package org.openelisglobal.testalertrule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A multi-select answer is saved as one result per selection. An alert about it
 * is raised once, naming the answer's selections, and a user who is in the
 * notified role and saved the result sees it once.
 *
 * <p>
 * The test context's {@link NotificationDAO} is a recording mock, so the in-app
 * alerts are read from what the service handed it.
 */
public class MultiSelectAlertOnceTest extends BaseWebContextSensitiveTest {

    private static final String RULE = "MultiSelectAlertOnce";
    private static final String USER = "1";
    private static final String PEER = "9401";
    private static final String ROLE = "9400";

    @Autowired
    private TestAlertEvaluationService alertEvaluationService;

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Autowired
    private ResultService resultService;

    @Autowired
    @Qualifier("notificationDAO")
    private NotificationDAO notificationDAO;

    @Before
    public void loadFixture() throws Exception {
        executeDataSetWithStateManagement("testdata/component-selections.xml");
        cleanup();
        clearInvocations(notificationDAO);
    }

    @After
    public void cleanup() {
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_attempt WHERE notification_log_id IN"
                + " (SELECT id FROM clinlims.notification_log WHERE rule_name = ?)", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_channel WHERE notification_log_id IN"
                + " (SELECT id FROM clinlims.notification_log WHERE rule_name = ?)", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.notification_log WHERE rule_name = ?", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule WHERE name = ?", RULE);
        jdbcTemplate.update("DELETE FROM clinlims.system_user_role WHERE role_id = ?", Integer.valueOf(ROLE));
        jdbcTemplate.update("DELETE FROM clinlims.system_user WHERE id = ?", Integer.valueOf(PEER));
    }

    @Test
    public void aMultiSelectAnswerSavedInOneGoRaisesItsAlertOnce() {
        rule("vms-colour");

        save("100", "101", "102");

        List<String> alerts = inApp(USER);
        assertEquals(alerts.toString(), 1, alerts.size());
        assertTrue(alerts.get(0), alerts.get(0).endsWith("result VMS Red,VMS Blue"));
    }

    @Test
    public void aRuleForAnyComponentIsRaisedForEachComponentOfTheAnswer() {
        rule(null);

        save("100", "101", "102");

        List<String> alerts = inApp(USER);
        assertEquals(alerts.toString(), 2, alerts.size());
        assertTrue(alerts.toString(), alerts.get(0).endsWith("result VMS Red,VMS Blue"));
        assertTrue(alerts.toString(), alerts.get(1).endsWith("result VMS Large"));
    }

    @Test
    public void eachSaveRaisesTheAlertAgain() {
        rule("vms-colour");

        save("100", "102");
        save("100", "102");

        assertEquals(2, inApp(USER).size());
    }

    @Test
    public void aUserInTheNotifiedRoleWhoSavedTheResultSeesTheAlertOnce() {
        jdbcTemplate.update(
                "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active,"
                        + " is_employee, lastupdated) VALUES (?, 'alertPeer', 'Peer', 'Alert', 'Y', 'Y', NOW())",
                Integer.valueOf(PEER));
        jdbcTemplate.update("INSERT INTO clinlims.system_user_role (system_user_id, role_id) VALUES (?, ?), (?, ?)",
                Integer.valueOf(USER), Integer.valueOf(ROLE), Integer.valueOf(PEER), Integer.valueOf(ROLE));
        TestAlertRule rule = rule("vms-size");
        rule.setNotifyRoleId(ROLE);
        alertRuleService.update(rule);

        save("101");

        assertEquals(1, inApp(USER).size());
        assertEquals(1, inApp(PEER).size());
    }

    @Test
    public void aFinalizedMultiSelectAnswerIsSentOutsideTheLabOnce() {
        TestAlertRule rule = rule("vms-colour");
        rule.setNotifyEmail(true);
        rule.setNotifyCustomEmail("officer@example.org");
        alertRuleService.update(rule);

        alertEvaluationService.dispatchFinalized(new ResultsValidatedEvent(Set.of(100L), Set.of(100L)));

        List<String> sent = jdbcTemplate.queryForList(
                "SELECT rendered_message FROM clinlims.notification_log WHERE product = 'ALERT' AND rule_name = ?",
                String.class, RULE);
        assertEquals(sent.toString(), 1, sent.size());
        assertTrue(sent.get(0), sent.get(0).contains("VMS Red,VMS Blue"));
    }

    private TestAlertRule rule(String componentId) {
        TestAlertRule rule = new TestAlertRule();
        rule.setTestId("1");
        rule.setComponentId(componentId);
        rule.setName(RULE);
        rule.setTriggerType("ALL");
        rule.setEnabled(true);
        rule.setSysUserId(USER);
        alertRuleService.insert(rule);
        return rule;
    }

    private void save(String... resultIds) {
        Set<String> raised = new HashSet<>();
        for (String resultId : resultIds) {
            alertEvaluationService.evaluateAndDispatch(resultService.get(resultId), USER, raised);
        }
    }

    /**
     * The in-app alerts the user was sent (the test context's notification store
     * records them).
     */
    private List<String> inApp(String userId) {
        return mockingDetails(notificationDAO).getInvocations().stream()
                .filter(call -> "save".equals(call.getMethod().getName()))
                .map(call -> (Notification) call.getArgument(0))
                .filter(notification -> notification.getMessage().contains(RULE)
                        && userId.equals(notification.getUser().getId()))
                .map(Notification::getMessage).toList();
    }
}
