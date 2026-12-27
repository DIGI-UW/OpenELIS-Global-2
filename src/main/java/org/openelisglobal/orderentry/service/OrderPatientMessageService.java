package org.openelisglobal.orderentry.service;

import java.util.List;
import java.util.Map;
import org.openelisglobal.audittrail.action.workers.AuditTrailItem;
import org.openelisglobal.orderentry.form.PatientMessageChoice;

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
     * keeps them.
     */
    List<PatientMessageChoice> choicesFor(String sampleId);

    /**
     * Stores the choices for the listed tests of the order and records every box
     * that changed, with the user. Null leaves the order as it is. A test that is
     * not on the order, or listed twice, is left out; a test the list leaves out
     * keeps what it had.
     */
    void saveChoices(String sampleId, List<PatientMessageChoice> choices, String sysUserId);

    /**
     * The order's own choices by test id. Empty for an order saved before the block
     * existed, whose messages still follow the earlier settings.
     */
    Map<String, PatientMessageChoice> storedChoices(String sampleId);

    /** One order history entry for each tick and untick, with the user and time. */
    List<AuditTrailItem> auditTrailItems(String sampleId);
}
