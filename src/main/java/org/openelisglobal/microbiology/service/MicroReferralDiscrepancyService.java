package org.openelisglobal.microbiology.service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.organization.service.OrganizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroReferralDiscrepancyService {

    public record Comparison(String agent, String siteMethod, String site, String cphlMethod, String cphl,
            String grade) {
    }

    public record Flags(String isolateLabel, String organism, List<Comparison> agents, Timestamp at) {
    }

    public record Count(String referringLabId, String referringLab, String grade, long count) {
    }

    private final MicroReferringResultService referring;
    private final MicroAstReportChoiceService choices;
    private final MicroAntibioticDAO antibiotics;
    private final MicroOrganismDAO organisms;
    private final MicroIsolateDAO isolates;
    private final OrganizationService organizations;

    public MicroReferralDiscrepancyService(MicroReferringResultService referring, MicroAstReportChoiceService choices,
            MicroAntibioticDAO antibiotics, MicroOrganismDAO organisms, MicroIsolateDAO isolates,
            OrganizationService organizations) {
        this.referring = referring;
        this.choices = choices;
        this.antibiotics = antibiotics;
        this.organisms = organisms;
        this.isolates = isolates;
        this.organizations = organizations;
    }

    @Transactional(readOnly = true)
    public List<Comparison> compare(String isolateId) {
        return compare(isolateId, choices.reviewedReadings(isolateId));
    }

    @Transactional(readOnly = true)
    public Flags flags(MicroIsolate isolate) {
        var cphl = choices.reviewedReadings(isolate.getId());
        var agents = compare(isolate.getId(), cphl).stream().filter(c -> c.grade() != null).toList();
        var organism = organism(isolate);
        if (organism == null && agents.isEmpty())
            return null;
        var at = Stream
                .concat(Stream.ofNullable(isolate.getIdentifiedAt()),
                        cphl.values().stream().map(MicroAstReading::getCreatedAt))
                .max(Comparator.naturalOrder()).orElse(isolate.getCreatedAt());
        return new Flags(isolate.getIsolateLabel(), organism, agents, at);
    }

    @Transactional(readOnly = true)
    public List<Count> counts(LocalDate from, LocalDate to) {
        Map<List<String>, Long> tally = new HashMap<>();
        for (var isolate : isolates.getReferredBetween(Timestamp.valueOf(from.atStartOfDay()),
                Timestamp.valueOf(to.plusDays(1).atStartOfDay()))) {
            var flags = flags(isolate);
            if (flags == null)
                continue;
            Stream.concat(Stream.ofNullable(flags.organism()), flags.agents().stream().map(Comparison::grade)).forEach(
                    grade -> tally.merge(List.of(isolate.getReceivedFromOrganizationId(), grade), 1L, Long::sum));
        }
        return tally.entrySet().stream().map(e -> {
            var lab = organizations.getOrganizationById(e.getKey().get(0));
            return new Count(e.getKey().get(0), lab == null ? null : lab.getOrganizationName(), e.getKey().get(1),
                    e.getValue());
        }).sorted(Comparator.comparing(Count::referringLab, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Count::grade)).toList();
    }

    public String organism(MicroIsolate isolate) {
        return organism(isolate, 2);
    }

    public boolean differs(MicroIsolate isolate) {
        return organism(isolate, Integer.MAX_VALUE) != null;
    }

    private String organism(MicroIsolate isolate, int length) {
        return organism(organismName(isolate.getReportedOrganismId(), isolate.getReportedOrganismText()),
                organismName(isolate.getOrganismId(), isolate.getPreliminaryOrganismText()), length);
    }

    private List<Comparison> compare(String isolateId, Map<String, MicroAstReading> cphl) {
        var site = referring.get(isolateId).agents();
        if (site.isEmpty())
            return List.of();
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
        return organism(site, cphl, 2);
    }

    private String organism(String site, String cphl, int length) {
        if (site == null || cphl == null)
            return null;
        var s = words(site, length);
        var c = words(cphl, length);
        if (s.length == 0 || c.length == 0)
            return null;
        if (abbreviates(s[0], c[0]))
            s[0] = c[0];
        else if (abbreviates(c[0], s[0]))
            c[0] = s[0];
        if (Arrays.equals(s, c))
            return null;
        return s[0].equals(c[0]) ? "SPECIES" : "GENUS";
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

    private String organismName(String id, String text) {
        var fallback = text == null || text.isBlank() ? null : text.trim();
        return id == null ? fallback : organisms.get(id).map(MicroOrganism::getDisplayName).orElse(fallback);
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

    private static String[] words(String organism, int length) {
        var words = organism.trim().toLowerCase(Locale.ROOT).split("[\\s,]+|(?<=\\.)(?=[^\\s,])");
        return Arrays.copyOf(words, Math.min(length, words.length));
    }

    private static boolean abbreviates(String abbreviation, String genus) {
        return abbreviation.length() > 1 && abbreviation.endsWith(".") && !genus.endsWith(".")
                && genus.startsWith(abbreviation.substring(0, abbreviation.length() - 1));
    }
}
