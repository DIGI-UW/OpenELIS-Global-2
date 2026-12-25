package org.openelisglobal.program.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.config.ControllerSetup;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.program.controller.pathology.PathologyController;
import org.openelisglobal.program.controller.pathology.PathologySampleForm;
import org.openelisglobal.program.service.PathologyDisplayService;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.service.ProgramSampleLabUnitScope;
import org.openelisglobal.sample.service.SampleLabUnitScopeService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * A case save the service refuses (here a technician without the Results role
 * on the case's lab unit) answers 400 with the reason, even with the
 * application's global handler present, which answers any other runtime error
 * with a 500.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { ProgramCaseExceptionHandlerTest.TestConfig.class })
public class ProgramCaseExceptionHandlerTest extends SecuritySliceMockMvcTest {

    @Autowired
    private PathologySampleService pathologySampleService;

    @Before
    public void resetMocks() {
        reset(pathologySampleService);
    }

    /** The signed-in user's OpenELIS session data, as a real request carries it. */
    private static UserSessionData signedIn() {
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        return usd;
    }

    @Test
    public void aRefusedTechnicianIsABadRequestWithTheReason() throws Exception {
        doThrow(new IllegalArgumentException("The technician must have the Results role for Pathology"))
                .when(pathologySampleService).updateWithFormValues(eq(5), isA(PathologySampleForm.class));

        MvcResult result = mockMvc
                .perform(post("/rest/pathology/caseView/5").with(user("u").roles("ADMIN")).with(csrf())
                        .requestAttr(IActionConstants.USER_SESSION_DATA, signedIn())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"assignedTechnicianId\":\"99\"}"))
                .andReturn();

        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentAsString(),
                result.getResponse().getContentAsString().contains("Results role for Pathology"));
    }

    @Test
    public void otherFailuresStayServerErrors() throws Exception {
        doThrow(new IllegalStateException("database down")).when(pathologySampleService).updateWithFormValues(eq(6),
                isA(PathologySampleForm.class));

        MvcResult result = mockMvc.perform(post("/rest/pathology/caseView/6").with(user("u").roles("ADMIN"))
                .with(csrf()).requestAttr(IActionConstants.USER_SESSION_DATA, signedIn())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();

        assertEquals(500, result.getResponse().getStatus());
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults());
            return http.build();
        }

        @Bean
        PathologySampleService pathologySampleService() {
            return mock(PathologySampleService.class);
        }

        @Bean
        PathologyDisplayService pathologyDisplayService() {
            return mock(PathologyDisplayService.class);
        }

        @Bean
        SystemUserService systemUserService() {
            return mock(SystemUserService.class);
        }

        // PathologyController's visibility check (added since this test was
        // written, by #4757's lab-unit order scope); not stubbed, so it no-ops
        // and every case stays visible, which is all these two tests need.
        // ProgramSampleLabUnitScope is a concrete @Service, not an interface, so
        // its Mockito mock is still a subclass carrying its own @Autowired
        // field; Spring's bean post-processing tries to satisfy that field on
        // every bean, mocked or not, so sampleLabUnitScopeService needs a
        // candidate bean too, even though nothing here calls it.
        @Bean
        SampleLabUnitScopeService sampleLabUnitScopeService() {
            return mock(SampleLabUnitScopeService.class);
        }

        @Bean
        ProgramSampleLabUnitScope programSampleLabUnitScope() {
            return mock(ProgramSampleLabUnitScope.class);
        }

        @Bean
        PathologyController pathologyController() {
            return new PathologyController();
        }

        // the application's global handler (500 for any runtime error) and ours
        @Bean
        ControllerSetup controllerSetup() {
            return new ControllerSetup();
        }

        @Bean
        ProgramCaseExceptionHandler programCaseExceptionHandler() {
            return new ProgramCaseExceptionHandler();
        }
    }
}
