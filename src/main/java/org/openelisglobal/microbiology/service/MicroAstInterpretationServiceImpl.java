package org.openelisglobal.microbiology.service;

import java.math.BigDecimal;
import org.openelisglobal.microbiology.valueholder.MicroAstInterpretation;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.springframework.stereotype.Service;

@Service
public class MicroAstInterpretationServiceImpl implements MicroAstInterpretationService {

    @Override
    public MicroAstInterpretation interpret(MicroBreakpointRule rule, MicroAstMethod method, BigDecimal rawValue) {
        if (rule == null || method == null || rawValue == null || rule.getSusceptibleValue() == null) {
            return MicroAstInterpretation.NO_BREAKPOINT;
        }
        if (rule.getResistantValue() == null) {
            if (isIntermediate(rule, rawValue)) {
                return MicroAstInterpretation.INTERMEDIATE;
            }
            int side = rawValue.compareTo(rule.getSusceptibleValue());
            return (method == MicroAstMethod.ZONE ? side >= 0 : side <= 0) ? MicroAstInterpretation.SUSCEPTIBLE
                    : MicroAstInterpretation.NO_BREAKPOINT;
        }
        if (method == MicroAstMethod.ZONE) {
            return interpretZone(rule, rawValue);
        }
        return interpretMic(rule, rawValue);
    }

    @Override
    public MicroAstInterpretation interpret(MicroBreakpointRule rule, MicroAstMethod method, BigDecimal rawValue,
            String authority) {
        boolean ladder = "CLSI".equals(authority) || (rule != null && rule.getOrganismCodeType() != null);
        if (ladder && method == MicroAstMethod.MIC && rawValue != null && rule != null) {
            MicroBreakpointRule ladderRule = new MicroBreakpointRule();
            ladderRule.setSusceptibleValue(toDilution(rule.getSusceptibleValue()));
            ladderRule.setResistantValue(toDilution(rule.getResistantValue()));
            ladderRule.setIntermediateLowerValue(toDilution(rule.getIntermediateLowerValue()));
            ladderRule.setIntermediateUpperValue(toDilution(rule.getIntermediateUpperValue()));
            ladderRule.setSddLowerValue(toDilution(rule.getSddLowerValue()));
            ladderRule.setSddUpperValue(toDilution(rule.getSddUpperValue()));
            ladderRule.setResistantInclusive(rule.isResistantInclusive());
            return interpret(ladderRule, method, toDilution(rawValue));
        }
        return interpret(rule, method, rawValue);
    }

    private static BigDecimal toDilution(BigDecimal value) {
        if (value == null) {
            return null;
        }
        // CLSI MICs, and every MIC against a WHONET rule, are read at the next
        // conventional dilution. The reading keeps the measured value.
        for (String dilution : new String[] { "0.0001", "0.0002", "0.0005", "0.001", "0.002", "0.004", "0.008", "0.016",
                "0.032", "0.064", "0.125", "0.25", "0.5", "1", "2", "4", "8", "16", "32", "64", "128", "256", "512",
                "1024", "2048", "4096" }) {
            BigDecimal level = new BigDecimal(dilution);
            if (level.compareTo(value) >= 0) {
                return level;
            }
        }
        return value;
    }

    @Override
    public void validateOverride(MicroAstInterpretation overrideInterpretation, String overrideReason) {
        if (overrideInterpretation != null && (overrideReason == null || overrideReason.trim().isEmpty())) {
            throw new IllegalArgumentException("overrideReason is required");
        }
    }

    private MicroAstInterpretation interpretMic(MicroBreakpointRule rule, BigDecimal rawValue) {
        if (isIntermediate(rule, rawValue)) {
            return MicroAstInterpretation.INTERMEDIATE;
        }
        if (rawValue.compareTo(rule.getSusceptibleValue()) <= 0) {
            return MicroAstInterpretation.SUSCEPTIBLE;
        }
        if (isDoseDependent(rule, rawValue)) {
            return MicroAstInterpretation.SUSCEPTIBLE_DOSE_DEPENDENT;
        }
        if (rawValue.compareTo(rule.getResistantValue()) > 0
                || (rule.isResistantInclusive() && rawValue.compareTo(rule.getResistantValue()) == 0)) {
            return MicroAstInterpretation.RESISTANT;
        }
        return MicroAstInterpretation.INTERMEDIATE;
    }

    private MicroAstInterpretation interpretZone(MicroBreakpointRule rule, BigDecimal rawValue) {
        if (isIntermediate(rule, rawValue)) {
            return MicroAstInterpretation.INTERMEDIATE;
        }
        if (rawValue.compareTo(rule.getSusceptibleValue()) >= 0) {
            return MicroAstInterpretation.SUSCEPTIBLE;
        }
        if (isDoseDependent(rule, rawValue)) {
            return MicroAstInterpretation.SUSCEPTIBLE_DOSE_DEPENDENT;
        }
        if (rawValue.compareTo(rule.getResistantValue()) < 0
                || (rule.isResistantInclusive() && rawValue.compareTo(rule.getResistantValue()) == 0)) {
            return MicroAstInterpretation.RESISTANT;
        }
        return MicroAstInterpretation.INTERMEDIATE;
    }

    private boolean isDoseDependent(MicroBreakpointRule rule, BigDecimal rawValue) {
        return rule.getSddUpperValue() != null && rawValue.compareTo(rule.getSddUpperValue()) <= 0
                && (rule.getSddLowerValue() == null || rawValue.compareTo(rule.getSddLowerValue()) >= 0);
    }

    private boolean isIntermediate(MicroBreakpointRule rule, BigDecimal rawValue) {
        return rule.getIntermediateLowerValue() != null && rule.getIntermediateUpperValue() != null
                && rawValue.compareTo(rule.getIntermediateLowerValue()) >= 0
                && rawValue.compareTo(rule.getIntermediateUpperValue()) <= 0;
    }
}
