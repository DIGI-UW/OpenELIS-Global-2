package org.openelisglobal.delivery.service;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.delivery.dao.DeliveryQueueDAO.Claim;
import org.openelisglobal.delivery.dao.DeliveryQueueSearch;
import org.openelisglobal.delivery.dto.SentMessageDTO;
import org.openelisglobal.delivery.dto.SentMessagesPageDTO;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationLog;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;

/**
 * The persistent outbox: every message is written as a Sent Messages row before
 * anything is attempted, the worker claims due rows and records each attempt,
 * and Resend queues the same rendered text again.
 */
public interface DeliveryOutboxService {

    /** Writes one row with a channel row per requested channel and returns it. */
    NotificationLog enqueue(DeliveryRequest request);

    /**
     * Records a send that already happened synchronously (a channel test): one row
     * with the outcome and its single attempt.
     */
    NotificationLog recordImmediate(DeliveryRequest request, NotificationChannel channel, boolean success, String error,
            String gatewayMessageId);

    /**
     * Queues the same content again to the same recipient, linked to the source. A
     * message with no text, such as the patient's Skipped row of an alert rule with
     * no instruction to the patient, is refused: there is nothing to resend. So is
     * an alert row to a patient written before patients were sent the rule's
     * instruction: its text is the staff alert, which names the test and result.
     */
    NotificationLog resend(Long sourceLogId, String sysUserId);

    List<Claim> claim(String worker, int limit);

    /** Sends one claimed channel row and records the outcome. */
    void attempt(Claim claim, String worker);

    SentMessagesPageDTO list(DeliveryQueueSearch search, int page, int pageSize);

    Optional<SentMessageDTO> detail(Long id);

    /**
     * Whether the laboratory has set this channel up and switched it on, so a
     * product can decide not to queue what could never be sent.
     */
    boolean isChannelSetUp(NotificationChannel channel);

    /**
     * Holds the caller's transaction on one lab number until it ends, so a message
     * meant to go once for that lab number is checked and queued by one save at a
     * time.
     */
    void lockReference(String referenceAccession);

    /**
     * Whether a message with this product and event was already queued for this lab
     * number, to this kind of recipient, on this channel. A row that was skipped or
     * failed counts: it was the one attempt.
     */
    boolean hasQueued(NotificationLog.Product product, String eventCode, String referenceAccession,
            NotificationRecipientType recipientType, NotificationChannel channel);
}
