package org.openelisglobal.notifications.service;

import java.util.List;

/**
 * OGC-949 — pushes persistent notifications into the in-app header notification
 * bell (the {@code notifications} table read by NotificationRestController).
 * Used by the Alerts runtime (OGC-763) and by reflex/calculated-test creation
 * (OGC-764) so events surface beyond a transient browser toast.
 */
public interface HeaderNotificationService {

    /** Create a header notification for a single user (no-op if user missing). */
    void notifyUser(String userId, String message);

    /** Create a header notification for every user holding the given role. */
    void notifyRole(String roleName, String message);

    /**
     * Tell a user which orders a save added tests to: the message followed by each
     * order's accession number once (no-op when there is none).
     */
    void notifyOrders(String userId, String message, List<String> accessionNumbers);
}
