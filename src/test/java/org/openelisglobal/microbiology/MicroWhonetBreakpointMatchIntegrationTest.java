package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.service.MicroBreakpointService;
import org.openelisglobal.microbiology.service.MicroWhonetOrganismConfigurationHandler;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.springframework.beans.factory.annotation.Autowired;

public class MicroWhonetBreakpointMatchIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicroWhonetOrganismConfigurationHandler organismTable;
    @Autowired
    private MicroOrganismDAO organisms;
    @Autowired
    private MicroAntibioticDAO antibiotics;
    @Autowired
    private MicroBreakpointStandardDAO standards;
    @Autowired
    private MicroBreakpointRuleDAO rules;
    @Autowired
    private MicroBreakpointService breakpoints;

    private String standardId;
    private String antibioticId;

    @Before
    public void whonetOrganismsAndAnEdition() throws Exception {
        executeDataSetWithStateManagement("testdata/microbiology/whonet-breakpoint-match.xml");
        try (InputStream file = getClass().getClassLoader()
                .getResourceAsStream("testdata/microbiology/whonet-organisms.txt")) {
            organismTable.processConfiguration(file, "Organisms.txt");
        }
        MicroBreakpointStandard standard = new MicroBreakpointStandard();
        standard.setAuthority("CLSI");
        standard.setVersion("2026-test");
        standard.setLifecycleStatus("LOADED");
        standard.setIsActive("N");
        standardId = standards.insert(standard);
        antibioticId = antibiotics.findByWhonetCodeIgnoreCase("CIP").map(MicroAntibiotic::getId).orElseGet(() -> {
            MicroAntibiotic antibiotic = new MicroAntibiotic();
            antibiotic.setDisplayName("Ciprofloxacin");
            antibiotic.setWhonetCode("CIP");
            return antibiotics.insert(antibiotic);
        });
    }

    private String rule(String level, String code, String site, String susceptible) {
        MicroBreakpointRule rule = new MicroBreakpointRule();
        rule.setStandardId(standardId);
        rule.setAntibioticId(antibioticId);
        rule.setBreakpointType("MIC");
        rule.setOrganismCodeType(level);
        rule.setOrganismCode(code);
        rule.setSiteOfInfection(site);
        rule.setSusceptibleValue(new BigDecimal(susceptible));
        rule.setResistantValue(new BigDecimal("64"));
        rule.setIsActive("Y");
        return rules.insert(rule);
    }

    private MicroBreakpointRule match(String whonetCode) {
        return match(whonetCode, null, null);
    }

    private MicroBreakpointRule match(String whonetCode, String specimenCode, String clinicalContext) {
        MicroOrganism organism = organisms.findByWhonetCodeIgnoreCase(whonetCode).orElseThrow();
        return breakpoints.findWhonetBreakpointRule(standardId, organism.getId(), antibioticId, "MIC", null,
                specimenCode, clinicalContext);
    }

    @Test
    public void theMostSpecificOrganismLevelWins() {
        rule("ALL", "Gen", null, "1");
        String family = rule("FAMILY_CODE", "EBC", null, "2");
        String genus = rule("GENUS_CODE", "KL-", null, "3");
        String species = rule("WHONET_ORG_CODE", "kpn", null, "4");
        String serovarGroup = rule("SEROVAR_GROUP", "ECO", null, "5");
        rule("WHONET_ORG_CODE", "eco", null, "6");

        assertEquals(species, match("kpn").getId());
        assertEquals(genus, match("kl-").getId());
        assertEquals(serovarGroup, match("eco").getId());
        assertEquals(serovarGroup, match("157").getId());
        MicroBreakpointRule retired = rules.get(serovarGroup).orElseThrow();
        retired.setIsActive("N");
        rules.update(retired);
        assertEquals(family, match("157").getId());
    }

    @Test
    public void aRuleForAllOrganismsAppliesWhenNothingCloserDoes() {
        String all = rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", null, "2");

        assertEquals(all, match("kma").getId());
    }

    @Test
    public void amongRulesOfOneLevelWhonetsSiteOrderDecides() {
        rule("FAMILY_CODE", "EBC", "Intravenous", "1");
        String parenteral = rule("FAMILY_CODE", "EBC", "Parenteral", "2");
        assertEquals(parenteral, match("kpn").getId());

        rule("GENUS_CODE", "KL-", "Uncomplicated urinary tract infection", "3");
        String general = rule("GENUS_CODE", "KL-", null, "4");
        assertEquals(general, match("kpn").getId());
    }

    @Test
    public void rulesOfOneSiteRankAreReadBySiteNameWhateverTheirOrder() {
        String family = rule("FAMILY_CODE", "EBC", "Oral", "8");
        rule("FAMILY_CODE", "EBC", "Oral, Other indications", "1");
        assertEquals(family, match("kpn").getId());

        rule("GENUS_CODE", "KL-", "Oral, Other indications", "1");
        String genus = rule("GENUS_CODE", "KL-", "Oral", "8");
        assertEquals(genus, match("kpn").getId());
    }

    @Test
    public void ofTwoMicRulesForOneSiteTheLowerValueIsReadWhateverTheirOrder() {
        String family = rule("FAMILY_CODE", "EBC", null, "2");
        rule("FAMILY_CODE", "EBC", null, "8");
        assertEquals(family, match("kpn").getId());

        rule("GENUS_CODE", "KL-", null, "8");
        String genus = rule("GENUS_CODE", "KL-", null, "2");
        assertEquals(genus, match("kpn").getId());
    }

    @Test
    public void ofTwoZoneRulesForOneSiteTheWiderZoneIsReadWhateverTheirOrder() {
        String family = zoneRule("FAMILY_CODE", "EBC", "26");
        zoneRule("FAMILY_CODE", "EBC", "21");
        assertEquals(family, matchZone("kpn").getId());

        zoneRule("GENUS_CODE", "KL-", "21");
        String genus = zoneRule("GENUS_CODE", "KL-", "26");
        assertEquals(genus, matchZone("kpn").getId());
    }

    private String zoneRule(String level, String code, String susceptible) {
        MicroBreakpointRule zone = rules.get(rule(level, code, null, susceptible)).orElseThrow();
        zone.setBreakpointType("ZONE");
        zone.setDiskContent("5 mcg");
        zone.setResistantValue(new BigDecimal("15"));
        rules.update(zone);
        return zone.getId();
    }

    private MicroBreakpointRule matchZone(String whonetCode) {
        String organismId = organisms.findByWhonetCodeIgnoreCase(whonetCode).orElseThrow().getId();
        return breakpoints.findWhonetBreakpointRule(standardId, organismId, antibioticId, "ZONE", "5 mcg", null, null);
    }

    @Test
    public void anOrganismInTwoGroupsReadsTheRuleOfTheFirstGroupByName() {
        groupRule("ffffffff-0000-0000-0000-000000000001", "Enterobacterales", "2");
        groupRule("00000000-0000-0000-0000-000000000001", "Gram negative rods", "8");
        String organismId = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();

        MicroBreakpointRule read = breakpoints.findBreakpointRule(standardId, organismId,
                Set.of("Gram negative rods", "Enterobacterales"), antibioticId, "MIC", null, "MIC");

        assertEquals("Enterobacterales", read.getOrganismGroup());
        assertEquals(0, new BigDecimal("2").compareTo(read.getSusceptibleValue()));
    }

    private void groupRule(String id, String group, String susceptible) {
        MicroBreakpointRule rule = new MicroBreakpointRule();
        rule.setId(id);
        rule.setStandardId(standardId);
        rule.setAntibioticId(antibioticId);
        rule.setOrganismGroup(group);
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(new BigDecimal(susceptible));
        rule.setResistantValue(new BigDecimal("64"));
        rules.insert(rule);
    }

    @Test
    public void onlyAUrineSpecimenUsesAUrinaryRule() {
        String intravenous = rule("FAMILY_CODE", "EBC", "Intravenous", "8");
        String urinary = rule("FAMILY_CODE", "EBC", "Oral, Uncomplicated urinary tract infection", "32");
        rule("FAMILY_CODE", "EBC", "Oral, Infections originating from the urinary tract", "1");

        assertEquals(intravenous, match("kpn", "bl", null).getId());
        assertEquals(urinary, match("kpn", "ur", null).getId());
    }

    @Test
    public void aCloserUrinaryRuleLeavesOtherSpecimensWithoutABreakpoint() {
        rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", null, "2");
        String urinary = rule("GENUS_CODE", "KL-", "Uncomplicated urinary tract infection", "3");

        assertNull(match("kpn", "bl", null));
        assertNull(match("kpn", null, null));
        assertNull(match("kpn", "bl", "NON_MENINGITIS"));
        assertEquals(urinary, match("kpn", "ur", null).getId());
    }

    @Test
    public void anOrganismWithOnlyAUrinaryRuleHasNoBreakpointOutsideUrine() {
        String urinary = rule("GENUS_CODE", "KL-", "Uncomplicated urinary tract infection", "3");

        assertNull(match("kpn", "bl", null));
        assertEquals(urinary, match("kpn", "ur", null).getId());
    }

    @Test
    public void aUrineSpecimenWithoutAUrinaryRuleUsesTheGeneralOne() {
        String general = rule("FAMILY_CODE", "EBC", null, "2");

        assertEquals(general, match("kpn", "ur", null).getId());
    }

    @Test
    public void aSpinalFluidSpecimenTakesTheMeningitisRule() {
        String meningitis = rule("FAMILY_CODE", "EBC", "Meningitis, Endocarditis", "1");
        rule("FAMILY_CODE", "EBC", "Non-meningitis, Non-endocarditis", "2");

        assertEquals(meningitis, match("kpn", "sf", null).getId());
        assertEquals(meningitis, match("kpn", "SF", "NON_MENINGITIS").getId());
    }

    @Test
    public void anotherSpecimenTakesTheNonMeningitisRuleOnlyWhenTheRunSaysSo() {
        rule("FAMILY_CODE", "EBC", "Meningitis", "1");
        String nonMeningitis = rule("FAMILY_CODE", "EBC", "Non-meningitis", "2");

        assertNull(match("kpn", "bl", null));
        assertNull(match("kpn", null, null));
        assertEquals(nonMeningitis, match("kpn", "bl", "NON_MENINGITIS").getId());
    }

    @Test
    public void aGeneralRuleBesideTheMeningitisOnesNeedsNoIndication() {
        rule("FAMILY_CODE", "EBC", "Meningitis", "1");
        rule("FAMILY_CODE", "EBC", "Non-meningitis", "2");
        String general = rule("FAMILY_CODE", "EBC", null, "3");

        assertEquals(general, match("kpn", "bl", null).getId());
    }

    @Test
    public void aMeningitisRunNeverTakesANonMeningitisRuleNorABroaderOne() {
        rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", "Non-meningitis", "2");

        assertNull(match("kpn", "sf", null));
        assertNull(match("kpn", "bl", "MENINGITIS"));
    }

    @Test
    public void aRunForMeningitisTakesTheMeningitisRuleOnAnySpecimen() {
        String meningitis = rule("FAMILY_CODE", "EBC", "Meningitis", "1");
        rule("FAMILY_CODE", "EBC", "Non-meningitis", "2");
        String general = rule("FAMILY_CODE", "EBC", null, "3");

        assertEquals(meningitis, match("kpn", "bl", "MENINGITIS").getId());
        assertEquals(general, match("kpn", "bl", "ENDOCARDITIS").getId());
    }

    @Test
    public void aRunForEndocarditisTakesTheEndocarditisRule() {
        String endocarditis = rule("FAMILY_CODE", "EBC", "Endocarditis", "1");
        rule("FAMILY_CODE", "EBC", "Endocarditis with combination treatment", "4");
        String nonEndocarditis = rule("FAMILY_CODE", "EBC", "Non-endocarditis", "2");

        assertEquals(endocarditis, match("kpn", "bl", "ENDOCARDITIS").getId());
        assertEquals(nonEndocarditis, match("kpn", "bl", "NON_MENINGITIS").getId());
        assertNull(match("kpn", "bl", null));
    }

    @Test
    public void aMeningitisRunTakesNeitherANonEndocarditisRuleNorAScreenOneNorABroaderOne() {
        rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", "Endocarditis", "2");
        rule("FAMILY_CODE", "EBC", "Non-endocarditis", "3");
        rule("FAMILY_CODE", "EBC", "Screen", "4");

        assertNull(match("kpn", "bl", "MENINGITIS"));
        assertNull(match("kpn", "sf", null));
    }

    @Test
    public void anEndocarditisRunTakesNeitherANonMeningitisRuleNorABroaderOne() {
        rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", "Meningitis", "2");
        rule("FAMILY_CODE", "EBC", "Non-meningitis", "3");

        assertNull(match("kpn", "bl", "ENDOCARDITIS"));
    }

    @Test
    public void aRuleSharedByMeningitisAndEndocarditisServesEither() {
        String shared = rule("FAMILY_CODE", "EBC", "Meningitis, Endocarditis", "1");
        String neither = rule("FAMILY_CODE", "EBC", "Non-meningitis, Non-endocarditis", "2");

        assertEquals(shared, match("kpn", "bl", "MENINGITIS").getId());
        assertEquals(shared, match("kpn", "bl", "ENDOCARDITIS").getId());
        assertEquals(neither, match("kpn", "bl", "NON_MENINGITIS").getId());
        assertNull(match("kpn", "bl", null));
    }

    @Test
    public void noBroaderRuleStandsInWhenTheIndicationIsNotStated() {
        rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", "Meningitis", "2");
        String nonMeningitis = rule("FAMILY_CODE", "EBC", "Non-meningitis", "3");

        assertNull(match("kpn", "bl", null));
        assertEquals(nonMeningitis, match("kpn", "bl", "NON_MENINGITIS").getId());
    }

    @Test
    public void aBroaderRuleStandsInForACloserOneTheStatedIndicationRulesOut() {
        String general = rule("ALL", "Gen", null, "1");
        rule("FAMILY_CODE", "EBC", "Meningitis", "2");

        assertEquals(general, match("kpn", "bl", "NON_MENINGITIS").getId());
        assertEquals(general, match("kpn", "bl", "ENDOCARDITIS").getId());
        assertNull(match("kpn", "bl", null));
    }

    @Test
    public void anOralRuleDoesNotStandInForTheIndicationRulesWhenNoneIsStated() {
        String meningitis = rule("FAMILY_CODE", "EBC", "Meningitis, Endocarditis", "1");
        String neither = rule("FAMILY_CODE", "EBC", "Non-meningitis, Non-endocarditis", "2");
        rule("FAMILY_CODE", "EBC", "Oral", "4");

        assertNull(match("kpn", "bl", null));
        assertEquals(meningitis, match("kpn", "bl", "MENINGITIS").getId());
        assertEquals(neither, match("kpn", "bl", "NON_MENINGITIS").getId());
    }

    @Test
    public void aScreenRuleAnswersWhenItsLevelHasNoIndicationRules() {
        rule("FAMILY_CODE", "EBC", "Meningitis", "1");
        String screen = rule("GENUS_CODE", "KL-", "Screen", "2");

        assertEquals(screen, match("kpn", "bl", null).getId());
    }

    @Test
    public void aScreenRuleDoesNotStandInForTheEndocarditisRulesWhenNoIndicationIsStated() {
        rule("FAMILY_CODE", "EBC", "Endocarditis", "1");
        rule("FAMILY_CODE", "EBC", "Non-endocarditis", "2");
        rule("FAMILY_CODE", "EBC", "Screen", "4");

        assertNull(match("kpn", "bl", null));
    }

    @Test
    public void noRuleMatchesAnOrganismOutsideEveryLevel() {
        rule("FAMILY_CODE", "EBC", null, "2");

        assertNull(match("kma"));
    }

    @Test
    public void anOrganismWithoutAWhonetCodeHasNoWhonetRule() {
        rule("ALL", "Gen", null, "1");

        assertNull(
                breakpoints.findWhonetBreakpointRule(standardId, "lab-uncoded", antibioticId, "MIC", null, null, null));
    }

    @Test
    public void theEarlierLookupNeverReturnsAWhonetRule() {
        rule("ALL", "Gen", null, "1");
        String organismId = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();

        assertNull(breakpoints.findBreakpointRule(standardId, organismId, java.util.Set.of(), antibioticId, "MIC", null,
                "MIC"));
    }

    @Test
    public void aZoneRuleAppliesOnlyToItsDiskContent() {
        MicroBreakpointRule zone = rules.get(rule("FAMILY_CODE", "EBC", null, "21")).orElseThrow();
        zone.setBreakpointType("ZONE");
        zone.setDiskContent("5 mcg");
        rules.update(zone);
        String organismId = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();

        assertEquals(zone.getId(), breakpoints
                .findWhonetBreakpointRule(standardId, organismId, antibioticId, "ZONE", "5 mcg", null, null).getId());
        assertNull(breakpoints.findWhonetBreakpointRule(standardId, organismId, antibioticId, "ZONE", "10 mcg", null,
                null));
        assertNull(
                breakpoints.findWhonetBreakpointRule(standardId, organismId, antibioticId, "ZONE", null, null, null));
    }

    @Test
    public void aDiskContentMatchesHoweverItIsSpelled() {
        MicroBreakpointRule zone = rules.get(rule("FAMILY_CODE", "EBC", null, "21")).orElseThrow();
        zone.setBreakpointType("ZONE");
        zone.setDiskContent("5 mcg");
        rules.update(zone);
        String organismId = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();

        for (String spelling : new String[] { "5ug", "5 µg", "5mcg", "5 MCG" }) {
            assertEquals(spelling, zone.getId(), breakpoints
                    .findWhonetBreakpointRule(standardId, organismId, antibioticId, "ZONE", spelling, null, null)
                    .getId());
        }
        assertNull(breakpoints.findWhonetBreakpointRule(standardId, organismId, antibioticId, "ZONE", "50 mcg", null,
                null));
    }
}
