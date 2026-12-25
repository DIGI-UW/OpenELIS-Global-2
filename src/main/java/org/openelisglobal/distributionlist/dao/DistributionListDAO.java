package org.openelisglobal.distributionlist.dao;

import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.distributionlist.valueholder.DistributionList;

public interface DistributionListDAO extends BaseDAO<DistributionList, String> {

    /** Every list, active or not, ordered by name for display. */
    List<DistributionList> getAllOrderedByName();

    /** The list with this name, ignoring case, or null. */
    DistributionList getByNameIgnoreCase(String name);
}
