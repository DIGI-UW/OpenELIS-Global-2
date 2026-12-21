package org.openelisglobal.resultvalidation.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.audittrail.dao.HistoryDAO;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.paging.PagingProperties;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.esig.service.ElectronicSignatureService;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.qc.service.QcHoldService;
import org.openelisglobal.referencetables.service.ReferenceTablesService;
import org.openelisglobal.referencetables.valueholder.ReferenceTables;
import org.openelisglobal.reports.service.DocumentTrackService;
import org.openelisglobal.reports.service.DocumentTypeService;
import org.openelisglobal.reports.valueholder.DocumentType;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.resultvalidation.service.ResultSelfValidationPolicy;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.resultvalidation.util.ResultsValidationUtility;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.openelisglobal.validationpolicy.service.AnalysisReviewService;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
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
@ContextConfiguration(classes = { SliceSecurityConfig.class, AccessionValidationRestController.class,
        AccessionValidationRestControllerSecurityTest.TestConfig.class })
public class AccessionValidationRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private Object previousFactory;
    private Object previousDisplayListService;

    @Before
    public void setUpSpringContext() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousDisplayListService = ReflectionTestUtils.getField(DisplayListService.class, "instance");

        AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(any(Property.class))).thenReturn("");
        when(configProps.getPropertyValueUpperCase(any())).thenReturn("");
        when(configProps.getPropertyValueLowerCase(any())).thenReturn("false");
        when(configProps.isPropertyValueEqual(Property.ALLOW_BULK_RELEASE_CLEAR, "true")).thenReturn(true);
        when(configProps.isPropertyValueEqual(Property.allowResultRejection, "true")).thenReturn(true);
        when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProps);
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);

        ResultsValidationUtility validationUtility = mock(ResultsValidationUtility.class);
        ResultSelfValidationPolicy selfValidationPolicy = mock(ResultSelfValidationPolicy.class);
        PagingProperties pagingProperties = mock(PagingProperties.class);
        when(pagingProperties.getValidationPageSize()).thenReturn(20);

        DisplayListService displayListService = mock(DisplayListService.class);
        when(displayListService.getList(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(DisplayListService.class, "instance", displayListService);

        when(beanFactory.getBean(ResultsValidationUtility.class)).thenReturn(validationUtility);
        when(beanFactory.getBean(ResultSelfValidationPolicy.class)).thenReturn(selfValidationPolicy);
        when(beanFactory.getBean(PagingProperties.class)).thenReturn(pagingProperties);
    }

    @After
    public void restoreSpringContext() {
        ReflectionTestUtils.setField(DisplayListService.class, "instance", previousDisplayListService);
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Parameterized.Parameters(name = "{0}")
    public static List<String> principals() {
        return List.of("anonymous", "no roles", "ADMIN", "REPORTS", "RECEPTION", "RESULTS", "VALIDATION");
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
    public void showAccessionValidationRange() throws Exception {
        assertRoleAccess(get("/rest/AccessionValidation"), HttpStatus.OK, "VALIDATION", "ADMIN");
    }

    @Test
    public void showAccessionValidationRangeSave() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"resultList\":[]}"), HttpStatus.BAD_REQUEST, "VALIDATION", "ADMIN");
    }

    @Test
    public void acknowledgeQcFailures() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/qc-acknowledgment").contentType(MediaType.APPLICATION_JSON)
                .content("{\"accessionNumber\":\"\"}"), HttpStatus.BAD_REQUEST, "VALIDATION", "ADMIN");
    }

    @Test
    public void releaseAnalysis() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/analysis/1/release").contentType(MediaType.APPLICATION_JSON)
                .content("{}"), HttpStatus.NOT_FOUND, "VALIDATION", "ADMIN");
    }

    @Test
    public void modifyAnalysisResult() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/analysis/1/modify").contentType(MediaType.APPLICATION_JSON)
                .content("{}"), HttpStatus.NOT_FOUND, "VALIDATION", "ADMIN");
    }

    @Test
    public void releaseAllClear() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/release-clear").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[]}"), HttpStatus.BAD_REQUEST, "VALIDATION", "ADMIN");
    }

    @Test
    public void signAllClear() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/sign-clear").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[]}"), HttpStatus.CONFLICT, "VALIDATION", "ADMIN");
    }

    @Test
    public void sendForRetest() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/analysis/1/retest").contentType(MediaType.APPLICATION_JSON)
                .content("{}"), HttpStatus.NOT_FOUND, "VALIDATION", "ADMIN");
    }

    @Test
    public void rejectWithNonConformity() throws Exception {
        assertRoleAccess(post("/rest/AccessionValidation/analysis/1/reject").contentType(MediaType.APPLICATION_JSON)
                .content("{}"), HttpStatus.NOT_FOUND, "VALIDATION", "ADMIN");
    }

    @Test
    public void autoValidatedForAccession() throws Exception {
        assertRoleAccess(get("/rest/AccessionValidation/auto-validated").param("accessionNumber", ""),
                HttpStatus.NOT_FOUND, "VALIDATION", "ADMIN");
    }

    @Configuration
    static class TestConfig {
        @Bean
        AnalysisService analysisService() {
            return mock(AnalysisService.class);
        }

        @Bean
        TestResultService testResultService() {
            return mock(TestResultService.class);
        }

        @Bean
        SampleHumanService sampleHumanService() {
            return mock(SampleHumanService.class);
        }

        @Bean
        DocumentTrackService documentTrackService() {
            return mock(DocumentTrackService.class);
        }

        @Bean
        TestSectionService testSectionService() {
            return mock(TestSectionService.class);
        }

        @Bean
        SystemUserService systemUserService() {
            return mock(SystemUserService.class);
        }

        @Bean
        ReferenceTablesService referenceTablesService() {
            ReferenceTablesService service = mock(ReferenceTablesService.class);
            ReferenceTables rt = new ReferenceTables();
            rt.setId("1");
            when(service.getReferenceTableByName("RESULT")).thenReturn(rt);
            return service;
        }

        @Bean
        DocumentTypeService documentTypeService() {
            DocumentTypeService service = mock(DocumentTypeService.class);
            DocumentType dt = new DocumentType();
            dt.setId("2");
            when(service.getDocumentTypeByName("resultExport")).thenReturn(dt);
            return service;
        }

        @Bean
        ResultValidationService resultValidationService() {
            return mock(ResultValidationService.class);
        }

        @Bean
        NoteService noteService() {
            return mock(NoteService.class);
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
        RoleService roleService() {
            RoleService service = mock(RoleService.class);
            Role role = new Role();
            role.setId("1");
            when(service.getRoleByName(anyString())).thenReturn(role);
            return service;
        }

        @Bean
        SearchResultsService searchService() {
            return mock(SearchResultsService.class);
        }

        @Bean
        QcHoldService qcHoldService() {
            return mock(QcHoldService.class);
        }

        @Bean
        ResultEntryAcknowledgementService acknowledgementService() {
            return mock(ResultEntryAcknowledgementService.class);
        }

        @Bean
        SampleService sampleService() {
            return mock(SampleService.class);
        }

        @Bean
        HistoryDAO historyDAO() {
            return mock(HistoryDAO.class);
        }

        @Bean
        AnalysisReviewService analysisReviewService() {
            AnalysisReviewService service = mock(AnalysisReviewService.class);
            when(service.isEnabled()).thenReturn(false);
            return service;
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
        ElectronicSignatureService electronicSignatureService() {
            return mock(ElectronicSignatureService.class);
        }
    }
}
