package org.openelisglobal.distributionlist.daoimpl;

import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.distributionlist.dao.DistributionListDAO;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class DistributionListDAOImpl extends BaseDAOImpl<DistributionList, String> implements DistributionListDAO {

    public DistributionListDAOImpl() {
        super(DistributionList.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistributionList> getAllOrderedByName() {
        String hql = "from DistributionList l order by lower(l.name), l.id";
        return entityManager.unwrap(Session.class).createQuery(hql, DistributionList.class).list();
    }

    @Override
    @Transactional(readOnly = true)
    public DistributionList getByNameIgnoreCase(String name) {
        String hql = "from DistributionList l where lower(l.name) = lower(:name)";
        Query<DistributionList> query = entityManager.unwrap(Session.class).createQuery(hql, DistributionList.class);
        query.setParameter("name", name);
        query.setMaxResults(1);
        return query.uniqueResult();
    }
}
