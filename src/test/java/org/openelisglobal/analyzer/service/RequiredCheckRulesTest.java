package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.analyzer.service.RequiredCheckRules.CheckState;
import org.openelisglobal.analyzer.service.RequiredCheckRules.Due;
import org.openelisglobal.analyzer.service.RequiredCheckRules.Evaluation;
import org.openelisglobal.analyzer.service.RequiredCheckRules.Reason;
import org.openelisglobal.analyzer.service.RequiredCheckRules.ReasonCode;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.AnalyzerRequiredCheck;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceRemoval;
import org.openelisglobal.analyzer.valueholder.MaintenanceOutcome;

public class RequiredCheckRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    @Test
    public void anIntervalCheckIsDueTheIntervalAfterItsNewestCompletedEvent() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 6, AnalyzerRequiredCheck.IntervalUnit.MONTHS);
        AnalyzerMaintenanceEvent newest = event("2", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-10-01", null);
        AnalyzerMaintenanceEvent older = event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-01-01", null);

        Evaluation evaluation = RequiredCheckRules.evaluate(check, List.of(newest, older), TODAY);

        assertEquals(LocalDate.of(2027, 4, 1), evaluation.dueDate());
        assertEquals(CheckState.CURRENT, evaluation.state());
        assertSame(newest, evaluation.counting());
        assertFalse(evaluation.lapsed());

        AnalyzerRequiredCheck daily = intervalCheck("A", "SRV", 10, AnalyzerRequiredCheck.IntervalUnit.DAYS);
        assertEquals(LocalDate.of(2026, 10, 11),
                RequiredCheckRules.evaluate(daily, List.of(newest, older), TODAY).dueDate());
    }

    @Test
    public void overdueTheDayAfterTheDueDateAndDueSoonThroughIt() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 30, AnalyzerRequiredCheck.IntervalUnit.DAYS);

        Evaluation dueToday = RequiredCheckRules.evaluate(check,
                List.of(event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-02", null)), TODAY);
        assertEquals(TODAY, dueToday.dueDate());
        assertEquals(CheckState.DUE_SOON, dueToday.state());
        assertFalse(dueToday.lapsed());

        Evaluation dueInSeven = RequiredCheckRules.evaluate(check,
                List.of(event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-09", null)), TODAY);
        assertEquals(CheckState.DUE_SOON, dueInSeven.state());

        Evaluation dueInEight = RequiredCheckRules.evaluate(check,
                List.of(event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-10", null)), TODAY);
        assertEquals(CheckState.CURRENT, dueInEight.state());

        Evaluation dueYesterday = RequiredCheckRules.evaluate(check,
                List.of(event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-01", null)), TODAY);
        assertEquals(CheckState.OVERDUE, dueYesterday.state());
        assertTrue(dueYesterday.lapsed());
    }

    @Test
    public void aCertificateCheckIsDueOnTheValidUntilDateAndIgnoresAnEventWithoutOne() {
        AnalyzerRequiredCheck check = certificateCheck("A", "CAL");
        AnalyzerMaintenanceEvent noValidUntil = event("3", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-12-20",
                null);
        AnalyzerMaintenanceEvent certified = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-01-05",
                "2027-01-05");

        Evaluation evaluation = RequiredCheckRules.evaluate(check, List.of(noValidUntil, certified), TODAY);

        assertSame(certified, evaluation.counting());
        assertEquals(LocalDate.of(2027, 1, 5), evaluation.dueDate());
        assertEquals(CheckState.DUE_SOON, evaluation.state());
    }

    @Test
    public void neverDoneWithoutAFirstDueDateAndOverdueOnceTheFirstDueDatePasses() {
        AnalyzerRequiredCheck check = certificateCheck("A", "CAL");
        Evaluation never = RequiredCheckRules.evaluate(check, List.of(), TODAY);
        assertEquals(CheckState.NEVER_DONE, never.state());
        assertNull(never.dueDate());
        assertTrue(never.lapsed());

        check.setFirstDueDate(LocalDate.of(2027, 2, 1));
        Evaluation ahead = RequiredCheckRules.evaluate(check, List.of(), TODAY);
        assertEquals(CheckState.CURRENT, ahead.state());
        assertFalse(ahead.lapsed());

        check.setFirstDueDate(LocalDate.of(2026, 12, 31));
        Evaluation passed = RequiredCheckRules.evaluate(check, List.of(), TODAY);
        assertEquals(CheckState.OVERDUE, passed.state());
        assertTrue(passed.lapsed());
    }

    @Test
    public void anUnverifiedEventDoesNotCountWhenTheCheckNeedsVerification() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 12, AnalyzerRequiredCheck.IntervalUnit.MONTHS);
        check.setVerificationRequired(true);
        AnalyzerMaintenanceEvent unverified = event("2", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-15", null);
        AnalyzerMaintenanceEvent verified = event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2025-06-01", null);
        verified.setVerifiedByUserId("8");

        Evaluation evaluation = RequiredCheckRules.evaluate(check, List.of(unverified, verified), TODAY);

        assertEquals(CheckState.AWAITING_VERIFICATION, evaluation.state());
        assertSame(unverified, evaluation.awaiting());
        assertSame(verified, evaluation.counting());
        assertEquals(LocalDate.of(2026, 6, 1), evaluation.dueDate());
        assertTrue(evaluation.lapsed());
    }

    @Test
    public void theNewestEventInProgressOrFailedNamesTheStateAndAReason() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 12, AnalyzerRequiredCheck.IntervalUnit.MONTHS);
        check.setOutOfServiceWhenOverdue(true);
        AnalyzerMaintenanceEvent sentAway = event("2", "A", "SRV", MaintenanceOutcome.IN_PROGRESS, "2026-12-28", null);
        AnalyzerMaintenanceEvent done = event("1", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-06-01", null);

        Evaluation inProgress = RequiredCheckRules.evaluate(check, List.of(sentAway, done), TODAY);
        assertEquals(CheckState.IN_PROGRESS, inProgress.state());
        assertFalse(inProgress.lapsed());
        List<Reason> reasons = RequiredCheckRules.reasons(List.of(inProgress), null);
        assertEquals(1, reasons.size());
        assertEquals(ReasonCode.CHECK_IN_PROGRESS, reasons.get(0).code());
        assertEquals(LocalDate.of(2026, 12, 28), reasons.get(0).date());

        sentAway.setOutcome(MaintenanceOutcome.FAILED);
        Evaluation failed = RequiredCheckRules.evaluate(check, List.of(sentAway, done), TODAY);
        assertEquals(CheckState.FAILED, failed.state());
        assertEquals(ReasonCode.CHECK_FAILED, RequiredCheckRules.reasons(List.of(failed), null).get(0).code());
    }

    @Test
    public void archivedEventsAndOtherInstrumentsOrTypesAreIgnored() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 1, AnalyzerRequiredCheck.IntervalUnit.MONTHS);
        AnalyzerMaintenanceEvent archived = event("4", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-30", null);
        archived.setArchived(true);
        AnalyzerMaintenanceEvent otherInstrument = event("3", "B", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-30",
                null);
        AnalyzerMaintenanceEvent otherType = event("2", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-12-30", null);

        Evaluation evaluation = RequiredCheckRules.evaluate(check, List.of(archived, otherInstrument, otherType),
                TODAY);

        assertEquals(CheckState.NEVER_DONE, evaluation.state());
        assertNull(evaluation.counting());
    }

    @Test
    public void onlyChecksThatTakeItOutOfServiceGiveReasons() {
        AnalyzerRequiredCheck keepsIn = certificateCheck("A", "CAL");
        AnalyzerRequiredCheck takesOut = certificateCheck("A", "INS");
        takesOut.setOutOfServiceWhenOverdue(true);
        takesOut.setAddedAt(OffsetDateTime.of(2026, 11, 3, 9, 0, 0, 0, ZoneOffset.UTC));

        List<Reason> reasons = RequiredCheckRules
                .reasons(List.of(RequiredCheckRules.evaluate(keepsIn, List.of(), TODAY),
                        RequiredCheckRules.evaluate(takesOut, List.of(), TODAY)), null);

        assertEquals(1, reasons.size());
        assertEquals(ReasonCode.NEVER_DONE, reasons.get(0).code());
        assertEquals(LocalDate.of(2026, 11, 3), reasons.get(0).date());
        assertEquals(InstrumentServiceStatus.OUT_OF_SERVICE, RequiredCheckRules.status(reasons));

        takesOut.setActive(false);
        List<Reason> none = RequiredCheckRules.reasons(List.of(RequiredCheckRules.evaluate(takesOut, List.of(), TODAY)),
                null);
        assertTrue(none.isEmpty());
        assertEquals(InstrumentServiceStatus.IN_SERVICE, RequiredCheckRules.status(none));
    }

    @Test
    public void anExpiredCertificateIsNamedFromTheDayAfterItsValidUntil() {
        AnalyzerRequiredCheck check = certificateCheck("A", "CAL");
        check.setOutOfServiceWhenOverdue(true);
        AnalyzerMaintenanceEvent certified = event("1", "A", "CAL", MaintenanceOutcome.COMPLETED, "2026-01-05",
                "2026-12-20");
        certified.setCertificateNumber("C-4471");

        Reason expired = RequiredCheckRules
                .reasons(List.of(RequiredCheckRules.evaluate(check, List.of(certified), TODAY)), null).get(0);
        assertEquals(ReasonCode.CERT_EXPIRED, expired.code());
        assertEquals(LocalDate.of(2026, 12, 21), expired.date());
        assertSame(certified, expired.event());

        certified.setCertificateNumber(null);
        Reason overdue = RequiredCheckRules
                .reasons(List.of(RequiredCheckRules.evaluate(check, List.of(certified), TODAY)), null).get(0);
        assertEquals(ReasonCode.CHECK_OVERDUE, overdue.code());
        assertEquals(LocalDate.of(2026, 12, 21), overdue.date());
    }

    @Test
    public void anOpenRemovalIsTheLastReasonAndTakesItOutOnItsOwn() {
        AnalyzerServiceRemoval removal = new AnalyzerServiceRemoval();
        removal.setTakenOutAt(OffsetDateTime.of(2026, 12, 30, 14, 0, 0, 0, ZoneOffset.UTC));

        List<Reason> reasons = RequiredCheckRules.reasons(List.of(), removal);

        assertEquals(1, reasons.size());
        assertEquals(ReasonCode.MANUAL, reasons.get(0).code());
        assertSame(removal, reasons.get(0).removal());
        assertEquals(LocalDate.of(2026, 12, 30), reasons.get(0).date());
        assertEquals(InstrumentServiceStatus.OUT_OF_SERVICE, RequiredCheckRules.status(reasons));
        assertEquals("manual", ReasonCode.MANUAL.key());
        assertEquals("certExpired", ReasonCode.CERT_EXPIRED.key());
    }

    @Test
    public void aCheckSetsTheDueDateOfItsTypeAndOtherTypesKeepTheirEventsDates() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 6, AnalyzerRequiredCheck.IntervalUnit.MONTHS);
        AnalyzerRequiredCheck neverDone = certificateCheck("B", "CAL");
        AnalyzerRequiredCheck inactive = certificateCheck("A", "INS");
        inactive.setActive(false);
        AnalyzerMaintenanceEvent service = event("3", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-10-01",
                "2030-01-01");
        AnalyzerMaintenanceEvent inspection = event("2", "A", "INS", MaintenanceOutcome.COMPLETED, "2026-09-01",
                "2027-03-01");
        AnalyzerMaintenanceEvent clean = event("1", "A", "CLN", MaintenanceOutcome.COMPLETED, "2026-12-01", null);

        List<Due> dues = RequiredCheckRules.dues(List.of(service, inspection, clean),
                List.of(check, neverDone, inactive), TODAY);

        assertEquals(3, dues.size());
        assertEquals("A|SRV|2027-04-01", key(dues.get(0)));
        assertSame(check, dues.get(0).check());
        assertEquals("B", dues.get(1).analyzerId());
        assertTrue(dues.get(1).neverDone());
        assertEquals("A|INS|2027-03-01", key(dues.get(2)));
        assertNull(dues.get(2).check());
    }

    @Test
    public void aLiveCorrectionReplacesTheEventItCorrectsEvenWhenItsDateIsOlderOrItsTypeChanged() {
        AnalyzerRequiredCheck check = intervalCheck("A", "SRV", 6, AnalyzerRequiredCheck.IntervalUnit.MONTHS);
        AnalyzerMaintenanceEvent mistyped = event("2", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-12-20", null);
        AnalyzerMaintenanceEvent correction = event("3", "A", "SRV", MaintenanceOutcome.COMPLETED, "2026-05-01", null);
        correction.setCorrectsEventId("2");

        Evaluation evaluation = RequiredCheckRules.evaluate(check, List.of(mistyped, correction), TODAY);
        assertSame(correction, evaluation.counting());
        assertEquals(LocalDate.of(2026, 11, 1), evaluation.dueDate());
        assertEquals(CheckState.OVERDUE, evaluation.state());

        correction.setArchived(true);
        assertSame(mistyped, RequiredCheckRules.evaluate(check, List.of(mistyped, correction), TODAY).counting());

        AnalyzerMaintenanceEvent retyped = event("4", "A", "INS", MaintenanceOutcome.COMPLETED, "2026-12-20",
                "2027-06-01");
        retyped.setCorrectsEventId("2");
        List<Due> dues = RequiredCheckRules.dues(List.of(mistyped, retyped), List.of(check), TODAY);
        assertEquals("A|SRV|null", key(dues.get(0)));
        assertTrue(dues.get(0).neverDone());
        assertEquals("A|INS|2027-06-01", key(dues.get(1)));
    }

    private static String key(Due due) {
        return due.analyzerId() + "|" + due.eventTypeId() + "|" + due.dueDate();
    }

    private static AnalyzerRequiredCheck intervalCheck(String analyzerId, String typeId, int value,
            AnalyzerRequiredCheck.IntervalUnit unit) {
        AnalyzerRequiredCheck check = check(analyzerId, typeId);
        check.setDueBy(AnalyzerRequiredCheck.DueBy.INTERVAL);
        check.setIntervalValue(value);
        check.setIntervalUnit(unit);
        return check;
    }

    private static AnalyzerRequiredCheck certificateCheck(String analyzerId, String typeId) {
        AnalyzerRequiredCheck check = check(analyzerId, typeId);
        check.setDueBy(AnalyzerRequiredCheck.DueBy.CERTIFICATE);
        return check;
    }

    private static AnalyzerRequiredCheck check(String analyzerId, String typeId) {
        AnalyzerRequiredCheck check = new AnalyzerRequiredCheck();
        check.setAnalyzerId(analyzerId);
        check.setEventTypeId(typeId);
        check.setActive(true);
        return check;
    }

    private static AnalyzerMaintenanceEvent event(String id, String analyzerId, String typeId,
            MaintenanceOutcome outcome, String performed, String nextDue) {
        AnalyzerMaintenanceEvent event = new AnalyzerMaintenanceEvent();
        event.setId(id);
        event.setAnalyzerId(analyzerId);
        event.setEventTypeId(typeId);
        event.setOutcome(outcome);
        event.setPerformedDate(LocalDate.parse(performed));
        event.setNextDueDate(nextDue == null ? null : LocalDate.parse(nextDue));
        return event;
    }
}
