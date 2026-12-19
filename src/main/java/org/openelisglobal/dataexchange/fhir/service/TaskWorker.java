package org.openelisglobal.dataexchange.fhir.service;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.IOrderExistanceChecker.CheckResult;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.InterpreterResults;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.OrderType;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.dataexchange.order.action.MessagePatient;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.annotation.Autowired;

public class TaskWorker {

    @Autowired
    private FhirContext fhirContext;

    public enum TaskResult {
        OK, DUPLICATE_ORDER, NON_CANCELABLE_ORDER, MESSAGE_ERROR
    }

    private String message = "";
    private Task task = new Task();
    private ServiceRequest serviceRequest = null;
    private Patient patient = new Patient();
    private TaskInterpreter interpreter;
    private IOrderExistanceChecker existanceChecker;
    private IOrderPersister persister;
    private IStatusService statusService;
    private ElectronicOrderService electronicOrderService;
    private List<InterpreterResults> interpretResults;
    private CheckResult checkResult;
    private String rejectionReason;

    public TaskWorker(Task incomingTask, String incomingMessage, ServiceRequest incomingServiceRequest,
            Patient incomingPatient) {
        task = incomingTask;
        message = incomingMessage;
        serviceRequest = incomingServiceRequest;
        patient = incomingPatient;
    }

    public void setInterpreter(TaskInterpreter interpreter) {
        this.interpreter = interpreter;
    }

    public void setExistanceChecker(IOrderExistanceChecker orderExistanceChecker) {
        existanceChecker = orderExistanceChecker;
    }

    public void setPersister(IOrderPersister taskPersister) {
        persister = taskPersister;
    }

    private IStatusService getStatusService() {
        if (statusService == null) {
            statusService = SpringContext.getBean(IStatusService.class);
        }
        return statusService;
    }

    public void setStatusService(IStatusService statusService) {
        this.statusService = statusService;
    }

    public List<InterpreterResults> getMessageErrors() {
        return interpretResults;
    }

    public List<String> getUnsupportedTests() {
        return interpreter.getUnsupportedTests();
    }

    public List<String> getUnsupportedPanels() {
        return interpreter.getUnsupportedPanels();
    }

    public CheckResult getExistanceCheckResult() {
        return checkResult;
    }

    /**
     * Why the order was refused for its content: a patient name outside the site's
     * name rule, a test this laboratory does not offer, or patient details the
     * order leaves out. Null when it was not refused for its content.
     */
    public String getRejectionReason() {
        return rejectionReason;
    }

    /**
     * Takes in the Task's order. An order whose patient the lab's validation
     * refuses (a name outside the site's name rule) fails the same way on every
     * poll, so it is answered as a rejection with the reason instead of being
     * raised; any other failure is raised and the next poll tries again (OGC-1239).
     */
    public TaskResult handleOrderRequest() throws IllegalStateException {
        if (interpreter == null || persister == null || existanceChecker == null) {
            throw new IllegalStateException("Interpreter, existanceChecker or persister have not been set");
        }
        try {
            return takeInOrder();
        } catch (RuntimeException e) {
            ConstraintViolationException refusal = constraintViolation(e);
            if (refusal == null) {
                throw e;
            }
            rejectionReason = describe(refusal);
            LogEvent.logWarn(this.getClass().getSimpleName(), "handleOrderRequest",
                    "order " + interpreter.getReferringOrderNumber() + " from Task "
                            + (task == null ? "" : task.getIdElement().getIdPart()) + " is rejected: "
                            + rejectionReason);
            return TaskResult.MESSAGE_ERROR;
        }
    }

    private static ConstraintViolationException constraintViolation(Throwable failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation) {
                return violation;
            }
            cause = cause.getCause() == cause ? null : cause.getCause();
        }
        return null;
    }

    private static String describe(ConstraintViolationException refusal) {
        Set<ConstraintViolation<?>> violations = refusal.getConstraintViolations();
        if (violations == null || violations.isEmpty()) {
            return "The order was refused: " + refusal.getMessage();
        }
        return "The order was refused: "
                + violations.stream().map(TaskWorker::describe).sorted().collect(Collectors.joining("; "));
    }

    private static String describe(ConstraintViolation<?> violation) {
        String entity = violation.getRootBeanClass() == null ? "" : violation.getRootBeanClass().getSimpleName() + " ";
        return entity + violation.getPropertyPath() + ": " + violation.getMessage();
    }

    /**
     * The test the request asks for, as the sender names it: its text or display
     * with the LOINC code, so the sender can tell which of its orders the lab does
     * not offer (OGC-1239).
     */
    private String requestedTest() {
        CodeableConcept code = serviceRequest == null ? null : serviceRequest.getCode();
        if (code == null || code.isEmpty()) {
            return "the test requested";
        }
        Coding loinc = code.getCoding().stream()
                .filter(coding -> "http://loinc.org".equalsIgnoreCase(coding.getSystem())).findFirst().orElse(null);
        String name = !GenericValidator.isBlankOrNull(code.getText()) ? code.getText()
                : code.getCoding().stream().map(Coding::getDisplay)
                        .filter(display -> !GenericValidator.isBlankOrNull(display)).findFirst().orElse(null);
        if (loinc != null && !GenericValidator.isBlankOrNull(loinc.getCode())) {
            return name == null ? "LOINC " + loinc.getCode() : name + " (LOINC " + loinc.getCode() + ")";
        }
        if (name != null) {
            return name;
        }
        Coding first = code.getCodingFirstRep();
        return GenericValidator.isBlankOrNull(first.getCode()) ? "the test requested"
                : first.getSystem() + " " + first.getCode();
    }

    /** What the order leaves out about its patient, in the sender's terms. */
    private static String missingPatientData(List<InterpreterResults> results) {
        List<String> missing = new ArrayList<>();
        for (InterpreterResults result : results) {
            switch (result) {
            case MISSING_PATIENT_GENDER -> missing.add("the patient's sex");
            case MISSING_PATIENT_DOB -> missing.add("the patient's date of birth");
            case MISSING_PATIENT_IDENTIFIER -> missing.add("an identifier for the patient");
            case MISSING_PATIENT_GUID -> missing.add("the patient's id");
            default -> {
            }
            }
        }
        return missing.isEmpty() ? "the patient's details" : String.join(", ", missing);
    }

    private TaskResult takeInOrder() {
        interpretResults = interpreter.interpret(task, serviceRequest, patient);
        String referringOrderNumber = interpreter.getReferringOrderNumber();
        OrderType orderType = interpreter.getOrderType();
        OrderPriority priority = interpreter.getOrderPriority();
        MessagePatient patient = interpreter.getMessagePatient();
        checkResult = existanceChecker.check(referringOrderNumber);

        if (interpretResults.get(0) == InterpreterResults.OK) {

            // OGC-1145 FR-8: a specimen-ambiguous order with no specimen coding
            // queues on the AwaitingSpecimen hold — same lifecycle as Entered,
            // but the queue shows it needs the accessioner's sample-type choice.
            ExternalOrderStatus entryStatus = interpreter.isSpecimenClarificationNeeded()
                    ? ExternalOrderStatus.AwaitingSpecimen
                    : ExternalOrderStatus.Entered;
            switch (checkResult) {
            case ORDER_FOUND_QUEUED:
                if (orderType == OrderType.CANCEL) {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "cancelling order: " + referringOrderNumber);
                    cancelOrder(referringOrderNumber);
                    return TaskResult.OK;
                } else if (importedFromThisTask(referringOrderNumber)) {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "order " + referringOrderNumber + " was already imported from this Task");
                    return TaskResult.OK;
                } else {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "duplicate order found: " + referringOrderNumber);
                    rejectionReason = duplicateReason(referringOrderNumber, checkResult);
                    return TaskResult.DUPLICATE_ORDER;
                }
            case ORDER_FOUND_INPROGRESS:
                LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                        "order: " + referringOrderNumber + " is duplicate or already in progress");
                if (orderType == OrderType.CANCEL) {
                    return TaskResult.NON_CANCELABLE_ORDER;
                }
                if (importedFromThisTask(referringOrderNumber)) {
                    return TaskResult.OK;
                }
                rejectionReason = duplicateReason(referringOrderNumber, checkResult);
                return TaskResult.DUPLICATE_ORDER;
            case NOT_FOUND:
                if (orderType == OrderType.CANCEL) {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "cant cancel order not found");
                    return TaskResult.NON_CANCELABLE_ORDER;
                } else {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "no order found, entering order: " + referringOrderNumber);
                    insertNewOrder(referringOrderNumber, message, patient, priority, entryStatus);
                    return TaskResult.OK;
                }
            case ORDER_FOUND_CANCELED:
                if (orderType == OrderType.CANCEL) {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "can't cancel already cancelled order: " + referringOrderNumber);
                    return TaskResult.NON_CANCELABLE_ORDER;
                } else {
                    LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                            "order found cancelled, entering order: " + referringOrderNumber);
                    insertNewOrder(referringOrderNumber, message, patient, priority, entryStatus);
                    return TaskResult.OK;
                }
            default:
                LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                        "undetermined issue in correctly interpreted request: " + interpretResults.get(0).toString()
                                + " check result: " + checkResult + " for: " + referringOrderNumber + " " + orderType
                                + " ");
                insertNewOrder(referringOrderNumber, message, patient, priority, ExternalOrderStatus.NonConforming);
                return TaskResult.MESSAGE_ERROR;
            }

        } else if (interpretResults.get(0) == InterpreterResults.UNSUPPORTED_TESTS
                && checkResult == CheckResult.ORDER_FOUND_QUEUED) {
            if (orderType == OrderType.CANCEL) {
                LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                        "cancelling order: " + referringOrderNumber + " despite wrong test specified");
                cancelOrder(referringOrderNumber);
                return TaskResult.OK;
            } else if (importedFromThisTask(referringOrderNumber)) {
                LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                        "order " + referringOrderNumber + " was already refused from this Task");
                rejectionReason = nonConformingReason();
                return TaskResult.MESSAGE_ERROR;
            } else {
                LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                        "order: " + referringOrderNumber + " already entered");
                rejectionReason = duplicateReason(referringOrderNumber, checkResult);
                return TaskResult.DUPLICATE_ORDER;
            }
        } else if (orderType != OrderType.CANCEL && checkResult == CheckResult.ORDER_FOUND_QUEUED
                && importedFromThisTask(referringOrderNumber)) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                    "order " + referringOrderNumber + " was already refused from this Task");
            rejectionReason = nonConformingReason();
            return TaskResult.MESSAGE_ERROR;
        } else if (orderType != OrderType.CANCEL && (checkResult == CheckResult.ORDER_FOUND_QUEUED
                || checkResult == CheckResult.ORDER_FOUND_INPROGRESS)) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                    "duplicate order (" + checkResult + ", " + interpretResults.get(0) + "): " + referringOrderNumber);
            rejectionReason = duplicateReason(referringOrderNumber, checkResult);
            return TaskResult.DUPLICATE_ORDER;
        } else if (interpretResults.get(0) == InterpreterResults.UNSUPPORTED_TESTS) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest",
                    "TaskWorker:unsupported tests: " + referringOrderNumber + orderType);
            insertNewOrder(referringOrderNumber, message, patient, priority, ExternalOrderStatus.NonConforming);
            rejectionReason = nonConformingReason();
            return TaskResult.MESSAGE_ERROR;
        } else if (interpretResults.get(0) == InterpreterResults.MISSING_PATIENT_GUID
                || interpretResults.get(0) == InterpreterResults.MISSING_PATIENT_DOB
                || interpretResults.get(0) == InterpreterResults.MISSING_PATIENT_GENDER
                || interpretResults.get(0) == InterpreterResults.MISSING_PATIENT_IDENTIFIER) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest", "missing patient info: "
                    + interpretResults.get(0).toString() + "for" + referringOrderNumber + " " + orderType + " ");
            insertNewOrder(referringOrderNumber, message, patient, priority, ExternalOrderStatus.NonConforming);
            rejectionReason = nonConformingReason();
            return TaskResult.MESSAGE_ERROR;
        } else {
            LogEvent.logDebug(this.getClass().getSimpleName(), "handleOrderRequest", "undetermined issue: "
                    + interpretResults.get(0).toString() + " for: " + referringOrderNumber + " " + orderType + " ");
            insertNewOrder(referringOrderNumber, message, patient, priority, ExternalOrderStatus.NonConforming);
            return TaskResult.MESSAGE_ERROR;
        }
    }

    /**
     * Why an order that does not conform was refused, or null when the interpreter
     * gave no reason the sender can act on. A Task polled again while its refused
     * order is still queued gets the same reason back, so the sender still learns
     * what to fix when the first status update never reached it.
     */
    private String nonConformingReason() {
        InterpreterResults first = interpretResults.get(0);
        if (first == InterpreterResults.UNSUPPORTED_TESTS) {
            return "The order was refused: this laboratory offers no test for " + requestedTest();
        }
        if (first == InterpreterResults.MISSING_PATIENT_GUID || first == InterpreterResults.MISSING_PATIENT_DOB
                || first == InterpreterResults.MISSING_PATIENT_GENDER
                || first == InterpreterResults.MISSING_PATIENT_IDENTIFIER) {
            return "The order was refused: it does not give " + missingPatientData(interpretResults);
        }
        return null;
    }

    private static String duplicateReason(String orderNumber, CheckResult result) {
        return "The order was refused: order " + orderNumber
                + (result == CheckResult.ORDER_FOUND_INPROGRESS ? " is already being processed"
                        : " has already been received");
    }

    /**
     * Whether an order with this number was imported from this very Task. A Task
     * the lab imported but could not acknowledge (the sender's store refused the
     * status update) is polled again; it is the same order, so it is acknowledged
     * as accepted instead of being rejected as a duplicate of itself.
     */
    private boolean importedFromThisTask(String referringOrderNumber) {
        String taskId = task == null ? null : task.getIdElement().getIdPart();
        if (GenericValidator.isBlankOrNull(taskId) || GenericValidator.isBlankOrNull(referringOrderNumber)) {
            return false;
        }
        for (ElectronicOrder existing : getElectronicOrderService()
                .getElectronicOrdersByExternalId(referringOrderNumber)) {
            if (taskId.equals(storedTaskId(existing))) {
                return true;
            }
        }
        return false;
    }

    private static String storedTaskId(ElectronicOrder existing) {
        if (existing.getType() != ElectronicOrderType.FHIR || GenericValidator.isBlankOrNull(existing.getData())) {
            return null;
        }
        try {
            return FhirContext.forR4Cached().newJsonParser().parseResource(Task.class, existing.getData())
                    .getIdElement().getIdPart();
        } catch (DataFormatException | ClassCastException e) {
            return null;
        }
    }

    private ElectronicOrderService getElectronicOrderService() {
        if (electronicOrderService == null) {
            electronicOrderService = SpringContext.getBean(ElectronicOrderService.class);
        }
        return electronicOrderService;
    }

    public void setElectronicOrderService(ElectronicOrderService electronicOrderService) {
        this.electronicOrderService = electronicOrderService;
    }

    private void cancelOrder(String referringOrderNumber) {
        LogEvent.logDebug(this.getClass().getSimpleName(), "cancelOrder", "cancelOrder: ");
        persister.cancelOrder(referringOrderNumber);
    }

    private void insertNewOrder(String referringOrderNumber, String message, MessagePatient patient,
            OrderPriority orderPriority, ExternalOrderStatus eoStatus) {
        LogEvent.logDebug(this.getClass().getSimpleName(), "insertNewOrder",
                "TaskWorker:insertNewOrder: " + referringOrderNumber);
        ElectronicOrder eOrder = new ElectronicOrder();
        eOrder.setExternalId(referringOrderNumber);
        eOrder.setData(message);
        eOrder.setStatusId(getStatusService().getStatusID(eoStatus));
        eOrder.setOrderTimestamp(DateUtil.getNowAsTimestamp());
        eOrder.setSysUserId(persister.getServiceUserId());
        eOrder.setType(ElectronicOrderType.FHIR);
        eOrder.setPriority(orderPriority);

        persister.persist(patient, eOrder);
    }
}
