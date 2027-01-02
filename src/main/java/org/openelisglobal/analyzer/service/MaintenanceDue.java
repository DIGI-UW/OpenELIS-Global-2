package org.openelisglobal.analyzer.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.MaintenanceOutcome;

/**
 * The one rule for which next due date counts (OGC-1015 FR-C4 as slice 2 can
 * apply it before required checks exist). Per instrument and event type, walk
 * its events that are neither archived nor replaced by a live correction,
 * newest performed first: the first one with a next due date carries the due
 * date that counts; a Completed event with no next due date before it means
 * nothing is due. An In progress, Failed or Needs follow-up event without a
 * date does not end the wait for the last due date. The summary strip, the row
 * colours and the due alerts all read this.
 */
public final class MaintenanceDue {

    public static final int DUE_SOON_DAYS = 7;

    public static final int DUE_WITHIN_DAYS = 30;

    public enum State {
        OVERDUE, DUE_SOON
    }

    private MaintenanceDue() {
    }

    /**
     * The events carrying the due date that counts, one at most per instrument and
     * type.
     *
     * @param eventsNewestFirst the events, archived ones included so a chain of
     *                          corrections is seen whole, newest performed first
     *                          (ties newest id first)
     */
    public static List<AnalyzerMaintenanceEvent> current(List<AnalyzerMaintenanceEvent> eventsNewestFirst) {
        Set<String> corrected = corrected(eventsNewestFirst);
        Map<String, AnalyzerMaintenanceEvent> byGroup = new LinkedHashMap<>();
        Map<String, Boolean> settled = new LinkedHashMap<>();
        for (AnalyzerMaintenanceEvent event : eventsNewestFirst) {
            if (event.isArchived() || corrected.contains(event.getId())) {
                continue;
            }
            String group = event.getAnalyzerId() + "|" + event.getEventTypeId();
            if (settled.containsKey(group)) {
                continue;
            }
            if (event.getNextDueDate() != null) {
                byGroup.put(group, event);
                settled.put(group, Boolean.TRUE);
            } else if (event.getOutcome() == MaintenanceOutcome.COMPLETED) {
                settled.put(group, Boolean.TRUE);
            }
        }
        return new ArrayList<>(byGroup.values());
    }

    /**
     * The ids of events that a correction which is not archived replaces: a
     * corrected event no longer counts, whatever its date, type or outcome, and
     * counts again once its correction is archived. A live correction replaces the
     * whole chain before it: when C corrects B and B corrects A, A stays replaced
     * after B is archived. Pass archived events too, or such a chain is cut at the
     * archived one.
     */
    public static Set<String> corrected(List<AnalyzerMaintenanceEvent> events) {
        Map<String, String> correctsById = new HashMap<>();
        for (AnalyzerMaintenanceEvent event : events) {
            if (event.getCorrectsEventId() != null) {
                correctsById.put(event.getId(), event.getCorrectsEventId());
            }
        }
        Set<String> corrected = new HashSet<>();
        for (AnalyzerMaintenanceEvent event : events) {
            if (event.isArchived()) {
                continue;
            }
            String replaced = event.getCorrectsEventId();
            while (replaced != null && corrected.add(replaced)) {
                replaced = correctsById.get(replaced);
            }
        }
        return corrected;
    }

    /**
     * Overdue once the due date has passed, due soon from 7 days before it through
     * the due date itself; null when further off.
     */
    public static State state(LocalDate dueDate, LocalDate today) {
        if (dueDate == null) {
            return null;
        }
        if (dueDate.isBefore(today)) {
            return State.OVERDUE;
        }
        if (!dueDate.isAfter(today.plusDays(DUE_SOON_DAYS))) {
            return State.DUE_SOON;
        }
        return null;
    }
}
