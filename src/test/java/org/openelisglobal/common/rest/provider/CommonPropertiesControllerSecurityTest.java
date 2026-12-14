package org.openelisglobal.common.rest.provider;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, CommonPropertiesController.class })
@TestPropertySource(properties = "org.openelisglobal.help.manual.url=/manual")
public class CommonPropertiesControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Test
    public void read_anonymousReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/rest/properties")).andExpect(status().isUnauthorized());
    }

    @Test
    public void read_authenticatedWithoutRolesReturnsOk() throws Exception {
        mockMvc.perform(get("/rest/properties").with(user("authenticatedWithoutRoles").roles()))
                .andExpect(status().isOk()).andExpect(jsonPath("$['org.openelisglobal.help.manual.url']").isString());
    }

    @Test
    public void read_adminReturnsOk() throws Exception {
        mockMvc.perform(get("/rest/properties").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$['org.openelisglobal.help.manual.url']").isString());
    }

    @Test
    public void update_anonymousReturnsUnauthorized() throws Exception {
        mockMvc.perform(updateRequest()).andExpect(status().isUnauthorized());
    }

    @Test
    public void update_resultsReturnsForbidden() throws Exception {
        mockMvc.perform(updateRequest().with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void update_adminReturnsOk() throws Exception {
        mockMvc.perform(updateRequest().with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$['org.openelisglobal.help.manual.url']").value("/updated-manual"));
    }

    private static MockHttpServletRequestBuilder updateRequest() {
        return post("/rest/properties").contentType(MediaType.APPLICATION_JSON)
                .content("{\"org.openelisglobal.help.manual.url\":\"/updated-manual\"}");
    }
}
