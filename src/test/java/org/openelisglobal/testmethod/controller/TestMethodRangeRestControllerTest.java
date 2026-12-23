package org.openelisglobal.testmethod.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** #3481: the per-method range endpoints against a real database. */
public class TestMethodRangeRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String RANGES = "/rest/test/10/method-ranges";

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/test_method.xml");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));
        return mockMvc.perform(request.sessionAttr(IActionConstants.USER_SESSION_DATA, user)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    public void aRangeIsSavedListedCopiedAndCleared() throws Exception {
        send(put(RANGES + "/100"), "{\"low\":5,\"high\":40,\"units\":\"mg/dL\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.methodCode").value("MIC")).andExpect(jsonPath("$.high").value(40));
        send(get(RANGES), "").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].units").value("mg/dL"));

        send(post(RANGES + "/apply-all"), "{\"sourceMethodId\":\"100\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].methodId").value("200"))
                .andExpect(jsonPath("$[0].after.low").value(5));

        send(delete(RANGES + "/100"), "").andExpect(status().isNoContent());
        send(get(RANGES), "").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].methodId").value("200"));
    }

    @Test
    public void aRefusedRequestSaysWhyAndSavesNothing() throws Exception {
        send(put(RANGES + "/100"), "{\"low\":40,\"high\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("low must not be above high"));
        send(put(RANGES + "/300"), "{\"low\":5,\"high\":40}").andExpect(status().isBadRequest());
        send(post(RANGES + "/apply-all"), "{}").andExpect(status().isBadRequest());
        send(get("/rest/test/999/method-ranges"), "").andExpect(status().isNotFound());
        send(get(RANGES), "").andExpect(jsonPath("$.length()").value(0));
    }
}
