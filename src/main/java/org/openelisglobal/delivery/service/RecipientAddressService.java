package org.openelisglobal.delivery.service;

import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;

public interface RecipientAddressService {

    /**
     * The address the order's patient or ordering provider has on file today for
     * the channel, so a message skipped for want of one can go once it is added.
     * Null for any other kind of recipient, or when there is still none.
     */
    String currentAddress(String referenceAccession, NotificationRecipientType recipientType,
            NotificationChannel channel);

    /**
     * Whether the order's ordering provider is turned off in Provider Management
     * today, so nothing is resent to them until they are active again. False for
     * any other kind of recipient.
     */
    boolean recipientTurnedOff(String referenceAccession, NotificationRecipientType recipientType);
}
