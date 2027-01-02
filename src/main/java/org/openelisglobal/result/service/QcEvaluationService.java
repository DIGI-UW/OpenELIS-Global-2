package org.openelisglobal.result.service;

import java.util.Collection;
import java.util.Optional;
import org.openelisglobal.qc.service.QcItemRules;
import org.openelisglobal.result.valueholder.Result;

/**
 * Evaluates QC acceptance criteria for results whose sample items have a QC
 * profile (Blank / Duplicate / Control).
 *
 * Called synchronously at result save time. Sets qcEvaluation and
 * qcEvaluationDetail on the Result entity in-place.
 *
 * Parallel pattern to Westgard rule evaluation, but for environmental QC
 * acceptance checks rather than statistical process control.
 */
public interface QcEvaluationService {

    /**
     * Evaluate a result against QC acceptance criteria.
     *
     * If the result's sample item has no QC profile, this is a no-op. Otherwise,
     * sets result.qcEvaluation (PASS/FAIL/N_A) and result.qcEvaluationDetail with
     * the computed metric.
     *
     * @param result the result to evaluate (must have analysis loaded)
     */
    void evaluateQc(Result result);

    /**
     * What a QC item's result comes to, by the same rules as
     * {@link #evaluateQc(Result)}, without changing the result: how a run shows a
     * field blank or duplicate whose result landed in it (OGC-1200 FR-C13).
     *
     * @return empty when the result's sample item has no QC profile
     */
    Optional<QcItemRules.Outcome> outcomeOf(Result result);

    /**
     * Judges again, and saves when it changed, every field duplicate of the saved
     * results' sample items on the same test: a duplicate saved before its parent
     * had a result, or whose parent was corrected, is held to the parent's result
     * as it now stands.
     */
    void reevaluateDuplicatesOf(Collection<Result> savedResults);
}
