package org.openelisglobal.program.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.program.controller.cytology.CytologyController;
import org.openelisglobal.program.controller.immunohistochemistry.ImmunohistochemistryController;
import org.openelisglobal.program.controller.pathology.PathologyController;
import org.openelisglobal.program.controller.pathology.PathologyDictionaryRestController;
import org.openelisglobal.program.controller.pathology.PathologyRequestRestController;
import org.openelisglobal.program.controller.pathology.PathologySlideWorkRestController;
import org.openelisglobal.program.controller.pathology.PathologyStageRestController;
import org.openelisglobal.program.service.ImmunohistochemistryDisplayService;
import org.openelisglobal.program.service.ImmunohistochemistrySampleService;
import org.openelisglobal.program.service.PathologyConclusionSearchService;
import org.openelisglobal.program.service.PathologyDisplayService;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.service.PriorResultsService;
import org.openelisglobal.program.service.ProgramSampleLabUnitScope;
import org.openelisglobal.program.service.cytology.CytologyDisplayService;
import org.openelisglobal.program.service.cytology.CytologySampleService;
import org.openelisglobal.sample.service.SampleLabUnitScopeService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Who may work on pathology, immunohistochemistry and cytology cases: the bench
 * (Results), the specialist who signs the case out, and an administrator. Every
 * endpoint the controllers map is asked for, so one added later is held to the
 * same rule.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, ProgramCaseRolesSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class ProgramCaseRolesSecurityTest extends SecuritySliceMockMvcTest {

    private static final Set<String> SPECIALIST_ONLY = Set.of("POST /rest/pathology/assignPathologist",
            "POST /rest/immunohistochemistry/assignPathologist", "POST /rest/cytology/assignCytoPathologist");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Test
    public void otherLabRoles_areRefusedOnEveryEndpoint() throws Exception {
        for (String role : new String[] { "RECEPTION", "VALIDATION", "REPORTS" }) {
            for (String endpoint : endpoints()) {
                assertEquals(role + " on " + endpoint, 403, statusFor(endpoint, role));
            }
        }
    }

    @Test
    public void theBench_worksOnEveryCaseButDoesNotTakeTheSpecialistsPlace() throws Exception {
        for (String endpoint : endpoints()) {
            if (SPECIALIST_ONLY.contains(endpoint)) {
                assertEquals("RESULTS on " + endpoint, 403, statusFor(endpoint, "RESULTS"));
            } else {
                assertNotEquals("RESULTS on " + endpoint, 403, statusFor(endpoint, "RESULTS"));
            }
        }
    }

    @Test
    public void eachSpecialist_worksOnlyOnTheirOwnCases() throws Exception {
        for (String endpoint : endpoints()) {
            boolean cytology = endpoint.contains("/rest/cytology/");
            assertEquals("PATHOLOGIST on " + endpoint, cytology, statusFor(endpoint, "PATHOLOGIST") == 403);
            assertEquals("CYTOPATHOLOGIST on " + endpoint, !cytology, statusFor(endpoint, "CYTOPATHOLOGIST") == 403);
        }
    }

    @Test
    public void anAdministrator_isNotRefused() throws Exception {
        for (String endpoint : endpoints()) {
            assertNotEquals("ADMIN on " + endpoint, 403, statusFor(endpoint, "ADMIN"));
        }
    }

    /** "METHOD path" of every endpoint the controllers under test map. */
    private Set<String> endpoints() {
        Set<String> endpoints = new TreeSet<>();
        for (RequestMappingInfo mapping : mappings.getHandlerMethods().keySet()) {
            for (String path : mapping.getPatternValues()) {
                mapping.getMethodsCondition().getMethods().forEach(method -> endpoints.add(method + " " + path));
            }
        }
        Set<String> benches = endpoints.stream().map(endpoint -> endpoint.split("/")[2]).collect(Collectors.toSet());
        assertEquals(Set.of("pathology", "immunohistochemistry", "cytology"), benches);
        return endpoints;
    }

    /**
     * The services are mocks, so an admitted request may still fail on what they
     * answer; only the refusal is of interest.
     */
    private int statusFor(String endpoint, String role) throws Exception {
        String[] parts = endpoint.split(" ");
        UserSessionData session = new UserSessionData();
        session.setSytemUserId(1);
        return mockMvc
                .perform(request(HttpMethod.valueOf(parts[0]), parts[1].replaceAll("\\{\\w+}", "7"))
                        .param("pathologySampleId", "7").param("immunohistochemistrySampleId", "7")
                        .param("cytologySampleId", "7").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(user("someone").roles(role)).sessionAttr(IActionConstants.USER_SESSION_DATA, session))
                .andReturn().getResponse().getStatus();
    }

    @Configuration
    @Import({ PathologyController.class, PathologyRequestRestController.class, PathologySlideWorkRestController.class,
            PathologyStageRestController.class, PathologyDictionaryRestController.class,
            ImmunohistochemistryController.class, CytologyController.class, PriorResultsRestController.class })
    static class TestConfig {

        @Bean
        PathologySampleService pathologySampleService() {
            return mock(PathologySampleService.class);
        }

        @Bean
        PathologyDisplayService pathologyDisplayService() {
            return mock(PathologyDisplayService.class);
        }

        @Bean
        PathologyConclusionSearchService pathologyConclusionSearchService() {
            return mock(PathologyConclusionSearchService.class);
        }

        @Bean
        ImmunohistochemistrySampleService immunohistochemistrySampleService() {
            return mock(ImmunohistochemistrySampleService.class);
        }

        @Bean
        ImmunohistochemistryDisplayService immunohistochemistryDisplayService() {
            return mock(ImmunohistochemistryDisplayService.class);
        }

        @Bean
        CytologySampleService cytologySampleService() {
            return mock(CytologySampleService.class);
        }

        @Bean
        CytologyDisplayService cytologyDisplayService() {
            return mock(CytologyDisplayService.class);
        }

        @Bean
        PriorResultsService priorResultsService() {
            return mock(PriorResultsService.class);
        }

        @Bean
        SystemUserService systemUserService() {
            return mock(SystemUserService.class);
        }

        @Bean
        ProgramSampleLabUnitScope programSampleLabUnitScope() {
            return mock(ProgramSampleLabUnitScope.class);
        }

        /** Spring injects the scope's own field on the mock it is handed. */
        @Bean
        SampleLabUnitScopeService sampleLabUnitScopeService() {
            return mock(SampleLabUnitScopeService.class);
        }
    }
}
