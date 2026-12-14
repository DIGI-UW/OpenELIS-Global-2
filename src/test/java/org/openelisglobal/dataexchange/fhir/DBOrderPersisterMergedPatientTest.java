package org.openelisglobal.dataexchange.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.dataexchange.order.action.MessagePatient;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.patient.merge.dto.PatientMergeRequestDTO;
import org.openelisglobal.patient.merge.service.PatientMergeService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.service.PatientServiceImpl;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * A merged patient keeps its GUID, and an EMR that still knows the patient by
 * that GUID goes on ordering with it. Those orders belong to the patient it was
 * merged into.
 */
public class DBOrderPersisterMergedPatientTest extends BaseWebContextSensitiveTest {

    private static final String KEPT_GUID = "guid-kept";
    private static final String MERGED_GUID = "guid-merged";
    private static final String SERVICE_GUID_FIELD = "PATIENT_GUID_IDENTITY";

    @Autowired
    private ApplicationContext context;

    @Autowired
    private PatientService patientService;

    @Autowired
    private PersonService personService;

    @Autowired
    private PatientIdentityService identityService;

    @Autowired
    private PatientMergeService patientMergeService;

    private IOrderPersister persister;
    private String enteredStatusId;
    private String keptId;
    private String mergedId;
    private Object serviceGuidTypeId;
    private boolean serviceGuidTypeSaved;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/system-user.xml");
        ensureReferenceTables("PERSON", "PATIENT", "PATIENT_IDENTITY");
        cleanRowsInCurrentConnection(new String[] { "electronic_order", "patient_identity", "patient", "person" });
        alignServiceGuidType();
        jdbcTemplate.update(
                "INSERT INTO clinlims.status_of_sample (id, code, status_type, name, description, is_active, lastupdated)"
                        + " SELECT 9001, 1, 'EXTERNAL_ORDER', 'Entered', 'test seed', 'Y', NOW()"
                        + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample"
                        + "   WHERE status_type = 'EXTERNAL_ORDER' AND name = 'Entered')");
        enteredStatusId = jdbcTemplate.queryForObject(
                "SELECT id FROM clinlims.status_of_sample WHERE status_type = 'EXTERNAL_ORDER' AND name = 'Entered'",
                String.class);

        keptId = insertPatient("EXT-KEPT", KEPT_GUID);
        mergedId = insertPatient("EXT-MERGED", MERGED_GUID);
        persister = context.getBean(IOrderPersister.class);
    }

    @After
    public void restoreServiceGuidType() {
        if (serviceGuidTypeSaved) {
            ReflectionTestUtils.setField(PatientServiceImpl.class, SERVICE_GUID_FIELD, serviceGuidTypeId);
        }
    }

    /**
     * Fixtures that reload {@code patient_identity_type} without a GUID row let
     * {@code PatientIdentityTypeMap} add one under a new id, while
     * {@link PatientServiceImpl} keeps the GUID type id it read at startup in a
     * static field. Its GUID lookups then find nothing. This makes sure a GUID type
     * exists and points that field at it for this class; the old value goes back in
     * {@link #restoreServiceGuidType()} so later classes see what they expect.
     */
    private void alignServiceGuidType() {
        jdbcTemplate.update("INSERT INTO clinlims.patient_identity_type (id, identity_type, description, lastupdated)"
                + " SELECT nextval('clinlims.patient_identity_type_seq'), 'GUID', 'test seed', NOW()"
                + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.patient_identity_type WHERE identity_type = 'GUID')");
        serviceGuidTypeId = ReflectionTestUtils.getField(PatientServiceImpl.class, SERVICE_GUID_FIELD);
        serviceGuidTypeSaved = true;
        ReflectionTestUtils.setField(PatientServiceImpl.class, SERVICE_GUID_FIELD, guidTypeId());
    }

    @Test
    public void anOrderForAMergedPatientsGuidGoesToTheKeptPatient() {
        merge(keptId, mergedId);

        persister.persist(emrPatient("EXT-MERGED", MERGED_GUID), order("ORDER-1"));

        assertEquals(keptId, patientOfOrder("ORDER-1"));
        assertEquals("the kept patient still has its own GUID", KEPT_GUID, guidOf(keptId));
        assertEquals("the merged patient still has its own GUID", MERGED_GUID, guidOf(mergedId));
    }

    @Test
    public void theKeptPatientsOwnGuidStillFindsItAfterSuchAnOrder() {
        merge(keptId, mergedId);
        persister.persist(emrPatient("EXT-MERGED", MERGED_GUID), order("ORDER-2"));

        persister.persist(emrPatient("UNKNOWN-EXT", KEPT_GUID), order("ORDER-3"));

        assertEquals(keptId, patientOfOrder("ORDER-3"));
    }

    @Test
    public void aGuidIsFollowedThroughTwoMerges() {
        String lastId = insertPatient("EXT-LAST", "guid-last");
        merge(keptId, mergedId);
        merge(lastId, keptId);

        assertEquals(lastId, patientService.getPatientForGuid(MERGED_GUID).getId());
    }

    @Test
    public void aNewGuidIsStillStoredOnAPatientFoundByExternalId() {
        persister.persist(emrPatient("EXT-KEPT", "guid-new"), order("ORDER-4"));

        assertEquals(keptId, patientOfOrder("ORDER-4"));
        assertEquals("guid-new", guidOf(keptId));
    }

    private void merge(String primaryId, String otherId) {
        PatientMergeRequestDTO request = new PatientMergeRequestDTO();
        request.setPatient1Id(primaryId);
        request.setPatient2Id(otherId);
        request.setPrimaryPatientId(primaryId);
        request.setReason("Duplicate patient");
        request.setConfirmed(true);
        assertTrue(patientMergeService.executeMerge(request, "1").isSuccess());
    }

    private String insertPatient(String externalId, String guid) {
        Person person = new Person();
        person.setFirstName("Amina");
        person.setLastName("Okwir");
        person.setSysUserId("1");
        personService.insert(person);

        Patient patient = new Patient();
        patient.setPerson(person);
        patient.setGender("F");
        patient.setExternalId(externalId);
        patient.setIsMerged(false);
        patient.setSysUserId("1");
        String id = patientService.insert(patient);

        PatientIdentity identity = new PatientIdentity();
        identity.setPatientId(id);
        identity.setIdentityTypeId(guidTypeId());
        identity.setIdentityData(guid);
        identity.setSysUserId("1");
        identityService.insert(identity);
        return id;
    }

    private MessagePatient emrPatient(String externalId, String guid) {
        MessagePatient patient = new MessagePatient();
        patient.setExternalId(externalId);
        patient.setGuid(guid);
        patient.setFirstName("Amina");
        patient.setLastName("Okwir");
        patient.setGender("F");
        return patient;
    }

    private ElectronicOrder order(String externalId) {
        ElectronicOrder eOrder = new ElectronicOrder();
        eOrder.setExternalId(externalId);
        eOrder.setData("{\"resourceType\":\"Task\",\"status\":\"requested\"}");
        eOrder.setStatusId(enteredStatusId);
        eOrder.setOrderTimestamp(DateUtil.getNowAsTimestamp());
        eOrder.setSysUserId("1");
        eOrder.setType(ElectronicOrderType.FHIR);
        eOrder.setPriority(OrderPriority.ROUTINE);
        return eOrder;
    }

    private String guidTypeId() {
        return jdbcTemplate.queryForObject("SELECT id FROM clinlims.patient_identity_type WHERE identity_type = 'GUID'",
                String.class);
    }

    private String guidOf(String patientId) {
        return jdbcTemplate.queryForObject(
                "SELECT identity_data FROM clinlims.patient_identity WHERE patient_id = ? AND identity_type_id = ?",
                String.class, Integer.valueOf(patientId), Integer.valueOf(guidTypeId()));
    }

    private String patientOfOrder(String externalId) {
        return jdbcTemplate.queryForObject("SELECT patient_id FROM clinlims.electronic_order WHERE external_id = ?",
                String.class, externalId);
    }
}
