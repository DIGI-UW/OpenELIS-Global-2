package org.openelisglobal.microbiology.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService.Comparison;

public class MicroReferralDiscrepancyServiceTest {

    private final MicroReferralDiscrepancyService grading = new MicroReferralDiscrepancyService();

    @Test
    public void theSameOrganismIsNoDiscrepancy() {
        assertNull(grading.organism("Escherichia coli", "escherichia coli"));
    }

    @Test
    public void anotherSpeciesOfTheSameGenusDiffersAtSpeciesLevel() {
        assertEquals("SPECIES", grading.organism("Klebsiella oxytoca", "Klebsiella pneumoniae"));
    }

    @Test
    public void anotherGenusDiffersAtGenusLevel() {
        assertEquals("GENUS", grading.organism("Escherichia coli", "Klebsiella pneumoniae"));
    }

    @Test
    public void eachAgentIsGradedWithTheCategoricalAgreementTermsAndOneLabOnlyIsShownUnflagged() {
        Map<String, String> site = new LinkedHashMap<>();
        site.put("AMP", "S");
        site.put("CIP", "R");
        site.put("GEN", "I");
        site.put("MEM", "S");
        site.put("TZP", "S");
        Map<String, String> cphl = new LinkedHashMap<>();
        cphl.put("AMP", "RESISTANT");
        cphl.put("CIP", "SUSCEPTIBLE");
        cphl.put("GEN", "RESISTANT");
        cphl.put("MEM", "SUSCEPTIBLE");
        cphl.put("VAN", "SUSCEPTIBLE");

        assertEquals(List.of(new Comparison("AMP", "S", "RESISTANT", "VERY_MAJOR"),
                new Comparison("CIP", "R", "SUSCEPTIBLE", "MAJOR"), new Comparison("GEN", "I", "RESISTANT", "MINOR"),
                new Comparison("MEM", "S", "SUSCEPTIBLE", null), new Comparison("TZP", "S", null, null),
                new Comparison("VAN", null, "SUSCEPTIBLE", null)), grading.agents(site, cphl));
    }

    @Test
    public void susceptibleDoseDependentIsGradedAsIntermediate() {
        assertEquals("MINOR",
                grading.agents(Map.of("FEP", "S"), Map.of("FEP", "SUSCEPTIBLE_DOSE_DEPENDENT")).getFirst().grade());
    }

    @Test
    public void aReadingWithNoBreakpointIsNotGraded() {
        assertNull(grading.agents(Map.of("COL", "S"), Map.of("COL", "NO_BREAKPOINT")).getFirst().grade());
    }
}
