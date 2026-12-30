package org.openelisglobal.provider.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * id of an entry in another dictionary category, answers 404. A title or
 * abbreviation another title already has, active or not, is refused with the
 * reason.
 */
public class ProviderTitleAdminRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String BASE = "/rest/admin/provider-titles";

    private static final String INACTIVE_SISTER = "\"Sister\" is already in the list as an inactive title. "
            + "Set the list's Status filter to Inactive or All and activate it instead.";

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
        mockMvc.perform(put(BASE + "/1").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Doctor of Medicine", "Dr")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Doctor of Medicine"));
    }

    @Test
    public void update_unknownId_returns404() throws Exception {
        mockMvc.perform(put(BASE + "/99998").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Doctor", "Dr")))
                .andExpect(status().isNotFound());
    }

    @Test
    public void update_entryOfAnotherCategory_returns404AndLeavesItAlone() throws Exception {
        mockMvc.perform(put(BASE + "/2").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Renamed", "REN")))
                .andExpect(status().isNotFound());

        Dictionary entry = dictionaryService.getDictionaryById("2");
        assertEquals("Positive", entry.getDictEntry());
        assertEquals("POS", entry.getLocalAbbreviation());
    }

    @Test
    public void create_nameOfActiveTitle_isRefused() throws Exception {
        mockMvc.perform(post(BASE).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("doctor", "Doc")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$").value("\"doctor\" is already in the list"));
    }

    @Test
    public void create_nameOfInactiveTitle_isRefusedAndPointsToActivating() throws Exception {
        mockMvc.perform(post(BASE).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("sister", "Sis")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$").value(INACTIVE_SISTER));
    }

    @Test
    public void create_nameStoredWithOuterSpaces_isRefused() throws Exception {
        mockMvc.perform(post(BASE).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Matron", "Mtr")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$").value("\"Matron\" is already in the list"));
    }

    @Test
    public void create_abbreviationStoredWithOuterSpaces_isRefused() throws Exception {
        mockMvc.perform(post(BASE).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Material Officer", "Mat")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$").value("\"Mat\" is already in the list"));
    }

    @Test
    public void create_abbreviationOfInactiveTitle_isRefusedAndNamesTheTitle() throws Exception {
        mockMvc.perform(post(BASE).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Senior", "SR")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$").value("\"SR\" is already used by the inactive title \"Sister\". "
                        + "Choose another abbreviation, or set the list's Status filter to Inactive or All "
                        + "and activate that title."));
    }

    @Test
    public void update_toNameOfInactiveTitle_isRefusedAndLeavesTheTitleAlone() throws Exception {
        mockMvc.perform(put(BASE + "/1").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Sister", "Dr")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$").value(INACTIVE_SISTER));

        assertEquals("Doctor", dictionaryService.getDictionaryById("1").getDictEntry());
    }

    @Test
    public void update_inactiveTitleKeepingItsName_saves() throws Exception {
        mockMvc.perform(put(BASE + "/3").sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)
                .contentType(MediaType.APPLICATION_JSON).content(titleJson("Sister", "Sr"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    public void setActive_unknownId_returns404() throws Exception {
        mockMvc.perform(patch(BASE + "/99998/active").param("active", "false")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)).andExpect(status().isNotFound());
    }

    @Test
    public void setActive_entryOfAnotherCategory_returns404AndLeavesItActive() throws Exception {
        mockMvc.perform(patch(BASE + "/2/active").param("active", "false")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser)).andExpect(status().isNotFound());

        assertEquals("Y", dictionaryService.getDictionaryById("2").getIsActive());
    }
}
