package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.util.Collections;
import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ResourceType;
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
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.valueholder.TestSection;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ObservationTransformSectionCategoryTest {

    private static final String SITE_SYSTEM = "https://lab.example.org/fhir";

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
    private SampleHumanService sampleHumanService;
    @Mock
    private ResultService resultService;
    @Mock
    private FhirCommonTransformService common;

    @InjectMocks
    private ObservationTransformServiceImpl observationTransformService;

    private Analysis analysis;
    private org.openelisglobal.test.valueholder.Test testEntity;
    private Result result;

    @Before
    public void setUp() {
        when(fhirConfig.getOeFhirSystem()).thenReturn(SITE_SYSTEM);
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn("1");
        when(statusService.getStatusID(AnalysisStatus.NotStarted)).thenReturn("4");

        when(common.createReferenceFor(any(ResourceType.class), anyString()))
                .thenAnswer(inv -> new Reference(inv.getArgument(0).toString() + "/" + inv.getArgument(1)));
        when(common.createIdentifier(anyString(), anyString()))
                .thenAnswer(inv -> new Identifier().setSystem(inv.getArgument(0)).setValue(inv.getArgument(1)));

        analysis = new Analysis();
        analysis.setId("5001");
        analysis.setFhirUuid(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        analysis.setStatusId("1");
        analysis.setLastupdated(new Timestamp(1700000000000L));

        testEntity = new org.openelisglobal.test.valueholder.Test();
        testEntity.setId("201");
        testEntity.setDescription("Glucose");
        analysis.setTest(testEntity);

        SampleItem sampleItem = new SampleItem();
        sampleItem.setId("301");
        sampleItem.setFhirUuid(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        analysis.setSampleItem(sampleItem);

        Sample sample = new Sample();
        sample.setId("401");
        sampleItem.setSample(sample);

        Patient patient = new Patient();
        patient.setId("601");
        patient.setFhirUuid(UUID.fromString("33333333-3333-3333-3333-333333333333"));

        when(sampleHumanService.getPatientForSample(any(Sample.class))).thenReturn(patient);
        when(terminologyTransformService.transformResultCodeableConcept(any(), any(), any()))
                .thenReturn(new CodeableConcept());

        result = new Result();
        result.setId("801");
        result.setFhirUuid(UUID.fromString("44444444-4444-4444-4444-444444444444"));
        result.setAnalysis(analysis);
        result.setValue("5.4");
        result.setResultType("T");
        result.setLastupdated(new Timestamp(1700000000000L));
    }

    @Test
    public void testCategoryUsesAnalysisTestSectionAndEnglishLocalization() {
        TestSection section = new TestSection();
        section.setId("12");
        section.setTestSectionName("BioChem");
        Localization localization = new Localization();
        localization.setLocalizedValue("en", "Biochemistry");
        section.setLocalization(localization);
        analysis.setTestSection(section);

        Observation obs = observationTransformService.transformResultToObservation(result, Collections.emptyList());

        assertEquals(1, obs.getCategory().size());
        CodeableConcept category = obs.getCategory().get(0);
        assertEquals("Biochemistry", category.getText());
        assertEquals(1, category.getCoding().size());
        Coding coding = category.getCoding().get(0);
        assertEquals(SITE_SYSTEM + "/test_section", coding.getSystem());
        assertEquals("12", coding.getCode());
        assertEquals("Biochemistry", coding.getDisplay());
    }

    @Test
    public void testCategoryFallsBackToTestSectionNameWhenLocalizationMissingOrBlank() {
        TestSection sectionWithNullLoc = new TestSection();
        sectionWithNullLoc.setId("14");
        sectionWithNullLoc.setTestSectionName("Hematology");
        analysis.setTestSection(sectionWithNullLoc);

        Observation obs1 = observationTransformService.transformResultToObservation(result, Collections.emptyList());
        assertEquals(1, obs1.getCategory().size());
        assertEquals("Hematology", obs1.getCategory().get(0).getText());
        assertEquals("Hematology", obs1.getCategory().get(0).getCoding().get(0).getDisplay());

        TestSection sectionWithBlankLoc = new TestSection();
        sectionWithBlankLoc.setId("15");
        sectionWithBlankLoc.setTestSectionName("Microbiology");
        Localization blankLocalization = new Localization();
        blankLocalization.setLocalizedValue("en", "   ");
        sectionWithBlankLoc.setLocalization(blankLocalization);
        analysis.setTestSection(sectionWithBlankLoc);

        Observation obs2 = observationTransformService.transformResultToObservation(result, Collections.emptyList());
        assertEquals(1, obs2.getCategory().size());
        assertEquals("Microbiology", obs2.getCategory().get(0).getText());
        assertEquals("Microbiology", obs2.getCategory().get(0).getCoding().get(0).getDisplay());
    }

    @Test
    public void testCategoryFallsBackToTestTestSectionWhenAnalysisSectionIsNull() {
        analysis.setTestSection(null);
        TestSection testSection = new TestSection();
        testSection.setId("22");
        testSection.setTestSectionName("Serology");
        Localization localization = new Localization();
        localization.setLocalizedValue("en", "Serology & Immunology");
        testSection.setLocalization(localization);
        testEntity.setTestSection(testSection);

        Observation obs = observationTransformService.transformResultToObservation(result, Collections.emptyList());

        assertEquals(1, obs.getCategory().size());
        CodeableConcept category = obs.getCategory().get(0);
        assertEquals("Serology & Immunology", category.getText());
        Coding coding = category.getCoding().get(0);
        assertEquals(SITE_SYSTEM + "/test_section", coding.getSystem());
        assertEquals("22", coding.getCode());
        assertEquals("Serology & Immunology", coding.getDisplay());
    }

    @Test
    public void testCategoryIsEmptyWhenBothAnalysisAndTestSectionsAreNull() {
        analysis.setTestSection(null);
        testEntity.setTestSection(null);

        Observation obs = observationTransformService.transformResultToObservation(result, Collections.emptyList());

        assertTrue(obs.getCategory().isEmpty());
    }

    @Test
    public void testCategoryIsEmptyWhenTestSectionIdIsNullOrBlank() {
        TestSection nullIdSection = new TestSection();
        nullIdSection.setId(null);
        nullIdSection.setTestSectionName("Orphan");
        analysis.setTestSection(nullIdSection);

        Observation obs1 = observationTransformService.transformResultToObservation(result, Collections.emptyList());
        assertTrue(obs1.getCategory().isEmpty());

        TestSection blankIdSection = new TestSection();
        blankIdSection.setId("  ");
        blankIdSection.setTestSectionName("Orphan");
        analysis.setTestSection(blankIdSection);

        Observation obs2 = observationTransformService.transformResultToObservation(result, Collections.emptyList());
        assertTrue(obs2.getCategory().isEmpty());
    }

    @Test
    public void testCategoryOmitsDisplayAndTextWhenBothLocalizationAndNameAreBlank() {
        TestSection section = new TestSection();
        section.setId("30");
        section.setTestSectionName("   ");
        Localization localization = new Localization();
        localization.setLocalizedValue("en", "");
        section.setLocalization(localization);
        analysis.setTestSection(section);

        Observation obs = observationTransformService.transformResultToObservation(result, Collections.emptyList());

        assertEquals(1, obs.getCategory().size());
        CodeableConcept category = obs.getCategory().get(0);
        assertNull(category.getText());
        Coding coding = category.getCoding().get(0);
        assertEquals(SITE_SYSTEM + "/test_section", coding.getSystem());
        assertEquals("30", coding.getCode());
        assertNull(coding.getDisplay());
    }
}
