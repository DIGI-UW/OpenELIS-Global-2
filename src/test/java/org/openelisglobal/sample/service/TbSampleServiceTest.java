package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.audittrail.action.workers.AuditTrailItem;
import org.openelisglobal.audittrail.action.workers.AuditTrailViewWorker;
import org.openelisglobal.common.services.RequesterService;
import org.openelisglobal.common.services.historyservices.PatientHistoryHistoryService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistorytype.ObservationHistoryTypeMap;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.sample.form.SampleTbEntryForm;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleorganization.service.SampleOrganizationService;
import org.springframework.beans.factory.annotation.Autowired;

public class TbSampleServiceTest extends BaseWebContextSensitiveTest {

    private static final String DATASET = "testdata/tb-sample-service.xml";
    private static final String SYS_USER_ID = TEST_SYS_USER_ID;

    private static final String SPECIMEN_NATURE_ID = "100";
    private static final String TEST_ID = "200";
    private static final String REFERRING_SITE_CODE = "100";

    private static final String EXISTING_PATIENT_EXTERNAL_ID = "SUB-900";
    private static final String EXISTING_SAMPLE_ACCESSION_NUMBER = "LAB-900";

    private static final String PINNED_DATE = "15/01/2025";

    private static final List<ExpectedObservation> EXPECTED_OBSERVATIONS = List.of(
            new ExpectedObservation("TbOrderReason", "Reason1"), new ExpectedObservation("TbDiagnosticReason", "Diag1"),
            new ExpectedObservation("TbFollowupReason", "Follow1"),
            new ExpectedObservation("TbSampleAspects", "Aspect1"),
            new ExpectedObservation("TbFollowupReasonPeriodLine1", "Period1"),
            new ExpectedObservation("TbFollowupReasonPeriodLine2", "Period2"),
            new ExpectedObservation("TbAnalysisMethod", "Method1"),
            new ExpectedObservation("requestDate", "2025-01-15"));

    private static final class ExpectedObservation {
        final String typeName;
        final String expectedValue;

        ExpectedObservation(String typeName, String expectedValue) {
            this.typeName = typeName;
            this.expectedValue = expectedValue;
        }
    }

    @Autowired
    private TbSampleService tbSampleService;

    @Autowired
    private PatientService patientService;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ObservationHistoryService observationHistoryService;

    @Autowired
    private ObservationHistoryTypeService observationHistoryTypeService;

    @Autowired
    private PatientIdentityService patientIdentityService;

    @Autowired
    private PersonService personService;

    @Autowired
    private ProviderService providerService;

    @Autowired
    private SampleHumanService sampleHumanService;

    @Autowired
    private SampleOrganizationService sampleOrganizationService;

    @Autowired
    private AuditTrailViewWorker auditTrailViewWorker;

    private final Set<String> ownedSampleIds = new LinkedHashSet<>();
    private final Set<String> ownedPatientIds = new LinkedHashSet<>();
    private final Set<String> ownedProviderIds = new LinkedHashSet<>();
    private final Set<String> ownedPersonIds = new LinkedHashSet<>();
    private final List<SampleTbEntryForm> currentForms = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        currentForms.clear();
        ownedSampleIds.clear();
        ownedPatientIds.clear();
        ownedProviderIds.clear();
        ownedPersonIds.clear();

        executeDataSetWithStateManagement(DATASET);
        PatientIdentityTypeMap.reset();

        ensureCanonicalObservationHistoryTypes();
        ObservationHistoryTypeMap.reset();

        resyncSequence("person_seq", "person");
        resyncSequence("patient_seq", "patient");
        resyncSequence("patient_identity_seq", "patient_identity");
        resyncSequence("sample_seq", "sample");
        resyncSequence("sample_item_seq", "sample_item");
        resyncSequence("sample_human_seq", "sample_human");
        resyncSequence("analysis_seq", "analysis");
        resyncSequence("provider_seq", "provider");
        resyncSequence("observation_history_seq", "observation_history");
        resyncSequence("patient_patient_type_seq", "patient_patient_type");
        resyncSequence("observation_history_type_seq", "observation_history_type");
        resyncSequence("sample_org_seq", "sample_organization");

        ensureReferenceTable("SampleTbEntryForm");
    }

    @After
    public void tearDown() {
        for (SampleTbEntryForm form : currentForms) {
            trackOwnedEntities(form);
        }
        currentForms.clear();
        PatientIdentityTypeMap.reset();
        cleanOwnedRows();
    }

    private void trackOwnedEntities(SampleTbEntryForm form) {
        if (form == null) {
            return;
        }
        if (form.getLabNo() != null) {
            Sample sample = sampleService.getSampleByAccessionNumber(form.getLabNo());
            if (sample != null && sample.getId() != null) {
                ownedSampleIds.add(sample.getId());
                SampleHuman query = new SampleHuman();
                query.setSampleId(sample.getId());
                SampleHuman sh = sampleHumanService.getDataBySample(query);
                if (sh != null && sh.getProviderId() != null) {
                    ownedProviderIds.add(sh.getProviderId());
                    Provider prov = providerService.get(sh.getProviderId());
                    if (prov != null && prov.getPerson() != null && prov.getPerson().getId() != null) {
                        ownedPersonIds.add(prov.getPerson().getId());
                    }
                }
            }
        }
        if (form.getTbSubjectNumber() != null) {
            Patient p = patientService.getByExternalId(form.getTbSubjectNumber());
            if (p != null) {
                if (p.getId() != null && !"900".equals(p.getId())) {
                    ownedPatientIds.add(p.getId());
                }
                if (p.getPerson() != null && p.getPerson().getId() != null && !"900".equals(p.getPerson().getId())) {
                    ownedPersonIds.add(p.getPerson().getId());
                }
            }
        }
    }

    private void ensureCanonicalObservationHistoryTypes() {
        String[] types = { "TbOrderReason", "TbDiagnosticReason", "TbFollowupReason", "TbSampleAspects",
                "TbFollowupReasonPeriodLine1", "TbFollowupReasonPeriodLine2", "TbAnalysisMethod", "requestDate" };
        for (String typeName : types) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.observation_history_type (id, type_name, description, lastupdated) "
                            + "SELECT nextval('clinlims.observation_history_type_seq'), ?, ?, now() "
                            + "WHERE NOT EXISTS (SELECT 1 FROM clinlims.observation_history_type WHERE type_name = ?)",
                    typeName, typeName, typeName);
        }
    }

    private void cleanOwnedRows() {
        if (!ownedSampleIds.isEmpty()) {
            for (String sampleIdStr : ownedSampleIds) {
                long sampleId = Long.parseLong(sampleIdStr);
                jdbcTemplate.update("DELETE FROM clinlims.observation_history WHERE sample_id = ?", sampleId);
                jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE sampitem_id IN "
                        + "(SELECT id FROM clinlims.sample_item WHERE samp_id = ?)", sampleId);
                jdbcTemplate.update("DELETE FROM clinlims.sample_organization WHERE samp_id = ?", sampleId);
                jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE sample_id = ?", sampleId);
                jdbcTemplate.update("DELETE FROM clinlims.sample_human WHERE samp_id = ?", sampleId);
                jdbcTemplate.update("DELETE FROM clinlims.sample_item WHERE samp_id = ?", sampleId);
                jdbcTemplate.update("DELETE FROM clinlims.sample WHERE id = ?", sampleId);
            }
            ownedSampleIds.clear();
        }

        // Clean any transient child rows attached to fixture sample 900 during update
        // tests
        jdbcTemplate.update("DELETE FROM clinlims.observation_history WHERE sample_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE sampitem_id IN "
                + "(SELECT id FROM clinlims.sample_item WHERE samp_id = 900)");
        jdbcTemplate.update("DELETE FROM clinlims.sample_organization WHERE samp_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE sample_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.sample_human WHERE samp_id = 900");

        if (!ownedProviderIds.isEmpty()) {
            for (String providerIdStr : ownedProviderIds) {
                long providerId = Long.parseLong(providerIdStr);
                jdbcTemplate.update("DELETE FROM clinlims.provider WHERE id = ?", providerId);
            }
            ownedProviderIds.clear();
        }

        if (!ownedPatientIds.isEmpty()) {
            for (String patientIdStr : ownedPatientIds) {
                if (!"900".equals(patientIdStr)) {
                    long patientId = Long.parseLong(patientIdStr);
                    jdbcTemplate.update("DELETE FROM clinlims.patient_patient_type WHERE patient_id = ?", patientId);
                    jdbcTemplate.update("DELETE FROM clinlims.patient_identity WHERE patient_id = ?", patientId);
                    jdbcTemplate.update("DELETE FROM clinlims.patient WHERE id = ?", patientId);
                }
            }
            ownedPatientIds.clear();
        }

        // Restore fixture patient 900 to point to fixture person 900 if modified by
        // test
        jdbcTemplate.update("UPDATE clinlims.patient SET person_id = 900, national_id = 'SUB-900' WHERE id = 900");
        jdbcTemplate.update("UPDATE clinlims.person SET first_name = 'Jane', last_name = 'Smith' WHERE id = 900");

        if (!ownedPersonIds.isEmpty()) {
            for (String personIdStr : ownedPersonIds) {
                if (!"900".equals(personIdStr)) {
                    long personId = Long.parseLong(personIdStr);
                    jdbcTemplate.update("DELETE FROM clinlims.person_address WHERE person_id = ?", personId);
                    jdbcTemplate.update("DELETE FROM clinlims.person WHERE id = ?", personId);
                }
            }
            ownedPersonIds.clear();
        }
    }

    private String generateUniqueSubjectNumber() {
        return "SUB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String generateUniqueLabNumber() {
        return "LAB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private SampleTbEntryForm createBaseForm() {
        SampleTbEntryForm form = new SampleTbEntryForm();
        currentForms.add(form);
        form.setSysUserId(SYS_USER_ID);
        form.setPatientFirstName("Jane");
        form.setPatientLastName("Smith");
        form.setPatientGender("F");
        form.setPatientBirthDate("01/01/1990");
        form.setPatientPhone("555-1234");
        form.setPatientAddress("123 Main St");

        form.setTbSubjectNumber(generateUniqueSubjectNumber());

        form.setLabNo(generateUniqueLabNumber());
        form.setRequestDate(PINNED_DATE);
        form.setReceivedDate(PINNED_DATE);

        form.setTbSpecimenNature(SPECIMEN_NATURE_ID);

        List<String> tests = new ArrayList<>();
        tests.add(TEST_ID);
        form.setNewSelectedTests(tests);

        form.setReferringSiteCode(REFERRING_SITE_CODE);

        form.setProviderFirstName("Doc");
        form.setProviderLastName("Brown");

        form.setTbOrderReason("Reason1");
        form.setTbDiagnosticReason("Diag1");
        form.setTbFollowupReason("Follow1");
        form.setTbAspect("Aspect1");
        form.setTbFollowupPeriodLine1("Period1");
        form.setTbFollowupPeriodLine2("Period2");
        form.setSelectedTbMethod("Method1");

        return form;
    }

    @Test
    public void persistTbData_newPatient_createsPatientAndSampleHierarchy() {
        SampleTbEntryForm form = createBaseForm();
        String subjectNumber = form.getTbSubjectNumber();
        String labNo = form.getLabNo();

        boolean result = tbSampleService.persistTbData(form, null);
        assertTrue("Service should return true on success", result);

        Patient patient = patientService.getByExternalId(subjectNumber);
        assertEquals(subjectNumber, patient.getExternalId());
        assertEquals("Jane", patient.getPerson().getFirstName());
        assertEquals("Smith", patient.getPerson().getLastName());

        Sample sample = sampleService.getSampleByAccessionNumber(labNo);
        assertEquals(labNo, sample.getAccessionNumber());

        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sample.getId());
        assertEquals(1, items.size());

        List<Analysis> analyses = analysisService.getAnalysesBySampleId(sample.getId());
        assertEquals(1, analyses.size());
        assertEquals(TEST_ID, analyses.get(0).getTest().getId());
    }

    @Test
    public void persistTbData_existingPatient_updatesPatientAndCreatesSampleHierarchy() {
        Patient existingPatient = patientService.getByExternalId(EXISTING_PATIENT_EXTERNAL_ID);
        String expectedInternalId = existingPatient.getId();

        SampleTbEntryForm form = createBaseForm();
        String labNo = form.getLabNo();
        form.setTbSubjectNumber(EXISTING_PATIENT_EXTERNAL_ID);
        form.setPatientFirstName("UpdatedFirst");
        form.setPatientAddress("New Address");

        boolean result = tbSampleService.persistTbData(form, null);
        assertTrue(result);

        Patient patient = patientService.getByExternalId(EXISTING_PATIENT_EXTERNAL_ID);
        assertEquals(expectedInternalId, patient.getId());
        assertEquals("UpdatedFirst", patient.getPerson().getFirstName());

        Sample sample = sampleService.getSampleByAccessionNumber(labNo);
        assertEquals(labNo, sample.getAccessionNumber());
    }

    @Test
    public void persistTbData_existingPatient_recordsThePatientChangeInTheAuditTrail() {
        clearUpdateHistory("PATIENT", "900");
        SampleTbEntryForm form = createBaseForm();
        form.setTbSubjectNumber(EXISTING_PATIENT_EXTERNAL_ID);
        form.setPatientGender("F");

        assertTrue(tbSampleService.persistTbData(form, null));

        assertTrue("the patient's previous gender is in the audit trail",
                updateHistory("PATIENT", "900").contains("<gender>M</gender>"));
    }

    @Test
    public void persistTbData_existingSample_recordsTheSampleAndReferringSiteChangesInTheAuditTrail() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, lastupdated)"
                + " VALUES (101, 'Referring Site B', 'Y', now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_organization (id, samp_id, org_id, lastupdated)"
                + " VALUES (nextval('clinlims.sample_org_seq'), 900, 101, now())");
        try {
            clearUpdateHistory("SAMPLE", "900");
            clearUpdateHistory("SAMPLE_ORGANIZATION", jdbcTemplate
                    .queryForObject("SELECT id FROM clinlims.sample_organization WHERE samp_id = 900", String.class));
            SampleTbEntryForm form = createBaseForm();
            form.setSampleId(existingSample.getId());

            assertTrue(tbSampleService.persistTbData(form, null));

            assertTrue("the sample's previous collection date is in the audit trail",
                    updateHistory("SAMPLE", "900").contains("<collectionDate>"));
            String sampleOrganizationId = jdbcTemplate
                    .queryForObject("SELECT id FROM clinlims.sample_organization WHERE samp_id = 900", String.class);
            assertTrue("the previous referring site is in the audit trail",
                    updateHistory("SAMPLE_ORGANIZATION", sampleOrganizationId).contains("101"));
        } finally {
            cleanFixtureSampleRows();
            jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = 101");
        }
    }

    @Test
    public void persistTbData_existingSampleWithAPatientLink_updatesTheLinkAndRecordsItInTheAuditTrail() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        ensureReferenceTable("SAMPLE_HUMAN");
        String linkId = jdbcTemplate.queryForObject(
                "INSERT INTO clinlims.sample_human (id, samp_id, patient_id,"
                        + " lastupdated) VALUES (nextval('clinlims.sample_human_seq'), 900, 900, now()) RETURNING id",
                String.class);
        try {
            clearUpdateHistory("SAMPLE_HUMAN", linkId);
            SampleTbEntryForm form = createBaseForm();
            form.setSampleId(existingSample.getId());

            assertTrue(tbSampleService.persistTbData(form, null));

            List<Map<String, Object>> links = jdbcTemplate
                    .queryForList("SELECT id, patient_id FROM clinlims.sample_human WHERE samp_id = 900");
            assertEquals("the sample keeps a single patient link", 1, links.size());
            assertEquals(linkId, String.valueOf(links.get(0).get("id")));
            assertEquals(patientService.getByExternalId(form.getTbSubjectNumber()).getId(),
                    String.valueOf(links.get(0).get("patient_id")));
            assertTrue("the previous patient link is in the audit trail",
                    updateHistory("SAMPLE_HUMAN", linkId).contains("<patientId>900</patientId>"));
        } finally {
            cleanFixtureSampleRows();
        }
    }

    @Test
    public void persistTbData_resaveWithTheSameForm_keepsThePersonAndProviderAndRecordsNoChange() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        ensureReferenceTable("PATIENT");
        ensureReferenceTable("PERSON");
        ensureReferenceTable("SAMPLE_HUMAN");
        SampleTbEntryForm form = createBaseForm();
        form.setSampleId(existingSample.getId());
        try {
            assertTrue(tbSampleService.persistTbData(form, null));
            Patient patient = patientService.getByExternalId(form.getTbSubjectNumber());
            String personId = patient.getPerson().getId();
            String linkId = jdbcTemplate.queryForObject("SELECT id FROM clinlims.sample_human WHERE samp_id = 900",
                    String.class);
            String providerId = jdbcTemplate
                    .queryForObject("SELECT provider_id FROM clinlims.sample_human WHERE samp_id = 900", String.class);
            Integer persons = jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.person", Integer.class);
            Integer providers = jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.provider", Integer.class);
            Integer analyses = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM clinlims.analysis a"
                            + " JOIN clinlims.sample_item si ON si.id = a.sampitem_id WHERE si.samp_id = 900",
                    Integer.class);
            clearUpdateHistory("PATIENT", patient.getId());
            clearUpdateHistory("PERSON", personId);
            clearUpdateHistory("SAMPLE_HUMAN", linkId);

            assertTrue(tbSampleService.persistTbData(form, null));

            assertEquals("the patient keeps its person", personId,
                    patientService.getByExternalId(form.getTbSubjectNumber()).getPerson().getId());
            assertEquals("the sample keeps its provider", providerId, jdbcTemplate
                    .queryForObject("SELECT provider_id FROM clinlims.sample_human WHERE samp_id = 900", String.class));
            assertEquals("no new person", persons,
                    jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.person", Integer.class));
            assertEquals("no new provider", providers,
                    jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.provider", Integer.class));
            assertEquals("the selected test is not ordered again", analyses,
                    jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.analysis a JOIN clinlims.sample_item si"
                            + " ON si.id = a.sampitem_id WHERE si.samp_id = 900", Integer.class));
            assertEquals("", updateHistory("PATIENT", patient.getId()));
            assertEquals("", updateHistory("PERSON", personId));
            assertEquals("", updateHistory("SAMPLE_HUMAN", linkId));
        } finally {
            cleanFixtureSampleRows();
        }
    }

    @Test
    public void persistTbData_existingPatientWithANewName_updatesItsPersonAndRecordsTheOldName() {
        ensureReferenceTable("PERSON");
        SampleTbEntryForm form = createBaseForm();
        assertTrue(tbSampleService.persistTbData(form, null));
        String personId = patientService.getByExternalId(form.getTbSubjectNumber()).getPerson().getId();
        clearUpdateHistory("PERSON", personId);
        String previousFirstName = form.getPatientFirstName();

        SampleTbEntryForm renamed = createBaseForm();
        renamed.setTbSubjectNumber(form.getTbSubjectNumber());
        renamed.setPatientFirstName("Renamed");
        assertTrue(tbSampleService.persistTbData(renamed, null));

        Patient patient = patientService.getByExternalId(form.getTbSubjectNumber());
        assertEquals(personId, patient.getPerson().getId());
        assertEquals("Renamed", patient.getPerson().getFirstName());
        assertTrue("the previous first name is in the audit trail",
                updateHistory("PERSON", personId).contains("<firstName>" + previousFirstName + "</firstName>"));
    }

    private void cleanFixtureSampleRows() {
        jdbcTemplate.update("DELETE FROM clinlims.observation_history WHERE sample_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE sampitem_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.sample_human WHERE samp_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.sample_organization WHERE samp_id = 900");
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE sample_id = 900");
    }

    private void clearUpdateHistory(String table, String referenceId) {
        jdbcTemplate.update(
                "DELETE FROM clinlims.history WHERE reference_id = ? AND reference_table ="
                        + " (SELECT id FROM clinlims.reference_tables WHERE upper(name) = ?)",
                Integer.valueOf(referenceId), table);
    }

    private String updateHistory(String table, String referenceId) {
        return String.join("\n", jdbcTemplate.queryForList(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h JOIN clinlims.reference_tables r"
                        + " ON r.id = h.reference_table WHERE upper(r.name) = ? AND h.reference_id = ?"
                        + " AND h.activity = 'U'",
                String.class, table, Integer.valueOf(referenceId)));
    }

    @Test
    public void persistTbData_existingSample_updatesSample() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        assertNotNull(existingSample);

        SampleTbEntryForm form = createBaseForm();
        form.setSampleId(existingSample.getId());
        form.setLabNo(generateUniqueLabNumber());
        form.setRequestDate(PINNED_DATE);
        form.setReceivedDate(PINNED_DATE);

        try {
            boolean result = tbSampleService.persistTbData(form, null);
            assertTrue("Updating an existing sample should succeed", result);

            form.setTbOrderReason("ReasonUpdated");
            boolean updateResult = tbSampleService.persistTbData(form, null);
            assertTrue("Subsequent update of existing sample should succeed", updateResult);

            List<ObservationHistory> obs = observationHistoryService
                    .getObservationHistoriesBySampleId(existingSample.getId());
            assertEquals("one observation of each kind after a resave, none duplicated", EXPECTED_OBSERVATIONS.size(),
                    obs.size());
        } finally {
            cleanFixtureSampleRows();
        }
    }

    @Test
    public void persistTbData_existingSample_recordsTheObservationChangeInTheAuditTrail() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        ensureReferenceTable("OBSERVATION_HISTORY");
        SampleTbEntryForm form = createBaseForm();
        form.setSampleId(existingSample.getId());
        try {
            assertTrue(tbSampleService.persistTbData(form, null));
            String orderReasonId = jdbcTemplate.queryForObject("SELECT oh.id FROM clinlims.observation_history oh"
                    + " JOIN clinlims.observation_history_type t ON t.id = oh.observation_history_type_id"
                    + " WHERE oh.sample_id = 900 AND t.type_name = 'TbOrderReason'", String.class);
            clearUpdateHistory("OBSERVATION_HISTORY", orderReasonId);

            form.setTbOrderReason("ReasonUpdated");
            assertTrue(tbSampleService.persistTbData(form, null));

            assertEquals("ReasonUpdated",
                    jdbcTemplate.queryForObject("SELECT value FROM clinlims.observation_history WHERE id = ?",
                            String.class, Integer.valueOf(orderReasonId)));
            assertTrue("the previous order reason is in the audit trail",
                    updateHistory("OBSERVATION_HISTORY", orderReasonId).contains("<value>Reason1</value>"));
        } finally {
            cleanFixtureSampleRows();
        }
    }

    @Test
    public void persistTbData_createsProviderFromFormFields() {
        SampleTbEntryForm form = createBaseForm();
        String labNo = form.getLabNo();

        boolean result = tbSampleService.persistTbData(form, null);
        assertTrue(result);

        Sample sample = sampleService.getSampleByAccessionNumber(labNo);
        assertNotNull(sample);
        assertEquals(labNo, sample.getAccessionNumber());

        SampleHuman query = new SampleHuman();
        query.setSampleId(sample.getId());
        SampleHuman sampleHuman = sampleHumanService.getDataBySample(query);
        assertNotNull("SampleHuman linkage should exist for sample", sampleHuman);
        assertNotNull("SampleHuman should have a provider ID", sampleHuman.getProviderId());

        Provider provider = sampleHumanService.getProviderForSample(sample);
        assertNotNull("Provider should be linked to sample", provider);
        assertEquals(sampleHuman.getProviderId(), provider.getId());
        assertNotNull("Provider person should exist", provider.getPerson());
        assertEquals("Doc", provider.getPerson().getFirstName());
        assertEquals("Brown", provider.getPerson().getLastName());
    }

    @Test
    public void persistTbData_insertsAllRequiredObservations() {
        SampleTbEntryForm form = createBaseForm();

        boolean result = tbSampleService.persistTbData(form, null);
        assertTrue(result);

        Sample sample = sampleService.getSampleByAccessionNumber(form.getLabNo());
        assertNotNull(sample);

        List<ObservationHistory> obs = observationHistoryService.getObservationHistoriesBySampleId(sample.getId());
        assertEquals("Should insert exactly " + EXPECTED_OBSERVATIONS.size() + " observation history records",
                EXPECTED_OBSERVATIONS.size(), obs.size());

        for (ExpectedObservation expected : EXPECTED_OBSERVATIONS) {
            ObservationHistoryType oht = observationHistoryTypeService.getByName(expected.typeName);
            assertNotNull("Observation history type should exist for " + expected.typeName, oht);
            String expectedTypeId = oht.getId();
            boolean found = obs.stream().anyMatch(o -> expected.expectedValue.equals(o.getValue())
                    && expectedTypeId.equals(o.getObservationHistoryTypeId()));
            assertTrue(expected.typeName + " observation should be present with value '" + expected.expectedValue + "'",
                    found);
        }
    }

    @Test
    public void persistTbData_newSample_modifyOrderReadsItsReferringSiteAndRequester() {
        typeAsReferringClinic(REFERRING_SITE_CODE);
        try {
            SampleTbEntryForm form = createBaseForm();

            assertTrue(tbSampleService.persistTbData(form, null));

            Sample sample = sampleService.getSampleByAccessionNumber(form.getLabNo());
            RequesterService requesters = new RequesterService(sample.getId());
            assertEquals(REFERRING_SITE_CODE, requesters.getReferringSiteId());
            assertEquals("Referring Site A", requesters.getReferringSiteName());
            assertEquals("Doc", requesters.getRequesterFirstName());
            assertEquals("Brown", requesters.getRequesterLastName());
            assertEquals("the requester is the provider's person",
                    sampleHumanService.getProviderForSample(sample).getPerson().getId(),
                    requesters.getRequesterPersonId());
        } finally {
            untypeOrganizations();
        }
    }

    @Test
    public void persistTbData_newSampleAndResave_modifyOrderAndReportsReadTheRequestDateTheTbPageTook() {
        SampleTbEntryForm form = createBaseForm();
        form.setReceivedDate("16/01/2025");

        assertTrue(tbSampleService.persistTbData(form, null));

        Sample sample = sampleService.getSampleByAccessionNumber(form.getLabNo());
        assertEquals("Modify Order reads the request date the TB page took, stored as order entry stores it",
                "2025-01-15",
                observationHistoryService.getValueForSample(ObservationType.REQUEST_DATE, sample.getId()));
        assertEquals("reports read the request date as the ordered date", Timestamp.valueOf("2025-01-15 00:00:00"),
                sampleService.getOrderedDate(sample));

        form.setSampleId(sample.getId());
        form.setRequestDate("14/01/2025");
        assertTrue(tbSampleService.persistTbData(form, null));

        assertEquals("a resave moves the request date", "2025-01-14",
                observationHistoryService.getValueForSample(ObservationType.REQUEST_DATE, sample.getId()));
        assertEquals("one request date per order", Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM clinlims.observation_history oh"
                                + " JOIN clinlims.observation_history_type t ON t.id = oh.observation_history_type_id"
                                + " WHERE t.type_name = 'requestDate' AND oh.sample_id = ?",
                        Integer.class, Long.parseLong(sample.getId())));
    }

    @Test
    public void persistTbData_withoutARequestDate_savesTheOrderAndReportsFallBackToTheReceivedDate() {
        SampleTbEntryForm form = createBaseForm();
        form.setRequestDate("");
        form.setReceivedDate("16/01/2025");

        assertTrue(tbSampleService.persistTbData(form, null));

        Sample sample = sampleService.getSampleByAccessionNumber(form.getLabNo());
        assertEquals(null, observationHistoryService.getValueForSample(ObservationType.REQUEST_DATE, sample.getId()));
        assertEquals(sample.getReceivedTimestamp(), sampleService.getOrderedDate(sample));
    }

    @Test
    public void persistTbData_resaveWithANewSiteAndRequester_movesTheRequesterRowsWithoutDuplicates() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, lastupdated)"
                + " VALUES (101, 'Referring Site B', 'Y', now())");
        typeAsReferringClinic(REFERRING_SITE_CODE);
        typeAsReferringClinic("101");
        try {
            SampleTbEntryForm form = createBaseForm();
            form.setSampleId(existingSample.getId());
            assertTrue(tbSampleService.persistTbData(form, null));
            assertTrue(tbSampleService.persistTbData(form, null));
            assertEquals("one site row and one requester row after a resave of the same form",
                    List.of("organization:100", "provider:"), requesterRowsOf("900"));

            form.setReferringSiteCode("101");
            form.setProviderFirstName("Ann");
            form.setProviderLastName("Lee");
            assertTrue(tbSampleService.persistTbData(form, null));

            RequesterService requesters = new RequesterService(existingSample.getId());
            assertEquals("101", requesters.getReferringSiteId());
            assertEquals("Ann", requesters.getRequesterFirstName());
            assertEquals("Lee", requesters.getRequesterLastName());
            assertEquals("the site row moved to the new site, the requester row to the new requester",
                    List.of("organization:101", "provider:"), requesterRowsOf("900"));
        } finally {
            cleanFixtureSampleRows();
            untypeOrganizations();
            jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = 101");
        }
    }

    /**
     * OGC-1506 FR-B8: an address typed for one order belongs to the site it was
     * typed for. A resave with the same site keeps it; one that moves the order to
     * another site drops it, so the new site's own addresses apply.
     */
    @Test
    public void persistTbData_resaveWithANewSite_dropsTheAddressTypedForTheFirstSite() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, lastupdated)"
                + " VALUES (101, 'Referring Site B', 'Y', now())");
        typeAsReferringClinic(REFERRING_SITE_CODE);
        typeAsReferringClinic("101");
        try {
            SampleTbEntryForm form = createBaseForm();
            form.setSampleId(existingSample.getId());
            assertTrue(tbSampleService.persistTbData(form, null));
            jdbcTemplate.update("UPDATE clinlims.sample_requester SET contact_email = 'order.only@example.org'"
                    + " WHERE sample_id = 900 AND requester_id = 100");

            assertTrue(tbSampleService.persistTbData(form, null));
            assertEquals("order.only@example.org", siteContactEmailOf("900"));

            form.setReferringSiteCode("101");
            assertTrue(tbSampleService.persistTbData(form, null));

            assertEquals(List.of("organization:101", "provider:"), requesterRowsOf("900"));
            assertEquals(null, siteContactEmailOf("900"));
        } finally {
            cleanFixtureSampleRows();
            untypeOrganizations();
            jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = 101");
        }
    }

    private String siteContactEmailOf(String sampleId) {
        return jdbcTemplate.queryForObject(
                "SELECT r.contact_email FROM clinlims.sample_requester r"
                        + " JOIN clinlims.requester_type t ON t.id = r.requester_type_id"
                        + " WHERE r.sample_id = ? AND t.requester_type = 'organization'",
                String.class, Long.valueOf(sampleId));
    }

    @Test
    public void persistTbData_resave_orderAuditTrailShowsTheSiteCollectionDateSpecimenAndRequesterChanges() {
        Sample existingSample = sampleService.getSampleByAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, lastupdated)"
                + " VALUES (101, 'Referring Site B', 'Y', now())");
        jdbcTemplate.update(
                "INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (103, 'sampleType name', now())");
        jdbcTemplate.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value)"
                + " VALUES (103, 103, 'en', 'Gastric aspirate')");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, name_localization_id,"
                + " lastupdated) VALUES (101, 'Gastric aspirate', 'H', 103, now())");
        typeAsReferringClinic(REFERRING_SITE_CODE);
        typeAsReferringClinic("101");
        ensureReferenceTables("SAMPLE", "SAMPLE_ITEM", "SAMPLE_REQUESTER", "SAMPLE_ORGANIZATION", "SAMPLE_HUMAN");
        try {
            SampleTbEntryForm form = withDictionaryAnswers(createBaseForm());
            form.setSampleId(existingSample.getId());
            assertTrue(tbSampleService.persistTbData(form, null));

            form.setReferringSiteCode("101");
            form.setRequestDate("16/01/2025");
            form.setTbSpecimenNature("101");
            form.setProviderFirstName("Ann");
            form.setProviderLastName("Lee");
            assertTrue(tbSampleService.persistTbData(form, null));

            auditTrailViewWorker.setAccessionNumber(EXISTING_SAMPLE_ACCESSION_NUMBER);
            List<AuditTrailItem> items = auditTrailViewWorker.getAuditTrail();
            String order = MessageUtil.getMessage("auditTrail.order");
            String specimens = MessageUtil.getMessage("sample.entry.sampleList.label");
            String patientHistory = MessageUtil.getMessage("patient.history");
            List<String> missing = new ArrayList<>();
            expectChange(missing, items, order, "Referring Site A", "Referring Site B");
            expectChange(missing, items, order, "Brown, Doc", "Lee, Ann");
            expectChange(missing, items, order, "15/01/2025", "16/01/2025");
            expectChange(missing, items, specimens, "Sputum", "Gastric aspirate");
            expectChange(missing, items, patientHistory, "Referring Site A", "Referring Site B");
            assertEquals("changes missing from the audit trail " + describe(items), List.of(), missing);
        } finally {
            cleanFixtureSampleRows();
            jdbcTemplate.update("UPDATE clinlims.sample_item SET typeosamp_id = 100 WHERE id = 900");
            untypeOrganizations();
            jdbcTemplate.update("DELETE FROM clinlims.type_of_sample WHERE id = 101");
            jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE id = 103");
            jdbcTemplate.update("DELETE FROM clinlims.localization WHERE id = 103");
            jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = 101");
        }
    }

    @Test
    public void persistTbData_resaveWithANewReceivedDate_theOrderCreationRowStillNamesTheLabNumber() {
        ensureReferenceTables("SAMPLE", "SAMPLE_ITEM", "SAMPLE_REQUESTER", "SAMPLE_ORGANIZATION", "SAMPLE_HUMAN");
        SampleTbEntryForm form = withDictionaryAnswers(createBaseForm());
        assertTrue(tbSampleService.persistTbData(form, null));
        form.setSampleId(sampleService.getSampleByAccessionNumber(form.getLabNo()).getId());
        form.setReceivedDate("16/01/2025");
        assertTrue(tbSampleService.persistTbData(form, null));

        auditTrailViewWorker.setAccessionNumber(form.getLabNo());
        List<AuditTrailItem> items = auditTrailViewWorker.getAuditTrail();
        String order = MessageUtil.getMessage("auditTrail.order");
        List<String> missing = new ArrayList<>();
        expectChange(missing, items, order, "15/01/2025", "16/01/2025");
        assertEquals("the received date change is shown " + describe(items), List.of(), missing);
        List<String> creationRows = items.stream()
                .filter(item -> order.equals(item.getItem()) && "I".equals(item.getAction()))
                .map(AuditTrailItem::getIdentifier).collect(Collectors.toList());
        assertTrue("the order's creation row names the order " + describe(items),
                creationRows.contains(form.getLabNo()));
        assertTrue("no creation row takes the name of the field changed after it " + describe(items),
                !creationRows.contains(MessageUtil.getMessage("sample.receivedDate")));
    }

    @Test
    public void persistTbData_newSample_orderAuditTrailNamesTheTbAnswersAsTheTbPageDoes() {
        ensureReferenceTables("SAMPLE", "SAMPLE_ITEM", "SAMPLE_REQUESTER", "SAMPLE_ORGANIZATION", "SAMPLE_HUMAN",
                "OBSERVATION_HISTORY");
        SampleTbEntryForm form = withDictionaryAnswers(createBaseForm());
        assertTrue(tbSampleService.persistTbData(form, null));

        auditTrailViewWorker.setAccessionNumber(form.getLabNo());
        List<AuditTrailItem> items = auditTrailViewWorker.getAuditTrail();
        String patientHistory = MessageUtil.getMessage("patient.history");
        List<String> labels = items.stream().filter(item -> patientHistory.equals(item.getItem()))
                .map(AuditTrailItem::getIdentifier).collect(Collectors.toList());

        for (String key : List.of("sample.tb.order.reasons", "sample.tb.diagnostic.reasons",
                "sample.tb.followup.reasons", "sample.tb.aspects", "sample.tb.diagnostic.methods",
                "report.tb.followup.period", "sample.entry.requestDate")) {
            assertTrue(MessageUtil.getMessage(key) + " in " + labels, labels.contains(MessageUtil.getMessage(key)));
        }
        for (String typeName : List.of("TbOrderReason", "TbDiagnosticReason", "TbFollowupReason", "TbSampleAspects",
                "TbAnalysisMethod", "TbFollowupReasonPeriodLine1", "TbFollowupReasonPeriodLine2", "requestDate")) {
            assertTrue("no row is named by its stored type " + typeName + " in " + labels, !labels.contains(typeName));
        }
    }

    @Test
    public void persistTbData_resaveThatChangesChoiceAnswers_orderAuditTrailStillShowsEveryChange() {
        ensureReferenceTables("SAMPLE", "SAMPLE_ITEM", "SAMPLE_REQUESTER", "SAMPLE_ORGANIZATION", "SAMPLE_HUMAN",
                "OBSERVATION_HISTORY");
        SampleTbEntryForm form = withDictionaryAnswers(createBaseForm());
        form.setTbFollowupReason("");
        assertTrue(tbSampleService.persistTbData(form, null));
        form.setSampleId(sampleService.getSampleByAccessionNumber(form.getLabNo()).getId());
        form.setTbFollowupReason("999903");
        form.setTbAspect("");
        assertTrue(tbSampleService.persistTbData(form, null));

        auditTrailViewWorker.setAccessionNumber(form.getLabNo());
        List<AuditTrailItem> items = auditTrailViewWorker.getAuditTrail();

        String patientHistory = MessageUtil.getMessage("patient.history");
        assertTrue("the aspect change is shown with the value it had " + describe(items),
                items.stream()
                        .anyMatch(item -> patientHistory.equals(item.getItem())
                                && MessageUtil.getMessage("sample.tb.aspects").equals(item.getIdentifier())
                                && "999904".equals(item.getOldValue())));
    }

    @Test
    public void orderAuditTrail_namesANationalIdChangeAsTheNationalId() {
        ensureReferenceTables("SAMPLE", "SAMPLE_ITEM", "SAMPLE_REQUESTER", "SAMPLE_ORGANIZATION", "SAMPLE_HUMAN",
                "PATIENT");
        SampleTbEntryForm form = withDictionaryAnswers(createBaseForm());
        assertTrue(tbSampleService.persistTbData(form, null));
        Patient patient = sampleHumanService
                .getPatientForSample(sampleService.getSampleByAccessionNumber(form.getLabNo()));
        jdbcTemplate.update(
                "INSERT INTO clinlims.history (id, sys_user_id, reference_id, reference_table, timestamp,"
                        + " activity, changes) SELECT nextval('clinlims.history_seq'), ?, ?, r.id, now(), 'U',"
                        + " convert_to('<nationalId>OLD-NID</nationalId>', 'UTF8') FROM clinlims.reference_tables r"
                        + " WHERE upper(r.name) = 'PATIENT'",
                Integer.valueOf(SYS_USER_ID), Integer.valueOf(patient.getId()));

        auditTrailViewWorker.setAccessionNumber(form.getLabNo());
        List<AuditTrailItem> items = auditTrailViewWorker.getAuditTrail();

        assertTrue("the national id change is named as the order and patient screens name it " + describe(items),
                items.stream()
                        .anyMatch(item -> MessageUtil.getMessage("sample.entry.patient").equals(item.getItem())
                                && MessageUtil.getMessage("patient.NationalID").equals(item.getIdentifier())
                                && "OLD-NID".equals(item.getOldValue())
                                && form.getTbSubjectNumber().equals(item.getNewValue())));
    }

    /**
     * The form with the dictionary ids the TB page sends for its choice answers;
     * the audit trail reads each one back from the dictionary.
     */
    private static SampleTbEntryForm withDictionaryAnswers(SampleTbEntryForm form) {
        form.setTbOrderReason("999901");
        form.setTbDiagnosticReason("999902");
        form.setTbFollowupReason("999903");
        form.setTbAspect("999904");
        form.setSelectedTbMethod("999905");
        return form;
    }

    /**
     * Adds the change to {@code missing} unless the audit trail has a row of
     * {@code itemName} whose old value starts with {@code oldValue} and whose new
     * value starts with {@code newValue}; dates carry a time after the date.
     */
    private static void expectChange(List<String> missing, List<AuditTrailItem> items, String itemName, String oldValue,
            String newValue) {
        boolean shown = items.stream()
                .anyMatch(item -> itemName.equals(item.getItem()) && item.getOldValue() != null
                        && item.getOldValue().startsWith(oldValue) && item.getNewValue() != null
                        && item.getNewValue().startsWith(newValue));
        if (!shown) {
            missing.add(itemName + ": " + oldValue + " -> " + newValue);
        }
    }

    private static String describe(List<AuditTrailItem> items) {
        return items.stream().map(item -> item.getItem() + "|" + item.getIdentifier() + "|" + item.getOldValue() + "->"
                + item.getNewValue()).collect(Collectors.joining("; "));
    }

    private void typeAsReferringClinic(String organizationId) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.organization_organization_type (org_id, org_type_id)"
                        + " SELECT ?, id FROM clinlims.organization_type WHERE short_name = 'referring clinic'",
                Long.valueOf(organizationId));
    }

    private void untypeOrganizations() {
        jdbcTemplate.update("DELETE FROM clinlims.organization_organization_type WHERE org_id IN (100, 101)");
    }

    /**
     * The sample's requester rows as "type:organization id", the organization id
     * only for site rows, ordered by type name.
     */
    private List<String> requesterRowsOf(String sampleId) {
        return jdbcTemplate.queryForList("SELECT t.requester_type || ':' || CASE WHEN t.requester_type = 'organization'"
                + " THEN CAST(r.requester_id AS text) ELSE '' END FROM clinlims.sample_requester r"
                + " JOIN clinlims.requester_type t ON t.id = r.requester_type_id WHERE r.sample_id = ?"
                + " ORDER BY t.requester_type, r.id", String.class, Long.valueOf(sampleId));
    }

    @Test
    public void persistTbData_newSample_orderAuditTrailShowsTheReferringSiteNotAnotherSamplesObservation() {
        String otherSamplesValue = "Other sample's reason";
        SampleTbEntryForm form = createBaseForm();
        form.setTbOrderReason("999901");
        form.setTbDiagnosticReason("999902");
        form.setTbFollowupReason("999903");
        form.setTbAspect("999904");
        form.setSelectedTbMethod("999905");
        assertTrue(tbSampleService.persistTbData(form, null));
        Sample sample = sampleService.getSampleByAccessionNumber(form.getLabNo());
        Integer siteRowId = jdbcTemplate.queryForObject("SELECT id FROM clinlims.sample_organization WHERE samp_id = ?",
                Integer.class, Integer.valueOf(sample.getId()));
        jdbcTemplate.update("INSERT INTO clinlims.observation_history (id, sample_id, patient_id,"
                + " observation_history_type_id, value_type, value, lastupdated) SELECT ?, 900, 900, t.id, 'L', ?, now()"
                + " FROM clinlims.observation_history_type t WHERE t.type_name = 'TbOrderReason'"
                + " AND NOT EXISTS (SELECT 1 FROM clinlims.observation_history WHERE id = ?)", siteRowId,
                otherSamplesValue, siteRowId);

        List<AuditTrailItem> items = new PatientHistoryHistoryService(sample).getAuditTrailItems();

        assertTrue("the referring site's insert shows the site",
                items.stream().anyMatch(item -> "Referring Site A".equals(item.getNewValue())));
        assertTrue("no row shows an observation the site row only shares an id with",
                items.stream().noneMatch(item -> otherSamplesValue.equals(item.getNewValue())));
    }
}
