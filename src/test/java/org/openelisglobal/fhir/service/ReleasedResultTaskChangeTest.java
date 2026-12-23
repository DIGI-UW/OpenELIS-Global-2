package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;

/**
 * OGC-1814: an EMR reads results from the Tasks the lab changed since it last
 * looked. A corrected result is released again, so the order's Task and the
 * EMR's referring Task carry the time of the latest release and change with it;
 * a write that releases nothing leaves them as they are.
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ReleasedResultTaskChangeTest {

    private static final Timestamp FIRST_RELEASE = Timestamp.valueOf("2026-12-20 07:15:31.272");
    private static final Timestamp CORRECTION = Timestamp.valueOf("2026-12-20 07:16:10.283");

    @Mock
    private FhirConfig fhirConfig;
    @Mock
    private ElectronicOrderService electronicOrderService;
    @Mock
    private SampleService sampleService;
    @Mock
    private SampleHumanService sampleHumanService;
    @Mock
    private IStatusService statusService;
    @Mock
    private FhirCommonTransformService common;

    @InjectMocks
    private TaskTransformServiceImpl transformService;

    private Sample sample;
    private Analysis hemoglobin;
    private Analysis hematocrit;

    @Before
    public void setUp() {
        sample = new Sample();
        sample.setId("1036");
        sample.setAccessionNumber("DEV01260000000001730");
        sample.setFhirUuid(UUID.fromString("0b6f3a52-1814-4c2e-9d7a-5e1f0c3b8a61"));
        sample.setStatusId("3");

        hemoglobin = analysis("1353", "6c1e8f20-1814-4a3b-8d5e-2f7a9c0b1d43", CORRECTION);
        hematocrit = analysis("1354", "9d2f4a61-1814-4b7c-a1e8-3c5d7f9b0e25", FIRST_RELEASE);
        when(sampleService.getAnalysis(sample)).thenReturn(List.of(hemoglobin, hematocrit));
        when(electronicOrderService.getElectronicOrdersByExternalId(any())).thenReturn(List.of());
        when(fhirConfig.getOeFhirSystem()).thenReturn("http://openelis-global.org");
        when(common.createReferenceFor(any(ResourceType.class), anyString()))
                .thenAnswer(call -> new Reference(call.getArgument(0) + "/" + call.getArgument(1)));
        when(statusService.getStatusID(OrderStatus.Entered)).thenReturn("1");
        when(statusService.getStatusID(OrderStatus.Started)).thenReturn("2");
        when(statusService.getStatusID(OrderStatus.Finished)).thenReturn("3");
    }

    private static Analysis analysis(String id, String fhirUuid, Timestamp released) {
        Analysis analysis = mock(Analysis.class);
        when(analysis.getId()).thenReturn(id);
        when(analysis.getFhirUuidAsString()).thenReturn(fhirUuid);
        when(analysis.getReleasedDate()).thenReturn(released);
        return analysis;
    }

    private static Task completedOrder(Timestamp lastRelease) {
        Task task = new Task().setStatus(TaskStatus.COMPLETED);
        task.addOutput().setValue(new Reference("DiagnosticReport/6c1e8f20-1814-4a3b-8d5e-2f7a9c0b1d43"));
        if (lastRelease != null) {
            task.setLastModified(new Date(lastRelease.getTime()));
        }
        return task;
    }

    @Test
    public void aFinishedOrdersTaskCarriesItsLatestRelease() {
        Task task = transformService.transformToTask(sample);

        assertEquals(CORRECTION.getTime(), task.getLastModified().getTime());
    }

    @Test
    public void aResultWithoutAReleaseTimeIsLeftOut() {
        when(hemoglobin.getReleasedDate()).thenReturn(null);

        Task task = transformService.transformToTask(sample);

        assertEquals(FIRST_RELEASE.getTime(), task.getLastModified().getTime());
    }

    @Test
    public void aFinishedOrderWithNoReleaseTimeCarriesNone() {
        when(hemoglobin.getReleasedDate()).thenReturn(null);
        when(hematocrit.getReleasedDate()).thenReturn(null);

        assertFalse(transformService.transformToTask(sample).hasLastModified());
    }

    @Test
    public void anOrderStillInProgressCarriesNoReleaseTime() {
        sample.setStatusId("2");

        assertFalse(transformService.transformToTask(sample).hasLastModified());
    }

    @Test
    public void aCorrectionMovesTheReferringTasksReleaseTime() {
        Task referring = new Task().setStatus(TaskStatus.ACCEPTED);
        transformService.updateReferringTaskWithTaskInfo(referring, completedOrder(FIRST_RELEASE));

        transformService.updateReferringTaskWithTaskInfo(referring, completedOrder(CORRECTION));

        assertEquals(CORRECTION.getTime(), referring.getLastModified().getTime());
        assertEquals(1, referring.getOutput().size());
    }

    @Test
    public void anOrderReleasedEarlierDoesNotMoveASharedReferringTaskBack() {
        Task referring = new Task().setStatus(TaskStatus.ACCEPTED);
        transformService.updateReferringTaskWithTaskInfo(referring, completedOrder(CORRECTION));

        transformService.updateReferringTaskWithTaskInfo(referring, completedOrder(FIRST_RELEASE));

        assertEquals(CORRECTION.getTime(), referring.getLastModified().getTime());
    }

    @Test
    public void anOrderNotCompletedLeavesTheReferringTasksReleaseTime() {
        Task referring = new Task().setStatus(TaskStatus.ACCEPTED);
        Task inProgress = completedOrder(CORRECTION).setStatus(TaskStatus.INPROGRESS);

        transformService.updateReferringTaskWithTaskInfo(referring, inProgress);

        assertFalse(referring.hasLastModified());
    }
}
