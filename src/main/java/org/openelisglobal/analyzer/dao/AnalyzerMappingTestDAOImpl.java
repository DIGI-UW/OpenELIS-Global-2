package org.openelisglobal.analyzer.dao;

import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.analyzer.service.AnalyzerTestCoverage;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingState;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingTest;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingTestPK;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerMappingTestDAOImpl extends BaseDAOImpl<AnalyzerMappingTest, AnalyzerMappingTestPK>
        implements AnalyzerMappingTestDAO {

    public AnalyzerMappingTestDAOImpl() {
        super(AnalyzerMappingTest.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerMappingTest> findByMappingId(String mappingId) {
        String hql = "FROM AnalyzerMappingTest t WHERE t.mapping.id = :mappingId " + "ORDER BY t.id.sourceRowKey";
        Query<AnalyzerMappingTest> query = entityManager.unwrap(Session.class).createQuery(hql,
                AnalyzerMappingTest.class);
        query.setParameter("mappingId", mappingId);
        return query.getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerMappingTest> findNumberWithCallRecordsInForce(String testId) {
        String hql = "SELECT t FROM AnalyzerMappingTest t, Analyzer a WHERE a.mapping = t.mapping"
                + " AND t.testId = :testId AND t.callComponentId IS NOT NULL AND t.mappingState = :bound";
        return entityManager.unwrap(Session.class).createQuery(hql, AnalyzerMappingTest.class)
                .setParameter("testId", testId).setParameter("bound", AnalyzerMappingState.BOUND).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerTestCoverage> findCoverageByAnalyzerId(String analyzerId) {
        return findCoverage("a.id = :id", analyzerId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerTestCoverage> findCoverageByTestId(String testId) {
        return findCoverage("t.testId = :id", testId);
    }

    /**
     * Whether an assay is on is kept on its main record only, as the import reads
     * it.
     */
    private List<AnalyzerTestCoverage> findCoverage(String condition, String id) {
        String hql = "SELECT new org.openelisglobal.analyzer.service.AnalyzerTestCoverage(a.id, a.status, a.name,"
                + " m.model, t.testId, CASE WHEN main.enabled = false THEN false ELSE true END)"
                + " FROM Analyzer a JOIN a.mapping m JOIN AnalyzerMappingTest t ON t.mapping = m"
                + " LEFT JOIN AnalyzerMappingTest main ON main.mapping = m"
                + " AND main.id.sourceRowKey = t.id.sourceRowKey AND main.id.subIdentity = ''"
                + " WHERE t.mappingState = :bound AND " + condition
                + " AND EXISTS (SELECT 1 FROM AnalyzerMappingConfirmation c WHERE c.mapping = m"
                + " AND c.auditEventId IS NOT NULL)";
        return entityManager.unwrap(Session.class).createQuery(hql, AnalyzerTestCoverage.class).setParameter("id", id)
                .setParameter("bound", AnalyzerMappingState.BOUND).getResultList();
    }
}
