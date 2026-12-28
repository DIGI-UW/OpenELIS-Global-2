package org.openelisglobal.microbiology.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.microbiology.valueholder.MicroAstInterpretation;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;

public class MicroAstInterpretationServiceTest {

    private MicroAstInterpretationService service;
    private MicroBreakpointRule rule;

    @Before
    public void setUp() {
        service = new MicroAstInterpretationServiceImpl();
        rule = new MicroBreakpointRule();
        rule.setSusceptibleValue(new BigDecimal("8"));
        rule.setIntermediateLowerValue(new BigDecimal("16"));
        rule.setIntermediateUpperValue(new BigDecimal("16"));
        rule.setResistantValue(new BigDecimal("32"));
    }

    @Test
    public void micInterpretationUsesLowValueAsSusceptible() {
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("4")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("16")));
        assertEquals(MicroAstInterpretation.RESISTANT,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("64")));
    }

    @Test
    public void zoneInterpretationUsesHighValueAsSusceptible() {
        MicroBreakpointRule zoneRule = new MicroBreakpointRule();
        zoneRule.setSusceptibleValue(new BigDecimal("24"));
        zoneRule.setIntermediateLowerValue(new BigDecimal("16"));
        zoneRule.setIntermediateUpperValue(new BigDecimal("20"));
        zoneRule.setResistantValue(new BigDecimal("12"));

        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(zoneRule, MicroAstMethod.ZONE, new BigDecimal("32")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(zoneRule, MicroAstMethod.ZONE, new BigDecimal("16")));
        assertEquals(MicroAstInterpretation.RESISTANT,
                service.interpret(zoneRule, MicroAstMethod.ZONE, new BigDecimal("4")));
    }

    @Test
    public void missingBreakpointReturnsNoBreakpoint() {
        assertEquals(MicroAstInterpretation.NO_BREAKPOINT,
                service.interpret(null, MicroAstMethod.MIC, new BigDecimal("4")));
    }

    @Test
    public void strictMicResistancePreservesEqualityAndOffDilutionValues() {
        rule.setIntermediateLowerValue(null);
        rule.setIntermediateUpperValue(null);
        rule.setSusceptibleValue(new BigDecimal("1"));
        rule.setResistantValue(new BigDecimal("4"));
        rule.setResistantInclusive(false);
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("1")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("1.0001")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("4")));
        assertEquals(MicroAstInterpretation.RESISTANT,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("4.0001")));
        rule.setResistantInclusive(true);
        assertEquals(MicroAstInterpretation.RESISTANT,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("4")));
    }

    @Test
    public void aRuleWithAnIntermediateRangeAndNoResistantValueReadsIntermediateInsideTheRange() {
        rule.setResistantValue(null);
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("8")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("16")));
        assertEquals(MicroAstInterpretation.NO_BREAKPOINT,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("32")));

        MicroBreakpointRule zoneRule = new MicroBreakpointRule();
        zoneRule.setSusceptibleValue(new BigDecimal("24"));
        zoneRule.setIntermediateLowerValue(new BigDecimal("16"));
        zoneRule.setIntermediateUpperValue(new BigDecimal("20"));
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(zoneRule, MicroAstMethod.ZONE, new BigDecimal("24")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(zoneRule, MicroAstMethod.ZONE, new BigDecimal("18")));
        assertEquals(MicroAstInterpretation.NO_BREAKPOINT,
                service.interpret(zoneRule, MicroAstMethod.ZONE, new BigDecimal("12")));
    }

    @Test(expected = IllegalArgumentException.class)
    public void overrideRequiresReason() {
        service.validateOverride(MicroAstInterpretation.RESISTANT, " ");
    }

    @Test
    public void clsiRoundsOnlyMicObservationsUpToConventionalDilutions() {
        MicroBreakpointRule rule = new MicroBreakpointRule();
        rule.setSusceptibleValue(new BigDecimal("1"));
        rule.setResistantValue(new BigDecimal("4"));
        rule.setResistantInclusive(true);
        assertEquals(MicroAstInterpretation.RESISTANT,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("3"), "CLSI"));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("3"), "EUCAST"));
        rule.setSusceptibleValue(new BigDecimal("0.016"));
        rule.setResistantValue(new BigDecimal("0.064"));
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.015"), "CLSI"));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.017"), "CLSI"));
        rule.setSusceptibleValue(new BigDecimal("22"));
        rule.setResistantValue(new BigDecimal("18"));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.ZONE, new BigDecimal("20"), "CLSI"));
    }

    @Test
    public void clsiMicAtAPrintedBreakpointKeepsThatBreakpointsCategory() {
        MicroBreakpointRule rule = new MicroBreakpointRule();
        rule.setSusceptibleValue(new BigDecimal("0.12"));
        rule.setResistantValue(new BigDecimal("0.25"));
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.12"), "CLSI"));
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.125"), "CLSI"));
        assertEquals(MicroAstInterpretation.RESISTANT,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.19"), "CLSI"));
        rule.setSusceptibleValue(new BigDecimal("0.06"));
        rule.setIntermediateLowerValue(new BigDecimal("0.12"));
        rule.setIntermediateUpperValue(new BigDecimal("0.12"));
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.06"), "CLSI"));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                service.interpret(rule, MicroAstMethod.MIC, new BigDecimal("0.1"), "CLSI"));
    }

    @Test
    public void aDoseDependentReadingContradictsAnAlwaysResistantRule() {
        MicroAstReading reading = new MicroAstReading();
        reading.setOverrideRuleId("rule");
        reading.setInterpretation(MicroAstInterpretation.SUSCEPTIBLE_DOSE_DEPENDENT.name());

        assertTrue(reading.contradictsExpertRule());
    }

    @Test
    public void aDoseDependentReadingIsHiddenWhenOnlyResistanceIsReported() {
        assertFalse(MicroAstServiceImpl.defaultReported("SUPPRESS_UNLESS_RESISTANT",
                MicroAstInterpretation.SUSCEPTIBLE_DOSE_DEPENDENT.name()));
    }
}
