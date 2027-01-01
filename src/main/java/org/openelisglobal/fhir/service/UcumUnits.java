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
     * Resolves a valid UCUM code from a {@link UnitOfMeasure}: prefers
     * {@link UnitOfMeasure#getUcumCode()}, falling back to
     * {@link UnitOfMeasure#getName()}. Returns {@code null} when neither is valid
     * UCUM.
     */
    public static String resolveCode(UnitOfMeasure unitOfMeasure) {
        if (unitOfMeasure == null) {
            return null;
        }
        if (isValid(unitOfMeasure.getUcumCode())) {
            return unitOfMeasure.getUcumCode();
        }
        return isValid(unitOfMeasure.getName()) ? unitOfMeasure.getName() : null;
    }

    /**
     * Applies display {@code unit} and, when a valid UCUM code resolves,
     * {@code system} ({@link #SYSTEM}) and {@code code} to a FHIR {@link Quantity}.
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

    /**
     * Applies a fallback display {@code unit} string and, when it is valid UCUM,
     * {@code system} ({@link #SYSTEM}) and {@code code} to a FHIR {@link Quantity}.
     */
    public static void applyTo(Quantity quantity, String unit) {
        if (quantity == null || unit == null || unit.isBlank()) {
            return;
        }
        quantity.setUnit(unit);
        if (isValid(unit)) {
            quantity.setSystem(SYSTEM).setCode(unit);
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
