package org.openelisglobal.distributionlist.dao;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;

public interface DistributionListMemberDAO extends BaseDAO<DistributionListMember, String> {

    /** The list's members, active or not, ordered by name. */
    List<DistributionListMember> getByListId(String listId);

    /** The members of these lists, active or not. */
    List<DistributionListMember> getByListIds(Collection<String> listIds);
}
