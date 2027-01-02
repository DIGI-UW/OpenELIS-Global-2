package org.openelisglobal.analyzer.dao;

import java.util.Collection;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.analyzer.valueholder.AnalyzerRequiredCheck;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerRequiredCheckDAOImpl extends BaseDAOImpl<AnalyzerRequiredCheck, String>
        implements AnalyzerRequiredCheckDAO {

    public AnalyzerRequiredCheckDAOImpl() {
        super(AnalyzerRequiredCheck.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerRequiredCheck> findChecks(Collection<String> analyzerIds, boolean includeInactive) {
        boolean scoped = analyzerIds != null && !analyzerIds.isEmpty();
        StringBuilder hql = new StringBuilder("SELECT c FROM AnalyzerRequiredCheck c WHERE 1 = 1");
        if (scoped) {
            hql.append(" AND c.analyzerId IN (:analyzerIds)");
        }
        if (!includeInactive) {
            hql.append(" AND c.active = true");
        }
        hql.append(" ORDER BY c.id");
        Query<AnalyzerRequiredCheck> query = entityManager.unwrap(Session.class).createQuery(hql.toString(),
                AnalyzerRequiredCheck.class);
        if (scoped) {
            query.setParameterList("analyzerIds", analyzerIds);
        }
        return query.getResultList();
    }
}
