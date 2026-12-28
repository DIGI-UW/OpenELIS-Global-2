package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.resultvalidation.controller.rest.AccessionValidationRestController;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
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
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1506 FR-E10: a result waiting for validation that an alert rule will
 * message people outside the laboratory about is a priority result. Entering it
 * alerts every active validator of its lab unit in-app, and the validation
 * queue lists it first, marked, for as long as it matches. Fixture:
 * {@code testdata/validation-review-panel.xml}, accession VAL-RP-001 with
 * analyses 100 (10.5) and 102 (8.0) of test 1 in lab unit 1, both awaiting
 * validation; role 9400 is Validation.
 */
@Transactional
public class PriorityAwaitingValidationTest extends BaseWebContextSensitiveTest {

    private static final String ACCESSION = "VAL-RP-001";
    private static final String RULE = "FRE10 priority rule";
    private static final String LIST = "FRE10 list";
    private static final String VALIDATION = "9400";
    private static final int RESULTS_ROLE = 9401;
    private static final String UNIT_VALIDATOR = "9411";
    private static final String OTHER_UNIT_VALIDATOR = "9412";
    private static final String ALL_UNITS_VALIDATOR = "9413";
    private static final String INACTIVE_VALIDATOR = "9414";
    private static final String UNIT_RESULTS_USER = "9415";
    private static final String PRIORITY_PREFIX = "Priority result waiting for validation:";
    private static final int PATIENT = 9416;
    private static final int CLINICIAN = 9417;
    private static final int FACILITY = 9418;
    private static final int FACILITY_TYPE = 9419;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private TestAlertEvaluationService alertEvaluationService;

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private DistributionListService distributionListService;

    @Autowired
    private DistributionListMemberService distributionListMemberService;

    @Autowired
    @Qualifier("notificationDAO")
    private NotificationDAO notificationDAO;

    private MockHttpSession session;

    private String startupFacilityType;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        startupFacilityType = TableIdService.getInstance().REFERRING_ORG_TYPE_ID;
        executeDataSetWithStateManagement("testdata/validation-review-panel.xml");
        statusService.refreshCache();
        authenticateAs("testUser");
        ensureSystemRole(Constants.ROLE_RESULTS, RESULTS_ROLE);
        String results = roleService.getRoleByName(Constants.ROLE_RESULTS).getId();
        user(UNIT_VALIDATOR, "Y", Map.of("1", Set.of(VALIDATION)));
        user(OTHER_UNIT_VALIDATOR, "Y", Map.of("2", Set.of(VALIDATION)));
        user(ALL_UNITS_VALIDATOR, "Y", Map.of("AllLabUnits", Set.of(VALIDATION)));
        user(INACTIVE_VALIDATOR, "N", Map.of("1", Set.of(VALIDATION)));
        user(UNIT_RESULTS_USER, "Y", Map.of("1", Set.of(results)));
        userService.saveUserLabUnitRoles(systemUserService.get("1"), Map.of("AllLabUnits", Set.of(VALIDATION)), "1");
        entityManager.flush();
        entityManager.clear();
        clearInvocations(notificationDAO);
        session = validatorSession();
    }

    @After
    public void restoreTheFacilityType() {
        TableIdService.getInstance().REFERRING_ORG_TYPE_ID = startupFacilityType;
    }

    @Test
    public void anEnteredResultARuleSendsOutsideAbout_alertsEveryActiveValidatorOfItsLabUnit() {
        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));

        enter("102");

        Map<String, List<String>> alerts = priorityAlerts();
        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), alerts.keySet());
        String message = alerts.get(UNIT_VALIDATOR).get(0);
        assertEquals(message, 1, alerts.get(UNIT_VALIDATOR).size());
        assertEquals(message, true, message.contains(ACCESSION));
    }

    @Test
    public void aRuleWithOnlyAnInAppRecipient_raisesNoPriorityAlert() {
        rule("8", r -> {
            r.setNotifyEmail(false);
            r.setNotifyRoleId(VALIDATION);
        });

        enter("102");

        assertEquals(Map.of(), priorityAlerts());
    }

    @Test
    public void aTickedChannelWithNobodyOnIt_raisesNoPriorityAlert() {
        rule("8", r -> r.setNotifyCustomPhone("+256700000001"));

        enter("102");

        assertEquals("email is ticked but only a phone is typed", Map.of(), priorityAlerts());
    }

    @Test
    public void aTypedAddressOnAChannelTheRuleDoesNotTick_raisesNoPriorityAlert() {
        rule("8", r -> {
            r.setNotifyEmail(false);
            r.setNotifyCustomEmail("officer@example.org");
        });

        enter("102");

        assertEquals(Map.of(), priorityAlerts());
    }

    @Test
    public void aRuleWhoseOnlyListIsInactive_raisesNoPriorityAlert_andAnActiveListDoes() {
        DistributionList retired = list(LIST + " retired", false);
        member(retired, "retired@example.org");
        TestAlertRule rule = rule("8", r -> r.setDistributionListIds(new HashSet<>(Set.of(retired.getId()))));

        enter("102");
        assertEquals(Map.of(), priorityAlerts());

        DistributionList officials = list(LIST + " officials", true);
        member(officials, "one@example.org");
        rule.setDistributionListIds(new HashSet<>(Set.of(retired.getId(), officials.getId())));
        rule.setSysUserId("1");
        alertRuleService.update(rule);
        enter("102");
        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), priorityAlerts().keySet());
    }

    @Test
    public void aRuleThatTextsThePatient_raisesThePriorityAlertOnlyOnceThePatientHasAPhone() {
        rule("8", r -> {
            r.setNotifyEmail(false);
            r.setNotifySms(true);
            r.setNotifyPatient(true);
            r.setPatientInstruction("Call 1800 200 for advice.");
        });
        patient(null, "patient@example.org");

        enter("102");
        assertEquals("the rule texts and the patient has only an email", Map.of(), priorityAlerts());

        jdbcTemplate.update("UPDATE clinlims.person SET cell_phone = '+256700000002' WHERE id = ?", PATIENT);
        entityManager.clear();
        enter("102");
        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), priorityAlerts().keySet());
    }

    /**
     * OGC-1506 FR-E2: a rule with no instruction to the patient sends the patient
     * nothing, so the patient does not make the result a priority result.
     */
    @Test
    public void aRuleWithNoInstructionToThePatient_raisesNoPriorityAlertForThePatient() throws Exception {
        rule("8", r -> {
            r.setNotifyEmail(false);
            r.setNotifySms(true);
            r.setNotifyPatient(true);
        });
        patient("+256700000002", null);

        enter("102");
        assertEquals(Map.of(), priorityAlerts());
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='102')].priorityAlert").value(false));
    }

    @Test
    public void aRuleThatOnlyEmailsAPatientWithNoEmail_leavesTheQueueUnmarked() throws Exception {
        rule("8", r -> {
            r.setNotifyPatient(true);
            r.setPatientInstruction("Call 1800 200 for advice.");
        });
        patient("+256700000002", null);
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].analysisId").value("100"))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='102')].priorityAlert").value(false));
    }

    /**
     * OGC-1506 FR-E10: the ordering clinician is a recipient outside the
     * laboratory, counted once the provider has an address on a channel the rule
     * ticks.
     */
    @Test
    public void aRuleThatEmailsTheOrderingClinician_raisesThePriorityAlertOnlyOnceTheClinicianHasAnEmail() {
        rule("8", r -> r.setNotifyOrderingPhysician(true));
        clinician(null, "+256700000003");

        enter("102");
        assertEquals("the rule emails and the clinician has only a phone", Map.of(), priorityAlerts());

        jdbcTemplate.update("UPDATE clinlims.person SET email = 'dr.clinician@example.org' WHERE id = ?", CLINICIAN);
        entityManager.clear();
        enter("102");
        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), priorityAlerts().keySet());
    }

    @Test
    public void aRuleThatTextsTheOrderingClinician_countsTheWorkPhoneTheProviderPageWrites() {
        rule("8", r -> {
            r.setNotifyEmail(false);
            r.setNotifySms(true);
            r.setNotifyOrderingPhysician(true);
        });
        clinician(null, "+256700000003");

        enter("102");

        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), priorityAlerts().keySet());
    }

    @Test
    public void aClinicianTurnedOffInProviderManagement_raisesNoPriorityAlert() {
        rule("8", r -> r.setNotifyOrderingPhysician(true));
        clinician("dr.clinician@example.org", null);
        jdbcTemplate.update("UPDATE clinlims.provider SET active = false WHERE id = ?", CLINICIAN);
        entityManager.clear();

        enter("102");

        assertEquals(Map.of(), priorityAlerts());
    }

    @Test
    public void theQueueMarksAResultARuleSendsOnlyToTheOrderingClinician() throws Exception {
        rule("8", r -> r.setNotifyOrderingPhysician(true));
        clinician("dr.clinician@example.org", null);
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].analysisId").value("102"))
                .andExpect(jsonPath("$.resultList[0].priorityAlert").value(true));
    }

    /**
     * OGC-1506 FR-B1, FR-E10: the order's facility is a recipient outside the
     * laboratory, counted once it has a report address on a channel the rule ticks
     * and while it is active; its general email does not count.
     */
    @Test
    public void aRuleThatEmailsTheFacility_raisesThePriorityAlertOnlyOnceTheFacilityHasAReportAddress() {
        rule("8", r -> r.setNotifyReferringFacility(true));
        facility(null);

        enter("102");
        assertEquals("the facility has only a general email", Map.of(), priorityAlerts());

        jdbcTemplate.update("UPDATE clinlims.organization SET report_email = 'results@kibuli.example.org',"
                + " is_active = 'N' WHERE id = ?", FACILITY);
        entityManager.clear();
        enter("102");
        assertEquals("the facility is inactive", Map.of(), priorityAlerts());

        jdbcTemplate.update("UPDATE clinlims.organization SET is_active = 'Y' WHERE id = ?", FACILITY);
        entityManager.clear();
        enter("102");
        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), priorityAlerts().keySet());
    }

    @Test
    public void theQueueMarksAResultARuleSendsOnlyToTheFacility() throws Exception {
        rule("8", r -> r.setNotifyReferringFacility(true));
        facility("results@kibuli.example.org");
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].analysisId").value("102"))
                .andExpect(jsonPath("$.resultList[0].priorityAlert").value(true));
    }

    /**
     * A later save on a priority result, another part of its test or a correction
     * that still matches, finds it already waiting as one: its validators were told
     * the first time and are not told again.
     */
    @Test
    public void aSaveThatKeepsTheResultAPriorityResult_doesNotAlertTheValidatorsAgain() {
        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));
        enter("102");
        assertEquals(1, priorityAlerts().get(UNIT_VALIDATOR).size());

        Set<String> raised = alertEvaluationService.raisedBeforeSave(List.of("100", "102"));
        alertEvaluationService.evaluateAndDispatch(resultService.getResultById("102"), "1", raised);

        assertEquals("told once", 1, priorityAlerts().get(UNIT_VALIDATOR).size());
    }

    @Test
    public void aSaveThatMakesTheResultAPriorityResult_alertsTheValidators() {
        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));
        jdbcTemplate.update("UPDATE clinlims.result SET value = '9.0' WHERE id = 102");
        entityManager.clear();

        Set<String> raised = alertEvaluationService.raisedBeforeSave(List.of("102"));
        assertEquals(Set.of(), raised);
        jdbcTemplate.update("UPDATE clinlims.result SET value = '8.0' WHERE id = 102");
        entityManager.clear();
        alertEvaluationService.evaluateAndDispatch(resultService.getResultById("102"), "1", raised);

        assertEquals(Set.of("1", UNIT_VALIDATOR, ALL_UNITS_VALIDATOR), priorityAlerts().keySet());
    }

    /**
     * A matching part saved while the test was not yet waiting for validation told
     * no one, so the save that brings the test to the queue still does.
     */
    @Test
    public void aMatchingResultNotYetWaitingForValidation_isNotCountedAsAlreadyTold() {
        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id = 102");
        entityManager.clear();

        assertEquals(Set.of(), alertEvaluationService.raisedBeforeSave(List.of("102")));
    }

    @Test
    public void aValidatorsModify_goesAheadWhenTheReadOfPriorityResultsFails() throws Exception {
        Object controller = AopTestUtils
                .getTargetObject(webApplicationContext.getBean(AccessionValidationRestController.class));
        Object real = ReflectionTestUtils.getField(controller, "testAlertEvaluationService");
        TestAlertEvaluationService failing = mock(TestAlertEvaluationService.class);
        when(failing.raisedBeforeSave(any())).thenThrow(new UnexpectedRollbackException("marked rollback-only"));
        ReflectionTestUtils.setField(controller, "testAlertEvaluationService", failing);
        long token = analysisService.get("100").getLastupdated().getTime();
        try {
            mockMvc.perform(post("/rest/AccessionValidation/analysis/100/modify").session(session)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"analysisId\":\"100\",\"accessionNumber\":\"" + ACCESSION + "\",\"resultId\":\"100\","
                            + "\"testId\":\"1\",\"resultType\":\"N\",\"result\":\"12\",\"note\":\"\","
                            + "\"noteVisibility\":\"I\",\"noteContext\":\"VALIDATION\",\"isAccepted\":false,"
                            + "\"isRejected\":false,\"criticalAcknowledged\":true,\"analysisLastupdated\":\"" + token
                            + "\"}"))
                    .andExpect(status().isOk());
        } finally {
            ReflectionTestUtils.setField(controller, "testAlertEvaluationService", real);
        }
        entityManager.flush();
        assertEquals("12",
                jdbcTemplate.queryForObject("SELECT value FROM clinlims.result WHERE id = 100", String.class));
    }

    @Test
    public void aResultReleasedAtEntry_raisesNoPriorityAlert() {
        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id = 102");
        entityManager.clear();

        enter("102");

        assertEquals(Map.of(), priorityAlerts());
    }

    @Test
    public void aResultTheRuleDoesNotMatch_orARuleTurnedOff_raisesNoPriorityAlert() {
        TestAlertRule rule = rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));

        enter("100");
        assertEquals(Map.of(), priorityAlerts());

        rule.setEnabled(false);
        rule.setSysUserId("1");
        alertRuleService.update(rule);
        enter("102");
        assertEquals(Map.of(), priorityAlerts());
    }

    @Test
    public void theQueueListsThePriorityResultFirst_marked() throws Exception {
        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].analysisId").value("100"))
                .andExpect(jsonPath("$.resultList[0].priorityAlert").value(false))
                .andExpect(jsonPath("$.resultList[1].priorityAlert").value(false));

        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.resultList.length()").value(2))
                .andExpect(jsonPath("$.resultList[0].analysisId").value("102"))
                .andExpect(jsonPath("$.resultList[0].priorityAlert").value(true))
                .andExpect(jsonPath("$.resultList[1].analysisId").value("100"))
                .andExpect(jsonPath("$.resultList[1].priorityAlert").value(false));
    }

    @Test
    public void aCorrectionThatStopsTheResultMatching_takesItsMarkAndPlaceAway() throws Exception {
        rule("8", r -> r.setNotifyCustomEmail("officer@example.org"));
        jdbcTemplate.update("UPDATE clinlims.result SET value = '9.0' WHERE id = 102");
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].analysisId").value("100"))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='102')].priorityAlert").value(false));
    }

    @Test
    public void aRuleWithOnlyAnInAppRecipient_leavesTheQueueUnmarked() throws Exception {
        rule("8", r -> {
            r.setNotifyEmail(false);
            r.setNotifyRoleId(VALIDATION);
        });
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].analysisId").value("100"))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='102')].priorityAlert").value(false));
    }

    private interface RuleShape {
        void apply(TestAlertRule rule);
    }

    private TestAlertRule rule(String value, RuleShape shape) {
        TestAlertRule rule = new TestAlertRule();
        rule.setTestId("1");
        rule.setName(RULE);
        rule.setTriggerType("SPECIFIC_VALUE");
        rule.setTriggerValue(value);
        rule.setEnabled(true);
        rule.setNotifyEmail(true);
        shape.apply(rule);
        rule.setSysUserId("1");
        alertRuleService.insert(rule);
        return rule;
    }

    private void enter(String resultId) {
        alertEvaluationService.evaluateAndDispatch(resultService.getResultById(resultId), "1", new HashSet<>());
    }

    private void user(String id, String active, Map<String, Set<String>> labUnitRoles) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active,"
                        + " is_employee, lastupdated) VALUES (?, ?, 'Priority', 'Validator', ?, 'Y', NOW())",
                Integer.valueOf(id), "fre" + id, active);
        userService.saveUserLabUnitRoles(systemUserService.get(id), labUnitRoles, "1");
    }

    /** The order's patient, with the phone and email given (either may be null). */
    private void patient(String cellPhone, String email) {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, cell_phone, email, lastupdated)"
                + " VALUES (?, 'Priority', 'Patient', ?, ?, NOW())", PATIENT, cellPhone, email);
        jdbcTemplate.update("INSERT INTO clinlims.patient (id, person_id, lastupdated) VALUES (?, ?, NOW())", PATIENT,
                PATIENT);
        jdbcTemplate.update("INSERT INTO clinlims.sample_human (id, samp_id, patient_id, lastupdated)"
                + " VALUES (?, 100, ?, NOW())", PATIENT, PATIENT);
        entityManager.clear();
    }

    /**
     * The order's provider, with the email and work phone given (either may be
     * null).
     */
    private void clinician(String email, String workPhone) {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, email, work_phone, lastupdated)"
                + " VALUES (?, 'Priority', 'Clinician', ?, ?, NOW())", CLINICIAN, email, workPhone);
        jdbcTemplate.update("INSERT INTO clinlims.provider (id, person_id, lastupdated) VALUES (?, ?, NOW())",
                CLINICIAN, CLINICIAN);
        jdbcTemplate.update("INSERT INTO clinlims.sample_human (id, samp_id, provider_id, lastupdated)"
                + " VALUES (?, 100, ?, NOW())", CLINICIAN, CLINICIAN);
        entityManager.clear();
    }

    /**
     * The order's facility, with a general email and the report email given (may be
     * null).
     */
    private void facility(String reportEmail) {
        jdbcTemplate.update("INSERT INTO clinlims.organization_type (id, short_name, description, lastupdated)"
                + " VALUES (?, 'FRE10 clinic', 'FRE10 clinic', now())", FACILITY_TYPE);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, email, report_email, is_active,"
                + " mls_sentinel_lab_flag, lastupdated) VALUES (?, 'FRE10 Kibuli Clinic',"
                + " 'front.desk@kibuli.example.org', ?, 'Y', 'N', now())", FACILITY, reportEmail);
        jdbcTemplate.update(
                "INSERT INTO clinlims.organization_organization_type (org_id, org_type_id)" + " VALUES (?, ?)",
                FACILITY, FACILITY_TYPE);
        jdbcTemplate.update(
                "INSERT INTO clinlims.sample_requester (id, sample_id, requester_id, requester_type_id,"
                        + " lastupdated) VALUES (?, 100, ?, ?, now())",
                FACILITY, FACILITY, TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        TableIdService.getInstance().REFERRING_ORG_TYPE_ID = String.valueOf(FACILITY_TYPE);
        entityManager.clear();
    }

    private DistributionList list(String name, boolean active) {
        DistributionList list = new DistributionList();
        list.setName(name);
        list.setActive(active);
        list.setSysUserId("1");
        distributionListService.insert(list);
        return list;
    }

    private void member(DistributionList list, String email) {
        DistributionListMember member = new DistributionListMember();
        member.setListId(list.getId());
        member.setName("Officer " + email);
        member.setEmail(email);
        member.setActive(true);
        member.setSysUserId("1");
        distributionListMemberService.insert(member);
    }

    /** The priority in-app alerts saved, by the id of the user each went to. */
    private Map<String, List<String>> priorityAlerts() {
        return mockingDetails(notificationDAO).getInvocations().stream()
                .filter(call -> "save".equals(call.getMethod().getName()))
                .map(call -> (Notification) call.getArgument(0))
                .filter(notification -> notification.getMessage().startsWith(PRIORITY_PREFIX))
                .collect(Collectors.groupingBy(notification -> notification.getUser().getId(),
                        Collectors.mapping(Notification::getMessage, Collectors.toList())));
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
