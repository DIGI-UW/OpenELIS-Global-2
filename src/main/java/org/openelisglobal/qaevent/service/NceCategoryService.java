package org.openelisglobal.qaevent.service;

import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.qaevent.valueholder.NceCategory;

public interface NceCategoryService extends BaseObjectService<NceCategory, Integer> {
    List<NceCategory> getAllNceCategories();

    List<IdValuePair> getActiveCategoriesAsIdValuePairs();

    /**
     * The categories an existing event may be set to: the active ones, plus the
     * event's own when it has since been deactivated, so the event still shows and
     * keeps it.
     *
     * @param savedCategoryId the event's category, or null
     */
    List<IdValuePair> getSelectableCategoriesAsIdValuePairs(Integer savedCategoryId);
}
