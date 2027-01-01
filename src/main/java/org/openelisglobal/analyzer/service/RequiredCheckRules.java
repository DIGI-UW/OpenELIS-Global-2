package org.openelisglobal.analyzer.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.AnalyzerRequiredCheck;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceRemoval;
import org.openelisglobal.analyzer.valueholder.MaintenanceOutcome;

/**
 * The one place a required check's state and an instrument's service status are
 * worked out (OGC-1015 FR-C2, FR-C3, FR-D1, FR-D2, FR-D5). Every screen, alert
 * and report reads the result; none derives it.
 *
 * <p>
 * A check's events are the instrument's events of the check's type that are
 * neither archived nor replaced by a live correction (MaintenanceDue#corrected,
 * which follows a chain of corrections through archived ones, so callers pass
 * archived events too). The event that satisfies it is the newest Completed
 * one, verified when the check requires it; for a certificate check it must
 * also carry a Valid until date. The next due date is that Valid until, or the
 * event's date plus the interval. With no satisfying event the first due date
 * counts, and without one the check is Never done and overdue from the day it
 * is added. A check is overdue the day after its due date, as a certificate is
 * valid through its Valid until date.
 */
public final class RequiredCheckRules {

    public enum CheckState {
        CURRENT, DUE_SOON, OVERDUE, NEVER_DONE, AWAITING_VERIFICATION, IN_PROGRESS, FAILED
    }

    public enum ReasonCode {
        CERT_EXPIRED("certExpired"), CHECK_OVERDUE("checkOverdue"), NEVER_DONE("neverDone"),
        CHECK_IN_PROGRESS("checkInProgress"), CHECK_FAILED("checkFailed"), MANUAL("manual");

        private final String key;

        ReasonCode(String key) {
            this.key = key;
        }

        /** The suffix of the analyzer.service.reason.* message key. */
        public String key() {
            return key;
        }
    }

    /**
     * A check worked out for one day.
     *
     * @param dueDate   the next due date; null when the check was never done and
     *                  has no first due date
     * @param lapsed    overdue or never done, whatever else is going on
     * @param counting  the event that satisfies the check, or null
     * @param underWork the newest event when it is In progress or Failed, else null
     * @param awaiting  the newest Completed event when it still waits for the
     *                  verification the check requires, else null
     */
    public record Evaluation(AnalyzerRequiredCheck check, CheckState state, LocalDate dueDate, boolean lapsed,
            AnalyzerMaintenanceEvent counting, AnalyzerMaintenanceEvent underWork, AnalyzerMaintenanceEvent awaiting) {
    }

    /**
     * One reason an instrument is out of service.
     *
     * @param date the day the reason took effect: the first day overdue, the day an
     *             event was performed, the day a never-done check was added, or the
     *             day a user took the instrument out
     */
    public record Reason(ReasonCode code, AnalyzerRequiredCheck check, AnalyzerMaintenanceEvent event,
            AnalyzerServiceRemoval removal, LocalDate date) {
    }

    private RequiredCheckRules() {
    }

    /**
     * @param eventsNewestFirst the instrument's events, newest performed first
     *                          (ties newest id first); other instruments' events,
     *                          other types, archived events and events a live
     *                          correction among them replaces are ignored
     */
    public static Evaluation evaluate(AnalyzerRequiredCheck check, List<AnalyzerMaintenanceEvent> eventsNewestFirst,
            LocalDate today) {
        Set<String> corrected = MaintenanceDue.corrected(eventsNewestFirst);
        List<AnalyzerMaintenanceEvent> events = new ArrayList<>();
        for (AnalyzerMaintenanceEvent event : eventsNewestFirst) {
            if (!event.isArchived() && !corrected.contains(event.getId())
                    && check.getAnalyzerId().equals(event.getAnalyzerId())
                    && check.getEventTypeId().equals(event.getEventTypeId())) {
                events.add(event);
            }
        }
        AnalyzerMaintenanceEvent newest = events.isEmpty() ? null : events.get(0);
        AnalyzerMaintenanceEvent underWork = newest != null && (newest.getOutcome() == MaintenanceOutcome.IN_PROGRESS
                || newest.getOutcome() == MaintenanceOutcome.FAILED) ? newest : null;
        AnalyzerMaintenanceEvent newestCompleted = events.stream()
                .filter(event -> event.getOutcome() == MaintenanceOutcome.COMPLETED).findFirst().orElse(null);
        AnalyzerMaintenanceEvent awaiting = newestCompleted != null && check.isVerificationRequired()
                && !newestCompleted.isVerified() ? newestCompleted : null;
        AnalyzerMaintenanceEvent counting = events.stream().filter(event -> satisfies(check, event)).findFirst()
                .orElse(null);
        LocalDate dueDate = counting != null ? dueDateOf(check, counting) : check.getFirstDueDate();
        boolean lapsed = dueDate == null || dueDate.isBefore(today);
        CheckState state;
        if (underWork != null) {
            state = underWork.getOutcome() == MaintenanceOutcome.FAILED ? CheckState.FAILED : CheckState.IN_PROGRESS;
        } else if (awaiting != null) {
            state = CheckState.AWAITING_VERIFICATION;
        } else if (dueDate == null) {
            state = CheckState.NEVER_DONE;
        } else if (lapsed) {
            state = CheckState.OVERDUE;
        } else if (!dueDate.isAfter(today.plusDays(MaintenanceDue.DUE_SOON_DAYS))) {
            state = CheckState.DUE_SOON;
        } else {
            state = CheckState.CURRENT;
        }
        return new Evaluation(check, state, dueDate, lapsed, counting, underWork, awaiting);
    }

    /** Whether an event of the check's type satisfies it. */
    public static boolean satisfies(AnalyzerRequiredCheck check, AnalyzerMaintenanceEvent event) {
        if (event.isArchived() || event.getOutcome() != MaintenanceOutcome.COMPLETED) {
            return false;
        }
        if (check.isVerificationRequired() && !event.isVerified()) {
            return false;
        }
        return check.getDueBy() != AnalyzerRequiredCheck.DueBy.CERTIFICATE || event.getNextDueDate() != null;
    }

    /** The next due date an event that satisfies the check gives it. */
    public static LocalDate dueDateOf(AnalyzerRequiredCheck check, AnalyzerMaintenanceEvent event) {
        if (check.getDueBy() == AnalyzerRequiredCheck.DueBy.CERTIFICATE) {
            return event.getNextDueDate();
        }
        int interval = check.getIntervalValue() == null ? 0 : check.getIntervalValue();
        return check.getIntervalUnit() == AnalyzerRequiredCheck.IntervalUnit.MONTHS
                ? event.getPerformedDate().plusMonths(interval)
                : event.getPerformedDate().plusDays(interval);
    }

    /**
     * Every reason that stands, in the order the status panel lists them: each
     * check that takes the instrument out of service when overdue adds its In
     * progress or Failed event and its lapse, then the manual removal.
     */
    public static List<Reason> reasons(List<Evaluation> evaluations, AnalyzerServiceRemoval openRemoval) {
        List<Reason> reasons = new ArrayList<>();
        for (Evaluation evaluation : evaluations) {
            AnalyzerRequiredCheck check = evaluation.check();
            if (!check.isActive() || !check.isOutOfServiceWhenOverdue()) {
                continue;
            }
            AnalyzerMaintenanceEvent underWork = evaluation.underWork();
            if (underWork != null) {
                reasons.add(new Reason(underWork.getOutcome() == MaintenanceOutcome.FAILED ? ReasonCode.CHECK_FAILED
                        : ReasonCode.CHECK_IN_PROGRESS, check, underWork, null, underWork.getPerformedDate()));
            }
            if (!evaluation.lapsed()) {
                continue;
            }
            if (evaluation.dueDate() == null) {
                reasons.add(new Reason(ReasonCode.NEVER_DONE, check, null, null, localDate(check.getAddedAt())));
            } else if (check.getDueBy() == AnalyzerRequiredCheck.DueBy.CERTIFICATE && evaluation.counting() != null
                    && evaluation.counting().getCertificateNumber() != null) {
                reasons.add(new Reason(ReasonCode.CERT_EXPIRED, check, evaluation.counting(), null,
                        evaluation.dueDate().plusDays(1)));
            } else {
                reasons.add(new Reason(ReasonCode.CHECK_OVERDUE, check, evaluation.counting(), null,
                        evaluation.dueDate().plusDays(1)));
            }
        }
        if (openRemoval != null) {
            reasons.add(new Reason(ReasonCode.MANUAL, null, null, openRemoval, localDate(openRemoval.getTakenOutAt())));
        }
        return reasons;
    }

    /**
     * A due date that counts for an instrument and event type: an active check's
     * (null when it was never done and has no first due date), or, for a type
     * without a check, the next due date its events carry (MaintenanceDue).
     */
    public record Due(String analyzerId, String eventTypeId, LocalDate dueDate, AnalyzerMaintenanceEvent event,
            AnalyzerRequiredCheck check) {

        public boolean neverDone() {
            return dueDate == null;
        }
    }

    /**
     * Every due date that counts, one at most per instrument and event type. An
     * event a live correction replaces counts for neither type, even when the
     * correction changed the type.
     *
     * @param eventsNewestFirst events of any instruments, archived ones included,
     *                          newest performed first
     */
    public static List<Due> dues(List<AnalyzerMaintenanceEvent> eventsNewestFirst, List<AnalyzerRequiredCheck> checks,
            LocalDate today) {
        Set<String> corrected = MaintenanceDue.corrected(eventsNewestFirst);
        Map<String, List<AnalyzerMaintenanceEvent>> byGroup = new HashMap<>();
        for (AnalyzerMaintenanceEvent event : eventsNewestFirst) {
            if (corrected.contains(event.getId())) {
                continue;
            }
            byGroup.computeIfAbsent(group(event.getAnalyzerId(), event.getEventTypeId()), key -> new ArrayList<>())
                    .add(event);
        }
        List<Due> dues = new ArrayList<>();
        Set<String> checked = new HashSet<>();
        for (AnalyzerRequiredCheck check : checks) {
            String group = group(check.getAnalyzerId(), check.getEventTypeId());
            if (!check.isActive() || !checked.add(group)) {
                continue;
            }
            Evaluation evaluation = evaluate(check, byGroup.getOrDefault(group, List.of()), today);
            dues.add(new Due(check.getAnalyzerId(), check.getEventTypeId(), evaluation.dueDate(), evaluation.counting(),
                    check));
        }
        for (AnalyzerMaintenanceEvent event : MaintenanceDue.current(eventsNewestFirst)) {
            if (!checked.contains(group(event.getAnalyzerId(), event.getEventTypeId()))) {
                dues.add(new Due(event.getAnalyzerId(), event.getEventTypeId(), event.getNextDueDate(), event, null));
            }
        }
        return dues;
    }

    /** The day a moment fell on in the server's time zone, as users read dates. */
    private static LocalDate localDate(OffsetDateTime moment) {
        return moment == null ? null : moment.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
    }

    private static String group(String analyzerId, String eventTypeId) {
        return analyzerId + "|" + eventTypeId;
    }

    /**
     * Out of service while any reason stands (locks, and Restricted, come later).
     */
    public static InstrumentServiceStatus status(List<Reason> reasons) {
        return reasons.isEmpty() ? InstrumentServiceStatus.IN_SERVICE : InstrumentServiceStatus.OUT_OF_SERVICE;
    }
}
