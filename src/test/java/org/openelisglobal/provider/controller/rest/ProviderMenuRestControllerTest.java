package org.openelisglobal.provider.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

public class ProviderMenuRestControllerTest extends BaseWebContextSensitiveTest {

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/provider.xml");
    }

    @Test
    public void getUrl() throws Exception {
        MvcResult urlResult = super.mockMvc.perform(get("/rest/ProviderMenu").accept(MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON_VALUE)).andReturn();

        String formJson = urlResult.getResponse().getContentAsString();

        ObjectMapper objectMapper = new ObjectMapper();

        Map<String, Object> formMap = objectMapper.readValue(formJson, new TypeReference<Map<String, Object>>() {
        });
        assertEquals("providerMenuForm", formMap.get("formName"));
        assertEquals("Home", formMap.get("cancelAction"));
        assertEquals("POST", formMap.get("cancelMethod"));

    }

    @After
    public void removeTheProviderWithNoFlag() {
        jdbcTemplate.update("DELETE FROM clinlims.provider WHERE id = 3");
    }

    /**
     * OGC-1506 FR-A9: a provider saved without the active flag, as TB order entry
     * and the non-conformity form save one, was never turned off and is still
     * alerted. The list says so, so that saving the provider from the screen does
     * not turn them off.
     */
    @Test
    public void theListSaysWhichProvidersWereTurnedOff() throws Exception {
        jdbcTemplate.update("INSERT INTO clinlims.provider (id, person_id, fhir_uuid, lastupdated)"
                + " VALUES (3, 3, 'f3cdeff8-8d5b-4023-bd7c-932b4b98b6d2', NOW())");

        String json = super.mockMvc.perform(get("/rest/ProviderMenu").accept(MediaType.APPLICATION_JSON_VALUE))
                .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> providers = new ObjectMapper()
                .convertValue(new ObjectMapper().readValue(json, new TypeReference<Map<String, Object>>() {
                }).get("providers"), new TypeReference<List<Map<String, Object>>>() {
                });
        Map<Object, Object> deactivated = new HashMap<>();
        providers.forEach(provider -> deactivated.put(provider.get("id"), provider.get("deactivated")));
        assertEquals(Boolean.FALSE, deactivated.get("1"));
        assertEquals(Boolean.TRUE, deactivated.get("2"));
        assertEquals("saved without the flag, never turned off", Boolean.FALSE, deactivated.get("3"));
    }
}