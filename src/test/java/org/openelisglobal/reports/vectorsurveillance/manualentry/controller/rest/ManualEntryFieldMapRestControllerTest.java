package org.openelisglobal.reports.vectorsurveillance.manualentry.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.reports.vectorsurveillance.manualentry.service.ManualEntryFieldMapService;
import org.openelisglobal.reports.vectorsurveillance.manualentry.valueholder.ManualEntryFieldMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class ManualEntryFieldMapRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String BASE = "/rest/admin/vector/manual-entry-fields";

    // Liquibase seeds this table, so the test only removes its own rows.
    private static final String KEY_PREFIX = "ADMIN_TEST_";

    @Autowired
    private ManualEntryFieldMapService fieldMapService;

    @Before
    public void setUp() {
        deleteTestRows();
        mockMvc = MockMvcBuilders.standaloneSetup(webApplicationContext.getAutowireCapableBeanFactory()
                .createBean(ManualEntryFieldMapRestController.class)).build();
    }

    @After
    public void deleteTestRows() {
        jdbcTemplate.update("DELETE FROM clinlims.manual_entry_field_map WHERE metric_key LIKE ?", KEY_PREFIX + "%");
    }

    @Test
    public void createFields_savesThemAndListsThemInFieldOrder() throws Exception {
        // Saved in the reverse of field order, which neither the id nor the key
        // follows.
        Integer second = create("{\"metricKey\":\"ADMIN_TEST_A\",\"fieldOrder\":902,\"label\":\"Second\"}");
        create("{\"metricKey\":\"ADMIN_TEST_B\",\"fieldOrder\":901,\"label\":\"First\"}");

        ManualEntryFieldMap saved = fieldMapService.get(second);
        assertEquals("Second", saved.getLabel());
        assertEquals(Boolean.TRUE, saved.getVisible());

        String list = mockMvc.perform(get(BASE)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        List<String> keys = JsonPath.read(list, "$[*].metricKey");
        assertEquals(List.of("ADMIN_TEST_B", "ADMIN_TEST_A"),
                keys.stream().filter(key -> key.startsWith(KEY_PREFIX)).toList());
    }

    @Test
    public void updateField_savesChangesAndClearsOmittedPortalTag() throws Exception {
        Integer id = create(
                "{\"metricKey\":\"ADMIN_TEST_C\",\"fieldOrder\":903,\"label\":\"Before\",\"portalTag\":\"TAG\"}");

        mockMvc.perform(put(BASE + "/" + id).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fieldOrder\":904,\"label\":\"After\",\"visible\":false}")).andExpect(status().isOk());

        ManualEntryFieldMap saved = fieldMapService.get(id);
        assertEquals("ADMIN_TEST_C", saved.getMetricKey());
        assertEquals(Integer.valueOf(904), saved.getFieldOrder());
        assertEquals("After", saved.getLabel());
        assertEquals(Boolean.FALSE, saved.getVisible());
        assertNull(saved.getPortalTag());
    }

    private Integer create(String body) throws Exception {
        String response = mockMvc
                .perform(post(BASE).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private static UserSessionData sessionData() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        return sessionData;
    }
}
