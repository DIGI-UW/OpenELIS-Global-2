package org.openelisglobal.sample.controller;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * OGC-1738: the TB page lists a method's tests from
 * {@code MicrobiologyTb/panel_test}. A lookup that cannot answer says why, so
 * the page can tell the user, instead of an empty 200 the page cannot read.
 */
public class SampleTbPanelTestLookupTest extends BaseWebContextSensitiveTest {

    @Autowired
    private AutowireCapableBeanFactory beanFactory;

    private SampleTbEntryController controller;
    private MockMvc mvc;

    @Before
    public void buildController() {
        controller = beanFactory.createBean(SampleTbEntryController.class);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void aMethodThatIsNotAnIdIsRefusedWithAMessageAndNothingIsLookedUp() throws Exception {
        TestService tests = mock(TestService.class);
        ReflectionTestUtils.setField(controller, "testService", tests);

        for (String method : new String[] { "abc", "", "4,x" }) {
            MvcResult result = mvc.perform(get("/MicrobiologyTb/panel_test").param("method", method))
                    .andExpect(status().isBadRequest()).andReturn();
            assertEquals("method '" + method + "'", MessageUtil.getMessage("sample.tb.panelTest.invalidMethod"),
                    errorOf(result));
        }
        verify(tests, never()).getTbTestByMethod(anyString());
    }

    @Test
    public void aLookupThatFailsTellsThePageTheTestsCouldNotBeLoaded() throws Exception {
        TestService tests = mock(TestService.class);
        when(tests.getTbTestByMethod("4"))
                .thenThrow(new LIMSRuntimeException("relation tb_method_test does not exist"));
        ReflectionTestUtils.setField(controller, "testService", tests);

        MvcResult result = mvc.perform(get("/MicrobiologyTb/panel_test").param("method", "4"))
                .andExpect(status().isInternalServerError()).andReturn();

        assertEquals(MessageUtil.getMessage("sample.tb.panelTest.unavailable"), errorOf(result));
    }

    @Test
    public void validMethodIdsListTheirTestsAndOnlyTheMethodsPanels() throws Exception {
        org.openelisglobal.test.valueholder.Test smear = mock(org.openelisglobal.test.valueholder.Test.class);
        when(smear.getId()).thenReturn("12");
        when(smear.getLocalizedName()).thenReturn("Smear microscopy");
        Panel methodPanel = panel("7", "TB smear panel");
        Panel otherPanel = panel("8", "Unrelated panel");
        TestService tests = mock(TestService.class);
        when(tests.getTbTestByMethod("4,5")).thenReturn(List.of(smear));
        when(tests.getTbPanelsByMethod("4,5")).thenReturn(List.of(methodPanel));
        PanelItemService panelItems = mock(PanelItemService.class);
        when(panelItems.getPanelItemByTestId("12")).thenReturn(List.of(item(methodPanel), item(otherPanel)));
        ReflectionTestUtils.setField(controller, "testService", tests);
        ReflectionTestUtils.setField(controller, "panelItemService", panelItems);

        MvcResult result = mvc.perform(get("/MicrobiologyTb/panel_test").param("method", "4,5"))
                .andExpect(status().isOk()).andReturn();

        Map<?, ?> body = new ObjectMapper().readValue(result.getResponse().getContentAsString(), Map.class);
        assertEquals(null, body.get("error"));
        assertEquals(List.of(Map.of("id", "12", "name", "Smear microscopy")), body.get("tests"));
        assertEquals(List.of(Map.of("id", "7", "name", "TB smear panel", "test_ids", "12")), body.get("panels"));
    }

    private static Panel panel(String id, String name) {
        Panel panel = mock(Panel.class);
        when(panel.getId()).thenReturn(id);
        when(panel.getLocalizedName()).thenReturn(name);
        return panel;
    }

    private static PanelItem item(Panel panel) {
        PanelItem item = new PanelItem();
        item.setPanel(panel);
        return item;
    }

    private static String errorOf(MvcResult result) throws Exception {
        Map<?, ?> body = new ObjectMapper().readValue(result.getResponse().getContentAsString(), Map.class);
        return (String) body.get("error");
    }
}
