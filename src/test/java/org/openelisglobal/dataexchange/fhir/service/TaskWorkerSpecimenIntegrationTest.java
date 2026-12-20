package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import ca.uhn.fhir.context.FhirContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.openelisglobal.dataexchange.order.action.DBOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker.CheckResult;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.InterpreterResults;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class TaskWorkerSpecimenIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String LOINC = "39430-1";
    private static final String ORDER_NUMBER = "ENV-3943";

    @Autowired
    private ObjectProvider<TaskInterpreter> interpreters;
    @Autowired
    private ObjectProvider<IOrderPersister> persisters;
    @Autowired
    private DBOrderExistanceChecker checker;
    @Autowired
    private ElectronicOrderService orders;
    @Autowired
    private IStatusService statuses;
    @PersistenceContext
    private EntityManager entityManager;

    private final Task task = new Task();
    private final ServiceRequest request = new ServiceRequest();

    @Before
    public void setUpOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/fhir-specimen-order.xml");
        // Some fixtures omit these statuses. The base class refreshes after rollback.
        for (ExternalOrderStatus status : List.of(ExternalOrderStatus.Entered, ExternalOrderStatus.AwaitingSpecimen,
                ExternalOrderStatus.NonConforming)) {
            if ("-1".equals(statuses.getStatusID(status))) {
                StatusOfSample row = new StatusOfSample();
                row.setStatusType("EXTERNAL_ORDER");
                row.setStatusOfSampleName(status.name());
                row.setDescription(status.name());
                row.setCode("1");
                row.setIsActive("Y");
                entityManager.persist(row);
            }
        }
        entityManager.flush();
        entityManager.clear();
        statuses.refreshCache();

        task.setId("Task/environment-3943");
        task.setStatus(Task.TaskStatus.REQUESTED);
        task.setIntent(Task.TaskIntent.ORDER);
        request.setId("ServiceRequest/assay-3943");
        request.setStatus(ServiceRequest.ServiceRequestStatus.ACTIVE);
        request.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
        request.setSubject(new Reference("Location/water-site"));
        task.addBasedOn(new Reference(request.getId()));
        request.addIdentifier().setValue(ORDER_NUMBER);
        request.getCode().addCoding().setSystem("http://loinc.org").setCode(LOINC);
        request.setPriority(ServiceRequest.ServiceRequestPriority.ASAP);
    }

    @Test
    public void ambiguousOrderWithoutSpecimen_waitsForClarificationAndKeepsItsRowOnReplay() {
        addAssay("FHIR water assay", "Y");
        addAssay("FHIR soil assay", "Y");

        ElectronicOrder held = importOrder(CheckResult.NOT_FOUND);
        assertEquals(statuses.getStatusID(ExternalOrderStatus.AwaitingSpecimen), held.getStatusId());

        ElectronicOrder replayed = importOrder(CheckResult.ORDER_FOUND_QUEUED);

        assertEquals(held.getId(), replayed.getId());
        assertEquals(held.getStatusId(), replayed.getStatusId());
    }

    @Test
    public void ambiguousOrderWithSpecimen_entersTheQueueWithoutClarification() {
        addAssay("FHIR water assay", "Y");
        addAssay("FHIR soil assay", "Y");
        request.addSpecimen(new Reference("Specimen/water-3943"));

        ElectronicOrder entered = importOrder(CheckResult.NOT_FOUND);

        assertEquals(statuses.getStatusID(ExternalOrderStatus.Entered), entered.getStatusId());
    }

    @Test
    public void singleActiveAssayWithoutSpecimen_entersWithRoutinePriority() {
        String assayId = addAssay("FHIR water assay", "Y");
        request.setPriority(null);
        TaskInterpreter interpreter = interpreters.getObject();
        TaskWorker worker = workerFor(interpreter);

        assertEquals(TaskResult.OK, worker.handleOrderRequest());

        assertEquals(List.of(InterpreterResults.OK), worker.getMessageErrors());
        assertEquals(assayId, interpreter.getTest().getId());
        assertNull(interpreter.getPanel());
        assertNull(worker.getRejectionReason());
        assertEquals(statuses.getStatusID(ExternalOrderStatus.Entered),
                storedOrder(OrderPriority.ROUTINE).getStatusId());
    }

    @Test
    public void inactiveAssay_isRefusedAndStoredAsNonConforming() {
        String assayId = addAssay("FHIR retired assay", "N");
        request.getCode().setText("Retired assay");
        TaskInterpreter interpreter = interpreters.getObject();
        TaskWorker worker = workerFor(interpreter);

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());

        assertEquals(assayId, interpreter.getTest().getId());
        assertEquals(List.of(InterpreterResults.UNSUPPORTED_TESTS), worker.getMessageErrors());
        assertEquals("The order was refused: this laboratory offers no test for Retired assay (LOINC " + LOINC + ")",
                worker.getRejectionReason());
        assertEquals(statuses.getStatusID(ExternalOrderStatus.NonConforming),
                storedOrder(OrderPriority.ASAP).getStatusId());
    }

    @Test
    public void activePanelWithoutMatchingTest_entersTheQueue() {
        Localization name = new Localization();
        name.setDescription("FHIR water panel");
        name.setEnglish("FHIR water panel");
        entityManager.persist(name);

        Panel panel = new Panel();
        panel.setLocalization(name);
        panel.setPanelName("FHIR water panel");
        panel.setDescription("FHIR water panel");
        panel.setDomain("ENVIRONMENTAL");
        panel.setIsActive("Y");
        panel.setLoinc(LOINC);
        entityManager.persist(panel);
        entityManager.flush();
        entityManager.clear();
        TaskInterpreter interpreter = interpreters.getObject();
        TaskWorker worker = workerFor(interpreter);

        assertEquals(TaskResult.OK, worker.handleOrderRequest());

        assertEquals(List.of(InterpreterResults.OK), worker.getMessageErrors());
        assertNull(interpreter.getTest());
        assertEquals(panel.getId(), interpreter.getPanel().getId());
        assertNull(worker.getRejectionReason());
        assertEquals(statuses.getStatusID(ExternalOrderStatus.Entered), storedOrder(OrderPriority.ASAP).getStatusId());
    }

    @Test
    public void missingRequestCode_isRefusedWithoutInventingATestName() {
        request.setCode(null);
        TaskWorker worker = workerFor(interpreters.getObject());

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());

        assertEquals(List.of(InterpreterResults.UNSUPPORTED_TESTS), worker.getMessageErrors());
        assertEquals("The order was refused: this laboratory offers no test for the test requested",
                worker.getRejectionReason());
        assertEquals(statuses.getStatusID(ExternalOrderStatus.NonConforming),
                storedOrder(OrderPriority.ASAP).getStatusId());
    }

    private String addAssay(String name, String active) {
        var assay = new org.openelisglobal.test.valueholder.Test();
        assay.setDescription(name);
        assay.setGuid(name.replace(' ', '-'));
        assay.setDomain("ENVIRONMENTAL");
        assay.setIsActive(active);
        assay.setIsReportable("Y");
        assay.setLoinc(LOINC);
        entityManager.persist(assay);
        entityManager.flush();
        entityManager.clear();
        return assay.getId();
    }

    private ElectronicOrder importOrder(CheckResult expectedCheck) {
        TaskWorker worker = workerFor(interpreters.getObject());
        assertEquals(TaskResult.OK, worker.handleOrderRequest());
        assertEquals(expectedCheck, worker.getExistanceCheckResult());
        return storedOrder(OrderPriority.ASAP);
    }

    private TaskWorker workerFor(TaskInterpreter interpreter) {
        var parser = FhirContext.forR4Cached().newJsonParser();
        // This environmental request has no patient. Rebuild the worker on each poll.
        TaskWorker worker = new TaskWorker(task, parser.encodeResourceToString(task), request, null);
        worker.setInterpreter(interpreter);
        worker.setExistanceChecker(checker);
        worker.setPersister(persisters.getObject());
        return worker;
    }

    private ElectronicOrder storedOrder(OrderPriority expectedPriority) {
        var parser = FhirContext.forR4Cached().newJsonParser();
        entityManager.flush();
        entityManager.clear();

        List<ElectronicOrder> matches = orders.getAll();
        assertEquals(1, matches.size());
        ElectronicOrder order = matches.get(0);
        assertEquals(ORDER_NUMBER, order.getExternalId());
        assertEquals(ElectronicOrderType.FHIR, order.getType());
        assertEquals(expectedPriority, order.getPriority());
        assertNull(order.getPatient());
        assertEquals(task.getIdElement().getIdPart(),
                parser.parseResource(Task.class, order.getData()).getIdElement().getIdPart());
        return order;
    }
}
