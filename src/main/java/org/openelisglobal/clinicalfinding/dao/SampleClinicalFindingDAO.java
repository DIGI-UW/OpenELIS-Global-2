package org.openelisglobal.clinicalfinding.dao;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.openelisglobal.clinicalfinding.valueholder.SampleClinicalFinding;
import org.openelisglobal.common.dao.BaseDAO;

public interface SampleClinicalFindingDAO extends BaseDAO<SampleClinicalFinding, Long> {

    /** One name, synonym or code of a clinical findings list entry. */
    record Term(Integer dictionaryId, String kind, String term, String source) {
    }

    /** A clinical findings list entry, with its name in one language. */
    record Entry(Integer dictionaryId, String name, String localName, boolean active) {
    }

    /** A code a clinical findings list entry carries. */
    record Code(Integer dictionaryId, String source, String code, String relationship) {
    }

    /** The findings recorded on an order, in the order they were picked. */
    List<SampleClinicalFinding> findBySampleId(Integer sampleId);

    /**
     * Every name (in any language), synonym and code of the entries in the category
     * whose text, with case, accents and punctuation ignored, contains each of the
     * words.
     */
    List<Term> matchingTerms(String category, List<String> words, boolean includeInactive);

    /** The entries of the category with the given ids, named in the locale. */
    List<Entry> entries(String category, Collection<Integer> dictionaryIds, String locale);

    /** The active codes of the entries. */
    List<Code> codes(Collection<Integer> dictionaryIds);

    /**
     * The entries of the category that carry the code in the source, active first.
     */
    List<Integer> entriesWithCode(String category, Collection<String> sources, String code);

    /**
     * How many order findings name each entry of the category since the time; an
     * entry never named is left out.
     */
    Map<Integer, Long> timesRecordedSince(String category, Timestamp since);
}
