package org.openelisglobal.dashboard.management.equipment;

/**
 * An analyzer's card on the Management Dashboard: its activity in the scope,
 * and its service status, next due check and last maintenance as
 * InstrumentServiceStatusService works them out (OGC-1015 FR-F4).
 */
public record AnalyzerActivity(String id, String name, long samples, String section, String lastActivityAt,
        String serviceStatus, String nextDueDate, String nextDueState, String nextDueEventType,
        String lastMaintenanceDate, String lastMaintenanceEventType) {
}
