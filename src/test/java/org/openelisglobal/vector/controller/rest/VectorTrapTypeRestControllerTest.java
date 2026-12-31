package org.openelisglobal.vector.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.vector.service.VectorTrapTypeService;
import org.openelisglobal.vector.valueholder.VectorTrapType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class VectorTrapTypeRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String BASE = "/rest/admin/vector/trap-types";

    @Autowired
    private VectorTrapTypeService vectorTrapTypeService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/vector-admin.xml");
        // AppTestConfig leaves the vector controllers out of component scanning.
        mockMvc = MockMvcBuilders.standaloneSetup(
                webApplicationContext.getAutowireCapableBeanFactory().createBean(VectorTrapTypeRestController.class))
                .build();
    }

    @After
    public void deleteTestRows() {
        jdbcTemplate.update("DELETE FROM clinlims.vector_trap_type_sample_type WHERE sample_type_id IN (800, 801)");
        jdbcTemplate.update("DELETE FROM clinlims.vector_trap_type WHERE name LIKE 'Admin test%'");
    }

    @Test
    public void createTrapType_savesNameAndSampleTypes() throws Exception {
        Integer id = create("{\"name\":\"Admin test light trap\",\"active\":true,\"sampleTypeIds\":[800,801]}");

        VectorTrapType saved = vectorTrapTypeService.get(id);
        assertEquals("Admin test light trap", saved.getName());
        assertEquals(Set.of(800L, 801L), saved.getSampleTypeIds());
    }

    @Test
    public void updateTrapType_replacesSampleTypesAndKeepsOmittedActive() throws Exception {
        Integer id = create("{\"name\":\"Admin test gravid trap\",\"active\":false,\"sampleTypeIds\":[800]}");

        mockMvc.perform(put(BASE + "/" + id).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Admin test tick drag\",\"sampleTypeIds\":[801]}")).andExpect(status().isOk());

        VectorTrapType saved = vectorTrapTypeService.get(id);
        assertEquals("Admin test tick drag", saved.getName());
        assertEquals(Set.of(801L), saved.getSampleTypeIds());
        assertFalse(saved.getActive());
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
