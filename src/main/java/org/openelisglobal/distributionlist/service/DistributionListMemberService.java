package org.openelisglobal.distributionlist.service;

import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;

public interface DistributionListMemberService extends BaseObjectService<DistributionListMember, String> {

    /** The list's members, active or not, ordered by name. */
    List<DistributionListMember> getByListId(String listId);
}
