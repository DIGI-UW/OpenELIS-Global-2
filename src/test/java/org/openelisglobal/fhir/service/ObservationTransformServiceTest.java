package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Quantity;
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
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;

/**
 * CB-11: verifies FHIR Observation.valueQuantity carries the UCUM system and
 * code only when a numeric result's UnitOfMeasure has a valid ucumCode, and
 * leaves system/code unset otherwise so unit names are never misread as UCUM.
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ObservationTransformServiceTest {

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

        Analysis analysis = new Analysis();
        analysis.setId("5001");
        analysis.setFhirUuid(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        analysis.setStatusId("1");
        analysis.setLastupdated(new Timestamp(1700000000000L));

        testEntity = new org.openelisglobal.test.valueholder.Test();
        testEntity.setId("201");
        testEntity.setDescription("WBC");
        analysis.setTest(testEntity);

        SampleItem sampleItem = new SampleItem();
        sampleItem.setId("301");
        sampleItem.setFhirUuid(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        sampleItem.setSample(new Sample());
        analysis.setSampleItem(sampleItem);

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
        result.setResultType("N");
        result.setValue("7.2");
        result.setLastupdated(new Timestamp(1700000000000L));
    }

    @Test
    public void numericObservation_withValidUcumCode_setsUnitSystemAndCode() {
        UnitOfMeasure uom = new UnitOfMeasure();
        uom.setUnitOfMeasureName("10^3/µl");
        uom.setUcumCode("10*3/uL");
        testEntity.setUnitOfMeasure(uom);
        when(resultService.getUOM(result)).thenReturn("10^3/µl");

        Observation observation = observationTransformService.transformResultToObservation(result);
        Quantity quantity = observation.getValueQuantity();

        assertEquals(0, new BigDecimal("7.2").compareTo(quantity.getValue()));
        assertEquals("10^3/µl", quantity.getUnit());
        assertEquals(UcumUnits.SYSTEM, quantity.getSystem());
        assertEquals("10*3/uL", quantity.getCode());
    }

    @Test
    public void numericObservation_withInvalidOrNullUcumCode_leavesSystemAndCodeUnset() {
        UnitOfMeasure uomWithNull = new UnitOfMeasure();
        uomWithNull.setUnitOfMeasureName("mg/dL");
        uomWithNull.setUcumCode(null);
        testEntity.setUnitOfMeasure(uomWithNull);
        when(resultService.getUOM(result)).thenReturn("mg/dL");

        Quantity nullCodeQuantity = observationTransformService.transformResultToObservation(result).getValueQuantity();
        assertEquals("mg/dL", nullCodeQuantity.getUnit());
        assertNull(nullCodeQuantity.getSystem());
        assertNull(nullCodeQuantity.getCode());

        UnitOfMeasure uomWithInvalid = new UnitOfMeasure();
        uomWithInvalid.setUnitOfMeasureName("mg/dL");
        uomWithInvalid.setUcumCode("INVALID_CODE");
        testEntity.setUnitOfMeasure(uomWithInvalid);

        Quantity invalidCodeQuantity = observationTransformService.transformResultToObservation(result)
                .getValueQuantity();
        assertEquals("mg/dL", invalidCodeQuantity.getUnit());
        assertNull(invalidCodeQuantity.getSystem());
        assertNull(invalidCodeQuantity.getCode());
    }

    @Test
    public void numericObservation_withAmbiguousLabUnitNamesAndNoUcumCode_setsUnitOnly() {
        for (String unitName : new String[] { "K/uL", "u/L", "G/L", "T/L" }) {
            UnitOfMeasure uom = new UnitOfMeasure();
            uom.setUnitOfMeasureName(unitName);
            uom.setUcumCode(null);
            testEntity.setUnitOfMeasure(uom);

            Quantity quantity = observationTransformService.transformResultToObservation(result).getValueQuantity();
            assertEquals(unitName, quantity.getUnit());
            assertNull(unitName + " must not emit UCUM system", quantity.getSystem());
            assertNull(unitName + " must not emit UCUM code", quantity.getCode());
        }
    }

    @Test
    public void numericObservation_withNonUcumFreeTextUnit_setsUnitOnly() {
        UnitOfMeasure uom = new UnitOfMeasure();
        uom.setUnitOfMeasureName("tubes");
        uom.setUcumCode(null);
        testEntity.setUnitOfMeasure(uom);
        when(resultService.getUOM(result)).thenReturn("tubes");

        Quantity quantity = observationTransformService.transformResultToObservation(result).getValueQuantity();

        assertEquals("tubes", quantity.getUnit());
        assertNull(quantity.getSystem());
        assertNull(quantity.getCode());
    }

    @Test
    public void numericObservation_withNullUnitOfMeasure_keepsFallbackAsPlainUnitText() {
        testEntity.setUnitOfMeasure(null);

        when(resultService.getUOM(result)).thenReturn("");
        Quantity blankQuantity = observationTransformService.transformResultToObservation(result).getValueQuantity();
        assertFalse(blankQuantity.hasUnit());
        assertNull(blankQuantity.getSystem());
        assertNull(blankQuantity.getCode());

        when(resultService.getUOM(result)).thenReturn("g/L");
        Quantity ucumLookingFallback = observationTransformService.transformResultToObservation(result)
                .getValueQuantity();
        assertEquals("g/L", ucumLookingFallback.getUnit());
        assertNull(ucumLookingFallback.getSystem());
        assertNull(ucumLookingFallback.getCode());

        when(resultService.getUOM(result)).thenReturn("HPF");
        Quantity textFallback = observationTransformService.transformResultToObservation(result).getValueQuantity();
        assertEquals("HPF", textFallback.getUnit());
        assertNull(textFallback.getSystem());
        assertNull(textFallback.getCode());
    }
}
