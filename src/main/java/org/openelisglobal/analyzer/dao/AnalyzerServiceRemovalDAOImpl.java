package org.openelisglobal.analyzer.dao;

import java.util.List;
import org.hibernate.Session;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceRemoval;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerServiceRemovalDAOImpl extends BaseDAOImpl<AnalyzerServiceRemoval, String>
        implements AnalyzerServiceRemovalDAO {

    public AnalyzerServiceRemovalDAOImpl() {
        super(AnalyzerServiceRemoval.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerServiceRemoval> findOpen() {
        return entityManager.unwrap(Session.class)
                .createQuery("SELECT r FROM AnalyzerServiceRemoval r WHERE r.returnedAt IS NULL ORDER BY r.id",
                        AnalyzerServiceRemoval.class)
                .getResultList();
    }
}
