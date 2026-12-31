package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.delivery.dto.DeliveryChannelDTO;
import org.openelisglobal.delivery.service.DeliveryChannelService;
import org.openelisglobal.delivery.valueholder.DeliveryChannel.Channel;
import org.openelisglobal.notification.valueholder.AnalysisNotificationConfig;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationConfigOption;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationMethod;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationNature;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationPersonType;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.orderentry.service.OrderPatientMessageService;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.sampleitem.form.CancelTestForm;
import org.openelisglobal.sampleitem.service.SampleManagementService;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testalertrule.service.TestAlertRuleService;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Notices queued after a save releases results. Order V1RPT0000009301 holds
 * Glucose (9301, released), Urea (9302, awaiting validation), Potassium (9303,
 * sample rejected) and Creatinine (9305, released). AppTestConfig keeps the
 * implementation out of the context, so one is wired by hand against the real
 * outbox and the mocked configuration services.
 */
public class TestNotificationServiceImplTest extends BaseWebContextSensitiveTest {

    private static final String ADMIN = "9301";
    private static final long SAMPLE = 9301L;
    private static final String GLUCOSE = "9301";
    private static final String CREATININE = "9305";
    private static final String PATIENT_EMAIL = "mary.kila@example.org";
    private static final String PROVIDER_EMAIL = "dr.okot@example.org";
    private static final String GLUCOSE_TEST = "9301";
    private static final String RULE = "PatientResultIT rule";
    private static final String INSTRUCTION = "Please stay at home for 7 days and call 1800 200 for advice.";

    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private AnalysisNotificationConfigService analysisNotificationConfigService;
    @Autowired
    private DeliveryChannelService channelService;
    @Autowired
    private NotificationPayloadTemplateService payloadTemplateService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private SampleManagementService sampleManagementService;
    @Autowired
    private TestNotificationConfigService testNotificationConfigService;
    @Autowired
    private TestAlertRuleService alertRuleService;
    @Autowired
    private TestAlertEvaluationService alertEvaluationService;
    @Autowired
    private OrderPatientMessageService orderPatientMessageService;
    /**
     * The context's stand-in for this service, which the alert rules' evaluation
     * asks which channels carry a result to the patient.
     */
    @Autowired
    private TestNotificationService contextNotificationService;

    private TestNotificationServiceImpl service;
    private Map<String, Object> storedTemplate;
    private String originalSiteName;
    private String originalBmpSms;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        cleanRows();
        jdbcTemplate.update("UPDATE clinlims.person SET email = ? WHERE id = 9301", PATIENT_EMAIL);
        ensureTestResultTemplate();
        storedTemplate = jdbcTemplate.queryForMap("SELECT subject_template, message_template"
                + " FROM clinlims.notification_payload_template WHERE type = 'TEST_RESULT'");
        originalSiteName = ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName);
        originalBmpSms = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.PATIENT_RESULTS_BMP_SMS_ENABLED);
        useLabWideTemplate(DefaultPayloadTemplates.forType(NotificationPayloadType.TEST_RESULT).getSubject(),
                DefaultPayloadTemplates.forType(NotificationPayloadType.TEST_RESULT).getMessage());
        service = new TestNotificationServiceImpl();
        webApplicationContext.getAutowireCapableBeanFactory().autowireBean(service);
        Mockito.reset(analysisNotificationConfigService, testNotificationConfigService, contextNotificationService);
        askForPatientEmail(GLUCOSE, null);
    }

    @After
    public void cleanUp() {
        Mockito.reset(analysisNotificationConfigService, testNotificationConfigService, contextNotificationService);
        cleanRows();
        jdbcTemplate
                .update("UPDATE clinlims.result SET reporting_decimal_places = NULL, value = '6.3' WHERE id = 9301");
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = NULL WHERE name = 'delivery.labContact'");
        jdbcTemplate.update(
                "UPDATE clinlims.notification_payload_template SET subject_template = ?, message_template = ?"
                        + " WHERE type = 'TEST_RESULT'",
                storedTemplate.get("subject_template"), storedTemplate.get("message_template"));
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName,
                originalSiteName == null ? "" : originalSiteName);
        ConfigurationProperties.getInstance().setPropertyValue(Property.PATIENT_RESULTS_BMP_SMS_ENABLED,
                originalBmpSms == null ? "false" : originalBmpSms);
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = NULL WHERE id = 9301");
    }

    private void cleanRows() {
        jdbcTemplate.update("UPDATE clinlims.sample_human SET provider_id = NULL WHERE id = 9301");
        jdbcTemplate.update("DELETE FROM clinlims.provider WHERE id = 9391");
        jdbcTemplate.update("DELETE FROM clinlims.person WHERE id = 9391");
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_message WHERE sample_id = 9301");
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_message_asked WHERE sample_id = 9301");
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_attempt");
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_channel");
        jdbcTemplate.update("DELETE FROM clinlims.notification_log");
        jdbcTemplate.update("DELETE FROM clinlims.test_alert_rule WHERE name LIKE 'PatientResultIT%'");
        jdbcTemplate.update("DELETE FROM clinlims.client_results_view WHERE result_id IN (9301, 9302, 9305, 9396)");
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_result_sent WHERE analysis_id IN"
                + " (9301, 9302, 9303, 9305, 9396)");
        jdbcTemplate.update("DELETE FROM clinlims.result WHERE id = 9396");
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE sampitem_id = 9302 AND id <> 9302");
        jdbcTemplate.update("UPDATE clinlims.delivery_channel SET host = NULL, port = NULL, username = NULL,"
                + " secret = NULL, sender_address = NULL WHERE channel = 'EMAIL'");
    }

    private void ensureTestResultTemplate() {
        if (payloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT) == null) {
            DefaultPayloadTemplates.Default factory = DefaultPayloadTemplates
                    .forType(NotificationPayloadType.TEST_RESULT);
            NotificationPayloadTemplate template = new NotificationPayloadTemplate();
            template.setType(NotificationPayloadType.TEST_RESULT);
            template.setSubjectTemplate(factory.getSubject());
            template.setMessageTemplate(factory.getMessage());
            template.setSysUserId(ADMIN);
            payloadTemplateService.save(template);
        }
    }

    private void useLabWideTemplate(String subject, String message) {
        jdbcTemplate.update("UPDATE clinlims.notification_payload_template SET subject_template = ?,"
                + " message_template = ? WHERE type = 'TEST_RESULT'", subject, message);
    }

    /**
     * The order-entry box "email the patient" ticked for one test, with the given
     * template of its own, or the laboratory-wide one when null.
     */
    private void askForPatientEmail(String analysisId, NotificationPayloadTemplate ownTemplate) {
        AnalysisNotificationConfig config = new TransactionTemplate(transactionManager).execute(status -> {
            AnalysisNotificationConfig made = new AnalysisNotificationConfig();
            made.setAnalysis(analysisService.get(analysisId));
            return made;
        });
        NotificationConfigOption option = config.getOptionFor(NotificationNature.RESULT_VALIDATION,
                NotificationMethod.EMAIL, NotificationPersonType.PATIENT);
        option.setActive(true);
        option.setPayloadTemplate(ownTemplate);
        Mockito.when(analysisNotificationConfigService.getAnalysisNotificationConfigForAnalysisId(analysisId))
                .thenReturn(Optional.of(config));
    }

    /** Dr James Okot orders 9301, with the given email on file (null for none). */
    private void orderedByDrOkot(String email) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.person (id, last_name, first_name, email) VALUES (9391, 'Okot'," + " 'James', ?)",
                email);
        jdbcTemplate.update("INSERT INTO clinlims.provider (id, person_id) VALUES (9391, 9391)");
        jdbcTemplate.update("UPDATE clinlims.sample_human SET provider_id = 9391 WHERE id = 9301");
    }

    /**
     * The "email the ordering provider" box ticked for one test, lab-wide template.
     */
    private void askForProviderEmail(String analysisId) {
        AnalysisNotificationConfig config = analysisNotificationConfigService
                .getAnalysisNotificationConfigForAnalysisId(analysisId).get();
        config.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                NotificationPersonType.PROVIDER).setActive(true);
    }

    private List<Map<String, Object>> providerRows() {
        return jdbcTemplate.queryForList("SELECT l.event_code, l.recipient_email, l.recipient_display_name,"
                + " l.recipient_ref_id, l.overall_status, c.error_message FROM clinlims.notification_log l"
                + " JOIN clinlims.notification_log_channel c ON c.notification_log_id = l.id"
                + " WHERE l.product = 'NOTICE' AND l.recipient_type = 'ORDERING_PROVIDER'");
    }

    private void release(String... analysisIds) {
        Set<Long> analyses = new HashSet<>();
        for (String id : analysisIds) {
            analyses.add(Long.valueOf(id));
        }
        service.notifyReleased(new ResultsValidatedEvent(Set.of(SAMPLE), analyses));
    }

    private void validateUrea() {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id = 9302");
    }

    private int noticeRows() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.notification_log WHERE product = 'NOTICE'",
                Integer.class);
    }

    private Map<String, Object> onlyNotice() {
        assertEquals(1, noticeRows());
        return jdbcTemplate.queryForMap("SELECT l.event_code, l.recipient_type, l.recipient_email,"
                + " l.reference_accession, l.overall_status, l.rendered_subject, l.rendered_message,"
                + " c.channel, c.status AS channel_status, c.error_message FROM clinlims.notification_log l"
                + " JOIN clinlims.notification_log_channel c ON c.notification_log_id = l.id"
                + " WHERE l.product = 'NOTICE'");
    }

    private void setUpEmail() {
        DeliveryChannelDTO email = new DeliveryChannelDTO();
        email.setActive(true);
        email.setHost("smtp.example.org");
        email.setPort(587);
        email.setSecurity("STARTTLS");
        email.setSenderAddress("lab@example.org");
        channelService.save(Channel.EMAIL, email, ADMIN);
    }

    @Test
    public void theReadyNoticeWaitsUntilEveryCountedTestOfTheOrderIsReleased() {
        setUpEmail();

        release(GLUCOSE);
        assertEquals("Urea still awaits validation, so the order is not ready", 0, noticeRows());

        validateUrea();
        release("9302");

        Map<String, Object> row = onlyNotice();
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, row.get("event_code"));
        assertEquals("PATIENT", row.get("recipient_type"));
        assertEquals(PATIENT_EMAIL, row.get("recipient_email"));
        assertEquals("V1RPT0000009301", row.get("reference_accession"));
        assertEquals("QUEUED", row.get("overall_status"));
        assertEquals("EMAIL", row.get("channel"));
    }

    @Test
    public void anOrderAskingForTheNoticeOnTwoTestsGetsOneAndARepeatedSaveAddsNone() {
        setUpEmail();
        askForPatientEmail(CREATININE, null);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");
        release(GLUCOSE, CREATININE, "9302");

        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, onlyNotice().get("event_code"));
    }

    @Test
    public void twoSavesFinishingTogetherQueueOneReadyNotice() throws Exception {
        setUpEmail();
        askForPatientEmail(CREATININE, null);
        validateUrea();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<?>> saves = new ArrayList<>();
                saves.add(pool.submit(() -> {
                    start.await();
                    release(GLUCOSE);
                    return null;
                }));
                saves.add(pool.submit(() -> {
                    start.await();
                    release(CREATININE);
                    return null;
                }));
                start.countDown();
                for (Future<?> save : saves) {
                    save.get(60, TimeUnit.SECONDS);
                }
                assertEquals("round " + round, 1, noticeRows());
                cleanRows();
                setUpEmail();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void aPatientWithNoEmailGetsASkippedNoticeThatSaysWhy() {
        setUpEmail();
        jdbcTemplate.update("UPDATE clinlims.person SET email = NULL WHERE id = 9301");
        validateUrea();

        release(GLUCOSE, "9302");

        Map<String, Object> row = onlyNotice();
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, row.get("event_code"));
        assertEquals("SKIPPED", row.get("overall_status"));
        assertEquals("SKIPPED", row.get("channel_status"));
        assertEquals("No Email address", row.get("error_message"));
    }

    @Test
    public void aTestWithItsOwnTemplateIsSentAtOnceWithoutWaitingForTheOrder() {
        setUpEmail();
        NotificationPayloadTemplate own = new NotificationPayloadTemplate();
        own.setType(NotificationPayloadType.TEST_RESULT);
        own.setSubjectTemplate("[testName] result");
        own.setMessageTemplate("Your [testName] result is [testResult].");
        askForPatientEmail(GLUCOSE, own);

        release(GLUCOSE);

        Map<String, Object> row = onlyNotice();
        assertEquals(NotificationPayloadType.TEST_RESULT.name(), row.get("event_code"));
        String message = String.valueOf(row.get("rendered_message"));
        assertTrue(message, message.contains("Glucose") && message.contains("6.3"));
    }

    @Test
    public void theShippedNoticeNamesTheLaboratoryAndNeitherTheTestNorItsResult() {
        setUpEmail();
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Walk Public Health Laboratory");
        validateUrea();

        release(GLUCOSE, "9302");

        Map<String, Object> row = onlyNotice();
        assertEquals("Walk Public Health Laboratory: your results are ready", row.get("rendered_subject"));
        assertEquals("Walk Public Health Laboratory: your results are ready. Please contact your clinician or the"
                + " laboratory.", row.get("rendered_message"));
        String rendered = row.get("rendered_subject") + " " + row.get("rendered_message");
        assertFalse(rendered, rendered.contains("Glucose") || rendered.contains("Urea"));
        assertFalse(rendered, rendered.contains("6.3") || rendered.contains("5.1"));
    }

    @Test
    public void aSiteWithNoNameIsCalledTheLaboratoryInTheNotice() {
        setUpEmail();
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "");
        validateUrea();

        release(GLUCOSE, "9302");

        assertEquals("The laboratory: your results are ready. Please contact your clinician or the laboratory.",
                onlyNotice().get("rendered_message"));
    }

    @Test
    public void aLabWideTemplateThatNamesTheTestIsSentPerTestWithoutThePatientsName() {
        setUpEmail();
        useLabWideTemplate("Results", "Dear [patientFirstName] [patientLastNameInitial], [testName] is ready.");

        release(GLUCOSE);

        Map<String, Object> row = onlyNotice();
        assertEquals(NotificationPayloadType.TEST_RESULT.name(), row.get("event_code"));
        assertEquals("PATIENT", row.get("recipient_type"));
        assertEquals(PATIENT_EMAIL, row.get("recipient_email"));
        assertEquals("QUEUED", row.get("overall_status"));
        String message = String.valueOf(row.get("rendered_message"));
        assertFalse("a template that names the patient renders without the name: " + message,
                message.contains("Mary") || message.contains("Kila") || message.contains("K,"));
        assertTrue(message, message.contains("is ready."));
    }

    @Test
    public void nothingIsQueuedWhileTheEmailChannelIsNotSetUp() {
        validateUrea();

        release(GLUCOSE, "9302");

        assertEquals(0, noticeRows());
    }

    @Test
    public void theOrderingProviderGetsOneReadyNoticeOnceTheWholeOrderIsReleased() {
        setUpEmail();
        orderedByDrOkot(PROVIDER_EMAIL);
        askForPatientEmail(CREATININE, null);
        askForProviderEmail(GLUCOSE);
        askForProviderEmail(CREATININE);

        release(GLUCOSE, CREATININE);
        assertEquals("Urea still awaits validation, so nothing goes to the provider yet", 0, providerRows().size());

        validateUrea();
        release("9302");
        release(GLUCOSE, CREATININE, "9302");

        List<Map<String, Object>> rows = providerRows();
        assertEquals(1, rows.size());
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, rows.get(0).get("event_code"));
        assertEquals(PROVIDER_EMAIL, rows.get(0).get("recipient_email"));
        assertEquals("Okot, James", rows.get(0).get("recipient_display_name"));
        assertEquals("the row names the provider, so a resend reaches them", "9391",
                rows.get(0).get("recipient_ref_id"));
        assertEquals("one provider notice and one patient notice", 2, noticeRows());
        assertEquals("the patient's row names the patient", "9301",
                jdbcTemplate.queryForObject(
                        "SELECT recipient_ref_id FROM clinlims.notification_log WHERE recipient_type = 'PATIENT'",
                        String.class));
    }

    /**
     * FR-A9: a provider turned off in Provider Management gets a Skipped notice
     * that says why, as their alerts are.
     */
    @Test
    public void aProviderTurnedOffGetsASkippedReadyNoticeThatSaysWhy() {
        setUpEmail();
        orderedByDrOkot(PROVIDER_EMAIL);
        jdbcTemplate.update("UPDATE clinlims.provider SET active = false WHERE id = 9391");
        askForProviderEmail(GLUCOSE);
        validateUrea();

        release(GLUCOSE, "9302");

        List<Map<String, Object>> rows = providerRows();
        assertEquals(1, rows.size());
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, rows.get(0).get("event_code"));
        assertEquals("SKIPPED", rows.get(0).get("overall_status"));
        assertEquals("Recipient is inactive", rows.get(0).get("error_message"));
        assertEquals("Okot, James", rows.get(0).get("recipient_display_name"));
    }

    @Test
    public void aProviderTurnedOffGetsASkippedTestNoticeToo() {
        setUpEmail();
        orderedByDrOkot(PROVIDER_EMAIL);
        jdbcTemplate.update("UPDATE clinlims.provider SET active = false WHERE id = 9391");
        NotificationPayloadTemplate own = new NotificationPayloadTemplate();
        own.setType(NotificationPayloadType.TEST_RESULT);
        own.setSubjectTemplate("[testName] result");
        own.setMessageTemplate("The [testName] result is [testResult].");
        NotificationConfigOption provider = analysisNotificationConfigService
                .getAnalysisNotificationConfigForAnalysisId(GLUCOSE).get()
                .getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                        NotificationPersonType.PROVIDER);
        provider.setActive(true);
        provider.setPayloadTemplate(own);

        release(GLUCOSE);

        List<Map<String, Object>> rows = providerRows();
        assertEquals(1, rows.size());
        assertEquals("SKIPPED", rows.get(0).get("overall_status"));
        assertEquals("Recipient is inactive", rows.get(0).get("error_message"));
    }

    @Test
    public void aProviderWithNoEmailGetsASkippedReadyNoticeThatSaysWhy() {
        setUpEmail();
        orderedByDrOkot(null);
        askForProviderEmail(GLUCOSE);
        validateUrea();

        release(GLUCOSE, "9302");

        List<Map<String, Object>> rows = providerRows();
        assertEquals(1, rows.size());
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, rows.get(0).get("event_code"));
        assertEquals("SKIPPED", rows.get(0).get("overall_status"));
        assertEquals("No Email address", rows.get(0).get("error_message"));
    }

    @Test
    public void aProviderTestWithItsOwnTemplateIsSentAtOnce() {
        setUpEmail();
        orderedByDrOkot(PROVIDER_EMAIL);
        NotificationPayloadTemplate own = new NotificationPayloadTemplate();
        own.setType(NotificationPayloadType.TEST_RESULT);
        own.setSubjectTemplate("[testName] result");
        own.setMessageTemplate("The [testName] result is [testResult].");
        AnalysisNotificationConfig config = analysisNotificationConfigService
                .getAnalysisNotificationConfigForAnalysisId(GLUCOSE).get();
        NotificationConfigOption provider = config.getOptionFor(NotificationNature.RESULT_VALIDATION,
                NotificationMethod.EMAIL, NotificationPersonType.PROVIDER);
        provider.setActive(true);
        provider.setPayloadTemplate(own);

        release(GLUCOSE);

        List<Map<String, Object>> rows = providerRows();
        assertEquals("Urea still waits, but a test's own message does not", 1, rows.size());
        assertEquals(NotificationPayloadType.TEST_RESULT.name(), rows.get(0).get("event_code"));
    }

    /**
     * The order's patient boxes (OGC-1506 FR-F1) for the test of one analysis, as
     * Enter Order stores them.
     */
    private void patientBoxes(String analysisId, boolean sms, boolean email) {
        jdbcTemplate.update("INSERT INTO clinlims.order_patient_message (id, sample_id, test_id, sms, email,"
                + " last_updated) SELECT nextval('clinlims.order_patient_message_seq'), 9301, test_id, ?, ?, now()"
                + " FROM clinlims.analysis WHERE id = ?::numeric", sms, email, analysisId);
    }

    @Test
    public void anOrderWhosePatientAgreedToNothingSendsThePatientNothingWhateverTheEarlierSettings() {
        setUpEmail();
        patientBoxes(GLUCOSE, false, false);
        patientBoxes(CREATININE, false, false);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        assertEquals("Glucose's earlier email box no longer speaks for the patient", 0, noticeRows());
    }

    @Test
    public void aTickedEmailBoxSendsThePatientOneReadyNoticeOnceTheOrderIsReleased() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxes(GLUCOSE, false, false);
        patientBoxes(CREATININE, false, true);

        release(GLUCOSE, CREATININE);
        assertEquals("Urea still awaits validation", 0, noticeRows());
        validateUrea();
        release("9302");

        Map<String, Object> row = onlyNotice();
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, row.get("event_code"));
        assertEquals("PATIENT", row.get("recipient_type"));
        assertEquals(PATIENT_EMAIL, row.get("recipient_email"));
        assertEquals("EMAIL", row.get("channel"));
    }

    @Test
    public void aPatientWithBoxesGetsNoMessagePerTestWhileTheProviderStillDoes() {
        setUpEmail();
        orderedByDrOkot(PROVIDER_EMAIL);
        NotificationPayloadTemplate own = new NotificationPayloadTemplate();
        own.setType(NotificationPayloadType.TEST_RESULT);
        own.setSubjectTemplate("[testName] result");
        own.setMessageTemplate("The [testName] result is [testResult].");
        askForPatientEmail(GLUCOSE, own);
        askForProviderEmail(GLUCOSE);
        analysisNotificationConfigService.getAnalysisNotificationConfigForAnalysisId(GLUCOSE).get()
                .getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                        NotificationPersonType.PROVIDER)
                .setPayloadTemplate(own);
        patientBoxes(GLUCOSE, false, true);

        release(GLUCOSE);

        assertEquals("No result reaches the patient without Include the result", 1, noticeRows());
        List<Map<String, Object>> rows = providerRows();
        assertEquals(1, rows.size());
        assertEquals(NotificationPayloadType.TEST_RESULT.name(), rows.get(0).get("event_code"));
    }

    /**
     * Enter Order saved order 9301 with the patient messages block before it had a
     * test, so no box row exists.
     */
    private void madeWithTheBoxes() {
        jdbcTemplate.update(
                "INSERT INTO clinlims.order_patient_message_asked (sample_id, last_updated)" + " VALUES (9301, now())");
    }

    @Test
    public void anOrderMadeWithTheBoxesBeforeItHadATestSendsThePatientNothingTheTestsSettingsAsk() {
        setUpEmail();
        madeWithTheBoxes();
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        assertEquals("Glucose's earlier email box does not speak for a patient nobody asked", 0, noticeRows());
    }

    @Test
    public void anOrderMadeWithTheBoxesSendsThePatientNoMessagePerTest() {
        setUpEmail();
        madeWithTheBoxes();
        NotificationPayloadTemplate own = new NotificationPayloadTemplate();
        own.setType(NotificationPayloadType.TEST_RESULT);
        own.setSubjectTemplate("[testName] result");
        own.setMessageTemplate("The [testName] result is [testResult].");
        askForPatientEmail(GLUCOSE, own);

        release(GLUCOSE);

        assertEquals(0, noticeRows());
    }

    @Test
    public void aTickedBoxSendsTheShippedNoticeWhenTheLabTemplateNamesATestOrResult() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        useLabWideTemplate("[testName] result", "Your [testName] result is [testResult].");
        patientBoxes(GLUCOSE, false, true);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        Map<String, Object> row = onlyNotice();
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, row.get("event_code"));
        assertEquals("PATIENT", row.get("recipient_type"));
        assertEquals("Kisumu Lab: your results are ready", row.get("rendered_subject"));
        assertEquals("Kisumu Lab: your results are ready. Please contact your clinician or the laboratory.",
                row.get("rendered_message"));
    }

    /**
     * The patient's boxes for one test with "Include the result" ticked too, as
     * Enter Order stores them (OGC-1506 FR-F3).
     */
    private void patientBoxesWithResult(String analysisId, boolean sms, boolean email) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.order_patient_message (id, sample_id, test_id, sms, email,"
                        + " include_result, last_updated) SELECT nextval('clinlims.order_patient_message_seq'), 9301,"
                        + " test_id, ?, ?, true, now() FROM clinlims.analysis WHERE id = ?::numeric",
                sms, email, analysisId);
    }

    private void labContact(String contact) {
        ensureSiteInformation("delivery.labContact", null);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = 'delivery.labContact'",
                contact);
    }

    private List<Map<String, Object>> patientRows() {
        return jdbcTemplate.queryForList("SELECT l.event_code, l.recipient_email, l.rendered_subject,"
                + " l.rendered_message, c.channel FROM clinlims.notification_log l"
                + " JOIN clinlims.notification_log_channel c ON c.notification_log_id = l.id"
                + " WHERE l.product = 'NOTICE' AND l.recipient_type = 'PATIENT' ORDER BY l.id");
    }

    @Test
    public void includeTheResultSendsThePatientTheResultAtValidationWithoutWaitingForTheOrder() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        labContact("0800 100 200");
        patientBoxesWithResult(GLUCOSE, false, true);

        release(GLUCOSE);

        List<Map<String, Object>> rows = patientRows();
        assertEquals("Urea still awaits validation, so only the result is sent", 1, rows.size());
        assertEquals(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT, rows.get(0).get("event_code"));
        assertEquals(PATIENT_EMAIL, rows.get(0).get("recipient_email"));
        assertEquals("EMAIL", rows.get(0).get("channel"));
        assertEquals("Kisumu Lab: your Glucose result", rows.get(0).get("rendered_subject"));
        assertEquals(
                "Dear Mary,\n\nYour Glucose result from Kisumu Lab is 6.3.\n\n"
                        + "Please contact your clinician or the lab: 0800 100 200.",
                rows.get(0).get("rendered_message"));
    }

    @Test
    public void theResultMessageWritesTheNumberAsTheReportShowsIt() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        jdbcTemplate.update("UPDATE clinlims.result SET reporting_decimal_places = 2 WHERE id = 9301");
        patientBoxesWithResult(GLUCOSE, false, true);

        release(GLUCOSE);

        List<Map<String, Object>> rows = patientRows();
        assertEquals(1, rows.size());
        assertTrue(
                "6.3 at two reporting places reads 6.30, as on the patient report: "
                        + rows.get(0).get("rendered_message"),
                String.valueOf(rows.get(0).get("rendered_message"))
                        .contains("Your Glucose result from Kisumu Lab is 6.30."));
    }

    @Test
    public void everyTickedTestSendingItsResultMeansNoReadyNotice() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        patientBoxesWithResult(CREATININE, false, true);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        List<Map<String, Object>> rows = patientRows();
        assertEquals(2, rows.size());
        assertEquals(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT, rows.get(0).get("event_code"));
        assertEquals(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT, rows.get(1).get("event_code"));
    }

    @Test
    public void aTickedTestWithoutTheResultStillBringsTheReadyNotice() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        patientBoxes(CREATININE, false, true);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        List<String> events = patientRows().stream().map(row -> (String) row.get("event_code")).toList();
        assertEquals(List.of(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT,
                TestNotificationServiceImpl.READY_NOTICE_EVENT), events);
    }

    @Test
    public void aTickedResultThatWasNeverSentStillBringsTheReadyNotice() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        validateUrea();

        service.notifyOrdersSettled(List.of("9302"));

        List<String> events = patientRows().stream().map(row -> (String) row.get("event_code")).toList();
        assertEquals("Glucose was released outside result validation, so its result never went out",
                List.of(TestNotificationServiceImpl.READY_NOTICE_EVENT), events);
    }

    @Test
    public void includeTickedAfterTheReleaseStillBringsTheReadyNotice() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxes(GLUCOSE, false, true);
        release(GLUCOSE);
        jdbcTemplate.update("UPDATE clinlims.order_patient_message SET include_result = true WHERE sample_id = 9301");
        validateUrea();

        release("9302");

        List<String> events = patientRows().stream().map(row -> (String) row.get("event_code")).toList();
        assertEquals(List.of(TestNotificationServiceImpl.READY_NOTICE_EVENT), events);
    }

    @Test
    public void aResultSentAgainAfterACorrectionSaysItWasCorrected() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        labContact("0800 100 200");
        patientBoxesWithResult(GLUCOSE, false, true);
        release(GLUCOSE);

        jdbcTemplate.update("UPDATE clinlims.result SET value = '7.1' WHERE id = 9301");
        release(GLUCOSE);

        List<Map<String, Object>> rows = patientRows();
        assertEquals(2, rows.size());
        assertEquals("Kisumu Lab: your Glucose result", rows.get(0).get("rendered_subject"));
        assertEquals(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT, rows.get(1).get("event_code"));
        assertEquals("Kisumu Lab: your corrected Glucose result", rows.get(1).get("rendered_subject"));
        assertEquals(
                "Dear Mary,\n\nYour Glucose result from Kisumu Lab has been corrected. It is now 7.1."
                        + " This replaces the result sent to you before.\n\n"
                        + "Please contact your clinician or the lab: 0800 100 200.",
                rows.get(1).get("rendered_message"));
    }

    /**
     * A second Glucose of the order, released, on Urea's tube: the same test on two
     * samples.
     */
    private String secondGlucoseOnTube9302(String value) {
        jdbcTemplate.update("INSERT INTO clinlims.analysis (id, test_sect_id, sampitem_id, test_id, status_id,"
                + " analysis_type, is_reportable, released_date, lastupdated)"
                + " VALUES (9396, 9301, 9302, 9301, 6, 'MANUAL', 'Y', now(), now())");
        jdbcTemplate.update("INSERT INTO clinlims.result (id, analysis_id, value, result_type,"
                + " reporting_decimal_places, is_reportable, lastupdated) VALUES (9396, 9396, ?, 'N', 1, 'Y', now())",
                value);
        return "9396";
    }

    @Test
    public void theSameTestOnASecondSampleSendsItsOwnResultNotACorrection() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        patientBoxesWithResult(GLUCOSE, false, true);
        String second = secondGlucoseOnTube9302("7.4");

        release(GLUCOSE);
        release(second);

        List<Map<String, Object>> rows = patientRows();
        assertEquals(2, rows.size());
        assertEquals("Kisumu Lab: your Glucose result", rows.get(1).get("rendered_subject"));
        assertTrue(String.valueOf(rows.get(1).get("rendered_message")), String
                .valueOf(rows.get(1).get("rendered_message")).contains("Your Glucose result from Kisumu Lab is 7.4."));
    }

    @Test
    public void aSecondSampleOfTheSameTestWhoseResultWasNotSentStillBringsTheReadyNotice() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        String second = secondGlucoseOnTube9302("7.4");
        release(GLUCOSE);
        validateUrea();

        service.notifyOrdersSettled(List.of(second, "9302"));

        List<String> events = patientRows().stream().map(row -> (String) row.get("event_code")).toList();
        assertEquals("Only the first Glucose result went out", List.of(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT,
                TestNotificationServiceImpl.READY_NOTICE_EVENT), events);
    }

    @Test
    public void aResultSkippedForLackOfAnAddressIsNotACorrectionWhenItGoesOutLater() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        jdbcTemplate.update("UPDATE clinlims.person SET email = NULL WHERE id = 9301");
        patientBoxesWithResult(GLUCOSE, false, true);
        release(GLUCOSE);

        jdbcTemplate.update("UPDATE clinlims.person SET email = ? WHERE id = 9301", PATIENT_EMAIL);
        release(GLUCOSE);

        List<Map<String, Object>> rows = patientRows();
        assertEquals("Kisumu Lab: your Glucose result", rows.get(rows.size() - 1).get("rendered_subject"));
        assertEquals(PATIENT_EMAIL, rows.get(rows.size() - 1).get("recipient_email"));
    }

    @Test
    public void aReadyNoticeOnlyTestSendsNoResultWhateverTheOrderStored() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        Mockito.when(testNotificationConfigService.getPatientMessages(GLUCOSE)).thenReturn(PatientMessages.NOTICE_ONLY);
        patientBoxesWithResult(GLUCOSE, false, true);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        List<String> events = patientRows().stream().map(row -> (String) row.get("event_code")).toList();
        assertEquals("The lab sends this test to patients as a ready notice only",
                List.of(TestNotificationServiceImpl.READY_NOTICE_EVENT), events);
    }

    @Test
    public void includeTheResultWithNoTickedBoxSendsNothing() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, false);
        validateUrea();

        release(GLUCOSE, CREATININE, "9302");

        assertEquals(0, noticeRows());
    }

    /**
     * An alert rule on Glucose that fires on every result, alerts the officer and
     * sends the patient the instruction given on the channels given (OGC-1506
     * FR-E2).
     */
    private TestAlertRule glucoseRule(String name, boolean sms, boolean email, String instruction) {
        TestAlertRule rule = new TestAlertRule();
        rule.setTestId(GLUCOSE_TEST);
        rule.setName(name);
        rule.setTriggerType("ALL");
        rule.setEnabled(true);
        rule.setNotifySms(sms);
        rule.setNotifyEmail(email);
        rule.setNotifyCustomEmail("officer@example.org");
        rule.setNotifyPatient(true);
        rule.setPatientInstruction(instruction);
        rule.setSysUserId(ADMIN);
        alertRuleService.insert(rule);
        return rule;
    }

    /**
     * The release as the application runs it: the alert rules' messages and the
     * test's own notices both answer the one event, in the order given, and the
     * alert rules ask this service which channels carry the result.
     */
    private void releaseWithAlerts(boolean alertsFirst, String analysisId) {
        Mockito.when(contextNotificationService.patientResultChannels(Mockito.anyString()))
                .thenAnswer(call -> service.patientResultChannels(call.getArgument(0)));
        ResultsValidatedEvent event = new ResultsValidatedEvent(Set.of(SAMPLE), Set.of(Long.valueOf(analysisId)));
        if (alertsFirst) {
            alertEvaluationService.dispatchFinalized(event);
            service.notifyReleased(event);
        } else {
            service.notifyReleased(event);
            alertEvaluationService.dispatchFinalized(event);
        }
    }

    /** Every message to the patient, alerts included, oldest first. */
    private List<Map<String, Object>> everyPatientMessage() {
        return jdbcTemplate.queryForList("SELECT l.product, l.event_code, l.rule_name, l.rendered_subject,"
                + " l.rendered_message, c.channel, c.status FROM clinlims.notification_log l"
                + " JOIN clinlims.notification_log_channel c ON c.notification_log_id = l.id"
                + " WHERE l.recipient_type = 'PATIENT' ORDER BY l.id");
    }

    private void resultAndInstructionOnEmail() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        labContact("0800 100 200");
        patientBoxesWithResult(GLUCOSE, false, true);
        glucoseRule(RULE, false, true, INSTRUCTION);
    }

    private static final String RESULT_WITH_INSTRUCTION = "Dear Mary,\n\nYour Glucose result from Kisumu Lab is 6.3.\n\n"
            + INSTRUCTION + "\n\nQuestions: 0800 100 200";

    /**
     * OGC-1506 FR-F6: an alert rule's instruction to the patient on a result the
     * order asked to send replaces the result message: the patient gets one email,
     * carrying both, under the rule's name. The officer is still alerted.
     */
    @Test
    public void anInstructionOnAResultTheOrderSendsGoesInsideTheResultMessage() {
        resultAndInstructionOnEmail();

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals("one message, not two: " + rows, 1, rows.size());
        assertEquals("NOTICE", rows.get(0).get("product"));
        assertEquals(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT, rows.get(0).get("event_code"));
        assertEquals(RULE, rows.get(0).get("rule_name"));
        assertEquals("EMAIL", rows.get(0).get("channel"));
        assertEquals("Kisumu Lab: your Glucose result", rows.get(0).get("rendered_subject"));
        assertEquals(RESULT_WITH_INSTRUCTION, rows.get(0).get("rendered_message"));
        assertEquals(List.of("officer@example.org"), jdbcTemplate.queryForList(
                "SELECT recipient_email FROM clinlims.notification_log" + " WHERE product = 'ALERT' AND rule_name = ?",
                String.class, RULE));
    }

    @Test
    public void theOneMessageDoesNotDependOnWhichSideOfTheReleaseRunsFirst() {
        resultAndInstructionOnEmail();

        releaseWithAlerts(false, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals("one message, not two: " + rows, 1, rows.size());
        assertEquals(RESULT_WITH_INSTRUCTION, rows.get(0).get("rendered_message"));
    }

    @Test
    public void anInstructionOnAnotherChannelLeavesTheResultMessageAsItWas() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        glucoseRule(RULE, true, false, INSTRUCTION);

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 2, rows.size());
        Map<String, Object> result = rows.stream().filter(row -> "NOTICE".equals(row.get("product"))).findFirst()
                .orElseThrow();
        assertEquals("EMAIL", result.get("channel"));
        assertEquals(null, result.get("rule_name"));
        assertFalse(String.valueOf(result.get("rendered_message")).contains(INSTRUCTION));
        Map<String, Object> instruction = rows.stream().filter(row -> "ALERT".equals(row.get("product"))).findFirst()
                .orElseThrow();
        assertEquals("the rule still texts its instruction", "SMS", instruction.get("channel"));
    }

    @Test
    public void anInstructionWithoutIncludeTheResultStillGoesAloneFromTheRule() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxes(GLUCOSE, false, true);
        glucoseRule(RULE, false, true, INSTRUCTION);

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 1, rows.size());
        assertEquals("ALERT", rows.get(0).get("product"));
        assertTrue(String.valueOf(rows.get(0).get("rendered_message")).contains(INSTRUCTION));
        assertFalse("no result went to a patient who did not ask for it",
                String.valueOf(rows.get(0).get("rendered_message")).contains("6.3"));
    }

    @Test
    public void aReadyNoticeOnlyTestKeepsTheInstructionApartFromAnyResult() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        Mockito.when(testNotificationConfigService.getPatientMessages(GLUCOSE)).thenReturn(PatientMessages.NOTICE_ONLY);
        patientBoxesWithResult(GLUCOSE, false, true);
        glucoseRule(RULE, false, true, INSTRUCTION);

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 1, rows.size());
        assertEquals("ALERT", rows.get(0).get("product"));
        assertFalse(String.valueOf(rows.get(0).get("rendered_message")).contains("6.3"));
    }

    @Test
    public void aRuleTheResultDoesNotMatchLeavesTheResultMessageAsItWas() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        TestAlertRule rule = glucoseRule(RULE, false, true, INSTRUCTION);
        rule.setTriggerType("SPECIFIC_VALUE");
        rule.setTriggerValue("9.9");
        alertRuleService.update(rule);

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 1, rows.size());
        assertEquals(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT, rows.get(0).get("event_code"));
        assertEquals(null, rows.get(0).get("rule_name"));
        assertFalse(String.valueOf(rows.get(0).get("rendered_message")).contains(INSTRUCTION));
    }

    @Test
    public void aRuleTurnedOffLeavesTheResultMessageAsItWas() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        TestAlertRule rule = glucoseRule(RULE, false, true, INSTRUCTION);
        rule.setEnabled(false);
        alertRuleService.update(rule);

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 1, rows.size());
        assertEquals(null, rows.get(0).get("rule_name"));
        assertFalse(String.valueOf(rows.get(0).get("rendered_message")).contains(INSTRUCTION));
    }

    /**
     * A rule saved before rules had an instruction keeps its Skipped row for the
     * patient, which says why, beside the plain result message.
     */
    @Test
    public void aRuleWithNoInstructionLeavesTheResultMessageAndItsSkippedRow() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        glucoseRule(RULE, false, true, null);

        releaseWithAlerts(true, GLUCOSE);

        List<String> rows = everyPatientMessage().stream()
                .map(row -> row.get("product") + "|" + row.get("rule_name") + "|" + row.get("status")).sorted()
                .toList();
        assertEquals(List.of("ALERT|" + RULE + "|SKIPPED", "NOTICE|null|QUEUED"), rows);
    }

    @Test
    public void twoRulesShareTheOneMessageInTheirOrder() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        glucoseRule("PatientResultIT B", false, true, "Call 1800 200.");
        glucoseRule("PatientResultIT A", false, true, "Stay at home.");

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 1, rows.size());
        assertEquals("PatientResultIT A, PatientResultIT B", rows.get(0).get("rule_name"));
        assertTrue(String.valueOf(rows.get(0).get("rendered_message")),
                String.valueOf(rows.get(0).get("rendered_message")).contains("\n\nStay at home. Call 1800 200."));
    }

    @Test
    public void aCorrectedResultCarriesTheInstructionInTheCorrectedText() {
        resultAndInstructionOnEmail();
        releaseWithAlerts(true, GLUCOSE);

        jdbcTemplate.update("UPDATE clinlims.result SET value = '7.1' WHERE id = 9301");
        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 2, rows.size());
        assertEquals("Kisumu Lab: your corrected Glucose result", rows.get(1).get("rendered_subject"));
        assertEquals("Dear Mary,\n\nYour Glucose result from Kisumu Lab has been corrected. It is now 7.1."
                + " This replaces the result sent to you before.\n\n" + INSTRUCTION + "\n\nQuestions: 0800 100 200",
                rows.get(1).get("rendered_message"));
        assertEquals(RULE, rows.get(1).get("rule_name"));
    }

    /** Text messages on, through the BMP gateway, and Mary's phone on file. */
    private void textMessagesOn() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.PATIENT_RESULTS_BMP_SMS_ENABLED, "true");
        jdbcTemplate.update("UPDATE clinlims.person SET primary_phone = '0772 100 200' WHERE id = 9301");
    }

    /** An instruction of the most characters a rule takes, 500. */
    private static String longInstruction(String tag) {
        return (tag + ": please rest at home, drink plenty of water and call 1800 200 if you feel worse. ").repeat(10)
                .substring(0, 499) + ".";
    }

    /**
     * Review of #5944: four instructions of 500 characters do not fit one text
     * message with the result. The text carries them in the rules' order while they
     * fit, the rule whose instruction does not fit texts it on its own, and the
     * email, which has room, carries all four.
     */
    @Test
    public void instructionsThatDoNotFitTheTextMessageGoAloneFromTheirRules() {
        setUpEmail();
        textMessagesOn();
        Mockito.reset(analysisNotificationConfigService);
        ConfigurationProperties.getInstance().setPropertyValue(Property.SiteName, "Kisumu Lab");
        patientBoxesWithResult(GLUCOSE, true, true);
        List<String> instructions = List.of(longInstruction("First"), longInstruction("Second"),
                longInstruction("Third"), longInstruction("Fourth"));
        for (int i = 0; i < instructions.size(); i++) {
            glucoseRule(RULE + " " + (i + 1), true, true, instructions.get(i));
        }

        releaseWithAlerts(false, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 3, rows.size());
        Map<String, Object> email = onlyRow(rows, "NOTICE", "EMAIL");
        assertEquals(RULE + " 1, " + RULE + " 2, " + RULE + " 3, " + RULE + " 4", email.get("rule_name"));
        String body = String.valueOf(email.get("rendered_message"));
        instructions.forEach(instruction -> assertTrue(body, body.contains(instruction)));
        Map<String, Object> text = onlyRow(rows, "NOTICE", "SMS");
        String sent = String.valueOf(text.get("rendered_message"));
        assertTrue(sent.length() + " characters", sent.length() <= TestNotificationServiceImpl.SMS_LENGTH);
        assertEquals("Kisumu Lab: Mary, your Glucose result is 6.3. " + String.join(" ", instructions.subList(0, 3)),
                sent);
        assertEquals(RULE + " 1, " + RULE + " 2, " + RULE + " 3", text.get("rule_name"));
        Map<String, Object> alone = onlyRow(rows, "ALERT", "SMS");
        assertEquals(RULE + " 4", alone.get("rule_name"));
        assertTrue(String.valueOf(alone.get("rendered_message")).contains(instructions.get(3)));
    }

    private static Map<String, Object> onlyRow(List<Map<String, Object>> rows, String product, String channel) {
        List<Map<String, Object>> matching = rows.stream()
                .filter(row -> product.equals(row.get("product")) && channel.equals(row.get("channel"))).toList();
        assertEquals(product + " by " + channel + " in " + rows, 1, matching.size());
        return matching.get(0);
    }

    /**
     * The alert rules' evaluation as the context has it, with the reading of the
     * instructions replaced as given; sending them still goes to the real one.
     */
    private TestAlertEvaluationService rulesThatCannotBeRead() {
        TestAlertEvaluationService standIn = Mockito.mock(TestAlertEvaluationService.class,
                AdditionalAnswers.delegatesTo(alertEvaluationService));
        Mockito.doReturn(Optional.empty()).when(standIn).patientInstructions(GLUCOSE);
        ReflectionTestUtils.setField(service, "alertEvaluationService", standIn);
        return standIn;
    }

    /**
     * Review of #5944: when the instructions cannot be read, the result goes out as
     * it is and the rule, which left the patient to the result message, sends its
     * instruction on its own.
     */
    @Test
    public void whenTheInstructionsCannotBeReadTheRuleSendsItsOwnAfterTheResult() {
        resultAndInstructionOnEmail();
        rulesThatCannotBeRead();

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 2, rows.size());
        Map<String, Object> result = onlyRow(rows, "NOTICE", "EMAIL");
        assertEquals(null, result.get("rule_name"));
        assertFalse(String.valueOf(result.get("rendered_message")).contains(INSTRUCTION));
        Map<String, Object> alone = onlyRow(rows, "ALERT", "EMAIL");
        assertEquals(RULE, alone.get("rule_name"));
        assertTrue(String.valueOf(alone.get("rendered_message")).contains(INSTRUCTION));
    }

    /**
     * A release whose transaction fails before the result message is queued sends
     * the patient no result, so the rule, which left the patient to it, sends its
     * instruction on its own.
     */
    @Test
    public void aReleaseThatFailsBeforeTheResultMessageLeavesTheInstructionToTheRule() {
        resultAndInstructionOnEmail();
        OrderPatientMessageService standIn = Mockito.mock(OrderPatientMessageService.class,
                AdditionalAnswers.delegatesTo(orderPatientMessageService));
        Mockito.doThrow(new IllegalStateException("the order could not be read"))
                .doAnswer(AdditionalAnswers.delegatesTo(orderPatientMessageService)).when(standIn)
                .followsBoxes(Mockito.anyString());
        ReflectionTestUtils.setField(service, "orderPatientMessageService", standIn);

        releaseWithAlerts(false, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals(rows.toString(), 1, rows.size());
        Map<String, Object> alone = onlyRow(rows, "ALERT", "EMAIL");
        assertEquals(RULE, alone.get("rule_name"));
        assertTrue(String.valueOf(alone.get("rendered_message")).contains(INSTRUCTION));
    }

    /**
     * The queue keeps a result message once it is queued, even when the release's
     * transaction then fails, so the instruction it carries is not sent again.
     */
    @Test
    public void aReleaseThatFailsAfterTheResultMessageDoesNotSendItsInstructionAgain() {
        resultAndInstructionOnEmail();
        Mockito.when(analysisNotificationConfigService.getAnalysisNotificationConfigForAnalysisId(GLUCOSE))
                .thenThrow(new IllegalStateException("the test's settings could not be read"));

        releaseWithAlerts(true, GLUCOSE);

        List<Map<String, Object>> rows = everyPatientMessage();
        assertEquals("one message, not two: " + rows, 1, rows.size());
        assertEquals(RESULT_WITH_INSTRUCTION, onlyRow(rows, "NOTICE", "EMAIL").get("rendered_message"));
    }

    /**
     * A stand-in answer that fails the way a database error does inside a service:
     * it rolls back the transaction it joined, then throws.
     */
    private org.mockito.stubbing.Answer<Object> failsRollingBackItsTransaction(String why) {
        return call -> new TransactionTemplate(transactionManager).execute(status -> {
            throw new IllegalStateException(why);
        });
    }

    /**
     * Review of #5944: when a release fails before its result message and the
     * channels then cannot be read either, the release still sends its other tests'
     * results and the order's ready notice.
     */
    @Test
    public void aReleaseWhoseChannelsCannotBeReadAfterAFailureStillSendsTheRest() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, false, true);
        patientBoxesWithResult(CREATININE, false, true);
        validateUrea();
        OrderPatientMessageService standIn = Mockito.mock(OrderPatientMessageService.class,
                AdditionalAnswers.delegatesTo(orderPatientMessageService));
        Mockito.doThrow(new IllegalStateException("the order could not be read"))
                .doAnswer(failsRollingBackItsTransaction("the order could not be read again"))
                .doAnswer(AdditionalAnswers.delegatesTo(orderPatientMessageService)).when(standIn)
                .followsBoxes(Mockito.anyString());
        ReflectionTestUtils.setField(service, "orderPatientMessageService", standIn);

        release(GLUCOSE, CREATININE);

        assertEquals("the test that failed sent nothing, the other its result, and the order is ready",
                Set.of(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT,
                        TestNotificationServiceImpl.READY_NOTICE_EVENT),
                patientRows().stream().map(row -> (String) row.get("event_code")).collect(Collectors.toSet()));
        assertEquals(2, patientRows().size());
    }

    /**
     * Review of #5944: a read of the instructions that rolls back its own
     * transaction does not take the release's record of the sent result with it, so
     * the patient, who has every result, gets no ready notice, and the rule still
     * sends its instruction on its own.
     */
    @Test
    public void aFailedReadOfTheInstructionsKeepsTheRecordOfTheSentResult() {
        resultAndInstructionOnEmail();
        patientBoxesWithResult(CREATININE, false, true);
        validateUrea();
        TestAlertEvaluationService standIn = Mockito.mock(TestAlertEvaluationService.class,
                AdditionalAnswers.delegatesTo(alertEvaluationService));
        Mockito.doAnswer(call -> alertEvaluationService.patientInstructions("not an analysis id")).when(standIn)
                .patientInstructions(GLUCOSE);
        ReflectionTestUtils.setField(service, "alertEvaluationService", standIn);

        release(GLUCOSE, CREATININE, "9302");

        assertEquals("every result went out, so no ready notice",
                List.of(TestNotificationServiceImpl.RESULT_MESSAGE_EVENT,
                        TestNotificationServiceImpl.RESULT_MESSAGE_EVENT),
                patientRows().stream().map(row -> (String) row.get("event_code")).toList());
        assertTrue(orderPatientMessageService.resultChannelsSent(String.valueOf(SAMPLE)).get(GLUCOSE)
                .contains(OrderPatientMessageEvent.Channel.EMAIL));
        Map<String, Object> alone = onlyRow(everyPatientMessage(), "ALERT", "EMAIL");
        assertEquals(RULE, alone.get("rule_name"));
        assertTrue(String.valueOf(alone.get("rendered_message")).contains(INSTRUCTION));
    }

    /**
     * The channels the alert rules ask about: a ticked box with "Include the
     * result", for a test that is not a ready notice only, on a channel that is set
     * up.
     */
    @Test
    public void theResultGoesOnTheTickedChannelsThatAreSetUp() {
        Mockito.reset(analysisNotificationConfigService);
        patientBoxesWithResult(GLUCOSE, true, true);
        assertEquals("no channel is set up yet", Set.of(), service.patientResultChannels(GLUCOSE));

        setUpEmail();
        assertEquals(Set.of(NotificationChannel.EMAIL), service.patientResultChannels(GLUCOSE));
        assertEquals("Creatinine has no box", Set.of(), service.patientResultChannels(CREATININE));
        assertEquals("no such analysis", Set.of(), service.patientResultChannels("999999"));
    }

    @Test
    public void ruleNamesThatDoNotFitTheLogAreCutShort() {
        String name = "R".repeat(100);

        String names = TestNotificationServiceImpl.ruleNames(List.of(name, name, name));

        assertEquals(255, names.length());
        assertTrue(names, names.endsWith("\u2026"));
        assertEquals("A, B", TestNotificationServiceImpl.ruleNames(List.of("A", "B")));
        assertEquals(null, TestNotificationServiceImpl.ruleNames(List.of()));
    }

    @Test
    public void noResultChannelWithoutIncludeTheResult() {
        setUpEmail();
        Mockito.reset(analysisNotificationConfigService);
        patientBoxes(GLUCOSE, false, true);

        assertEquals(Set.of(), service.patientResultChannels(GLUCOSE));
    }

    private void moveUreaTo(AnalysisStatus status) {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = ? WHERE id = 9302",
                Integer.valueOf(statusService.getStatusID(status)));
    }

    @Test
    public void anOrderWhoseLastOpenTestIsCanceledGetsItsReadyNotice() {
        setUpEmail();
        release(GLUCOSE);
        assertEquals(0, noticeRows());

        moveUreaTo(AnalysisStatus.Canceled);
        service.notifyOrdersSettled(List.of("9302"));

        Map<String, Object> row = onlyNotice();
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, row.get("event_code"));
        assertEquals(PATIENT_EMAIL, row.get("recipient_email"));
    }

    @Test
    public void anOrderWhoseLastOpenTestIsRejectedGetsItsReadyNotice() {
        setUpEmail();
        release(GLUCOSE);

        moveUreaTo(AnalysisStatus.SampleRejected);
        service.notifyOrdersSettled(List.of("9302"));

        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, onlyNotice().get("event_code"));
    }

    @Test
    public void anOrderCompletedByAReleaseOutsideResultValidationGetsItsReadyNotice() {
        setUpEmail();

        validateUrea();
        service.notifyOrdersSettled(List.of("9302"));

        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, onlyNotice().get("event_code"));
    }

    @Test
    public void settlingATestWhileAnotherIsStillOpenQueuesNothing() {
        setUpEmail();

        service.notifyOrdersSettled(List.of(GLUCOSE));

        assertEquals("Urea still awaits validation", 0, noticeRows());
    }

    @Test
    public void aReleaseAndACancelThatBothSeeTheOrderCompleteQueueOneNotice() {
        setUpEmail();
        moveUreaTo(AnalysisStatus.Canceled);

        release(GLUCOSE);
        service.notifyOrdersSettled(List.of("9302", GLUCOSE));

        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, onlyNotice().get("event_code"));
    }

    @Test
    public void aRetestedTestHoldsTheNoticeUntilItsRepeatIsReleased() {
        setUpEmail();
        release(GLUCOSE);
        CancelTestForm form = new CancelTestForm();
        form.setAnalysisId("9302");
        form.setSampleItemId("9302");

        String repeat = sampleManagementService.retest(form, ADMIN).getAnalysisId();
        service.notifyOrdersSettled(List.of("9302"));
        assertEquals("the repeat is still to be done", 0, noticeRows());

        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id = ?", Integer.valueOf(repeat));
        release(repeat);

        Map<String, Object> row = onlyNotice();
        assertEquals(TestNotificationServiceImpl.READY_NOTICE_EVENT, row.get("event_code"));
        assertEquals(PATIENT_EMAIL, row.get("recipient_email"));
    }
}
