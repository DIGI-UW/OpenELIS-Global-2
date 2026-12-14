package org.openelisglobal.unitofmeasure.service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.configuration.service.AbstractCatalogCsvHandler;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.stereotype.Component;

/**
 * Loads the {@code units-of-measure} catalog domain from CSV, before the tests
 * and result components that name units (OGC-1752).
 * <p>
 * Columns: {@code name} (required); {@code description} (a new unit without one
 * takes its name); {@code code}; {@code ucumCode}; {@code type}, {@code RESULT}
 * (default) or {@code SAMPLE_COLLECTION}, several separated by {@code |};
 * {@code active}, Y (default) or N.
 * <p>
 * Identity: a unit carrying the row's {@code code}, which then takes the row's
 * name; otherwise the unit with exactly the row's name. Units are case
 * sensitive (mU is not MU), so a name is never matched ignoring case. A row
 * whose code and name point at two different units is skipped, and so is a row
 * whose code an earlier line of the same file gave to another name: renaming by
 * code works across files, never inside one. A blank cell leaves an existing
 * unit's value as it is, and a value longer than its column is refused with the
 * column and its limit.
 * <p>
 * Types are only added. Every unit is offered for results; a
 * {@code SAMPLE_COLLECTION} type also offers it on the Collect step, and a
 * later file that lists the unit as a result unit only does not withdraw it,
 * because orders may already record it.
 * <p>
 * The unit lists do not hide inactive units yet, so a row that marks a unit
 * inactive is stored and its line carries a warning saying so.
 * <p>
 * Every row runs in its own transaction; each file ends with a SUMMARY line.
 */
@Component
public class UnitOfMeasureConfigurationHandler extends AbstractCatalogCsvHandler {

    public static final String TYPE_RESULT = "RESULT";
    public static final String TYPE_SAMPLE_COLLECTION = "SAMPLE_COLLECTION";
    private static final Set<String> TYPES = Set.of(TYPE_RESULT, TYPE_SAMPLE_COLLECTION);
    /** The {@code unit_of_measure} column sizes, in the order a row is checked. */
    private static final Map<String, Integer> MAX_LENGTHS = new LinkedHashMap<>();

    static {
        MAX_LENGTHS.put("name", 26);
        MAX_LENGTHS.put("description", 60);
        MAX_LENGTHS.put("code", 20);
        MAX_LENGTHS.put("ucumCode", 40);
    }

    private final UnitOfMeasureService unitOfMeasureService;

    public UnitOfMeasureConfigurationHandler(UnitOfMeasureService unitOfMeasureService) {
        this.unitOfMeasureService = unitOfMeasureService;
    }

    @Override
    public String getDomainName() {
        return "units-of-measure";
    }

    @Override
    public int getLoadOrder() {
        return 90;
    }

    @Override
    protected String[] requiredColumns() {
        return new String[] { "name" };
    }

    @Override
    protected void load(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary, String fileName) {
        Map<String, CsvRow> codeRows = new HashMap<>();
        for (CsvRow row : rows) {
            LoadedRow<String> outcome;
            CsvRow codeRow = codeRows.get(row.get("code"));
            if (codeRow != null && !codeRow.get("name").equals(row.get("name"))) {
                outcome = LoadedRow.skipped("code '" + row.get("code") + "' is already used by line "
                        + codeRow.lineNumber() + " for '" + codeRow.get("name") + "'");
            } else {
                try {
                    outcome = transaction.run(() -> loadRow(row));
                } catch (Exception e) {
                    outcome = LoadedRow.skipped(CsvLoadSummary.reason(e));
                }
            }
            if (!outcome.isSkipped() && !row.isBlank("code")) {
                codeRows.putIfAbsent(row.get("code"), row);
            }
            summary.record(outcome, getClass().getSimpleName(), row.lineNumber());
            if (!outcome.isSkipped() && "N".equals(activeFlag(row))) {
                summary.warned(getClass().getSimpleName(), row.lineNumber(), "unit '" + row.get("name")
                        + "' is stored as inactive, but the unit lists do not hide inactive units yet, so it is still offered");
            }
        }
        if (!transaction.isDryRun()) {
            unitOfMeasureService.refreshNames();
            DisplayListService.getInstance().refreshList(DisplayListService.ListType.UNIT_OF_MEASURE);
        }
    }

    private LoadedRow<String> loadRow(CsvRow row) {
        String name = row.get("name");
        if (name.isEmpty()) {
            return LoadedRow.skipped("missing name");
        }
        for (Map.Entry<String, Integer> limit : MAX_LENGTHS.entrySet()) {
            if (row.get(limit.getKey()).length() > limit.getValue()) {
                return LoadedRow.skipped(limit.getKey() + " is longer than " + limit.getValue() + " characters");
            }
        }
        Set<String> types = types(row);
        String active = activeFlag(row);
        String code = row.get("code");

        UnitOfMeasure byCode = code.isEmpty() ? null : unitOfMeasureService.getMatch("code", code).orElse(null);
        UnitOfMeasure byName = unitOfMeasureService.getMatch("unitOfMeasureName", name).orElse(null);
        if (byCode != null && byName != null && !byCode.getId().equals(byName.getId())) {
            return LoadedRow.skipped("code '" + code + "' belongs to unit '" + byCode.getUnitOfMeasureName()
                    + "', not to '" + name + "'");
        }
        UnitOfMeasure unit = byCode != null ? byCode : byName;
        boolean isNew = unit == null;
        if (isNew) {
            unit = new UnitOfMeasure();
        }
        unit.setUnitOfMeasureName(name);
        if (!row.isBlank("description")) {
            unit.setDescription(row.get("description"));
        } else if (isNew) {
            unit.setDescription(name);
        }
        if (!code.isEmpty()) {
            unit.setCode(code);
        }
        if (!row.isBlank("ucumCode")) {
            unit.setUcumCode(row.get("ucumCode"));
        }
        if (active != null) {
            unit.setIsActive(active);
        }
        unit.setSysUserId(SYS_USER_ID);
        if (isNew) {
            unitOfMeasureService.insert(unit);
        } else {
            unitOfMeasureService.update(unit);
        }
        for (String type : types) {
            if (!TYPE_RESULT.equals(type)) {
                unitOfMeasureService.addType(unit.getId(), type);
            }
        }
        return isNew ? LoadedRow.created(unit.getId()) : LoadedRow.updated(unit.getId());
    }

    private static Set<String> types(CsvRow row) {
        Set<String> types = new LinkedHashSet<>();
        for (String value : row.get("type").split("\\|")) {
            String type = value.trim().toUpperCase(Locale.ROOT);
            if (type.isEmpty()) {
                continue;
            }
            if (!TYPES.contains(type)) {
                throw new IllegalArgumentException(
                        "type '" + value.trim() + "' is not " + TYPE_RESULT + " or " + TYPE_SAMPLE_COLLECTION);
            }
            types.add(type);
        }
        return types;
    }

    /** Y or N for a filled {@code active} cell, null for a blank one. */
    private static String activeFlag(CsvRow row) {
        String value = row.get("active");
        if (value.isEmpty()) {
            return null;
        }
        if ("Y".equalsIgnoreCase(value) || "true".equalsIgnoreCase(value) || "1".equals(value)) {
            return "Y";
        }
        if ("N".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) || "0".equals(value)) {
            return "N";
        }
        throw new IllegalArgumentException("active must be Y or N, was '" + value + "'");
    }
}
