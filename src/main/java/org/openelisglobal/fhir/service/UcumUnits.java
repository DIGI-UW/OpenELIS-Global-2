package org.openelisglobal.fhir.service;

import java.io.InputStream;
import org.fhir.ucum.UcumEssenceService;
import org.fhir.ucum.UcumException;
import org.hl7.fhir.r4.model.Quantity;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;

/**
 * Whether a unit name is a valid UCUM code. Unit-of-measure names are typed by
 * the lab ("10^3/µl", "tubes"), so a FHIR Quantity carries the UCUM system and
 * code only for the names UCUM accepts; the others go as text.
 */
public final class UcumUnits {

    public static final String SYSTEM = "http://unitsofmeasure.org";

    private UcumUnits() {
    }

    public static boolean isValid(String unit) {
        UcumEssenceService ucum = Holder.UCUM;
        return ucum != null && unit != null && !unit.isBlank() && ucum.validate(unit) == null;
    }

    /**
     * Resolves a valid UCUM code from a {@link UnitOfMeasure} using
     * {@link UnitOfMeasure#getUcumCode()} only. Does not fall back to
     * {@link UnitOfMeasure#getName()}, because case-sensitive lab names such as
     * {@code K/uL}, {@code u/L}, {@code G/L}, or {@code T/L} pass UCUM syntax
     * validation with different physical meanings.
     */
    public static String resolveCode(UnitOfMeasure unitOfMeasure) {
        if (unitOfMeasure == null || !isValid(unitOfMeasure.getUcumCode())) {
            return null;
        }
        return unitOfMeasure.getUcumCode();
    }

    /**
     * Applies display {@code unit} from {@link UnitOfMeasure#getName()} and, only
     * when {@link UnitOfMeasure#getUcumCode()} is valid UCUM, {@code system}
     * ({@link #SYSTEM}) and {@code code} to a FHIR {@link Quantity}.
     */
    public static void applyTo(Quantity quantity, UnitOfMeasure unitOfMeasure) {
        if (quantity == null || unitOfMeasure == null) {
            return;
        }
        String displayUnit = unitOfMeasure.getName();
        if (displayUnit != null && !displayUnit.isBlank()) {
            quantity.setUnit(displayUnit);
        }
        String ucumCode = resolveCode(unitOfMeasure);
        if (ucumCode != null) {
            quantity.setSystem(SYSTEM).setCode(ucumCode);
        }
    }

    private static final class Holder {
        private static final UcumEssenceService UCUM = load();

        private static UcumEssenceService load() {
            try (InputStream essence = UcumUnits.class.getResourceAsStream("/ucum-essence.xml")) {
                return essence == null ? null : new UcumEssenceService(essence);
            } catch (UcumException | java.io.IOException e) {
                LogEvent.logError(UcumUnits.class.getSimpleName(), "load",
                        "UCUM definitions could not be read, units go as text: " + e.getMessage());
                return null;
            }
        }
    }
}
