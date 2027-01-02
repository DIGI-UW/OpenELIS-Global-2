package org.openelisglobal.analyzer.service;

/**
 * One reason an instrument is out of service. {@code code} names the
 * analyzer.service.reason.* message the screens show with these values;
 * {@code text} is the same sentence in English for alerts and the audit trail.
 */
public record ServiceReasonView(String code, String text, String date, String checkId, String eventId,
        String eventTypeLabel, String certificateNumber, String userName, String note) {
}
