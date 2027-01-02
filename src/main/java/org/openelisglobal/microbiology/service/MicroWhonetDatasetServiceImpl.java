package org.openelisglobal.microbiology.service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstReadingDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroCaseOrderDetailDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.dao.MicroPatientOriginDAO;
import org.openelisglobal.microbiology.dao.MicroWorklistContextDAO;
import org.openelisglobal.microbiology.form.MicroWhonetExportQueryForm;
import org.openelisglobal.microbiology.form.MicroWhonetFilterOptionForm;
import org.openelisglobal.microbiology.form.MicroWhonetFilterOptionsForm;
import org.openelisglobal.microbiology.form.MicroWhonetPatientContext;
import org.openelisglobal.microbiology.form.MicroWhonetPreviewForm;
import org.openelisglobal.microbiology.form.MicroWhonetPreviewRowForm;
import org.openelisglobal.microbiology.form.MicroWhonetWarningForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseOrderDetail;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurpose;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.microbiology.valueholder.MicroPatientOrigin;
import org.openelisglobal.microbiology.valueholder.MicroWhonetExportSelection;
import org.openelisglobal.reports.action.implementation.reportBeans.WHONETCSVRoutineColumnBuilder.WHONetRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroWhonetDatasetServiceImpl implements MicroWhonetDatasetService {
    private static final Comparator<String> LENGTH_THEN_TEXT = Comparator.comparingInt(String::length)
            .thenComparing(Comparator.naturalOrder());

    private static final String ALL = "ALL";
    private static final String NONE = "NONE";
    private static final String FIRST_ISOLATE_7_DAY = "FIRST_ISOLATE_7_DAY";
    private static final String FIRST_ISOLATE_14_DAY = "FIRST_ISOLATE_14_DAY";
    private static final String FIRST_ISOLATE_30_DAY = "FIRST_ISOLATE_30_DAY";
    private static final String COLLECTION_DATE = "COLLECTION_DATE";
    private static final String RELEASE_DATE = "RELEASE_DATE";
    private static final String ANY_SOURCE = "ANY_SOURCE";
    private static final String SAME_SOURCE = "SAME_SOURCE";
    private static final String INSENSITIVE = "INSENSITIVE";
    private static final String SENSITIVE = "SENSITIVE";
    private static final Map<String, Integer> FIRST_ISOLATE_WINDOWS = Map.of(FIRST_ISOLATE_7_DAY, 7,
            FIRST_ISOLATE_14_DAY, 14, FIRST_ISOLATE_30_DAY, 30);
    private static final Set<String> WHONET_INTERPRETATIONS = Set.of("S", "SDD", "I", "R");

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.dao.MicroSurveillanceDAO surveillance;
    @org.springframework.beans.factory.annotation.Value("${org.openelisglobal.microbiology.whonet.reportingTracks:Bacterial}")
    private String reportingTracks = "Bacterial";
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.program.service.ProgramService programs;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCulturePurposeService purposes;
    private final MicroCaseDAO caseDAO;
    private final MicroCaseOrderDetailDAO caseOrderDetailDAO;
    private final MicroIsolateDAO isolateDAO;
    private final MicroAstRunDAO astRunDAO;
    private final MicroAstReadingDAO astReadingDAO;
    private final MicroOrganismDAO organismDAO;
    private final MicroPatientOriginDAO patientOriginDAO;
    private final MicroAntibioticDAO antibioticDAO;
    private final MicroWorklistContextDAO worklistContextDAO;
    private final MicroAstRunAntibioticDAO orderedAgentDAO;

    public MicroWhonetDatasetServiceImpl(MicroCaseDAO caseDAO, MicroCaseOrderDetailDAO caseOrderDetailDAO,
            MicroIsolateDAO isolateDAO, MicroAstRunDAO astRunDAO, MicroAstReadingDAO astReadingDAO,
            MicroOrganismDAO organismDAO, MicroPatientOriginDAO patientOriginDAO, MicroAntibioticDAO antibioticDAO,
            MicroWorklistContextDAO worklistContextDAO, MicroAstRunAntibioticDAO orderedAgentDAO) {
        this.orderedAgentDAO = orderedAgentDAO;
        this.caseDAO = caseDAO;
        this.caseOrderDetailDAO = caseOrderDetailDAO;
        this.isolateDAO = isolateDAO;
        this.astRunDAO = astRunDAO;
        this.astReadingDAO = astReadingDAO;
        this.organismDAO = organismDAO;
        this.patientOriginDAO = patientOriginDAO;
        this.antibioticDAO = antibioticDAO;
        this.worklistContextDAO = worklistContextDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public MicroWhonetDataset compile(MicroWhonetExportQueryForm requestedQuery) {
        NormalizedQuery query = normalize(requestedQuery);
        Map<String, String> uses = purposes.surveillanceUses();
        Selection selection = select(query, windowDays(query));
        Population population = selection.population();
        List<Candidate> candidates = selection.candidates();
        AstData astData = selection.astData();
        Map<String, MicroWhonetWarningForm> warnings = selection.warnings();
        List<Candidate> candidatesWithoutDedupDate = selection.candidatesWithoutDedupDate();
        int afterSpecimen = selection.afterSpecimen();
        int afterOrganism = selection.afterOrganism();
        int afterPatientOrigin = selection.afterPatientOrigin();
        int clinicalPurposeCases = selection.clinicalPurposeCases();
        int screeningPurposeCases = selection.screeningPurposeCases();
        int afterCulturePurpose = selection.afterCulturePurpose();
        int afterSignificance = selection.afterSignificance();

        List<WHONetRow> exportRows = new ArrayList<>();
        List<MicroWhonetPreviewRowForm> previewRows = new ArrayList<>();
        var originMappings = indexBy(patientOriginDAO.getByCodes(population.contextsByCase.values().stream()
                .map(c -> c.patientOrigin).filter(this::hasText).distinct().toList()), MicroPatientOrigin::getCode);
        for (var context : population.contextsByCase.values()) {
            var origin = originMappings.get(context.patientOrigin);
            context.originCode = origin == null ? "" : safe(origin.getWhonetCode());
        }
        for (var c : population.cases) {
            var context = population.contextsByCase.get(c.getId());
            if (!context.negative || !query.organism.isEmpty()
                    || !query.specimen.isEmpty() && !query.specimen.contains(context.specimenTypeId)
                    || !query.origin.isEmpty() && !query.origin.contains(context.patientOrigin)
                    || !inWhonet(query, uses, c.getCulturePurpose(), context.environmental, c.getProgramId()))
                continue;
            if (context.environmental && !hasText(context.originCode)) {
                addWarning(warnings, "ORIGIN_MAPPING_REQUIRED", "patient-origins", "ENVIRONMENTAL", context.siteName,
                        1);
                continue;
            }
            if (!hasText(context.specimenType)) {
                addWarning(warnings, "SPECIMEN_MAPPING_REQUIRED", "specimen-types", context.specimenTypeId,
                        context.specimenTypeLabel, 1);
                continue;
            }
            exportRows.add(new WHONetRow(context.nationalId, context.firstName, context.lastName, context.gender,
                    context.birthDate, context.enteredDate, context.accessionNumber, context.collectionDate,
                    context.specimenType, "", "", "NEGATIVE", "", context.latitude, context.longitude)
                    .microbiologyContext(context.originCode, context.culturePurpose, "LOCAL", context.siteCode,
                            context.siteName, context.institution, context.ward));
            var previewRow = new MicroWhonetPreviewRowForm();
            previewRow.caseId = c.getId();
            previewRow.accessionNumber = context.accessionNumber;
            previewRow.specimenType = context.specimenType;
            previewRow.interpretation = "NEGATIVE";
            previewRows.add(previewRow);
        }
        int exportableIsolates = 0;
        int excludedRows = candidatesWithoutDedupDate.size();
        for (Candidate candidate : candidates) {
            List<MicroAstReading> readings = readingsFor(candidate, astData);
            if (candidate.context.environmental && !hasText(candidate.context.originCode)) {
                excludedRows += Math.max(1, readings.size());
                addWarning(warnings, "ORIGIN_MAPPING_REQUIRED", "patient-origins", "ENVIRONMENTAL",
                        candidate.context.siteName, Math.max(1, readings.size()));
                continue;
            }
            if (!hasText(candidate.specimenType())) {
                int excluded = Math.max(1, readings.size());
                excludedRows += excluded;
                addWarning(warnings, "SPECIMEN_MAPPING_REQUIRED", "specimen-types", candidate.specimenTypeId(),
                        candidate.specimenTypeLabel(), excluded);
                continue;
            }
            Optional<MicroOrganism> organism = Optional
                    .ofNullable(mappedReference(population.organismsById, candidate.isolate.getOrganismId()));
            if (organism.isEmpty()) {
                organism = optionalReference(candidate.isolate.getOrganismId(), organismDAO::get);
            }
            if (organism.isEmpty() || !hasText(organism.get().getWhonetCode())) {
                int excluded = Math.max(1, readings.size());
                excludedRows += excluded;
                addWarning(warnings, "ORGANISM_MAPPING_REQUIRED", "organisms", candidate.isolate.getOrganismId(),
                        organism.map(MicroOrganism::getDisplayName).orElse(candidate.isolate.getIsolateLabel()),
                        excluded);
                continue;
            }
            if (readings.isEmpty() && "NTM".equals(organism.get().getSusceptibilityProtocol())) {
                var context = candidate.context;
                exportRows.add(new WHONetRow(context.nationalId, context.firstName, context.lastName, context.gender,
                        context.birthDate, context.enteredDate, context.accessionNumber, context.collectionDate,
                        candidate.specimenType(), "", organism.get().getWhonetCode(), "NTM", "", context.latitude,
                        context.longitude)
                        .microbiologyContext(context.originCode, context.culturePurpose,
                                candidate.external ? "EXTERNAL"
                                        : candidate.isolate.getReceivedFromOrganizationId() == null ? "LOCAL"
                                                : "REFERRED_IN",
                                context.siteCode, context.siteName, context.institution, context.ward));
                var row = new MicroWhonetPreviewRowForm();
                row.caseId = candidate.microCase.getId();
                row.isolateId = candidate.isolate.getId();
                row.accessionNumber = context.accessionNumber;
                row.organismCode = organism.get().getWhonetCode();
                row.interpretation = "NTM";
                previewRows.add(row);
                exportableIsolates++;
                continue;
            }
            if (readings.isEmpty()) {
                excludedRows++;
                addWarning(warnings, "AST_RESULT_REQUIRED", null, null, candidate.isolate.getIsolateLabel(), 1);
                continue;
            }
            int rowsBefore = exportRows.size();
            for (MicroAstReading reading : readings) {
                Optional<MicroAntibiotic> antibiotic = optionalReference(reading.getAntibioticId(), antibioticDAO::get);
                if (antibiotic.isEmpty() || !hasText(antibiotic.get().getWhonetCode())) {
                    excludedRows++;
                    addWarning(warnings, "ANTIBIOTIC_MAPPING_REQUIRED", "antibiotics", reading.getAntibioticId(),
                            antibiotic.map(MicroAntibiotic::getDisplayName).orElse(reading.getAntibioticId()), 1);
                    continue;
                }
                String interpretation = interpretationOf(reading);
                if (!WHONET_INTERPRETATIONS.contains(interpretation)) {
                    excludedRows++;
                    addWarning(warnings, "AST_INTERPRETATION_REQUIRED", null, reading.getId(),
                            antibiotic.get().getDisplayName(), 1);
                    continue;
                }
                exportRows.add(
                        toWhonetRow(candidate, organism.get(), antibiotic.get(), reading.getMethod(), interpretation));
                previewRows.add(
                        toPreviewRow(candidate, organism.get(), antibiotic.get(), reading.getMethod(), interpretation));
            }
            var listed = readings.stream().map(MicroAstReading::getAntibioticId).collect(Collectors.toSet());
            for (var agent : notTestedFor(candidate, astData)) {
                if (!listed.add(agent.getAntibioticId()))
                    continue;
                Optional<MicroAntibiotic> antibiotic = optionalReference(agent.getAntibioticId(), antibioticDAO::get);
                if (antibiotic.isEmpty() || !hasText(antibiotic.get().getWhonetCode())) {
                    excludedRows++;
                    addWarning(warnings, "ANTIBIOTIC_MAPPING_REQUIRED", "antibiotics", agent.getAntibioticId(),
                            antibiotic.map(MicroAntibiotic::getDisplayName).orElse(agent.getAntibioticId()), 1);
                    continue;
                }
                exportRows.add(toWhonetRow(candidate, organism.get(), antibiotic.get(), "", ""));
                previewRows.add(toPreviewRow(candidate, organism.get(), antibiotic.get(), "", ""));
            }
            if (exportRows.size() > rowsBefore) {
                exportableIsolates++;
            }
        }

        MicroWhonetPreviewForm preview = new MicroWhonetPreviewForm();
        preview.from = query.from.toString();
        preview.to = query.to.toString();
        preview.significance = significancePolicy(query.significance);
        preview.dedup = query.dedup;
        preview.dedupBasis = query.dedupBasis;
        preview.dedupScope = query.dedupScope;
        preview.excludeContaminants = query.excludeContaminants;
        preview.profileSensitivity = query.profileSensitivity;
        preview.totalCases = population.cases.size();
        preview.totalIsolates = population.allIsolates.size();
        preview.afterSpecimen = afterSpecimen;
        preview.afterOrganism = afterOrganism;
        preview.afterPatientOrigin = afterPatientOrigin;
        preview.clinicalPurposeCases = clinicalPurposeCases;
        preview.screeningPurposeCases = screeningPurposeCases;
        preview.afterCulturePurpose = afterCulturePurpose;
        preview.afterSignificance = afterSignificance;
        preview.afterDeduplication = candidates.size();
        preview.exportableIsolates = exportableIsolates;
        preview.exportedRows = exportRows.size();
        preview.excludedRows = excludedRows;
        preview.canGenerate = !exportRows.isEmpty();
        preview.warnings.addAll(warnings.values());
        int first = Math.min((query.page - 1) * query.pageSize, previewRows.size());
        int last = Math.min(first + query.pageSize, previewRows.size());
        preview.rows.addAll(previewRows.subList(first, last));
        var exportSelection = new MicroWhonetExportSelection(query.specimen, query.organism, query.origin,
                query.significance, query.includeScreening, query.includeUnspecified, query.dedupBasis,
                query.dedupScope, query.excludeContaminants, query.profileSensitivity);
        exportSelection.setIncludeEnvironmentalIsolates(query.includeEnvironmentalIsolates);
        exportSelection.setExcludeTaggedPurposes(query.excludeTaggedPurposes);
        exportSelection.setSurveyProgramIds(query.surveyProgramIds);
        return new MicroWhonetDataset(preview, exportRows, exportSelection);
    }

    @Override
    @Transactional(readOnly = true)
    public List<FirstIsolate> selectFirstIsolates(LocalDate from, LocalDate to) {
        MicroWhonetExportQueryForm defaults = new MicroWhonetExportQueryForm();
        defaults.from = from.toString();
        defaults.to = to.toString();
        Selection selection = select(normalize(defaults), (int) ChronoUnit.DAYS.between(from, to) + 1);
        return selection.candidates().stream()
                .map(candidate -> new FirstIsolate(candidate.isolate.getId(), candidate.isolate.getOrganismId(),
                        readingsFor(candidate, selection.astData()).stream()
                                .filter(reading -> hasText(reading.getAntibioticId()))
                                .map(reading -> new AstResult(reading.getAntibioticId(), interpretationOf(reading)))
                                .filter(result -> WHONET_INTERPRETATIONS.contains(result.interpretation())).toList()))
                .toList();
    }

    private Selection select(NormalizedQuery query, int windowDays) {
        Population population = loadPopulation(query);
        Map<String, String> uses = purposes.surveillanceUses();

        var originalSpecimens = surveillance.originalSpecimens(population.cases.stream().map(MicroCase::getId).toList())
                .stream().collect(Collectors.toMap(v -> (String) v[0], Function.identity()));
        var externalSamples = Set
                .copyOf(surveillance.externalSampleIds(population.cases.stream().map(MicroCase::getId).toList()));
        List<Candidate> candidates = new ArrayList<>();
        for (MicroCase microCase : population.cases) {
            PatientContext context = population.contextsByCase.getOrDefault(microCase.getId(), new PatientContext());
            if (context.negative)
                continue;
            for (MicroIsolate isolate : valuesFor(population.isolatesByCase, microCase.getId())) {
                var original = originalSpecimens.get(isolate.getId());
                boolean received = isolate.getReceivedFromOrganizationId() != null;
                candidates.add(new Candidate(microCase, isolate, context,
                        received ? original == null ? "" : safe((String) original[1]) : context.specimenTypeId,
                        received ? original == null ? "" : safe((String) original[2]) : context.specimenType,
                        received ? original == null ? "" : safe((String) original[3]) : context.specimenTypeLabel,
                        externalSamples.contains(safe(isolate.getSampleItemId()))
                                || externalSamples.contains(safe(isolate.getSourceSampleItemId()))));
            }
        }
        candidates = candidates.stream()
                .filter(candidate -> query.specimen.isEmpty() || query.specimen.contains(candidate.specimenTypeId()))
                .toList();
        int afterSpecimen = candidates.size();
        candidates = candidates.stream().filter(
                candidate -> query.organism.isEmpty() || query.organism.contains(candidate.isolate.getOrganismId()))
                .toList();
        int afterOrganism = candidates.size();
        candidates = candidates.stream()
                .filter(candidate -> query.origin.isEmpty() || query.origin.contains(candidate.context.patientOrigin))
                .toList();
        int afterPatientOrigin = candidates.size();
        int clinicalPurposeCases = countCasesWithPurpose(population.cases, population.contextsByCase,
                MicroCulturePurpose.DIAGNOSTIC.name());
        int screeningPurposeCases = countCasesWithPurpose(population.cases, population.contextsByCase,
                MicroCulturePurpose.SCREENING.name());
        candidates = candidates.stream().filter(candidate -> inWhonet(query, uses, candidate.context.culturePurpose,
                candidate.context.environmental, candidate.microCase.getProgramId())).toList();
        int afterCulturePurpose = candidates.size();
        candidates = candidates.stream()
                .filter(candidate -> query.significance.contains(candidate.isolate.getSignificance())).toList();
        int afterSignificance = candidates.size();
        Map<String, MicroWhonetWarningForm> warnings = new LinkedHashMap<>();
        String dedupBasis = NONE.equals(query.dedup) ? COLLECTION_DATE : query.dedupBasis;
        List<Candidate> candidatesWithoutDedupDate = candidates.stream()
                .filter(candidate -> dedupTimestamp(candidate, dedupBasis) == null).toList();
        for (Candidate candidate : candidatesWithoutDedupDate) {
            String label = hasText(candidate.context.accessionNumber) ? candidate.context.accessionNumber
                    : candidate.isolate.getIsolateLabel();
            addWarning(warnings, "DEDUPLICATION_DATE_REQUIRED", null, candidate.microCase.getId(), label, 1);
        }
        candidates = candidates.stream().filter(candidate -> dedupTimestamp(candidate, dedupBasis) != null).toList();
        if (!NONE.equals(query.dedup) && query.excludeContaminants) {
            candidates = candidates.stream().filter(candidate -> !MicroIsolateSignificance.CONTAMINANT.name()
                    .equals(candidate.isolate.getSignificance())).toList();
        }
        AstData astData = !NONE.equals(query.dedup) && SENSITIVE.equals(query.profileSensitivity)
                ? loadReportableAstData(candidates)
                : null;
        candidates = deduplicate(candidates, query, astData, windowDays);
        if (astData == null) {
            astData = loadReportableAstData(candidates);
        }
        return new Selection(population, candidates, astData, warnings, candidatesWithoutDedupDate, afterSpecimen,
                afterOrganism, afterPatientOrigin, clinicalPurposeCases, screeningPurposeCases, afterCulturePurpose,
                afterSignificance);
    }

    @Override
    @Transactional(readOnly = true)
    public MicroWhonetFilterOptionsForm getFilterOptions(MicroWhonetExportQueryForm requestedQuery) {
        Population population = loadPopulation(normalize(requestedQuery));
        MicroWhonetFilterOptionsForm options = new MicroWhonetFilterOptionsForm();
        options.surveyPrograms = programs.getAll().stream()
                .filter(p -> p.isShowOnMicroCase() && "Y".equals(p.getIsActive()))
                .map(p -> new MicroWhonetFilterOptionForm(p.getId(), p.getProgramName())).toList();

        Map<String, String> specimenLabels = new HashMap<>();
        for (PatientContext context : population.contextsByCase.values()) {
            if (hasText(context.specimenTypeId)) {
                specimenLabels.putIfAbsent(context.specimenTypeId,
                        hasText(context.specimenTypeLabel) ? context.specimenTypeLabel : context.specimenTypeId);
            }
        }
        options.specimenTypes.addAll(toOptions(specimenLabels));

        Map<String, String> organismLabels = new HashMap<>();
        for (MicroIsolate isolate : population.allIsolates) {
            MicroOrganism organism = mappedReference(population.organismsById, isolate.getOrganismId());
            if (organism != null) {
                organismLabels.putIfAbsent(organism.getId(), organism.getDisplayName());
            }
        }
        options.organisms.addAll(toOptions(organismLabels));

        List<String> originCodes = population.contextsByCase.values().stream().map(context -> context.patientOrigin)
                .filter(this::hasText).distinct().sorted().toList();
        Map<String, String> originLabels = indexBy(patientOriginDAO.getByCodes(originCodes),
                MicroPatientOrigin::getCode).values().stream()
                .collect(Collectors.toMap(MicroPatientOrigin::getCode,
                        origin -> hasText(origin.getDisplayName()) ? origin.getDisplayName() : origin.getCode()));
        for (String code : originCodes) {
            originLabels.putIfAbsent(code, code);
        }
        options.patientOrigins.addAll(toOptions(originLabels));

        Map<String, String> significanceLabels = population.allIsolates.stream().map(MicroIsolate::getSignificance)
                .filter(this::hasText).distinct().collect(Collectors.toMap(Function.identity(), Function.identity()));
        options.significance.addAll(toOptions(significanceLabels));
        return options;
    }

    private Population loadPopulation(NormalizedQuery query) {
        List<MicroCase> cases = caseDAO.getFinalizedByCollectionDateRange(query.fromInclusive, query.toExclusive);
        if (cases.isEmpty()) {
            return new Population(List.of(), Map.of(), List.of(), Map.of(), Map.of());
        }
        Set<String> eqa = Set.copyOf(surveillance.eqaCaseIds(cases.stream().map(MicroCase::getId).toList()));
        cases = cases.stream().filter(c -> !eqa.contains(c.getId())).toList();
        var metadata = surveillance.contexts(cases.stream().map(MicroCase::getId).toList()).stream()
                .collect(Collectors.toMap(v -> (String) v[0], Function.identity()));
        Set<String> tracks = java.util.Arrays.stream(reportingTracks.split(",")).map(String::trim)
                .collect(Collectors.toSet());
        cases = cases.stream()
                .filter(c -> metadata.containsKey(c.getId()) && tracks.contains(metadata.get(c.getId())[2]))
                .filter(c -> query.includeEnvironmentalIsolates || org.openelisglobal.common.domain.Domain.fromRaw(
                        (String) metadata.get(c.getId())[1]) != org.openelisglobal.common.domain.Domain.ENVIRONMENTAL)
                .toList();
        List<String> caseIds = cases.stream().map(MicroCase::getId).toList();
        List<String> sampleItemIds = cases.stream().map(MicroCase::getSampleItemId).filter(this::hasText).distinct()
                .toList();
        Map<String, MicroWhonetPatientContext> patientContextsBySampleItem = indexBy(
                worklistContextDAO.getWhonetPatientContexts(sampleItemIds), MicroWhonetPatientContext::sampleItemId);
        Map<String, MicroCaseOrderDetail> detailsByCase = indexBy(caseOrderDetailDAO.getByCaseIds(caseIds),
                MicroCaseOrderDetail::getCaseId);
        Map<String, MicroWorklistContextDAO.OrderLocation> locationsBySample = indexBy(
                worklistContextDAO.getWhonetOrderLocations(
                        cases.stream().map(MicroCase::getSampleId).filter(this::hasText).distinct().toList()),
                MicroWorklistContextDAO.OrderLocation::sampleId);
        Map<String, PatientContext> contextsByCase = new LinkedHashMap<>();
        for (MicroCase microCase : cases) {
            var context = patientContext(patientContextsBySampleItem.get(microCase.getSampleItemId()),
                    detailsByCase.get(microCase.getId()));
            var location = hasText(microCase.getSampleId()) ? locationsBySample.get(microCase.getSampleId()) : null;
            if (location != null) {
                context.institution = location.institution();
                context.ward = location.ward();
            }
            context.culturePurpose = microCase.getCulturePurpose();
            var meta = metadata.get(microCase.getId());
            context.track = (String) meta[2];
            context.environmental = org.openelisglobal.common.domain.Domain
                    .fromRaw((String) meta[1]) == org.openelisglobal.common.domain.Domain.ENVIRONMENTAL;
            if (context.environmental) {
                context.patientId = "";
                context.nationalId = "";
                context.firstName = "";
                context.lastName = "";
                context.gender = "";
                context.birthDate = "";
                context.siteCode = safe((String) meta[3]);
                context.siteName = safe((String) meta[4]);
                context.latitude = safe((String) meta[5]);
                context.longitude = safe((String) meta[6]);
                context.patientOrigin = "ENVIRONMENTAL";
            }
            contextsByCase.put(microCase.getId(), context);
        }
        Map<String, List<MicroIsolate>> isolatesByCase = groupBy(isolateDAO.getByCaseIds(caseIds),
                MicroIsolate::getCaseId);
        var outcomes = surveillance.outcomes(caseIds).stream().collect(
                Collectors.groupingBy(v -> (String) v[0], Collectors.mapping(v -> (String) v[1], Collectors.toList())));
        for (var c : cases) {
            var cultureOutcomes = outcomes.getOrDefault(c.getId(), List.of());
            var caseIsolates = valuesFor(isolatesByCase, c.getId());
            contextsByCase.get(c.getId()).negative = !cultureOutcomes.isEmpty() && ((caseIsolates.isEmpty()
                    && cultureOutcomes.stream().allMatch(o -> "NO_GROWTH".equals(o) || "CONTAMINATED".equals(o)))
                    || (!caseIsolates.isEmpty()
                            && caseIsolates.stream().allMatch(i -> "CONTAMINANT".equals(i.getSignificance()))));
        }
        cases = cases.stream().filter(c -> !MicroSurveillancePopulation.excludedCulture(
                contextsByCase.get(c.getId()).track, outcomes.getOrDefault(c.getId(), List.of()),
                valuesFor(isolatesByCase, c.getId()).stream().anyMatch(i -> i.getReceivedFromOrganizationId() != null)))
                .toList();
        List<MicroIsolate> allIsolates = cases.stream()
                .flatMap(value -> valuesFor(isolatesByCase, value.getId()).stream()).toList();
        List<String> organismIds = allIsolates.stream().map(MicroIsolate::getOrganismId).filter(this::hasText)
                .distinct().sorted().toList();
        List<MicroOrganism> organisms = organismIds.isEmpty() ? List.of() : organismDAO.getByIds(organismIds);
        Map<String, MicroOrganism> organismsById = indexBy(organisms, MicroOrganism::getId);
        return new Population(cases, isolatesByCase, allIsolates, contextsByCase, organismsById);
    }

    private NormalizedQuery normalize(MicroWhonetExportQueryForm query) {
        if (query == null) {
            throw new IllegalArgumentException("Export query is required");
        }
        LocalDate from = parseDate(query.from, "from");
        LocalDate to = parseDate(query.to, "to");
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to must be on or after from");
        }
        List<String> specimen = normalizeValues(query.specimen);
        List<String> organism = normalizeValues(query.organism);
        List<String> origin = normalizeValues(query.origin);
        List<String> significance = normalizeSignificance(query.significance);
        String dedup = hasText(query.dedup) ? query.dedup.trim() : FIRST_ISOLATE_7_DAY;
        if (!FIRST_ISOLATE_WINDOWS.containsKey(dedup) && !NONE.equals(dedup)) {
            throw new IllegalArgumentException("Unsupported de-duplication policy");
        }
        String dedupBasis = hasText(query.dedupBasis) ? query.dedupBasis.trim() : COLLECTION_DATE;
        if (!List.of(COLLECTION_DATE, RELEASE_DATE).contains(dedupBasis)) {
            throw new IllegalArgumentException("Unsupported de-duplication date basis");
        }
        String dedupScope = hasText(query.dedupScope) ? query.dedupScope.trim() : ANY_SOURCE;
        if (!List.of(ANY_SOURCE, SAME_SOURCE).contains(dedupScope)) {
            throw new IllegalArgumentException("Unsupported de-duplication source scope");
        }
        String profileSensitivity = hasText(query.profileSensitivity) ? query.profileSensitivity.trim() : INSENSITIVE;
        if (!List.of(INSENSITIVE, SENSITIVE).contains(profileSensitivity)) {
            throw new IllegalArgumentException("Unsupported susceptibility-profile sensitivity");
        }
        int page = Math.max(1, query.page);
        int pageSize = List.of(20, 50, 100).contains(query.pageSize) ? query.pageSize : 20;
        ZoneId zone = ZoneId.systemDefault();
        return new NormalizedQuery(from, to, specimen, organism, origin, significance, query.includeScreening,
                query.includeUnspecified, query.excludeTaggedPurposes, query.includeEnvironmentalIsolates,
                normalizeValues(query.surveyProgramIds), dedup, dedupBasis, dedupScope, query.excludeContaminants,
                profileSensitivity, page, pageSize, Timestamp.from(from.atStartOfDay(zone).toInstant()),
                Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()));
    }

    private List<String> normalizeValues(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(this::hasText).map(String::trim).distinct().sorted().toList();
    }

    private List<String> normalizeSignificance(List<String> values) {
        List<String> normalized = normalizeValues(values);
        if (normalized.isEmpty()) {
            return List.of(MicroIsolateSignificance.CLINICALLY_SIGNIFICANT.name());
        }
        List<String> allowed = List.of(MicroIsolateSignificance.CLINICALLY_SIGNIFICANT.name(),
                MicroIsolateSignificance.CONTAMINANT.name(), MicroIsolateSignificance.NORMAL_FLORA.name(),
                MicroIsolateSignificance.UNKNOWN.name());
        if (normalized.contains(ALL)) {
            return allowed.stream().sorted().toList();
        }
        if (!allowed.containsAll(normalized)) {
            throw new IllegalArgumentException("Unsupported significance value");
        }
        return normalized;
    }

    private String significancePolicy(List<String> significance) {
        if (significance.size() == 1) {
            return significance.get(0);
        }
        if (significance.size() == MicroIsolateSignificance.values().length) {
            return ALL;
        }
        return significance.stream().map(value -> switch (value) {
        case "CLINICALLY_SIGNIFICANT" -> "CLINICAL";
        case "NORMAL_FLORA" -> "FLORA";
        default -> value;
        }).collect(Collectors.joining("|"));
    }

    private LocalDate parseDate(String value, String field) {
        if (!hasText(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(field + " must use YYYY-MM-DD", exception);
        }
    }

    private static int windowDays(NormalizedQuery query) {
        return NONE.equals(query.dedup) ? 0 : FIRST_ISOLATE_WINDOWS.get(query.dedup);
    }

    private List<Candidate> deduplicate(List<Candidate> candidates, NormalizedQuery query, AstData astData,
            int windowDays) {
        String basis = NONE.equals(query.dedup) ? COLLECTION_DATE : query.dedupBasis;
        List<Candidate> sorted = candidates.stream().sorted(Comparator
                .comparing((Candidate value) -> dedupTimestamp(value, basis))
                .thenComparing(value -> hasText(value.context.accessionNumber) ? value.context.accessionNumber : null,
                        Comparator.nullsLast(LENGTH_THEN_TEXT))
                .thenComparing(value -> value.context.specimenNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(value -> value.microCase.getCreatedAt(), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(value -> value.isolate.getIsolateLabel(), LENGTH_THEN_TEXT)).toList();
        if (NONE.equals(query.dedup)) {
            return sorted;
        }
        Map<String, LocalDate> firstByPatientOrganism = new HashMap<>();
        List<Candidate> included = new ArrayList<>();
        for (Candidate candidate : sorted) {
            if (candidate.context.environmental) {
                included.add(candidate);
                continue;
            }
            String patientKey = hasText(candidate.context.patientId) ? candidate.context.patientId
                    : "UNKNOWN:" + candidate.isolate.getId();
            String organismKey = hasText(candidate.isolate.getOrganismId()) ? candidate.isolate.getOrganismId()
                    : "UNKNOWN:" + candidate.isolate.getId();
            String key = patientKey + "|" + organismKey;
            if (SAME_SOURCE.equals(query.dedupScope)) {
                String sourceKey = hasText(candidate.specimenTypeId()) ? candidate.specimenTypeId()
                        : "UNKNOWN:" + candidate.isolate.getId();
                key += "|SOURCE:" + sourceKey;
            }
            if (SENSITIVE.equals(query.profileSensitivity)) {
                key += "|PROFILE:" + susceptibilityProfile(candidate, astData);
            }
            LocalDate candidateDate = dedupDate(candidate, basis);
            LocalDate first = firstByPatientOrganism.get(key);
            if (first == null || ChronoUnit.DAYS.between(first, candidateDate) >= windowDays) {
                included.add(candidate);
                firstByPatientOrganism.put(key, candidateDate);
            }
        }
        return included;
    }

    private Timestamp dedupTimestamp(Candidate candidate, String basis) {
        Timestamp timestamp = candidate.context.collectionTimestamp;
        if (RELEASE_DATE.equals(basis) && candidate.microCase.getClosedAt() != null) {
            timestamp = candidate.microCase.getClosedAt();
        }
        return timestamp;
    }

    private LocalDate dedupDate(Candidate candidate, String basis) {
        return dedupTimestamp(candidate, basis).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private String susceptibilityProfile(Candidate candidate, AstData astData) {
        return readingsFor(candidate, astData).stream().filter(reading -> hasText(reading.getAntibioticId()))
                .map(reading -> Map.entry(reading.getAntibioticId(), interpretationOf(reading)))
                .filter(entry -> WHONET_INTERPRETATIONS.contains(entry.getValue()))
                .map(entry -> entry.getKey() + "=" + entry.getValue()).distinct().sorted()
                .collect(Collectors.joining(";"));
    }

    private AstData loadReportableAstData(List<Candidate> candidates) {
        List<String> isolateIds = candidates.stream().map(value -> value.isolate.getId()).distinct().toList();
        if (isolateIds.isEmpty()) {
            return new AstData(Map.of(), Map.of(), Map.of());
        }
        Map<String, List<MicroAstRun>> runsByIsolate = groupBy(astRunDAO.getByIsolateIds(isolateIds),
                MicroAstRun::getIsolateId);
        List<MicroAstRun> reportableRuns = candidates.stream()
                .flatMap(candidate -> valuesFor(runsByIsolate, candidate.isolate.getId()).stream())
                .filter(this::isReportableReviewed).toList();
        List<String> runIds = reportableRuns.stream().map(MicroAstRun::getId).toList();
        Map<String, List<MicroAstReading>> readingsByRun = groupBy(astReadingDAO.getSelectedByRunIds(runIds),
                MicroAstReading::getAstRunId);
        return new AstData(groupBy(reportableRuns, MicroAstRun::getIsolateId), readingsByRun,
                groupBy(orderedAgentDAO.getNotTestedByRunIds(runIds), MicroAstRunAntibiotic::getAstRunId));
    }

    private List<MicroAstReading> readingsFor(Candidate candidate, AstData astData) {
        return valuesFor(astData.reportableRunsByIsolate, candidate.isolate.getId()).stream()
                .flatMap(run -> valuesFor(astData.readingsByRun, run.getId()).stream()).toList();
    }

    private List<MicroAstRunAntibiotic> notTestedFor(Candidate candidate, AstData astData) {
        return valuesFor(astData.reportableRunsByIsolate, candidate.isolate.getId()).stream()
                .flatMap(run -> valuesFor(astData.notTestedByRun, run.getId()).stream()).toList();
    }

    private PatientContext patientContext(MicroWhonetPatientContext source, MicroCaseOrderDetail orderDetail) {
        PatientContext context = new PatientContext();
        context.patientId = source == null ? "" : safe(source.patientId());
        context.nationalId = source == null ? "" : safe(source.nationalId());
        context.firstName = source == null ? "" : safe(source.firstName());
        context.lastName = source == null ? "" : safe(source.lastName());
        context.gender = source == null ? "" : safe(source.gender());
        context.birthDate = source == null || source.birthDate() == null ? ""
                : source.birthDate().toLocalDateTime().toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
        context.accessionNumber = source == null ? "" : safe(source.accessionNumber());
        context.enteredDate = source == null || source.enteredDate() == null ? ""
                : source.enteredDate().toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
        context.collectionDate = source == null || source.collectionDate() == null ? ""
                : source.collectionDate().toLocalDateTime().toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
        context.collectionTimestamp = source == null ? null : source.collectionDate();
        context.specimenNumber = source == null ? null : specimenNumber(source.sortOrder());
        context.specimenTypeId = source == null ? "" : safe(source.specimenTypeId());
        context.specimenTypeLabel = source == null ? "" : safe(source.specimenTypeLabel());
        context.specimenType = source == null ? "" : safe(source.specimenTypeCode());
        context.patientOrigin = orderDetail == null ? "" : safe(orderDetail.getPatientOrigin());
        context.culturePurpose = orderDetail == null ? "" : safe(orderDetail.getCulturePurpose());
        context.latitude = source == null || source.latitude() == null ? "" : source.latitude().toString();
        context.longitude = source == null || source.longitude() == null ? "" : source.longitude().toString();
        return context;
    }

    private WHONetRow toWhonetRow(Candidate candidate, MicroOrganism organism, MicroAntibiotic antibiotic,
            String method, String interpretation) {
        PatientContext context = candidate.context;
        return new WHONetRow(context.nationalId, context.firstName, context.lastName, context.gender, context.birthDate,
                context.enteredDate, context.accessionNumber, context.collectionDate, candidate.specimenType(),
                antibiotic.getWhonetCode(), organism.getWhonetCode(), interpretation, safe(method), context.latitude,
                context.longitude)
                .microbiologyContext(context.originCode, context.culturePurpose,
                        candidate.external ? "EXTERNAL"
                                : candidate.isolate.getReceivedFromOrganizationId() != null ? "REFERRED_IN" : "LOCAL",
                        context.siteCode, context.siteName, context.institution, context.ward);
    }

    private MicroWhonetPreviewRowForm toPreviewRow(Candidate candidate, MicroOrganism organism,
            MicroAntibiotic antibiotic, String method, String interpretation) {
        MicroWhonetPreviewRowForm row = new MicroWhonetPreviewRowForm();
        row.caseId = candidate.microCase.getId();
        row.isolateId = candidate.isolate.getId();
        row.accessionNumber = candidate.context.accessionNumber;
        row.specimenType = candidate.specimenType();
        row.organismCode = organism.getWhonetCode();
        row.antibioticCode = antibiotic.getWhonetCode();
        row.interpretation = interpretation;
        row.method = method;
        return row;
    }

    private boolean isReportableReviewed(MicroAstRun run) {
        return run.isReportable() && MicroAstRunStatus.REVIEWED.name().equals(run.getStatus());
    }

    private static boolean inWhonet(NormalizedQuery query, Map<String, String> uses, String purpose,
            boolean environmental, String programId) {
        return MicroSurveillancePopulation.whonetIncluded(uses.get(purpose), environmental,
                query.includeEnvironmentalIsolates, query.includeScreening, query.surveyProgramIds.contains(programId),
                !query.excludeTaggedPurposes);
    }

    private int countCasesWithPurpose(List<MicroCase> cases, Map<String, PatientContext> contextsByCase,
            String purpose) {
        return (int) cases.stream().filter(microCase -> {
            PatientContext context = contextsByCase.get(microCase.getId());
            return context != null && purpose.equals(context.culturePurpose);
        }).count();
    }

    private String interpretationOf(MicroAstReading reading) {
        return toWhonetInterpretation(hasText(reading.getOverrideInterpretation()) ? reading.getOverrideInterpretation()
                : reading.getInterpretation());
    }

    private String toWhonetInterpretation(String interpretation) {
        if (interpretation == null) {
            return "";
        }
        return switch (interpretation) {
        case "SUSCEPTIBLE" -> "S";
        case "SUSCEPTIBLE_DOSE_DEPENDENT" -> "SDD";
        case "INTERMEDIATE" -> "I";
        case "RESISTANT" -> "R";
        default -> interpretation;
        };
    }

    private <T> Optional<T> optionalReference(String id, Function<String, Optional<T>> loader) {
        return hasText(id) ? loader.apply(id) : Optional.empty();
    }

    private <T> T mappedReference(Map<String, T> values, String id) {
        return hasText(id) ? values.get(id) : null;
    }

    private void addWarning(Map<String, MicroWhonetWarningForm> warnings, String code, String resource,
            String resourceId, String itemLabel, int excludedRows) {
        String key = code + "|" + safe(resourceId);
        MicroWhonetWarningForm warning = warnings.computeIfAbsent(key, ignored -> {
            MicroWhonetWarningForm created = new MicroWhonetWarningForm();
            created.code = code;
            created.resource = resource;
            created.resourceId = resourceId;
            created.itemLabel = itemLabel;
            return created;
        });
        warning.excludedRows += excludedRows;
    }

    private <T> Map<String, List<T>> groupBy(List<T> values, Function<T, String> key) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        return values.stream().collect(Collectors.groupingBy(key, LinkedHashMap::new, Collectors.toList()));
    }

    private <T> Map<String, T> indexBy(List<T> values, Function<T, String> key) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        return values.stream().filter(value -> hasText(key.apply(value)))
                .collect(Collectors.toMap(key, Function.identity(), (first, ignored) -> first, LinkedHashMap::new));
    }

    private List<MicroWhonetFilterOptionForm> toOptions(Map<String, String> labels) {
        return labels.entrySet().stream()
                .map(entry -> new MicroWhonetFilterOptionForm(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing((MicroWhonetFilterOptionForm option) -> safe(option.label),
                        String.CASE_INSENSITIVE_ORDER).thenComparing(option -> option.id))
                .toList();
    }

    private <T> List<T> valuesFor(Map<String, List<T>> values, String key) {
        return values.getOrDefault(key, List.of());
    }

    private static Integer specimenNumber(String sortOrder) {
        try {
            return sortOrder == null ? null : Integer.valueOf(sortOrder.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private record NormalizedQuery(LocalDate from, LocalDate to, List<String> specimen, List<String> organism,
            List<String> origin, List<String> significance, boolean includeScreening, boolean includeUnspecified,
            boolean excludeTaggedPurposes, boolean includeEnvironmentalIsolates, List<String> surveyProgramIds,
            String dedup, String dedupBasis, String dedupScope, boolean excludeContaminants, String profileSensitivity,
            int page, int pageSize, Timestamp fromInclusive, Timestamp toExclusive) {
    }

    private record Population(List<MicroCase> cases, Map<String, List<MicroIsolate>> isolatesByCase,
            List<MicroIsolate> allIsolates, Map<String, PatientContext> contextsByCase,
            Map<String, MicroOrganism> organismsById) {
    }

    private record Candidate(MicroCase microCase, MicroIsolate isolate, PatientContext context, String specimenTypeId,
            String specimenType, String specimenTypeLabel, boolean external) {
    }

    private record Selection(Population population, List<Candidate> candidates, AstData astData,
            Map<String, MicroWhonetWarningForm> warnings, List<Candidate> candidatesWithoutDedupDate, int afterSpecimen,
            int afterOrganism, int afterPatientOrigin, int clinicalPurposeCases, int screeningPurposeCases,
            int afterCulturePurpose, int afterSignificance) {
    }

    private record AstData(Map<String, List<MicroAstRun>> reportableRunsByIsolate,
            Map<String, List<MicroAstReading>> readingsByRun, Map<String, List<MicroAstRunAntibiotic>> notTestedByRun) {
    }

    private static class PatientContext {
        private boolean environmental;
        private boolean negative;
        private String originCode;
        private String track;
        private String siteCode = "";
        private String siteName = "";
        private String institution = "";
        private String ward = "";
        private String patientId;
        private String nationalId;
        private String firstName;
        private String lastName;
        private String gender;
        private String birthDate;
        private String accessionNumber;
        private String enteredDate;
        private String collectionDate;
        private Timestamp collectionTimestamp;
        private Integer specimenNumber;
        private String specimenTypeId;
        private String specimenTypeLabel;
        private String specimenType;
        private String patientOrigin;
        private String culturePurpose;
        private String latitude;
        private String longitude;
    }
}
