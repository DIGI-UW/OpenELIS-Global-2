package org.openelisglobal.microbiology.service;

import java.util.*;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.form.MicroPatientReportForm;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.test.service.TestSectionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroPatientReportService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.testresultcomponent.service.TestResultComponentService components;
    @org.springframework.beans.factory.annotation.Autowired
    private MicrobiologyCaseAccessService access;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.program.service.ProgramService programs;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationService organizations;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseAmendmentDAO amendments;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroBreakpointRuleDAO breakpointRules;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.dictionary.service.DictionaryService dictionaries;
    private final MicroCaseDAO cases;
    private final MicroCaseAnalysisDAO links;
    private final MicroCaseInoculationDAO cultures;
    private final MicroIsolateDAO isolates;
    private final MicroOrganismDAO organisms;
    private final MicroAntibioticDAO antibiotics;
    private final MicroAstRunDAO runs;
    private final MicroAstRunAntibioticDAO runAntibiotics;
    private final MicroReportingRuleDAO reportingRules;
    private final MicroAstReportChoiceService choices;
    private final MicroBreakpointStandardDAO standards;
    private final MicroCaseTimelineService timeline;
    private final MicroDstService dst;
    private final ResultService results;
    private final IStatusService statuses;
    private final TestSectionService units;
    private final MicroCaseAuthorizationService authorization;
    private final MicroCaseActivityDAO activities;
    private final MicroReportVersionDAO versions;
    private final com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();

    public MicroPatientReportService(MicroCaseDAO cases, MicroCaseAnalysisDAO links, MicroCaseInoculationDAO cultures,
            MicroIsolateDAO isolates, MicroOrganismDAO organisms, MicroAntibioticDAO antibiotics, MicroAstRunDAO runs,
            MicroAstRunAntibioticDAO runAntibiotics, MicroReportingRuleDAO reportingRules,
            MicroAstReportChoiceService choices, MicroBreakpointStandardDAO standards,
            MicroCaseTimelineService timeline, MicroDstService dst, ResultService results, IStatusService statuses,
            TestSectionService units, MicroCaseAuthorizationService authorization, MicroCaseActivityDAO activities,
            MicroReportVersionDAO versions) {
        this.cases = cases;
        this.links = links;
        this.cultures = cultures;
        this.isolates = isolates;
        this.organisms = organisms;
        this.antibiotics = antibiotics;
        this.runs = runs;
        this.runAntibiotics = runAntibiotics;
        this.reportingRules = reportingRules;
        this.choices = choices;
        this.standards = standards;
        this.timeline = timeline;
        this.dst = dst;
        this.results = results;
        this.statuses = statuses;
        this.units = units;
        this.authorization = authorization;
        this.activities = activities;
        this.versions = versions;
    }

    public MicroPatientReportForm display(String caseId) {
        var c = cases.get(caseId).orElseThrow();
        if ("FINAL_RELEASED".equals(c.getFinalReleaseState())) {
            var latest = versions.getLatestByCaseId(caseId);
            if (latest != null && latest.getStructuredContent() != null)
                return issued(latest);
        }
        return preview(caseId);
    }

    public MicroPatientReportForm preview(String caseId) {
        var c = cases.get(caseId).orElseThrow();
        var form = new MicroPatientReportForm();
        form.caseId = caseId;
        form.labUnitId = c.getLabUnitId();
        form.labUnitName = units.get(c.getLabUnitId()).getLocalizedName();
        for (var a : links.getAnalyses(caseId)) {
            var link = links.getByCaseAndAnalysis(caseId, a.getId());
            if (!selected(link) || !onPatientReport(a)
                    || !"Finalized".equals(statuses.getAnalysisStatusForID(a.getStatusId()).name()))
                continue;
            var definitions = components.getComponentsByTestId(a.getTest().getId());
            var values = new LinkedHashMap<String, MicroPatientReportForm.Value>();
            var analysisResults = results.getResultsByAnalysis(a);
            for (var result : analysisResults) {
                if (result.getParentResult() != null)
                    continue;
                var componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
                var component = definitions.stream()
                        .filter(d -> componentId == null ? d.getIsPrimary() : d.getId().equals(componentId)).findFirst()
                        .orElse(null);
                if (!shown(component))
                    continue;
                if (componentId != null && component == null)
                    throw new IllegalStateException("REPORT_COMPONENT_UNAVAILABLE");
                String label = component != null ? component.getLabel()
                        : result.getAnalyte() == null ? "" : result.getAnalyte().getAnalyteName();
                String value = results.formatSimpleResultForDisplay(result);
                if ("D".equals(result.getResultType())) {
                    var quantified = analysisResults.stream()
                            .filter(child -> child.getParentResult() != null
                                    && result.getId().equals(child.getParentResult().getId())
                                    && "A".equals(child.getResultType()))
                            .map(results::formatSimpleResultForDisplay).filter(v -> v != null && !v.isBlank()).toList();
                    if (!quantified.isEmpty())
                        value += " " + String.join(" ", quantified);
                }
                values.merge(componentId + "|" + label,
                        new MicroPatientReportForm.Value(result.getId(), componentId, label, value),
                        (first, next) -> new MicroPatientReportForm.Value(first.resultId(), componentId, label,
                                first.value() + ", " + next.value()));
            }
            if (values.isEmpty())
                continue;
            var target = "ADDITIONAL".equals(link.getPlacement()) ? form.additional : form.initial;
            var lab = link.getPerformingLabId() == null ? null
                    : organizations.getOrganizationById(link.getPerformingLabId());
            target.add(new MicroPatientReportForm.Test(a.getId(), a.getTest().getName(),
                    new ArrayList<>(values.values()), lab == null ? null : lab.getOrganizationName()));
            form.validatedResults += values.size();
        }
        for (var row : cultures.getRows(caseId))
            if (row.getOutcome() != null && row.getOutcomeAt() != null) {
                var lab = lab(row.getPerformingLabId(), row.getReferenceLabNumber());
                form.cultures.add(new MicroPatientReportForm.Culture(row.getId(), row.getContainerIdentifier(),
                        row.getOutcome(), row.getOccurredAt(), row.getOutcomeAt(),
                        lab == null ? MicroCultureTiming.hours(row.getOccurredAt(), row.getOutcomeAt()) : null,
                        colonyCount(row), lab));
            }
        var release = amendments.getByCaseId(caseId).stream()
                .filter(a -> !MicroCaseAmendmentStatus.CANCELLED.name().equals(a.getStatus()))
                .reduce((earlier, later) -> later).map(MicroCaseAmendment::getId).orElse(null);
        var astNotPerformed = choices.getAstNotPerformed(caseId);
        astNotPerformed.values().removeIf(recorded -> !Objects.equals(release, recorded.amendmentId()));
        for (var isolate : isolates.getByCaseId(caseId)) {
            if (isolate.getCancelledAt() != null || !"CONFIRMED".equals(isolate.getIdentificationStatus())
                    || isolate.getOrganismId() == null)
                continue;
            var rows = new ArrayList<MicroPatientReportForm.Susceptibility>();
            var selectedReadings = choices.getSelectedReadings(isolate.getId());
            for (var reading : selectedReadings) {
                if (!choices.printed(reading))
                    continue;
                var agent = runAntibiotics.getByRunIdAndAntibioticId(reading.getAstRunId(), reading.getAntibioticId());
                var run = runs.get(reading.getAstRunId()).orElseThrow();
                var standard = standards.get(run.getBreakpointStandardId()).orElseThrow();
                var antibiotic = antibiotics.get(reading.getAntibioticId()).orElseThrow();
                rows.add(new MicroPatientReportForm.Susceptibility(antibiotic.getId(), antibiotic.getDisplayName(),
                        reading.getId(), run.getId(), reading.getRawText(), reading.getUnits(),
                        MicroAstReportChoiceService.interpretation(reading), standard.getAuthority(),
                        run.getBreakpointVersion(), reading.getMatchedBy(), run.getClinicalContext(),
                        reading.getOverrideInterpretation() != null && reading.getOverrideRuleId() == null,
                        reading.getOverrideInterpretation() != null || reading.getBreakpointRuleId() == null ? null
                                : breakpointRules.get(reading.getBreakpointRuleId())
                                        .map(MicroBreakpointRule::getSiteOfInfection).orElse(null)));
                agent.map(MicroAstRunAntibiotic::getReportRuleId).flatMap(reportingRules::get)
                        .map(rule -> rule.noteFor(MicroAstReportChoiceService.interpretation(reading)))
                        .ifPresent(text -> form.notes
                                .add(new MicroPatientReportForm.Note(text, null, null, "DRUG", reading.getId(), true)));
            }
            rows.sort(Comparator.comparing(MicroPatientReportForm.Susceptibility::agent));
            if (selectedReadings.isEmpty() && astNotPerformed.containsKey(isolate.getId()))
                form.notes.add(new MicroPatientReportForm.Note(astNotPerformed.get(isolate.getId()).statement(), null,
                        null, "AST", isolate.getId(), true));
            form.validatedResults += rows.size();
            var agentsByLab = new LinkedHashMap<MicroPatientReportForm.Lab, List<String>>();
            for (var row : rows) {
                var run = runs.get(row.runId()).orElseThrow();
                var lab = lab(run.getPerformingLabId(), run.getReferenceLabNumber());
                if (lab != null)
                    agentsByLab.computeIfAbsent(lab, key -> new ArrayList<>()).add(row.agent());
            }
            boolean oneLab = agentsByLab.size() == 1 && agentsByLab.values().iterator().next().size() == rows.size();
            var astLabs = agentsByLab.entrySet().stream().map(entry -> oneLab ? entry.getKey()
                    : new MicroPatientReportForm.Lab(entry.getKey().name(), entry.getKey().number(), entry.getValue()))
                    .toList();
            form.isolates.add(new MicroPatientReportForm.Isolate(isolate.getId(), isolate.getIsolateLabel(),
                    organisms.get(isolate.getOrganismId()).orElseThrow().getDisplayName(), rows,
                    selectedReadings.size() + choices.getUnselectedValidatedAntibioticIds(isolate.getId()).size(),
                    lab(isolate.getIdentificationLabId(), isolate.getIdentificationLabNumber()), astLabs));
        }
        form.classification = dst.evaluate(caseId, true).classification;
        form.notes.addAll(0,
                timeline.getReportNotes(caseId).stream().filter(n -> includedNoteTarget(form, n.targetType, n.targetId))
                        .map(n -> new MicroPatientReportForm.Note(n.note, n.performedByDisplay, n.occurredAt,
                                n.targetType, n.targetId, false))
                        .toList());
        return form;
    }

    private String colonyCount(MicroCaseInoculation culture) {
        if (!"GROWTH".equals(culture.getOutcome()))
            return null;
        return culture.getReadings().stream().map(MicroCultureReading::getQuantityId).filter(Objects::nonNull)
                .reduce((earlier, later) -> later).map(dictionaries::getDictionaryById)
                .map(Dictionary::getLocalizedName).orElse(null);
    }

    static boolean includedNoteTarget(MicroPatientReportForm report, String type, String id) {
        if (type == null)
            return true;
        return switch (type) {
        case "RESULT" -> java.util.stream.Stream.concat(report.initial.stream(), report.additional.stream())
                .anyMatch(test -> test.analysisId().equals(id));
        case "CULTURE" -> report.cultures.stream().anyMatch(row -> row.id().equals(id));
        case "ISOLATE" -> report.isolates.stream().anyMatch(row -> row.id().equals(id));
        case "DRUG" -> report.isolates.stream().flatMap(row -> row.susceptibilities().stream())
                .anyMatch(row -> row.readingId().equals(id));
        default -> false;
        };
    }

    /**
     * A case analysis goes on the patient report unless its test is kept in the lab
     * ("In Lab Only" in the test catalog editor), the same rule the clinical
     * patient report follows. The {@code is_reportable} copies on the analysis and
     * its results are not consulted: every test screen wrote 'N' there without
     * offering a choice, so a finalized result of a test made in the catalog editor
     * never reached the report (OGC-1749).
     */
    public static boolean onPatientReport(Analysis analysis) {
        return !analysis.getTest().isInLabOnly();
    }

    static boolean shown(org.openelisglobal.testresultcomponent.valueholder.TestResultComponent component) {
        return component == null || component.getIsPrimary() || component.getShowOnReport();
    }

    public static boolean selected(MicroCaseAnalysis link) {
        return !link.isCultureOrder() && link.getCancelledAt() == null
                && (link.getSelectedForReport() != null ? link.getSelectedForReport()
                        : !"ADDITIONAL".equals(link.getPlacement()));
    }

    @Transactional
    public void selectAnalysis(String caseId, String analysisId, boolean selected, String actor) {
        authorization.requireWrite(caseId, actor, Constants.ROLE_VALIDATION);
        var link = links.getByCaseAndAnalysis(caseId, analysisId);
        if (link == null || link.getCancelledAt() != null || link.isCultureOrder())
            throw new IllegalArgumentException("Case analysis not found");
        var analysis = links.getAnalyses(caseId).stream().filter(a -> a.getId().equals(analysisId)).findFirst()
                .orElseThrow();
        if (selected && !onPatientReport(analysis))
            throw new IllegalArgumentException("RESULT_NOT_REPORTABLE");
        boolean before = selected(link);
        link.setSelectedForReport(selected);
        links.update(link);
        var event = new MicroCaseActivity();
        event.setCaseId(caseId);
        event.setActivityType("REPORT_RESULT_SELECTED");
        event.setPerformedBy(actor);
        event.setOccurredAt(MicroCaseServiceImpl.now());
        event.setStructuredData(encode(Map.of("analysisId", analysisId, "before", before, "after", selected)));
        activities.insert(event);
    }

    public List<MicroPatientReportForm.Version> versions(String caseId) {
        return versions.getByCaseId(caseId).stream().filter(v -> v.getStructuredContent() != null)
                .map(v -> new MicroPatientReportForm.Version(v.getId(), v.getVersionNumber(), v.getReleaseType(),
                        v.getReleasedAt(), v.getReleasedBy(), decode(v.getStructuredContent())))
                .toList();
    }

    public List<org.openelisglobal.analysis.valueholder.Analysis> issuedAnalysesForSample(String sampleId) {
        return links.getIssuedAnalysesForSample(sampleId);
    }

    public boolean hasUnreleasedCase(String sampleId) {
        return cases.getByOrder(sampleId).stream().anyMatch(c -> c.getStatus() == MicroCaseStatus.ACTIVE
                && List.of("NOT_READY", "PRELIMINARY_RELEASED").contains(c.getFinalReleaseState()));
    }

    public String programNames(String sampleId) {
        String names = cases.getByOrder(sampleId).stream().filter(c -> c.getStatus() == MicroCaseStatus.ACTIVE)
                .map(MicroCase::getProgramId).filter(Objects::nonNull).map(id -> programs.get(id).getProgramName())
                .distinct().collect(java.util.stream.Collectors.joining(", "));
        return names.isEmpty() ? null : names;
    }

    public Boolean mayReportAnalysis(String analysisId, String actor) {
        var link = links.getActiveByAnalysisId(analysisId);
        if (link == null)
            return null;
        var c = cases.get(link.getCaseId()).orElseThrow();
        return c.getSiteId() == null && access.hasLabUnitRole(actor, c.getLabUnitId(), Constants.ROLE_REPORTS);
    }

    public MicroPatientReportForm issuedForAnalysis(String analysisId) {
        var link = links.getActiveByAnalysisId(analysisId);
        if (link == null)
            return null;
        var latest = versions.getLatestByCaseId(link.getCaseId());
        return latest == null || latest.getStructuredContent() == null ? null : issued(latest);
    }

    private MicroPatientReportForm issued(MicroReportVersion version) {
        var report = decode(version.getStructuredContent());
        report.caseId = version.getCaseId();
        report.releaseType = version.getReleaseType();
        report.reportVersion = version.getVersionNumber();
        report.releasedAt = version.getReleasedAt();
        return report;
    }

    public String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public MicroPatientReportForm decode(String value) {
        try {
            return json.readValue(value, MicroPatientReportForm.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("REPORT_SNAPSHOT_INVALID", e);
        }
    }

    private MicroPatientReportForm.Lab lab(String labId, String number) {
        if (labId == null)
            return null;
        var organization = organizations.getOrganizationById(labId);
        return new MicroPatientReportForm.Lab(organization == null ? labId : organization.getOrganizationName(), number,
                null);
    }
}
