package org.openelisglobal.provider.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * The provider title endpoints edit provider titles only: an unknown id, or the
 * id of an entry in another dictionary category, answers 404.
 */
public class ProviderTitleAdminRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String BASE = "/rest/admin/provider-titles/";

    @Autowired
    private DictionaryService dictionaryService;

    private UserSessionData sessionUser;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/provider-title-admin.xml");
        ensureAuditSystemUser();
        sessionUser = new UserSessionData();
        sessionUser.setSytemUserId(1);
    }

    private static String titleJson(String title, String abbreviation) {
        return "{\"title\":\"" + title + "\",\"abbreviation\":\"" + abbreviation
                + "\",\"sortOrder\":1,\"active\":true}";
    }

    @Test
    public void update_title_saves() throws Exception {
        mockMvc.perform(put(BASE + "1").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Doctor of Medicine", "Dr")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Doctor of Medicine"));
    }

    @Test
    public void update_unknownId_returns404() throws Exception {
        mockMvc.perform(put(BASE + "99998").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Doctor", "Dr")))
                .andExpect(status().isNotFound());
    }

    @Test
    public void update_entryOfAnotherCategory_returns404AndLeavesItAlone() throws Exception {
        mockMvc.perform(put(BASE + "2").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Renamed", "REN")))
                .andExpect(status().isNotFound());

        Dictionary entry = dictionaryService.getDictionaryById("2");
        assertEquals("Positive", entry.getDictEntry());
        assertEquals("POS", entry.getLocalAbbreviation());
    }

    @Test
    public void setActive_unknownId_returns404() throws Exception {
        mockMvc.perform(patch(BASE + "99998/active").param("active", "false")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)).andExpect(status().isNotFound());
    }

    @Test
    public void setActive_entryOfAnotherCategory_returns404AndLeavesItActive() throws Exception {
        mockMvc.perform(patch(BASE + "2/active").param("active", "false")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)).andExpect(status().isNotFound());

        assertEquals("Y", dictionaryService.getDictionaryById("2").getIsActive());
    }
}
