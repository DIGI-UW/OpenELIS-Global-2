package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.api.MethodOutcome;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IRead;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import ca.uhn.fhir.rest.gclient.IUpdate;
import ca.uhn.fhir.rest.gclient.IUpdateTyped;
import ca.uhn.fhir.rest.server.exceptions.ResourceVersionConflictException;
import java.util.List;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1239: the order import follows "external orders" (R88), and the lab's
 * decision reaches the sender even when the sender's Task changed after the
 * poll.
 */
public class ExternalOrderImportTest {

    private static final String SOURCE = "http://shr.example/fhir/";

    private final FhirApiWorkFlowServiceImpl service = new FhirApiWorkFlowServiceImpl();
    private final FhirConfig config = mock(FhirConfig.class);
    private final FhirUtil fhirUtil = mock(FhirUtil.class);
    private final FhirFacilityOrganizationService facility = mock(FhirFacilityOrganizationService.class);
    private final DefaultConfigurationProperties properties = mock(DefaultConfigurationProperties.class);
    private final IGenericClient source = mock(IGenericClient.class);
    @SuppressWarnings("unchecked")
    private final IReadTyped<Task> readTyped = mock(IReadTyped.class);
    @SuppressWarnings("unchecked")
    private final IReadExecutable<Task> read = mock(IReadExecutable.class);
    private final IUpdate update = mock(IUpdate.class);
    private final IUpdateTyped updated = mock(IUpdateTyped.class);
    private Object previousFactory;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        when(factory.getBean(DefaultConfigurationProperties.class)).thenReturn(properties);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);
        ReflectionTestUtils.setField(service, "fhirConfig", config);
        ReflectionTestUtils.setField(service, "fhirUtil", fhirUtil);
        ReflectionTestUtils.setField(service, "facilityOrganizationService", facility);
        when(config.getRemoteStoreIdentifier()).thenReturn(List.of());
        when(fhirUtil.getFhirClient(anyString())).thenReturn(source);
        IRead reads = mock(IRead.class);
        when(source.read()).thenReturn(reads);
        when(reads.resource(Task.class)).thenReturn(readTyped);
        when(readTyped.withId("d441d11f")).thenReturn(read);
        when(source.update()).thenReturn(update);
        when(update.resource(any(IBaseResource.class))).thenReturn(updated);
        when(updated.execute()).thenReturn(new MethodOutcome());
    }

    @After
    public void restoreFactory() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    private void externalOrders(boolean on) {
        when(properties.isCaseInsensitivePropertyValueEqual(Property.ACCEPT_EXTERNAL_ORDERS, "true")).thenReturn(on);
    }

    @Test
    public void nothingIsImportedOrAnsweredWhileExternalOrdersAreOff() {
        externalOrders(false);

        service.beginTaskImportOrderPath(SOURCE);

        verify(config, never()).getRemoteStoreIdentifier();
        verify(fhirUtil, never()).getFhirClient(anyString());
    }

    @Test
    public void theImportLooksForTasksOnceExternalOrdersAreOn() {
        externalOrders(true);

        service.beginTaskImportOrderPath(SOURCE);

        verify(config).getRemoteStoreIdentifier();
    }

    private Task remote(String version, TaskStatus status) {
        Task task = new Task();
        task.setId("Task/d441d11f/_history/" + version);
        task.setStatus(status);
        return task;
    }

    private void storeHolds(Task first, Task... later) {
        when(read.execute()).thenReturn(first, later);
    }

    private List<Task> writes(int count) {
        ArgumentCaptor<IBaseResource> written = ArgumentCaptor.forClass(IBaseResource.class);
        verify(update, times(count)).resource(written.capture());
        return written.getAllValues().stream().map(Task.class::cast).toList();
    }

    @Test
    public void theDecisionIsWrittenOnTheVersionTheSenderHoldsNow() {
        Task polled = remote("1", TaskStatus.REQUESTED);
        polled.addIdentifier(new Identifier().setSystem(SOURCE).setValue("d441d11f"));
        storeHolds(remote("2", TaskStatus.REQUESTED));

        service.updateRemoteTaskStatus(source, polled, TaskStatus.ACCEPTED, null);

        Task written = writes(1).get(0);
        assertEquals("2", written.getIdElement().getVersionIdPart());
        assertEquals(TaskStatus.ACCEPTED, written.getStatus());
        assertTrue("the lab's identifier for the Task is kept", written.getIdentifier().stream()
                .anyMatch(id -> SOURCE.equals(id.getSystem()) && "d441d11f".equals(id.getValue())));
    }

    @Test
    public void aVersionConflictIsRetriedOnTheTaskReadAgain() {
        storeHolds(remote("2", TaskStatus.REQUESTED), remote("3", TaskStatus.REQUESTED));
        when(updated.execute()).thenThrow(new ResourceVersionConflictException("HTTP 409"))
                .thenReturn(new MethodOutcome());

        service.updateRemoteTaskStatus(source, remote("1", TaskStatus.REQUESTED), TaskStatus.ACCEPTED, null);

        List<Task> written = writes(2);
        assertEquals("3", written.get(1).getIdElement().getVersionIdPart());
        assertEquals(TaskStatus.ACCEPTED, written.get(1).getStatus());
    }

    @Test
    public void aStatusTheSenderSetMeanwhileIsNotOverwritten() {
        storeHolds(remote("2", TaskStatus.CANCELLED));

        service.updateRemoteTaskStatus(source, remote("1", TaskStatus.REQUESTED), TaskStatus.ACCEPTED, null);

        verify(update, never()).resource(any(IBaseResource.class));
    }

    @Test
    public void aTaskAlreadyCarryingTheDecisionIsLeftAlone() {
        storeHolds(remote("3", TaskStatus.ACCEPTED));

        service.updateRemoteTaskStatus(source, remote("1", TaskStatus.REQUESTED), TaskStatus.ACCEPTED, null);

        verify(update, never()).resource(any(IBaseResource.class));
    }

    @Test
    public void aConflictOnEveryAttemptIsReported() {
        when(read.execute()).thenAnswer(invocation -> remote("2", TaskStatus.REQUESTED));
        when(updated.execute()).thenThrow(new ResourceVersionConflictException("HTTP 409"));

        assertThrows(ResourceVersionConflictException.class, () -> service.updateRemoteTaskStatus(source,
                remote("1", TaskStatus.REQUESTED), TaskStatus.ACCEPTED, null));
        verify(read, times(3)).execute();
    }

    private static final String REFUSAL = "The order was refused: Person lastName: invalid name format, possibly illegal character";

    @Test
    public void theReasonForARejectionReachesTheSender() {
        storeHolds(remote("2", TaskStatus.REQUESTED));

        service.updateRemoteTaskStatus(source, remote("1", TaskStatus.REQUESTED), TaskStatus.REJECTED, REFUSAL);

        Task written = writes(1).get(0);
        assertEquals(TaskStatus.REJECTED, written.getStatus());
        assertEquals(REFUSAL, written.getStatusReason().getText());
    }

    @Test
    public void aDecisionWithoutAReasonWritesNoReason() {
        storeHolds(remote("2", TaskStatus.REQUESTED));

        service.updateRemoteTaskStatus(source, remote("1", TaskStatus.REQUESTED), TaskStatus.REJECTED, null);

        assertFalse(writes(1).get(0).hasStatusReason());
    }

    @Test
    public void aTaskWhoseOnlyOrderWasRefusedIsRejectedWithTheReason() {
        Task task = remote("1", TaskStatus.REQUESTED);

        FhirApiWorkFlowServiceImpl.decideTask(task, false, List.of(REFUSAL));

        assertEquals(TaskStatus.REJECTED, task.getStatus());
        assertEquals(REFUSAL, task.getStatusReason().getText());
    }

    @Test
    public void aTaskWithAnAcceptedOrderIsAcceptedWithoutAReason() {
        Task task = remote("1", TaskStatus.REQUESTED);

        FhirApiWorkFlowServiceImpl.decideTask(task, true, List.of(REFUSAL));

        assertEquals(TaskStatus.ACCEPTED, task.getStatus());
        assertFalse(task.hasStatusReason());
    }

    @Test
    public void aTaskRejectedForAnotherCauseCarriesNoReason() {
        Task task = remote("1", TaskStatus.REQUESTED);

        FhirApiWorkFlowServiceImpl.decideTask(task, false, List.of());

        assertEquals(TaskStatus.REJECTED, task.getStatus());
        assertFalse(task.hasStatusReason());
    }
}
