package org.openelisglobal.analyzer.service;

import java.math.BigDecimal;

/**
 * A maintenance event as the Maintenance page shows it, with names resolved.
 * {@code dueState} is OVERDUE or DUE_SOON only on the event whose next due date
 * is the one that counts for its instrument and type, and null otherwise.
 * {@code version} changes whenever the stored event does; Verify sends it back
 * so that what is signed is what the verifier saw.
 */
public record MaintenanceEventView(String id, String analyzerId, String analyzerName, String analyzerKind,
        String eventTypeId, String eventTypeCode, String eventType, String performedDate, String performedByUserId,
        String performedByName, String vendor, String outcome, BigDecimal downtimeHours, BigDecimal cost,
        String partsReplaced, String notes, String nextDueDate, String dueState, String certificateNumber,
        String certificateIssuer, String certificateFileName, String correctsEventId, String loggedByUserId,
        String loggedByName, String loggedAt, String verifiedByUserId, String verifiedByName, String verifiedAt,
        boolean archived, String archivedByName, String archivedAt, String version) {
}
