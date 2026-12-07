package org.openelisglobal.qc.service.evaluator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.qc.valueholder.QCStatistics;

public class Rule10_xEvaluatorTest {

    private Rule10_xEvaluator evaluator;
    private QCStatistics statistics;

    @Before
    public void setUp() {
        evaluator = new Rule10_xEvaluator();

        statistics = new QCStatistics();
        statistics.setMean(new BigDecimal("100.00"));
        statistics.setStandardDeviation(new BigDecimal("5.00"));
    }

    private QCResult createResult(String id, BigDecimal value) {
        QCResult result = new QCResult();
        result.setId(id);
        result.setResultValue(value);
        return result;
    }

    private List<QCResult> createHistory(int count, String value) {
        List<QCResult> history = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            history.add(createResult("R" + i, new BigDecimal(value)));
        }
        return history;
    }

    @Test
    public void evaluate_tenConsecutiveAboveMean_violates() {
        List<QCResult> history = createHistory(9, "101.00");
        QCResult current = createResult("R10", new BigDecimal("102.00"));

        RuleEvaluationResult evaluation = evaluator.evaluate(current, history, statistics);

        assertTrue(evaluation.isEvaluated());
        assertTrue(evaluation.isViolated());
        assertEquals("REJECTION", evaluation.getSeverity());
        assertEquals(10, evaluation.getAffectedResultIds().size());
        assertTrue(evaluation.getMessage().contains("above"));
    }

    @Test
    public void evaluate_tenConsecutiveBelowMean_violates() {
        List<QCResult> history = createHistory(9, "99.00");
        QCResult current = createResult("R10", new BigDecimal("98.00"));

        RuleEvaluationResult evaluation = evaluator.evaluate(current, history, statistics);

        assertTrue(evaluation.isEvaluated());
        assertTrue(evaluation.isViolated());
        assertEquals("REJECTION", evaluation.getSeverity());
        assertEquals(10, evaluation.getAffectedResultIds().size());
        assertTrue(evaluation.getMessage().contains("below"));
    }

    @Test
    public void evaluate_tenConsecutiveExactlyOnMean_doesNotViolate() {
        List<QCResult> history = createHistory(9, "100.00");
        QCResult current = createResult("R10", new BigDecimal("100.00"));

        RuleEvaluationResult evaluation = evaluator.evaluate(current, history, statistics);

        assertTrue(evaluation.isEvaluated());
        assertFalse(evaluation.isViolated());
    }

    @Test
    public void evaluate_nineBelowMeanAndCurrentOnMean_doesNotViolate() {
        List<QCResult> history = createHistory(9, "98.00");
        QCResult current = createResult("R10", new BigDecimal("100.00"));

        RuleEvaluationResult evaluation = evaluator.evaluate(current, history, statistics);

        assertTrue(evaluation.isEvaluated());
        assertFalse(evaluation.isViolated());
    }

    @Test
    public void evaluate_historicalResultOnMeanBreaksBelowMeanStreak_doesNotViolate() {
        List<QCResult> history = createHistory(9, "98.00");
        history.set(4, createResult("R5", new BigDecimal("100.00")));
        QCResult current = createResult("R10", new BigDecimal("98.00"));

        RuleEvaluationResult evaluation = evaluator.evaluate(current, history, statistics);

        assertTrue(evaluation.isEvaluated());
        assertFalse(evaluation.isViolated());
    }

    @Test
    public void evaluate_zeroStdDev_doesNotViolate() {
        QCStatistics zeroSd = new QCStatistics();
        zeroSd.setMean(new BigDecimal("100.00"));
        zeroSd.setStandardDeviation(BigDecimal.ZERO);

        List<QCResult> history = createHistory(9, "100.00");
        QCResult current = createResult("R10", new BigDecimal("100.00"));

        RuleEvaluationResult evaluation = evaluator.evaluate(current, history, zeroSd);

        assertTrue(evaluation.isEvaluated());
        assertFalse(evaluation.isViolated());
    }
}
