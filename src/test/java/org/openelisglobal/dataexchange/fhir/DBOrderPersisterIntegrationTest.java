package org.openelisglobal.dataexchange.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.dataexchange.order.action.MessagePatient;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.service.PatientServiceImpl;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class DBOrderPersisterIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private ObjectProvider<IOrderPersister> persisters;
    @Autowired
    private ElectronicOrderService orderService;
    @Autowired
    private PatientService patientService;
    @Autowired
    private PatientIdentityService identityService;
    @PersistenceContext
    private EntityManager entityManager;

    private String originalGuidTypeId;
    private String guidTypeId;
    private boolean guidCacheChanged;

    @Before
    public void loadPatients() throws Exception {
        executeDataSetWithStateManagement("testdata/db-order-persister.xml");
        // DBUnit resets the map. Only a catalog missing GUID needs a new row.
        guidTypeId = PatientIdentityTypeMap.getInstance().getIDForType("GUID");
        // PatientService retains its startup ID even if an earlier fixture removed it.
        originalGuidTypeId = (String) ReflectionTestUtils.getField(PatientServiceImpl.class, "PATIENT_GUID_IDENTITY");
        if (!guidTypeId.equals(originalGuidTypeId)) {
            ReflectionTestUtils.setField(PatientServiceImpl.class, "PATIENT_GUID_IDENTITY", guidTypeId);
            guidCacheChanged = true;
        }

        PatientIdentity identity = new PatientIdentity();
        identity.setPatientId("1001");
        identity.setIdentityTypeId(guidTypeId);
        identity.setIdentityData("GUID-A");
        identity.setSysUserId(TEST_SYS_USER_ID);
        identityService.insert(identity);
    }

    @AfterTransaction
    public void restoreGuidType() {
        if (guidCacheChanged) {
            ReflectionTestUtils.setField(PatientServiceImpl.class, "PATIENT_GUID_IDENTITY", originalGuidTypeId);
        }
    }

    @Test
    public void persist_linksOrderToGuidPatientWhenExternalIdMatchesAnotherPatient() {
        MessagePatient incoming = patient("GUID-A", "EMR-B");

        persistAndReload(incoming, "ORDER-GUID-1");

        assertEquals("1001", onlyOrder("ORDER-GUID-1").getPatient().getId());
        assertEquals(Set.of("1001", "1002"), patientIds());
        assertEquals(List.of("1001"), guidOwners("GUID-A"));
    }

    @Test
    public void persist_createsPatientForFirstOrderAndReusesItByExternalIdForSecondOrder() {
        persistAndReload(patient("GUID-NEW", "EMR-NEW"), "ORDER-NEW-1");
        ElectronicOrder first = onlyOrder("ORDER-NEW-1");
        String newPatientId = first.getPatient().getId();
        Set<String> expectedPatients = Set.of("1001", "1002", newPatientId);
        assertEquals(expectedPatients, patientIds());
        assertEquals("EMR-NEW", first.getPatient().getExternalId());
        assertEquals(List.of(newPatientId), guidOwners("GUID-NEW"));

        persistAndReload(patient(null, "EMR-NEW"), "ORDER-NEW-2");

        ElectronicOrder second = onlyOrder("ORDER-NEW-2");
        assertNotEquals(first.getId(), second.getId());
        assertEquals(newPatientId, onlyOrder("ORDER-NEW-1").getPatient().getId());
        assertEquals(newPatientId, second.getPatient().getId());
        assertEquals(expectedPatients, patientIds());
        assertEquals(List.of(newPatientId), guidOwners("GUID-NEW"));
    }

    private MessagePatient patient(String guid, String externalId) {
        MessagePatient patient = new MessagePatient();
        patient.setGuid(guid);
        patient.setExternalId(externalId);
        patient.setFirstName("Alex");
        patient.setLastName("River");
        patient.setGender("F");
        return patient;
    }

    private void persistAndReload(MessagePatient patient, String orderNumber) {
        ElectronicOrder order = new ElectronicOrder();
        order.setExternalId(orderNumber);
        order.setData("{\"resourceType\":\"Task\",\"status\":\"requested\"}");
        order.setStatusId("9100");
        order.setOrderTimestamp(DateUtil.getNowAsTimestamp());
        order.setSysUserId(TEST_SYS_USER_ID);
        order.setType(ElectronicOrderType.FHIR);
        order.setPriority(OrderPriority.ROUTINE);
        persisters.getObject().persist(patient, order);
        entityManager.flush();
        entityManager.clear();
    }

    private ElectronicOrder onlyOrder(String orderNumber) {
        List<ElectronicOrder> orders = orderService.getElectronicOrdersByExternalId(orderNumber);
        assertEquals(orderNumber, 1, orders.size());
        return orders.get(0);
    }

    private Set<String> patientIds() {
        return patientService.getAllPatients().stream().map(Patient::getId).collect(Collectors.toSet());
    }

    private List<String> guidOwners(String guid) {
        return identityService.getPatientIdentitiesByValueAndType(guid, guidTypeId).stream()
                .map(PatientIdentity::getPatientId).toList();
    }
}
