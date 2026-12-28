package org.openelisglobal.distributionlist.service;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;

public interface DistributionListService extends BaseObjectService<DistributionList, String> {

    /** Every list, active or not, with its counts and uses, ordered by name. */
    List<DistributionListSummary> getSummaries();

    /** One list with its counts and uses, or null when there is none. */
    DistributionListSummary getSummary(String listId);

    /** The list with this name, ignoring case, or null. */
    DistributionList getByNameIgnoreCase(String name);

    /**
     * The people an alert to these lists reaches: the active members of the active
     * lists among them.
     */
    List<DistributionListMember> getActiveRecipients(Collection<String> listIds);
}
