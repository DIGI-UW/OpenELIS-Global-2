package org.openelisglobal.program.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import org.junit.After;
import org.junit.Test;
import org.openelisglobal.microbiology.service.MicroReportingTrackService;
import org.openelisglobal.program.service.ProgramSampleService;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.questionnaire.service.QuestionnaireStorageService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.test.service.TestSectionService;
import org.springframework.beans.factory.annotation.Autowired;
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
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Security slice tests for {@link ProgramController}. Program reads used by
 * Order Entry, Modify Order, and Admin require RECEPTION or ADMIN; program
 * administration endpoints require ADMIN (issue #3966).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { ProgramControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class ProgramControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Autowired
    private ProgramService programService;

    @Autowired
    private QuestionnaireStorageService questionnaireStorageService;

    @Autowired
    private MicroReportingTrackService microReportingTrackService;

    @After
    public void resetMocks() {
        reset(programService, questionnaireStorageService, microReportingTrackService);
    }

    private Program stubProgram(String id) {
        Program program = new Program();
        program.setId(id);
        program.setProgramName("HIV Program");
        program.setQuestionnaireUUID(UUID.randomUUID());
        when(programService.getMatch("id", id)).thenReturn(Optional.of(program));
        when(questionnaireStorageService.getQuestionnaire(program.getQuestionnaireUUID())).thenReturn(Optional.empty());
        when(microReportingTrackService.options()).thenReturn(Collections.emptyList());
        return program;
    }

    @Test
    public void getProgram_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/program/1")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getProgram_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/program/1").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getProgram_receptionReturns200() throws Exception {
        stubProgram("1");
        mockMvc.perform(get("/rest/program/1").with(user("reception").roles("RECEPTION"))).andExpect(status().isOk());
    }

    @Test
    public void getProgram_adminReturns200() throws Exception {
        stubProgram("1");
        mockMvc.perform(get("/rest/program/1").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    public void getQuestionnaire_withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/rest/program/1/questionnaire")).andExpect(status().isUnauthorized());
    }

    @Test
    public void getQuestionnaire_resultsReturns403() throws Exception {
        mockMvc.perform(get("/rest/program/1/questionnaire").with(user("results").roles("RESULTS")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void getQuestionnaire_receptionReturns200() throws Exception {
        stubProgram("1");
        mockMvc.perform(get("/rest/program/1/questionnaire").with(user("reception").roles("RECEPTION")))
                .andExpect(status().isOk());
    }

    @Test
    public void getQuestionnaire_adminReturns200() throws Exception {
        stubProgram("1");
        mockMvc.perform(get("/rest/program/1/questionnaire").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    public void listPrograms_receptionReturns403() throws Exception {
        mockMvc.perform(get("/rest/program-list").with(user("reception").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void listPrograms_adminReturns200() throws Exception {
        when(programService.getAll()).thenReturn(Collections.emptyList());
        mockMvc.perform(get("/rest/program-list").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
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
        MicroReportingTrackService microReportingTrackService() {
            return mock(MicroReportingTrackService.class);
        }

        @Bean
        QuestionnaireStorageService questionnaireStorageService() {
            return mock(QuestionnaireStorageService.class);
        }

        @Bean
        ProgramService programService() {
            return mock(ProgramService.class);
        }

        @Bean
        TestSectionService testSectionService() {
            return mock(TestSectionService.class);
        }

        @Bean
        ProgramSampleService programSampleService() {
            return mock(ProgramSampleService.class);
        }

        @Bean
        ProgramController programController() {
            return new ProgramController();
        }
    }
}
