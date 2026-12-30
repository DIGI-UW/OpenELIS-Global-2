package org.openelisglobal.reports.dataexport.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.reportdefinition.service.ReportDefinitionService;
import org.openelisglobal.reports.dataexport.dao.SampleTestingExportDAO;
import org.openelisglobal.reports.dataexport.form.ExportFilter;
import org.openelisglobal.reports.dataexport.form.ExportSnapshot;
import org.openelisglobal.reports.dataexport.form.ExportSubmission;
import org.openelisglobal.reports.dataexport.form.ReportSourceConfig;
import org.openelisglobal.reports.dataexport.form.ReportingVariable;
import org.openelisglobal.reports.dataexport.form.SavedReportDefinition;
import org.openelisglobal.reports.dataexport.form.SavedReportFilters;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReportingCatalogService {
    @Autowired
    private ExportTestNames testNames;
    @Autowired
    private List<ReportingSource> sources;
    @Autowired
    private ReportDefinitionService definitions;
    @Autowired
    private ReportSourceConfigCodec codec;
    @Autowired
    private ReportingSettings settings;
    @Autowired
    private ReportingAccess access;
    @Autowired
    private IStatusService statuses;
    @Autowired
    private SampleTestingExportDAO samples;

    public ReportingSource source(String id) {
        return sources.stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new ReportingException(422, "reporting.definition.sourceUnsupported"));
    }

    public List<ReportSourceConfig> definitions() {
        Map<String, ReportSourceConfig> result = new LinkedHashMap<>();
        try {
            var resources = new PathMatchingResourcePatternResolver().getResources("classpath:reporting/*.json");
            java.util.Arrays.sort(resources, java.util.Comparator.comparing(r -> r.getFilename()));
            for (var resource : resources) {
                try (var input = resource.getInputStream()) {
                    var config = readDefinition(input);
                    if (result.putIfAbsent(config.id(), config) != null)
                        throw new IllegalArgumentException("reporting.definition.identityConflict");
                }
            }
            if (result.isEmpty())
                throw new IllegalStateException("reporting.definition.missing");
        } catch (IOException e) {
            throw new IllegalStateException("reporting.definition.missing", e);
        }
        for (var stored : definitions.getAllMatching("reportType", "CSV_SOURCE")) {
            if (!Boolean.TRUE.equals(stored.getIsActive())) {
                result.remove(stored.getId());
                continue;
            }
            var config = readDefinition(
                    new ByteArrayInputStream(stored.getDefinitionJson().getBytes(StandardCharsets.UTF_8)));
            if (!stored.getId().equals(config.id()))
                throw new IllegalArgumentException("reporting.definition.identityMismatch");
            result.put(config.id(), config);
        }
        return List.copyOf(result.values());
    }

    public ReportSourceConfig readDefinition(InputStream input) {
        var configuration = codec.read(input, sources.stream().map(ReportingSource::id).collect(Collectors.toSet()));
        source(configuration.source()).validateConfiguration(configuration);
        for (String layout : configuration.layouts())
            defaultColumns(configuration, layout);
        return configuration;
    }

    public List<String> defaultColumns(ReportSourceConfig definition, String layout) {
        return defaultColumns(definition, layout, variables(definition, layout), true);
    }

    /**
     * @param fields          the field list the defaults expand over. The caller
     *                        passes a section-scoped list so a {@code catalog:}
     *                        default cannot preselect a column the requester may
     *                        not see.
     * @param requireNonEmpty true when validating a definition at load time, where
     *                        empty defaults mean the definition is wrong. False for
     *                        a scoped request, where a requester whose sections
     *                        contain none of the catalog's tests legitimately
     *                        expands to nothing.
     */
    private List<String> defaultColumns(ReportSourceConfig definition, String layout, List<ReportingVariable> fields,
            boolean requireNonEmpty) {
        var available = fields.stream().map(ReportingVariable::id).collect(Collectors.toSet());
        var defaults = new LinkedHashSet<String>();
        for (String field : definition.defaultColumns().get(layout)) {
            if (field.startsWith("catalog:")) {
                String group = field.substring("catalog:".length());
                fields.stream().filter(v -> v.group().equals(group)).map(ReportingVariable::id).forEach(defaults::add);
            } else if (available.contains(field)) {
                defaults.add(field);
            } else if (requireNonEmpty) {
                throw new IllegalArgumentException("reporting.definition.defaultsInvalid");
            }
        }
        return List.copyOf(defaults);
    }

    public ReportSourceConfig definition(String id) {
        return definitions().stream().filter(d -> d.id().equals(id)).findFirst()
                .orElseThrow(() -> new ReportingException(422, "reporting.definition.unavailable"));
    }

    public List<ReportingVariable> variables(ReportSourceConfig definition, String layout) {
        if (!definition.layouts().contains(layout))
            throw new ReportingException(422, "reporting.layout.invalid");
        return source(definition.source()).catalog().stream()
                .filter(v -> v.layouts().contains(layout)
                        && (definition.attributes().contains(v.id()) || definition.catalogs().contains(v.group())))
                .toList();
    }

    /**
     * Whether a catalog variable is within the requester's lab sections. Test and
     * component variables are {@code test:<id>} / {@code component:<id>}, with
     * turnaround variants appending {@code :<interval>}; everything else (sample,
     * patient, observation and common turnaround fields) is not section-scoped.
     */
    private static boolean permitted(String variableId, java.util.Set<String> testIds,
            java.util.Set<String> componentIds) {
        if (variableId.startsWith("test:")) {
            return testIds.contains(variableId.substring("test:".length()).split(":", 2)[0]);
        }
        if (variableId.startsWith("component:")) {
            return componentIds.contains(variableId.substring("component:".length()).split(":", 2)[0]);
        }
        return true;
    }

    /**
     * The columns among {@code ids} the user may export: test and component columns
     * only for tests of their lab sections, every other column as is.
     */
    public List<String> permittedFor(String owner, List<String> ids) {
        var sectionIds = access.requestSections(owner).stream().map(s -> s.getId()).collect(Collectors.toSet());
        var testIds = samples.tests().stream()
                .filter(t -> t.getTestSection() != null && sectionIds.contains(t.getTestSection().getId()))
                .map(t -> t.getId()).collect(Collectors.toSet());
        var componentIds = samples.components().stream().filter(c -> testIds.contains(c.getTestId()))
                .map(c -> c.getId()).collect(Collectors.toSet());
        return ids.stream().filter(id -> permitted(id, testIds, componentIds)).toList();
    }

    public Map<String, Object> catalog(String owner, String type, String layout) {
        var definition = definition(type);
        var sections = access.requestSections(owner);
        var sectionIds = sections.stream().map(s -> s.getId()).collect(Collectors.toSet());
        var permittedTests = samples.tests().stream()
                .filter(t -> t.getTestSection() != null && sectionIds.contains(t.getTestSection().getId())).toList();
        var permittedTestIds = permittedTests.stream().map(t -> t.getId()).collect(Collectors.toSet());
        var permittedComponentIds = samples.components().stream().filter(c -> permittedTestIds.contains(c.getTestId()))
                .map(c -> c.getId()).collect(Collectors.toSet());
        // The source catalog lists every active test and component, so scope it to
        // the requester's lab sections before returning it or expanding defaults.
        // Otherwise the response leaks other sections' test labels and the built-in
        // catalog: defaults preselect columns the requester is not entitled to.
        var fields = variables(definition, layout).stream()
                .filter(v -> permitted(v.id(), permittedTestIds, permittedComponentIds)).toList();
        List<String> defaults = defaultColumns(definition, layout, fields, false);
        var names = testNames.labels(permittedTests, LocaleContextHolder.getLocale());
        var tests = permittedTests.stream().map(t -> Map.of("id", t.getId(), "label", names.get(t.getId()))).toList();
        return Map.ofEntries(Map.entry("definition", definition), Map.entry("variables", fields),
                Map.entry("defaultColumns", defaults), Map.entry("dateBases", source(definition.source()).dateBases()),
                Map.entry("labSections",
                        sections.stream().map(s -> Map.of("id", s.getId(), "label", s.getValue())).toList()),
                Map.entry("tests", tests), Map.entry("statuses", statusOptions(definition)),
                Map.entry("maxDays", settings.maxDays()), Map.entry("maxActive", settings.maxActive()),
                Map.entry("retentionDays", settings.retentionDays()), Map.entry("timezone", settings.zone().getId()));
    }

    private List<Map<String, String>> statusOptions(ReportSourceConfig definition) {
        if (!definition.filters().contains("resultStatuses")
                && source(definition.source()).defaultResultStatuses().isEmpty())
            return List.of();
        List<Map<String, String>> result = new ArrayList<>();
        for (AnalysisStatus status : AnalysisStatus.values()) {
            String id = statuses.getStatusID(status);
            if (id != null && !"-1".equals(id))
                result.add(Map.of("id", status.name().toUpperCase(java.util.Locale.ROOT), "label",
                        statuses.getStatusName(status)));
        }
        return result;
    }

    public ExportSnapshot freeze(ExportSubmission request, String owner) {
        if (request == null || request.schemaVersion() != 1 || request.filterSpec() == null
                || request.selectedVariables() == null || request.selectedVariables().isEmpty()
                || request.selectedVariables().stream().anyMatch(java.util.Objects::isNull)
                || new HashSet<>(request.selectedVariables()).size() != request.selectedVariables().size()) {
            throw new ReportingException(422, "reporting.request.invalid");
        }
        var definition = definition(request.reportType());
        var filter = request.filterSpec();
        validateRequestedFilters(definition, filter.labSectionIds(), filter.testIds(), filter.resultStatuses(),
                filter.dateBasis());
        ExportDateRange.of(filter.dateFrom(), filter.dateTo(), settings.zone(), settings.maxDays());
        var available = variables(definition, request.layout()).stream()
                .collect(Collectors.toMap(ReportingVariable::id, Function.identity()));
        List<ReportingVariable> selected = new ArrayList<>();
        for (String id : request.selectedVariables()) {
            if (!available.containsKey(id))
                throw new ReportingException(422, "reporting.columns.stale");
            selected.add(available.get(id));
        }
        var permitted = access.requestSections(owner).stream().map(s -> s.getId()).sorted().toList();
        var scope = filter.labSectionIds().isEmpty() ? permitted
                : filter.labSectionIds().stream().distinct().sorted().toList();
        if (!permitted.containsAll(scope))
            throw new ReportingException(403, "reporting.access.denied");
        access.requireScope(owner, scope);
        var currentTests = samples.tests().stream()
                .filter(t -> t.getTestSection() != null && permitted.contains(t.getTestSection().getId()))
                .map(t -> t.getId()).collect(Collectors.toSet());
        requirePermittedVariables(request.selectedVariables(), currentTests);
        if (!currentTests.containsAll(filter.testIds()))
            throw new ReportingException(422, "reporting.tests.stale");
        var selectedStatuses = normalizeStatuses(definition, filter.resultStatuses());
        List<String> ids = new ArrayList<>();
        for (String name : selectedStatuses) {
            AnalysisStatus status = java.util.Arrays.stream(AnalysisStatus.values())
                    .filter(s -> s.name().toUpperCase(java.util.Locale.ROOT).equals(name)).findFirst()
                    .orElseThrow(() -> new ReportingException(422, "reporting.status.invalid"));
            String id = statuses.getStatusID(status);
            if (id == null || "-1".equals(id))
                throw new ReportingException(422, "reporting.status.invalid");
            ids.add(id);
        }
        return new ExportSnapshot(definition, request.layout(), selected,
                new ExportFilter(filter.dateFrom(), filter.dateTo(), scope,
                        filter.testIds().stream().distinct().sorted().toList(), selectedStatuses, filter.dateBasis()),
                settings.zone().getId(), ids, LocaleContextHolder.getLocale().toLanguageTag());
    }

    public SavedReportDefinition validateSaved(String owner, SavedReportDefinition request) {
        if (request == null || request.schemaVersion() != 1 || request.selectedVariables().isEmpty()
                || request.selectedVariables().stream().anyMatch(java.util.Objects::isNull)
                || new HashSet<>(request.selectedVariables()).size() != request.selectedVariables().size()) {
            throw new ReportingException(422, "reporting.saved.invalid");
        }
        var definition = definition(request.reportType());
        validateRequestedFilters(definition, request.filters().labSectionIds(), request.filters().testIds(),
                request.filters().resultStatuses(), request.filters().dateBasis());
        var available = variables(definition, request.layout()).stream()
                .collect(Collectors.toMap(ReportingVariable::id, Function.identity()));
        if (!available.keySet().containsAll(request.selectedVariables()))
            throw new ReportingException(422, "reporting.columns.stale");

        var permitted = access.requestSections(owner).stream().map(s -> s.getId()).sorted().toList();
        var requestedSections = request.filters().labSectionIds().stream().distinct().sorted().toList();
        if (!permitted.containsAll(requestedSections))
            throw new ReportingException(403, "reporting.access.denied");
        if (!requestedSections.isEmpty())
            access.requireScope(owner, requestedSections);

        var currentTests = samples.tests().stream()
                .filter(t -> t.getTestSection() != null && permitted.contains(t.getTestSection().getId()))
                .map(t -> t.getId()).collect(Collectors.toSet());
        requirePermittedVariables(request.selectedVariables(), currentTests);
        var requestedTests = request.filters().testIds().stream().distinct().sorted().toList();
        if (!currentTests.containsAll(requestedTests))
            throw new ReportingException(422, "reporting.tests.stale");

        var selectedStatuses = normalizeStatuses(definition, request.filters().resultStatuses());
        return new SavedReportDefinition(1, definition.id(), request.layout(), request.selectedVariables(),
                new SavedReportFilters(requestedSections, requestedTests, selectedStatuses,
                        request.filters().dateBasis()));
    }

    public void validateCurrent(ExportSnapshot snapshot) {
        var current = definition(snapshot.definition().id());
        if (!current.equals(snapshot.definition()))
            throw new ReportingException(409, "reporting.definition.changed");
        var available = variables(current, snapshot.layout()).stream()
                .collect(Collectors.toMap(ReportingVariable::id, Function.identity()));
        for (var field : snapshot.variables()) {
            if (!available.containsKey(field.id()) || !available.get(field.id()).type().equals(field.type())) {
                throw new ReportingException(409, "reporting.columns.stale");
            }
        }
    }

    private void requirePermittedVariables(List<String> selectedVariables, java.util.Set<String> permittedTestIds) {
        boolean checksComponents = selectedVariables.stream().anyMatch(id -> id.startsWith("component:"));
        java.util.Set<String> permittedComponentIds = checksComponents
                ? samples.components().stream().filter(c -> permittedTestIds.contains(c.getTestId()))
                        .map(c -> c.getId()).collect(Collectors.toSet())
                : java.util.Set.of();
        for (String id : selectedVariables) {
            if (!permitted(id, permittedTestIds, permittedComponentIds)) {
                throw new ReportingException(403, "reporting.access.denied");
            }
        }
    }

    private void validateRequestedFilters(ReportSourceConfig definition, List<String> sections, List<String> tests,
            List<String> requestedStatuses, String dateBasis) {
        if (dateBasis != null && !definition.filters().contains("dateBasis")) {
            throw new ReportingException(422, "reporting.filters.unsupported");
        }
        if (dateBasis != null && !source(definition.source()).dateBases().contains(dateBasis)) {
            throw new ReportingException(422, "reporting.dateBasis.invalid");
        }
        // Saved definitions may already contain the source's normalized default.
        boolean defaultStatus = requestedStatuses.isEmpty()
                || requestedStatuses.equals(source(definition.source()).defaultResultStatuses());
        if (!definition.filters().contains("labSectionIds") && !sections.isEmpty()
                || !definition.filters().contains("testIds") && !tests.isEmpty()
                || !definition.filters().contains("resultStatuses") && !defaultStatus) {
            throw new ReportingException(422, "reporting.filters.unsupported");
        }
    }

    private List<String> normalizeStatuses(ReportSourceConfig definition, List<String> requested) {
        var selected = requested.isEmpty() ? source(definition.source()).defaultResultStatuses()
                : requested.stream().distinct().sorted().toList();
        for (String name : selected) {
            AnalysisStatus status = java.util.Arrays.stream(AnalysisStatus.values())
                    .filter(s -> s.name().toUpperCase(java.util.Locale.ROOT).equals(name)).findFirst()
                    .orElseThrow(() -> new ReportingException(422, "reporting.status.invalid"));
            String id = statuses.getStatusID(status);
            if (id == null || "-1".equals(id))
                throw new ReportingException(422, "reporting.status.invalid");
        }
        return selected;
    }
}
