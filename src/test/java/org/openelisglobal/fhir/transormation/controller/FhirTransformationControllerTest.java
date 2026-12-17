package org.openelisglobal.fhir.transormation.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import org.hl7.fhir.r4.model.Bundle;
import org.itech.fhir.dataexport.api.service.DataExportService;
import org.itech.fhir.dataexport.core.dao.DataExportTaskDAO;
import org.itech.fhir.dataexport.core.service.DataExportTaskService;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.fhir.transormation.controller.FhirTransformationController.TransformationInfo;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class FhirTransformationControllerTest {

    @Mock
    private SampleService sampleService;
    @Mock
    private SampleHumanService sampleHumanService;
    @Mock
    private FhirTransformService fhirTransformService;
    @Mock
    private DataExportService dataExportService;
    @Mock
    private DataExportTaskService dataExportTaskService;

    private FhirTransformationController controller;

    @Before
    public void setUp() {
        controller = new FhirTransformationController();
        ReflectionTestUtils.setField(controller, "sampleService", sampleService);
        ReflectionTestUtils.setField(controller, "sampleHumanService", sampleHumanService);
        ReflectionTestUtils.setField(controller, "fhirTransformService", fhirTransformService);
        ReflectionTestUtils.setField(controller, "dataExportService", dataExportService);
        ReflectionTestUtils.setField(controller, "dataExportTaskService", dataExportTaskService);
    }

    @Test
    public void transformPersistFhirPatients_resetsRunningFlagAfterCompletionSoSubsequentCallsCanRun()
            throws Exception {
        DataExportTaskDAO taskDAO = mock(DataExportTaskDAO.class);
        when(dataExportTaskService.getDAO()).thenReturn(taskDAO);
        when(taskDAO.findAll()).thenReturn(Collections.emptyList());
        when(sampleHumanService.getAllPatientIdsWithSampleEnteredMissingFhirUuid())
                .thenReturn(Collections.singletonList("101"));
        when(fhirTransformService.transformPersistPatients(anyList()))
                .thenReturn(CompletableFuture.completedFuture(new Bundle()));

        TransformationInfo firstRun = controller.transformPersistFhirPatients(false, 100, 1, true);

        assertFalse(firstRun.running);
        assertEquals("Finished", firstRun.phase);
        assertEquals(1, firstRun.batches);

        TransformationInfo secondRun = controller.transformPersistFhirPatients(false, 100, 1, true);

        assertFalse(secondRun.running);
        assertEquals("Finished", secondRun.phase);
        assertEquals(1, secondRun.batches);
        verify(fhirTransformService, times(2)).transformPersistPatients(anyList());
    }

    @Test
    public void transformPersistFhirPatients_resetsRunningFlagWhenExceptionIsThrown() throws Exception {
        when(sampleHumanService.getAllPatientIdsWithSampleEnteredMissingFhirUuid())
                .thenThrow(new IllegalStateException("database error"));

        try {
            controller.transformPersistFhirPatients(false, 100, 1, true);
            fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
        }

        assertFalse(controller.getTransformationInfo().running);
    }
}
