package org.openelisglobal.notifications.dao;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.notifications.entity.NotificationSubscriptions;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A user's push subscription is found by the user's id, so the notifications
 * panel, the push sender and unsubscribe see it, and subscribing again replaces
 * it instead of adding a row.
 */
public class NotificationSubscriptionDAOTest extends BaseWebContextSensitiveTest {

    private static final long USER = 9402L;
    private static final long OTHER = 9403L;

    @Autowired
    private NotificationSubscriptionDAO subscriptionDAO;

    @Autowired
    private SystemUserService systemUserService;

    @Before
    public void addUsers() {
        cleanup();
        for (long id : new long[] { USER, OTHER }) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active,"
                            + " is_employee, lastupdated) VALUES (?, ?, 'Push', 'User', 'Y', 'Y', NOW())",
                    id, "push" + id);
        }
    }

    @After
    public void cleanup() {
        jdbcTemplate.update("DELETE FROM clinlims.notification_subscriptions WHERE user_id IN (?, ?)", USER, OTHER);
        jdbcTemplate.update("DELETE FROM clinlims.system_user WHERE id IN (?, ?)", USER, OTHER);
    }

    @Test
    public void aStoredSubscriptionIsFoundByItsUser() {
        store(USER, "https://push.example.org/a");

        assertEquals("https://push.example.org/a",
                subscriptionDAO.getNotificationSubscriptionByUserId(USER).getPfEndpoint());
        assertNull(subscriptionDAO.getNotificationSubscriptionByUserId(OTHER));
    }

    @Test
    public void subscribingAgainReplacesTheSubscription() {
        store(USER, "https://push.example.org/a");

        subscriptionDAO.saveOrUpdate(subscription("https://push.example.org/b"));

        assertEquals(Integer.valueOf(1), rows(USER));
        assertEquals("https://push.example.org/b",
                subscriptionDAO.getNotificationSubscriptionByUserId(USER).getPfEndpoint());
    }

    @Test
    public void unsubscribingRemovesOnlyThatUsersSubscription() {
        store(USER, "https://push.example.org/a");
        store(OTHER, "https://push.example.org/other");

        subscriptionDAO.deleteByUserId(USER);

        assertEquals(Integer.valueOf(0), rows(USER));
        assertEquals(Integer.valueOf(1), rows(OTHER));
    }

    private NotificationSubscriptions subscription(String endpoint) {
        NotificationSubscriptions subscription = new NotificationSubscriptions();
        subscription.setUser(systemUserService.getUserById(String.valueOf(USER)));
        subscription.setPfEndpoint(endpoint);
        subscription.setPfP256dh("p256dh");
        subscription.setPfAuth("auth");
        return subscription;
    }

    private void store(long userId, String endpoint) {
        jdbcTemplate.update("INSERT INTO clinlims.notification_subscriptions (pf_endpoint, pf_p256dh, pf_auth, user_id)"
                + " VALUES (?, 'p256dh', 'auth', ?)", endpoint, userId);
    }

    private Integer rows(long userId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.notification_subscriptions WHERE user_id = ?",
                Integer.class, userId);
    }
}
