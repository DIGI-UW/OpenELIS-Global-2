package org.openelisglobal.clinicalfinding.service;

import java.sql.Timestamp;
import java.text.Collator;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingMatch;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingPage;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingSelection;
import org.openelisglobal.clinicalfinding.dao.SampleClinicalFindingDAO;
import org.openelisglobal.clinicalfinding.dao.SampleClinicalFindingDAO.Code;
import org.openelisglobal.clinicalfinding.dao.SampleClinicalFindingDAO.Entry;
import org.openelisglobal.clinicalfinding.dao.SampleClinicalFindingDAO.Term;
import org.openelisglobal.clinicalfinding.valueholder.SampleClinicalFinding;
import org.openelisglobal.terminology.TerminologySystems;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClinicalFindingServiceImpl implements ClinicalFindingService {

    static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_WORDS = 8;
    private static final int MAX_DISPLAY = 255;
    private static final int MAX_CODE = 80;
    private static final int MAX_SYSTEM = 255;
    private static final String SNOMED = "SNOMED";
    private static final String SAME_AS = "SAME_AS";
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[\\p{L}\\p{N}]");

    @Autowired
    private SampleClinicalFindingDAO dao;

    /** One finding as it would be recorded. */
    private record Resolved(Integer dictionaryId, String code, String system, String display) {
    }

    /** An entry a search found, through its best matching term. */
    private record Candidate(Entry entry, String name, String kind, Term term, int band, long seen) {
    }

    @Override
    @Transactional(readOnly = true)
    public ClinicalFindingPage search(String text, Locale locale, int page, int pageSize, boolean includeInactive,
            boolean seenOnly) {
        List<String> words = words(text);
        if (words.isEmpty()) {
            return new ClinicalFindingPage(List.of(), 0);
        }
        List<Term> terms = dao.matchingTerms(CATEGORY, words, includeInactive);
        if (terms.isEmpty()) {
            return new ClinicalFindingPage(List.of(), 0);
        }
        Map<Integer, Entry> entries = byId(dao.entries(CATEGORY,
                terms.stream().map(Term::dictionaryId).collect(Collectors.toSet()), localeKey(locale)),
                Entry::dictionaryId);
        Map<Integer, Long> seen = dao.timesRecordedSince(CATEGORY, seenSince());
        List<String> foldedWords = words.stream().map(ClinicalFindingServiceImpl::fold).toList();
        String query = String.join(" ", foldedWords);

        Map<Integer, Candidate> best = new HashMap<>();
        for (Term term : terms) {
            Entry entry = entries.get(term.dictionaryId());
            if (entry == null) {
                continue;
            }
            String name = nameOf(entry);
            String kind = "CODE".equals(term.kind()) ? "CODE" : term.term().equals(name) ? "NAME" : "SYNONYM";
            Candidate candidate = new Candidate(entry, name, kind, term, band(query, foldedWords, term.term()),
                    seen.getOrDefault(entry.dictionaryId(), 0L));
            best.merge(entry.dictionaryId(), candidate, (a, b) -> termOrder(b) < termOrder(a) ? b : a);
        }

        Collator collator = Collator.getInstance(locale == null ? Locale.ENGLISH : locale);
        collator.setStrength(Collator.SECONDARY);
        List<Candidate> ranked = best.values().stream().filter(c -> !seenOnly || c.seen() > 0)
                .sorted(Comparator.comparingInt(Candidate::band)
                        .thenComparing(Comparator.comparingLong(Candidate::seen).reversed())
                        .thenComparing(Candidate::name, collator).thenComparing(c -> c.entry().dictionaryId()))
                .collect(Collectors.toList());

        int size = Math.max(1, Math.min(pageSize, MAX_PAGE_SIZE));
        int from = (int) Math.min((long) Math.max(0, page) * size, ranked.size());
        List<Candidate> shown = ranked.subList(from, Math.min(ranked.size(), from + size));
        Map<Integer, List<Code>> codes = codesOf(shown.stream().map(c -> c.entry().dictionaryId()).toList());
        List<ClinicalFindingMatch> matches = shown.stream().map(c -> toMatch(c, codes)).collect(Collectors.toList());
        return new ClinicalFindingPage(matches, ranked.size());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClinicalFindingSelection> getForSample(String sampleId) {
        Integer id = parseId(sampleId);
        if (id == null) {
            return List.of();
        }
        return dao.findBySampleId(id).stream()
                .map(f -> new ClinicalFindingSelection(
                        f.getDictionaryId() == null ? null : String.valueOf(f.getDictionaryId()), f.getCode(),
                        f.getCodeSystem(), f.getDisplayText()))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void replaceForSample(String sampleId, List<ClinicalFindingSelection> selections, Locale locale,
            String sysUserId) {
        Integer id = parseId(sampleId);
        if (id == null || selections == null) {
            return;
        }
        List<SampleClinicalFinding> existing = dao.findBySampleId(id);
        Map<String, SampleClinicalFinding> recorded = new HashMap<>();
        for (SampleClinicalFinding finding : existing) {
            recorded.putIfAbsent(key(finding.getDictionaryId(), finding.getCode(), finding.getCodeSystem(),
                    finding.getDisplayText()), finding);
        }
        Set<Integer> requested = selections.stream().filter(Objects::nonNull).map(s -> parseId(s.getDictionaryId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Integer, Entry> entries = byId(dao.entries(CATEGORY, requested, localeKey(locale)), Entry::dictionaryId);
        Map<Integer, List<Code>> codes = codesOf(entries.keySet());

        Set<String> kept = new HashSet<>();
        Set<Long> keptIds = new HashSet<>();
        int sortOrder = 0;
        for (ClinicalFindingSelection selection : selections) {
            Resolved resolved = selection == null ? null : resolve(selection, entries, codes);
            if (resolved == null) {
                continue;
            }
            String key = key(resolved.dictionaryId(), resolved.code(), resolved.system(), resolved.display());
            if (!kept.add(key)) {
                continue;
            }
            SampleClinicalFinding finding = recorded.get(key);
            if (finding == null) {
                finding = new SampleClinicalFinding();
                finding.setSampleId(id);
                finding.setDictionaryId(resolved.dictionaryId());
                finding.setCode(resolved.code());
                finding.setCodeSystem(resolved.system());
                finding.setDisplayText(resolved.display());
                finding.setSortOrder(sortOrder);
                finding.setCreated(new Timestamp(System.currentTimeMillis()));
                finding.setSysUserId(sysUserId);
                dao.insert(finding);
            } else if (finding.getSortOrder() != sortOrder) {
                finding.setSortOrder(sortOrder);
                finding.setSysUserId(sysUserId);
                dao.update(finding);
            }
            keptIds.add(finding.getId());
            sortOrder++;
        }
        for (SampleClinicalFinding finding : existing) {
            if (!keptIds.contains(finding.getId())) {
                dao.delete(finding);
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClinicalFindingSelection> fromReasons(List<CodeableConcept> reasons, Locale locale) {
        List<ClinicalFindingSelection> findings = new ArrayList<>();
        if (reasons == null) {
            return findings;
        }
        Set<String> keys = new HashSet<>();
        for (CodeableConcept reason : reasons) {
            ClinicalFindingSelection finding = reason == null ? null : fromReason(reason, locale);
            if (finding != null && keys.add(key(parseId(finding.getDictionaryId()), finding.getCode(),
                    finding.getSystem(), finding.getDisplay()))) {
                findings.add(finding);
            }
        }
        return findings;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CodeableConcept> reasonsForSample(String sampleId) {
        return getForSample(sampleId).stream().map(finding -> {
            CodeableConcept reason = new CodeableConcept().setText(finding.getDisplay());
            String system = TerminologySystems.urlOf(finding.getSystem());
            if (finding.getCode() != null && system != null) {
                reason.addCoding(new Coding(system, finding.getCode(), finding.getDisplay()));
            }
            return reason;
        }).collect(Collectors.toList());
    }

    private ClinicalFindingSelection fromReason(CodeableConcept reason, Locale locale) {
        for (Coding coding : reason.getCoding()) {
            if (!coding.hasCode() || !coding.hasSystem()) {
                continue;
            }
            List<Integer> ids = dao.entriesWithCode(CATEGORY, sourcesOf(coding.getSystem()), coding.getCode());
            if (!ids.isEmpty()) {
                Entry entry = dao.entries(CATEGORY, List.of(ids.get(0)), localeKey(locale)).get(0);
                return new ClinicalFindingSelection(String.valueOf(entry.dictionaryId()), coding.getCode(),
                        coding.getSystem(), nameOf(entry));
            }
        }
        Coding coded = reason.getCoding().stream().filter(Coding::hasCode).findFirst().orElse(null);
        String display = firstText(reason.getText(), coded == null ? null : coded.getDisplay(),
                coded == null ? null : coded.getCode());
        if (display == null) {
            return null;
        }
        return new ClinicalFindingSelection(null, coded == null ? null : coded.getCode(),
                coded == null ? null : coded.getSystem(), display);
    }

    private Resolved resolve(ClinicalFindingSelection selection, Map<Integer, Entry> entries,
            Map<Integer, List<Code>> codes) {
        Integer dictionaryId = parseId(selection.getDictionaryId());
        Entry entry = dictionaryId == null ? null : entries.get(dictionaryId);
        if (entry != null) {
            List<Code> entryCodes = codes.getOrDefault(dictionaryId, List.of());
            Code code = entryCodes.stream()
                    .filter(c -> c.code().equals(selection.getCode()) && (selection.getSystem() == null
                            || selection.getSystem().equals(TerminologySystems.systemOf(c.source()))))
                    .findFirst().orElseGet(() -> preferred(entryCodes));
            return new Resolved(dictionaryId, code == null ? null : code.code(),
                    code == null ? null : TerminologySystems.systemOf(code.source()), clip(nameOf(entry)));
        }
        String code = trimToNull(selection.getCode());
        String system = code == null ? null : trimToNull(selection.getSystem());
        if ((code != null && code.length() > MAX_CODE) || (system != null && system.length() > MAX_SYSTEM)) {
            code = null;
            system = null;
        }
        String display = firstText(selection.getDisplay(), code);
        return display == null ? null : new Resolved(null, code, system, clip(display));
    }

    private ClinicalFindingMatch toMatch(Candidate candidate, Map<Integer, List<Code>> codes) {
        Integer id = candidate.entry().dictionaryId();
        String code;
        String system;
        if ("CODE".equals(candidate.kind())) {
            code = candidate.term().term();
            system = TerminologySystems.systemOf(candidate.term().source());
        } else {
            Code preferred = preferred(codes.getOrDefault(id, List.of()));
            code = preferred == null ? null : preferred.code();
            system = preferred == null ? null : TerminologySystems.systemOf(preferred.source());
        }
        return new ClinicalFindingMatch(String.valueOf(id), candidate.name(), code, system, candidate.kind(),
                candidate.term().term(), candidate.seen(), candidate.entry().active());
    }

    /** SNOMED first, then a same-as code, then by source and code. */
    private static Code preferred(List<Code> codes) {
        return codes.stream()
                .min(Comparator.comparingInt((Code c) -> SNOMED.equalsIgnoreCase(c.source()) ? 0 : 1)
                        .thenComparingInt(c -> c.relationship() == null || SAME_AS.equals(c.relationship()) ? 0 : 1)
                        .thenComparing(c -> String.valueOf(c.source())).thenComparing(Code::code))
                .orElse(null);
    }

    private Map<Integer, List<Code>> codesOf(Collection<Integer> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return dao.codes(ids).stream().collect(Collectors.groupingBy(Code::dictionaryId));
    }

    /**
     * 0 for the whole text, 1 for a term that starts with it, 2 when each word
     * starts a word of the term, 3 for anywhere.
     */
    private static int band(String query, List<String> words, String term) {
        String folded = fold(term);
        if (folded.equals(query)) {
            return 0;
        }
        if (folded.startsWith(query)) {
            return 1;
        }
        String spaced = " " + folded;
        return words.stream().allMatch(w -> spaced.contains(" " + w)) ? 2 : 3;
    }

    private static int termOrder(Candidate candidate) {
        int kind = switch (candidate.kind()) {
        case "NAME" -> 0;
        case "SYNONYM" -> 1;
        default -> 2;
        };
        return candidate.band() * 3 + kind;
    }

    /**
     * The text's words in lower case, split at punctuation and spaces, with their
     * accents and vowel signs kept: the search folds accents the same way on the
     * words and the stored names, so a name written with marks finds itself.
     */
    static List<String> words(String text) {
        String canonical = text == null ? "" : canonical(text);
        if (canonical.isEmpty()) {
            return List.of();
        }
        return new ArrayList<>(new LinkedHashSet<>(Arrays.asList(canonical.split(" ")))).stream()
                .filter(word -> LETTER_OR_DIGIT.matcher(word).find()).limit(MAX_WORDS).collect(Collectors.toList());
    }

    /** The text in lower case with punctuation folded to single spaces. */
    private static String canonical(String text) {
        String lower = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return NOT_WORD.matcher(lower).replaceAll(" ").trim();
    }

    /**
     * The text with accents and vowel signs also folded away, to rank the terms the
     * search found against the words on equal terms.
     */
    private static String fold(String text) {
        String stripped = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        return canonical(stripped);
    }

    private static String key(Integer dictionaryId, String code, String system, String display) {
        if (dictionaryId != null) {
            return "D" + dictionaryId;
        }
        if (code != null) {
            return "C" + system + "|" + code;
        }
        return "T" + canonical(display == null ? "" : display);
    }

    private static Set<String> sourcesOf(String system) {
        Set<String> sources = new HashSet<>();
        sources.add(system);
        String source = TerminologySystems.sourceOf(system);
        if (source != null) {
            sources.add(source);
        }
        return sources;
    }

    private static String nameOf(Entry entry) {
        return entry.localName() == null || entry.localName().isBlank() ? entry.name() : entry.localName();
    }

    private static Timestamp seenSince() {
        return Timestamp.valueOf(LocalDateTime.now().minusMonths(SEEN_MONTHS));
    }

    private static String localeKey(Locale locale) {
        return locale == null ? Locale.ENGLISH.toString() : locale.toString();
    }

    private static Integer parseId(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(id.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String firstText(String... texts) {
        for (String text : texts) {
            String trimmed = trimToNull(text);
            if (trimmed != null) {
                return trimmed;
            }
        }
        return null;
    }

    private static String trimToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static String clip(String text) {
        return text.length() <= MAX_DISPLAY ? text : text.substring(0, MAX_DISPLAY);
    }

    private static <K, V> Map<K, V> byId(List<V> values, Function<V, K> id) {
        Map<K, V> map = new HashMap<>();
        values.forEach(v -> map.putIfAbsent(id.apply(v), v));
        return map;
    }
}
