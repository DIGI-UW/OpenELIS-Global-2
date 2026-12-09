package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import java.util.List;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.Test;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker.CheckResult;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.InterpreterResults;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.OrderType;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;

/**
 * OGC-1239: a Task the lab imported is polled again when the sender's store
 * refused the status update. It is the same order, acknowledged as accepted,
 * not a duplicate of itself; another Task with the same order number still is.
 */
public class TaskWorkerImportedTaskTest {

    private static final String ORDER_NUMBER = "QA1239-R88B";

    private final IOrderPersister persister = mock(IOrderPersister.class);

    private TaskResult handle(String polledTaskId, String importedTaskId, CheckResult found, OrderType type) {
        TaskInterpreter interpreter = mock(TaskInterpreter.class);
        when(interpreter.interpret(any(), any(), any())).thenReturn(List.of(InterpreterResults.OK));
        when(interpreter.getReferringOrderNumber()).thenReturn(ORDER_NUMBER);
        when(interpreter.getOrderType()).thenReturn(type);
        IOrderExistanceChecker checker = mock(IOrderExistanceChecker.class);
        when(checker.check(ORDER_NUMBER)).thenReturn(found);
        ElectronicOrderService orders = mock(ElectronicOrderService.class);
        ElectronicOrder imported = new ElectronicOrder();
        imported.setExternalId(ORDER_NUMBER);
        imported.setType(ElectronicOrderType.FHIR);
        imported.setData(FhirContext.forR4Cached().newJsonParser()
                .encodeResourceToString(new Task().setStatus(Task.TaskStatus.REQUESTED).setId(importedTaskId)));
        when(orders.getElectronicOrdersByExternalId(ORDER_NUMBER)).thenReturn(List.of(imported));

        Task polled = new Task();
        polled.setId("Task/" + polledTaskId + "/_history/2");
        TaskWorker worker = new TaskWorker(polled, "{}", new ServiceRequest(), new Patient());
        worker.setInterpreter(interpreter);
        worker.setExistanceChecker(checker);
        worker.setPersister(persister);
        worker.setElectronicOrderService(orders);
        return worker.handleOrderRequest();
    }

    @Test
    public void aQueuedOrderPolledAgainFromItsOwnTaskIsAccepted() {
        assertEquals(TaskResult.OK, handle("d441d11f", "d441d11f", CheckResult.ORDER_FOUND_QUEUED, OrderType.REQUEST));
        verify(persister, never()).persist(any(), any());
    }

    @Test
    public void anOrderInProgressPolledAgainFromItsOwnTaskIsAccepted() {
        assertEquals(TaskResult.OK,
                handle("d441d11f", "d441d11f", CheckResult.ORDER_FOUND_INPROGRESS, OrderType.REQUEST));
    }

    @Test
    public void anotherTaskWithTheSameOrderNumberIsStillADuplicate() {
        assertEquals(TaskResult.DUPLICATE_ORDER,
                handle("f49d00cc", "d441d11f", CheckResult.ORDER_FOUND_QUEUED, OrderType.REQUEST));
        assertEquals(TaskResult.DUPLICATE_ORDER,
                handle("f49d00cc", "d441d11f", CheckResult.ORDER_FOUND_INPROGRESS, OrderType.REQUEST));
        verify(persister, never()).persist(any(), any());
    }

    @Test
    public void aCancellationOfAnOrderInProgressIsStillRefused() {
        assertEquals(TaskResult.NON_CANCELABLE_ORDER,
                handle("d441d11f", "d441d11f", CheckResult.ORDER_FOUND_INPROGRESS, OrderType.CANCEL));
    }
}
