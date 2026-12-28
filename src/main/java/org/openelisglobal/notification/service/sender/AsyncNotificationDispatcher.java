package org.openelisglobal.notification.service.sender;

import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.delivery.service.DeliveryOutboxService;
import org.openelisglobal.delivery.service.DeliveryRecipient;
import org.openelisglobal.delivery.service.DeliveryRequest;
import org.openelisglobal.notification.valueholder.EmailNotification;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationLog.Product;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.notification.valueholder.RemoteNotification;
import org.openelisglobal.notification.valueholder.SMSNotification;
import org.openelisglobal.notification.valueholder.WhatsAppNotification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Queues an already-rendered {@link RemoteNotification} in the delivery outbox,
 * so an alert's email or SMS never blocks result entry and is recorded, retried
 * and visible in Sent Messages like every other message.
 */
@Component
public class AsyncNotificationDispatcher {

    @Autowired
    private DeliveryOutboxService outbox;

    public void dispatch(RemoteNotification notification) {
        dispatch(notification, null, null, NotificationRecipientType.TYPED_ADDRESS, null);
    }

    /**
     * Queues the notification under product Alert with the rule that raised it and
     * the order it concerns.
     */
    public void dispatch(RemoteNotification notification, String ruleName, String accession,
            NotificationRecipientType recipientType, String sysUserId) {
        dispatch(notification, ruleName, accession, recipientType, null, sysUserId);
    }

    /**
     * As
     * {@link #dispatch(RemoteNotification, String, String, NotificationRecipientType, String)},
     * naming the recipient in Sent Messages; a blank name shows the address.
     */
    public void dispatch(RemoteNotification notification, String ruleName, String accession,
            NotificationRecipientType recipientType, String recipientName, String sysUserId) {
        dispatch(notification, ruleName, accession, new DeliveryRecipient(recipientType, recipientName, null, null),
                sysUserId);
    }

    /**
     * As
     * {@link #dispatch(RemoteNotification, String, String, NotificationRecipientType, String, String)},
     * for the recipient given: its kind, the name Sent Messages shows, the record a
     * resend goes back to, and a skip reason that writes the row as Skipped instead
     * of queuing it. A message to the patient is the rule's instruction, never the
     * alert, so its row carries its own event.
     */
    public void dispatch(RemoteNotification notification, String ruleName, String accession,
            DeliveryRecipient recipient, String sysUserId) {
        if (notification == null) {
            return;
        }
        DeliveryRecipient to = recipient == null ? DeliveryRecipient.typedAddress() : recipient;
        NotificationRecipientType type = to.type() == null ? NotificationRecipientType.TYPED_ADDRESS : to.type();
        DeliveryRequest request = new DeliveryRequest().setProduct(Product.ALERT)
                .setEventCode(type == NotificationRecipientType.PATIENT ? DeliveryRequest.PATIENT_INSTRUCTION_EVENT
                        : DeliveryRequest.ALERT_EVENT)
                .setRuleName(ruleName).setReferenceAccession(accession).setRecipientType(type)
                .setRecipientRefId(to.refId()).setSubject(notification.getSubject())
                .setMessage(notification.getMessage()).setSentByUserId(sysUserId).setSkipReason(to.skipReason());
        if (notification instanceof EmailNotification email) {
            request.setRecipientEmail(email.getRecipientEmailAddress())
                    .setRecipientDisplayName(email.getRecipientEmailAddress()).addChannel(NotificationChannel.EMAIL);
        } else if (notification instanceof SMSNotification sms) {
            request.setRecipientPhone(sms.getReceiverPhoneNumber())
                    .setRecipientDisplayName(sms.getReceiverPhoneNumber()).addChannel(NotificationChannel.SMS);
        } else if (notification instanceof WhatsAppNotification whatsApp) {
            request.setRecipientPhone(whatsApp.getReceiverPhoneNumber())
                    .setRecipientDisplayName(whatsApp.getReceiverPhoneNumber())
                    .addChannel(NotificationChannel.WHATSAPP);
        } else {
            return;
        }
        if (to.name() != null && !to.name().isBlank()) {
            request.setRecipientDisplayName(to.name().trim());
        }
        try {
            outbox.enqueue(request);
        } catch (RuntimeException e) {
            LogEvent.logError(e);
        }
    }
}
