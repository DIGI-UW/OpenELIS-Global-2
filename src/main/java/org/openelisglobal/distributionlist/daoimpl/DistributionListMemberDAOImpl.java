package org.openelisglobal.distributionlist.daoimpl;

import java.util.Collection;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.distributionlist.dao.DistributionListMemberDAO;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class DistributionListMemberDAOImpl extends BaseDAOImpl<DistributionListMember, String>
        implements DistributionListMemberDAO {

    public DistributionListMemberDAOImpl() {
        super(DistributionListMember.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistributionListMember> getByListId(String listId) {
        String hql = "from DistributionListMember m where m.listId = :listId order by lower(m.name), m.id";
        Query<DistributionListMember> query = entityManager.unwrap(Session.class).createQuery(hql,
                DistributionListMember.class);
        query.setParameter("listId", listId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistributionListMember> getByListIds(Collection<String> listIds) {
        if (listIds == null || listIds.isEmpty()) {
            return List.of();
        }
        String hql = "from DistributionListMember m where m.listId in (:listIds) order by lower(m.name), m.id";
        Query<DistributionListMember> query = entityManager.unwrap(Session.class).createQuery(hql,
                DistributionListMember.class);
        query.setParameterList("listIds", listIds);
        return query.list();
    }
}
