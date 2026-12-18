package org.openelisglobal.microbiology.service;

import static org.junit.Assert.*;
import static org.openelisglobal.microbiology.service.MicroTbResistanceClassifier.*;

import java.util.*;
import org.junit.Test;

public class MicroTbResistanceClassifierTest {
    private Drug drug(Role role, String value) {
        return new Drug(UUID.randomUUID().toString(), role, value, !"INDETERMINATE".equals(value));
    }

    private Category classify(String rif, String inh, String other, String fq, String groupA) {
        return MicroTbResistanceClassifier.classify(List.of(drug(Role.RIFAMPICIN, rif), drug(Role.ISONIAZID, inh),
                drug(Role.OTHER_FIRST_LINE, other), drug(Role.FLUOROQUINOLONE, fq), drug(Role.XDR_GROUP_A, groupA)));
    }

    @Test
    public void firstLineCategoriesRequireCompleteEvidenceAndCountDistinctDrugs() {
        assertEquals(Category.PAN_SUSCEPTIBLE,
                classify("SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE", "INDETERMINATE"));
        assertEquals(Category.MONO_RESISTANT,
                classify("SUSCEPTIBLE", "RESISTANT", "SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE"));
        assertEquals(Category.POLY_RESISTANT,
                classify("SUSCEPTIBLE", "RESISTANT", "RESISTANT", "SUSCEPTIBLE", "SUSCEPTIBLE"));
        assertEquals(Category.INCOMPLETE,
                classify("SUSCEPTIBLE", "SUSCEPTIBLE", "INDETERMINATE", "SUSCEPTIBLE", "SUSCEPTIBLE"));
        assertEquals(Category.INCOMPLETE, MicroTbResistanceClassifier.classify(List.of()));
    }

    @Test
    public void firstLineSusceptibleWithNoFluoroquinoloneResultIsNotPanSusceptible() {
        assertEquals("FIRST_LINE_SUSCEPTIBLE",
                classify("SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE", "INDETERMINATE", "INDETERMINATE").name());
    }

    @Test
    public void firstLineSusceptibleWithAResistantSecondLineDrugIsFirstLineSusceptibleNotPan() {
        assertEquals("FIRST_LINE_SUSCEPTIBLE",
                classify("SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE", "RESISTANT", "INDETERMINATE").name());
        assertEquals("FIRST_LINE_SUSCEPTIBLE",
                classify("SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE", "SUSCEPTIBLE", "RESISTANT").name());
    }

    @Test
    public void anIntermediateDrugIsTestedButNotSusceptible() {
        var firstLineAndFluoroquinolone = List.of(drug(Role.RIFAMPICIN, "SUSCEPTIBLE"),
                drug(Role.ISONIAZID, "SUSCEPTIBLE"), drug(Role.FLUOROQUINOLONE, "SUSCEPTIBLE"));
        var untested = new ArrayList<>(firstLineAndFluoroquinolone);
        untested.add(new Drug("amikacin", Role.NONE, "INDETERMINATE", false));
        var intermediate = new ArrayList<>(firstLineAndFluoroquinolone);
        intermediate.add(new Drug("amikacin", Role.NONE, "INDETERMINATE", true));
        assertEquals(Category.PAN_SUSCEPTIBLE, MicroTbResistanceClassifier.classify(untested));
        assertEquals(Category.FIRST_LINE_SUSCEPTIBLE, MicroTbResistanceClassifier.classify(intermediate));
    }

    @Test
    public void advancedResistanceUsesDrugRolesAndWhoRifampicinResistantDefinitions() {
        assertEquals(Category.RR,
                classify("RESISTANT", "SUSCEPTIBLE", "INDETERMINATE", "INDETERMINATE", "INDETERMINATE"));
        assertEquals(Category.MDR, classify("RESISTANT", "RESISTANT", "INDETERMINATE", "SUSCEPTIBLE", "SUSCEPTIBLE"));
        assertEquals(Category.PRE_XDR,
                classify("RESISTANT", "SUSCEPTIBLE", "INDETERMINATE", "RESISTANT", "SUSCEPTIBLE"));
        assertEquals(Category.XDR, classify("RESISTANT", "INDETERMINATE", "INDETERMINATE", "RESISTANT", "RESISTANT"));
        assertEquals(Category.DISCORDANT, classify("RESISTANT", "RESISTANT", "DISCORDANT", "RESISTANT", "RESISTANT"));
    }

    @Test
    public void GroupAResistanceAloneDoesNotPromoteMdrToXdr() {
        assertEquals(Category.MDR, classify("RESISTANT", "RESISTANT", "SUSCEPTIBLE", "SUSCEPTIBLE", "RESISTANT"));
    }
}
