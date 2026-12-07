package org.openelisglobal.notebook.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.apache.http.impl.client.CloseableHttpClient;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notebook.service.NoteBookSampleService;
import org.openelisglobal.notebook.service.NoteBookService;
import org.openelisglobal.notebook.valueholder.NoteBook;
import org.openelisglobal.questionnaire.service.QuestionnaireStorageService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, NoteBookRestController.class,
        NoteBookRestControllerSecurityTest.TestConfig.class })
public class NoteBookRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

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
    public void dashboardEntries() throws Exception {
        assertRoleAccess(get("/rest/notebook/dashboard/entries"), HttpStatus.OK, "RECEPTION", "RESULTS", "VALIDATION",
                "ADMIN");
    }

    @Test
    public void dashboardNotebooks() throws Exception {
        assertRoleAccess(get("/rest/notebook/dashboard/notebooks"), HttpStatus.OK, "RECEPTION", "RESULTS", "VALIDATION",
                "ADMIN");
    }

    @Test
    public void dashboardNotebookEntries() throws Exception {
        assertRoleAccess(get("/rest/notebook/dashboard/entries/1"), HttpStatus.OK, "RECEPTION", "RESULTS", "VALIDATION",
                "ADMIN");
    }

    @Test
    public void dashboardMetrics() throws Exception {
        assertRoleAccess(get("/rest/notebook/dashboard/metrics"), HttpStatus.OK, "RECEPTION", "RESULTS", "VALIDATION",
                "ADMIN");
    }

    @Test
    public void view() throws Exception {
        assertRoleAccess(get("/rest/notebook/view/1"), HttpStatus.OK, "RECEPTION", "RESULTS", "ADMIN");
    }

    @Test
    public void update() throws Exception {
        assertRoleAccess(post("/rest/notebook/update/1").contentType(MediaType.APPLICATION_JSON).content("{}"),
                HttpStatus.OK, "RESULTS", "ADMIN");
    }

    @Test
    public void updateStatus() throws Exception {
        assertRoleAccess(post("/rest/notebook/updatestatus/1").param("status", "DRAFT"), HttpStatus.OK, "RESULTS",
                "ADMIN");
    }

    @Test
    public void create() throws Exception {
        assertRoleAccess(post("/rest/notebook/create").contentType(MediaType.APPLICATION_JSON).content("{}"),
                HttpStatus.OK, "RESULTS", "ADMIN");
    }

    @Test
    public void searchSamples() throws Exception {
        assertRoleAccess(get("/rest/notebook/samples").param("accession", "ACC1"), HttpStatus.OK, "RESULTS", "ADMIN");
    }

    @Test
    public void notebookSamples() throws Exception {
        assertRoleAccess(get("/rest/notebook/notebooksamples").param("noteBookId", "1"), HttpStatus.OK, "RESULTS",
                "ADMIN");
    }

    @Test
    public void auditTrail() throws Exception {
        assertRoleAccess(get("/rest/notebook/auditTrail").param("notebookId", "1"), HttpStatus.OK, "RESULTS", "ADMIN");
    }

    @Test
    public void list() throws Exception {
        assertRoleAccess(get("/rest/notebook/list"), HttpStatus.OK, "RECEPTION", "ADMIN");
    }

    @Test
    public void questionnaires() throws Exception {
        assertRoleAccess(get("/rest/notebook/questionnaires"), HttpStatus.OK, "RESULTS", "ADMIN");
    }

    @Configuration
    static class TestConfig {
        @Bean
        NoteBookService noteBookService() {
            NoteBookService service = mock(NoteBookService.class);
            NoteBook entry = new NoteBook();
            entry.setId(1);
            when(service.createWithFormValues(any())).thenReturn(entry);
            return service;
        }

        @Bean
        NoteBookSampleService noteBookSampleService() {
            return mock(NoteBookSampleService.class);
        }

        @Bean
        FhirConfig fhirConfig() {
            return mock(FhirConfig.class);
        }

        @Bean
        QuestionnaireStorageService questionnaireStorageService() {
            return mock(QuestionnaireStorageService.class);
        }

        @Bean
        CloseableHttpClient localFhirHttpClient() {
            return mock(CloseableHttpClient.class);
        }
    }
}
