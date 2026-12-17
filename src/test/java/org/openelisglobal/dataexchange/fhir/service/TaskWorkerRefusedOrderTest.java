package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.util.List;
import java.util.Set;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker.CheckResult;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.InterpreterResults;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.OrderType;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.sample.valueholder.OrderPriority;

/**
 * OGC-1239: an order whose patient the lab's validation refuses (a name outside
 * the site's name rule) failed the same way on every poll, so its Task was
 * never decided and the import retried it every 20 seconds. It is a rejection
 * with the reason; any other failure is still raised for the next poll.
 *
 * <p>
 * Taking in an order stamps it through DateUtil, whose static setup reads the
 * site configuration, so this runs in the application context: a plain test
 * would leave DateUtil unusable for every later test in the same JVM.
 */
public class TaskWorkerRefusedOrderTest extends BaseWebContextSensitiveTest {

    private static final String ORDER_NUMBER = "QA1239-R88N";
    private static final String NAME_RULE = "invalid name format, possibly illegal character";

    private final IOrderPersister persister = mock(IOrderPersister.class);

    private TaskWorker worker(InterpreterResults interpreted, CheckResult found) {
        return worker(new ServiceRequest(), found, interpreted);
    }

    private TaskWorker worker(ServiceRequest request, CheckResult found, InterpreterResults... interpreted) {
        TaskInterpreter interpreter = mock(TaskInterpreter.class);
        when(interpreter.interpret(any(), any(), any())).thenReturn(List.of(interpreted));
        when(interpreter.getReferringOrderNumber()).thenReturn(ORDER_NUMBER);
        when(interpreter.getOrderType()).thenReturn(OrderType.REQUEST);
        when(interpreter.getOrderPriority()).thenReturn(OrderPriority.ROUTINE);
        IOrderExistanceChecker checker = mock(IOrderExistanceChecker.class);
        when(checker.check(ORDER_NUMBER)).thenReturn(found);

        Task polled = new Task();
        polled.setId("Task/f49d00cc/_history/6");
        TaskWorker worker = new TaskWorker(polled, "{}", request, new Patient());
        worker.setInterpreter(interpreter);
        worker.setExistanceChecker(checker);
        worker.setPersister(persister);
        worker.setStatusService(mock(IStatusService.class));
        return worker;
    }

    private static ConstraintViolationException nameRuleViolation() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        Path lastName = mock(Path.class);
        when(lastName.toString()).thenReturn("lastName");
        when(violation.getPropertyPath()).thenReturn(lastName);
        when(violation.getMessage()).thenReturn(NAME_RULE);
        when(violation.getRootBeanClass()).thenAnswer(invocation -> Person.class);
        return new ConstraintViolationException("Validation failed for classes [Person] during persist time",
                Set.of(violation));
    }

    private void persistingFailsWith(RuntimeException failure) {
        doThrow(failure).when(persister).persist(any(), any());
    }

    @Test
    public void anOrderWhosePatientNameBreaksTheSiteRuleIsRejectedWithTheReason() {
        persistingFailsWith(nameRuleViolation());
        TaskWorker worker = worker(InterpreterResults.OK, CheckResult.NOT_FOUND);

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());
        assertEquals("The order was refused: Person lastName: " + NAME_RULE, worker.getRejectionReason());
    }

    @Test
    public void aRefusalTheDataLayerWrapsIsStillARejection() {
        persistingFailsWith(new LIMSRuntimeException("Error in PersonDAOImpl insert", nameRuleViolation()));
        TaskWorker worker = worker(InterpreterResults.OK, CheckResult.NOT_FOUND);

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());
        assertEquals("The order was refused: Person lastName: " + NAME_RULE, worker.getRejectionReason());
    }

    @Test
    public void aNonConformingOrderWhosePatientIsRefusedIsRejectedWithTheReason() {
        persistingFailsWith(nameRuleViolation());
        TaskWorker worker = worker(InterpreterResults.UNSUPPORTED_TESTS, CheckResult.NOT_FOUND);

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());
        assertEquals("The order was refused: Person lastName: " + NAME_RULE, worker.getRejectionReason());
    }

    @Test
    public void anyOtherFailureIsRaisedSoTheNextPollTriesAgain() {
        RuntimeException outage = new LIMSRuntimeException("connection refused");
        persistingFailsWith(outage);
        TaskWorker worker = worker(InterpreterResults.OK, CheckResult.NOT_FOUND);

        assertSame(outage, assertThrows(RuntimeException.class, worker::handleOrderRequest));
        assertNull(worker.getRejectionReason());
    }

    /**
     * The shape OpenMRS sends: the concept's own coding, then LOINC, CIEL and
     * SNOMED codings, with the concept name as text.
     */
    private static ServiceRequest serumGlucose() {
        ServiceRequest request = new ServiceRequest();
        request.setCode(new CodeableConcept().setText("Serum glucose")
                .addCoding(new Coding(null, "887AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "Serum glucose"))
                .addCoding(new Coding("http://loinc.org", "2345-7", null))
                .addCoding(new Coding("https://cielterminology.org", "887", null)));
        return request;
    }

    @Test
    public void anOrderForATestTheLabDoesNotOfferIsRefusedNamingTheTest() {
        TaskWorker worker = worker(serumGlucose(), CheckResult.NOT_FOUND, InterpreterResults.UNSUPPORTED_TESTS);

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());
        assertEquals("The order was refused: this laboratory offers no test for Serum glucose (LOINC 2345-7)",
                worker.getRejectionReason());
        verify(persister).persist(any(), any());
    }

    @Test
    public void anOrderLeavingOutThePatientsSexAndBirthDateIsRefusedSayingSo() {
        TaskWorker worker = worker(serumGlucose(), CheckResult.NOT_FOUND, InterpreterResults.MISSING_PATIENT_GENDER,
                InterpreterResults.MISSING_PATIENT_DOB);

        assertEquals(TaskResult.MESSAGE_ERROR, worker.handleOrderRequest());
        assertEquals("The order was refused: it does not give the patient's sex, the patient's date of birth",
                worker.getRejectionReason());
    }

    @Test
    public void anOrderAlreadyHeldForATestNotOfferedIsRefusedAsADuplicate() {
        TaskWorker worker = worker(serumGlucose(), CheckResult.ORDER_FOUND_QUEUED,
                InterpreterResults.UNSUPPORTED_TESTS);

        assertEquals(TaskResult.DUPLICATE_ORDER, worker.handleOrderRequest());
        assertEquals("The order was refused: order " + ORDER_NUMBER + " has already been received",
                worker.getRejectionReason());
    }

    @Test
    public void anAcceptedOrderCarriesNoRejectionReason() {
        TaskWorker worker = worker(InterpreterResults.OK, CheckResult.NOT_FOUND);

        assertEquals(TaskResult.OK, worker.handleOrderRequest());
        assertNull(worker.getRejectionReason());
        verify(persister).persist(any(), any());
    }
}
