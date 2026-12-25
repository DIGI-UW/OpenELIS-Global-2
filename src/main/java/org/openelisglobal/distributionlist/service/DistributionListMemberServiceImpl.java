package org.openelisglobal.distributionlist.service;

import java.util.List;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.distributionlist.dao.DistributionListMemberDAO;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DistributionListMemberServiceImpl extends AuditableBaseObjectServiceImpl<DistributionListMember, String>
        implements DistributionListMemberService {

    @Autowired
    protected DistributionListMemberDAO baseObjectDAO;

    DistributionListMemberServiceImpl() {
        super(DistributionListMember.class);
    }

    @Override
    protected DistributionListMemberDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DistributionListMember> getByListId(String listId) {
        return baseObjectDAO.getByListId(listId);
    }
}
