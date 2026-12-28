package org.openelisglobal.microbiology.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class MicroReferralDiscrepancyService {

    public record Comparison(String agent, String site, String cphl, String grade) {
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
            rows.add(new Comparison(agent, site.get(agent), cphl.get(agent),
                    grade(category(site.get(agent)), category(cphl.get(agent)))));
        }
        return rows;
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
