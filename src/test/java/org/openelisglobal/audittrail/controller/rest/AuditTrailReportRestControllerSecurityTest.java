package org.openelisglobal.audittrail.controller.rest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Role assertions for the order audit trail report and its two exports.
 *
 * <p>
 * OpenELIS ships an Audit Trail role (Constants.ROLE_AUDIT_TRAIL, mapped to the
 * ROLE_AUDIT_TRAIL authority by CustomUserDetailsService.toRoleAuthority), but
 * the controller was guarded with hasRole('ADMIN') alone, so a quality manager
 * holding only that role got a 403 on the report and on both exports.
 *
 * <p>
 * Each request carries an accession number that fails the format check, so an
 * authorized call stops at the 400 before the handler reaches SpringContext.
 * A 403 therefore means the role check rejected the caller, and a 400 means the
 * role check let them through.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { AuditTrailReportRestControllerSecurityTest.TestConfig.class })
public class AuditTrailReportRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String INVALID_ACCESSION = "not a valid accession!";

    @Test
    public void report_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport").param("accessionNumber", INVALID_ACCESSION))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void report_auditTrailRole_passesTheRoleCheck() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport").param("accessionNumber", INVALID_ACCESSION)
                .with(user("qa").roles("AUDIT_TRAIL"))).andExpect(status().isBadRequest());
    }

    @Test
    public void report_adminRole_passesTheRoleCheck() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport").param("accessionNumber", INVALID_ACCESSION)
                .with(user("a").roles("ADMIN"))).andExpect(status().isBadRequest());
    }

    @Test
    public void report_unrelatedRole_returns403() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport").param("accessionNumber", INVALID_ACCESSION)
                .with(user("rep").roles("REPORTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void exportCsv_auditTrailRole_passesTheRoleCheck() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport/exportCsv").param("accessionNumber", INVALID_ACCESSION)
                .with(user("qa").roles("AUDIT_TRAIL"))).andExpect(status().isBadRequest());
    }

    @Test
    public void exportCsv_unrelatedRole_returns403() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport/exportCsv").param("accessionNumber", INVALID_ACCESSION)
                .with(user("rep").roles("REPORTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void exportPdf_auditTrailRole_passesTheRoleCheck() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport/exportPdf").param("accessionNumber", INVALID_ACCESSION)
                .with(user("qa").roles("AUDIT_TRAIL"))).andExpect(status().isBadRequest());
    }

    @Test
    public void exportPdf_unrelatedRole_returns403() throws Exception {
        mockMvc.perform(get("/rest/AuditTrailReport/exportPdf").param("accessionNumber", INVALID_ACCESSION)
                .with(user("rep").roles("REPORTS"))).andExpect(status().isForbidden());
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
        AuditTrailReportRestController auditTrailReportRestController() {
            return new AuditTrailReportRestController();
        }
    }
}
