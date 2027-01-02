package org.openelisglobal.menu.controller;

import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.menu.util.MenuItem;
import org.openelisglobal.menu.util.MenuUtil;
import org.openelisglobal.menu.valueholder.Menu;
import org.springframework.http.MediaType;

/**
 * All three menu-save endpoints route through MenuService.save, so each one
 * must surface the menu_administration/menu_home guard as a 400 response, not
 * just the service call MenuProtectedEntrySaveIntegrationTest exercises
 * directly (issue #5901).
 */
public class MenuControllerProtectedEntryTest extends BaseWebContextSensitiveTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Before
    public void fixture() throws Exception {
        executeDataSetWithStateManagement("testdata/test-menu-protected-entries.xml");
        MenuUtil.forceRebuild();
    }

    private MenuItem inactiveItem(String elementId) {
        Menu menu = new Menu();
        menu.setElementId(elementId);
        menu.setIsActive(false);
        MenuItem item = new MenuItem();
        item.setMenu(menu);
        return item;
    }

    @Test
    public void postAdminMenu_refusesAnInactiveProtectedEntry() throws Exception {
        String requestBody = objectMapper.writeValueAsString(List.of(inactiveItem("menu_home")));

        super.mockMvc.perform(post("/rest/admin/menu").content(requestBody).accept(MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON_VALUE)).andExpect(status().isBadRequest());

        // The endpoint's own 400 is backed by MenuProtectedEntrySaveIntegrationTest's
        // message assertions at the service layer; here we additionally confirm the
        // rejected request through this endpoint left the row untouched.
        assertTrue(fetchIsActive("menu_home"));
    }

    @Test
    public void postMenuTree_refusesAnInactiveProtectedEntry() throws Exception {
        String requestBody = objectMapper.writeValueAsString(List.of(inactiveItem("menu_administration")));

        super.mockMvc.perform(post("/rest/menu").content(requestBody).accept(MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON_VALUE)).andExpect(status().isBadRequest());

        assertTrue(fetchIsActive("menu_administration"));
    }

    private boolean fetchIsActive(String elementId) throws Exception {
        String response = super.mockMvc.perform(get("/rest/admin/menu/" + elementId)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("menu").get("isActive").asBoolean();
    }

    @Test
    public void postMenuItem_refusesAnInactiveProtectedEntry() throws Exception {
        String requestBody = objectMapper.writeValueAsString(inactiveItem("menu_home"));

        super.mockMvc.perform(post("/rest/menu/menu_home").content(requestBody).accept(MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON_VALUE)).andExpect(status().isBadRequest());
    }

    @Test
    public void postAdminMenu_stillAcceptsAnOrdinaryEntrySwitchedOff() throws Exception {
        String requestBody = objectMapper.writeValueAsString(List.of(inactiveItem("menu_reports")));

        super.mockMvc.perform(post("/rest/admin/menu").content(requestBody).accept(MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON_VALUE)).andExpect(status().isOk());
    }
}
