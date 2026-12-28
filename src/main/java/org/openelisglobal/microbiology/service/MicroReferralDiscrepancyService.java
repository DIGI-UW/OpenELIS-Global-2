package org.openelisglobal.microbiology.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroReferralDiscrepancyService {

    public record Comparison(String agent, String siteMethod, String site, String cphlMethod, String cphl,
            String grade) {
    }

    private static final Set<String> RETIRED_RUNS = Set.of("CANCELLED", "INVALIDATED");

    private final MicroReferringResultService referring;
    private final MicroAstService ast;
    private final MicroAntibioticDAO antibiotics;

    public MicroReferralDiscrepancyService(MicroReferringResultService referring, MicroAstService ast,
            MicroAntibioticDAO antibiotics) {
        this.referring = referring;
        this.ast = ast;
        this.antibiotics = antibiotics;
    }

    @Transactional(readOnly = true)
    public List<Comparison> compare(String isolateId) {
        var site = referring.get(isolateId).agents();
        if (site.isEmpty())
            return List.of();
        Map<String, MicroAstReading> cphl = new HashMap<>();
        for (var run : ast.getRunsForIsolate(isolateId)) {
            if (RETIRED_RUNS.contains(run.getStatus()))
                continue;
            for (var reading : ast.latestReadings(run.getId())) {
                if (reading.getEnteredInErrorAt() == null)
                    cphl.merge(reading.getAntibioticId(), reading,
                            (a, b) -> b.getCreatedAt().after(a.getCreatedAt()) ? b : a);
            }
        }
        Map<String, String> siteResults = new LinkedHashMap<>();
        Map<String, String> siteMethods = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        for (var agent : site) {
            siteResults.put(agent.antibioticId(), agent.interpretation());
            siteMethods.put(agent.antibioticId(), agent.method());
            names.put(agent.antibioticId(), agent.antibioticName());
        }
        Map<String, String> cphlResults = new LinkedHashMap<>();
        cphl.forEach((id, reading) -> cphlResults.put(id, effective(reading)));
        return agents(siteResults, cphlResults).stream()
                .map(c -> new Comparison(
                        names.computeIfAbsent(c.agent(),
                                id -> antibiotics.get(id).map(MicroAntibiotic::getDisplayName).orElse(id)),
                        siteMethods.get(c.agent()), c.site(),
                        cphl.containsKey(c.agent()) ? cphl.get(c.agent()).getMethod() : null, c.cphl(), c.grade()))
                .sorted(Comparator.comparing(Comparison::agent)).toList();
    }

    public String organism(String site, String cphl) {
        if (site == null || cphl == null || site.trim().equalsIgnoreCase(cphl.trim()))
            return null;
        return genus(site).equals(genus(cphl)) ? "SPECIES" : "GENUS";
    }

    public List<Comparison> agents(Map<String, String> site, Map<String, String> cphl) {
        var agents = new LinkedHashSet<>(site.keySet());
        agents.addAll(cphl.keySet());
        List<Comparison> rows = new ArrayList<>();
        for (String agent : agents) {
            rows.add(new Comparison(agent, null, site.get(agent), null, cphl.get(agent),
                    grade(category(site.get(agent)), category(cphl.get(agent)))));
        }
        return rows;
    }

    private static String effective(MicroAstReading reading) {
        return reading.getOverrideInterpretation() == null || reading.getOverrideInterpretation().isBlank()
                ? reading.getInterpretation()
                : reading.getOverrideInterpretation();
    }

    private static String grade(String site, String cphl) {
        if (site == null || cphl == null || site.equals(cphl))
            return null;
        if (site.equals("S") && cphl.equals("R"))
            return "VERY_MAJOR";
        if (site.equals("R") && cphl.equals("S"))
            return "MAJOR";
        return "MINOR";
    }

    private static String category(String interpretation) {
        if (interpretation == null)
            return null;
        return switch (interpretation.trim().toUpperCase(Locale.ROOT)) {
        case "S", "SUSCEPTIBLE" -> "S";
        case "I", "SDD", "INTERMEDIATE", "SUSCEPTIBLE_DOSE_DEPENDENT" -> "I";
        case "R", "RESISTANT" -> "R";
        default -> null;
        };
    }

    private static String genus(String organism) {
        return organism.trim().split("[\\s,]+")[0].toLowerCase(Locale.ROOT);
    }
}
