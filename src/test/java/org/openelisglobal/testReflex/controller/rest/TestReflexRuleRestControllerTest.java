package org.openelisglobal.testReflex.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.ServletException;
import java.sql.Timestamp;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions;
import org.openelisglobal.testreflex.controller.rest.TestReflexRuleRestController;
import org.openelisglobal.testreflex.service.ReflexRuleViolation;
import org.openelisglobal.testreflex.service.TestReflexService;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Standalone MockMvc behavior tests for {@link TestReflexRuleRestController}
 * covering save delegation, activate/deactivate status codes, and
 * {@code /rest/reflexrule-options} payload (#5585).
 */
@RunWith(MockitoJUnitRunner.class)
public class TestReflexRuleRestControllerTest {

    @Mock
    private TestReflexService reflexService;

    @Mock
    private DictionaryService dictionaryService;

    @Mock
    private TypeOfSampleService typeOfSampleService;

    @InjectMocks
    private TestReflexRuleRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void saveReflexRule_delegatesParsedRuleToServiceAndReturns200() throws Exception {
        String payload = "{\"id\":42,\"ruleName\":\"TSH Reflex\",\"overall\":\"ALL\",\"toggled\":true,"
                + "\"conditions\":[],\"actions\":[]}";

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        ArgumentCaptor<ReflexRule> captor = ArgumentCaptor.forClass(ReflexRule.class);
        verify(reflexService).saveOrUpdateReflexRule(captor.capture());
        ReflexRule saved = captor.getValue();
        assertEquals(Integer.valueOf(42), saved.getId());
        assertEquals("TSH Reflex", saved.getRuleName());
        assertEquals(ReflexRuleOptions.OverallOptions.ALL, saved.getOverall());
        assertEquals(Boolean.TRUE, saved.getToggled());
    }

    @Test
    public void saveReflexRule_answersWithTheIdTheSaveGaveANewRule() throws Exception {
        doAnswer(invocation -> {
            invocation.<ReflexRule>getArgument(0).setId(57);
            return null;
        }).when(reflexService).saveOrUpdateReflexRule(any(ReflexRule.class));

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ruleName\":\"TSH Reflex\",\"conditions\":[],\"actions\":[]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(57));
    }

    @Test
    public void saveReflexRule_refusesACopyOlderThanTheStoredRuleWith409() throws Exception {
        doThrow(new LIMSRuntimeException("Error in ReflexRuleDAOImpl update",
                new OptimisticLockException("Row was updated or deleted by another transaction"))).when(reflexService)
                .saveOrUpdateReflexRule(any(ReflexRule.class));

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":42,\"ruleName\":\" TSH Reflex \",\"conditions\":[],\"actions\":[]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"))
                .andExpect(jsonPath("$.messageArgs.name").value("TSH Reflex"));
    }

    @Test
    public void saveReflexRule_letsAnyOtherFailureThrough() {
        doThrow(new LIMSRuntimeException("Reflex condition names a component that is not on test 5"))
                .when(reflexService).saveOrUpdateReflexRule(any(ReflexRule.class));

        ServletException failure = assertThrows(ServletException.class,
                () -> mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":42,\"ruleName\":\"TSH Reflex\",\"conditions\":[],\"actions\":[]}")));
        assertTrue(failure.getCause() instanceof LIMSRuntimeException);
    }

    @Test
    public void activateReflexRule_returns200WhenUpdated() throws Exception {
        when(reflexService.activateReflexRule("11", null)).thenReturn(true);

        mockMvc.perform(post("/rest/activate-reflexrule/11")).andExpect(status().isOk());
        verify(reflexService).activateReflexRule("11", null);
    }

    @Test
    public void activateReflexRule_returns404WhenNotFound() throws Exception {
        when(reflexService.activateReflexRule("999", null)).thenReturn(false);

        mockMvc.perform(post("/rest/activate-reflexrule/999")).andExpect(status().isNotFound());
    }

    @Test
    public void activateReflexRule_returns500WhenServiceThrows() throws Exception {
        when(reflexService.activateReflexRule(any(), any())).thenThrow(new RuntimeException("db failure"));

        mockMvc.perform(post("/rest/activate-reflexrule/11")).andExpect(status().isInternalServerError());
    }

    @Test
    public void deactivateReflexRule_returns200WhenUpdated() throws Exception {
        when(reflexService.deactivateReflexRule("11", null)).thenReturn(true);

        mockMvc.perform(post("/rest/deactivate-reflexrule/11")).andExpect(status().isOk());
        verify(reflexService).deactivateReflexRule("11", null);
    }

    @Test
    public void deactivateReflexRule_returns404WhenNotFound() throws Exception {
        when(reflexService.deactivateReflexRule("999", null)).thenReturn(false);

        mockMvc.perform(post("/rest/deactivate-reflexrule/999")).andExpect(status().isNotFound());
    }

    @Test
    public void deactivateReflexRule_returns500WhenServiceThrows() throws Exception {
        when(reflexService.deactivateReflexRule(any(), any())).thenThrow(new RuntimeException("db failure"));

        mockMvc.perform(post("/rest/deactivate-reflexrule/11")).andExpect(status().isInternalServerError());
    }

    @Test
    public void saveReflexRule_refusesWith409WhatTheServiceRefusesAsChangedSinceRead() throws Exception {
        doThrow(new ReflexRuleViolation("reflex.error.changedSinceRead", Map.of("name", "TSH Reflex")))
                .when(reflexService).saveOrUpdateReflexRule(any(ReflexRule.class));

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":42,\"ruleName\":\"TSH Reflex\",\"conditions\":[],\"actions\":[]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"))
                .andExpect(jsonPath("$.messageArgs.name").value("TSH Reflex"));
    }

    @Test
    public void aSwitchHandsTheServiceTheVersionThePageRead() throws Exception {
        when(reflexService.deactivateReflexRule("11", new Timestamp(1798447626532L))).thenReturn(true);

        mockMvc.perform(post("/rest/deactivate-reflexrule/11").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lastupdated\":1798447626532}")).andExpect(status().isOk());
        verify(reflexService).deactivateReflexRule("11", new Timestamp(1798447626532L));
    }

    @Test
    public void aSwitchOfARuleChangedSinceThePageReadItIsRefusedWith409() throws Exception {
        when(reflexService.activateReflexRule("11", new Timestamp(1798447626532L)))
                .thenThrow(new ReflexRuleViolation("reflex.error.changedSinceRead", Map.of("name", "TSH Reflex")));

        mockMvc.perform(post("/rest/activate-reflexrule/11").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lastupdated\":1798447626532}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.changedSinceRead"))
                .andExpect(jsonPath("$.messageArgs.name").value("TSH Reflex"));
    }

    @Test
    public void getReflexRuleOptions_returnsOverallGeneralAndNumericOptions() throws Exception {
        mockMvc.perform(get("/rest/reflexrule-options")).andExpect(status().isOk())
                .andExpect(jsonPath("$.overallOptions.length()").value(2))
                .andExpect(jsonPath("$.overallOptions[0].value").value("ANY"))
                .andExpect(jsonPath("$.overallOptions[0].label").value("Any"))
                .andExpect(jsonPath("$.overallOptions[1].value").value("ALL"))
                .andExpect(jsonPath("$.overallOptions[1].label").value("All"))
                .andExpect(jsonPath("$.generalRelationOptions.length()").value(4))
                .andExpect(jsonPath("$.generalRelationOptions[0].value").value("EQUALS"))
                .andExpect(jsonPath("$.generalRelationOptions[0].label").value("Equals"))
                .andExpect(jsonPath("$.numericRelationOptions.length()").value(9))
                .andExpect(jsonPath("$.numericRelationOptions[0].value").value("EQUALS"))
                .andExpect(jsonPath("$.numericRelationOptions[8].value").value("BETWEEN"));
    }
}
