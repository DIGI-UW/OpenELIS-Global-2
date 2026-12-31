package org.openelisglobal.notifications.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.CompletableFuture;
import org.apache.http.HttpResponse;
import org.apache.http.HttpVersion;
import org.apache.http.message.BasicHttpResponse;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.dao.NotificationSubscriptionDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Notify User saves the notification, then tries the user's device. The sender
 * learns whether the device was reached, and a push service that never answers
 * cannot hold the request.
 */
@RunWith(MockitoJUnitRunner.class)
public class NotificationRestControllerPushTest {

    @Mock
    private NotificationDAO notificationDAO;
    @Mock
    private SystemUserService systemUserService;
    @Mock
    private NotificationSubscriptionDAO notificationSubscriptionDAO;

    @InjectMocks
    private NotificationRestController controller;

    @Test
    public void aUserWithoutAPushSubscriptionGetsTheNotificationSaved() {
        when(notificationSubscriptionDAO.getNotificationSubscriptionByUserId(7L)).thenReturn(null);
        Notification notification = new Notification();
        notification.setMessage("Calibrate the analyzer");

        ResponseEntity<?> response = controller.saveNotification("7", notification);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(notificationDAO).save(notification);
    }

    @Test(timeout = 10_000)
    public void aPushServiceThatNeverAnswersIsGivenUpOn() throws Exception {
        controller.pushTimeoutSeconds = 1;
        CompletableFuture<HttpResponse> sending = new CompletableFuture<>();

        long start = System.nanoTime();
        ResponseEntity<String> response = controller.deliver(sending);

        assertEquals(HttpStatus.GATEWAY_TIMEOUT, response.getStatusCode());
        assertTrue(response.getBody(), response.getBody().contains("did not answer within 1 seconds"));
        assertTrue("the send is cancelled", sending.isCancelled());
        assertTrue("returns after the timeout", System.nanoTime() - start < 5_000_000_000L);
    }

    @Test
    public void anAcceptedPushIsReportedAsSent() throws Exception {
        ResponseEntity<String> response = controller.deliver(answered(201, "Created"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    public void aPushTheServiceRefusesIsReportedAsNotDelivered() throws Exception {
        ResponseEntity<String> response = controller.deliver(answered(410, "Gone"));

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertTrue(response.getBody(), response.getBody().contains("410 Gone"));
    }

    @Test
    public void aPushThatFailsIsReportedAsNotDelivered() throws Exception {
        CompletableFuture<HttpResponse> sending = new CompletableFuture<>();
        sending.completeExceptionally(new java.net.ConnectException("Connection refused"));

        ResponseEntity<String> response = controller.deliver(sending);

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertTrue(response.getBody(), response.getBody().contains("Connection refused"));
    }

    private static CompletableFuture<HttpResponse> answered(int status, String reason) {
        return CompletableFuture.completedFuture(new BasicHttpResponse(HttpVersion.HTTP_1_1, status, reason));
    }
}
