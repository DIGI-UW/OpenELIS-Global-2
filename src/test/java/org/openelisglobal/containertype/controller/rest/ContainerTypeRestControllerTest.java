package org.openelisglobal.containertype.controller.rest;

import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.containertype.form.ContainerTypeForm;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * The HTTP contract of /rest/container-types: routes, query parameters, status
 * codes and the refusal body. The admin-only rule is inert in this context, so
 * {@link ContainerTypeRestControllerSecurityTest} covers it.
 */
@Transactional
public class ContainerTypeRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String URL = "/rest/container-types";
    private static final long UNKNOWN_ID = 999999999L;

    private final ObjectMapper json = new ObjectMapper();
    private MockHttpSession session;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(1);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, user);
    }

    @Test
    public void addReturnsTheSavedContainerType() throws Exception {
        send(post(URL), form("qa-rest-add", "QA rest added", "QA category", "CLINICAL")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber()).andExpect(jsonPath("$.code").value("QA-REST-ADD"))
                .andExpect(jsonPath("$.name").value("QA rest added"))
                .andExpect(jsonPath("$.domains[0]").value("CLINICAL")).andExpect(jsonPath("$.active").value(true));
    }

    @Test
    public void editChangesTheContainerTypeInThePath() throws Exception {
        long id = add(form("QA-REST-EDIT", "QA rest before", "QA category", "CLINICAL"));

        send(put(URL + "/" + id), form("QA-REST-EDIT", "QA rest after", "QA category", "VECTOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("QA rest after"))
                .andExpect(jsonPath("$.domains[0]").value("VECTOR"));

        listed("search", "QA-REST-EDIT").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("QA rest after"));
    }

    @Test
    public void listAppliesTheSearchDomainAndCategoryParameters() throws Exception {
        add(form("QA-REST-LIST-A", "QA rest list alpha", "QA alpha", "CLINICAL"));
        add(form("QA-REST-LIST-B", "QA rest list beta", "QA beta", "VECTOR"));

        listed("search", "QA rest list").andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get(URL).param("search", "QA rest list").param("domain", "VECTOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].code").value("QA-REST-LIST-B"));
        mockMvc.perform(get(URL).param("search", "QA rest list").param("category", "QA alpha"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].code").value("QA-REST-LIST-A"));
    }

    @Test
    public void deactivateAndActivateChangeWhatTheListShows() throws Exception {
        long id = add(form("QA-REST-OFF", "QA rest switched", "QA category", "CLINICAL"));

        mockMvc.perform(post(URL + "/" + id + "/deactivate").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        listed("search", "QA-REST-OFF").andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get(URL).param("search", "QA-REST-OFF").param("includeInactive", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(post(URL + "/" + id + "/activate").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        listed("search", "QA-REST-OFF").andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    public void usageOfAnUnusedContainerTypeIsEmpty() throws Exception {
        long id = add(form("QA-REST-USE", "QA rest unused", "QA category", "CLINICAL"));

        mockMvc.perform(get(URL + "/" + id + "/usage")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tests.length()").value(0)).andExpect(jsonPath("$.samples").value(0));
    }

    @Test
    public void aRefusedAddIsABadRequestNamingTheFieldAndCode() throws Exception {
        add(form("QA-REST-DUP", "QA rest first", "QA category", "CLINICAL"));

        send(post(URL), form("qa-rest-dup", "QA rest second", "QA category", "CLINICAL"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("code"))
                .andExpect(jsonPath("$.code").value("codeTaken"));
    }

    @Test
    public void aRefusedEditIsABadRequestAndChangesNothing() throws Exception {
        long id = add(form("QA-REST-KEEP", "QA rest kept", "QA category", "CLINICAL"));

        send(put(URL + "/" + id), form("QA-REST-KEEP", " ", "QA category", "CLINICAL"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("name"))
                .andExpect(jsonPath("$.code").value("nameRequired"));

        listed("search", "QA-REST-KEEP").andExpect(jsonPath("$[0].name").value("QA rest kept"));
    }

    @Test
    public void editingAnUnknownIdIsNotFound() throws Exception {
        send(put(URL + "/" + UNKNOWN_ID), form("QA-REST-NONE", "QA rest none", "QA category", "CLINICAL"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.field").value("id"))
                .andExpect(jsonPath("$.code").value("notFound"));
    }

    @Test
    public void usageActivateAndDeactivateOfAnUnknownIdAreNotFound() throws Exception {
        mockMvc.perform(get(URL + "/" + UNKNOWN_ID + "/usage")).andExpect(status().isNotFound());
        mockMvc.perform(post(URL + "/" + UNKNOWN_ID + "/activate").session(session)).andExpect(status().isNotFound());
        mockMvc.perform(post(URL + "/" + UNKNOWN_ID + "/deactivate").session(session)).andExpect(status().isNotFound());
    }

    private ContainerTypeForm form(String code, String name, String category, String domain) {
        return new ContainerTypeForm(code, name, category, null, null, null, null, null, null, null, List.of(domain),
                null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, ContainerTypeForm form) throws Exception {
        return mockMvc.perform(request.session(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(form)));
    }

    private long add(ContainerTypeForm form) throws Exception {
        String body = send(post(URL), form).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).path("id").asLong();
        assertTrue("the add response carries the new id", id > 0);
        return id;
    }

    private ResultActions listed(String parameter, String value) throws Exception {
        return mockMvc.perform(get(URL).param(parameter, value)).andExpect(status().isOk());
    }
}
