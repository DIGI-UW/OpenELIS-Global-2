package org.openelisglobal.analyzerimport.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Observation;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.openelisglobal.analyzer.service.AnalyzerMappingCatalogService;
import org.openelisglobal.analyzer.service.AnalyzerMappingConfirmationService;
import org.openelisglobal.analyzer.service.AnalyzerMappingService;
import org.openelisglobal.analyzer.service.AnalyzerMappingSnapshot;
import org.openelisglobal.analyzer.service.AnalyzerService;
import org.openelisglobal.analyzer.service.QCResultProcessingService;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMapping;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingResult;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingResultPK;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingState;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingTest;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingTestPK;
import org.openelisglobal.analyzerresults.service.AnalyzerResultPlacementService;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.resultrun.service.ResultRunService;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;

public class AnalyzerNormalizedResultImportServiceTest {

    private static final Path FIXTURES = Path.of("tools", "openelis-analyzer-bridge", "contracts", "analyzer", "v1",
            "fixtures");
    private static final FhirContext FHIR = FhirContext.forR4();
    private static final String V3_INTERPRETATION = "http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation";

    @Mock
    private AnalyzerService analyzerService;
    @Mock
    private AnalyzerMappingService mappingService;
    @Mock
    private AnalyzerMappingConfirmationService confirmationService;
    @Mock
    private AnalyzerMappingCatalogService mappingCatalogService;
    @Mock
    private AnalyzerResultsService analyzerResultsService;
    @Mock
    private TestResultService testResultService;
    @Mock
    private QCResultProcessingService qcResultProcessingService;
    @Mock
    private AnalyzerResultPlacementService placementService;
    @Mock
    private org.openelisglobal.analyzer.service.BridgeProfileCatalogService profileCatalogService;

    @Mock
    private org.openelisglobal.analyzerimport.dao.AnalyzerDeliveryReceiptDAO receiptDAO;

    @Mock
    private org.openelisglobal.analyzer.service.AnalyzerBridgePairingService pairing;
    private AnalyzerNormalizedResultImportServiceImpl service;
    private Analyzer analyzer;
    private AnalyzerMapping revision;

    @Mock
    private ResultRunService resultRunService;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        service = new AnalyzerNormalizedResultImportServiceImpl(analyzerService, mappingService, analyzerResultsService,
                testResultService, qcResultProcessingService, FHIR, receiptDAO, confirmationService,
                mappingCatalogService, placementService, resultRunService, pairing);
        when(pairing.ownsConnection(null, "local")).thenReturn(true);
        org.mockito.Mockito.doAnswer(call -> {
            List<AnalyzerResults> rows = call.getArgument(0);
            for (int i = 0; i < rows.size(); i++) {
                rows.get(i).setId("staged-" + i);
            }
            return null;
        }).when(analyzerResultsService).insertAnalyzerResults(anyList(), any());
        when(qcResultProcessingService.processQCResult(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(QCResultProcessingService.Outcome.RECORDED);
        when(placementService.accessionFor(any())).thenAnswer(call -> call.getArgument(0));
        when(receiptDAO.findByDelivery(any(), any())).thenReturn(Optional.empty());
        when(confirmationService.hasMatchingConfirmation(any())).thenReturn(true);
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(
                List.of(new AnalyzerMappingCatalogService.TestOption("501", "Numeric test", "NUM", List.of()),
                        new AnalyzerMappingCatalogService.TestOption("601", "Qualitative test", "QUAL", List.of())));
        when(mappingCatalogService.getActiveResultOptions("601"))
                .thenReturn(List.of(new AnalyzerMappingCatalogService.ResultOption("701", "9001", "Indeterminate"),
                        new AnalyzerMappingCatalogService.ResultOption("702", "9002", "Positive")));
        analyzer = analyzer("site.mock-hematology", 1);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
    }

    @Test
    public void anotherPairedBridgeCannotReadAReceiptOrStageADeliveryForThisConnection() throws Exception {
        analyzer.setBridgeId("2");
        assertThrows(AnalyzerNormalizedResultImportException.class,
                () -> service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local"));
        verify(pairing).ownsConnection("2", "local");
        verify(receiptDAO, never()).findByDelivery(any(), any());
        verify(analyzerResultsService, never()).insertAnalyzerResults(anyList(), any());
    }

    @Test
    public void setupSamplesStayReadOnlyEvenWithAnApprovedNumericMapping() throws IOException {
        analyzer.setStatus(Analyzer.AnalyzerStatus.VALIDATION);
        analyzer.setActive(false);
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        var summary = service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");
        AnalyzerResults row = capturedRow();
        assertEquals(1, summary.resultsHeld());
        assertEquals(0, summary.controlResultsProcessed());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_SETUP_CAPTURE, row.getImportIssueReason());
        assertTrue(row.isReadOnly());
        assertNull(row.getTestId());
        assertEquals("7.5", row.getResult());
        assertTrue(row.getSourcePayload().contains("Observation"));
    }

    @Test
    public void delayedSetupDeliveryStaysNonClinicalAfterRoutineActivation() throws IOException {
        analyzer.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        analyzer.setActive(true);
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        var device = bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(org.hl7.fhir.r4.model.Device.class::isInstance).map(org.hl7.fhir.r4.model.Device.class::cast)
                .findFirst().orElseThrow();
        device.addExtension("https://openelis-global.org/fhir/StructureDefinition/analyzer-delivery-purpose",
                new org.hl7.fhir.r4.model.CodeType("SETUP"));
        var summary = service.importBundle(bundle, "7", "local");
        assertEquals(1, summary.resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_SETUP_CAPTURE, capturedRow().getImportIssueReason());
        assertTrue(capturedRow().isReadOnly());
        assertNull(capturedRow().getTestId());
        org.mockito.Mockito.verifyZeroInteractions(testResultService, qcResultProcessingService);
    }

    @Test
    public void stoppedSetupStillCapturesRoutineTaggedTrafficBeforeFirstActivation() throws IOException {
        analyzer.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        analyzer.setActive(false);
        analyzer.setLastActivatedDate(null);
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        var summary = service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");
        assertEquals(1, summary.resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_SETUP_CAPTURE, capturedRow().getImportIssueReason());
        assertTrue(capturedRow().isReadOnly());
        assertNull(capturedRow().getTestId());
        org.mockito.Mockito.verifyZeroInteractions(testResultService, qcResultProcessingService);
    }

    @Test
    public void setupControlDoesNotRecordOperationalQualityControl() throws IOException {
        analyzer.setStatus(Analyzer.AnalyzerStatus.VALIDATION);
        Bundle bundle = fixture("normalized-qc.fhir.json");
        var summary = service.importBundle(bundle, "7", "local");
        assertEquals(0, summary.controlResultsProcessed());
        assertTrue(capturedRow().getIsControl());
        assertTrue(capturedRow().isReadOnly());
        verify(qcResultProcessingService, never()).processQCResult(any(), any(), any(), any(), any(), any(), any(),
                any(), any());
    }

    @Test
    public void setupEvidenceIsNotPromotedByMappingRecoveryAfterActivation() {
        AnalyzerResults held = new AnalyzerResults();
        held.setImportIssueReason(AnalyzerResults.IMPORT_ISSUE_SETUP_CAPTURE);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));
        assertEquals(0, service.recoverHeldMappingResults("42", "7"));
        verify(analyzerResultsService, never()).update(any());
        verify(analyzerResultsService, never()).delete(any(String.class), any(String.class));
    }

    @Test
    public void unitDisplayLabelsDoNotReinterpretAnApprovedBinding() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(mappingCatalogService.getActiveComponents("501")).thenReturn(
                List.of(new AnalyzerMappingCatalogService.ComponentOption("51", "MAIN", "Count", true, "N", "10³/µL")));
        assertEquals(0, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsHeld());
        assertEquals("10*3/uL", capturedRow().getUnits());
        assertEquals("7.5", capturedRow().getResult());
    }

    @Test
    public void aQuantityCannotLandOnAQualitativeLocalComponent() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(mappingCatalogService.getActiveComponents("501")).thenReturn(
                List.of(new AnalyzerMappingCatalogService.ComponentOption("51", "MAIN", "Call", true, "D", null)));
        assertEquals(1, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsHeld());
    }

    @Test
    public void compatibleDeliveredQuantityKeepsItsUnitsWithoutConversion() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(mappingCatalogService.getActiveComponents("501")).thenReturn(List
                .of(new AnalyzerMappingCatalogService.ComponentOption("51", "MAIN", "Count", true, "N", "10*3/uL")));
        assertEquals(0, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsHeld());
        assertEquals("7.5", capturedRow().getResult());
        assertEquals("10*3/uL", capturedRow().getUnits());
    }

    @Test
    public void removedLocalComponentCannotReceiveAResult() throws IOException {
        var target = boundTest("WBC", "501");
        target.setComponentId("retired");
        arrangeBinding(List.of(target), List.of());
        assertEquals(1, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsHeld());
    }

    @Test
    public void normalizedDeliveryDoesNotConsultCurrentParsingConfiguration() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(profileCatalogService.getProfile(any(), anyInt()))
                .thenThrow(new AssertionError("Delivery must not fetch a live profile"));

        assertEquals(0, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsHeld());
        assertEquals("7.5", capturedRow().getResult());
        verify(profileCatalogService, never()).getProfile(any(), anyInt());
    }

    @Test
    public void anUncodedOlderNumericDeliveryUsesAnUnchangedLocalTarget() throws IOException {
        analyzer = analyzer("site.mock-hematology", 2);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(profileCatalogService.getProfile(any(), anyInt()))
                .thenThrow(new AssertionError("A completed result is independent of the current profile"));
        sourceMappingBeforeAdoption("501");

        assertEquals(0, service.importBundle(uncodedNumericBundle(), "7", "local").resultsHeld());
        assertEquals("7.5", capturedRow().getResult());
    }

    @Test
    public void anOlderResultUsesTheApprovedCorrectionToItsLocalTarget() throws IOException {
        analyzer = analyzer("site.mock-hematology", 2);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("WBC", "601")), List.of());
        sourceMappingBeforeAdoption("501");
        assertEquals(0, service.importBundle(uncodedNumericBundle(), "7", "local").resultsHeld());
        assertEquals("601", capturedRow().getTestId());
    }

    @Test
    public void anOlderResultDoesNotRequireAHistoricalLocalDecision() throws IOException {
        analyzer = analyzer("site.mock-hematology", 2);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        assertEquals(0, service.importBundle(uncodedNumericBundle(), "7", "local").resultsHeld());
    }

    @Test
    public void aCodedOlderResultDoesNotNeedHistoricalLocalMappings() throws IOException {
        analyzer = analyzer("site.mock-hematology", 2);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(mappingCatalogService.searchActiveTests(null))
                .thenReturn(List.of(new AnalyzerMappingCatalogService.TestOption("501", "Count", "WBC",
                        List.of(org.openelisglobal.terminology.Coding.loinc("6690-2")))));
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        observations(bundle).findFirst().orElseThrow().getCode().addCoding().setSystem("http://loinc.org")
                .setCode("6690-2");
        assertEquals(0, service.importBundle(bundle, "7", "local").resultsHeld());
        verify(mappingService).findById(revision.getId());
        org.mockito.Mockito.verifyNoMoreInteractions(mappingService);
    }

    private Bundle uncodedNumericBundle() throws IOException {
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        observations(bundle).forEach(observation -> observation.getCode().getCoding().removeIf(
                coding -> !"https://openelis-global.org/fhir/CodeSystem/analyzer-raw-code".equals(coding.getSystem())));
        return bundle;
    }

    private void sourceMappingBeforeAdoption(String testId) {
        var source = new AnalyzerMapping();
        source.setId("before-adoption");
        source.setProfileId("site.mock-hematology");
        source.setProfileRevision(1);
        revision.setSupersedes(source);
        when(mappingService.findById(source.getId())).thenReturn(
                Optional.of(new AnalyzerMappingSnapshot(source, List.of(boundTest(source, "WBC", testId)), List.of())));
    }

    @Test
    public void localMappingRecoveryDoesNotRecheckHistoricalParsingSnapshots() throws IOException {
        arrangeBinding(List.of(), List.of());
        service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");
        AnalyzerResults held = capturedRow();
        held.setId("9001");
        held.setArrivalReading("{\"type\":{\"connection.numberFormat\":\",\"},\"rows\":[]}");
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        assertEquals(1, service.recoverHeldMappingResults("42", "7"));
        ArgumentCaptor<AnalyzerResults> updated = ArgumentCaptor.forClass(AnalyzerResults.class);
        verify(analyzerResultsService).update(updated.capture());
        assertEquals("7.5", updated.getValue().getResult());
        assertEquals("9001", updated.getValue().getId());
    }

    @Test
    public void knownNumericResultUsesTheMappingInForceAndPreservesRawContext() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service.importBundle(fixture("normalized-known-test.fhir.json"),
                "7", "local");

        assertEquals(1, summary.resultsStaged());
        assertEquals(0, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertEquals("42", row.getAnalyzerId());
        assertEquals("501", row.getTestId());
        assertEquals("WBC", row.getTestName());
        assertEquals("7.5", row.getResult());
        assertFalse(row.isReadOnly());
        assertNull(row.getImportIssueReason());
        assertEquals("known-astm-001", row.getSourceMessageId());
        assertEquals("bridge-connection-7f3c", row.getSourceConnectionId());
        assertEquals("site.mock-hematology", row.getSourceProfileId());
        assertEquals(Integer.valueOf(1), row.getSourceProfileRevision());
        assertEquals("WBC", row.getRawTestCode());
        assertEquals("7.5", row.getRawResultValue());
        assertEquals("PATIENT", row.getResultClassification());
        assertFalse(row.getSourcePayload().isBlank());
        verify(analyzerResultsService, never()).delete(any(), any());
        verify(analyzerResultsService, never()).persistAnalyzerResults(anyList(), anyList(), any());
        verify(placementService, never()).place(any(), any(), any(), any());
    }

    @Test
    public void aTypedNumberCannotBeReplacedOrExcludedByARawAnswerMapping() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of(excludedResult("WBC", "7.5")));
        assertEquals(1, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsStaged());
        assertEquals("7.5", capturedRow().getResult());
        assertEquals("N", capturedRow().getResultType());
        org.mockito.Mockito.verifyZeroInteractions(testResultService);
    }

    @Test
    public void aTubeIdIsKeptVerbatimBesideTheAccessionItResolvesTo() throws IOException {
        when(placementService.accessionFor("ACC-KNOWN-001")).thenReturn("ACC-KNOWN");
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");

        AnalyzerResults row = capturedRow();
        assertEquals("ACC-KNOWN-001", row.getInstrumentSpecimenId());
        assertEquals("ACC-KNOWN", row.getAccessionNumber());
    }

    @Test
    public void theDeliverysBundleIsKeptOnItsReceipt() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");

        ArgumentCaptor<org.openelisglobal.analyzerimport.valueholder.AnalyzerDeliveryReceipt> receipt = ArgumentCaptor
                .forClass(org.openelisglobal.analyzerimport.valueholder.AnalyzerDeliveryReceipt.class);
        verify(receiptDAO).insert(receipt.capture());
        Bundle kept = FHIR.newJsonParser().parseResource(Bundle.class, receipt.getValue().getBundleJson());
        assertEquals(fixture("normalized-known-test.fhir.json").getEntry().size(), kept.getEntry().size());
        assertTrue(receipt.getValue().getBundleJson().contains("ACC-KNOWN-001"));
    }

    @Test
    public void aNumericResultBeyondTheMeasuringRangeKeepsItsComparator() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        observations(bundle).forEach(observation -> observation.getValueQuantity()
                .setComparator(org.hl7.fhir.r4.model.Quantity.QuantityComparator.LESS_THAN));

        service.importBundle(bundle, "7", "local");

        AnalyzerResults row = capturedRow();
        assertEquals("<7.5", row.getResult());
        assertEquals("the instrument's own value text is kept as sent", "7.5", row.getRawResultValue());
    }

    @Test
    public void aRawValueThatAlreadyCarriesItsComparatorIsNotPrefixedAgain() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        observations(bundle).forEach(observation -> {
            observation.getValueQuantity()
                    .setComparator(org.hl7.fhir.r4.model.Quantity.QuantityComparator.GREATER_THAN);
            observation.getExtensionByUrl("https://openelis-global.org/fhir/StructureDefinition/analyzer-raw-value")
                    .setValue(new org.hl7.fhir.r4.model.StringType(">7.5"));
        });

        service.importBundle(bundle, "7", "local");

        assertEquals(">7.5", capturedRow().getResult());
    }

    @Test
    public void theInstrumentReportedPatientIsKeptOnTheStagedRowAsReported() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        org.hl7.fhir.r4.model.Patient patient = new org.hl7.fhir.r4.model.Patient();
        patient.addIdentifier().setValue("PAT-77");
        patient.addName().setText("Doe, Jane");
        patient.addExtension("https://openelis-global.org/fhir/StructureDefinition/analyzer-patient-source",
                new org.hl7.fhir.r4.model.StringType("instrument"));
        bundle.addEntry().setFullUrl("urn:uuid:patient-1").setResource(patient);
        bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(org.hl7.fhir.r4.model.Observation.class::isInstance)
                .map(org.hl7.fhir.r4.model.Observation.class::cast).forEach(observation -> observation
                        .setSubject(new org.hl7.fhir.r4.model.Reference("urn:uuid:patient-1")));

        service.importBundle(bundle, "7", "local");

        AnalyzerResults row = capturedRow();
        assertEquals("PAT-77", row.getInstrumentPatientId());
        assertEquals("Doe, Jane", row.getInstrumentPatientName());
    }

    @Test
    public void theWarningsTheInstrumentRaisedAboutTheSampleAreKeptOnItsResultsAndAreNeverResults() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service
                .importBundle(fixture("normalized-sample-flag.fhir.json"), "7", "local");

        assertEquals(1, summary.resultsStaged());
        assertEquals(0, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertEquals("WBC", row.getRawTestCode());
        assertEquals("Anemia", row.getInstrumentSampleFlags());
    }

    @Test
    public void anAccessionIsStoredAsReportedAndAsTheInstrumentsSpecimenId() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");

        AnalyzerResults row = capturedRow();
        assertEquals("ACC-KNOWN-001", row.getInstrumentSpecimenId());
        assertEquals("ACC-KNOWN-001", row.getAccessionNumber());
    }

    @Test
    public void incomingResultIsHeldUntilItsSelectedMappingIsConfirmed() throws IOException {
        when(confirmationService.hasMatchingConfirmation(any())).thenReturn(false);
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local");

        assertEquals(1, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertEquals(AnalyzerResults.IMPORT_ISSUE_TEST_MAPPING_NOT_READY, row.getImportIssueReason());
        assertNull(row.getTestId());
        assertEquals("7.5", row.getRawResultValue());
    }

    @Test
    public void unknownTestIsDurablyHeldInsteadOfUsingLoincOrNameFallback() throws IOException {
        analyzer = analyzer("site.unknown-capable", 3);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service
                .importBundle(fixture("normalized-unknown-test.fhir.json"), "7", "local");

        assertEquals(1, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertTrue(row.isReadOnly());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_TEST, row.getImportIssueReason());
        assertNull(row.getTestId());
        assertEquals("VENDOR-NEW-42", row.getRawTestCode());
    }

    @Test
    public void retryUpdatesTheReasonWhenAResultRemainsHeldUnderTheCurrentMapping() throws IOException {
        analyzer = analyzer("site.unknown-capable", 3);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(), List.of());
        service.importBundle(fixture("normalized-unknown-test.fhir.json"), "7", "local");
        AnalyzerResults held = capturedRow();
        held.setId("9001");
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_TEST, held.getImportIssueReason());

        arrangeBinding(List.of(boundTest("VENDOR-NEW-42", "501")), List.of());
        when(confirmationService.hasMatchingConfirmation(any())).thenReturn(false);
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));

        assertEquals(0, service.recoverHeldMappingResults("42", "7"));
        ArgumentCaptor<AnalyzerResults> updated = ArgumentCaptor.forClass(AnalyzerResults.class);
        verify(analyzerResultsService).update(updated.capture());
        assertEquals("9001", updated.getValue().getId());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_TEST_MAPPING_NOT_READY, updated.getValue().getImportIssueReason());
        assertTrue(updated.getValue().isReadOnly());
    }

    @Test
    public void recoveryUsesReceiptVersionForOlderRetainedObservations() throws IOException {
        arrangeBinding(List.of(), List.of());
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        service.importBundle(bundle, "7", "local");
        AnalyzerResults held = capturedRow();
        held.setId("9001");
        Observation observation = FHIR.newJsonParser().parseResource(Observation.class, held.getSourcePayload());
        observation.getExtension().removeIf(e -> e.getUrl().endsWith("analyzer-contract-version"));
        observation.addInterpretation().addCoding()
                .setSystem("http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation").setCode("POS");
        held.setSourcePayload(FHIR.newJsonParser().encodeResourceToString(observation));
        var device = (org.hl7.fhir.r4.model.Device) bundle.getEntry().stream()
                .map(Bundle.BundleEntryComponent::getResource).filter(org.hl7.fhir.r4.model.Device.class::isInstance)
                .findFirst().orElseThrow();
        device.getExtension().removeIf(e -> e.getUrl().endsWith("analyzer-contract-version"));
        device.addExtension("https://openelis-global.org/fhir/StructureDefinition/analyzer-contract-version",
                new org.hl7.fhir.r4.model.StringType("1.1"));
        var receipt = new org.openelisglobal.analyzerimport.valueholder.AnalyzerDeliveryReceipt();
        receipt.setBundleJson(FHIR.newJsonParser().encodeResourceToString(bundle));
        when(receiptDAO.findByDelivery(held.getSourceConnectionId(), held.getSourceMessageId()))
                .thenReturn(Optional.of(receipt));
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));

        assertThrows(IllegalArgumentException.class, () -> service.recoverHeldMappingResults("42", "7"));
        verify(analyzerResultsService, never()).update(any());
    }

    @Test
    public void aHeldResultRecoveredByANewMappingKeepsItsSamplesFlags() throws IOException {
        analyzer = analyzer("site.unknown-capable", 3);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(), List.of());
        service.importBundle(fixture("normalized-unknown-test.fhir.json"), "7", "local");
        AnalyzerResults held = capturedRow();
        held.setId("9001");
        held.setInstrumentSampleFlags("Anemia, Hypochromia");

        arrangeBinding(List.of(boundTest("VENDOR-NEW-42", "501")), List.of());
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));

        assertEquals(1, service.recoverHeldMappingResults("42", "7"));
        ArgumentCaptor<AnalyzerResults> updated = ArgumentCaptor.forClass(AnalyzerResults.class);
        verify(analyzerResultsService).update(updated.capture());
        assertEquals("Anemia, Hypochromia", updated.getValue().getInstrumentSampleFlags());
    }

    /**
     * Apply and retry reads the analyzer's mapping in force, its confirmation and
     * the catalog once for all its held results. Read again for each one, a retry
     * took about 0.8 s a held result, so a few dozen of them outlasted a proxy's 60
     * s timeout.
     */
    @Test
    public void aRetryReadsTheMappingInForceOnceForAllItsHeldResults() throws Exception {
        analyzer = analyzer("site.unknown-capable", 3);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(), List.of());
        service.importBundle(fixture("normalized-unknown-test.fhir.json"), "7", "local");
        AnalyzerResults arrived = capturedRow();
        List<AnalyzerResults> held = new java.util.ArrayList<>();
        for (String id : List.of("9001", "9002", "9003")) {
            AnalyzerResults row = (AnalyzerResults) arrived.clone();
            row.setId(id);
            held.add(row);
        }
        arrangeBinding(List.of(boundTest("VENDOR-NEW-42", "501")), List.of());
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(held);
        org.mockito.Mockito.clearInvocations(mappingService, confirmationService, mappingCatalogService);

        assertEquals(3, service.recoverHeldMappingResults("42", "7"));
        verify(analyzerResultsService, times(3)).update(any(AnalyzerResults.class));
        verify(mappingService).findById(revision.getId());
        verify(confirmationService).hasMatchingConfirmation(any());
        verify(mappingCatalogService).searchActiveTests(null);
    }

    @Test
    public void aHeldResultWhoseCodeTheLabNowExcludesLeavesTheReviewScreen() throws IOException {
        analyzer = analyzer("site.unknown-capable", 3);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(), List.of());
        service.importBundle(fixture("normalized-unknown-test.fhir.json"), "7", "local");
        AnalyzerResults held = capturedRow();
        held.setId("9001");

        arrangeBinding(List.of(excludedTest("VENDOR-NEW-42")), List.of());
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));

        assertEquals(0, service.recoverHeldMappingResults("42", "7"));
        verify(analyzerResultsService).delete("9001", "7");
        verify(analyzerResultsService, never()).update(any(AnalyzerResults.class));
    }

    @Test
    public void unknownQualitativeValueIsHeldAgainstItsMappedTest() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")), List.of(boundResult("HIV-INTERP", "POSITIVE", "701")));

        AnalyzerNormalizedResultImportSummary summary = service
                .importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local");

        assertEquals(1, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertEquals("601", row.getTestId());
        assertTrue(row.isReadOnly());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_RESULT_VALUE, row.getImportIssueReason());
        assertEquals("INDETERMINATE-VENDOR-X", row.getRawResultValue());
    }

    @Test
    public void aCallWithNoAnswerMappingIsHeldWhenItsTestTakesAnswers() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service
                .importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local");

        assertEquals(1, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertEquals("601", row.getTestId());
        assertTrue(row.isReadOnly());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_RESULT_VALUE, row.getImportIssueReason());
        assertEquals("INDETERMINATE-VENDOR-X", row.getResult());
    }

    @Test
    public void aCallWithNoAnswerMappingIsStagedAsSentWhenItsTestTakesText() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "501")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service
                .importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local");

        assertEquals(0, summary.resultsHeld());
        AnalyzerResults row = capturedRow();
        assertEquals("501", row.getTestId());
        assertFalse(row.isReadOnly());
        assertNull(row.getImportIssueReason());
        assertEquals("INDETERMINATE-VENDOR-X", row.getResult());
    }

    @Test
    public void intentionallyExcludedTestIsNotStagedForReview() throws IOException {
        arrangeBinding(List.of(excludedTest("WBC")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service.importBundle(fixture("normalized-known-test.fhir.json"),
                "7", "local");

        assertEquals(0, summary.resultsStaged());
        assertEquals(0, summary.resultsHeld());
        verify(analyzerResultsService, never()).insertAnalyzerResults(anyList(), eq("7"));
    }

    @Test
    public void aCodeTheLabDoesNotReceiveIsDroppedEvenWhenItsAssayIsOff() throws IOException {
        AnalyzerMappingTest excluded = excludedTest("WBC");
        excluded.setEnabled(false);
        arrangeBinding(List.of(excluded), List.of());

        AnalyzerNormalizedResultImportSummary summary = service.importBundle(fixture("normalized-known-test.fhir.json"),
                "7", "local");

        assertEquals(0, summary.resultsStaged());
        assertEquals(0, summary.resultsHeld());
        verify(analyzerResultsService, never()).insertAnalyzerResults(anyList(), eq("7"));
    }

    @Test
    public void aResultForAnAssayThisInstrumentDoesNotRunIsHeldNotDropped() throws IOException {
        AnalyzerMappingTest off = boundTest(revision, "WBC", "501");
        off.setEnabled(false);
        arrangeBinding(List.of(off), List.of());

        AnalyzerNormalizedResultImportSummary summary = service.importBundle(fixture("normalized-known-test.fhir.json"),
                "7", "local");

        assertEquals(1, summary.resultsHeld());
        ArgumentCaptor<List<AnalyzerResults>> staged = ArgumentCaptor.forClass(List.class);
        verify(analyzerResultsService).insertAnalyzerResults(staged.capture(), eq("7"));
        assertEquals(AnalyzerResults.IMPORT_ISSUE_ASSAY_NOT_ENABLED, staged.getValue().get(0).getImportIssueReason());
        assertTrue(AnalyzerResults.MAPPING_IMPORT_ISSUES.contains(AnalyzerResults.IMPORT_ISSUE_ASSAY_NOT_ENABLED));
    }

    @Test
    public void intentionallyExcludedQualitativeValueIsNotStagedForReview() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")),
                List.of(excludedResult("HIV-INTERP", "INDETERMINATE-VENDOR-X")));

        AnalyzerNormalizedResultImportSummary summary = service
                .importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local");

        assertEquals(0, summary.resultsStaged());
        assertEquals(0, summary.resultsHeld());
        verify(analyzerResultsService, never()).insertAnalyzerResults(anyList(), eq("7"));
    }

    @Test
    public void aReusedVendorCodeCannotOverrideAContradictoryClinicalMeaning() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(mappingCatalogService.searchActiveTests(null))
                .thenReturn(List.of(new AnalyzerMappingCatalogService.TestOption("501", "Different test", "OTHER",
                        List.of(org.openelisglobal.terminology.Coding.loinc("99999-9")))));
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        Observation observation = (Observation) bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(Observation.class::isInstance).findFirst().orElseThrow();
        observation.getCode().addCoding().setSystem("http://loinc.org").setCode("6690-2");
        assertEquals(1, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_TEST_MAPPING_NOT_READY, capturedRow().getImportIssueReason());
    }

    @Test
    public void canonicalAnswerIgnoresObsoleteVendorSpellingMappings() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")),
                List.of(boundResult("HIV-INTERP", "INDETERMINATE-VENDOR-X", "701"),
                        boundResult("HIV-INTERP", "INDETERMINATE", "702")));
        Bundle bundle = fixture("normalized-unknown-value.fhir.json");
        Observation observation = (Observation) bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(Observation.class::isInstance).findFirst().orElseThrow();
        observation.addExtension("https://openelis-global.org/fhir/StructureDefinition/analyzer-canonical-answer",
                new org.hl7.fhir.r4.model.StringType("INDETERMINATE"));
        observation.setValue(new org.hl7.fhir.r4.model.StringType("INDETERMINATE"));

        TestResult option = new TestResult();
        option.setId("702");
        option.setValue("9002");
        option.setTestResultType("D");
        when(testResultService.get("702")).thenReturn(option);
        assertEquals(0, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals("9002", capturedRow().getResult());
        assertEquals("INDETERMINATE-VENDOR-X", capturedRow().getRawResultValue());
        verify(testResultService, never()).get("701");
    }

    @Test
    public void contradictoryDeliveredAnswerMeaningCannotUseTheSavedLocalAnswer() throws IOException {
        Bundle bundle = codedAnswer("260385009");
        assertEquals(1, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_INVALID_RESULT_MAPPING, capturedRow().getImportIssueReason());
        verify(testResultService, never()).get("701");
    }

    @Test
    public void matchingDeliveredAnswerMeaningUsesTheSavedLocalAnswer() throws IOException {
        Bundle bundle = codedAnswer("10828004");
        TestResult option = new TestResult();
        option.setId("701");
        option.setValue("9001");
        option.setTestResultType("D");
        when(testResultService.get("701")).thenReturn(option);
        assertEquals(0, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
    }

    @Test
    public void anAnswerCodedOnlyInASystemTheLocalAnswerDoesNotCarryUsesTheSavedLocalAnswer() throws IOException {
        Bundle bundle = codedAnswer(new org.hl7.fhir.r4.model.Coding(V3_INTERPRETATION, "POS", null));
        TestResult option = new TestResult();
        option.setId("701");
        option.setValue("9001");
        option.setTestResultType("D");
        when(testResultService.get("701")).thenReturn(option);
        assertEquals(0, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
    }

    @Test
    public void aContradictoryAnswerCodeIsRefusedBesideACodeFromASystemTheLocalAnswerDoesNotCarry() throws IOException {
        Bundle bundle = codedAnswer(new org.hl7.fhir.r4.model.Coding(V3_INTERPRETATION, "POS", null),
                new org.hl7.fhir.r4.model.Coding("http://snomed.info/sct", "260385009", null));
        assertEquals(1, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_INVALID_RESULT_MAPPING, capturedRow().getImportIssueReason());
        verify(testResultService, never()).get("701");
    }

    @Test
    public void aTestCodeFromASystemTheLocalTestDoesNotCarryLeavesTheApprovedMapping() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(mappingCatalogService.searchActiveTests(null))
                .thenReturn(List.of(new AnalyzerMappingCatalogService.TestOption("501", "White cells", "WBC",
                        List.of(new org.openelisglobal.terminology.Coding("http://snomed.info/sct", "767002")))));
        Bundle bundle = fixture("normalized-known-test.fhir.json");
        observations(bundle).forEach(
                observation -> observation.getCode().addCoding().setSystem("http://loinc.org").setCode("6690-2"));
        assertEquals(0, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals("7.5", capturedRow().getResult());
    }

    private Bundle codedAnswer(String code) throws IOException {
        return codedAnswer(new org.hl7.fhir.r4.model.Coding("http://snomed.info/sct", code, null));
    }

    private Bundle codedAnswer(org.hl7.fhir.r4.model.Coding... delivered) throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")), List.of(boundResult("HIV-INTERP", "POSITIVE", "701")));
        when(mappingCatalogService.getActiveResultOptions("601"))
                .thenReturn(List.of(new AnalyzerMappingCatalogService.ResultOption("701", "9001", "Positive",
                        List.of(new org.openelisglobal.terminology.Coding("http://snomed.info/sct", "10828004")))));
        Bundle bundle = fixture("normalized-unknown-value.fhir.json");
        Observation observation = (Observation) bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(Observation.class::isInstance).findFirst().orElseThrow();
        observation.addExtension("https://openelis-global.org/fhir/StructureDefinition/analyzer-canonical-answer",
                new org.hl7.fhir.r4.model.StringType("POSITIVE"));
        var answer = new org.hl7.fhir.r4.model.CodeableConcept().setText("POSITIVE");
        for (var coding : delivered) {
            answer.addCoding(coding);
        }
        observation.setValue(answer);
        return bundle;
    }

    @Test
    public void boundQualitativeValueUsesOnlyTheSelectedCatalogOption() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")),
                List.of(boundResult("HIV-INTERP", "INDETERMINATE-VENDOR-X", "701")));
        TestResult option = new TestResult();
        option.setId("701");
        option.setValue("9001");
        option.setTestResultType("D");
        when(testResultService.get("701")).thenReturn(option);

        service.importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local");

        AnalyzerResults row = capturedRow();
        assertFalse(row.isReadOnly());
        assertEquals("601", row.getTestId());
        assertEquals("9001", row.getResult());
        assertEquals("D", row.getResultType());
    }

    @Test
    public void anOlderAnswerUsesTheApprovedCorrectionToItsLocalOption() throws IOException {
        olderUncodedAnswer("702");
        assertEquals(0,
                service.importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
        verify(testResultService).get("701");
    }

    @Test
    public void anOlderUncodedAnswerUsesAnUnchangedLocalOption() throws IOException {
        olderUncodedAnswer("701");
        assertEquals(0,
                service.importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
    }

    @Test
    public void anOlderAnswerDoesNotRequireAHistoricalLocalDecision() throws IOException {
        olderUncodedAnswer(null);
        assertEquals(0,
                service.importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
    }

    @Test
    public void anOlderCodedAnswerUsesDeliveredMeaningInsteadOfTheFormerAnswerTarget() throws IOException {
        olderUncodedAnswer("702");
        assertEquals(0, service.importBundle(codedAnswer("10828004"), "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
    }

    @Test
    public void anApprovedAnswerCorrectionDoesNotRequireHistoricalTargetEquality() throws IOException {
        olderUncodedAnswer("702");
        var coding = new org.openelisglobal.terminology.Coding("urn:test:local", "qualitative-test");
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List
                .of(new AnalyzerMappingCatalogService.TestOption("601", "Qualitative test", "QUAL", List.of(coding))));
        Bundle bundle = fixture("normalized-unknown-value.fhir.json");
        observations(bundle).forEach(
                observation -> observation.getCode().addCoding().setSystem(coding.system()).setCode(coding.code()));
        assertEquals(0, service.importBundle(bundle, "7", "local").resultsHeld());
        assertEquals("9001", capturedRow().getResult());
    }

    private void olderUncodedAnswer(String sourceOption) {
        analyzer = analyzer("site.mock-hematology", 2);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")),
                List.of(boundResult("HIV-INTERP", "INDETERMINATE-VENDOR-X", "701")));
        var source = new AnalyzerMapping();
        source.setId("before-adoption");
        source.setProfileId("site.mock-hematology");
        source.setProfileRevision(1);
        revision.setSupersedes(source);
        when(mappingService.findById(source.getId())).thenReturn(Optional.of(new AnalyzerMappingSnapshot(source,
                List.of(boundTest(source, "HIV-INTERP", "601")), sourceOption == null ? List.of()
                        : List.of(boundResult(source, "HIV-INTERP", "INDETERMINATE-VENDOR-X", sourceOption)))));
        TestResult option = new TestResult();
        option.setId("701");
        option.setValue("9001");
        option.setTestResultType("D");
        when(testResultService.get("701")).thenReturn(option);
    }

    @Test
    public void incomingResultKeepsTheMappingInForceWhileANewerDraftExists() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")), List.of(boundResult("HIV-INTERP", "POSITIVE", "702")));
        AnalyzerMapping acknowledgedRevision = revision;
        AnalyzerMapping currentRevision = new AnalyzerMapping();
        currentRevision.setId("revision-2");
        currentRevision.setRevisionNumber(2);
        currentRevision.setMappingFingerprint("sha256:" + "3".repeat(64));
        AnalyzerMappingTest test = boundTest(currentRevision, "HIV-INTERP", "601");
        AnalyzerMappingResult result = boundResult(currentRevision, "HIV-INTERP", "INDETERMINATE-VENDOR-X", "701");
        when(mappingService.findLatestByAnalyzerId("42"))
                .thenReturn(Optional.of(new AnalyzerMappingSnapshot(currentRevision, List.of(test), List.of(result))));
        TestResult option = new TestResult();
        option.setId("701");
        option.setValue("9001");
        option.setTestResultType("D");
        when(testResultService.get("701")).thenReturn(option);

        service.importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local");

        AnalyzerResults row = capturedRow();
        assertTrue(row.isReadOnly());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_RESULT_VALUE, row.getImportIssueReason());
        assertEquals("INDETERMINATE-VENDOR-X", row.getResult());
        verify(mappingService).findById(acknowledgedRevision.getId());
        verify(mappingService, never()).findLatestByAnalyzerId("42");
    }

    @Test
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public void twoAnalyzersUseTheirOwnAdoptedMappingRevision() throws IOException {
        arrangeBinding(List.of(boundTest("HIV-INTERP", "601")), List.of(boundResult("HIV-INTERP", "POSITIVE", "702")));
        AnalyzerMapping successor = new AnalyzerMapping();
        successor.setId("revision-2");
        successor.setRevisionNumber(2);
        successor.setProfileId(revision.getProfileId());
        successor.setProfileRevision(revision.getProfileRevision());
        successor.setProfileFingerprint(revision.getProfileFingerprint());
        successor.setMappingFingerprint("sha256:" + "3".repeat(64));
        Analyzer second = new Analyzer();
        second.setId("43");
        second.setName("Second analyzer");
        second.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        second.setActive(true);
        second.setBridgeConnectionId("bridge-connection-second");
        second.setMapping(successor);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-second"))
                .thenReturn(Optional.of(second));
        when(mappingService.findById("revision-2")).thenReturn(
                Optional.of(new AnalyzerMappingSnapshot(successor, List.of(boundTest(successor, "HIV-INTERP", "601")),
                        List.of(boundResult(successor, "HIV-INTERP", "INDETERMINATE-VENDOR-X", "701")))));
        TestResult option = new TestResult();
        option.setId("701");
        option.setValue("9001");
        option.setTestResultType("D");
        when(testResultService.get("701")).thenReturn(option);
        Bundle secondBundle = FHIR.newJsonParser().parseResource(Bundle.class,
                Files.readString(FIXTURES.resolve("normalized-unknown-value.fhir.json"))
                        .replace("bridge-connection-7f3c", "bridge-connection-second"));

        assertEquals(1,
                service.importBundle(fixture("normalized-unknown-value.fhir.json"), "7", "local").resultsHeld());
        assertEquals(0, service.importBundle(secondBundle, "7", "local").resultsHeld());

        ArgumentCaptor<List> staged = ArgumentCaptor.forClass(List.class);
        verify(analyzerResultsService, times(2)).insertAnalyzerResults(staged.capture(), eq("7"));
        AnalyzerResults firstRow = (AnalyzerResults) staged.getAllValues().get(0).get(0);
        AnalyzerResults secondRow = (AnalyzerResults) staged.getAllValues().get(1).get(0);
        assertEquals("42", firstRow.getAnalyzerId());
        assertEquals("INDETERMINATE-VENDOR-X", firstRow.getResult());
        assertEquals("43", secondRow.getAnalyzerId());
        assertEquals("9001", secondRow.getResult());
    }

    @Test
    public void operationalQcFailureIsNotAcknowledgedAsAnAcceptedDelivery() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        // The fixture supplies the timestamp; the failure is independent of its
        // timezone conversion.
        org.mockito.Mockito.doThrow(new IllegalStateException("QC storage unavailable")).when(qcResultProcessingService)
                .processQCResult(eq("42"), eq("501"), any(), eq("QC-LOT-WBC-2026-08"), eq("NORMAL"),
                        eq(new java.math.BigDecimal("7.1")), eq("10*3/uL"), any(java.time.LocalDateTime.class), any());
        Bundle bundle = fixture("normalized-qc.fhir.json");

        assertThrows(IllegalStateException.class, () -> service.importBundle(bundle, "7", "local"));
    }

    @Test
    public void recognizedControlUsesLocalMappingAndPassesReportedLevelWithoutInventingALot() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());

        AnalyzerNormalizedResultImportSummary summary = service.importBundle(fixture("normalized-qc.fhir.json"), "7",
                "local");

        assertEquals(1, summary.controlResultsProcessed());
        AnalyzerResults row = capturedRow();
        assertTrue(row.getIsControl());
        assertFalse(row.isReadOnly());
        assertEquals("CONTROL", row.getResultClassification());
        assertEquals("RULES", row.getRecognitionMode());
        assertEquals("MATCH", row.getRecognitionOutcome());
        assertEquals("NORMAL", row.getControlLevel());
        verify(qcResultProcessingService).processQCResult(eq("42"), eq("501"), any(), eq("QC-LOT-WBC-2026-08"),
                eq("NORMAL"), eq(new java.math.BigDecimal("7.1")), eq("10*3/uL"), any(java.time.LocalDateTime.class),
                any());
    }

    @Test
    public void numericControlWithoutLotIsHeldAndNotCounted() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(qcResultProcessingService.processQCResult(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(QCResultProcessingService.Outcome.NO_LOT);
        var summary = service.importBundle(fixture("normalized-qc.fhir.json"), "7", "local");
        assertEquals(0, summary.controlResultsProcessed());
        assertEquals(1, summary.resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_QC_LOT_MISSING, capturedRow().getImportIssueReason());
        AnalyzerResults held = capturedRow();
        verify(analyzerResultsService).update(held);
    }

    @Test
    public void controlLotUsesTheReportedSpecimenNotTheResolvedPatientAccession() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(placementService.accessionFor(any())).thenReturn("PATIENT-ACCESSION");
        service.importBundle(fixture("normalized-qc.fhir.json"), "7", "local");
        verify(qcResultProcessingService).processQCResult(eq("42"), eq("501"), any(), eq("QC-LOT-WBC-2026-08"),
                eq("NORMAL"), any(), any(), any(), any());
    }

    @Test
    public void auxiliaryControlComponentNeverCreatesAnAdditionalQcMeasurement() throws IOException {
        var mapping = boundTest("WBC", "501");
        mapping.setComponentId("52");
        arrangeBinding(List.of(mapping), List.of());
        when(mappingCatalogService.getActiveComponents("501")).thenReturn(List.of(
                new AnalyzerMappingCatalogService.ComponentOption("51", "MAIN", "Measurement", true, "N", "10*3/uL"),
                new AnalyzerMappingCatalogService.ComponentOption("52", "AUX", "Auxiliary", false, "N", "10*3/uL")));
        var summary = service.importBundle(fixture("normalized-qc.fhir.json"), "7", "local");
        assertEquals(1, summary.resultsStaged());
        assertEquals(0, summary.controlResultsProcessed());
        verify(qcResultProcessingService, never()).processQCResult(any(), any(), any(), any(), any(), any(), any(),
                any(), any());
    }

    @Test
    public void explicitlyMappedPrimaryComponentRecordsAControl() throws IOException {
        var mapping = boundTest("WBC", "501");
        mapping.setComponentId("51");
        arrangeBinding(List.of(mapping), List.of());
        when(mappingCatalogService.getActiveComponents("501"))
                .thenReturn(List.of(new AnalyzerMappingCatalogService.ComponentOption("51", "LOG", "Log measurement",
                        true, "N", "10*3/uL")));
        assertEquals(1,
                service.importBundle(fixture("normalized-qc.fhir.json"), "7", "local").controlResultsProcessed());
    }

    @Test
    public void controlBeyondTheMeasuringRangeIsVisibleRatherThanSilentlyUnrecorded() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        Bundle bundle = fixture("normalized-qc.fhir.json");
        observations(bundle).forEach(observation -> observation.getValueQuantity()
                .setComparator(org.hl7.fhir.r4.model.Quantity.QuantityComparator.GREATER_THAN));
        var summary = service.importBundle(bundle, "7", "local");
        assertEquals(0, summary.controlResultsProcessed());
        assertEquals(1, summary.resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_QC_VALUE_UNSUPPORTED, capturedRow().getImportIssueReason());
        verify(qcResultProcessingService, never()).processQCResult(any(), any(), any(), any(), any(), any(), any(),
                any(), any());
    }

    @Test
    public void heldControlRecoversAfterLotSetupWithoutChangingItsRowOrReceipt() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        when(qcResultProcessingService.processQCResult(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(QCResultProcessingService.Outcome.NO_LOT);
        service.importBundle(fixture("normalized-qc.fhir.json"), "7", "local");
        AnalyzerResults held = capturedRow();
        when(analyzerService.getWithMapping("42")).thenReturn(Optional.of(analyzer));
        when(analyzerResultsService.findHeldMappingResultsByAnalyzer("42")).thenReturn(List.of(held));
        assertEquals(0, service.recoverHeldMappingResults("42", "7"));
        when(qcResultProcessingService.processQCResult(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(QCResultProcessingService.Outcome.RECORDED);
        assertEquals(1, service.recoverHeldMappingResults("42", "7"));
        ArgumentCaptor<AnalyzerResults> updated = ArgumentCaptor.forClass(AnalyzerResults.class);
        verify(analyzerResultsService, times(2)).update(updated.capture());
        AnalyzerResults recovered = updated.getValue();
        assertEquals(held.getId(), recovered.getId());
        assertEquals(held.getSourceMessageId(), recovered.getSourceMessageId());
        assertFalse(recovered.isReadOnly());
        assertNull(recovered.getImportIssueReason());
        verify(receiptDAO, times(1)).insert(any());
    }

    @Test
    public void retryReturnsItsReceiptButNewControlRunRecordsAgain() throws IOException {
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        java.util.Map<String, org.openelisglobal.analyzerimport.valueholder.AnalyzerDeliveryReceipt> receipts = new java.util.HashMap<>();
        when(receiptDAO.findByDelivery(any(), any()))
                .thenAnswer(call -> Optional.ofNullable(receipts.get(call.getArgument(1))));
        org.mockito.Mockito.doAnswer(call -> {
            org.openelisglobal.analyzerimport.valueholder.AnalyzerDeliveryReceipt receipt = call.getArgument(0);
            receipts.put(receipt.getMessageId(), receipt);
            return "receipt";
        }).when(receiptDAO).insert(any());
        Bundle first = fixture("normalized-qc.fhir.json");
        service.importBundle(first, "7", "local");
        service.importBundle(first, "7", "local");
        Bundle next = first.copy();
        next.setIdentifier(first.getIdentifier().copy().setValue("new-control-run"));
        service.importBundle(next, "7", "local");
        verify(qcResultProcessingService, times(2)).processQCResult(any(), any(), any(), any(), any(), any(), any(),
                any(), any());
        verify(analyzerResultsService, times(2)).insertAnalyzerResults(anyList(), any());
    }

    @Test
    public void unknownConnectionIsRejectedWithoutCreatingOrStagingAnything() throws IOException {
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c")).thenReturn(Optional.empty());

        AnalyzerNormalizedResultImportException error = assertThrows(AnalyzerNormalizedResultImportException.class,
                () -> service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local"));

        assertEquals("analyzer.fhirImport.error.unknownConnection", error.getErrorKey());
        verify(analyzerResultsService, never()).insertAnalyzerResults(anyList(), eq("7"));
        verify(mappingService, never()).findById(any());
    }

    @Test
    public void unrelatedProfileIsRetainedForLocalMappingInsteadOfRejected() throws IOException {
        analyzer = analyzer("different-profile", 1);
        when(analyzerService.findByBridgeConnectionIdForUpdate("bridge-connection-7f3c"))
                .thenReturn(Optional.of(analyzer));
        arrangeBinding(List.of(boundTest("WBC", "501")), List.of());
        assertEquals(1, service.importBundle(fixture("normalized-known-test.fhir.json"), "7", "local").resultsHeld());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_TEST, capturedRow().getImportIssueReason());
        assertEquals("site.mock-hematology", capturedRow().getSourceProfileId());
        verify(receiptDAO).insert(any());
    }

    private Analyzer analyzer(String profileId, int profileRevision) {
        revision = new AnalyzerMapping();
        revision.setId("revision-1");
        revision.setRevisionNumber(1);
        revision.setProfileId(profileId);
        revision.setProfileRevision(profileRevision);
        revision.setProfileFingerprint("sha256:" + "1".repeat(64));
        revision.setMappingFingerprint("sha256:" + "2".repeat(64));

        Analyzer value = new Analyzer();
        value.setId("42");
        value.setName("Lab analyzer");
        value.setStatus(Analyzer.AnalyzerStatus.ACTIVE);
        value.setActive(true);
        value.setBridgeConnectionId("bridge-connection-7f3c");
        value.setMapping(revision);
        return value;
    }

    private void arrangeBinding(List<AnalyzerMappingTest> tests, List<AnalyzerMappingResult> results) {
        AnalyzerMappingSnapshot snapshot = new AnalyzerMappingSnapshot(revision, tests, results);
        when(mappingService.findById(revision.getId())).thenReturn(Optional.of(snapshot));
    }

    private AnalyzerMappingTest boundTest(String sourceRowKey, String testId) {
        return boundTest(revision, sourceRowKey, testId);
    }

    private AnalyzerMappingTest boundTest(AnalyzerMapping bindingRevision, String sourceRowKey, String testId) {
        AnalyzerMappingTest row = new AnalyzerMappingTest();
        row.setId(new AnalyzerMappingTestPK(bindingRevision.getId(), sourceRowKey));
        row.setMapping(bindingRevision);
        row.setMappingState(AnalyzerMappingState.BOUND);
        row.setTestId(testId);
        return row;
    }

    private AnalyzerMappingTest excludedTest(String sourceRowKey) {
        AnalyzerMappingTest row = new AnalyzerMappingTest();
        row.setId(new AnalyzerMappingTestPK(revision.getId(), sourceRowKey));
        row.setMapping(revision);
        row.setMappingState(AnalyzerMappingState.EXCLUDED);
        return row;
    }

    private AnalyzerMappingResult boundResult(String sourceRowKey, String rawValue, String testResultId) {
        return boundResult(revision, sourceRowKey, rawValue, testResultId);
    }

    private AnalyzerMappingResult boundResult(AnalyzerMapping bindingRevision, String sourceRowKey, String rawValue,
            String testResultId) {
        AnalyzerMappingResult row = new AnalyzerMappingResult();
        row.setId(new AnalyzerMappingResultPK(bindingRevision.getId(), sourceRowKey, rawValue));
        row.setMapping(bindingRevision);
        row.setMappingState(AnalyzerMappingState.BOUND);
        row.setTestResultId(testResultId);
        return row;
    }

    private AnalyzerMappingResult excludedResult(String sourceRowKey, String rawValue) {
        AnalyzerMappingResult row = new AnalyzerMappingResult();
        row.setId(new AnalyzerMappingResultPK(revision.getId(), sourceRowKey, rawValue));
        row.setMapping(revision);
        row.setMappingState(AnalyzerMappingState.EXCLUDED);
        return row;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private AnalyzerResults capturedRow() {
        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(analyzerResultsService).insertAnalyzerResults(captor.capture(), eq("7"));
        return ((List<AnalyzerResults>) captor.getValue()).get(0);
    }

    private static java.util.stream.Stream<org.hl7.fhir.r4.model.Observation> observations(Bundle bundle) {
        return bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(org.hl7.fhir.r4.model.Observation.class::isInstance)
                .map(org.hl7.fhir.r4.model.Observation.class::cast);
    }

    private Bundle fixture(String name) throws IOException {
        return FHIR.newJsonParser().parseResource(Bundle.class, Files.readString(FIXTURES.resolve(name)));
    }
}
