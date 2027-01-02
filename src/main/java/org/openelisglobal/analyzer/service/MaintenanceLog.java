package org.openelisglobal.analyzer.service;

import java.util.List;

/**
 * The events in the Maintenance page's scope and the counts its summary strip
 * shows: next due dates already passed, due within 7 days, due within 30 days.
 * Counted over instruments that are not retired, from the same due dates the
 * alerts use.
 */
public record MaintenanceLog(List<MaintenanceEventView> events, int overdue, int dueSoon, int dueIn30Days) {

    public MaintenanceLog {
        events = events == null ? List.of() : List.copyOf(events);
    }
}
