package org.openelisglobal.microbiology.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService.Comparison;

public class MicroReferralDiscrepancyServiceTest {

    private final MicroReferralDiscrepancyService grading = new MicroReferralDiscrepancyService(null, null, null, null,
            null, null);

    @Test
    public void theSameOrganismIsNoDiscrepancy() {
        assertNull(grading.organism("Escherichia coli", "escherichia coli"));
    }

    @Test
    public void anotherSpeciesOfTheSameGenusDiffersAtSpeciesLevel() {
        assertEquals("SPECIES", grading.organism("Klebsiella oxytoca", "Klebsiella pneumoniae"));
    }

    @Test
    public void anAbbreviatedGenusMatchesTheGenusItStandsFor() {
        assertNull(grading.organism("E. coli", "Escherichia coli"));
        assertEquals("SPECIES", grading.organism("E. fergusonii", "Escherichia coli"));
        assertEquals("GENUS", grading.organism("K. pneumoniae", "Escherichia coli"));
    }

    @Test
    public void anAbbreviatedGenusWrittenWithoutASpaceMatchesTheGenusItStandsFor() {
        assertNull(grading.organism("E.coli", "Escherichia coli"));
        assertEquals("SPECIES", grading.organism("Escherichia coli", "E.fergusonii"));
    }

    @Test
    public void wordsAfterTheSpeciesDoNotMakeADifference() {
        assertNull(grading.organism("E. coli, presumptive", "Escherichia coli"));
        assertNull(grading.organism("Klebsiella pneumoniae subsp. pneumoniae", "K. pneumoniae"));
        assertEquals("SPECIES", grading.organism("Klebsiella", "Klebsiella pneumoniae"));
    }

    @Test
    public void organismTextWithNoWordsIsNotGraded() {
        assertNull(grading.organism(",", "Escherichia coli"));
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

        assertEquals(List.of(new Comparison("AMP", null, "S", null, "RESISTANT", "VERY_MAJOR"),
                new Comparison("CIP", null, "R", null, "SUSCEPTIBLE", "MAJOR"),
                new Comparison("GEN", null, "I", null, "RESISTANT", "MINOR"),
                new Comparison("MEM", null, "S", null, "SUSCEPTIBLE", null),
                new Comparison("TZP", null, "S", null, null, null),
                new Comparison("VAN", null, null, null, "SUSCEPTIBLE", null)), grading.agents(site, cphl));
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
