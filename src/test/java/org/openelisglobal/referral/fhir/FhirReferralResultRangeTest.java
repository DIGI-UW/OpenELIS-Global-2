package org.openelisglobal.referral.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Quantity;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.referral.fhir.service.FhirReferralServiceImpl;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.test.service.TestService;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * A reference lab's result for a referral made at order entry lands on the
 * referral's own result row, or on a new row; either way the row gets the
 * test's normal range when it has none, so the reports print the range and the
 * flag.
 */
public class FhirReferralResultRangeTest {

    private FhirReferralServiceImpl service;
    private ResultLimitService resultLimitService;

    @Before
    public void setUp() {
        service = new FhirReferralServiceImpl();
        resultLimitService = mock(ResultLimitService.class);
        TestService testService = mock(TestService.class);
        when(testService.getResultType(any())).thenReturn("N");
        ReflectionTestUtils.setField(service, "resultLimitService", resultLimitService);
        ReflectionTestUtils.setField(service, "testService", testService);
        ReflectionTestUtils.setField(service, "resultService", mock(ResultService.class));
    }

    @Test
    public void theReferralsOwnRowGetsTheRangeWithTheReturnedValue() {
        Result draft = new Result();
        draft.setResultType("N");

        Result result = fromObservation(new ArrayList<>(List.of(draft)));

        assertSame(draft, result);
        assertEquals("900", result.getValue());
        verify(resultLimitService).setNormalRangeWhereMissing(draft);
    }

    @Test
    public void aNewRowForTheReturnedValueGetsTheRangeToo() {
        Result result = fromObservation(new ArrayList<>());

        assertEquals("900", result.getValue());
        verify(resultLimitService).setNormalRangeWhereMissing(result);
    }

    private Result fromObservation(List<Result> currentResults) {
        Observation observation = new Observation();
        observation.setValue(new Quantity(900));
        return ReflectionTestUtils.invokeMethod(service, "getResultFromObservation", observation, currentResults,
                new Analysis());
    }
}
