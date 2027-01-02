package org.openelisglobal.analyzer.dao;

import java.util.List;
import org.hibernate.Session;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceStatusChange;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerServiceStatusChangeDAOImpl extends BaseDAOImpl<AnalyzerServiceStatusChange, String>
        implements AnalyzerServiceStatusChangeDAO {

    public AnalyzerServiceStatusChangeDAOImpl() {
        super(AnalyzerServiceStatusChange.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerServiceStatusChange> findLatestPerAnalyzer() {
        return entityManager.unwrap(Session.class)
                .createQuery(
                        "SELECT c FROM AnalyzerServiceStatusChange c WHERE c.id = (SELECT max(d.id) FROM"
                                + " AnalyzerServiceStatusChange d WHERE d.analyzerId = c.analyzerId)",
                        AnalyzerServiceStatusChange.class)
                .getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerServiceStatusChange> findByAnalyzer(String analyzerId) {
        return entityManager.unwrap(Session.class)
                .createQuery("SELECT c FROM AnalyzerServiceStatusChange c WHERE c.analyzerId = :analyzerId"
                        + " ORDER BY c.id DESC", AnalyzerServiceStatusChange.class)
                .setParameter("analyzerId", analyzerId).getResultList();
    }
}
