package org.openelisglobal.patient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patient.valueholder.PatientContact;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.valueholder.PatientIdentityType;
import org.openelisglobal.patienttype.valueholder.PatientPatientType;
import org.openelisglobal.person.valueholder.Person;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public class PatientAnnotationMappingIntegrationTest extends BaseWebContextSensitiveTest {

    private static final List<Class<?>> MIGRATED_ENTITIES = List.of(Patient.class, PatientContact.class,
            PatientIdentity.class, PatientIdentityType.class, PatientPatientType.class, Person.class);

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private PatientIdentityService patientIdentityService;

    @Autowired
    private DataSource dataSource;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-identity.xml");
        ensureReferenceTables("PATIENT_IDENTITY", "PATIENT", "PERSON");
        executeDataSetWithStateManagement("testdata/system-user.xml");
    }

    @Test
    public void productionMappingLists_shouldRegisterEveryMigratedClassByAnnotation() throws Exception {
        String persistenceUnit = readClasspathResource("persistence/persistence.xml");
        String hibernateConfig = readClasspathResource("hibernate/hibernate.cfg.xml");

        for (Class<?> entity : MIGRATED_ENTITIES) {
            assertTrue(entity.getName() + " is missing from the production persistence.xml",
                    persistenceUnit.contains("<class>" + entity.getName() + "</class>"));
            assertFalse(entity.getSimpleName() + " is still mapped by an hbm file in hibernate.cfg.xml",
                    hibernateConfig.contains("hbm/" + entity.getSimpleName() + ".hbm.xml"));
        }
    }

    @Test
    public void metamodel_shouldContainEveryMigratedClass() {
        for (Class<?> entity : MIGRATED_ENTITIES) {
            assertNotNull(entity.getName() + " is not in the metamodel", entityManager.getMetamodel().entity(entity));
        }
    }

    @Test
    public void insert_shouldPersistAndReloadPatientIdentity() {
        PatientIdentity identity = new PatientIdentity();
        identity.setPatientId("1");
        identity.setIdentityTypeId("17");
        identity.setIdentityData("MAPPING-CHECK-001");
        identity.setSysUserId("1");

        String id = patientIdentityService.insert(identity);

        assertNotNull(id);
        assertEquals("MAPPING-CHECK-001", patientIdentityService.get(id).getIdentityData());
        Map<String, Object> row = new JdbcTemplate(dataSource).queryForMap(
                "SELECT patient_id, identity_type_id, identity_data FROM clinlims.patient_identity WHERE id = ?",
                Integer.parseInt(id));
        assertEquals(1, ((Number) row.get("patient_id")).intValue());
        assertEquals(17, ((Number) row.get("identity_type_id")).intValue());
        assertEquals("MAPPING-CHECK-001", row.get("identity_data"));
    }

    private String readClasspathResource(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(path + " is not on the classpath", in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
