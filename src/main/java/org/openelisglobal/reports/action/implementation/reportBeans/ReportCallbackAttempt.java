package org.openelisglobal.reports.action.implementation.reportBeans;

/**
 * One critical-value callback attempt in the attempts appendix (FRS OGC-1111
 * FR-A34), printed when a result needed more than one attempt.
 *
 * @param test   the result row's test name
 * @param value  the value called, with its unit
 * @param status {@code CONFIRMED}, {@code REACHED_NO_READBACK} or
 *               {@code UNABLE_TO_REACH}
 */
public record ReportCallbackAttempt(String test, String value, String recipient, String loggedAt, String loggedBy,
        String status) {
}
