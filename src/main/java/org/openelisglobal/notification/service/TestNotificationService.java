package org.openelisglobal.notification.service;

import java.util.Collection;
import java.util.Set;
import org.openelisglobal.notification.valueholder.NotificationChannel;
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

    /**
     * OGC-1506 FR-F6: the channels on which a release of this analysis sends the
     * patient its result: each box ticked for its test at order entry with "Include
     * the result", on a channel that is set up, for a test the lab does not keep to
     * a ready notice. An alert rule's instruction to the patient about the result
     * goes inside that message on these channels, never beside it. An order without
     * the patient boxes, and an id that names no analysis, have none.
     */
    Set<NotificationChannel> patientResultChannels(String analysisId);
}
