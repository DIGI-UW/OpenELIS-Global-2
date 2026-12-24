package org.openelisglobal.notification.service;

import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;

public interface TestNotificationService {

    /**
     * After a save that released results has committed: queues each released test's
     * own notices, and the one ready notice to the patient and to the ordering
     * provider once every counted test of the order is released.
     */
    void notifyReleased(ResultsValidatedEvent event);
}
