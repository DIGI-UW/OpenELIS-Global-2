package org.openelisglobal.esig.controller.rest;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.esig.service.ElectronicSignatureService;
import org.openelisglobal.esig.service.ElectronicSignatureService.ResultSignature;
import org.openelisglobal.esig.service.ElectronicSignatureService.ResultSigningGrant;
import org.openelisglobal.esig.valueholder.ElectronicSignature;
import org.openelisglobal.esig.valueholder.SignatureMeaning;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The signing endpoints: a ceremony runs only as the signed-in user, and its
 * failures map to the same responses for one result (/sign) and for results
 * signed together (/sign-results), which only a user who enters results can
 * sign and which answers with one grant per result.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, ElectronicSignatureSigningRestTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class ElectronicSignatureSigningRestTest extends SecuritySliceMockMvcTest {

    private static final String RESULTS_BODY = "{\"username\":\"%s\",\"password\":\"secret\",\"results\":["
            + "{\"analysisId\":11,\"meaning\":\"AUTHORED\"},{\"analysisId\":11,\"meaning\":\"MODIFIED\"},"
            + "{\"analysisId\":12,\"meaning\":\"AUTHORED\"}]}";

    private static final String ONE_BODY = "{\"username\":\"%s\",\"password\":\"secret\","
            + "\"signatureMeaning\":\"AUTHORED\",\"recordType\":\"RESULT\",\"recordId\":11}";

    private ElectronicSignatureService service;

    @Before
    public void resetServiceStub() {
        service = webApplicationContext.getBean(ElectronicSignatureService.class);
        reset(service);
        ElectronicSignature signature = new ElectronicSignature();
        signature.setId(5L);
        when(service.grantResultSignatures(anyString(), anyString(), anyList(), any(), any()))
                .thenReturn(List.of(new ResultSigningGrant(11L, SignatureMeaning.AUTHORED, "grant-11")));
        when(service.executeSignature(anyString(), anyString(), any(), anyString(), any(), any(), any(), any()))
                .thenReturn(signature);
    }

    @Test
    public void signResults_signsEachResultPartAsTheSignedInUser() throws Exception {
        mockMvc.perform(post("/rest/esig/sign-results").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(RESULTS_BODY, "labtech")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].analysisId").value(11))
                .andExpect(jsonPath("$[0].meaning").value("AUTHORED"))
                .andExpect(jsonPath("$[0].signingGrant").value("grant-11"));

        verify(service).grantResultSignatures(eq("labtech"), eq("secret"),
                eq(List.of(new ResultSignature(11L, SignatureMeaning.AUTHORED),
                        new ResultSignature(11L, SignatureMeaning.MODIFIED),
                        new ResultSignature(12L, SignatureMeaning.AUTHORED))),
                any(), any());
    }

    @Test
    public void signResults_refusesToSignAsAnotherUser() throws Exception {
        mockMvc.perform(post("/rest/esig/sign-results").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(RESULTS_BODY, "admin")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("IDENTITY_MISMATCH"));

        verify(service, never()).grantResultSignatures(anyString(), anyString(), anyList(), any(), any());
    }

    @Test
    public void signResults_requiresTheResultsRole() throws Exception {
        mockMvc.perform(post("/rest/esig/sign-results").with(user("labtech").roles("REPORTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(RESULTS_BODY, "labtech")))
                .andExpect(status().isForbidden());

        verify(service, never()).grantResultSignatures(anyString(), anyString(), anyList(), any(), any());
    }

    @Test
    public void sign_stillSignsForAUserWithoutTheResultsRole() throws Exception {
        mockMvc.perform(post("/rest/esig/sign").with(user("labtech").roles("VALIDATION"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(ONE_BODY, "labtech")))
                .andExpect(status().isOk());

        verify(service).executeSignature(eq("labtech"), eq("secret"), eq(SignatureMeaning.AUTHORED), eq("RESULT"),
                eq(11L), any(), any(), any());
    }

    @Test
    public void signResults_requiresSignIn() throws Exception {
        mockMvc.perform(post("/rest/esig/sign-results").contentType(MediaType.APPLICATION_JSON)
                .content(String.format(RESULTS_BODY, "labtech"))).andExpect(status().isUnauthorized());

        verify(service, never()).grantResultSignatures(anyString(), anyString(), anyList(), any(), any());
    }

    @Test
    public void signResults_givesOneGenericRefusalForCredentialAndRequestProblems() throws Exception {
        when(service.grantResultSignatures(anyString(), anyString(), anyList(), any(), any()))
                .thenThrow(new IllegalArgumentException("User not found: labtech"));

        mockMvc.perform(post("/rest/esig/sign-results").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(RESULTS_BODY, "labtech")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid credentials or request"))
                .andExpect(content().string(not(containsString("User not found"))));
    }

    @Test
    public void signResults_saysWhenSignaturesAreOff() throws Exception {
        when(service.grantResultSignatures(anyString(), anyString(), anyList(), any(), any()))
                .thenThrow(new IllegalStateException("Electronic signatures are not enabled for this site"));

        mockMvc.perform(post("/rest/esig/sign-results").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(RESULTS_BODY, "labtech")))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.error").value("ESIG_DISABLED"));
    }

    @Test
    public void sign_stillSignsOneResultAsTheSignedInUser() throws Exception {
        mockMvc.perform(post("/rest/esig/sign").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(ONE_BODY, "labtech")))
                .andExpect(status().isOk());

        verify(service).executeSignature(eq("labtech"), eq("secret"), eq(SignatureMeaning.AUTHORED), eq("RESULT"),
                eq(11L), any(), any(), any());
    }

    @Test
    public void sign_stillRefusesToSignAsAnotherUser() throws Exception {
        mockMvc.perform(post("/rest/esig/sign").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(ONE_BODY, "admin")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("IDENTITY_MISMATCH"));

        verify(service, never()).executeSignature(anyString(), anyString(), any(), anyString(), any(), any(), any(),
                any());
    }

    @Test
    public void sign_stillGivesOneGenericRefusalForBadCredentials() throws Exception {
        when(service.executeSignature(anyString(), anyString(), any(), anyString(), any(), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("User not found: labtech"));

        mockMvc.perform(post("/rest/esig/sign").with(user("labtech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(String.format(ONE_BODY, "labtech")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"))
                .andExpect(content().string(not(containsString("User not found"))));
    }

    static class TestConfig {

        @Bean
        ElectronicSignatureService electronicSignatureService() {
            return mock(ElectronicSignatureService.class);
        }

        @Bean
        ConfigurationProperties configurationProperties() {
            return mock(ConfigurationProperties.class);
        }

        @Bean
        ElectronicSignatureRestController electronicSignatureRestController(ElectronicSignatureService service,
                ConfigurationProperties configurationProperties) {
            ElectronicSignatureRestController controller = new ElectronicSignatureRestController();
            ReflectionTestUtils.setField(controller, "electronicSignatureService", service);
            ReflectionTestUtils.setField(controller, "configurationProperties", configurationProperties);
            return controller;
        }
    }
}
