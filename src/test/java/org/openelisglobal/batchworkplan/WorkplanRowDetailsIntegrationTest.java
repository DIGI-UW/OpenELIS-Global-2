package org.openelisglobal.batchworkplan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.batchworkplan.dao.BatchWorkplanDAO;
import org.openelisglobal.batchworkplan.form.BatchWorkplanItemResponse;
import org.openelisglobal.batchworkplan.service.BatchWorkplanService;
import org.openelisglobal.batchworkplan.service.WorkplanRowDetails;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplan;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplanItem;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplanStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.patient.service.PatientServiceImpl;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * OGC-1807: what a workplan row shows beside its test. A test is nonconforming
 * by the rule the Results and legacy Workplan pages use (a QA event on its
 * specimen, or on the order with no specimen named, or a nonconformity event on
 * its specimen), not only by the retired nonconforming status; the subject
 * number and next visit date come with the row only while their Workplan print
 * setting is on.
 */
public class WorkplanRowDetailsIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String ACTOR = "1";

    @Autowired
    private WorkplanRowDetails rowDetails;

    @Autowired
    private BatchWorkplanService batchWorkplanService;

    @Autowired
    private BatchWorkplanDAO batchWorkplanDAO;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private TestService testService;

    @Autowired
    private javax.sql.DataSource dataSource;

    private JdbcTemplate jdbc;
    private String statusId;
    private String testId;
    private String subjectSetting;
    private String nextVisitSetting;
    private final List<Long> samples = new ArrayList<>();
    private final List<Long> persons = new ArrayList<>();
    private final List<Long> batches = new ArrayList<>();
    private boolean addedSubjectType;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/panel-item.xml");
        jdbc = new JdbcTemplate(dataSource);
        statusId = jdbc.queryForObject("SELECT id FROM clinlims.status_of_sample ORDER BY id LIMIT 1", String.class);
        testId = testService.getAllActiveTests(false).get(0).getId();
        ConfigurationProperties config = ConfigurationProperties.getInstance();
        subjectSetting = config.getPropertyValue(Property.SUBJECT_ON_WORKPLAN);
        nextVisitSetting = config.getPropertyValue(Property.NEXT_VISIT_DATE_ON_WORKPLAN);
        config.setPropertyValue(Property.SUBJECT_ON_WORKPLAN, "false");
        config.setPropertyValue(Property.NEXT_VISIT_DATE_ON_WORKPLAN, "false");
    }

    @After
    public void tearDown() {
        ConfigurationProperties config = ConfigurationProperties.getInstance();
        config.setPropertyValue(Property.SUBJECT_ON_WORKPLAN, subjectSetting);
        config.setPropertyValue(Property.NEXT_VISIT_DATE_ON_WORKPLAN, nextVisitSetting);
        for (Long batch : batches) {
            jdbc.update("DELETE FROM clinlims.batch_workplan_item WHERE batch_workplan_id = ?", batch);
            jdbc.update("DELETE FROM clinlims.batch_workplan WHERE id = ?", batch);
        }
        for (Long sample : samples) {
            jdbc.update("DELETE FROM clinlims.sample_eqa WHERE sample_id = ?", sample);
            jdbc.update("DELETE FROM clinlims.sample_qaevent WHERE sample_id = ?", sample);
            jdbc.update("DELETE FROM clinlims.nce_specimen WHERE sample_item_id IN"
                    + " (SELECT id FROM clinlims.sample_item WHERE samp_id = ?)", sample);
            jdbc.update("DELETE FROM clinlims.observation_history WHERE sample_id = ?", sample);
            jdbc.update("DELETE FROM clinlims.analysis WHERE sampitem_id IN"
                    + " (SELECT id FROM clinlims.sample_item WHERE samp_id = ?)", sample);
            jdbc.update("DELETE FROM clinlims.sample_item WHERE samp_id = ?", sample);
            jdbc.update("DELETE FROM clinlims.sample_human WHERE samp_id = ?", sample);
            jdbc.update("DELETE FROM clinlims.sample WHERE id = ?", sample);
        }
        for (Long person : persons) {
            jdbc.update("DELETE FROM clinlims.patient_identity WHERE patient_id IN"
                    + " (SELECT id FROM clinlims.patient WHERE person_id = ?)", person);
            jdbc.update("DELETE FROM clinlims.patient WHERE person_id = ?", person);
            jdbc.update("DELETE FROM clinlims.person WHERE id = ?", person);
        }
        if (addedSubjectType) {
            jdbc.update("DELETE FROM clinlims.patient_identity_type WHERE id = ?::numeric",
                    PatientServiceImpl.getPatientSubjectIdentity());
        }
    }

    @Test
    public void aQaEventOnTheSpecimenMarksItsTestNonconforming() {
        long sample = order("WPRD1807A");
        long item = tube(sample, 1);
        long analysis = analysisOn(item);
        long clean = analysisOn(tube(order("WPRD1807B"), 1));
        qaEvent(sample, item);

        Map<String, WorkplanRowDetails.Details> details = detailsOf(analysis, clean);

        assertTrue("the specimen carries a QA event", details.get(String.valueOf(analysis)).nonconforming());
        assertFalse("an order with no QA event", details.get(String.valueOf(clean)).nonconforming());
    }

    @Test
    public void aQaEventOnAnotherSpecimenOfTheOrderLeavesTheTestConforming() {
        long sample = order("WPRD1807C");
        long first = tube(sample, 1);
        long second = tube(sample, 2);
        long onFirst = analysisOn(first);
        long onSecond = analysisOn(second);
        qaEvent(sample, second);

        Map<String, WorkplanRowDetails.Details> details = detailsOf(onFirst, onSecond);

        assertFalse("the event names the other specimen", details.get(String.valueOf(onFirst)).nonconforming());
        assertTrue(details.get(String.valueOf(onSecond)).nonconforming());
    }

    @Test
    public void aQaEventOnTheOrderWithNoSpecimenNamedMarksEveryTest() {
        long sample = order("WPRD1807D");
        long first = analysisOn(tube(sample, 1));
        long second = analysisOn(tube(sample, 2));
        qaEvent(sample, null);

        Map<String, WorkplanRowDetails.Details> details = detailsOf(first, second);

        assertTrue(details.get(String.valueOf(first)).nonconforming());
        assertTrue(details.get(String.valueOf(second)).nonconforming());
    }

    @Test
    public void aNonconformityEventOnTheSpecimenMarksItsTestNonconforming() {
        long item = tube(order("WPRD1807E"), 1);
        long analysis = analysisOn(item);
        jdbc.update("INSERT INTO clinlims.nce_specimen (id, sample_item_id, last_updated)"
                + " VALUES (nextval('clinlims.nce_specimen_id_seq'), ?, NOW())", item);

        assertTrue(detailsOf(analysis).get(String.valueOf(analysis)).nonconforming());
    }

    /**
     * The order's status column allows none; the legacy rule read it without a
     * check and threw, so a QC override's nonconformity event on such an order
     * failed every batch read.
     */
    @Test
    public void anOrderWithNoStatusIsReadByItsNonconformityEvent() {
        long sample = order("WPRD1807G");
        jdbc.update("UPDATE clinlims.sample SET status_id = NULL WHERE id = ?", sample);
        long item = tube(sample, 1);
        long analysis = analysisOn(item);
        long other = analysisOn(tube(sample, 2));
        jdbc.update("INSERT INTO clinlims.nce_specimen (id, sample_item_id, last_updated)"
                + " VALUES (nextval('clinlims.nce_specimen_id_seq'), ?, NOW())", item);

        Map<String, WorkplanRowDetails.Details> details = detailsOf(analysis, other);

        assertTrue(details.get(String.valueOf(analysis)).nonconforming());
        assertFalse(details.get(String.valueOf(other)).nonconforming());
    }

    @Test
    public void theSubjectNumberAndNextVisitDateComeOnlyWhileTheirSettingIsOn() {
        long sample = order("WPRD1807F");
        long analysis = analysisOn(tube(sample, 1));
        patientWithSubjectNumber(sample, "SUBJ-1807");
        jdbc.update("INSERT INTO clinlims.observation_history (id, sample_id, observation_history_type_id,"
                + " value_type, value, lastupdated) VALUES (nextval('clinlims.observation_history_seq'), ?,"
                + " (SELECT id FROM clinlims.observation_history_type WHERE type_name = 'nextVisitDate'), 'L',"
                + " '2027-01-15', NOW())", sample);

        WorkplanRowDetails.Details off = detailsOf(analysis).get(String.valueOf(analysis));
        assertNull("no subject number while the setting is off", off.subjectNumber());
        assertNull("no next visit date while the setting is off", off.nextVisitDate());

        ConfigurationProperties.getInstance().setPropertyValue(Property.SUBJECT_ON_WORKPLAN, "true");
        ConfigurationProperties.getInstance().setPropertyValue(Property.NEXT_VISIT_DATE_ON_WORKPLAN, "true");
        WorkplanRowDetails.Details on = detailsOf(analysis).get(String.valueOf(analysis));
        assertEquals("SUBJ-1807", on.subjectNumber());
        assertEquals("the stored ISO date shows in the site's date format", java.time.LocalDate.of(2027, 1, 15)
                .format(java.time.format.DateTimeFormatter.ofPattern(DateUtil.getDateFormat())), on.nextVisitDate());
    }

    @Test
    public void aBatchsRowsCarryTheirNonconformityAndSubjectNumber() {
        long sample = order("WPRD1807G");
        long item = tube(sample, 1);
        long analysis = analysisOn(item);
        qaEvent(sample, item);
        patientWithSubjectNumber(sample, "SUBJ-1807G");
        ConfigurationProperties.getInstance().setPropertyValue(Property.SUBJECT_ON_WORKPLAN, "true");

        BatchWorkplanItemResponse row = batchWorkplanService.getBatch(batchOf(analysis), ACTOR).getItems().get(0);

        assertTrue("the batch row is nonconforming", row.isNonconforming());
        assertEquals("SUBJ-1807G", row.getSubjectNumber());
    }

    /**
     * The EQA badge the legacy Workplan pages showed: a row of an EQA order carries
     * the flag and its priority; an order whose EQA row says it is not an EQA
     * sample, and a plain order, carry neither.
     */
    @Test
    public void anEqaOrdersRowCarriesTheBadgeAndItsPriority() {
        long eqaSample = order("WPRD1807H");
        long eqa = analysisOn(tube(eqaSample, 1));
        long withdrawnSample = order("WPRD1807I");
        long withdrawn = analysisOn(tube(withdrawnSample, 1));
        long plain = analysisOn(tube(order("WPRD1807J"), 1));
        eqaRow(eqaSample, true, "URGENT");
        eqaRow(withdrawnSample, false, "STANDARD");

        Map<String, WorkplanRowDetails.Details> details = detailsOf(eqa, withdrawn, plain);

        assertTrue(details.get(String.valueOf(eqa)).eqaSample());
        assertEquals("URGENT", details.get(String.valueOf(eqa)).eqaPriority());
        assertFalse("the EQA row says it is not an EQA sample", details.get(String.valueOf(withdrawn)).eqaSample());
        assertNull(details.get(String.valueOf(withdrawn)).eqaPriority());
        assertFalse("an order with no EQA row", details.get(String.valueOf(plain)).eqaSample());
        assertNull(details.get(String.valueOf(plain)).eqaPriority());
    }

    @Test
    public void aBatchsRowsCarryTheEqaBadge() {
        long sample = order("WPRD1807K");
        long analysis = analysisOn(tube(sample, 1));
        eqaRow(sample, true, "STANDARD");

        BatchWorkplanItemResponse row = batchWorkplanService.getBatch(batchOf(analysis), ACTOR).getItems().get(0);

        assertTrue("the batch row is an EQA row", row.isEqaSample());
        assertEquals("STANDARD", row.getEqaPriority());
    }

    private void eqaRow(long sample, boolean isEqa, String priority) {
        jdbc.update(
                "INSERT INTO clinlims.sample_eqa (id, sample_id, is_eqa_sample, eqa_priority, sys_user_id,"
                        + " last_updated) VALUES (nextval('clinlims.sample_eqa_seq'), ?, ?, ?, 1, NOW())",
                sample, isEqa, priority);
    }

    private Map<String, WorkplanRowDetails.Details> detailsOf(long... analysisIds) {
        List<String> ids = new ArrayList<>();
        for (long id : analysisIds) {
            ids.add(String.valueOf(id));
        }
        List<Analysis> analyses = analysisService.getAnalysesByIdsWithDetails(ids);
        return rowDetails.of(analyses);
    }

    private long order(String accessionNumber) {
        long id = jdbc.queryForObject("SELECT nextval('clinlims.sample_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.sample (id, accession_number, domain, entered_date, received_date,"
                        + " status_id, lastupdated) VALUES (?, ?, 'H', NOW(), NOW(), ?::numeric, NOW())",
                id, accessionNumber, statusId);
        samples.add(id);
        return id;
    }

    private long tube(long sample, int sortOrder) {
        long id = jdbc.queryForObject("SELECT nextval('clinlims.sample_item_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, lastupdated)"
                + " VALUES (?, ?, ?, ?::numeric, NOW())", id, sample, sortOrder, statusId);
        return id;
    }

    private long analysisOn(long item) {
        long id = jdbc.queryForObject("SELECT nextval('clinlims.analysis_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, status_id,"
                + " analysis_type, revision, is_reportable, started_date, lastupdated)"
                + " VALUES (?, ?, ?::numeric, (SELECT test_section_id FROM clinlims.test WHERE id = ?::numeric),"
                + " ?::numeric, 'MANUAL', 1, 'Y', NOW(), NOW())", id, item, testId, testId, statusId);
        return id;
    }

    private void qaEvent(long sample, Long item) {
        jdbc.update("INSERT INTO clinlims.sample_qaevent (id, sample_id, sampleitem_id, entered_date, lastupdated)"
                + " VALUES (nextval('clinlims.sample_qaevent_seq'), ?, ?, NOW(), NOW())", sample, item);
    }

    /**
     * The identity type the patient service reads subject numbers under. It is
     * looked up once at startup, and fixture datasets that reseed the identity
     * types can leave no row with that id, so one is added for this test when it is
     * missing.
     */
    private String subjectIdentityType() {
        String subjectType = PatientServiceImpl.getPatientSubjectIdentity();
        assertNotNull("the patient service knows a subject identity type", subjectType);
        int added = jdbc.update(
                "INSERT INTO clinlims.patient_identity_type (id, identity_type, description,"
                        + " lastupdated) SELECT ?::numeric, 'ROWDETAILS1807', 'subject', NOW() WHERE NOT EXISTS"
                        + " (SELECT 1 FROM clinlims.patient_identity_type WHERE id = ?::numeric)",
                subjectType, subjectType);
        addedSubjectType = addedSubjectType || added > 0;
        return subjectType;
    }

    private void patientWithSubjectNumber(long sample, String subjectNumber) {
        long person = jdbc.queryForObject("SELECT nextval('clinlims.person_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.person (id, last_name, first_name, lastupdated)"
                + " VALUES (?, 'Rowdetails', 'Walk', NOW())", person);
        persons.add(person);
        long patient = jdbc.queryForObject("SELECT nextval('clinlims.patient_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.patient (id, person_id, is_merged, lastupdated) VALUES (?, ?, false, NOW())",
                patient, person);
        String subjectType = subjectIdentityType();
        jdbc.update(
                "INSERT INTO clinlims.patient_identity (id, identity_type_id, patient_id, identity_data,"
                        + " lastupdated) VALUES (nextval('clinlims.patient_identity_seq'), ?::numeric, ?, ?, NOW())",
                subjectType, patient, subjectNumber);
        jdbc.update("INSERT INTO clinlims.sample_human (id, samp_id, patient_id, lastupdated)"
                + " VALUES (nextval('clinlims.sample_human_seq'), ?, ?, NOW())", sample, patient);
    }

    private Long batchOf(long analysis) {
        BatchWorkplan batch = new BatchWorkplan();
        batch.setName("WPRD1807 batch");
        batch.setStatus(BatchWorkplanStatus.DRAFT);
        batch.setCreatedAt(new java.sql.Timestamp(System.currentTimeMillis()));
        batch.setCreatedByUserId(Integer.valueOf(ACTOR));
        batch.setUpdatedByUserId(Integer.valueOf(ACTOR));
        batch.setSysUserId(ACTOR);
        BatchWorkplanItem item = new BatchWorkplanItem();
        item.setAnalysisId(String.valueOf(analysis));
        item.setSortOrder(1);
        batch.addItem(item);
        Long id = batchWorkplanDAO.insert(batch);
        batches.add(id);
        return id;
    }
}
