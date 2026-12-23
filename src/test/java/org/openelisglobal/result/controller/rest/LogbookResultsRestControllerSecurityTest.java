package org.openelisglobal.result.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.paging.PagingProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.eqa.service.EQACycleSubmissionService;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.service.HeaderNotificationService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.referral.service.ReferralTypeService;
import org.openelisglobal.result.action.util.ResultsLoadUtility;
import org.openelisglobal.result.service.LogbookResultsPersistService;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.resultrun.service.ResultRunService;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.openelisglobal.userrole.service.UserRoleService;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, LogbookResultsRestController.class,
        LogbookResultsRestControllerSecurityTest.TestConfig.class })
public class LogbookResultsRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private Object previousFactory;
    private Object previousMessageUtil;

    @Before
    public void setUpSpringContext() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(any(String.class), any(), any(), any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return key != null && key.startsWith("date.format") ? "dd/MM/yyyy" : inv.getArgument(2);
        });
        MessageUtil.setMessageSource(messageSource);

        AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(any(org.openelisglobal.common.util.ConfigurationProperties.Property.class)))
                .thenReturn("");
        when(configProps.getPropertyValueUpperCase(any())).thenReturn("");
        when(configProps.getPropertyValueLowerCase(any())).thenReturn("false");
        when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProps);
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);

        ResultsLoadUtility loadUtility = mock(ResultsLoadUtility.class);
        when(loadUtility.inventoryNeeded()).thenReturn(false);

        PagingProperties pagingProperties = mock(PagingProperties.class);
        when(pagingProperties.getResultsPageSize()).thenReturn(20);

        when(beanFactory.getBean(ResultsLoadUtility.class)).thenReturn(loadUtility);
        when(beanFactory.getBean(PagingProperties.class)).thenReturn(pagingProperties);
    }

    @After
    public void restoreSpringContext() {
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtil);
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Parameterized.Parameters(name = "{0}")
    public static List<String> principals() {
        return List.of("anonymous", "no roles", "ADMIN", "REPORTS", "RECEPTION", "RESULTS", "VALIDATION", "PATHOLOGIST",
                "CYTOPATHOLOGIST");
    }

    @Parameterized.Parameter
    public String principal;

    private void assertRoleAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus,
            String... allowedRoles) throws Exception {
        assertAccess(request, handlerStatus, List.of(allowedRoles).contains(principal));
    }

    private void assertAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus, boolean allowed)
            throws Exception {
        if ("anonymous".equals(principal)) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
            return;
        }
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        String[] roles = "no roles".equals(principal) ? new String[0] : new String[] { principal };
        mockMvc.perform(
                request.with(user("staff").roles(roles)).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData))
                .andExpect(status().is(allowed ? handlerStatus.value() : HttpStatus.FORBIDDEN.value()));
    }

    @Test
    public void showRestLogbookResults() throws Exception {
        assertRoleAccess(get("/rest/LogbookResults"), HttpStatus.OK, "RESULTS", "PATHOLOGIST", "ADMIN");
    }

    @Test
    public void showReactLogbookResultsUpdate() throws Exception {
        assertRoleAccess(
                post("/rest/LogbookResults").contentType(MediaType.APPLICATION_JSON).content("{\"testResult\":[]}"),
                HttpStatus.BAD_REQUEST, "RESULTS", "PATHOLOGIST", "ADMIN");
    }

    @Configuration
    static class TestConfig {
        @Bean
        ReferralTypeService referralTypeService() {
            return mock(ReferralTypeService.class);
        }

        @Bean
        ResultEntryAcknowledgementService acknowledgementService() {
            return mock(ResultEntryAcknowledgementService.class);
        }

        @Bean
        TestSectionService testSectionService() {
            return mock(TestSectionService.class);
        }

        @Bean
        LogbookResultsPersistService logbookPersistService() {
            return mock(LogbookResultsPersistService.class);
        }

        @Bean
        EQACycleSubmissionService cycleSubmissionService() {
            return mock(EQACycleSubmissionService.class);
        }

        @Bean
        SampleEQAService sampleEQAService() {
            return mock(SampleEQAService.class);
        }

        @Bean
        AnalysisService analysisService() {
            return mock(AnalysisService.class);
        }

        @Bean
        ResultRunService resultRunService() {
            return mock(ResultRunService.class);
        }

        @Bean
        RunQcService runQcService() {
            return mock(RunQcService.class);
        }

        @Bean
        AnalysisAnchorService analysisAnchorService() {
            return mock(AnalysisAnchorService.class);
        }

        @Bean
        FhirTransformService fhirTransformService() {
            return mock(FhirTransformService.class);
        }

        @Bean
        UserService userService() {
            return mock(UserService.class);
        }

        @Bean
        SampleService sampleService() {
            return mock(SampleService.class);
        }

        @Bean
        PatientService patientService() {
            return mock(PatientService.class);
        }

        @Bean
        SearchResultsService searchService() {
            return mock(SearchResultsService.class);
        }

        @Bean
        SampleItemService sampleItemService() {
            return mock(SampleItemService.class);
        }

        @Bean
        UserRoleService userRoleService() {
            return mock(UserRoleService.class);
        }

        @Bean
        SampleHumanService sampleHumanService() {
            return mock(SampleHumanService.class);
        }

        @Bean
        NotificationDAO notificationDAO() {
            return mock(NotificationDAO.class);
        }

        @Bean
        SystemUserService systemUserService() {
            return mock(SystemUserService.class);
        }

        @Bean
        HeaderNotificationService headerNotificationService() {
            return mock(HeaderNotificationService.class);
        }

        @Bean
        TestAlertEvaluationService testAlertEvaluationService() {
            return mock(TestAlertEvaluationService.class);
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
        ResultSelfValidationPolicy resultSelfValidationPolicy() {
            return mock(ResultSelfValidationPolicy.class);
        }
    }
}
