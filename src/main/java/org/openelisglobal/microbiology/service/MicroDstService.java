package org.openelisglobal.microbiology.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.form.MicroDstForm;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroDstService {
    private final MicroIsolateDAO isolates;
    private final MicroOrganismDAO organisms;
    private final MicroAntibioticDAO antibiotics;
    private final MicroAstReportChoiceService choices;
    private final MicroCaseAnalysisDAO links;
    private final MicroMolecularDstBindingDAO bindings;
    private final MicroDstResolutionDAO resolutions;
    private final ResultService results;
    private final IStatusService statuses;
    private final MicroCaseAuthorizationService authorization;
    private final TestResultComponentService components;

    public MicroDstService(MicroIsolateDAO isolates, MicroOrganismDAO organisms, MicroAntibioticDAO antibiotics,
            MicroAstReportChoiceService choices, MicroCaseAnalysisDAO links, MicroMolecularDstBindingDAO bindings,
            MicroDstResolutionDAO resolutions, ResultService results, IStatusService statuses,
            MicroCaseAuthorizationService authorization, TestResultComponentService components) {
        this.isolates = isolates;
        this.organisms = organisms;
        this.antibiotics = antibiotics;
        this.choices = choices;
        this.links = links;
        this.bindings = bindings;
        this.resolutions = resolutions;
        this.results = results;
        this.statuses = statuses;
        this.authorization = authorization;
        this.components = components;
    }

    public MicroDstForm evaluate(String caseId) {
        return evaluate(caseId, false);
    }

    /**
     * With {@code printed}, each drug is called from the results the patient report
     * prints, while a discordance the validator resolved keeps its resolution.
     */
    public MicroDstForm evaluate(String caseId, boolean printed) {
        var form = new MicroDstForm();
        var identified = isolates.getByCaseId(caseId).stream().filter(i -> i.getCancelledAt() == null
                && "CONFIRMED".equals(i.getIdentificationStatus()) && i.getOrganismId() != null).toList();
        var tb = identified.stream()
                .filter(i -> "TB".equals(organisms.get(i.getOrganismId()).orElseThrow().getSusceptibilityProtocol()))
                .toList();
        if (tb.isEmpty() && identified.stream().anyMatch(
                i -> "NTM".equals(organisms.get(i.getOrganismId()).orElseThrow().getSusceptibilityProtocol()))) {
            form.classification = "NTM";
            return form;
        }
        Map<String, List<MicroDstForm.Evidence>> evidence = new TreeMap<>();
        Map<String, MicroAstRunAntibiotic> notTested = new HashMap<>();
        for (var i : tb)
            notTested.putAll(choices.getNotTested(i.getId()));
        Set<MicroDstForm.Evidence> hidden = new HashSet<>();
        for (var i : tb)
            for (var r : choices.getSelectedReadings(i.getId())) {
                var phenotypic = new MicroDstForm.Evidence("PHENOTYPIC", r.getId(),
                        MicroAstReportChoiceService.interpretation(r));
                evidence.computeIfAbsent(r.getAntibioticId(), x -> new ArrayList<>()).add(phenotypic);
                if (printed && !choices.printed(r))
                    hidden.add(phenotypic);
            }
        var configured = bindings.getBindings();
        for (var a : links.getAnalyses(caseId)) {
            var link = links.getByCaseAndAnalysis(caseId, a.getId());
            if (link.getPlacement() == null || !MicroCaseAnalysis.SPECIMEN_TEST_PLACEMENTS.contains(link.getPlacement())
                    || statuses.getAnalysisStatusForID(a.getStatusId()) != AnalysisStatus.Finalized)
                continue;
            boolean hide = printed
                    && !(MicroPatientReportService.selected(link) && MicroPatientReportService.onPatientReport(a));
            var definitions = components.getComponentsByTestId(a.getTest().getId());
            for (var result : results.getResultsByAnalysis(a)) {
                if (result.getTestResult() == null || result.getTestResult().getComponentId() == null)
                    continue;
                for (var b : configured)
                    if (b.getTestId().equals(a.getTest().getId())
                            && b.getComponentId().equals(result.getTestResult().getComponentId())) {
                        String interpretation = Objects.equals(b.getResistantValue(), result.getValue()) ? "RESISTANT"
                                : Objects.equals(b.getSusceptibleValue(), result.getValue()) ? "SUSCEPTIBLE"
                                        : "INDETERMINATE";
                        var molecular = new MicroDstForm.Evidence("MOLECULAR", result.getId(), interpretation);
                        evidence.computeIfAbsent(b.getAntibioticId(), x -> new ArrayList<>()).add(molecular);
                        if (hide || printed && !MicroPatientReportService.shown(definitions.stream()
                                .filter(d -> d.getId().equals(b.getComponentId())).findFirst().orElse(null)))
                            hidden.add(molecular);
                    }
            }
        }
        if (tb.isEmpty() && evidence.values().stream().flatMap(List::stream).allMatch(hidden::contains)) {
            form.classification = "NOT_APPLICABLE";
            return form;
        }
        var prior = resolutions.getByCaseId(caseId);
        var drugs = new ArrayList<MicroDstForm.Drug>();
        var classification = new ArrayList<MicroTbResistanceClassifier.Drug>();
        var relevantDrugs = new LinkedHashMap<String, MicroAntibiotic>();
        antibiotics.getActiveAntibiotics().stream().filter(a -> !"NONE".equals(a.getResistanceRole()))
                .forEach(a -> relevantDrugs.put(a.getId(), a));
        for (String drugId : evidence.keySet())
            relevantDrugs.computeIfAbsent(drugId, id -> antibiotics.get(id).orElseThrow());
        for (var antibiotic : relevantDrugs.values()) {
            var role = MicroTbResistanceClassifier.Role.valueOf(antibiotic.getResistanceRole());
            var entries = evidence
                    .getOrDefault(antibiotic.getId(), List.of()).stream().sorted(Comparator
                            .comparing(MicroDstForm.Evidence::source).thenComparing(MicroDstForm.Evidence::sourceId))
                    .toList();
            var shown = entries.stream().filter(e -> !hidden.contains(e)).toList();
            var observed = shown.stream().map(MicroDstForm.Evidence::interpretation)
                    .filter(v -> Set.of("SUSCEPTIBLE", "RESISTANT").contains(v))
                    .collect(java.util.stream.Collectors.toSet());
            var phenotypic = calls(entries, "PHENOTYPIC");
            boolean discordant = calls(entries, "MOLECULAR").stream()
                    .anyMatch(m -> phenotypic.stream().anyMatch(p -> !m.equals(p)));
            String fingerprint = fingerprint(entries);
            var resolution = prior.stream()
                    .filter(r -> r.getAntibioticId().equals(antibiotic.getId())
                            && r.getEvidenceFingerprint().equals(fingerprint))
                    .max(Comparator.comparing(MicroDstResolution::getResolvedAt)).orElse(null);
            String interpretation = discordant ? resolution == null ? "DISCORDANT" : resolution.getInterpretation()
                    : observed.size() == 1 && shown.stream()
                            .allMatch(e -> Set.of("SUSCEPTIBLE", "RESISTANT").contains(e.interpretation()))
                                    ? observed.iterator().next()
                                    : "INDETERMINATE";
            var untested = entries.isEmpty() ? notTested.get(antibiotic.getId()) : null;
            form.unresolvedDiscordance |= discordant && resolution == null;
            drugs.add(new MicroDstForm.Drug(antibiotic.getId(), antibiotic.getDisplayName(), role.name(),
                    interpretation, discordant, fingerprint, resolution == null ? null : resolution.getReason(),
                    resolution == null ? null : resolution.getResolvedBy(),
                    resolution == null ? null : resolution.getResolvedAt(), entries,
                    untested == null ? null : untested.getNotTestedReason(),
                    untested == null ? null : untested.getNotTestedNote()));
            classification.add(
                    new MicroTbResistanceClassifier.Drug(antibiotic.getId(), role, interpretation, !shown.isEmpty()));
        }
        form.drugs = drugs;
        form.classification = MicroTbResistanceClassifier.classify(classification).name();
        return form;
    }

    @Transactional
    public MicroDstForm resolve(String caseId, MicroDstForm.ResolutionRequest request, String actor) {
        authorization.requireWrite(caseId, actor, Constants.ROLE_VALIDATION);
        if (request == null || request.interpretation == null)
            throw new IllegalArgumentException("DST_RESOLUTION_INVALID");
        MicroCaseServiceImpl.requireText(request.reason, "reason");
        if (request.reason.length() > 4000 || !Set.of("SUSCEPTIBLE", "RESISTANT").contains(request.interpretation))
            throw new IllegalArgumentException("DST_RESOLUTION_INVALID");
        var drug = evaluate(caseId).drugs.stream().filter(d -> d.antibioticId().equals(request.antibioticId))
                .findFirst().orElseThrow(() -> new MicroAstConflictException("DST_EVIDENCE_CHANGED"));
        if (!drug.discordant() || !drug.evidenceFingerprint().equals(request.evidenceFingerprint))
            throw new MicroAstConflictException("DST_EVIDENCE_CHANGED");
        var resolution = new MicroDstResolution();
        resolution.setCaseId(caseId);
        resolution.setAntibioticId(request.antibioticId);
        resolution.setEvidenceFingerprint(drug.evidenceFingerprint());
        resolution.setInterpretation(request.interpretation);
        resolution.setReason(request.reason.trim());
        resolution.setResolvedBy(actor);
        resolution.setResolvedAt(MicroCaseServiceImpl.now());
        resolutions.insert(resolution);
        return evaluate(caseId);
    }

    // Stored resolutions match on this hash; changing its text reopens every
    // resolved discordance.
    static String fingerprint(List<MicroDstForm.Evidence> evidence) {
        String text = evidence.stream().map(e -> e.source() + "|" + e.sourceId() + "|" + e.interpretation())
                .collect(java.util.stream.Collectors.joining("\n"));
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> calls(List<MicroDstForm.Evidence> entries, String source) {
        return entries.stream().filter(e -> source.equals(e.source())).map(MicroDstForm.Evidence::interpretation)
                .filter(v -> Set.of("SUSCEPTIBLE", "RESISTANT").contains(v))
                .collect(java.util.stream.Collectors.toSet());
    }
}
