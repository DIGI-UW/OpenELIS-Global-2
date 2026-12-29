package org.openelisglobal.notifications.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The header bell notice a results save leaves when it added reflex or
 * calculated tests (OGC-1822 review round 3). One save of an order with about
 * ten calculated tests named the order once per test, the message outgrew its
 * 255-character column, and the save answered with an error after its results
 * were stored. Review round 4: a save covering about ten orders cut the notice
 * inside a lab number, with no word of the orders left out.
 */
public class HeaderNotificationServiceIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private HeaderNotificationService headerNotificationService;
    @Autowired
    private NotificationDAO notificationDAO;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    private JdbcTemplate jdbc;
    private String userId;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        reset(notificationDAO);
        userId = jdbc.queryForObject("SELECT min(id)::text FROM clinlims.system_user", String.class);
    }

    @After
    public void cleanup() {
        jdbc.update("DELETE FROM clinlims.notifications WHERE message LIKE 'HeaderNoticeTest%'");
    }

    @Test
    public void eachOrderIsNamedOnce() {
        List<String> accessions = new ArrayList<>(Collections.nCopies(10, "DEV01260000000003011"));
        accessions.add("DEV01260000000003012");
        accessions.add(null);
        accessions.add(" ");
        accessions.add("DEV01260000000003011");

        headerNotificationService.notifyOrders(userId, "HeaderNoticeTest created:", accessions);

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationDAO).save(saved.capture());
        assertEquals("HeaderNoticeTest created: DEV01260000000003011, DEV01260000000003012",
                saved.getValue().getMessage());
        assertEquals(userId, saved.getValue().getUser().getId());
    }

    @Test
    public void noOrderLeavesNoNotice() {
        headerNotificationService.notifyOrders(userId, "HeaderNoticeTest none:", List.of());
        headerNotificationService.notifyOrders(userId, "HeaderNoticeTest none:", null);
        headerNotificationService.notifyOrders(userId, "HeaderNoticeTest none:", List.of(" "));

        verify(notificationDAO, never()).save(any());
    }

    @Test
    public void aMessageLongerThanItsColumnIsStoredCutToFit() {
        String orders = IntStream.range(0, 20).mapToObj(n -> String.format("DEV0126000000000%04d", n))
                .collect(Collectors.joining(", "));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Notification notification = new Notification();
            notification.setMessage("HeaderNoticeTest many: " + orders);
            notification.setUser(entityManager.find(SystemUser.class, userId));
            notification.setCreatedDate(OffsetDateTime.now());
            entityManager.persist(notification);
        });

        List<String> stored = jdbc.queryForList(
                "SELECT message FROM clinlims.notifications WHERE message LIKE 'HeaderNoticeTest many:%'",
                String.class);
        assertEquals(1, stored.size());
        assertEquals(Notification.MESSAGE_LENGTH, stored.get(0).length());
        assertTrue(stored.get(0), stored.get(0).startsWith("HeaderNoticeTest many: DEV01260000000000000, "));
        assertTrue(stored.get(0), stored.get(0).endsWith("\u2026"));
    }

    @Test
    public void ordersThatDoNotFitAreCountedNotCut() {
        List<String> accessions = IntStream.range(0, 11).mapToObj(n -> String.format("DEV0126000000000%04d", n))
                .collect(Collectors.toList());

        headerNotificationService.notifyOrders(userId, "HeaderNoticeTest created:", accessions);

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationDAO).save(saved.capture());
        String message = saved.getValue().getMessage();
        assertTrue(message, message.length() <= Notification.MESSAGE_LENGTH);
        Matcher parts = Pattern.compile("HeaderNoticeTest created: (.+) and (\\d+) more").matcher(message);
        assertTrue(message, parts.matches());
        List<String> named = List.of(parts.group(1).split(", "));
        assertEquals(accessions.subList(0, named.size()), named);
        assertEquals(accessions.size() - named.size(), Integer.parseInt(parts.group(2)));
    }

    @Test
    public void entriesTooLongForTheNoticeAreOnlyCounted() {
        String entry = "X".repeat(Notification.MESSAGE_LENGTH);

        assertEquals("HeaderNoticeTest: and 2 more", NoticeText.listing("HeaderNoticeTest: ", List.of(entry, entry)));
        assertEquals("HeaderNoticeTest: A, B", NoticeText.listing("HeaderNoticeTest: ", List.of("A", "B")));
    }

    @Test
    public void theResultsSaveNoticesReadInFrench() {
        Locale french = Locale.FRENCH;

        assertEquals("Test(s) calcul\u00e9(s) cr\u00e9\u00e9(s) \u00e0 la saisie des r\u00e9sultats :",
                MessageUtil.getMessage("notification.calculated.created", french));
        assertEquals("Test(s) r\u00e9flexe(s) cr\u00e9\u00e9(s) \u00e0 la saisie des r\u00e9sultats :",
                MessageUtil.getMessage("notification.reflex.created", french));
        assertEquals("et 3 de plus", MessageUtil.getMessage("notification.list.more", new Object[] { 3 }, french));
        assertTrue(MessageUtil.getMessage("notification.result.stat", french).startsWith("Les r\u00e9sultats"));
        assertTrue(MessageUtil.getMessage("notification.eorder.stat", new Object[] { "EXT-1" }, french)
                .startsWith("Une commande entrante avec l'ID externe EXT-1 "));
    }
}
