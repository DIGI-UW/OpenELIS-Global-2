package org.openelisglobal.delivery.service;

import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationLog;

public interface RecipientAddressService {

    /**
     * The address the message's patient, ordering provider or distribution list
     * member has on file today for the channel, so a message skipped for want of
     * one can go once it is added. The recipient is the one the message was for;
     * rows written before that was kept fall back to the order's patient or
     * provider. Null for any other kind of recipient, or when there is still none.
     */
    String currentAddress(NotificationLog message, NotificationChannel channel);

    /**
     * Why nothing may be resent to the message's recipient today: the ordering
     * provider is turned off in Provider Management, or the distribution list
     * member or their list is turned off. Null when the recipient may be reached,
     * and for any other kind of recipient.
     */
    String turnedOffReason(NotificationLog message);
}
