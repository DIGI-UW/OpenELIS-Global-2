package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.LocalDate;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.MaintenanceOutcome;

public class MaintenanceDueTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    @Test
    public void theNewestEventWithANextDueDateCountsPerInstrumentAndType() {
        AnalyzerMaintenanceEvent newest = event("3", "A", "CAL", MaintenanceOutcome.COMPLETED, "2027-06-01");
        AnalyzerMaintenanceEvent older = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-12-01");
        AnalyzerMaintenanceEvent otherType = event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2027-02-01");
        AnalyzerMaintenanceEvent otherInstrument = event("4", "B", "CAL", MaintenanceOutcome.COMPLETED, "2027-03-01");

        assertEquals(List.of("3", "1", "4"),
                ids(MaintenanceDue.current(List.of(newest, older, otherType, otherInstrument))));
    }

    @Test
    public void anUnfinishedEventWithoutADateDoesNotEndTheWaitButACompletedOneDoes() {
        AnalyzerMaintenanceEvent sentAway = event("5", "A", "CAL", MaintenanceOutcome.IN_PROGRESS, null);
        AnalyzerMaintenanceEvent failed = event("4", "A", "CAL", MaintenanceOutcome.FAILED, null);
        AnalyzerMaintenanceEvent lapsed = event("3", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-12-01");
        assertEquals(List.of("3"), ids(MaintenanceDue.current(List.of(sentAway, failed, lapsed))));

        AnalyzerMaintenanceEvent doneForGood = event("6", "A", "CAL", MaintenanceOutcome.COMPLETED, null);
        assertEquals(List.of(), ids(MaintenanceDue.current(List.of(doneForGood, sentAway, lapsed))));
    }

    @Test
    public void anArchivedEventIsSkipped() {
        AnalyzerMaintenanceEvent archived = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2028-01-01");
        archived.setArchived(true);
        AnalyzerMaintenanceEvent lapsed = event("1", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-12-01");

        assertEquals(List.of("1"), ids(MaintenanceDue.current(List.of(archived, lapsed))));
    }

    @Test
    public void anEventALiveCorrectionReplacesNoLongerCountsEvenWhenTheCorrectionIsOlder() {
        AnalyzerMaintenanceEvent wrong = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2027-12-30");
        AnalyzerMaintenanceEvent correction = event("3", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-12-30");
        correction.setCorrectsEventId("2");
        assertEquals(List.of("3"), ids(MaintenanceDue.current(List.of(wrong, correction))));

        AnalyzerMaintenanceEvent retyped = event("4", "A", "SRV", MaintenanceOutcome.COMPLETED, "2027-03-01");
        retyped.setCorrectsEventId("2");
        assertEquals(List.of("4"), ids(MaintenanceDue.current(List.of(retyped, wrong))));

        correction.setArchived(true);
        assertEquals(List.of("2"), ids(MaintenanceDue.current(List.of(wrong, correction))));
    }

    @Test
    public void aCorrectionOfACorrectionKeepsReplacingTheFirstEventWhenTheOneBetweenIsArchived() {
        AnalyzerMaintenanceEvent first = event("1", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-11-30");
        AnalyzerMaintenanceEvent between = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2027-11-30");
        between.setCorrectsEventId("1");
        between.setArchived(true);
        AnalyzerMaintenanceEvent last = event("3", "A", "CAL", MaintenanceOutcome.COMPLETED, "2027-01-05");
        last.setCorrectsEventId("2");

        assertEquals(List.of("3"), ids(MaintenanceDue.current(List.of(first, between, last))));
    }

    @Test(timeout = 5000)
    public void eventsThatCorrectEachOtherAreBothReplacedWithoutLoopingForever() {
        AnalyzerMaintenanceEvent one = event("1", "A", "CAL", MaintenanceOutcome.COMPLETED, "2027-01-05");
        AnalyzerMaintenanceEvent other = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2027-02-05");
        one.setCorrectsEventId("2");
        other.setCorrectsEventId("1");

        assertEquals(List.of(), ids(MaintenanceDue.current(List.of(one, other))));
    }

    @Test
    public void overdueAfterTheDueDateDueSoonFromSevenDaysBeforeThroughIt() {
        assertEquals(MaintenanceDue.State.OVERDUE, MaintenanceDue.state(TODAY.minusDays(1), TODAY));
        assertEquals(MaintenanceDue.State.DUE_SOON, MaintenanceDue.state(TODAY, TODAY));
        assertEquals(MaintenanceDue.State.DUE_SOON, MaintenanceDue.state(TODAY.plusDays(7), TODAY));
        assertNull(MaintenanceDue.state(TODAY.plusDays(8), TODAY));
        assertNull(MaintenanceDue.state(null, TODAY));
    }

    private static AnalyzerMaintenanceEvent event(String id, String analyzerId, String typeId,
            MaintenanceOutcome outcome, String nextDue) {
        AnalyzerMaintenanceEvent event = new AnalyzerMaintenanceEvent();
        event.setId(id);
        event.setAnalyzerId(analyzerId);
        event.setEventTypeId(typeId);
        event.setOutcome(outcome);
        event.setNextDueDate(nextDue == null ? null : LocalDate.parse(nextDue));
        return event;
    }

    private static List<String> ids(List<AnalyzerMaintenanceEvent> events) {
        return events.stream().map(AnalyzerMaintenanceEvent::getId).toList();
    }
}
