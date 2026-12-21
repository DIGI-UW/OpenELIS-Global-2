package org.openelisglobal.testReflex.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleOptions;
import org.openelisglobal.testreflex.controller.rest.TestReflexRuleRestController;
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
    public void activateReflexRule_returns200WhenUpdated() throws Exception {
        when(reflexService.activateReflexRule("11")).thenReturn(true);

        mockMvc.perform(post("/rest/activate-reflexrule/11")).andExpect(status().isOk());
        verify(reflexService).activateReflexRule("11");
    }

    @Test
    public void activateReflexRule_returns404WhenNotFound() throws Exception {
        when(reflexService.activateReflexRule("999")).thenReturn(false);

        mockMvc.perform(post("/rest/activate-reflexrule/999")).andExpect(status().isNotFound());
    }

    @Test
    public void activateReflexRule_returns500WhenServiceThrows() throws Exception {
        when(reflexService.activateReflexRule(any())).thenThrow(new RuntimeException("db failure"));

        mockMvc.perform(post("/rest/activate-reflexrule/11")).andExpect(status().isInternalServerError());
    }

    @Test
    public void deactivateReflexRule_returns200WhenUpdated() throws Exception {
        when(reflexService.deactivateReflexRule("11")).thenReturn(true);

        mockMvc.perform(post("/rest/deactivate-reflexrule/11")).andExpect(status().isOk());
        verify(reflexService).deactivateReflexRule("11");
    }

    @Test
    public void deactivateReflexRule_returns404WhenNotFound() throws Exception {
        when(reflexService.deactivateReflexRule("999")).thenReturn(false);

        mockMvc.perform(post("/rest/deactivate-reflexrule/999")).andExpect(status().isNotFound());
    }

    @Test
    public void deactivateReflexRule_returns500WhenServiceThrows() throws Exception {
        when(reflexService.deactivateReflexRule(any())).thenThrow(new RuntimeException("db failure"));

        mockMvc.perform(post("/rest/deactivate-reflexrule/11")).andExpect(status().isInternalServerError());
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
