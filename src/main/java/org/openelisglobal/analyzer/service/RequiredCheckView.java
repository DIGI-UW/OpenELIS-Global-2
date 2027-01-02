package org.openelisglobal.analyzer.service;

/**
 * A required check as the status panel shows it, with its state worked out for
 * today (RequiredCheckRules).
 */
public record RequiredCheckView(String id, String analyzerId, String eventTypeId, String eventTypeCode,
        String eventTypeLabel, String dueBy, Integer intervalValue, String intervalUnit,
        boolean outOfServiceWhenOverdue, boolean verificationRequired, String firstDueDate, boolean active,
        String state, String nextDueDate, String countingEventId, String underWorkEventId, String awaitingEventId) {
}
