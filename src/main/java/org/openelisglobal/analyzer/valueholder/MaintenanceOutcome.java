package org.openelisglobal.analyzer.valueholder;

/**
 * How a maintenance event ended (OGC-1015 FR-B3). Only a completed event can be
 * verified, and only a completed event with no next due date ends the wait for
 * its type.
 */
public enum MaintenanceOutcome {
    COMPLETED, IN_PROGRESS, FAILED, NEEDS_FOLLOW_UP
}
