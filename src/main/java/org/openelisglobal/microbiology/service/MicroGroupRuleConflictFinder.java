package org.openelisglobal.microbiology.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openelisglobal.microbiology.form.MicroReportingRuleForm;
import org.springframework.stereotype.Component;

@Component
public class MicroGroupRuleConflictFinder {

    public record Conflict(MicroReportingRuleForm first, MicroReportingRuleForm second, String organismId) {
    }

    public List<Conflict> find(Map<String, Set<String>> groupsByOrganismId, List<MicroReportingRuleForm> rules) {
        List<MicroReportingRuleForm> active = rules.stream().filter(rule -> Boolean.TRUE.equals(rule.active)).toList();
        List<MicroReportingRuleForm> candidates = active.stream()
                .filter(rule -> rule.organismId == null && rule.organismGroup != null).toList();
        List<MicroReportingRuleForm> speciesRules = active.stream().filter(rule -> rule.organismId != null).toList();
        List<Conflict> conflicts = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            for (int j = i + 1; j < candidates.size(); j++) {
                MicroReportingRuleForm first = candidates.get(i);
                MicroReportingRuleForm second = candidates.get(j);
                if (Objects.equals(first.organismGroup, second.organismGroup) || !tieAndDisagree(first, second)) {
                    continue;
                }
                String organismId = firstOrganism(groupsByOrganismId, first, second, speciesRules);
                if (organismId != null) {
                    conflicts.add(new Conflict(first, second, organismId));
                }
            }
        }
        return conflicts;
    }

    public boolean tiesWithAnother(MicroReportingRuleForm rule, List<MicroReportingRuleForm> rules) {
        return Boolean.TRUE.equals(rule.active) && rules.stream()
                .anyMatch(other -> Boolean.TRUE.equals(other.active) && !Objects.equals(other.id, rule.id)
                        && Objects.equals(other.organismId, rule.organismId)
                        && Objects.equals(other.organismGroup, rule.organismGroup) && tieAndDisagree(rule, other));
    }

    private static boolean tieAndDisagree(MicroReportingRuleForm first, MicroReportingRuleForm second) {
        return Objects.equals(first.antibioticId, second.antibioticId)
                && Objects.equals(first.clinicalContext, second.clinicalContext) && sampleTypesTie(first, second)
                && tie(first.locationIds, second.locationIds) && disagree(first, second);
    }

    private static String firstOrganism(Map<String, Set<String>> groupsByOrganismId, MicroReportingRuleForm first,
            MicroReportingRuleForm second, List<MicroReportingRuleForm> speciesRules) {
        for (Map.Entry<String, Set<String>> entry : groupsByOrganismId.entrySet()) {
            Set<String> groups = entry.getValue();
            if (groups.contains(first.organismGroup) && groups.contains(second.organismGroup)
                    && speciesRules.stream().noneMatch(species -> settles(species, entry.getKey(), first, second))) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static boolean settles(MicroReportingRuleForm species, String organismId, MicroReportingRuleForm first,
            MicroReportingRuleForm second) {
        if (!organismId.equals(species.organismId) || !Objects.equals(species.antibioticId, first.antibioticId)
                || species.clinicalContext != null && !species.clinicalContext.equals(first.clinicalContext)) {
            return false;
        }
        return covers(species.sampleTypeIds, first.sampleTypeIds, second.sampleTypeIds)
                && covers(species.locationIds, first.locationIds, second.locationIds);
    }

    private static boolean covers(List<String> species, List<String> first, List<String> second) {
        List<String> where = species == null ? List.of() : species;
        List<String> a = first == null ? List.of() : first;
        List<String> b = second == null ? List.of() : second;
        return where.isEmpty() || !a.isEmpty() && a.stream().filter(b::contains).allMatch(where::contains);
    }

    private static boolean tie(List<String> first, List<String> second) {
        List<String> a = first == null ? List.of() : first;
        List<String> b = second == null ? List.of() : second;
        return a.isEmpty() && b.isEmpty() || !a.isEmpty() && !b.isEmpty() && a.stream().anyMatch(b::contains);
    }

    private static boolean sampleTypesTie(MicroReportingRuleForm first, MicroReportingRuleForm second) {
        List<String> firstTypes = first.sampleTypeIds == null ? List.of() : first.sampleTypeIds;
        List<String> secondTypes = second.sampleTypeIds == null ? List.of() : second.sampleTypeIds;
        if (firstTypes.isEmpty() && secondTypes.isEmpty()) {
            return true;
        }
        if (firstTypes.isEmpty() || secondTypes.isEmpty()) {
            return false;
        }
        return firstTypes.stream().anyMatch(secondTypes::contains);
    }

    private static boolean disagree(MicroReportingRuleForm first, MicroReportingRuleForm second) {
        return !Objects.equals(first.reportBehavior, second.reportBehavior)
                || !Objects.equals(first.cascadeCondition, second.cascadeCondition)
                || !Objects.equals(first.note, second.note) || !Objects.equals(first.noteWhen, second.noteWhen);
    }
}
