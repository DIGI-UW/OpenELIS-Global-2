package org.openelisglobal.delivery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.delivery.dao.DeliveryQueueDAO.Claim;
import org.openelisglobal.delivery.dao.DeliveryQueueSearch;
import org.openelisglobal.delivery.dto.DeliveryChannelDTO;
import org.openelisglobal.delivery.dto.SentMessageDTO;
import org.openelisglobal.delivery.dto.SentMessagesPageDTO;
import org.openelisglobal.delivery.service.DeliveryChannelService;
import org.openelisglobal.delivery.service.DeliveryOutboxService;
import org.openelisglobal.delivery.service.DeliveryRequest;
import org.openelisglobal.delivery.service.DeliverySettings;
import org.openelisglobal.delivery.service.DeliverySettingsService;
import org.openelisglobal.delivery.service.sender.DeliveryException;
import org.openelisglobal.delivery.service.sender.DeliveryMessage;
import org.openelisglobal.delivery.service.sender.DeliverySender;
import org.openelisglobal.delivery.valueholder.DeliveryChannel;
import org.openelisglobal.delivery.valueholder.DeliveryChannel.Channel;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationLog;
import org.openelisglobal.notification.valueholder.NotificationLog.OverallStatus;
import org.openelisglobal.notification.valueholder.NotificationLog.Product;
import org.openelisglobal.notification.valueholder.NotificationLogChannel;
import org.openelisglobal.notification.valueholder.NotificationLogChannel.ChannelStatus;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The persistent outbox: rows are written before any attempt, the worker's
 * claim and attempt cycle sends, retries after the configured delays and keeps
 * every attempt, Skipped and "not set up" are recorded without a send, and
 * Resend queues the same text again.
 */
public class DeliveryOutboxServiceTest extends BaseWebContextSensitiveTest {

    private static final String ADMIN = "1";
    private static final int CLINICIAN = 9390;
    private static final int OTHER_CLINICIAN = 9391;
    private static final String LIST = "ogc1506-resend-list";
    private static final String MEMBER = "ogc1506-resend-member";
    private static final int SURVIVOR = 9392;
    private static final int LATER_SURVIVOR = 9393;
    private static final int FACILITY = 9394;
    private static final int WARD = 9395;
    private static final int WARD_TYPE = 9396;

    @Autowired
    private DeliveryOutboxService outbox;
    @Autowired
    private DeliveryChannelService channelService;
    @Autowired
    private DeliverySettingsService settingsService;

    private Object originalSenders;
    private FakeEmailSender email;
    private String startupWardType;

    /**
     * An Email transport the test steers: succeeds, or fails with a chosen error.
     */
    static class FakeEmailSender implements DeliverySender {
        boolean setUp = true;
        DeliveryException failure;
        final List<DeliveryMessage> sent = new ArrayList<>();

        @Override
        public NotificationChannel channel() {
            return NotificationChannel.EMAIL;
        }

        @Override
        public boolean isSetUp(DeliveryChannel config) {
            return setUp;
        }

        @Override
        public String send(DeliveryChannel config, DeliveryMessage message) {
            if (failure != null) {
                throw failure;
            }
            sent.add(message);
            return "msg-" + sent.size();
        }
    }

    @Before
    public void replaceTheEmailTransport() {
        ensureSiteInformation("delivery.retryDelays", "1,5,15");
        ensureSiteInformation("delivery.defaultFormat", "MASKED");
        ensureSiteInformation("delivery.holdMinutes", "10");
        ensureSiteInformation("delivery.sendPartials", "true");
        ensureSiteInformation("delivery.labContact", null);
        ensureSiteInformation("delivery.location", "LOCAL");
        ensureSiteInformation("delivery.centralAddress", null);
        ensureSiteInformation("delivery.secureLinks", "false");
        ensureSiteInformation("delivery.linkDays", "14");
        ensureSiteInformation("delivery.countryCode", null);
        startupWardType = TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID;
        cleanRows();
        email = new FakeEmailSender();
        Object target = AopTestUtils.getTargetObject(outbox);
        originalSenders = ReflectionTestUtils.getField(target, "senderBeans");
        List<DeliverySender> senders = new ArrayList<>();
        senders.add(email);
        ReflectionTestUtils.setField(target, "senderBeans", senders);
        Object channelTarget = AopTestUtils.getTargetObject(channelService);
        ReflectionTestUtils.setField(channelTarget, "senderBeans", senders);
        DeliveryChannelDTO configured = new DeliveryChannelDTO();
        configured.setActive(true);
        configured.setHost("smtp.example.org");
        configured.setPort(587);
        configured.setSecurity("STARTTLS");
        configured.setSenderAddress("lab@example.org");
        channelService.save(Channel.EMAIL, configured, ADMIN);
        DeliverySettings settings = settingsService.get();
        settings.setRetryDelays(List.of(1, 5, 15));
        settingsService.save(settings, ADMIN);
    }

    @After
    public void restoreTheEmailTransport() {
        Object outboxTarget = AopTestUtils.getTargetObject(outbox);
        ReflectionTestUtils.setField(outboxTarget, "senderBeans", originalSenders);
        ReflectionTestUtils.setField(outboxTarget, "clock", Clock.systemDefaultZone());
        Object channelTarget = AopTestUtils.getTargetObject(channelService);
        ReflectionTestUtils.setField(channelTarget, "senderBeans", originalSenders);
        cleanRows();
    }

    private void cleanRows() {
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_attempt");
        jdbcTemplate.update("DELETE FROM clinlims.notification_log_channel");
        jdbcTemplate.update("DELETE FROM clinlims.notification_log");
        for (int provider : new int[] { CLINICIAN, OTHER_CLINICIAN }) {
            jdbcTemplate.update("UPDATE clinlims.sample_human SET provider_id = NULL WHERE provider_id = ?", provider);
            jdbcTemplate.update("DELETE FROM clinlims.provider WHERE id = ?", provider);
            jdbcTemplate.update("DELETE FROM clinlims.person WHERE id = ?", provider);
        }
        jdbcTemplate.update("DELETE FROM clinlims.distribution_list_member WHERE id = ?", MEMBER);
        jdbcTemplate.update("DELETE FROM clinlims.distribution_list WHERE id = ?", LIST);
        jdbcTemplate.update("UPDATE clinlims.patient SET is_merged = false, merged_into_patient_id = NULL,"
                + " merge_date = NULL WHERE merged_into_patient_id IN (?, ?)", SURVIVOR, LATER_SURVIVOR);
        for (int patient : new int[] { SURVIVOR, LATER_SURVIVOR }) {
            jdbcTemplate.update("DELETE FROM clinlims.patient WHERE id = ?", patient);
            jdbcTemplate.update("DELETE FROM clinlims.person WHERE id = ?", patient);
        }
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE id IN (?, ?)", FACILITY, WARD);
        jdbcTemplate.update("DELETE FROM clinlims.organization_organization_type WHERE org_id = ?", WARD);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", WARD);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", FACILITY);
        jdbcTemplate.update("DELETE FROM clinlims.organization_type WHERE id = ?", WARD_TYPE);
        TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID = startupWardType;
    }

    private DeliveryRequest emailTo(String address, String accession) {
        return new DeliveryRequest().setProduct(Product.TRIGGER).setEventCode("REFERRAL_OUT")
                .setRecipientType(NotificationRecipientType.ORDERING_PROVIDER).setRecipientDisplayName("Dr Kila")
                .setRecipientEmail(address).setSubject("Sample referred out: " + accession)
                .setMessage("Sample " + accession + " has been referred.").setReferenceAccession(accession)
                .addChannel(NotificationChannel.EMAIL);
    }

    private NotificationLogChannel channel(NotificationLog log, NotificationChannel channel) {
        return outboxRow(log.getId()).getChannels().stream().filter(c -> c.getChannel() == channel).findFirst()
                .orElseThrow();
    }

    private NotificationLog outboxRow(Long id) {
        return jdbcTemplate.query("SELECT id FROM clinlims.notification_log WHERE id = ?", (rs, i) -> rs.getLong(1), id)
                .isEmpty() ? null : reload(id);
    }

    private NotificationLog reload(Long id) {
        org.openelisglobal.notification.dao.NotificationLogDAO dao = webApplicationContext
                .getBean(org.openelisglobal.notification.dao.NotificationLogDAO.class);
        Optional<NotificationLog> found = dao.get(id);
        return found.orElse(null);
    }

    @Test
    public void aMessageIsWrittenAsQueuedBeforeAnythingIsAttempted() {
        NotificationLog log = outbox.enqueue(emailTo("kila@example.org", "ACC-001"));

        assertNotNull(log.getId());
        assertEquals(OverallStatus.QUEUED, log.getOverallStatus());
        NotificationLogChannel row = channel(log, NotificationChannel.EMAIL);
        assertEquals(ChannelStatus.QUEUED, row.getStatus());
        assertEquals(0, row.getAttempts());
        assertNotNull("due at once", row.getNextAttemptAt());
        assertTrue("nothing sent yet", email.sent.isEmpty());
    }

    @Test
    public void aRecipientWithNoAddressForTheChannelIsSkippedWithTheReason() {
        DeliveryRequest request = emailTo(null, "ACC-002").addChannel(NotificationChannel.SMS);
        NotificationLog log = outbox.enqueue(request);

        assertEquals(OverallStatus.SKIPPED, log.getOverallStatus());
        assertEquals(ChannelStatus.SKIPPED, channel(log, NotificationChannel.EMAIL).getStatus());
        assertEquals("No Email address", channel(log, NotificationChannel.EMAIL).getErrorMessage());
        assertEquals("No SMS address", channel(log, NotificationChannel.SMS).getErrorMessage());
        assertTrue(outbox.claim("worker-a", 10).isEmpty());
    }

    @Test
    public void aChannelThatIsNotSetUpFailsTheMessageAtOnce() {
        email.setUp = false;
        NotificationLog log = outbox.enqueue(emailTo("kila@example.org", "ACC-003"));

        assertEquals(OverallStatus.FAILED, log.getOverallStatus());
        NotificationLogChannel row = channel(log, NotificationChannel.EMAIL);
        assertEquals(ChannelStatus.FAILED, row.getStatus());
        assertEquals("Email is not set up", row.getErrorMessage());
        assertTrue(outbox.claim("worker-a", 10).isEmpty());
        assertEquals("finding the channel not set up is the attempt that failed (OGC-1551)", 1, row.getAttempts());
        SentMessageDTO detail = outbox.detail(log.getId()).orElseThrow();
        assertEquals("and it is listed with its reason", 1, detail.getAttempts().size());
        assertFalse(detail.getAttempts().get(0).isSucceeded());
        assertEquals("Email is not set up", detail.getAttempts().get(0).getErrorMessage());
    }

    /**
     * OGC-1551: a resend is a new row of its own. It shows the attempt it made and
     * names the message it repeats, with that message's time, so the reader can
     * find the original.
     */
    @Test
    public void aResendOfAFailedMessageShowsItsAttemptAndTheMessageItRepeats() {
        email.setUp = false;
        NotificationLog source = outbox.enqueue(emailTo("kila@example.org", "ACC-010"));

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        SentMessageDTO detail = outbox.detail(again.getId()).orElseThrow();
        assertEquals(source.getId(), detail.getResentFromId());
        assertEquals(outbox.detail(source.getId()).orElseThrow().getFiredAt(), detail.getResentFromFiredAt());
        assertEquals(1, detail.getChannels().get(0).getAttempts());
        assertEquals(1, detail.getAttempts().size());
        assertEquals("Email is not set up", detail.getAttempts().get(0).getErrorMessage());
        assertEquals("the original is left as it was", 1,
                outbox.detail(source.getId()).orElseThrow().getAttempts().size());

        DeliveryQueueSearch original = new DeliveryQueueSearch();
        original.setMessageId(detail.getResentFromId());
        SentMessagesPageDTO linked = outbox.list(original, 1, 10);
        assertEquals("the resend links to exactly the message it repeats", 1, linked.getTotal());
        assertEquals(source.getId(), linked.getRows().get(0).getId());
    }

    @Test
    public void theWorkerSendsAClaimedRowAndRecordsTheAttempt() {
        NotificationLog log = outbox.enqueue(emailTo("kila@example.org", "ACC-004"));

        List<Claim> claims = outbox.claim("worker-a", 10);
        assertEquals(1, claims.size());
        assertEquals(log.getId(), claims.get(0).logId());
        assertTrue("a claimed row is leased to one worker", outbox.claim("worker-b", 10).isEmpty());

        outbox.attempt(claims.get(0), "worker-a");

        assertEquals(1, email.sent.size());
        assertEquals("kila@example.org", email.sent.get(0).getAddress());
        NotificationLogChannel row = channel(log, NotificationChannel.EMAIL);
        assertEquals(ChannelStatus.SUCCESS, row.getStatus());
        assertEquals(1, row.getAttempts());
        assertEquals("msg-1", row.getGatewayMessageId());
        assertNull(row.getLockedBy());
        SentMessageDTO detail = outbox.detail(log.getId()).orElseThrow();
        assertEquals("SENT", detail.getStatus());
        assertEquals(1, detail.getAttempts().size());
        assertTrue(detail.getAttempts().get(0).isSucceeded());
        DeliveryChannelDTO channelRow = channelService.get(Channel.EMAIL).orElseThrow();
        assertEquals("READY", channelRow.getStatus());
        assertNotNull(channelRow.getLastSuccessAt());
    }

    /**
     * The queue keeps one clock, the database's. A due time stamped with the
     * application's clock is not yet due by the database's while that clock runs
     * behind, so a new message waited and the worker's next claim found nothing.
     */
    @Test
    public void aMessageIsDueAtOnceAndRetriedByTheDatabaseClockWhenTheApplicationClockRunsAhead() {
        Object target = AopTestUtils.getTargetObject(outbox);
        ReflectionTestUtils.setField(target, "clock", Clock.offset(Clock.systemDefaultZone(), Duration.ofHours(1)));
        email.failure = new DeliveryException(DeliveryException.Code.UNREACHABLE,
                "Could not reach smtp.example.org on port 587");
        NotificationLog log = outbox.enqueue(emailTo("kila@example.org", "ACC-020"));

        List<Claim> claims = outbox.claim("worker-a", 10);
        assertEquals("due at once", 1, claims.size());
        outbox.attempt(claims.get(0), "worker-a");

        Timestamp databaseNow = jdbcTemplate.queryForObject("SELECT now()", Timestamp.class);
        long waitSeconds = channel(log, NotificationChannel.EMAIL).getNextAttemptAt().toInstant().getEpochSecond()
                - databaseNow.toInstant().getEpochSecond();
        assertTrue("the retry is due one minute from the database's now, was " + waitSeconds + " s",
                Math.abs(waitSeconds - 60) <= 5);
        assertEquals("the retry is due exactly one minute after the attempt, both by the database's clock", 60_000_000L,
                retryGapMicros(log));
    }

    /**
     * The time between an attempt and its retry, as stored: both are written by the
     * database in the same statement, so the gap is the configured delay to the
     * microsecond.
     */
    private long retryGapMicros(NotificationLog log) {
        return jdbcTemplate.queryForObject(
                "SELECT CAST(round(extract(epoch FROM next_attempt_at - last_attempted_at)"
                        + " * 1000000) AS bigint) FROM clinlims.notification_log_channel WHERE notification_log_id = ?",
                Long.class, log.getId());
    }

    @Test
    public void aFailedSendIsRetriedAfterTheConfiguredDelaysAndEveryAttemptIsKept() {
        email.failure = new DeliveryException(DeliveryException.Code.UNREACHABLE,
                "Could not reach smtp.example.org on port 587");
        NotificationLog log = outbox.enqueue(emailTo("kila@example.org", "ACC-005"));
        int[] expectedDelayMinutes = { 1, 5, 15 };

        for (int attempt = 1; attempt <= 3; attempt++) {
            List<Claim> claims = outbox.claim("worker-a", 10);
            assertEquals("attempt " + attempt + " is due", 1, claims.size());
            outbox.attempt(claims.get(0), "worker-a");
            NotificationLogChannel row = channel(log, NotificationChannel.EMAIL);
            assertEquals(ChannelStatus.QUEUED, row.getStatus());
            assertEquals(attempt, row.getAttempts());
            assertEquals("Could not reach smtp.example.org on port 587", row.getErrorMessage());
            assertEquals("next attempt " + expectedDelayMinutes[attempt - 1] + " min after attempt " + attempt,
                    60_000_000L * expectedDelayMinutes[attempt - 1], retryGapMicros(log));
            assertTrue("not due before its time", outbox.claim("worker-a", 10).isEmpty());
            jdbcTemplate
                    .update("UPDATE clinlims.notification_log_channel SET next_attempt_at = now() - interval '1 second'"
                            + " WHERE notification_log_id = ?", log.getId());
        }

        List<Claim> last = outbox.claim("worker-a", 10);
        assertEquals(1, last.size());
        outbox.attempt(last.get(0), "worker-a");
        NotificationLogChannel row = channel(log, NotificationChannel.EMAIL);
        assertEquals(ChannelStatus.FAILED, row.getStatus());
        assertEquals(4, row.getAttempts());
        assertNull(row.getNextAttemptAt());
        assertEquals(OverallStatus.FAILED, reload(log.getId()).getOverallStatus());
        SentMessageDTO detail = outbox.detail(log.getId()).orElseThrow();
        assertEquals(4, detail.getAttempts().size());
        assertFalse(detail.getAttempts().get(3).isSucceeded());
        assertEquals("FAILING", channelService.get(Channel.EMAIL).orElseThrow().getStatus());
        assertTrue(email.sent.isEmpty());
    }

    @Test
    public void resendQueuesTheSameTextAgainLinkedToTheSourceAndRefusesAQueuedOne() {
        NotificationLog source = outbox.enqueue(emailTo("kila@example.org", "ACC-006"));
        try {
            outbox.resend(source.getId(), ADMIN);
            fail("a queued message cannot be resent");
        } catch (IllegalArgumentException expected) {
            // still queued
        }
        outbox.attempt(outbox.claim("worker-a", 10).get(0), "worker-a");

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals(source.getId(), again.getResentFromId());
        assertEquals(OverallStatus.QUEUED, again.getOverallStatus());
        assertEquals(source.getRenderedSubject(), again.getRenderedSubject());
        assertEquals(source.getRenderedMessage(), again.getRenderedMessage());
        assertEquals("kila@example.org", again.getRecipientEmail());
        SentMessageDTO detail = outbox.detail(again.getId()).orElseThrow();
        assertFalse("a resend names who asked for it", detail.isAutomatic());
    }

    /**
     * A row written with no text, such as the patient's Skipped row of an alert
     * rule with no instruction to the patient, has nothing to resend.
     */
    @Test
    public void resendRefusesAMessageWithNoText() {
        NotificationLog source = outbox.enqueue(new DeliveryRequest().setProduct(Product.ALERT)
                .setEventCode("ALERT_PATIENT_INSTRUCTION").setRuleName("Cholera")
                .setRecipientType(NotificationRecipientType.PATIENT).setRecipientDisplayName("Okafor, Ada")
                .setRecipientPhone("+67570000002").setSkipReason("No instruction to the patient on this rule")
                .setReferenceAccession("ACC-NOTEXT").addChannel(NotificationChannel.SMS));
        assertEquals(OverallStatus.SKIPPED, source.getOverallStatus());

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("a message with no text has nothing to resend");
        } catch (IllegalArgumentException expected) {
            assertEquals("This message has no text, so there is nothing to resend.", expected.getMessage());
        }
        assertEquals(1, outbox.list(new DeliveryQueueSearch(), 1, 10).getTotal());
    }

    /**
     * OGC-1506 FR-E2: a patient row written before patients were sent the rule's
     * instruction holds the staff alert, which names the test and result, so it is
     * refused with the reason. The patient's instruction is resent as before.
     */
    @Test
    public void resendRefusesTheStaffAlertWrittenToThePatientBeforeTheInstruction() {
        NotificationLog staffAlert = outbox.enqueue(new DeliveryRequest().setProduct(Product.ALERT)
                .setEventCode("ALERT").setRuleName("Cholera").setRecipientType(NotificationRecipientType.PATIENT)
                .setRecipientDisplayName("Okafor, Ada").setRecipientPhone("+67570000002").setSubject("[ALERT: Cholera]")
                .setMessage("[ALERT: Cholera] Cholera RDT positive").setReferenceAccession("ACC-OLD")
                .addChannel(NotificationChannel.SMS));
        NotificationLog instruction = outbox
                .enqueue(new DeliveryRequest().setProduct(Product.ALERT).setEventCode("ALERT_PATIENT_INSTRUCTION")
                        .setRuleName("Cholera").setRecipientType(NotificationRecipientType.PATIENT)
                        .setRecipientDisplayName("Okafor, Ada").setRecipientPhone("+67570000002")
                        .setSubject("CPHL: a message for you").setMessage("CPHL to Ada: Please stay at home.")
                        .setReferenceAccession("ACC-NEW").addChannel(NotificationChannel.SMS));

        try {
            outbox.resend(staffAlert.getId(), ADMIN);
            fail("the staff alert is never resent to the patient");
        } catch (IllegalArgumentException expected) {
            assertEquals("This message to the patient holds the staff alert, written before patients were sent the"
                    + " rule's instruction, so it is not resent.", expected.getMessage());
        }
        NotificationLog resent = outbox.resend(instruction.getId(), ADMIN);

        assertEquals("CPHL to Ada: Please stay at home.", resent.getRenderedMessage());
        assertEquals("ALERT_PATIENT_INSTRUCTION", resent.getEventCode());
        assertEquals(3, outbox.list(new DeliveryQueueSearch(), 1, 10).getTotal());
    }

    @Test
    public void theListFiltersByProductStatusChannelLabNumberAndRecipientAndPages() {
        for (int i = 0; i < 3; i++) {
            outbox.enqueue(emailTo("kila@example.org", "ACC-10" + i));
        }
        outbox.enqueue(new DeliveryRequest().setProduct(Product.ALERT).setEventCode("ALERT").setRuleName("Cholera")
                .setRecipientType(NotificationRecipientType.TYPED_ADDRESS).setRecipientDisplayName("+675 7000 0000")
                .setRecipientPhone("+67570000000").setSubject("Alert").setMessage("Cholera RDT positive")
                .setReferenceAccession("ACC-200").addChannel(NotificationChannel.SMS));
        outbox.attempt(outbox.claim("worker-a", 1).get(0), "worker-a");

        SentMessagesPageDTO all = outbox.list(new DeliveryQueueSearch(), 1, 2);
        assertEquals(4, all.getTotal());
        assertEquals(2, all.getRows().size());
        SentMessagesPageDTO page2 = outbox.list(new DeliveryQueueSearch(), 2, 2);
        assertEquals(2, page2.getRows().size());

        DeliveryQueueSearch alerts = new DeliveryQueueSearch();
        alerts.setProduct(Product.ALERT);
        assertEquals(1, outbox.list(alerts, 1, 10).getTotal());
        assertEquals("Cholera", outbox.list(alerts, 1, 10).getRows().get(0).getRuleName());

        DeliveryQueueSearch sent = new DeliveryQueueSearch();
        sent.setStatus(OverallStatus.SENT);
        assertEquals(1, outbox.list(sent, 1, 10).getTotal());

        DeliveryQueueSearch sms = new DeliveryQueueSearch();
        sms.setChannel(NotificationChannel.SMS);
        assertEquals(1, outbox.list(sms, 1, 10).getTotal());

        DeliveryQueueSearch labNo = new DeliveryQueueSearch();
        labNo.setLabNumber("ACC-101");
        assertEquals(1, outbox.list(labNo, 1, 10).getTotal());

        DeliveryQueueSearch recipient = new DeliveryQueueSearch();
        recipient.setRecipient("kila@");
        assertEquals(3, outbox.list(recipient, 1, 10).getTotal());
    }

    @Test
    public void aChannelTestIsRecordedUnderProductTestWithItsOutcome() {
        DeliveryChannelService.TestOutcome ok = channelService.sendTest(Channel.EMAIL, "me@example.org", ADMIN);
        assertTrue(ok.success());
        assertEquals("Test message sent to me@example.org.", ok.message());
        SentMessageDTO row = outbox.detail(ok.sentMessageId()).orElseThrow();
        assertEquals("TEST", row.getProduct());
        assertEquals("SENT", row.getStatus());

        email.failure = new DeliveryException(DeliveryException.Code.AUTHENTICATION,
                "Authentication failed: check the username and password");
        DeliveryChannelService.TestOutcome refused = channelService.sendTest(Channel.EMAIL, "me@example.org", ADMIN);
        assertFalse(refused.success());
        assertEquals("Authentication failed: check the username and password", refused.message());
        assertEquals("FAILED", outbox.detail(refused.sentMessageId()).orElseThrow().getStatus());
        assertEquals("FAILING", channelService.get(Channel.EMAIL).orElseThrow().getStatus());
    }

    @Test
    public void theChannelSecretNeverComesBackAndABlankOneKeepsTheStoredValue() {
        DeliveryChannelDTO wanted = channelService.get(Channel.EMAIL).orElseThrow();
        wanted.setSecret("s3cret");
        wanted.setUsername("lab");
        DeliveryChannelDTO saved = channelService.save(Channel.EMAIL, wanted, ADMIN);
        assertNull(saved.getSecret());
        assertTrue(saved.isSecretSet());

        saved.setSecret("");
        saved.setSenderName("CPHL");
        DeliveryChannelDTO kept = channelService.save(Channel.EMAIL, saved, ADMIN);
        assertTrue(kept.isSecretSet());
        assertEquals("CPHL", kept.getSenderName());
        String stored = jdbcTemplate
                .queryForObject("SELECT secret FROM clinlims.delivery_channel WHERE channel = 'EMAIL'", String.class);
        assertNotNull("the secret stays stored", stored);
    }

    /**
     * Fixtures replace site_information mid-suite, so the settings rows can be
     * missing or empty; the defaults answer instead of an error.
     */
    @Test
    public void settingsFallBackToTheDefaultsWhenTheRowsAreEmpty() {
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = NULL WHERE name IN"
                + " ('delivery.retryDelays', 'delivery.defaultFormat', 'delivery.location')");
        try {
            DeliverySettings settings = settingsService.get();
            assertEquals("MASKED", settings.getDefaultFormat());
            assertEquals("LOCAL", settings.getLocation());
            assertEquals(DeliverySettings.DEFAULT_RETRY_DELAYS, settingsService.retryDelays());

            DeliverySettings blank = new DeliverySettings();
            blank.setDefaultFormat(null);
            try {
                settingsService.save(blank, ADMIN);
                throw new AssertionError("a missing format is refused, not a server error");
            } catch (IllegalArgumentException expected) {
                assertEquals("defaultFormat", expected.getMessage());
            }
        } finally {
            jdbcTemplate.update(
                    "UPDATE clinlims.site_information SET value = '1,5,15' WHERE name = 'delivery.retryDelays'");
            jdbcTemplate.update(
                    "UPDATE clinlims.site_information SET value = 'MASKED' WHERE name = 'delivery.defaultFormat'");
            jdbcTemplate
                    .update("UPDATE clinlims.site_information SET value = 'LOCAL' WHERE name = 'delivery.location'");
        }
    }

    /**
     * The batch lease lapsed while earlier sends ran and the other worker claimed
     * the row: the first worker finds its lease gone and does not send, so the
     * message goes out once.
     */
    @Test
    public void aRowWhoseLeaseWasTakenOverIsNotSentTwice() {
        NotificationLog queued = outbox.enqueue(emailTo("clinic@example.org", "ACC-LEASE"));
        List<Claim> claims = outbox.claim("worker-a", 10);
        assertEquals(1, claims.size());
        jdbcTemplate.update("UPDATE clinlims.notification_log_channel SET locked_by = 'worker-b',"
                + " locked_until = now() + interval '2 minutes' WHERE notification_log_id = ?", queued.getId());

        outbox.attempt(claims.get(0), "worker-a");

        assertTrue("the worker that lost the lease sends nothing", email.sent.isEmpty());
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT status, attempts, locked_by FROM clinlims.notification_log_channel WHERE notification_log_id = ?",
                queued.getId());
        assertEquals("QUEUED", row.get("status"));
        assertEquals(0, ((Number) row.get("attempts")).intValue());
        assertEquals("worker-b", row.get("locked_by"));
    }

    /**
     * Resend retries the channels that did not get through; a message every channel
     * delivered is sent again on all of them.
     */
    @Test
    public void resendQueuesOnlyTheChannelsThatDidNotGetThrough() {
        DeliveryRequest both = emailTo("clinic@example.org", "ACC-RESEND").setRecipientPhone("+67570000001")
                .addChannel(NotificationChannel.WHATSAPP);
        NotificationLog source = outbox.enqueue(both);
        jdbcTemplate.update("UPDATE clinlims.notification_log_channel SET status = 'SUCCESS', locked_by = NULL"
                + " WHERE notification_log_id = ? AND channel = 'EMAIL'", source.getId());
        jdbcTemplate.update("UPDATE clinlims.notification_log SET overall_status = 'FAILED' WHERE id = ?",
                source.getId());

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals(1, again.getChannels().size());
        assertEquals(NotificationChannel.WHATSAPP, again.getChannels().iterator().next().getChannel());

        jdbcTemplate.update("UPDATE clinlims.notification_log_channel SET status = 'SUCCESS', locked_by = NULL"
                + " WHERE notification_log_id = ?", source.getId());
        jdbcTemplate.update("UPDATE clinlims.notification_log SET overall_status = 'SENT' WHERE id = ?",
                source.getId());
        NotificationLog everything = outbox.resend(source.getId(), ADMIN);
        assertEquals(2, everything.getChannels().size());
    }

    private NotificationLog skippedNoticeToMaryKila() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        jdbcTemplate.update("UPDATE clinlims.person SET email = NULL WHERE id = 9301");
        NotificationLog source = outbox
                .enqueue(new DeliveryRequest().setProduct(Product.NOTICE).setEventCode("READY_NOTICE")
                        .setRecipientType(NotificationRecipientType.PATIENT).setRecipientDisplayName("Kila, Mary")
                        .setRecipientRefId("9301").setSubject("Results ready").setMessage("Your results are ready.")
                        .setReferenceAccession("V1RPT0000009301").addChannel(NotificationChannel.EMAIL));
        assertEquals(OverallStatus.SKIPPED, source.getOverallStatus());
        return source;
    }

    /**
     * FR-A12: a notice skipped for want of an address goes to the address the
     * patient has on file once the lab adds it.
     */
    @Test
    public void aResendOfASkippedNoticeGoesToTheAddressThePatientHasNow() throws Exception {
        NotificationLog source = skippedNoticeToMaryKila();
        jdbcTemplate.update("UPDATE clinlims.person SET email = 'mary.kila@example.org' WHERE id = 9301");

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals(OverallStatus.QUEUED, again.getOverallStatus());
        assertEquals("mary.kila@example.org", again.getRecipientEmail());
        assertEquals(ChannelStatus.QUEUED, channel(again, NotificationChannel.EMAIL).getStatus());
        assertEquals(source.getId(), again.getResentFromId());
    }

    private void addPatient(int id, String email) {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, email, lastupdated)"
                + " VALUES (?, 'Kila', 'Mary', ?, now())", id, email);
        jdbcTemplate.update("INSERT INTO clinlims.patient (id, person_id, gender, is_merged, lastupdated)"
                + " VALUES (?, ?, 'F', false, now())", id, id);
    }

    private void merge(int mergedAway, int survivor) {
        jdbcTemplate.update("UPDATE clinlims.patient SET is_merged = true, merged_into_patient_id = ?,"
                + " merge_date = now() WHERE id = ?", survivor, mergedAway);
    }

    /**
     * A patient merge keeps the merged-away record and points it at the one that
     * survives, so a notice skipped for the merged-away record goes to the
     * surviving patient's address.
     */
    @Test
    public void aResendOfASkippedNoticeAfterAPatientMergeGoesToTheSurvivingPatient() throws Exception {
        NotificationLog source = skippedNoticeToMaryKila();
        addPatient(SURVIVOR, "mary.kila.merged@example.org");
        merge(9301, SURVIVOR);

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals("mary.kila.merged@example.org", again.getRecipientEmail());
        assertEquals(ChannelStatus.QUEUED, channel(again, NotificationChannel.EMAIL).getStatus());
    }

    /**
     * A merge does not re-point records merged earlier, so the resend follows each
     * merge in turn to the patient that survives the last one.
     */
    @Test
    public void aResendAfterTwoMergesGoesToThePatientThatSurvivesTheLast() throws Exception {
        NotificationLog source = skippedNoticeToMaryKila();
        addPatient(SURVIVOR, null);
        addPatient(LATER_SURVIVOR, "mary.kila.last@example.org");
        merge(9301, SURVIVOR);
        merge(SURVIVOR, LATER_SURVIVOR);

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals("mary.kila.last@example.org", again.getRecipientEmail());
    }

    @Test
    public void aResendForAPatientWhoStillHasNoAddressIsRefusedWithTheReason() throws Exception {
        NotificationLog source = skippedNoticeToMaryKila();

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("nothing can be sent while the patient has no email");
        } catch (IllegalArgumentException expected) {
            assertEquals("Kila, Mary still has no address for this channel. Add it, then resend.",
                    expected.getMessage());
        }
        assertEquals("no second Skipped row is written", Integer.valueOf(1),
                jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.notification_log", Integer.class));
    }

    /**
     * An alert to Mary Kila's ordering clinician, Grace Tumusiime, skipped because
     * the clinician was turned off in Provider Management.
     */
    private NotificationLog alertSkippedForATurnedOffClinician() throws Exception {
        return alertSkippedForATurnedOffClinician(String.valueOf(CLINICIAN));
    }

    /**
     * As {@link #alertSkippedForATurnedOffClinician()}, the row naming the provider
     * by this id; null writes it as rows were written before the recipient was
     * kept.
     */
    private NotificationLog alertSkippedForATurnedOffClinician(String recipientRefId) throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        addProvider(CLINICIAN, "Tumusiime", "Grace", "grace.t@example.org", false);
        jdbcTemplate.update("UPDATE clinlims.sample_human SET provider_id = ? WHERE id = 9301", CLINICIAN);
        NotificationLog source = outbox.enqueue(new DeliveryRequest().setProduct(Product.ALERT)
                .setRecipientType(NotificationRecipientType.ORDERING_PROVIDER)
                .setRecipientDisplayName("Tumusiime, Grace").setRecipientEmail("grace.t@example.org")
                .setRecipientRefId(recipientRefId).setSubject("Priority result")
                .setMessage("A result needs your attention.").setReferenceAccession("V1RPT0000009301")
                .setSkipReason("Recipient is inactive").addChannel(NotificationChannel.EMAIL));
        assertEquals(OverallStatus.SKIPPED, source.getOverallStatus());
        return source;
    }

    private void addProvider(int id, String lastName, String firstName, String email, boolean active) {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, last_name, first_name, email, lastupdated)"
                + " VALUES (?, ?, ?, ?, NOW())", id, lastName, firstName, email);
        jdbcTemplate.update(
                "INSERT INTO clinlims.provider (id, person_id, active, lastupdated) VALUES (?, ?, ?, NOW())", id, id,
                active);
    }

    private int messageCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.notification_log", Integer.class);
    }

    /**
     * FR-A9 and FR-A12: a message skipped because its recipient is inactive is
     * resent only once the recipient is active again, as one skipped for want of an
     * address is resent only once the address is added.
     */
    @Test
    public void aResendToAClinicianStillTurnedOffIsRefusedWithTheReason() throws Exception {
        NotificationLog source = alertSkippedForATurnedOffClinician();

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("nothing can be sent to a clinician who is still turned off");
        } catch (IllegalArgumentException expected) {
            assertEquals("Tumusiime, Grace is inactive. Set them back to active, then resend.", expected.getMessage());
        }
        assertEquals("nothing is queued", 1, messageCount());
    }

    @Test
    public void aResendToAClinicianTurnedBackOnGoesToTheirAddress() throws Exception {
        NotificationLog source = alertSkippedForATurnedOffClinician();
        jdbcTemplate.update("UPDATE clinlims.provider SET active = true WHERE id = ?", CLINICIAN);

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals(OverallStatus.QUEUED, again.getOverallStatus());
        assertEquals("grace.t@example.org", again.getRecipientEmail());
        assertEquals(source.getId(), again.getResentFromId());
        assertEquals("the resend is for the same clinician", String.valueOf(CLINICIAN), again.getRecipientRefId());
    }

    /**
     * FR-A12: a resend goes to the recipient the message was for. Once the order
     * names another provider, the turned-off clinician the alert was for is still
     * refused, by name.
     */
    @Test
    public void aResendFollowsTheClinicianTheMessageWasForAfterTheOrderNamesAnother() throws Exception {
        NotificationLog source = alertSkippedForATurnedOffClinician();
        assertEquals("the row names its clinician", String.valueOf(CLINICIAN), jdbcTemplate.queryForObject(
                "SELECT recipient_ref_id FROM clinlims.notification_log WHERE id = ?", String.class, source.getId()));
        addProvider(OTHER_CLINICIAN, "Okello", "Sam", "sam.o@example.org", true);
        jdbcTemplate.update("UPDATE clinlims.sample_human SET provider_id = ? WHERE id = 9301", OTHER_CLINICIAN);

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("the clinician the alert was for is still turned off");
        } catch (IllegalArgumentException expected) {
            assertEquals("Tumusiime, Grace is inactive. Set them back to active, then resend.", expected.getMessage());
        }
        assertEquals("nothing is queued", 1, messageCount());
    }

    @Test
    public void aResendForAnActiveClinicianIsNotRefusedForTheOneTheOrderNamesNow() throws Exception {
        NotificationLog source = alertSkippedForATurnedOffClinician();
        jdbcTemplate.update("UPDATE clinlims.provider SET active = true WHERE id = ?", CLINICIAN);
        addProvider(OTHER_CLINICIAN, "Okello", "Sam", "sam.o@example.org", false);
        jdbcTemplate.update("UPDATE clinlims.sample_human SET provider_id = ? WHERE id = 9301", OTHER_CLINICIAN);

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals(OverallStatus.QUEUED, again.getOverallStatus());
        assertEquals("grace.t@example.org", again.getRecipientEmail());
        assertEquals("Tumusiime, Grace", again.getRecipientDisplayName());
    }

    /**
     * A skipped message was never sent, so its resend goes to the address the
     * clinician has now, corrected while they were turned off.
     */
    @Test
    public void aResendOfASkippedAlertGoesToTheAddressTheClinicianHasNow() throws Exception {
        NotificationLog source = alertSkippedForATurnedOffClinician();
        jdbcTemplate.update("UPDATE clinlims.provider SET active = true WHERE id = ?", CLINICIAN);
        jdbcTemplate.update("UPDATE clinlims.person SET email = 'grace.new@example.org' WHERE id = ?", CLINICIAN);

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals("grace.new@example.org", again.getRecipientEmail());
    }

    /**
     * A row written before the recipient was kept falls back to the provider the
     * order names.
     */
    @Test
    public void anOlderRowWithNoRecipientIdIsCheckedAgainstTheOrdersProvider() throws Exception {
        NotificationLog source = alertSkippedForATurnedOffClinician(null);

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("the order's provider is turned off");
        } catch (IllegalArgumentException expected) {
            assertEquals("Tumusiime, Grace is inactive. Set them back to active, then resend.", expected.getMessage());
        }
    }

    /** An alert that failed for Jane Achieng, a member of an alert list. */
    private NotificationLog alertFailedForAListMember() {
        jdbcTemplate.update("INSERT INTO clinlims.distribution_list (id, name, is_active, last_updated)"
                + " VALUES (?, 'District rapid response', true, NOW())", LIST);
        jdbcTemplate.update(
                "INSERT INTO clinlims.distribution_list_member (id, list_id, name, email, is_active,"
                        + " last_updated) VALUES (?, ?, 'Achieng, Jane', 'jane.a@example.org', true, NOW())",
                MEMBER, LIST);
        NotificationLog source = outbox.enqueue(new DeliveryRequest().setProduct(Product.ALERT)
                .setRecipientType(NotificationRecipientType.DISTRIBUTION_LIST).setRecipientDisplayName("Achieng, Jane")
                .setRecipientEmail("jane.a@example.org").setRecipientRefId(MEMBER).setSubject("Priority result")
                .setMessage("A result needs your attention.").addChannel(NotificationChannel.EMAIL));
        jdbcTemplate.update(
                "UPDATE clinlims.notification_log_channel SET status = 'FAILED'" + " WHERE notification_log_id = ?",
                source.getId());
        jdbcTemplate.update("UPDATE clinlims.notification_log SET overall_status = 'FAILED' WHERE id = ?",
                source.getId());
        return source;
    }

    /**
     * FR-B7: inactive members, and members of an inactive list, receive nothing.
     */
    @Test
    public void aResendToAListMemberTurnedOffIsRefused() {
        NotificationLog source = alertFailedForAListMember();
        jdbcTemplate.update("UPDATE clinlims.distribution_list_member SET is_active = false WHERE id = ?", MEMBER);

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("nothing goes to a member who is turned off");
        } catch (IllegalArgumentException expected) {
            assertEquals("Achieng, Jane is inactive. Set them back to active, then resend.", expected.getMessage());
        }
        assertEquals(1, messageCount());
    }

    @Test
    public void aResendToAMemberOfAListTurnedOffIsRefusedNamingTheList() {
        NotificationLog source = alertFailedForAListMember();
        jdbcTemplate.update("UPDATE clinlims.distribution_list SET is_active = false WHERE id = ?", LIST);

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("nothing goes to the members of a list that is turned off");
        } catch (IllegalArgumentException expected) {
            assertEquals("Achieng, Jane is on the distribution list District rapid response, which is inactive."
                    + " Turn the list back on, then resend.", expected.getMessage());
        }
        assertEquals(1, messageCount());
    }

    @Test
    public void aResendToAnActiveListMemberIsQueued() {
        NotificationLog source = alertFailedForAListMember();

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals(OverallStatus.QUEUED, again.getOverallStatus());
        assertEquals("jane.a@example.org", again.getRecipientEmail());
        assertEquals(MEMBER, again.getRecipientRefId());
    }

    /**
     * An alert to Mary Kila's facility, Kibuli Clinic, skipped because neither the
     * facility nor the order's ward, Maternity, had a report email address. Both
     * have a general email, which is never used.
     */
    private NotificationLog alertSkippedForAFacilityWithNoReportAddress() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        jdbcTemplate.update(
                "INSERT INTO clinlims.organization (id, name, email, is_active, mls_sentinel_lab_flag,"
                        + " lastupdated) VALUES (?, 'Kibuli Clinic', 'front.desk@kibuli.example.org', 'Y', 'N', now())",
                FACILITY);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, org_id, email, is_active,"
                + " mls_sentinel_lab_flag, lastupdated) VALUES (?, 'Maternity', ?, 'ward.desk@kibuli.example.org',"
                + " 'Y', 'N', now())", WARD, FACILITY);
        jdbcTemplate.update("INSERT INTO clinlims.organization_type (id, short_name, description, lastupdated)"
                + " VALUES (?, 'ogc1506 dept', 'ogc1506 dept', now())", WARD_TYPE);
        jdbcTemplate.update(
                "INSERT INTO clinlims.organization_organization_type (org_id, org_type_id)" + " VALUES (?, ?)", WARD,
                WARD_TYPE);
        long organizationRequester = TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID;
        jdbcTemplate.update(
                "INSERT INTO clinlims.sample_requester (id, sample_id, requester_id, requester_type_id,"
                        + " lastupdated) VALUES (?, 9301, ?, ?, now()), (?, 9301, ?, ?, now())",
                FACILITY, FACILITY, organizationRequester, WARD, WARD, organizationRequester);
        TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID = String.valueOf(WARD_TYPE);
        NotificationLog source = outbox.enqueue(
                new DeliveryRequest().setProduct(Product.ALERT).setRecipientType(NotificationRecipientType.FACILITY)
                        .setRecipientDisplayName("Kibuli Clinic").setRecipientRefId(String.valueOf(FACILITY))
                        .setSubject("Priority result").setMessage("A result needs your attention.")
                        .setReferenceAccession("V1RPT0000009301").addChannel(NotificationChannel.EMAIL));
        assertEquals(OverallStatus.SKIPPED, source.getOverallStatus());
        return source;
    }

    /**
     * OGC-1506 FR-B1: once report addresses are added, a resend of the skipped
     * facility alert goes to each of them: the facility's and those of the order's
     * ward, each once, every copy linked to the message it repeats.
     */
    @Test
    public void aResendOfASkippedFacilityAlertGoesToEveryReportAddressOfTheFacilityAndTheOrdersWard() throws Exception {
        NotificationLog source = alertSkippedForAFacilityWithNoReportAddress();
        jdbcTemplate.update("UPDATE clinlims.organization SET report_email = 'results@kibuli.example.org;"
                + "lab.head@kibuli.example.org' WHERE id = ?", FACILITY);
        jdbcTemplate.update("UPDATE clinlims.organization SET report_email = 'maternity@kibuli.example.org;"
                + "Results@kibuli.example.org' WHERE id = ?", WARD);

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals("results@kibuli.example.org", again.getRecipientEmail());
        assertEquals(OverallStatus.QUEUED, again.getOverallStatus());
        List<Map<String, Object>> copies = jdbcTemplate.queryForList("SELECT recipient_email, recipient_type,"
                + " recipient_ref_id, recipient_display_name FROM clinlims.notification_log WHERE resent_from_id = ?"
                + " ORDER BY id", source.getId());
        assertEquals(
                List.of("results@kibuli.example.org", "lab.head@kibuli.example.org", "maternity@kibuli.example.org"),
                copies.stream().map(row -> row.get("recipient_email")).toList());
        for (Map<String, Object> copy : copies) {
            assertEquals("FACILITY", copy.get("recipient_type"));
            assertEquals(String.valueOf(FACILITY), copy.get("recipient_ref_id"));
            assertEquals("Kibuli Clinic", copy.get("recipient_display_name"));
        }
    }

    /**
     * A ward turned off since the alert is not reached by its resend: with no
     * report address left on the facility itself, the resend is refused.
     */
    @Test
    public void aResendLeavesOutTheReportAddressesOfAWardTurnedOff() throws Exception {
        NotificationLog source = alertSkippedForAFacilityWithNoReportAddress();
        jdbcTemplate.update("UPDATE clinlims.organization SET report_email = 'maternity@kibuli.example.org',"
                + " is_active = 'N' WHERE id = ?", WARD);

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("an inactive ward is not a facility report address");
        } catch (IllegalArgumentException expected) {
            assertEquals("Kibuli Clinic still has no address for this channel. Add it, then resend.",
                    expected.getMessage());
        }
        assertEquals("nothing is queued", 1, messageCount());
    }

    @Test
    public void aResendToAFacilityThatStillHasNoReportAddressIsRefused_itsGeneralEmailIsNotUsed() throws Exception {
        NotificationLog source = alertSkippedForAFacilityWithNoReportAddress();

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("a facility is reached only at its report addresses");
        } catch (IllegalArgumentException expected) {
            assertEquals("Kibuli Clinic still has no address for this channel. Add it, then resend.",
                    expected.getMessage());
        }
        assertEquals("nothing is queued", 1, messageCount());
    }

    @Test
    public void aResendToAnInactiveFacilityIsRefused() throws Exception {
        NotificationLog source = alertSkippedForAFacilityWithNoReportAddress();
        jdbcTemplate.update("UPDATE clinlims.organization SET report_email = 'results@kibuli.example.org',"
                + " is_active = 'N' WHERE id = ?", FACILITY);

        try {
            outbox.resend(source.getId(), ADMIN);
            fail("nothing goes to an inactive facility");
        } catch (IllegalArgumentException expected) {
            assertEquals("Kibuli Clinic is inactive. Set them back to active, then resend.", expected.getMessage());
        }
        assertEquals("nothing is queued", 1, messageCount());
    }

    /**
     * A facility message that names no facility, such as an EQA follow-up to a
     * typed address, keeps the address it was given.
     */
    @Test
    public void aResendOfAFacilityMessageWithATypedAddressKeepsThatAddress() {
        NotificationLog source = outbox.enqueue(new DeliveryRequest().setProduct(Product.TRIGGER)
                .setEventCode("EQA_FOLLOWUP").setRecipientType(NotificationRecipientType.FACILITY)
                .setRecipientDisplayName("eqa@participant.example.org").setRecipientEmail("eqa@participant.example.org")
                .setSubject("EQA follow-up").setMessage("Please review.").addChannel(NotificationChannel.EMAIL));
        jdbcTemplate.update(
                "UPDATE clinlims.notification_log_channel SET status = 'SKIPPED'" + " WHERE notification_log_id = ?",
                source.getId());
        jdbcTemplate.update("UPDATE clinlims.notification_log SET overall_status = 'SKIPPED' WHERE id = ?",
                source.getId());

        NotificationLog again = outbox.resend(source.getId(), ADMIN);

        assertEquals("eqa@participant.example.org", again.getRecipientEmail());
        assertEquals(2, messageCount());
    }
}
