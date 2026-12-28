package org.openelisglobal.notification.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * OGC-1506 FR-F4: a test's Patient messages setting, round-tripped through the
 * HTTP layer against the database. The test context replaces the notification
 * settings service with a mock for every other bean, so the controller is built
 * here around the real one.
 */
public class TestPatientMessagesRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long TEST_ID = 95461L;

    @Autowired
    @Qualifier("testNotificationConfigServiceImpl")
    private TestNotificationConfigService configService;

    @Autowired
    private TestService testService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private MockMvc mvc;
    private MockHttpSession session;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        jdbc.update(
                "INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated)"
                        + " VALUES (?, ?, ?, 'Y', ?, NOW())",
                TEST_ID, "PatientMessagesIT", "PatientMessagesIT desc", UUID.randomUUID().toString());
        mvc = MockMvcBuilders.standaloneSetup(new TestPatientMessagesRestController(configService, testService))
                .build();
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(1);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, user);
    }

    @After
    public void tearDown() {
        cleanup();
    }

    private void cleanup() {
        cleanupConfigOnly();
        jdbc.update("DELETE FROM clinlims.test WHERE id = ?", TEST_ID);
    }

    private void cleanupConfigOnly() {
        List<Integer> options = jdbc.queryForList(
                "SELECT notification_config_option_id FROM clinlims.test_notification_config_config_option"
                        + " WHERE test_notification_config_id IN"
                        + " (SELECT id FROM clinlims.test_notification_config WHERE test_id = ?)",
                Integer.class, TEST_ID);
        jdbc.update("DELETE FROM clinlims.test_notification_config_config_option WHERE test_notification_config_id IN"
                + " (SELECT id FROM clinlims.test_notification_config WHERE test_id = ?)", TEST_ID);
        jdbc.update("DELETE FROM clinlims.test_notification_config WHERE test_id = ?", TEST_ID);
        for (Integer option : options) {
            jdbc.update("DELETE FROM clinlims.notification_config_option WHERE id = ?", option);
        }
    }

    private String path() {
        return "/rest/test-catalog/" + TEST_ID + "/patient-messages";
    }

    private void save(String value) throws Exception {
        mvc.perform(put(path()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"patientMessages\":\"" + value + "\"}").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.patientMessages").value(value));
    }

    private int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM clinlims.test_notification_config WHERE test_id = ?",
                Integer.class, TEST_ID);
    }

    /** A test that was never given a setting asks for the result on request. */
    @Test
    public void aTestWithNoSettingReadsAsResultWhenTheOrderAsks() throws Exception {
        mvc.perform(get(path()).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.testId").value(String.valueOf(TEST_ID)))
                .andExpect(jsonPath("$.patientMessages").value("ON_REQUEST"));
        assertEquals("reading creates nothing", 0, rows());
    }

    /**
     * The setting is stored on the test's one notification settings row, created on
     * the first save and updated after.
     */
    @Test
    public void theSettingIsStoredAndReadBackOnOneRow() throws Exception {
        save("BY_DEFAULT");
        mvc.perform(get(path()).session(session)).andExpect(jsonPath("$.patientMessages").value("BY_DEFAULT"));

        save("NOTICE_ONLY");

        assertEquals(1, rows());
        assertEquals("NOTICE_ONLY",
                jdbc.queryForObject("SELECT patient_messages FROM clinlims.test_notification_config WHERE test_id = ?",
                        String.class, TEST_ID));
    }

    /**
     * The row created by the first save has the four channels a row from the Test
     * Notification page has, each turned off, so the setting turns no message on
     * and reading the channels later writes nothing.
     */
    @Test
    public void theFirstSaveCreatesTheFourChannelsTurnedOff() throws Exception {
        save("BY_DEFAULT");

        List<String> channels = jdbc.queryForList("SELECT o.notification_person_type || '/' || o.notification_method"
                + " || '=' || o.active FROM clinlims.test_notification_config_config_option j"
                + " JOIN clinlims.notification_config_option o ON o.id = j.notification_config_option_id"
                + " JOIN clinlims.test_notification_config c ON c.id = j.test_notification_config_id"
                + " WHERE c.test_id = ? ORDER BY 1", String.class, TEST_ID);
        assertEquals(List.of("PATIENT/EMAIL=false", "PATIENT/SMS=false", "PROVIDER/EMAIL=false", "PROVIDER/SMS=false"),
                channels);
    }

    /**
     * A test that already notifies the patient keeps its channels: the setting
     * changes nothing else on the row.
     */
    @Test
    public void savingKeepsTheChannelsTheTestAlreadyHas() throws Exception {
        TestNotificationConfig config = new TestNotificationConfig();
        config.setTest(testService.get(String.valueOf(TEST_ID)));
        config.getPatientSMS().setActive(true);
        config.setSysUserId("1");
        configService.insert(config);

        save("BY_DEFAULT");

        TestNotificationConfig stored = configService.getTestNotificationConfigForTestId(String.valueOf(TEST_ID))
                .orElseThrow();
        assertEquals(TestNotificationConfig.PatientMessages.BY_DEFAULT, stored.getPatientMessages());
        assertTrue("the patient SMS stays on", stored.getPatientSMS().getActive());
        assertEquals(1, rows());
    }

    /** Rows written before the setting existed read as ON_REQUEST (FR-H1). */
    @Test
    public void aRowWrittenBeforeTheSettingReadsAsOnRequest() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_notification_config (id, test_id, last_updated)"
                + " VALUES (nextval('clinlims.test_notification_config_seq'), ?, NOW())", TEST_ID);

        mvc.perform(get(path()).session(session)).andExpect(jsonPath("$.patientMessages").value("ON_REQUEST"));
    }

    @Test
    public void aValueThatIsNotOneOfTheThreeIsRefused() throws Exception {
        mvc.perform(put(path()).contentType(MediaType.APPLICATION_JSON).content("{\"patientMessages\":\"ALWAYS\"}")
                .session(session)).andExpect(status().isBadRequest());
        assertEquals(0, rows());
    }

    @Test
    public void aMissingValueIsRefused() throws Exception {
        mvc.perform(put(path()).contentType(MediaType.APPLICATION_JSON).content("{}").session(session))
                .andExpect(status().isBadRequest());
        assertEquals(0, rows());
    }

    /**
     * Two first saves for the same test at once, repeated so the race shows: each
     * succeeds and the test keeps one row, as the lock on the test makes the second
     * wait and then update the first one's row.
     */
    @Test
    public void twoFirstSavesAtOnceBothSucceedOnOneRow() throws Exception {
        for (int round = 0; round < 5; round++) {
            cleanupConfigOnly();
            List<Object> outcomes = atOnce(
                    () -> configService.savePatientMessages(String.valueOf(TEST_ID),
                            TestNotificationConfig.PatientMessages.BY_DEFAULT, "1"),
                    () -> configService.savePatientMessages(String.valueOf(TEST_ID),
                            TestNotificationConfig.PatientMessages.NOTICE_ONLY, "1"));
            assertEquals("round " + round, 2, outcomes.size());
            assertEquals("round " + round, 1, rows());
            assertEquals("round " + round, 4, channelRows());
        }
    }

    /**
     * The Test Notification page's first save and this setting's first save at once
     * leave one row holding both: the page's channel and the setting.
     */
    @Test
    public void aFirstSaveFromEachPageAtOnceKeepsBothOnOneRow() throws Exception {
        for (int round = 0; round < 5; round++) {
            cleanupConfigOnly();
            atOnce(() -> configService.savePatientMessages(String.valueOf(TEST_ID),
                    TestNotificationConfig.PatientMessages.BY_DEFAULT, "1"), () -> {
                        TestNotificationConfig fromPage = new TestNotificationConfig();
                        fromPage.setTest(testService.get(String.valueOf(TEST_ID)));
                        fromPage.getPatientEmail().setActive(false);
                        fromPage.getPatientSMS().setActive(true);
                        fromPage.getProviderEmail().setActive(false);
                        fromPage.getProviderSMS().setActive(false);
                        return configService.saveTestNotificationConfigActiveStatuses(fromPage, "1");
                    });
            assertEquals("round " + round, 1, rows());
            TestNotificationConfig stored = configService.getTestNotificationConfigForTestId(String.valueOf(TEST_ID))
                    .orElseThrow();
            assertEquals("round " + round, TestNotificationConfig.PatientMessages.BY_DEFAULT,
                    stored.getPatientMessages());
            assertTrue("round " + round, stored.getPatientSMS().getActive());
            assertEquals("round " + round, 4, channelRows());
        }
    }

    private List<Object> atOnce(Callable<?> first, Callable<?> second) throws Exception {
        ExecutorService pages = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> saves = new ArrayList<>();
        for (Callable<?> save : List.of(first, second)) {
            saves.add(pages.submit(() -> {
                ready.countDown();
                go.await();
                return save.call();
            }));
        }
        ready.await();
        go.countDown();
        List<Object> outcomes = new ArrayList<>();
        try {
            for (Future<?> save : saves) {
                outcomes.add(save.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pages.shutdownNow();
        }
        return outcomes;
    }

    private int channelRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM clinlims.test_notification_config_config_option j"
                + " JOIN clinlims.test_notification_config c ON c.id = j.test_notification_config_id"
                + " WHERE c.test_id = ?", Integer.class, TEST_ID);
    }

    @Test
    public void anUnknownTestIsNotFound() throws Exception {
        mvc.perform(get("/rest/test-catalog/99999999/patient-messages").session(session))
                .andExpect(status().isNotFound());
        mvc.perform(put("/rest/test-catalog/99999999/patient-messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"patientMessages\":\"BY_DEFAULT\"}").session(session)).andExpect(status().isNotFound());
    }
}
