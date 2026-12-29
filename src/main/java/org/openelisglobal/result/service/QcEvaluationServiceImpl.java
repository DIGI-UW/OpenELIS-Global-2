package org.openelisglobal.result.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.qc.service.QcItemRules;
import org.openelisglobal.qc.valueholder.SampleItemQcProfile;
import org.openelisglobal.qc.valueholder.TestQcThreshold;
import org.openelisglobal.result.valueholder.QcEvaluation;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Evaluates QC acceptance criteria for Blank, Duplicate, and Control samples.
 *
 * <ul>
 * <li>BLANK: result ≤ blankThreshold</li>
 * <li>DUPLICATE: RPD = |parent - dup| / mean(parent, dup) × 100 ≤
 * rpdThreshold</li>
 * <li>CONTROL: recovery = (result / expectedValue) × 100 within 100 ±
 * recoveryWindowPct</li>
 * </ul>
 */
@Service
public class QcEvaluationServiceImpl implements QcEvaluationService {

    private static final MathContext MC = new MathContext(10, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DEFAULT_RPD_THRESHOLD = new BigDecimal("20");
    private static final BigDecimal DEFAULT_RECOVERY_WINDOW = new BigDecimal("20");

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private TestService testService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ResultService resultService;

    @Override
    @Transactional
    public void evaluateQc(Result result) {
        Optional<Judgement> judgement = judge(result);
        judgement.ifPresent(found -> setEvaluation(result, found.evaluation(), found.detail()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<QcItemRules.Outcome> outcomeOf(Result result) {
        return judge(result).map(Judgement::outcome);
    }

    @Override
    @Transactional
    public void reevaluateDuplicatesOf(Collection<Result> savedResults) {
        if (savedResults == null) {
            return;
        }
        Map<String, Set<String>> testsByParent = new LinkedHashMap<>();
        Map<String, String> actorByParent = new HashMap<>();
        for (Result saved : savedResults) {
            Analysis analysis = saved == null ? null : saved.getAnalysis();
            if (analysis == null || analysis.getTest() == null || analysis.getSampleItem() == null
                    || analysis.getSampleItem().getId() == null) {
                continue;
            }
            String parentId = analysis.getSampleItem().getId();
            testsByParent.computeIfAbsent(parentId, id -> new LinkedHashSet<>()).add(analysis.getTest().getId());
            if (saved.getSysUserId() != null) {
                actorByParent.putIfAbsent(parentId, saved.getSysUserId());
            }
        }
        if (testsByParent.isEmpty()) {
            return;
        }
        for (SampleItemQcProfile duplicate : sampleItemService.getDuplicatesOf(List.copyOf(testsByParent.keySet()))) {
            String parentId = String.valueOf(duplicate.getParentSampleItemId());
            for (String testId : testsByParent.getOrDefault(parentId, Set.of())) {
                Analysis duplicateAnalysis = analysisService
                        .getAnalysisBySampleItemAndTest(String.valueOf(duplicate.getSampleItemId()), testId);
                if (duplicateAnalysis == null) {
                    continue;
                }
                for (Result result : resultService.getResultsByAnalysis(duplicateAnalysis)) {
                    reevaluate(result, actorByParent.get(parentId));
                }
            }
        }
    }

    /**
     * Judges a duplicate again and, when its evaluation changed, saves it against
     * the state read before, so the change is in its audit history.
     */
    private void reevaluate(Result result, String actor) {
        Result stored = resultService.getStoredCopy(result.getId());
        evaluateQc(result);
        if (result.getQcEvaluation() != stored.getQcEvaluation()
                || !Objects.equals(result.getQcEvaluationDetail(), stored.getQcEvaluationDetail())) {
            if (actor != null) {
                result.setSysUserId(actor);
            }
            resultService.updateAgainst(result, stored);
        }
    }

    /** What a QC item's result came to, in both the stored and the run's terms. */
    private record Judgement(QcItemRules.Outcome outcome, QcEvaluation evaluation, String detail) {

        static Judgement of(QcItemRules.Outcome outcome) {
            return new Judgement(outcome, switch (outcome.evaluation()) {
            case PASS -> QcEvaluation.PASS;
            case FAIL -> QcEvaluation.FAIL;
            case NOT_EVALUATED, BELOW_LOQ -> QcEvaluation.N_A;
            }, outcome.detail());
        }

        static Judgement of(QcEvaluation evaluation, String detail) {
            return new Judgement(new QcItemRules.Outcome(switch (evaluation) {
            case PASS -> QcItemRules.Evaluation.PASS;
            case FAIL -> QcItemRules.Evaluation.FAIL;
            case N_A -> QcItemRules.Evaluation.NOT_EVALUATED;
            }, detail), evaluation, detail);
        }
    }

    /**
     * The judgement of a result whose sample item has a QC profile; empty for any
     * other result.
     */
    private Optional<Judgement> judge(Result result) {
        if (result == null || result.getAnalysis() == null) {
            return Optional.empty();
        }

        Analysis analysis = result.getAnalysis();
        SampleItem sampleItem = analysis.getSampleItem();
        if (sampleItem == null || sampleItem.getId() == null) {
            return Optional.empty();
        }

        SampleItemQcProfile qcProfile = sampleItemService.getQcProfile(sampleItem.getId()).orElse(null);
        if (qcProfile == null) {
            return Optional.empty();
        }

        Test test = analysis.getTest();
        if (test == null) {
            return Optional.empty();
        }

        BigDecimal resultValue = parseNumericValue(result.getValue());
        if (resultValue == null) {
            return Optional.of(Judgement.of(QcEvaluation.N_A, "Non-numeric result"));
        }

        TestQcThreshold threshold = testService.getQcThreshold(test.getId()).orElse(null);

        return Optional.of(switch (qcProfile.getQcType()) {
        case "BLANK" -> evaluateBlank(resultValue, threshold);
        case "DUPLICATE" -> evaluateDuplicate(resultValue, threshold, qcProfile, analysis);
        case "CONTROL" -> evaluateControl(resultValue, threshold, qcProfile);
        default -> Judgement.of(QcEvaluation.N_A, "Unknown QC type: " + qcProfile.getQcType());
        });
    }

    private Judgement evaluateBlank(BigDecimal resultValue, TestQcThreshold threshold) {
        return Judgement.of(QcItemRules.blank(resultValue, threshold == null ? null : threshold.getBlankThreshold()));
    }

    private Judgement evaluateDuplicate(BigDecimal dupValue, TestQcThreshold threshold, SampleItemQcProfile qcProfile,
            Analysis dupAnalysis) {
        if (qcProfile.getParentSampleItemId() == null) {
            return Judgement.of(QcEvaluation.N_A, "Parent sample item not linked");
        }

        BigDecimal rpdLimit = threshold != null && threshold.getRpdThreshold() != null ? threshold.getRpdThreshold()
                : DEFAULT_RPD_THRESHOLD;

        BigDecimal parentValue = findParentResultValue(qcProfile.getParentSampleItemId(), dupAnalysis.getTest());
        return Judgement.of(QcItemRules.duplicate(parentValue, dupValue, rpdLimit, null));
    }

    private Judgement evaluateControl(BigDecimal resultValue, TestQcThreshold threshold,
            SampleItemQcProfile qcProfile) {
        BigDecimal expectedValue = qcProfile.getExpectedValue();
        if (expectedValue == null || expectedValue.compareTo(BigDecimal.ZERO) == 0) {
            return Judgement.of(QcEvaluation.N_A, "Expected value not set");
        }

        BigDecimal windowPct = threshold != null && threshold.getRecoveryWindowPct() != null
                ? threshold.getRecoveryWindowPct()
                : DEFAULT_RECOVERY_WINDOW;

        BigDecimal recovery = resultValue.divide(expectedValue, MC).multiply(HUNDRED, MC);
        BigDecimal lowerBound = HUNDRED.subtract(windowPct);
        BigDecimal upperBound = HUNDRED.add(windowPct);

        boolean pass = recovery.compareTo(lowerBound) >= 0 && recovery.compareTo(upperBound) <= 0;

        String detail = String.format("Recovery = %s%% (window %s%% - %s%%)",
                recovery.setScale(1, RoundingMode.HALF_UP).toPlainString(), lowerBound.toPlainString(),
                upperBound.toPlainString());
        return Judgement.of(pass ? QcEvaluation.PASS : QcEvaluation.FAIL, detail);
    }

    private BigDecimal findParentResultValue(Integer parentSampleItemId, Test test) {
        try {
            Analysis parentAnalysis = analysisService.getAnalysisBySampleItemAndTest(parentSampleItemId.toString(),
                    test.getId());
            if (parentAnalysis == null) {
                return null;
            }

            List<Result> parentResults = resultService.getResultsByAnalysis(parentAnalysis);
            if (parentResults == null || parentResults.isEmpty()) {
                return null;
            }

            return parseNumericValue(parentResults.get(0).getValue());
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "findParentResultValue",
                    "Error finding parent result for sample item " + parentSampleItemId);
            return null;
        }
    }

    private BigDecimal parseNumericValue(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void setEvaluation(Result result, QcEvaluation evaluation, String detail) {
        result.setQcEvaluation(evaluation);
        result.setQcEvaluationDetail(detail);
    }
}
