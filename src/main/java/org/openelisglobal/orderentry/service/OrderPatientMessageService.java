package org.openelisglobal.orderentry.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.audittrail.action.workers.AuditTrailItem;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.orderentry.form.PatientMessageChoice;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent.Channel;

/**
 * The patient's agreement to messages from the lab, per test of an order, as
 * ticked in the order's patient messages block (OGC-1506 FR-F1). The tick is
 * the consent: who ticked or unticked a box, and when, shows in the order
 * history.
 */
public interface OrderPatientMessageService {

    /**
     * The patient's choices for the order, one per test, each with the test's name.
     * An order saved before the block existed has none of its own; it shows the
     * patient boxes ticked for its tests by the earlier order entry, so an edit
     * keeps them. An order made with the block shows only its own choices, none
     * when it was saved before it had a test.
     */
    List<PatientMessageChoice> choicesFor(String sampleId);

    /**
     * Stores the choices for the listed tests of the order and records every box
     * that changed, with the user. Null leaves the order as it is. Any list, even
     * an empty one, marks the order as made with the block. A test that is not on
     * the order, or listed twice, is left out; a test the list leaves out keeps
     * what it had.
     */
    void saveChoices(String sampleId, List<PatientMessageChoice> choices, String sysUserId);

    /**
     * Whether the order's patient messages follow its boxes: the order was made
     * with the block, or has choices of its own. An order that does not still
     * follows the earlier message settings of its tests.
     */
    boolean followsBoxes(String sampleId);

    /**
     * The tests requested at Enter Order that have no analysis yet, as id and name:
     * an order not yet collected carries them in its requests only.
     */
    List<IdValuePair> testsAwaitingCollection(String sampleId);

    /**
     * The order's own choices by test id. Empty for an order saved before the block
     * existed, whose messages still follow the earlier settings.
     */
    Map<String, PatientMessageChoice> storedChoices(String sampleId);

    /**
     * The channels, SMS and EMAIL, each of the order's results was sent to the
     * patient on, by analysis id. A result never sent is absent.
     */
    Map<String, Set<Channel>> resultChannelsSent(String sampleId);

    /**
     * Records that a result's message reached the patient's outbox on the channel,
     * SMS or EMAIL. Any other channel is ignored.
     */
    void recordResultSent(String analysisId, Channel channel);

    /** One order history entry for each tick and untick, with the user and time. */
    List<AuditTrailItem> auditTrailItems(String sampleId);
}
