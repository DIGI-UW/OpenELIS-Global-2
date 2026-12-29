package org.openelisglobal.referral;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.referral.fhir.service.FhirReferralService;
import org.openelisglobal.referral.fhir.service.ReferralFhirResendScheduler;
import org.openelisglobal.referral.service.ReferralService;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1802: referrals kept as not sent are sent again on a schedule once the
 * FHIR store answers. A store that still does not answer is asked once per run,
 * not once per referral, and one referral that cannot be sent does not hold
 * back the others.
 */
public class ReferralFhirResendSchedulerTest {

    private ReferralFhirResendScheduler scheduler;
    private FhirConfig fhirConfig;
    private FhirPersistanceService store;
    private ReferralService referralService;
    private FhirReferralService sender;

    @Before
    public void setUp() {
        scheduler = new ReferralFhirResendScheduler();
        fhirConfig = mock(FhirConfig.class);
        store = mock(FhirPersistanceService.class);
        referralService = mock(ReferralService.class);
        sender = mock(FhirReferralService.class);
        ReflectionTestUtils.setField(scheduler, "fhirConfig", fhirConfig);
        ReflectionTestUtils.setField(scheduler, "fhirPersistanceService", store);
        ReflectionTestUtils.setField(scheduler, "referralService", referralService);
        ReflectionTestUtils.setField(scheduler, "fhirReferralService", sender);
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("http://fhir.openelis.org:8080/fhir/");
        when(referralService.getReferralIdsAwaitingFhirSend(anyInt())).thenReturn(List.of("71", "72", "73"));
    }

    @Test
    public void everyReferralKeptAsNotSentIsSentAgainOnceTheStoreAnswers() {
        when(store.storeReachable()).thenReturn(true);
        when(sender.resendReferral("72")).thenThrow(new IllegalStateException("Referral 72 is not waiting to be sent"));

        scheduler.resendPendingReferrals();

        verify(sender).resendReferral("71");
        verify(sender).resendReferral("72");
        verify(sender).resendReferral("73");
    }

    @Test
    public void nothingIsSentWhileTheStoreStillDoesNotAnswer() {
        when(store.storeReachable()).thenReturn(false);

        scheduler.resendPendingReferrals();

        verify(store).storeReachable();
        verify(sender, never()).resendReferral(anyString());
    }

    @Test
    public void theStoreIsNotAskedWhenNothingIsWaiting() {
        when(referralService.getReferralIdsAwaitingFhirSend(anyInt())).thenReturn(List.of());

        scheduler.resendPendingReferrals();

        verify(store, never()).storeReachable();
        verify(sender, never()).resendReferral(anyString());
    }

    @Test
    public void aSiteWithNoStoreHasNothingToSendAgain() {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("");

        scheduler.resendPendingReferrals();

        verify(referralService, never()).getReferralIdsAwaitingFhirSend(anyInt());
        verify(sender, never()).resendReferral(anyString());
    }
}
