package org.openelisglobal.configuration.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * OGC-1752: units of measure are seeded from a {@code units-of-measure}
 * configuration domain that loads before tests and result components, and a
 * tests row naming a unit the catalog does not know still loads, with a warning
 * on its line and the name queued for a decision, instead of losing the unit
 * without a word.
 */
public class UnitOfMeasureCsvIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String PREFIX = "IT1752 ";
    private static final String SECTION = PREFIX + "Chem";
    private static final String UNITS_HEADER = "name,description,code,ucumCode,type,active\n";
    private static final String TESTS_HEADER = "testName,testSection,sampleType,isActive,unitOfMeasure\n";

    @Autowired
    private List<DomainConfigurationHandler> handlers;

    @Autowired
    @Qualifier("testSectionConfigurationHandler")
    private DomainConfigurationHandler sectionHandler;

    @Autowired
    @Qualifier("typeOfSampleConfigurationHandler")
    private DomainConfigurationHandler sampleTypeHandler;

    @Autowired
    @Qualifier("testConfigurationHandler")
    private DomainConfigurationHandler testHandler;

    @Autowired
    private UnitOfMeasureService unitOfMeasureService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @Before
    public void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void unitsFile_createsEachUnitWithItsAttributes_andAReloadUpdatesThemInPlace() throws Exception {
        String csv = UNITS_HEADER + PREFIX + "mmol/L," + PREFIX + "Millimoles per litre,IT1752MML,mmol/L,RESULT,Y\n"
                + PREFIX + "swab,,,,SAMPLE_COLLECTION,\n";

        load(unitsHandler(), csv, "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=2 updated=0 skipped=0",
                unitsHandler().getLastSummary().toLine());
        Map<String, Object> mmol = unitRow(PREFIX + "mmol/L");
        assertEquals(PREFIX + "Millimoles per litre", mmol.get("description"));
        assertEquals("IT1752MML", mmol.get("code"));
        assertEquals("mmol/L", mmol.get("ucum_code"));
        assertEquals("Y", mmol.get("is_active"));
        assertEquals("a result unit is offered for results, not as a collection unit", Integer.valueOf(0),
                count("uom_type_map", "uom_id = " + mmol.get("id")));
        Map<String, Object> swab = unitRow(PREFIX + "swab");
        assertEquals("a blank description takes the name", PREFIX + "swab", swab.get("description"));
        assertEquals(List.of(PREFIX + "swab"), collectionUnitsNamedIt1752());

        load(unitsHandler(), csv, "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=0 updated=2 skipped=0",
                unitsHandler().getLastSummary().toLine());
        assertEquals(Integer.valueOf(2), count("unit_of_measure", "name LIKE 'IT1752%'"));
        assertEquals(Integer.valueOf(1), count("uom_type_map", "uom_id = " + swab.get("id")));
    }

    @Test
    public void unitsFile_anExistingUnitKeepsWhatABlankCellLeavesUnsaid_andKeepsItsTypes() throws Exception {
        load(unitsHandler(), UNITS_HEADER + PREFIX + "cells," + PREFIX + "Cells,IT1752CEL,,SAMPLE_COLLECTION,\n",
                "units-of-measure.csv");

        load(unitsHandler(), UNITS_HEADER + PREFIX + "cells,,,{cells}/uL,RESULT,\n", "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=0 updated=1 skipped=0",
                unitsHandler().getLastSummary().toLine());
        Map<String, Object> cells = unitRow(PREFIX + "cells");
        assertEquals(PREFIX + "Cells", cells.get("description"));
        assertEquals("IT1752CEL", cells.get("code"));
        assertEquals("{cells}/uL", cells.get("ucum_code"));
        assertEquals("a type the file does not list is never taken away", List.of(PREFIX + "cells"),
                collectionUnitsNamedIt1752());
    }

    @Test
    public void unitsFile_aUnitFoundByItsCodeTakesTheRowsName_andACodeNamingAnotherUnitIsRefused() throws Exception {
        load(unitsHandler(), UNITS_HEADER + PREFIX + "Old Name,,IT1752C1,,,\n" + PREFIX + "Other,,IT1752C2,,,\n"
                + PREFIX + "Third,,IT1752C3,,,\n", "units-of-measure.csv");
        Object id = unitRow(PREFIX + "Old Name").get("id");

        load(unitsHandler(), UNITS_HEADER + PREFIX + "New Name,,IT1752C1,,,\n" + PREFIX + "Other,,IT1752C3,,,\n",
                "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=0 updated=1 skipped=1",
                unitsHandler().getLastSummary().toLine());
        assertEquals(id, unitRow(PREFIX + "New Name").get("id"));
        assertEquals(Integer.valueOf(0), count("unit_of_measure", "name = '" + PREFIX + "Old Name'"));
        assertEquals("IT1752C2", unitRow(PREFIX + "Other").get("code"));
        assertEquals("code 'IT1752C3' belongs to unit '" + PREFIX + "Third', not to '" + PREFIX + "Other'",
                reasonOnLine(unitsHandler(), 3));
    }

    @Test
    public void unitsFile_aCodeAnEarlierLineGaveAnotherUnitIsRefused_andTheSameUnitAgainLoads() throws Exception {
        String csv = UNITS_HEADER + PREFIX + "first,,IT1752DUP,,,\n" + PREFIX + "second,,IT1752DUP,,,\n" + PREFIX
                + "first,,IT1752DUP,mmol/L,,\n";

        unitsHandler().processConfiguration(bytes(csv), "units-of-measure.csv", true);
        String preview = unitsHandler().getLastSummary().toLine();
        load(unitsHandler(), csv, "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=1 updated=1 skipped=1",
                unitsHandler().getLastSummary().toLine());
        assertEquals(preview, unitsHandler().getLastSummary().toLine());
        assertEquals("code 'IT1752DUP' is already used by line 2 for '" + PREFIX + "first'",
                reasonOnLine(unitsHandler(), 3));
        Map<String, Object> first = unitRow(PREFIX + "first");
        assertEquals("IT1752DUP", first.get("code"));
        assertEquals("mmol/L", first.get("ucum_code"));
        assertEquals(Integer.valueOf(0), count("unit_of_measure", "name = '" + PREFIX + "second'"));
    }

    @Test
    public void unitsFile_aValueLongerThanItsColumnIsRefusedNamingTheColumnAndItsLimit() throws Exception {
        String csv = UNITS_HEADER + PREFIX + "n".repeat(20) + ",,,,,\n" + PREFIX + "description," + "d".repeat(61)
                + ",,,,\n" + PREFIX + "code,," + "C".repeat(21) + ",,,\n" + PREFIX + "ucum,,," + "u".repeat(41) + ",,\n"
                + PREFIX + "n".repeat(19) + "," + "d".repeat(60) + "," + "C".repeat(20) + "," + "u".repeat(40) + ",,\n";

        load(unitsHandler(), csv, "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=1 updated=0 skipped=4",
                unitsHandler().getLastSummary().toLine());
        assertEquals("name is longer than 26 characters", reasonOnLine(unitsHandler(), 2));
        assertEquals("description is longer than 60 characters", reasonOnLine(unitsHandler(), 3));
        assertEquals("code is longer than 20 characters", reasonOnLine(unitsHandler(), 4));
        assertEquals("ucumCode is longer than 40 characters", reasonOnLine(unitsHandler(), 5));
        assertEquals("a unit at every limit loads", "C".repeat(20), unitRow(PREFIX + "n".repeat(19)).get("code"));
    }

    @Test
    public void unitsFile_aRefusedRowIsSkippedWithItsReasonAndTheOtherRowsLoad() throws Exception {
        String csv = UNITS_HEADER + ",nameless,,,,\n" + PREFIX + "bad type,,,,VOLUME,\n" + PREFIX
                + "bad flag,,,,,maybe\n" + PREFIX + "too long," + "x".repeat(61) + ",,,,\n" + PREFIX + "good,,,,,\n";

        load(unitsHandler(), csv, "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=1 updated=0 skipped=4",
                unitsHandler().getLastSummary().toLine());
        assertEquals(List.of(PREFIX + "good"), jdbc.queryForList(
                "SELECT name FROM clinlims.unit_of_measure WHERE name LIKE 'IT1752%' ORDER BY name", String.class));
        assertTrue(reasonOnLine(unitsHandler(), 2).contains("name"));
        assertTrue(reasonOnLine(unitsHandler(), 3).contains("VOLUME"));
        assertTrue(reasonOnLine(unitsHandler(), 4).contains("maybe"));
        assertEquals("description is longer than 60 characters", reasonOnLine(unitsHandler(), 5));
    }

    @Test
    public void unitsFile_anInactiveUnitIsStoredAndItsLineWarnsThatListsStillOfferIt() throws Exception {
        load(unitsHandler(), UNITS_HEADER + PREFIX + "retired,,,,,N\n", "units-of-measure.csv");

        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=1 updated=0 skipped=0",
                unitsHandler().getLastSummary().toLine());
        assertEquals("N", unitRow(PREFIX + "retired").get("is_active"));
        CsvLoadSummary.RowOutcome warning = outcomeOnLine(unitsHandler(), 2, CsvLoadSummary.Outcome.WARNING);
        assertNotNull("the line names what an inactive unit does not do yet", warning);
    }

    @Test
    public void unitsFile_aPreviewStoresNothingAndSaysWhatTheApplyDoes() throws Exception {
        String csv = UNITS_HEADER + PREFIX + "preview,,,,SAMPLE_COLLECTION,\n" + PREFIX + "preview,,,,,\n";

        unitsHandler().processConfiguration(bytes(csv), "units-of-measure.csv", true);
        String preview = unitsHandler().getLastSummary().toLine();

        assertEquals(Integer.valueOf(0), count("unit_of_measure", "name LIKE 'IT1752%'"));
        assertEquals(rowsOf(unitsHandler()),
                "SUMMARY file=units-of-measure.csv domain=units-of-measure created=1 updated=1 skipped=0", preview);
        load(unitsHandler(), csv, "units-of-measure.csv");
        assertEquals(preview, unitsHandler().getLastSummary().toLine());
        assertEquals(List.of(PREFIX + "preview"), collectionUnitsNamedIt1752());
    }

    @Test
    public void unitsLoadBeforeTheLoadersThatNameThem_andTheCatalogImportCanPreviewThem() {
        DomainConfigurationHandler units = unitsHandler();
        assertTrue(units.getLoadOrder() < testHandler.getLoadOrder());
        assertTrue(units.getLoadOrder() < handler("result-components").getLoadOrder());
        assertTrue("the Catalog import page offers the domains that can be previewed", units.supportsDryRun());
    }

    @Test
    public void tests_aRowNamingAnUnknownUnitLoadsWithoutOne_warnsOnItsLine_andQueuesTheName() throws Exception {
        loadSectionAndSampleType();

        load(testHandler,
                TESTS_HEADER + PREFIX + "Glucose," + SECTION + "," + PREFIX + "Serum,Y," + PREFIX + "nowhere\n",
                "tests.csv");

        assertEquals("SUMMARY file=tests.csv domain=tests created=1 updated=0 skipped=0",
                testHandler.getLastSummary().toLine());
        assertNull(jdbc.queryForObject("SELECT uom_id FROM clinlims.test WHERE description = ?", Object.class,
                PREFIX + "Glucose"));
        CsvLoadSummary.RowOutcome warning = outcomeOnLine(testHandler, 2, CsvLoadSummary.Outcome.WARNING);
        assertNotNull("the line says its unit was not found", warning);
        assertTrue(warning.reason().contains(PREFIX + "nowhere"));
        assertEquals(Integer.valueOf(1),
                count("unresolved_reference", "reference_type = 'UNIT_OF_MEASURE' AND reference_value = '" + PREFIX
                        + "nowhere' AND status = 'OPEN'"));
    }

    @Test
    public void tests_aKnownUnitIsLinkedWithoutAWarning_byItsExactSpellingFirst() throws Exception {
        loadSectionAndSampleType();
        long lower = insertUnit(PREFIX + "mg/dl");
        long upper = insertUnit(PREFIX + "mg/dL");

        load(testHandler, TESTS_HEADER + PREFIX + "Glucose," + SECTION + "," + PREFIX + "Serum,Y," + PREFIX + "mg/dL\n"
                + PREFIX + "Urea," + SECTION + "," + PREFIX + "Serum,Y," + PREFIX + "mg/dl\n", "tests.csv");

        assertEquals(upper, uomOf(PREFIX + "Glucose"));
        assertEquals(lower, uomOf(PREFIX + "Urea"));
        assertNull(outcomeOnLine(testHandler, 2, CsvLoadSummary.Outcome.WARNING));
        assertNull(outcomeOnLine(testHandler, 3, CsvLoadSummary.Outcome.WARNING));
    }

    private static String rowsOf(DomainConfigurationHandler handler) {
        return handler.getLastSummary() == null ? "" : handler.getLastSummary().getRows().toString();
    }

    private DomainConfigurationHandler unitsHandler() {
        return handler("units-of-measure");
    }

    private DomainConfigurationHandler handler(String domain) {
        return handlers.stream().filter(candidate -> domain.equals(candidate.getDomainName())).findFirst()
                .orElseThrow(() -> new AssertionError("no " + domain + " loader"));
    }

    private void loadSectionAndSampleType() throws Exception {
        load(sectionHandler, "testSectionName,isActive,sortOrder,isExternal,localization:en\n" + SECTION + ",Y,90,N,"
                + SECTION + "\n", "sections.csv");
        load(sampleTypeHandler,
                "description,localAbbreviation,domain,isActive,sortOrder\n" + PREFIX + "Serum,I52SER,H,Y,91\n",
                "sample-types.csv");
    }

    private long insertUnit(String name) {
        Long id = jdbc.queryForObject("SELECT nextval('clinlims.unit_of_measure_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.unit_of_measure (id, name, description, lastupdated) VALUES (?, ?, ?, NOW())",
                id, name, name);
        return id;
    }

    private long uomOf(String testDescription) {
        return jdbc.queryForObject("SELECT uom_id FROM clinlims.test WHERE description = ?", Long.class,
                testDescription);
    }

    private List<String> collectionUnitsNamedIt1752() {
        return unitOfMeasureService.getUnitOfMeasuresByType("SAMPLE_COLLECTION").stream()
                .map(UnitOfMeasure::getUnitOfMeasureName).filter(name -> name.startsWith(PREFIX)).sorted()
                .collect(Collectors.toList());
    }

    private CsvLoadSummary.RowOutcome outcomeOnLine(DomainConfigurationHandler handler, int line,
            CsvLoadSummary.Outcome outcome) {
        return handler.getLastSummary().getRows().stream()
                .filter(row -> row.lineNumber() == line && row.outcome() == outcome).findFirst().orElse(null);
    }

    private String reasonOnLine(DomainConfigurationHandler handler, int line) {
        CsvLoadSummary.RowOutcome skipped = outcomeOnLine(handler, line, CsvLoadSummary.Outcome.SKIPPED);
        assertNotNull("line " + line + " is skipped", skipped);
        return skipped.reason();
    }

    private Map<String, Object> unitRow(String name) {
        return jdbc.queryForMap(
                "SELECT id, description, code, ucum_code, is_active FROM clinlims.unit_of_measure WHERE name = ?",
                name);
    }

    private void load(DomainConfigurationHandler handler, String csv, String fileName) throws Exception {
        handler.processConfiguration(bytes(csv), fileName);
    }

    private ByteArrayInputStream bytes(String csv) {
        return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
    }

    private Integer count(String table, String where) {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims." + table + " WHERE " + where, Integer.class);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.unresolved_reference WHERE reference_value LIKE 'IT1752%'");
        List<Long> testLocalizations = jdbc.queryForList(
                "SELECT name_localization_id FROM clinlims.test"
                        + " WHERE description LIKE 'IT1752%' AND name_localization_id IS NOT NULL"
                        + " UNION SELECT reporting_name_localization_id FROM clinlims.test"
                        + " WHERE description LIKE 'IT1752%' AND reporting_name_localization_id IS NOT NULL",
                Long.class);
        for (Long testId : jdbc.queryForList("SELECT id FROM clinlims.test WHERE description LIKE 'IT1752%'",
                Long.class)) {
            jdbc.update("DELETE FROM clinlims.panel_item WHERE test_id = ?", testId);
            jdbc.update("DELETE FROM clinlims.test_terminology_mapping WHERE test_id = ?", testId);
            jdbc.update("DELETE FROM clinlims.test_result WHERE test_id = ?", testId);
            jdbc.update("DELETE FROM clinlims.test_result_component WHERE test_id = ?", testId);
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE test_id = ?", testId);
            jdbc.update("DELETE FROM clinlims.test WHERE id = ?", testId);
        }
        deleteLocalizations(testLocalizations);
        jdbc.update("DELETE FROM clinlims.uom_type_map WHERE uom_id IN"
                + " (SELECT id FROM clinlims.unit_of_measure WHERE name LIKE 'IT1752%')");
        jdbc.update("DELETE FROM clinlims.unit_of_measure WHERE name LIKE 'IT1752%'");
        List<Long> sampleTypeLocalizations = jdbc
                .queryForList("SELECT name_localization_id FROM clinlims.type_of_sample"
                        + " WHERE description LIKE 'IT1752%' AND name_localization_id IS NOT NULL", Long.class);
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE description LIKE 'IT1752%'");
        deleteLocalizations(sampleTypeLocalizations);
        List<Long> sectionLocalizations = jdbc.queryForList("SELECT name_localization_id FROM clinlims.test_section"
                + " WHERE name = ? AND name_localization_id IS NOT NULL", Long.class, SECTION);
        jdbc.update("DELETE FROM clinlims.test_section WHERE name = ?", SECTION);
        deleteLocalizations(sectionLocalizations);
    }

    private void deleteLocalizations(List<Long> localizationIds) {
        for (Long localizationId : localizationIds) {
            jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id = ?", localizationId);
            jdbc.update("DELETE FROM clinlims.localization WHERE id = ?", localizationId);
        }
    }
}
