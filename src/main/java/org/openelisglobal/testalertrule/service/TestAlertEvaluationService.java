package org.openelisglobal.testalertrule.service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;

/**
 * Evaluates a test's alert rules: the in-app alert when a result is entered,
 * email and SMS outside the laboratory only once the result is finalized. A
 * result waiting for validation that a rule will message people outside the
 * laboratory about is a priority result: its lab unit's validators are alerted
 * in-app when it is entered, and the validation page lists it first.
 */
public interface TestAlertEvaluationService {

    void evaluateAndDispatch(Result result, String sysUserId);

    /**
     * {@link #evaluateAndDispatch(Result, String)} for one result of a save.
     * {@code raised} holds the alerts this save has already raised: the selections
     * of a multi-select answer are saved as several results, and the answer raises
     * each alert once.
     */
    void evaluateAndDispatch(Result result, String sysUserId, Set<String> raised);

    void dispatchFinalized(ResultsValidatedEvent event);

    /**
     * OGC-1506 FR-F6: the instructions to the patient that the alert rules send
     * when this analysis is released with its results as they stand: each enabled
     * rule a result of the analysis matches, that messages the patient on at least
     * one channel and has an instruction, once, in the order of the rules. A
     * release that sends the patient the result on one of those channels puts the
     * instruction in that message, and the rule sends the patient nothing there. An
     * id that names no analysis has none. Empty when the rules cannot be read: the
     * failure is logged. The read runs in its own transaction, so it never rolls
     * back the caller's; a failure that rolls back the read's own transaction
     * throws when that transaction ends, and the caller treats it as empty.
     */
    Optional<List<PatientInstruction>> patientInstructions(String analysisId);

    /**
     * OGC-1506 FR-F6: sends the patient, on the channel given, the instruction of
     * each rule that has one for this analysis there, except the rules whose
     * instruction the result message on that channel carried. It is for the
     * instructions a result message could not carry: those that do not fit a text
     * message, and all of them when they could not be read or the message was never
     * queued. Each goes as the rule's own message, as when no result goes to the
     * patient, in its own transaction.
     */
    void sendPatientInstructions(String analysisId, NotificationChannel channel, Set<String> carriedRuleIds);

    /**
     * The analyses among {@code analysisIds} whose result, validated as it stands,
     * would send a rule's message outside the laboratory. Read from the current
     * result and the rules as they are now, so a correction that stops the result
     * matching, or a rule turned off, takes the analysis out.
     */
    Set<String> priorityAlertAnalysisIds(Collection<String> analysisIds);

    /**
     * Read before a save, for that save's {@code raised} set: a key for each
     * analysis among {@code analysisIds} that already waits for validation as a
     * priority result. Its validators were told when it became one, so a save that
     * keeps it one, such as another part of its test or a correction, tells them
     * nothing new. An id that names no analysis is left out. A read that fails can
     * still end in an exception, also when its transaction ends, so a caller goes
     * ahead with an empty set: at worst the save repeats a notice.
     */
    Set<String> raisedBeforeSave(Collection<String> analysisIds);
}
