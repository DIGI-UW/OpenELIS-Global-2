package org.openelisglobal.notifications.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Who hears about a STAT order and a STAT result, judged from each user's own
 * lab-unit roles and active flag. Fixture
 * {@code testdata/validation-review-panel.xml}: accession VAL-RP-001 (made STAT
 * here) with analyses 100 and 102 of test "Lead (Pb)" in lab unit 1, holding
 * results 100 and 102; role 9400 is Validation. A second lab unit, 9852, is
 * added here.
 */
@Transactional
public class StatPriorityNotificationServiceTest extends BaseWebContextSensitiveTest {

    private static final String ACCESSION = "VAL-RP-001";
    private static final String SECOND_UNIT = "9852";
    private static final String VALIDATION = "9400";
    private static final int RESULTS_ROLE = 9401;
    private static final String UNIT_RESULTS_USER = "9421";
    private static final String SECOND_UNIT_RESULTS_USER = "9422";
    private static final String ALL_UNITS_RESULTS_USER = "9423";
    private static final String INACTIVE_RESULTS_USER = "9424";
    private static final String UNIT_VALIDATOR = "9425";
    private static final String SECOND_UNIT_VALIDATOR = "9426";
    private static final String TWO_UNITS_RESULTS_USER = "9427";
    private static final Set<String> FIXTURE_USERS = Set.of(UNIT_RESULTS_USER, SECOND_UNIT_RESULTS_USER,
            ALL_UNITS_RESULTS_USER, INACTIVE_RESULTS_USER, UNIT_VALIDATOR, SECOND_UNIT_VALIDATOR,
            TWO_UNITS_RESULTS_USER);
    private static final String ORDER_NOTICE = "STAT priority Order with Lab Number " + ACCESSION
            + " has been Created for Tests : ";
    private static final String RESULT_NOTICE = "STAT priority Test Results have been created for Tests : ";
    private static final String LEAD = "Lead (Pb)";

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private StatPriorityNotificationService statPriorityNotificationService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private RoleService roleService;

    @Autowired
    @Qualifier("notificationDAO")
    private NotificationDAO notificationDAO;

    private RequestAttributes previousRequest;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        previousRequest = RequestContextHolder.getRequestAttributes();
        executeDataSetWithStateManagement("testdata/validation-review-panel.xml");
        authenticateAs("testUser");
        jdbcTemplate.update("INSERT INTO clinlims.localization (id, description) SELECT 9852, 'Hematology'"
                + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.localization WHERE id = 9852)");
        jdbcTemplate.update("INSERT INTO clinlims.test_section (id, name, description, is_external, is_active,"
                + " sort_order, name_localization_id) SELECT 9852, 'Hematology', 'Hematology', 'N', 'Y', 9852,"
                + " 9852 WHERE NOT EXISTS (SELECT 1 FROM clinlims.test_section WHERE id = 9852)");
        jdbcTemplate.update("UPDATE clinlims.sample SET order_priority = 'STAT' WHERE id = 100");
        ensureSystemRole(Constants.ROLE_RESULTS, RESULTS_ROLE);
        String results = roleService.getRoleByName(Constants.ROLE_RESULTS).getId();
        user(UNIT_RESULTS_USER, "Y", Map.of("1", Set.of(results)));
        user(SECOND_UNIT_RESULTS_USER, "Y", Map.of(SECOND_UNIT, Set.of(results)));
        user(ALL_UNITS_RESULTS_USER, "Y", Map.of("AllLabUnits", Set.of(results)));
        user(INACTIVE_RESULTS_USER, "N", Map.of("1", Set.of(results)));
        user(UNIT_VALIDATOR, "Y", Map.of("1", Set.of(VALIDATION)));
        user(SECOND_UNIT_VALIDATOR, "Y", Map.of(SECOND_UNIT, Set.of(VALIDATION)));
        user(TWO_UNITS_RESULTS_USER, "Y", Map.of("1", Set.of(results), SECOND_UNIT, Set.of(results)));
        entityManager.flush();
        entityManager.clear();
        clearInvocations(notificationDAO);
    }

    @After
    public void restoreRequest() {
        RequestContextHolder.setRequestAttributes(previousRequest);
    }

    @Test
    public void aStatOrder_tellsEachActiveResultsUserAboutTheTestsOfTheirOwnUnits() {
        jdbcTemplate.update("UPDATE clinlims.analysis SET test_sect_id = 9852 WHERE id = 102");
        entityManager.clear();

        statPriorityNotificationService.notifyStatOrder(ACCESSION);

        Map<String, List<String>> notices = notices("STAT priority Order");
        assertEquals(
                Set.of(UNIT_RESULTS_USER, SECOND_UNIT_RESULTS_USER, ALL_UNITS_RESULTS_USER, TWO_UNITS_RESULTS_USER),
                notices.keySet());
        assertEquals(List.of(ORDER_NOTICE + LEAD), notices.get(UNIT_RESULTS_USER));
        assertEquals(List.of(ORDER_NOTICE + LEAD), notices.get(SECOND_UNIT_RESULTS_USER));
        assertEquals(List.of(ORDER_NOTICE + LEAD + ", " + LEAD), notices.get(ALL_UNITS_RESULTS_USER));
        assertEquals(List.of(ORDER_NOTICE + LEAD + ", " + LEAD), notices.get(TWO_UNITS_RESULTS_USER));
    }

    @Test
    public void aRoutineOrder_tellsNoOne() {
        jdbcTemplate.update("UPDATE clinlims.sample SET order_priority = 'ROUTINE' WHERE id = 100");
        entityManager.clear();

        statPriorityNotificationService.notifyStatOrder(ACCESSION);

        assertEquals(Map.of(), notices("STAT priority"));
    }

    @Test
    public void aStatResult_tellsTheActiveValidatorsOfItsUnitOnly() {
        statPriorityNotificationService.notifyStatResults(Arrays.asList(resultService.getResultById("100")));

        Map<String, List<String>> notices = notices("STAT priority Test Results");
        assertEquals(Set.of(UNIT_VALIDATOR), notices.keySet());
        assertEquals(List.of(RESULT_NOTICE + ACCESSION + " - " + LEAD), notices.get(UNIT_VALIDATOR));
    }

    @Test
    public void aRoutineResult_tellsNoOne() {
        jdbcTemplate.update("UPDATE clinlims.sample SET order_priority = 'ROUTINE' WHERE id = 100");
        entityManager.clear();

        statPriorityNotificationService.notifyStatResults(Arrays.asList(resultService.getResultById("100")));

        assertEquals(Map.of(), notices("STAT priority"));
    }

    /**
     * A test with several parts can be saved one part at a time. Its validators
     * hear about its first result once; a later part, a new result on an analysis
     * that already had one, tells no one again.
     */
    @Test
    public void aLaterPartOfATest_doesNotTellTheValidatorsAgain() {
        secondPart("100", "9430");

        statPriorityNotificationService.notifyStatResults(Arrays.asList(resultService.getResultById("9430")));

        assertEquals(Map.of(), notices("STAT priority"));
    }

    @Test
    public void partsSavedTogether_nameTheirTestOnceInOneNotice() {
        secondPart("100", "9430");

        statPriorityNotificationService.notifyStatResults(
                Arrays.asList(resultService.getResultById("100"), resultService.getResultById("9430")));

        assertEquals(Map.of(UNIT_VALIDATOR, List.of(RESULT_NOTICE + ACCESSION + " - " + LEAD)),
                notices("STAT priority Test Results"));
    }

    /**
     * With a lab unit required at login, the saver's session names one unit. The
     * notices must still follow each recipient's own roles, never the unit the
     * person saving the order happened to log in with.
     */
    @Test
    public void theSaversLoginLabUnit_doesNotDecideWhoIsTold() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.REQUIRE_LAB_UNIT_AT_LOGIN, "true");
        signInWithLoginLabUnit(Integer.parseInt(SECOND_UNIT));

        statPriorityNotificationService.notifyStatOrder(ACCESSION);
        statPriorityNotificationService.notifyStatResults(Arrays.asList(resultService.getResultById("100")));

        assertEquals(Set.of(UNIT_RESULTS_USER, ALL_UNITS_RESULTS_USER, TWO_UNITS_RESULTS_USER),
                notices("STAT priority Order").keySet());
        assertEquals(Set.of(UNIT_VALIDATOR), notices("STAT priority Test Results").keySet());
    }

    private void secondPart(String analysisId, String resultId) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.result (id, analysis_id, result_type, value, is_reportable,"
                        + " lastupdated) VALUES (?, ?, 'N', '3.0', 'Y', NOW())",
                Integer.valueOf(resultId), Integer.valueOf(analysisId));
        entityManager.clear();
    }

    private void user(String id, String active, Map<String, Set<String>> labUnitRoles) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active,"
                        + " is_employee, lastupdated) VALUES (?, ?, 'Stat', 'Recipient', ?, 'Y', NOW())",
                Integer.valueOf(id), "stat" + id, active);
        userService.saveUserLabUnitRoles(systemUserService.get(id), labUnitRoles, "1");
    }

    private void signInWithLoginLabUnit(int labUnit) {
        UserDetails details = User.withUsername("stat-saver").password("N/A").authorities("ROLE_RESULTS").build();
        SecurityContext context = new SecurityContextImpl();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(details, "N/A", details.getAuthorities()));
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(Integer.parseInt(UNIT_RESULTS_USER));
        sessionData.setLoginLabUnit(labUnit);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true).setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                context);
        request.getSession().setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /**
     * The notices saved whose message starts with the prefix, by recipient, for the
     * users this test made (the database may hold other role holders).
     */
    private Map<String, List<String>> notices(String prefix) {
        return mockingDetails(notificationDAO).getInvocations().stream()
                .filter(call -> "save".equals(call.getMethod().getName()))
                .map(call -> (Notification) call.getArgument(0))
                .filter(notification -> notification.getMessage().startsWith(prefix))
                .filter(notification -> FIXTURE_USERS.contains(notification.getUser().getId()))
                .collect(Collectors.groupingBy(notification -> notification.getUser().getId(),
                        Collectors.mapping(Notification::getMessage, Collectors.toList())));
    }
}
