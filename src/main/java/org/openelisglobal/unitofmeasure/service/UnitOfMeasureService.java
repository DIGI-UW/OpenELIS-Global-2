package org.openelisglobal.unitofmeasure.service;

import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;

public interface UnitOfMeasureService extends BaseObjectService<UnitOfMeasure, String> {

    UnitOfMeasure getUnitOfMeasureById(String uomId);

    UnitOfMeasure getUnitOfMeasureByName(UnitOfMeasure unitOfMeasure);

    List<UnitOfMeasure> getUnitOfMeasuresByType(String uomType);

    /**
     * Offers the unit for one more use, such as {@code SAMPLE_COLLECTION}; a use it
     * already has is left as it is.
     */
    void addType(String uomId, String uomType);

    void refreshNames();

    Localization getLocalizationForUnitOfMeasure(String id);
}
