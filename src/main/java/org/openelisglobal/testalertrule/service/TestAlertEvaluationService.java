package org.openelisglobal.testalertrule.service;

import java.util.Set;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;

/**
 * Evaluates a test's alert rules: the in-app alert when a result is entered,
 * email and SMS outside the laboratory only once the result is finalized.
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
}
