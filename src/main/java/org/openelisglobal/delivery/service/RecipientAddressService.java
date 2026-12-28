package org.openelisglobal.delivery.service;

import java.util.List;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationLog;

public interface RecipientAddressService {

    /**
     * The address the message's patient, ordering provider, distribution list
     * member or order's facility has on file today for the channel, so a message
     * skipped for want of one can go once it is added. The recipient is the one the
     * message was for; rows written before that was kept fall back to the order's
     * patient or provider. Null for any other kind of recipient, or when there is
     * still none.
     */
    String currentAddress(NotificationLog message, NotificationChannel channel);

    /**
     * Every address the message's recipient has on file today for the channel: the
     * one {@link #currentAddress} gives, or for the order's facility each of its
     * report email addresses and those of the order's ward (OGC-1506 FR-B1). Empty
     * when there is none.
     */
    List<String> currentAddresses(NotificationLog message, NotificationChannel channel);

    /**
     * Why nothing may be resent to the message's recipient today: the ordering
     * provider is turned off in Provider Management, the distribution list member
     * or their list is turned off, or the order's facility is inactive. Null when
     * the recipient may be reached, and for any other kind of recipient.
     */
    String turnedOffReason(NotificationLog message);
}
