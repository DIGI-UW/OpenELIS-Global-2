package org.openelisglobal.qaevent.controller.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

/**
 * NCE lookups by an id that does not exist answer 404 (or 400 for the
 * assignee), not 500.
 */
@Rollback
@Transactional
public class NceEnhancementUnknownIdTest extends BaseWebContextSensitiveTest {

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/nc-event.xml");
    }

    @Test
    public void downloadAttachment_unknownId_returns404() throws Exception {
        mockMvc.perform(get("/rest/nce/attachments/99997/download")).andExpect(status().isNotFound());
    }

    @Test
    public void addHistoryEntry_unknownNce_returns404() throws Exception {
        mockMvc.perform(post("/rest/nce/history").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nceId\":99997,\"activity\":\"NOTE_ADDED\",\"description\":\"note\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("NCE not found"));
    }

    @Test
    public void assignNce_unknownNce_returns404() throws Exception {
        mockMvc.perform(post("/rest/nce/assign").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nceId\":99997,\"assignedTo\":\"1\"}")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NCE not found"));
    }

    @Test
    public void assignNce_unknownAssignee_returns400() throws Exception {
        mockMvc.perform(post("/rest/nce/assign").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nceId\":1,\"assignedTo\":\"99997\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("User not found"));
    }
}
