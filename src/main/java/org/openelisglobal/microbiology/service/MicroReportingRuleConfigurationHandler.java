package org.openelisglobal.microbiology.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openelisglobal.configuration.service.AbstractCatalogCsvHandler;
import org.openelisglobal.configuration.service.CatalogReferenceResolver;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.form.MicroInterpretationRuleForm;
import org.openelisglobal.microbiology.form.MicroReportingRuleForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.stereotype.Component;

@Component
public class MicroReportingRuleConfigurationHandler extends AbstractCatalogCsvHandler {
    private static final String ALWAYS_RESISTANT_SOURCE = "Configuration file";

    private final MicroReportingRuleService reportingRules;
    private final MicroInterpretationRuleService interpretationRules;
    private final MicroOrganismDAO organisms;
    private final MicroAntibioticDAO antibiotics;
    private final CatalogReferenceResolver resolver;
    private final MicroGroupRuleConflictFinder conflicts;

    public MicroReportingRuleConfigurationHandler(MicroReportingRuleService reportingRules,
            MicroInterpretationRuleService interpretationRules, MicroOrganismDAO organisms,
            MicroAntibioticDAO antibiotics, CatalogReferenceResolver resolver, MicroGroupRuleConflictFinder conflicts) {
        this.reportingRules = reportingRules;
        this.interpretationRules = interpretationRules;
        this.organisms = organisms;
        this.antibiotics = antibiotics;
        this.resolver = resolver;
        this.conflicts = conflicts;
    }

    @Override
    public String getDomainName() {
        return "microbiology-reporting-rules";
    }

    @Override
    public int getLoadOrder() {
        return 350;
    }

    @Override
    protected String[] requiredColumns() {
        return new String[] { "organism_level", "organism", "specimen_group", "agent", "report_default" };
    }

    @Override
    protected void load(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary, String fileName) {
        List<LoadedRow<String>> outcomes = transaction.run(() -> {
            List<LoadedRow<String>> results = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            Map<String, Integer> ruleLines = new HashMap<>();
            for (CsvRow row : rows) {
                try {
                    results.add(loadRow(row, ruleLines));
                } catch (IllegalArgumentException e) {
                    errors.add(rowError(row.lineNumber(), e));
                    flushUnresolvedReferences(fileName, row.lineNumber());
                }
            }
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException(String.join("; ", errors));
            }
            checkGroupRuleConflicts(ruleLines);
            return results;
        });
        for (int i = 0; i < outcomes.size(); i++) {
            summary.record(outcomes.get(i), getClass().getSimpleName(), rows.get(i).lineNumber());
        }
    }

    private LoadedRow<String> loadRow(CsvRow row, Map<String, Integer> ruleLines) {
        if ("(isolate)".equalsIgnoreCase(row.get("agent"))) {
            return LoadedRow.skipped("Isolate-level notes are not supported");
        }
        String level = required(row, "organism_level").toUpperCase(Locale.ROOT);
        MicroOrganism organism = null;
        String organismGroup = null;
        switch (level) {
        case "SPECIES" -> organism = species(row);
        case "GROUP" -> {
            organismGroup = required(row, "organism");
            if (!organisms.getLabGroupNames().contains(organismGroup)) {
                throw new IllegalArgumentException(
                        "Line " + row.lineNumber() + ": unknown organism group " + organismGroup);
            }
        }
        case "ANY" -> {
        }
        default -> throw new IllegalArgumentException("Line " + row.lineNumber()
                + ": organism_level must be SPECIES, GROUP or ANY, was '" + row.get("organism_level") + "'");
        }
        String organismId = organism == null ? null : organism.getId();
        Set<String> sampleTypeIds = sampleTypeIds(row);
        String code = required(row, "agent");
        MicroAntibiotic antibiotic = resolver.resolveAntibiotic(code, getDomainName());
        if (antibiotic == null) {
            throw new IllegalArgumentException("Line " + row.lineNumber() + ": unknown antibiotic " + code);
        }
        String behavior = reportBehavior(row);
        String note = row.isBlank("comment") ? null : row.get("comment");
        String noteWhen = note == null ? null : noteWhen(row);
        String clinicalContext = MicroBreakpointClinicalContext
                .validate(row.isBlank("indication") ? null : row.get("indication"));
        String cascadeCondition = cascadeCondition(row, behavior);
        boolean alwaysResistant = "YES".equalsIgnoreCase(row.get("always_report_R"));
        if (alwaysResistant && organismId == null && organismGroup == null) {
            throw new IllegalArgumentException(
                    "Line " + row.lineNumber() + ": always_report_R needs a SPECIES or GROUP organism_level");
        }
        if (behavior == null && !alwaysResistant) {
            return LoadedRow.skipped("Nothing to load");
        }

        boolean created = false;
        boolean changed = false;
        String id = null;
        if (behavior != null) {
            MicroReportingRuleForm existing = existingReportingRule(antibiotic.getId(), organismId, organismGroup,
                    sampleTypeIds, clinicalContext);
            MicroReportingRuleForm form = new MicroReportingRuleForm();
            form.id = existing == null ? null : existing.id;
            form.antibioticId = antibiotic.getId();
            form.organismId = organismId;
            form.organismGroup = organismGroup;
            form.sampleTypeIds = new ArrayList<>(sampleTypeIds);
            form.clinicalContext = clinicalContext;
            form.reportBehavior = behavior;
            form.cascadeCondition = cascadeCondition;
            form.note = note;
            form.noteWhen = noteWhen;
            form.addAutomatically = row.has("add_automatically") ? "YES".equalsIgnoreCase(row.get("add_automatically"))
                    : existing != null && existing.addAutomatically;
            form.active = !"NO".equalsIgnoreCase(row.get("active"));
            boolean unchanged = existing != null && sameReportingRule(existing, form);
            created |= existing == null;
            changed |= existing != null && !unchanged;
            id = unchanged ? existing.id : reportingRules.save(form, SYS_USER_ID).getId();
            ruleLines.put(id, row.lineNumber());
        }
        if (alwaysResistant) {
            MicroInterpretationRuleForm existing = existingInterpretationRule(antibiotic.getId(), organismId,
                    organismGroup);
            MicroInterpretationRuleForm form = new MicroInterpretationRuleForm();
            form.id = existing == null ? null : existing.id;
            form.antibioticId = antibiotic.getId();
            form.organismId = organismId;
            form.organismGroup = organismGroup;
            form.interpretation = "RESISTANT";
            form.source = existing == null ? ALWAYS_RESISTANT_SOURCE : existing.source;
            form.active = true;
            boolean unchanged = existing != null && sameInterpretationRule(existing, form);
            created |= existing == null;
            changed |= existing != null && !unchanged;
            String savedId = unchanged ? existing.id : interpretationRules.save(form, SYS_USER_ID).getId();
            id = id == null ? savedId : id;
        }
        if (created) {
            return LoadedRow.created(id);
        }
        return changed ? LoadedRow.updated(id) : LoadedRow.unchanged("Rule unchanged");
    }

    private void checkGroupRuleConflicts(Map<String, Integer> ruleLines) {
        Map<String, Set<String>> groupsByOrganismId = new HashMap<>();
        for (MicroOrganism organism : organisms.getAll()) {
            groupsByOrganismId.put(organism.getId(), Set.copyOf(organism.getLabGroups()));
        }
        List<String> errors = new ArrayList<>();
        for (MicroGroupRuleConflictFinder.Conflict conflict : conflicts.find(groupsByOrganismId,
                reportingRules.getRules())) {
            Integer firstLine = ruleLines.get(conflict.first().id);
            Integer secondLine = ruleLines.get(conflict.second().id);
            if (firstLine == null && secondLine == null) {
                continue;
            }
            String organismName = organisms.get(conflict.organismId()).map(MicroOrganism::getDisplayName).orElse("");
            String agentCode = antibiotics.get(conflict.first().antibioticId).map(MicroAntibiotic::getWhonetCode)
                    .orElse("");
            if (firstLine != null && secondLine != null) {
                boolean firstIsX = firstLine < secondLine;
                MicroReportingRuleForm x = firstIsX ? conflict.first() : conflict.second();
                MicroReportingRuleForm y = firstIsX ? conflict.second() : conflict.first();
                errors.add("Lines " + Math.min(firstLine, secondLine) + " and " + Math.max(firstLine, secondLine)
                        + ": rules for groups " + x.organismGroup + " and " + y.organismGroup + " disagree for "
                        + organismName + " on " + agentCode);
            } else {
                MicroReportingRuleForm fromFile = firstLine != null ? conflict.first() : conflict.second();
                MicroReportingRuleForm existing = firstLine != null ? conflict.second() : conflict.first();
                errors.add("Line " + (firstLine != null ? firstLine : secondLine) + ": rule for group "
                        + fromFile.organismGroup + " disagrees with the existing rule for group "
                        + existing.organismGroup + " for " + organismName + " on " + agentCode);
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", errors));
        }
    }

    private MicroOrganism species(CsvRow row) {
        if (!row.isBlank("organism_source") && !row.isBlank("organism_code")) {
            String source = row.get("organism_source");
            String code = row.get("organism_code");
            return organisms.findByReference(source, code).orElseThrow(() -> new IllegalArgumentException(
                    "Line " + row.lineNumber() + ": unknown organism " + row.get("organism")));
        }
        String name = required(row, "organism");
        MicroOrganism organism = resolver.resolveOrganism(name, getDomainName());
        if (organism == null) {
            throw new IllegalArgumentException("Line " + row.lineNumber() + ": unknown organism " + name);
        }
        return organism;
    }

    private Set<String> sampleTypeIds(CsvRow row) {
        Set<String> ids = new HashSet<>();
        String value = row.get("specimen_group");
        if (value.isEmpty() || "ANY".equalsIgnoreCase(value)) {
            return ids;
        }
        for (String name : value.split("\\s*;\\s*")) {
            if (name.isEmpty()) {
                continue;
            }
            TypeOfSample sampleType = resolver.resolveSampleType(name, getDomainName());
            if (sampleType == null) {
                throw new IllegalArgumentException("Line " + row.lineNumber() + ": unknown sample type " + name);
            }
            ids.add(sampleType.getId());
        }
        return ids;
    }

    private static String reportBehavior(CsvRow row) {
        String value = row.get("report_default");
        if (value.isEmpty()) {
            return null;
        }
        String behavior = MicroReportingRuleService.REPORT_DEFAULTS.get(value.toUpperCase(Locale.ROOT));
        if (behavior == null) {
            throw new IllegalArgumentException("Line " + row.lineNumber()
                    + ": report_default must be REPORT, REPORT_IF_R, CASCADE or DONT_REPORT, was '" + value + "'");
        }
        return behavior;
    }

    private static String noteWhen(CsvRow row) {
        String value = row.get("comment_when");
        String normalized = value.isEmpty() ? "ALWAYS" : value.toUpperCase(Locale.ROOT);
        return switch (normalized) {
        case "ALWAYS", "WHEN_R", "WHEN_S" -> normalized;
        default -> throw new IllegalArgumentException(
                "Line " + row.lineNumber() + ": comment_when must be ALWAYS, WHEN_R or WHEN_S, was '" + value + "'");
        };
    }

    private static String cascadeCondition(CsvRow row, String behavior) {
        if (!"CASCADE".equals(behavior)) {
            return null;
        }
        String condition = row.isBlank("cascade_condition") ? null : row.get("cascade_condition");
        if (condition == null && !row.isBlank("cascade_when")) {
            condition = (row.get("cascade_when") + " " + row.get("trigger_agents")).trim();
        }
        return condition;
    }

    private MicroReportingRuleForm existingReportingRule(String antibioticId, String organismId, String organismGroup,
            Set<String> sampleTypeIds, String clinicalContext) {
        for (MicroReportingRuleForm rule : reportingRules.getRules()) {
            if (antibioticId.equals(rule.antibioticId) && Objects.equals(organismId, rule.organismId)
                    && Objects.equals(organismGroup, rule.organismGroup)
                    && Objects.equals(clinicalContext, rule.clinicalContext)
                    && new HashSet<>(rule.sampleTypeIds).equals(sampleTypeIds) && rule.locationIds.isEmpty()) {
                return rule;
            }
        }
        return null;
    }

    private MicroInterpretationRuleForm existingInterpretationRule(String antibioticId, String organismId,
            String organismGroup) {
        for (MicroInterpretationRuleForm rule : interpretationRules.getRules()) {
            if (antibioticId.equals(rule.antibioticId) && Objects.equals(organismId, rule.organismId)
                    && Objects.equals(organismGroup, rule.organismGroup)) {
                return rule;
            }
        }
        return null;
    }

    private static boolean sameReportingRule(MicroReportingRuleForm existing, MicroReportingRuleForm wanted) {
        return Boolean.TRUE.equals(existing.active) == Boolean.TRUE.equals(wanted.active)
                && Objects.equals(existing.reportBehavior, wanted.reportBehavior)
                && Objects.equals(existing.cascadeCondition, wanted.cascadeCondition)
                && Objects.equals(existing.note, wanted.note) && Objects.equals(existing.noteWhen, wanted.noteWhen)
                && existing.addAutomatically == wanted.addAutomatically;
    }

    private static boolean sameInterpretationRule(MicroInterpretationRuleForm existing,
            MicroInterpretationRuleForm wanted) {
        return Boolean.TRUE.equals(existing.active) && Objects.equals(existing.source, wanted.source);
    }

    private static String required(CsvRow row, String column) {
        if (row.isBlank(column)) {
            throw new IllegalArgumentException("Line " + row.lineNumber() + ": " + column + " is required");
        }
        return row.get(column).trim();
    }
}
