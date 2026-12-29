package org.openelisglobal.testalertrule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.notification.service.DefaultPayloadTemplates;
import org.openelisglobal.notification.service.TestNotificationService;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.result.service.LogbookResultsPersistService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.resultvalidation.util.ResultValidationSaveService;
import org.openelisglobal.testalertrule.service.PatientInstruction;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

public class TestAlertEvaluationIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String RULE = "AlertEvalIT Rule";
    private static final String USER = "1";
    private static final String DICTIONARY_ID = "990001";
    private static final String LIST_PREFIX = "AlertEvalIT list";
    private static final int CLINICIAN = 990021;
    private static final int PATIENT = 990022;
    private static final int FACILITY = 990031;
    private static final int WARD = 990032;
    private static final int FACILITY_TYPE = 990033;
    private static final int WARD_TYPE = 990034;
    private static final String FACILITY_NAME = "AlertEvalIT Kibuli Clinic";
    private static final String INSTRUCTION = "Please stay at home for 7 days and call 1800 200 for advice.";

    @Autowired
    private TestAlertEvaluationService alertEvaluationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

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

    /**
     * The context's stand-in for the notification service, which says on which
     * channels a release sends the patient the result.
     */
    @Autowired
    private TestNotificationService testNotificationService;

    private String startupFacilityType;
    private String startupWardType;

    @Before
    public void loadFixture() throws Exception {
        startupFacilityType = TableIdService.getInstance().REFERRING_ORG_TYPE_ID;
        startupWardType = TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID;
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
        Mockito.reset(testNotificationService);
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
        jdbcTemplate.update("DELETE FROM clinlims.sample_human WHERE id IN (?, ?)", CLINICIAN, PATIENT);
        jdbcTemplate.update("DELETE FROM clinlims.provider WHERE id = ?", CLINICIAN);
        jdbcTemplate.update("DELETE FROM clinlims.patient WHERE id = ?", PATIENT);
        jdbcTemplate.update("DELETE FROM clinlims.person WHERE id IN (?, ?)", CLINICIAN, PATIENT);
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE id IN (?, ?)", FACILITY, WARD);
        jdbcTemplate.update("DELETE FROM clinlims.organization_organization_type WHERE org_id IN (?, ?)", FACILITY,
                WARD);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", WARD);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", FACILITY);
        jdbcTemplate.update("DELETE FROM clinlims.organization_type WHERE id IN (?, ?)", FACILITY_TYPE, WARD_TYPE);
        if (startupFacilityType != null) {
            TableIdService.getInstance().REFERRING_ORG_TYPE_ID = startupFacilityType;
            TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID = startupWardType;
        }
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule WHERE name = ?", RULE);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = NULL WHERE name = 'delivery.labContact'");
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

    /**
     * OGC-1506 FR-E2, FR-B6: a rule that names the ordering clinician alerts the
     * order's provider at the email and phone of the provider's person record,
     * under the provider's name. The phone is the work phone, the one Provider
     * Management and order entry write. The provider is saved without the active
     * flag, as TB order entry saves one, and still counts as active.
     */
    @Test
    public void finalValidation_alertsTheOrderingClinicianAtTheProvidersEmailAndPhone() {
        clinician("dr.clinician@example.org", "+256 700 000 111");
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyOrderingPhysician(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org",
                "ORDERING_PROVIDER|dr.clinician@example.org|null|Clinician, Daniel",
                "ORDERING_PROVIDER|null|+256700000111|Clinician, Daniel"), recipients());
        assertEquals(3, alertRows().size());
        Set<String> clinicianChannels = channelRows("ORDERING_PROVIDER");
        assertEquals(clinicianChannels.toString(), 2, clinicianChannels.size());
        assertTrue("the clinician is sent the alert, not skipped: " + clinicianChannels,
                clinicianChannels.stream().noneMatch(row -> row.contains("|SKIPPED|")));
    }

    @Test
    public void finalValidation_sendsTheClinicianNoSecondCopyOfAnAddressTheRuleAlreadyReaches() {
        clinician("OFFICER@example.org", null);
        updateRule(rule -> rule.setNotifyOrderingPhysician(true));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org"), recipients());
    }

    /**
     * OGC-1506 FR-A9: Skipped is a status, not a silence. A clinician the rule
     * names who has no address for a channel the rule ticks gets a Skipped row on
     * that channel that says why.
     */
    @Test
    public void finalValidation_writesASkippedRowForAClinicianWithNoAddress_onEachTickedChannel() {
        clinician(null, null);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyOrderingPhysician(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|No Email address|Clinician, Daniel",
                "SMS|SKIPPED|No SMS address|Clinician, Daniel"), channelRows("ORDERING_PROVIDER"));
    }

    @Test
    public void finalValidation_writesASkippedRowForAClinicianTurnedOffInProviderManagement() {
        clinician("dr.clinician@example.org", null);
        jdbcTemplate.update("UPDATE clinlims.provider SET active = false WHERE id = ?", CLINICIAN);
        updateRule(rule -> rule.setNotifyOrderingPhysician(true));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|Recipient is inactive|Clinician, Daniel"), channelRows("ORDERING_PROVIDER"));
    }

    @Test
    public void finalValidation_writesASkippedRowForAPatientWithNoAddress() {
        patient(null);
        updateRule(rule -> {
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|No Email address|Okafor, Ada"), channelRows("PATIENT"));
    }

    @Test
    public void finalValidation_alertsThePatientUnderTheirName() {
        patient("ada@example.org");
        updateRule(rule -> {
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org",
                "PATIENT|ada@example.org|null|Okafor, Ada"), recipients());
    }

    /**
     * The clinician's phone, however it is spaced, is not texted a second time when
     * the rule's typed number already reaches it.
     */
    @Test
    public void finalValidation_sendsTheClinicianNoSecondTextToANumberTheRuleAlreadyReaches() {
        clinician(null, "256-700-000-111");
        updateRule(rule -> {
            rule.setNotifyEmail(false);
            rule.setNotifySms(true);
            rule.setNotifyCustomPhone("+256 700 000 111");
            rule.setNotifyOrderingPhysician(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|null|+256 700 000 111|+256 700 000 111"), recipients());
    }

    /**
     * FR-F4: the patient is texted at their primary phone, else their mobile, the
     * number a resend of the message would use.
     */
    @Test
    public void finalValidation_textsThePatientAtTheirPrimaryPhoneBeforeTheirMobile() {
        patient(null);
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '+256 700 000 444',"
                + " cell_phone = '+256 700 000 555' WHERE id = ?", PATIENT);
        updateRule(rule -> {
            rule.setNotifyEmail(false);
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("PATIENT|null|+256700000444|Okafor, Ada"), recipients());
    }

    /**
     * OGC-1506 FR-E2, FR-D2: the patient is sent the rule's instruction in the
     * "instruction only" text, greeted by first name and with the lab contact,
     * never the alert the other recipients get, which names the test and result.
     */
    @Test
    public void finalValidation_sendsThePatientTheRulesInstruction_neverTheAlert() {
        patient("ada@example.org");
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '+256 700 000 444' WHERE id = ?", PATIENT);
        labContact("0800 100 200");
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        validate("90.0", AnalysisStatus.Finalized);

        String lab = DefaultPayloadTemplates.labName(ConfigurationProperties.getInstance());
        assertEquals(
                Map.of("EMAIL", lab + ": a message for you|Dear Ada,\n\n" + INSTRUCTION + "\n\nQuestions: 0800 100 200",
                        "SMS", lab + " to Ada: " + INSTRUCTION + " Questions: 0800 100 200"),
                patientMessages());
        assertEquals("Test alert: TB",
                externalAlerts().stream().filter(row -> "officer@example.org".equals(row.get("recipient_email")))
                        .findFirst().orElseThrow().get("rendered_subject"));
        assertEquals(Set.of("ALERT_PATIENT_INSTRUCTION"), eventCodes("PATIENT"));
        assertEquals(Set.of("ALERT"), eventCodes("TYPED_ADDRESS"));
    }

    /**
     * A patient with no first name is not greeted by an empty one: the text names
     * only the laboratory and the email drops its greeting line.
     */
    @Test
    public void finalValidation_greetsNoOneWhenThePatientHasNoFirstName() {
        patient("ada@example.org");
        jdbcTemplate.update(
                "UPDATE clinlims.person SET first_name = NULL, primary_phone = '+256 700 000 444'" + " WHERE id = ?",
                PATIENT);
        labContact("0800 100 200");
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        validate("90.0", AnalysisStatus.Finalized);

        String lab = DefaultPayloadTemplates.labName(ConfigurationProperties.getInstance());
        assertEquals(Map.of("EMAIL", lab + ": a message for you|" + INSTRUCTION + "\n\nQuestions: 0800 100 200", "SMS",
                lab + ": " + INSTRUCTION + " Questions: 0800 100 200"), patientMessages());
    }

    @Test
    public void finalValidation_leavesTheQuestionsLineOutOfThePatientMessageWhenNoLabContactIsSet() {
        patient("ada@example.org");
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '+256 700 000 444' WHERE id = ?", PATIENT);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        validate("90.0", AnalysisStatus.Finalized);

        String lab = DefaultPayloadTemplates.labName(ConfigurationProperties.getInstance());
        assertEquals(Map.of("EMAIL", lab + ": a message for you|Dear Ada,\n\n" + INSTRUCTION, "SMS",
                lab + " to Ada: " + INSTRUCTION), patientMessages());
    }

    /**
     * A rule saved before rules had an instruction for the patient sends the
     * patient nothing: the alert text is for staff, so each ticked channel gets a
     * Skipped row that says why. The row carries no text, so a resend of it has
     * nothing to send.
     */
    @Test
    public void finalValidation_writesASkippedRowForThePatientWhenTheRuleHasNoInstruction() {
        patient("ada@example.org");
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '+256 700 000 444' WHERE id = ?", PATIENT);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|No instruction to the patient on this rule|Okafor, Ada",
                "SMS|SKIPPED|No instruction to the patient on this rule|Okafor, Ada"), channelRows("PATIENT"));
        assertEquals(Map.of("EMAIL", "null|null", "SMS", "null"), patientMessages());
    }

    /**
     * FR-A12: each row names the provider, patient or list member it is for, so a
     * resend reaches the same one after the order names someone else. A typed
     * address has no record behind it.
     */
    @Test
    public void finalValidation_eachRowNamesTheRecordItIsFor() {
        clinician("dr.clinician@example.org", null);
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, email, lastupdated)"
                + " VALUES (?, 'Okafor', 'Ada', 'ada@example.org', NOW())", PATIENT);
        jdbcTemplate.update("INSERT INTO clinlims.patient (id, person_id, lastupdated) VALUES (?, ?, NOW())", PATIENT,
                PATIENT);
        jdbcTemplate.update("UPDATE clinlims.sample_human SET patient_id = ? WHERE id = ?", PATIENT, CLINICIAN);
        DistributionList officials = list(LIST_PREFIX + " officials", true);
        member(officials, "Officer One", "one@example.org", null, true);
        String memberId = jdbcTemplate.queryForObject(
                "SELECT id FROM clinlims.distribution_list_member WHERE list_id = ?", String.class, officials.getId());
        updateRule(rule -> {
            rule.setNotifyOrderingPhysician(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
            rule.setDistributionListIds(new LinkedHashSet<>(List.of(officials.getId())));
        });

        validate("90.0", AnalysisStatus.Finalized);

        Set<String> rows = jdbcTemplate
                .queryForList("SELECT recipient_type, recipient_ref_id FROM clinlims.notification_log"
                        + " WHERE product = 'ALERT' AND rule_name = ?", RULE)
                .stream().map(row -> row.get("recipient_type") + "|" + row.get("recipient_ref_id"))
                .collect(Collectors.toSet());
        assertEquals(Set.of("TYPED_ADDRESS|null", "ORDERING_PROVIDER|" + CLINICIAN, "PATIENT|" + PATIENT,
                "DISTRIBUTION_LIST|" + memberId), rows);
    }

    @Test
    public void finalValidation_anOrderWithNoProvider_queuesNothingForTheClinician() {
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyOrderingPhysician(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org"), recipients());
    }

    /**
     * OGC-1506 FR-B1, FR-E2: a rule that names the facility alerts the order's
     * facility at each of its report email addresses and those of the order's ward
     * (FR-N6), and texts its report number, under the facility's name. The
     * facility's general email and phone are never used, and an address the
     * facility and its ward share gets one copy.
     */
    @Test
    public void finalValidation_alertsTheOrdersFacilityAtItsReportAddressesAndItsWards_neverItsGeneralContact() {
        facility("results@kibuli.example.org;lab.head@kibuli.example.org", "+256 700 000 222",
                "maternity@kibuli.example.org;RESULTS@kibuli.example.org", true);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyReferringFacility(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org",
                "FACILITY|results@kibuli.example.org|null|" + FACILITY_NAME,
                "FACILITY|lab.head@kibuli.example.org|null|" + FACILITY_NAME,
                "FACILITY|maternity@kibuli.example.org|null|" + FACILITY_NAME,
                "FACILITY|null|+256700000222|" + FACILITY_NAME), recipients());
        assertEquals(5, alertRows().size());
        assertEquals(List.of(String.valueOf(FACILITY)),
                jdbcTemplate.queryForList(
                        "SELECT DISTINCT recipient_ref_id FROM clinlims.notification_log WHERE product = 'ALERT'"
                                + " AND rule_name = ? AND recipient_type = 'FACILITY'",
                        String.class, RULE));
        assertTrue("the facility is sent the alert, not skipped",
                channelRows("FACILITY").stream().noneMatch(row -> row.contains("|SKIPPED|")));
    }

    /**
     * A ward turned off after the order was entered no longer gets the facility's
     * alerts; the facility still does.
     */
    @Test
    public void finalValidation_leavesOutTheReportAddressesOfAnInactiveWard() {
        facility("results@kibuli.example.org", null, "maternity@kibuli.example.org", true);
        jdbcTemplate.update("UPDATE clinlims.organization SET is_active = 'N' WHERE id = ?", WARD);
        updateRule(rule -> rule.setNotifyReferringFacility(true));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org",
                "FACILITY|results@kibuli.example.org|null|" + FACILITY_NAME), recipients());
    }

    @Test
    public void finalValidation_alertsNoFacilityWhenTheRuleDoesNotNameIt() {
        facility("results@kibuli.example.org", "+256 700 000 222", null, true);
        updateRule(rule -> rule.setNotifySms(true));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org"), recipients());
    }

    /**
     * FR-A9: a facility with no report address for a ticked channel gets a Skipped
     * row that says why, even when it has a general email and phone.
     */
    @Test
    public void finalValidation_writesASkippedRowForAFacilityWithNoReportAddress_onEachTickedChannel() {
        facility(null, null, null, true);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyReferringFacility(true);
        });

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|No Email address|" + FACILITY_NAME,
                "SMS|SKIPPED|No SMS address|" + FACILITY_NAME), channelRows("FACILITY"));
    }

    @Test
    public void finalValidation_writesASkippedRowForAnInactiveFacility() {
        facility("results@kibuli.example.org;lab.head@kibuli.example.org", null, null, false);
        updateRule(rule -> rule.setNotifyReferringFacility(true));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|Recipient is inactive|" + FACILITY_NAME), channelRows("FACILITY"));
    }

    @Test
    public void finalValidation_sendsTheFacilityNoSecondCopyOfAnAddressTheRuleAlreadyReaches() {
        facility("OFFICER@example.org", null, null, true);
        updateRule(rule -> rule.setNotifyReferringFacility(true));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org"), recipients());
    }

    /**
     * What a release puts in the patient's result message (OGC-1506 FR-F6): each
     * enabled rule the result matches that sends the patient an instruction, on the
     * rule's channels.
     */
    @Test
    public void patientInstructions_namesEachMatchingRuleWithAnInstructionForThePatient_onItsChannels() {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '90.0' WHERE id = 1");
        assertEquals("the rule sends the patient nothing", Optional.of(List.of()),
                alertEvaluationService.patientInstructions("1"));

        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction("  " + INSTRUCTION + " ");
        });
        assertEquals(
                Optional.of(List.of(new PatientInstruction(ruleId(), RULE, INSTRUCTION,
                        Set.of(NotificationChannel.EMAIL, NotificationChannel.SMS)))),
                alertEvaluationService.patientInstructions("1"));

        updateRule(rule -> rule.setNotifySms(false));
        assertEquals(
                Optional.of(List
                        .of(new PatientInstruction(ruleId(), RULE, INSTRUCTION, Set.of(NotificationChannel.EMAIL)))),
                alertEvaluationService.patientInstructions("1"));

        jdbcTemplate.update("UPDATE clinlims.result SET value = '85.0' WHERE id = 1");
        assertEquals("the result no longer matches", Optional.of(List.of()),
                alertEvaluationService.patientInstructions("1"));
        assertEquals("no such analysis", Optional.of(List.of()), alertEvaluationService.patientInstructions("999999"));
    }

    @Test
    public void patientInstructions_leavesOutARuleWithNoChannelNoInstructionOrTurnedOff() {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '90.0' WHERE id = 1");
        updateRule(rule -> {
            rule.setNotifyPatient(true);
            rule.setPatientInstruction("   ");
        });
        assertEquals("a blank instruction", Optional.of(List.of()), alertEvaluationService.patientInstructions("1"));

        updateRule(rule -> {
            rule.setPatientInstruction(INSTRUCTION);
            rule.setNotifyEmail(false);
        });
        assertEquals("no channel", Optional.of(List.of()), alertEvaluationService.patientInstructions("1"));

        updateRule(rule -> {
            rule.setNotifyEmail(true);
            rule.setEnabled(false);
        });
        assertEquals("turned off", Optional.of(List.of()), alertEvaluationService.patientInstructions("1"));
    }

    /**
     * Review of #5944: a read that fails answers empty, not none, so the release
     * knows to leave the instructions to the rules; and it runs in its own
     * transaction, so the release that asked is not rolled back with it and can
     * still record the result it sent.
     */
    @Test
    public void patientInstructions_aFailedReadAnswersEmptyAndLeavesTheCallersTransactionAlone() {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '90.0' WHERE id = 1");
        updateRule(rule -> {
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });

        Boolean callerRolledBack = new TransactionTemplate(transactionManager).execute(status -> {
            Optional<List<PatientInstruction>> answer;
            try {
                answer = alertEvaluationService.patientInstructions("not an analysis id");
            } catch (UnexpectedRollbackException readRolledBack) {
                answer = Optional.empty();
            }
            assertEquals(Optional.empty(), answer);
            return status.isRollbackOnly();
        });

        assertFalse("the failed read leaves the caller's transaction to commit", callerRolledBack);
    }

    /**
     * Review of #5944: what a result message could not carry, the rule sends the
     * patient on its own, on the channel asked, unless the message carried it, and
     * only while the result still matches. Nobody else is messaged again.
     */
    @Test
    public void sendPatientInstructions_sendsThePatientTheInstructionsTheResultMessageDidNotCarry() {
        patient("ada@example.org");
        updateRule(rule -> {
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });
        jdbcTemplate.update("UPDATE clinlims.result SET value = '85.0' WHERE id = 1");
        alertEvaluationService.sendPatientInstructions("1", NotificationChannel.EMAIL, Set.of());
        assertEquals("the result does not match", List.of(), alertRows());

        jdbcTemplate.update("UPDATE clinlims.result SET value = '90.0' WHERE id = 1");
        alertEvaluationService.sendPatientInstructions("1", NotificationChannel.EMAIL, Set.of(ruleId()));
        assertEquals("the result message carried it", List.of(), alertRows());
        alertEvaluationService.sendPatientInstructions("1", NotificationChannel.SMS, Set.of());
        assertEquals("the rule does not text", List.of(), alertRows());

        alertEvaluationService.sendPatientInstructions("1", NotificationChannel.EMAIL, Set.of());

        assertEquals(Set.of("EMAIL"), patientMessages().keySet());
        assertTrue(patientMessages().get("EMAIL").contains(INSTRUCTION));
        assertEquals("the officer is not alerted again", 1, alertRows().size());
    }

    /**
     * OGC-1506 FR-F6: on a channel that sends the patient the result, the result
     * message carries the rule's instruction, so the rule sends the patient nothing
     * more there. It still sends the instruction on a channel the result does not
     * use, and still alerts everyone else.
     */
    @Test
    public void finalValidation_leavesThePatientToTheResultMessageOnTheChannelsThatCarryTheResult() {
        patient("ada@example.org");
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '+256 700 000 444' WHERE id = ?", PATIENT);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });
        Mockito.when(testNotificationService.patientResultChannels("1")).thenReturn(Set.of(NotificationChannel.EMAIL));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("SMS"), patientMessages().keySet());
        assertTrue(recipients().contains("TYPED_ADDRESS|officer@example.org|null|officer@example.org"));
    }

    @Test
    public void finalValidation_sendsThePatientNoInstructionWhenTheResultGoesOnEveryChannelOfTheRule() {
        patient("ada@example.org");
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '+256 700 000 444' WHERE id = ?", PATIENT);
        updateRule(rule -> {
            rule.setNotifySms(true);
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });
        Mockito.when(testNotificationService.patientResultChannels("1"))
                .thenReturn(Set.of(NotificationChannel.EMAIL, NotificationChannel.SMS));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of(), patientMessages().keySet());
        assertEquals(Set.of("TYPED_ADDRESS|officer@example.org|null|officer@example.org"), recipients());
    }

    /**
     * A lost instruction is worse than a second message: when the channels that
     * carry the result cannot be read, the rule sends its instruction as before.
     */
    @Test
    public void finalValidation_stillSendsThePatientTheInstructionWhenTheResultChannelsCannotBeRead() {
        patient("ada@example.org");
        updateRule(rule -> {
            rule.setNotifyPatient(true);
            rule.setPatientInstruction(INSTRUCTION);
        });
        Mockito.when(testNotificationService.patientResultChannels("1"))
                .thenThrow(new IllegalStateException("could not read the order"));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL"), patientMessages().keySet());
    }

    /**
     * A rule with no instruction has nothing to put in the result message, so it
     * keeps its Skipped row for the patient on every ticked channel.
     */
    @Test
    public void finalValidation_keepsTheSkippedRowOfARuleWithNoInstructionWhereTheResultGoes() {
        patient("ada@example.org");
        updateRule(rule -> rule.setNotifyPatient(true));
        Mockito.when(testNotificationService.patientResultChannels("1")).thenReturn(Set.of(NotificationChannel.EMAIL));

        validate("90.0", AnalysisStatus.Finalized);

        assertEquals(Set.of("EMAIL|SKIPPED|No instruction to the patient on this rule|Okafor, Ada"),
                channelRows("PATIENT"));
    }

    /**
     * The order's facility, with a general email and phone of its own, the report
     * addresses and number given, and a ward that has the report addresses given.
     * The order names both, as order entry saves them.
     */
    private void facility(String reportEmail, String reportPhone, String wardReportEmail, boolean active) {
        jdbcTemplate.update("INSERT INTO clinlims.organization_type (id, short_name, description, lastupdated)"
                + " VALUES (?, 'AlertEvalIT clinic', 'AlertEvalIT clinic', now()),"
                + " (?, 'AlertEvalIT dept', 'AlertEvalIT dept', now())", FACILITY_TYPE, WARD_TYPE);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, email, phone, report_email, report_phone,"
                + " is_active, mls_sentinel_lab_flag, lastupdated) VALUES (?, ?, 'front.desk@kibuli.example.org',"
                + " '+256 700 000 999', ?, ?, ?, 'N', now())", FACILITY, FACILITY_NAME, reportEmail, reportPhone,
                active ? "Y" : "N");
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, org_id, email, report_email, is_active,"
                + " mls_sentinel_lab_flag, lastupdated) VALUES (?, 'AlertEvalIT Maternity', ?,"
                + " 'ward.desk@kibuli.example.org', ?, 'Y', 'N', now())", WARD, FACILITY, wardReportEmail);
        jdbcTemplate.update(
                "INSERT INTO clinlims.organization_organization_type (org_id, org_type_id)" + " VALUES (?, ?), (?, ?)",
                FACILITY, FACILITY_TYPE, WARD, WARD_TYPE);
        long organizationRequester = TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID;
        jdbcTemplate.update(
                "INSERT INTO clinlims.sample_requester (id, sample_id, requester_id, requester_type_id,"
                        + " lastupdated) VALUES (?, 1, ?, ?, now()), (?, 1, ?, ?, now())",
                FACILITY, FACILITY, organizationRequester, WARD, WARD, organizationRequester);
        TableIdService.getInstance().REFERRING_ORG_TYPE_ID = String.valueOf(FACILITY_TYPE);
        TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID = String.valueOf(WARD_TYPE);
    }

    private interface RuleChange {
        void apply(TestAlertRule rule);
    }

    private String ruleId() {
        return alertRuleService.getByTestId("1").stream().filter(r -> RULE.equals(r.getName())).findFirst()
                .orElseThrow().getId();
    }

    private void updateRule(RuleChange change) {
        TestAlertRule rule = alertRuleService.getByTestId("1").stream().filter(r -> RULE.equals(r.getName()))
                .findFirst().orElseThrow();
        change.apply(rule);
        rule.setSysUserId(USER);
        alertRuleService.update(rule);
    }

    /**
     * The order's provider, Daniel Clinician, with the email and work phone given.
     */
    private void clinician(String email, String workPhone) {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, email, work_phone, lastupdated)"
                + " VALUES (?, 'Clinician', 'Daniel', ?, ?, NOW())", CLINICIAN, email, workPhone);
        jdbcTemplate.update("INSERT INTO clinlims.provider (id, person_id, lastupdated) VALUES (?, ?, NOW())",
                CLINICIAN, CLINICIAN);
        jdbcTemplate.update("INSERT INTO clinlims.sample_human (id, samp_id, provider_id, lastupdated)"
                + " VALUES (?, 1, ?, NOW())", CLINICIAN, CLINICIAN);
    }

    /** The lab contact set under delivery settings. */
    private void labContact(String contact) {
        ensureSiteInformation("delivery.labContact", null);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = 'delivery.labContact'",
                contact);
    }

    /**
     * The patient's messages by channel: the email's subject and body joined by
     * "|", the text message alone.
     */
    private Map<String, String> patientMessages() {
        return jdbcTemplate
                .queryForList(
                        "SELECT recipient_email, rendered_subject, rendered_message FROM clinlims.notification_log"
                                + " WHERE product = 'ALERT' AND rule_name = ? AND recipient_type = 'PATIENT'",
                        RULE)
                .stream()
                .collect(Collectors.toMap(row -> row.get("recipient_email") == null ? "SMS" : "EMAIL",
                        row -> row.get("recipient_email") == null ? String.valueOf(row.get("rendered_message"))
                                : row.get("rendered_subject") + "|" + row.get("rendered_message")));
    }

    /** The event codes of the rule's rows to the recipient type given. */
    private Set<String> eventCodes(String recipientType) {
        return Set.copyOf(jdbcTemplate.queryForList(
                "SELECT event_code FROM clinlims.notification_log WHERE product = 'ALERT' AND rule_name = ?"
                        + " AND recipient_type = ?",
                String.class, RULE, recipientType));
    }

    /** The order's patient, Ada Okafor, with the email given and no phone. */
    private void patient(String email) {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, email, lastupdated)"
                + " VALUES (?, 'Okafor', 'Ada', ?, NOW())", PATIENT, email);
        jdbcTemplate.update("INSERT INTO clinlims.patient (id, person_id, lastupdated) VALUES (?, ?, NOW())", PATIENT,
                PATIENT);
        jdbcTemplate.update(
                "INSERT INTO clinlims.sample_human (id, samp_id, patient_id, lastupdated)" + " VALUES (?, 1, ?, NOW())",
                PATIENT, PATIENT);
    }

    private List<Map<String, Object>> alertRows() {
        return jdbcTemplate.queryForList("SELECT recipient_email, recipient_phone, recipient_type,"
                + " recipient_display_name FROM clinlims.notification_log WHERE product = 'ALERT' AND rule_name = ?",
                RULE);
    }

    private Set<String> recipients() {
        return alertRows().stream()
                .map(row -> row.get("recipient_type") + "|" + row.get("recipient_email") + "|"
                        + row.get("recipient_phone") + "|" + row.get("recipient_display_name"))
                .collect(Collectors.toSet());
    }

    /** Each channel row of the rule's messages to one kind of recipient. */
    private Set<String> channelRows(String recipientType) {
        return jdbcTemplate
                .queryForList("SELECT c.channel, c.status, c.error_message, l.recipient_display_name"
                        + " FROM clinlims.notification_log l JOIN clinlims.notification_log_channel c"
                        + " ON c.notification_log_id = l.id WHERE l.product = 'ALERT' AND l.rule_name = ?"
                        + " AND l.recipient_type = ?", RULE, recipientType)
                .stream().map(row -> row.get("channel") + "|" + row.get("status") + "|" + row.get("error_message") + "|"
                        + row.get("recipient_display_name"))
                .collect(Collectors.toSet());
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
