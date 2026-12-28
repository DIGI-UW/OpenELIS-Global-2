package org.openelisglobal.dictionaryterminology.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openelisglobal.configuration.service.AbstractCatalogCsvHandler;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.ImportRunContext;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.dictionaryterminology.valueholder.DictionaryTerminologyMapping;
import org.openelisglobal.terminology.TerminologySystems;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Loads the {@code answer-terminology} catalog domain from CSV: the standard
 * codes an answer carries, in any system.
 * <p>
 * Columns: {@code category,dictEntry,source,code,relationship,displayName}.
 * {@code category} and {@code dictEntry} name the answer as the dictionary CSV
 * does; {@code source} and {@code code} are required; {@code relationship} is
 * SAME_AS (default), BROADER_THAN or NARROWER_THAN. Rows are merged into the
 * answer's mappings by (source, code): a mapping the answer already has takes
 * the row's relationship and display name, a new one is added, the others are
 * kept. Written through
 * {@link DictionaryTerminologyMappingService#saveMappingsForDictionary}.
 */
@Component
public class AnswerTerminologyConfigurationHandler extends AbstractCatalogCsvHandler {

    private static final Set<String> RELATIONSHIPS = Set.of("SAME_AS", "BROADER_THAN", "NARROWER_THAN");
    private static final int MAX_CODE_LENGTH = 80;
    private static final int MAX_DISPLAY_NAME_LENGTH = 255;

    @Autowired
    private DictionaryTerminologyMappingService mappingService;

    @Autowired
    private DictionaryService dictionaryService;

    @Override
    public String getDomainName() {
        return "answer-terminology";
    }

    /** After the dictionaries (300) that define the answers. */
    @Override
    public int getLoadOrder() {
        return 310;
    }

    @Override
    protected String[] requiredColumns() {
        return new String[] { "category", "dictEntry", "source", "code" };
    }

    @Override
    protected void load(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary, String fileName) {
        Map<String, List<CsvRow>> byAnswer = new LinkedHashMap<>();
        for (CsvRow row : rows) {
            byAnswer.computeIfAbsent(row.get("category") + "|" + row.get("dictEntry"), k -> new ArrayList<>()).add(row);
        }
        for (List<CsvRow> group : byAnswer.values()) {
            List<LoadedRow<String>> outcomes;
            try {
                outcomes = transaction.run(() -> loadAnswer(group));
            } catch (Exception e) {
                String reason = CsvLoadSummary.reason(e);
                outcomes = new ArrayList<>();
                for (int i = 0; i < group.size(); i++) {
                    outcomes.add(LoadedRow.skipped(reason));
                }
            }
            for (int i = 0; i < group.size(); i++) {
                summary.record(outcomes.get(i), getClass().getSimpleName(), group.get(i).lineNumber());
            }
        }
    }

    /**
     * Merges one answer's rows into its mappings. In a Catalog Import preview an
     * answer the upload's dictionaries file adds is found as the apply finds it
     * (OGC-1686): its rows are checked and counted the same way, and as it does not
     * exist yet it has no mappings to merge into or save.
     */
    private List<LoadedRow<String>> loadAnswer(List<CsvRow> group) {
        CsvRow first = group.get(0);
        List<LoadedRow<String>> outcomes = new ArrayList<>();
        Dictionary answer = dictionaryService.getDictionaryEntryByNameAndCategoryName(first.get("dictEntry"),
                first.get("category"));
        String answerId = answer == null ? null : answer.getId();
        boolean addedByThisPreview = answer == null && ImportRunContext.isPreview()
                && ImportRunContext.isPreviewedAnswer(first.get("category"), first.get("dictEntry"));
        if (answer == null && !addedByThisPreview) {
            group.forEach(row -> outcomes.add(LoadedRow.skipped(
                    "answer '" + first.get("dictEntry") + "' not found in category '" + first.get("category") + "'")));
            return outcomes;
        }
        List<String> problems = group.stream().map(AnswerTerminologyConfigurationHandler::problemOf).toList();
        String firstProblem = problems.stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (firstProblem != null) {
            problems.forEach(problem -> outcomes.add(LoadedRow.skipped(problem == null ? firstProblem : problem)));
            return outcomes;
        }

        Map<String, DictionaryTerminologyMapping> byKey = new LinkedHashMap<>();
        // Prefer the persisted alias when historical URI and alias rows coexist.
        // Work on copies so Hibernate never rewrites a managed row's natural key.
        List<DictionaryTerminologyMapping> current = answerId == null ? List.of()
                : mappingService.getActiveByDictionaryId(answerId);
        for (DictionaryTerminologyMapping existing : current.stream()
                .sorted(java.util.Comparator.comparing(
                        mapping -> !mapping.getSource().equals(TerminologySystems.sourceOf(mapping.getSource()))))
                .toList()) {
            DictionaryTerminologyMapping desired = new DictionaryTerminologyMapping();
            org.springframework.beans.BeanUtils.copyProperties(existing, desired);
            desired.setSource(TerminologySystems.sourceOf(existing.getSource()));
            byKey.putIfAbsent(key(existing.getSource(), existing.getCode()), desired);
        }
        List<Boolean> createdFlags = new ArrayList<>();
        for (CsvRow row : group) {
            String source = TerminologySystems.sourceOf(row.get("source"));
            String code = row.get("code");
            String relationship = relationshipOf(row);
            String key = key(source, code);
            DictionaryTerminologyMapping mapping = byKey.get(key);
            boolean created = mapping == null;
            if (created) {
                mapping = new DictionaryTerminologyMapping();
                mapping.setSource(source);
                mapping.setCode(code);
                byKey.put(key, mapping);
            }
            mapping.setRelationship(relationship);
            if (!row.isBlank("displayName")) {
                mapping.setDisplayName(row.get("displayName"));
            }
            createdFlags.add(created);
        }
        if (answerId != null) {
            mappingService.saveMappingsForDictionary(answerId, new ArrayList<>(byKey.values()), SYS_USER_ID);
        }
        for (Boolean created : createdFlags) {
            outcomes.add(created ? LoadedRow.created(answerId) : LoadedRow.updated(answerId));
        }
        return outcomes;
    }

    /**
     * Why a row cannot be loaded, or null when it can. An answer's rows are saved
     * together, so every row of an answer with a bad row is skipped: each bad row
     * with its own reason, so one preview lists every line to correct, and each
     * good row with the first bad row's reason (OGC-1686).
     */
    private static String problemOf(CsvRow row) {
        String code = row.get("code");
        if (TerminologySystems.sourceOf(row.get("source")) == null) {
            return "line " + row.lineNumber() + " needs a source of 1 to " + TerminologySystems.MAX_SOURCE_LENGTH
                    + " characters";
        }
        if (code.isEmpty()) {
            return "line " + row.lineNumber() + " has no code";
        }
        if (code.length() > MAX_CODE_LENGTH) {
            return "line " + row.lineNumber() + " has a code longer than " + MAX_CODE_LENGTH + " characters";
        }
        if (row.get("displayName").length() > MAX_DISPLAY_NAME_LENGTH) {
            return "line " + row.lineNumber() + " has a display name longer than " + MAX_DISPLAY_NAME_LENGTH
                    + " characters";
        }
        if (!RELATIONSHIPS.contains(relationshipOf(row))) {
            return "relationship must be one of " + RELATIONSHIPS;
        }
        return null;
    }

    private static String relationshipOf(CsvRow row) {
        String relationship = row.get("relationship").toUpperCase(Locale.ROOT);
        return relationship.isEmpty() ? "SAME_AS" : relationship;
    }

    private static String key(String source, String code) {
        return TerminologySystems.systemOf(source) + "|" + code.trim().toUpperCase(Locale.ROOT);
    }
}
