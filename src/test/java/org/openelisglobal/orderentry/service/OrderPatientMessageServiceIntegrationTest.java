package org.openelisglobal.orderentry.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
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
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.audittrail.action.workers.AuditTrailItem;
import org.openelisglobal.audittrail.action.workers.AuditTrailViewWorker;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.notification.service.AnalysisNotificationConfigService;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.AnalysisNotificationConfig;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationMethod;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationNature;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationPersonType;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.orderentry.form.PatientMessageChoice;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent.Channel;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * OGC-1506 FR-F1: the patient's agreement to messages, per test of an order.
 * Order OPM0000000001 requests test 987710 and has an analysis of test 987711;
 * test 987712 is not on it.
 */
public class OrderPatientMessageServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String SAMPLE_ID = "987710";
    private static final String LAB_NUMBER = "OPM0000000001";
    private static final String REQUESTED = "987710";
    private static final String ANALYZED = "987711";
    private static final String NOT_ON_ORDER = "987712";
    private static final String FIRST_ANALYSIS = "987710";
    private static final String USER = "1";

    @Autowired
    private OrderPatientMessageService service;

    @Autowired
    private AnalysisNotificationConfigService analysisNotificationConfigService;

    @Autowired
    private TestNotificationConfigService testNotificationConfigService;

    /**
     * Fixtures of other classes replace the sample types, so the order's own is
     * inserted here rather than read from the seed rows.
     */
    @Before
    public void loadOrder() throws Exception {
        cleanRows();
        jdbcTemplate.update("INSERT INTO clinlims.localization (id, description, lastupdated)"
                + " VALUES (987710, 'OPM Serum', NOW()) ON CONFLICT (id) DO NOTHING");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, is_active, sort_order,"
                + " name_localization_id, lastupdated) VALUES (987710, 'OPM Serum', 'H', true, 987710, 987710, NOW())"
                + " ON CONFLICT (id) DO NOTHING");
        executeDataSetWithStateManagement("testdata/order-patient-messages.xml");
        Mockito.reset(analysisNotificationConfigService, testNotificationConfigService);
    }

    @After
    public void cleanUp() {
        Mockito.reset(analysisNotificationConfigService, testNotificationConfigService);
        cleanRows();
    }

    private void cleanRows() {
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_result_sent WHERE analysis_id IN (987710, 987711)");
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE id = 987711");
        jdbcTemplate.update("DELETE FROM clinlims.sample_item WHERE id = 987711");
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_message_event WHERE sample_id = 987710");
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_message WHERE sample_id = 987710");
        jdbcTemplate.update("DELETE FROM clinlims.order_patient_message_asked WHERE sample_id = 987710");
    }

    private static TestNotificationConfig emailsThePatient() {
        TestNotificationConfig laboratory = new TestNotificationConfig();
        laboratory.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                NotificationPersonType.PATIENT).setActive(true);
        return laboratory;
    }

    @Test
    public void anOrderSavedWithTheBlockBeforeItHadATestFollowsItsEmptyBoxes() {
        Mockito.when(testNotificationConfigService.getTestNotificationConfigForTestId(REQUESTED))
                .thenReturn(Optional.of(emailsThePatient()));
        Mockito.when(testNotificationConfigService.getTestNotificationConfigForTestId(ANALYZED))
                .thenReturn(Optional.of(emailsThePatient()));

        service.saveChoices(SAMPLE_ID, List.of(), USER);

        assertTrue(rows().isEmpty());
        assertEquals("1",
                jdbcTemplate.queryForObject(
                        "SELECT sys_user_id::text FROM clinlims.order_patient_message_asked WHERE sample_id = 987710",
                        String.class));
        assertTrue(service.followsBoxes(SAMPLE_ID));
        assertTrue("A test's laboratory setting does not tick a box nobody ticked",
                service.choicesFor(SAMPLE_ID).isEmpty());
    }

    @Test
    public void anOrderSavedWithoutTheBlockStillFollowsTheEarlierSettings() {
        service.saveChoices(SAMPLE_ID, null, USER);

        assertFalse(service.followsBoxes(SAMPLE_ID));
        assertEquals(Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "SELECT count(*)::int FROM clinlims.order_patient_message_asked WHERE sample_id = 987710",
                        Integer.class));
    }

    @Test
    public void aSecondSaveKeepsOneMark() {
        service.saveChoices(SAMPLE_ID, List.of(), USER);

        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false)), USER);

        assertEquals(Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "SELECT count(*)::int FROM clinlims.order_patient_message_asked WHERE sample_id = 987710",
                        Integer.class));
        assertEquals(1, service.choicesFor(SAMPLE_ID).size());
    }

    @Test
    public void theTestsAwaitingCollectionAreTheRequestedOnesWithNoAnalysis() {
        List<IdValuePair> awaiting = service.testsAwaitingCollection(SAMPLE_ID);

        assertEquals(1, awaiting.size());
        assertEquals(REQUESTED, awaiting.get(0).getId());
        assertEquals("OPM Requested Test", awaiting.get(0).getValue());
    }

    private static PatientMessageChoice choice(String testId, boolean sms, boolean email) {
        return new PatientMessageChoice(testId, null, sms, email);
    }

    private List<Map<String, Object>> rows() {
        return jdbcTemplate.queryForList("SELECT test_id::text AS test_id, sms, email, sys_user_id::text AS user_id"
                + " FROM clinlims.order_patient_message WHERE sample_id = 987710 ORDER BY test_id");
    }

    private List<String> events() {
        return jdbcTemplate.queryForList(
                "SELECT test_id::text || ' ' || channel || ' ' || CASE WHEN ticked THEN 'ticked'"
                        + " ELSE 'unticked' END || ' by ' || COALESCE(sys_user_id::text, '-')"
                        + " FROM clinlims.order_patient_message_event WHERE sample_id = 987710 ORDER BY id",
                String.class);
    }

    @Test
    public void aFirstSaveStoresEveryListedTestAndRecordsOnlyTheTicks() {
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false), choice(ANALYZED, false, false)), USER);

        List<Map<String, Object>> rows = rows();
        assertEquals(2, rows.size());
        assertEquals(REQUESTED, rows.get(0).get("test_id"));
        assertEquals(true, rows.get(0).get("sms"));
        assertEquals(false, rows.get(0).get("email"));
        assertEquals(USER, rows.get(0).get("user_id"));
        assertEquals("A test the patient agreed to nothing for is recorded too", ANALYZED, rows.get(1).get("test_id"));
        assertEquals(false, rows.get(1).get("sms"));
        assertEquals(false, rows.get(1).get("email"));
        assertEquals(List.of(REQUESTED + " SMS ticked by 1"), events());
    }

    @Test
    public void aLaterSaveRecordsOnlyTheBoxesThatChanged() {
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false), choice(ANALYZED, false, true)), USER);

        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, false, true), choice(ANALYZED, false, true)), USER);

        assertEquals(List.of(REQUESTED + " SMS ticked by 1", ANALYZED + " EMAIL ticked by 1",
                REQUESTED + " SMS unticked by 1", REQUESTED + " EMAIL ticked by 1"), events());
        Map<String, Object> requested = rows().get(0);
        assertEquals(false, requested.get("sms"));
        assertEquals(true, requested.get("email"));
    }

    @Test
    public void aSaveWithNoChoicesLeavesTheOrderAsItIs() {
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false)), USER);

        service.saveChoices(SAMPLE_ID, null, USER);
        service.saveChoices(SAMPLE_ID, List.of(choice(ANALYZED, false, false)), USER);

        List<Map<String, Object>> rows = rows();
        assertEquals(2, rows.size());
        assertEquals("A test the save leaves out keeps its tick", true, rows.get(0).get("sms"));
        assertEquals(List.of(REQUESTED + " SMS ticked by 1"), events());
    }

    @Test
    public void aTestNotOnTheOrderOrListedTwiceIsLeftOut() {
        service.saveChoices(SAMPLE_ID, Arrays.asList(choice(NOT_ON_ORDER, true, true), choice(REQUESTED, true, false),
                choice(REQUESTED, false, true), choice("abc", true, true), null), USER);

        List<Map<String, Object>> rows = rows();
        assertEquals(1, rows.size());
        assertEquals(REQUESTED, rows.get(0).get("test_id"));
        assertEquals("The first row for a test listed twice wins", true, rows.get(0).get("sms"));
        assertEquals(false, rows.get(0).get("email"));
    }

    @Test
    public void theOrderReadBackShowsItsChoicesWithTestNames() {
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false), choice(ANALYZED, false, true)), USER);

        Map<String, PatientMessageChoice> read = service.choicesFor(SAMPLE_ID).stream()
                .collect(Collectors.toMap(PatientMessageChoice::getTestId, c -> c));

        assertEquals(2, read.size());
        assertTrue(read.get(REQUESTED).isSms());
        assertFalse(read.get(REQUESTED).isEmail());
        assertEquals("OPM Requested Test", read.get(REQUESTED).getTestName());
        assertTrue(read.get(ANALYZED).isEmail());
        assertEquals(2, service.storedChoices(SAMPLE_ID).size());
    }

    @Test
    public void anOrderSavedBeforeTheBoxesShowsThePatientTicksOfItsAnalysesButStoresNothing() {
        AnalysisNotificationConfig earlier = new AnalysisNotificationConfig();
        Analysis analysis = new Analysis();
        analysis.setId("987710");
        earlier.setAnalysis(analysis);
        earlier.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.SMS,
                NotificationPersonType.PATIENT).setActive(true);
        earlier.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                NotificationPersonType.PROVIDER).setActive(true);
        Mockito.when(analysisNotificationConfigService.getAnalysisNotificationConfigForAnalysisId("987710"))
                .thenReturn(Optional.of(earlier));

        List<PatientMessageChoice> read = service.choicesFor(SAMPLE_ID);

        assertEquals(1, read.size());
        assertEquals(ANALYZED, read.get(0).getTestId());
        assertTrue(read.get(0).isSms());
        assertFalse("A provider box is not the patient's", read.get(0).isEmail());
        assertTrue("Sending still follows the earlier settings", service.storedChoices(SAMPLE_ID).isEmpty());
    }

    @Test
    public void anOrderSavedBeforeTheBoxesShowsWhatTheLaboratorySettingOfEachTestSendsThePatient() {
        TestNotificationConfig requested = new TestNotificationConfig();
        requested.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                NotificationPersonType.PATIENT).setActive(true);
        TestNotificationConfig analyzed = new TestNotificationConfig();
        analyzed.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.SMS,
                NotificationPersonType.PATIENT).setActive(true);
        Mockito.when(testNotificationConfigService.getTestNotificationConfigForTestId(REQUESTED))
                .thenReturn(Optional.of(requested));
        Mockito.when(testNotificationConfigService.getTestNotificationConfigForTestId(ANALYZED))
                .thenReturn(Optional.of(analyzed));

        Map<String, PatientMessageChoice> read = service.choicesFor(SAMPLE_ID).stream()
                .collect(Collectors.toMap(PatientMessageChoice::getTestId, choice -> choice));

        assertTrue("The requested test emails the patient", read.get(REQUESTED).isEmail());
        assertFalse(read.get(REQUESTED).isSms());
        assertTrue("The analysed test texts the patient", read.get(ANALYZED).isSms());
        assertFalse(read.get(ANALYZED).isEmail());
        assertTrue("Sending still follows the earlier settings", service.storedChoices(SAMPLE_ID).isEmpty());
    }

    @Test
    public void anAnalysisOwnBoxesWinOverTheLaboratorySettingOfItsTest() {
        AnalysisNotificationConfig earlier = new AnalysisNotificationConfig();
        Analysis analysis = new Analysis();
        analysis.setId("987710");
        earlier.setAnalysis(analysis);
        Mockito.when(analysisNotificationConfigService.getAnalysisNotificationConfigForAnalysisId("987710"))
                .thenReturn(Optional.of(earlier));
        TestNotificationConfig laboratory = new TestNotificationConfig();
        laboratory.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.SMS,
                NotificationPersonType.PATIENT).setActive(true);
        Mockito.when(testNotificationConfigService.getTestNotificationConfigForTestId(ANALYZED))
                .thenReturn(Optional.of(laboratory));

        PatientMessageChoice read = service.choicesFor(SAMPLE_ID).stream()
                .filter(choice -> ANALYZED.equals(choice.getTestId())).findFirst().orElseThrow();

        assertFalse("The order entry left the patient's boxes empty", read.isSms());
    }

    @Test
    public void theOrderHistoryShowsEachTickAndUntickWithTheUser() {
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false)), USER);
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, false, false)), USER);
        String user = jdbcTemplate.queryForObject(
                "SELECT last_name || ',' || first_name FROM clinlims.system_user WHERE id = 1", String.class);

        List<AuditTrailItem> items = service.auditTrailItems(SAMPLE_ID);

        assertEquals(2, items.size());
        assertEquals("ticked", items.get(0).getAttribute());
        assertEquals("unticked", items.get(1).getAttribute());
        assertEquals("SMS", items.get(0).getNewValue());
        assertEquals("SMS", items.get(1).getNewValue());
        assertEquals("Patient messages", items.get(0).getItem());
        assertEquals("OPM Requested Test", items.get(0).getIdentifier());
        assertEquals(user, items.get(0).getUser());
        assertTrue(items.get(0).getTimeStamp() != null && !items.get(0).getTime().isEmpty());
    }

    @Test
    public void theOrderAuditTrailIncludesTheTicks() {
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, false, true)), USER);
        AuditTrailViewWorker worker = webApplicationContext.getBean(AuditTrailViewWorker.class);
        worker.setAccessionNumber(LAB_NUMBER);

        List<String> ticks = worker.getAuditTrail().stream()
                .filter(item -> "patientMessageAudit".equals(item.getClassName()))
                .map(item -> item.getAttribute() + " " + item.getNewValue() + " " + item.getIdentifier())
                .collect(Collectors.toList());

        assertEquals(List.of("ticked Email OPM Requested Test"), ticks);
    }

    @Test
    public void twoFirstSavesAtOnceKeepOneRowPerTest() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<?>> saves = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    boolean sms = i == 0;
                    saves.add(pool.submit(() -> {
                        start.await();
                        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, sms, !sms)), USER);
                        return null;
                    }));
                }
                start.countDown();
                for (Future<?> save : saves) {
                    save.get(60, TimeUnit.SECONDS);
                }
                assertEquals("round " + round, 1, rows().size());
                cleanRows();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static PatientMessageChoice withResult(String testId, boolean sms, boolean email) {
        return new PatientMessageChoice(testId, null, sms, email, true);
    }

    private Boolean includeResultOf(String testId) {
        return jdbcTemplate.queryForObject("SELECT include_result FROM clinlims.order_patient_message"
                + " WHERE sample_id = 987710 AND test_id = " + testId, Boolean.class);
    }

    @Test
    public void includeTheResultIsKeptWithATickedBoxAndRecorded() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, true, false)), USER);

        assertTrue(includeResultOf(REQUESTED));
        assertEquals(List.of(REQUESTED + " SMS ticked by 1", REQUESTED + " RESULT ticked by 1"), events());
    }

    @Test
    public void includeTheResultWithoutATickedBoxIsNotKept() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, false, false)), USER);

        assertFalse("Without a ticked box there is no message to carry the result", includeResultOf(REQUESTED));
        assertTrue(events().isEmpty());
    }

    @Test
    public void includeTheResultOfAReadyNoticeOnlyTestIsNotKept() {
        Mockito.when(testNotificationConfigService.getPatientMessages(REQUESTED))
                .thenReturn(PatientMessages.NOTICE_ONLY);

        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, true, false), withResult(ANALYZED, true, false)),
                USER);

        assertFalse("The lab does not send this test's results to patients", includeResultOf(REQUESTED));
        assertTrue(includeResultOf(ANALYZED));
        assertEquals(List.of(REQUESTED + " SMS ticked by 1", ANALYZED + " SMS ticked by 1",
                ANALYZED + " RESULT ticked by 1"), events());
    }

    @Test
    public void untickingTheLastBoxUnticksIncludeTheResult() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, true, true)), USER);

        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, false, true)), USER);
        assertTrue("One box is still ticked", includeResultOf(REQUESTED));
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, false, false)), USER);

        assertFalse(includeResultOf(REQUESTED));
        assertEquals(List.of(REQUESTED + " SMS ticked by 1", REQUESTED + " EMAIL ticked by 1",
                REQUESTED + " RESULT ticked by 1", REQUESTED + " SMS unticked by 1", REQUESTED + " EMAIL unticked by 1",
                REQUESTED + " RESULT unticked by 1"), events());
    }

    @Test
    public void untickingIncludeTheResultAloneIsSavedAndRecorded() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, true, false)), USER);

        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, true, false)), USER);

        assertFalse(includeResultOf(REQUESTED));
        assertEquals(List.of(REQUESTED + " SMS ticked by 1", REQUESTED + " RESULT ticked by 1",
                REQUESTED + " RESULT unticked by 1"), events());
    }

    @Test
    public void theOrderReadBackCarriesIncludeTheResult() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, true, false), choice(ANALYZED, false, true)),
                USER);

        Map<String, PatientMessageChoice> read = service.choicesFor(SAMPLE_ID).stream()
                .collect(Collectors.toMap(PatientMessageChoice::getTestId, c -> c));
        Map<String, PatientMessageChoice> stored = service.storedChoices(SAMPLE_ID);

        assertTrue(read.get(REQUESTED).isIncludeResult());
        assertFalse(read.get(ANALYZED).isIncludeResult());
        assertTrue(stored.get(REQUESTED).isIncludeResult());
        assertFalse(stored.get(ANALYZED).isIncludeResult());
    }

    /**
     * A second analysis of the requested test on a tube of its own, as an order
     * holding the same test on two samples.
     */
    private String secondAnalysisOfTheSameTest() {
        jdbcTemplate.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, lastupdated)"
                + " VALUES (987711, 987710, 2, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, analysis_type, revision,"
                + " status_id, lastupdated) VALUES (987711, 987711, 987711, 'ROUTINE', 1, 1, now())");
        return "987711";
    }

    @Test
    public void aResultSentIsRecordedPerAnalysisAndChannel() {
        String second = secondAnalysisOfTheSameTest();
        assertTrue("Nothing has been sent yet", service.resultChannelsSent(SAMPLE_ID).isEmpty());

        service.recordResultSent(FIRST_ANALYSIS, Channel.EMAIL);
        service.recordResultSent(FIRST_ANALYSIS, Channel.SMS);
        service.recordResultSent(FIRST_ANALYSIS, Channel.SMS);

        assertEquals("The same test on the second tube has not been sent",
                Map.of(FIRST_ANALYSIS, Set.of(Channel.SMS, Channel.EMAIL)), service.resultChannelsSent(SAMPLE_ID));
        service.recordResultSent(second, Channel.EMAIL);
        assertEquals(Map.of(FIRST_ANALYSIS, Set.of(Channel.SMS, Channel.EMAIL), second, Set.of(Channel.EMAIL)),
                service.resultChannelsSent(SAMPLE_ID));
    }

    @Test
    public void aSavedOrderKeepsTheResultsAlreadySent() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(ANALYZED, true, false)), USER);
        service.recordResultSent(FIRST_ANALYSIS, Channel.SMS);

        service.saveChoices(SAMPLE_ID, List.of(withResult(ANALYZED, true, true)), USER);

        assertEquals(Map.of(FIRST_ANALYSIS, Set.of(Channel.SMS)), service.resultChannelsSent(SAMPLE_ID));
    }

    @Test
    public void recordingAnotherChannelOrNoAnalysisChangesNothing() {
        service.recordResultSent(FIRST_ANALYSIS, Channel.RESULT);
        service.recordResultSent("not-an-analysis", Channel.SMS);
        service.recordResultSent(null, Channel.EMAIL);

        assertTrue(service.resultChannelsSent(SAMPLE_ID).isEmpty());
    }

    @Test
    public void theOrderHistoryNamesIncludeTheResult() {
        service.saveChoices(SAMPLE_ID, List.of(withResult(REQUESTED, false, true)), USER);
        service.saveChoices(SAMPLE_ID, List.of(choice(REQUESTED, false, true)), USER);

        List<String> items = service.auditTrailItems(SAMPLE_ID).stream().map(item -> item.getItem() + " | "
                + item.getAttribute() + " | " + item.getIdentifier() + " | " + item.getNewValue())
                .collect(Collectors.toList());

        assertEquals(List.of("Patient messages | ticked | OPM Requested Test | Email",
                "Include the result | ticked | OPM Requested Test | ",
                "Include the result | unticked | OPM Requested Test | "), items);
    }
}
