package org.openelisglobal.referral;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.referral.controller.rest.ReferenceLabResultsRestController;
import org.openelisglobal.referral.service.ReferenceLabResultsService;
import org.openelisglobal.referral.service.ReferralService;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * OGC-1802: Send again on Reference Lab Results answers whether the referral
 * reached the FHIR store, refuses a referral that is not waiting to be sent,
 * and follows the list's lab-unit scope like the page's other actions.
 */
public class ReferenceLabResultsResendTest {

    private static final String RESEND = "/rest/reference-lab-results/referrals/78/resend";

    private ReferenceLabResultsService referenceLabResultsService;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        ReferenceLabResultsRestController controller = new ReferenceLabResultsRestController();
        referenceLabResultsService = mock(ReferenceLabResultsService.class);
        ReflectionTestUtils.setField(controller, "referenceLabResultsService", referenceLabResultsService);
        ReflectionTestUtils.setField(controller, "referralService", mock(ReferralService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(referenceLabResultsService.isReferralVisible(eq("78"), any())).thenReturn(true);
    }

    @Test
    public void aReferralTheStoreTookIsAnsweredAsSent() throws Exception {
        when(referenceLabResultsService.resendReferral("78")).thenReturn(true);

        mockMvc.perform(post(RESEND).session(signedIn())).andExpect(status().isOk()).andExpect(jsonPath("$.sent").value(true));
    }

    @Test
    public void aReferralTheStoreStillCannotTakeIsAnsweredAsNotSent() throws Exception {
        when(referenceLabResultsService.resendReferral("78")).thenReturn(false);

        mockMvc.perform(post(RESEND).session(signedIn())).andExpect(status().isOk()).andExpect(jsonPath("$.sent").value(false));
    }

    @Test
    public void aReferralThatIsNotWaitingToBeSentIsAConflict() throws Exception {
        when(referenceLabResultsService.resendReferral("78"))
                .thenThrow(new IllegalStateException("Referral 78 is not waiting to be sent"));

        mockMvc.perform(post(RESEND).session(signedIn())).andExpect(status().isConflict());
    }

    @Test
    public void anUnknownReferralIsNotFound() throws Exception {
        when(referenceLabResultsService.resendReferral("78"))
                .thenThrow(new IllegalArgumentException("Referral not found: 78"));

        mockMvc.perform(post(RESEND).session(signedIn())).andExpect(status().isNotFound());
    }

    @Test
    public void aReferralOutsideTheUsersUnitsIsNotFoundAndNotSent() throws Exception {
        when(referenceLabResultsService.isReferralVisible(eq("78"), any())).thenReturn(false);

        mockMvc.perform(post(RESEND).session(signedIn())).andExpect(status().isNotFound());

        verify(referenceLabResultsService, never()).resendReferral(anyString());
    }

    /**
     * The user the controller reads from the session; without one it falls back to
     * a Spring bean that a standalone MockMvc has no context for, so the outcome
     * would depend on whether an earlier test class loaded one.
     */
    private static MockHttpSession signedIn() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return session;
    }
}
