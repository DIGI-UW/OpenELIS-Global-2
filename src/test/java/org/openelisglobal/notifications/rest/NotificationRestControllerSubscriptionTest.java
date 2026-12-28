package org.openelisglobal.notifications.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.dao.NotificationSubscriptionDAO;
import org.openelisglobal.notifications.entity.NotificationSubscriptions;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * The notifications panel asks for the user's push subscription each time it
 * opens. A user who has not subscribed is answered with an empty object, not a
 * 404 the browser reports as a failed request, and a subscribed user with the
 * subscription's endpoint, never its keys.
 */
@RunWith(MockitoJUnitRunner.class)
public class NotificationRestControllerSubscriptionTest {

    @Mock
    private NotificationDAO notificationDAO;
    @Mock
    private SystemUserService systemUserService;
    @Mock
    private NotificationSubscriptionDAO notificationSubscriptionDAO;

    @InjectMocks
    private NotificationRestController controller;

    @Test
    public void aUserWithoutASubscriptionIsAnsweredWithAnEmptyObject() {
        when(notificationSubscriptionDAO.getNotificationSubscriptionByUserId(7L)).thenReturn(null);

        ResponseEntity<?> response = controller.getSubscriptionDetails(requestFrom(7));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of(), response.getBody());
    }

    @Test
    public void aSubscribedUserIsAnsweredWithTheEndpointOnly() {
        NotificationSubscriptions subscription = new NotificationSubscriptions();
        subscription.setPfEndpoint("https://push.example.org/abc");
        subscription.setPfP256dh("p256dh-key");
        subscription.setPfAuth("auth-secret");
        when(notificationSubscriptionDAO.getNotificationSubscriptionByUserId(7L)).thenReturn(subscription);

        ResponseEntity<?> response = controller.getSubscriptionDetails(requestFrom(7));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of("pfEndpoint", "https://push.example.org/abc"), response.getBody());
    }

    @Test
    public void unsubscribingRemovesEverySubscriptionTheUserHolds() {
        when(notificationSubscriptionDAO.getNotificationSubscriptionByUserId(7L))
                .thenReturn(new NotificationSubscriptions());

        ResponseEntity<?> response = controller.unsubscribe(requestFrom(7));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(notificationSubscriptionDAO).deleteByUserId(7L);
    }

    @Test
    public void unsubscribingWithoutASubscriptionRemovesNothing() {
        when(notificationSubscriptionDAO.getNotificationSubscriptionByUserId(7L)).thenReturn(null);

        ResponseEntity<?> response = controller.unsubscribe(requestFrom(7));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        verify(notificationSubscriptionDAO, never()).deleteByUserId(7L);
    }

    private static MockHttpServletRequest requestFrom(int userId) {
        UserSessionData session = new UserSessionData();
        session.setSytemUserId(userId);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(IActionConstants.USER_SESSION_DATA, session);
        return request;
    }
}
