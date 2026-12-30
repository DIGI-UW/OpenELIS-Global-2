package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.action.util.ResultValidationPaging;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1743: a value a validator saves into the critical range posts the same
 * CRITICAL_RESULT entry on the Alerts dashboard, and fires the same in-app rule
 * alerts, as the value saved on Results Entry. Before, Validation's Modify and
 * a value changed on release saved the critical value with no alert at all. A
 * value released as it was entered raises nothing again: Results Entry already
 * raised it. Fixture: {@code testdata/validation-review-panel.xml}, accession
 * VAL-RP-001, result 10.5 on analysis 100 awaiting validation; test 1 here
 * reads normal 5 to 20, critical below 2 or above 50.
 */
@Transactional
public class AccessionValidationCriticalAlertTest extends BaseWebContextSensitiveTest {

    private static final String ACCESSION = "VAL-RP-001";
    private static final String RULE = "VCA critical rule";

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Autowired
    @Qualifier("notificationDAO")
    private NotificationDAO notificationDAO;

    private MockHttpSession session;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/validation-review-panel.xml");
        jdbcTemplate.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age,"
                + " low_normal, high_normal, low_valid, high_valid, low_reporting_range, high_reporting_range,"
                + " low_critical, high_critical, always_validate, lastupdated) VALUES (9743, 1, 4, 0, 'Infinity',"
                + " 5, 20, '-Infinity', 'Infinity', '-Infinity', 'Infinity', 2, 50, false, NOW())"
                + " ON CONFLICT (id) DO NOTHING");
        TestAlertRule rule = new TestAlertRule();
        rule.setTestId("1");
        rule.setName(RULE);
        rule.setTriggerType("CRITICAL");
        rule.setEnabled(true);
        rule.setSysUserId("1");
        alertRuleService.insert(rule);
        authenticateAs("testUser");
        userService.saveUserLabUnitRoles(systemUserService.get("1"), Map.of("AllLabUnits", Set.of("9400")), "1");
        entityManager.flush();
        entityManager.clear();
        clearInvocations(notificationDAO);
        session = validatorSession();
    }

    @Test
    public void modifyIntoTheCriticalRange_postsTheCriticalResultAlert() throws Exception {
        modify("75");

        List<Map<String, Object>> alerts = criticalAlerts();
        assertEquals(1, alerts.size());
        String message = String.valueOf(alerts.get(0).get("message"));
        assertTrue(message, message.contains("75") && message.contains(ACCESSION));
        assertEquals("OPEN", alerts.get(0).get("status"));
    }

    @Test
    public void modifyIntoTheCriticalRange_firesTheTestsInAppCriticalRule() throws Exception {
        modify("75");

        assertEquals(1, inAppRuleAlerts());
    }

    @Test
    public void modifyToANormalValue_raisesNothing() throws Exception {
        modify("12");

        assertEquals(0, criticalAlerts().size());
        assertEquals(0, inAppRuleAlerts());
    }

    @Test
    public void releaseWithAValueChangedIntoTheCriticalRange_postsTheAlertAndFiresTheRule() throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/analysis/100/release").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(row("75"))).andExpect(status().isOk());

        assertEquals(1, criticalAlerts().size());
        assertEquals(1, inAppRuleAlerts());
    }

    @Test
    public void releaseOfTheCriticalValueAsEntered_raisesNothingAgain() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '75' WHERE id = 100");
        entityManager.clear();

        mockMvc.perform(post("/rest/AccessionValidation/analysis/100/release").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(row("75"))).andExpect(status().isOk());

        assertEquals("75",
                jdbcTemplate.queryForObject("SELECT value FROM clinlims.result WHERE id = 100", String.class));
        assertEquals(0, criticalAlerts().size());
        assertEquals(0, inAppRuleAlerts());
    }

    @Test
    public void batchSaveWithAValueChangedIntoTheCriticalRange_postsTheAlert() throws Exception {
        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).session(session))
                .andExpect(status().isOk());
        session.setAttribute(ResultValidationPaging.RESULT_VALIDATION_SESSION_CACHE,
                new ArrayList<>(List.of(new ArrayList<>(List.of(new Result())))));

        String accepted = row("75").replace("\"isAccepted\":false", "\"isAccepted\":true");
        mockMvc.perform(post("/rest/AccessionValidation").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"resultList\":[" + accepted + "],\"paging\":{\"currentPage\":\"1\"}}"))
                .andExpect(status().isOk());

        assertEquals("75",
                jdbcTemplate.queryForObject("SELECT value FROM clinlims.result WHERE id = 100", String.class));
        assertEquals(1, criticalAlerts().size());
    }

    /**
     * The release gate refuses inside the save, after the changed value was
     * collected: a failed QC result on the sample's other analysis (102) has no
     * acknowledgment. The refused value must raise nothing.
     */
    @Test
    public void aReleaseTheSaveRefuses_raisesNothing() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.result SET qc_evaluation = 'FAIL' WHERE id = 102");
        entityManager.clear();

        mockMvc.perform(post("/rest/AccessionValidation/analysis/100/release").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(row("75"))).andExpect(status().isConflict());

        assertEquals(0, criticalAlerts().size());
        assertEquals(0, inAppRuleAlerts());
    }

    @Test
    public void aLaterCriticalValueShowsOnTheAlertNobodyHasAcknowledgedYet() throws Exception {
        modify("75");

        releaseAs("90");

        List<Map<String, Object>> alerts = criticalAlerts();
        assertEquals("one alert for the analysis, bumped", 1, alerts.size());
        String message = String.valueOf(alerts.get(0).get("message"));
        assertTrue("the dashboard shows the value released: " + message, message.contains("result 90 "));
        String context = jdbcTemplate.queryForObject("SELECT context_data::text FROM clinlims.alert WHERE"
                + " alert_type = 'CRITICAL_RESULT' AND alert_entity_id = 100", String.class);
        assertTrue(context, context.contains("\"90\""));
    }

    @Test
    public void anAcknowledgedAlertKeepsTheValueThatWasAcknowledged() throws Exception {
        modify("75");
        jdbcTemplate.update("UPDATE clinlims.alert SET status = 'ACKNOWLEDGED', acknowledged_at = NOW()"
                + " WHERE alert_type = 'CRITICAL_RESULT' AND alert_entity_id = 100");
        entityManager.clear();

        releaseAs("90");

        String message = String.valueOf(criticalAlerts().get(0).get("message"));
        assertTrue("the provider was told 75: " + message, message.contains("result 75 "));
    }

    private void releaseAs(String value) throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/analysis/100/release").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(row(value))).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
    }

    private void modify(String value) throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/analysis/100/modify").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(row(value))).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
    }

    private List<Map<String, Object>> criticalAlerts() {
        return jdbcTemplate.queryForList("SELECT message, status FROM clinlims.alert WHERE alert_type ="
                + " 'CRITICAL_RESULT' AND alert_entity_type = 'ANALYSIS' AND alert_entity_id = 100");
    }

    /**
     * The in-app alerts of the rule sent to the validator (the test context's
     * notification store records them).
     */
    private long inAppRuleAlerts() {
        return mockingDetails(notificationDAO).getInvocations().stream()
                .filter(call -> "save".equals(call.getMethod().getName()))
                .map(call -> (Notification) call.getArgument(0))
                .filter(notification -> notification.getMessage().contains(RULE)
                        && "1".equals(notification.getUser().getId()))
                .count();
    }

    private String row(String value) {
        long token = analysisService.get("100").getLastupdated().getTime();
        return "{\"analysisId\":\"100\",\"accessionNumber\":\"" + ACCESSION + "\",\"resultId\":\"100\","
                + "\"testId\":\"1\",\"resultType\":\"N\",\"result\":\"" + value + "\",\"note\":\"\","
                + "\"noteVisibility\":\"I\",\"noteContext\":\"VALIDATION\",\"isAccepted\":false,"
                + "\"isRejected\":false,\"criticalAcknowledged\":true,\"analysisLastupdated\":\"" + token + "\"}";
    }

    private MockHttpSession validatorSession() {
        UserDetails userDetails = User.withUsername("testUser").password("N/A")
                .authorities("ROLE_ADMIN", "ROLE_VALIDATION").build();
        SecurityContext securityContext = new SecurityContextImpl();
        securityContext.setAuthentication(
                new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));
        UserSessionData userSessionData = new UserSessionData();
        userSessionData.setSytemUserId(1);
        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, userSessionData);
        return httpSession;
    }
}
