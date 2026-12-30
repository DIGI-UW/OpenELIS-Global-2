package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.MethodOutcome;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ICriterion;
import ca.uhn.fhir.rest.gclient.IQuery;
import ca.uhn.fhir.rest.gclient.IRead;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import ca.uhn.fhir.rest.gclient.IUntypedQuery;
import ca.uhn.fhir.rest.gclient.IUpdate;
import ca.uhn.fhir.rest.gclient.IUpdateExecutable;
import ca.uhn.fhir.rest.gclient.IUpdateTyped;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.service.FhirApiWorkFlowServiceImpl.OriginalReferralObjects;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionSystemException;

/**
 * Verifies that incoming FHIR order Tasks failing Hibernate/Bean Validation
 * (such as disallowed characters like digits in a patient name) are marked
 * {@code rejected} with a diagnostic {@code statusReason} rather than left
 * stuck in {@code requested} across polls (#5381).
 */
public class TaskImportDataErrorRejectionTest {

    private static final String REMOTE_STORE = "https://remote.openmrs.org/fhir";
    private static final String LOCAL_STORE = "https://local.openelis.org/fhir";

    private FhirApiWorkFlowServiceImpl service;
    private FhirUtil fhirUtil;
    private FhirConfig fhirConfig;
    private FhirFacilityOrganizationService facilityService;
    private IGenericClient remoteClient;
    private IGenericClient localClient;
    private IUpdateTyped remoteUpdateTyped;
    private IUpdateTyped localUpdateTyped;

    @Before
    public void setUp() {
        service = spy(new FhirApiWorkFlowServiceImpl());
        fhirUtil = mock(FhirUtil.class);
        fhirConfig = mock(FhirConfig.class);
        facilityService = mock(FhirFacilityOrganizationService.class);

        ReflectionTestUtils.setField(service, "fhirContext", FhirContext.forR4Cached());
        ReflectionTestUtils.setField(service, "fhirUtil", fhirUtil);
        ReflectionTestUtils.setField(service, "fhirConfig", fhirConfig);
        ReflectionTestUtils.setField(service, "facilityOrganizationService", facilityService);
        ReflectionTestUtils.setField(service, "localFhirStorePath", LOCAL_STORE);
        ReflectionTestUtils.setField(service, "remoteStoreUpdateStatus", Optional.of(true));

        remoteClient = mock(IGenericClient.class, RETURNS_DEEP_STUBS);
        localClient = mock(IGenericClient.class, RETURNS_DEEP_STUBS);
        when(fhirUtil.getFhirClient(REMOTE_STORE)).thenReturn(remoteClient);
        when(fhirUtil.getFhirClient(LOCAL_STORE)).thenReturn(localClient);

        remoteUpdateTyped = stubUpdate(remoteClient);
        localUpdateTyped = stubUpdate(localClient);
        doReturn(true).when(service).acceptsExternalOrders();
    }

    @SuppressWarnings("unchecked")
    private IUpdateTyped stubUpdate(IGenericClient client) {
        IUpdate update = mock(IUpdate.class);
        IUpdateTyped typed = mock(IUpdateTyped.class);
        IUpdateExecutable executable = mock(IUpdateExecutable.class);
        when(client.update()).thenReturn(update);
        when(update.resource(any(Task.class))).thenReturn(typed);
        when(typed.execute()).thenReturn(new MethodOutcome());
        return typed;
    }

    @SuppressWarnings("unchecked")
    private void stubRead(IGenericClient client, String id, Task task) {
        IRead read = mock(IRead.class);
        IReadTyped<Task> readTyped = mock(IReadTyped.class);
        IReadExecutable<Task> readExecutable = mock(IReadExecutable.class);
        when(client.read()).thenReturn(read);
        when(read.resource(Task.class)).thenReturn(readTyped);
        when(readTyped.withId(id)).thenReturn(readExecutable);
        when(readExecutable.execute()).thenReturn(task);
    }

    @Test
    public void constraintViolationRejectsRemoteAndLocalTaskWithReason() throws Exception {
        Task remoteTask = new Task();
        remoteTask.setId("Task/remote-task-1");
        remoteTask.setStatus(TaskStatus.REQUESTED);
        stubRead(remoteClient, "remote-task-1", remoteTask);

        OriginalReferralObjects localObjects = localObjectsFor(remoteTask);
        TaskWorker worker = mock(TaskWorker.class);
        doReturn(localObjects).when(service).saveRemoteTaskAsLocalTask(remoteClient, remoteTask, null, REMOTE_STORE);
        doReturn(worker).when(service).createTaskWorker(eq(remoteTask), any(ServiceRequest.class),
                eq(localObjects.patient));

        @SuppressWarnings("unchecked")
        ConstraintViolation<Object> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        when(path.toString()).thenReturn("lastName");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("must use allowed characters");
        ConstraintViolationException cve = new ConstraintViolationException(Set.of(violation));
        when(worker.handleOrderRequest())
                .thenThrow(new TransactionSystemException("Could not commit JPA transaction", cve));

        service.processTaskImportOrder(remoteTask, REMOTE_STORE, remoteClient, null);

        assertEquals(TaskStatus.REJECTED, remoteTask.getStatus());
        assertEquals(TaskStatus.REJECTED, localObjects.task.getStatus());
        assertNotNull(remoteTask.getStatusReason());
        assertTrue(remoteTask.getStatusReason().getText().contains("lastName"));
        assertTrue(remoteTask.getStatusReason().getText().contains("must use allowed characters"));
        assertEquals(remoteTask.getStatusReason().getText(), localObjects.task.getStatusReason().getText());
        verify(remoteUpdateTyped).execute();
        verify(localUpdateTyped).execute();
    }

    @Test
    public void acceptedOrderSetsAcceptedStatusWithoutRejectionReason() throws Exception {
        Task remoteTask = new Task();
        remoteTask.setId("Task/remote-task-2");
        remoteTask.setStatus(TaskStatus.REQUESTED);
        stubRead(remoteClient, "remote-task-2", remoteTask);

        OriginalReferralObjects localObjects = localObjectsFor(remoteTask);
        TaskWorker worker = mock(TaskWorker.class);
        doReturn(localObjects).when(service).saveRemoteTaskAsLocalTask(remoteClient, remoteTask, null, REMOTE_STORE);
        doReturn(worker).when(service).createTaskWorker(eq(remoteTask), any(ServiceRequest.class),
                eq(localObjects.patient));
        when(worker.handleOrderRequest()).thenReturn(TaskResult.OK);

        service.processTaskImportOrder(remoteTask, REMOTE_STORE, remoteClient, null);

        assertEquals(TaskStatus.ACCEPTED, remoteTask.getStatus());
        assertEquals(TaskStatus.ACCEPTED, localObjects.task.getStatus());
        assertFalse(remoteTask.hasStatusReason());
        assertFalse(localObjects.task.hasStatusReason());
        verify(remoteUpdateTyped).execute();
        verify(localUpdateTyped).execute();
    }

    @Test
    public void transientFailureLeavesTaskRequestedForRetry() throws Exception {
        Task remoteTask = new Task();
        remoteTask.setId("Task/remote-task-3");
        remoteTask.setStatus(TaskStatus.REQUESTED);

        OriginalReferralObjects localObjects = localObjectsFor(remoteTask);
        TaskWorker worker = mock(TaskWorker.class);
        doReturn(localObjects).when(service).saveRemoteTaskAsLocalTask(remoteClient, remoteTask, null, REMOTE_STORE);
        doReturn(worker).when(service).createTaskWorker(eq(remoteTask), any(ServiceRequest.class),
                eq(localObjects.patient));
        when(worker.handleOrderRequest()).thenThrow(new RuntimeException("temporary DB timeout"));

        assertThrows(RuntimeException.class,
                () -> service.processTaskImportOrder(remoteTask, REMOTE_STORE, remoteClient, null));

        assertEquals(TaskStatus.REQUESTED, remoteTask.getStatus());
        assertEquals(TaskStatus.REQUESTED, localObjects.task.getStatus());
        verify(remoteUpdateTyped, never()).execute();
        verify(localUpdateTyped, never()).execute();
    }

    @Test
    public void dataErrorBeforeLocalTaskCreationStillRejectsRemoteTask() throws Exception {
        Task remoteTask = new Task();
        remoteTask.setId("Task/remote-task-4");
        remoteTask.setStatus(TaskStatus.REQUESTED);
        stubRead(remoteClient, "remote-task-4", remoteTask);
        Bundle searchBundle = pollReturns(remoteTask);
        failLocalSaveWithInvalidFirstName(remoteTask, searchBundle);

        service.beginTaskImportOrderPath(REMOTE_STORE);

        assertEquals(TaskStatus.REJECTED, remoteTask.getStatus());
        assertNotNull(remoteTask.getStatusReason());
        assertTrue(remoteTask.getStatusReason().getText().contains("firstName"));
        verify(remoteUpdateTyped).execute();
    }

    @Test
    public void dataErrorBeforeLocalTaskCreationLeavesATaskTheSenderCancelledAlone() throws Exception {
        Task polledTask = new Task();
        polledTask.setId("Task/remote-task-5");
        polledTask.setStatus(TaskStatus.REQUESTED);
        Task cancelledSince = polledTask.copy();
        cancelledSince.setStatus(TaskStatus.CANCELLED);
        stubRead(remoteClient, "remote-task-5", cancelledSince);
        Bundle searchBundle = pollReturns(polledTask);
        failLocalSaveWithInvalidFirstName(polledTask, searchBundle);

        service.beginTaskImportOrderPath(REMOTE_STORE);

        assertEquals(TaskStatus.CANCELLED, cancelledSince.getStatus());
        verify(remoteUpdateTyped, never()).execute();
    }

    private Bundle pollReturns(Task remoteTask) {
        Bundle searchBundle = new Bundle();
        searchBundle.addEntry().setResource(remoteTask);
        when(fhirConfig.getRemoteStoreIdentifier()).thenReturn(List.of("Organization/lab-1"));
        when(facilityService.getFacilityUuid()).thenReturn(null);
        @SuppressWarnings("unchecked")
        IUntypedQuery<org.hl7.fhir.instance.model.api.IBaseBundle> untypedQuery = mock(IUntypedQuery.class);
        @SuppressWarnings("unchecked")
        IQuery<org.hl7.fhir.instance.model.api.IBaseBundle> rawQuery = mock(IQuery.class);
        @SuppressWarnings("unchecked")
        IQuery<Bundle> typedQuery = mock(IQuery.class);
        when(remoteClient.search()).thenReturn(untypedQuery);
        when(untypedQuery.forResource(Task.class)).thenReturn(rawQuery);
        when(rawQuery.returnBundle(Bundle.class)).thenReturn(typedQuery);
        when(typedQuery.where(any(ICriterion.class))).thenReturn(typedQuery);
        when(typedQuery.execute()).thenReturn(searchBundle);
        return searchBundle;
    }

    private void failLocalSaveWithInvalidFirstName(Task remoteTask, Bundle searchBundle) throws Exception {
        @SuppressWarnings("unchecked")
        ConstraintViolation<Object> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        when(path.toString()).thenReturn("firstName");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("invalid characters");
        ConstraintViolationException cve = new ConstraintViolationException(Collections.singleton(violation));
        doThrow(new TransactionSystemException("Could not commit", cve)).when(service)
                .saveRemoteTaskAsLocalTask(remoteClient, remoteTask, searchBundle, REMOTE_STORE);
    }

    private OriginalReferralObjects localObjectsFor(Task remoteTask) {
        OriginalReferralObjects objects = service.new OriginalReferralObjects();
        Task localTask = remoteTask.copy();
        localTask.setStatus(TaskStatus.REQUESTED);
        objects.task = localTask;
        Patient patient = new Patient();
        patient.setId("Patient/p1");
        patient.addName().setFamily("Test01").addGiven("Jane");
        objects.patient = patient;
        ServiceRequest sr = new ServiceRequest();
        sr.setId("ServiceRequest/sr1");
        objects.serviceRequests = List.of(sr);
        return objects;
    }
}
