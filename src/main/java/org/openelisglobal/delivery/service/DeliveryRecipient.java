package org.openelisglobal.delivery.service;

import org.openelisglobal.notification.valueholder.NotificationRecipientType;

/**
 * Who a message is for, as Sent Messages records it.
 *
 * @param type       the kind of recipient
 * @param name       the name Sent Messages shows; blank shows the address
 * @param refId      the id of the provider, patient or distribution list
 *                   member, so a resend reaches the same recipient (FR-A12);
 *                   null for a typed address
 * @param skipReason when set, every channel is written as Skipped with this
 *                   reason instead of being queued (FR-A9)
 */
public record DeliveryRecipient(NotificationRecipientType type, String name, String refId, String skipReason) {

    /** An address typed on the rule, with no record behind it. */
    public static DeliveryRecipient typedAddress() {
        return new DeliveryRecipient(NotificationRecipientType.TYPED_ADDRESS, null, null, null);
    }
}
