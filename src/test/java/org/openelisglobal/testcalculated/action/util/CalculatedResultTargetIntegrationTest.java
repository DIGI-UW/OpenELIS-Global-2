package org.openelisglobal.testcalculated.action.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IReportTrackingService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testcalculated.service.TestCalculationService;
import org.openelisglobal.testcalculated.valueholder.Calculation;
import org.openelisglobal.testcalculated.valueholder.Operation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where a calculated value lands. A calculation writing another component of
 * the test it reads writes into that analysis, and a calculation whose
 * resulting test was ordered fills the ordered analysis. Both used to get a
 * second analysis of the test, which left the ordered one empty forever and
 * printed the test twice on the report. The value is stored with the
 * destination component's range for the patient on that specimen, not the first
 * range the test happens to have. With two tubes of one type, each tube's value
 * lands on that tube.
 */
public class CalculatedResultTargetIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long PCR_TEST = 95471L;
    private static final long GLUCOSE_TEST = 95472L;
    private static final long THIRD_TEST = 95475L;
    private static final long SPECIMEN = 95473L;
    private static final long OTHER_SPECIMEN = 95474L;

    @Autowired
    private TestCalculatedUtil testCalculatedUtil;
    @Autowired
    private TestCalculationService calculationService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private PatientService patientService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private javax.sql.DataSource dataSource;

    private JdbcTemplate jdbc;
    private String specimen;
    private String componentA;
    private String componentB;
    private long itemId;
    private long pcrAnalysis;
    private long glucoseAnalysis;
    private long operandResult;
    private long patientId;
    private long sampleId;
    private String userId;
    private long testResultA;
    private String notStarted;
    private final List<Integer> calculations = new ArrayList<>();

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        dropSchemaUpdateUniqueKeys();
        cleanup();
        userId = jdbc.queryForObject("SELECT min(id)::text FROM clinlims.system_user", String.class);
        long specimenName = next("localization_seq");
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'CalcTarget', NOW())",
                specimenName);
        jdbc.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'CalcTarget specimen', 'H', 'CTS',"
                + " true, 9473, ?, NOW())", SPECIMEN, specimenName);
        jdbc.update("INSERT INTO clinlims.type_of_sample (id, description, domain, local_abbrev, is_active,"
                + " sort_order, name_localization_id, lastupdated) VALUES (?, 'CalcTarget other', 'H', 'CTO',"
                + " true, 9474, ?, NOW())", OTHER_SPECIMEN, specimenName);
        specimen = String.valueOf(SPECIMEN);
        ensureAnalysisStatuses();
        String notStarted = statusService.getStatusID(AnalysisStatus.NotStarted);
        for (long test : new long[] { PCR_TEST, GLUCOSE_TEST, THIRD_TEST }) {
            long name = next("localization_seq");
            jdbc.update(
                    "INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, 'CalcTarget', NOW())",
                    name);
            jdbc.update(
                    "INSERT INTO clinlims.localization_value (id, localization_id, locale, value, last_updated)"
                            + " VALUES (nextval('clinlims.localization_value_seq'), ?, 'en', ?, NOW())",
                    name, "CalcTarget" + test);
            jdbc.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                    + " name_localization_id, reporting_name_localization_id) VALUES (?, ?, ?, 'Y', ?, NOW(), ?, ?)",
                    test, "CalcTarget" + test, "calc target " + test, UUID.randomUUID().toString(), name, name);
        }
        componentA = UUID.randomUUID().toString();
        componentB = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, result_type, is_primary,"
                + " display_order) VALUES (?, ?, 'A', 'A (Ct)', 'N', true, 0), (?, ?, 'B', 'B (Ct)', 'N', false, 1)",
                componentA, PCR_TEST, componentB, PCR_TEST);
        long testResultA = insertTestResult(PCR_TEST, componentA);
        insertTestResult(PCR_TEST, componentB);
        insertTestResult(GLUCOSE_TEST, null);
        insertTestResult(THIRD_TEST, null);
        insertLimit(PCR_TEST, componentA, null, 20, 30);
        insertLimit(PCR_TEST, componentB, null, 12, 18);
        insertLimit(PCR_TEST, componentB, specimen, 41, 44);

        long personId = next("person_seq");
        patientId = next("patient_seq");
        jdbc.update(
                "INSERT INTO clinlims.person (id, last_name, first_name, lastupdated) VALUES (?, 'CALCTARGET', 'Test', NOW())",
                personId);
        LocalDate birthDate = LocalDate.now().minusYears(40);
        jdbc.update(
                "INSERT INTO clinlims.patient (id, person_id, gender, birth_date, entered_birth_date, is_merged,"
                        + " lastupdated) VALUES (?, ?, 'M', ?, ?, false, NOW())",
                patientId, personId, Timestamp.valueOf(birthDate.atStartOfDay()),
                DateUtil.formatDateAsText(java.sql.Date.valueOf(birthDate)));
        this.testResultA = testResultA;
        this.notStarted = notStarted;
        newOrder("12");
    }

    private void newOrder(String operandValue) {
        sampleId = next("sample_seq");
        jdbc.update("INSERT INTO clinlims.sample (id, accession_number, entered_date, received_date, is_confirmation,"
                + " domain) VALUES (?, ?, NOW(), NOW(), false, 'H')", sampleId, "CALCTGT" + sampleId);
        jdbc.update("INSERT INTO clinlims.sample_human (id, samp_id, patient_id) VALUES (?, ?, ?)",
                next("sample_human_seq"), sampleId, patientId);
        itemId = next("sample_item_seq");
        jdbc.update("INSERT INTO clinlims.sample_item (id, sort_order, status_id, samp_id, typeosamp_id)"
                + " VALUES (?, 1, ?::numeric, ?, ?::numeric)", itemId, notStarted, sampleId, specimen);
        pcrAnalysis = insertAnalysis(PCR_TEST, notStarted);
        glucoseAnalysis = insertAnalysis(GLUCOSE_TEST, notStarted);
        operandResult = next("result_seq");
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                + " VALUES (?, ?, ?, 'N', ?, NOW())", operandResult, pcrAnalysis, testResultA, operandValue);
    }

    @Test
    public void reportingDecimalsNeverRoundCalculatedClinicalResults() {
        calculation(GLUCOSE_TEST, null, "*", "0.123");
        for (Integer places : new Integer[] { null, 0, 1, 2 }) {
            jdbc.update("UPDATE clinlims.test_result SET reporting_decimal_places = ? WHERE test_id = ?", places,
                    GLUCOSE_TEST);
            runCalculations();
            String value = jdbc.queryForObject("SELECT value FROM clinlims.result WHERE analysis_id = ?", String.class,
                    glucoseAnalysis);
            assertEquals("the reporting setting must not alter 12 * 0.123", 0,
                    new java.math.BigDecimal("1.476").compareTo(new java.math.BigDecimal(value)));
        }
    }

    private String componentBValue(long analysisId) {
        return jdbc.queryForObject(
                "SELECT r.value FROM clinlims.result r JOIN clinlims.test_result tr"
                        + " ON tr.id = r.test_result_id WHERE r.analysis_id = ? AND tr.component_id = ?",
                String.class, analysisId, componentB);
    }

    @After
    public void tearDown() {
        cleanup();
    }

    /**
     * The test persistence unit runs hbm2ddl=update, which adds a unique key on
     * test_operations.test_id that the Liquibase schema production runs on does not
     * have; with it only one patient order could ever hold a calculation for a
     * test.
     */
    private void dropSchemaUpdateUniqueKeys() {
        for (String constraint : jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conrelid ="
                + " 'clinlims.test_operations'::regclass AND contype = 'u'", String.class)) {
            jdbc.execute("ALTER TABLE clinlims.test_operations DROP CONSTRAINT \"" + constraint + "\"");
        }
    }

    /**
     * Fixture datasets truncate status_of_sample and reseed only their own rows, so
     * under full-suite ordering the StatusService cache can lack the analysis
     * statuses the calculation path reads. Restore the missing canonical rows and
     * refresh the cache so this class is order-independent.
     */
    private void ensureAnalysisStatuses() {
        for (String name : new String[] { "Not Tested", "Test Canceled", "Technical Acceptance", "Technical Rejected",
                "Biologist Rejection", "Finalized" }) {
            jdbc.update("INSERT INTO clinlims.status_of_sample (id, description, code, status_type, name, is_active,"
                    + " lastupdated) SELECT (SELECT COALESCE(MAX(id), 0) + 1 FROM clinlims.status_of_sample), ?, '1',"
                    + " 'ANALYSIS', ?, 'Y', NOW() WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample WHERE"
                    + " status_type = 'ANALYSIS' AND name = ?)", name, name, name);
        }
        statusService.refreshCache();
    }

    private long next(String sequence) {
        return jdbc.queryForObject("SELECT nextval('clinlims." + sequence + "')", Long.class);
    }

    private long insertTestResult(long test, String componentId) {
        long id = next("test_result_seq");
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, component_id, is_active)"
                + " VALUES (?, ?, 'N', ?, true)", id, test, componentId);
        return id;
    }

    private void insertLimit(long test, String componentId, String sampleTypeId, double low, double high) {
        jdbc.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age, gender,"
                + " low_normal, high_normal, low_valid, high_valid, low_critical, high_critical, component_id,"
                + " sample_type_id, lastupdated) VALUES (nextval('clinlims.result_limits_seq'), ?, (SELECT id FROM"
                + " clinlims.type_of_test_result WHERE test_result_type = 'N'), 0, 'Infinity', 'M', ?, ?, 0, 100,"
                + " 'Infinity', 'Infinity', ?, ?::numeric, NOW())", test, low, high, componentId, sampleTypeId);
    }

    private long insertAnalysis(long test, String status) {
        return insertAnalysis(test, status, itemId);
    }

    private long insertAnalysis(long test, String status, long item) {
        long id = next("analysis_seq");
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, analysis_type, status_id, revision,"
                + " lastupdated) VALUES (?, ?, ?, 'MANUAL', ?::numeric, 0, NOW())", id, item, test, status);
        return id;
    }

    private void calculation(long resultingTest, String destinationComponent, String function, String operand) {
        Calculation calculation = new Calculation();
        calculation.setName("CalcTarget " + resultingTest + " " + System.nanoTime());
        calculation.setSampleId(Integer.valueOf(specimen));
        calculation.setTestId((int) resultingTest);
        calculation.setComponentId(destinationComponent);
        calculation.setActive(true);
        calculation.setToggled(true);
        List<Operation> operations = new ArrayList<>();
        Operation reads = new Operation();
        reads.setOrder(0);
        reads.setType(Operation.OperationType.TEST_RESULT);
        reads.setValue(String.valueOf(PCR_TEST));
        reads.setSampleId(Integer.valueOf(specimen));
        reads.setComponentId(componentA);
        operations.add(reads);
        Operation math = new Operation();
        math.setOrder(1);
        math.setType(Operation.OperationType.MATH_FUNCTION);
        math.setValue(function);
        operations.add(math);
        Operation constant = new Operation();
        constant.setOrder(2);
        constant.setType(Operation.OperationType.INTEGER);
        constant.setValue(operand);
        operations.add(constant);
        calculation.setOperations(operations);
        calculations.add(calculationService.save(calculation).getId());
    }

    private void sumOfBothComponents(long resultingTest) {
        Calculation calculation = new Calculation();
        calculation.setName("CalcTarget sum " + resultingTest + " " + System.nanoTime());
        calculation.setSampleId(Integer.valueOf(specimen));
        calculation.setTestId((int) resultingTest);
        calculation.setActive(true);
        calculation.setToggled(true);
        List<Operation> operations = new ArrayList<>();
        int order = 0;
        for (String component : new String[] { componentA, null, componentB }) {
            Operation operation = new Operation();
            operation.setOrder(order++);
            if (component == null) {
                operation.setType(Operation.OperationType.MATH_FUNCTION);
                operation.setValue("+");
            } else {
                operation.setType(Operation.OperationType.TEST_RESULT);
                operation.setValue(String.valueOf(PCR_TEST));
                operation.setSampleId(Integer.valueOf(specimen));
                operation.setComponentId(component);
            }
            operations.add(operation);
        }
        calculation.setOperations(operations);
        calculations.add(calculationService.save(calculation).getId());
    }

    private long enterGlucoseByHand(String value) {
        long id = next("result_seq");
        jdbc.update(
                "INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                        + " VALUES (?, ?, (SELECT id FROM clinlims.test_result WHERE test_id = ?), 'N', ?, NOW())",
                id, glucoseAnalysis, GLUCOSE_TEST, value);
        return id;
    }

    private String valueOf(long resultId) {
        return jdbc.queryForObject("SELECT value FROM clinlims.result WHERE id = ?", String.class, resultId);
    }

    private void runCalculations() {
        runCalculations(operandResult);
    }

    /** One save that recorded each of the given results. */
    private void runCalculations(long... savedResults) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            List<ResultSet> resultSets = new ArrayList<>();
            for (long savedResult : savedResults) {
                Map<String, List<String>> reflexes = new HashMap<>();
                resultSets.add(new ResultSet(resultService.get(String.valueOf(savedResult)), null, null,
                        patientService.get(String.valueOf(patientId)), sampleService.get(String.valueOf(sampleId)),
                        reflexes, false));
            }
            testCalculatedUtil.addNewTestsToDBForCalculatedTests(resultSets, userId);
        });
    }

    private List<String> internalNotes(long analysisId) {
        return jdbc.queryForList("SELECT text FROM clinlims.note WHERE reference_id = ? AND note_type = 'I'",
                String.class, analysisId);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.document_track WHERE name = 'CalcTarget'");
        String analyses = "SELECT a.id FROM clinlims.analysis a WHERE a.test_id IN (" + PCR_TEST + ", " + GLUCOSE_TEST
                + ", " + THIRD_TEST + ")";
        jdbc.update("DELETE FROM clinlims.note WHERE reference_id IN (" + analyses + ")");
        String ourCalculations = "SELECT rc.id FROM clinlims.result_calculation rc JOIN clinlims.calculation c"
                + " ON c.id = rc.calculation_id WHERE c.name LIKE 'CalcTarget%'";
        jdbc.update("DELETE FROM clinlims.test_operations WHERE result_calculation_id IN (" + ourCalculations + ")");
        jdbc.update("DELETE FROM clinlims.test_result_map WHERE result_calculation_id IN (" + ourCalculations + ")");
        jdbc.update("DELETE FROM clinlims.result_calculation WHERE calculation_id IN (SELECT id FROM"
                + " clinlims.calculation WHERE name LIKE 'CalcTarget%')");
        jdbc.update("DELETE FROM clinlims.calculation_operation WHERE calculation_id IN (SELECT id FROM"
                + " clinlims.calculation WHERE name LIKE 'CalcTarget%')");
        jdbc.update("DELETE FROM clinlims.calculation WHERE name LIKE 'CalcTarget%'");
        jdbc.update("DELETE FROM clinlims.result WHERE analysis_id IN (" + analyses + ")");
        jdbc.update("DELETE FROM clinlims.analysis WHERE test_id IN (?, ?, ?)", PCR_TEST, GLUCOSE_TEST, THIRD_TEST);
        jdbc.update("DELETE FROM clinlims.sample_item WHERE samp_id IN (SELECT id FROM clinlims.sample WHERE"
                + " accession_number LIKE 'CALCTGT%')");
        jdbc.update("DELETE FROM clinlims.sample_human WHERE samp_id IN (SELECT id FROM clinlims.sample WHERE"
                + " accession_number LIKE 'CALCTGT%')");
        jdbc.update("DELETE FROM clinlims.sample WHERE accession_number LIKE 'CALCTGT%'");
        jdbc.update("DELETE FROM clinlims.patient WHERE person_id IN (SELECT id FROM clinlims.person WHERE last_name"
                + " = 'CALCTARGET')");
        jdbc.update("DELETE FROM clinlims.person WHERE last_name = 'CALCTARGET'");
        jdbc.update("DELETE FROM clinlims.result_limits WHERE test_id IN (?, ?, ?)", PCR_TEST, GLUCOSE_TEST,
                THIRD_TEST);
        jdbc.update("DELETE FROM clinlims.test_result WHERE test_id IN (?, ?, ?)", PCR_TEST, GLUCOSE_TEST, THIRD_TEST);
        jdbc.update("DELETE FROM clinlims.dictionary WHERE dict_entry LIKE 'CalcTarget%'");
        jdbc.update("DELETE FROM clinlims.test_result_component WHERE test_id IN (?, ?, ?)", PCR_TEST, GLUCOSE_TEST,
                THIRD_TEST);
        jdbc.update("DELETE FROM clinlims.test WHERE id IN (?, ?, ?)", PCR_TEST, GLUCOSE_TEST, THIRD_TEST);
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE id IN (?, ?)", SPECIMEN, OTHER_SPECIMEN);
        jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id IN (SELECT id FROM"
                + " clinlims.localization WHERE description = 'CalcTarget')");
        jdbc.update("DELETE FROM clinlims.localization WHERE description = 'CalcTarget'");
    }

    @Test
    public void aComponentCalculationFillsTheAnalysisItReads() {
        calculation(PCR_TEST, componentB, "+", "30");

        runCalculations();

        assertEquals("no second analysis of the test", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*)::int FROM clinlims.analysis WHERE sampitem_id = ? AND test_id = ?",
                        Integer.class, itemId, PCR_TEST));
        Map<String, Object> written = jdbc.queryForMap("SELECT r.analysis_id, r.value, r.min_normal, r.max_normal"
                + " FROM clinlims.result r JOIN clinlims.test_result tr ON tr.id = r.test_result_id"
                + " WHERE tr.component_id = ?", componentB);
        assertEquals(pcrAnalysis, ((Number) written.get("analysis_id")).longValue());
        assertEquals(42.0, Double.parseDouble((String) written.get("value")), 0.0);
        assertEquals("the component's range on this specimen", 41.0, (Double) written.get("min_normal"), 0.0);
        assertEquals(44.0, (Double) written.get("max_normal"), 0.0);
        Long writtenId = jdbc.queryForObject("SELECT r.id FROM clinlims.result r JOIN clinlims.test_result tr"
                + " ON tr.id = r.test_result_id WHERE tr.component_id = ?", Long.class, componentB);
        assertEquals("the calculated result is handed back for the alert rules", List.of(String.valueOf(writtenId)),
                testCalculatedUtil.getCalculatedResults().stream().map(result -> result.getId()).toList());
    }

    @Test
    public void aSecondOrderDoesNotRewriteTheFirstOrdersCalculation() {
        calculation(PCR_TEST, componentB, "+", "30");
        runCalculations();
        long firstOrderAnalysis = pcrAnalysis;
        assertEquals(42.0, Double.parseDouble(componentBValue(firstOrderAnalysis)), 0.0);

        newOrder("20");
        runCalculations();

        assertEquals("the first order keeps its value", 42.0, Double.parseDouble(componentBValue(firstOrderAnalysis)),
                0.0);
        assertEquals("the second order gets its own", 50.0, Double.parseDouble(componentBValue(pcrAnalysis)), 0.0);
    }

    @Test
    public void aCalculationFillsTheAnalysisTheOrderAlreadyCarries() {
        calculation(GLUCOSE_TEST, null, "*", "2");

        runCalculations();

        assertEquals("no second analysis of the ordered test", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*)::int FROM clinlims.analysis WHERE sampitem_id = ? AND test_id = ?",
                        Integer.class, itemId, GLUCOSE_TEST));
        assertEquals(24.0,
                Double.parseDouble(jdbc.queryForObject("SELECT value FROM clinlims.result WHERE analysis_id = ?",
                        String.class, glucoseAnalysis)),
                0.0);
        assertEquals("validation shows when the value was entered", Boolean.TRUE, jdbc.queryForObject(
                "SELECT entry_date IS NOT NULL FROM clinlims.analysis WHERE id = ?", Boolean.class, glucoseAnalysis));
    }

    /**
     * Component B is never measured on this order, so the rule cannot run. Once the
     * binding was read back it no longer listed B at all, and changing A ran the
     * rule without it and blanked the value entered by hand.
     */
    @Test
    public void anOperandNeverMeasuredLeavesTheResultEnteredByHand() {
        sumOfBothComponents(GLUCOSE_TEST);
        runCalculations();
        long entered = enterGlucoseByHand("10");

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals("10", valueOf(entered));
    }

    /**
     * OGC-1587: a rule that reads its own result (saved before such rules were
     * refused) overwrote the value the technician had just typed with its own
     * output: 5.5 became 11. The entered value stays, and the rule's value is noted
     * beside it.
     */
    @Test
    public void aRuleReadingItsOwnResultKeepsTheValueEntered() {
        calculation(PCR_TEST, componentA, "*", "2");

        runCalculations();

        assertEquals("12", valueOf(operandResult));
        List<String> notes = internalNotes(pcrAnalysis);
        assertEquals(notes.toString(), 1,
                notes.stream().filter(note -> note.contains(" gave 24") && note.contains("12 was kept")).count());
    }

    /**
     * A value typed for the rule's own test in the same save is what was measured;
     * the rule does not replace it.
     */
    @Test
    public void aValueEnteredForTheResultInTheSameSaveIsKept() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long entered = enterGlucoseByHand("10");

        runCalculations(operandResult, entered);

        assertEquals("10", valueOf(entered));
        assertEquals(1, internalNotes(glucoseAnalysis).stream().filter(note -> note.contains(" gave 24")).count());
    }

    /**
     * The Results page saves one row at a time: a value typed for the rule's test
     * before its input was saved is kept too.
     */
    @Test
    public void aValueTypedBeforeTheInputWasSavedIsKept() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long entered = enterGlucoseByHand("10");
        runCalculations(entered);

        runCalculations();

        assertEquals("10", valueOf(entered));
    }

    /** The value a rule wrote itself still follows its input. */
    @Test
    public void aCalculatedValueFollowsItsInput() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        assertEquals(24.0, Double.parseDouble(glucoseValue()), 0.0);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(30.0, Double.parseDouble(glucoseValue()), 0.0);
    }

    /**
     * A released value that changes because its input was corrected has not been
     * checked by anyone, so it waits for validation again like a corrected input.
     */
    @Test
    public void aReleasedCalculatedValueThatChangesWaitsForValidation() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        release(glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(30.0, Double.parseDouble(glucoseValue()), 0.0);
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), statusOf(glucoseAnalysis));
    }

    /** Losing an input clears the value, and an empty result is not released. */
    @Test
    public void aReleasedCalculatedValueThatIsClearedIsNoLongerReleased() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        release(glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals("", glucoseValue());
        assertEquals(notStarted, statusOf(glucoseAnalysis));
    }

    /** The other part's value still needs a second look, so it is not lost. */
    @Test
    public void clearingOnePartOfAReleasedTestSendsThePartsThatRemainForValidation() {
        String entered = UUID.randomUUID().toString();
        String calculated = UUID.randomUUID().toString();
        jdbc.update(
                "INSERT INTO clinlims.test_result_component (id, test_id, code, label, result_type, is_primary,"
                        + " display_order) VALUES (?, ?, 'C', 'C', 'N', true, 0), (?, ?, 'D', 'D', 'N', false, 1)",
                entered, GLUCOSE_TEST, calculated, GLUCOSE_TEST);
        long enteredTestResult = insertTestResult(GLUCOSE_TEST, entered);
        insertTestResult(GLUCOSE_TEST, calculated);
        calculation(GLUCOSE_TEST, calculated, "*", "2");
        runCalculations();
        long enteredResult = next("result_seq");
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                + " VALUES (?, ?, ?, 'N', '7', NOW())", enteredResult, glucoseAnalysis, enteredTestResult);
        release(glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals("the calculated part is cleared", 1, (int) jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.result r JOIN clinlims.test_result tr ON tr.id = r.test_result_id"
                        + " WHERE r.analysis_id = ? AND tr.component_id = ? AND r.value = ''",
                Integer.class, glucoseAnalysis, calculated));
        assertEquals("7", valueOf(enteredResult));
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), statusOf(glucoseAnalysis));
    }

    @Test
    public void aReleasedCalculatedValueThatStaysTheSameStaysReleased() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        release(glucoseAnalysis);

        runCalculations();

        assertEquals(24.0, Double.parseDouble(glucoseValue()), 0.0);
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), statusOf(glucoseAnalysis));
    }

    /** The value is new, so nobody has checked it, but it corrects nothing. */
    @Test
    public void aCalculatedValueThatFillsAReleasedEmptyResultWaitsForValidation() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        release(glucoseAnalysis);
        printPatientReport();

        runCalculations();

        assertEquals(24.0, Double.parseDouble(glucoseValue()), 0.0);
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), statusOf(glucoseAnalysis));
        assertFalse("there was no value to correct", isCorrected(glucoseAnalysis));
        assertEquals(0, correctedNotes(glucoseAnalysis));
    }

    /** Same rule as a correction made by hand. */
    @Test
    public void aReplacedReleasedValueIsACorrectionOnlyWhenItWasReported() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        release(glucoseAnalysis);
        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();
        assertFalse("no report showed the old value", isCorrected(glucoseAnalysis));
        assertEquals("no amendment note before a report", 0, correctedNotes(glucoseAnalysis));

        release(glucoseAnalysis);
        printPatientReport();
        jdbc.update("UPDATE clinlims.result SET value = '20' WHERE id = ?", operandResult);
        runCalculations();
        assertTrue("a report showed the old value", isCorrected(glucoseAnalysis));
        assertEquals("the Amendment Rate report counts the corrected-result note", 1, correctedNotes(glucoseAnalysis));
    }

    private int correctedNotes(long analysisId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM clinlims.note WHERE reference_id = ? AND note_type = 'E' AND text = ?",
                Integer.class, analysisId, MessageUtil.getMessage("note.corrected.result"));
    }

    private boolean isCorrected(long analysisId) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT corrected FROM clinlims.analysis WHERE id = ?", Boolean.class, analysisId));
    }

    private void printPatientReport() {
        Object tracking = AopTestUtils.getTargetObject(SpringContext.getBean(IReportTrackingService.class));
        int typeId = Integer.parseInt((String) ReflectionTestUtils.getField(tracking, "PATIENT_DOCUMENT_TYPE_ID"));
        jdbc.update("INSERT INTO clinlims.document_type (id, name, description, lastupdated)"
                + " SELECT ?, 'patientReport', 'Patient report', now() WHERE NOT EXISTS"
                + " (SELECT 1 FROM clinlims.document_type WHERE id = ?)", typeId, typeId);
        jdbc.update(
                "INSERT INTO clinlims.document_track (id, table_id, row_id, document_type_id, report_generation_time,"
                        + " name) VALUES (nextval('clinlims.document_track_seq'), ?, ?, ?, NOW() + interval '1 second',"
                        + " 'CalcTarget')",
                Integer.valueOf(ensureReferenceTable("SAMPLE")), sampleId, typeId);
    }

    private void release(long analysisId) {
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric, released_date = NOW() WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Finalized), analysisId);
    }

    private String statusOf(long analysisId) {
        return jdbc.queryForObject("SELECT status_id::text FROM clinlims.analysis WHERE id = ?", String.class,
                analysisId);
    }

    /**
     * A rule writing one component of the analysis whose other component is entered
     * by hand keeps following that input when it is re-saved.
     */
    @Test
    public void aComponentCalculationFollowsItsInputOnTheSameAnalysis() {
        calculation(PCR_TEST, componentB, "+", "30");
        runCalculations();
        assertEquals(42.0, Double.parseDouble(componentBValue(pcrAnalysis)), 0.0);

        jdbc.update("UPDATE clinlims.result SET value = '20' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(50.0, Double.parseDouble(componentBValue(pcrAnalysis)), 0.0);
    }

    /**
     * Once someone saves a value over the calculated one, it is theirs: a later
     * change to the input notes the rule's value instead of replacing it.
     */
    @Test
    public void aCalculatedValueSavedByHandIsNoLongerRecalculated() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        long glucoseResult = jdbc.queryForObject("SELECT id FROM clinlims.result WHERE analysis_id = ?", Long.class,
                glucoseAnalysis);
        jdbc.update("UPDATE clinlims.result SET value = '50' WHERE id = ?", glucoseResult);
        runCalculations(glucoseResult);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals("50", valueOf(glucoseResult));
        assertEquals(1, internalNotes(glucoseAnalysis).stream().filter(note -> note.contains(" gave 30")).count());
    }

    private String glucoseValue() {
        return jdbc.queryForObject("SELECT value FROM clinlims.result WHERE analysis_id = ?", String.class,
                glucoseAnalysis);
    }

    /** A rule that agrees with what was entered has nothing to add. */
    @Test
    public void anEnteredValueTheRuleAgreesWithGetsNoNote() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long entered = enterGlucoseByHand("24");

        runCalculations(operandResult, entered);

        assertEquals("24", valueOf(entered));
        assertEquals(0, internalNotes(glucoseAnalysis).stream().filter(note -> note.contains(" gave ")).count());
    }

    @Test
    public void reportingDecimalsCannotHideADifferentCalculatedValue() {
        calculation(GLUCOSE_TEST, null, "*", "0.123");
        long entered = enterGlucoseByHand("1");
        jdbc.update("UPDATE clinlims.test_result SET reporting_decimal_places = 0 WHERE test_id = ?", GLUCOSE_TEST);

        runCalculations(operandResult, entered);

        assertEquals("1", valueOf(entered));
        assertEquals(1, internalNotes(glucoseAnalysis).stream()
                .filter(note -> note.contains(" gave 1.476") && note.contains("1 was kept")).count());
    }

    @Test
    public void reportingDecimalsCannotInventADifferenceFromTheCalculatedValue() {
        calculation(GLUCOSE_TEST, null, "*", "0.123");
        long entered = enterGlucoseByHand("1.4760");
        jdbc.update("UPDATE clinlims.test_result SET reporting_decimal_places = 0 WHERE test_id = ?", GLUCOSE_TEST);

        runCalculations(operandResult, entered);

        assertEquals("1.4760", valueOf(entered));
        assertEquals(0, internalNotes(glucoseAnalysis).stream().filter(note -> note.contains(" gave ")).count());
    }

    @Test
    public void aBlankCalculationNeverReplacesTheResultEnteredByHand() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long entered = enterGlucoseByHand("10");
        jdbc.update("UPDATE clinlims.result SET value = '' WHERE id = ?", operandResult);

        runCalculations();

        assertEquals("10", valueOf(entered));
    }

    @Test
    public void aStoredScriptCannotRunOrReplaceAnEnteredResult() {
        calculation(GLUCOSE_TEST, null, "+java.lang.System.setProperty('oe.calc.execution.test','x')+", "2");
        long entered = enterGlucoseByHand("10");
        runCalculations();
        assertEquals("10", valueOf(entered));
        org.junit.Assert.assertNull(System.getProperty("oe.calc.execution.test"));
        org.junit.Assert.assertTrue(testCalculatedUtil.getCalculatedResults().isEmpty());
    }

    @Test
    public void divisionByZeroDoesNotReplaceAnEnteredResult() {
        calculation(GLUCOSE_TEST, null, "/", "0");
        long entered = enterGlucoseByHand("10");
        runCalculations();
        assertEquals("10", valueOf(entered));
        org.junit.Assert.assertTrue(testCalculatedUtil.getCalculatedResults().isEmpty());
    }

    @Test
    public void patientAgeStillContributesToTheCalculatedValue() {
        addPatientAgeToTheOperand();
        runCalculations();
        assertEquals(52.0, calculatedGlucose(), 0.0);
    }

    @Test
    public void patientAgeIsTheAgeWhenTheSpecimenWasCollected() {
        bornOn("1966-03-03");
        jdbc.update("UPDATE clinlims.sample SET received_date = '2026-03-05' WHERE id = ?", sampleId);
        jdbc.update("UPDATE clinlims.sample_item SET collection_date = '2026-03-01' WHERE id = ?", itemId);
        addPatientAgeToTheOperand();

        runCalculations();
        assertEquals("12 + the age of 59 on the collection date", 71.0, calculatedGlucose(), 0.0);

        runCalculations();
        assertEquals("a later run keeps the same age", 71.0, calculatedGlucose(), 0.0);
    }

    /**
     * OGC-1821: reading a calculation's operations sorted the stored list, which
     * marked every active calculation as changed on each result save; the rule page
     * then refused its next save as changed by someone else.
     */
    @Test
    public void savingAResultLeavesTheCalculationUnchanged() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        Integer id = calculations.get(0);
        jdbc.update("UPDATE clinlims.calculation SET last_updated = TIMESTAMP '2026-01-01 00:00:00' WHERE id = ?", id);

        runCalculations();

        assertEquals("the calculation's version is not rewritten", Boolean.TRUE,
                jdbc.queryForObject(
                        "SELECT last_updated = TIMESTAMP '2026-01-01 00:00:00' FROM clinlims.calculation WHERE id = ?",
                        Boolean.class, id));
        assertEquals("the value is still written", 24.0, calculatedGlucose(), 0.0);
    }

    @Test
    public void patientAgeIsTheAgeWhenTheOrderWasReceivedWithoutACollectionDate() {
        bornOn("1966-03-03");
        jdbc.update("UPDATE clinlims.sample SET received_date = '2026-03-02' WHERE id = ?", sampleId);
        addPatientAgeToTheOperand();

        runCalculations();
        assertEquals("12 + the age of 59 on the received date", 71.0, calculatedGlucose(), 0.0);
    }

    @Test
    public void patientAgeIsTheAgeWhenTheReportedSpecimenWasCollected() {
        bornOn("1966-03-03");
        jdbc.update("UPDATE clinlims.sample_item SET collection_date = '2026-03-04' WHERE id = ?", itemId);
        long reportedItem = next("sample_item_seq");
        jdbc.update(
                "INSERT INTO clinlims.sample_item (id, sort_order, status_id, samp_id, typeosamp_id, collection_date)"
                        + " VALUES (?, 2, ?::numeric, ?, ?, '2026-03-01')",
                reportedItem, notStarted, sampleId, OTHER_SPECIMEN);
        addPatientAgeToTheOperand();
        reportOn(OTHER_SPECIMEN);

        runCalculations();
        assertEquals("12 + the age of 59 when the reported specimen was collected", 71.0, glucoseOn(OTHER_SPECIMEN),
                0.0);

        runCalculations();
        assertEquals("a later run keeps the same age", 71.0, glucoseOn(OTHER_SPECIMEN), 0.0);
    }

    @Test
    public void patientAgeUsesTheOrderDateWhenTheReportedSpecimenIsAdded() {
        bornOn("1966-03-03");
        jdbc.update("UPDATE clinlims.sample SET collection_date = '2026-03-01' WHERE id = ?", sampleId);
        jdbc.update("UPDATE clinlims.sample_item SET collection_date = '2026-03-04' WHERE id = ?", itemId);
        addPatientAgeToTheOperand();
        reportOn(OTHER_SPECIMEN);

        runCalculations();
        assertEquals("12 + the age of 59 on the order's collection date", 71.0, glucoseOn(OTHER_SPECIMEN), 0.0);

        runCalculations();
        assertEquals("a later run keeps the same age", 71.0, glucoseOn(OTHER_SPECIMEN), 0.0);
    }

    @Test
    public void ageDateUsesTheOrderWhenThereIsNoSampleItem() {
        Sample order = new Sample();
        order.setReceivedTimestamp(Timestamp.valueOf("2026-03-02 00:00:00"));

        assertEquals(order.getReceivedTimestamp(), TestCalculatedUtil.ageDate(null, order));
    }

    private void bornOn(String date) {
        jdbc.update("UPDATE clinlims.patient SET birth_date = ?, entered_birth_date = ? WHERE id = ?",
                Timestamp.valueOf(LocalDate.parse(date).atStartOfDay()),
                DateUtil.formatDateAsText(java.sql.Date.valueOf(date)), patientId);
    }

    private double calculatedGlucose() {
        return Double.parseDouble(jdbc.queryForObject("SELECT value FROM clinlims.result WHERE analysis_id = ?",
                String.class, glucoseAnalysis));
    }

    private void reportOn(long specimenType) {
        jdbc.update("UPDATE clinlims.calculation SET sample_id = ? WHERE id = ?", specimenType, calculations.get(0));
    }

    private double glucoseOn(long specimenType) {
        return Double.parseDouble(jdbc.queryForObject(
                "SELECT r.value FROM clinlims.result r JOIN clinlims.analysis a ON a.id = r.analysis_id"
                        + " JOIN clinlims.sample_item i ON i.id = a.sampitem_id WHERE a.test_id = ?"
                        + " AND i.samp_id = ? AND i.typeosamp_id = ?",
                String.class, GLUCOSE_TEST, sampleId, specimenType));
    }

    /**
     * OGC-1822: a calculation was kept once per order, so with two tubes of one
     * type the second tube's input replaced the first's and its value was written
     * on the first tube; the second got none.
     */
    @Test
    public void twoTubesOfOneTypeEachGetTheirOwnCalculatedValue() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondGlucose = insertAnalysis(GLUCOSE_TEST, notStarted, secondItem);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");

        runCalculations(operandResult, secondOperand);
        assertEquals(24.0, Double.parseDouble(valueOn(glucoseAnalysis)), 0.0);
        assertEquals(40.0, Double.parseDouble(valueOn(secondGlucose)), 0.0);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();
        assertEquals("the corrected tube follows its input", 30.0, Double.parseDouble(valueOn(glucoseAnalysis)), 0.0);
        assertEquals("the other tube keeps its value", 40.0, Double.parseDouble(valueOn(secondGlucose)), 0.0);
    }

    /**
     * OGC-1822: the same saved one tube at a time, for a value written into the
     * analysis it reads.
     */
    @Test
    public void twoTubesSavedOneAfterTheOtherEachGetTheirOwnComponentValue() {
        calculation(PCR_TEST, componentB, "+", "30");
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, tube(2));
        long secondOperand = operandOn(secondPcr, componentA, "20");

        runCalculations(operandResult);
        runCalculations(secondOperand);

        assertEquals(42.0, Double.parseDouble(componentBValue(pcrAnalysis)), 0.0);
        assertEquals(50.0, Double.parseDouble(componentBValue(secondPcr)), 0.0);
    }

    /**
     * OGC-1822: a resulting test the order does not carry is added on each tube.
     */
    @Test
    public void twoTubesOfOneTypeEachGetTheResultingTestOnTheirTube() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", glucoseAnalysis);
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");

        runCalculations(operandResult, secondOperand);
        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(List.of(itemId + "=30", secondItem + "=40"), glucoseByTube());
    }

    /**
     * A calculation reading one test on each of two tubes of a type still takes
     * both when neither tube carries the other's test, and its value goes where the
     * resulting test was ordered, whichever tube's result is read first.
     */
    @Test
    public void aCalculationReadingTwoTubesOfOneTypeTakesBoth() {
        pcrPlusGlucose();
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", glucoseAnalysis);
        long secondItem = tube(2);
        long glucose = enteredOn(insertAnalysis(GLUCOSE_TEST, notStarted, secondItem), "5");

        runCalculations(glucose, operandResult);

        assertEquals(17.0, Double.parseDouble(componentBValue(pcrAnalysis)), 0.0);
        assertEquals("no test added on the second tube", Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*)::int FROM clinlims.analysis WHERE sampitem_id = ? AND test_id = ?",
                        Integer.class, secondItem, PCR_TEST));
    }

    /**
     * A value calculated from two tubes, added as a test the order did not carry,
     * stays on the tube it was first written on when the other tube's input
     * changes.
     */
    @Test
    public void aValueFromTwoTubesStaysOnTheTubeItWasWrittenOn() {
        pcrPlusGlucoseInto(THIRD_TEST);
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", glucoseAnalysis);
        long secondItem = tube(2);
        long glucose = enteredOn(insertAnalysis(GLUCOSE_TEST, notStarted, secondItem), "5");

        runCalculations();
        runCalculations(glucose);
        assertEquals(List.of(itemId + "=17"), byTube(THIRD_TEST));

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations(glucose);
        assertEquals("the same tube, the new value", List.of(itemId + "=20"), byTube(THIRD_TEST));
    }

    /**
     * OGC-1822: with both tests on both tubes, a result saved on the second tube
     * joined the first tube's half-filled calculation, so each tube's value mixed
     * in the other tube's input and stayed wrong.
     */
    @Test
    public void twoTubesSavedOutOfOrderEachKeepTheirOwnInputs() {
        pcrPlusGlucose();
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondGlucose = insertAnalysis(GLUCOSE_TEST, notStarted, secondItem);

        runCalculations(operandResult);
        runCalculations(enteredOn(secondGlucose, "30"));
        runCalculations(operandOn(secondPcr, componentA, "200"));
        runCalculations(enteredOn(glucoseAnalysis, "1"));

        assertEquals("tube 1: 12 + 1", 13.0, Double.parseDouble(componentBValue(pcrAnalysis)), 0.0);
        assertEquals("tube 2: 200 + 30", 230.0, Double.parseDouble(componentBValue(secondPcr)), 0.0);
    }

    /**
     * OGC-1822: with the resulting test ordered on the first tube only, the second
     * tube's value used to replace the first tube's own.
     */
    @Test
    public void aTubeWithoutTheResultingTestDoesNotOverwriteTheOtherTubesValue() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "200");

        runCalculations(operandResult);
        runCalculations(secondOperand);

        assertEquals(List.of(itemId + "=24", secondItem + "=400"), glucoseByTube());
    }

    /** The same, both tubes saved at once. */
    @Test
    public void aTubeWithoutTheResultingTestDoesNotOverwriteTheOtherTubesValueInOneSave() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "200");

        runCalculations(operandResult, secondOperand);

        assertEquals(List.of(itemId + "=24", secondItem + "=400"), glucoseByTube());
    }

    /**
     * OGC-1822: a rejected input still counted as filled, so its repeat on another
     * tube started a calculation that never got the other input.
     */
    @Test
    public void aRejectedInputRepeatedOnAnotherTubeIsUsed() {
        pcrPlusGlucose();
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        jdbc.update("UPDATE clinlims.result SET value = '' WHERE id = ?", operandResult);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), pcrAnalysis);

        runCalculations(operandResult);
        runCalculations(operandOn(secondPcr, componentA, "200"));
        runCalculations(enteredOn(glucoseAnalysis, "1"));

        assertEquals("the repeat's 200 plus 1", 201.0, Double.parseDouble(componentBValue(secondPcr)), 0.0);
    }

    /**
     * OGC-1822: a rule reading two sample types, with two tubes of one and one of
     * the other. The single tube's input is shared; each tube of the first type
     * gets its own value on its own tube.
     */
    @Test
    public void aSharedInputOfAnotherTypeGivesEachTubeOfTheFirstTypeItsOwnValue() {
        pcrPlusGlucoseInto(THIRD_TEST, String.valueOf(OTHER_SPECIMEN));
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", glucoseAnalysis);
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");
        long otherTube = tube(3, OTHER_SPECIMEN);
        long glucose = enteredOn(insertAnalysis(GLUCOSE_TEST, notStarted, otherTube), "5");

        runCalculations(glucose);
        assertEquals(List.of(itemId + "=17", secondItem + "=25"), byTube(THIRD_TEST));

        jdbc.update("UPDATE clinlims.result SET value = '7' WHERE id = ?", glucose);
        runCalculations(glucose);
        assertEquals("the shared input reaches both tubes", List.of(itemId + "=19", secondItem + "=27"),
                byTube(THIRD_TEST));
        runCalculations(secondOperand);
        assertEquals(List.of(itemId + "=19", secondItem + "=27"), byTube(THIRD_TEST));
    }

    /**
     * OGC-1822: when one tube's input is cancelled, the value it gave that tube is
     * cleared, as a blanked input clears it, and the other tube keeps its own.
     */
    @Test
    public void aCancelledInputClearsOnlyItsOwnTubesValue() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondGlucose = insertAnalysis(GLUCOSE_TEST, notStarted, secondItem);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondOperand = operandOn(secondPcr, componentA, "20");
        runCalculations(operandResult, secondOperand);
        assertEquals(40.0, Double.parseDouble(valueOn(secondGlucose)), 0.0);

        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), secondPcr);
        runCalculations(secondOperand);

        assertEquals("the cancelled tube's value is cleared", "", valueOn(secondGlucose));
        assertEquals("the other tube keeps its value", 24.0, Double.parseDouble(valueOn(glucoseAnalysis)), 0.0);
    }

    /**
     * OGC-1822: saving one tube recalculates that tube; the other tube's value is
     * not written again, so its entered date, which turnaround reports read, stays
     * the one it got when it was calculated.
     */
    @Test
    public void savingOneTubeLeavesTheOtherTubesValueUntouched() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondGlucose = insertAnalysis(GLUCOSE_TEST, notStarted, secondItem);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");
        runCalculations(operandResult, secondOperand);
        jdbc.update("UPDATE clinlims.analysis SET entry_date = TIMESTAMPTZ '2026-01-01 00:00:00+00' WHERE id IN (?, ?)",
                secondGlucose, glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations(operandResult);

        assertEquals(30.0, Double.parseDouble(valueOn(glucoseAnalysis)), 0.0);
        assertEquals("the saved tube is entered again", Boolean.FALSE, enteredOnNewYear(glucoseAnalysis));
        assertEquals("tube 2 is not rewritten", Boolean.TRUE, enteredOnNewYear(secondGlucose));
        assertEquals(40.0, Double.parseDouble(valueOn(secondGlucose)), 0.0);
    }

    private Boolean enteredOnNewYear(long analysisId) {
        return jdbc.queryForObject(
                "SELECT entry_date = TIMESTAMPTZ '2026-01-01 00:00:00+00' FROM clinlims.analysis WHERE id = ?",
                Boolean.class, analysisId);
    }

    /**
     * OGC-1822: a value entered by hand on the second tube is kept, with a note,
     * while the first tube is calculated.
     */
    @Test
    public void aValueEnteredOnOneTubeIsKeptWhileTheOtherIsCalculated() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondGlucose = insertAnalysis(GLUCOSE_TEST, notStarted, secondItem);
        enteredOn(secondGlucose, "99");
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");

        runCalculations(operandResult, secondOperand);

        assertEquals(List.of(itemId + "=24", secondItem + "=99"), glucoseByTube());
        assertTrue("the second tube says what the rule gave",
                internalNotes(secondGlucose).stream().anyMatch(note -> note.contains("gave 40")));
    }

    /**
     * OGC-1822: per-tube values whose resulting test belongs on another sample type
     * would all land on one place, and nothing tells which tube's value it is. No
     * value is written there, and the value written while only one tube had the
     * input is cleared.
     */
    @Test
    public void tubesThatAllReportOnOnePlaceGiveNoValue() {
        Calculation calculation = new Calculation();
        calculation.setName("CalcTarget elsewhere " + System.nanoTime());
        calculation.setSampleId((int) OTHER_SPECIMEN);
        calculation.setTestId((int) GLUCOSE_TEST);
        calculation.setActive(true);
        calculation.setToggled(true);
        List<Operation> operations = new ArrayList<>();
        Operation reads = new Operation();
        reads.setOrder(0);
        reads.setType(Operation.OperationType.TEST_RESULT);
        reads.setValue(String.valueOf(PCR_TEST));
        reads.setSampleId(Integer.valueOf(specimen));
        reads.setComponentId(componentA);
        operations.add(reads);
        Operation times = new Operation();
        times.setOrder(1);
        times.setType(Operation.OperationType.MATH_FUNCTION);
        times.setValue("*");
        operations.add(times);
        Operation two = new Operation();
        two.setOrder(2);
        two.setType(Operation.OperationType.INTEGER);
        two.setValue("2");
        operations.add(two);
        calculation.setOperations(operations);
        calculations.add(calculationService.save(calculation).getId());
        long otherTube = tube(2, OTHER_SPECIMEN);
        long elsewhere = insertAnalysis(GLUCOSE_TEST, notStarted, otherTube);

        runCalculations();
        assertEquals(24.0, Double.parseDouble(valueOn(elsewhere)), 0.0);

        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, tube(3)), componentA, "20");
        runCalculations(secondOperand);

        assertEquals("no tube's value is written", "", valueOn(elsewhere));
        assertEquals("the specimen's own Glucose is untouched", Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*)::int FROM clinlims.result WHERE analysis_id = ?", Integer.class, glucoseAnalysis));
    }

    /**
     * OGC-1822 review: a tube that carries a test reads its own copy. While that
     * copy is pending, or after it is rejected, the tube has no value, rather than
     * one made with the other tube's copy.
     */
    @Test
    public void aTubeWithItsOwnInputPendingDoesNotBorrowTheOtherTubes() {
        pcrPlusGlucose();
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondOperand = operandOn(secondPcr, componentA, "20");
        long secondGlucose = enteredOn(insertAnalysis(GLUCOSE_TEST, notStarted, secondItem), "100");

        runCalculations(operandResult, secondOperand, secondGlucose);
        assertEquals("tube 1 waits for its own Glucose", List.of(), componentBValues(pcrAnalysis));
        assertEquals(List.of("120"), componentBValues(secondPcr));

        long firstGlucose = enteredOn(glucoseAnalysis, "1");
        runCalculations(firstGlucose);
        assertEquals(List.of("13"), componentBValues(pcrAnalysis));

        jdbc.update("UPDATE clinlims.result SET value = '' WHERE id = ?", firstGlucose);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.TechnicalRejected), glucoseAnalysis);
        runCalculations(firstGlucose);
        assertEquals("a rejected Glucose clears tube 1's value", List.of(""), componentBValues(pcrAnalysis));
        assertEquals(List.of("120"), componentBValues(secondPcr));
    }

    /** The same when each tube has only one of the two inputs so far. */
    @Test
    public void tubesEachMissingAnInputGiveNoValueFromTheOtherTube() {
        pcrPlusGlucose();
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondGlucose = enteredOn(insertAnalysis(GLUCOSE_TEST, notStarted, secondItem), "100");

        runCalculations(operandResult, secondGlucose);

        assertEquals(List.of(), componentBValues(pcrAnalysis));
        assertEquals(List.of(), componentBValues(secondPcr));
    }

    /**
     * OGC-1822 review: a calculated test the lab cancelled is left as it is when
     * another tube's input changes; it does not come back to the worklist under the
     * other tube's result.
     */
    @Test
    public void aCancelledTubesCalculatedTestStaysCancelled() {
        calculation(THIRD_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondOperand = operandOn(secondPcr, componentA, "20");
        runCalculations(operandResult, secondOperand);
        assertEquals(List.of(itemId + "=24", secondItem + "=40"), byTube(THIRD_TEST));
        long secondThird = analysisOf(THIRD_TEST, secondItem);
        String canceled = statusService.getStatusID(AnalysisStatus.Canceled);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id IN (?, ?)", canceled, secondPcr,
                secondThird);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations(operandResult);

        assertEquals(List.of(itemId + "=30", secondItem + "=40"), byTube(THIRD_TEST));
        assertEquals("still cancelled", canceled, statusOf(secondThird));
        assertEquals("its own tube's test stays its parent", Long.valueOf(secondPcr), parentOf(secondThird));
    }

    /**
     * A value cleared because its tube's input was cancelled keeps that tube's
     * result as the parent of its added test, rather than the other tube's.
     */
    @Test
    public void aClearedValueKeepsItsOwnTubesParent() {
        calculation(THIRD_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondOperand = operandOn(secondPcr, componentA, "20");
        runCalculations(operandResult, secondOperand);
        long secondThird = analysisOf(THIRD_TEST, secondItem);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), secondPcr);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations(operandResult);

        assertEquals(List.of(itemId + "=30", secondItem + "="), byTube(THIRD_TEST));
        assertEquals(Long.valueOf(secondPcr), parentOf(secondThird));
    }

    /** The same for a calculated test on a rejected tube. */
    @Test
    public void aRejectedTubesCalculatedTestIsLeftAlone() {
        calculation(THIRD_TEST, null, "*", "2");
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");
        runCalculations(operandResult, secondOperand);
        long secondThird = analysisOf(THIRD_TEST, secondItem);
        String before = statusOf(secondThird);
        jdbc.update("UPDATE clinlims.sample_item SET rejected = true WHERE id = ?", secondItem);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations(operandResult);

        assertEquals(List.of(itemId + "=30", secondItem + "=40"), byTube(THIRD_TEST));
        assertEquals(before, statusOf(secondThird));
    }

    /**
     * Nor does correcting its own tube's input bring a cancelled calculated test
     * back.
     */
    @Test
    public void aCancelledCalculatedTestIsNotRevivedByItsOwnInput() {
        calculation(THIRD_TEST, null, "*", "2");
        runCalculations();
        long third = analysisOf(THIRD_TEST, itemId);
        String canceled = statusService.getStatusID(AnalysisStatus.Canceled);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?", canceled, third);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(canceled, statusOf(third));
        assertEquals(List.of(itemId + "=24"), byTube(THIRD_TEST));
    }

    /**
     * OGC-1822 review: rules ran in whatever order they were read, so a rule
     * reading another rule's result could run first and read the value from before
     * the correction. It now runs after the rule that writes its input.
     */
    @Test
    public void aRuleReadingAnotherRulesResultRunsAfterIt() {
        pcrPlusGlucoseInto(THIRD_TEST);
        calculation(GLUCOSE_TEST, null, "*", "2");

        runCalculations();
        assertEquals(List.of(itemId + "=24"), glucoseByTube());
        assertEquals("12 + 24", List.of(itemId + "=36"), byTube(THIRD_TEST));

        jdbc.update("UPDATE clinlims.result SET value = '11' WHERE id = ?", operandResult);
        runCalculations();
        assertEquals(List.of(itemId + "=22"), glucoseByTube());
        assertEquals("11 + 22", List.of(itemId + "=33"), byTube(THIRD_TEST));
    }

    /**
     * OGC-1822 review: a single value fills the resulting test the order carries on
     * another tube of the type, rather than adding a second one on the input's
     * tube.
     */
    @Test
    public void aSingleValueFillsTheResultingTestOrderedOnAnotherTube() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("DELETE FROM clinlims.result WHERE id = ?", operandResult);
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", pcrAnalysis);
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");

        runCalculations(secondOperand);

        assertEquals(List.of(itemId + "=40"), glucoseByTube());
    }

    /**
     * OGC-1822 review round 2: with the resulting test ordered on tube 1 and its
     * input on tube 2, cancelling that test and correcting the input added a new
     * one on tube 2. The value the lab cancelled stays cancelled.
     */
    @Test
    public void aCancelledResultTestOnAnotherTubeIsNotAddedAgain() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("DELETE FROM clinlims.result WHERE id = ?", operandResult);
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", pcrAnalysis);
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");
        runCalculations(secondOperand);
        assertEquals(List.of(itemId + "=40"), glucoseByTube());
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '25' WHERE id = ?", secondOperand);
        runCalculations(secondOperand);

        assertEquals("no Glucose is added", List.of(itemId + "=40"), glucoseByTube());
    }

    /**
     * A calculated test the lab cancelled and then ordered again on the same tube
     * is filled when its input changes; the cancelled one keeps its value.
     */
    @Test
    public void aCalculatedTestOrderedAgainIsFilled() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);
        long again = insertAnalysis(GLUCOSE_TEST, notStarted);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals("the cancelled one keeps its value", "24", plain(valueOn(glucoseAnalysis)));
        assertEquals("the one ordered again is filled", "30", plain(valueOn(again)));
    }

    /**
     * A calculated test rejected with "Reject result" is a rejected test too: its
     * input's correction does not write into it.
     */
    @Test
    public void aRejectedCalculatedTestIsNotWrittenAgain() {
        calculation(THIRD_TEST, null, "*", "2");
        runCalculations();
        long third = analysisOf(THIRD_TEST, itemId);
        String rejected = statusService.getStatusID(AnalysisStatus.TechnicalRejected);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?", rejected, third);
        jdbc.update("UPDATE clinlims.result SET value = '' WHERE analysis_id = ?", third);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(List.of(itemId + "="), byTube(THIRD_TEST));
        assertEquals(rejected, statusOf(third));
    }

    /**
     * OGC-1822 walk of review round 2: "Reject result" is a save of the calculated
     * result, and a save let the calculation go of the result as typed by hand, so
     * the next correction of the input wrote into the rejected test (21 then 7 gave
     * 14 on a Technical Rejected test).
     */
    @Test
    public void aCalculatedTestRejectedOnTheResultsPageIsNotWrittenAgain() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        rejectOnTheResultsPage(glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '7' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(List.of(itemId + "="), glucoseByTube());
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalRejected), statusOf(glucoseAnalysis));
    }

    /**
     * With the resulting test ordered on tube 1 and its input on tube 2, rejecting
     * the test on the Results page and correcting the input added a new one on tube
     * 2, as cancelling it did.
     */
    @Test
    public void aCalculatedTestRejectedOnAnotherTubeIsNotAddedAgain() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("DELETE FROM clinlims.result WHERE id = ?", operandResult);
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", pcrAnalysis);
        long secondItem = tube(2);
        long secondOperand = operandOn(insertAnalysis(PCR_TEST, notStarted, secondItem), componentA, "20");
        runCalculations(secondOperand);
        assertEquals(List.of(itemId + "=40"), glucoseByTube());
        rejectOnTheResultsPage(glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '25' WHERE id = ?", secondOperand);
        runCalculations(secondOperand);

        assertEquals("no Glucose is added", List.of(itemId + "="), glucoseByTube());
    }

    /**
     * A calculated test rejected and then ordered again on the same tube: the one
     * ordered again is filled, and the rejected one stays empty.
     */
    @Test
    public void aCalculatedTestRejectedAndOrderedAgainFillsTheNewOne() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        rejectOnTheResultsPage(glucoseAnalysis);
        long again = insertAnalysis(GLUCOSE_TEST, notStarted);

        jdbc.update("UPDATE clinlims.result SET value = '15' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals("the rejected one stays empty", "", plain(valueOn(glucoseAnalysis)));
        assertEquals("the one ordered again is filled", "30", plain(valueOn(again)));
    }

    /**
     * A row already let go by such a save before this fix still does not write into
     * the rejected test it had written.
     */
    @Test
    public void aRowLetGoByARejectionDoesNotWriteIntoTheRejectedTest() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.TechnicalRejected), glucoseAnalysis);
        jdbc.update("UPDATE clinlims.result SET value = '' WHERE analysis_id = ?", glucoseAnalysis);
        jdbc.update("UPDATE clinlims.result_calculation SET result_id = NULL WHERE result_id ="
                + " (SELECT id FROM clinlims.result WHERE analysis_id = ?)", glucoseAnalysis);

        jdbc.update("UPDATE clinlims.result SET value = '7' WHERE id = ?", operandResult);
        runCalculations();

        assertEquals(List.of(itemId + "="), glucoseByTube());
    }

    /**
     * The resulting test the lab cancelled before its input had a value is not
     * added back as a calculated test on that tube.
     */
    @Test
    public void aCalculatedTestCancelledBeforeItsInputIsNotAddedBack() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);

        runCalculations();

        assertEquals(List.of(), glucoseByTube());
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*)::int FROM clinlims.analysis a JOIN"
                        + " clinlims.sample_item i ON i.id = a.sampitem_id WHERE a.test_id = ? AND i.samp_id = ?",
                        Integer.class, GLUCOSE_TEST, sampleId));
    }

    /**
     * OGC-1822 review round 3: with Glucose cancelled on tube 1, rejecting its
     * input on tube 2 and typing it again added a Glucose on tube 2. The rejection
     * left the cancelled row reading nothing, so the input typed again matched no
     * row.
     */
    @Test
    public void aCancelledResultTestStaysOffWhenItsInputIsRejectedAndEnteredAgain() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondOperand = inputOnTubeTwo("20");
        runCalculations(secondOperand);
        assertEquals(List.of(itemId + "=40"), glucoseByTube());
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);
        rejectOnTheResultsPage(analysisOfResult(secondOperand));

        enterAgain(secondOperand, "25");
        runCalculations(secondOperand);

        assertEquals("no Glucose is added", List.of(itemId + "=40"), glucoseByTube());
    }

    /** The same with Glucose rejected on the Results page rather than cancelled. */
    @Test
    public void aRejectedResultTestStaysOffWhenItsInputIsRejectedAndEnteredAgain() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondOperand = inputOnTubeTwo("20");
        runCalculations(secondOperand);
        rejectOnTheResultsPage(glucoseAnalysis);
        rejectOnTheResultsPage(analysisOfResult(secondOperand));

        enterAgain(secondOperand, "25");
        runCalculations(secondOperand);

        assertEquals("no Glucose is added", List.of(itemId + "="), glucoseByTube());
    }

    /**
     * The same with a rule reading two tests, the second rejected and typed again:
     * the value was left waiting on a new row for tube 2, which then wrote.
     */
    @Test
    public void aCancelledResultTestStaysOffWhenAnotherInputIsRejectedAndEnteredAgain() {
        sum(GLUCOSE_TEST, null, THIRD_TEST);
        long secondOperand = inputOnTubeTwo("3");
        long third = resultOn(insertAnalysis(THIRD_TEST, notStarted, analysisTube(secondOperand)), THIRD_TEST, "10");
        runCalculations(secondOperand, third);
        assertEquals(List.of(itemId + "=13"), glucoseByTube());
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);
        rejectOnTheResultsPage(analysisOfResult(third));

        enterAgain(third, "10");
        runCalculations(third);

        assertEquals("no Glucose is added", List.of(itemId + "=13"), glucoseByTube());
    }

    /**
     * OGC-1822 review round 3: two coded rules write one test, Positive when the
     * input is 10 or more and Negative when it is 9 or less. With the Negative
     * written on tube 1 and that test cancelled, correcting the input on tube 2
     * added a Positive there: the rule that had not written yet only looked at tube
     * 2.
     */
    @Test
    public void aSecondCodedRuleDoesNotAddATestTakenOffAnotherTube() {
        long[] answers = codedPair();
        long third = insertAnalysis(THIRD_TEST, notStarted);
        long secondOperand = inputOnTubeTwo("6");
        runCalculations(secondOperand);
        assertEquals(List.of(itemId + "=" + answers[1]), byTube(THIRD_TEST));
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), third);

        jdbc.update("UPDATE clinlims.result SET value = '21' WHERE id = ?", secondOperand);
        runCalculations(secondOperand);

        assertEquals("no Positive is added", List.of(itemId + "=" + answers[1]), byTube(THIRD_TEST));
    }

    /**
     * The resulting test cancelled on tube 1 before its input on tube 2 had a value
     * is not added on tube 2 either.
     */
    @Test
    public void aResultTestCancelledBeforeItsInputOnAnotherTubeIsNotAdded() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);
        long secondOperand = inputOnTubeTwo("20");

        runCalculations(secondOperand);

        assertEquals(List.of(), glucoseByTube());
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*)::int FROM clinlims.analysis a JOIN"
                        + " clinlims.sample_item i ON i.id = a.sampitem_id WHERE a.test_id = ? AND i.samp_id = ?",
                        Integer.class, GLUCOSE_TEST, sampleId));
    }

    /**
     * A resulting test on a rejected tube was taken off with its specimen, not by
     * itself: the value goes on the tube collected again.
     */
    @Test
    public void aResultTestOnARejectedTubeIsAddedOnTheTubeCollectedAgain() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondOperand = inputOnTubeTwo("20");
        jdbc.update("UPDATE clinlims.sample_item SET rejected = true WHERE id = ?", itemId);

        runCalculations(secondOperand);

        assertEquals(List.of(analysisTube(secondOperand) + "=40"), glucoseByTube());
    }

    /**
     * A resulting test cancelled on a tube of a type the calculation does not
     * report on is not where the value goes, and does not stop it.
     */
    @Test
    public void aResultTestCancelledOnAnotherSpecimenTypeDoesNotStopTheValue() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        jdbc.update("UPDATE clinlims.analysis SET sampitem_id = ?, status_id = ?::numeric WHERE id = ?",
                tube(2, OTHER_SPECIMEN), statusService.getStatusID(AnalysisStatus.Canceled), glucoseAnalysis);

        runCalculations();

        assertEquals(List.of(itemId + "=24"), glucoseByTube());
    }

    /**
     * OGC-1822 review round 3: one save that corrected the input and rejected the
     * calculated test wrote the corrected value into the rejected test. Storing the
     * rejection detached the copy of the test the calculated result still pointed
     * at, so the rule saw it as it was before.
     */
    @Test
    public void oneSaveCorrectingTheInputAndRejectingTheResultTestLeavesItEmpty() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        runCalculations();
        assertEquals(List.of(itemId + "=24"), glucoseByTube());

        oneSaveCorrectingAndRejecting(operandResult, "7", glucoseAnalysis);

        assertEquals(List.of(itemId + "="), glucoseByTube());
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalRejected), statusOf(glucoseAnalysis));
    }

    /** The same with the input on tube 2: no Glucose is added there. */
    @Test
    public void oneSaveCorrectingTheInputAndRejectingTheResultTestOnAnotherTubeAddsNone() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        long secondOperand = inputOnTubeTwo("20");
        runCalculations(secondOperand);
        assertEquals(List.of(itemId + "=40"), glucoseByTube());

        oneSaveCorrectingAndRejecting(secondOperand, "7", glucoseAnalysis);

        assertEquals("no Glucose is added", List.of(itemId + "="), glucoseByTube());
    }

    /**
     * OGC-1822 review round 3: a results save reads every active rule, and reading
     * a rule's operations sorted its stored list in place, so every save rewrote
     * every rule and moved its version; two saves at once then refused each other.
     */
    @Test
    public void aSaveDoesNotRewriteTheRulesItReads() {
        calculation(GLUCOSE_TEST, null, "*", "2");
        calculation(THIRD_TEST, null, "*", "3");
        List<String> before = ruleVersions();

        runCalculations();

        assertEquals(List.of(itemId + "=24"), glucoseByTube());
        assertEquals(before, ruleVersions());
    }

    private List<String> ruleVersions() {
        return jdbc.queryForList("SELECT id || '@' || last_updated FROM clinlims.calculation WHERE name LIKE"
                + " 'CalcTarget%' ORDER BY id", String.class);
    }

    /**
     * The order's PCR moved to a second tube: the first tube keeps only Glucose.
     * Returns the PCR component A result on tube 2.
     */
    private long inputOnTubeTwo(String value) {
        jdbc.update("DELETE FROM clinlims.result WHERE id = ?", operandResult);
        jdbc.update("DELETE FROM clinlims.analysis WHERE id = ?", pcrAnalysis);
        return operandOn(insertAnalysis(PCR_TEST, notStarted, tube(2)), componentA, value);
    }

    private long analysisOfResult(long resultId) {
        return jdbc.queryForObject("SELECT analysis_id FROM clinlims.result WHERE id = ?", Long.class, resultId);
    }

    private long analysisTube(long resultId) {
        return jdbc.queryForObject("SELECT a.sampitem_id FROM clinlims.analysis a JOIN clinlims.result r"
                + " ON r.analysis_id = a.id WHERE r.id = ?", Long.class, resultId);
    }

    /**
     * Typing a value on a result rejected on the Results page: the result takes it
     * and its test leaves Technical Rejected.
     */
    private void enterAgain(long resultId, String value) {
        jdbc.update("UPDATE clinlims.result SET value = ? WHERE id = ?", value, resultId);
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = ?",
                statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), analysisOfResult(resultId));
    }

    /**
     * Makes the third test coded, with two rules on PCR component A writing it:
     * Positive from 10 up, Negative up to 9. Returns { Positive, Negative }.
     */
    private long[] codedPair() {
        jdbc.update("DELETE FROM clinlims.test_result WHERE test_id = ?", THIRD_TEST);
        long[] answers = new long[2];
        String[] names = { "CalcTarget Positive", "CalcTarget Negative" };
        for (int i = 0; i < 2; i++) {
            answers[i] = next("dictionary_seq");
            jdbc.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated) VALUES (?, ?, 'Y',"
                    + " NOW())", answers[i], names[i]);
            jdbc.update(
                    "INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, sort_order, is_active,"
                            + " lastupdated) VALUES (nextval('clinlims.test_result_seq'), ?, 'D', ?, ?, true, NOW())",
                    THIRD_TEST, String.valueOf(answers[i]), i + 1);
        }
        codedRule(answers[0], ">=", "10");
        codedRule(answers[1], "<=", "9");
        return answers;
    }

    private void codedRule(long answer, String comparison, String bound) {
        Calculation calculation = new Calculation();
        calculation.setName("CalcTarget coded " + answer + " " + System.nanoTime());
        calculation.setSampleId(Integer.valueOf(specimen));
        calculation.setTestId((int) THIRD_TEST);
        calculation.setResult(String.valueOf(answer));
        calculation.setActive(true);
        calculation.setToggled(true);
        List<Operation> operations = new ArrayList<>();
        Operation pcr = new Operation();
        pcr.setOrder(0);
        pcr.setType(Operation.OperationType.TEST_RESULT);
        pcr.setValue(String.valueOf(PCR_TEST));
        pcr.setSampleId(Integer.valueOf(specimen));
        pcr.setComponentId(componentA);
        operations.add(pcr);
        Operation compare = new Operation();
        compare.setOrder(1);
        compare.setType(Operation.OperationType.MATH_FUNCTION);
        compare.setValue(comparison);
        operations.add(compare);
        Operation limit = new Operation();
        limit.setOrder(2);
        limit.setType(Operation.OperationType.INTEGER);
        limit.setValue(bound);
        operations.add(limit);
        calculation.setOperations(operations);
        calculations.add(calculationService.save(calculation).getId());
    }

    /**
     * One save of two rows, as the LogbookResults save makes it: the rows were
     * loaded with the page; the save stores each result, then each analysis, then
     * runs the rules on the results. The input is corrected and the calculated test
     * rejected in that one save.
     */
    private void oneSaveCorrectingAndRejecting(long operand, String value, long rejectedAnalysis) {
        String rejectedResult = jdbc.queryForObject("SELECT id::text FROM clinlims.result WHERE analysis_id = ?",
                String.class, rejectedAnalysis);
        jdbc.update("UPDATE clinlims.sample_item SET lastupdated = NOW() WHERE samp_id = ? AND lastupdated IS NULL",
                sampleId);
        List<Result> loadedByThePage = new TransactionTemplate(transactionManager).execute(status -> {
            List<Result> results = new ArrayList<>();
            for (String id : List.of(String.valueOf(operand), rejectedResult)) {
                Result result = resultService.get(id);
                Hibernate.initialize(result.getTestResult());
                Hibernate.initialize(result.getAnalysis());
                Hibernate.initialize(result.getAnalysis().getTest());
                Hibernate.initialize(result.getAnalysis().getSampleItem());
                Hibernate.initialize(result.getAnalysis().getSampleItem().getSample());
                results.add(result);
            }
            return results;
        });
        loadedByThePage.get(0).setValue(value);
        loadedByThePage.get(1).setValue("");
        Analysis rejectedByThePage = loadedByThePage.get(1).getAnalysis();
        rejectedByThePage.setStatusId(statusService.getStatusID(AnalysisStatus.TechnicalRejected));
        rejectedByThePage.setSysUserId(userId);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (Result loaded : loadedByThePage) {
                Result saved = resultService.get(loaded.getId());
                saved.setValue(loaded.getValue());
                saved.setSysUserId(userId);
                resultService.update(saved);
            }
            analysisService.update(rejectedByThePage);
            List<ResultSet> resultSets = new ArrayList<>();
            for (Result loaded : loadedByThePage) {
                resultSets.add(new ResultSet(loaded, null, null, patientService.get(String.valueOf(patientId)),
                        sampleService.get(String.valueOf(sampleId)), new HashMap<>(), false));
            }
            testCalculatedUtil.addNewTestsToDBForCalculatedTests(resultSets, userId);
        });
    }

    /**
     * The save "Reject result" makes, as the Results page makes it: the page loads
     * the result before the save, and the save marks the analysis Technical
     * Rejected, clears the value and runs the rules on that result, whose analysis
     * is still the copy loaded before the rejection.
     */
    private void rejectOnTheResultsPage(long analysisId) {
        String resultId = jdbc.queryForObject("SELECT id::text FROM clinlims.result WHERE analysis_id = ?",
                String.class, analysisId);
        Result loadedByThePage = new TransactionTemplate(transactionManager).execute(status -> {
            Result result = resultService.get(resultId);
            Hibernate.initialize(result.getTestResult());
            Hibernate.initialize(result.getAnalysis());
            Hibernate.initialize(result.getAnalysis().getTest());
            Hibernate.initialize(result.getAnalysis().getSampleItem());
            Hibernate.initialize(result.getAnalysis().getSampleItem().getSample());
            return result;
        });
        loadedByThePage.setValue("");
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Analysis analysis = analysisService.get(String.valueOf(analysisId));
            analysis.setStatusId(statusService.getStatusID(AnalysisStatus.TechnicalRejected));
            analysis.setSysUserId(userId);
            analysisService.update(analysis);
            Result saved = resultService.get(resultId);
            saved.setValue("");
            saved.setSysUserId(userId);
            resultService.update(saved);
            testCalculatedUtil.addNewTestsToDBForCalculatedTests(
                    List.of(new ResultSet(loadedByThePage, null, null, patientService.get(String.valueOf(patientId)),
                            sampleService.get(String.valueOf(sampleId)), new HashMap<>(), false)),
                    userId);
        });
    }

    /**
     * OGC-1822 review round 2: a value another rule rewrote in the same save counts
     * as changed, so a rule reading it on the other tube recalculates. One save
     * changed tube 1's input and the shared input; tube 2's Glucose moved, but the
     * rule reading it kept its old value.
     */
    @Test
    public void aValueRewrittenByAnotherRuleInTheSameSaveIsReadAgain() {
        sum(GLUCOSE_TEST, null, THIRD_TEST);
        pcrPlusGlucose();
        long secondItem = tube(2);
        long secondPcr = insertAnalysis(PCR_TEST, notStarted, secondItem);
        long secondOperand = operandOn(secondPcr, componentA, "2");
        insertAnalysis(GLUCOSE_TEST, notStarted, secondItem);
        jdbc.update("UPDATE clinlims.result SET value = '1' WHERE id = ?", operandResult);
        long shared = resultOn(insertAnalysis(THIRD_TEST, notStarted), THIRD_TEST, "10");
        runCalculations(operandResult, secondOperand, shared);
        assertEquals(List.of(itemId + "=11", secondItem + "=12"), glucoseByTube());
        assertEquals(List.of("12"), componentBValues(pcrAnalysis));
        assertEquals(List.of("14"), componentBValues(secondPcr));

        jdbc.update("UPDATE clinlims.result SET value = '3' WHERE id = ?", operandResult);
        jdbc.update("UPDATE clinlims.result SET value = '20' WHERE id = ?", shared);
        runCalculations(operandResult, shared);

        assertEquals(List.of(itemId + "=23", secondItem + "=22"), glucoseByTube());
        assertEquals("3 + 23", List.of("26"), componentBValues(pcrAnalysis));
        assertEquals("2 + 22", List.of("24"), componentBValues(secondPcr));
    }

    /**
     * PCR component A plus another test on the specimen, written to a test's
     * primary.
     */
    private void sum(long resultingTest, String destinationComponent, long secondTest) {
        Calculation calculation = new Calculation();
        calculation.setName("CalcTarget sum of " + secondTest + " " + System.nanoTime());
        calculation.setSampleId(Integer.valueOf(specimen));
        calculation.setTestId((int) resultingTest);
        calculation.setComponentId(destinationComponent);
        calculation.setActive(true);
        calculation.setToggled(true);
        List<Operation> operations = new ArrayList<>();
        Operation pcr = new Operation();
        pcr.setOrder(0);
        pcr.setType(Operation.OperationType.TEST_RESULT);
        pcr.setValue(String.valueOf(PCR_TEST));
        pcr.setSampleId(Integer.valueOf(specimen));
        pcr.setComponentId(componentA);
        operations.add(pcr);
        Operation plus = new Operation();
        plus.setOrder(1);
        plus.setType(Operation.OperationType.MATH_FUNCTION);
        plus.setValue("+");
        operations.add(plus);
        Operation other = new Operation();
        other.setOrder(2);
        other.setType(Operation.OperationType.TEST_RESULT);
        other.setValue(String.valueOf(secondTest));
        other.setSampleId(Integer.valueOf(specimen));
        operations.add(other);
        calculation.setOperations(operations);
        calculations.add(calculationService.save(calculation).getId());
    }

    private long resultOn(long analysis, long test, String value) {
        long id = next("result_seq");
        jdbc.update(
                "INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                        + " VALUES (?, ?, (SELECT id FROM clinlims.test_result WHERE test_id = ?), 'N', ?, NOW())",
                id, analysis, test, value);
        return id;
    }

    private long analysisOf(long test, long item) {
        return jdbc.queryForObject("SELECT id FROM clinlims.analysis WHERE test_id = ? AND sampitem_id = ?", Long.class,
                test, item);
    }

    private Long parentOf(long analysisId) {
        return jdbc.queryForObject("SELECT parent_analysis_id FROM clinlims.analysis WHERE id = ?", Long.class,
                analysisId);
    }

    /** The component B values recorded on the analysis, "" for a cleared one. */
    private List<String> componentBValues(long analysisId) {
        return jdbc.query(
                "SELECT r.value FROM clinlims.result r JOIN clinlims.test_result tr ON tr.id = r.test_result_id"
                        + " WHERE r.analysis_id = ? AND tr.component_id = ?",
                (row, n) -> plain(row.getString(1)), analysisId, componentB);
    }

    private static String plain(String value) {
        return value == null || value.isBlank() ? ""
                : new java.math.BigDecimal(value).stripTrailingZeros().toPlainString();
    }

    /** A second tube of the order's specimen type. */
    private long tube(int sortOrder) {
        return tube(sortOrder, SPECIMEN);
    }

    private long tube(int sortOrder, long type) {
        long item = next("sample_item_seq");
        jdbc.update("INSERT INTO clinlims.sample_item (id, sort_order, status_id, samp_id, typeosamp_id)"
                + " VALUES (?, ?, ?::numeric, ?, ?)", item, sortOrder, notStarted, sampleId, type);
        return item;
    }

    private long operandOn(long analysis, String component, String value) {
        long id = next("result_seq");
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                + " VALUES (?, ?, (SELECT id FROM clinlims.test_result WHERE test_id = ? AND component_id = ?), 'N',"
                + " ?, NOW())", id, analysis, PCR_TEST, component, value);
        return id;
    }

    private long enteredOn(long glucose, String value) {
        long id = next("result_seq");
        jdbc.update(
                "INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                        + " VALUES (?, ?, (SELECT id FROM clinlims.test_result WHERE test_id = ?), 'N', ?, NOW())",
                id, glucose, GLUCOSE_TEST, value);
        return id;
    }

    private String valueOn(long analysisId) {
        return jdbc.queryForObject("SELECT value FROM clinlims.result WHERE analysis_id = ?", String.class, analysisId);
    }

    /** Each Glucose result of the order as "tube=value", in tube order. */
    private List<String> glucoseByTube() {
        return byTube(GLUCOSE_TEST);
    }

    /** Each result of the test on the order as "tube=value", in tube order. */
    private List<String> byTube(long test) {
        return jdbc.query(
                "SELECT a.sampitem_id, r.value FROM clinlims.result r JOIN clinlims.analysis a ON a.id = r.analysis_id"
                        + " JOIN clinlims.sample_item i ON i.id = a.sampitem_id WHERE a.test_id = ? AND i.samp_id = ?"
                        + " ORDER BY i.sort_order",
                (row, n) -> row.getLong(1) + "=" + plain(row.getString(2)), test, sampleId);
    }

    /** PCR component A plus Glucose, written to PCR component B. */
    private void pcrPlusGlucose() {
        pcrPlusGlucose(PCR_TEST, componentB);
    }

    /** PCR component A plus Glucose, written to another test's primary. */
    private void pcrPlusGlucoseInto(long resultingTest) {
        pcrPlusGlucose(resultingTest, null);
    }

    /** The same, with Glucose read on another sample type. */
    private void pcrPlusGlucoseInto(long resultingTest, String glucoseType) {
        pcrPlusGlucose(resultingTest, null, glucoseType);
    }

    private void pcrPlusGlucose(long resultingTest, String destinationComponent) {
        pcrPlusGlucose(resultingTest, destinationComponent, specimen);
    }

    private void pcrPlusGlucose(long resultingTest, String destinationComponent, String glucoseType) {
        Calculation calculation = new Calculation();
        calculation.setName("CalcTarget pcr plus glucose " + System.nanoTime());
        calculation.setSampleId(Integer.valueOf(specimen));
        calculation.setTestId((int) resultingTest);
        calculation.setComponentId(destinationComponent);
        calculation.setActive(true);
        calculation.setToggled(true);
        List<Operation> operations = new ArrayList<>();
        Operation pcr = new Operation();
        pcr.setOrder(0);
        pcr.setType(Operation.OperationType.TEST_RESULT);
        pcr.setValue(String.valueOf(PCR_TEST));
        pcr.setSampleId(Integer.valueOf(specimen));
        pcr.setComponentId(componentA);
        operations.add(pcr);
        Operation plus = new Operation();
        plus.setOrder(1);
        plus.setType(Operation.OperationType.MATH_FUNCTION);
        plus.setValue("+");
        operations.add(plus);
        Operation glucose = new Operation();
        glucose.setOrder(2);
        glucose.setType(Operation.OperationType.TEST_RESULT);
        glucose.setValue(String.valueOf(GLUCOSE_TEST));
        glucose.setSampleId(Integer.valueOf(glucoseType));
        operations.add(glucose);
        calculation.setOperations(operations);
        calculations.add(calculationService.save(calculation).getId());
    }

    private void addPatientAgeToTheOperand() {
        calculation(GLUCOSE_TEST, null, "+", "0");
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Calculation calculation = calculationService.get(calculations.get(0));
            Operation age = calculation.getOperations().get(2);
            age.setType(Operation.OperationType.PATIENT_ATTRIBUTE);
            age.setValue("AGE");
            calculationService.update(calculation);
        });
    }
}
