package org.openelisglobal.referral.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.referral.service.ReferenceLabResultsService;
import org.openelisglobal.referral.service.ReferenceLabResultsService.DashboardView;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1802: Send again writes to the FHIR store, so it is held to the roles of
 * the page's other actions (Results, Validation, Admin). Reception reads the
 * page but may not send a referral again.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { ReferenceLabResultsResendSecurityTest.TestConfig.class })
public class ReferenceLabResultsResendSecurityTest extends SecuritySliceMockMvcTest {

    private static final String RESEND = "/rest/reference-lab-results/referrals/78/resend";

    @Test
    public void sendingAgainWithoutSigningInIsUnauthorized() throws Exception {
        mockMvc.perform(post(RESEND)).andExpect(status().isUnauthorized());
    }

    @Test
    public void receptionMayReadThePageButNotSendAgain() throws Exception {
        mockMvc.perform(
                get("/rest/reference-lab-results/referrals").session(signedIn()).with(user("r").roles("RECEPTION")))
                .andExpect(status().isOk());
        mockMvc.perform(post(RESEND).session(signedIn()).with(user("r").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void resultsValidationAndAdminMaySendAgain() throws Exception {
        for (String role : List.of("RESULTS", "VALIDATION", "ADMIN")) {
            mockMvc.perform(post(RESEND).session(signedIn()).with(user(role.toLowerCase()).roles(role)))
                    .andExpect(status().isOk());
        }
    }

    /**
     * ControllerUtills.getSysUserId falls back to a SpringContext bean this slice
     * has no context for, so hand it the session attribute the login flow sets.
     */
    private static MockHttpSession signedIn() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return session;
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        @Bean
        ReferenceLabResultsService referenceLabResultsService() {
            ReferenceLabResultsService service = mock(ReferenceLabResultsService.class);
            when(service.isReferralVisible(anyString(), any())).thenReturn(true);
            when(service.getDashboardReferrals(any(DashboardView.class), any())).thenReturn(List.of());
            when(service.resendReferral(anyString())).thenReturn(true);
            return service;
        }

        @Bean
        ReferralService referralService() {
            return mock(ReferralService.class);
        }

        @Bean
        ReferenceLabResultsRestController referenceLabResultsRestController() {
            return new ReferenceLabResultsRestController();
        }
    }
}
