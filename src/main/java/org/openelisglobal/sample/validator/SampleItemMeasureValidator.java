package org.openelisglobal.sample.validator;

import java.util.List;
import org.dom4j.Element;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;

/**
 * Checks the quantity and the unit one sample element of an order's sample XML
 * carries. Both were stored as sent, so a quantity that is not a number, or a
 * unit that is a name such as "mL" instead of a unit id, failed the save with a
 * bare HTTP 500 from a NumberFormatException instead of saying what was wrong
 * (OGC-1745). A unit id that names no unit was dropped without a word.
 */
@Component
public class SampleItemMeasureValidator {

    private static final String FIELD = "sampleXML";
    private static final String QUANTITY_INVALID = "error.sample.quantity.invalid";
    private static final String UNIT_INVALID = "error.sample.unit.invalid";
    private static final String QUANTITY = "[0-9]+(\\.[0-9]*)?|\\.[0-9]+";
    private static final String UNIT_ID = "[0-9]{1,9}";

    @Autowired
    private UnitOfMeasureService unitOfMeasureService;

    public void validate(Element sampleItem, Errors errors) {
        String quantity = trimmed(sampleItem.attributeValue("quantity"));
        if (!quantity.isEmpty() && !quantity.matches(QUANTITY)) {
            errors.rejectValue(FIELD, QUANTITY_INVALID, new Object[] { quantity },
                    "The quantity " + quantity + " is not a number");
            return;
        }
        String unitId = trimmed(sampleItem.attributeValue("uom"));
        if (unitId.isEmpty()) {
            return;
        }
        if (!unitId.matches(UNIT_ID) || unitOfMeasureService.getUnitOfMeasureById(unitId) == null) {
            errors.rejectValue(FIELD, UNIT_INVALID, new Object[] { unitId },
                    "The unit " + unitId + " is not a unit known to this laboratory");
        }
    }

    /**
     * The quantity and unit refusals among a form's errors. Modify Order saves in
     * spite of the legacy validator's other errors, so it refuses on these by name
     * (as it does on an unknown site or requester).
     */
    public static List<FieldError> measureErrors(Errors errors) {
        return errors.getFieldErrors().stream()
                .filter(error -> QUANTITY_INVALID.equals(error.getCode()) || UNIT_INVALID.equals(error.getCode()))
                .toList();
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
