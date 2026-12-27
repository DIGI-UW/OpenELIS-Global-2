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
}
