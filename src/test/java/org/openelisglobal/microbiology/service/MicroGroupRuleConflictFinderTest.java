package org.openelisglobal.microbiology.service;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.openelisglobal.microbiology.form.MicroReportingRuleForm;

public class MicroGroupRuleConflictFinderTest {

    private final MicroGroupRuleConflictFinder finder = new MicroGroupRuleConflictFinder();
    private final Map<String, Set<String>> groups = Map.of("eco", Set.of("Enterobacterales", "Gram negative"));

    @Test
    public void groupRulesThatDisagreeForTheSameLocationsConflict() {
        assertEquals(1, finder.find(groups, List.of(rule("Enterobacterales", "ALWAYS", List.of("w3")),
                rule("Gram negative", "SUPPRESS_UNLESS_RESISTANT", List.of("w3")))).size());
        assertEquals(1, finder.find(groups, List.of(rule("Enterobacterales", "ALWAYS", List.of()),
                rule("Gram negative", "SUPPRESS_UNLESS_RESISTANT", List.of()))).size());
    }

    @Test
    public void groupRulesForDifferentLocationsDoNotConflict() {
        assertEquals(0, finder.find(groups, List.of(rule("Enterobacterales", "ALWAYS", List.of("w3")),
                rule("Gram negative", "SUPPRESS_UNLESS_RESISTANT", List.of("w5")))).size());
        assertEquals(0, finder.find(groups, List.of(rule("Enterobacterales", "ALWAYS", List.of("w3")),
                rule("Gram negative", "SUPPRESS_UNLESS_RESISTANT", List.of()))).size());
    }

    @Test
    public void aSpeciesRuleSettlesGroupRulesOnlyWhereItApplies() {
        var anyLocation = List.of(rule("Enterobacterales", "ALWAYS", List.of()),
                rule("Gram negative", "SUPPRESS_UNLESS_RESISTANT", List.of()));
        assertEquals(1, finder.find(groups, concat(anyLocation, species(List.of("w5")))).size());
        assertEquals(0, finder.find(groups, concat(anyLocation, species(List.of()))).size());
        var ward3 = List.of(rule("Enterobacterales", "ALWAYS", List.of("w3")),
                rule("Gram negative", "SUPPRESS_UNLESS_RESISTANT", List.of("w3")));
        assertEquals(0, finder.find(groups, concat(ward3, species(List.of("w3")))).size());
        assertEquals(0, finder.find(groups, concat(ward3, species(null))).size());
    }

    private static MicroReportingRuleForm species(List<String> locations) {
        var rule = rule(null, "ALWAYS", locations);
        rule.organismId = "eco";
        return rule;
    }

    private static List<MicroReportingRuleForm> concat(List<MicroReportingRuleForm> rules,
            MicroReportingRuleForm extra) {
        var all = new java.util.ArrayList<>(rules);
        all.add(extra);
        return all;
    }

    private static MicroReportingRuleForm rule(String group, String behavior, List<String> locations) {
        var rule = new MicroReportingRuleForm();
        rule.antibioticId = "amp";
        rule.organismGroup = group;
        rule.reportBehavior = behavior;
        rule.locationIds = locations;
        rule.active = true;
        return rule;
    }
}
