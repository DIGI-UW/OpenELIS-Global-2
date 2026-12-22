package org.openelisglobal.clinicalfinding.daoimpl;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hibernate.query.NativeQuery;
import org.openelisglobal.clinicalfinding.dao.SampleClinicalFindingDAO;
import org.openelisglobal.clinicalfinding.valueholder.SampleClinicalFinding;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class SampleClinicalFindingDAOImpl extends BaseDAOImpl<SampleClinicalFinding, Long>
        implements SampleClinicalFindingDAO {

    /** Ids per IN list, well under the driver's bind parameter limit. */
    private static final int CHUNK = 1000;

    private static final String CATEGORY_ENTRIES = "SELECT d.id, d.dict_entry, d.name_localization_id, d.is_active"
            + " FROM clinlims.dictionary d JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
            + " WHERE c.name = :category";

    public SampleClinicalFindingDAOImpl() {
        super(SampleClinicalFinding.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SampleClinicalFinding> findBySampleId(Integer sampleId) {
        return entityManager
                .createQuery("FROM SampleClinicalFinding f WHERE f.sampleId = :sampleId ORDER BY f.sortOrder, f.id",
                        SampleClinicalFinding.class)
                .setParameter("sampleId", sampleId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<Term> matchingTerms(String category, List<String> words, boolean includeInactive) {
        if (words.isEmpty()) {
            return List.of();
        }
        String entries = CATEGORY_ENTRIES + (includeInactive ? "" : " AND d.is_active = 'Y'");
        StringBuilder sql = new StringBuilder("WITH entry AS (").append(entries).append("), term AS (")
                .append(" SELECT e.id AS dictionary_id, 'NAME' AS kind, e.dict_entry AS term,")
                .append(" CAST(NULL AS VARCHAR) AS source FROM entry e")
                .append(" UNION ALL SELECT e.id, 'LOCALE', lv.value, lv.locale FROM entry e")
                .append(" JOIN clinlims.localization_value lv ON lv.localization_id = e.name_localization_id")
                .append(" UNION ALL SELECT e.id, 'CODE', m.code, m.source FROM entry e")
                .append(" JOIN clinlims.dictionary_terminology_mapping m ON m.dictionary_id = e.id")
                .append(" AND m.is_active = 'Y'")
                .append(" UNION ALL SELECT e.id, 'SYNONYM', m.display_name, m.source FROM entry e")
                .append(" JOIN clinlims.dictionary_terminology_mapping m ON m.dictionary_id = e.id")
                .append(" AND m.is_active = 'Y' WHERE m.display_name IS NOT NULL),").append(" folded AS (SELECT t.*, ")
                .append(folded("t.term")).append(" AS text FROM term t WHERE t.term IS NOT NULL)")
                .append(" SELECT f.dictionary_id, f.kind, f.term, f.source FROM folded f WHERE TRUE");
        for (int i = 0; i < words.size(); i++) {
            sql.append(" AND f.text LIKE '%' || ").append(folded("CAST(:w" + i + " AS VARCHAR)")).append(" || '%'");
        }
        NativeQuery<Object[]> query = entityManager.createNativeQuery(sql.toString()).unwrap(NativeQuery.class);
        query.setParameter("category", category);
        for (int i = 0; i < words.size(); i++) {
            query.setParameter("w" + i, words.get(i));
        }
        return query.getResultList().stream()
                .map(row -> new Term(id(row[0]), (String) row[1], (String) row[2], (String) row[3]))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<Entry> entries(String category, Collection<Integer> dictionaryIds, String locale) {
        String language = locale.contains("_") ? locale.substring(0, locale.indexOf('_')) : locale;
        String sql = "SELECT e.id, e.dict_entry, (SELECT lv.value FROM clinlims.localization_value lv"
                + " WHERE lv.localization_id = e.name_localization_id AND lv.locale IN (:locale, :language)"
                + " ORDER BY CASE WHEN lv.locale = :locale THEN 0 ELSE 1 END LIMIT 1), e.is_active" + " FROM ("
                + CATEGORY_ENTRIES + " AND d.id IN (:ids)) e";
        return inChunks(dictionaryIds, ids -> {
            List<Object[]> rows = entityManager.createNativeQuery(sql).setParameter("category", category)
                    .setParameter("ids", ids).setParameter("locale", locale).setParameter("language", language)
                    .getResultList();
            return rows.stream().map(
                    row -> new Entry(id(row[0]), (String) row[1], (String) row[2], "Y".equals(String.valueOf(row[3]))))
                    .collect(Collectors.toList());
        });
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<Code> codes(Collection<Integer> dictionaryIds) {
        return inChunks(dictionaryIds, ids -> {
            List<Object[]> rows = entityManager.createNativeQuery(
                    "SELECT m.dictionary_id, m.source, m.code, m.relationship FROM clinlims.dictionary_terminology_mapping m"
                            + " WHERE m.dictionary_id IN (:ids) AND m.is_active = 'Y'"
                            + " ORDER BY m.dictionary_id, m.source, m.code")
                    .setParameter("ids", ids).getResultList();
            return rows.stream().map(row -> new Code(id(row[0]), (String) row[1], (String) row[2], (String) row[3]))
                    .collect(Collectors.toList());
        });
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<Integer> entriesWithCode(String category, Collection<String> sources, String code) {
        if (sources.isEmpty()) {
            return List.of();
        }
        List<Object> rows = entityManager.createNativeQuery("SELECT d.id FROM clinlims.dictionary d"
                + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
                + " JOIN clinlims.dictionary_terminology_mapping m ON m.dictionary_id = d.id AND m.is_active = 'Y'"
                + " WHERE c.name = :category AND upper(m.source) IN (:sources) AND m.code = :code"
                + " ORDER BY CASE WHEN d.is_active = 'Y' THEN 0 ELSE 1 END, d.id").setParameter("category", category)
                .setParameter("sources", sources.stream().map(String::toUpperCase).collect(Collectors.toList()))
                .setParameter("code", code).getResultList();
        return rows.stream().map(SampleClinicalFindingDAOImpl::id).distinct().collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<Integer, Long> timesRecordedSince(String category, Timestamp since) {
        List<Object[]> rows = entityManager
                .createNativeQuery("SELECT f.dictionary_id, count(*) FROM clinlims.sample_clinical_finding f"
                        + " JOIN clinlims.dictionary d ON d.id = f.dictionary_id"
                        + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
                        + " WHERE c.name = :category AND f.created >= :since GROUP BY f.dictionary_id")
                .setParameter("category", category).setParameter("since", since).getResultList();
        Map<Integer, Long> counts = new HashMap<>();
        rows.forEach(row -> counts.put(id(row[0]), ((Number) row[1]).longValue()));
        return counts;
    }

    /**
     * The text with case, accents and punctuation folded away, as SQL. It folds the
     * stored terms and the searched words alike, so a word matches the term it was
     * typed from whatever marks they carry.
     */
    private static String folded(String expression) {
        return "trim(regexp_replace(lower(unaccent(normalize(" + expression + ", NFC))), '[^[:alnum:]]+', ' ', 'g'))";
    }

    private static <T> List<T> inChunks(Collection<Integer> ids, Function<List<Integer>, List<T>> query) {
        List<Integer> all = new ArrayList<>(ids);
        List<T> results = new ArrayList<>();
        for (int from = 0; from < all.size(); from += CHUNK) {
            results.addAll(query.apply(all.subList(from, Math.min(all.size(), from + CHUNK))));
        }
        return results;
    }

    private static Integer id(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }
}
