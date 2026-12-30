package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.sql.Date;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.openelisglobal.dataexchange.order.action.DBOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.DBOrderPersister;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.InterpreterResults;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.OrderType;
import org.openelisglobal.dataexchange.order.action.MessagePatient;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Issue #5452: verifies that repeated delivery of an invalid/non-conforming EMR
 * order (missing patient info, unsupported test, interpretation error) does not
 * queue a second ElectronicOrder and returns DUPLICATE_ORDER, while preserving
 * cancellation and cancelled-order re-entry behavior.
 */
public class TaskWorkerDuplicateOrderTest extends BaseWebContextSensitiveTest {

    private static final String ACTIVE_LOINC = "94500-6";
    private static final String UNSUPPORTED_LOINC = "99999-9";
    private static final int SEEDED_TEST_ID = 990001;

    @Autowired
    private DBOrderExistanceChecker existanceChecker;

    @Autowired
    private ElectronicOrderService electronicOrderService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private FhirConfig fhirConfig;

    private String lastRejectionReason;

    private boolean seededActiveTest;

    @Before
    public void setUp() throws Exception {
        cleanOrdersAndPatients();
        ensureExternalOrderStatuses();
        ensureAddressPart(9101, "department");
        ensureAddressPart(9102, "commune");
        ensureAddressPart(9103, "village");
        seededActiveTest = ensureActiveTest(ACTIVE_LOINC);
    }

    /**
     * Other test classes truncate status_of_sample with their datasets, which
     * leaves the external order statuses unresolved (id -1) and every order insert
     * failing its foreign key, so the missing ones are added back by name.
     */
    private void ensureExternalOrderStatuses() {
        for (ExternalOrderStatus status : ExternalOrderStatus.values()) {
            jdbcTemplate.update("INSERT INTO clinlims.status_of_sample"
                    + " (id, name, status_type, code, description, is_active, lastupdated)"
                    + " SELECT nextval('clinlims.status_of_sample_seq'), ?, 'EXTERNAL_ORDER', '1', ?, 'Y', now()"
                    + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample"
                    + " WHERE name = ? AND status_type = 'EXTERNAL_ORDER')", status.name(), status.name(),
                    status.name());
        }
        statusService.refreshCache();
    }

    /**
     * The interpreter refuses an order whose LOINC has no active test, and other
     * test classes truncate the test catalog with their datasets, so the class adds
     * its own active test when none is left and removes it afterwards.
     */
    private boolean ensureActiveTest(String loinc) {
        return jdbcTemplate.update(
                "INSERT INTO clinlims.test (id, description, name, guid, loinc, is_active, is_reportable, lastupdated)"
                        + " SELECT ?, 'Task worker order test', 'Task worker order test', ?, ?, 'Y', 'Y', now()"
                        + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.test WHERE loinc = ? AND is_active = 'Y')"
                        + " AND NOT EXISTS (SELECT 1 FROM clinlims.test WHERE id = ?)",
                SEEDED_TEST_ID, "task-worker-duplicate-order-" + loinc, loinc, loinc, SEEDED_TEST_ID) > 0;
    }

    /**
     * DBOrderPersister reads the department, commune and village address parts each
     * time it is created, and other test classes replace address_part with datasets
     * that lack them, which leaves the new patient's address part null.
     */
    private void ensureAddressPart(int id, String partName) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.address_part (id, part_name, display_order) SELECT ?, ?, ?"
                        + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.address_part WHERE part_name = ?)"
                        + " AND NOT EXISTS (SELECT 1 FROM clinlims.address_part WHERE id = ?)",
                id, partName, id - 9100, partName, id);
    }

    @After
    public void tearDown() throws Exception {
        cleanOrdersAndPatients();
        if (seededActiveTest) {
            jdbcTemplate.update("DELETE FROM clinlims.test WHERE id = ?", SEEDED_TEST_ID);
        }
    }

    private void cleanOrdersAndPatients() throws Exception {
        cleanRowsInCurrentConnection(new String[] { "electronic_order", "patient_identity", "patient_contact",
                "person_address", "patient", "person" });
    }

    private Task newTask() {
        Task task = new Task();
        task.setId(UUID.randomUUID().toString());
        task.setStatus(TaskStatus.REQUESTED);
        return task;
    }

    private ServiceRequest serviceRequest(String orderNumber, String loinc) {
        ServiceRequest sr = new ServiceRequest();
        sr.addIdentifier(new Identifier().setValue(orderNumber));
        sr.setCode(new CodeableConcept().addCoding(new Coding("http://loinc.org", loinc, null)));
        sr.addSpecimen(new Reference("Specimen/" + UUID.randomUUID()));
        return sr;
    }

    private Patient completePatient() {
        Patient patient = new Patient();
        patient.setId(UUID.randomUUID().toString());
        patient.addName().setFamily("Doe").addGiven("Jane");
        patient.setBirthDate(Date.valueOf("1990-05-15"));
        patient.setGender(AdministrativeGender.FEMALE);
        patient.addIdentifier(new Identifier().setSystem(fhirConfig.getOeFhirSystem() + "/pat_nationalId")
                .setValue("NAT-" + UUID.randomUUID()));
        return patient;
    }

    private Patient patientMissingGender() {
        Patient patient = completePatient();
        patient.setGender(null);
        return patient;
    }

    private Patient patientMissingIdentifier() {
        Patient patient = completePatient();
        patient.setIdentifier(new ArrayList<>());
        return patient;
    }

    private TaskResult runWorker(ServiceRequest sr, Patient patient) {
        return runWorker(null, null, sr, patient);
    }

    private TaskResult runWorker(Task task, TaskInterpreter interpreter, ServiceRequest sr, Patient patient) {
        lastRejectionReason = null;
        Task effectiveTask = task != null ? task : newTask();
        TaskInterpreter effectiveInterpreter = interpreter != null ? interpreter
                : SpringContext.getBean(TaskInterpreter.class);
        String raw = FhirContext.forR4Cached().newJsonParser().encodeResourceToString(effectiveTask);
        TaskWorker worker = new TaskWorker(effectiveTask, raw, sr, patient);
        worker.setInterpreter(effectiveInterpreter);
        worker.setExistanceChecker(existanceChecker);
        worker.setPersister(SpringContext.getBean(DBOrderPersister.class));
        worker.setStatusService(statusService);
        TaskResult result = worker.handleOrderRequest();
        lastRejectionReason = worker.getRejectionReason();
        return result;
    }

    private int rowCount(String orderNumber) {
        return electronicOrderService.getElectronicOrdersByExternalId(orderNumber).size();
    }

    private ElectronicOrder latestOrder(String orderNumber) {
        List<ElectronicOrder> orders = electronicOrderService.getElectronicOrdersByExternalId(orderNumber);
        assertFalse("expected at least one ElectronicOrder for " + orderNumber, orders.isEmpty());
        return orders.get(orders.size() - 1);
    }

    private void assertDuplicateWithReason(String orderNumber) {
        assertNotNull("DUPLICATE_ORDER should expose a rejectionReason for the EMR", lastRejectionReason);
        assertTrue("rejectionReason should mention order number " + orderNumber,
                lastRejectionReason.contains(orderNumber));
    }

    private void insertExistingOrder(String orderNumber, ExternalOrderStatus status) {
        ElectronicOrder order = new ElectronicOrder();
        order.setExternalId(orderNumber);
        order.setData("{\"resourceType\":\"Task\",\"status\":\"accepted\"}");
        order.setStatusId(statusService.getStatusID(status));
        order.setOrderTimestamp(DateUtil.getNowAsTimestamp());
        order.setSysUserId("1");
        order.setType(ElectronicOrderType.FHIR);
        order.setPriority(OrderPriority.ROUTINE);
        assertNotNull(electronicOrderService.insert(order));
    }

    @Test
    public void missingPatientGenderDeliveredTwice() {
        String orderNumber = "EMR-5452-GENDER-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.NonConforming),
                latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
    }

    @Test
    public void missingPatientIdentifierDeliveredTwice() {
        String orderNumber = "EMR-5452-IDENT-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sr, patientMissingIdentifier()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.NonConforming),
                latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, patientMissingIdentifier()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
    }

    @Test
    public void unsupportedTestDeliveredTwice() {
        String orderNumber = "EMR-5452-UNSUP-001";
        ServiceRequest sr = serviceRequest(orderNumber, UNSUPPORTED_LOINC);

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.NonConforming),
                latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
    }

    @Test
    public void interpretationErrorDeliveredTwice() {
        String orderNumber = "EMR-5452-INTERP-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);
        TaskInterpreter failingInterpreter = new InterpretErrorStub(orderNumber);

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(null, failingInterpreter, sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.NonConforming),
                latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(null, failingInterpreter, sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
    }

    @Test
    public void validOrderDeliveredTwice() {
        String orderNumber = "EMR-5452-VALID-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);

        assertEquals(TaskResult.OK, runWorker(sr, completePatient()));
        assertNull(lastRejectionReason);
        assertEquals(1, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.Entered), latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
    }

    @Test
    public void cancelledOrderResentIsQueuedAgain() {
        String orderNumber = "EMR-5452-CANCEL-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);

        assertEquals(TaskResult.OK, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));

        DBOrderPersister persister = SpringContext.getBean(DBOrderPersister.class);
        persister.cancelOrder(orderNumber);
        assertEquals(statusService.getStatusID(ExternalOrderStatus.Cancelled), latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.OK, runWorker(sr, completePatient()));
        assertNull(lastRejectionReason);
        assertEquals(2, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.Entered), latestOrder(orderNumber).getStatusId());
    }

    @Test
    public void inProgressOrderRepeatedAsNonConforming() {
        String orderNumber = "EMR-5452-REALIZED-001";
        insertExistingOrder(orderNumber, ExternalOrderStatus.Realized);

        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);
        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
        assertEquals(statusService.getStatusID(ExternalOrderStatus.Realized), latestOrder(orderNumber).getStatusId());
    }

    @Test
    public void inProgressOrderRepeatedWithUnsupportedTest() {
        String orderNumber = "EMR-5452-REALIZED-UNSUP-001";
        insertExistingOrder(orderNumber, ExternalOrderStatus.Realized);

        ServiceRequest sr = serviceRequest(orderNumber, UNSUPPORTED_LOINC);
        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
        assertEquals(statusService.getStatusID(ExternalOrderStatus.Realized), latestOrder(orderNumber).getStatusId());
    }

    @Test
    public void awaitingSpecimenOrderRepeatedAsNonConforming() {
        String orderNumber = "EMR-5452-AWAIT-001";
        insertExistingOrder(orderNumber, ExternalOrderStatus.AwaitingSpecimen);

        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);
        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
        assertEquals(statusService.getStatusID(ExternalOrderStatus.AwaitingSpecimen),
                latestOrder(orderNumber).getStatusId());
    }

    @Test
    public void nonConformingSameTaskPolledTwice() {
        String orderNumber = "EMR-5452-SAMETASK-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);
        Task sameTask = newTask();

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sameTask, null, sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sameTask, null, sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals("The order was refused: it does not give the patient's sex", lastRejectionReason);
    }

    @Test
    public void unsupportedTestSameTaskPolledTwiceKeepsItsReason() {
        String orderNumber = "EMR-5452-SAMETASK-UNSUP-001";
        ServiceRequest sr = serviceRequest(orderNumber, UNSUPPORTED_LOINC);
        Task sameTask = newTask();

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sameTask, null, sr, completePatient()));
        String firstReason = lastRejectionReason;
        assertNotNull(firstReason);
        assertTrue(firstReason, firstReason.contains(UNSUPPORTED_LOINC));

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sameTask, null, sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals(firstReason, lastRejectionReason);
    }

    @Test
    public void correctedOrderAfterNonConformingIsStillDuplicate() {
        String orderNumber = "EMR-5452-CORRECTED-001";
        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);

        assertEquals(TaskResult.MESSAGE_ERROR, runWorker(sr, patientMissingGender()));
        assertEquals(1, rowCount(orderNumber));
        assertEquals(statusService.getStatusID(ExternalOrderStatus.NonConforming),
                latestOrder(orderNumber).getStatusId());

        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
        assertEquals(statusService.getStatusID(ExternalOrderStatus.NonConforming),
                latestOrder(orderNumber).getStatusId());
    }

    @Test
    public void validOrderRepeatedWhileInProgressIsRefusedWithReason() {
        String orderNumber = "EMR-5452-VALID-INPROGRESS-001";
        insertExistingOrder(orderNumber, ExternalOrderStatus.Realized);

        ServiceRequest sr = serviceRequest(orderNumber, ACTIVE_LOINC);
        assertEquals(TaskResult.DUPLICATE_ORDER, runWorker(sr, completePatient()));
        assertEquals(1, rowCount(orderNumber));
        assertDuplicateWithReason(orderNumber);
        assertEquals(statusService.getStatusID(ExternalOrderStatus.Realized), latestOrder(orderNumber).getStatusId());
    }

    private static class InterpretErrorStub implements TaskInterpreter {

        private final String orderNumber;

        InterpretErrorStub(String orderNumber) {
            this.orderNumber = orderNumber;
        }

        @Override
        public List<InterpreterResults> interpret(Task incomingTask, ServiceRequest incomingServiceRequest,
                Patient incomingPatient) {
            return List.of(InterpreterResults.INTERPRET_ERROR);
        }

        @Override
        public String getReferringOrderNumber() {
            return orderNumber;
        }

        @Override
        public OrderType getOrderType() {
            return OrderType.REQUEST;
        }

        @Override
        public OrderPriority getOrderPriority() {
            return OrderPriority.ROUTINE;
        }

        @Override
        public MessagePatient getMessagePatient() {
            return null;
        }

        @Override
        public List<InterpreterResults> getResultStatus() {
            return List.of(InterpreterResults.INTERPRET_ERROR);
        }

        @Override
        public String getMessage() {
            return null;
        }

        @Override
        public List<String> getUnsupportedTests() {
            return Collections.emptyList();
        }

        @Override
        public List<String> getUnsupportedPanels() {
            return Collections.emptyList();
        }

        @Override
        public org.openelisglobal.test.valueholder.Test getTest() {
            return null;
        }

        @Override
        public Panel getPanel() {
            return null;
        }

        @Override
        public boolean isSpecimenClarificationNeeded() {
            return false;
        }
    }
}
