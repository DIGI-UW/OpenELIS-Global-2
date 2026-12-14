package org.openelisglobal.dataexchange.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.dataexchange.order.action.MessagePatient;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/**
 * An order received from an EMR updates the patient it names to the EMR's
 * details. That change is recorded in the patient's audit trail like any other
 * edit: the import compared the patient with itself, so a national ID or name
 * changed by an EMR left no history row (OGC-1239).
 */
public class DBOrderPersisterPatientUpdateAuditTest extends BaseWebContextSensitiveTest {

    private static final String EXTERNAL_ID = "EMR-AUDIT-1239";

    @Autowired
    private ApplicationContext context;

    @Autowired
    private PatientService patientService;

    @Autowired
    private PersonService personService;

    @Autowired
    private PatientIdentityService identityService;

    private IOrderPersister persister;
    private String enteredStatusId;
    private String patientId;
    private String personId;
    private String stIdentityId;

    @Before
    public void setUp() throws Exception {
        cleanRowsInCurrentConnection(new String[] { "electronic_order", "patient", "person" });
        jdbcTemplate.update(
                "INSERT INTO clinlims.status_of_sample (id, code, status_type, name, description, is_active, lastupdated)"
                        + " SELECT 9001, 1, 'EXTERNAL_ORDER', 'Entered', 'test seed', 'Y', NOW()"
                        + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample"
                        + "   WHERE status_type = 'EXTERNAL_ORDER' AND name = 'Entered')");
        enteredStatusId = jdbcTemplate.queryForObject(
                "SELECT id FROM clinlims.status_of_sample WHERE status_type = 'EXTERNAL_ORDER' AND name = 'Entered'",
                String.class);

        Person person = new Person();
        person.setFirstName("Amina");
        person.setLastName("Okwir");
        person.setSysUserId("1");
        personId = personService.insert(person);

        Patient patient = new Patient();
        patient.setPerson(person);
        patient.setGender("F");
        patient.setNationalId("NID-LAB-1");
        patient.setExternalId(EXTERNAL_ID);
        patient.setSysUserId("1");
        patientId = patientService.insert(patient);

        jdbcTemplate.update("INSERT INTO clinlims.patient_identity_type (id, identity_type, description, lastupdated)"
                + " SELECT 2, 'ST', 'ST Number', NOW()"
                + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.patient_identity_type WHERE identity_type = 'ST')");
        PatientIdentity stNumber = new PatientIdentity();
        stNumber.setPatientId(patientId);
        stNumber.setIdentityTypeId(jdbcTemplate.queryForObject(
                "SELECT id FROM clinlims.patient_identity_type WHERE identity_type = 'ST'", String.class));
        stNumber.setIdentityData("ST-LAB-1");
        stNumber.setSysUserId("1");
        stIdentityId = identityService.insert(stNumber);

        persister = context.getBean(IOrderPersister.class);
    }

    @Test
    public void anEmrOrderThatChangesThePatientLeavesTheOldValuesInTheAuditTrail() {
        MessagePatient fromEmr = emrPatient("10001MJ", "Aminah");
        fromEmr.setStNumber("ST-EMR-9");

        persister.persist(fromEmr, order("EMR-ORDER-1"));

        assertEquals("10001MJ", nationalIdOf(patientId));
        assertTrue("the patient's previous national ID is in its audit trail",
                updateHistory("PATIENT", patientId).contains("<nationalId>NID-LAB-1</nationalId>"));
        assertTrue("the person's previous first name is in its audit trail",
                updateHistory("PERSON", personId).contains("<firstName>Amina</firstName>"));
        assertTrue("the previous ST number is in its audit trail",
                updateHistory("PATIENT_IDENTITY", stIdentityId).contains("<identityData>ST-LAB-1</identityData>"));
    }

    @Test
    public void anEmrOrderThatChangesNothingWritesNoAuditRow() {
        MessagePatient fromEmr = emrPatient("NID-LAB-1", "Amina");
        fromEmr.setStNumber("ST-LAB-1");

        persister.persist(fromEmr, order("EMR-ORDER-2"));

        assertEquals("", updateHistory("PATIENT", patientId));
        assertEquals("", updateHistory("PERSON", personId));
        assertEquals("", updateHistory("PATIENT_IDENTITY", stIdentityId));
    }

    private MessagePatient emrPatient(String nationalId, String firstName) {
        MessagePatient patient = new MessagePatient();
        patient.setExternalId(EXTERNAL_ID);
        patient.setNationalId(nationalId);
        patient.setFirstName(firstName);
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

    private String nationalIdOf(String id) {
        return jdbcTemplate.queryForObject("SELECT national_id FROM clinlims.patient WHERE id = ?", String.class,
                Integer.valueOf(id));
    }

    private String updateHistory(String table, String referenceId) {
        return String.join("\n", jdbcTemplate.queryForList(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h JOIN clinlims.reference_tables r"
                        + " ON r.id = h.reference_table WHERE upper(r.name) = ? AND h.reference_id = ?"
                        + " AND h.activity = 'U'",
                String.class, table, Integer.valueOf(referenceId)));
    }
}
