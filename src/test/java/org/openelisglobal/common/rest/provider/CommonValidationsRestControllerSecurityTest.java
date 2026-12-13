package org.openelisglobal.common.rest.provider;

import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory;
import org.openelisglobal.common.provider.validation.IAccessionNumberGenerator;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.project.service.ProjectService;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Security slice tests for {@link CommonValidationsRestController}. Order
 * entry, patient management, and admin lab number/provider setup use these
 * validation endpoints, requiring RECEPTION or ADMIN (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { CommonValidationsRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class CommonValidationsRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private AutowireCapableBeanFactory previousFactory;

    @Before
    public void setUpSpringContext() throws Exception {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);

        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(ConfigurationProperties.Property.PHONE_FORMAT)).thenReturn("ddd-dddd");
        when(configProps.isPropertyValueEqual(ConfigurationProperties.Property.VALIDATE_PHONE_FORMAT, "false"))
                .thenReturn(true);

        AccessionNumberValidatorFactory validatorFactory = mock(AccessionNumberValidatorFactory.class);
        IAccessionNumberValidator validator = mock(IAccessionNumberValidator.class);
        when(validator.validFormat(any(), any(Boolean.class)))
                .thenReturn(IAccessionNumberValidator.ValidationResults.SUCCESS);
        IAccessionNumberGenerator generator = mock(IAccessionNumberGenerator.class);
        when(generator.getNextAvailableAccessionNumber(any(), any(Boolean.class))).thenReturn("2600001");
        when(validatorFactory.getValidator(any())).thenReturn(validator);
        when(validatorFactory.getGenerator(any())).thenReturn(generator);

        when(mockFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProps);
        when(mockFactory.getBean(AccessionNumberValidatorFactory.class)).thenReturn(validatorFactory);
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);
    }

    @After
    public void restoreSpringContext() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Test
    public void subjectNumberValidation_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/subjectNumberValidationProvider")).andExpect(status().isUnauthorized());
    }

    @Test
    public void subjectNumberValidation_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/subjectNumberValidationProvider").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void subjectNumberValidation_reportsReturns403() throws Exception {
        mockMvc.perform(get("/rest/subjectNumberValidationProvider").with(user("reports").roles("REPORTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void subjectNumberValidation_receptionPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/subjectNumberValidationProvider").with(user("reception").roles("RECEPTION")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void subjectNumberValidation_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/subjectNumberValidationProvider").with(user("admin").roles("ADMIN")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void phoneNumberValidation_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/PhoneNumberValidationProvider").param("value", "555-1234"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void phoneNumberValidation_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/PhoneNumberValidationProvider").param("value", "555-1234")
                .with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void phoneNumberValidation_receptionPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/PhoneNumberValidationProvider").param("value", "555-1234")
                .with(user("reception").roles("RECEPTION")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void accessionNumberValidation_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/SampleEntryAccessionNumberValidation").param("ignoreYear", "true")
                .param("ignoreUsage", "true").with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void accessionNumberValidation_receptionPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/SampleEntryAccessionNumberValidation").param("ignoreYear", "true")
                .param("ignoreUsage", "true").with(user("reception").roles("RECEPTION")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void generateScanProvider_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/SampleEntryGenerateScanProvider").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void generateScanProvider_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/SampleEntryGenerateScanProvider").with(user("admin").roles("ADMIN")))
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
        ProjectService projectService() {
            return mock(ProjectService.class);
        }

        @Bean
        SearchResultsService searchResultsService() {
            return mock(SearchResultsService.class);
        }

        @Bean
        CommonValidationsRestController commonValidationsRestController() {
            return new CommonValidationsRestController();
        }
    }
}
