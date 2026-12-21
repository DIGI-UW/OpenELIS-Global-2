package org.openelisglobal.testReflex.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.action.bean.ReflexRuleCondition;
import org.openelisglobal.testreflex.controller.rest.TestReflexRuleRestController;
import org.openelisglobal.testreflex.service.ReflexRuleViolation;
import org.openelisglobal.testreflex.service.TestReflexService;
import org.openelisglobal.testreflex.service.TestReflexServiceImpl;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Standalone MockMvc tests verifying structured 400 validation refusals on
 * {@code POST /rest/reflexrule} (#5641).
 */
@RunWith(MockitoJUnitRunner.class)
public class TestReflexRuleValidationRestControllerTest {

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
    public void saveReflexRule_returns400WithMessageKeyAndArgsOnViolation() throws Exception {
        doThrow(new ReflexRuleViolation(TestReflexServiceImpl.DUPLICATE_NAME, Map.of("name", "TSH Reflex")))
                .when(reflexService).validateRule(any(ReflexRule.class));

        String payload = "{\"ruleName\":\"TSH Reflex\",\"overall\":\"ALL\",\"conditions\":[],\"actions\":[]}";

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("calculation.error.duplicateName"))
                .andExpect(jsonPath("$.messageArgs.name").value("TSH Reflex"));

        verify(reflexService, never()).saveOrUpdateReflexRule(any(ReflexRule.class));
    }

    @Test
    public void saveReflexRule_returns200AndSavesWhenValid() throws Exception {
        String payload = "{\"ruleName\":\"Valid Rule\",\"overall\":\"ALL\","
                + "\"conditions\":[{\"testId\":\"10\",\"relation\":\"EQUALS\",\"value\":\"5\"}],"
                + "\"actions\":[{\"reflexTestId\":\"20\"}]}";

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        verify(reflexService).validateRule(any(ReflexRule.class));
        verify(reflexService).saveOrUpdateReflexRule(any(ReflexRule.class));
    }

    @Test
    public void saveReflexRule_deserializesBlankRelationToNullAndPassesToValidateRule() throws Exception {
        doThrow(new ReflexRuleViolation(TestReflexServiceImpl.CONDITION_INCOMPLETE, Map.of("missing", "relation")))
                .when(reflexService).validateRule(any(ReflexRule.class));

        String payload = "{\"ruleName\":\"Blank Relation\",\"overall\":\"ALL\","
                + "\"conditions\":[{\"testId\":\"10\",\"relation\":\"\",\"value\":\"5\"}],"
                + "\"actions\":[{\"reflexTestId\":\"20\"}]}";

        mockMvc.perform(post("/rest/reflexrule").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("reflex.error.conditionIncomplete"))
                .andExpect(jsonPath("$.messageArgs.missing").value("relation"));

        ArgumentCaptor<ReflexRule> captor = ArgumentCaptor.forClass(ReflexRule.class);
        verify(reflexService).validateRule(captor.capture());
        ReflexRuleCondition condition = captor.getValue().getConditions().iterator().next();
        assertEquals("10", condition.getTestId());
        assertNull(condition.getRelation());
        verify(reflexService, never()).saveOrUpdateReflexRule(any(ReflexRule.class));
    }
}
