package org.openelisglobal.qaevent.service;

import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.qaevent.valueholder.NceType;

public interface NceTypeService extends BaseObjectService<NceType, Integer> {

    List<NceType> getAllNceTypes();

    /**
     * Get all NCE types for a specific category.
     *
     * @param categoryId the category ID
     * @return list of NCE types in that category
     */
    List<NceType> getNceTypesByCategoryId(Integer categoryId);

    List<IdValuePair> getActiveTypesAsIdValuePairs();

    /**
     * The types an existing event may be set to: the active ones, plus the event's
     * own when it has since been deactivated, so the event still shows and keeps
     * it.
     *
     * @param savedTypeId the event's type, or null
     */
    List<IdValuePair> getSelectableTypesAsIdValuePairs(Integer savedTypeId);
}
