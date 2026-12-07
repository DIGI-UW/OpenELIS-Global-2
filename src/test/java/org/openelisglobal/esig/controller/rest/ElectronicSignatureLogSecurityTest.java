package org.openelisglobal.esig.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.esig.service.ElectronicSignatureService;
import org.openelisglobal.esig.valueholder.ElectronicSignature;
import org.openelisglobal.esig.valueholder.SignatureMeaning;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testsupport.PdfText;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Verifies the /rest/esig/log gate is the qa.view.qms permission authority (QA
 * permission model): a role name alone does not grant access, the derived
 * authority does, and the GLOBAL_ADMIN fallback still works. Also covers the
 * endpoint's parameter validation once past the gate.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, ElectronicSignatureLogSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class ElectronicSignatureLogSecurityTest extends SecuritySliceMockMvcTest {

    private static final String LOG_URL = "/rest/esig/log?fromDate=2026-06-01&toDate=2026-07-01";
    private static final String CSV_URL = "/rest/esig/log/export?fromDate=2026-06-01&toDate=2026-07-01";
    private static final String PDF_URL = "/rest/esig/log/exportPdf?fromDate=2026-06-01&toDate=2026-07-01";

    /**
     * Content tests re-stub the shared mock; restore the empty defaults before
     * every test so assertions stay order-independent.
     */
    private final AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
    private AutowireCapableBeanFactory previousFactory;

    /**
     * The PDF export reads the paper size through the static
     * ConfigurationProperties lookup; serve it from this slice so the class does
     * not depend on another test having started the full context first.
     */
    @Before
    public void setUpSpringContextFactory() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        when(beanFactory.getBean(DefaultConfigurationProperties.class))
                .thenReturn(mock(DefaultConfigurationProperties.class));
    }

    @After
    public void restoreSpringContextFactory() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Before
    public void resetServiceStub() {
        ElectronicSignatureService service = webApplicationContext.getBean(ElectronicSignatureService.class);
        reset(service);
        when(service.searchSignatures(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());
        when(service.countSearchSignatures(any(), any(), any(), any(), any(), any())).thenReturn(0L);
    }

    @Test
    public void log_roleWithoutPermissionAuthorityReturns403() throws Exception {
        mockMvc.perform(get(LOG_URL).with(user("validator").roles("VALIDATION"))).andExpect(status().isForbidden());
    }

    @Test
    public void log_qaViewQmsAuthorityReturns200() throws Exception {
        mockMvc.perform(get(LOG_URL).with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    public void log_globalAdminRoleFallbackReturns200() throws Exception {
        mockMvc.perform(get(LOG_URL).with(user("admin").roles("GLOBAL_ADMIN"))).andExpect(status().isOk());
    }

    @Test
    public void log_invalidMeaningReturns400() throws Exception {
        mockMvc.perform(get(LOG_URL + "&meaning=BOGUS")
                .with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void log_reversedDateRangeReturns400() throws Exception {
        mockMvc.perform(get("/rest/esig/log?fromDate=2026-07-01&toDate=2026-06-01")
                .with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void log_rangeOverOneYearReturns400() throws Exception {
        mockMvc.perform(get("/rest/esig/log?fromDate=2024-01-01&toDate=2026-07-01")
                .with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isBadRequest());
    }

    // ========================
    // Export endpoints (OGC-703)
    // ========================

    @Test
    public void exportCsv_roleWithoutPermissionAuthorityReturns403() throws Exception {
        mockMvc.perform(get(CSV_URL).with(user("validator").roles("VALIDATION"))).andExpect(status().isForbidden());
    }

    @Test
    public void exportCsv_reversedDateRangeReturns400() throws Exception {
        mockMvc.perform(get("/rest/esig/log/export?fromDate=2026-07-01&toDate=2026-06-01")
                .with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void exportCsv_containsHeaderRowAndEscapedData() throws Exception {
        stubSignatures();

        String csv = mockMvc
                .perform(get(CSV_URL).with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"e-signature-log.csv\""))
                .andReturn().getResponse().getContentAsString();

        String[] lines = csv.strip().split("\\R");
        assertEquals("Signed At (" + ZoneId.systemDefault().getId() + "),Signer,Action,Subject,Reason", lines[0]);
        assertEquals("header + 4 data rows", 5, lines.length);
        assertTrue("First row should carry the rejection with quoted comma reason",
                lines[1].contains("Jane Supervisor") && lines[1].contains("Rejected")
                        && lines[1].contains("QC result 42") && lines[1].contains("\"Hemolyzed, recollect\""));
        assertTrue("Second row should guard the formula-injection reason", lines[2].contains("John Tech")
                && lines[2].contains("Validated & Released") && lines[2].contains("'=cmd"));
        assertEquals("2026-06-13 08:00:00,John Tech,Modified,Result: Glucose on DEV0126000001,", lines[3]);
        assertEquals("2026-06-12 07:00:00,Ama Kila,Reviewed,Validation batch: 3 results on DEV0126000001,", lines[4]);
    }

    @Test
    public void theLogNamesEachSubjectAndAction() throws Exception {
        stubSignatures();

        mockMvc.perform(get(LOG_URL).with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].subject").value("QC result 42"))
                .andExpect(jsonPath("$.items[2].subject").value("Result: Glucose on DEV0126000001"))
                .andExpect(jsonPath("$.items[3].signatureMeaning").value("REVIEWED"));
    }

    @Test
    public void typedText_reachesTheSearchFromTheLogAndBothExports() throws Exception {
        ElectronicSignatureService service = webApplicationContext.getBean(ElectronicSignatureService.class);
        SimpleGrantedAuthority viewQms = new SimpleGrantedAuthority("qa.view.qms");

        mockMvc.perform(get(LOG_URL + "&text=élis").with(user("qaofficer").authorities(viewQms)))
                .andExpect(status().isOk());
        verify(service).searchSignatures(any(), any(), any(), any(), any(), eq("élis"), anyInt(), anyInt());
        verify(service).countSearchSignatures(any(), any(), any(), any(), any(), eq("élis"));

        mockMvc.perform(get(CSV_URL + "&text=recollect").with(user("qaofficer").authorities(viewQms)))
                .andExpect(status().isOk());
        verify(service).searchSignatures(any(), any(), any(), any(), any(), eq("recollect"), anyInt(), anyInt());

        mockMvc.perform(get(PDF_URL + "&text=304").with(user("qaofficer").authorities(viewQms)))
                .andExpect(status().isOk());
        verify(service).searchSignatures(any(), any(), any(), any(), any(), eq("304"), anyInt(), anyInt());
    }

    @Test
    public void exportPdf_roleWithoutPermissionAuthorityReturns403() throws Exception {
        mockMvc.perform(get(PDF_URL).with(user("validator").roles("VALIDATION"))).andExpect(status().isForbidden());
    }

    @Test
    public void exportPdf_returnsPdfDocument() throws Exception {
        stubSignatures();

        byte[] pdf = mockMvc
                .perform(get(PDF_URL).with(user("qaofficer").authorities(new SimpleGrantedAuthority("qa.view.qms"))))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("application/pdf"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"e-signature-log.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        assertTrue("PDF body should not be empty", pdf.length > 0);
        assertTrue("Body should start with the PDF magic bytes", new String(pdf, 0, 5).equals("%PDF-"));
        String text = PdfText.of(pdf).replaceAll("\\s", "");
        assertTrue(text, text.contains("SignedAt") && text.contains("(" + ZoneId.systemDefault().getId() + ")"));
        assertTrue(text, text.contains("Validationbatch:3resultsonDEV0126000001"));
        assertTrue(text, text.contains("Reviewed"));
    }

    private void stubSignatures() {
        ElectronicSignature rejected = new ElectronicSignature();
        rejected.setId(1L);
        rejected.setSignedAt(Timestamp.valueOf("2026-06-15 10:30:00"));
        rejected.setSignerNamePrinted("Jane Supervisor");
        rejected.setSignatureMeaning(SignatureMeaning.REJECTED);
        rejected.setRecordType("QC_RESULT");
        rejected.setRecordId(Long.valueOf(42L));
        rejected.setRejectionReason("Hemolyzed, recollect");

        ElectronicSignature validated = new ElectronicSignature();
        validated.setId(2L);
        validated.setSignedAt(Timestamp.valueOf("2026-06-14 09:00:00"));
        validated.setSignerNamePrinted("John Tech");
        validated.setSignatureMeaning(SignatureMeaning.VALIDATED_AND_RELEASED);
        validated.setRecordType("VALIDATION_BATCH");
        validated.setRecordId(Long.valueOf(7L));
        validated.setRejectionReason("=cmd");

        ElectronicSignature modified = new ElectronicSignature();
        modified.setId(3L);
        modified.setSignedAt(Timestamp.valueOf("2026-06-13 08:00:00"));
        modified.setSignerNamePrinted("John Tech");
        modified.setSignatureMeaning(SignatureMeaning.MODIFIED);
        modified.setRecordType("RESULT");
        modified.setRecordId(Long.valueOf(9L));

        ElectronicSignature reviewed = new ElectronicSignature();
        reviewed.setId(4L);
        reviewed.setSignedAt(Timestamp.valueOf("2026-06-12 07:00:00"));
        reviewed.setSignerNamePrinted("Ama Kila");
        reviewed.setSignatureMeaning(SignatureMeaning.REVIEWED);
        reviewed.setRecordType("VALIDATION_BATCH");
        reviewed.setRecordId(Long.valueOf(9L));

        List<ElectronicSignature> signatures = List.of(rejected, validated, modified, reviewed);
        ElectronicSignatureService service = webApplicationContext.getBean(ElectronicSignatureService.class);
        when(service.searchSignatures(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(signatures);
        when(service.describeSubjects(signatures))
                .thenReturn(Map.of(1L, "QC result 42", 2L, "Validation batch: Lead on DEV0126000001", 3L,
                        "Result: Glucose on DEV0126000001", 4L, "Validation batch: 3 results on DEV0126000001"));
    }

    @Configuration
    static class TestConfig {

        @Bean
        ElectronicSignatureService electronicSignatureService() {
            // The slice exercises the @PreAuthorize gate and request validation, not
            // the query. resetServiceStub sets the return values before every test.
            return mock(ElectronicSignatureService.class);
        }

        /**
         * The controller injects the abstract type, so one mock of it is the whole
         * requirement — registering the concrete implementation instead would drag in
         * its own injected collaborators.
         */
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

        @Bean
        MessageSource messageSource() {
            // The export endpoints resolve headers/meanings through the static
            // MessageUtil; back it with the real bundle so content assertions
            // check actual strings.
            ReloadableResourceBundleMessageSource messageSource = new ReloadableResourceBundleMessageSource();
            messageSource.setBasename("classpath:languages/message");
            messageSource.setDefaultEncoding("UTF-8");
            MessageUtil.setMessageSource(messageSource);
            return messageSource;
        }

    }
}
