package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.util.List;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.compliance.service.ComplianceMessages;
import org.openelisglobal.compliance.valueholder.ComplianceThreshold;
import org.openelisglobal.compliance.valueholder.ThresholdType;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * A limit of 0 is a valid compliance limit (OGC-1682): drinking-water rules set
 * E. coli and total coliforms at 0 per 100 mL. A refused threshold row says
 * why, so the admin's grid can show it.
 */
public class ComplianceThresholdZeroLimitTest extends BaseWebContextSensitiveTest {

    private static final String URL = "/rest/compliance/thresholds";

    private ValidatorFactory validatorFactory;

    @Before
    public void loadStandard() throws Exception {
        executeDataSetWithStateManagement("testdata/compliance_standards.xml");
        removeProbeRows();
        validatorFactory = Validation.byDefaultProvider().configure()
                .messageInterpolator(new ParameterMessageInterpolator()).buildValidatorFactory();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "N/A",
                List.of(new SimpleGrantedAuthority("ROLE_GLOBAL_ADMIN"))));
    }

    @After
    public void removeProbes() {
        validatorFactory.close();
        removeProbeRows();
    }

    @Test
    public void aLimitOfZeroPassesValidation() {
        assertTrue(violations("maxValue", ThresholdType.MAXIMUM, null, "0", null).isEmpty());
        assertTrue(violations("minValue", ThresholdType.RANGE, "0", "0", null).isEmpty());
        assertTrue(violations("targetValue", ThresholdType.EXACT, null, null, "0").isEmpty());
    }

    @Test
    public void aNegativeLimitIsRefusedNamingTheField() {
        assertEquals(List.of("Maximum value cannot be negative"),
                violations("maxValue", ThresholdType.MAXIMUM, null, "-1", null));
        assertEquals(List.of("Minimum value cannot be negative"),
                violations("minValue", ThresholdType.MINIMUM, "-0.5", null, null));
        assertEquals(List.of("Target value cannot be negative"),
                violations("targetValue", ThresholdType.EXACT, null, null, "-2"));
    }

    @Test
    public void aHighLimitOfZeroIsSaved() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(threshold("ZERO_MAX", "MAXIMUM", null, "0", null))).andExpect(status().isCreated());

        assertEquals(0,
                BigDecimal.ZERO.compareTo(jdbcTemplate.queryForObject(
                        "SELECT max_value FROM clinlims.compliance_threshold WHERE parameter_code = 'ZERO_MAX'",
                        BigDecimal.class)));
    }

    @Test
    public void aRangeFromZeroAndATargetOfZeroAreSaved() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(threshold("ZERO_RANGE", "RANGE", "0", "0", null))).andExpect(status().isCreated());
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(threshold("ZERO_EXACT", "EXACT", null, null, "0"))).andExpect(status().isCreated());
    }

    @Test
    public void aRowTheServiceRefusesSaysWhy() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(threshold("NO_MAX", "MAXIMUM", null, null, null))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(ComplianceMessages.thresholdMaximumRequired()));
    }

    @Test
    public void aResultOfZeroMeetsALimitOfZero() {
        ComplianceThreshold highLimit = new ComplianceThreshold();
        highLimit.setThresholdType(ThresholdType.MAXIMUM);
        highLimit.setMaxValue(BigDecimal.ZERO);

        assertTrue(highLimit.evaluateNumericValue(BigDecimal.ZERO));
        assertFalse(highLimit.evaluateNumericValue(new BigDecimal("0.5")));
    }

    private List<String> violations(String field, ThresholdType type, String min, String max, String target) {
        ComplianceThreshold threshold = new ComplianceThreshold();
        threshold.setThresholdType(type);
        threshold.setMinValue(min == null ? null : new BigDecimal(min));
        threshold.setMaxValue(max == null ? null : new BigDecimal(max));
        threshold.setTargetValue(target == null ? null : new BigDecimal(target));
        return validatorFactory.getValidator().validateProperty(threshold, field).stream()
                .map(ConstraintViolation::getMessage).toList();
    }

    private static String threshold(String code, String type, String min, String max, String target) {
        return "{\"group\":{\"id\":\"30001\"},\"parameterCode\":\"" + code + "\",\"displayName\":\"" + code
                + "\",\"thresholdType\":\"" + type + "\",\"minValue\":" + min + ",\"maxValue\":" + max
                + ",\"targetValue\":" + target + ",\"units\":\"MPN/100 mL\",\"isMandatory\":false}";
    }

    private void removeProbeRows() {
        jdbcTemplate.update("DELETE FROM clinlims.compliance_threshold WHERE parameter_code IN"
                + " ('ZERO_MAX', 'ZERO_RANGE', 'ZERO_EXACT', 'NO_MAX')");
    }
}
