package org.openelisglobal.analyzer;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Restores the Dictionary rows the OGC-1015 Liquibase changesets seed
 * (instrument kinds and maintenance event types), for the tests that read them.
 * A dataset that names dictionary or dictionary_category truncates those tables
 * for every later test class in the same Surefire fork, so a test cannot assume
 * the production seed survived. Each row is added only when missing, with the
 * changeset's own values, and left in place afterwards like the rest of the
 * seed.
 */
public final class InstrumentSeedRows {

    private static final String[][] INSTRUMENT_KINDS = { { "Analyzer", "ANALYZER", "10" },
            { "Analytical balance", "BALANCE", "20" }, { "Pipette", "PIPETTE", "30" },
            { "Spectrophotometer", "SPECTROPHOTOMETER", "40" }, { "Incubator", "INCUBATOR", "50" },
            { "Centrifuge", "CENTRIFUGE", "60" }, { "Microscope", "MICROSCOPE", "70" },
            { "Thermometer", "THERMOMETER", "80" }, { "Water bath", "WATER_BATH", "90" },
            { "Biosafety cabinet", "BIOSAFETY_CABINET", "100" },
            { "Refrigerator or freezer", "REFRIGERATOR_FREEZER", "110" }, { "Other", "OTHER", "120" } };

    private static final String[][] MAINTENANCE_TYPES = { { "Service", "SERVICE", "10" },
            { "Calibration", "CALIBRATION", "20" }, { "Verification", "VERIFICATION", "30" },
            { "Performance check", "PERFORMANCE_CHECK", "40" }, { "Repair", "REPAIR", "50" },
            { "Inspection", "INSPECTION", "60" }, { "Cleaning", "CLEANING", "70" } };

    private InstrumentSeedRows() {
    }

    /** The EQUIPMENT_MAINTENANCE_TYPE category and its seven event types. */
    public static void ensureMaintenanceTypes(JdbcTemplate jdbc) {
        ensure(jdbc, "EQUIPMENT_MAINTENANCE_TYPE", "Kinds of instrument maintenance event", "EQMAINT",
                "analyzer.maintenance.type.", MAINTENANCE_TYPES);
    }

    /** The INSTRUMENT_KIND category and its twelve kinds. */
    public static void ensureInstrumentKinds(JdbcTemplate jdbc) {
        ensure(jdbc, "INSTRUMENT_KIND", "Kinds of laboratory instrument", "INSTKIND", "analyzer.kind.",
                INSTRUMENT_KINDS);
    }

    static void ensure(JdbcTemplate jdbc, String category, String description, String abbreviation,
            String displayKeyPrefix, String[][] entries) {
        jdbc.update(
                "INSERT INTO clinlims.dictionary_category (id, name, description, local_abbrev, lastupdated)"
                        + " SELECT nextval('clinlims.dictionary_category_seq'), ?, ?, ?, now()"
                        + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.dictionary_category WHERE name = ?)",
                category, description, abbreviation, category);
        for (String[] entry : entries) {
            jdbc.update("INSERT INTO clinlims.dictionary (id, dictionary_category_id, dict_entry, local_abbrev,"
                    + " display_key, is_active, sort_order, lastupdated)"
                    + " SELECT nextval('clinlims.dictionary_seq'), c.id, ?, ?, ?, 'Y', ?, now()"
                    + " FROM clinlims.dictionary_category c WHERE c.name = ? AND NOT EXISTS (SELECT 1"
                    + " FROM clinlims.dictionary d WHERE d.dictionary_category_id = c.id AND d.local_abbrev = ?)",
                    entry[0], entry[1], displayKeyPrefix + entry[1].toLowerCase(), Integer.parseInt(entry[2]), category,
                    entry[1]);
        }
    }
}
