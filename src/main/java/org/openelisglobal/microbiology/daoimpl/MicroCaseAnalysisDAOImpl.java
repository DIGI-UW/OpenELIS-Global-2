package org.openelisglobal.microbiology.daoimpl;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO;
import org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis;
import org.openelisglobal.microbiology.valueholder.MicroCaseRole;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroCaseAnalysisDAOImpl extends BaseDAOImpl<MicroCaseAnalysis, String> implements MicroCaseAnalysisDAO {

    public MicroCaseAnalysisDAOImpl() {
        super(MicroCaseAnalysis.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<org.openelisglobal.analysis.valueholder.Analysis> getIssuedAnalysesForSample(String sampleId) {
        return entityManager.createQuery("select a from Analysis a join fetch a.test join fetch a.sampleItem si "
                + "join fetch si.sample s left join fetch si.typeOfSample left join fetch a.testSection "
                + "where s.id=:sampleId and a.id in (select m.analysisId from MicroCaseAnalysis m "
                + "where m.cancelledAt is null and exists (select v.id from MicroReportVersion v where v.caseId=m.caseId and v.structuredContent is not null)) order by a.id",
                org.openelisglobal.analysis.valueholder.Analysis.class).setParameter("sampleId", sampleId)
                .getResultList();
    }

    @Override
    public List<org.openelisglobal.analysis.valueholder.Analysis> getAnalyses(String caseId) {
        return entityManager.unwrap(Session.class).createQuery(
                "select a from Analysis a join fetch a.test t join fetch a.sampleItem si join fetch si.sample s left join fetch si.typeOfSample left join fetch a.testSection where a.id in (select m.analysisId from MicroCaseAnalysis m where m.caseId = :id and m.cancelledAt is null) order by s.accessionNumber, si.sortOrder, length(si.externalId), si.externalId, t.sortOrder, t.description, a.startedDate",
                org.openelisglobal.analysis.valueholder.Analysis.class).setParameter("id", caseId).list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCaseAnalysis> getByCaseId(String caseId) {
        Query<MicroCaseAnalysis> query = entityManager.unwrap(Session.class).createQuery(
                "from MicroCaseAnalysis c where c.caseId = :caseId and c.cancelledAt is null order by c.analysisId",
                MicroCaseAnalysis.class);
        query.setParameter("caseId", caseId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public MicroCaseAnalysis getByCaseAndAnalysis(String caseId, String analysisId) {
        Query<MicroCaseAnalysis> query = entityManager.unwrap(Session.class).createQuery(
                "from MicroCaseAnalysis c where c.caseId = :caseId and c.analysisId = :analysisId and c.cancelledAt is null",
                MicroCaseAnalysis.class);
        query.setParameter("caseId", caseId);
        query.setParameter("analysisId", analysisId);
        return query.uniqueResultOptional().orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasOwnership(String analysisId) {
        return entityManager.unwrap(Session.class)
                .createQuery("select count(c.id) from MicroCaseAnalysis c where c.analysisId = :analysisId", Long.class)
                .setParameter("analysisId", analysisId).uniqueResult() > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public MicroCaseAnalysis getActiveByAnalysisId(String analysisId) {
        return entityManager.unwrap(Session.class)
                .createQuery("from MicroCaseAnalysis c where c.analysisId = :analysisId and c.cancelledAt is null",
                        MicroCaseAnalysis.class)
                .setParameter("analysisId", analysisId).uniqueResultOptional().orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> getCultureOrderCaseIds(Collection<String> analysisIds) {
        if (analysisIds.isEmpty())
            return new HashMap<>();
        return entityManager.unwrap(Session.class)
                .createQuery(
                        "select c.analysisId, c.caseId from MicroCaseAnalysis c where c.analysisId in (:ids)"
                                + " and c.cancelledAt is null and c.caseRole = :culture and c.cultureId is null",
                        Object[].class)
                .setParameterList("ids", analysisIds).setParameter("culture", MicroCaseRole.CULTURE).list().stream()
                .collect(Collectors.toMap(row -> (String) row[0], row -> (String) row[1]));
    }
}
