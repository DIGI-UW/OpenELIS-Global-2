package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.hl7.fhir.r4.model.DiagnosticReport.DiagnosticReportStatus;
import org.hl7.fhir.r4.model.Observation.ObservationStatus;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;

@RunWith(MockitoJUnitRunner.Silent.class)
public class CanceledAnalysisStatusTest {

    @Mock
    private FhirConfig fhirConfig;
    @Mock
    private AnalysisAnchorService analysisAnchorService;
    @Mock
    private IStatusService statusService;
    @Mock
    private TerminologyTransformService terminologyTransformService;
    @Mock
    private NoteService noteService;
    @Mock
    private ResultService resultService;
    @Mock
    private FhirCommonTransformService common;

    @InjectMocks
    private ObservationTransformServiceImpl observationService;
    @InjectMocks
    private DiagnosticReportTransformServiceImpl reportService;

    private Analysis analysis;

    @Before
    public void setUp() {
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn("1");
        when(statusService.getStatusID(AnalysisStatus.Canceled)).thenReturn("2");

        analysis = new Analysis();
        analysis.setId("5001");
        analysis.setFhirUuid(UUID.randomUUID());
        analysis.setStatusId("2");
        analysis.setTest(new org.openelisglobal.test.valueholder.Test());
    }

    @Test
    public void canceledAnalysisGivesCancelledObservation() {
        Result result = new Result();
        result.setFhirUuid(UUID.randomUUID());
        result.setAnalysis(analysis);

        assertEquals(ObservationStatus.CANCELLED, observationService.transformResultToObservation(result).getStatus());
    }

    @Test
    public void canceledAnalysisGivesCancelledDiagnosticReport() {
        assertEquals(DiagnosticReportStatus.CANCELLED,
                reportService.transformResultToDiagnosticReport(analysis).getStatus());
    }
}
