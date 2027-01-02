package org.openelisglobal.analyzer.service;

import java.util.List;

/**
 * The events in the Maintenance page's scope and the counts its summary strip
 * shows: checks and next due dates already passed (never-done checks included),
 * due within 7 days, due within 30 days, and instruments out of service.
 * Counted over instruments that are not retired, from the same due dates the
 * alerts use.
 */
public record MaintenanceLog(List<MaintenanceEventView> events, int overdue, int dueSoon, int dueIn30Days,
        int outOfService) {

    public MaintenanceLog {
        events = events == null ? List.of() : List.copyOf(events);
    }
}
