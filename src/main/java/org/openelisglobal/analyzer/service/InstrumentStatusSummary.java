package org.openelisglobal.analyzer.service;

/**
 * What a list or a dashboard card shows of an instrument's status: the status,
 * its first reason and how many stand, the earliest due check or due date
 * (never-done checks first), and the last completed maintenance event.
 * {@code status} is null for a retired instrument.
 *
 * @param nextDueState OVERDUE, DUE_SOON or NEVER_DONE when the next due needs
 *                     attention, else null
 */
public record InstrumentStatusSummary(String analyzerId, String status, int reasonCount, ServiceReasonView firstReason,
        String nextDueDate, String nextDueState, String nextDueEventType, String lastMaintenanceDate,
        String lastMaintenanceEventType) {
}
