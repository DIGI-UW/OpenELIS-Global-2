package org.openelisglobal.referral.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Quantity;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.fhir.service.ObservationTransformServiceImpl;
import org.openelisglobal.referral.fhir.service.FhirReferralServiceImpl;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.test.service.TestService;
import org.springframework.test.util.ReflectionTestUtils;

public class FhirReferralQuantityComparatorTest {

    private FhirReferralServiceImpl referralService;
    private TestService testService;
    private org.openelisglobal.test.valueholder.Test oeTest;
    private Analysis analysis;

    @Before
    public void setUp() {
        referralService = new FhirReferralServiceImpl();

        testService = mock(TestService.class);
        ResultService resultService = mock(ResultService.class);
        ResultLimitService resultLimitService = mock(ResultLimitService.class);

        oeTest = new org.openelisglobal.test.valueholder.Test();
        oeTest.setId("T1");
        analysis = new Analysis();
        analysis.setTest(oeTest);

        when(testService.getResultType(oeTest)).thenReturn("N");

        ReflectionTestUtils.setField(referralService, "testService", testService);
        ReflectionTestUtils.setField(referralService, "resultService", resultService);
        ReflectionTestUtils.setField(referralService, "resultLimitService", resultLimitService);
    }

    @Test
    public void getResultFromObservation_preservesAllFourComparatorsAcrossRoundTrip() {
        assertComparatorRoundTrip("<20", Quantity.QuantityComparator.LESS_THAN);
        assertComparatorRoundTrip("<=0.5", Quantity.QuantityComparator.LESS_OR_EQUAL);
        assertComparatorRoundTrip(">100", Quantity.QuantityComparator.GREATER_THAN);
        assertComparatorRoundTrip(">=1000", Quantity.QuantityComparator.GREATER_OR_EQUAL);
    }

    @Test
    public void getResultFromObservation_plainQuantityWithoutComparatorRemainsPlainDecimal() {
        Observation observation = new Observation();
        observation.setValue(new Quantity().setValue(new BigDecimal("900")));

        Result imported = importObservation(observation);
        assertEquals("900", imported.getValue());
    }

    @Test
    public void getResultFromObservation_quantityWithComparatorAndNullValueReturnsNull() {
        Observation observation = new Observation();
        observation.setValue(new Quantity().setComparator(Quantity.QuantityComparator.LESS_THAN));

        Result imported = importObservation(observation);
        assertNull(imported.getValue());
    }

    @Test
    public void getResultFromObservation_textResultTypePreservesQuantityComparator() {
        when(testService.getResultType(oeTest)).thenReturn("R");
        Observation observation = new Observation();
        observation.setValue(new Quantity()
                .setComparator(Quantity.QuantityComparator.LESS_THAN)
                .setValue(new BigDecimal("20")));

        Result imported = importObservation(observation);
        assertEquals("<20", imported.getValue());
    }

    @Test
    public void getResultFromObservation_updatesExistingNumericResultAndPreservesComparator() {
        Result existing = new Result();
        existing.setResultType("N");
        existing.setValue("50");
        List<Result> currentResults = new ArrayList<>();
        currentResults.add(existing);

        Observation observation = new Observation();
        observation.setValue(
                new Quantity().setComparator(Quantity.QuantityComparator.LESS_THAN).setValue(new BigDecimal("20")));

        Result imported = ReflectionTestUtils.invokeMethod(referralService, "getResultFromObservation", observation,
                currentResults, analysis);

        assertSame(existing, imported);
        assertEquals("<20", imported.getValue());
    }

    private void assertComparatorRoundTrip(String originalValue, Quantity.QuantityComparator expectedComparator) {
        Quantity exported = ReflectionTestUtils.invokeMethod(ObservationTransformServiceImpl.class, "numericQuantity",
                originalValue);
        assertEquals(expectedComparator, exported.getComparator());

        Observation observation = new Observation();
        observation.setValue(exported);

        Result imported = importObservation(observation);
        assertEquals(originalValue, imported.getValue());
    }

    private Result importObservation(Observation observation) {
        return ReflectionTestUtils.invokeMethod(referralService, "getResultFromObservation", observation,
                new ArrayList<Result>(), analysis);
    }
}