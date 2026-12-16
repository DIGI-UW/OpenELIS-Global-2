package org.openelisglobal.esig.daoimpl;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import org.hibernate.HibernateException;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.esig.dao.ElectronicSignatureDAO;
import org.openelisglobal.esig.valueholder.ElectronicSignature;
import org.openelisglobal.esig.valueholder.EsigFirstUseCertification;
import org.openelisglobal.esig.valueholder.SignatureMeaning;
import org.springframework.stereotype.Component;
// @Transactional belongs on service methods only (constitution rule)

/**
 * Data access implementation for electronic signatures and first-use
 * certifications.
 */
@Component
public class ElectronicSignatureDAOImpl extends BaseDAOImpl<ElectronicSignature, Long>
        implements ElectronicSignatureDAO {

    public ElectronicSignatureDAOImpl() {
        super(ElectronicSignature.class);
    }

    // ========================
    // Signature Queries
    // ========================

    @Override

    public List<ElectronicSignature> getSignaturesByRecord(String recordType, Long recordId)
            throws LIMSRuntimeException {
        try {
            String sql = "FROM ElectronicSignature e WHERE e.recordType = :recordType "
                    + "AND e.recordId = :recordId ORDER BY e.signedAt ASC";
            Query<ElectronicSignature> query = entityManager.unwrap(Session.class).createQuery(sql,
                    ElectronicSignature.class);
            query.setParameter("recordType", recordType);
            query.setParameter("recordId", recordId);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getSignaturesByRecord()", e);
        }
    }

    @Override
    public List<ElectronicSignature> getSignaturesOnResult(Collection<String> recordTypes, Long analysisId)
            throws LIMSRuntimeException {
        try {
            String sql = "FROM ElectronicSignature e WHERE e.recordType IN (:recordTypes) AND ((e.recordId = :recordId"
                    + " AND " + RECORDED_NO_RESULTS + ") OR e.id IN (SELECT r.electronicSignatureId"
                    + " FROM ElectronicSignatureResult r WHERE r.analysisId = :analysisId)) ORDER BY e.signedAt ASC";
            Query<ElectronicSignature> query = entityManager.unwrap(Session.class).createQuery(sql,
                    ElectronicSignature.class);
            query.setParameterList("recordTypes", recordTypes);
            query.setParameter("recordId", analysisId);
            query.setParameter("analysisId",
                    analysisId != null && analysisId > 0 && analysisId <= Integer.MAX_VALUE ? analysisId.intValue()
                            : -1);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getSignaturesOnResult()", e);
        }
    }

    @Override

    public List<ElectronicSignature> getSignaturesBySigner(Long signerId) throws LIMSRuntimeException {
        try {
            String sql = "FROM ElectronicSignature e WHERE e.signerId = :signerId " + "ORDER BY e.signedAt DESC";
            Query<ElectronicSignature> query = entityManager.unwrap(Session.class).createQuery(sql,
                    ElectronicSignature.class);
            query.setParameter("signerId", signerId);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getSignaturesBySigner()", e);
        }
    }

    @Override

    public List<ElectronicSignature> getSignaturesInDateRange(Timestamp startDate, Timestamp endDate)
            throws LIMSRuntimeException {
        try {
            String sql = "FROM ElectronicSignature e WHERE e.signedAt BETWEEN :startDate AND :endDate "
                    + "ORDER BY e.signedAt DESC";
            Query<ElectronicSignature> query = entityManager.unwrap(Session.class).createQuery(sql,
                    ElectronicSignature.class);
            query.setParameter("startDate", startDate);
            query.setParameter("endDate", endDate);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getSignaturesInDateRange()", e);
        }
    }

    @Override
    public long countSignaturesInDateRange(Timestamp startDate, Timestamp endDate) throws LIMSRuntimeException {
        try {
            String sql = "SELECT count(*) FROM ElectronicSignature e WHERE e.signedAt BETWEEN :startDate AND"
                    + " :endDate";
            Query<Long> query = entityManager.unwrap(Session.class).createQuery(sql, Long.class);
            query.setParameter("startDate", startDate);
            query.setParameter("endDate", endDate);
            return query.uniqueResult();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in countSignaturesInDateRange()", e);
        }
    }

    @Override

    public List<ElectronicSignature> getSignaturesByMeaning(SignatureMeaning meaning) throws LIMSRuntimeException {
        try {
            return entityManager.unwrap(Session.class)
                    .createQuery("FROM ElectronicSignature e WHERE e.signatureMeaning = :meaning "
                            + "ORDER BY e.signedAt DESC", ElectronicSignature.class)
                    .setParameter("meaning", meaning).list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getSignaturesByMeaning()", e);
        }
    }

    private static final String FOLDED = "function('unaccent', lower(coalesce(%s, '')))";

    /**
     * The typed text as a LIKE pattern over folded columns: lower case, accents
     * removed, LIKE wildcards escaped; null when nothing was typed.
     */
    private static String textPattern(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String folded = java.text.Normalizer
                .normalize(text.trim().toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return "%" + folded.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    /**
     * The signature recorded no released results, so its record names what it was
     * given on; a batch that recorded results is known by those alone, as it may
     * have skipped its record (released elsewhere first).
     */
    private static final String RECORDED_NO_RESULTS = "NOT EXISTS (SELECT r0.id FROM ElectronicSignatureResult r0"
            + " WHERE r0.electronicSignatureId = e.id)";

    /**
     * A signature on results whose lab number or test name, in any language, holds
     * the text: the result record_id names (unless the signature recorded the
     * results it released), looked up by its key, or a result signed off or
     * recorded as released under the signature (the rest of a batch).
     */
    private static final String COVERS_A_MATCHING_RESULT = "(e.recordType IN ('RESULT', 'ANALYSIS',"
            + " 'VALIDATION', 'VALIDATION_BATCH') AND ((" + RECORDED_NO_RESULTS
            + " AND EXISTS (SELECT a.id FROM Analysis a WHERE a.id = e.recordId AND " + resultMatches("a")
            + ")) OR e.id IN (SELECT so.electronicSignatureId FROM AnalysisReviewSignOff so,"
            + " Analysis sa WHERE sa.id = so.analysisId AND " + resultMatches("sa") + ")"
            + " OR e.id IN (SELECT rr.electronicSignatureId FROM ElectronicSignatureResult rr,"
            + " Analysis ra WHERE ra.id = rr.analysisId AND " + resultMatches("ra") + ")))";

    private static String resultMatches(String analysis) {
        return "(" + String.format(FOLDED, analysis + ".sampleItem.sample.accessionNumber") + " LIKE :text ESCAPE '!'"
                + " OR " + analysis + ".test.id IN (SELECT t.id FROM Test t, LocalizationValue lv"
                + " WHERE lv.localization.id = t.localizedTestName.id AND " + String.format(FOLDED, "lv.value")
                + " LIKE :text ESCAPE '!'))";
    }

    private String buildSearchWhereClause(Long signerId, SignatureMeaning meaning, String recordType, String text,
            Collection<String> typesNamed) {
        StringBuilder where = new StringBuilder(buildSearchWhereClause(signerId, meaning, recordType));
        if (textPattern(text) != null) {
            where.append(" AND (").append(String.format(FOLDED, "e.signerNamePrinted")).append(" LIKE :text ESCAPE '!'")
                    .append(" OR ").append(String.format(FOLDED, "e.rejectionReason")).append(" LIKE :text ESCAPE '!'")
                    .append(" OR ").append(String.format(FOLDED, "e.recordType")).append(" LIKE :text ESCAPE '!'")
                    .append(" OR str(e.recordId) LIKE :text ESCAPE '!'");
            if (namesTypes(typesNamed)) {
                where.append(" OR e.recordType IN (:typesNamed)");
            }
            where.append(" OR ").append(COVERS_A_MATCHING_RESULT).append(")");
        }
        return where.toString();
    }

    private static boolean namesTypes(Collection<String> typesNamed) {
        return typesNamed != null && !typesNamed.isEmpty();
    }

    private void setSearchParameters(Query<?> query, Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, String text, Collection<String> typesNamed) {
        setSearchParameters(query, startDate, endDate, signerId, meaning, recordType);
        if (textPattern(text) != null) {
            query.setParameter("text", textPattern(text));
            if (namesTypes(typesNamed)) {
                query.setParameterList("typesNamed", typesNamed);
            }
        }
    }

    private String buildSearchWhereClause(Long signerId, SignatureMeaning meaning, String recordType) {
        StringBuilder where = new StringBuilder("WHERE e.signedAt BETWEEN :startDate AND :endDate");
        if (signerId != null) {
            where.append(" AND e.signerId = :signerId");
        }
        if (meaning != null) {
            where.append(" AND e.signatureMeaning = :meaning");
        }
        if (recordType != null) {
            where.append(" AND e.recordType = :recordType");
        }
        return where.toString();
    }

    private void setSearchParameters(Query<?> query, Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType) {
        query.setParameter("startDate", startDate);
        query.setParameter("endDate", endDate);
        if (signerId != null) {
            query.setParameter("signerId", signerId);
        }
        if (meaning != null) {
            query.setParameter("meaning", meaning);
        }
        if (recordType != null) {
            query.setParameter("recordType", recordType);
        }
    }

    @Override
    public List<ElectronicSignature> searchSignatures(Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, int page, int pageSize) throws LIMSRuntimeException {
        return searchSignatures(startDate, endDate, signerId, meaning, recordType, null, null, page, pageSize);
    }

    @Override
    public List<ElectronicSignature> searchSignatures(Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, String text, Collection<String> typesNamed, int page,
            int pageSize) throws LIMSRuntimeException {
        try {
            String sql = "FROM ElectronicSignature e "
                    + buildSearchWhereClause(signerId, meaning, recordType, text, typesNamed)
                    + " ORDER BY e.signedAt DESC";
            Query<ElectronicSignature> query = entityManager.unwrap(Session.class).createQuery(sql,
                    ElectronicSignature.class);
            setSearchParameters(query, startDate, endDate, signerId, meaning, recordType, text, typesNamed);
            query.setFirstResult(page * pageSize);
            query.setMaxResults(pageSize);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in searchSignatures()", e);
        }
    }

    @Override
    public long countSearchSignatures(Timestamp startDate, Timestamp endDate, Long signerId, SignatureMeaning meaning,
            String recordType) throws LIMSRuntimeException {
        return countSearchSignatures(startDate, endDate, signerId, meaning, recordType, null, null);
    }

    @Override
    public long countSearchSignatures(Timestamp startDate, Timestamp endDate, Long signerId, SignatureMeaning meaning,
            String recordType, String text, Collection<String> typesNamed) throws LIMSRuntimeException {
        try {
            String sql = "SELECT count(*) FROM ElectronicSignature e "
                    + buildSearchWhereClause(signerId, meaning, recordType, text, typesNamed);
            Query<Long> query = entityManager.unwrap(Session.class).createQuery(sql, Long.class);
            setSearchParameters(query, startDate, endDate, signerId, meaning, recordType, text, typesNamed);
            return query.uniqueResult();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in countSearchSignatures()", e);
        }
    }

    // ========================
    // First-Use Certification
    // ========================

    @Override

    public boolean isUserCertified(Long userId) throws LIMSRuntimeException {
        try {
            String sql = "SELECT COUNT(c) FROM EsigFirstUseCertification c WHERE c.userId = :userId";
            Query<Long> query = entityManager.unwrap(Session.class).createQuery(sql, Long.class);
            query.setParameter("userId", userId);
            Long count = query.uniqueResult();
            return count != null && count > 0;
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in isUserCertified()", e);
        }
    }

    @Override

    public EsigFirstUseCertification getCertificationByUserId(Long userId) throws LIMSRuntimeException {
        try {
            String sql = "FROM EsigFirstUseCertification c WHERE c.userId = :userId";
            Query<EsigFirstUseCertification> query = entityManager.unwrap(Session.class).createQuery(sql,
                    EsigFirstUseCertification.class);
            query.setParameter("userId", userId);
            return query.uniqueResult();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getCertificationByUserId()", e);
        }
    }

    @Override
    public Long insertCertification(EsigFirstUseCertification certification) throws LIMSRuntimeException {
        try {
            entityManager.persist(certification);
            entityManager.flush();
            return certification.getId();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in insertCertification()", e);
        }
    }

    @Override
    public void deleteCertification(EsigFirstUseCertification certification) throws LIMSRuntimeException {
        try {
            EsigFirstUseCertification managed = entityManager.merge(certification);
            entityManager.remove(managed);
            entityManager.flush();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in deleteCertification()", e);
        }
    }

    @Override

    public List<EsigFirstUseCertification> getAllCertifications() throws LIMSRuntimeException {
        try {
            String sql = "FROM EsigFirstUseCertification c ORDER BY c.certifiedAt DESC";
            Query<EsigFirstUseCertification> query = entityManager.unwrap(Session.class).createQuery(sql,
                    EsigFirstUseCertification.class);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in getAllCertifications()", e);
        }
    }
}
