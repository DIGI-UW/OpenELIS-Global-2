package org.openelisglobal.testcalculated.controller.rest;

import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testcalculated.service.ResultCalculationService;
import org.openelisglobal.testcalculated.service.TestCalculationService;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Security slice tests for {@link CalculatedValueRestController}. Calculated
 * value rules are managed under the Admin area and require the ADMIN role
 * (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { CalculatedValueRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class CalculatedValueRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String CALCULATION_JSON = "{\"name\":\"Security test\",\"active\":true,\"operations\":[]}";

    @Test
    public void saveCalculation_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(
                post("/rest/test-calculation").contentType(MediaType.APPLICATION_JSON).content(CALCULATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void saveCalculation_resultsReturns403() throws Exception {
        mockMvc.perform(post("/rest/test-calculation").with(user("results").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_JSON).content(CALCULATION_JSON)).andExpect(status().isForbidden());
    }

    @Test
    public void saveCalculation_receptionReturns403() throws Exception {
        mockMvc.perform(post("/rest/test-calculation").with(user("reception").roles("RECEPTION"))
                .contentType(MediaType.APPLICATION_JSON).content(CALCULATION_JSON)).andExpect(status().isForbidden());
    }

    @Test
    public void saveCalculation_adminPassesAuthorization() throws Exception {
        mockMvc.perform(post("/rest/test-calculation").with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(CALCULATION_JSON))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void deactivateCalculation_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(post("/rest/deactivate-test-calculation/1")).andExpect(status().isUnauthorized());
    }

    @Test
    public void deactivateCalculation_nonAdminReturns403() throws Exception {
        mockMvc.perform(post("/rest/deactivate-test-calculation/1").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void deactivateCalculation_adminPassesAuthorization() throws Exception {
        mockMvc.perform(post("/rest/deactivate-test-calculation/1").with(user("admin").roles("ADMIN")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void activateCalculation_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(post("/rest/activate-test-calculation/1")).andExpect(status().isUnauthorized());
    }

    @Test
    public void activateCalculation_nonAdminReturns403() throws Exception {
        mockMvc.perform(post("/rest/activate-test-calculation/1").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void activateCalculation_adminPassesAuthorization() throws Exception {
        mockMvc.perform(post("/rest/activate-test-calculation/1").with(user("admin").roles("ADMIN")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void getCalculations_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/test-calculations")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getCalculations_nonAdminReturns403() throws Exception {
        mockMvc.perform(get("/rest/test-calculations").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getCalculations_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/test-calculations").with(user("admin").roles("ADMIN")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void getMathFunctions_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/math-functions")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getMathFunctions_nonAdminReturns403() throws Exception {
        mockMvc.perform(get("/rest/math-functions").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getMathFunctions_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/math-functions").with(user("admin").roles("ADMIN")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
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
        TypeOfSampleService typeOfSampleService() {
            return mock(TypeOfSampleService.class);
        }

        @Bean
        TestCalculationService testCalculationService() {
            return mock(TestCalculationService.class);
        }

        @Bean
        DictionaryService dictionaryService() {
            return mock(DictionaryService.class);
        }

        @Bean
        PatientService patientService() {
            return mock(PatientService.class);
        }

        @Bean
        ResultService resultService() {
            return mock(ResultService.class);
        }

        @Bean
        ResultCalculationService resultCalculationService() {
            return mock(ResultCalculationService.class);
        }

        @Bean
        TestResultComponentService testResultComponentService() {
            return mock(TestResultComponentService.class);
        }

        @Bean
        IStatusService statusService() {
            return mock(IStatusService.class);
        }

        @Bean
        SampleItemService sampleItemService() {
            return mock(SampleItemService.class);
        }

        @Bean
        RuleResultScope ruleResultScope() {
            return mock(RuleResultScope.class);
        }

        @Bean
        TestService testService() {
            return mock(TestService.class);
        }

        @Bean
        CalculatedValueRestController calculatedValueRestController() {
            return new CalculatedValueRestController();
        }
    }
}
