package org.openelisglobal.notification.service;

import java.util.Collection;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;

public interface TestNotificationService {

    /**
     * After a save that released results has committed: queues each released test's
     * own notices, and the one ready notice to the patient and to the ordering
     * provider once every counted test of the order is released.
     */
    void notifyReleased(ResultsValidatedEvent event);

    /**
     * After a save that moved tests to released, canceled or rejected has
     * committed, whatever screen or workflow made the change: queues the ready
     * notice of each of their orders that this change completed. An order whose
     * last open test is canceled or rejected, or released by microbiology or
     * pathology, then gets its notice too. Queues no test's own notice.
     */
    void notifyOrdersSettled(Collection<String> analysisIds);
}
