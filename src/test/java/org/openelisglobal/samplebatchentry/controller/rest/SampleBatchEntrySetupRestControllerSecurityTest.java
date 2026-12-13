package org.openelisglobal.samplebatchentry.controller.rest;

import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import java.util.Locale;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.program.service.ProgramSampleService;
import org.openelisglobal.project.service.ProjectService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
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
 * Security slice tests for {@link SampleBatchEntrySetupRestController}. Batch
 * sample entry setup is restricted to Reception and Global Administrator roles
 * (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { SampleBatchEntrySetupRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class SampleBatchEntrySetupRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private AutowireCapableBeanFactory previousFactory;
    private DisplayListService previousDisplayListService;
    private FormFields previousFormFields;
    private Object previousMessageUtil;

    @Before
    public void setUpStatics() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        when(mockFactory.getBean(ProgramSampleService.class)).thenReturn(mock(ProgramSampleService.class));
        when(mockFactory.getBean(SampleService.class)).thenReturn(mock(SampleService.class));
        when(mockFactory.getBean(OrganizationService.class)).thenReturn(mock(OrganizationService.class));
        when(mockFactory.getBean(DictionaryService.class)).thenReturn(mock(DictionaryService.class));
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.isPropertyValueEqual(ConfigurationProperties.Property.ORDER_PROGRAM, "true"))
                .thenReturn(false);
        when(configProps.getPropertyValue(ConfigurationProperties.Property.DEFAULT_DATE_LOCALE)).thenReturn("en_US");
        when(mockFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProps);
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);

        previousMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(any(), any(), any(), any(Locale.class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if ("date.format.formatKey".equals(key)) {
                return "MM/dd/yyyy";
            }
            if ("timestamp.format.formatKey".equals(key)) {
                return "MM/dd/yyyy HH:mm";
            }
            return "HH:mm";
        });
        MessageUtil.setMessageSource(messageSource);

        previousDisplayListService = (DisplayListService) ReflectionTestUtils.getField(DisplayListService.class,
                "instance");
        DisplayListService mockDisplayList = mock(DisplayListService.class);
        when(mockDisplayList.getList(any())).thenReturn(Collections.emptyList());
        when(mockDisplayList.getFreshList(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(DisplayListService.class, "instance", mockDisplayList);

        previousFormFields = (FormFields) ReflectionTestUtils.getField(FormFields.class, "instance");
        FormFields mockFormFields = mock(FormFields.class);
        when(mockFormFields.useField(any())).thenReturn(false);
        ReflectionTestUtils.setField(FormFields.class, "instance", mockFormFields);
    }

    @After
    public void restoreStatics() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtil);
        ReflectionTestUtils.setField(DisplayListService.class, "instance", previousDisplayListService);
        ReflectionTestUtils.setField(FormFields.class, "instance", previousFormFields);
    }

    @Test
    public void getSampleBatchEntrySetup_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/SampleBatchEntrySetup")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getSampleBatchEntrySetup_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/SampleBatchEntrySetup").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getSampleBatchEntrySetup_reportsReturns403() throws Exception {
        mockMvc.perform(get("/rest/SampleBatchEntrySetup").with(user("reports").roles("REPORTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getSampleBatchEntrySetup_receptionPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/SampleBatchEntrySetup").with(user("reception").roles("RECEPTION")))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    public void getSampleBatchEntrySetup_adminPassesAuthorization() throws Exception {
        mockMvc.perform(get("/rest/SampleBatchEntrySetup").with(user("admin").roles("ADMIN")))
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
        SiteInformationService siteInformationService() {
            return mock(SiteInformationService.class);
        }

        @Bean
        ProjectService projectService() {
            return mock(ProjectService.class);
        }

        @Bean
        LocalizationService localizationService() {
            return mock(LocalizationService.class);
        }

        @Bean
        UserModuleService userModuleService() {
            return mock(UserModuleService.class);
        }

        @Bean
        PageBuilderService pageBuilderService() {
            return mock(PageBuilderService.class);
        }

        @Bean
        SampleBatchEntrySetupRestController sampleBatchEntrySetupRestController() {
            return new SampleBatchEntrySetupRestController();
        }
    }
}
