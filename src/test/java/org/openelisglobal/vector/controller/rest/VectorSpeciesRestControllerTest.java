package org.openelisglobal.vector.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.vector.service.VectorSpeciesService;
import org.openelisglobal.vector.valueholder.VectorSpecies;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class VectorSpeciesRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String BASE = "/rest/admin/vector/species";

    @Autowired
    private VectorSpeciesService vectorSpeciesService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/vector-admin.xml");
        // AppTestConfig leaves the vector controllers out of component scanning.
        mockMvc = MockMvcBuilders.standaloneSetup(
                webApplicationContext.getAutowireCapableBeanFactory().createBean(VectorSpeciesRestController.class))
                .build();
    }

    @After
    public void deleteTestRows() {
        jdbcTemplate.update("DELETE FROM clinlims.vector_species WHERE sample_type_id IN (800, 801)");
    }

    @Test
    public void createSpecies_savesTheSpecies() throws Exception {
        Integer id = create("{\"genus\":\"Aedes\",\"species\":\"aegypti\",\"sampleTypeId\":800,\"active\":true}");

        VectorSpecies saved = vectorSpeciesService.get(id);
        assertEquals("Aedes", saved.getGenus());
        assertEquals("aegypti", saved.getSpecies());
        assertEquals(Long.valueOf(800), saved.getSampleTypeId());
    }

    @Test
    public void updateSpecies_savesChangesAndKeepsOmittedActiveAndSampleType() throws Exception {
        Integer id = create("{\"genus\":\"Aedes\",\"species\":\"aegypti\",\"sampleTypeId\":800,\"active\":false}");

        mockMvc.perform(put(BASE + "/" + id).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"genus\":\"Culex\",\"species\":\"pipiens\",\"subspecies\":\"molestus\"}"))
                .andExpect(status().isOk());

        VectorSpecies saved = vectorSpeciesService.get(id);
        assertEquals("Culex", saved.getGenus());
        assertEquals("pipiens", saved.getSpecies());
        assertEquals("molestus", saved.getSubspecies());
        assertFalse(saved.getActive());
        assertEquals(Long.valueOf(800), saved.getSampleTypeId());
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
